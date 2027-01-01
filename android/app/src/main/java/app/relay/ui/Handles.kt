package app.relay.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

// The small things one takes hold of: a bead on a thread, a stitched mark, a knot, a thread that is pulled through, and the cloth of a menu.
// None of them is Android's or the library's.

// ---- a bead on a thread

private val INSET = 17.dp // the bead hangs wholly inside, also while it is held

/** A value that is pulled along a thread. A touch beside the bead brings it there. [said]: the value in words, for a screen reader. */
@Composable
fun Strung(
    value: Float, onChange: (Float) -> Unit, label: String, modifier: Modifier = Modifier, range: ClosedFloatingPointRange<Float> = 0f..1f, steps: Int = 0,
    said: ((Float) -> String)? = null, ink: Color = Ui.c.ink, soft: Color = Ui.c.lineStrong, onDone: () -> Unit = {},
) {
    // What was told last, also before the page has been drawn with it: two quick keys are two steps.
    val here = remember { floatArrayOf(value) }; SideEffect { here[0] = value }
    val tell by rememberUpdatedState(onChange); val end by rememberUpdatedState(onDone)
    val pull = rememberPull(); val tap = haptics(); val span = range.endInclusive - range.start
    fun set(x: Float) {
        val v = (if (steps > 0) range.start + (((x - range.start) / span) * (steps + 1)).roundToInt() * span / (steps + 1) else x).coerceIn(range)
        if (v != here[0]) { here[0] = v; if (steps > 0) tap.play(Tap.PICK); tell(v) }
    }
    Canvas(
        modifier.fillMaxWidth().height(48.dp).pulled(pull, { x, w -> set(range.start + x / w * span) }) { end() }
            .onKeyEvent { k ->
                val by = when (k.key) { Key.DirectionRight -> 1; Key.DirectionLeft -> -1; else -> 0 }
                if (by == 0) return@onKeyEvent false
                if (k.type == KeyEventType.KeyDown) set(here[0] + by * span / if (steps > 0) steps + 1 else 20) else end()
                true
            }.focusable()
            .semantics {
                contentDescription = label; if (said != null) stateDescription = said(value)
                progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(range), range, steps)
                setProgress { set(it); end(); true }
            },
    ) {
        val x = place((value - range.start) / span); val low = pull.sag(this)
        strand(x, size.width - INSET.toPx(), low, soft, 2.4.dp.toPx(), true)
        if (steps in 1..24) for (i in 0..steps + 1) { val s = place(i / (steps + 1f)); if (s > x) drawCircle(soft, 2.8.dp.toPx(), Offset(s, size.height / 2 + low * (size.width - INSET.toPx() - s) / (size.width - INSET.toPx() - x))) } // a small knot at each step
        strand(INSET.toPx(), x, low, ink, 4.dp.toPx(), false)
        bead(Offset(x, size.height / 2 + low), ink, pull.big.value)
    }
}

/** A piece between two beads. [names]: what a screen reader calls the first and the last. */
@Composable
fun StrungPart(first: Float, final: Float, onChange: (Float, Float) -> Unit, names: Pair<String, String>, modifier: Modifier = Modifier, range: ClosedFloatingPointRange<Float> = 0f..1f, said: (Float) -> String, ink: Color = Ui.c.ink, soft: Color = Ui.c.lineStrong) {
    val a by rememberUpdatedState(first); val b by rememberUpdatedState(final); val tell by rememberUpdatedState(onChange)
    val pull = rememberPull(); val span = (range.endInclusive - range.start).coerceAtLeast(0.001f); val last = remember { booleanArrayOf(false) } // which of the two is held
    fun set(end: Boolean, x: Float) { if (end) tell(a, x.coerceIn(a, range.endInclusive)) else tell(x.coerceIn(range.start, b), b) }
    BoxWithConstraints(modifier.fillMaxWidth().height(48.dp).pulled(pull, { x, w -> set(last[0], range.start + x / w * span) }, { x, w -> val v = range.start + x / w * span; last[0] = abs(v - b) < abs(v - a) || v > b }) { }) {
        val wide = maxWidth - INSET * 2
        Canvas(Modifier.matchParentSize()) {
            val x = place((first - range.start) / span); val y = place((final - range.start) / span); val m = size.height / 2
            thread(Offset(INSET.toPx(), m), Offset(size.width - INSET.toPx(), m), soft, 2.4.dp.toPx(), effect = future())
            cord(Path().apply { moveTo(x, m); lineTo(y, m) }, ink, 5.dp.toPx())
            bead(Offset(x, m), ink, if (!last[0]) pull.big.value else 0f); bead(Offset(y, m), ink, if (last[0]) pull.big.value else 0f)
        }
        for ((end, v) in listOf(false to first, true to final)) Box(Modifier.offset(INSET - 24.dp + wide * ((v - range.start) / span).coerceIn(0f, 1f)).size(48.dp).semantics {
            contentDescription = if (end) names.second else names.first; stateDescription = said(v)
            progressBarRangeInfo = ProgressBarRangeInfo(v.coerceIn(range), range, 0)
            setProgress { set(end, it); true }
        })
    }
}

/** What a hand does to the thread: the bead grows under the finger and pulls the thread down; let go, the thread swings. */
private class Pull(val big: State<Float>, val pluck: Pluck, val hold: (Boolean) -> Unit) {
    fun sag(d: DrawScope) = with(d) { 4.dp.toPx() * big.value + 4.dp.toPx() * pluck.at(0.5f, 1f) }
}

@Composable
private fun rememberPull(): Pull {
    val still = Ui.still; val pluck = rememberPluck(); val scope = rememberCoroutineScope(); var held by remember { mutableStateOf(false) }
    val big = animateFloatAsState(if (held) 1f else 0f, if (still) snap() else Motion.snappy(), label = "held")
    return remember(big, still) { Pull(big, pluck) { on -> if (held && !on && !still) scope.launch { pluck.go() }; held = on } }
}

/** The finger on the thread. [onTo] hears where it is, counted from the first end of the thread, and how long the thread is; [onBegin] hears it once before. */
@Composable
private fun Modifier.pulled(pull: Pull, onTo: (Float, Float) -> Unit, onBegin: (Float, Float) -> Unit = { _, _ -> }, onEnd: () -> Unit): Modifier {
    val tell by rememberUpdatedState(onTo); val begin by rememberUpdatedState(onBegin); val end by rememberUpdatedState(onEnd)
    val raw = remember { floatArrayOf(0f, 1f) }; val inset = with(LocalDensity.current) { INSET.toPx() }
    fun go() = tell(raw[0].coerceIn(0f, raw[1]), raw[1])
    return onSizeChanged { raw[1] = (it.width - 2 * inset).coerceAtLeast(1f) }
        .pointerInput(inset) { detectTapGestures { o -> raw[0] = o.x - inset; begin(raw[0], raw[1]); go(); end() } }
        .draggable(
            rememberDraggableState { d -> raw[0] += d; go() }, Orientation.Horizontal,
            onDragStarted = { o -> pull.hold(true); raw[0] = o.x - inset; begin(raw[0], raw[1]); go() },
            onDragStopped = { pull.hold(false); end() },
        )
}

private fun DrawScope.place(share: Float) = INSET.toPx() + share.coerceIn(0f, 1f) * (size.width - 2 * INSET.toPx())

/** The thread from [a] to [b], one of them the bead, which hangs [low] below the line. */
private fun DrawScope.strand(a: Float, b: Float, low: Float, color: Color, w: Float, open: Boolean) {
    if (b - a < 1f) return
    val m = size.height / 2; val p = Path().apply { moveTo(a, if (open) m + low else m); lineTo(b, if (open) m else m + low) }
    if (open) drawPath(p, color, style = Stroke(w, cap = StrokeCap.Round, pathEffect = future())) else cord(p, color, w)
}

private fun DrawScope.bead(at: Offset, ink: Color, big: Float) {
    val r = 10.dp.toPx() + 4.dp.toPx() * big
    drawCircle(Color.Black, r, at + Offset(0f, 2.dp.toPx() + 2.dp.toPx() * big), alpha = 0.22f)
    drawCircle(ink, r, at)
    drawCircle(if (ink.luminance() > 0.5f) Color.Black else Color.White, r * 0.34f, at, alpha = 0.72f) // the hole the thread runs through
}

// ---- marks

/** A tick box: a patch with a stitched edge. Chosen, it is dyed and the tick is sewn on. What is beside it takes the touch. */
@Composable
fun Stitched(on: Boolean, enabled: Boolean = true) {
    val c = Ui.c; val k = animateFloatAsState(if (on) 1f else 0f, if (Ui.still) snap() else Motion.tie(), label = "stitched")
    val ink = if (enabled) c.ink else c.text3; val edge = if (enabled) c.text2 else c.text3
    Canvas(Modifier.size(28.dp)) {
        val s = k.value.coerceIn(0f, 1f); val d = density; val e = 3 * d; val round = CornerRadius(7 * d)
        drawRoundRect(lerp(c.surface2, ink, s), Offset(d, d), Size(size.width - 2 * d, size.height - 2 * d), round)
        drawRoundRect(lerp(edge, c.onInk, s), Offset(e, e), Size(size.width - 2 * e, size.height - 2 * e), CornerRadius(5 * d), Stroke(1.6f * d, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.4f * d, 3.2f * d))), 1f - 0.45f * s)
        val a = Offset(8.4f * d, 14.6f * d); val b = Offset(12.4f * d, 18.6f * d); val t = Offset(20f * d, 9.8f * d)
        if (s > 0f) drawLine(c.onInk, a, mid(a, b, (s / 0.4f).coerceAtMost(1f)), 3 * d, StrokeCap.Round)
        if (s > 0.4f) drawLine(c.onInk, b, mid(b, t, (s - 0.4f) / 0.6f), 3 * d, StrokeCap.Round)
    }
}

/** The thread in a knot that is pulled tight lies as a tick. Two turns that crossed looked like the cross of a "no". */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.tick(o: Offset, s: Float, ink: Color) {
    val d = density * s
    drawPath(Path().apply { moveTo(o.x - 4.8f * d, o.y + 0.3f * d); lineTo(o.x - 1.4f * d, o.y + 3.7f * d); lineTo(o.x + 4.9f * d, o.y - 3.3f * d) }, ink, s, Stroke(2.3f * density, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
}

/** One of several: a loose loop of thread. Chosen, it is pulled tight to a knot. What is beside it takes the touch. */
@Composable
fun Tied(on: Boolean, enabled: Boolean = true) {
    val c = Ui.c; val k = animateFloatAsState(if (on) 1f else 0f, if (Ui.still) snap() else Motion.tie(), label = "knotted")
    val ink = if (enabled) c.ink else c.text3; val loose = if (enabled) c.text2 else c.text3
    Canvas(Modifier.size(28.dp)) {
        val v = k.value; val s = v.coerceIn(0f, 1f); val d = density; val o = center; val w = 2.4f * d
        // The two ends of the thread, drawn in as the knot closes.
        for (q in listOf(-1f, 1f)) drawLine(lerp(loose, ink, s), o + Offset(q * 8.5f * d, q * 1.5f * d), o + Offset(q * (13f - 0.4f * v) * d, q * (5f - 5f * s) * d), w, StrokeCap.Round)
        val r = (8.5f + 1.3f * v) * d
        if (s < 1f) drawCircle(loose, r, o, 1f - s, Stroke(w))
        if (s > 0f) {
            drawCircle(ink, r, o, s)
            tick(o, s, c.onInk)
        }
    }
}

/** How far something is: a thread that is pulled through by its needle. */
@Composable
fun Sewing(share: Float, modifier: Modifier = Modifier, ink: Color = Ui.c.ink, soft: Color = Ui.c.lineStrong) {
    val at = animateFloatAsState(share.coerceIn(0f, 1f), if (Ui.still) snap() else tween(300), label = "share")
    Canvas(modifier.fillMaxWidth().height(16.dp).semantics { progressBarRangeInfo = ProgressBarRangeInfo(share.coerceIn(0f, 1f), 0f..1f) }) {
        val m = size.height / 2; val long = 13.dp.toPx(); val x = 2.dp.toPx() + (size.width - long - 4.dp.toPx()) * at.value
        if (x + long + 6.dp.toPx() < size.width) thread(Offset(x + long + 6.dp.toPx(), m), Offset(size.width - 2.dp.toPx(), m), soft, 2.dp.toPx(), effect = future())
        cord(Path().apply { moveTo(2.dp.toPx(), m); lineTo(x, m) }, ink, 4.dp.toPx())
        // The needle: its eye holds the thread.
        drawPath(Path().apply { moveTo(x - 1.dp.toPx(), m - 2.4.dp.toPx()); lineTo(x + long, m); lineTo(x - 1.dp.toPx(), m + 2.4.dp.toPx()); close() }, ink)
        drawOval(ink, Offset(x - 5.dp.toPx(), m - 3.4.dp.toPx()), Size(8.dp.toPx(), 6.8.dp.toPx()), style = Stroke(1.6.dp.toPx()))
    }
}

// ---- a menu

private val AIR = 20.dp // around the cloth, for its shadow and its swing

/** Beside what was touched, on the side where there is room, and never over the edge of the page. */
private class Beside(private val air: Int, private val rim: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val w = popupContentSize.width; val h = popupContentSize.height
        val x = if (anchorBounds.center.x > windowSize.width / 2) anchorBounds.right - w + air else anchorBounds.left - air
        val below = anchorBounds.bottom - air; val above = anchorBounds.top - h + air
        val y = if (below + h - air <= windowSize.height - rim) below else if (above + air >= rim) above else windowSize.height - rim - h + air
        return IntOffset(x.coerceIn(rim - air, maxOf(rim - air, windowSize.width - rim - w + air)), maxOf(y, rim - air))
    }
}

/** A menu: a small cloth let down beside what was touched; its rows unroll one after the other. A touch elsewhere, or back, takes it away. */
@Composable
internal fun MenuCloth(open: Boolean, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val still = Ui.still; val fall = remember { Animatable(0f) }; var there by remember { mutableStateOf(false) }
    LaunchedEffect(open) {
        if (open) { there = true; if (still) fall.snapTo(1f) else fall.animateTo(1f, tween(420, easing = LinearEasing)) }
        else { if (there && !still) fall.animateTo(0f, tween(110, easing = LinearEasing)); fall.snapTo(0f); there = false }
    }
    if (!open && !there) return
    val c = Ui.c; val line = LocalDye.current?.solid ?: c.lineStrong; val here = LocalDensity.current
    Waits { waits -> Popup(remember(here) { with(here) { Beside(AIR.roundToPx(), 8.dp.roundToPx()) } }, onClose, PopupProperties(focusable = true)) { waits {
        Box(Modifier.pointerInput(Unit) { detectTapGestures { onClose() } }.graphicsLayer { // the air around it is not part of it
            val k = if (open) springy(fall.value * 1.15f) else fall.value
            alpha = (fall.value * 4f).coerceAtMost(1f); translationY = -16.dp.toPx() * (1f - k); scaleY = 0.9f + 0.1f * k; transformOrigin = TransformOrigin(0.5f, 0f)
        }.padding(AIR).drawBehind {
            val o = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(16.dp.toPx()))) }
            shade(o, 7.dp.toPx()); drawPath(o, c.surface)
            val e = 4.dp.toPx(); drawRoundRect(line, Offset(e, e), Size(size.width - 2 * e, size.height - 2 * e), CornerRadius(12.dp.toPx()), Stroke(1.4.dp.toPx(), cap = StrokeCap.Round, pathEffect = seam()), 0.8f)
        }.pointerInput(Unit) { detectTapGestures { } }) {
            Column(Modifier.clip(Shape.m).width(IntrinsicSize.Max).verticalScroll(rememberScrollState()).padding(vertical = 8.dp), content = content)
        }
    } } }
}

/** One entry of a menu. With large letters it may have two lines: then it keeps a distance to the next one. */
@Composable
internal fun MenuRow(text: String, color: Color = Ui.c.text, icon: (@Composable () -> Unit)? = null, note: String? = null, onClick: () -> Unit) =
    Row(Modifier.unrolls().fillMaxWidth().sizeIn(minWidth = 148.dp, maxWidth = 300.dp, minHeight = 48.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        icon?.invoke()
        Column(Modifier.padding(vertical = 6.dp)) { Say(text, Type.body, color = color); if (note != null) Say(note, Type.caption, color = Ui.c.text2) }
    }
