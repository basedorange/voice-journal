package app.voicejournal.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.voicejournal.JournalApp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

private const val WEEKS = 15

@Composable
fun MoodScreen(app: JournalApp, onBack: () -> Unit, onReview: () -> Unit) {
    val daily by app.repo.dailyMood.collectAsStateWithLifecycle(initialValue = emptyList())
    val byDay = remember(daily) { daily.associate { LocalDate.parse(it.day) to it.mood } }
    val today = LocalDate.now()
    val checkIns by app.db.checkIns().observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val checkInsByDay = remember(checkIns) { checkIns.sortedBy { it.createdAt }.groupBy { it.day() } }
    var shownDay by remember { mutableStateOf<LocalDate?>(null) }

    JournalBackground {
      Column(Modifier.fillMaxSize()) {
        BackHeader(onBack = onBack, title = "Mood over time") {
            Pill("Week", selected = false, onClick = onReview,
                leading = Icons.Outlined.DateRange)
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (byDay.isEmpty()) {
                Text("Rate your mood on an entry and it will show up here.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Stat("Last 7 days", average(byDay, today, 7), Modifier.weight(1f))
                Stat("Last 30 days", average(byDay, today, 30), Modifier.weight(1f))
                Stat("All time", byDay.values.takeIf { it.isNotEmpty() }?.average(), Modifier.weight(1f))
            }
            Panel(Modifier.fillMaxWidth()) { Column(Modifier.padding(20.dp)) {
                SectionLabel("Last 30 days")
                Spacer(Modifier.height(12.dp))
                TrendChart(byDay, today) { shownDay = it }
            } }
            Panel(Modifier.fillMaxWidth()) { Column(Modifier.padding(20.dp)) {
                SectionLabel("Calendar")
                Spacer(Modifier.height(12.dp))
                Heatmap(byDay, today) { shownDay = it }
                Spacer(Modifier.height(10.dp))
                Legend()
                Spacer(Modifier.height(8.dp))
                Text("Tap a day to see its check-ins.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } }
            // Check-in feelings per day, on their own, apart from the day's mood rating.
            Panel(Modifier.fillMaxWidth()) { Column(Modifier.padding(20.dp)) {
                SectionLabel("Check-in feelings, last 7 days")
                Spacer(Modifier.height(4.dp))
                val week = (0L..6L).map { today.minusDays(it) }.filter { checkInsByDay[it] != null }
                if (week.isEmpty()) {
                    Text("No check-ins this week yet.", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                }
                week.forEach { d -> DayStrip(d, checkInsByDay.getValue(d)) }
            } }
        }
      }
    }
    shownDay?.let { d ->
        AlertDialog(
            onDismissRequest = { shownDay = null },
            title = { Text(dayLabel(d, today)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(byDay[d]?.let { "Mood ${"%.0f".format(it)} of 10" } ?: "No mood rating",
                        style = MaterialTheme.typography.titleMedium, color = byDay[d]?.let { moodColor(it) } ?: MaterialTheme.colorScheme.onSurfaceVariant)
                    val items = checkInsByDay[d].orEmpty()
                    if (items.isEmpty()) Text("No check-ins that day.")
                    items.forEach { ci ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(10.dp).aspectRatio(1f).clip(RoundedCornerShape(50)).background(feelingColor(ci.core) ?: MaterialTheme.colorScheme.outlineVariant))
                            Spacer(Modifier.width(10.dp))
                            Text(ci.clock(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(72.dp))
                            Text(ci.feeling, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            IntensityBadge(ci.intensity)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { shownDay = null }) { Text("Close") } },
        )
    }
}

private fun average(byDay: Map<LocalDate, Double>, today: LocalDate, days: Long): Double? {
    val from = today.minusDays(days - 1)
    return byDay.filterKeys { !it.isBefore(from) && !it.isAfter(today) }.values.takeIf { it.isNotEmpty() }?.average()
}

@Composable
private fun Stat(label: String, value: Double?, modifier: Modifier) {
    Panel(modifier) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 14.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value?.let { "%.1f".format(it) } ?: "–", style = MaterialTheme.typography.headlineSmall,
                color = value?.let { moodColor(it) } ?: MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun TrendChart(byDay: Map<LocalDate, Double>, today: LocalDate, onDay: (LocalDate) -> Unit) {
    val start = today.minusDays(29)
    val points = (0..29).mapNotNull { i -> byDay[start.plusDays(i.toLong())]?.let { i to it } }
    val grid = MaterialTheme.colorScheme.outlineVariant
    val line = MaterialTheme.colorScheme.primary
    Row {
        Column(Modifier.height(160.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text("10", style = MaterialTheme.typography.labelSmall)
            Text("5", style = MaterialTheme.typography.labelSmall)
            Text("1", style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.width(8.dp))
        Canvas(Modifier.fillMaxWidth().height(160.dp).pointerInput(start) {
            detectTapGestures { p -> onDay(start.plusDays(Math.round(p.x / size.width * 29f).toLong().coerceIn(0L, 29L))) }
        }) {
            fun x(i: Int) = size.width * i / 29f
            fun y(m: Double) = (size.height * (1 - (m - 1) / 9)).toFloat()
            listOf(1.0, 5.5, 10.0).forEach { drawLine(grid, Offset(0f, y(it)), Offset(size.width, y(it)), 1f) }
            if (points.size >= 2) {
                val path = Path().apply {
                    points.forEachIndexed { k, (i, m) -> if (k == 0) moveTo(x(i), y(m)) else lineTo(x(i), y(m)) }
                }
                drawPath(path, line, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
            }
            points.forEach { (i, m) -> drawCircle(moodColor(m), 5.dp.toPx(), Offset(x(i), y(m))) }
        }
    }
}

@Composable
private fun Heatmap(byDay: Map<LocalDate, Double>, today: LocalDate, onDay: (LocalDate) -> Unit) {
    // Columns are weeks (oldest left), rows are Monday..Sunday.
    val thisMonday = today.minusDays((today.dayOfWeek.value - 1).toLong())
    val firstMonday = thisMonday.minusWeeks((WEEKS - 1).toLong())
    val empty = MaterialTheme.colorScheme.surfaceContainer
    Row {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            DayOfWeek.entries.forEach { d ->
                Box(Modifier.height(16.dp), contentAlignment = Alignment.CenterStart) {
                    Text(if (d.value % 2 == 1) d.getDisplayName(TextStyle.NARROW, Locale.getDefault()) else "",
                        style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Spacer(Modifier.width(6.dp))
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for (w in 0 until WEEKS) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    for (d in 0 until 7) {
                        val day = firstMonday.plusDays(w * 7L + d)
                        val mood = byDay[day]
                        val future = ChronoUnit.DAYS.between(today, day) > 0
                        Box(
                            Modifier.fillMaxWidth().height(16.dp).clip(RoundedCornerShape(5.dp))
                                .clickable(enabled = !future, onClickLabel = day.toString()) { onDay(day) }
                                .background(
                                    when {
                                        mood != null -> moodColor(mood)
                                        future -> empty.copy(alpha = 0.3f)
                                        else -> empty
                                    }
                                )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Legend() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Low", style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.width(6.dp))
        listOf(1.0, 3.25, 5.5, 7.75, 10.0).forEach {
            Box(Modifier.width(16.dp).aspectRatio(1f).clip(RoundedCornerShape(5.dp)).background(moodColor(it)))
            Spacer(Modifier.width(3.dp))
        }
        Spacer(Modifier.width(3.dp))
        Text("Great", style = MaterialTheme.typography.labelSmall)
    }
}
