package app.voicejournal.transcribe

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import app.voicejournal.JournalApp
import app.voicejournal.R
import app.voicejournal.reminder.Reminder
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Keeps the app running while entries are transcribed, so a long entry finishes
 * after the user leaves the app or turns the screen off. Without it Android
 * freezes the app in the background, and a Whisper pass over a long entry
 * (several minutes of work) never got to the end. The JournalApp queue does the
 * work; this service only holds the process and the CPU awake, and stops itself
 * when the queue is empty.
 */
class TranscriptionService : Service() {
    private val app get() = application as JournalApp
    private var wakeLock: PowerManager.WakeLock? = null
    private var watcher: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Must reach the foreground within seconds of startForegroundService, even if
        // the queue has already emptied; it then stops straight away.
        startForeground(ID, notification(null), type())
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "VoiceJournal:transcribe")
                .apply { acquire(MAX_HOLD_MS) }
        }
        if (watcher == null) {
            val nm = getSystemService(NotificationManager::class.java)
            watcher = app.scope.launch {
                app.transcribeQueue.combine(app.transcribeStatus) { n, s -> n to s.values.firstOrNull() }
                    .distinctUntilChanged()
                    .collect { (n, status) ->
                        if (n == 0) stopSelf()
                        else nm.notify(ID, notification(status, n))
                    }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        watcher?.cancel()
        watcher = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        super.onDestroy()
    }

    /** Android 15+ has a type for exactly this work; older versions call it data sync. */
    private fun type() =
        if (Build.VERSION.SDK_INT >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
        else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC

    private fun notification(status: String?, queued: Int = 1): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Transcribing", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Reminder.openAppIntent(this),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, CHANNEL)
            .setContentTitle(if (queued > 1) "Transcribing $queued entries" else "Transcribing journal entry")
            .setContentText(status ?: "Starting…")
            .setSmallIcon(R.drawable.ic_mic)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    companion object {
        private const val TAG = "TranscriptionService"
        private const val CHANNEL = "transcribing"
        private const val ID = 2
        /** Safety cap on the wake lock; the queue's own time limits end work well before this. */
        private const val MAX_HOLD_MS = 3 * 60 * 60_000L

        /**
         * Starts the service if it isn't running. Android refuses this while the app
         * is in the background (e.g. woken by a reminder); the work then still runs
         * as far as Android lets it, and the next time the app opens this is called again.
         */
        fun start(context: Context) {
            runCatching {
                context.startForegroundService(Intent(context, TranscriptionService::class.java))
            }.onFailure { Log.i(TAG, "Not started now: ${it.message}") }
        }
    }
}
