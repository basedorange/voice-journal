@file:OptIn(ExperimentalLayoutApi::class)

package app.voicejournal.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.voicejournal.JournalApp
import app.voicejournal.review.WeekSummary
import app.voicejournal.review.WeeklyReview
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** A Monday-to-Sunday look back: mood, check-in feelings, and top tags. Arrows step between weeks. */
@Composable
fun WeeklyReviewScreen(app: JournalApp, start: Long, onBack: () -> Unit) {
    var monday by rememberSaveable { mutableLongStateOf(start) }
    val thisWeek = WeeklyReview.mondayOf(LocalDate.now()).toEpochDay()
    var summary by remember { mutableStateOf<WeekSummary?>(null) }
    LaunchedEffect(monday) {
        summary = null
        summary = WeeklyReview.summarize(app, LocalDate.ofEpochDay(monday))
    }
    val c = MaterialTheme.colorScheme

    JournalBackground {
        Column(Modifier.fillMaxSize()) {
            BackHeader(onBack = onBack, title = "Week in review")
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundIconButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous week", { monday -= 7 })
                Text(
                    weekLabel(LocalDate.ofEpochDay(monday), thisWeek == monday),
                    style = MaterialTheme.typography.titleMedium, color = c.primary,
                    textAlign = TextAlign.Center, modifier = Modifier.weight(1f),
                )
                if (monday < thisWeek) RoundIconButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next week", { monday += 7 })
                else Spacer(Modifier.size(44.dp))
            }
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                val s = summary
                when {
                    s == null -> Unit
                    s.isEmpty -> Text(
                        "Nothing logged this week.", style = MaterialTheme.typography.titleMedium,
                        color = c.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(top = 40.dp),
                        textAlign = TextAlign.Center,
                    )
                    else -> {
                        JournalPanel(s)
                        if (s.checkIns > 0 || s.promptsShown > 0) CheckInPanel(s)
                        if (s.topTags.isNotEmpty()) TagsPanel(s)
                    }
                }
                Spacer(Modifier.height(30.dp))
            }
        }
    }
}

private fun weekLabel(monday: LocalDate, current: Boolean): String {
    val sunday = monday.plusDays(6)
    val f = DateTimeFormatter.ofPattern("MMM d")
    val end = if (sunday.month == monday.month) sunday.dayOfMonth.toString() else sunday.format(f)
    return (if (current) "This week · " else "") + "${monday.format(f)} – $end"
}

@Composable
private fun ReviewPanel(title: String, content: @Composable () -> Unit) {
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
            SectionLabel(title, Modifier.padding(bottom = 12.dp))
            content()
        }
    }
}

@Composable
private fun BigNumber(value: String, label: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.headlineSmall, color = color)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun JournalPanel(s: WeekSummary) {
    val c = MaterialTheme.colorScheme
    ReviewPanel("Journal") {
        Row {
            BigNumber("${s.entries}", if (s.entries == 1) "entry" else "entries", Modifier.weight(1f))
            BigNumber("${s.daysJournaled}/7", "days", Modifier.weight(1f))
            BigNumber(
                s.mood?.let { "%.1f".format(it) } ?: "–", moodChange(s), Modifier.weight(1.3f),
                color = s.mood?.let { moodColor(it) } ?: c.onSurfaceVariant,
            )
        }
        if (s.moodByDay.any { it != null }) {
            Spacer(Modifier.height(18.dp))
            // One bar per day, height by mood 1-10.
            Row(Modifier.fillMaxWidth().height(90.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                s.moodByDay.forEach { m ->
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                        if (m == null) {
                            Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(c.surfaceContainer))
                        } else {
                            Box(
                                Modifier.fillMaxWidth().fillMaxHeight((m / 10).toFloat().coerceIn(0.08f, 1f))
                                    .clip(RoundedCornerShape(6.dp)).background(moodColor(m)),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (0L until 7L).forEach { d ->
                    Text(
                        s.start.plusDays(d).dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                        style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant,
                        textAlign = TextAlign.Center, modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

private fun moodChange(s: WeekSummary): String {
    val m = s.mood ?: return "no mood rated"
    val p = s.previousMood ?: return "avg mood"
    val d = m - p
    return when {
        kotlin.math.abs(d) < 0.05 -> "mood, same as last week"
        d > 0 -> "mood, ↑ %.1f".format(d)
        else -> "mood, ↓ %.1f".format(-d)
    }
}

@Composable
private fun CheckInPanel(s: WeekSummary) {
    val c = MaterialTheme.colorScheme
    ReviewPanel("Check-ins") {
        Row {
            BigNumber("${s.checkIns}", if (s.checkIns == 1) "check-in" else "check-ins", Modifier.weight(1f))
            BigNumber(s.intensity?.let { "%.1f".format(it) } ?: "–", "avg intensity", Modifier.weight(1f),
                color = s.intensity?.let { intensityColor(Math.round(it).toInt()) } ?: c.onSurfaceVariant)
            BigNumber(WeeklyReview.responseRate(s)?.let { "$it%" } ?: "–", "prompts answered", Modifier.weight(1.3f))
        }
        if (s.cores.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            // Share of each core feeling, as one stacked bar.
            Row(Modifier.fillMaxWidth().height(14.dp).clip(CircleShape)) {
                s.cores.forEach { (core, n) ->
                    Box(Modifier.weight(n.toFloat()).fillMaxHeight().background(feelingColor(core) ?: c.outlineVariant))
                }
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                s.cores.forEach { (core, n) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(feelingColor(core) ?: c.outlineVariant))
                        Spacer(Modifier.width(6.dp))
                        Text("$core $n", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                    }
                }
            }
        }
        if (s.topFeelings.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Text("Most felt", style = MaterialTheme.typography.labelLarge, color = c.primary)
            Spacer(Modifier.height(6.dp))
            s.topFeelings.forEach { (feeling, n) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Text(feeling, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text("×$n", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun TagsPanel(s: WeekSummary) {
    ReviewPanel("Top tags") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            s.topTags.forEach { TagBadge("${it.name}  ${it.count}") }
        }
    }
}
