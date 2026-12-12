package app.voicejournal

import android.content.Intent
import android.os.Build
import app.voicejournal.checkin.CheckIns
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.voicejournal.lock.AppLock
import app.voicejournal.review.WeeklyReview
import app.voicejournal.widget.QuickWidget
import app.voicejournal.update.UpdateNotifier
import kotlinx.coroutines.launch
import java.time.LocalDate
import app.voicejournal.ui.JournalRoot
import app.voicejournal.ui.JournalTheme
import app.voicejournal.ui.LockScreen
import app.voicejournal.ui.rememberScreenStack

// FragmentActivity (a ComponentActivity) because the fingerprint prompt needs it.
class MainActivity : FragmentActivity() {
    private val app get() = application as JournalApp
    private var locked by mutableStateOf(false)
    /** A prompt is on screen; don't stack a second one. */
    private var authenticating = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Whether the journal is unlocked lives in the app object, not in saved
        // state: when Android closes the app in the background and restores it
        // later, saved state would bring it back already unlocked.
        locked = app.settings.lockOn.value && !app.unlocked
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            val theme by app.settings.theme.collectAsStateWithLifecycle()
            val dark by app.settings.darkMode.collectAsStateWithLifecycle()
            val lockOn by app.settings.lockOn.collectAsStateWithLifecycle()
            // Kept above the lock screen so unlocking returns to the same place.
            val stack = rememberScreenStack()
            // Keep the journal out of the recent-apps preview while the lock is on.
            LaunchedEffect(lockOn) {
                if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!lockOn)
            }
            JournalTheme(theme, dark) {
                if (locked && lockOn) LockScreen(onUnlock = ::unlock) else JournalRoot(app, stack)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** A check-in notification or the "Check in" shortcut opens the check-in form. */
    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        // The widget's Record button, the Record shortcut, or the weekly-review notification.
        // Each is handled once: rotating the screen must not repeat it.
        when (intent.action) {
            QuickWidget.ACTION_RECORD -> {
                app.recordRequest.value = true
                intent.action = Intent.ACTION_MAIN
                return
            }
            UpdateNotifier.ACTION_OPEN_UPDATES -> {
                app.settingsRequest.value = true
                intent.action = Intent.ACTION_MAIN
                return
            }
            WeeklyReview.ACTION_OPEN -> {
                val week = intent.getLongExtra(WeeklyReview.EXTRA_WEEK, WeeklyReview.defaultWeek().toEpochDay())
                app.reviewRequest.value = LocalDate.ofEpochDay(week)
                intent.action = Intent.ACTION_MAIN
                return
            }
        }
        if (intent.action != CheckIns.ACTION_CHECK_IN) return
        val prompt = intent.getLongExtra(CheckIns.EXTRA_PROMPT, -1L).takeIf { it > 0 }
        app.checkInRequest.value = CheckInRequest(prompt)
        // Handled once: rotating the screen must not open the form again.
        intent.action = Intent.ACTION_MAIN
    }

    override fun onStart() {
        super.onStart()
        app.scope.launch { UpdateNotifier.checkOnOpen(app) }
        app.keepTranscribing()
        if (app.settings.lockOn.value && app.backgroundedAt > 0 &&
            SystemClock.elapsedRealtime() - app.backgroundedAt > AppLock.RELOCK_AFTER_MS
        ) {
            app.unlocked = false
            locked = true
        }
        app.backgroundedAt = 0
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            app.backgroundedAt = SystemClock.elapsedRealtime()
            // Android cancels a prompt when the app leaves the screen. If that
            // cancel is never reported, the Unlock button must still work.
            authenticating = false
        }
    }

    private fun unlock() {
        if (authenticating) return
        if (!AppLock.available(this)) {
            // Screen lock was removed from the phone: the app lock can't work, so drop it.
            app.settings.setLock(false)
            app.unlocked = true
            locked = false
            return
        }
        authenticating = true
        AppLock.authenticate(
            this,
            onError = { authenticating = false },
        ) {
            authenticating = false
            app.unlocked = true
            locked = false
        }
    }
}
