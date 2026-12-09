@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.voicejournal.ui

import android.app.Activity
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import android.media.MediaPlayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.voicejournal.JournalApp
import app.voicejournal.data.Entry
import app.voicejournal.data.TranscriptStatus
import app.voicejournal.transcribe.TagSuggester
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun EntryScreen(app: JournalApp, id: Long, onBack: () -> Unit) {
    // The flows are remembered: Room hands out a new one per call, which restarted
    // the database query on every keystroke.
    val loaded by remember(id) { app.repo.entry(id).map { Loaded(it) } }.collectAsStateWithLifecycle(initialValue = null)
    val entry = loaded?.entry
    // The entry no longer exists (e.g. an empty one cleaned up while the app was away): leave.
    LaunchedEffect(loaded) { if (loaded != null && loaded?.entry == null) onBack() }
    val statuses by app.transcribeStatus.collectAsStateWithLifecycle()
    val liveDrafts by app.liveDrafts.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val activity = LocalContext.current as? Activity
    var confirmDelete by remember { mutableStateOf(false) }

    // Local edit buffers. Only fields the user actually changed get written, each
    // with its own narrow update, so a save can't undo the transcriber's write.
    var title by remember(id) { mutableStateOf<String?>(null) }
    var text by remember(id) { mutableStateOf<String?>(null) }
    var titleDirty by remember(id) { mutableStateOf(false) }
    var textDirty by remember(id) { mutableStateOf(false) }
    val folders by app.repo.folders.collectAsStateWithLifecycle(initialValue = emptyList())
    val tags by remember(id) { app.repo.entryTags(id) }.collectAsStateWithLifecycle(initialValue = emptyList())
    var suggestions by remember(id) { mutableStateOf<List<String>>(emptyList()) }
    var suggesting by remember(id) { mutableStateOf(false) }
    /** The last tap on Suggest found nothing, so say so instead of looking broken. */
    var noIdeas by remember(id) { mutableStateOf(false) }
    var suggestRequest by remember(id) { mutableIntStateOf(0) }
    val e = entry
    val transcribing = e != null &&
        (e.transcriptStatus == TranscriptStatus.PENDING || e.transcriptStatus == TranscriptStatus.RUNNING)
    // Follow the stored title too (a save from before a rotation can land after the
    // screen reloads). Compared trimmed, so a trailing space isn't eaten mid-typing.
    LaunchedEffect(e?.id, e?.title) { if (e != null && !titleDirty && title?.trim() != e.title) title = e.title }
    // Follow the stored text (e.g. when the transcript lands) unless the user has unsaved edits.
    LaunchedEffect(e?.id, e?.text) { if (e != null && !textDirty) text = e.text }

    /**
     * Writes pending edits. Flags are read and cleared here on the main thread, so a
     * keystroke during the write marks the buffer dirty again instead of being lost.
     * Returns the write's job so callers can run something after it.
     */
    fun save(): Job {
        val t = title?.takeIf { titleDirty }
        val x = text?.takeIf { textDirty }
        titleDirty = false
        textDirty = false
        return app.scope.launch {
            if (t != null && t.isNotBlank()) app.repo.updateTitle(id, t.trim())
            if (x != null) app.repo.updateText(id, x)
        }
    }
    LaunchedEffect(title, text) { delay(700); save() }
    // Leaving the app: don't wait for the pause in typing.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { save() }

    // Suggest tags once the transcript lands (and whenever the user taps Suggest).
    val transcriptDone = e?.transcriptStatus == TranscriptStatus.DONE
    LaunchedEffect(id, transcriptDone, suggestRequest) {
        val cur = e ?: return@LaunchedEffect
        // Ask the database, not `tags`: that starts as an empty list before it loads,
        // which made this run (and call the model) on every open.
        val body = text ?: cur.text
        if (body.isBlank()) return@LaunchedEffect
        // On its own, only once per entry: every run wakes the on-device model.
        if (suggestRequest == 0 && !(transcriptDone && app.repo.entryTags(id).first().isEmpty() &&
                app.settings.claimTagSuggestion(id))
        ) return@LaunchedEffect
        suggesting = true
        noIdeas = false
        try {
            suggestions = runCatching {
                TagSuggester.suggest(body, app.repo.tagNames(), app.repo.entryTags(id).first().toSet())
            }.getOrDefault(emptyList())
            noIdeas = suggestRequest > 0 && suggestions.isEmpty()
        } finally {
            suggesting = false
        }
    }
    DisposableEffect(id) {
        onDispose {
            val pending = save()
            // On rotation or a theme switch the screen comes straight back: keep the entry.
            if (activity?.isChangingConfigurations != true) {
                app.scope.launch { pending.join(); app.repo.deleteIfBlankTyped(id) }
            }
        }
    }

    JournalBackground {
        Column(Modifier.fillMaxSize()) {
            BackHeader(onBack = onBack) {
                RoundIconButton(Icons.Outlined.Delete, "Delete", { confirmDelete = true }, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (e == null) return@Column
            val c = MaterialTheme.colorScheme
            val folderName = folders.firstOrNull { it.id == e.folderId }?.name
            Column(
                Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding()
                    .padding(horizontal = 20.dp),
            ) {
                BasicTextField(
                    value = title ?: e.title,
                    onValueChange = { title = it.replace("\n", " "); titleDirty = true },
                    textStyle = MaterialTheme.typography.headlineSmall.copy(color = c.primary),
                    cursorBrush = SolidColor(c.tertiary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                )
                Text(
                    formatDate(e.createdAt) + (folderName?.let { "  ·  $it" } ?: ""),
                    style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )

                e.audioPath?.let {
                    Spacer(Modifier.height(18.dp))
                    Player(it, e.durationMs)
                }

                TranscriptBanner(e, statuses[e.id]) { app.transcribe(e.id) }

                SectionLabel("Mood", Modifier.padding(start = 6.dp, top = 24.dp, bottom = 10.dp))
                MoodPicker(e.mood) { m -> app.scope.launch { app.repo.setMood(id, m) } }

                SectionLabel(if (e.audioPath != null) "Transcript" else "Entry", Modifier.padding(start = 6.dp, top = 22.dp, bottom = 10.dp))
                Panel(Modifier.fillMaxWidth()) {
                    BasicTextField(
                        value = text ?: e.text,
                        onValueChange = { text = it; textDirty = true },
                        // Locked while transcribing so the incoming transcript can't clash with edits.
                        readOnly = transcribing,
                        textStyle = ReadingStyle.copy(color = c.onSurface),
                        cursorBrush = SolidColor(c.tertiary),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 220.dp).padding(20.dp),
                        decorationBox = { inner ->
                            Box {
                                val draft = liveDrafts[e.id]?.takeIf { transcribing }
                                if ((text ?: e.text).isEmpty()) {
                                    Text(
                                        when {
                                            // Heard live while recording; replaced once the full pass lands.
                                            draft != null -> draft
                                            e.audioPath != null -> "The transcript will appear here."
                                            else -> "Write about today…"
                                        },
                                        style = ReadingStyle, color = c.onSurfaceVariant.copy(alpha = 0.7f),
                                    )
                                }
                                inner()
                            }
                        },
                    )
                }

                SectionLabel("Folder", Modifier.padding(start = 6.dp, top = 22.dp, bottom = 10.dp))
                FolderPicker(
                    folders = folders,
                    selectedId = e.folderId,
                    onPick = { f -> app.scope.launch { app.repo.setFolder(id, f) } },
                    onCreate = { name ->
                        app.scope.launch { app.repo.createFolder(name)?.let { app.repo.setFolder(id, it) } }
                    },
                )

                SectionLabel("Tags", Modifier.padding(start = 6.dp, top = 22.dp, bottom = 10.dp))
                TagEditor(
                    tags = tags,
                    suggestions = suggestions.filter { it !in tags },
                    suggesting = suggesting,
                    noIdeas = noIdeas,
                    onAdd = { t -> app.scope.launch { app.repo.addTag(id, t) } },
                    onRemove = { t -> app.scope.launch { app.repo.removeTag(id, t) } },
                    onSuggest = if ((text ?: e.text).isNotBlank()) { { suggestRequest++ } } else null,
                )
                Spacer(Modifier.height(40.dp))
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this entry?") },
            text = { Text("The recording and transcript will be gone for good.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    val cur = entry ?: return@TextButton
                    titleDirty = false; textDirty = false // stop the pending save
                    scope.launch { app.repo.delete(cur); onBack() }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

/** Wraps the database's answer so "not loaded yet" and "no such entry" differ. */
private class Loaded(val entry: Entry?)

@Composable
private fun TranscriptBanner(e: Entry, liveStatus: String?, onRetry: () -> Unit) {
    val c = MaterialTheme.colorScheme
    when (e.transcriptStatus) {
        TranscriptStatus.PENDING, TranscriptStatus.RUNNING -> Row(
            Modifier.padding(start = 6.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = c.tertiary)
            Spacer(Modifier.width(10.dp))
            Text(liveStatus ?: "Waiting to transcribe…", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        }
        TranscriptStatus.FAILED -> Panel(Modifier.fillMaxWidth().padding(top = 16.dp)) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
                Text("Transcription failed", style = MaterialTheme.typography.titleSmall, color = c.secondary)
                Text(e.transcriptError ?: "Unknown error", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                TextButton(onClick = onRetry) { Text("Try again") }
            }
        }
        else -> Unit
    }
}

@Composable
private fun Player(path: String, durationMs: Long) {
    // A missing or damaged file must not crash the screen; the transcript stays usable.
    val player = remember(path) {
        val p = MediaPlayer()
        runCatching { p.setDataSource(path); p.prepare() }
            .map { p }
            .getOrElse { p.release(); null }
    }
    if (player == null) {
        Panel(Modifier.fillMaxWidth()) {
            Text("This recording can't be played. The file is missing or damaged.",
                Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    var playing by remember { mutableStateOf(false) }
    var pos by remember { mutableFloatStateOf(0f) }
    val total = player.duration.takeIf { it > 0 }?.toLong() ?: durationMs
    DisposableEffect(player) {
        player.setOnCompletionListener { playing = false; pos = 0f; it.seekTo(0) }
        onDispose { player.release() }
    }
    // No playback behind the lock screen or another app: there'd be no way to stop it.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (playing) { runCatching { player.pause() }; playing = false }
    }
    LaunchedEffect(playing) {
        while (playing) { pos = player.currentPosition.toFloat(); delay(200) }
    }
    val c = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape, color = c.surfaceContainerLowest,
        modifier = Modifier.fillMaxWidth().softShadow(CircleShape),
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton(
                if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                if (playing) "Pause" else "Play",
                {
                    if (playing) player.pause() else player.start()
                    playing = !playing
                },
                size = 46.dp, container = c.primary, tint = c.onPrimary,
            )
            Slider(
                value = pos.coerceIn(0f, total.toFloat()),
                onValueChange = { pos = it; player.seekTo(it.toInt()) },
                valueRange = 0f..total.toFloat().coerceAtLeast(1f),
                colors = SliderDefaults.colors(
                    thumbColor = c.primary, activeTrackColor = c.primary,
                    inactiveTrackColor = c.surfaceContainerHighest,
                ),
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
            )
            Text(
                if (playing || pos > 0f) formatDuration(pos.toLong()) else formatDuration(total),
                style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant,
                modifier = Modifier.padding(end = 12.dp),
            )
        }
    }
}
