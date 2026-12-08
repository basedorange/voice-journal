package app.voicejournal.review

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
import app.voicejournal.data.TagCount
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

/** One Monday-to-Sunday week of journaling and check-ins. */
data class WeekSummary(
    val start: LocalDate,
    val entries: Int,
    val daysJournaled: Int,
    /** Average of the entries' moods, null if none were rated. */
    val mood: Double?,
    /** Same for the week before, for the up/down arrow. */
    val previousMood: Double?,
    /** Average mood per day, Monday first; null where nothing was rated. */
    val moodByDay: List<Double?>,
    val checkIns: Int,
    /** Most picked feelings (the word itself), most first. */
    val topFeelings: List<Pair<String, Int>>,
    /** Check-ins per core feeling (Happy, Sad…), most first. */
    val cores: List<Pair<String, Int>>,
    val intensity: Double?,
    val promptsShown: Int,
    val promptsAnswered: Int,
    val topTags: List<TagCount>,
) {
    val isEmpty get() = entries == 0 && checkIns == 0
}

object WeeklyReview {
    const val ACTION_OPEN = "app.voicejournal.WEEKLY_REVIEW"
    const val EXTRA_WEEK = "week"
    private const val CHANNEL = "weekly"
    private const val NOTIFICATION_ID = 4

    fun mondayOf(day: LocalDate): LocalDate = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** The week to show first: this one on Sunday (the review day), otherwise the last full week. */
    fun defaultWeek(today: LocalDate = LocalDate.now()): LocalDate =
        if (today.dayOfWeek == DayOfWeek.SUNDAY) mondayOf(today) else mondayOf(today).minusWeeks(1)

    private fun ms(day: LocalDate, zone: ZoneId) = day.atStartOfDay(zone).toInstant().toEpochMilli()

    suspend fun summarize(app: JournalApp, monday: LocalDate): WeekSummary {
        val zone = ZoneId.systemDefault()
        val from = ms(monday, zone)
        val to = ms(monday.plusWeeks(1), zone)
        val entries = app.db.entries().between(from, to)
        val previous = app.db.entries().between(ms(monday.minusWeeks(1), zone), from)
        val checkIns = app.db.checkIns().between(from, to)
        fun dayOf(t: Long) = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()

        val moodsByDay = entries.filter { it.mood != null }.groupBy({ dayOf(it.createdAt) }, { it.mood!! })
        return WeekSummary(
            start = monday,
            entries = entries.size,
            daysJournaled = entries.map { dayOf(it.createdAt) }.distinct().size,
            mood = entries.mapNotNull { it.mood }.takeIf { it.isNotEmpty() }?.average(),
            previousMood = previous.mapNotNull { it.mood }.takeIf { it.isNotEmpty() }?.average(),
            moodByDay = (0L until 7L).map { moodsByDay[monday.plusDays(it)]?.average() },
            checkIns = checkIns.size,
            topFeelings = checkIns.groupingBy { it.feeling }.eachCount().entries
                .sortedByDescending { it.value }.take(5).map { it.key to it.value },
            cores = checkIns.mapNotNull { it.core }.groupingBy { it }.eachCount().entries
                .sortedByDescending { it.value }.map { it.key to it.value },
            intensity = checkIns.map { it.intensity }.takeIf { it.isNotEmpty() }?.average(),
            promptsShown = app.db.checkIns().countShown(from, to),
            promptsAnswered = app.db.checkIns().countAnswered(from, to),
            topTags = app.db.organize().topTags(from, to, 6),
        )
    }

    // The Sunday notification

    /** Schedules or cancels Sunday's notification to match the setting. */
    fun sync(context: Context) {
        val app = context.applicationContext as JournalApp
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = alarmIntent(context)
        am.cancel(pi)
        if (!app.settings.weeklyReviewOn.value) return
        val at = nextAt(app.settings.weeklyReviewMinutes.value)
        try {
            if (am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    /** The next Sunday at the given time of day (today if it's Sunday and still ahead). */
    fun nextAt(minutes: Int, now: ZonedDateTime = ZonedDateTime.now()): Long {
        val sunday = now.toLocalDate().with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
        var at = ZonedDateTime.of(sunday, LocalTime.of(minutes / 60, minutes % 60), now.zone)
        if (!at.isAfter(now.plusMinutes(1))) at = at.plusWeeks(1)
        return at.toInstant().toEpochMilli()
    }

    private fun alarmIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 40, Intent(context, WeeklyReviewReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun openIntent(context: Context, monday: LocalDate): Intent =
        Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN)
            .putExtra(EXTRA_WEEK, monday.toEpochDay())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    /** One line for the notification, e.g. "5 entries · mood 6.8, up 0.5 · mostly calm". */
    fun headline(s: WeekSummary): String = buildList {
        if (s.entries > 0) add(if (s.entries == 1) "1 entry" else "${s.entries} entries")
        s.mood?.let { m ->
            val delta = s.previousMood?.let { m - it }
            add(
                "mood %.1f".format(m) + when {
                    delta == null || kotlin.math.abs(delta) < 0.05 -> ""
                    delta > 0 -> ", up %.1f".format(delta)
                    else -> ", down %.1f".format(-delta)
                }
            )
        }
        if (s.checkIns > 0) add(if (s.checkIns == 1) "1 check-in" else "${s.checkIns} check-ins")
        s.topFeelings.firstOrNull()?.let { add("mostly ${it.first.lowercase()}") }
    }.joinToString("  ·  ")

    fun notify(context: Context, s: WeekSummary) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Weekly review", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, 41, openIntent(context, s.start),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = if (s.isEmpty) "A quiet week. Tap to look back, or record a few words now." else headline(s)
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Your week in review")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        nm.notify(NOTIFICATION_ID, n)
    }

    /** Percent of shown prompts answered, or null if none were shown. */
    fun responseRate(s: WeekSummary): Int? =
        if (s.promptsShown == 0) null else (100.0 * s.promptsAnswered / s.promptsShown).roundToInt()
}

/** Sunday evening: sums up the week, posts it, and schedules next Sunday. */
class WeeklyReviewReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as JournalApp
        val done = goAsync()
        app.scope.launch {
            try {
                if (app.settings.weeklyReviewOn.value) {
                    val monday = WeeklyReview.mondayOf(LocalDate.now())
                    WeeklyReview.notify(context, WeeklyReview.summarize(app, monday))
                }
            } finally {
                WeeklyReview.sync(context)
                done.finish()
            }
        }
    }
}
