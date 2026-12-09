@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.voicejournal.ui

import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.voicejournal.JournalApp
import app.voicejournal.data.BackupState
import app.voicejournal.data.DarkMode
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.launch
import java.time.LocalDate
import app.voicejournal.data.ThemeChoice

@Composable
fun SettingsScreen(app: JournalApp, onBack: () -> Unit) {
    val name by app.settings.name.collectAsStateWithLifecycle()
    val theme by app.settings.theme.collectAsStateWithLifecycle()
    val dark by app.settings.darkMode.collectAsStateWithLifecycle()
    var editingName by remember { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme

    JournalBackground {
        Column(Modifier.fillMaxSize()) {
            BackHeader(onBack = onBack, title = "Settings")
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()
                    .padding(horizontal = 20.dp),
            ) {
                SectionLabel("You", Modifier.padding(start = 6.dp, top = 12.dp, bottom = 10.dp))
                Panel(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.clickable { editingName = true }.padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Your name", style = MaterialTheme.typography.titleMedium, color = c.primary)
                            Text(name.ifBlank { "Not set" } + "  ·  used in new entry titles",
                                style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                        }
                        Icon(Icons.Outlined.ChevronRight, null, tint = c.onSurfaceVariant)
                    }
                }

                SectionLabel("Colours", Modifier.padding(start = 6.dp, top = 26.dp, bottom = 10.dp))
                Panel(Modifier.fillMaxWidth()) {
                    FlowRow(
                        Modifier.fillMaxWidth().padding(vertical = 18.dp, horizontal = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        maxItemsInEachRow = 3,
                    ) {
                        ThemeChoice.entries.forEach { t ->
                            Swatch(t, selected = theme == t) { app.settings.setTheme(t) }
                        }
                    }
                }

                SectionLabel("Light or dark", Modifier.padding(start = 6.dp, top = 26.dp, bottom = 10.dp))
                Row(
                    Modifier.fillMaxWidth().clip(CircleShape).background(c.surfaceContainer).padding(5.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    DarkMode.entries.forEach { d ->
                        val sel = dark == d
                        Box(
                            Modifier.weight(1f).clip(CircleShape)
                                .background(if (sel) c.surfaceContainerLowest else Color.Transparent)
                                .selectable(selected = sel, role = Role.RadioButton) { app.settings.setDarkMode(d) }
                                .padding(vertical = 11.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(d.label, style = MaterialTheme.typography.labelLarge,
                                color = if (sel) c.primary else c.onSurfaceVariant)
                        }
                    }
                }
                Text(
                    "Light is Paper & tide. Dark is Night tide.",
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                    modifier = Modifier.padding(start = 6.dp, top = 10.dp),
                )
                TranscriptionPanel(app)
                PrivacyAndReminderPanel(app)
                CheckInSettingsPanel(app)
                WeeklyReviewSettingsPanel(app)
                SectionLabel("Backup", Modifier.padding(start = 6.dp, top = 26.dp, bottom = 10.dp))
                BackupPanel(app)
                UpdatePanel(app)
                Spacer(Modifier.height(40.dp))
            }
        }
    }

    if (editingName) NameDialog("Your name", name, onDismiss = { editingName = false }) {
        app.settings.setName(it); editingName = false
    }
}

/** A round two-tone swatch: the palette's ink on the left, its accent on the right. */
@Composable
private fun Swatch(choice: ThemeChoice, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val p = choice.palette()
    Column(
        Modifier.width(96.dp).clip(MaterialTheme.shapes.medium)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val ring = if (selected) BorderStroke(3.dp, c.primary) else BorderStroke(1.dp, c.outlineVariant)
        Box(
            Modifier.size(62.dp).border(ring, CircleShape).padding(6.dp).clip(CircleShape)
                .background(
                    if (p != null) Brush.horizontalGradient(0.5f to p.ink, 0.5f to p.accent)
                    else Brush.linearGradient(listOf(c.primaryContainer, c.tertiaryContainer))
                ),
            contentAlignment = Alignment.Center,
        ) {
            when {
                selected -> Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(24.dp))
                p == null -> Icon(Icons.Outlined.Wallpaper, null, tint = c.onPrimaryContainer, modifier = Modifier.size(22.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(choice.label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
            color = if (selected) c.primary else c.onSurfaceVariant)
    }
}

/**
 * Backup goes through Android's file picker, so the user can choose Google Drive
 * (or anywhere else) without the app needing a Google sign-in.
 */
@Composable
private fun BackupPanel(app: JournalApp) {
    val c = MaterialTheme.colorScheme
    val state by app.backup.state.collectAsStateWithLifecycle()
    val last by app.backup.lastBackupAt.collectAsStateWithLifecycle()
    var confirmRestore by remember { mutableStateOf(false) }
    val busy = state is BackupState.Working

    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri?.let { app.scope.launch { app.backup.backUp(it) } }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        // Restored recordings without a transcript get transcribed straight away.
        uri?.let { app.scope.launch { app.backup.restore(it); app.transcribePending() } }
    }

    Panel(Modifier.fillMaxWidth()) {
        Column {
            BackupRow(
                icon = Icons.Outlined.CloudUpload,
                title = "Back up to Google Drive",
                subtitle = if (last == 0L) "Never backed up. Pick Drive in the next screen."
                else "Last backup ${formatDate(last)}",
                enabled = !busy,
            ) {
                app.backup.clearStatus()
                create.launch("VoiceJournal-backup-${LocalDate.now()}.zip")
            }
            HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = c.outlineVariant.copy(alpha = 0.5f))
            BackupRow(
                icon = Icons.Outlined.CloudDownload,
                title = "Restore from a backup",
                subtitle = "Adds entries from a backup. Nothing on this phone is deleted.",
                enabled = !busy,
            ) { confirmRestore = true }
        }
    }

    when (val s = state) {
        is BackupState.Working -> Row(
            Modifier.padding(start = 6.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text(s.message, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
        is BackupState.Done -> Text(s.message, style = MaterialTheme.typography.bodySmall, color = c.primary,
            modifier = Modifier.padding(start = 6.dp, top = 12.dp))
        is BackupState.Failed -> Text(s.message, style = MaterialTheme.typography.bodySmall, color = c.error,
            modifier = Modifier.padding(start = 6.dp, top = 12.dp))
        BackupState.Idle -> Text(
            "Backups include your recordings, transcripts, moods, folders, tags and check-ins.",
            style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
            modifier = Modifier.padding(start = 6.dp, top = 10.dp),
        )
    }

    if (confirmRestore) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            title = { Text("Restore from a backup?") },
            text = { Text("Choose a VoiceJournal-backup .zip. Its entries are added to the ones already here; anything already on this phone stays as it is.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRestore = false
                    app.backup.clearStatus()
                    open.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed"))
                }) { Text("Choose backup") }
            },
            dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun BackupRow(icon: ImageVector, title: String, subtitle: String, enabled: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (enabled) c.primary else c.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (enabled) c.primary else c.onSurfaceVariant)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        }
        Icon(Icons.Outlined.ChevronRight, null, tint = c.onSurfaceVariant)
    }
}
