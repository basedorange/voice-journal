@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.voicejournal.ui

import android.Manifest
import android.content.pm.PackageManager
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.voicejournal.JournalApp
import app.voicejournal.checkin.CheckIns
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private fun timeText(m: Int) = LocalTime.of(m / 60 % 24, m % 60).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

/** Settings for random check-ins: on/off, how many, when, how far apart, and pause for today. */
@Composable
fun CheckInSettingsPanel(app: JournalApp) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val s = app.settings
    val on by s.checkInsOn.collectAsStateWithLifecycle()
    val count by s.checkInCount.collectAsStateWithLifecycle()
    val start by s.checkInStart.collectAsStateWithLifecycle()
    val end by s.checkInEnd.collectAsStateWithLifecycle()
    val gap by s.checkInGap.collectAsStateWithLifecycle()
    val paused by s.checkInPausedDay.collectAsStateWithLifecycle()
    val pausedToday = paused == LocalDate.now().toEpochDay()
    var picking by remember { mutableStateOf<String?>(null) }

    fun change(on: Boolean = s.checkInsOn.value, count: Int = s.checkInCount.value, start: Int = s.checkInStart.value,
               end: Int = s.checkInEnd.value, gap: Int = s.checkInGap.value) {
        s.setCheckIns(on, count, start, end, gap)
        app.scope.launch { CheckIns.replan(context) }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) change(on = true)
        else Toast.makeText(context, "Allow notifications for Voice Journal to get check-in prompts.", Toast.LENGTH_LONG).show()
    }
    // How many fit: a narrow window or a long gap means fewer prompts than asked.
    val fits = (end - start) / gap + 1

    SectionLabel("Check-ins", Modifier.padding(start = 6.dp, top = 26.dp, bottom = 10.dp))
    Panel(Modifier.fillMaxWidth()) {
        Column {
            Row(
                Modifier.fillMaxWidth().toggleable(value = on, role = Role.Switch) { want ->
                    val allowed = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                    if (want && !allowed) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else change(on = want)
                }.padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.FavoriteBorder, null, tint = c.primary, modifier = Modifier.size(22.dp))
                Spacer(Modifier.size(16.dp))
                Column(Modifier.weight(1f)) {
                    Text("Random check-ins", style = MaterialTheme.typography.titleMedium, color = c.primary)
                    Text(if (on) "$count a day between ${timeText(start)} and ${timeText(end)}" else "Off",
                        style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                }
                // Keeps wrapped subtitles clear of the switch.
                Spacer(Modifier.size(16.dp))
                Switch(checked = on, onCheckedChange = null)
            }
            if (on) {
                Divider()
                Stepper("Prompts a day", "$count", onMinus = { if (count > 1) change(count = count - 1) },
                    onPlus = { if (count < 12) change(count = count + 1) })
                Divider()
                ValueRow("From", timeText(start)) { picking = "start" }
                Divider()
                ValueRow("Until", timeText(end)) { picking = "end" }
                Divider()
                Stepper("At least apart", "$gap min", onMinus = { if (gap > 30) change(gap = gap - 15) },
                    onPlus = { if (gap < 180) change(gap = gap + 15) })
                if (fits < count) {
                    Text("Only $fits fit in that window with that gap, so you'll get $fits.",
                        style = MaterialTheme.typography.bodySmall, color = c.secondary,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp))
                }
                Divider()
                Row(
                    Modifier.fillMaxWidth().toggleable(value = pausedToday, role = Role.Switch) {
                        app.scope.launch { CheckIns.pauseToday(context, it) }
                    }.padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Pause for today", style = MaterialTheme.typography.titleMedium, color = c.primary)
                        Text("Back to normal tomorrow", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                    }
                    // Keeps wrapped subtitles clear of the switch.
                    Spacer(Modifier.size(16.dp))
                    Switch(checked = pausedToday, onCheckedChange = null)
                }
            }
        }
    }
    val rightHanded by s.rightHanded.collectAsStateWithLifecycle()
    SectionLabel("Feelings menu", Modifier.padding(start = 6.dp, top = 22.dp, bottom = 10.dp))
    Row(
        Modifier.fillMaxWidth().clip(CircleShape).background(c.surfaceContainer).padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        listOf(false to "Left hand", true to "Right hand").forEach { (value, label) ->
            val sel = rightHanded == value
            Box(
                Modifier.weight(1f).clip(CircleShape)
                    .background(if (sel) c.surfaceContainerLowest else Color.Transparent)
                    .selectable(selected = sel, role = Role.RadioButton) { s.setRightHanded(value) }
                    .padding(vertical = 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = if (sel) c.primary else c.onSurfaceVariant)
            }
        }
    }
    Text(
        if (rightHanded) "Core feelings start on the right and open to the left." else "Core feelings start on the left and open to the right.",
        style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
        modifier = Modifier.padding(start = 6.dp, top = 8.dp),
    )
    Text(
        "Times change every day so the prompts don't fade into the background. " +
            "\"I'm busy\" is one tap the first time a day, two taps the second, then it's gone from the notification.",
        style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
        modifier = Modifier.padding(start = 6.dp, top = 10.dp),
    )

    picking?.let { which ->
        val m = if (which == "start") start else end
        val state = rememberTimePickerState(m / 60, m % 60, DateFormat.is24HourFormat(context))
        AlertDialog(
            onDismissRequest = { picking = null },
            title = { Text(if (which == "start") "Check-ins from" else "Check-ins until") },
            text = { TimePicker(state) },
            confirmButton = {
                TextButton(onClick = {
                    picking = null
                    val v = state.hour * 60 + state.minute
                    val (ns, ne) = if (which == "start") v to end else start to v
                    if (ne - ns < 60) Toast.makeText(context, "Leave at least an hour between start and end.", Toast.LENGTH_LONG).show()
                    else change(start = ns, end = ne)
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { picking = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Divider() =
    HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

@Composable
private fun ValueRow(title: String, value: String, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = c.primary, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.titleMedium, color = c.tertiary)
    }
}

@Composable
private fun Stepper(title: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = c.primary, modifier = Modifier.weight(1f))
        RoundIconButton(Icons.Outlined.Remove, "Fewer", onMinus, size = 38.dp, iconSize = 18.dp)
        Text(value, style = MaterialTheme.typography.titleMedium, color = c.tertiary, modifier = Modifier.width(78.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        RoundIconButton(Icons.Outlined.Add, "More", onPlus, size = 38.dp, iconSize = 18.dp)
    }
}
