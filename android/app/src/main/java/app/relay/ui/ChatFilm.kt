package app.relay.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

// ---- the film of a chat
//
// A chat page has a stage over it: what flies, is woven or comes apart is drawn there, in the room of the list; only what fills the
// whole page, such as a reaction, goes over the bars. Touches go through it. Every bubble is a piece of cloth that the stage can take and move. One clock runs for all
// of it, and only while something plays. Where the person wants no movement there is no stage at all, and everything is in place at once.

/** One movement on the stage, [long] ms from its beginning to its end. */
internal abstract class Act(open val long: Float) {
    var from = -1L
    abstract fun DrawScope.draw(s: Theatre, t: Float)
    /** Where it may be seen. */
    open val room get() = Span.LIST
    /** Once a frame, before it is drawn: here something may be changed. */
    open fun step(s: Theatre, t: Float) = Unit
    open fun over(s: Theatre) = Unit
    open fun ended(t: Float) = t >= long
}

/** The room of an act: the list alone; the list and what is written under it; the whole page with its bars. */
internal enum class Span { LIST, BELOW, PAGE }

/** The bubble of a message as a piece of cloth: its picture ([layer]), where it hangs, and whether the stage has it just now. */
@Stable
internal class Fabric(private val context: GraphicsContext) : RememberObserver {
    var layer: GraphicsLayer = context.createGraphicsLayer(); private set
    var place: LayoutCoordinates? = null
    /** It is not drawn in its place: the stage holds it. */
    var away by mutableStateOf(false)
    /** The message has left the page for good, or the page itself is gone. */
    var gone by mutableStateOf(false); private set
    /** The whole row of the message in the list. Its height may be kept for a while ([keep], in pixels), so that the others close up only when the cloth is gone. */
    var row: LayoutCoordinates? = null
    var keep by mutableIntStateOf(0)
    internal var high = 0
    val size: Size get() = layer.size.let { Size(it.width.toFloat(), it.height.toFloat()) }

    /** Gives the picture as it was drawn last out of hand; a new one is begun. Whoever takes it gives it back with [Theatre.free]. */
    fun take(): GraphicsLayer = layer.also { layer = context.createGraphicsLayer(); lent += it }
    /**
     * Pictures the stage has now. Android throws a picture away in the moment in which nothing draws it, and would then make it again from
     * what the message looks like today. So they are drawn here as well, far beside the page, until the stage gives them back.
     */
    val lent = mutableStateListOf<GraphicsLayer>()
    override fun onRemembered() = Unit
    override fun onForgotten() { if (!gone) { gone = true; context.releaseGraphicsLayer(layer) } }
    override fun onAbandoned() = onForgotten()
    val alive get() = !gone && place?.isAttached == true
}

/** The colours and measures the stage draws with. */
internal class Paints(val c: Palette, val dye: Dye, val density: Density, val way: LayoutDirection, val measure: TextMeasurer)

@Stable
class Theatre internal constructor(private val context: GraphicsContext) {
    internal var page: LayoutCoordinates? = null
    /** The field in which is written, and the button beside it. */
    internal var field: LayoutCoordinates? = null
    internal var button: LayoutCoordinates? = null
    internal var paints: Paints? = null
    /** Among the notes to oneself: what is sent becomes a patch of paper, not a dark bubble. */
    internal var patch = false
    /** The bubbles on the page, by message. */
    internal val cloths = HashMap<String, Fabric>()
    /** Who wants to know where the finger is that has lifted a message: its place on the page, and whether it was taken away. */
    internal var onFinger: ((Offset, Boolean) -> Unit)? = null
    internal fun finger(f: Fabric, at: Offset, up: Boolean) { val c = f.place; val p = page; if (c != null && p != null && c.isAttached && p.isAttached) { val q = p.localPositionOf(c, at); onFinger.let { if (it == null) touched = q else it(q, up) } } }
    /** Where the finger was when it lifted the message. */
    internal var touched = Offset.Unspecified
    /** A message is held: nothing behind it is there for a screen reader. */
    var room by mutableStateOf(false); internal set
    private val acts = mutableStateListOf<Act>()
    internal var now by mutableLongStateOf(0L); private set
    /** Something plays: only then frames are asked for. */
    val busy get() = acts.isNotEmpty()
    internal fun playing() = acts.toList()

    internal fun play(a: Act) { while (acts.size >= MOST) acts.removeAt(0).over(this); acts += a }
    internal fun tick(t: Long) {
        now = t
        acts.toList().forEach { a ->
            if (a.from < 0) a.from = t
            val at = (t - a.from).toFloat()
            if (a.ended(at)) { acts.remove(a); a.over(this) } else a.step(this, at)
        }
    }
    /** The time is asked for even before the act has begun: what is drawn then must be drawn again when it runs. */
    internal fun age(a: Act): Float { val t = now; return if (a.from < 0) 0f else (t - a.from).toFloat() }
    internal fun draw(d: DrawScope) {
        val r = at(list)
        acts.forEach { a -> with(a) {
            if (r == null || room == Span.PAGE) d.draw(this@Theatre, age(this))
            else d.clipRect(0f, r.top, d.size.width, if (room == Span.LIST) r.bottom else d.size.height) { draw(this@Theatre, age(a)) }
        } }
    }
    /** The place of the list on the page: what belongs to a message is never seen above it. */
    internal var list: LayoutCoordinates? = null
    /** Everything that hangs in the list but [own]: a cloth that is on its way out goes behind it. */
    internal fun others(own: Fabric?, round: Float) = Path().apply { cloths.values.forEach { f -> if (f !== own && !f.away && f.alive) at(f.place)?.let { if (!it.isEmpty) addRoundRect(RoundRect(it, CornerRadius(round))) } } }
    internal fun close() { acts.toList().forEach { it.over(this) }; acts.clear() }
    internal fun free(l: GraphicsLayer) { cloths.values.forEach { it.lent -= l }; if (!l.isReleased) context.releaseGraphicsLayer(l) }

    /** Where a part of the page lies on the stage; null when it is not there any more. */
    internal fun at(c: LayoutCoordinates?): Rect? { val p = page; return if (p == null || c == null || !p.isAttached || !c.isAttached) null else p.localBoundingBoxOf(c, false) }
    internal fun corner(c: LayoutCoordinates?): Offset? { val p = page; return if (p == null || c == null || !p.isAttached || !c.isAttached) null else p.localPositionOf(c, Offset.Zero) }
    /** Whether somebody who looks at the page sees any of it. */
    internal fun seen(f: Fabric): Boolean { val r = at(f.place) ?: return false; val h = page?.size?.height ?: return false; return r.bottom > h * 0.08f && r.top < h * 0.92f }

    // ---- the line on which everything hangs

    private var gust by mutableStateOf<Gust?>(null)
    /** Something heavy came onto the line: all that hangs there swings, the nearest most. [quick]: it shakes instead. */
    internal fun kick(strength: Float, quick: Boolean = false) {
        val g = Gust(strength, quick)
        val was = gust
        if (was != null && was in acts && abs(strength) < was.strength * 0.5f && age(was) < 300f) return
        if (was != null) acts.remove(was)
        gust = g; play(g)
    }
    internal fun calm(g: Gust) { if (gust === g) gust = null }
    private var breeze by mutableStateOf<Wind?>(null)
    internal val dense get() = paints?.density?.density ?: 1f
    /** The page was scrolled by [px]: what hangs on the line leans with it. */
    internal fun scrolled(px: Float) { val w = breeze ?: if (abs(px) < 1f) return else Wind().also { breeze = it; play(it) }; w.blow(px) }
    internal fun calm(w: Wind) { if (breeze === w) breeze = null }
    /** How far the wind of scrolling turns a tag on the line, in degrees. */
    val wind: Float get() = breeze?.angle ?: 0f
    /** How far the [i]th message from the newest is turned just now, in degrees. */
    fun swing(i: Int): Float {
        val lean = breeze?.let { it.angle * 0.12f * 0.94f.pow(i.coerceAtMost(12)) } ?: 0f
        val g = gust ?: return lean
        val t = (age(g) - i * if (g.quick) 9f else 26f) / 1000f
        if (t <= 0f) return lean
        return lean + if (g.quick) g.strength * 0.93f.pow(i) * exp(-2.6f * t) * sin(2 * PI.toFloat() * 7.5f * t + i)
        else g.strength * 0.86f.pow(i) * exp(-3.6f * t) * sin(2 * PI.toFloat() * 1.75f * t)
    }

    // ---- sending

    /** The words leave the field: from the moment of the touch they are in the air, whenever the message is there to take over. */
    fun thrown(words: String) {
        val p = paints ?: return; val f = at(field) ?: return; val pg = page ?: return
        with(p.density) {
            val w0 = pg.size.width.toFloat()
            val room = (minOf((w0 - 46.dp.toPx()) * 0.86f, 480.dp.toPx()) - 27.dp.toPx()).toInt().coerceAtLeast(40)
            val m = p.measure.measure(words.take(700), Type.bubble.copy(color = if (patch) p.c.text else p.c.onBubbleOut).forText(words).written(), maxLines = 24, constraints = Constraints(maxWidth = room))
            val w = minOf(m.size.width + 27.dp.toPx() + if (m.lineCount == 1) 66.dp.toPx() else 0f, room + 27.dp.toPx()); val h = m.size.height + 18.dp.toPx()
            val cloth = context.createGraphicsLayer()
            cloth.record(p.density, p.way, IntSize(ceil(w).toInt(), ceil(h).toInt())) {
                drawPath(piece(Size(w, h), 20.dp.toPx(), 6.dp.toPx(), true), if (patch) p.c.surface else p.c.bubbleOut)
                drawText(m, topLeft = Offset(14.dp.toPx(), 9.dp.toPx()))
            }
            // The words in the air begin exactly where they stood in the field.
            val start = Offset(f.left + 4.dp.toPx() + w, (f.bottom - h - 5.dp.toPx()).coerceAtLeast(f.top - pg.size.height * 0.3f))
            play(Flight(start, Offset(if (patch) 52.dp.toPx() + w else w0 - 14.dp.toPx(), f.top - 14.dp.toPx() - h), cloth, Size(w, h)))
        }
    }

    /** They could not be sent and stand in the field again: nothing of them stays in the air. */
    fun caught() { acts.filter { it is Flight && it.cloth == null }.forEach { acts.remove(it); it.over(this) } }

    /** The message of mine is there: it takes the place of the words in the air. Without them (a photo, a voice) it comes from the button itself. */
    internal fun land(f: Fabric) {
        val open = acts.firstOrNull { it is Flight && it.cloth == null } as? Flight
        if (open != null) { open.cloth = f; f.away = true; return }
        val b = at(button) ?: run { f.away = false; return }
        play(Flight(Offset(b.right, b.top - 6f), Offset(b.right, b.top - 60f), null, Size.Zero).also { it.cloth = f }); f.away = true
    }

    /** When several messages come at once, each waits a moment for the one before. The answer: how long. */
    internal fun turn(): Int { val t = android.os.SystemClock.uptimeMillis(); val at = maxOf(t, last + 90); last = at; return (at - t).toInt().coerceAtMost(400) }
    private var last = 0L

    private companion object { const val MOST = 10 }
}

/** The stage of the chat around this part. Null: no movement is wanted, or there is no chat. */
val LocalTheatre = staticCompositionLocalOf<Theatre?> { null }

@Composable
internal fun rememberTheatre(): Theatre? {
    val context = LocalGraphicsContext.current
    val still = Ui.still
    val s = remember(still) { if (still) null else Theatre(context) }
    DisposableEffect(s) { onDispose { s?.close() } }
    return s
}

/** The stage itself: lies over the whole page, takes no touch and says nothing. */
@Composable
internal fun Stagecloth(s: Theatre) {
    val paints = Paints(Ui.c, Ui.dye, LocalDensity.current, LocalLayoutDirection.current, rememberTextMeasurer(4))
    SideEffect { s.paints = paints }
    // Asked anew each time: one that begins in the very frame in which the last one ended would not be seen as a change, and would stand still for good.
    LaunchedEffect(s) { while (true) { snapshotFlow { s.busy }.first { it }; while (s.busy) withFrameMillis { s.tick(it) } } }
    Canvas(Modifier.fillMaxSize().onPlaced { s.page = it }) { s.draw(this) }
}

/** The bubble of the message [guid] as cloth, known to the stage as long as it is on the page. */
@Composable
internal fun rememberFabric(guid: String, away: Boolean = false): Fabric {
    val context = LocalGraphicsContext.current
    val s = LocalTheatre.current
    val f = remember(guid, context) { Fabric(context).also { it.away = away } }
    if (s != null) DisposableEffect(f, s) { s.cloths[guid] = f; onDispose { if (s.cloths[guid] === f) s.cloths.remove(guid) } }
    return f
}

/**
 * Cut to [shape] in the drawing itself. The library's clip gives the part a layer of its own; a cloth would then only point at that layer
 * and change with it, and what is unravelled would already show the new words.
 */
internal fun Modifier.cut(shape: androidx.compose.ui.graphics.Shape) = drawWithCache {
    val o = when (val l = shape.createOutline(size, layoutDirection, this)) { is Outline.Rectangle -> null; is Outline.Rounded -> Path().apply { addRoundRect(l.roundRect) }; is Outline.Generic -> l.path }
    onDrawWithContent { if (o == null) clipRect { this@onDrawWithContent.drawContent() } else clipPath(o) { this@onDrawWithContent.drawContent() } }
}

/** The row of a message: as high as it was, as long as its cloth comes apart there; what stands in it now stands at its lower end. */
internal fun Modifier.row(f: Fabric) = onPlaced { f.row = it }.layout { m, c ->
    val p = m.measure(c); val high = maxOf(p.height, f.keep); f.high = high
    layout(p.width, high) { p.place(0, high - p.height) }
}

/** What is drawn here goes behind all other messages. */
internal fun DrawScope.behind(s: Theatre, own: Fabric?, what: DrawScope.() -> Unit) = clipPath(s.others(own, 20.dp.toPx()), androidx.compose.ui.graphics.ClipOp.Difference, what)

/** Draws this part as cloth: its picture is kept in [f], and [show] says how it is seen in its place. */
internal fun Modifier.fabric(f: Fabric, show: ContentDrawScope.(GraphicsLayer) -> Unit = { drawLayer(it) }) = onPlaced { f.place = it }.drawWithContent {
    val l = f.layer
    l.record { this@drawWithContent.drawContent() }
    if (!f.away) show(l) else beside(l)
    f.lent.forEach { beside(it) }
}

private fun DrawScope.beside(l: GraphicsLayer) = translate(-30_000f) { if (!l.isReleased) drawLayer(l) }

// ---- hands

/** 0 to 1, softly at both ends. */
internal fun gentle(x: Float): Float { val k = x.coerceIn(0f, 1f); return k * k * (3 - 2 * k) }
/** 0 to 1, quick at first. */
internal fun swift(x: Float): Float { val k = 1f - x.coerceIn(0f, 1f); return 1f - k * k * k }
internal fun mid(a: Float, b: Float, u: Float) = a + (b - a) * u
internal fun mid(a: Offset, b: Offset, u: Float) = Offset(mid(a.x, b.x, u), mid(a.y, b.y, u))
/** A number between 0 and 1 that is always the same for [n]. */
internal fun lot(n: Int): Float { val x = sin(n * 12.9898f + 4.1414f) * 43758.547f; return x - kotlin.math.floor(x) }

/** Stitches along an edge. */
internal fun DrawScope.seam() = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))

/** The outline of a bubble: round, with the small corner where it is tied. */
internal fun piece(s: Size, r: Float, tie: Float, mine: Boolean, at: Offset = Offset.Zero) = Path().apply {
    val big = CornerRadius(minOf(r, s.minDimension / 2)); val small = CornerRadius(minOf(tie, s.minDimension / 2))
    addRoundRect(RoundRect(Rect(at, s), if (mine) big else small, if (mine) small else big, big, big))
}

/** The shadow of a thing that is [lift] above the page: a wide soft one, and a narrow dark one where it is near. Two fills, whatever its size. */
internal fun DrawScope.shade(p: Path, lift: Float, strength: Float = 1f) {
    if (lift < 0.5f) return
    // Before Android 9 the graphics chip leaves the softness out: many faint edges over each other instead.
    if (android.os.Build.VERSION.SDK_INT < 28) return translate(lift * 0.2f, lift * 0.8f) { for (k in 1..11) drawPath(p, Color.Black, 0.019f * strength * (1.25f - k / 16f), style = Stroke(lift * 0.17f * k, join = StrokeJoin.Round)); drawPath(p, Color.Black, 0.12f * strength) }
    drawIntoCanvas { c ->
        val v = c.nativeCanvas; val o = p.asAndroidPath()
        for (near in 0..1) {
            soft.color = android.graphics.Color.argb((255 * (if (near == 0) 0.30f else 0.13f) * strength).toInt().coerceIn(0, 170), 0, 0, 0)
            soft.maskFilter = (lift * (if (near == 0) 0.9f else 0.28f)).toInt().coerceIn(1, 160).let { r -> blurs.getOrPut(r) { android.graphics.BlurMaskFilter(r.toFloat(), android.graphics.BlurMaskFilter.Blur.NORMAL) } }
            val was = v.save(); v.translate(lift * (if (near == 0) 0.2f else 0.05f), lift * (if (near == 0) 0.8f else 0.22f)); v.drawPath(o, soft); v.restoreToCount(was)
        }
    }
}
private val soft = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
private val blurs = HashMap<Int, android.graphics.BlurMaskFilter>()

/** Yarn that was knitted keeps its curls: from [a] over [b] to [c], the curls [curl] high. */
internal fun DrawScope.curled(a: Offset, b: Offset, c: Offset, color: Color, w: Float, curl: Float, run: Float, path: Path = Path()) {
    path.rewind()
    val long = (b - a).getDistance() + (c - b).getDistance()
    val n = (long / (3.dp.toPx())).toInt().coerceIn(8, 260)
    for (i in 0..n) {
        val u = i / n.toFloat(); val v = 1 - u
        val x = v * v * a.x + 2 * v * u * b.x + u * u * c.x; val y = v * v * a.y + 2 * v * u * b.y + u * u * c.y
        val dx = 2 * v * (b.x - a.x) + 2 * u * (c.x - b.x); val dy = 2 * v * (b.y - a.y) + 2 * u * (c.y - b.y); val l = kotlin.math.hypot(dx, dy).coerceAtLeast(1f)
        val s = curl * sin(u * long / (4.2f * density) + run) * (0.35f + 0.65f * v)
        val k = curl * 0.7f * cos(u * long / (4.2f * density) + run)
        val px = x - dy / l * s + dx / l * k; val py = y + dx / l * s + dy / l * k
        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
    }
    drawPath(path, color, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** A weaver's shuttle, its nose toward [turn] (0: up). [size] is half its length. */
internal fun DrawScope.boat(at: Offset, turn: Float, size: Float, wood: Color, thread: Color, eye: Color) = rotate(turn, at) {
    val w = size * 0.40f
    val p = Path().apply { moveTo(at.x, at.y - size); cubicTo(at.x + w * 0.5f, at.y - size * 0.62f, at.x + w, at.y - size * 0.36f, at.x + w, at.y); cubicTo(at.x + w, at.y + size * 0.36f, at.x + w * 0.5f, at.y + size * 0.62f, at.x, at.y + size); cubicTo(at.x - w * 0.5f, at.y + size * 0.62f, at.x - w, at.y + size * 0.36f, at.x - w, at.y); cubicTo(at.x - w, at.y - size * 0.36f, at.x - w * 0.5f, at.y - size * 0.62f, at.x, at.y - size); close() }
    drawPath(p, wood)
    drawLine(eye, Offset(at.x, at.y - size * 0.36f), Offset(at.x, at.y + size * 0.36f), w * 1.05f, StrokeCap.Round)
    for (k in -3..3) drawLine(thread, Offset(at.x - w * 0.42f, at.y + k * size * 0.11f + size * 0.03f), Offset(at.x + w * 0.42f, at.y + k * size * 0.11f - size * 0.03f), size * 0.075f, StrokeCap.Round)
}

/** Draws the picture [l] of the size [s] as hanging cloth: in [n] strips from left to right, each bent into the place that [edge] gives for its upper and lower end. */
internal class Drape(private val n: Int = 22) {
    private val m = android.graphics.Matrix()
    private val src = FloatArray(8); private val dst = FloatArray(8)
    private val pts = FloatArray(4 * (n + 1))
    private val ends = FloatArray(4)
    val outline = Path()

    /** [edge]: for the place u (0 left, 1 right) writes upper x, y and lower x, y. [least]: how narrow a strip may become. Then the outline is known, for the shadow. */
    fun lay(least: Float, edge: (Float, FloatArray) -> Unit) {
        for (i in 0..n) { edge(i / n.toFloat(), ends); for (k in 0..3) pts[i * 4 + k] = ends[k] }
        // However hard it is thrown: no strip overtakes the next one and none is turned over. Such a strip would be drawn across the whole page.
        for (i in n - 1 downTo 0) for (k in 0..2 step 2) pts[i * 4 + k] = minOf(pts[i * 4 + k], pts[i * 4 + 4 + k] - least)
        for (i in 0..n) pts[i * 4 + 3] = maxOf(pts[i * 4 + 3], pts[i * 4 + 1] + 2 * least)
        outline.rewind()
        for (i in 0..n) if (i == 0) outline.moveTo(pts[0], pts[1]) else outline.lineTo(pts[i * 4], pts[i * 4 + 1])
        for (i in n downTo 0) outline.lineTo(pts[i * 4 + 2], pts[i * 4 + 3])
        outline.close()
    }

    /** [dim]: how much a fold takes of the light at u, 0 to 1. [form] is the outline of the flat piece. */
    fun DrawScope.paint(l: GraphicsLayer, s: Size, form: Path, dim: (Float) -> Float) {
        if (s.width < 1f || s.height < 1f) return
        for (i in 0 until n) {
            val a = s.width * i / n; val b = s.width * (i + 1) / n
            src[0] = a; src[1] = 0f; src[2] = b; src[3] = 0f; src[4] = b; src[5] = s.height; src[6] = a; src[7] = s.height
            for (k in 0..1) { dst[k] = pts[i * 4 + k]; dst[2 + k] = pts[i * 4 + 4 + k]; dst[4 + k] = pts[i * 4 + 6 + k]; dst[6 + k] = pts[i * 4 + 2 + k] }
            if (!m.setPolyToPoly(src, 0, dst, 0, 4)) continue
            val d = dim((i + 0.5f) / n).coerceIn(0f, 0.6f)
            drawIntoCanvas { c ->
                val v = c.nativeCanvas; val was = v.save()
                v.concat(m)
                clipRect(a - 0.6f, 0f, b + 0.6f, s.height) { drawLayer(l); if (d > 0.01f) clipPath(form) { drawRect(Color.Black, Offset(a - 1f, 0f), Size(b - a + 2f, s.height), d) } }
                v.restoreToCount(was)
            }
        }
    }
}

// ---- the acts

internal class Gust(val strength: Float, val quick: Boolean) : Act(if (quick) 1_300f else 1_500f) {
    override fun DrawScope.draw(s: Theatre, t: Float) = Unit
    override fun over(s: Theatre) = s.calm(this)
}

/** The words fly: thrown up on a thread by the shuttle, over their place, and down onto the line. [corner] is their upper right corner. */
internal class Flight(private val corner: Offset, private val guess: Offset, private val words: GraphicsLayer?, private val flat: Size) : Act(1_050f) {
    override val room get() = Span.BELOW
    var cloth: Fabric? = null
    private val drape = Drape()
    private var goal = Offset.Unspecified
    private var landed = false
    private var taken = -1f
    private var blown = false

    private fun target(s: Theatre, w: Float): Offset = cloth?.let { f -> s.corner(f.place)?.let { Offset(it.x + f.size.width, it.y) } } ?: guess.let { if (words == null) it.copy(x = it.x.coerceAtLeast(w)) else it }

    override fun ended(t: Float) = t >= long && (landed || t > PATIENCE) || cloth?.let { !it.alive && t > 60f } == true
    override fun step(s: Theatre, t: Float) {
        even(!landed)
        val to = target(s, flat.width)
        goal = if (goal == Offset.Unspecified || t < 40f) to else mid(goal, to, if (t > FLY * 0.8f) 0.6f else 0.3f)
        if (!blown && t > FLY + LAG - 16f) { blown = true; s.kick(4.2f) }
        if (taken < 0 && cloth != null) taken = t
        // A message that comes late finds its place in the list only now, and fades in there: so long its cloth stays in the air and settles.
        if (!landed && t >= FLY + LAG && taken >= 0 && t >= taken + SETTLE) { landed = true; cloth?.away = false }
    }
    override fun over(s: Theatre) { even(false); cloth?.away = false; words?.let(s::free) }
    /**
     * In the air a cloth is one even picture, and the folds bend that picture. If the folds bent the letters themselves, Android would draw each
     * of them anew under a steep fold, and small ones, such as those of the time, would become grey blocks or a dash.
     */
    private fun even(on: Boolean) { val to = if (on) CompositingStrategy.Offscreen else CompositingStrategy.Auto; listOfNotNull(words, cloth?.layer).forEach { if (!it.isReleased && it.compositingStrategy != to) it.compositingStrategy = to } }

    override fun DrawScope.draw(s: Theatre, t: Float) {
        val p = s.paints ?: return
        val f = cloth?.takeIf { it.alive && it.size.width >= 1f } // not drawn yet: the words stay in the air so long
        val l = f?.layer ?: words ?: return
        val full = if (f != null) f.size else flat
        if (full.width < 1f) return
        val to = if (goal == Offset.Unspecified) target(s, full.width) else goal
        val lift = (this.size.height * 0.30f).coerceIn(90.dp.toPx(), 300.dp.toPx())
        fun way(x: Float): Offset { val k = (x / FLY).coerceIn(0f, 1f); return Offset(mid(corner.x, to.x, swift(k)), mid(corner.y, to.y, gentle(k * 1.1f)) - lift * sin(PI.toFloat() * k.pow(0.85f))) }
        fun high(x: Float) = sin(PI.toFloat() * (x / FLY).coerceIn(0f, 1f))

        // The line across the page: it takes the weight, sags and comes to rest.
        val on = t - FLY * 0.6f
        if (on > 0) {
            val a = ((on / 90f).coerceAtMost(1f) * (1f - (on - 420f) / 330f)).coerceIn(0f, 1f)
            val sag = if (t < FLY + LAG) -9.dp.toPx() * high(t) else 12.dp.toPx() * exp(-(t - FLY - LAG) / 190f) * cos((t - FLY - LAG) / 62f)
            val y = to.y + 1.dp.toPx(); val x0 = 10.dp.toPx()
            val line = Path().apply { moveTo(x0, y); lineTo(to.x - full.width, y + sag); lineTo(to.x, y + sag); lineTo(this@draw.size.width + 4f, y - 3.dp.toPx()) }
            drawPath(line, p.dye.solid.copy(alpha = a), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            for (x in floatArrayOf(to.x - full.width, to.x)) drawCircle(p.dye.solid.copy(alpha = a), 5.dp.toPx(), Offset(x, y + sag))
        }

        // The shuttle goes ahead with the thread and leaves the page.
        val b = s.at(s.button)?.center ?: Offset(size.width, corner.y)
        val away = ((t - FLY * 0.62f) / 150f).coerceAtLeast(0f)
        if (away < 2.4f) {
            val lead = way(t + 75f) + Offset(16.dp.toPx() + 260.dp.toPx() * away * away, -12.dp.toPx() - 60.dp.toPx() * away)
            val k = swift(t / 110f)
            val at = mid(b, lead, k)
            val next = mid(b, way(t + 95f) + Offset(16.dp.toPx() + 260.dp.toPx() * (away + 0.1f) * (away + 0.1f), -12.dp.toPx()), swift((t + 20f) / 110f))
            val d = next - at
            val tied = way(t)
            val bow = Path().apply { moveTo(tied.x, tied.y); quadraticTo((tied.x + at.x) / 2, maxOf(tied.y, at.y) + 26.dp.toPx() * (1f - away).coerceAtLeast(0f), at.x, at.y) }
            drawPath(bow, p.dye.solid, style = Stroke(2.6.dp.toPx(), cap = StrokeCap.Round))
            boat(at, if (d.getDistance() < 0.5f) 0f else atan2(d.x, -d.y) * 57.3f, 25.dp.toPx(), p.c.ink, p.dye.solid, p.c.bg)
        }

        if (landed) return
        // The cloth hangs from its upper right corner; what is farther from the hand comes later, and billows.
        val z = (if (words == null) 0.35f + 0.65f * swift(t / (FLY * 0.7f)) else 1f) * (1f + 0.13f * high(t))
        val w = full.width * z; val h = full.height * z
        drape.lay(w / 22 * 0.35f) { u, o ->
            val back = 1f - u
            val c = way(t - LAG * back); val low = way(t - LAG * back - 34f)
            val wild = high(t - LAG * back) * (0.25f + 0.75f * back)
            val wave = 15.dp.toPx() * wild
            val a = 7.2f * back - t * 0.021f
            o[0] = c.x - back * w; o[1] = c.y + wave * sin(a)
            o[2] = low.x - back * w + wave * 0.5f * cos(a); o[3] = maxOf(low.y + h + wave * 1.25f * sin(a - 0.75f), o[1] + h * 0.55f) // it comes later, but it never overtakes the upper edge
        }
        val up = high(t)
        shade(drape.outline, 6.dp.toPx() + 30.dp.toPx() * up)
        with(drape) { paint(l, full, piece(full, 20.dp.toPx(), 6.dp.toPx(), true)) { u -> val back = 1f - u; 0.34f * high(t - LAG * back) * (0.5f + 0.5f * cos(7.2f * back - t * 0.021f)) } }
        // Folds on dark cloth are seen by their light.
        val gleam = Path(); for (i in 0..16) { val u = i / 16f; val back = 1 - u; val c = way(t - LAG * back); val y = c.y + 15.dp.toPx() * high(t - LAG * back) * (0.25f + 0.75f * back) * sin(7.2f * back - t * 0.021f); if (i == 0) gleam.moveTo(c.x - back * w, y) else gleam.lineTo(c.x - back * w, y) }
        drawPath(gleam, p.dye.solid.copy(alpha = 0.9f * up), style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round))
    }
    internal companion object { const val FLY = 340f; const val LAG = 80f
        /** So long the words wait in their place for the message, when the phone is busy; then they give up. */
        const val PATIENCE = 8_000f; const val SETTLE = 300f }
}

/** Their thread is thrown in from the side, sweeps out over the page and runs ahead of the weaving; at the end it is drawn tight. [how] is the share that is woven. */
internal class Lasso(private val f: Fabric, private val color: Color, private val tie: Float, private val how: () -> Float) : Act(1_600f) {
    private var end = -1f
    override fun step(s: Theatre, t: Float) { if (end < 0 && how() >= 1f) end = t }
    override fun ended(t: Float) = end >= 0 && t > end + 220f || t > long || t > 40f && !f.alive
    override fun DrawScope.draw(s: Theatre, t: Float) {
        val at = s.corner(f.place) ?: return
        val v = how(); val p = s.paints ?: return
        val w = 5.dp.toPx(); val x0 = 10.dp.toPx(); val y0 = at.y + tie
        val out = 1f - gentle(v)
        val rest = if (end >= 0) ((t - end) / 220f).coerceIn(0f, 1f) else 0f
        val tip = if (v <= 0f) Offset(mid(-30.dp.toPx(), at.x + 40.dp.toPx(), swift(t / 120f)), at.y - 60.dp.toPx() * (1f - swift(t / 120f))) else needleAt(f.size, v).let { Offset(at.x + it.x, at.y + it.y) }
        if (rest < 1f) {
            val from = Offset(x0, y0 - 150.dp.toPx() * out)
            val loop = Path().apply {
                moveTo(-10.dp.toPx() * out + x0 * (1 - out), from.y)
                if (end >= 0) lineTo(at.x, y0)
                else cubicTo(size.width * (0.30f + 0.62f * out), from.y - 80.dp.toPx() * out, size.width * (0.25f + 0.85f * out), tip.y - 30.dp.toPx() * out, tip.x, tip.y)
            }
            val a = 1f - rest
            if (a > 0.98f) cord(loop, color, w) else drawPath(loop, color.copy(alpha = a), style = Stroke(w * (0.5f + 0.5f * a), cap = StrokeCap.Round))
        }
        if (v > 0f && end < 0) { val q = needleAt(f.size, v); val right = (weft(f.size, v).toInt() and 1) == 0; boat(Offset(at.x + q.x, at.y + q.y), if (right) 90f else -90f, 19.dp.toPx(), p.c.ink, color, p.c.bg) }
    }
}

// ---- weaving

private const val WARP = 0.16f // first the threads that stand
internal val PICK = 11.dp // one row of the weaving
private fun DrawScope.rows(s: Size) = rowsOf(s, density)
private fun rowsOf(s: Size, density: Float) = ceil(s.height / (PICK.value * density)).coerceIn(3f, 22f)
private fun DrawScope.weft(s: Size, v: Float) = ((v - WARP) / (1f - WARP)).coerceIn(0f, 0.9999f) * rows(s)
/** Where the shuttle is on a piece of the size [s] when the share [v] is woven. */
private fun DrawScope.needleAt(s: Size, v: Float): Offset { val n = rows(s); val q = weft(s, v); val r = q.toInt(); val u = q - r; return Offset(s.width * if (r and 1 == 0) u else 1f - u, (r + 0.5f) * s.height / n) }

/** The picture [l], woven as far as [v]: the standing threads first, then row by row, to and fro. [bed] is the bare cloth behind. */
internal fun DrawScope.weaving(l: GraphicsLayer, v: Float, form: Path, thread: Color, bed: Color) {
    if (v >= 1f) return drawLayer(l)
    val n = rows(size); val b = size.height / n
    val stand = swift(v / WARP)
    clipPath(form) {
        drawRect(bed, size = Size(size.width, size.height * stand), alpha = 0.55f)
        val step = 8.dp.toPx(); var x = step / 2
        while (x < size.width) { drawLine(thread, Offset(x, 0f), Offset(x, size.height * stand), 1.6.dp.toPx(), alpha = 0.6f); x += step }
    }
    if (v <= WARP) return
    val q = weft(size, v); val r = q.toInt(); val u = q - r
    val right = r and 1 == 0
    if (r > 0) clipRect(0f, 0f, size.width, r * b) { drawLayer(l) }
    val x0 = if (right) 0f else size.width * (1 - u); val x1 = if (right) size.width * u else size.width
    clipRect(x0, r * b, x1, (r + 1) * b) { drawLayer(l) }
    clipPath(form) {
        // the last rows are still loose: their thread shows
        for (k in maxOf(0, r - 2) until r) drawLine(thread, Offset(0f, (k + 1) * b), Offset(size.width, (k + 1) * b), 1.8.dp.toPx(), alpha = 0.35f + 0.25f * (k - r + 3))
        drawLine(thread, Offset(x0, (r + 0.5f) * b), Offset(x1, (r + 0.5f) * b), 4.dp.toPx(), StrokeCap.Round)
    }
}
