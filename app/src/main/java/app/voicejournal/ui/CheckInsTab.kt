@file:OptIn(ExperimentalLayoutApi::class)

package app.voicejournal.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings as AndroidSettings
import androidx.lifecycle.compose.LifecycleResumeEffect
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.KeyboardCapitalization
import app.voicejournal.data.FeelingWheel
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.voicejournal.JournalApp
import app.voicejournal.checkin.CheckInExport
import app.voicejournal.checkin.CheckIns
import app.voicejournal.data.CheckIn
import app.voicejournal.data.CheckInSource
import app.voicejournal.data.PromptStatus
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

fun CheckIn.day(): LocalDate = Instant.ofEpochMilli(createdAt).atZone(ZoneId.systemDefault()).toLocalDate()
fun CheckIn.clock(): String =
    Instant.ofEpochMilli(createdAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("h:mm a"))

fun dayLabel(day: LocalDate, today: LocalDate = LocalDate.now()): String = when (day) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> day.format(DateTimeFormatter.ofPattern(if (day.year == today.year) "EEEE d MMMM" else "EEEE d MMMM yyyy"))
}

/** The Check-ins tab: today's status, then every check-in grouped by day, newest first. */
@Composable
fun CheckInsTab(app: JournalApp, modifier: Modifier = Modifier) {
    val loaded by app.db.checkIns().observeAll().collectAsStateWithLifecycle(initialValue = null)
    val all = loaded.orEmpty()
    val byDay = remember(all) { all.groupBy { it.day() } }
    var open by remember { mutableStateOf<CheckIn?>(null) }

    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp, 6.dp, 20.dp, 150.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { CheckInStatus(app) }
        if (loaded != null && all.isEmpty()) {
            item {
                Text(
                    "No check-ins yet.\nTap Check in whenever you notice something, or wait for a random prompt.",
                    style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 40.dp, start = 20.dp, end = 20.dp),
                )
            }
        }
        byDay.forEach { (day, dayItems) ->
            item(key = "day-$day") { DayStrip(day, dayItems) }
            items(dayItems, key = { it.id }) { CheckInRow(it) { open = it } }
        }
    }
    open?.let { CheckInDetailDialog(app, it) { open = null } }
}

/** A day's heading with its feelings as coloured words, the per-day view of check-ins. */
@Composable
fun DayStrip(day: LocalDate, items: List<CheckIn>) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.padding(start = 6.dp, top = 16.dp, bottom = 2.dp)) {
        SectionLabel(dayLabel(day))
        Spacer(Modifier.height(8.dp))
        FeelingChips(items.sortedBy { it.createdAt })
    }
}

/** Small chips, one per check-in, coloured by its core feeling. */
@Composable
fun FeelingChips(items: List<CheckIn>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { ci ->
            val color = feelingColor(ci.core) ?: MaterialTheme.colorScheme.surfaceContainerHigh
            Text(
                ci.feeling.lowercase(),
                style = MaterialTheme.typography.labelMedium,
                color = WheelInk,
                maxLines = 1,
                modifier = Modifier.clip(CircleShape).background(color.copy(alpha = 0.85f))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
fun CheckInRow(ci: CheckIn, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    Surface(onClick = onClick, shape = shape, color = c.surfaceContainerLowest, modifier = Modifier.fillMaxWidth().softShadow(shape, 6.dp)) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).clip(CircleShape).background(feelingColor(ci.core) ?: c.outlineVariant))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(ci.feeling, style = MaterialTheme.typography.titleMedium, color = c.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(ci.clock() + if (ci.source == CheckInSource.PROMPT) "" else "  ·  manual",
                        style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                }
                val detail = listOf(ci.body, ci.context).filter { it.isNotBlank() }.joinToString("  ·  ")
                if (detail.isNotEmpty()) {
                    Text(detail, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            IntensityBadge(ci.intensity)
        }
    }
}

/** Intensity as a round badge. 6 and up is filled, so the strong moments stand out. */
@Composable
fun IntensityBadge(i: Int) {
    val strong = i >= 6
    val color = intensityColor(i)
    Box(
        Modifier.size(34.dp).clip(CircleShape).background(if (strong) color else color.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        Text("$i", style = MaterialTheme.typography.labelLarge, color = if (strong) Color.White else color)
    }
}

@Composable
fun CheckInDetailDialog(app: JournalApp, ci: CheckIn, onDismiss: () -> Unit) {
    // The row as last saved here, so a fix shows at once without reopening.
    var shown by remember(ci.id) { mutableStateOf(ci) }
    var editing by remember(ci.id) { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    if (editing) {
        CheckInEditDialog(shown, onCancel = { editing = false }) { fixed ->
            shown = fixed
            editing = false
            app.scope.launch {
                app.db.checkIns().updateText(
                    fixed.id, fixed.feeling, fixed.core, fixed.middle, fixed.outer, fixed.body, fixed.context,
                )
            }
        }
        return
    }
    val ci = shown
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(ci.feeling, Modifier.weight(1f))
                TextButton(onClick = { editing = true }) { Text("Edit") }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val path = listOfNotNull(ci.core, ci.middle, ci.outer)
                if (path.size > 1) Text(path.joinToString("  ›  "))
                Text("${dayLabel(ci.day())}, ${ci.clock()}  ·  ${if (ci.source == CheckInSource.PROMPT) "prompted" else "manual"}")
                Text("Intensity ${ci.intensity} of 10")
                if (ci.body.isNotBlank()) Text("Body: ${ci.body}")
                if (ci.context.isNotBlank()) Text(ci.context)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton = {
            if (confirmDelete) TextButton(onClick = {
                onDismiss(); app.scope.launch { app.db.checkIns().delete(ci) }
            }) { Text("Tap again to delete", color = MaterialTheme.colorScheme.error) }
            else TextButton(onClick = { confirmDelete = true }) { Text("Delete") }
        },
    )
}

/**
 * Fix typos in a saved check-in: the context note, the body places, and a typed
 * feeling word. A word picked from the wheel is already spelled right, so it stays.
 * A typed word that now matches the wheel takes its place there.
 */
@Composable
private fun CheckInEditDialog(ci: CheckIn, onCancel: () -> Unit, onSave: (CheckIn) -> Unit) {
    val typedWord = ci.core == null
    var feeling by remember(ci.id) { mutableStateOf(ci.feeling) }
    var body by remember(ci.id) { mutableStateOf(ci.body) }
    var note by remember(ci.id) { mutableStateOf(ci.context) }
    val ok = feeling.isNotBlank()
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Edit check-in") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (typedWord) {
                    OutlinedTextField(
                        value = feeling, onValueChange = { feeling = it.take(40) },
                        label = { Text("Feeling") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    value = body, onValueChange = { body = it.take(200) },
                    label = { Text("Body") }, placeholder = { Text("e.g. jaw, chest") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = note, onValueChange = { note = it.take(300) },
                    label = { Text("Context") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = ok, onClick = {
                var fixed = ci.copy(
                    body = body.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }.joinToString(", "),
                    context = note.trim(),
                )
                if (typedWord) {
                    val w = feeling.trim()
                    val found = FeelingWheel.locate(w)
                    fixed = if (found != null) fixed.copy(
                        feeling = found.third ?: found.second ?: found.first,
                        core = found.first, middle = found.second, outer = found.third,
                    ) else fixed.copy(feeling = w.replaceFirstChar { it.uppercase() })
                }
                onSave(fixed)
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

/** Top of the tab: whether random prompts are on, today's count, and Pause for today. */
@Composable
private fun CheckInStatus(app: JournalApp) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val on by app.settings.checkInsOn.collectAsStateWithLifecycle()
    val paused by app.settings.checkInPausedDay.collectAsStateWithLifecycle()
    val prompts by app.db.checkIns().observePrompts().collectAsStateWithLifecycle(initialValue = emptyList())
    val today = LocalDate.now()
    val zone = ZoneId.systemDefault()
    val from = today.atStartOfDay(zone).toInstant().toEpochMilli()
    val to = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val todays = prompts.filter { it.scheduledAt in from until to }
    val sent = todays.count { it.status != PromptStatus.SCHEDULED }
    val answered = todays.count { it.status == PromptStatus.ANSWERED }
    val left = todays.count { it.status == PromptStatus.SCHEDULED }
    val pausedToday = paused == today.toEpochDay()
    fun allowed() = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED &&
        context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    // Checked again each time the app comes back, e.g. from the phone's notification settings.
    var notificationsOk by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) { notificationsOk = allowed(); onPauseOrDispose { } }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsOk = allowed()
        if (granted) { if (!on) turnOnCheckIns(app, context) }
        else {
            Toast.makeText(context, "Allow notifications for Voice Journal to get check-in prompts.", Toast.LENGTH_LONG).show()
            // Android stops asking after two refusals; only its settings page can allow them then.
            openNotificationSettings(context)
        }
    }

    Panel(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        !on -> "Random check-ins are off"
                        !notificationsOk -> "Prompts can't reach you"
                        pausedToday -> "Paused for today"
                        else -> "Random check-ins today"
                    },
                    style = MaterialTheme.typography.titleMedium, color = c.primary,
                )
                Text(
                    when {
                        !on -> "${app.settings.checkInCount.value} gentle prompts a day at random times."
                        !notificationsOk -> "Notifications for Voice Journal are off, so random prompts stay silent."
                        pausedToday -> "$answered answered. Prompts start again tomorrow."
                        else -> "$answered of $sent answered" + if (left > 0) "  ·  $left still to come" else ""
                    },
                    style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(10.dp))
            when {
                !on -> Pill("Turn on", selected = true, onClick = {
                    if (allowed()) turnOnCheckIns(app, context) else permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                })
                !notificationsOk -> Pill("Allow", selected = true, onClick = {
                    val granted = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                    // Permission given but notifications switched off in the phone's settings: only that page can fix it.
                    if (granted) openNotificationSettings(context) else permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                })
                else -> Pill(if (pausedToday) "Resume" else "Pause today", selected = false, onClick = {
                    app.scope.launch { CheckIns.pauseToday(context, !pausedToday) }
                })
            }
        }
    }
}

private fun openNotificationSettings(context: android.content.Context) = context.startActivity(
    Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
)

fun turnOnCheckIns(app: JournalApp, context: android.content.Context) {
    app.settings.setCheckIns(on = true)
    app.scope.launch { CheckIns.replan(context) }
}

/** Export as CSV or text, for the last two weeks or everything. */
@Composable
fun ExportDialog(app: JournalApp, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var everything by remember { mutableStateOf(false) }
    fun go(csv: Boolean) {
        onDismiss()
        app.scope.launch {
            val since = LocalDate.now().minusDays(13).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val list = app.db.checkIns().all().filter { everything || it.createdAt >= since }
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                if (list.isEmpty()) Toast.makeText(context, "No check-ins to export yet.", Toast.LENGTH_SHORT).show()
                else CheckInExport.share(context, list, csv)
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Export check-ins") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Plain text reads well printed or in an email. CSV opens in a spreadsheet.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Last 2 weeks", selected = !everything, onClick = { everything = false })
                    Pill("Everything", selected = everything, onClick = { everything = true })
                }
            }
        },
        confirmButton = { TextButton(onClick = { go(csv = false) }) { Text("Plain text") } },
        dismissButton = { TextButton(onClick = { go(csv = true) }) { Text("CSV") } },
    )
}
