package app.voicejournal.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.voicejournal.data.FeelingWheel
import app.voicejournal.data.FeelingWords
import kotlin.math.min

/** The colour of a core feeling on the wheel, or null for a word not on it. */
fun feelingColor(core: String?): Color? = core?.let { FeelingWheel.colors[it] }?.let { Color(it) }

/** Ink for labels on the pastel feeling colours, in light and dark mode alike. */
val WheelInk = Color(0xFF263033)

private data class Sel(val core: Int? = null, val middle: Int? = null, val outer: Int? = null)

/**
 * Where the bars sit. Three columns left to right: the 7 core feelings, then the
 * chosen core's middle feelings, then the chosen middle's outer ones. Core
 * bars sit at the bottom for thumb reach; each child column is a block centred
 * on its parent bar, kept on screen.
 */
private class CascadeGeom(private val w: Float, h: Float, d: Density, val mirror: Boolean) {
    private val gap = with(d) { 10.dp.toPx() }
    private val maxBar = with(d) { 60.dp.toPx() }
    val pad = with(d) { 3.dp.toPx() }
    val bottom = h - with(d) { 8.dp.toPx() }
    val x0 = 0f
    val x1 = w * 0.30f
    val x2 = w * 0.65f
    val x3 = w
    val colLeft = floatArrayOf(x0, x1 + gap / 2, x2 + gap / 2)
    val colRight = floatArrayOf(x1 - gap / 2, x2 - gap / 2, x3)

    val barH = min(bottom / FeelingWheel.core.size, maxBar)
    val top = bottom - barH * FeelingWheel.core.size

    /** Top edge of each bar in a column of [n] bars centred on [centreY]. */
    private fun block(n: Int, centreY: Float): List<Float> {
        val hh = min(bottom / n, maxBar)
        var start = centreY - hh * n / 2
        start = start.coerceIn(0f, bottom - hh * n)
        return List(n) { start + it * hh }
    }
    fun barHeight(n: Int) = min(bottom / n, maxBar)
    fun outerCount(c: Int, m: Int) = FeelingWheel.core[c].children[m].children.size

    fun coreTops() = List(FeelingWheel.core.size) { top + it * barH }
    fun middleTops(c: Int) = block(FeelingWheel.core[c].children.size, coreTops()[c] + barH / 2)
    fun outerTops(c: Int, m: Int): List<Float> {
        val n = FeelingWheel.core[c].children.size
        return block(outerCount(c, m), middleTops(c)[m] + barHeight(n) / 2)
    }

    /** Mirrored for right-handed use: core column on the right, columns opening leftward. */
    fun rect(col: Int, topY: Float, height: Float) =
        Rect(Offset(if (mirror) w - colRight[col] else colLeft[col], topY + pad), Size(colRight[col] - colLeft[col], height - 2 * pad))

    /** The edge of a column that faces the column before it. */
    fun nearEdge(col: Int) = if (mirror) w - colLeft[col] else colLeft[col]

    /** Finger x in unmirrored terms. */
    fun logicalX(x: Float) = if (mirror) w - x else x
}

private fun nearest(tops: List<Float>, height: Float, y: Float) =
    tops.indices.minBy { kotlin.math.abs(tops[it] + height / 2 - y) }

/** Follows the finger. The column under it decides the level; inner choices hold while the finger moves right. */
private fun CascadeGeom.select(raw: Offset, s: Sel): Sel {
    val p = Offset(logicalX(raw.x), raw.y)
    // Well above the menu: cancel.
    if (p.y < top - barH && p.x < x1) return Sel()
    return when {
        p.x < x1 -> Sel(core = nearest(coreTops(), barH, p.y))
        p.x < x2 -> {
            val c = s.core ?: nearest(coreTops(), barH, p.y)
            Sel(c, nearest(middleTops(c), barHeight(FeelingWheel.core[c].children.size), p.y))
        }
        else -> {
            val c = s.core ?: nearest(coreTops(), barH, p.y)
            val m = s.middle ?: nearest(middleTops(c), barHeight(FeelingWheel.core[c].children.size), p.y)
            Sel(c, m, nearest(outerTops(c, m), barHeight(outerCount(c, m)), p.y))
        }
    }
}

private fun Sel.names(): List<String> {
    val c = core?.let { FeelingWheel.core[it] } ?: return emptyList()
    val m = middle?.let { c.children[it] } ?: return listOf(c.name)
    val o = outer?.let { m.children[it] } ?: return listOf(c.name, m.name)
    return listOf(c.name, m.name, o.name)
}

/**
 * One-thumb feeling picker that cascades left to right. Press on a core feeling,
 * slide right into its column of middle feelings, slide right again for its
 * outer ones, and lift. Resting the thumb on a bar shows what that feeling means. Lifting in any column picks that level; sliding up off
 * the core column cancels.
 */
@Composable
fun FeelingPicker(
    modifier: Modifier = Modifier,
    rightHanded: Boolean = true,
    onPicked: (core: String, middle: String?, outer: String?) -> Unit,
) {
    var sel by remember { mutableStateOf(Sel()) }
    var dragging by remember { mutableStateOf(false) }
    /** The feeling whose meaning is showing: set when the thumb rests on a bar. */
    var defining by remember { mutableStateOf<String?>(null) }
    val haptic = LocalHapticFeedback.current
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val c = MaterialTheme.colorScheme
    val dark = LocalDarkTheme.current
    val names = sel.names()

    Column(modifier) {
        Text(
            when {
                names.isNotEmpty() -> names.joinToString("  ›  ")
                dragging -> "Slide up off the list to cancel"
                else -> "Press a feeling, slide ${if (rightHanded) "left" else "right"} for more. Lift to choose."
            },
            style = if (names.isNotEmpty()) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyMedium,
            color = if (names.isNotEmpty()) c.primary else c.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        )
        val meaning = defining?.let { FeelingWords.meanings[it] }
        Text(
            when {
                meaning != null -> "$defining: $meaning"
                dragging -> ""
                else -> "Rest your thumb on a feeling to see what it means."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = if (meaning != null) c.secondary else c.onSurfaceVariant,
            textAlign = TextAlign.Center,
            minLines = 2, maxLines = 2,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        )
        Canvas(
            Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp).pointerInput(rightHanded) {
                awaitEachGesture {
                    val geom = CascadeGeom(size.width.toFloat(), size.height.toFloat(), this, rightHanded)
                    val down = awaitFirstDown()
                    down.consume()
                    dragging = true
                    fun move(p: Offset) {
                        val next = geom.select(p, sel)
                        if (next != sel) {
                            defining = null
                            if (next.core != null) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            sel = next
                        }
                    }
                    move(down.position)
                    var restAt = down.position
                    val slop = 10.dp.toPx()
                    while (true) {
                        // Resting still for a moment shows what the feeling means.
                        val event = withTimeoutOrNull(450L) { awaitPointerEvent() }
                        if (event == null) {
                            defining = sel.names().lastOrNull()
                            continue
                        }
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        if ((change.position - restAt).getDistance() > slop) {
                            restAt = change.position
                            defining = null
                        }
                        move(change.position)
                        change.consume()
                    }
                    dragging = false
                    defining = null
                    val picked = sel.names()
                    sel = Sel()
                    if (picked.isNotEmpty()) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onPicked(picked[0], picked.getOrNull(1), picked.getOrNull(2))
                    }
                }
            }
        ) {
            val g = CascadeGeom(size.width, size.height, this, rightHanded)
            val s = sel
            fun fill(core: Int, level: Int): Color {
                val base = Color(FeelingWheel.colors.getValue(FeelingWheel.core[core].name))
                val tone = when (level) { 0 -> base; 1 -> lerp(base, Color.White, 0.35f); else -> lerp(base, Color.White, 0.15f) }
                return if (dark) lerp(tone, Color.Black, 0.08f) else tone
            }
            val radius = CornerRadius(12.dp.toPx())
            val ring = Stroke(3.dp.toPx())

            fun bar(r: Rect, color: Color, text: String, bold: Boolean, dim: Boolean, chosen: Boolean) {
                drawRoundRect(color.copy(alpha = if (dim) 0.4f else 1f), r.topLeft, r.size, radius)
                if (chosen) drawRoundRect(c.primary, r.topLeft, r.size, radius, style = ring)
                label(measurer, text, r, bold, dim, alignEnd = g.mirror)
            }
            /** A soft wedge from the chosen bar to the column it opened: the "- =" fan. */
            fun link(from: Rect, toEdge: Float, toTop: Float, toBottom: Float, color: Color) {
                val fromEdge = if (g.mirror) from.left else from.right
                val p = Path().apply {
                    moveTo(fromEdge, from.top + 6.dp.toPx())
                    lineTo(toEdge, toTop)
                    lineTo(toEdge, toBottom)
                    lineTo(fromEdge, from.bottom - 6.dp.toPx())
                    close()
                }
                drawPath(p, color.copy(alpha = 0.28f))
            }

            val coreTops = g.coreTops()
            FeelingWheel.core.forEachIndexed { i, f ->
                bar(g.rect(0, coreTops[i], g.barH), fill(i, 0), f.name, bold = true,
                    dim = s.core != null && s.core != i, chosen = s.core == i && s.middle == null)
            }
            val ci = s.core ?: return@Canvas
            val kids = FeelingWheel.core[ci].children
            val mTops = g.middleTops(ci)
            val mH = g.barHeight(kids.size)
            link(g.rect(0, coreTops[ci], g.barH), g.nearEdge(1), mTops.first() + g.pad, mTops.last() + mH - g.pad, fill(ci, 0))
            kids.forEachIndexed { j, m ->
                bar(g.rect(1, mTops[j], mH), fill(ci, 1), m.name, bold = false,
                    dim = s.middle != null && s.middle != j, chosen = s.middle == j && s.outer == null)
            }
            val mi = s.middle ?: return@Canvas
            val oTops = g.outerTops(ci, mi)
            val oH = g.barHeight(kids[mi].children.size)
            link(g.rect(1, mTops[mi], mH), g.nearEdge(2), oTops.first() + g.pad, oTops.last() + oH - g.pad, fill(ci, 1))
            kids[mi].children.forEachIndexed { k, o ->
                bar(g.rect(2, oTops[k], oH), fill(ci, 2), o.name, bold = false,
                    dim = s.outer != null && s.outer != k, chosen = s.outer == k)
            }
        }
    }
}

/** A horizontal label, aligned to the bar's outer side, shrunk if it's too long. */
private fun DrawScope.label(measurer: TextMeasurer, text: String, r: Rect, bold: Boolean, dim: Boolean, alignEnd: Boolean) {
    val base = TextStyle(
        fontFamily = Rounded,
        fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.SemiBold,
        fontSize = if (bold) 16.sp else 15.sp,
        color = WheelInk.copy(alpha = if (dim) 0.45f else 1f),
    )
    val inset = 12.dp.toPx()
    val room = r.width - 2 * inset
    var layout = measurer.measure(text, base)
    val scale = min(room / layout.size.width, (r.height - 2.dp.toPx()) / layout.size.height)
    if (scale < 1f) layout = measurer.measure(text, base.copy(fontSize = base.fontSize * scale.coerceAtLeast(0.6f)))
    val x = if (alignEnd) r.right - inset - layout.size.width else r.left + inset
    drawText(layout, topLeft = Offset(x, r.center.y - layout.size.height / 2f))
}
