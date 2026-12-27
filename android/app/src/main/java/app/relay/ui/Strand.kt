package app.relay.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.Shape as Outline
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.core.Rhythm
import app.relay.core.Writes
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

// ---- the strand: somebody's own thread, worked while they write
//
// Their thread comes loose from the knot at the side of the chat and sews the outline of the message to be: quick writing
// makes short, close stitches, slow writing long single ones; a pause lets the loose end hang and sway, taking words back
// unpicks stitches. When the message comes, the stitches close into the edge of that very bubble; when nothing comes, the
// thread is drawn back into the knot. Only a coarse pace travels (core/Rhythm); the stitches themselves are made here, so
// they are never the same twice.

/** Somebody writing now, as the fleeting signal says it. [heard] is this phone's time of their last signal. */
@Immutable
data class Writer(val id: String, val name: String, val kind: Writes, val pace: Int, val undo: Boolean, val heard: Long)

/** Who writes in [chat] now, the latest first. The list changes by itself when a signal runs out, without a clock ticking. */
@Composable
fun writers(chat: String, name: (String) -> String = { "" }): List<Writer> {
    val e = LocalActs.current.engine
    val live by e.live.collectAsStateWithLifecycle()
    var tick by remember { mutableIntStateOf(0) }
    val all = remember(live, tick, chat) {
        val now = e.now()
        live.entries.filter { (k, v) -> v.typingUntil > now && (k == chat || k.startsWith("$chat/")) }.sortedByDescending { it.value.stitched }
    }
    val next = all.minOfOrNull { it.value.typingUntil }
    // Looked at again until its time is truly over: a wait that ends too soon (the phone's clock was set back) must not leave the sign standing for ever.
    LaunchedEffect(next) { if (next != null) { while (e.now() < next) delay((next - e.now()).coerceAtLeast(0) + 30); tick++ } }
    return remember(all) { all.map { (k, v) -> val id = if (k == chat) chat else k.substringAfter('/'); Writer(id, name(id), v.kind, if (v.pace == 0) Rhythm.STEADY else v.pace, v.undo, v.stitched) } }
}

private fun Writes.doing(short: Boolean = false) = when (this) {
    Writes.TEXT -> "typing"
    Writes.VOICE -> if (short) "recording" else "recording a voice message" // under a name there is not room for all of it
    Writes.PHOTO -> "choosing a photo"
    Writes.DRAW -> "drawing"
    Writes.STICKER -> "choosing a sticker"
}

/** The words under a name: "typing…", "Guest is recording…", "Guest and Host are typing…". */
fun writingLine(w: List<Writer>, group: Boolean): String = when {
    w.isEmpty() -> ""
    !group -> w[0].kind.doing(true) + "…"
    w.size == 1 -> "${w[0].name} is ${w[0].kind.doing(true)}…"
    else -> spoken(w) + "…"
}

/** What a screen reader says, once: "Contact is typing", never a stitch. */
fun spoken(w: List<Writer>): String = when (w.size) {
    0 -> ""
    1 -> "${w[0].name} is ${w[0].kind.doing()}"
    2 -> "${w[0].name} and ${w[1].name} are " + if (w.all { it.kind == w[0].kind }) w[0].kind.doing() else "writing"
    else -> "${w.size} people are writing"
}

/** Tells a new message whether it came out of a thread that was being worked: then it is pulled tight in place, not woven in. */
@Stable
class Handover {
    internal val shown = HashSet<String>()
    internal val taken = mutableStateListOf<String>()

    /** Asked once by a fresh message from [sender]; true takes the thread over. */
    fun take(sender: String): Boolean = (sender in shown).also { if (it && sender !in taken) taken += sender }
}

/** The stitches of one thread, in dp along a path. Fixed arrays: nothing new is made while it runs. */
internal class Needle(private val cap: Int, seed: Int) {
    private val from = FloatArray(cap)
    private val len = FloatArray(cap)
    private val born = LongArray(cap)
    private var first = 0
    var count = 0; private set
    private var next = 0L
    private val rnd = kotlin.random.Random(seed)
    var pace = Rhythm.STEADY
    var undo = false
    /** The last stitch taken out, as it slips back. */
    var pulledAt = -1L; private set
    var pulledFrom = 0f; private set
    var pulledLen = 0f; private set
    /** When the last stitch went in or out. */
    var touched = 0L; private set

    private fun slot(k: Int) = (first + k) % cap
    fun from(k: Int) = from[slot(k)]
    fun len(k: Int) = len[slot(k)]
    fun born(k: Int) = born[slot(k)]
    /** Where the thread comes out now. */
    val end get() = if (count == 0) 0f else from(count - 1) + len(count - 1)

    fun step(t: Long, back: Boolean = false) {
        if (next == 0L) next = t
        if (t < next) return
        if (back || undo) unpick(t) else stitch(t)
        next = t + if (back) 34L else (BEAT[pace - 1] * (0.65f + 0.7f * rnd.nextFloat())).toLong()
    }

    private fun stitch(t: Long) {
        val l = SIZE[pace - 1] * (0.8f + 0.4f * rnd.nextFloat())
        val s = if (count == 0) 0f else end + l * GAP[pace - 1] * (0.8f + 0.4f * rnd.nextFloat())
        if (count == cap) { first = (first + 1) % cap; count-- }
        val i = slot(count)
        from[i] = s; len[i] = l; born[i] = t; count++; touched = t
    }

    private fun unpick(t: Long) {
        if (count == 0) return
        pulledFrom = from(count - 1); pulledLen = len(count - 1); pulledAt = t
        count--; touched = t
    }

    /** A calm set of stitches at once, for the still sign. */
    fun fill(n: Int) { repeat(n) { stitch(-10_000L) } }

    companion object {
        val BEAT = longArrayOf(1_100, 620, 340, 210)
        val SIZE = floatArrayOf(9f, 7f, 5.2f, 3.8f)
        val GAP = floatArrayOf(0.75f, 0.65f, 0.6f, 0.55f)
    }
}

/** One thread on the stage: who, their needle, and how it ends. */
private class Slot {
    var id: String? = null
    var dye: Dye? = null
    var kind = Writes.TEXT
    var heard = 0L
    var heardAt = SOON // frame time when [heard] changed
    var leftAt = -1L // frame time it began to leave, or -1
    var bornAt = SOON
    var needle = Needle(CAP, 1)
    var seed = 1f
    fun used() = id != null
    fun free() { id = null; leftAt = -1L }
}

/** A time to be set at the next frame. */
private const val SOON = Long.MIN_VALUE
private const val CAP = 30 // about two rounds of the edge
private const val MAX = 3 // threads at once in a group
private val ROW = 56.dp
private val TOP = 12.dp
private val LEFT = 32.dp
private val W = 72.dp
private val H = 38.dp
private val KNOT_X = 10.dp
private val TIE_Y = 26.dp

/**
 * The full strand, at the end of the chat. [writers] come from [writers]; [hand] links it to the message that follows.
 * The row grows in, stays the same height while it is worked, and goes at once when the message takes its place.
 */
@Composable
fun TypingBubble(writers: List<Writer>, group: Boolean, hand: Handover = remember { Handover() }) {
    val c = Ui.c
    val still = Ui.still
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val slots = remember { Array(MAX) { Slot() } }
    var frame by remember { mutableLongStateOf(0L) }
    var used by remember { mutableIntStateOf(0) }
    val height = remember { Animatable(0f) }
    // Everybody keeps their colour as long as they write, whoever gave the last sign.
    val own = Ui.dye
    val dyes = writers.associate { it.id to if (group) dyeOf(it.id) else own }
    val ground = Ui.dye.ground
    val tint = if (group && writers.isNotEmpty()) dyeOf(writers.minOf { it.id }).tint else Ui.dye.tint

    // Who is on the stage: new threads come in, those gone leave (drawn back) or are taken by their message.
    @Suppress("UNUSED_VARIABLE") val takes = hand.taken.size // read here, so a taken thread is seen at once
    val quiet = remember { HashMap<String, Long>() } // threads taken by a message: their older signals are over
    val cut = remember { BooleanArray(1) }
    SideEffect {
        hand.taken.forEach { id -> slots.forEach { s -> if (s.id == id) { quiet[id] = s.heard; s.free(); if (slots.none { it.used() }) cut[0] = true } } }
        if (hand.taken.isNotEmpty()) hand.taken.clear()
        writers.take(MAX).forEach { w ->
            if ((quiet[w.id] ?: Long.MIN_VALUE) >= w.heard) return@forEach
            val s = slots.firstOrNull { it.id == w.id } ?: slots.firstOrNull { !it.used() }?.also {
                it.id = w.id; it.bornAt = SOON; it.heardAt = SOON; it.heard = w.heard; it.seed = (w.id.hashCode() and 0xffff) / 65535f
                it.needle = Needle(CAP, w.id.hashCode() xor w.heard.toInt()).also { n -> if (still) n.fill(11) }
            } ?: return@forEach
            s.dye = dyes[w.id]
            s.leftAt = -1L; s.kind = w.kind; s.needle.pace = w.pace; s.needle.undo = w.undo && !still
            if (s.heard != w.heard) { s.heard = w.heard; s.heardAt = SOON }
        }
        slots.forEach { s -> if (s.used() && writers.none { it.id == s.id && (quiet[it.id] ?: Long.MIN_VALUE) < it.heard } && s.leftAt < 0) { if (still) s.free() else s.leftAt = SOON } }
        hand.shown.clear(); slots.forEach { s -> s.id?.let { hand.shown += it } }
        used = slots.count { it.used() }
    }
    val tall = { if (still) (if (used > 0) ROW.value else 0f) else height.value } // still: no movement, the row is there or not
    LaunchedEffect(used, still) {
        val target = if (used > 0) ROW.value else 0f
        if (still || cut[0]) { cut[0] = false; height.snapTo(target) } else height.animateTo(target, if (target > 0) Motion.soft() else tween(Film.UNPICK, easing = Film.leave))
    }
    LaunchedEffect(used > 0, still) {
        if (used == 0 || still) return@LaunchedEffect
        while (true) withFrameMillis { t ->
            frame = t
            var left = 0
            slots.forEach { s ->
                if (!s.used()) return@forEach
                val n = s.needle
                if (s.bornAt == SOON) s.bornAt = t
                if (s.heardAt == SOON) s.heardAt = t
                if (s.leftAt == SOON) s.leftAt = t
                if (s.leftAt >= 0) {
                    val gone = t - s.leftAt
                    if (gone > 300) n.step(t, back = true)
                    if (gone > 300 && n.count == 0 && t - n.touched > 220 || s.kind != Writes.TEXT && gone > 320) s.free()
                } else if (s.kind == Writes.TEXT && t - s.heardAt < PAUSE) n.step(t)
                if (s.used()) left++
            }
            if (left != used) used = left
        }
    }
    val words = spoken(writers)
    val names = if (group) writers.take(MAX).joinToString(", ") { it.name } else ""
    Box(
        Modifier.fillMaxWidth().layout { m, k -> val h = (tall().dp).roundToPx().coerceAtLeast(0); val p = m.measure(k.copy(minHeight = 0, maxHeight = ROW.roundToPx())); layout(p.width, h) { p.place(0, h - p.height) } }
            .then(if (writers.isEmpty()) Modifier.clearAndSetSemantics { } else Modifier.clearAndSetSemantics { contentDescription = words; liveRegion = LiveRegionMode.Polite }),
    ) {
        val stage = remember { Stage() }
        Canvas(Modifier.fillMaxWidth().height(ROW)) {
            val t = if (still) Long.MAX_VALUE / 4 + used else frame
            stage.size(this)
            clipRect(top = size.height - tall().dp.toPx() - 2.dp.toPx(), bottom = size.height + 4.dp.toPx()) {
                if (rtl) scale(-1f, 1f) { stage.draw(this, slots, own, tint, ground, c.dark, t, still) } else stage.draw(this, slots, own, tint, ground, c.dark, t, still)
            }
        }
        if (names.isNotEmpty()) Say(names, Type.caption, Modifier.align(Alignment.TopStart).padding(start = LEFT + W + 10.dp, top = TOP + 10.dp).graphicsLayer { alpha = (tall() / ROW.value).coerceIn(0f, 1f) }, (writers.firstOrNull()?.let { dyes[it.id] } ?: own).solid, 1)
    }
}

private const val PAUSE = 4_500L

/** The drawing tools of a strand, made once per size. */
private class Stage {
    private var made = 0f
    val outer = Path(); val inner = Path(); val seg = Path(); val tail = Path(); val line = Path()
    val outerM = PathMeasure(); val innerM = PathMeasure()
    var lap = 1f; var lapIn = 1f; var d = 1f
    var stitch = Stroke(1f); var thread = Stroke(1f); var thin = Stroke(1f)

    fun size(s: DrawScope) {
        if (made == s.density) return
        made = s.density; d = s.density
        fun shape(p: Path, inset: Float) {
            p.reset()
            val r = Rect(LEFT.value * d + inset, TOP.value * d + inset, (LEFT + W).value * d - inset, (TOP + H).value * d - inset)
            p.addOutline(androidx.compose.foundation.shape.RoundedCornerShape(Shape.tie, 19.dp, 19.dp, 19.dp).createOutline(Size(r.width, r.height), LayoutDirection.Ltr, s))
            p.translate(Offset(r.left, r.top))
        }
        shape(outer, 0f); shape(inner, 2.6f * d)
        outerM.setPath(outer, true); innerM.setPath(inner, true)
        lap = outerM.length / d; lapIn = innerM.length / d
        stitch = Stroke(2.3f * d, cap = StrokeCap.Round); thread = Stroke(2.5f * d, cap = StrokeCap.Round, join = StrokeJoin.Round); thin = Stroke(1.8f * d, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }

    private val start get() = Offset(LEFT.value * d, TIE_Y.value * d)

    fun draw(s: DrawScope, slots: Array<Slot>, own: Dye, tint: Color, ground: Color, dark: Boolean, t: Long, still: Boolean) = with(s) {
        translate(0f, size.height - ROW.toPx()) {
            var any = 0
            slots.forEach { if (it.used()) any++ }
            if (any == 0) return@translate
            // The cloth of the message to be, a little fuller the more is sewn.
            var sewn = 0
            slots.forEach { if (it.used()) sewn += it.needle.count }
            drawPath(outer, tint.copy(alpha = (0.42f + 0.4f * (sewn / CAP.toFloat()).coerceAtMost(1f)) * tint.alpha))
            val knotAt = Offset(KNOT_X.toPx(), TIE_Y.toPx())
            var k = 0
            slots.forEachIndexed { i, sl ->
                if (!sl.used()) return@forEachIndexed
                val dye = (sl.dye ?: own).solid
                val pull = if (sl.leftAt < 0) 0f else ((t - sl.leftAt) / 300f).coerceIn(0f, 1f)
                val grow = if (still) 1f else if (sl.bornAt == SOON) 0f else ((t - sl.bornAt) / 260f).coerceIn(0f, 1f)
                lead(this, knotAt, k, any, dye, grow, if (sl.kind != Writes.TEXT && sl.leftAt >= 0) 1f - pull else 1f)
                if (grow >= 1f) when (sl.kind) {
                    Writes.TEXT -> sew(this, sl, dye, t, pull, still)
                    else -> figure(this, sl, dye, t, 1f - pull, still)
                }
                k++
            }
            knot(knotAt, (slots.firstOrNull { it.used() }?.dye ?: own).solid, ground, open = true)
        }
    }

    /** The thread from the knot to the edge of the cloth; several braid. */
    private fun lead(s: DrawScope, knotAt: Offset, k: Int, n: Int, dye: Color, grow: Float, alpha: Float) = with(s) {
        val end = start
        val x1 = knotAt.x + (end.x + 3.dp.toPx() - knotAt.x) * grow
        if (n == 1) { drawLine(dye.copy(alpha = alpha), knotAt, Offset(x1, end.y), 2.5.dp.toPx(), StrokeCap.Round); return@with }
        line.reset()
        for (j in 0..10) {
            val u = j / 10f
            val y = end.y + 1.8.dp.toPx() * sin(PI * 1.5 * u + 2 * PI * k / n).toFloat() * sin(PI * u).toFloat()
            val x = knotAt.x + (x1 - knotAt.x) * u
            if (j == 0) line.moveTo(x, y) else line.lineTo(x, y)
        }
        drawPath(line, dye.copy(alpha = alpha), style = thin)
    }

    private fun place(m: PathMeasure, len: Float, at: Float): Float { val l = len * d; var x = (at * d) % l; if (x < 0) x += l; return x }

    /** A piece of the edge from [a] to [b], counted the other way round, so the stitches go up from the tie and over the top. */
    private fun piece(m: PathMeasure, a: Float, b: Float) {
        val l = m.length
        val x0 = l - b; val x1 = l - a
        if (x0 >= 0f) m.getSegment(x0, x1, seg, true) else { m.getSegment(0f, x1, seg, true); m.getSegment(l + x0, l, seg, true) }
    }

    /** Running stitches along the edge; every second round a little inside, so the edge fills like a hem. */
    private fun sew(s: DrawScope, sl: Slot, dye: Color, t: Long, pull: Float, still: Boolean) = with(s) {
        val n = sl.needle
        val near = n.count > CAP - 4
        var tip = start; var dir = Offset(0f, -1f)
        for (k in 0 until n.count) {
            val f = n.from(k); val round = (f / lap).toInt()
            val m = if (round % 2 == 0) outerM else innerM
            val len = if (round % 2 == 0) lap else lapIn
            val grown = if (still) 1f else sewEase(((t - n.born(k)) / 150f).coerceIn(0f, 1f))
            val a = place(m, len, f); val b = a + n.len(k) * d * grown
            val fade = if (near) ((k + 1) / 3f).coerceAtMost(1f) else 1f
            seg.reset()
            piece(m, a, b)
            drawPath(seg, dye.copy(alpha = fade), style = stitch)
            if (k == n.count - 1) { val e = m.length - (b % m.length); tip = m.getPosition(e); dir = -m.getTangent(e) }
        }
        if (n.pulledAt >= 0 && t - n.pulledAt < 140) {
            val f = n.pulledFrom; val round = (f / lap).toInt()
            val m = if (round % 2 == 0) outerM else innerM
            val a = place(m, if (round % 2 == 0) lap else lapIn, f)
            val b = (a + n.pulledLen * d * (1f - (t - n.pulledAt) / 140f)).coerceAtMost(m.length)
            seg.reset(); piece(m, a, b); drawPath(seg, dye.copy(alpha = 0.7f), style = stitch)
        }
        // The loose end: it leads while they write, hangs and sways when they stop, and slips in when it ends.
        val quiet = if (still) Long.MAX_VALUE / 8 else t - maxOf(sl.heardAt + PAUSE, n.touched + 600)
        val hang = if (quiet <= 0) 0.2f else (0.2f + 0.8f * (quiet / 900f)).coerceAtMost(1f)
        val sway = if (quiet <= 0 || still) 0f else 0.34f * sin(2 * PI * quiet / 1_700.0).toFloat() * exp(-quiet / 2_600.0).toFloat()
        val along = atan2(dir.y, dir.x)
        val down = (PI / 2).toFloat()
        val ang = along + (down - along).let { var x = it; while (x > PI) x -= (2 * PI).toFloat(); while (x < -PI) x += (2 * PI).toFloat(); x } * hang + sway
        val l = 11.dp.toPx() * (1f - pull)
        if (l > 0.5f) {
            tail.reset(); tail.moveTo(tip.x, tip.y)
            val cx = tip.x + dir.x * 4.dp.toPx(); val cy = tip.y + dir.y * 4.dp.toPx()
            tail.quadraticTo(cx, cy, tip.x + cos(ang) * l, tip.y + sin(ang) * l)
            drawPath(tail, dye.copy(alpha = 0.9f), style = thin)
        }
    }

    /** Other kinds are other gestures of the same thread: a wave that moves as they speak, a frame being tied, a line, a flower. */
    private fun figure(s: DrawScope, sl: Slot, dye: Color, t: Long, alpha: Float, still: Boolean) = with(s) {
        val cx = (LEFT + W / 2).toPx(); val cy = (TOP + H / 2).toPx()
        val age = if (still) 1_000L else t - sl.bornAt
        val col = dye.copy(alpha = alpha)
        when (sl.kind) {
            Writes.VOICE -> {
                val x0 = start.x + 4.dp.toPx(); val x1 = (LEFT + W).toPx() - 8.dp.toPx()
                val ph = age / 1000f
                val env = (0.5f + 0.3f * sin(ph * 2.3f + sl.seed * 9f) + 0.2f * sin(ph * 5.9f + sl.seed * 4f)).coerceIn(0.18f, 1f)
                for (way in intArrayOf(-1, 1)) { // two strands, as in the yarn that comes of it (ui/Yarn.kt)
                    line.reset()
                    for (j in 0..28) {
                        val u = j / 28f
                        val y = cy + way * 8.dp.toPx() * env * sin(PI * u).toFloat() * sin(2 * PI * (2.4f * u - ph * 1.3f)).toFloat()
                        val x = x0 + (x1 - x0) * u
                        if (j == 0) line.moveTo(x, y) else line.lineTo(x, y)
                    }
                    drawPath(line, if (way < 0) dye.copy(alpha = alpha * 0.5f) else col, style = stitch)
                }
            }
            Writes.PHOTO -> {
                val round = age / 2_200; val ph = (age % 2_200) / 2_200f
                val p = if (still) 1f else if (ph < 0.6f) sewEase(ph / 0.6f) else if (ph < 0.82f) 1f else 1f - (ph - 0.82f) / 0.18f
                val side = 22.dp.toPx(); val tilt = ((round * 7919 + (sl.seed * 100).toInt()) % 11 - 5).toFloat()
                rotate(tilt, Offset(cx, cy)) {
                    line.reset()
                    val per = 4 * side; var left = per * p
                    val x0 = cx - side / 2; val y0 = cy - side / 2
                    line.moveTo(x0, y0)
                    for (e in 0 until 4) {
                        if (left <= 0) break
                        val step = minOf(side, left); left -= step
                        val dx = DX[e]; val dy = DX[(e + 3) % 4]
                        val ex = x0 + side * CX[e]; val ey = y0 + side * CX[(e + 3) % 4]
                        line.lineTo(ex + dx * step, ey + dy * step)
                        if (step >= side) drawCircle(col, 2.3.dp.toPx(), Offset(ex + dx * side, ey + dy * side))
                    }
                    drawPath(line, col, style = thread)
                }
            }
            Writes.DRAW -> {
                val round = age / 2_400; val ph = (age % 2_400) / 2_400f
                val p = if (still) 1f else sewEase((ph / 0.75f).coerceAtMost(1f))
                val a = if (still) 0.6f else 1f - ((ph - 0.8f) / 0.2f).coerceIn(0f, 1f)
                val phi = (round * 2.399f + sl.seed * 6f); val b = 2 + (round % 2)
                line.reset()
                val n = (40 * p).toInt().coerceAtLeast(1)
                for (j in 0..n) {
                    val u = j / 40f
                    val x = cx + 24.dp.toPx() * sin(2 * PI * u + phi).toFloat()
                    val y = cy + 10.dp.toPx() * sin(2 * PI * b * u / 2 + phi / 2).toFloat()
                    if (j == 0) line.moveTo(x, y) else line.lineTo(x, y)
                }
                drawPath(line, col.copy(alpha = col.alpha * a), style = thin)
            }
            Writes.STICKER -> {
                val round = age / 2_000; val ph = (age % 2_000) / 2_000f
                val p = if (still) 1f else sewEase((ph / 0.7f).coerceAtMost(1f))
                val a = if (still) 1f else 1f - ((ph - 0.82f) / 0.18f).coerceIn(0f, 1f)
                line.reset()
                val n = (60 * p).toInt().coerceAtLeast(1)
                val turn = round * 0.6f + sl.seed * 3f
                for (j in 0..n) {
                    val th = 2 * PI * j / 60 + turn
                    val r = 11.dp.toPx() * (0.5f + 0.5f * cos(5 * (th - turn)).toFloat())
                    val x = cx + r * cos(th).toFloat(); val y = cy + r * sin(th).toFloat()
                    if (j == 0) line.moveTo(x, y) else line.lineTo(x, y)
                }
                drawPath(line, col.copy(alpha = col.alpha * a), style = thin)
            }
            Writes.TEXT -> Unit
        }
    }
}

private val DX = floatArrayOf(1f, 0f, -1f, 0f) // the four sides of a frame, as steps and corners
private val CX = floatArrayOf(0f, 1f, 1f, 0f)

private fun sewEase(x: Float) = 1f - (1f - x) * (1f - x) * (1f - x)

/**
 * The small strand, for the list of chats, the bar of a chat and the button to the newest messages: three stitches sewn
 * along a short line in the pace of the writer, and the same gestures for the other kinds. Still: three stitches and an end.
 */
@Composable
fun StrandMark(w: Writer, color: Color, modifier: Modifier = Modifier) {
    val still = Ui.still
    val needle = remember(w.id) { Needle(3, w.id.hashCode()).also { it.fill(if (still) 3 else 0) } }
    var frame by remember { mutableLongStateOf(0L) }
    val heard = remember(w.id) { longArrayOf(SOON, w.heard) } // frame time of the last signal, and that signal
    needle.pace = w.pace; needle.undo = w.undo && !still
    val now by rememberUpdatedState(w)
    LaunchedEffect(w.id, still) {
        if (!still) while (true) withFrameMillis { t ->
            frame = t
            if (heard[0] == SOON || heard[1] != now.heard) { heard[0] = t; heard[1] = now.heard }
            if (now.kind == Writes.TEXT && t - heard[0] < PAUSE) needle.step(t)
        }
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier.size(22.dp, 12.dp).clearAndSetSemantics { }) {
        if (rtl) scale(-1f, 1f) { mark(needle, w.kind, color, if (still) Long.MAX_VALUE / 4 else frame, still) } else mark(needle, w.kind, color, if (still) Long.MAX_VALUE / 4 else frame, still)
    }
}

private fun DrawScope.mark(n: Needle, kind: Writes, color: Color, t: Long, still: Boolean) {
    val y = size.height / 2; val w = size.width; val sw = 2.dp.toPx()
    val long = 22f // dp of one run along the line, before it begins again on the left
    when (kind) {
        Writes.TEXT -> {
            for (k in 0 until n.count) {
                val grown = if (still) 1f else sewEase(((t - n.born(k)) / 150f).coerceIn(0f, 1f))
                var a = (n.from(k) % long) * density
                if (still) a = (k * 7.5f) * density
                val b = (a + (if (still) 4.5f else n.len(k)) * density * grown).coerceAtMost(w)
                drawLine(color.copy(alpha = if (still) 1f else ((k + 1) / 3f + 0.34f).coerceAtMost(1f)), Offset(a, y), Offset(b, y), sw, StrokeCap.Round)
            }
        }
        Writes.VOICE -> {
            val ph = if (still) 0.3f else t / 1000f
            for (way in intArrayOf(-1, 1)) {
                var px = 0f; var py = y
                for (j in 0..16) {
                    val u = j / 16f; val x = w * u
                    val yy = y + way * 3.5.dp.toPx() * sin(PI * u).toFloat() * sin(2 * PI * (2f * u - ph * 1.3f)).toFloat()
                    if (j > 0) drawLine(if (way < 0) color.copy(alpha = color.alpha * 0.5f) else color, Offset(px, py), Offset(x, yy), sw, StrokeCap.Round)
                    px = x; py = yy
                }
            }
        }
        Writes.PHOTO -> {
            val side = 8.dp.toPx(); val x0 = w / 2 - side / 2; val y0 = y - side / 2
            drawRect(color, Offset(x0, y0), Size(side, side), style = Stroke(sw))
            drawCircle(color, 1.6.dp.toPx(), Offset(x0 + side, y0))
        }
        Writes.DRAW -> {
            var px = 0f; var py = y
            for (j in 0..16) { val u = j / 16f; val x = w * u; val yy = y + 3.dp.toPx() * sin(2 * PI * 1.5 * u).toFloat(); if (j > 0) drawLine(color, Offset(px, py), Offset(x, yy), sw, StrokeCap.Round); px = x; py = yy }
        }
        Writes.STICKER -> {
            val r = 4.dp.toPx(); repeat(5) { i -> val a = 2 * PI * i / 5; drawCircle(color, r * 0.45f, Offset(w / 2 + r * cos(a).toFloat(), y + r * sin(a).toFloat())) }
        }
    }
}

/**
 * A message that came out of a worked thread: its edge is first the stitches, which close and let the bubble show, in about
 * four tenths of a second. Nothing moves; the stitches stay on the bubble's own edge.
 */
@Composable
fun Modifier.pulledTight(on: Boolean, shape: Outline, color: Color): Modifier {
    if (!on || Ui.still) return this
    val q = remember { Animatable(0f) }
    LaunchedEffect(Unit) { q.animateTo(1f, tween(420, easing = androidx.compose.animation.core.LinearEasing)) }
    return drawWithCache {
        val edge = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
        val m = PathMeasure().apply { setPath(edge, true) }
        val piece = Path()
        val stroke = Stroke(2.3.dp.toPx(), cap = StrokeCap.Round)
        val every = 11.dp.toPx()
        onDrawWithContent {
            drawContent()
            val v = q.value
            if (v >= 1f) return@onDrawWithContent
            val close = (v / 0.55f).coerceAtMost(1f)
            val fade = 1f - ((v - 0.55f) / 0.45f).coerceIn(0f, 1f)
            val run = every * (0.55f + 0.45f * close)
            var at = 0f
            while (at < m.length) { piece.reset(); m.getSegment(at, (at + run).coerceAtMost(m.length), piece, true); drawPath(piece, color.copy(alpha = fade), style = stroke); at += every }
        }
    }.graphicsLayer { alpha = ((q.value - 0.04f) / 0.3f).coerceIn(0f, 1f) } // the bubble shows through while the stitches close
}
