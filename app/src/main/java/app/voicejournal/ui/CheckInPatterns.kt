package app.voicejournal.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.size
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.voicejournal.JournalApp
import app.voicejournal.data.CheckIn
import app.voicejournal.data.FeelingWheel
import app.voicejournal.data.PromptStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private val Buckets = listOf(
    "Before 9" to (0 until 9), "9–12" to (9 until 12), "12–3" to (12 until 15),
    "3–6" to (15 until 18), "6–9" to (18 until 21), "After 9" to (21 until 24),
)

/** Patterns over the last one or two weeks, and export for therapy. */
@Composable
fun CheckInPatternsScreen(app: JournalApp, onBack: () -> Unit) {
    val all by app.db.checkIns().observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val prompts by app.db.checkIns().observePrompts().collectAsStateWithLifecycle(initialValue = emptyList())
    var days by rememberSaveable { mutableIntStateOf(14) }
    var exporting by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<CheckIn?>(null) }
    val zone = ZoneId.systemDefault()
    val since = LocalDate.now().minusDays(days - 1L).atStartOfDay(zone).toInstant().toEpochMilli()
    val list = remember(all, days) { all.filter { it.createdAt >= since } }
    val c = MaterialTheme.colorScheme

    JournalBackground {
        Column(Modifier.fillMaxSize()) {
            BackHeader(onBack = onBack, title = "Patterns") {
                RoundIconButton(Icons.Outlined.IosShare, "Export check-ins", { exporting = true })
            }
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Last 7 days", selected = days == 7, onClick = { days = 7 })
                    Pill("Last 14 days", selected = days == 14, onClick = { days = 14 })
                }
                if (list.isEmpty()) {
                    Text("No check-ins in this period yet.", color = c.onSurfaceVariant)
                    return@Column
                }

                // Response rate
                // Settled prompts only: one still waiting for an answer isn't a miss yet.
                val sent = prompts.filter {
                    it.scheduledAt >= since && it.status != PromptStatus.SCHEDULED && it.status != PromptStatus.SENT
                }
                val answered = sent.count { it.status == PromptStatus.ANSWERED }
                val declined = sent.count { it.status == PromptStatus.DECLINED }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatTile("Check-ins", "${list.size}", Modifier.weight(1f))
                    StatTile("Prompts answered", if (sent.isEmpty()) "–" else "${answered * 100 / sent.size}%", Modifier.weight(1f))
                    StatTile("Skipped", "$declined", Modifier.weight(1f))
                }

                Panel(Modifier.fillMaxWidth()) { Column(Modifier.padding(20.dp)) {
                    SectionLabel("Average intensity by time of day")
                    Spacer(Modifier.height(14.dp))
                    val byBucket = Buckets.mapNotNull { (label, hours) ->
                        val inIt = list.filter { hourOf(it, zone) in hours }
                        if (inIt.isEmpty()) null else Triple(label, inIt.map { it.intensity }.average(), inIt.size)
                    }
                    byBucket.forEach { (label, avg, n) ->
                        Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(label, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, modifier = Modifier.width(64.dp))
                            Box(Modifier.weight(1f).height(18.dp).clip(CircleShape).background(c.surfaceContainer)) {
                                Box(Modifier.fillMaxHeight().fillMaxWidth((avg / 10).toFloat().coerceIn(0.03f, 1f))
                                    .clip(CircleShape).background(intensityColor(Math.round(avg).toInt())))
                            }
                            Text("%.1f".format(avg), style = MaterialTheme.typography.labelLarge, color = c.primary,
                                modifier = Modifier.width(44.dp).padding(start = 10.dp))
                            Text("×$n", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
                        }
                    }
                } }

                Panel(Modifier.fillMaxWidth()) { Column(Modifier.padding(20.dp)) {
                    SectionLabel("Most common feelings")
                    Spacer(Modifier.height(14.dp))
                    // Share of each core feeling, as one segmented bar with a tidy legend grid below.
                    val cores = list.groupingBy { it.core ?: "Other" }.eachCount().entries.sortedByDescending { it.value }
                    Row(Modifier.fillMaxWidth().height(12.dp).clip(CircleShape), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        cores.forEach { (core, n) ->
                            Box(Modifier.weight(n.toFloat()).fillMaxHeight().background(feelingColor(core) ?: c.outlineVariant))
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        cores.chunked(3).forEach { rowItems ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                rowItems.forEach { (core, n) ->
                                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.size(8.dp).clip(CircleShape).background(feelingColor(core) ?: c.outlineVariant))
                                        Spacer(Modifier.width(7.dp))
                                        Text(core, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                        Spacer(Modifier.width(5.dp))
                                        Text("$n", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = c.primary)
                                    }
                                }
                                repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                    Box(Modifier.padding(vertical = 18.dp).fillMaxWidth().height(1.dp).background(c.outlineVariant.copy(alpha = 0.5f)))
                    // Top feelings: name on the left, count and average intensity in aligned columns.
                    val colLabel = MaterialTheme.typography.labelSmall
                    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                        Text("FEELING", style = colLabel, color = c.onSurfaceVariant, modifier = Modifier.weight(1f).padding(start = 20.dp))
                        Text("TIMES", style = colLabel, color = c.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.width(48.dp))
                        Text("AVG", style = colLabel, color = c.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.width(52.dp))
                    }
                    val nameStyle = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, lineHeight = 24.sp)
                    list.groupBy { it.feeling.lowercase() }.entries.sortedByDescending { it.value.size }.take(6).forEach { (word, items) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(10.dp).clip(CircleShape)
                                .background(feelingColor(items.first().core) ?: c.outlineVariant))
                            Spacer(Modifier.width(10.dp))
                            Text(word.replaceFirstChar { it.uppercase() }, style = nameStyle, color = c.primary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text("${items.size}×", style = MaterialTheme.typography.labelLarge, color = c.onSurface,
                                textAlign = TextAlign.End, modifier = Modifier.width(48.dp))
                            Text("%.1f".format(items.map { it.intensity }.average()), style = MaterialTheme.typography.labelLarge,
                                color = c.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.width(52.dp))
                        }
                    }
                    val body = list.flatMap { it.body.split(",") }.map { it.trim() }.filter { it.isNotEmpty() && it != "none" }
                    if (body.isNotEmpty()) {
                        Spacer(Modifier.height(14.dp))
                        Text("Felt most in: " + body.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
                            .take(3).joinToString(", ") { "${it.key} (${it.value})" },
                            style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                    }
                } }

                SectionLabel("Strongest moments", Modifier.padding(start = 6.dp, top = 4.dp))
                list.sortedWith(compareByDescending<CheckIn> { it.intensity }.thenByDescending { it.createdAt }).take(5).forEach {
                    CheckInRow(it) { open = it }
                }
                val flagged = list.count { it.intensity >= 6 }
                if (flagged > 0) {
                    Text("$flagged ${if (flagged == 1) "check-in was" else "check-ins were"} 6 or higher. They have a filled badge in the list.",
                        style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp))
                }
                Spacer(Modifier.height(30.dp))
            }
        }
    }
    if (exporting) ExportDialog(app) { exporting = false }
    open?.let { CheckInDetailDialog(app, it) { open = null } }
}

private fun hourOf(c: CheckIn, zone: ZoneId) = Instant.ofEpochMilli(c.createdAt).atZone(zone).hour

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier) {
    Panel(modifier) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 14.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(value, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}
