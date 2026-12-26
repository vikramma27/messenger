package app.relay.games

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import app.relay.ui.cord
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

// The reveal of a guess, for Hushword with one word and with four. The row is lifted into the light and everything else steps back;
// the shuttle shoots through it, and behind the shuttle one letter after the other turns over, each with the sign of what it is:
//   in its place       four threads shoot in from the sides, cross over the letter and are pulled tight into a closed knot;
//   in the word        one thread is laid round the letter as a loop and stays open, and the letter swings in it like a tag;
//   not in the word    its thread runs out: the letter sinks, and a loose end falls away below it.
// The whole word: the lamp comes down, a cord is drawn through all five letters, they leap one after the other, and the ends fly.
// Every drawing here takes the time of its reveal in ms: a touch sets it to its end, and without movement it begins there. What stands
// then (the closed knot, the open ring, the bare paper) tells the same as the movement did.

/** When what happens within a reveal, in ms from its beginning. */
internal object Shed {
    const val LEAD = 180
    const val STEP = 170
    const val TURN = 340
    const val SIGN = 460
    /** Letter [j] begins to turn, shows its face, and its sign begins. */
    fun turns(j: Int) = LEAD + j * STEP
    fun faces(j: Int) = turns(j) + TURN / 2
    fun lands(j: Int) = turns(j) + TURN
    /** All five are turned and their signs are made. */
    const val ROW = LEAD + 4 * STEP + TURN + SIGN
    /** The scene of a whole word, after its row. */
    const val WORD = 1900
}

private fun part(ms: Float, from: Int, long: Int) = ((ms - from) / long).coerceIn(0f, 1f)
private fun bump(x: Float) = if (x <= 0f || x >= 1f) 0f else sin(PI.toFloat() * x)

/** How far the board leans in to the row that is shown: quickly there, slowly back. */
internal fun lean(ms: Float, whole: Boolean): Float {
    if (ms <= 0f) return 0f
    val end = Shed.ROW + if (whole) Shed.WORD else 0
    if (ms >= end) return 0f
    val come = out3(part(ms, 0, 320))
    val go = 1f - inOut(part(ms, end - 420, 420))
    return come * go * if (whole && ms > Shed.ROW) 1f + 0.8f * bump(part(ms, Shed.ROW, Shed.WORD)) else 1f
}

/** Everything but [lit] steps back into the dusk; [by] as [lean] says it. A warm pool of light stays on the row. */
internal fun DrawScope.dusk(lit: Rect, by: Float, ground: Color, dark: Boolean) {
    if (by <= 0f) return
    val a = by.coerceAtMost(1.4f) * if (dark) 0.42f else 0.5f
    val soft = lit.height * 0.7f
    val shade = ground.copy(alpha = a.coerceAtMost(0.72f))
    val none = ground.copy(alpha = 0f)
    val far = maxOf(size.width, size.height)
    drawRect(shade, Offset(-far, -far), Size(3 * far, lit.top - soft + far))
    drawRect(Brush.verticalGradient(listOf(shade, none), lit.top - soft, lit.top), Offset(-far, lit.top - soft), Size(3 * far, soft))
    drawRect(Brush.verticalGradient(listOf(none, shade), lit.bottom, lit.bottom + soft), Offset(-far, lit.bottom), Size(3 * far, soft))
    drawRect(shade, Offset(-far, lit.bottom + soft), Size(3 * far, 2 * far))
    val warm = Color(0xFFFFD9A0).copy(alpha = (if (dark) 0.16f else 0.34f) * by.coerceAtMost(1f))
    val r = lit.width * 0.62f
    withTransform({ scale(1f, lit.height * 1.5f / r, lit.center) }) { drawCircle(Brush.radialGradient(listOf(warm, Color.Transparent), lit.center, r), r, lit.center) }
}

/**
 * A letter of the row that turns: it rises from the cloth towards the eye, turns over and lands with weight; its shadow spreads and comes back.
 * [front] is how it was typed, [back] what it is.
 */
internal fun DrawScope.turning(tl: Offset, u: Float, corner: CornerRadius, ms: Float, j: Int, hop: Float, front: DrawScope.(Offset) -> Unit, back: DrawScope.(Offset) -> Unit) {
    val p = part(ms, Shed.turns(j), Shed.TURN)
    // Before its turn the whole row already stands a little above the cloth.
    val raised = out3(part(ms, 0, Shed.LEAD)) * (1f - out3(part(ms, Shed.lands(j), 160)))
    val lift = (0.05f * raised + 0.24f * bump(p)) * u + hop
    if (lift > 0.5f) {
        val k = (lift / (0.3f * u)).coerceAtMost(1.2f)
        drawRoundRect(Color.Black.copy(alpha = 0.20f * k.coerceAtMost(1f)), tl + Offset(-0.03f * u * k, lift * 0.55f), Size(u * (1f + 0.06f * k), u), corner)
    }
    val give = 0.09f * bump(part(ms, Shed.lands(j), 150)) // it lands and gives a little
    val near = 1f + 0.10f * bump(p) // nearer to the eye, so larger
    val sy = abs(cos(PI.toFloat() * p)).coerceAtLeast(0.03f)
    val at = Offset(tl.x, tl.y - lift)
    withTransform({ scale(near * (1f + give), near * sy * (1f - give), Offset(at.x + u / 2, at.y + u / 2)) }) {
        if (p < 0.5f) front(at) else {
            back(at)
            // the light runs over its face as it comes round
            val g = part(ms, Shed.faces(j), 300)
            if (g > 0f && g < 1f) {
                val x = at.x - u * 0.6f + 2.2f * u * g
                val clip = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(Rect(at, Size(u, u)), corner)) }
                withTransform({ clipPath(clip) }) { drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.5f * (1f - g)), Color.Transparent), Offset(x - u * 0.4f, at.y), Offset(x + u * 0.4f, at.y + u * 0.5f)), at, Size(u, u)) }
            }
        }
    }
}

/**
 * The sign of what letter [j] is, made around its tile once it has turned: [mark] g in its place, y in the word, else not there.
 * [fresh]: nobody had found it before; only then the sign is made in full, with its light.
 */
internal fun DrawScope.sign(mark: Char, tl: Offset, u: Float, ms: Float, j: Int, dye: Color, ink: Color, fresh: Boolean = true) {
    val k = part(ms, Shed.faces(j) + 60, Shed.SIGN)
    if (k <= 0f || k >= 1f) return
    val c = tl + Offset(u / 2, u / 2)
    val w = (u * 0.055f).coerceAtLeast(1.4.dp.toPx())
    val full = if (fresh) 1f else 0.5f
    when (mark) {
        'g' -> {
            // Four threads come in from the sides, cross over the letter, and are pulled into its corner.
            val come = out3((k / 0.55f).coerceAtMost(1f)); val gone = ((k - 0.6f) / 0.4f).coerceIn(0f, 1f)
            val far = u * (1.05f - 0.55f * come)
            for (i in 0 until 4) {
                val s = if (i < 2) -1f else 1f; val off = (if (i % 2 == 0) -1 else 1) * u * 0.2f
                val level = i % 2 == 0
                val a = if (level) Offset(c.x + s * (far + u * 0.5f), c.y + off) else Offset(c.x + off, c.y + s * (far + u * 0.5f))
                val b = if (level) Offset(c.x + s * u * (0.5f - 0.95f * come), c.y + off) else Offset(c.x + off, c.y + s * u * (0.5f - 0.95f * come))
                drawLine(dye.copy(alpha = full * (1f - gone)), a, b, w, StrokeCap.Round)
            }
            // The knot is pulled tight: a ring of light runs out from the corner, and short ends stand out all round.
            val t = ((k - 0.45f) / 0.55f).coerceIn(0f, 1f)
            if (t > 0f) {
                val at = tl + Offset(u * 0.81f, u * 0.19f)
                drawCircle(dye.copy(alpha = 0.7f * (1f - t) * full), u * (0.12f + 0.75f * out3(t)), at, style = Stroke(w * (1.4f - t)))
                if (fresh) for (i in 0 until 8) {
                    val a = i * PI.toFloat() / 4f + 0.3f; val r0 = u * (0.62f + 0.18f * out3(t)); val r1 = r0 + u * 0.2f * (1f - t)
                    drawLine(dye.copy(alpha = 1f - t), c + Offset(cos(a) * r0, sin(a) * r0), c + Offset(cos(a) * r1, sin(a) * r1), w, StrokeCap.Round)
                }
            }
        }
        'y' -> {
            // One thread is laid round it, once, and not closed: the end stays loose.
            val go = inOut((k / 0.75f).coerceAtMost(1f)); val fade = ((k - 0.72f) / 0.28f).coerceIn(0f, 1f)
            val r = u * 0.66f
            val loop = Path().apply {
                for (i in 0..36) { val a = -PI.toFloat() * 0.25f + 2f * PI.toFloat() * 0.92f * i / 36f; val x = c.x + cos(a) * r * (1f + 0.05f * sin(3 * a)); val y = c.y + sin(a) * r; if (i == 0) moveTo(x, y) else lineTo(x, y) }
                relativeLineTo(u * 0.24f, -u * 0.16f)
            }
            val m = PathMeasure().apply { setPath(loop, false) }
            val part = Path().also { m.getSegment(0f, m.length * go, it, true) }
            drawPath(part, dye.copy(alpha = full * (1f - fade)), style = Stroke(w * 1.2f, cap = StrokeCap.Round))
            if (go < 1f) drawCircle(ink, w * 1.3f, m.getPosition(m.length * go))
        }
        else -> {
            // Its thread runs out and falls away.
            val fall = k * k
            val x = c.x + u * 0.12f * sin(k * 7f)
            val y = tl.y + u + u * 0.75f * fall
            val end = Path().apply { moveTo(x - u * 0.18f, y); cubicTo(x - u * 0.05f, y + u * 0.16f, x + u * 0.05f, y - u * 0.14f, x + u * 0.2f, y + u * 0.05f) }
            drawPath(end, ink.copy(alpha = 0.4f * (1f - k)), style = Stroke(w * 0.8f, cap = StrokeCap.Round))
        }
    }
}

/** How a letter hangs that has just been tied loosely: it swings and comes to rest. In degrees. */
internal fun swing(ms: Float, j: Int): Float {
    val t = part(ms, Shed.lands(j), 700)
    return if (t <= 0f || t >= 1f) 0f else 9f * sin(t * PI.toFloat() * 4f) * exp(-3.2f * t)
}

/**
 * Something found flies to where it will stay, on the end of its own thread: from [from] over an arc to [to]. [k] from 0 to 1; [body] draws it,
 * given the place of its middle and how large it is (1 at the start, [small] at the end). It lands with a small ring.
 */
internal fun DrawScope.flight(from: Offset, to: Offset, k: Float, dye: Color, u: Float, small: Float, body: DrawScope.(Offset, Float) -> Unit) {
    if (k <= 0f || k >= 1f) return
    val fly = (k / 0.86f).coerceAtMost(1f)
    val e = inOut(fly)
    val d = to - from
    val high = d.getDistance() * 0.22f + u * 0.4f
    val bend = Offset((from.x + to.x) / 2, (from.y + to.y) / 2) + if (abs(d.x) > abs(d.y)) Offset(0f, -high) else Offset(if (d.x >= 0) -high * 0.7f else high * 0.7f, -high * 0.2f)
    fun at(x: Float): Offset { val q = 1f - x; return Offset(q * q * from.x + 2 * q * x * bend.x + x * x * to.x, q * q * from.y + 2 * q * x * bend.y + x * x * to.y) }
    if (fly < 1f) {
        // The thread behind it: long while it is quick, gone when it arrives.
        val tail = (e - 0.45f * bump(fly)).coerceIn(0f, 1f)
        val way = Path().apply { for (i in 0..14) { val o = at(tail + (e - tail) * i / 14f); if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
        drawPath(way, dye.copy(alpha = 0.65f), style = Stroke((u * 0.05f).coerceAtLeast(1.2.dp.toPx()), cap = StrokeCap.Round))
        val s = (1f + 0.22f * bump(fly)) * (1f + (small - 1f) * e)
        val o = at(e)
        drawCircle(Color.Black.copy(alpha = 0.14f * bump(fly)), u * 0.4f * s, o + Offset(0f, u * 0.22f * bump(fly)))
        body(o, s)
    } else {
        val t = (k - 0.86f) / 0.14f
        body(to, small * (1f + 0.25f * bump(t)))
        drawCircle(dye.copy(alpha = 0.7f * (1f - t)), u * small * (0.5f + 0.6f * t), to, style = Stroke(u * 0.05f))
    }
}

/** How far letter [j] leaps while the whole word is celebrated. */
internal fun leap(ms: Float, j: Int, u: Float): Float {
    val x = ms - Shed.ROW
    return if (x <= 0f) 0f else u * (0.34f * bump(((x - 260f - j * 95f) / 420f).coerceIn(0f, 1f)) + 0.12f * bump(((x - 760f - j * 95f) / 300f).coerceIn(0f, 1f)))
}

/**
 * The whole word: a cord is drawn through its five letters and tied at both ends, light opens behind it, and cut ends in [dyes] fly up and
 * sail down. [row]: where the five letters stand. Drawn behind the letters ([behind]) and before them.
 */
internal fun DrawScope.wholeWord(row: Rect, ms: Float, dyes: List<Color>, ink: Color, ground: Color, behind: Boolean) {
    val x = (ms - Shed.ROW) / Shed.WORD
    if (x <= 0f || x >= 1f) return
    val u = row.height
    val c = row.center
    if (behind) {
        // Light opens behind it, in broad rays that turn a little.
        val open = out3((x / 0.35f).coerceAtMost(1f)); val fade = 1f - ((x - 0.6f) / 0.4f).coerceIn(0f, 1f)
        val r = row.width * 0.85f * open
        for (i in 0 until 12) {
            val a = i * PI.toFloat() / 6f + x * 0.7f; val b = a + 0.17f
            val ray = Path().apply { moveTo(c.x, c.y); lineTo(c.x + cos(a) * r, c.y + sin(a) * r); lineTo(c.x + cos(b) * r, c.y + sin(b) * r); close() }
            drawPath(ray, Brush.radialGradient(listOf(dyes[0].copy(alpha = 0.42f * fade), dyes[0].copy(alpha = 0f)), c, r.coerceAtLeast(1f)))
        }
        // The cord goes from side to side behind the letters.
        val along = inOut((x / 0.32f).coerceAtMost(1f))
        val a = Offset(row.left - 0.42f * u, c.y); val b = Offset(row.right + 0.42f * u, c.y)
        cord(Path().apply { moveTo(a.x, a.y); lineTo(a.x + (b.x - a.x) * along, a.y) }, ink, (u * 0.1f).coerceAtLeast(3.dp.toPx()))
        drawCircle(ground, u * 0.17f, a); drawCircle(ink, u * 0.12f, a)
        if (along >= 1f) { val s = settle(((x - 0.32f) / 0.14f).coerceIn(0f, 1f)); drawCircle(ground, u * 0.17f * s, b); drawCircle(ink, u * 0.12f * s, b) }
        return
    }
    // Cut ends of thread: thrown up from the word, turning, and down with the air under them.
    val r = kotlin.random.Random(11)
    for (i in 0 until 26) {
        val a = r.nextFloat(); val b = r.nextFloat(); val e = r.nextFloat(); val f = r.nextFloat()
        val t = ((x - 0.22f - 0.12f * a) / (0.5f + 0.16f * b)).coerceIn(0f, 1f)
        if (t <= 0f || t >= 1f) continue
        val px = row.left + row.width * a + (e - 0.5f) * row.width * 0.7f * out3(t)
        val py = c.y - u * (1.1f + 2.4f * b) * 4f * t * (1f - t) * 0.8f + u * 2.6f * t * t
        val turn = f * 6.28f + t * 8f * if (i % 2 == 0) 1 else -1
        val l = u * (0.12f + 0.12f * e)
        val d = Offset(cos(turn), sin(turn)) * l; val bend = Offset(-d.y, d.x) * 0.6f
        drawPath(Path().apply { moveTo(px - d.x, py - d.y); quadraticTo(px + bend.x, py + bend.y, px + d.x, py + d.y) }, dyes[i % dyes.size].copy(alpha = (4f * (1f - t)).coerceAtMost(1f)), style = Stroke(u * 0.055f, cap = StrokeCap.Round))
    }
    // One band of light runs over the five letters.
    val k = ((x - 0.12f) / 0.4f).coerceIn(0f, 1f)
    if (k > 0f && k < 1f) {
        val at = row.left - u + (row.width + 2 * u) * k
        drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.55f * bump(k)), Color.Transparent), at - u, at + u), Offset(at - u, row.top - u * 0.4f), Size(2 * u, u * 1.5f))
    }
}

/** The light that runs up the warp thread of a letter that has found its place, and closes its knot on the beam. */
internal fun DrawScope.upTheWarp(foot: Offset, top: Offset, ms: Float, j: Int, dye: Color, w: Float) {
    val k = part(ms, Shed.lands(j), 420)
    if (k <= 0f || k >= 1f) return
    val e = inOut(k)
    val at = androidx.compose.ui.geometry.lerp(foot, top, e)
    val from = androidx.compose.ui.geometry.lerp(foot, top, (e - 0.35f).coerceAtLeast(0f))
    drawLine(Brush.linearGradient(listOf(dye.copy(alpha = 0f), dye), from, at), from, at, w * 2f, StrokeCap.Round)
    drawCircle(lerp(dye, Color.White, 0.5f), w * 2.2f, at)
}
