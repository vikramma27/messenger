package app.relay.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.relay.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

// ---- a message held in the hand
//
// The room goes dark and the message comes off the page. The finger that lifted it may stay down and slide over what hangs round it: it
// takes what it lets go over. Let go without sliding, everything stays and is used with touches, as any other list.

/** One thing that can be done with a message. */
internal class Deed(val title: String, val note: String? = null, val icon: Int, val go: () -> Unit)

@Stable
internal class Held(val stage: Theatre, val cloth: Fabric, val mine: Boolean) {
    val p = Animatable(0f)
    /** It goes back into the page: touches belong to the page again. */
    var leaving by mutableStateOf(false); private set
    /** What the finger is over. */
    var over by mutableStateOf<String?>(null)
    /** Where the finger is, as a share of the page from its middle, -0.5 to 0.5. */
    var lean by mutableStateOf(Offset.Zero)
    val spots = HashMap<String, Pair<LayoutCoordinates, () -> Unit>>()
    private var began = stage.touched
    private var slid = false
    var lies = IntOffset.Zero
    var big = 1f
    /** Where the thread with the beads is tied to the message, left and right, in its own room. */
    var ties = 0f to 0f
    /** The room of the thread with the beads. */
    var garland = Size.Zero

    fun close() { leaving = true; over = null; stage.room = false }
    fun share(from: Float, long: Float) = if (leaving) gentle(p.value) else springy((p.value - from) / long)

    /** The finger that lifted the message went to [at] on the page, or was lifted there. */
    fun finger(at: Offset, up: Boolean, slop: Float, pick: () -> Unit) {
        if (leaving) return
        if (began == Offset.Unspecified) began = at
        if (!slid && (at - began).getDistance() > slop) slid = true
        val page = stage.page ?: return
        if (up) {
            val go = over?.let { spots[it]?.second }
            over = null; lean = Offset.Zero
            if (go != null) go() else if (slid) close()
            return
        }
        lean = Offset(at.x / page.size.width - 0.5f, at.y / page.size.height - 0.5f)
        val was = over
        over = if (!slid) null else spots.entries.filter { it.value.first.isAttached }.firstOrNull { (_, s) -> page.localBoundingBoxOf(s.first).let { it.width > 0 && it.contains(at) } }?.key
        if (over != null && over != was) pick()
    }
}

/** 0 to 1 with weight: it goes past its end and comes back. */
internal fun springy(x: Float): Float = if (x <= 0f) 0f else if (x >= 1f) 1f else 1f - exp(-5.6f * x) * cos(8.6f * x) * (1f - x * x * x)

private const val PADDED = 24 // the room for the shadow round the cloth, in dp

private fun Modifier.spot(h: Held, id: String, go: () -> Unit) = onPlaced { h.spots[id] = it to go }

/** [quick]: the reactions, [mine] the one that is given already. [onGone]: it is back on the page. */
@Composable
internal fun HeldPage(h: Held, quick: List<String>, mine: String?, onReact: (String) -> Unit, onMore: () -> Unit, beads: List<Way>, deeds: List<Deed>, onGone: () -> Unit) {
    val c = Ui.c; val dye = Ui.dye
    val tap = haptics()
    val gone by rememberUpdatedState(onGone)
    val slop = with(LocalDensity.current) { 18.dp.toPx() }
    DisposableEffect(h) {
        h.cloth.away = true; h.stage.room = true
        h.stage.onFinger = { at, up -> h.finger(at, up, slop) { tap.play(Tap.PICK) } }
        onDispose { h.stage.onFinger = null; h.stage.room = false; h.cloth.away = false }
    }
    LaunchedEffect(h) { androidx.compose.runtime.snapshotFlow { h.cloth.gone }.collect { if (it) gone() } } // it went while it was held: its time ran out, or it was deleted elsewhere
    LaunchedEffect(h.leaving) { if (h.leaving) { h.p.animateTo(0f, tween(210, easing = LinearEasing)); h.cloth.away = false; gone() } else h.p.animateTo(1f, tween(620, easing = LinearEasing)) }
    BackHandler(!h.leaving) { h.close() }
    val insets = WindowInsets.safeDrawing
    val keys = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current; val here = LocalDensity.current
    LaunchedEffect(h) { if ((h.stage.page?.size?.height ?: 0) - insets.getBottom(here) < with(here) { 600.dp.toPx() }) keys?.hide() } // over the keyboard there is no room for all of it
    val start = remember(h) { h.stage.at(h.cloth.place) } ?: return
    Layout({
        // the message itself
        Box(Modifier.clearAndSetSemantics { }.drawWithContent {
            // It may hang half behind the bar: it comes out from there as the room goes dark, and goes back behind it.
            val top = (h.stage.at(h.stage.list)?.top ?: 0f) * (1f - (h.p.value * 4f).coerceIn(0f, 1f)) - h.lies.y
            clipRect(-20_000f, top, 20_000f, 20_000f) { this@drawWithContent.drawContent() }
        }.graphicsLayer {
            val k = h.share(0f, 0.8f); val at = h.stage.corner(h.cloth.place) ?: start.topLeft
            translationX = (at.x - h.lies.x) * (1 - k); translationY = (at.y - h.lies.y) * (1 - k)
            val s = mid(1f / h.big, 1f, k); scaleX = s; scaleY = s
            transformOrigin = TransformOrigin(0f, 0f)
        }.graphicsLayer {
            val k = h.share(0f, 0.8f)
            rotationZ = (if (h.mine) 2.6f else -2.6f) * k + h.lean.x * 4f; rotationX = 9f * k - h.lean.y * 14f; rotationY = h.lean.x * 16f; cameraDistance = 10f
        }.drawBehind {
            val k = h.share(0f, 0.8f)
            val under = h.stage.once(listOf("held", size, h.big, h.mine)) { shadowOf(piece(size, 20.dp.toPx() * h.big, 6.dp.toPx() * h.big, h.mine), size, 16.dp.toPx()) }
            put(under, Offset(5.dp.toPx() * k, 19.dp.toPx() * k), 0.55f * k.coerceIn(0f, 1f))
            val l = h.cloth.layer; val full = h.cloth.size // asked for now: when the room opens, the picture may not have been made yet
            if (!l.isReleased && full.width > 0f && full.height > 0f) scale(size.width / full.width, size.height / full.height, Offset.Zero) { drawLayer(l) }
        })
        Box { if (quick.isNotEmpty()) Garland(h, quick, mine, onReact, onMore) }
        Column(Modifier.drawBehind {
            // it hangs on two threads from the message, and unrolls
            val k = h.share(0.12f, 0.6f); val y = -22.dp.toPx() * (1 - (1 - k).coerceIn(0f, 1f)); val a = k.coerceIn(0f, 1f)
            for (x in floatArrayOf(26.dp.toPx(), size.width - 26.dp.toPx())) { drawLine(dye.solid, Offset(x, y), Offset(x, 6.dp.toPx()), 2.6.dp.toPx(), StrokeCap.Round, alpha = a); if (k > 0.3f) drawCircle(dye.solid, 4.5.dp.toPx(), Offset(x, 8.dp.toPx()), a) }
            // the cloth with its hem and its shadow is one picture, made once; as long as it unrolls, its lower end hangs higher
            val whole = size
            val cloth = h.stage.once(listOf("menu", size, c.surface, dye.solid)) { flat(androidx.compose.ui.geometry.Rect(Offset.Zero, size).inflate(PADDED.dp.toPx())) {
                val o = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(androidx.compose.ui.geometry.Rect(Offset.Zero, whole), CornerRadius(20.dp.toPx()))) }
                shade(o, 10.dp.toPx()); drawPath(o, c.surface); drawPath(o, dye.solid, 1f, Stroke(1.6.dp.toPx(), pathEffect = seam()))
            } }
            if (k > 0f) rolled(cloth, size.height * k.coerceAtMost(1f), (PADDED + 22).dp.toPx())
        }.clip(Shape.l).verticalScroll(rememberScrollState()).padding(vertical = 10.dp)) {
            val inRow = if (LocalDensity.current.fontScale > 1.25f) 2 else 4 // in large letters a name does not fit into a quarter
            beads.chunked(inRow).forEach { row -> Row(Modifier.fold(h, 0).fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp)) {
                row.forEach { b ->
                    val on = h.over == b.name; val color = if (b.danger) c.danger else c.text
                    Column(Modifier.weight(1f).spot(h, b.name, b.go).clip(Shape.m).background(if (on) dye.solid.copy(alpha = 0.22f) else androidx.compose.ui.graphics.Color.Transparent).clickable(!h.leaving, role = Role.Button, onClick = b.go).padding(vertical = 8.dp), Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) {
                        Glyph(b.icon, size = 24.dp, tint = color); Say(b.name, Type.caption, color = color, align = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
                repeat(if (beads.size > inRow) inRow - row.size else 0) { androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) }
            } }
            deeds.forEachIndexed { i, d ->
                Box(Modifier.fold(h, i + 1).spot(h, d.title, d.go).background(if (h.over == d.title) dye.solid.copy(alpha = 0.22f) else androidx.compose.ui.graphics.Color.Transparent)) { Item(d.title, d.note, d.icon, enabled = !h.leaving, onClick = d.go) }
            }
        }
    }, Modifier.fillMaxSize().semantics { paneTitle = "What to do with this message"; isTraversalGroup = true }.drawBehind { drawRect(c.scrim, alpha = 0.72f * h.p.value.let { gentle(it * 3f) }) }.then(if (h.leaving) Modifier else Modifier.pointerInput(h) { detectTapGestures { h.close() } })) { m, k ->
        val w = k.maxWidth; val high = k.maxHeight; val side = 12.dp.roundToPx()
        val top = insets.getTop(this); val bottom = insets.getBottom(this) + 10.dp.roundToPx(); val gap = 20.dp.roundToPx()
        val arc = if (quick.isEmpty()) gap else minOf(118.dp.roundToPx(), (high * 0.24f).roundToInt())
        val s = minOf(1.06f, high * 0.28f / start.height, (w - 2f * side) / start.width).coerceAtLeast(0.1f)
        val mw = (start.width * s).roundToInt().coerceAtLeast(1); val mh = (start.height * s).roundToInt().coerceAtLeast(1)
        val rest = (high - top - bottom - arc - mh - gap).coerceAtLeast(minOf(120.dp.roundToPx(), high / 3))
        val cloth = m[2].measure(minOf(w - 2 * side, 330.dp.roundToPx()).let { Constraints(it, it, 0, minOf(rest, 470.dp.roundToPx())) })
        val aw = minOf(w - 2 * side, 430.dp.roundToPx())
        val garland = m[1].measure(Constraints.fixed(aw, arc))
        val body = m[0].measure(Constraints.fixed(mw, mh))
        val y = start.top.roundToInt().coerceAtMost(high - bottom - cloth.height - gap - mh).coerceAtLeast(top + arc)
        val x = (if (h.mine) start.right.roundToInt() - mw else start.left.roundToInt()).coerceIn(side, maxOf(side, w - side - mw))
        h.lies = IntOffset(x, y); h.big = s; h.garland = Size(aw.toFloat(), arc.toFloat())
        layout(w, high) {
            val edge = if (h.mine) (x + mw + side / 2).coerceAtMost(w - side) else (x - side / 2).coerceAtLeast(side)
            cloth.place(if (h.mine) (edge - cloth.width).coerceAtLeast(side) else edge.coerceAtMost(w - side - cloth.width), y + mh + gap)
            val gx = if (h.mine) (edge - aw).coerceAtLeast(side) else edge.coerceAtMost(w - side - aw)
            h.ties = (x - gx).toFloat() to (x + mw - gx).toFloat(); garland.place(gx, y - arc)
            body.place(x, y)
        }
    }
}

/** A row of the cloth, folded up under the one before until its turn comes. */
private fun Modifier.fold(h: Held, i: Int) = graphicsLayer {
    val k = h.share(0.14f + 0.045f * i.coerceAtMost(8), 0.42f)
    rotationX = -86f * (1f - k); transformOrigin = TransformOrigin(0.5f, 0f); cameraDistance = 9f; alpha = (k * 2.2f).coerceIn(0f, 1f)
}

/** The reactions, as beads on a thread that springs out of the corner of the message and bows over it. */
@Composable
private fun Garland(h: Held, quick: List<String>, mine: String?, onReact: (String) -> Unit, onMore: () -> Unit) {
    val c = Ui.c; val dye = Ui.dye; val n = quick.size + 1
    val up = List(n) { i -> animateFloatAsState(if (h.over == "bead$i") 1f else 0f, Motion.tie(), label = "bead") }
    fun rest(i: Int, w: Float, high: Float, d: Float): Offset { val u = (i + 0.5f) / n; return Offset(u * w, high - 26f * d - minOf(44f * d, high - 56f * d) * sin(PI.toFloat() * u)) }
    fun now(i: Int, w: Float, high: Float, d: Float): Offset {
        val r = rest(i, w, high, d); val from = Offset(if (h.mine) w - 26f * d else 26f * d, high + 16f * d)
        val turn = if (h.mine) n - 1 - i else i // the farthest one leaves first
        val k = h.share(0.02f + 0.03f * (n - 1 - turn), 0.62f)
        return Offset(mid(from.x, r.x, k), mid(from.y, r.y, k) - 16f * d * up[i].value)
    }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().drawBehind {
        val p = Path(); val d = density; val w = size.width; val a = gentle(h.p.value * 5f)
        val l = Offset(h.ties.first + 18f * d, size.height + 12f * d); val r = Offset(h.ties.second - 18f * d, size.height + 12f * d)
        p.moveTo(l.x, l.y); var was = l
        for (i in 0 until n) { val at = now(i, w, size.height, d); p.quadraticTo(was.x, was.y, (was.x + at.x) / 2, (was.y + at.y) / 2); was = at }
        p.quadraticTo(was.x, was.y, r.x, r.y)
        drawPath(p, androidx.compose.ui.graphics.Color.Black, 0.3f * a, Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(p, dye.solid, a, Stroke(3.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }) {
        val bead = minOf(48.dp, maxWidth / n)
        for (i in 0 until n) {
            val e = quick.getOrNull(i)
            val go = if (e == null) onMore else { { onReact(e) } }
            Box(Modifier.layout { m, k ->
                val p = m.measure(k.copy(minWidth = 0, minHeight = 0)); val at = rest(i, k.maxWidth.toFloat(), k.maxHeight.toFloat(), density)
                layout(p.width, p.height) { p.place((at.x - p.width / 2).roundToInt(), (at.y - p.height / 2).roundToInt()) }
            }.graphicsLayer {
                val g = h.garland; val r = rest(i, g.width, g.height, density); val at = now(i, g.width, g.height, density)
                translationX = at.x - r.x; translationY = at.y - r.y
                val s = mid(0.2f, 1f, h.share(0.02f + 0.03f * i, 0.6f)) * (1f + 0.45f * up[i].value); scaleX = s; scaleY = s
                alpha = gentle(h.p.value * 4f)
            }.spot(h, "bead$i", go).size(bead).drawBehind {
                drawCircle(androidx.compose.ui.graphics.Color.Black, size.minDimension / 2, center + Offset(0f, 3.dp.toPx()), 0.25f)
                drawCircle(c.surface, size.minDimension / 2 - 1.dp.toPx()); drawCircle(if (e != null && e == mine) c.ink else dye.solid, size.minDimension / 2 - 1.5.dp.toPx(), style = Stroke((if (e != null && e == mine) 3f else 1.6f).dp.toPx()))
            }.clip(Shape.full).clickable(!h.leaving, if (e == null) null else "React with $e", Role.Button, onClick = go), Alignment.Center) {
                if (e != null) Text(e, fontSize = with(LocalDensity.current) { (bead * 0.56f).toSp() }) else Glyph(R.drawable.ic_add, tint = c.text, label = "More reactions")
            }
        }
    }
}
