package app.relay.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collectLatest

// The thread that the assistant spins: it leaves the spindle, runs down beside the answer and grows with its words. An answer out of a chat hangs on
// the thread of that chat and is tied to the message it came from.

/** So far from the left edge of a list runs the thread; so far to the right of it stand the words. */
internal val SPUN = 10.dp
internal val BESIDE = 32.dp
/** Between two pieces of a talk. */
internal val BETWEEN = 14.dp

/** How the thread beside an answer ends: it is still sewn, it is tied, nothing holds it, or it was cut. */
internal enum class SpunEnd { RUNS, TIED, LOOSE, CUT }

/** Straight down at [x], from [a] to [b]: a cord in which every one of [dyes] comes up in turn, as the spindle lets it go. */
internal fun DrawScope.spun(x: Float, a: Float, b: Float, dyes: List<Color>, w: Float = 3.6.dp.toPx(), pluck: Pluck? = null) {
    if (b - a < 1f || dyes.isEmpty()) return
    val p = Path().apply { moveTo(x, a); if (pluck == null || pluck.still) lineTo(x, b) else for (i in 1..48) { val u = i / 48f; lineTo(x + 5.dp.toPx() * pluck.at(u, 1f), a + (b - a) * u) } }
    drawPath(p, dyes[0], style = Stroke(w, cap = StrokeCap.Round))
    val piece = 7.dp.toPx()
    for (k in 1 until dyes.size) drawPath(p, dyes[k], style = Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(piece, piece * (dyes.size - 1)), -piece * k)))
    drawPath(p, if (dyes[0].luminance() > 0.35f) Color.Black.copy(alpha = 0.13f) else Color.White.copy(alpha = 0.24f), style = Stroke(0.8f * w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.16f * w, 0.46f * w))))
}

/** Where the thread runs beside an answer, in pixels from the top: from its first line to its last word, or on to the message it came from. */
@Stable
internal class SpunWay(begins: Boolean) {
    private var whole: LayoutCoordinates? = null
    var from by mutableFloatStateOf(0f)
    var words by mutableFloatStateOf(0f)
    var source by mutableFloatStateOf(-1f)
    /** How far it has grown; below 0 it is simply as long as it has to be. */
    val grown = Animatable(if (begins) 0f else -1f)
    fun set(c: LayoutCoordinates) { whole = c }
    fun y(c: LayoutCoordinates): Float = whole?.takeIf { it.isAttached && c.isAttached }?.localPositionOf(c, Offset.Zero)?.y ?: 0f
    fun end(tied: Boolean) = if (tied && source >= 0f) source else words
}

/**
 * What is inside hangs beside the spun thread. [own]: the dyes of this answer. [all]: those of the spindle, for the piece that comes down to it from there or
 * from the answer before; empty where there is no spindle. [last]: nothing follows, so the thread ends here. [ground]: what it lies on.
 */
@Composable
internal fun BesideSpun(end: SpunEnd, own: List<Color>, all: List<Color>, last: Boolean, ground: Color = Ui.c.bg, content: @Composable ColumnScope.(SpunWay) -> Unit) {
    val c = Ui.c; val still = Ui.still; val runs = end == SpunEnd.RUNS; val tied = end == SpunEnd.TIED
    val way = remember { SpunWay(runs && !still) }
    LaunchedEffect(still, tied) { snapshotFlow { way.end(tied) }.collectLatest { if (still || way.grown.value < 0f) way.grown.snapTo(-1f) else way.grown.animateTo(it, Motion.soft()) } }
    val done = animateFloatAsState(if (runs) 0f else 1f, if (still) snap() else Motion.medium(), label = "tied off")
    // When the answer is complete the thread is pulled tight once, and everything rests.
    val through = rememberPluck(); var was by remember { mutableStateOf(runs) }
    LaunchedEffect(runs) { val now = was && !runs && !still && end != SpunEnd.CUT; was = runs; if (now) through.go() }
    // Read only while drawing, so that the words are not laid out again with every picture.
    val beads = if (runs && !still) rememberInfiniteTransition(label = "spun").animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "beads") else null
    Column(Modifier.fillMaxWidth().onPlaced { way.set(it) }.drawBehind {
        val x = SPUN.toPx(); val k = done.value.coerceIn(0f, 1f); val e = if (way.grown.value < 0f) way.end(tied) else way.grown.value
        val top = if (all.isEmpty()) 0f else -BETWEEN.toPx(); val from = if (all.isEmpty()) 0f else way.from; val stop = e - 16.dp.toPx() * (1f - k)
        spun(x, top, minOf(from, stop), all); spun(x, from, stop, own, pluck = through)
        if (all.isNotEmpty() && own != all && stop > from) drawCircle(c.text, 3.4.dp.toPx(), Offset(x, from)) // here one thread out of the many runs on
        beads?.let { val step = 64.dp.toPx(); var y = top + it.value * step; while (y < stop) { val on = if (y < from) all else own; if (on.isNotEmpty()) knot(Offset(x, y), on[0], ground, 2.8.dp.toPx(), ring = 1.5.dp.toPx()); y += step } }
        if (!last && (tied || end == SpunEnd.LOOSE)) spun(x, e + 5.dp.toPx(), size.height, all)
        when (end) {
            SpunEnd.TIED -> if (way.source < 0f) drawCircle(own.firstOrNull() ?: c.text, 5.dp.toPx() * k, Offset(x, e)) // or it is tied at the message
            SpunEnd.LOOSE -> { drawCircle(ground, 5.dp.toPx() * k, Offset(x, e)); drawCircle(own.firstOrNull() ?: c.text, 4.dp.toPx() * k, Offset(x, e), style = Stroke(2.dp.toPx())) }
            SpunEnd.CUT -> rotate(90f, Offset(x, e)) { frayed(Offset(x, e), 1f, 3.6.dp.toPx(), own.firstOrNull() ?: c.text, k) }
            SpunEnd.RUNS -> Unit
        }
        // What is still sewn has the needle at its end; it is drawn off when the thread is tied.
        if (k < 1f) {
            val long = 26.dp.toPx(); val w = 3.4.dp.toPx(); val y = e + 4.dp.toPx() + 14.dp.toPx() * k; fun up(u: Float) = y - long * u
            drawPath(Path().apply { moveTo(x, y); quadraticTo(x + w, up(0.55f), x + w * 0.8f, up(0.8f)); quadraticTo(x, up(1.12f), x - w * 0.8f, up(0.8f)); quadraticTo(x - w, up(0.55f), x, y); close() }, c.text, 1f - k)
            drawOval(ground, Offset(x - 1.1.dp.toPx(), up(0.66f) - 5.dp.toPx()), Size(2.2.dp.toPx(), 5.dp.toPx()), 1f - k)
        }
    }, Arrangement.spacedBy(8.dp)) { content(way) }
}

/** The message an answer came from is tied to its thread: a knot in [dye], and a short piece over to the message. */
internal fun Modifier.tiedTo(dye: Color, on: Boolean): Modifier = if (!on) this else drawBehind {
    val m = size.height / 2; val x = (SPUN - BESIDE).toPx()
    drawLine(dye, Offset(x, m), Offset(0f, m), 2.4.dp.toPx(), StrokeCap.Round); drawCircle(dye, 5.dp.toPx(), Offset(x, m))
}

/** The thread comes into a list from [above] it. Where the list fades at its upper edge the thread is whole, and only what is scrolled goes away under it. */
internal fun Modifier.spunInto(list: ScrollableState, dyes: List<Color>, x: Dp, above: Dp, on: Boolean): Modifier = if (!on) this else drawWithContent {
    drawContent(); val h = 10.dp.toPx(); val w = 4.dp.toPx(); val at = x.toPx()
    spun(at, -above.toPx(), 0f, dyes)
    if (list.canScrollBackward) {
        val piece = Rect(at - w, 0f, at + w, h); val canvas = drawContext.canvas; canvas.saveLayer(piece, Paint())
        spun(at, -w, h + w, dyes); drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), 0f, h), piece.topLeft, piece.size, blendMode = BlendMode.DstIn)
        canvas.restore()
    }
}

/** Something the assistant can do in the app hangs there as a tag. What will happen stands on it, before it happens. [dye]: that of the thread which goes through its hole. */
@Composable
internal fun Proposal(what: String, then: String, dye: Color?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = Ui.c
    Column(
        modifier.clip(Shape.m).background(c.surface2).clickable(role = Role.Button, onClick = onClick).drawBehind {
            val o = Offset(17.dp.toPx(), size.height / 2)
            if (dye != null) drawLine(dye, Offset(0f, o.y), Offset(o.x - 5.dp.toPx(), o.y), 2.4.dp.toPx())
            drawCircle(c.bg, 5.dp.toPx(), o); drawCircle(c.lineStrong, 5.dp.toPx(), o, style = Stroke(1.6.dp.toPx())) // the hole of a tag
        }.heightIn(min = 48.dp).padding(start = 34.dp, end = 16.dp, top = 9.dp, bottom = 9.dp), Arrangement.spacedBy(1.dp, androidx.compose.ui.Alignment.CenterVertically),
    ) { Say(what, Type.label, color = c.text); Say(then, Type.bodySmall, color = c.text2) }
}
