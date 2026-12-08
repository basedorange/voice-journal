@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.voicejournal.ui

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.text.format.DateFormat
import app.voicejournal.JournalApp
import app.voicejournal.lock.AppLock
import app.voicejournal.reminder.Reminder
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Shown instead of the journal while the app lock is on. Asks for a fingerprint straight away. */
@Composable
fun LockScreen(onUnlock: () -> Unit) {
    LaunchedEffect(Unit) { onUnlock() }
    val c = MaterialTheme.colorScheme
    JournalBackground {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Outlined.Lock, null, Modifier.size(44.dp), tint = c.primary)
            Spacer(Modifier.height(16.dp))
            Text("Your journal is locked", style = MaterialTheme.typography.headlineSmall, color = c.primary,
                textAlign = TextAlign.Center)
            Spacer(Modifier.height(28.dp))
            Surface(onClick = onUnlock, shape = CircleShape, color = c.tertiary, contentColor = c.onTertiary) {
                Row(Modifier.padding(horizontal = 26.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Fingerprint, null, Modifier.size(22.dp))
                    Spacer(Modifier.size(10.dp))
                    Text("Unlock", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/** Settings: the daily reminder and the fingerprint lock. */
@Composable
fun PrivacyAndReminderPanel(app: JournalApp) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val reminderOn by app.settings.reminderOn.collectAsStateWithLifecycle()
    val minutes by app.settings.reminderMinutes.collectAsStateWithLifecycle()
    val lockOn by app.settings.lockOn.collectAsStateWithLifecycle()
    var pickingTime by remember { mutableStateOf(false) }

    fun setReminder(on: Boolean, m: Int = minutes) {
        app.settings.setReminder(on, m)
        Reminder.sync(context)
    }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) setReminder(true)
        else Toast.makeText(context, "Allow notifications for Voice Journal to get the reminder.", Toast.LENGTH_LONG).show()
    }

    val timeText = LocalTime.of(minutes / 60, minutes % 60).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

    SectionLabel("Reminder", Modifier.padding(start = 6.dp, top = 26.dp, bottom = 10.dp))
    Panel(Modifier.fillMaxWidth()) {
        Column {
            ToggleRow(
                icon = Icons.Outlined.NotificationsNone,
                title = "Daily reminder",
                subtitle = if (reminderOn) "Every day at $timeText, unless you've already journaled" else "Off",
                checked = reminderOn,
            ) { on ->
                val allowed = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
                if (on && !allowed) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS) else setReminder(on)
            }
            if (reminderOn) {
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

    SectionLabel("Privacy", Modifier.padding(start = 6.dp, top = 26.dp, bottom = 10.dp))
    Panel(Modifier.fillMaxWidth()) {
        ToggleRow(
            icon = Icons.Outlined.Fingerprint,
            title = "Fingerprint lock",
            subtitle = if (lockOn) "Asks for your fingerprint when you open the app" else "Off",
            checked = lockOn,
        ) { on ->
            val activity = context as? FragmentActivity
            when {
                !on -> app.settings.setLock(false)
                activity == null -> Unit
                !AppLock.available(context) -> Toast.makeText(
                    context, "Set up a fingerprint or screen lock in your phone's settings first.", Toast.LENGTH_LONG,
                ).show()
                // Prove it works before turning it on, so nobody locks themselves out.
                else -> AppLock.authenticate(activity, title = "Turn on fingerprint lock") {
                    app.unlocked = true
                    app.settings.setLock(true)
                }
            }
        }
    }

    if (pickingTime) {
        val state = rememberTimePickerState(minutes / 60, minutes % 60, DateFormat.is24HourFormat(context))
        AlertDialog(
            onDismissRequest = { pickingTime = false },
            title = { Text("Reminder time") },
            text = { TimePicker(state) },
            confirmButton = {
                TextButton(onClick = {
                    pickingTime = false
                    setReminder(true, state.hour * 60 + state.minute)
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { pickingTime = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun ToggleRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Row(
        // One switch for TalkBack: the whole row toggles, and announces on/off itself.
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = c.primary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.size(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = c.primary)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        }
        // Keeps wrapped subtitles clear of the switch.
        Spacer(Modifier.size(16.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}
