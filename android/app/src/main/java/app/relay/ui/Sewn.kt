package app.relay.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import kotlinx.coroutines.launch

// Two things that are sewn on many pages: the faces of those who belong to one thing, on one thread, and a thread as long as its share.

/** Somebody on the thread. [picture] as in [Avatar]. [tied]: a closed knot; otherwise an open ring on a dashed piece of thread. */
@Immutable
internal class OnThread(val id: String, val name: String, val picture: String?, val tied: Boolean = true)

private val HIGH = 52.dp
private val FACE = 36.dp
/** From one face to the next: as they hang where there is room, and as close as they may come. */
private val PLACE = 48.dp
private val NEAR = 42.dp
/** So far below the upper edge runs the thread, and so far below it hang the faces. */
private val LINE = 6.dp
private val HANGS = 14.dp

/** One face, where it is on the thread now. */
private class Hung(var who: OnThread, from: Float, comes: Boolean, var wide: Int) {
    var leaves = false
    var goal = from
    val x = Animatable(from)
    /** 0: still on its way, 1: its knot is made. */
    val here = Animatable(if (comes) 0f else 1f)
    val tied = Animatable(if (who.tied) 1f else 0f)
    val off = Animatable(0f)
    /** The middle of the face on its way to [goal]. Where the page has another width than before, or nothing may move, it is there at once. */
    fun now(goal: Float, page: Int, still: Boolean) = if (still || wide != page) goal else x.value
}

/** Asked how large it wants to be, the thread answers by itself: what is on it is not known before its width is. */
private class LineSize(private val many: Int) : MeasurePolicy {
    private fun Density.long() = (PLACE * many.coerceAtLeast(1)).roundToPx()
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val w = if (constraints.hasBoundedWidth) constraints.maxWidth else maxOf(long(), constraints.minWidth); val h = HIGH.roundToPx()
        val all = measurables.map { it.measure(Constraints.fixed(w, h)) }
        return layout(w, h) { all.forEach { it.place(0, 0) } }
    }
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) = NEAR.roundToPx()
    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) = long()
    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) = HIGH.roundToPx()
    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) = HIGH.roundToPx()
}

/**
 * Several people who belong to one thing: their faces hang from one thread, 52 dp high at every letter size. As many as there is room for; the last
 * place then says how many more, and is tied when all of those are. Somebody new comes along the thread from the right and is tied, who goes slips
 * off. [said]: the one sentence for a screen reader. [onAll]: the whole line is one touch.
 */
@Composable
internal fun FaceThread(who: List<OnThread>, dye: Color, modifier: Modifier = Modifier, said: String, onAll: (() -> Unit)? = null) {
    val hung = remember { LinkedHashMap<String, Hung>() }
    val touch = if (onAll != null) Modifier.clickable(role = Role.Button, onClick = onAll) else Modifier
    val line = remember(who.size) { LineSize(who.size) }
    Layout({ BoxWithConstraints(Modifier.clipToBounds()) { Faces(who, dye, hung, constraints.maxWidth) } }, modifier.fillMaxWidth().then(touch).clearAndSetSemantics { contentDescription = said }, line)
}

@Composable
private fun Faces(all: List<OnThread>, dye: Color, hung: LinkedHashMap<String, Hung>, page: Int) {
    val c = Ui.c; val still = Ui.still; val d = LocalDensity.current
    val who = remember(all) { all.distinctBy { it.id } }
    val begun = remember { booleanArrayOf(false) }; SideEffect { begun[0] = true }
    var gone by remember { mutableIntStateOf(0) } // somebody has slipped off: look again who hangs there
    val usual = with(d) { PLACE.toPx() }; val face = with(d) { FACE.toPx() }
    val places = (page / with(d) { NEAR.toPx() }).toInt().coerceAtLeast(1)
    val fits = who.size <= places
    val shown = if (fits) who else who.take(places - 1); val more = who.size - shown.size
    // Those who are only counted hang on one piece: it is whole when all of them are tied, as the piece of a face is.
    val rest = animateFloatAsState(if (remember(who, shown.size) { who.subList(shown.size, who.size).all { it.tied } }) 1f else 0f, if (still) snap() else tween(Film.WEAVE, easing = Film.glide), label = "rest")
    val step = if (fits) minOf(usual, page.toFloat() / who.size.coerceAtLeast(1)) else page.toFloat() / places
    val there = gone.let { shown.mapTo(HashSet<String>()) { it.id } }
    shown.forEachIndexed { i, o ->
        val x = step * (i + 0.5f); val comes = begun[0] && !still
        val h = hung.getOrPut(o.id) { Hung(o, if (comes) page + face / 2 else x, comes, page) }
        h.who = o; h.leaves = false; h.goal = x
    }
    if (still) hung.keys.retainAll(there) else hung.values.forEach { if (it.who.id !in there) it.leaves = true }
    val on = hung.values.toList()
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.matchParentSize()) {
            val y = LINE.toPx(); val r = 4.5.dp.toPx(); val w = 2.4.dp.toPx(); val half = step / 2; val soft = c.lineStrong
            // The thread is whole, but for the pieces of those who are not tied yet: there it is dashed, and grows whole when they are.
            var from = 0f; val most = on.filter { !it.leaves }.maxOfOrNull { it.goal }
            fun whole(a: Float, b: Float) { if (b - a > 0.5f) cord(Path().apply { moveTo(a, y); lineTo(b, y) }, dye, w, false) }
            fun loose(a: Float, b: Float) { if (b - a > w) thread(Offset(a + w / 2, y), Offset(b - w / 2, y), soft, 2.dp.toPx(), effect = future()) }
            fun piece(x: Float, last: Boolean, tied: Float) {
                val a = maxOf(from, x - half); val b = if (last) size.width else minOf(size.width, x + half) // behind the last one there is nothing to hold it
                val grown = half * tied; val clear = (r + 3.dp.toPx()) * (1f - tied)
                whole(from, a); from = maxOf(from, b)
                loose(a, minOf(x - clear, x - grown)); loose(maxOf(x + clear, x + grown), b)
                if (grown > clear) { whole(x - grown, x - clear); whole(x + clear, x + grown) }
            }
            /** The knot of one of them and what hangs from it: [k] how much of it is there, [off] how far it has slipped off. */
            fun knot(x: Float, tied: Float, k: Float, off: Float) {
                val ink = lerp(soft, dye, tied); val down = off * 14.dp.toPx()
                drawLine(ink, Offset(x, y + down + if (tied < 1f) r * k else 0f), Offset(x, HANGS.toPx() + 1.dp.toPx() + down), 1.8.dp.toPx(), StrokeCap.Round, alpha = 1f - off)
                if (k > 0f) { if (tied > 0f) drawCircle(dye, r * k * tied, Offset(x, y)); if (tied < 1f) drawCircle(ink, r * k - 1.dp.toPx() * k, Offset(x, y), style = Stroke(2.dp.toPx() * k)) }
            }
            for (h in on.filter { !it.leaves && it.tied.value < 1f && it.here.value > 0f }.sortedBy { it.goal }) piece(h.now(h.goal, page, still), more == 0 && h.goal == most, h.tied.value)
            val end = step * (places - 0.5f); val tiedRest = rest.value.coerceIn(0f, 1f)
            if (more > 0 && tiedRest < 1f) piece(end, true, tiedRest)
            whole(from, size.width)
            for (h in on) knot(h.now(h.goal, page, still), h.tied.value.coerceIn(0f, 1f), h.here.value * (1f - h.off.value), h.off.value)
            if (more > 0) knot(end, tiedRest, 1f, 0f)
        }
        for (h in on) key(h.who.id) {
            LaunchedEffect(h.goal, page, still) {
                if (still || h.wide != page) { h.wide = page; h.x.snapTo(h.goal); h.here.snapTo(1f); return@LaunchedEffect }
                launch { h.here.animateTo(1f, tween(140, if (h.here.value == 0f) 160 else 0)) }
                if (h.x.value != h.goal) h.x.animateTo(h.goal, tween(Film.WEAVE, easing = Film.enter))
            }
            LaunchedEffect(h.who.tied, still) { val to = if (h.who.tied) 1f else 0f; if (still) h.tied.snapTo(to) else if (h.tied.value != to) h.tied.animateTo(to, tween(Film.WEAVE, easing = Film.glide)) }
            LaunchedEffect(h.leaves) { if (h.leaves) { h.off.animateTo(1f, tween(Film.UNPICK, easing = Film.leave)); hung.remove(h.who.id); gone++ } else if (h.off.value > 0f) h.off.animateTo(0f, Motion.medium()) }
            val goal = h.goal; val dyed = dyeOf(h.who.id).solid.copy(alpha = 0.35f)
            Box(Modifier.graphicsLayer { translationX = h.now(goal, page, still) - face / 2; translationY = HANGS.toPx() + h.off.value * 14.dp.toPx(); alpha = 1f - h.off.value }) { Avatar(h.who.id, h.who.name, h.who.picture, FACE, Modifier.border(1.dp, dyed, Shape.full)) } // the edge: on a ground of the same colour it is still a face
        }
        // How many more: a patch as high as a face, on the last place.
        if (more > 0) Box(Modifier.graphicsLayer { translationX = step * (places - 1) + 1.dp.toPx(); translationY = HANGS.toPx() }.size(with(d) { step.toDp() } - 2.dp, FACE).clip(Shape.full).background(c.surface3).padding(horizontal = 4.dp), Alignment.Center) { Whole("+$more", Type.captionBold.copy(lineHeight = 1.2.em), color = c.text, least = 0.4f) }
    }
}

/**
 * How much of something: a whole thread up to its [share], with a knot at its end when [tied], and dashed from there. For amounts that rest; what is
 * under way has a needle ([Sewing]). Hidden from a screen reader: the words beside it say the number.
 */
@Composable
internal fun Measured(share: Float, modifier: Modifier = Modifier, ink: Color = Ui.dye.solid, soft: Color = Ui.c.lineStrong, tied: Boolean = true) {
    val at = animateFloatAsState(if (share.isNaN()) 0f else share.coerceIn(0f, 1f), if (Ui.still) snap() else tween(Film.WEAVE, easing = Film.glide), label = "measured")
    Canvas(modifier.fillMaxWidth().height(14.dp).clearAndSetSemantics { }) {
        val s = at.value; val m = size.height / 2; val r = 5.dp.toPx(); val edge = 2.dp.toPx(); val first = if (tied) r else edge
        val x = first + (size.width - 2 * first) * s; val gap = if (s <= 0f) edge else x + (if (tied) r else edge) + 4.dp.toPx()
        if (s < 1f && gap < size.width - edge) thread(Offset(gap, m), Offset(size.width - edge, m), soft, 2.dp.toPx(), effect = future())
        if (s > 0f) { cord(Path().apply { moveTo(edge, m); lineTo(x, m) }, ink, 4.dp.toPx()); if (tied) drawCircle(ink, r, Offset(x, m)) }
    }
}
