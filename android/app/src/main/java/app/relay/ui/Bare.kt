package app.relay.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

// ---- pages with nothing on them yet

/**
 * What the loose thread turns into on a page that is still empty. It always runs in from the edge, once, and its shape says what belongs
 * here: before a word is read the page of the stars looks different from the page of the links.
 */
enum class Bare { LOOP, STAR, LENS, FRAMES, SHEETS, WAVE, CHAIN, CLOCK, BELL, TICKS, LOCK, COIL, BRAID, PIN, SPOOL, MEET, EYE, ENDS, RING }

/** A piece of a circle or an oval as a line; [from] and [to] in degrees, clockwise from the right, more than one turn is allowed. */
private fun Path.round(m: Offset, rx: Float, ry: Float, from: Float, to: Float, begin: Boolean = false) {
    val n = (kotlin.math.abs(to - from) / 6f).toInt().coerceAtLeast(8)
    for (i in 0..n) { val a = (from + (to - from) * i / n) * PI.toFloat() / 180f; val x = m.x + rx * cos(a); val y = m.y + ry * sin(a); if (i == 0 && begin) moveTo(x, y) else lineTo(x, y) }
}

/** In a place lower than this the loop of the loose thread would be pressed flat and run together. */
internal val LOW_LOOP = 96.dp
/** How thick the loose thread is in a place so high. The start hands its thread over to the list, so both ask here. */
internal fun looseWide(high: Float, dp: Float) = if (high < LOW_LOOP.value * dp) 4.5f * dp else 7 * high / 190f

/** The loose thread in a low place: it runs along the foot, goes round once in the whole height that is there, so that the loop stays open, and on a little. [s]: how far it swings. */
internal fun lowLoop(w: Float, edge: Float, top: Float, high: Float, dp: Float, s: Float = 0f) = Path().apply {
    val r = high / 2 - 5 * dp; val x = 0.52f * w; val y = top + high / 2
    moveTo(edge, y + 0.3f * r); cubicTo(w * 0.2f, y + 0.2f * r, x - 2.2f * r, y + r, x - 0.4f * r, y + 0.72f * r)
    cubicTo(x + 0.35f * r, y + 0.6f * r, x + r + s, y + 0.3f * r, x + r + s, y - 0.15f * r); cubicTo(x + r + s, y - 0.7f * r, x + 0.55f * r + s, y - r, x + s, y - r)
    cubicTo(x - 0.55f * r + s, y - r, x - 0.95f * r + s, y - 0.6f * r, x - 0.95f * r + s, y - 0.05f * r); cubicTo(x - 0.95f * r + s, y + 0.7f * r, x + 0.2f * r, y + r, x + 1.9f * r, y + 0.8f * r)
}

/**
 * Draws [what] into this place and never beyond it. [share]: how far the thread has run out, 0 to 1. [sway]: one short swing, about -1 to 1.
 * All sizes grow with the height; on a wide page the figure stands where the words below it begin.
 */
internal fun DrawScope.bare(what: Bare, dye: Color, c: Palette, share: Float, sway: Float) = clipRect {
    val e = size.height / 190f // one dp on a page with room
    val right = size.width; val edge = -12.dp.toPx()
    val x0 = if (right > 520.dp.toPx()) right * 0.42f + 110 * e else right / 2
    val w = 7 * e
    val quiet = Stroke(1.8f * e, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val dots = Stroke(1.8f * e, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4 * e, 6 * e)))
    fun p(dx: Float, y: Float) = Offset(x0 + dx * e, y * e)
    fun Path.go(o: Offset) = lineTo(o.x, o.y)
    fun Path.bend(a: Offset, b: Offset, o: Offset) = cubicTo(a.x, a.y, b.x, b.y, o.x, o.y)
    fun from(y: Float, build: Path.() -> Unit) = Path().apply { moveTo(edge, y * e); build() }
    /** The thread itself, in its turn between [a] and [b] of the whole way. */
    fun run(path: Path, a: Float = 0f, b: Float = 1f, color: Color = dye, wide: Float = w) {
        val s = ((share - a) / (b - a)).coerceIn(0f, 1f)
        if (s >= 1f) cord(path, color, wide)
        else if (s > 0f) { val m = PathMeasure(); m.setPath(path, false); cord(Path().also { m.getSegment(0f, m.length * s, it, true) }, color, wide) }
    }
    /** What is not of thread comes when the thread has nearly arrived. */
    val rest = ((share - 0.55f) / 0.45f).coerceIn(0f, 1f)
    fun soft(color: Color) = color.copy(alpha = color.alpha * rest)

    val others = listOf(4, 1, 2).map { c.dyes[it].solid }.filter { it != dye } // several people are several colours, whatever the page has

    when (what) {
        Bare.LOOP -> {
            val wide = right; val s = 7 * e * sway
            if (size.height < LOW_LOOP.toPx()) run(lowLoop(wide, edge, 0f, size.height, density, s), wide = looseWide(size.height, density))
            else run(Path().apply { moveTo(edge, 20 * e); cubicTo(wide * 0.3f, 14 * e, wide * 0.52f, 52 * e, wide * 0.6f, 98 * e); cubicTo(wide * 0.65f, 140 * e, wide * 0.52f + s / 2, 184 * e, wide * 0.44f + s, 166 * e); cubicTo(wide * 0.4f + s, 152 * e, wide * 0.47f + s, 128 * e, wide * 0.55f + s, 138 * e) })
        }
        // A bell, and its clapper is the knot.
        Bare.BELL -> rotate(7 * sway, p(0f, 34f)) {
            run(from(150f) {
                bend(p(-116f, 154f), p(-76f, 152f), p(-60f, 142f)); bend(p(-40f, 128f), p(-45f, 98f), p(-41f, 76f)); bend(p(-36f, 26f), p(36f, 26f), p(41f, 76f))
                bend(p(45f, 98f), p(40f, 128f), p(60f, 142f)); go(p(-52f, 142f))
            })
            if (rest > 0f) knot(p(10 * sway, 153f), dye, c.bg, 9 * e * rest, ring = 2 * e)
        }
        // One line without lifting it: a star.
        Bare.STAR -> rotate(4 * sway, p(0f, 96f)) {
            fun tip(k: Int): Offset { val a = (-90 + 72 * k) * PI.toFloat() / 180f; return p(66 * cos(a), 96 + 66 * sin(a)) }
            run(from(118f) { bend(p(-120f, 112f), p(-92f, 172f), tip(3)); for (k in listOf(0, 2, 4, 1, 3)) go(tip(k)) })
        }
        Bare.LENS -> {
            val m = p(-8f + 5 * sway, 78f); val r = 46 * e
            drawCircle(soft(dye.copy(alpha = 0.10f)), r, m)
            run(from(34f) { cubicTo(x0 - 130 * e, 30 * e, m.x - r, 30 * e, m.x - r, m.y); round(m, r, r, 180f, -315f); go(m + Offset(0.707f, 0.707f) * (r + 58 * e)) })
        }
        Bare.FRAMES, Bare.SHEETS -> {
            val low = 26 * e; val sag = 46 * e
            fun hang(x: Float): Offset { val t = (x - edge) / (right - 2 * edge); return Offset(x, low + 2 * t * (1 - t) * sag) }
            val photo = what == Bare.FRAMES
            listOf(-106f to -5f, 0f to 2f, 106f to -3f).forEachIndexed { i, (dx, lean) ->
                val at = hang(x0 + dx * e); val wide = (if (photo) 80 else 68) * e; val high = (if (photo) 92 else 90) * e
                val box = Offset(at.x - wide / 2, at.y + 7 * e); val paper = Size(wide, high); val corner = CornerRadius(9 * e)
                rotate(lean + sway * (3f + i), at) {
                    if (i == 1) { // the first one is nearly there
                        drawRoundRect(soft(c.surface), box, paper, corner); drawRoundRect(soft(c.lineStrong), box, paper, corner, quiet)
                        if (photo) {
                            val inside = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(box.x + 8 * e, box.y + 8 * e, box.x + wide - 8 * e, box.y + high - 22 * e, CornerRadius(4 * e))) }
                            clipPath(inside) {
                                drawPath(inside, soft(dye.copy(alpha = 0.16f)))
                                drawCircle(soft(dye.copy(alpha = 0.55f)), 7 * e, box + Offset(wide - 24 * e, 24 * e))
                                val foot = box.y + high - 20 * e
                                drawPath(Path().apply { moveTo(box.x, foot); lineTo(box.x + 28 * e, box.y + 32 * e); lineTo(box.x + 46 * e, box.y + 52 * e); lineTo(box.x + 56 * e, box.y + 42 * e); lineTo(box.x + wide, foot); close() }, soft(dye))
                            }
                        } else { for (k in 0..3) drawLine(soft(if (k == 0) dye else c.lineStrong), box + Offset(12 * e, (20 + 16 * k) * e), box + Offset(wide - (if (k == 0) 30 else if (k == 3) 26 else 12) * e, (20 + 16 * k) * e), (if (k == 0) 4 else 2) * e, StrokeCap.Round) }
                    } else drawRoundRect(soft(c.lineStrong), box, paper, corner, dots)
                }
            }
            run(Path().apply { moveTo(edge, low); quadraticTo(right / 2, low + sag, right - edge, low) })
            for (dx in listOf(-106f, 0f, 106f)) if (rest > 0f) knot(hang(x0 + dx * e), dye, c.bg, 6 * e * rest, ring = 2 * e)
        }
        // The thread as a string that somebody speaks on.
        Bare.WAVE -> run(Path().apply {
            val n = 220
            for (i in 0..n) {
                val x = edge + (right - 2 * edge) * i / n; val d = (x - x0) / e
                val y = 94 * e + e * sin(d / 7.2f) * (46f * (1 + 0.5f * sway)) * exp(-(d / 62f) * (d / 62f)) * (0.72f + 0.28f * sin(d / 23f + 1f))
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
        })
        Bare.CHAIN -> rotate(-12f + 3 * sway, p(0f, 94f)) {
            fun link(dx: Float, start: Path.() -> Unit, begin: Boolean) = Path().apply { start(); round(p(dx - 26, 94f), 30 * e, 30 * e, 180f, 270f, begin); round(p(dx + 26, 94f), 30 * e, 30 * e, -90f, 90f); round(p(dx - 26, 94f), 30 * e, 30 * e, 90f, 180f) }
            val second = link(44f, { }, true)
            val first = link(-44f, { moveTo(edge - 20 * e, 94 * e) }, false)
            run(second, 0.55f, 1f, c.lineStrong)
            if (share >= 0.7f) drawPath(first, c.bg, style = Stroke(w + 5 * e, cap = StrokeCap.Round))
            run(first, 0f, 0.7f)
            // Above, the second lies over the first: they hold each other.
            if (share >= 1f) clipPath(Path().apply { addOval(androidx.compose.ui.geometry.Rect(p(0f, 94 - 24f), 13 * e)) }) { drawPath(second, c.bg, style = Stroke(w + 5 * e)); cord(second, c.lineStrong, w, false) }
        }
        Bare.CLOCK -> {
            val m = p(0f, 94f); val r = 50 * e
            drawLine(soft(c.lineStrong), m + Offset(r, 0f), Offset(right + 12 * e, m.y), 2.4f * e, StrokeCap.Round, future())
            var x = m.x + r + 46 * e; while (x < right - 10 * e) { if (rest > 0f) knot(Offset(x, m.y), c.lineStrong, c.bg, 6 * e * rest, open = true, ring = 2 * e); x += 52 * e }
            run(Path().apply { moveTo(edge, m.y); lineTo(m.x - r, m.y); round(m, r, r, 180f, 540f) })
            rotate(26 * sway, m) { drawLine(soft(c.ink), m, m - Offset(0f, 31 * e), 4 * e, StrokeCap.Round) }
            drawLine(soft(c.ink), m, m + Offset(20 * e, 12 * e), 4 * e, StrokeCap.Round); if (rest > 0f) drawCircle(soft(dye), 5 * e, m)
        }
        Bare.TICKS -> {
            val s = 4 * sway
            run(from(12f) { bend(p(-170f, 10f), p(-92f, 6f), p(-92f + s, 48f)); go(p(-92f, 178f)) })
            listOf(48f to 150f, 96f to 118f, 144f to 136f).forEachIndexed { i, (y, l) ->
                if (share > 0.5f + 0.12f * i) knot(p(-92f + if (i == 0) s else 0f, y), dye, c.bg, 10 * e, open = i > 0, ring = 3 * e)
                val a = p(-62f, y)
                if (i == 0) { drawLine(soft(c.lineStrong), a, a + Offset(l * e, 0f), 5 * e, StrokeCap.Round); if (rest > 0f) drawLine(soft(c.bg), a - Offset(4 * e, 0f), a + Offset((l + 6) * e, 0f), 1.4f * e) }
                else drawLine(soft(c.lineStrong), a, a + Offset(l * e, 0f), 2.4f * e, StrokeCap.Round, future())
            }
        }
        Bare.LOCK -> {
            val lift = 5 * sway
            run(from(116f) { bend(p(-140f, 104f), p(-96f, 132f), p(-44f, 128f)); bend(p(-34f, 126f), p(-28f, 116f), p(-28f, 100f)); go(p(-28f, 60f + lift)); round(p(0f, 58f + lift), 28 * e, 28 * e, 180f, 360f); go(p(28f, 104f)) })
            val box = p(-52f, 92f); val body = Size(104 * e, 80 * e); val corner = CornerRadius(18 * e)
            drawRoundRect(soft(c.surface), box, body, corner); drawRoundRect(soft(c.lineStrong), box, body, corner, quiet)
            if (rest > 0f) { drawLine(soft(dye), p(0f, 126f), p(0f, 146f), 5 * e, StrokeCap.Round); drawCircle(soft(dye), 9 * e, p(0f, 124f)) }
        }
        // The cord of a telephone, as it once hung on the wall.
        Bare.COIL -> {
            val a = p(-126f, 122f); val r = 17 * e; val turns = 7; val far = 128 * e * (1 + 0.05f * sway)
            run(Path().apply {
                moveTo(edge, 122 * e); lineTo(a.x, a.y)
                val n = turns * 26
                for (i in 0..n) { val t = i / n.toFloat(); val th = 2 * PI.toFloat() * turns * t; lineTo(a.x + far * t + r * sin(th), a.y - r * (1 - cos(th))) }
                cubicTo(a.x + far + 22 * e, a.y, x0 + 34 * e, 124 * e, x0 + 44 * e, 118 * e)
            })
            val from = p(46f, 122f); val to = p(118f, 50f)
            drawPath(Path().apply { moveTo(from.x, from.y); cubicTo(x0 + 34 * e, 74 * e, x0 + 70 * e, 38 * e, to.x, to.y) }, soft(c.ink), style = Stroke(13 * e, cap = StrokeCap.Round))
            rotate(-45f, from) { drawRoundRect(soft(c.ink), from - Offset(9 * e, 13 * e), Size(24 * e, 26 * e), CornerRadius(8 * e)) }
            rotate(-45f, to) { drawRoundRect(soft(c.ink), to - Offset(15 * e, 13 * e), Size(24 * e, 26 * e), CornerRadius(8 * e)) }
        }
        // Several conversations, one answer.
        Bare.BRAID -> {
            val colors = listOf(dye) + others.take(2); val steps = 150; val end = x0 + 128 * e
            val starts = listOf(26f, 96f, 164f)
            fun at(i: Int, k: Int): Pair<Offset, Float> {
                val u = k / steps.toFloat(); val x = edge + (end - edge) * u
                val g = ((u - 0.18f) / 0.34f).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
                val a = i * 2 * PI.toFloat() / 3 + (x - x0) / (15 * e) + sway * 0.6f
                return Offset(x, e * (starts[i] * (1 - g) + g * (96 + sin(a) * 15 * (1 - 0.6f * u)))) to cos(a) * g
            }
            val to = (steps * share).toInt()
            for (k in 1..to) for (i in (0..2).sortedBy { at(it, k).second }) { val a = at(i, k - 1); val b = at(i, k); if (b.second > 0.2f) drawLine(c.bg, a.first, b.first, w + 3.5f * e); drawLine(colors[i], a.first, b.first, w, StrokeCap.Round) }
            if (rest > 0f) knot(Offset(end, 96 * e), c.ink, c.bg, 11 * e * rest, ring = 3 * e)
        }
        Bare.PIN -> {
            val tip = p(0f, 166f); val m = p(3 * sway, 72f); val r = 42 * e
            drawOval(soft(c.lineStrong.copy(alpha = 0.28f)), tip - Offset(30 * e, 5 * e), Size(60 * e, 10 * e))
            drawCircle(soft(dye.copy(alpha = 0.12f)), r, m)
            run(from(96f) { bend(p(-170f, 90f), p(-130f, 178f), tip); cubicTo(tip.x - 14 * e, tip.y - 30 * e, m.x - r, m.y + 34 * e, m.x - r, m.y); round(m, r, r, 180f, 360f); cubicTo(m.x + r, m.y + 34 * e, tip.x + 14 * e, tip.y - 30 * e, tip.x, tip.y) })
            if (rest > 0f) knot(m, dye, c.bg, 12 * e * rest, open = true, ring = 4 * e)
        }
        // Wound up and put away.
        Bare.SPOOL -> {
            val gap = 13f
            for (y in listOf(26f, 152f)) drawRoundRect(soft(c.lineStrong), p(-54f, y), Size(108 * e, 12 * e), CornerRadius(6 * e))
            drawRect(soft(c.surface2), p(-34f, 38f), Size(68 * e, 114 * e))
            run(from(70f) { bend(p(-170f, 66f), p(-90f, 40f + 10 * sway), p(-38f, 50f)); bend(p(-14f, 58f), p(14f, 62f), p(38f, 58f)) }, 0f, 0.5f, wide = 9 * e)
            for (k in 1..6) run(Path().apply { val y = 50 + gap * k; val a = p(-38f, y); moveTo(a.x, a.y); bend(p(-14f, y + 8), p(14f, y + 12), p(38f, y + 8)) }, 0.5f + 0.08f * (k - 1), 0.58f + 0.08f * (k - 1), wide = 9 * e)
        }
        Bare.MEET -> {
            val m = p(0f, 96f + 5 * sway)
            run(Path().apply { moveTo(right - edge, 20 * e); cubicTo(x0 + 120 * e, 16 * e, x0 + 60 * e, 60 * e, m.x, m.y) }, 0f, 1f, others[0])
            run(Path().apply { moveTo(right - edge, 172 * e); cubicTo(x0 + 130 * e, 176 * e, x0 + 64 * e, 132 * e, m.x, m.y) }, 0f, 1f, others[1])
            run(from(60f) { bend(p(-140f, 52f), p(-70f, 110f), m) })
            if (rest > 0f) { knot(m, c.ink, c.bg, 17 * e * rest, ring = 4 * e); drawCircle(c.onInk, 5 * e * rest, m) }
        }
        Bare.EYE -> {
            fun lid(t: Float): Offset { val v = 1 - t; val a = p(-66f, 78f); val q = p(0f, 156f + 8 * sway); val b = p(66f, 78f); return a * (v * v) + q * (2 * v * t) + b * (t * t) }
            for (t in listOf(0.14f, 0.32f, 0.5f, 0.68f, 0.86f)) { val o = lid(t); val out = Offset((t - 0.5f) * 1.5f, 1f).let { it / it.getDistance() }; drawLine(soft(c.lineStrong), o + out * (9 * e), o + out * (27 * e), 4 * e, StrokeCap.Round) }
            run(from(44f) { bend(p(-150f, 40f), p(-86f, 42f), lid(0f)); for (i in 1..24) go(lid(i / 24f)) })
        }
        // Two that do not hold each other yet.
        Bare.ENDS -> {
            val y = 92f; val open = 20f - 6 * sway
            drawPath(Path().apply { moveTo(right - edge, 64 * e); cubicTo(x0 + 120 * e, 60 * e, x0 + 80 * e, y * e, x0 + (open + 10) * e, y * e) }, soft(c.lineStrong), style = Stroke(3 * e, cap = StrokeCap.Round, pathEffect = future()))
            run(from(120f) { bend(p(-140f, 124f), p(-90f, y), p(-open - 8, y)) })
            if (share > 0.9f) knot(p(-open, y), dye, c.bg, 11 * e, open = true, ring = 3.5f * e)
            if (rest > 0f) knot(p(open, y), c.lineStrong, c.bg, 11 * e * rest, open = true, ring = 3 * e)
        }
        // The ring round a face, before there is anything to see.
        Bare.RING -> {
            val m = p(0f, 95f); val r = 54 * e
            drawCircle(soft(dye.copy(alpha = 0.12f)), 40 * e, m)
            val gap = Size(2 * r, 2 * r)
            for (a in listOf(-42f, 48f, 138f)) drawArc(soft(c.lineStrong), a + 6, 66f, false, m - Offset(r, r), gap, style = Stroke(3 * e, cap = StrokeCap.Round, pathEffect = future()))
            run(from(110f) { bend(p(-150f, 116f), p(-54f, 150f), m - Offset(r, 0f)); round(m, r, r, 180f, 306f) })
            if (rest > 0f) knot(m + Offset(0f, 3 * sway * e), dye, c.bg, 9 * e * rest, ring = 0f)
        }
    }
}

/** One thing that is promised, with an open knot before its first line. */
@Composable
internal fun Knotted(words: String, modifier: Modifier = Modifier) {
    val dye = Ui.dye.solid; val bg = Ui.c.bg
    val line = with(androidx.compose.ui.platform.LocalDensity.current) { (Type.body.fontSize.toPx() * Type.body.lineHeight.value / Type.body.fontSize.value).toDp() }
    Row(modifier, Arrangement.spacedBy(14.dp)) {
        Canvas(Modifier.size(14.dp, line)) { knot(center, dye, bg, 6.dp.toPx(), open = true, ring = 2.dp.toPx()) }
        Say(words, Type.body, color = Ui.c.text2)
    }
}

/** The thread runs out once, swings and rests; then nothing moves any more. */
@Composable
internal fun BareSign(what: Bare, modifier: Modifier = Modifier, dye: Color = Ui.dye.solid) {
    val still = Ui.still
    val landed = LocalLanded.current // just after the start the thread is already there
    val c = Ui.c
    val drawn = remember(what) { Animatable(if (still || landed) 1f else 0f) } // another tab of the same page: another figure runs out
    val pluck = rememberPluck()
    LaunchedEffect(what) { if (drawn.value < 1f) { drawn.animateTo(1f, tween(Film.DRAW, easing = Film.glide)); pluck.go() } }
    Canvas(modifier) { bare(what, dye, c, drawn.value, pluck.at(0.5f, 1f)) }
}

/**
 * Two people who are about to be connected: each with a thread of their own. The ends reach for each other; while the phones agree they
 * are pulled together, and [tied] closes the knot.
 */
@Composable
internal fun TwoThreads(a: @Composable () -> Unit, b: @Composable () -> Unit, one: Color, other: Color, tied: Boolean, modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(112.dp), Alignment.Center) {
    val still = Ui.still
    val ink = Ui.c.ink; val ground = Ui.c.surface
    val out = remember { Animatable(if (still) 1f else 0f) }
    val pluck = rememberPluck()
    LaunchedEffect(Unit) { if (out.value < 1f) { out.animateTo(1f, tween(Film.DRAW, Film.STILL, Film.glide)); pluck.go() } }
    val near by animateFloatAsState(if (tied) 1f else 0f, if (still) snap() else Motion.soft(), label = "tie")
    Box(Modifier.widthIn(max = 340.dp).fillMaxWidth()) {
        Canvas(Modifier.matchParentSize()) {
            val m = Offset(size.width / 2, size.height / 2 + 22.dp.toPx()); val top = size.height / 2; val s = out.value
            val gap = 13.dp.toPx() * (1 - near); val sway = 5.dp.toPx() * pluck.at(0.5f, 1f); val w = 6.dp.toPx()
            for ((side, color) in listOf(-1 to one, 1 to other)) {
                val from = Offset(m.x + side * (size.width / 2 - 36.dp.toPx()), top); val to = Offset(m.x + side * gap, m.y + side * sway)
                val whole = Path().apply { moveTo(from.x, from.y); cubicTo(from.x - side * 62.dp.toPx(), top, to.x + side * 44.dp.toPx(), to.y, to.x, to.y) }
                val measure = PathMeasure().apply { setPath(whole, false) }
                val part = Path().also { measure.getSegment(0f, measure.length * s, it, true) }
                cord(part, color, w, false)
                if (near < 1f) knot(if (s > 0f) measure.getPosition(measure.length * s) else from, color, ground, 7.dp.toPx(), open = true, ring = 2.5.dp.toPx())
            }
            if (near > 0f) knot(m, ink, ground, 11.dp.toPx() * near, ring = 3.dp.toPx())
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { a(); b() }
    }
}
