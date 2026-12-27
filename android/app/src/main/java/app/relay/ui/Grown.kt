package app.relay.ui

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// ---- a picture leaves its bubble and falls back into it
//
// There is one picture, never two: while it is held to the light its place in the chat is empty. It comes off the page as a thing with a
// weight, tipped, over its own shadow, and lies down on the light box. On the way back it starts where the finger has left it.

/** Where the pictures of the open chat lie, and what they look like there. */
internal object Grown {
    class Spot(val layer: GraphicsLayer) { var place: LayoutCoordinates? = null }
    val spots = HashMap<Long, Spot>()
    /** The picture that is held to the light. */
    var away by mutableStateOf<Long?>(null)
    fun rect(id: Long): Rect? = spots[id]?.place?.takeIf { it.isAttached }?.let { Rect(it.positionInRoot(), it.size.toSize()) }?.takeIf { it.width > 1f && it.height > 1f }
}

/** The place of picture [id] in its bubble. */
@Composable
internal fun Modifier.growsFrom(id: Long): Modifier {
    if (Ui.still) return this
    val layer = rememberGraphicsLayer(); val spot = remember(id, layer) { Grown.Spot(layer) }
    DisposableEffect(id, spot) { Grown.spots[id] = spot; onDispose { if (Grown.spots[id] === spot) Grown.spots.remove(id) } }
    return onPlaced { spot.place = it }.drawWithContent {
        if (Grown.away != id) return@drawWithContent drawContent()
        layer.record { this@drawWithContent.drawContent() }; translate(-30_000f) { drawLayer(layer) }
    }
}

/** How far a page that is opened over another one is there: 0 not yet, 1 it is. It follows the finger of the gesture that goes back. */
@Composable
internal fun rememberArrival(): State<Float> {
    val pane = LocalPane.current
    if (pane == null || Ui.still) return remember { mutableStateOf(1f) }
    return pane.transition.animateFloat({ tween(if (targetState == EnterExitState.Visible) 360 else 300, easing = LinearEasing) }, "there") { if (it == EnterExitState.Visible) 1f else 0f }
}

/** The picture in front of the light box: [id] in its bubble, [shape] its width by its height, [there] as [rememberArrival] says. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Modifier.growsOut(id: Long?, shape: Float, f: Frame, there: State<Float>): Modifier {
    if (Ui.still) return this
    val stage = LocalStage.current; val pane = LocalPane.current
    val from = remember(id) { arrayOfNulls<Rect>(1) }; val here = remember { arrayOfNulls<LayoutCoordinates>(1) }; val soft = remember(id) { arrayOfNulls<Flat>(1) }
    if (id != null) DisposableEffect(id) { Grown.away = id; onDispose { if (Grown.away == id) Grown.away = null } }
    // Over both pages while it is on its way: it does not fade with either of them.
    val over = if (stage == null || pane == null) this else with(stage) { this@growsOut.renderInSharedTransitionScopeOverlay(zIndexInOverlay = 1f, renderInOverlay = { pane.transition.isRunning || pane.transition.currentState != pane.transition.targetState }) }
    fun spot(k: Float): Rect? { val r = id?.let(Grown::rect); if (r != null && (from[0] != null || k < 0.3f || k > 0.95f)) from[0] = r; return from[0] }
    fun fit(s: Size): Size { val a = if (shape > 0f) shape else from[0]?.let { it.width / it.height } ?: (s.width / s.height); return if (s.width / s.height > a) Size(s.height * a, s.height) else Size(s.width, s.width / a) }
    /** Between the bars a tall page is a little smaller, and its middle lies elsewhere: it takes that place on its way. */
    fun rest(s: Size, v: Float): Pair<Float, Float> { val (k, d) = between(s, fit(s).let { it.width / it.height }, f.above, f.under); val t = if (f.barred) v else 0f; return mid(1f, k, t) to d * t }
    return over.onPlaced { here[0] = it }.graphicsLayer {
        val v = there.value; val k = gentle(v); val up = sin(PI.toFloat() * v); val w = size.width.coerceAtLeast(1f); val h = size.height.coerceAtLeast(1f)
        cameraDistance = 7f
        // it tips the way the finger pulls it, as a card that is held at one corner
        rotationX = -(f.pull.y / h * 46f).coerceIn(-32f, 32f) * k + 30f * up; rotationY = (f.pull.x / w * 52f).coerceIn(-34f, 34f) * k; rotationZ = (f.pull.x / w * 15f).coerceIn(-12f, 12f) * k - 7f * up
        if (v >= 1f) return@graphicsLayer
        val r = spot(k); val me = here[0]
        if (r == null || me == null || !me.isAttached) { scaleX = 0.7f + 0.3f * k; scaleY = scaleX; alpha = k; return@graphicsLayer }
        val full = fit(size) * rest(size, v).first; val s0 = max(r.width / full.width, r.height / full.height); val s = mid(s0, 1f, k) * (1f + 0.12f * up)
        scaleX = s; scaleY = s
        val c = me.positionInRoot() + Offset(w / 2, h / 2)
        translationX = (r.center.x - c.x) * (1 - k); translationY = (r.center.y - c.y) * (1 - k) - 34.dp.toPx() * up
    }.drawWithContent {
        val v = there.value; val r = from[0]
        if (v >= 1f || r == null) return@drawWithContent drawContent()
        val k = gentle(v); val up = sin(PI.toFloat() * v); val (less, lower) = rest(size, v); val full = fit(size) * less; val s0 = max(r.width / full.width, r.height / full.height)
        val s = Size(mid(min(r.width / s0, full.width), full.width, k), mid(min(r.height / s0, full.height), full.height, k)); val at = Offset((size.width - s.width) / 2, (size.height - s.height) / 2 + lower)
        val o = Path().apply { addRoundRect(RoundRect(Rect(at, s), CornerRadius(12.dp.toPx() / s0 * (1 - k)))) }
        val under = soft[0] ?: shadowOf(Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(12.dp.toPx()))) }, size, 24.dp.toPx()).also { soft[0] = it }
        fill(under, Rect(at, s).inflate(-under.box.left * s.width / size.width).translate(8.dp.toPx() * up, 30.dp.toPx() * up), 0.6f * up)
        clipPath(o) {
            // The large picture may still be on its way from the store: until it is there, the one from the bubble is seen.
            id?.let { Grown.spots[it] }?.layer?.takeIf { !it.isReleased && it.size.width > 0 }?.let { l -> val z = max(s.width / l.size.width, s.height / l.size.height); translate(size.width / 2 - l.size.width * z / 2, size.height / 2 - l.size.height * z / 2) { scale(z, Offset.Zero) { drawLayer(l) } } }
            this@drawWithContent.drawContent()
        }
    }
}
