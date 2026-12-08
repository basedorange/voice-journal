package app.voicejournal.update

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.voicejournal.JournalApp
import app.voicejournal.MainActivity
import app.voicejournal.R
import java.util.concurrent.TimeUnit

/**
 * Tells the user when a newer build is out: checks the public release every
 * 6 hours (when online) and whenever the app opens (at most hourly), and posts
 * one notification per new build. Tapping it opens Settings at Updates.
 */
object UpdateNotifier {
    const val ACTION_OPEN_UPDATES = "app.voicejournal.OPEN_UPDATES"
    private const val CHANNEL = "updates"
    private const val NOTIFICATION_ID = 5
    private const val WORK = "update-check"
    private const val ON_OPEN_GAP_MS = 60 * 60_000L

    /** Starts or stops the background check to match the setting. */
    fun sync(context: Context) {
        val app = context.applicationContext as JournalApp
        val wm = WorkManager.getInstance(context)
        if (!app.settings.updateNotifyOn.value) {
            wm.cancelUniqueWork(WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** App came to the screen: check quietly if the last check was over an hour ago. */
    suspend fun checkOnOpen(app: JournalApp) {
        val now = System.currentTimeMillis()
        if (now - app.settings.lastUpdateCheck < ON_OPEN_GAP_MS) return
        runCatching { checkAndNotify(app) }
    }

    /** Throws if GitHub can't be reached, so the worker can retry later. */
    suspend fun checkAndNotify(app: JournalApp) {
        val (build, url) = Updater.latest()
        app.settings.lastUpdateCheck = System.currentTimeMillis()
        if (build <= Updater.currentBuild) return
        Updater.offer(build, url)
        if (!app.settings.updateNotifyOn.value || build <= app.settings.notifiedBuild) return
        if (notify(app, build)) app.settings.notifiedBuild = build
    }

    fun openIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN_UPDATES)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    private fun notify(context: Context, build: Int): Boolean {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "App updates", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, 51, openIntent(context),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Voice Journal update ready")
            .setContentText("Build $build is out. Tap to install; your entries stay.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        nm.notify(NOTIFICATION_ID, n)
        return true
    }
}

class UpdateCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        UpdateNotifier.checkAndNotify(applicationContext as JournalApp)
        Result.success()
    } catch (t: Throwable) {
        Result.retry()
    }
}
