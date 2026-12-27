package app.relay.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

// A thread between two: this phone and the service, or two phones. Whole, it holds; dashed, they look for each other; torn, the gap is
// where it waits: at this end, in the middle, or at the other end.

internal enum class Gap { MINE, MIDDLE, THEIRS }

/** How the thread is now. [share]: so much of it is whole and the rest still to come. [back]: it comes from the other end. [knot]: one in its middle, closed (true) or open. */
@Immutable
internal data class Ends(val share: Float = 1f, val back: Boolean = false, val gap: Gap? = null, val dashed: Boolean = false, val knot: Boolean? = null)

/** An end of a thread that came apart: three plies that stand off to where [way] points. */
internal fun DrawScope.fray(at: Offset, way: Float, color: Color, w: Float, long: Float) {
    for (a in listOf(-0.5f, 0f, 0.5f)) drawLine(color, at, at + Offset(cos(way + a), sin(way + a)) * (if (a == 0f) long else long * 0.86f), w, StrokeCap.Round)
}

/** The thread from [a] to [b], which lie on one height. [big]: how large its knots are. [wave]: how far it is off its line at a place between 0 and 1. */
internal fun DrawScope.ends(e: Ends, a: Offset, b: Offset, ink: Color, soft: Color, ground: Color, w: Float, big: Float, wave: ((Float) -> Float)? = null) {
    val long = b.x - a.x; val y = a.y
    if (long <= 0f) return
    fun line(from: Float, to: Float) = Path().apply {
        moveTo(from, y + (wave?.invoke((from - a.x) / long) ?: 0f))
        if (wave == null) lineTo(to, y) else for (i in 1..48) { val x = from + (to - from) * i / 48; lineTo(x, y + wave((x - a.x) / long)) }
    }
    val gap = e.gap
    when {
        gap != null -> {
            // Both ends hang down where it is torn; the piece at the end that waits is short.
            val open = big * 4.6f; val bend = big * 2.2f; val fall = big * 1.7f
            val m = a.x + long * (if (gap == Gap.MINE) 0.2f else if (gap == Gap.MIDDLE) 0.5f else 0.8f)
            val l = maxOf(a.x + bend + 1f, m - open / 2); val r = minOf(b.x - bend - 1f, m + open / 2)
            cord(Path().apply { moveTo(a.x, y); lineTo(l - bend, y); quadraticTo(l - bend * 0.2f, y, l, y + fall) }, ink, w, false)
            cord(Path().apply { moveTo(b.x, y); lineTo(r + bend, y); quadraticTo(r + bend * 0.2f, y, r, y + fall) }, ink, w, false)
            fray(Offset(l, y + fall), 1.2f, ink, w * 0.42f, big * 1.5f); fray(Offset(r, y + fall), PI.toFloat() - 1.2f, ink, w * 0.42f, big * 1.5f)
        }
        e.dashed -> thread(a, b, soft, w * 0.7f, effect = future())
        else -> {
            val s = e.share.coerceIn(0f, 1f); val x = if (e.back) b.x - long * s else a.x + long * s
            if (s < 1f) thread(Offset(x, y), if (e.back) a else b, soft, w * 0.6f, effect = future())
            val m = a.x + long / 2
            if (e.knot == false) { cord(line(a.x, m - big), ink, w, false); cord(line(m + big, b.x), ink, w, false); drawCircle(ink, big * 0.8f, Offset(m, y), style = Stroke(big * 0.42f)) }
            else if (s > 0f) cord(if (e.back) line(x, b.x) else line(a.x, x), ink, w, false)
            if (e.knot == true) knot(Offset(m, y + (wave?.invoke(0.5f) ?: 0f)), ink, ground, big, ring = big * 0.3f)
            if (s > 0f && s < 1f) knot(Offset(x, y), ink, ground, big * 0.85f, ring = big * 0.25f)
        }
    }
}

/** How high the signs of the two ends are, and where the thread runs. */
private val HIGH = 64.dp
private val ROW = 34.dp
/** The room of one end with its name. */
private val END = 84.dp
private val PHONE = 38.dp
private val HOUSE = 58.dp

/**
 * The two ends with their names, and the thread between them. [said]: the one sentence for a screen reader. [house]: the other end is the
 * service and not a phone. [waiting]: so many wait at this end, as open knots, or as a number when they are more than five.
 * [run]: a swing that runs over and back, 0 to 2, or below 0. [over]: a few words at the other end, above the thread.
 */
@Composable
internal fun TwoEnds(e: Ends, mine: String, theirs: String, said: String, modifier: Modifier = Modifier, @DrawableRes house: Int? = null, waiting: Int = 0, run: () -> Float = { -1f }, over: String? = null) {
    val c = Ui.c; val ink = Ui.dye.solid
    val at by animateFloatAsState(e.share.coerceIn(0f, 1f), if (Ui.still) snap() else tween(300), label = "ends")
    Box(modifier.widthIn(max = 440.dp).fillMaxWidth().clearAndSetSemantics { contentDescription = said }) {
        Canvas(Modifier.fillMaxWidth().height(HIGH)) {
            val y = ROW.toPx(); val from = Offset(END.toPx() / 2 + PHONE.toPx() / 2, y); val to = Offset(size.width - END.toPx() / 2 - (if (house != null) HOUSE else PHONE).toPx() / 2, y)
            val u = run(); val high = 9.dp.toPx()
            ends(e.copy(share = at), from, to, ink, c.lineStrong, c.surface, 4.dp.toPx(), 6.dp.toPx(), if (u < 0f) null else { x -> val m = if (u < 1f) u else 2f - u; high * exp(-(x - m) * (x - m) * 90f) * sin((x - m) * 26f + 1.2f) * minOf(1f, 6f * x, 6f * (1f - x)) })
            if (waiting in 1..5) for (i in 0 until waiting) knot(Offset(from.x + (9 + 11.5f * i).dp.toPx(), y), c.warn, c.surface, 4.6.dp.toPx(), open = true, ring = 2.dp.toPx())
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            End(mine, e.gap == Gap.MINE, null)
            End(theirs, e.gap == Gap.THEIRS, house)
        }
        if (waiting > 5) Box(Modifier.padding(start = END / 2 + PHONE / 2 + 5.dp).height(ROW * 2), Alignment.CenterStart) {
            Box(Modifier.drawBehind { drawRoundRect(c.surface, cornerRadius = CornerRadius(size.height / 2)); drawRoundRect(c.warn, cornerRadius = CornerRadius(size.height / 2), style = Stroke(2.dp.toPx())) }.padding(horizontal = 8.dp, vertical = 2.dp)) { Say(if (waiting > 999) "999+" else "$waiting", Type.captionBold, color = c.text) }
        }
        if (over != null) Box(Modifier.fillMaxWidth().padding(start = END - 12.dp, end = END - 8.dp).height(ROW - 8.dp), Alignment.BottomEnd) { Whole(over, Type.captionBold, color = c.text) }
    }
}

@Composable
private fun End(name: String, waits: Boolean, @DrawableRes house: Int?) = Column(Modifier.width(END), horizontalAlignment = Alignment.CenterHorizontally) {
    val c = Ui.c
    Box(Modifier.height(HIGH), Alignment.Center) {
        if (house == null) Canvas(Modifier.size(PHONE, HIGH - 4.dp)) { phone(c.surface2, if (waits) c.warn else c.text2, waits) }
        else Box(Modifier.size(HOUSE).drawBehind {
            val s = 1.6.dp.toPx(); val o = Offset(s / 2, s / 2); val all = Size(size.width - s, size.height - s)
            drawRoundRect(c.surface2, o, all, CornerRadius(16.dp.toPx())); drawRoundRect(c.text2, o, all, CornerRadius(16.dp.toPx()), Stroke(s))
        }, Alignment.Center) { Glyph(house, size = 28.dp, tint = c.text2) }
    }
    // With large letters each word has its own line, made smaller where it is too long: a name broken in two is no name.
    val words = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.25f && ' ' in name) listOf(name.substringBeforeLast(' '), name.substringAfterLast(' ')) else listOf(name)
    for (w in words) Whole(w, Type.caption.copy(textAlign = TextAlign.Center), Modifier.padding(horizontal = 2.dp), c.text2, least = 0.4f, lines = if (words.size == 1 && ' ' in name) 2 else 1)
}

/** A phone as large as this place. [waits]: it is what everything waits for: a thick edge, and an open knot on its glass. */
private fun DrawScope.phone(glass: Color, edge: Color, waits: Boolean) {
    val k = size.width / 38f; val s = (if (waits) 3f else 1.8f) * k; val o = Offset(s / 2, s / 2); val all = Size(size.width - s, size.height - s); val r = CornerRadius(8 * k)
    drawRoundRect(glass, o, all, r); drawRoundRect(edge, o, all, r, Stroke(s))
    drawLine(edge, Offset(size.width / 2 - 4 * k, 7 * k), Offset(size.width / 2 + 4 * k, 7 * k), 2 * k, StrokeCap.Round)
    if (waits) drawCircle(edge, 6 * k, Offset(size.width / 2, size.height / 2 + 2 * k), style = Stroke(2.6f * k))
}

/** The same in one line below a few words, in their [color]. [moves]: while something goes across, the needle pulls the thread. */
@Composable
internal fun SmallEnds(e: Ends, moves: Boolean, color: Color, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth(), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
    val soft = color.copy(alpha = color.alpha * 0.55f)
    @Composable fun small(waits: Boolean) = Canvas(Modifier.size(10.dp, 16.dp)) {
        val s = 1.5.dp.toPx(); val o = Offset(s / 2, s / 2); val all = Size(size.width - s, size.height - s); val r = CornerRadius(3.dp.toPx())
        if (waits) drawRoundRect(color, o, all, r); drawRoundRect(color, o, all, r, Stroke(s))
    }
    small(e.gap == Gap.MINE)
    if (moves) Sewing(e.share, Modifier.weight(1f).then(if (e.back) Modifier.graphicsLayer { scaleX = -1f } else Modifier), color, soft)
    else Canvas(Modifier.weight(1f).height(16.dp)) { val y = 7.dp.toPx(); ends(e, Offset(1.dp.toPx(), y), Offset(size.width - 1.dp.toPx(), y), color, soft, Color.Transparent, 2.6.dp.toPx(), 3.6.dp.toPx()) }
    small(e.gap == Gap.THEIRS)
}

/** While [on], a swing runs from one end to the other and back, and comes to its end before it stops. */
@Composable
internal fun rememberErrand(on: Boolean): () -> Float {
    val at = remember { Animatable(-1f) }; val still = Ui.still
    val going = androidx.compose.runtime.rememberUpdatedState(on)
    LaunchedEffect(on, still) {
        if (still || !on && at.value < 0f) { at.snapTo(-1f); return@LaunchedEffect }
        if (at.value < 0f) at.snapTo(0f)
        do { at.animateTo(2f, tween(((2f - at.value) * 420).toInt().coerceAtLeast(1), easing = LinearEasing)); at.snapTo(if (going.value) 0f else -1f) } while (going.value)
    }
    return remember(at) { { at.value } }
}

/** How far below the string the words of a tag begin. */
private val COLLAR = 24.dp

/** A small tag of paper on a string that comes down [string] from the upper edge. [edge]: its rim; a thick one when something is wrong. */
@Composable
internal fun PaperTag(string: Dp, modifier: Modifier = Modifier, thread: Color = Ui.dye.solid, edge: Color = Ui.c.lineStrong, wrong: Boolean = false, paper: Color = Ui.c.surface, swing: () -> Float = { 0f }, /** So far apart the two ends of the string begin, from their middle. */ spread: Dp = 1.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.graphicsLayer { transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f); rotationZ = swing() }.drawBehind {
        val t = string.toPx(); val cut = 15.dp.toPx(); val r = 16.dp.toPx(); val m = size.width / 2; val w = size.width; val h = size.height; val s = (if (wrong) 2.4.dp else 1.4.dp).toPx()
        val shape = Path().apply {
            moveTo(cut, t); lineTo(w - cut, t); lineTo(w - s / 2, t + cut); lineTo(w - s / 2, h - r); quadraticTo(w - s / 2, h - s / 2, w - r, h - s / 2)
            lineTo(r, h - s / 2); quadraticTo(s / 2, h - s / 2, s / 2, h - r); lineTo(s / 2, t + cut); close()
        }
        val hole = Offset(m, t + 12.dp.toPx())
        drawPath(shape, paper); drawPath(shape, edge, style = Stroke(s))
        drawCircle(edge, 5.dp.toPx(), hole, style = Stroke(1.4.dp.toPx()))
        // The string goes through the hole and comes back.
        cord(Path().apply { moveTo(m - spread.toPx(), 0f); quadraticTo(m - spread.toPx() - 3.dp.toPx(), t * 0.6f, hole.x, hole.y); quadraticTo(m + spread.toPx() + 3.dp.toPx(), t * 0.6f, m + spread.toPx(), 0f) }, thread, 2.4.dp.toPx(), false)
    }.padding(start = 18.dp, end = 18.dp, top = string + COLLAR, bottom = 14.dp), Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally, content)
}

/** How high one line of [style] is, also when Android sets its letters larger. */
@Composable
internal fun lineHigh(style: androidx.compose.ui.text.TextStyle): Dp = with(androidx.compose.ui.platform.LocalDensity.current) { (style.fontSize.toPx() * style.lineHeight.value / style.fontSize.value).toDp() }

/**
 * One step of several on a thread that runs down at the left from the first to the last, and what belongs to it directly below its words.
 * [done]: its knot is tied, and the thread to the next one is whole. [before]: the step before it is done.
 */
@Composable
internal fun ThreadStep(words: String, done: Boolean, before: Boolean, first: Boolean, last: Boolean, content: @Composable ColumnScope.() -> Unit = {}) {
    val ink = Ui.dye.solid; val soft = Ui.c.lineStrong; val bg = Ui.c.bg; val line = lineHigh(Type.body)
    val tie by animateFloatAsState(if (done) 1f else 0f, if (Ui.still) snap() else Motion.tie(), label = "step")
    Column(Modifier.fillMaxWidth().drawBehind {
        val x = 8.dp.toPx(); val y = line.toPx() / 2; val r = 6.dp.toPx(); val w = 2.6.dp.toPx()
        if (!first) thread(Offset(x, 0f), Offset(x, y - r), if (before) ink else soft, w, effect = if (before) null else future())
        if (!last) thread(Offset(x, y + r), Offset(x, size.height), if (done) ink else soft, w, effect = if (done) null else future())
        knot(Offset(x, y), ink, bg, r, open = true, ring = 2.2.dp.toPx())
        if (tie > 0f) drawCircle(ink, r * tie, Offset(x, y))
    }.padding(start = 28.dp, bottom = if (last) 0.dp else 16.dp), Arrangement.spacedBy(12.dp)) {
        Say(words, Type.body, color = Ui.c.text2)
        content()
    }
}

/** A phone so low that a picture has to give way to what is said and done below it. */
@Composable
internal fun lowScreen(): Boolean = emptyHigh(5_000.dp) < 440.dp
