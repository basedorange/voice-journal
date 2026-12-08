package app.voicejournal.checkin

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import app.voicejournal.JournalApp
import app.voicejournal.MainActivity
import app.voicejournal.R
import app.voicejournal.data.CheckIn
import app.voicejournal.data.CheckInPrompt
import app.voicejournal.data.PromptStatus
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

/**
 * Random emotional check-ins. Each day gets a fresh set of random times inside
 * the window, at least the minimum gap apart, stored as prompt rows so they
 * survive the app closing. One exact alarm is set at a time, for the next
 * prompt; it fires even in Doze, and is set again after reboot or a clock change.
 */
object CheckIns {
    const val ACTION_CHECK_IN = "app.voicejournal.CHECK_IN"
    const val EXTRA_PROMPT = "promptId"
    private const val ACTION_SKIP = "app.voicejournal.CHECK_IN_SKIP"
    private const val ACTION_SKIP_ASK = "app.voicejournal.CHECK_IN_SKIP_ASK"
    private const val CHANNEL = "checkins"
    private const val NOTIFICATION_ID = 3
    const val TEXT = "Stop. Feeling word, where in your body, 0–10."
    /** Skips a day that need only one tap. The next needs two; after that the notification offers none. */
    const val EASY_SKIPS = 1
    const val MAX_NOTIFICATION_SKIPS = 2

    private const val MINUTE = 60_000L
    /** A prompt not answered within this long counts as missed. */
    private const val ANSWER_WINDOW = 90 * MINUTE
    /** A prompt up to this late (phone was off or asleep) still goes out. */
    private const val GRACE = 10 * MINUTE

    private val lock = Mutex()
    private val zone get() = ZoneId.systemDefault()
    private fun startOf(day: LocalDate) = day.atStartOfDay(zone).toInstant().toEpochMilli()
    private fun at(day: LocalDate, minutes: Int) =
        day.atTime(java.time.LocalTime.of(minutes / 60 % 24, minutes % 60)).atZone(zone).toInstant().toEpochMilli()

    private fun app(context: Context) = context.applicationContext as JournalApp

    /** Plans today (and tomorrow when today is done) and sets the alarm for the next prompt. */
    suspend fun sync(context: Context) {
        val app = app(context)
        val dao = app.db.checkIns()
        val s = app.settings
        val am = context.getSystemService(AlarmManager::class.java)
        lock.withLock {
            am.cancel(alarmIntent(context, 0))
            val now = System.currentTimeMillis()
            if (!s.checkInsOn.value) {
                dao.deleteScheduledAfter(0)
                s.checkInPlannedThrough = -1
                return
            }
            dao.deleteStale(now - GRACE)
            dao.markMissed(before = now - ANSWER_WINDOW, now = now)
            val today = LocalDate.now(zone)
            plan(app, today, now)
            var next = dao.nextScheduled(now - GRACE)
            if (next == null) {
                plan(app, today.plusDays(1), now)
                next = dao.nextScheduled(now - GRACE)
            }
            next ?: return
            val at = maxOf(next.scheduledAt, now + 1_000)
            val pi = alarmIntent(context, next.id)
            try {
                if (am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } catch (e: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            }
        }
    }

    /** Throws away future prompts and plans again, after a settings change. */
    suspend fun replan(context: Context) {
        val app = app(context)
        lock.withLock {
            app.db.checkIns().deleteScheduledAfter(System.currentTimeMillis())
            app.settings.checkInPlannedThrough = LocalDate.now(zone).toEpochDay() - 1
        }
        sync(context)
    }

    /** Stops (or restarts) today's prompts. */
    suspend fun pauseToday(context: Context, paused: Boolean) {
        app(context).settings.setCheckInPausedDay(if (paused) LocalDate.now(zone).toEpochDay() else -1L)
        replan(context)
    }

    private suspend fun plan(app: JournalApp, day: LocalDate, now: Long) {
        val s = app.settings
        if (day.toEpochDay() <= s.checkInPlannedThrough) return
        s.checkInPlannedThrough = day.toEpochDay()
        if (s.checkInPausedDay.value == day.toEpochDay()) return
        val dayStart = startOf(day)
        val dayEnd = startOf(day.plusDays(1))
        // Clock times, not midnight plus minutes, so a daylight-saving day keeps the window.
        val from = maxOf(at(day, s.checkInStart.value), now + 2 * MINUTE)
        val to = at(day, s.checkInEnd.value)
        // Turned on mid-day, or re-planned: prompts already sent (or about to go) today count toward the total.
        val left = s.checkInCount.value - app.db.checkIns().countPlanned(dayStart, dayEnd)
        val times = randomTimes(from, to, left, s.checkInGap.value * MINUTE)
        app.db.checkIns().insertPrompts(times.map { CheckInPrompt(scheduledAt = it) })
    }

    /**
     * [count] random times in [from, to], each at least [gap] apart, spread
     * uniformly: pick points in the window minus the gaps, sort, then add the gaps
     * back. Fewer times if they can't all fit.
     */
    fun randomTimes(from: Long, to: Long, count: Int, gap: Long, random: Random = Random.Default): List<Long> {
        if (count <= 0 || to < from) return emptyList()
        val span = to - from
        val k = minOf(count.toLong(), span / gap + 1).toInt()
        val slack = span - (k - 1) * gap
        return List(k) { random.nextLong(slack + 1) }.sorted().mapIndexed { i, p -> from + p + i * gap }
    }

    /** Alarm fired: show this prompt, unless check-ins were turned off or paused meanwhile. */
    suspend fun fire(context: Context, promptId: Long) {
        val app = app(context)
        val dao = app.db.checkIns()
        val p = dao.prompt(promptId)
        val today = LocalDate.now(zone).toEpochDay()
        if (p != null && p.status == PromptStatus.SCHEDULED && app.settings.checkInsOn.value &&
            app.settings.checkInPausedDay.value != today
        ) {
            val now = System.currentTimeMillis()
            dao.markMissed(before = now, now = now) // the previous one, if it went unanswered
            dao.markSent(promptId, now)
            notify(context, promptId, confirmingSkip = false)
        }
        sync(context)
    }

    suspend fun skipsToday(context: Context): Int {
        val today = LocalDate.now(zone)
        return app(context).db.checkIns().countDeclined(startOf(today), startOf(today.plusDays(1)))
    }

    /** Saves a check-in; a prompted one also marks its prompt answered. */
    suspend fun save(context: Context, c: CheckIn) {
        val dao = app(context).db.checkIns()
        dao.insert(c)
        c.promptId?.let {
            dao.markAnswered(it, System.currentTimeMillis())
            context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        }
    }

    /** "I'm busy": the prompt counts as declined, not missed. */
    suspend fun decline(context: Context, promptId: Long) {
        app(context).db.checkIns().markDeclined(promptId, System.currentTimeMillis())
        context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
    }

    /** Opens the check-in form; [promptId] null for a manual check-in. */
    fun openIntent(context: Context, promptId: Long?): Intent =
        Intent(context, MainActivity::class.java)
            .setAction(ACTION_CHECK_IN)
            .apply { if (promptId != null) putExtra(EXTRA_PROMPT, promptId) }
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    private fun alarmIntent(context: Context, promptId: Long): PendingIntent = PendingIntent.getBroadcast(
        context, 10, Intent(context, CheckInReceiver::class.java).putExtra(EXTRA_PROMPT, promptId),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun actionIntent(context: Context, action: String, promptId: Long): PendingIntent = PendingIntent.getBroadcast(
        context, if (action == ACTION_SKIP) 11 else 12,
        Intent(context, CheckInActionReceiver::class.java).setAction(action).putExtra(EXTRA_PROMPT, promptId),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * Skipping gets harder through the day: the first "I'm busy" is one tap, the
     * second asks for a second tap, and after that the notification has no skip
     * at all. Skipping then means opening the app and holding Skip.
     */
    suspend fun notify(context: Context, promptId: Long, confirmingSkip: Boolean) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Random check-ins", NotificationManager.IMPORTANCE_HIGH))
        val skips = skipsToday(context)
        val open = PendingIntent.getActivity(
            context, 20, openIntent(context, promptId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_checkin)
            .setContentTitle("Check in")
            .setContentText(TEXT)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(ANSWER_WINDOW)
            .setCategory(Notification.CATEGORY_REMINDER)
        fun action(label: String, a: String) =
            b.addAction(Notification.Action.Builder(null, label, actionIntent(context, a, promptId)).build())
        when {
            skips < EASY_SKIPS -> action("I'm busy", ACTION_SKIP)
            skips < MAX_NOTIFICATION_SKIPS && !confirmingSkip -> action("I'm busy", ACTION_SKIP_ASK)
            skips < MAX_NOTIFICATION_SKIPS -> {
                b.setContentText("That would be skip #${skips + 1} today. Tap again to skip.")
                action("Yes, skip", ACTION_SKIP)
            }
            else -> b.setStyle(Notification.BigTextStyle().bigText("$TEXT\nNo skips left today. Ten seconds is enough."))
        }
        nm.notify(NOTIFICATION_ID, b.build())
    }
}

class CheckInReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as JournalApp
        val id = intent.getLongExtra(CheckIns.EXTRA_PROMPT, 0)
        val done = goAsync()
        app.scope.launch {
            try { CheckIns.fire(context, id) } finally { done.finish() }
        }
    }
}

class CheckInActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as JournalApp
        val id = intent.getLongExtra(CheckIns.EXTRA_PROMPT, 0)
        val done = goAsync()
        app.scope.launch {
            try {
                when (intent.action) {
                    "app.voicejournal.CHECK_IN_SKIP_ASK" -> CheckIns.notify(context, id, confirmingSkip = true)
                    "app.voicejournal.CHECK_IN_SKIP" -> CheckIns.decline(context, id)
                }
            } finally { done.finish() }
        }
    }
}
