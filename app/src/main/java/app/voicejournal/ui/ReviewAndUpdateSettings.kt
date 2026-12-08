@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.voicejournal.ui

import android.Manifest
import android.content.pm.PackageManager
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.voicejournal.JournalApp
import app.voicejournal.review.WeeklyReview
import app.voicejournal.update.UpdateState
import app.voicejournal.update.Updater
import app.voicejournal.update.UpdateNotifier
import androidx.compose.material.icons.outlined.NotificationsNone
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Settings: the Sunday weekly-review notification. */
@Composable
fun WeeklyReviewSettingsPanel(app: JournalApp) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val on by app.settings.weeklyReviewOn.collectAsStateWithLifecycle()
    val minutes by app.settings.weeklyReviewMinutes.collectAsStateWithLifecycle()
    var pickingTime by remember { mutableStateOf(false) }

    fun set(on: Boolean, m: Int = minutes) {
        app.settings.setWeeklyReview(on, m)
        WeeklyReview.sync(context)
    }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) set(true)
        else Toast.makeText(context, "Allow notifications for Voice Journal to get the weekly review.", Toast.LENGTH_LONG).show()
    }
    val timeText = LocalTime.of(minutes / 60, minutes % 60).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

    SectionLabel("Weekly review", Modifier.padding(start = 6.dp, top = 26.dp, bottom = 10.dp))
    Panel(Modifier.fillMaxWidth()) {
        Column {
            ToggleRow(
                icon = Icons.Outlined.DateRange,
                title = "Sunday summary",
                subtitle = if (on) "Sundays at $timeText: mood, feelings and top tags" else "Off. Still on the mood screen under Week.",
                checked = on,
            ) { turnOn ->
                val allowed = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                if (turnOn && !allowed) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS) else set(turnOn)
            }
            if (on) {
                HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = c.outlineVariant.copy(alpha = 0.5f))
                Row(
                    Modifier.fillMaxWidth().clickable { pickingTime = true }.padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Time", style = MaterialTheme.typography.titleMedium, color = c.primary, modifier = Modifier.weight(1f))
                    Text(timeText, style = MaterialTheme.typography.titleMedium, color = c.tertiary)
                }
            }
        }
    }

    if (pickingTime) {
        val state = rememberTimePickerState(minutes / 60, minutes % 60, DateFormat.is24HourFormat(context))
        AlertDialog(
            onDismissRequest = { pickingTime = false },
            title = { Text("Sunday review time") },
            text = { TimePicker(state) },
            confirmButton = {
                TextButton(onClick = { pickingTime = false; set(true, state.hour * 60 + state.minute) }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { pickingTime = false }) { Text("Cancel") } },
        )
    }
}

/** Settings: check for a newer build and install it over this one. */
@Composable
fun UpdatePanel(app: JournalApp) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val state by Updater.state.collectAsStateWithLifecycle()
    val busy = state is UpdateState.Checking || state is UpdateState.Downloading || state is UpdateState.Installing

    val notifyOn by app.settings.updateNotifyOn.collectAsStateWithLifecycle()
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) { app.settings.setUpdateNotify(true); UpdateNotifier.sync(context) }
        else Toast.makeText(context, "Allow notifications for Voice Journal to hear about updates.", Toast.LENGTH_LONG).show()
    }

    SectionLabel("Updates", Modifier.padding(start = 6.dp, top = 26.dp, bottom = 10.dp))
    Panel(Modifier.fillMaxWidth()) {
      Column {
        Row(
            Modifier.fillMaxWidth().clickable(enabled = !busy) {
                when (val s = state) {
                    is UpdateState.Available -> app.scope.launch { Updater.install(context, s.url) }
                    else -> app.scope.launch { Updater.check() }
                }
            }.padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            else Icon(Icons.Outlined.SystemUpdate, null, tint = c.primary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                val title = when (val s = state) {
                    is UpdateState.Available -> "Install build ${s.build}"
                    is UpdateState.Downloading -> "Downloading… ${s.percent}%"
                    UpdateState.Checking -> "Checking…"
                    UpdateState.Installing -> "Opening the installer…"
                    else -> "Check for updates"
                }
                val subtitle = when (val s = state) {
                    UpdateState.UpToDate -> "You have the newest build (${Updater.currentBuild})."
                    is UpdateState.Available -> "You have build ${Updater.currentBuild}. Your entries stay."
                    is UpdateState.Failed -> s.message
                    else -> "This is build ${Updater.currentBuild}."
                }
                Text(title, style = MaterialTheme.typography.titleMedium, color = c.primary)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium,
                    color = if (state is UpdateState.Failed) c.error else c.onSurfaceVariant)
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = c.outlineVariant.copy(alpha = 0.5f))
        ToggleRow(
            icon = Icons.Outlined.NotificationsNone,
            title = "Tell me about updates",
            subtitle = if (notifyOn) "A notification when a new build is out" else "Off",
            checked = notifyOn,
        ) { on ->
            val allowed = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (on && !allowed) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else { app.settings.setUpdateNotify(on); UpdateNotifier.sync(context) }
        }
      }
    }
}
