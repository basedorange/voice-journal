@file:OptIn(ExperimentalMaterial3Api::class)

package app.voicejournal.ui

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import app.voicejournal.transcribe.LiveText
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.voicejournal.JournalApp
import app.voicejournal.audio.RecStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun RecordScreen(app: JournalApp, onSaved: (Long) -> Unit, onDiscarded: () -> Unit) {
    val state by app.recorder.state.collectAsStateWithLifecycle()
    val live by app.recorder.live.text.collectAsStateWithLifecycle()
    var confirmDiscard by remember { mutableStateOf(false) }
    val recording = state.status == RecStatus.RECORDING
    val c = MaterialTheme.colorScheme

    // Two motions: a slow breath while recording, and a gentle swell with your voice.
    val breath by rememberInfiniteTransition(label = "breath").animateFloat(
        initialValue = 0.94f, targetValue = 1.04f,
        animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breath",
    )
    val voice by animateFloatAsState(1f + state.level * 0.35f, tween(220), label = "voice")
    val outer = if (recording) breath * voice else 1f
    val inner = if (recording) (1f + (voice - 1f) * 0.5f) else 1f

    JournalBackground {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                if (recording) "●  LISTENING" else "PAUSED",
                style = SectionStyle.copy(fontSize = MaterialTheme.typography.labelLarge.fontSize),
                color = if (recording) c.secondary else c.onSurfaceVariant,
                // Without this TalkBack reads the dot aloud as "black circle".
                modifier = Modifier.semantics { contentDescription = if (recording) "Recording" else "Paused" },
            )
            Spacer(Modifier.height(8.dp))
            Text(formatDuration(state.elapsedMs), style = MaterialTheme.typography.displayLarge, color = c.primary)
            Spacer(Modifier.height(24.dp))

            Box(Modifier.size(200.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(190.dp).scale(outer).clip(CircleShape).background(c.tertiary.copy(alpha = if (recording) 0.10f else 0.05f)))
                Box(Modifier.size(140.dp).scale(inner).clip(CircleShape).background(c.tertiary.copy(alpha = if (recording) 0.22f else 0.10f)))
                Box(
                    Modifier.size(96.dp).clip(CircleShape).background(if (recording) c.tertiary else c.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.Mic, null, Modifier.size(36.dp),
                        tint = if (recording) c.onTertiary else c.onSurfaceVariant)
                }
            }

            Spacer(Modifier.height(20.dp))
            LiveTextPanel(live, Modifier.weight(1f, fill = false))
            Spacer(Modifier.height(28.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(30.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton(Icons.Rounded.Close, "Discard", { confirmDiscard = true },
                    size = 60.dp, tint = c.onSurfaceVariant)
                RoundIconButton(
                    if (recording) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    if (recording) "Pause" else "Resume",
                    { if (recording) app.recorder.pause() else app.recorder.resume() },
                    size = 84.dp, container = c.primary, tint = c.onPrimary, iconSize = 36.dp,
                )
                RoundIconButton(
                    Icons.Rounded.Check, "Stop and save",
                    {
                        val result = app.recorder.stop()
                        if (result == null) onDiscarded() else app.scope.launch {
                            // App scope, not the screen's: this screen closes as soon as
                            // recording stops, which would cancel the save.
                            val id = app.saveRecording(result)
                            withContext(Dispatchers.Main) { onSaved(id) }
                        }
                    },
                    size = 60.dp, iconSize = 26.dp,
                )
            }
            Spacer(Modifier.height(20.dp))
            Text(
                "Take your time. Pause whenever you like.\nTap ✓ to save. The final transcript is tidied after saving.",
                style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, textAlign = TextAlign.Center,
            )
        }
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard this recording?") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    app.recorder.discard()
                    onDiscarded()
                }) { Text("Discard") }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep recording") } },
        )
    }
}

/**
 * Words as they are heard. Settled words in full colour, the current guess
 * dimmer. Scrolls to the newest words; the user can scroll back up.
 */
@Composable
private fun LiveTextPanel(live: LiveText, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val scroll = rememberScrollState()
    LaunchedEffect(live.final, live.partial) { scroll.animateScrollTo(scroll.maxValue) }
    Box(
        modifier.fillMaxWidth().heightIn(min = 96.dp, max = 220.dp)
            .clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerLow.copy(alpha = 0.7f))
            .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        val text = buildAnnotatedString {
            append(live.final)
            if (live.partial.isNotBlank()) {
                if (live.final.isNotBlank()) append(" ")
                withStyle(SpanStyle(color = c.onSurfaceVariant.copy(alpha = 0.7f))) { append(live.partial) }
            }
        }
        when {
            text.isNotEmpty() -> Text(
                text, style = MaterialTheme.typography.bodyLarge, color = c.onSurface,
                modifier = Modifier.verticalScroll(scroll),
            )
            else -> Text(
                live.note ?: "Your words will appear here as you speak.",
                style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().align(Alignment.Center),
            )
        }
    }
}
