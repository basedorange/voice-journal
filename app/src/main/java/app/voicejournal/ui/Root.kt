package app.voicejournal.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.voicejournal.JournalApp
import app.voicejournal.review.WeeklyReview as Review
import app.voicejournal.audio.RecStatus
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Home : Screen
    data object Record : Screen
    data class Detail(val id: Long) : Screen
    data object Settings : Screen
    data object Mood : Screen
    /** The check-in form; [promptId] is the random prompt it answers, null for a manual one. */
    data class CheckIn(val promptId: Long?) : Screen
    data object CheckInPatterns : Screen
    /** The weekly review, opened at the week starting [monday] (an epoch day). */
    data class WeeklyReview(val monday: Long) : Screen
}

/** Saves the back stack as plain strings, e.g. ["home", "detail:12"]. */
private val ScreenStackSaver = Saver<SnapshotStateList<Screen>, ArrayList<String>>(
    save = { stack ->
        ArrayList(stack.mapNotNull {
            when (it) {
                Screen.Home -> "home"
                Screen.Settings -> "settings"
                Screen.Mood -> "mood"
                is Screen.Detail -> "detail:${it.id}"
                is Screen.CheckIn -> "checkin:${it.promptId ?: ""}"
                Screen.CheckInPatterns -> "patterns"
                is Screen.WeeklyReview -> "review:${it.monday}"
                Screen.Record -> null // shown from the recorder's state, not the stack
            }
        })
    },
    restore = { saved ->
        saved.mapNotNull {
            when {
                it == "home" -> Screen.Home
                it == "settings" -> Screen.Settings
                it == "mood" -> Screen.Mood
                it == "patterns" -> Screen.CheckInPatterns
                it.startsWith("checkin:") -> Screen.CheckIn(it.removePrefix("checkin:").toLongOrNull())
                it.startsWith("review:") -> it.removePrefix("review:").toLongOrNull()?.let(Screen::WeeklyReview)
                it.startsWith("detail:") -> it.removePrefix("detail:").toLongOrNull()?.let(Screen::Detail)
                else -> null
            }
        }.ifEmpty { listOf(Screen.Home) }.toMutableStateList()
    },
)

/** The back stack, saved across rotation, system dark-mode switches, and Android closing the app in the background. */
@Composable
fun rememberScreenStack(): SnapshotStateList<Screen> =
    rememberSaveable(saver = ScreenStackSaver) { mutableStateListOf<Screen>(Screen.Home) }

@Composable
fun JournalRoot(app: JournalApp, stack: SnapshotStateList<Screen>) {
    val rec by app.recorder.state.collectAsStateWithLifecycle()
    val name by app.settings.name.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var askName by remember { mutableStateOf(name.isBlank()) }

    fun push(s: Screen) { stack.add(s) }
    fun pop() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    var tab by rememberSaveable { mutableIntStateOf(0) }

    // A check-in prompt or the "Check in" shortcut was tapped: open the form on top.
    val request by app.checkInRequest.collectAsStateWithLifecycle()
    LaunchedEffect(request) {
        val r = request ?: return@LaunchedEffect
        app.checkInRequest.value = null
        stack.removeAll { it is Screen.CheckIn }
        push(Screen.CheckIn(r.promptId))
    }

    // The weekly-review notification was tapped: open that week on top.
    val review by app.reviewRequest.collectAsStateWithLifecycle()
    LaunchedEffect(review) {
        val monday = review ?: return@LaunchedEffect
        app.reviewRequest.value = null
        stack.removeAll { it is Screen.WeeklyReview }
        push(Screen.WeeklyReview(monday.toEpochDay()))
    }

    // The update notification was tapped: open Settings, where Updates is.
    val settingsAsked by app.settingsRequest.collectAsStateWithLifecycle()
    LaunchedEffect(settingsAsked) {
        if (!settingsAsked) return@LaunchedEffect
        app.settingsRequest.value = false
        if (stack.last() != Screen.Settings) push(Screen.Settings)
    }

    val context = LocalContext.current
    val activity = context as? Activity
    val permissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted[Manifest.permission.RECORD_AUDIO] == true) {
            runCatching { app.recorder.start() }.onFailure {
                Toast.makeText(context, "Couldn't start recording. Another app may be using the mic.", Toast.LENGTH_LONG).show()
            }
        } else if (activity != null &&
            !activity.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
        ) {
            // Denied for good (Android stops asking after two denials): only Settings can fix it.
            Toast.makeText(context, "Voice Journal needs microphone access to record. Allow it under Permissions.", Toast.LENGTH_LONG).show()
            context.startActivity(
                Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } else {
            Toast.makeText(context, "Recording needs microphone access. Tap Record to be asked again.", Toast.LENGTH_LONG).show()
        }
    }

    fun startRecording() = permissions.launch(
        arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
    )

    // The widget's Record button: start straight away, unless a recording is already going.
    val recordAsked by app.recordRequest.collectAsStateWithLifecycle()
    LaunchedEffect(recordAsked) {
        if (!recordAsked) return@LaunchedEffect
        app.recordRequest.value = false
        if (app.recorder.state.value.status == RecStatus.IDLE) startRecording()
    }

    // The recorder's state decides when the record screen shows, so it survives reopening the app.
    val current = if (rec.status != RecStatus.IDLE) Screen.Record else stack.last()
    BackHandler(enabled = stack.size > 1 && current != Screen.Record) { pop() }

    when (current) {
        Screen.Home -> HomeScreen(
            app = app,
            onRecord = { startRecording() },
            onType = {
                scope.launch {
                    val id = app.repo.createTypedEntry()
                    push(Screen.Detail(id))
                }
            },
            onOpen = { push(Screen.Detail(it)) },
            onSettings = { push(Screen.Settings) },
            onMood = { push(Screen.Mood) },
            tab = tab,
            onTab = { tab = it },
            onCheckIn = { push(Screen.CheckIn(null)) },
            onPatterns = { push(Screen.CheckInPatterns) },
        )
        Screen.Record -> RecordScreen(
            app = app,
            onSaved = { id -> push(Screen.Detail(id)) },
            onDiscarded = {},
        )
        // Delete and "entry is gone" can both ask to leave: only the first one pops.
        is Screen.Detail -> EntryScreen(app = app, id = current.id, onBack = { if (stack.last() == current) pop() })
        Screen.Settings -> SettingsScreen(app = app, onBack = { pop() })
        Screen.Mood -> MoodScreen(app = app, onBack = { pop() },
            onReview = { push(Screen.WeeklyReview(Review.defaultWeek().toEpochDay())) })
        is Screen.CheckIn -> CheckInScreen(app = app, promptId = current.promptId, onDone = {
            if (stack.last() == current) pop()
            tab = 1
        })
        Screen.CheckInPatterns -> CheckInPatternsScreen(app = app, onBack = { pop() })
        is Screen.WeeklyReview -> WeeklyReviewScreen(app = app, start = current.monday, onBack = { pop() })
    }

    if (askName) {
        var text by remember { mutableStateOf(name) }
        AlertDialog(
            onDismissRequest = { if (name.isNotBlank()) askName = false },
            title = { Text("What's your name?") },
            text = {
                Column {
                    Text("New entries get titled \"[Name] Journal Entry #1\". You can rename any entry.")
                    OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(enabled = text.isNotBlank(), onClick = {
                    app.settings.setName(text)
                    askName = false
                }) { Text("Save") }
            },
        )
    }
}
