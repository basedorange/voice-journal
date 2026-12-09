package app.voicejournal.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.voicejournal.JournalApp
import app.voicejournal.transcribe.ModelState

/** Settings > Transcription: the optional Whisper model download. */
@Composable
fun TranscriptionPanel(app: JournalApp) {
    val c = MaterialTheme.colorScheme
    val state by app.whisper.state.collectAsStateWithLifecycle()
    var confirmRemove by remember { mutableStateOf(false) }
    LaunchedEffect(state is ModelState.Downloading) {
        if (state is ModelState.Downloading) app.whisper.watch()
    }

    SectionLabel("Transcription", Modifier.padding(start = 6.dp, top = 26.dp, bottom = 10.dp))
    Panel(Modifier.fillMaxWidth()) {
      Column {
        Row(
            Modifier.fillMaxWidth().clickable {
                when (state) {
                    ModelState.Missing, is ModelState.Failed -> app.whisper.download()
                    else -> confirmRemove = true
                }
            }.padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (state) {
                is ModelState.Downloading -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                ModelState.Ready -> Icon(Icons.Outlined.CheckCircle, null, tint = c.tertiary, modifier = Modifier.size(22.dp))
                else -> Icon(Icons.Outlined.Download, null, tint = c.primary, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when (val s = state) {
                        ModelState.Ready -> "Better transcripts are on"
                        is ModelState.Downloading -> s.fraction?.let { "Downloading… ${(it * 100).toInt()}%" } ?: "Downloading…"
                        else -> "Get better transcripts"
                    },
                    style = MaterialTheme.typography.titleMedium, color = c.primary,
                )
                Text(
                    when (val s = state) {
                        ModelState.Ready -> "Whisper runs on your phone after each recording. Tap to remove it (frees about 190 MB)."
                        is ModelState.Downloading -> "You can leave this screen. Tap to cancel."
                        is ModelState.Failed -> s.reason
                        ModelState.Missing -> "One-time download of the Whisper model, about 190 MB. Best on Wi-Fi. " +
                            "Transcribing stays on your phone; it just takes a little longer."
                    },
                    style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant,
                )
            }
        }
        (state as? ModelState.Downloading)?.fraction?.let {
            LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 14.dp))
        }
      }
    }

    if (confirmRemove) {
        val downloading = state is ModelState.Downloading
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(if (downloading) "Cancel the download?" else "Remove the Whisper model?") },
            text = { Text("New recordings will use the phone's built-in recognizer again.") },
            confirmButton = {
                TextButton(onClick = { confirmRemove = false; app.whisper.remove() }) {
                    Text(if (downloading) "Cancel download" else "Remove")
                }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Keep") } },
        )
    }
}
