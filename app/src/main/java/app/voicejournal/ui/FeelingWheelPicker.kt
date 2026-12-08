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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.voicejournal.data.FeelingWheel
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** The colour of a core feeling on the wheel, or null for a word not on it. */
fun feelingColor(core: String?): Color? = core?.let { FeelingWheel.colors[it] }?.let { Color(it) }

/** Ink for labels on the pastel wheel colours, in light and dark mode alike. */
val WheelInk = Color(0xFF263033)

private data class Sel(val core: Int? = null, val middle: Int? = null, val outer: Int? = null)

/**
 * Where everything sits. The wheel is a fan over the upper half of a circle whose
 * centre is at the bottom middle, so every feeling is within thumb reach. Rings go
 * outward: core, middle, outer. The middle ring shows only the chosen core's
 * feelings, spread around it; the outer ring shows the chosen middle's two.
 * Angles are in degrees, 0 = right, 90 = straight up.
 */
private class WheelGeom(w: Float, h: Float, d: Density) {
    val cx = w / 2f
    val cy = h - with(d) { 12.dp.toPx() }
    val big = min(cy - with(d) { 6.dp.toPx() }, w * 0.72f)
    val r0 = big * 0.15f
    val r1 = big * 0.43f
    val r2 = big * 0.715f
    val r3 = big
    private val halfW = w / 2f - with(d) { 4.dp.toPx() }

    /** Angles a ring reaching [rOut] can use without running off the screen's sides. */
    fun range(rOut: Float): Pair<Float, Float> =
        if (rOut <= halfW) 0f to 180f
        else Math.toDegrees(acos((halfW / rOut).toDouble())).toFloat().let { it to 180f - it }

    val coreStep = 180f / FeelingWheel.core.size
    fun coreAngle(i: Int) = 180f - (i + 0.5f) * coreStep
    fun coreAt(t: Float) = ((180f - t) / coreStep).toInt().coerceIn(0, FeelingWheel.core.lastIndex)

    /** [n] cells of up to [maxStep] degrees centred on [centre], pushed back inside the usable range. */
    private fun spread(centre: Float, n: Int, maxStep: Float, rOut: Float): Pair<List<Float>, Float> {
        val (lo, hi) = range(rOut)
        val step = min(maxStep, (hi - lo) / n)
        val total = step * n
        var start = centre + total / 2
        if (start > hi) start = hi
        if (start - total < lo) start = lo + total
        return List(n) { start - (it + 0.5f) * step } to step
    }

    fun middles(c: Int) = spread(coreAngle(c), FeelingWheel.core[c].children.size, 16f, r2)
    fun outers(c: Int, m: Int) = spread(middles(c).first[m], 2, 22f, r3)

    /** Distance from the centre and angle, the angle clamped to the fan. */
    fun polar(p: Offset): Pair<Float, Float> {
        val dx = p.x - cx
        val dy = cy - p.y
        var t = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
        if (t < -90f) t += 360f
        return hypot(dx, dy) to t.coerceIn(0f, 180f)
    }

    fun point(r: Float, t: Float): Offset {
        val a = Math.toRadians(t.toDouble())
        return Offset(cx + r * cos(a).toFloat(), cy - r * sin(a).toFloat())
    }

    fun sector(rIn: Float, rOut: Float, centre: Float, step: Float): Path {
        val hi = centre + step / 2
        val lo = centre - step / 2
        return Path().apply {
            val p = point(rOut, hi)
            moveTo(p.x, p.y)
            arcTo(Rect(Offset(cx, cy), rOut), -hi, step, false)
            val q = point(rIn, lo)
            lineTo(q.x, q.y)
            arcTo(Rect(Offset(cx, cy), rIn), -lo, -step, false)
            close()
        }
    }
}

private fun nearest(angles: List<Float>, t: Float) = angles.indices.minBy { kotlin.math.abs(angles[it] - t) }

/** Moves the selection to follow the finger. Inner levels stay put while the finger goes further out. */
private fun WheelGeom.select(p: Offset, s: Sel): Sel {
    val (r, t) = polar(p)
    return when {
        r < r0 -> Sel()
        r < r1 -> Sel(core = coreAt(t))
        r < r2 -> {
            val c = s.core ?: coreAt(t)
            Sel(c, nearest(middles(c).first, t))
        }
        else -> {
            val c = s.core ?: coreAt(t)
            val m = s.middle ?: nearest(middles(c).first, t)
            Sel(c, m, nearest(outers(c, m).first, t))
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
 * One-thumb feeling picker. Press anywhere on the wheel, slide toward a core
 * feeling, keep sliding outward through its ring, and lift. Lifting at any ring
 * picks that level; lifting in the centre cancels.
 */
@Composable
fun FeelingWheelPicker(
    modifier: Modifier = Modifier,
    onPicked: (core: String, middle: String?, outer: String?) -> Unit,
) {
    var sel by remember { mutableStateOf(Sel()) }
    var dragging by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val c = MaterialTheme.colorScheme
    val dark = LocalDarkTheme.current
    val gapColor = c.background
    val names = sel.names()

    Column(modifier) {
        Text(
            when {
                names.isNotEmpty() -> names.joinToString("  ›  ")
                dragging -> "Lift in the middle to cancel"
                else -> "Press and slide. Lift to choose."
            },
            style = if (names.isNotEmpty()) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyMedium,
            color = if (names.isNotEmpty()) c.primary else c.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        )
        Canvas(
            Modifier.fillMaxWidth().weight(1f).pointerInput(Unit) {
                awaitEachGesture {
                    val geom = WheelGeom(size.width.toFloat(), size.height.toFloat(), this)
                    val down = awaitFirstDown()
                    down.consume()
                    dragging = true
                    fun move(p: Offset) {
                        val next = geom.select(p, sel)
                        if (next != sel) {
                            if (next.core != null) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            sel = next
                        }
                    }
                    move(down.position)
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        move(change.position)
                        change.consume()
                    }
                    dragging = false
                    val picked = sel.names()
                    sel = Sel()
                    if (picked.isNotEmpty()) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onPicked(picked[0], picked.getOrNull(1), picked.getOrNull(2))
                    }
                }
            }
        ) {
            val g = WheelGeom(size.width, size.height, this)
            val s = sel
            fun fill(core: Int, level: Int): Color {
                val base = Color(FeelingWheel.colors.getValue(FeelingWheel.core[core].name))
                val tone = when (level) { 0 -> base; 1 -> lerp(base, Color.White, 0.35f); else -> lerp(base, Color.White, 0.12f) }
                return if (dark) lerp(tone, Color.Black, 0.08f) else tone
            }
            val outline = with(this) { 2.dp.toPx() }

            // Core ring
            FeelingWheel.core.forEachIndexed { i, f ->
                val path = g.sector(g.r0, g.r1, g.coreAngle(i), g.coreStep)
                val dim = s.core != null && s.core != i
                drawPath(path, fill(i, 0).copy(alpha = if (dim) 0.35f else 1f))
                drawPath(path, gapColor, style = Stroke(outline))
                label(measurer, f.name, g, g.r0, g.r1, g.coreAngle(i), g.coreStep, bold = true, dim = dim)
            }
            val ci = s.core
            if (ci != null) {
                val (mAngles, mStep) = g.middles(ci)
                FeelingWheel.core[ci].children.forEachIndexed { j, m ->
                    val path = g.sector(g.r1, g.r2, mAngles[j], mStep)
                    val dim = s.middle != null && s.middle != j
                    drawPath(path, fill(ci, 1).copy(alpha = if (dim) 0.45f else 1f))
                    drawPath(path, gapColor, style = Stroke(outline))
                    label(measurer, m.name, g, g.r1, g.r2, mAngles[j], mStep, bold = false, dim = dim)
                }
                val mi = s.middle
                if (mi != null) {
                    val (oAngles, oStep) = g.outers(ci, mi)
                    FeelingWheel.core[ci].children[mi].children.forEachIndexed { k, o ->
                        val path = g.sector(g.r2, g.r3, oAngles[k], oStep)
                        val dim = s.outer != null && s.outer != k
                        drawPath(path, fill(ci, 2).copy(alpha = if (dim) 0.45f else 1f))
                        drawPath(path, gapColor, style = Stroke(outline))
                        label(measurer, o.name, g, g.r2, g.r3, oAngles[k], oStep, bold = false, dim = dim)
                    }
                }
                // Ring around the deepest choice.
                val (rIn, rOut, a, step) = when {
                    s.outer != null && mi != null -> g.outers(ci, mi).let { (l, st) -> Quad(g.r2, g.r3, l[s.outer!!], st) }
                    mi != null -> Quad(g.r1, g.r2, mAngles[mi], mStep)
                    else -> Quad(g.r0, g.r1, g.coreAngle(ci), g.coreStep)
                }
                drawPath(g.sector(rIn, rOut, a, step), c.primary, style = Stroke(with(this) { 3.dp.toPx() }))
            }
            // Centre: the cancel spot.
            drawCircle(c.surfaceContainer, g.r0 - outline, Offset(g.cx, g.cy))
            if (dragging) drawCircle(c.onSurfaceVariant.copy(alpha = 0.5f), g.r0 * 0.35f, Offset(g.cx, g.cy), style = Stroke(outline))
        }
    }
}

private data class Quad(val a: Float, val b: Float, val c: Float, val d: Float)

/** Draws a label along the radius, like the printed wheel, shrunk to fit its cell. */
private fun DrawScope.label(
    measurer: androidx.compose.ui.text.TextMeasurer,
    text: String,
    g: WheelGeom,
    rIn: Float,
    rOut: Float,
    angle: Float,
    step: Float,
    bold: Boolean,
    dim: Boolean,
) {
    val base = TextStyle(
        fontFamily = Rounded,
        fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.SemiBold,
        fontSize = if (bold) 15.sp else 13.sp,
        color = WheelInk.copy(alpha = if (dim) 0.45f else 1f),
    )
    val room = (rOut - rIn) - 10.dp.toPx()
    val thick = (Math.toRadians(step.toDouble()) * (rIn + rOut) / 2).toFloat() - 2.dp.toPx()
    var layout = measurer.measure(text, base)
    val scale = min(room / layout.size.width, thick / layout.size.height)
    if (scale < 1f) layout = measurer.measure(text, base.copy(fontSize = base.fontSize * scale.coerceAtLeast(0.55f)))
    val mid = g.point((rIn + rOut) / 2, angle)
    // Read outward on the right half, inward on the left, so no label is upside down.
    val turn = if (angle > 90f) 180f - angle else -angle
    rotate(turn, pivot = mid) {
        drawText(layout, topLeft = Offset(mid.x - layout.size.width / 2f, mid.y - layout.size.height / 2f))
    }
}
