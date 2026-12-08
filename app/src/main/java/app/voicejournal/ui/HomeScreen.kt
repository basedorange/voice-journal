@file:OptIn(ExperimentalMaterial3Api::class)

package app.voicejournal.ui

import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.IosShare
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import android.widget.Toast
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.voicejournal.JournalApp
import app.voicejournal.data.Entry
import app.voicejournal.data.Folder
import app.voicejournal.data.TranscriptStatus
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@Composable
fun HomeScreen(
    app: JournalApp,
    onRecord: () -> Unit,
    onType: () -> Unit,
    onOpen: (Long) -> Unit,
    onSettings: () -> Unit,
    onMood: () -> Unit,
    tab: Int,
    onTab: (Int) -> Unit,
    onCheckIn: () -> Unit,
    onPatterns: () -> Unit,
) {
    // Null until the database answers, so the empty state doesn't flash on launch.
    val loaded by app.repo.entries.collectAsStateWithLifecycle(initialValue = null)
    val all = loaded.orEmpty()
    val context = LocalContext.current
    val folders by app.repo.folders.collectAsStateWithLifecycle(initialValue = emptyList())
    val entryTags by app.repo.allEntryTags.collectAsStateWithLifecycle(initialValue = emptyList())
    val name by app.settings.name.collectAsStateWithLifecycle()
    val tagsByEntry = remember(entryTags) { entryTags.groupBy({ it.entryId }, { it.name }) }
    var folderFilter by rememberSaveable { mutableStateOf<Long?>(null) }
    // Drop the filter if its folder was deleted.
    if (folderFilter != null && folders.isNotEmpty() && folders.none { it.id == folderFilter }) folderFilter = null
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val terms = remember(query) { searchTerms(query) }
    val entries = remember(all, tagsByEntry, terms, folderFilter) {
        val inFolder = if (folderFilter == null) all else all.filter { it.folderId == folderFilter }
        if (terms.isEmpty()) inFolder else inFolder.filter { matches(it, tagsByEntry[it.id].orEmpty(), terms) }
    }
    var newFolder by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    // Search belongs to the journal tab.
    if (tab != 0 && searching) { searching = false; query = "" }
    var managing by remember { mutableStateOf<Folder?>(null) }
    var renaming by remember { mutableStateOf<Folder?>(null) }

    JournalBackground {
        // imePadding: while searching, the last results stay reachable above the keyboard.
        Column(Modifier.fillMaxSize().imePadding()) {
            Greeting(name, onSettings, onSearch = if (tab == 0) ({ searching = true }) else null)
            TabSwitch(tab, onTab)
            if (tab == 1) {
                CheckInsTab(app)
            } else {
            if (searching) {
                SearchBar(query, onQueryChange = { query = it }, onClose = { searching = false; query = "" })
                BackHandler { searching = false; query = "" }
            }
            FolderFilterRow(
                folders = folders, selected = folderFilter,
                onSelect = { folderFilter = it }, onNew = { newFolder = true }, onManage = { managing = it },
            )
            if (loaded == null) {
                Spacer(Modifier.weight(1f))
            } else if (entries.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(40.dp), contentAlignment = Alignment.Center) {
                    Text(
                        when {
                            terms.isNotEmpty() -> "No entries match \"${query.trim()}\"."
                            folderFilter == null -> "A quiet page.\nTap Record when you're ready to talk about today."
                            else -> "Nothing in this folder yet."
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(20.dp, 10.dp, 20.dp, 150.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(entries, key = { it.id }) { EntryCard(it, tagsByEntry[it.id].orEmpty(), terms) { onOpen(it.id) } }
                }
            }
            }
        }
        if (tab == 1) CheckInDock(onCheckIn, onExport = { exporting = true }, onPatterns = onPatterns, modifier = Modifier.align(Alignment.BottomCenter))
        else Dock(onRecord = onRecord, onType = onType, onMood = onMood, modifier = Modifier.align(Alignment.BottomCenter))
    }
    if (exporting) ExportDialog(app) { exporting = false }

    if (newFolder) NameDialog("New folder", "", onDismiss = { newFolder = false }) { folderName ->
        newFolder = false
        app.scope.launch { app.repo.createFolder(folderName) }
    }
    managing?.let { f ->
        AlertDialog(
            onDismissRequest = { managing = null },
            title = { Text(f.name) },
            text = { Text("Deleting a folder keeps its entries. They move to no folder.") },
            confirmButton = { TextButton(onClick = { managing = null; renaming = f }) { Text("Rename") } },
            dismissButton = {
                TextButton(onClick = {
                    managing = null; folderFilter = null
                    app.scope.launch { app.repo.deleteFolder(f.id) }
                }) { Text("Delete folder") }
            },
        )
    }
    renaming?.let { f ->
        NameDialog("Rename folder", f.name, onDismiss = { renaming = null }) { folderName ->
            renaming = null
            app.scope.launch {
                if (!app.repo.renameFolder(f.id, folderName)) withContext(Dispatchers.Main) {
                    Toast.makeText(context, "You already have a folder called \"$folderName\".", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}

@Composable
private fun Greeting(name: String, onSettings: () -> Unit, onSearch: (() -> Unit)?) {
    val hour = LocalTime.now().hour
    val part = when (hour) {
        in 5..11 -> "Good morning"
        in 12..17 -> "Good afternoon"
        else -> "Good evening"
    }
    // Re-read each time the app comes back, so the date isn't yesterday's after midnight.
    var resumes by remember { mutableStateOf(0) }
    LifecycleResumeEffect(Unit) { resumes++; onPauseOrDispose { } }
    val today = remember(resumes) { LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, MMMM d")) }
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(start = 24.dp, end = 18.dp, top = 18.dp, bottom = 14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                if (name.isBlank()) "$part." else "$part,\n$name",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(6.dp))
            Text(today, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (onSearch != null) {
            RoundIconButton(Icons.Outlined.Search, "Search entries", onSearch)
            Spacer(Modifier.width(8.dp))
        }
        RoundIconButton(Icons.Outlined.Settings, "Settings", onSettings)
    }
}

@Composable
private fun SearchBar(query: String, onQueryChange: (String) -> Unit, onClose: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    TextField(
        value = query, onValueChange = onQueryChange,
        placeholder = { Text("Search titles, transcripts, #tags") },
        singleLine = true,
        leadingIcon = { Icon(Icons.Outlined.Search, null, tint = c.onSurfaceVariant) },
        trailingIcon = {
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close search", tint = c.onSurfaceVariant) }
        },
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = c.surfaceContainer, unfocusedContainerColor = c.surfaceContainer,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp).focusRequester(focus),
    )
}

/** Lowercase words of the query; a leading # is dropped so "#work" finds the tag. */
private fun searchTerms(query: String): List<String> =
    query.lowercase().split(Regex("\\s+")).map { it.removePrefix("#") }.filter { it.isNotBlank() }

/** True when every term appears somewhere in the title, text or tags. */
private fun matches(e: Entry, tags: List<String>, terms: List<String>): Boolean {
    val haystack = buildString {
        append(e.title.lowercase()); append('\n')
        append(e.text.lowercase()); append('\n')
        tags.forEach { append(it); append('\n') }
    }
    return terms.all { it in haystack }
}

/** A short excerpt around the first match, so the card shows why it matched. */
private fun snippet(text: String, terms: List<String>): String {
    val lower = text.lowercase()
    // Lowercasing can change a string's length for a few characters, so clamp.
    val at = (terms.map { lower.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: return text).coerceAtMost(text.length)
    if (at < 60) return text
    val start = text.lastIndexOf(' ', at - 40).let { if (it < 0) at - 40 else it + 1 }
    return "…" + text.substring(start.coerceIn(0, text.length))
}

/** Bottom dock: write, a coral Record pill, and mood. Fades the list out beneath it. */
@Composable
private fun Dock(onRecord: () -> Unit, onType: () -> Unit, onMood: () -> Unit, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    Box(
        modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, c.background.copy(alpha = 0.92f), c.background)))
            .navigationBarsPadding()
            .padding(top = 36.dp, bottom = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton(Icons.Outlined.Edit, "Write an entry", onType, Modifier.softShadow(CircleShape, 8.dp),
                size = 56.dp, container = c.surfaceContainerLowest)
            BigRoundButton(Icons.Outlined.Mic, "Record", onRecord)
            RoundIconButton(Icons.Outlined.Insights, "Mood over time", onMood, Modifier.softShadow(CircleShape, 8.dp),
                size = 56.dp, container = c.surfaceContainerLowest)
        }
    }
}

@Composable
private fun EntryCard(e: Entry, tags: List<String>, terms: List<String>, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    Surface(
        onClick = onClick, shape = shape, color = c.surfaceContainerLowest,
        modifier = Modifier.fillMaxWidth().softShadow(shape),
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
            Text(e.title, style = MaterialTheme.typography.titleMedium, color = c.primary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (e.audioPath != null) {
                    Icon(Icons.Outlined.Mic, null, Modifier.size(14.dp), tint = c.onSurfaceVariant)
                    Spacer(Modifier.width(4.dp))
                    Text(formatDuration(e.durationMs) + "  ·  ", style = MaterialTheme.typography.labelMedium,
                        color = c.onSurfaceVariant)
                }
                Text(formatDate(e.createdAt), style = MaterialTheme.typography.labelMedium,
                    color = c.onSurfaceVariant, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                e.mood?.let { m ->
                    Box(
                        Modifier.clip(CircleShape).background(moodColor(m.toDouble())).padding(horizontal = 9.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("$m", style = MaterialTheme.typography.labelMedium, color = Color.White)
                    }
                }
            }
            val preview = when {
                e.text.isNotBlank() -> if (terms.isEmpty()) e.text else snippet(e.text, terms)
                e.transcriptStatus == TranscriptStatus.PENDING || e.transcriptStatus == TranscriptStatus.RUNNING -> "Transcribing…"
                e.transcriptStatus == TranscriptStatus.FAILED -> "Transcription failed. Open to retry."
                else -> null
            }
            preview?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    color = c.onSurfaceVariant)
            }
            if (tags.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    tags.take(4).forEach { TagBadge(it) }
                }
            }
        }
    }
}

@Composable
fun TagBadge(tag: String) {
    Text(
        "#$tag",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.secondary,
        maxLines = 1,
        modifier = Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/** Journal | Check-ins, as a soft segmented pill. */
@Composable
private fun TabSwitch(tab: Int, onTab: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp).clip(CircleShape)
            .background(c.surfaceContainer).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        listOf("Journal", "Check-ins").forEachIndexed { i, label ->
            val sel = tab == i
            Box(
                Modifier.weight(1f).clip(CircleShape)
                    .background(if (sel) c.surfaceContainerLowest else Color.Transparent)
                    .selectable(selected = sel, role = Role.Tab) { onTab(i) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = if (sel) c.primary else c.onSurfaceVariant)
            }
        }
    }
}

/** Check-ins dock: export, a coral Check in pill, and patterns. */
@Composable
private fun CheckInDock(onCheckIn: () -> Unit, onExport: () -> Unit, onPatterns: () -> Unit, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    Box(
        modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, c.background.copy(alpha = 0.92f), c.background)))
            .navigationBarsPadding()
            .padding(top = 36.dp, bottom = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton(Icons.Outlined.IosShare, "Export check-ins", onExport, Modifier.softShadow(CircleShape, 8.dp),
                size = 56.dp, container = c.surfaceContainerLowest)
            BigRoundButton(Icons.Outlined.FavoriteBorder, "Check in", onCheckIn)
            RoundIconButton(Icons.Outlined.Insights, "Check-in patterns", onPatterns, Modifier.softShadow(CircleShape, 8.dp),
                size = 56.dp, container = c.surfaceContainerLowest)
        }
    }
}

/** The main action in a dock: a big coral circle with its icon over a short label. */
@Composable
private fun BigRoundButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Surface(
        onClick = onClick, shape = CircleShape, color = c.tertiary, contentColor = c.onTertiary,
        modifier = Modifier.size(84.dp).softShadow(CircleShape, 14.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(icon, null, Modifier.size(28.dp))
            Spacer(Modifier.height(2.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}
