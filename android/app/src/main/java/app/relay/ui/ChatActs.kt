package app.relay.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.relay.core.Message
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlinx.coroutines.delay

// ---- what happens to a message that is there already: it is taken back, changed, pinned, or its time runs out

/** Watches one message. [again] is the share to which its cloth is woven. */
@Composable
internal fun Fates(s: Theatre, f: Fabric, m: Message, again: Animatable<Float, *>) {
    val was = remember(m.guid) { Was(m.deleted, m.body, m.pinned > 0) }
    val changed = !was.deleted && !m.deleted && m.body != was.body && m.edited > 0
    SideEffect {
        val there = f.alive && !f.away && s.seen(f)
        if (there && !was.deleted && m.deleted) s.unpick(f, stays = true)
        else if (there && changed) s.corner(f.place)?.let { at -> val size = f.size; s.play(Reweave(f.take(), at, size, m.mine, f)) }
        else if (there && !was.pinned && m.pinned > 0) s.play(Pinning(f, m.mine))
        if (!changed) was.body = m.body
        was.deleted = m.deleted; was.pinned = m.pinned > 0
    }
    LaunchedEffect(m.body) { if (m.body != was.body) { was.body = m.body; again.snapTo(0f); again.animateTo(1f, tween(Reweave.LONG.toInt(), easing = LinearEasing)) } }
    if (m.expiresAt > 0 && !m.deleted) LaunchedEffect(m.guid, m.expiresAt) {
        val left = m.expiresAt - System.currentTimeMillis() - Burning.LONG.toLong()
        if (left < -Burning.LONG || left > 86_400_000) return@LaunchedEffect
        delay(left.coerceAtLeast(0)); if (f.alive && !f.away && s.seen(f)) s.corner(f.place)?.let { s.play(Burning(f, m.mine)) }
    }
}
private class Was(var deleted: Boolean, var body: String, var pinned: Boolean)

/** A message goes: its cloth comes apart thread by thread. [stays]: something else stands in its place at once; else it leaves the page too, and its place stays empty meanwhile. */
internal fun Theatre.unpick(f: Fabric, stays: Boolean) {
    if (!f.alive || f.away || !seen(f)) return
    val at = corner(f.place) ?: return; val size = f.size
    if (stays) cloths.entries.firstOrNull { it.value === f }?.let { hold(setOf(it.key), stays = true) } // the others wait until it is gone
    play(Unravel(f.take(), at, size, f, stays))
}
/** These messages go with their whole rows: called before they leave the list. */
fun Theatre.unravel(guids: List<String>) { hold(guids.toSet(), stays = false); guids.forEach { g -> cloths[g]?.let { unpick(it, stays = false) } } }

/** A piece comes apart from below: the thread is pulled out row by row and flies off across the page, with all its curls. */
internal class Unravel(private val layer: GraphicsLayer, private var at: Offset, private val size0: Size, private val own: Fabric, private val stays: Boolean) : Act(720f) {
    private val yarn = Strand(); private val loops = Strokes(100); private var began = false; private var off = Offset.Unspecified
    override fun step(s: Theatre, t: Float) {
        val row = if (own.alive) s.corner(own.row) else null
        if (!began) { began = true; if (!stays) own.away = true; s.kick(-3f); if (row != null) off = at - row }
        if (t < Closing.WAIT && row != null && off != Offset.Unspecified) at = row + off // the page may be scrolled meanwhile; then the others close up
    }
    override fun over(s: Theatre) { s.free(layer); if (!stays) own.away = false }
    override fun DrawScope.draw(s: Theatre, t: Float) {
        val p = s.paints ?: return; val mine = at.x + size0.width > size.width - 40.dp.toPx() && at.x > 40.dp.toPx()
        val v = (t / Closing.WAIT).coerceIn(0f, 1f).let { it * (0.55f + 0.45f * it) }
        val n = ceil(size0.height / 9.dp.toPx()).toInt().coerceIn(3, 26); val b = size0.height / n
        val q = v * n; val r = q.toInt(); val u = q - r; val low = size0.height - r * b; val right = r and 1 == 0
        val color = if (mine) (if (p.c.dark) p.c.bubbleOut else lerp(p.c.bubbleOut, p.dye.solid, 0.25f)) else p.dye.solid
        val tug = 6.dp.toPx() * sin(t * 0.045f) * (1 - v)
        val curls = s.once(listOf("yarn", color)) { curlyYarn(color) }
        if (v < 1f) behind(s, own, at.y + size0.height / 2) { translate(at.x + tug, at.y) {
            clipRect(-2f, -2f, size0.width + 2f, (low - b).coerceAtLeast(0f)) { drawLayer(layer) }
            clipRect(if (right) size0.width * u else 0f, (low - b).coerceAtLeast(0f), if (right) size0.width else size0.width * (1 - u), low.coerceAtLeast(0f)) { drawLayer(layer) }
            var x = 5.dp.toPx(); var i = 0 // the open loops of the last row
            while (x < size0.width - 5.dp.toPx()) { loops.add(x, low - b - 2f, x + 4.dp.toPx() * sin(t * 0.03f + i), low - b + (6f + 16f * lot(i + r)).dp.toPx()); x += 7.dp.toPx(); i++ }
            with(loops) { put(color, 2.dp.toPx(), 0.8f) }
        } }
        val leave = ((t - long * 0.70f) / (long * 0.30f)).coerceIn(0f, 1f); val reach = swift(t / 140f)
        val from = Offset(at.x + if (right) size0.width * u else size0.width * (1 - u), at.y + (low - b / 2).coerceAtLeast(0f))
        val side = if (mine) -40.dp.toPx() else size.width + 40.dp.toPx() // across the whole page, to the other side
        val start = mid(from, Offset(side, from.y - 70.dp.toPx()), leave * leave)
        val out = Offset(mid(from.x, side, reach), mid(from.y, at.y - 150.dp.toPx() - 40.dp.toPx() * sin(t * 0.012f), reach))
        val bend = Offset(mid(start.x, size.width * 0.5f, reach * (1 - leave)), start.y + 150.dp.toPx() * reach * (0.7f + 0.3f * sin(t * 0.02f)) * (1 - leave))
        val long = (bend - start).getDistance() + (out - bend).getDistance()
        yarn.lay(curls, long, run = curlLong - t * 0.09f * 4.2.dp.toPx() % curlLong, thick = { 1f - 0.4f * it }) { bow(start, bend, out, it / long.coerceAtLeast(1f)) }; with(yarn) { put(curls) }
    }
}

/** Changed words: a needle sweeps down; over it the new cloth is there already, under it still the old one. */
internal class Reweave(private val old: GraphicsLayer, private val at: Offset, private val size0: Size, private val mine: Boolean, private val own: Fabric) : Act(LONG + 120f) {
    private val yarn = Strand()
    override fun over(s: Theatre) = s.free(old)
    override fun DrawScope.draw(s: Theatre, t: Float) {
        val p = s.paints ?: return; val v = (t / LONG).coerceIn(0f, 1f); val y = size0.height * v
        if (v < 1f) behind(s, own, at.y + size0.height / 2) { translate(at.x, at.y) { clipRect(-1f, y, size0.width + 1f, size0.height + 1f) { drawLayer(old) } } }
        val a = (1f - (t - LONG) / 120f).coerceIn(0f, 1f)
        val w = size0.width; val x = at.x + w / 2 + (w / 2 + 14.dp.toPx()) * sin(t / LONG * 5 * PI.toFloat())
        drawLine(p.dye.solid, Offset(at.x, at.y + y), Offset(at.x + w, at.y + y), 3.dp.toPx(), StrokeCap.Round, alpha = a)
        val tip = Offset(x, at.y + y); val turn = 62f * cos(t / LONG * 5 * PI.toFloat())
        val from = Offset(if (mine) at.x + w * 0.2f else at.x + w * 0.8f, at.y + y + 4.dp.toPx()); val bend = Offset(size.width / 2, at.y + y + 90.dp.toPx()); val out = Offset(if (mine) -20f else size.width + 20f, at.y + y + 30.dp.toPx())
        val long = (bend - from).getDistance() + (out - bend).getDistance(); val curls = s.once(listOf("yarn", p.c.text3)) { curlyYarn(p.c.text3) }
        yarn.lay(curls, long, run = (curlLong - t * 0.11f * 4.2.dp.toPx() % curlLong) * 0.7f, big = 0.7f, thick = { 1f - 0.4f * it }) { bow(from, bend, out, it / long.coerceAtLeast(1f)) }; with(yarn) { put(curls, a * 0.9f) }
        needle(s, tip, turn, 92.dp.toPx(), if (p.c.dark) Color(0xFFE6E2DA) else Color(0xFF8D8A84), p.dye.solid, a)
    }
    companion object { const val LONG = 460f }
}

/** A needle with a thread through its eye. [tip] is its point; at [turn] 0 it stands upright over it. */
private fun DrawScope.needle(s: Theatre, tip: Offset, turn: Float, long: Float, steel: Color, thread: Color, a: Float) {
    val f = s.once(listOf("needle", long, steel, thread)) { flat(Rect(-long * 0.09f, -long * 1.02f, long * 0.13f, long * 0.07f)) {
        val w = long * 0.045f
        val n = Path().apply { moveTo(0f, 0f); lineTo(w, -long * 0.4f); cubicTo(w * 1.5f, -long * 0.8f, w * 1.5f, -long, 0f, -long); cubicTo(-w * 1.5f, -long, -w * 1.5f, -long * 0.8f, -w, -long * 0.4f); close() }
        translate(w, w) { drawPath(n, Color.Black, 0.22f) }
        drawPath(n, steel); drawLine(Color.White, Offset(-w * 0.3f, -long * 0.35f), Offset(-w * 0.5f, -long * 0.75f), w * 0.35f, StrokeCap.Round, alpha = 0.7f)
        drawLine(thread, Offset(0f, -long * 0.83f), Offset(0f, -long * 0.93f), w * 0.9f, StrokeCap.Round)
    } }
    rotate(turn, tip) { put(f, tip, a) }
}

/** Pinned: a large needle comes down from above and goes in; the message gives way and swings; the thread is drawn up to the strip at the top. */
internal class Pinning(private val f: Fabric, private val mine: Boolean) : Act(980f) {
    private var hit = false; private val thread = Path()
    override fun ended(t: Float) = t >= long || !f.alive
    override fun step(s: Theatre, t: Float) { if (!hit && t > IN) { hit = true; s.kick(-5f) } }
    override fun DrawScope.draw(s: Theatre, t: Float) {
        val p = s.paints ?: return; val r = s.at(f.place) ?: return
        val goal = Offset(if (mine) r.right - 24.dp.toPx() else r.left + 24.dp.toPx(), r.top + 12.dp.toPx()); val top = Offset(size.width / 2, -20f)
        val lean = if (mine) -24f else 24f; val on = t - IN; val long0 = 210.dp.toPx()
        val from = Offset(goal.x + (if (mine) -1 else 1) * 160.dp.toPx(), goal.y - size.height * 0.8f)
        val out = gentle((on - 420f) / 260f)
        val at = if (on < 0) mid(from, goal, (t / IN).let { it * it }) else goal + Offset(0f, 14.dp.toPx() * swift(on / 90f)) - Offset((goal.x - top.x) * out, (goal.y - top.y + long0) * out)
        val shake = if (on > 0) 11f * exp(-on / 150f) * sin(on / 17f) else 0f
        val eye = Offset(at.x + sin((lean + shake) * PI.toFloat() / 180f) * long0 * 0.9f, at.y - cos((lean + shake) * PI.toFloat() / 180f) * long0 * 0.9f)
        val a = (1f - (t - 780f) / 200f).coerceIn(0f, 1f)
        val slack = 120.dp.toPx() * (1 - gentle(t / 620f))
        thread.rewind(); thread.moveTo(top.x, top.y); thread.quadraticTo((top.x + eye.x) / 2 + slack, (top.y + eye.y) / 2 + slack, eye.x, eye.y); if (out > 0f) thread.lineTo(goal.x, goal.y)
        drawPath(thread, p.dye.solid, a, Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        if (on > 0) for (i in 0..7) { val an = i / 8f * 2 * PI.toFloat(); val k = swift(on / 260f); drawLine(p.dye.solid, goal + Offset(cos(an), sin(an)) * (14.dp.toPx() + 40.dp.toPx() * k), goal + Offset(cos(an), sin(an)) * (26.dp.toPx() + 52.dp.toPx() * k), 3.dp.toPx(), StrokeCap.Round, alpha = 1 - k) }
        needle(s, at, lean + shake, long0, if (p.c.dark) Color(0xFFEDE9E1) else Color(0xFF7F7C76), p.dye.solid, 1f)
        if (on > 0 && out < 0.5f) drawCircle(p.dye.solid, 5.dp.toPx(), goal)
    }
    private companion object { const val IN = 170f }
}

/** Its time has run out: fire goes over the cloth from the lower corner and leaves nothing. */
internal class Burning(private val f: Fabric, private val mine: Boolean) : Act(LONG) {
    private var taken: GraphicsLayer? = null; private var at = Offset.Zero; private var size0 = Size.Zero; private var fire: Flat? = null
    override fun step(s: Theatre, t: Float) { if (taken == null) { at = s.corner(f.place) ?: at; size0 = f.size; taken = f.take(); f.away = true }; s.corner(f.place)?.let { if (f.alive) at = it } }
    override fun ended(t: Float) = t >= long + 160f
    override fun over(s: Theatre) { taken?.let(s::free); f.away = false }
    override fun DrawScope.draw(s: Theatre, t: Float) {
        val l = taken ?: return; val w = size0.width; val h = size0.height; val d = 1.dp.toPx()
        val v = gentle(t / LONG); val from = Offset(if (mine) 0f else w, h); val far = kotlin.math.hypot(w, h)
        // What is burnt is a ragged round that grows out of the corner: the ground of the page with a glowing edge. One picture, made once and then only drawn larger.
        val whole = far * 1.12f; val ground = s.paints?.dye?.ground ?: return
        val f = fire ?: flat(Rect(0f, -whole * 1.1f - 12 * d, whole * 1.1f + 12 * d, 0f), 0.6f) {
            fun edge(more: Float) = Path().apply { for (i in 0..160) { val an = i / 160f * 2 * PI.toFloat(); val r = (whole + more) * (1f + 0.055f * sin(an * 13) + 0.035f * sin(an * 29)); if (i == 0) moveTo(cos(an) * r, sin(an) * r) else lineTo(cos(an) * r, sin(an) * r) }; close() }
            val hole = edge(0f); drawPath(hole, ground); drawPath(edge(-9 * d), Color(0xFF2A130A), 0.75f, Stroke(20 * d)); drawPath(hole, Color(0xFFF0691E), 1f, Stroke(9 * d)); drawPath(hole, Color(0xFFFFD98A), 1f, Stroke(3.4f * d))
        }.also { fire = it }
        translate(at.x, at.y) {
            if (v < 1f) clipRect(0f, 0f, w, h) { drawLayer(l); translate(from.x, from.y) { scale(if (mine) v else -v, v, Offset.Zero) { put(f) } } }
            for (i in 0 until 34) { // sparks and ash rise from the edge
                val k = (t / 560f + lot(i)) % 1f; val an = lot(i + 50) * 0.5f * PI.toFloat(); val r = far * 1.12f * v; val q = from + Offset((if (mine) 1 else -1) * cos(an) * r, -sin(an) * r)
                if (q.x < -8 * d || q.x > w + 8 * d || q.y < -8 * d) continue
                val up = q + Offset(26 * d * sin(i * 2f + t * 0.006f) * k, -150 * d * k)
                drawCircle(if (i % 3 == 0) Color(0xFF6B625A) else lerp(Color(0xFFFFD98A), Color(0xFFE2501A), k), (4.4f - 3.2f * k) * d, up, (1 - k) * (1f - ((t - LONG) / 160f).coerceIn(0f, 1f)))
            }
        }
    }
    companion object { const val LONG = 760f }
}

/** The edge of a message whose time runs: what is left of it is the thread that has not burnt yet, with an ember at its end. It moves on in small steps; only its last ten seconds are seen running. */
@Composable
internal fun Modifier.fuse(m: Message, shape: (Size) -> Path): Modifier {
    if (m.timer <= 0 || m.expiresAt <= 0 || m.deleted) return this
    var left by remember(m.guid) { mutableFloatStateOf(m.left()) }
    LaunchedEffect(m.guid, m.expiresAt) {
        while (left > 0f) { left = m.left(); val rest = m.expiresAt - System.currentTimeMillis(); if (rest < 10_000) androidx.compose.runtime.withFrameMillis { } else delay((m.timer * 1000L / 90).coerceIn(1_000, 600_000).coerceAtMost(rest - 9_990)) }
    }
    val measure = remember { PathMeasure() }; val warm = Ui.c.warn
    return drawWithContent {
        drawContent()
        measure.setPath(shape(size), true)
        val k = left; if (k <= 0f) return@drawWithContent
        val part = Path().also { measure.getSegment(0f, measure.length * k, it, true) }
        drawPath(part, warm, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
        val e = measure.getPosition(measure.length * k); drawCircle(Color(0xFFF0691E), 5.dp.toPx(), e, 0.35f); drawCircle(Color(0xFFF0691E), 3.6.dp.toPx(), e); drawCircle(Color(0xFFFFE2A8), 1.8.dp.toPx(), e)
    }
}
private fun Message.left() = ((expiresAt - System.currentTimeMillis()) / (timer * 1000f)).coerceIn(0f, 1f)

// ---- through time

/** What hangs on the line leans with the wind of scrolling, and swings out when it stops. */
internal class Wind : Act(Float.MAX_VALUE) {
    var angle by mutableFloatStateOf(0f); private set
    private var speed = 0f; private var push = 0f; private var last = 0f; private var quiet = 0f; private var done = false
    fun blow(px: Float) { push += px }
    override fun ended(t: Float) = done
    override fun step(s: Theatre, t: Float) {
        val dt = ((t - last).coerceIn(1f, 34f)) / 1000f; last = t
        val goal = (push / dt * -0.0042f / s.dense).coerceIn(-26f, 26f); if (abs(push) < 0.5f) quiet += dt else quiet = 0f; push = 0f
        repeat(2) { speed += ((goal - angle) * 95f - speed * 5.2f) * dt / 2; angle += speed * dt / 2 }
        if (quiet > 0.1f && abs(angle) < 0.15f && abs(speed) < 1.5f) { angle = 0f; done = true }
    }
    override fun DrawScope.draw(s: Theatre, t: Float) = Unit
    override fun over(s: Theatre) { angle = 0f; s.calm(this) }
}

/** A day on the way: a tag of cloth that hangs on the thread of the chat. Without a stage it hangs as well, and does not swing. */
@Composable
internal fun DayTag(name: String, start: androidx.compose.ui.unit.Dp = 10.dp) {
    val s = LocalTheatre.current; val dye = Ui.dye
    Box(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 10.dp, start = start)) {
        Box(Modifier.graphicsLayer { transformOrigin = TransformOrigin(0f, 0.5f); rotationZ = s?.wind ?: 0f }.drawBehind { tag(Offset.Zero, size, dye) }.padding(start = 40.dp, end = 16.dp, top = 6.dp, bottom = 6.dp)) {
            Text(name.uppercase(), color = dye.onCloth, style = Type.labelSmall.copy(letterSpacing = 0.4.sp))
        }
    }
}
/** The tag itself; its string is tied to the thread at the left middle of [at]. */
internal fun DrawScope.tag(at: Offset, s: Size, dye: Dye) {
    val x = 14.dp.toPx(); val cut = minOf(12.dp.toPx(), s.height * 0.4f)
    val p = Path().apply { moveTo(at.x + x, at.y + s.height / 2); lineTo(at.x + x + cut, at.y); lineTo(at.x + s.width - 5.dp.toPx(), at.y); quadraticTo(at.x + s.width, at.y, at.x + s.width, at.y + 5.dp.toPx()); lineTo(at.x + s.width, at.y + s.height - 5.dp.toPx()); quadraticTo(at.x + s.width, at.y + s.height, at.x + s.width - 5.dp.toPx(), at.y + s.height); lineTo(at.x + x + cut, at.y + s.height); close() }
    translate(1.dp.toPx(), 2.5.dp.toPx()) { drawPath(p, Color.Black, 0.18f) }
    drawPath(p, dye.cloth); val eye = Offset(at.x + x + cut + 3.dp.toPx(), at.y + s.height / 2)
    drawCircle(dye.ground, 3.6.dp.toPx(), eye); drawLine(dye.solid, Offset(at.x, eye.y), eye, 2.4.dp.toPx(), StrokeCap.Round); drawCircle(dye.solid, 4.4.dp.toPx(), Offset(at.x, eye.y))
}

/** The days fly past on their thread, while the page itself is somewhere else. [up]: into the past. */
internal class Flyby(private val days: List<String>, private val up: Boolean) : Act(LONG) {
    private var tags: List<Pair<Flat, Float>>? = null // the tags with their names, all made before the first one comes
    override fun DrawScope.draw(s: Theatre, t: Float) {
        val p = s.paints ?: return; val v = t / LONG; val a = minOf(gentle(v * 5), gentle((1 - v) * 5)); val x = 10.dp.toPx()
        drawLine(p.dye.solid, Offset(x, 0f), Offset(x, size.height), 5.dp.toPx(), alpha = a)
        for (i in 0 until 26) { val y = ((lot(i) + (if (up) 1 else -1) * v * (3.5f + 3 * lot(i + 9))) % 1f + 1f) % 1f * size.height * 1.3f - size.height * 0.15f; drawLine(p.dye.solid, Offset(size.width * lot(i + 60), y - 90.dp.toPx()), Offset(size.width * lot(i + 60), y + 90.dp.toPx()), 2.dp.toPx(), StrokeCap.Round, alpha = 0.35f * a) }
        val n = days.size; if (n == 0) return
        val tags = tags ?: days.map { d ->
            val m = p.measure.measure(d.uppercase(), Type.title.copy(color = p.dye.onCloth), maxLines = 1, softWrap = false); val w = m.size.width + 64.dp.toPx(); val h = m.size.height + 22.dp.toPx()
            val big = ((size.width - 56.dp.toPx()) / w).coerceIn(0.5f, 2f)
            flat(Rect(-6.dp.toPx(), -h / 2 - 2.dp.toPx(), w + 4.dp.toPx(), h / 2 + 5.dp.toPx()), big * 0.75f) { tag(Offset(0f, -h / 2), Size(w, h), p.dye); drawText(m, topLeft = Offset(44.dp.toPx(), -m.size.height / 2f)) } to big
        }.also { tags = it }
        val way = gentle(v) * (n + 1.2f)
        days.forEachIndexed { i, d ->
            val k = way - i - 0.6f; if (k < -1f || k > 1f) return@forEachIndexed // each crosses the page once
            // as large as the page allows: they are read in passing
            val y = size.height * (0.45f + (if (up) 0.62f else -0.62f) * k); val (f, big) = tags[i]
            rotate((if (up) -1 else 1) * (13f + 9f * k), Offset(x, y)) { scale(big, Offset(x, y)) { put(f, Offset(x, y)) } }
        }
    }
    companion object { const val LONG = 460f }
}

/** The message that was looked for: for a moment it is the only thing in the light. */
internal class Lamp(private val f: Fabric) : Act(1_300f) {
    private var ring: Flat? = null
    override val room get() = Span.PAGE // the dark is everywhere; the message itself stays in the list
    override fun ended(t: Float) = t >= long || t > 80f && !f.alive
    override fun DrawScope.draw(s: Theatre, t: Float) {
        val p = s.paints ?: return; val r = s.at(f.place) ?: return; if (f.away) return
        val a = minOf(gentle(t / 130f), gentle((long - t) / 420f)); val k = 1f + 0.07f * springy(t / 420f) * gentle((long - t) / 420f)
        drawRect(p.c.scrim, alpha = 0.66f * a)
        val near = s.at(s.list) ?: Rect(Offset.Zero, size)
        clipRect(0f, near.top, size.width, near.bottom) {
        val round = CornerRadius(26.dp.toPx()); val wide = 9.dp.toPx() * a
        val o = ring ?: flat(Rect(Offset.Zero, r.size).inflate(11.dp.toPx())) { val q = Rect(Offset.Zero, r.size).inflate(9.dp.toPx()); drawRoundRect(p.dye.solid, q.topLeft, q.size, round, alpha = 0.35f); drawRoundRect(p.dye.solid, q.topLeft, q.size, round, Stroke(2.6.dp.toPx(), pathEffect = seam())) }.also { ring = it }
        fill(o, r.inflate(2.dp.toPx() + wide), a)
        translate(r.left - r.width * (k - 1) / 2, r.top - r.height * (k - 1) / 2) { scale(k, Offset.Zero) { if (!f.layer.isReleased) drawLayer(f.layer) } }
        // A dark cloth does not get brighter by a dark room around it: at night light falls on it.
        if (p.c.text.luminance() > 0.5f) r.inflate(2.dp.toPx()).let { drawRoundRect(p.c.text, it.topLeft, it.size, CornerRadius(20.dp.toPx()), alpha = 0.17f * a) }
        }
    }
}

// ---- the first message to somebody

/** Two threads, one in each dye, run in from both sides and are tied into one large knot; drawn tight, they are the thread of this chat. */
internal class FirstKnot(private val own: Color) : Act(1_500f) {
    override val room get() = Span.PAGE
    private var runs: List<Laid>? = null; private var wide = 0f; private val yarn = Strand()
    override fun step(s: Theatre, t: Float) { if (t in 900f..930f) s.kick(3f) }
    override fun DrawScope.draw(s: Theatre, t: Float) {
        val p = s.paints ?: return; val w = 11.dp.toPx(); val y = size.height * 0.34f
        val all = runs?.takeIf { wide == size.width } ?: Knot.running(size.width / 2, y, minOf(size.width * 0.135f, 84.dp.toPx()), w, -w, size.width + w).whole.map { Laid(it, 3.dp.toPx()) }.also { runs = it; wide = size.width }
        val first = s.once(listOf("rope", own)) { laidRope(own, w) }; val second = s.once(listOf("rope", p.dye.solid)) { laidRope(p.dye.solid, w) }; val dark = s.once("rope below") { laidRope(Color.Black, w) }
        val a = gentle((long - t) / 260f); drawRect(p.c.bg, alpha = 0.55f * a * gentle(t / 160f))
        val v = gentle(t / 860f); val tight = springy((t - 860f) / 420f)
        rotate(5f * sin(t * 0.006f) * (1 - v), Offset(size.width / 2, y)) { scale(1f + 0.16f * v * (1 - tight), Offset(size.width / 2, y)) {
            val whole = all.fold(0f) { l, x -> l + x.long }
            /** Lays the pieces of the line between two shares of it. */
            fun lay(f: Flat, u0: Float, u1: Float, alpha: Float) { var was = 0f; for (x in all) { val i = (u0 * whole - was).coerceIn(0f, x.long); val o = (u1 * whole - was).coerceIn(0f, x.long); if (o - i > 1f) { yarn.lay(f, o - i) { x.at(i + it) }; with(yarn) { put(f, alpha) } }; was += x.long } }
            translate(2.dp.toPx(), 5.dp.toPx()) { lay(dark, 0f, v, 0.16f * a) }
            lay(first, 0f, minOf(v, 0.5f), a); if (v > 0.5f) lay(second, 0.5f, v, a)
        } }
        if (t > 860f) for (i in 0 until 20) { val an = i / 20f * 2 * PI.toFloat(); val q = swift((t - 860f) / 420f); val r = 130.dp.toPx() + 170.dp.toPx() * q; drawLine(if (i % 2 == 0) own else p.dye.solid, Offset(size.width / 2 + cos(an) * r, y + sin(an) * r), Offset(size.width / 2 + cos(an) * (r + 34.dp.toPx() * (1 - q)), y + sin(an) * (r + 34.dp.toPx() * (1 - q))), 5.dp.toPx() * (1 - 0.5f * q), StrokeCap.Round, alpha = a * (1 - q)) }
    }
}

/** A line that is known point by point, every [step] pixels. */
private class Laid(path: Path, private val step: Float) {
    private val m = PathMeasure().also { it.setPath(path, false) }
    val long = m.length
    private val n = ceil(long / step).toInt().coerceAtLeast(1); private val p = FloatArray((n + 1) * 2)
    init { for (i in 0..n) m.getPosition((i * step).coerceAtMost(long)).let { p[i * 2] = it.x; p[i * 2 + 1] = it.y } }
    fun at(s: Float): Offset { val q = (s / step).coerceIn(0f, n.toFloat()); val i = q.toInt().coerceAtMost(n - 1); val k = q - i; return Offset(mid(p[i * 2], p[i * 2 + 2], k), mid(p[i * 2 + 1], p[i * 2 + 3], k)) }
}
