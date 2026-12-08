package app.voicejournal.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.app.Notification
import app.voicejournal.JournalApp
import app.voicejournal.MainActivity
import app.voicejournal.R
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The optional daily nudge to journal. Uses an exact alarm that fires even while
 * the phone is idle (Doze); an ordinary alarm is held back until the phone is next
 * picked up, which could be hours late. Reschedules itself after each firing,
 * after a reboot, and after a time or time-zone change.
 */
object Reminder {
    private const val CHANNEL = "reminder"

    /** Schedules or cancels the next reminder to match the current settings. */
    fun sync(context: Context) {
        val app = context.applicationContext as JournalApp
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = alarmIntent(context)
        am.cancel(pi)
        if (!app.settings.reminderOn.value) return
        val at = nextAt(app.settings.reminderMinutes.value)
        try {
            if (am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (e: SecurityException) {
            // Exact alarms refused: still better late than held until the phone wakes.
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    /** Next occurrence of the given time of day, today if it's still ahead, else tomorrow. */
    fun nextAt(minutes: Int, now: ZonedDateTime = ZonedDateTime.now()): Long {
        val zone: ZoneId = now.zone
        var at = ZonedDateTime.of(now.toLocalDate(), LocalTime.of(minutes / 60, minutes % 60), zone)
        if (!at.isAfter(now.plusMinutes(1))) at = at.plusDays(1)
        return at.toInstant().toEpochMilli()
    }

    private fun alarmIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, ReminderReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * The same intent the launcher uses, so a notification tap brings the open
     * app forward instead of stacking a second copy of it on top.
     */
    fun openAppIntent(context: Context): Intent =
        context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent(context, MainActivity::class.java)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun notify(context: Context) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Daily reminder", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, 1, openAppIntent(context),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Time for today's journal")
            .setContentText("A minute or two about your day.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        nm.notify(2, n)
    }
}

/** Fires the daily reminder, unless there's already an entry today, then schedules tomorrow's. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as JournalApp
        val done = goAsync()
        app.scope.launch {
            try {
                val startOfDay = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                if (app.settings.reminderOn.value && app.repo.countSince(startOfDay) == 0) Reminder.notify(context)
            } finally {
                Reminder.sync(context)
                done.finish()
            }
        }
    }
}

/** Alarms are lost on reboot and drift on clock changes: set the next one again. */
class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> {
                Reminder.sync(context)
                app.voicejournal.review.WeeklyReview.sync(context)
                val done = goAsync()
                (context.applicationContext as JournalApp).scope.launch {
                    try {
                        // A new time zone moves the window: plan the rest of today again in local time.
                        if (intent.action == Intent.ACTION_TIMEZONE_CHANGED) app.voicejournal.checkin.CheckIns.replan(context)
                        else app.voicejournal.checkin.CheckIns.sync(context)
                    } finally { done.finish() }
                }
            }
        }
    }
}
