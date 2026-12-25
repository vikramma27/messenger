package app.relay.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

// ---- yarn: a voice is spun
//
// While somebody speaks, two loose strands come from the microphone, open as wide as the voice is loud, twist into one yarn,
// thick where it was loud and thin where it was quiet, and wind onto a bobbin. When it is heard, the bobbin is the play button:
// what is still to come lies there as the two loose strands, runs through the eye of a needle that opens with the sound, and is
// yarn from there on. Drawn on one canvas and only while something sounds; nothing new is made while it moves.

/** How loud a sound is along its length, each 0 to 1. Without a measure it is an even, quiet yarn. */
@Immutable
class Loud(private val v: FloatArray) {
    fun at(u: Float): Float {
        if (v.isEmpty()) return 0.28f
        val i = u.coerceIn(0f, 1f) * (v.size - 1)
        val k = i.toInt().coerceAtMost(v.size - 1)
        return (v[k] + (v[minOf(k + 1, v.size - 1)] - v[k]) * (i - k)).coerceIn(0f, 1f)
    }
}

/** Where the ear is, between two reports of the player: it goes on at the speed it plays, and a small difference is made up softly. */
internal class Glide {
    private var said = -1L
    private var saidAt = 0L
    private var last = 0L
    var at = 0f; private set

    /** At frame time [t] the player's last word was [now]. */
    fun go(t: Long, now: Long, speed: Float): Float {
        if (now != said) { said = now; saidAt = t }
        val goal = now + (t - saidAt).coerceIn(0, 700) * speed
        val dt = if (last == 0L) 0L else (t - last).coerceIn(0, 100)
        last = t
        at += dt * speed
        val off = goal - at
        at = if (abs(off) > 600) goal else at + off * 0.12f
        return at
    }
    fun rest(now: Long) { at = now.toFloat(); said = -1L; last = 0L }
}

/** The paths of one yarn, used again for every picture. */
internal class Strands { val one = Path(); val two = Path(); val body = Path() }

private val LOOP = 9.dp // from one crossing of the loose strands to the next
private val LAY = 4.4.dp // from one turn of the yarn to the next

private fun soften(x: Float): Float { val k = x.coerceIn(0f, 1f); return k * k * (3 - 2 * k) }

/** Two loose strands from [x0] to [x1] around the height [h]; [open] is half their distance there. [turn] moves the crossings. */
private inline fun DrawScope.loose(p: Strands, x0: Float, x1: Float, h: Float, turn: Float, color: Color, open: (Float) -> Float) {
    if (x1 - x0 < 1f) return
    val loop = LOOP.toPx(); val step = 1.dp.toPx()
    p.one.rewind(); p.two.rewind()
    var x = x0
    var first = true
    while (true) {
        val y = open(x) * sin(PI.toFloat() * x / loop + turn)
        if (first) { p.one.moveTo(x, h + y); p.two.moveTo(x, h - y); first = false } else { p.one.lineTo(x, h + y); p.two.lineTo(x, h - y) }
        if (x >= x1) break
        x = minOf(x + step, x1)
    }
    val line = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawPath(p.two, color.copy(alpha = color.alpha * 0.55f), style = line)
    drawPath(p.one, color, style = line)
}

/** One yarn from [x0] to [x1], half as thick as [thick] says there. The turns are gaps in the colour of the [ground]; [run] moves them along. */
private inline fun DrawScope.spun(p: Strands, x0: Float, x1: Float, h: Float, run: Float, color: Color, ground: Color, thick: (Float) -> Float) {
    if (x1 - x0 < 0.5f) return
    val step = 1.dp.toPx()
    p.body.rewind()
    var x = x0
    p.body.moveTo(x0, h - thick(x0))
    while (x < x1) { x = minOf(x + step, x1); p.body.lineTo(x, h - thick(x)) }
    while (x > x0) { p.body.lineTo(x, h + thick(x)); x = maxOf(x - step, x0) }
    p.body.lineTo(x0, h + thick(x0))
    p.body.close()
    drawPath(p.body, color)
    drawCircle(color, thick(x0), Offset(x0, h))
    val lay = LAY.toPx(); val gap = 1.1.dp.toPx(); val most = 2.4.dp.toPx()
    var k = x0 + ((run % lay) + lay) % lay
    while (k < x1) {
        val b = thick(k); val s = minOf(0.55f * b, most)
        drawLine(ground.copy(alpha = 0.6f), Offset(k - s, h + b), Offset(k + s, h - b), gap)
        k += lay
    }
}

/**
 * A sound as yarn: what was heard is spun, what is to come lies loose, and between them is the eye of the needle. Tap or drag to move the
 * eye, also before the first play. [ground] is the colour behind it. [lead]: a thread from the play button on the left leads into it.
 */
@Composable
fun YarnLine(wave: String, millis: Long, at: Long?, playing: Boolean, speed: Float, color: Color, ground: Color, modifier: Modifier = Modifier, lead: Boolean = true, onSeek: (Float) -> Unit) {
    val loud = remember(wave) { Loud(Recorder.bars(wave).toFloatArray()) }
    val still = Ui.still
    val moves = playing && !still
    var drag by remember { mutableStateOf<Float?>(null) }
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(moves) { if (moves) while (true) withFrameMillis { frame = it } }
    val run = remember { Glide() }
    val p = remember { Strands() }
    val seek by rememberUpdatedState(onSeek)
    fun share(ms: Float) = if (millis > 0) (ms / millis).coerceIn(0f, 1f) else 0f
    Canvas(
        modifier.fillMaxWidth().height(36.dp)
            .pointerInput(Unit) { detectTapGestures { o -> seek((o.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(onDragStart = { o -> drag = (o.x / size.width).coerceIn(0f, 1f) }, onDragEnd = { drag?.let { seek(it) }; drag = null }, onDragCancel = { drag = null }) { ch, _ ->
                    ch.consume(); drag = (ch.position.x / size.width).coerceIn(0f, 1f)
                }
            }
            .semantics {
                contentDescription = "${length(millis)} long"
                progressBarRangeInfo = ProgressBarRangeInfo(drag ?: share((at ?: 0L).toFloat()), 0f..1f)
                setProgress("Move the play position") { v -> seek(v.coerceIn(0f, 1f)); true }
            },
    ) {
        val t = if (moves) frame else 0L
        if (!moves) run.rest(at ?: 0L)
        val place = drag ?: share(if (moves) run.go(t, at ?: 0L, speed) else (at ?: 0L).toFloat())
        yarn(p, loud, place, drag != null || at != null, moves, t, drag != null, color, ground, lead)
    }
}

/** One picture of [YarnLine]: at [place] (0 to 1), at the time [t]. */
internal fun DrawScope.yarn(p: Strands, loud: Loud, place: Float, begun: Boolean, sounds: Boolean, t: Long, held: Boolean, color: Color, ground: Color, lead: Boolean = false) {
    val w = size.width; val h = size.height / 2
    val s = place * w
    val sec = (t % 600_000) / 1000f
    // The voice itself is finer than its measure: a quick, uneven flutter on top of it.
    val now = if (sounds) loud.at(place) * (0.78f + 0.22f * sin(2 * PI.toFloat() * 4.7f * sec) * sin(2 * PI.toFloat() * 2.9f * sec + 1f)) else 0f
    val most = h - 1.5.dp.toPx(); val least = 1.4.dp.toPx(); val near = 15.dp.toPx(); val far = 26.dp.toPx()
    if (lead) drawLine(color.copy(alpha = if (begun) 1f else 0.5f), Offset(-11.dp.toPx(), h), Offset(0f, h), 1.5.dp.toPx(), StrokeCap.Round)
    loose(p, s, w, h, 0f, color.copy(alpha = 0.62f)) { x ->
        val d = x - s
        val wave = if (sounds) 1f + 0.55f * now * exp(-d / far) * sin(2 * PI.toFloat() * 5.5f * sec - d / (5.dp.toPx())) else 1f
        (least + (most - least) * loud.at(x / w)) * (if (begun) soften(d / near) else 1f) * wave
    }
    if (s > 0f) spun(p, 0f, s, h, -sec * 9.dp.toPx(), color, ground) { x -> 1.2.dp.toPx() + 5.dp.toPx() * loud.at(x / w) * (0.35f + 0.65f * soften((s - x) / near)) }
    if (begun) eye(Offset(s.coerceIn(3.dp.toPx(), w - 3.dp.toPx()), h), (if (held) 0.9f else 0.25f + 0.75f * now), color, ground)
}

/** The eye of the needle, [open] 0 to 1. */
private fun DrawScope.eye(at: Offset, open: Float, color: Color, ground: Color) {
    val a = 3.6.dp.toPx() + 0.8.dp.toPx() * open; val b = 6.dp.toPx() + 8.5.dp.toPx() * open; val line = 2.dp.toPx()
    drawOval(ground, Offset(at.x - a - line, at.y - b - line), Size(2 * (a + line), 2 * (b + line)))
    drawOval(color, Offset(at.x - a, at.y - b), Size(2 * a, 2 * b), style = Stroke(line))
    drawLine(color, Offset(at.x - a, at.y), Offset(at.x + a, at.y), 1.6.dp.toPx())
}

/** The play button is the bobbin: as much yarn on it as is still [left] (0 to 1). It turns while it plays. */
@Composable
fun Bobbin(left: Float, playing: Boolean, speed: Float, back: Color, ink: Color, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val still = Ui.still
    var turn by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing, still, speed) {
        if (!playing || still) return@LaunchedEffect
        var last = withFrameMillis { it }
        while (true) withFrameMillis { t -> turn = (turn + (t - last).coerceIn(0, 100) * 0.09f * speed) % 360f; last = t }
    }
    Box(modifier.drawBehind { bobbin(left, turn, back, ink) }, Alignment.Center) { content() }
}

internal fun DrawScope.bobbin(left: Float, turn: Float, back: Color, ink: Color) {
    val r = size.minDimension / 2
    if (back.alpha > 0f) drawCircle(back, r)
    val rings = 1 + (3 * left.coerceIn(0f, 1f) + 0.5f).toInt(); val line = 1.1.dp.toPx()
    for (k in 0 until rings) {
        val rr = r * 0.70f + k * 1.9.dp.toPx()
        if (rr > r - line) break
        val box = Size(2 * rr, 2 * rr)
        // Each winding is open at one place, so the eye sees it turn.
        drawArc(ink.copy(alpha = 0.34f), turn + k * 97f, 292f, false, Offset(center.x - rr, center.y - rr), box, style = Stroke(line, cap = StrokeCap.Round))
    }
}

/** What the last moments of a recording sounded like: the newest at the end, how many there were in all, and when the last one came. */
internal class Fresh { var count = -1; var at = 0L; var flow = 0f; var last = 0L }

/**
 * A voice while it is recorded. [loud] holds the last moments (20 a second) of [count] in all, [level] is the voice now. [rests]: paused.
 * [cut]: how far the finger is on its way to throw it away, 0 to 1: the yarn comes apart.
 */
@Composable
fun Spinning(loud: List<Float>, count: Int, level: Float, millis: Long, rests: Boolean, cut: Float, color: Color, ground: Color, sign: Color, modifier: Modifier = Modifier) {
    val still = Ui.still
    val moves = !rests && !still
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(moves) { if (moves) while (true) withFrameMillis { frame = it } }
    val fresh = remember { Fresh() }
    val p = remember { Strands() }
    Canvas(modifier.clearAndSetSemantics { }) { spinning(p, fresh, loud, count, if (rests) 0f else level, millis, frame, moves, cut, color, ground, sign) }
}

internal fun DrawScope.spinning(p: Strands, f: Fresh, loud: List<Float>, count: Int, level: Float, millis: Long, t: Long, moves: Boolean, cut: Float, color: Color, ground: Color, sign: Color) {
    val w = size.width; val h = size.height / 2
    val round = minOf(h - 1.dp.toPx(), 12.dp.toPx())
    val from = 2 * round + 1.dp.toPx() // the yarn runs onto the bobbin here
    val twist = w - minOf(30.dp.toPx(), (w - from) * 0.36f) // and here the two strands become one
    val step = (twist - from) / 44f // the way of one moment
    if (f.count != count) { f.count = count; f.at = t }
    val part = if (moves) ((t - f.at) / 50f).coerceIn(0f, 1f) else 1f
    if (moves) f.flow += (t - f.last).coerceIn(0, 100) / 50f * step
    f.last = t
    val c = cut.coerceIn(0f, 1f)
    val ink = lerp(color, sign, soften((c - 0.35f) / 0.4f))
    val gap = 16.dp.toPx() * soften((c - 0.2f) / 0.8f)
    fun heard(x: Float): Float { // the newest moment is at the twist, older ones farther left
        if (loud.isEmpty()) return 0f
        val i = loud.lastIndex - (twist - x) / step + (1f - part)
        if (i < 0f) return 0f
        val k = i.toInt().coerceAtMost(loud.lastIndex); val n = minOf(k + 1, loud.lastIndex)
        return loud[k] + (loud[n] - loud[k]) * (i - k)
    }
    val turn = PI.toFloat() * f.flow / LOOP.toPx()
    val wide = 1.6.dp.toPx() + (h - 3.dp.toPx()) * level.coerceIn(0f, 1f)
    loose(p, twist + gap / 2, w, h, turn, ink.copy(alpha = 0.75f)) { x -> 1.dp.toPx() + (wide + gap * 0.3f) * soften((x - twist) / (w - twist)) }
    spun(p, from - 2.dp.toPx(), twist - gap / 2, h, -f.flow, ink, ground) { x -> (1.1.dp.toPx() + 5.6.dp.toPx() * heard(x)) * (1f - 0.5f * c) }
    // The bobbin grows with every second; its windings turn as fast as the yarn comes.
    val r = round * (0.52f + 0.48f * (1f - exp(-millis / 40_000f)))
    val at = Offset(round, h)
    drawCircle(ink, r, at)
    val a = f.flow / r
    for (k in 0..1) {
        val rr = r * (0.62f + 0.2f * k)
        drawArc(ground.copy(alpha = 0.55f), -a * 57.3f + k * 140f, 250f, false, Offset(at.x - rr, at.y - rr), Size(2 * rr, 2 * rr), style = Stroke(1.dp.toPx(), cap = StrokeCap.Round))
    }
    drawCircle(sign, r * (0.34f + 0.12f * level.coerceIn(0f, 1f)), at)
}

/** A whole sound as a ring of yarn around something: the eye goes round it once, from the top. */
internal fun DrawScope.yarnRing(p: Strands, loud: Loud, r: Float, place: Float, sounds: Boolean, t: Long, color: Color, ground: Color) {
    val c = center
    val sec = (t % 600_000) / 1000f
    val now = if (sounds) loud.at(place) * (0.8f + 0.2f * sin(2 * PI.toFloat() * 4.7f * sec) * sin(2 * PI.toFloat() * 2.9f * sec + 1f)) else 0f
    fun on(u: Float, off: Float): Offset { val a = 2 * PI.toFloat() * u - PI.toFloat() / 2; return Offset(c.x + (r + off) * cos(a), c.y + (r + off) * sin(a)) }
    val n = 720
    val loops = (2 * PI.toFloat() * r / (2 * LOOP.toPx())).toInt().coerceAtLeast(8)
    p.one.rewind(); p.two.rewind()
    val i0 = (place * n).toInt()
    for (i in i0..n) {
        val u = i / n.toFloat(); val d = (u - place) * 2 * PI.toFloat() * r
        val wave = if (sounds) 1f + 0.5f * now * exp(-d.coerceAtLeast(0f) / 40.dp.toPx()) * sin(2 * PI.toFloat() * 5.5f * sec - d / 6.dp.toPx()) else 1f
        val y = (1.4.dp.toPx() + 10.dp.toPx() * loud.at(u)) * soften(d / 18.dp.toPx()) * wave * sin(2 * PI.toFloat() * loops * u)
        val a = on(u, y); val b = on(u, -y)
        if (i == i0) { p.one.moveTo(a.x, a.y); p.two.moveTo(b.x, b.y) } else { p.one.lineTo(a.x, a.y); p.two.lineTo(b.x, b.y) }
    }
    val line = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawPath(p.two, color.copy(alpha = 0.35f), style = line); drawPath(p.one, color.copy(alpha = 0.62f), style = line)
    if (place > 0f) {
        val end = maxOf(1, (place * n).toInt())
        fun thick(u: Float) = 1.4.dp.toPx() + 5.5.dp.toPx() * loud.at(u)
        p.body.rewind()
        for (i in 0..end) { val u = minOf(i / n.toFloat(), place); val a = on(u, thick(u)); if (i == 0) p.body.moveTo(a.x, a.y) else p.body.lineTo(a.x, a.y) }
        for (i in end downTo 0) { val u = minOf(i / n.toFloat(), place); val a = on(u, -thick(u)); p.body.lineTo(a.x, a.y) }
        p.body.close()
        drawPath(p.body, color)
        val lay = LAY.toPx() / (2 * PI.toFloat() * r); var u = ((-sec * 0.004f) % lay + lay) % lay
        while (u < place) { val b = thick(u); drawLine(ground.copy(alpha = 0.55f), on(u - lay * 0.3f, b), on(u + lay * 0.3f, -b), 1.1.dp.toPx()); u += lay }
    }
    val e = on(place, 0f); val open = 0.3f + 0.7f * now
    val a = 4.dp.toPx() + 5.dp.toPx() * open
    drawCircle(ground, a + 2.dp.toPx(), e); drawCircle(color, a, e, style = Stroke(2.2.dp.toPx())); drawCircle(color, 1.8.dp.toPx(), e)
}
