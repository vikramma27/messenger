package app.relay.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.ui.Dye
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Tap
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.cloth
import app.relay.ui.cord
import app.relay.ui.haptics
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import app.relay.core.Room as Table

// Hemline: dots and boxes on cloth. Linen is stretched in a hoop, pins stand where the dots are, and a line is a stitch:
// the needle comes up at one pin, the thread runs behind it and is pulled tight with a pluck. Whoever sews the fourth side of a
// patch has their own cloth unfold in it. In the end the hoop opens and the cloth is a finished quilt.
// A colour never stands alone: every seat has its own weave (dots, checks, zigzag, stripes) and its own way to tie a thread down.
// What is drawn is the act the reel is playing, never a newer table; a line is sent the moment the finger leaves.

// ---- the cloth as numbers: the same as the service's (docs/GAMES_PROTOCOL.md, "Boxes")

/** The four lines round a patch: top, right, bottom, left. */
internal fun sidesOf(n: Int, box: Int): IntArray {
    val r = box / n; val c = box % n
    val left = n * (n + 1) + r * (n + 1) + c
    return intArrayOf(r * n + c, left + 1, (r + 1) * n + c, left)
}
internal val sideNames = listOf("top", "right", "bottom", "left")
internal fun linesOf(n: Int) = 2 * n * (n + 1)

/** One of the patches beside a line (the one above or to the left of it where there are two), and which of its sides the line is. */
internal fun besideOf(n: Int, line: Int): Pair<Int, Int> {
    val level = n * (n + 1)
    if (line < level) { val r = line / n; val c = line % n; return if (r < n) r * n + c to 0 else (n - 1) * n + c to 2 }
    val r = (line - level) / (n + 1); val c = (line - level) % (n + 1)
    return if (c < n) r * n + c to 3 else r * n + n - 1 to 1
}

/** Where everything sits, for a cloth of [n] by [n] patches in a square of [side]. Pins are numbered row * (n + 1) + column. */
internal class HemGeo(val side: Float, val n: Int) {
    val inset = side * 0.014f
    val ring = side * 0.034f
    val round = side * 0.17f
    val from = side * 0.108f
    /** The distance between two pins. */
    val p = (side - 2 * from) / n

    fun pin(i: Int) = Offset(from + (i % (n + 1)) * p, from + (i / (n + 1)) * p)
    fun corner(box: Int) = Offset(from + (box % n) * p, from + (box / n) * p)
    /** The two pins of a line, left to right or top to bottom. */
    fun ends(line: Int): Pair<Int, Int> = first(line) to second(line)
    fun first(line: Int): Int { val level = n * (n + 1); return if (line < level) line / n * (n + 1) + line % n else line - level }
    fun second(line: Int): Int = first(line) + if (line < n * (n + 1)) 1 else n + 1
    /** The line between two pins that stand beside each other, or -1. */
    fun between(a: Int, b: Int): Int {
        val lo = minOf(a, b); val hi = maxOf(a, b)
        val r = lo / (n + 1); val c = lo % (n + 1)
        return when { lo < 0 -> -1; hi == lo + 1 && c < n -> r * n + c; hi == lo + n + 1 -> n * (n + 1) + lo; else -> -1 }
    }
    /** The pin within [reach] pins' distance of a point, or -1. */
    fun pinAt(at: Offset, reach: Float): Int {
        val c = ((at.x - from) / p).roundToInt(); val r = ((at.y - from) / p).roundToInt()
        if (c !in 0..n || r !in 0..n) return -1
        val i = r * (n + 1) + c
        return if ((at - pin(i)).getDistance() <= reach * p) i else -1
    }
    /** How far a point is from a line, in pins' distances; near the pins, where lines meet, it counts from a little inside. */
    fun away(line: Int, at: Offset): Float {
        val (a, b) = ends(line)
        val from = pin(a); val to = pin(b)
        val x = at.x.coerceIn(from.x + if (from.x == to.x) 0f else 0.16f * p, to.x - if (from.x == to.x) 0f else 0.16f * p)
        val y = at.y.coerceIn(from.y + if (from.y == to.y) 0f else 0.16f * p, to.y - if (from.y == to.y) 0f else 0.16f * p)
        return (at - Offset(x, y)).getDistance() / p
    }
    /** The nearest line that may be sewn, within a comfortable distance of the finger; -1 also right on a pin, where nobody can say which one is meant. */
    fun nearest(at: Offset, free: (Int) -> Boolean): Int {
        if (pinAt(at, 0.14f) >= 0) return -1
        var best = -1; var least = REACH
        for (e in 0 until linesOf(n)) if (free(e)) { val d = away(e, at); if (d < least) { least = d; best = e } }
        return best
    }
    /** Drawing from [start]: the pin beside it that the finger has nearly reached, or -1. */
    fun next(start: Int, at: Offset): Int {
        val d = at - pin(start)
        val level = abs(d.x) >= abs(d.y)
        val long = if (level) d.x else d.y; val off = if (level) d.y else d.x
        if (abs(long) < 0.55f * p || abs(long) > 1.5f * p || abs(off) > 0.5f * p) return -1
        val r = start / (n + 1) + if (level) 0 else if (long > 0) 1 else -1
        val c = start % (n + 1) + if (!level) 0 else if (long > 0) 1 else -1
        return if (r in 0..n && c in 0..n) r * (n + 1) + c else -1
    }
}
private const val REACH = 0.42f

// ---- the timing of one act

private const val PINS = 1150L     // the pins fall while the opening's cloth is lifted away
private const val PIN_ROW = 85L
private const val PIN_FALL = 260L
private const val HUM = 420L       // a thread that was pulled tight still hums
private const val PULSE = 620L
private const val QUILT = 1000L    // the hoop opens and the cloth is lifted out
private const val SHINE = 900L

/** Five notes that go together with one another, over two octaves. */
private val NOTES = intArrayOf(0, 2, 4, 7, 9, 12, 14, 16, 19)
private fun note(i: Int) = 0.66f * 2f.pow(NOTES[i.coerceIn(0, NOTES.lastIndex)] / 12f)

/** What one answer of the service shows and when, worked out once per act. */
internal class HemPlan(t: Table) {
    var length = 0L
    var pinsAt = -1L
    var seat = -1; var line = -1; var mine = false
    var upAt = -1L; var runAt = -1L; var pullAt = -1L; var tautAt = -1L
    val closed = ArrayList<Int>(2); val closeAt = LongArray(2) { -1L }; var unfold = 0L
    var gain = 0; var countAt = -1L  // the points of this act, and when they are written down
    var waveAt = -1L
    var quiltAt = -1L
    val beats = ArrayList<Beat>()

    init {
        val g = t.game
        val n = g?.int("size", 5)?.coerceIn(2, 9) ?: 5
        val events = t.events.orEmpty()
        var x = 0L
        if (g != null && events.isEmpty() && g.str("phase") == "play" && g.ints("edges").all { it < 0 }) {
            pinsAt = PINS
            for (r in 0..n) beats += Beat(PINS + r * PIN_ROW + PIN_FALL - 40, R.raw.pin, 0.85f + 0.06f * r, 0.5f)
            x = PINS + n * PIN_ROW + PIN_FALL + 80
        }
        var quick = 1f
        for (e in events) when (e.type) {
            "line" -> {
                line = e.d.int("edge").takeIf { it in 0 until linesOf(n) } ?: continue
                seat = e.seat; mine = e.seat == t.you
                val run = events.firstOrNull { it.type == "close" }?.d?.int("run", 1) ?: 1
                quick = 1f / (1f + 0.18f * (run - 1).coerceIn(0, 7)) // a long row goes faster and faster
                fun ms(m: Long) = (m * quick).toLong()
                // Mine lies there as a loose thread already and is only pulled tight; another's is sewn before the eyes.
                if (mine) pullAt = x else { upAt = x; runAt = x + ms(150); pullAt = runAt + ms(330) }
                tautAt = pullAt + ms(if (mine) 190 else 210)
                val (a, side) = besideOf(n, line)
                val place = (a / n + a % n + if (side == 1 || side == 2) 1 else 0) * 5 / (2 * n) // from the top left to the bottom right it sounds higher
                beats += Beat((tautAt - 85).coerceAtLeast(x), R.raw.stitch, note(place + (run - 1).coerceAtMost(4)), 0.62f, if (mine) Tap.PICK else null)
                x = tautAt + if (mine) 160 else 240
            }
            "close" -> {
                val k = closed.size
                if (k > 1) continue
                val run = e.d.int("run", 1)
                closed += e.d.int("box")
                unfold = (430 * quick).toLong()
                closeAt[k] = if (k == 0) maxOf(tautAt, 0L) + 30 else closeAt[0] + (130 * quick).toLong()
                beats += Beat(closeAt[k], R.raw.patch, note(1 + run), 0.7f, if (e.seat == t.you) Tap.THRESHOLD else Tap.PICK)
                if (e.d.int("points", 1) > 1) beats += Beat(closeAt[k] + unfold, R.raw.pluck, 2f, 0.4f)
                gain += e.d.int("points", 1); countAt = closeAt[k] + unfold * 6 / 10
                x = maxOf(x, closeAt[k] + unfold + 40)
                if (run >= 2) waveAt = closeAt[k] + unfold / 2
            }
            "forfeit" -> x += 360
            "gameOver" -> {
                quiltAt = x + 160
                val won = g?.obj("result")?.ints("winners").orEmpty().let { t.you >= 0 && t.you in it }
                beats += Beat(quiltAt, R.raw.hoop, 1f, 0.8f, Tap.LOCK)
                beats += Beat(quiltAt + QUILT - 100, if (won) R.raw.won else R.raw.ended, tap = if (won) Tap.LOCK else null)
                x = quiltAt + QUILT + SHINE
            }
        }
        if (waveAt >= 0) x = maxOf(x, waveAt + 420)
        length = x
    }
}

/** Hemline through the reel: every stitch is seen, and every patch that comes of it. */
fun hemlineScript(t: Table): Script = HemPlan(t).let { Script(it.length, it.beats) }

// ---- words

fun hemlinePoints(n: Int) = if (n == 1) "1 point" else "$n points"

/** The twist, as the lobby names it. */
val hemlineTwist = "Gold thread" to "Three patches are marked with gold from the start. Each of them counts three."
const val hemlineHint = "Which patches have two sides sewn already: a third one gives the patch away."

fun hemlineRules(twist: Boolean): List<String> = listOfNotNull(
    "Take turns. A turn is one line between two pins that stand beside each other, level or upright.",
    "Whoever sews the fourth side of a patch keeps it, whoever sewed the other three, and sews another line. One line can close two patches.",
    "Two people play on a cloth of five by five patches, three or four on six by six.",
    "Three patches are marked with gold from the start. Each of them counts three.".takeIf { twist },
    "When every line is sewn, the most points win. Equal points share the place; if everybody is even, it is a draw.",
    "Whoever leaves keeps the patches they have closed, and the others play on.",
)

// ---- drawing

private val LINEN_DAY = Color(0xFFEFE8D8)
private val LINEN_NIGHT = Color(0xFF3A372F)
private val HOOP_DAY = Color(0xFFC1935C)
private val HOOP_NIGHT = Color(0xFF7C5D3B)
private val BRASS = Color(0xFFD9B25A)
private val GOLD_DAY = Color(0xFFD79A12)
private val GOLD_NIGHT = Color(0xFFF1BE4B)

/** The weave of a seat's cloth, added to [to]: dots, checks, a zigzag or slanting stripes. The first two are filled, the others drawn as strokes. */
private fun weave(seat: Int, to: Path, at: Offset, s: Float) {
    when (seat and 3) {
        0 -> for (r in 0..2) for (k in 0 until if (r == 1) 2 else 3) {
            val c = at + Offset(s * (if (r == 1) 0.35f + 0.3f * k else 0.2f + 0.3f * k), s * (0.22f + 0.28f * r))
            to.addOval(Rect(c, s * 0.072f))
        }
        1 -> { val q = s / 4; for (r in 0..3) for (k in 0..3) if ((r + k) % 2 == 1) to.addRect(Rect(at + Offset(k * q, r * q), Size(q, q))) }
        2 -> for (r in 0..2) {
            val y = at.y + s * (0.27f + 0.27f * r)
            to.moveTo(at.x, y)
            for (k in 1..6) to.lineTo(at.x + s * k / 6, y - if (k % 2 == 1) s * 0.14f else 0f)
        }
        else -> for (k in 1..7) { // the lines x + y = k * s / 4 inside the patch
            val d = k * s / 4
            to.moveTo(at.x + maxOf(0f, d - s), at.y + minOf(d, s)); to.lineTo(at.x + minOf(d, s), at.y + maxOf(0f, d - s))
        }
    }
}
private fun strokeOf(seat: Int, s: Float) = if (seat and 3 == 2) s * 0.052f else s * 0.062f

/** The short stitches that hold a thread down, across it: one, two or three, or a cross; so a line says whose it is without its colour. */
private fun ties(seat: Int, to: Path, a: Offset, b: Offset, p: Float, grown: Float = 1f) {
    val u = (b - a) / p; val v = Offset(-u.y, u.x)
    val h = p * 0.1f * grown
    fun tie(x: Float) { val m = a + (b - a) * x; to.moveTo(m.x - v.x * h, m.y - v.y * h); to.lineTo(m.x + v.x * h, m.y + v.y * h) }
    when (seat and 3) {
        0 -> tie(0.5f)
        1 -> { tie(0.4f); tie(0.6f) }
        2 -> { tie(0.32f); tie(0.5f); tie(0.68f) }
        else -> {
            val m = a + (b - a) * 0.5f
            fun arm(d: Offset) { to.moveTo(m.x - d.x, m.y - d.y); to.lineTo(m.x + d.x, m.y + d.y) }
            arm((u + v) * (h * 0.95f)); arm((u - v) * (h * 0.95f))
        }
    }
}

/** Colours of one drawing, worked out once. */
private class HemLook(val dyes: List<Dye>, val dark: Boolean, val linen: Color, val gold: Color, val pin: Color, val chalk: Color, val warn: Color, val steel: Color) {
    fun thread(seat: Int) = dyes[seat and 3].solid
    fun patch(seat: Int) = dyes[seat and 3].cloth
    fun print(seat: Int) = lerp(dyes[seat and 3].cloth, dyes[seat and 3].onCloth, if (dark) 0.34f else 0.42f)
    fun back(seat: Int) = lerp(dyes[seat and 3].cloth, linen, 0.42f)
    fun tie(seat: Int) = lerp(dyes[seat and 3].solid, if (dark) Color.Black else Color.White, 0.55f)
}

/** Paths that are drawn again and again: made once, never in a frame. */
private class HemInk {
    /** A needle of the length one that points to the right, its tip at zero. */
    val needle = Path().apply { moveTo(0f, 0f); quadraticTo(-0.35f, -0.045f, -0.92f, -0.05f); quadraticTo(-1.02f, 0f, -0.92f, 0.05f); quadraticTo(-0.35f, 0.045f, 0f, 0f); close() }
    val thread = Path(); val ties = Path(); val fold = Path(); val flap = Path(); val part = Path(); val hem = Path()
    val measure = PathMeasure()
}

/** A thread between two points that hangs through by [sag]; one that runs down hangs to the side, so its slack is seen. */
private fun slack(path: Path, a: Offset, b: Offset, sag: Float) {
    path.reset(); path.moveTo(a.x, a.y)
    val m = (a + b) / 2f
    val level = abs(b.x - a.x) >= abs(b.y - a.y)
    path.quadraticTo(m.x + if (level) 0f else sag * 2, m.y + if (level) sag * 2 else 0f, b.x, b.y)
}

private const val NEEDLE = 0.68f // its length, and how far its tip is before the pin when the thread's end lies on it
private const val TIP = 0.56f
private fun DrawScope.needle(ink: HemInk, tip: Offset, angle: Float, long: Float, steel: Color, alpha: Float = 1f) {
    if (alpha <= 0.01f) return
    withTransform({ translate(tip.x + long * 0.05f, tip.y + long * 0.09f); rotate(angle, Offset.Zero); scale(long, long * 1.25f, Offset.Zero) }) { drawPath(ink.needle, Color.Black.copy(alpha = 0.22f * alpha)) }
    withTransform({ translate(tip.x, tip.y); rotate(angle, Offset.Zero); scale(long, long * 1.25f, Offset.Zero) }) {
        drawPath(ink.needle, steel.copy(alpha = alpha))
        drawLine(Color.White.copy(alpha = 0.6f * alpha), Offset(-0.12f, -0.006f), Offset(-0.74f, -0.016f), 0.016f)
        drawLine(Color.Black.copy(alpha = 0.6f * alpha), Offset(-0.82f, 0f), Offset(-0.93f, 0f), 0.028f, StrokeCap.Round)
    }
}
private fun angleOf(d: Offset) = atan2(d.y, d.x) * 180f / PI.toFloat()

/** The gold thread of the twist: a star of eight rays. On a patch it is sewn onto a round of linen, so that it shines on every cloth. */
private fun DrawScope.star(at: Offset, r: Float, gold: Color, ground: Color, worn: Boolean) {
    if (worn) {
        drawCircle(Color.Black.copy(alpha = 0.22f), r * 1.34f, at + Offset(r * 0.06f, r * 0.14f))
        drawCircle(gold, r * 1.34f, at); drawCircle(ground, r * 1.2f, at)
    }
    fun rays(w: Float, color: Color) {
        for (k in 0 until 4) {
            val a = k * PI.toFloat() / 4; val l = if (k % 2 == 0) r else r * 0.68f
            val d = Offset(kotlin.math.cos(a), sin(a)) * l
            drawLine(color, at - d, at + d, w, StrokeCap.Round)
        }
    }
    rays(r * 0.36f, ground)
    rays(r * 0.18f, gold)
    drawCircle(ground, r * 0.22f, at); drawCircle(gold, r * 0.13f, at)
}

private fun DrawScope.pin(at: Offset, r: Float, color: Color, alpha: Float = 1f, high: Float = 0f) {
    drawCircle(Color.Black.copy(alpha = 0.28f * alpha / (1f + high / r * 0.2f)), r * (1.05f + high / r * 0.04f), at + Offset(r * 0.35f + high * 0.3f, r * 0.55f))
    drawCircle(color.copy(alpha = alpha), r, at - Offset(0f, high))
    drawCircle(Color.White.copy(alpha = 0.75f * alpha), r * 0.3f, at - Offset(r * 0.3f, r * 0.34f + high))
}

/** The settled cloth as a few paths: every colour of thread and cloth is one path, however many there are. */
private class Sewn(g: HemGeo, edges: List<Int>, boxes: List<Int>, gold: List<Int>, leaveOut: Set<Int>, noLine: Int, hints: Boolean) {
    val chalk = Path(); val risk = Path(); val ready = Path()
    val threads = List(4) { Path() }; val knots = List(4) { Path() }
    val grounds = List(4) { Path() }; val prints = List(4) { Path() }
    val hem = Path(); val light = Path(); val shade = Path()
    val stars = gold.filter { it in boxes.indices }.map { g.corner(it) + Offset(g.p / 2, g.p / 2) to boxes[it] }
    val goldHem = Path()

    init {
        for (e in edges.indices) {
            val (a, b) = g.ends(e)
            val x = g.pin(a); val y = g.pin(b)
            val s = edges[e]
            if (s < 0 || e == noLine) { chalk.moveTo(x.x, x.y); chalk.lineTo(y.x, y.y) }
            else { threads[s and 3].moveTo(x.x, x.y); threads[s and 3].lineTo(y.x, y.y); ties(s, knots[s and 3], x, y, g.p) }
        }
        for (b in boxes.indices) {
            val at = g.corner(b)
            val s = boxes[b]
            if (s >= 0 && b !in leaveOut) {
                val o = at + Offset(PATCH * g.p, PATCH * g.p); val w = g.p * (1 - 2 * PATCH)
                grounds[s and 3].addRect(Rect(o, Size(w, w)))
                weave(s, prints[s and 3], o, w)
                hemOf(hem, o, w)
                light.moveTo(o.x, o.y + w); light.lineTo(o.x, o.y); light.lineTo(o.x + w, o.y)
                shade.moveTo(o.x + w, o.y); shade.lineTo(o.x + w, o.y + w); shade.lineTo(o.x, o.y + w)
            } else if (s < 0) {
                if (b in gold) { val i = 0.2f * g.p; goldHem.addRect(Rect(at + Offset(i, i), Size(g.p - 2 * i, g.p - 2 * i))) }
                if (hints) {
                    val shut = sidesOf(g.n, b).count { edges.getOrElse(it) { -1 } >= 0 }
                    val i = 0.15f * g.p; val w = g.p - 2 * i
                    if (shut == 2) for (k in 1..5) { val d = k * w / 3; risk.moveTo(at.x + i + maxOf(0f, d - w), at.y + i + minOf(d, w)); risk.lineTo(at.x + i + minOf(d, w), at.y + i + maxOf(0f, d - w)) }
                    if (shut == 3) ready.addRect(Rect(at + Offset(i, i), Size(w, w)))
                }
            }
        }
    }
}
/** The strokes of one size of cloth, made once. */
private class Pens(p: Float, w: Float, dp: Float) {
    val zigzag = Stroke(strokeOf(2, w), join = StrokeJoin.Miter); val stripes = Stroke(strokeOf(3, w), join = StrokeJoin.Miter)
    fun print(seat: Int) = if (seat and 3 == 2) zigzag else stripes
    val hem = Stroke(0.026f * p, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.085f * p, 0.06f * p)), cap = StrokeCap.Round)
    val tie = Stroke(0.04f * p, cap = StrokeCap.Round)
    val ring = Stroke(1.5f * dp)
    val best = Stroke(0.055f * p)
    val running = Stroke(1.4f * dp, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6 * dp, 5 * dp)))
}

/** A patch that falls open in this act: its weave, its seam and its corners, from the one at the new line's first pin round to the last. */
private class Unfold(g: HemGeo, box: Int, line: Int, seat: Int, val w: Float) {
    val o = g.corner(box) + Offset(PATCH * g.p, PATCH * g.p)
    val print = Path().also { weave(seat, it, o, w) }
    val seam = Path().also { hemOf(it, o, w) }
    private val round = floatArrayOf(o.x, o.y, o.x + w, o.y, o.x + w, o.y + w, o.x, o.y + w)
    private val first = g.pin(g.first(line)).let { pin -> (0..3).minBy { k -> (Offset(round[2 * k], round[2 * k + 1]) - pin).getDistanceSquared() } }
    fun corner(k: Int) = ((first + k) % 4).let { Offset(round[2 * it], round[2 * it + 1]) }
}

/** What the service offers at this moment, for a hand that is already on the cloth. */
private class Now(val id: String, val legal: Map<Int, JsonObject>, val busy: Boolean)

/** How far a patch stays inside its four lines, and its seam inside of it, in pins' distances. */
private const val PATCH = 0.085f
private fun hemOf(to: Path, o: Offset, w: Float) { val i = w * 0.085f; to.addRect(Rect(o + Offset(i, i), Size(w - 2 * i, w - 2 * i))) }

private fun DrawScope.hem(path: Path, pens: Pens, color: Color, alpha: Float = 1f) = drawPath(path, color.copy(alpha = 0.72f * alpha), style = pens.hem)

@Composable
fun Hemline(t: Table, names: List<String>, busy: Boolean, send: (JsonObject) -> Unit, header: @Composable () -> Unit, hints: Boolean = false) {
    val newest = t.game ?: return
    val reel = reelFor(t)
    val act = reel.act
    val game = act.game ?: newest
    val n = game.int("size", 5).coerceIn(2, 9)
    val edges = game.ints("edges").let { if (it.size == linesOf(n)) it else List(linesOf(n)) { -1 } }
    val boxes = game.ints("boxes").let { if (it.size == n * n) it else List(n * n) { -1 } }
    val gold = game.ints("gold")
    val row = game.ints("run") // the patches this turn has closed so far, in their order
    val players = game.objs("players")
    val me = t.you
    val turn = game.int("turn")
    val over = game.str("phase") == "over"
    val live = reel.current && !reel.playing // the board shows the newest table and stands still
    val events = act.events.orEmpty()
    val still = Ui.still
    val brief = LocalDensity.current.fontScale > 1.3f // very large text has room for one short line under the cloth; the bar below it says whose turn it is
    val tap = haptics()
    val c = Ui.c
    val dyes = (0..3).map { seatDye(it) }
    val plan = remember(act.id, act.rev) { HemPlan(act) }
    // The points are written down when the patch lies in its frame, not before it is seen.
    val counted by remember(plan, reel) { derivedStateOf { reel.ms == REST || reel.ms >= plan.countAt } }
    fun pointsOf(pl: JsonObject) = (pl.int("points", 0) - if (!counted && pl.int("seat") == plan.seat) plan.gain else 0).coerceAtLeast(0)
    val ink = remember { HemInk() }
    val look = remember(c.dark, c.bg) {
        HemLook(dyes, c.dark, if (c.dark) LINEN_NIGHT else LINEN_DAY, if (c.dark) GOLD_NIGHT else GOLD_DAY, if (c.dark) Color(0xFFE9E4D8) else Color(0xFF4A4640),
            c.text.copy(alpha = if (c.dark) 0.34f else 0.30f), c.warn, if (c.dark) Color(0xFFDDE2EA) else Color(0xFF4C525D))
    }

    // What may be sewn is what the service offers, read from the newest table at the moment of the touch.
    val legal = remember(t.id, t.rev) { newest.objs("legal").filter { it.str("type") == "line" }.associateBy { it.int("edge") } }
    val myTurn = !over && me >= 0 && newest.int("turn") == me && legal.isNotEmpty()
    // The table can change while a finger is on the cloth: what the hand asks is asked of the newest one, not of the one it began on.
    val now = rememberUpdatedState(Now(t.id, legal, busy))
    fun free(e: Int) = reel.current && !reel.playing && now.value.id == t.id && e in now.value.legal

    var aim by remember(t.id) { mutableIntStateOf(-1) }        // the line under my finger
    var note by remember(t.id) { mutableStateOf<String?>(null) }
    var sent by remember(t.id) { mutableIntStateOf(-1) }       // on its way to the service: a loose thread until the answer pulls it tight
    var from by remember(t.id) { mutableIntStateOf(-1) }       // drawing from this pin
    var finger by remember(t.id) { mutableStateOf(Offset.Unspecified) } // read in the drawing only
    LaunchedEffect(t.id, t.rev) { sent = -1; note = null }
    LaunchedEffect(sent, busy) { if (sent >= 0 && !busy) { delay(300); sent = -1 } } // the service said no, or nobody took it: the thread is gone again

    fun sew(e: Int): Boolean {
        if (now.value.busy || sent >= 0 || !free(e)) return false
        sent = e; note = null; tap.play(Tap.SEND)
        send(action("line") { put("edge", e) })
        return true
    }
    val hand = rememberUpdatedState<suspend AwaitPointerEventScope.(PointerInputChange) -> Unit>(gesture@{ down -> // the newest table, read when the finger comes down
        if (!reel.current || reel.playing) {
            // A touch shows the present at once. In my own row it is the next stitch as well; after another's line it must never be one.
            val mine = reel.playing && plan.mine && reel.current && myTurn
            reel.skip()
            if (!mine) return@gesture
        }
        val g = HemGeo(size.width.toFloat(), n)
        val start = g.pinAt(down.position, 0.32f)
        fun follow(at: Offset) {
            if (start >= 0 && from < 0 && (at - down.position).getDistance() > 0.2f * g.p) from = start
            finger = at
            val e = if (from >= 0) g.next(from, at).let { if (it >= 0) g.between(from, it) else -1 } else g.nearest(at, { free(it) })
            val line = if (e >= 0 && free(e)) e else -1
            if (line != aim) { aim = line; if (line >= 0) tap.play(Tap.PICK) }
        }
        try {
            follow(down.position)
            var at = down.position
            while (true) {
                val e = awaitPointerEvent()
                val ch = e.changes.firstOrNull { it.id == down.id } ?: return@gesture
                if (ch.isConsumed || now.value.id != t.id) return@gesture
                at = ch.position
                follow(at)
                if (!ch.pressed) break
            }
            when {
                aim >= 0 -> sew(aim)
                from >= 0 || now.value.legal.isEmpty() -> Unit // let go between the pins: nothing has happened
                g.pinAt(at, 0.14f) >= 0 -> note = if (brief) "Tap between two pins" else "Touch between two pins, or draw from one pin to the next."
                g.nearest(at) { edges[it] >= 0 } >= 0 -> { note = if (brief) "Sewn already" else "That line is sewn already."; tap.play(Tap.ERROR) }
            }
        } finally { aim = -1; from = -1; finger = Offset.Unspecified }
    })

    // Live: where my needle is goes to the others at once; theirs is shown over the cloth.
    TellOnChange("needle", aim, live && !over && turn == me)
    val theirs = !over && live && turn >= 0 && turn != me
    val theirAim = if (theirs) signOf(turn, "needle")?.value?.takeIf { it in edges.indices && edges[it] < 0 } ?: -1 else -1
    val hover = remember { Animatable(1f) }
    LaunchedEffect(theirAim) { if (still) hover.snapTo(1f) else { hover.snapTo(0f); hover.animateTo(1f, tween(170)) } }

    // ---- words

    fun who(seat: Int) = nameAt(names, seat)
    fun place(line: Int): String { val (b, s) = besideOf(n, line); return "the ${sideNames[s]} of row ${b / n + 1}, patch ${b % n + 1}" }
    val left = edges.count { it < 0 }
    val timed = LocalTurnClock.current != null
    val said = run {
        val closing = events.filter { it.type == "close" }
        val last = events.lastOrNull { it.type == "close" || it.type == "line" || it.type == "forfeit" } ?: return@run null
        val name = who(last.seat)
        val mine = last.seat == me
        when {
            brief && last.type == "forfeit" -> "$name left."
            brief && closing.isNotEmpty() -> closing.last().d.int("run", 1).let { many -> if (many > 1) "$many in a row" else if (closing.any { it.d.int("points", 1) > 1 }) "A gold patch: three" else if (mine) "Closed. Sew again." else "$name closed one" }
            brief && !mine -> "$name sewed a line"
            last.type == "forfeit" -> "$name left. Their patches stay."
            closing.isNotEmpty() -> {
                val many = closing.last().d.int("run", 1)
                val golden = closing.any { it.d.int("points", 1) > 1 }
                val what = if (many > 1) "$many in a row" else if (golden) "a gold patch" else "a patch"
                if (mine) (if (golden && many == 1) "Gold: three points." else "You closed $what.") + (if (over) "" else " Sew another line.") else "$name closed $what." + if (over) "" else " They sew again."
            }
            mine -> null
            else -> "$name sewed ${place(last.d.int("edge"))}."
        }
    }
    val risky = hints && aim >= 0 && legal[aim]?.flag("risk") == true
    val status = note ?: when {
        risky -> if (brief) "That gives one away." else "This leaves a patch with only one side open."
        over -> said ?: ""
        said == null && turn == me && me >= 0 -> if (brief) "Tap between two pins" else "Touch between two pins, or draw from pin to pin."
        // The turn clock runs above these words: there they keep to one line, and the bar says whose turn it is.
        myTurn && live && said != null && !plan.mine && !brief && (!timed || said.length < 34) -> "$said Your\u00A0turn." // the two words stay together when the line breaks
        said != null -> said
        turn >= 0 -> if (brief) "Looking for a line" else "${who(turn)} is looking for a line."
        else -> ""
    }
    val spoken = buildString {
        append("Hemline: a cloth of $n by $n patches. ")
        append(players.joinToString(", ") { "${who(it.int("seat"))} ${hemlinePoints(it.int("points", 0))}" })
        append(". ").append(if (left == 1) "1 line is open." else "$left lines are open.")
        val last = game.int("last")
        if (last in edges.indices && edges[last] >= 0) append(" The last line: ${place(last)}, by ${within(who(edges[last]))}.")
    }

    // ---- the stage

    val result = game.obj("result")
    val winners = if (over) result?.ints("winners").orEmpty() else emptyList()
    // It can end in the middle: everybody but one has left. Then nothing is finished, and nobody is told so.
    val cut = over && edges.any { it < 0 }
    val gone = players.filter { it.flag("out") }.map { it.int("seat") }
    val fresh = plan.pinsAt >= 0
    val shownTurn = if (reel.playing && !plan.mine) (events.firstOrNull { it.seat >= 0 }?.seat ?: turn) else turn
    val mineNow = myTurn && live
    val won = players.firstOrNull { it.int("seat") == me }?.int("points", 0) ?: 0

    GameStage(
        kind = "boxes",
        light = if (!over && shownTurn >= 0) seatColor(shownTurn) else c.text2,
        opening = if (fresh) t.id else null,
        cast = players.map { it.int("seat") to who(it.int("seat")) },
        ending = if (over && t.status == "done") finishOf("boxes", newest.obj("result"), names, me, if (cut) (if (gone.size == 1) "${who(gone[0])} left." else "The others left.") + (if (me in winners) " The cloth is yours." else "") else if (me in winners) "${hemlinePoints(won)}, sewn into one quilt." else "The quilt is finished.") else null,
        ready = !reel.playing,
        header = header,
        controlsHeight = 112.dp,
        slimHeight = slimControls("boxes"),
        seats = {
            SeatRow(players.map { pl ->
                val s = pl.int("seat")
                val now = pointsOf(pl); val goal = if (players.size == 2) (n * n + 2 * gold.size) / 2 + 1 else 0 // a gold patch is worth three
                SeatChip(s, who(s), listOf(hemlinePoints(now), t.presence(s).ifEmpty { if (pl.flag("out")) "Left" else "" }).filter { it.isNotEmpty() }.joinToString(" · "), s == shownTurn && !over,
                    Points(now, goal, Stuff.PATCH, hemlinePoints(now), near = !over && now == goal - 1) { size -> plan.closed.lastOrNull()?.let { b -> HemGeo(size.minDimension, n).let { it.corner(b) + Offset(it.p / 2, it.p / 2) } } ?: Offset(size.width / 2, size.height / 2) })
            }, t.seats.orEmpty().map { it.account }, reel)
        },
        status = { StatusLine(status, color = if (risky) c.warn else c.text2) },
        board = {
            Box(Modifier.fillMaxSize().semantics { contentDescription = spoken }
                // Keyed on nothing: a room update never cancels a finger that is already on the cloth; each touch reads the newest table.
                .pointerInput(Unit) { awaitEachGesture { val down = awaitFirstDown(); hand.value(this, down) } }) {
                // How far the cloth has become a quilt: 0 in the hoop, 1 finished. Read while drawing only.
                fun lifted(ms: Long) = if (!over) 0f else if (ms == REST || plan.quiltAt < 0) 1f else inOut(span(ms, plan.quiltAt, plan.quiltAt + QUILT))
                // The banner comes down over the cloth and the result rises from below: the quilt gives way and lies whole between them.
                val clear = if (over && t.status == "done" && !reel.playing) LocalClear.current else null
                val share by animateFloatAsState(clear?.share ?: 1f, tween(if (still) 0 else 620), label = "the quilt gives way")
                val toX by animateFloatAsState(clear?.x?.value ?: 0f, tween(if (still) 0 else 620), label = "to the side")
                val toY by animateFloatAsState(clear?.y?.value ?: 0f, tween(if (still) 0 else 620), label = "up or down")
                Box(Modifier.fillMaxSize().graphicsLayer {
                    scaleX = share; scaleY = share; translationX = toX.dp.toPx(); translationY = toY.dp.toPx()
                }.testTag("cloth").graphicsLayer {
                    if (!over) return@graphicsLayer
                    val ms = reel.ms
                    val k = lifted(ms)
                    val up = if (ms == REST) 0f else sin(PI.toFloat() * k) // it comes up out of the hoop, sways and lies down again
                    scaleX = 1f + 0.05f * up - 0.03f * k; scaleY = scaleX; rotationZ = -2.2f * up; translationY = -0.02f * size.height * up
                }) {
                    Spacer(Modifier.fillMaxSize().padding(CLOTH_ROOM).drawWithCache { onDrawBehind { drawRoundRect(Color.Black.copy(alpha = if (c.dark) 0.45f else 0.18f), Offset(1.dp.toPx(), 4.dp.toPx()), size, CornerRadius(5.dp.toPx())) } })
                    Spacer(Modifier.fillMaxSize().padding(CLOTH_ROOM).clip(androidx.compose.foundation.shape.RoundedCornerShape(3.dp)).cloth(look.linen))
                    // With movement off the act only waits: what it brought lies there from its first moment.
                    val moving = if (reel.playing && !still) plan.closed.toSet() else emptySet()
                    val noLine = if (reel.playing && !still) plan.line else -1
                    // Everything that lies still: drawn again only when a new act begins or ends.
                    Spacer(Modifier.fillMaxSize().drawWithCache {
                        val g = HemGeo(size.width, n)
                        val sewn = Sewn(g, edges, boxes, gold, moving, noLine, hints && me >= 0 && !over)
                        val p = g.p; val w = p * (1 - 2 * PATCH)
                        val pens = Pens(p, w, density)
                        val chalk = Stroke(1.3.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.5.dp.toPx(), 5.dp.toPx())))
                        onDrawBehind {
                            drawPath(sewn.risk, look.warn.copy(alpha = if (look.dark) 0.34f else 0.30f), style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
                            drawPath(sewn.ready, look.thread(me.coerceAtLeast(0)).copy(alpha = 0.20f))
                            drawPath(sewn.chalk, look.chalk, style = chalk)
                            drawPath(sewn.goldHem, look.gold.copy(alpha = 0.9f), style = Stroke(0.03f * p, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.09f * p, 0.075f * p))))
                            for (s in 0..3) {
                                translate(0.02f * p, 0.035f * p) { drawPath(sewn.grounds[s], Color.Black.copy(alpha = 0.20f)) }
                                drawPath(sewn.grounds[s], look.patch(s))
                                if (s < 2) drawPath(sewn.prints[s], look.print(s)) else drawPath(sewn.prints[s], look.print(s), style = pens.print(s))
                            }
                            drawPath(sewn.light, Color.White.copy(alpha = 0.22f), style = Stroke(0.03f * p))
                            drawPath(sewn.shade, Color.Black.copy(alpha = 0.20f), style = Stroke(0.03f * p))
                            hem(sewn.hem, pens, dyes[0].onCloth)
                            for ((at, s) in sewn.stars) star(at, 0.2f * p, look.gold, look.linen, s >= 0)
                            for (s in 0..3) { cord(sewn.threads[s], look.thread(s), 0.105f * p); drawPath(sewn.knots[s], look.tie(s), style = pens.tie) }
                        }
                    })
                    // What moves: the stitch, the patches it closes, the wave through the row, the quilt's shine, the needles in the air.
                    Spacer(Modifier.fillMaxSize().drawWithCache {
                        val g = HemGeo(size.width, n)
                        val p = g.p; val w = p * (1 - 2 * PATCH)
                        val pens = Pens(p, w, density)
                        val opened = if (plan.line < 0) emptyList() else plan.closed.filter { it in boxes.indices }.map { Unfold(g, it, plan.line, plan.seat, w) }
                        val others = Path(); val best = Path(); val bestHem = Path()
                        if (over) for (b in boxes.indices) if (boxes[b] >= 0) {
                            val r = Rect(g.corner(b) + Offset(PATCH * p, PATCH * p), Size(w, w))
                            if (boxes[b] in winners || winners.isEmpty()) { best.addRect(r); bestHem.addRect(r.inflate(0.02f * p)) } else others.addRect(r)
                        }
                        val edge = CLOTH_ROOM.toPx() + 0.02f * size.width
                        // Sewn on from the middle of a side, so that all four corners are whole.
                        val binding = Path().apply { moveTo(size.width / 2, edge); lineTo(size.width - edge, edge); lineTo(size.width - edge, size.height - edge); lineTo(edge, size.height - edge); lineTo(edge, edge); close() }
                        val bound = if (winners.isNotEmpty()) look.patch(winners[0]) else c.text2
                        val onBound = if (winners.isNotEmpty()) dyes[winners[0] and 3].onCloth else c.bg
                        val seam = Stroke(0.04f * size.width, join = StrokeJoin.Miter)
                        val sheen = Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.62f), Color.Transparent), Offset(0f, 0f), Offset(size.width * 0.45f, 0f))
                        val wave = row.asReversed().filter { it in boxes.indices }.toIntArray()
                        onDrawBehind {
                            val ms = reel.ms
                            if (ms != REST) {
                                for (k in opened.indices) unfold(ink, look, pens, plan, k, ms, opened[k], if (plan.closed[k] in gold) 0.2f * p else 0f)
                                if (plan.waveAt in 0..ms) for (i in wave.indices) {
                                    val at = g.corner(wave[i]) + Offset(p / 2, p / 2)
                                    val x = span(ms, plan.waveAt + i * 38L, plan.waveAt + i * 38L + 260)
                                    if (x > 0f && x < 1f) { val s = w * (1f + 0.10f * sin(PI.toFloat() * x)); drawRect(Color.White.copy(alpha = 0.42f * (1 - x)), at - Offset(s / 2, s / 2), Size(s, s)) }
                                }
                                if (plan.line >= 0) stitch(ink, look, pens, plan, ms, g)
                            }
                            // The last line of somebody else beats once when it is tight, so that nobody misses it.
                            if (ms != REST && plan.line >= 0 && !plan.mine && ms > plan.tautAt) {
                                val x = span(ms, plan.tautAt, plan.tautAt + PULSE)
                                if (x < 1f) { drawLine(look.thread(plan.seat).copy(alpha = 0.42f * (1 - x)), g.pin(g.first(plan.line)), g.pin(g.second(plan.line)), p * (0.12f + 0.42f * out3(x)), StrokeCap.Round) }
                            }
                            val k = lifted(ms)
                            if (k > 0f) {
                                drawPath(others, look.linen.copy(alpha = 0.40f * k))
                                drawPath(bestHem, look.gold.copy(alpha = k), style = pens.best)
                                if (ms != REST) {
                                    // One band of light goes over the winner's patches.
                                    val x = span(ms, plan.quiltAt + QUILT - 200, plan.quiltAt + QUILT + SHINE - 80)
                                    if (x > 0f && x < 1f) clipPath(best) { translate(size.width * (-0.5f + 1.7f * x), 0f) { drawRect(sheen, Offset.Zero, Size(size.width * 0.45f, size.height)) } }
                                }
                                ink.part.reset(); ink.measure.setPath(binding, false); ink.measure.getSegment(0f, ink.measure.length * k, ink.part, true)
                                drawPath(ink.part, bound, style = seam)
                                drawPath(ink.part, onBound.copy(alpha = 0.75f), style = pens.running)
                            }
                            // Threads that are not sewn yet: on its way, under my finger, or over the cloth in another's hand.
                            fun loose(line: Int, seat: Int, alpha: Float, sag: Float) {
                                slack(ink.thread, g.pin(g.first(line)), g.pin(g.second(line)), sag * p)
                                cord(ink.thread, look.thread(seat).copy(alpha = alpha), 0.085f * p, alpha > 0.9f)
                            }
                            if (ms == REST && me >= 0) {
                                val at = finger
                                if (sent >= 0) loose(sent, me, 1f, SAG)
                                else if (from >= 0 && at.isSpecified) {
                                    val a = g.pin(from)
                                    val b = if (aim >= 0) g.pin(if (g.first(aim) == from) g.second(aim) else g.first(aim)) else at
                                    val far = (b - a).getDistance()
                                    if (far > 0.1f * p) {
                                        slack(ink.thread, a, b, if (aim >= 0) 0.03f * p else minOf(0.16f * p, far * 0.12f))
                                        cord(ink.thread, look.thread(me).copy(alpha = if (aim >= 0) 1f else 0.7f), 0.085f * p)
                                        needle(ink, b + (b - a) / far * (TIP * p), angleOf(b - a), NEEDLE * p, look.steel)
                                    }
                                } else if (aim >= 0) {
                                    loose(aim, me, 0.92f, SAG)
                                    val b = g.pin(g.second(aim)); val d = (b - g.pin(g.first(aim))) / p
                                    needle(ink, b + d * (TIP * p), angleOf(d), NEEDLE * p, look.steel)
                                }
                            }
                            if (theirAim >= 0) {
                                val x = hover.value
                                loose(theirAim, turn, 0.55f * x, SAG)
                                val b = g.pin(g.second(theirAim)); val d = (b - g.pin(g.first(theirAim))) / p
                                needle(ink, b + d * ((TIP - 0.25f + 0.25f * x) * p), angleOf(d), NEEDLE * p, look.steel, 0.85f * x)
                            }
                        }
                    })
                    // The pins: at the start they fall into the cloth row by row; in a quilt there are none any more.
                    Spacer(Modifier.fillMaxSize().graphicsLayer { alpha = if (over) 1f - span(reel.ms.let { if (it == REST || plan.quiltAt < 0) QUILT else it - plan.quiltAt }, 0, 260) else 1f }.drawWithCache {
                        val g = HemGeo(size.width, n)
                        val r = 0.075f * g.p
                        val rim = Stroke(1.2.dp.toPx())
                        onDrawBehind {
                            val ms = if (fresh) reel.ms else REST
                            for (i in 0 until (n + 1) * (n + 1)) {
                                if (ms == REST) { pin(g.pin(i), r, look.pin); continue }
                                val at = plan.pinsAt + (i / (n + 1)) * PIN_ROW + (i % (n + 1)) * 14L
                                val x = span(ms, at, at + PIN_FALL)
                                if (x <= 0f) continue
                                pin(g.pin(i), r * (1f + 0.9f * (1 - x)), look.pin, minOf(1f, x * 3f), (1 - x * x) * 2.4f * g.p)
                                val ring = span(ms, at + PIN_FALL, at + PIN_FALL + 220)
                                if (x >= 1f && ring < 1f) drawCircle(look.pin.copy(alpha = 0.35f * (1 - ring)), r * (1.2f + 2.4f * ring), g.pin(i), style = rim)
                            }
                        }
                    })
                }
                // The hoop lies over the cloth and opens when it is finished.
                Spacer(Modifier.fillMaxSize().graphicsLayer { if (over) { val k = lifted(reel.ms); alpha = 1f - out3(k); scaleX = 1f + 0.09f * k; scaleY = scaleX } }.drawWithCache { val g = HemGeo(size.width, n); onDrawBehind { hoop(g, if (c.dark) HOOP_NIGHT else HOOP_DAY, c.dark) } })
                // One named place for each patch: a screen reader goes from patch to patch and sews its sides; touch goes to the cloth above.
                Patches(n) { b ->
                    val four = sidesOf(n, b)
                    val open = four.indices.filter { edges[four[it]] < 0 }
                    val words = "Row ${b / n + 1}, patch ${b % n + 1}: " + (if (boxes[b] >= 0) "closed by ${within(who(boxes[b]))}" else four.indices.joinToString(", ") { "${sideNames[it]} ${if (edges[four[it]] < 0) "open" else "sewn"}" }) +
                        (if (b in gold) ". Gold, it counts three" else "") + if (hints && !over && open.size == 2) ". Two sides are sewn: a third one gives it away" else ""
                    val acts = if (busy || !live) emptyList() else open.filter { four[it] in legal }.map { s -> // nothing is offered that would not be done
                        val l = legal.getValue(four[s])
                        val more = if (l.int("closes", 0) > 0) ", which closes ${if (l.int("closes") > 1) "two patches" else "a patch"}" else if (hints && l.flag("risk")) ", which leaves a patch with one side open" else ""
                        CustomAccessibilityAction("Sew ${sideNames[s]}$more") { sew(four[s]) }
                    }
                    Modifier.semantics { contentDescription = words; customActions = acts }
                }
            }
        },
        controls = { slim ->
            Column(Modifier.fillMaxSize(), Arrangement.spacedBy(6.dp)) {
                val open = if (left == 1) "1 line left" else "$left lines left"
                if (!slim) Row(Modifier.fillMaxWidth().weight(1f).clip(Shape.l).background(c.surface).border(1.dp, c.line, Shape.l).padding(horizontal = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    val s = (if (over && winners.isNotEmpty()) winners[0] else if (shownTurn >= 0) shownTurn else me).coerceIn(0, 3)
                    Canvas(Modifier.size(28.dp)) { swatch(s, look) }
                    Say(if (cut) "The game is over" else if (over) "The quilt is finished" else if (mineNow) "Your turn" else if (shownTurn >= 0) turnWords(names, shownTurn) else "Waiting", Type.titleSmall, Modifier.weight(1f), lines = 1)
                    Say(open, Type.bodySmall, color = c.text2, lines = 1)
                }
                Tally(players, { pointsOf(it) }, boxes.size + 2 * gold.size, look, open.takeIf { slim }, Modifier.fillMaxWidth().then(if (slim) Modifier.fillMaxHeight() else Modifier.height(58.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.5f))))
            }
        },
    )
}

/** How far a loose thread hangs through. */
private const val SAG = 0.15f
/** The room round the cloth on its square. */
private val CLOTH_ROOM = 5.dp

/** The stitch of this act: the needle comes up, runs to the other pin, and the thread is pulled tight and hums. */
private fun DrawScope.stitch(ink: HemInk, look: HemLook, pens: Pens, plan: HemPlan, ms: Long, g: HemGeo) {
    val p = g.p
    val a = g.pin(g.first(plan.line)); val b = g.pin(g.second(plan.line))
    val d = (b - a) / p
    val color = look.thread(plan.seat)
    val gone = if (plan.mine) 1f else inOut(span(ms, plan.runAt, plan.pullAt))
    val pull = out3(span(ms, plan.pullAt, plan.tautAt))
    if (!plan.mine && ms < plan.runAt) { // up through the cloth beside the first pin
        val x = span(ms, plan.upAt, plan.runAt)
        drawCircle(color.copy(alpha = 0.5f * (1 - x)), p * (0.1f + 0.3f * x), a, style = pens.ring)
        needle(ink, a + d * (TIP * p * x), angleOf(d), NEEDLE * p, look.steel, x)
        return
    }
    val head = a + (b - a) * gone
    if (gone > 0.02f) {
        slack(ink.thread, a, head, if (gone < 1f) SAG * p * sin(PI.toFloat() * gone / 2) else SAG * p * (1 - pull))
        if (ms >= plan.tautAt) { // the thread swings across its own line and dies away
            val t = (ms - plan.tautAt) / 1000f
            if (ms < plan.tautAt + HUM) slack(ink.thread, a, b, 0.055f * p * exp(-9f * t) * sin(2 * PI.toFloat() * 17f * t))
        }
        cord(ink.thread, color, mix(0.085f, 0.105f, pull) * p)
    }
    val tied = settle(span(ms, plan.tautAt, plan.tautAt + 130))
    if (tied > 0f) { ink.ties.reset(); ties(plan.seat, ink.ties, a, b, p, tied); drawPath(ink.ties, look.tie(plan.seat), style = pens.tie) }
    val off = span(ms, plan.pullAt, plan.tautAt + 120)
    needle(ink, head + d * ((TIP + 0.7f * out3(off)) * p), angleOf(d), NEEDLE * p, look.steel, 1f - off * off)
}

/** A patch of cloth falls open in its frame: first the half that hangs at the new line's pin, then the other half over the fold. */
private fun DrawScope.unfold(ink: HemInk, look: HemLook, pens: Pens, plan: HemPlan, k: Int, ms: Long, u: Unfold, gold: Float) {
    val at = plan.closeAt[k]
    if (at < 0 || ms < at) return
    val s = plan.seat
    val c0 = u.corner(0); val c1 = u.corner(1); val c2 = u.corner(2); val c3 = u.corner(3)
    val grow = out3(span(ms, at, at + plan.unfold * 4 / 10))
    val turn = settle(span(ms, at + plan.unfold / 5, at + plan.unfold))
    fun front(shape: Path, shade: Float) {
        drawPath(shape, look.patch(s))
        clipPath(shape) {
            if (s and 3 < 2) drawPath(u.print, look.print(s)) else drawPath(u.print, look.print(s), style = pens.print(s))
            if (shade > 0f) drawPath(shape, Color.Black.copy(alpha = shade))
        }
    }
    scale(0.2f + 0.8f * grow, 0.2f + 0.8f * grow, c0) {
        ink.fold.reset(); ink.fold.moveTo(c0.x, c0.y); ink.fold.lineTo(c1.x, c1.y); ink.fold.lineTo(c3.x, c3.y); ink.fold.close()
        front(ink.fold, 0f)
        val v = c0 + (c2 - c0) * turn
        ink.flap.reset(); ink.flap.moveTo(c1.x, c1.y); ink.flap.lineTo(v.x, v.y); ink.flap.lineTo(c3.x, c3.y); ink.flap.close()
        if (turn < 0.5f) { drawPath(ink.flap, look.back(s)); drawLine(Color.Black.copy(alpha = 0.18f), c1, c3, 0.03f * u.w) }
        else front(ink.flap, 0.24f * (1 - turn).coerceIn(0f, 1f))
    }
    val sewn = span(ms, at + plan.unfold * 7 / 10, at + plan.unfold)
    if (sewn > 0f) hem(u.seam, pens, look.dyes[s and 3].onCloth, sewn)
    if (gold > 0f && sewn > 0f) star(u.o + Offset(u.w / 2, u.w / 2), gold * (1f + 0.5f * sin(PI.toFloat() * sewn)), look.gold, look.linen, true)
}

/** Two rings of bent wood, one in the other, with the screw that holds them. */
private fun DrawScope.hoop(g: HemGeo, wood: Color, dark: Boolean) {
    val i = g.inset + g.ring / 2
    val at = Offset(i, i); val s = Size(size.width - 2 * i, size.height - 2 * i)
    val round = CornerRadius(g.round)
    // its shadow falls on the cloth inside and on the table outside
    drawRoundRect(Color.Black.copy(alpha = if (dark) 0.40f else 0.20f), at + Offset(0.004f * g.side, 0.012f * g.side), s, round, style = Stroke(g.ring))
    drawRoundRect(wood, at, s, round, style = Stroke(g.ring))
    drawRoundRect(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.34f), Color.Transparent, Color.Black.copy(alpha = 0.22f)), Offset.Zero, Offset(size.width, size.height)), at, s, round, style = Stroke(g.ring))
    // where the outer ring meets the inner one
    drawRoundRect(Color.Black.copy(alpha = 0.26f), at + Offset(g.ring * 0.08f, g.ring * 0.08f), Size(s.width - g.ring * 0.16f, s.height - g.ring * 0.16f), round, style = Stroke(1.dp.toPx()))
    drawRoundRect(Color.White.copy(alpha = 0.22f), at - Offset(g.ring * 0.28f, g.ring * 0.28f), Size(s.width + g.ring * 0.56f, s.height + g.ring * 0.56f), CornerRadius(g.round + g.ring * 0.28f), style = Stroke(1.dp.toPx()))
    // the screw at the top: two lugs and the brass between them
    val m = Offset(size.width / 2, i); val h = g.ring * 1.5f
    for (k in listOf(-1, 1)) drawRoundRect(BRASS, Offset(m.x + k * h * 0.95f - h * 0.24f, m.y - h * 0.5f), Size(h * 0.48f, h), CornerRadius(h * 0.14f))
    drawRoundRect(lerp(BRASS, Color.Black, 0.28f), Offset(m.x - h * 0.72f, m.y - h * 0.2f), Size(h * 1.44f, h * 0.4f), CornerRadius(h * 0.1f))
    for (k in -2..2) drawLine(Color.Black.copy(alpha = 0.3f), Offset(m.x + k * h * 0.24f, m.y - h * 0.18f), Offset(m.x + k * h * 0.24f + h * 0.06f, m.y + h * 0.18f), 1.dp.toPx())
    drawCircle(BRASS, h * 0.36f, Offset(m.x + h * 1.5f, m.y)); drawLine(Color.Black.copy(alpha = 0.45f), Offset(m.x + h * 1.5f, m.y - h * 0.24f), Offset(m.x + h * 1.5f, m.y + h * 0.24f), 1.4.dp.toPx(), StrokeCap.Round)
}

/** A little piece of a seat's cloth, for the line that says whose turn it is. */
private fun DrawScope.swatch(seat: Int, look: HemLook) {
    val s = size.minDimension
    drawRect(look.patch(seat))
    val print = Path().also { weave(seat, it, Offset.Zero, s) }
    if (seat < 2) drawPath(print, look.print(seat)) else drawPath(print, look.print(seat), style = Stroke(strokeOf(seat, s)))
    hem(Path().also { hemOf(it, Offset.Zero, s) }, Pens(s, s, density), look.dyes[seat and 3].onCloth)
}

/** The places of the patches on the cloth, for screen readers and tests: nothing is drawn, and a touch goes through. */
@Composable
private fun Patches(n: Int, place: (Int) -> Modifier) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val room = maxWidth * 0.108f
    Column(Modifier.fillMaxSize().padding(room)) {
        for (r in 0 until n) Row(Modifier.fillMaxWidth().weight(1f)) { for (k in 0 until n) Spacer(place(r * n + k).weight(1f).fillMaxHeight()) }
    }
}

/**
 * The tally: a thread for each seat that grows with the points, beside a tailor's tape. Between two people the mark in the middle
 * is what it takes: whoever is past it has won.
 */
@Composable
private fun Tally(players: List<JsonObject>, points: (JsonObject) -> Int, all: Int, look: HemLook, open: String?, modifier: Modifier) {
    val c = Ui.c
    val still = Ui.still
    val full = if (players.size == 2) all.toFloat() else all * 0.62f
    Row(modifier.clip(Shape.l).background(c.surface).border(1.dp, c.line, Shape.l).padding(horizontal = 12.dp, vertical = 5.dp).testTag("tally").clearAndSetSemantics { }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            players.forEach { pl ->
                val s = pl.int("seat")
                val share by animateFloatAsState((points(pl) / full).coerceIn(0f, 1f), if (still) snap() else tween(520), label = "points")
                Row(Modifier.fillMaxWidth().weight(1f), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Mark(s, 13.dp)
                    val thread = remember { Path() }
                    Canvas(Modifier.weight(1f).fillMaxHeight()) {
                        val y = size.height / 2
                        val step = size.width / full
                        for (k in 0..full.toInt()) drawLine(c.lineStrong.copy(alpha = if (k % 5 == 0) 0.9f else 0.45f), Offset(k * step, y - (if (k % 5 == 0) 4 else 2).dp.toPx()), Offset(k * step, y + (if (k % 5 == 0) 4 else 2).dp.toPx()), 1.dp.toPx())
                        val x = size.width * share
                        if (x > 1f) { thread.reset(); thread.moveTo(0f, y); thread.lineTo(x, y); cord(thread, look.thread(s).copy(alpha = if (pl.flag("out")) 0.45f else 1f), 5.dp.toPx(), false) }
                        drawCircle(look.thread(s), 3.6.dp.toPx(), Offset(maxOf(x, 1f), y)); drawCircle(c.surface, 1.3.dp.toPx(), Offset(maxOf(x, 1f), y))
                        if (players.size == 2) drawLine(look.gold, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 2.dp.toPx())
                    }
                }
            }
        }
        if (open != null) Say(open, Type.meta, color = c.text2, lines = 1)
    }
}

// ---- the emblem: a patch with its last side being sewn

/** Nine pins, a patch of cloth between them and the needle on its way. In its scene the last side is sewn and the cloth falls into its frame. */
internal fun DrawScope.hemlineEmblem(color: Color, p: Float = 1f) {
    val w = size.minDimension
    val o = Offset((size.width - w) / 2, (size.height - w) / 2)
    val q = w * 0.34f; val m = w * 0.16f
    fun at(x: Float, y: Float) = o + Offset(m + q * x, m + q * y)
    val pen = w * 0.05f
    fun line(ax: Float, ay: Float, bx: Float, by: Float, share: Float = 1f) { if (share > 0f) drawLine(color, at(ax, ay), at(ax + (bx - ax) * share, ay + (by - ay) * share), pen, StrokeCap.Round) }
    line(0f, 0f, 1f, 0f); line(0f, 0f, 0f, 1f); line(1f, 0f, 1f, 1f); line(1f, 1f, 1f, 2f); line(1f, 1f, 2f, 1f)
    // In the scene the last side is taken out and sewn again; at rest it is there.
    val sewn = if (p >= 1f) 1f else if (p < 0.12f) 1f - part(p, 0f, 0.12f) else part(p, 0.2f, 0.5f)
    line(0f, 1f, 1f, 1f, sewn)
    val open = if (p >= 1f) 1f else if (p < 0.12f) 1f - part(p, 0f, 0.12f) else settle(part(p, 0.52f, 0.78f))
    if (open > 0f) {
        val i = q * 0.15f; val s = (q - 2 * i)
        scale(open.coerceAtLeast(0.01f), open.coerceAtLeast(0.01f), at(0f, 1f)) {
            drawRect(color.copy(alpha = 0.24f), at(0f, 0f) + Offset(i, i), Size(s, s))
            for (r in 0..2) for (k in 0 until if (r == 1) 2 else 3) drawCircle(color, w * 0.017f, at(0f, 0f) + Offset(i + s * (if (r == 1) 0.35f + 0.3f * k else 0.2f + 0.3f * k), i + s * (0.22f + 0.28f * r)))
        }
    }
    for (r in 0..2) for (k in 0..2) drawCircle(color, w * 0.042f, at(k.toFloat(), r.toFloat()))
    // The needle rests at the lower right, its thread still loose; in the scene it carries the line.
    val tip = if (p >= 1f) at(2.05f, 1.55f) else { val x = part(p, 0.12f, 0.5f); val back = part(p, 0.78f, 1f); val on = at(-0.1f + 1.35f * x, 1f); on + (at(2.05f, 1.55f) - on) * inOut(back) }
    val turn = if (p >= 1f) -45f else -45f * inOut(part(p, 0.78f, 1f)) - 45f * (1f - part(p, 0.04f, 0.16f)) * (if (p < 0.16f) 1f else 0f)
    rotate(turn, tip) { drawLine(color, tip, tip - Offset(w * 0.24f, 0f), w * 0.03f, StrokeCap.Round); drawCircle(color, w * 0.026f, tip - Offset(w * 0.25f, 0f), style = Stroke(w * 0.016f)) }
}
