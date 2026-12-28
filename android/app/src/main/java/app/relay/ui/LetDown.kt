package app.relay.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

// ---- cloths that are let down: sheets, questions, notices, menus
//
// They come from above on two threads, fall with weight, stretch the threads a little and swing once. A question that cannot be taken back
// hangs on red threads and has a seam: said yes to, it is torn there, by the finger along the seam or by a touch on the button.

/** Something is let down: 0 it is still above the page, 1 it hangs. */
internal class Drop(val run: Animatable<Float, *>) {
    /** How far it still is above its place, in shares of the way; a little below zero while the threads stretch. */
    fun above(): Float { val t = run.value * LONG; return if (t < FALL) 1f - (t / FALL).let { 0.35f * it + 0.65f * it * it } else -0.035f * exp(-(t - FALL) / 95f) * sin((t - FALL) / 46f) }
    /** How it swings, in degrees. */
    fun swing(): Float { val t = run.value * LONG; return if (t < FALL) -3.2f * (t / FALL) else if (run.value >= 1f) 0f else -3.2f * exp(-(t - FALL) / 170f) * kotlin.math.cos((t - FALL) / 88f) * (1f - run.value.let { it * it * it }) }
    /** 0 while it falls, 1 when it hangs still. */
    fun rest(): Float = gentle((run.value - 0.45f) / 0.55f)
    suspend fun go() { run.animateTo(1f, tween(LONG.toInt(), easing = LinearEasing)) }
    companion object { const val LONG = 900f; const val FALL = 250f }
}

@Composable
internal fun rememberDrop(): Drop {
    val still = Ui.still
    val d = remember { Drop(Animatable(if (still) 1f else 0f)) }
    LaunchedEffect(d) { d.go() }
    return d
}

/**
 * Two threads from [top] down to a cloth whose upper edge is at [y] and that is [w] wide. [rest]: 1 once it hangs still. Then the threads are
 * seen only just above it and lose themselves higher up, where they would stand like strokes through the words of the page behind.
 */
internal fun DrawScope.threads(w: Float, y: Float, top: Float, color: Color, a: Float = 1f, rest: Float = 0f) {
    fun fade(c: Color) = Brush.verticalGradient(listOf(c.copy(alpha = c.alpha * (1f - rest)), c), y - 92.dp.toPx(), y)
    val shade = fade(Color.Black); val line = fade(color)
    for (x in floatArrayOf(w * 0.14f, w * 0.86f)) {
        drawLine(shade, Offset(x + 2.dp.toPx(), top), Offset(x + 2.dp.toPx(), y), 3.2.dp.toPx(), alpha = 0.22f * a)
        drawLine(line, Offset(x, top), Offset(x, y + 9.dp.toPx()), 3.2.dp.toPx(), StrokeCap.Round, alpha = a)
        drawCircle(color, 5.dp.toPx(), Offset(x, y + 9.dp.toPx()), a)
    }
}

/** The library's own way of bringing a sheet up is switched off while the sheet is let down from above; afterwards the finger moves it as always. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun Suddenly(on: Boolean, content: @Composable () -> Unit) {
    val usual = MaterialTheme.motionScheme
    MaterialTheme(motionScheme = if (on) Sudden else usual, content = content)
}
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private object Sudden : MotionScheme {
    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = tween(160)
    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = tween(120)
    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = tween(200)
}

/** A sheet that is let down. [edge]: where its upper edge is now, null as long as nobody knows. */
@Composable
internal fun Modifier.letDown(d: Drop, thread: Color, cloth: Color, edge: () -> Float?): Modifier { val page = LocalWindowInfo.current.containerSize.width; return graphicsLayer {
    val y = edge() ?: 0f
    translationY = -(y + size.height) * d.above(); rotationZ = d.swing() * 0.55f; transformOrigin = TransformOrigin(0.5f, 0f)
}.drawBehind {
    val y = edge() ?: return@drawBehind
    threads(size.width, y, -size.height - y, thread, rest = d.rest())
    // While it bounces and swings no gap is seen below it, nor beside it where it is as wide as the page.
    if (d.run.value < 1f && d.above() < 0.03f) { val more = if (size.width >= page - 1) 24.dp.toPx() else 0f; val low = y + 40.dp.toPx(); drawRect(cloth, Offset(-more, low), Size(size.width + 2 * more, size.height + 90.dp.toPx() - 40.dp.toPx())) }
} }

/** A notice comes down from the top of the page to its place; its threads are drawn up again when it hangs. */
@Composable
fun Modifier.letDown(thread: Color): Modifier {
    val d = rememberDrop()
    var way by remember { mutableFloatStateOf(2_000f) }
    return onPlaced { if (it.isAttached) way = it.positionInRoot().y + it.size.height }.graphicsLayer {
        translationY = -way * d.above(); rotationZ = d.swing(); transformOrigin = TransformOrigin(0.5f, -way / size.height.coerceAtLeast(1f) * 0.4f)
    }.drawBehind { val v = d.run.value; if (v < 1f) threads(size.width, 0f, -way - 60.dp.toPx(), thread, gentle((1f - v) * 2.6f)) }
}

/** One entry of a menu, folded up under the one above until its turn comes. */
@Composable
internal fun Modifier.unrolls(): Modifier {
    if (Ui.still) return this
    val p = remember { Animatable(0f) }; var y by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(620, easing = LinearEasing)) }
    return onPlaced { y = it.positionInParent().y }.graphicsLayer {
        val k = springy((p.value * 620f - y / density * 0.55f) / 340f)
        rotationX = -88f * (1f - k); transformOrigin = TransformOrigin(0.5f, 0f); cameraDistance = 9f; alpha = (k * 2f).coerceIn(0f, 1f)
    }
}

/** What is scrolled by [s] fades into the [cloth] where more of it follows, above or below: a line cut in half looks like a mistake, a fading one like a way on. */
private fun Modifier.goesOn(s: ScrollState, cloth: Color) = drawWithContent {
    drawContent()
    val most = s.maxValue; if (most == 0 || most == Int.MAX_VALUE) return@drawWithContent
    val h = 26.dp.toPx(); val none = cloth.copy(alpha = 0f); val side = 12.dp.toPx(); val room = Size(size.width - 2 * side, h) // the seam along the edges stays
    if (s.value < most) drawRect(Brush.verticalGradient(listOf(none, cloth), size.height - h, size.height), Offset(side, size.height - h), room, alpha = ((most - s.value) / h).coerceAtMost(1f))
    if (s.value > 0) drawRect(Brush.verticalGradient(listOf(cloth, none), 0f, h), Offset(side, 0f), room, alpha = (s.value / h).coerceAtMost(1f))
}

/** As wide as the cloth, although the words round it keep [side] from its edges. */
private fun Modifier.toTheEdge(side: Dp) = layout { m, k -> val more = side.roundToPx(); val p = m.measure(k.copy(maxWidth = k.maxWidth + 2 * more)); layout(k.maxWidth, p.height) { p.place(-more, 0) } }

private val TOP = 26.dp
/** The edge along which a sheet is torn, for this size of it. */
private class RipEdge { var edge: Path? = null; var size = Size.Zero; var y = 0f }

/**
 * A question on a cloth in the middle of the page. [danger]: red threads, and a seam to tear it at. [buttons] gets the way to say yes: it tears
 * the cloth first where there is something to tear, and answers once, however often it is touched. Where there is little room, on a phone that lies
 * down or with large letters, the cloth takes more of the page and the title goes with the words; what goes on below fades out at the seam.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Hanging(title: String, danger: Boolean, onNo: () -> Unit, onYes: () -> Unit, body: @Composable ColumnScope.() -> Unit, /** Whom or what it is about, above the question. */ head: (@Composable () -> Unit)? = null, buttons: @Composable (yes: () -> Unit) -> Unit) {
    val no by rememberUpdatedState(onNo); val yes by rememberUpdatedState(onYes)
    val said = remember { booleanArrayOf(false, false) } // yes was said; yes was done
    val lies = low(); val tight = lies || (LocalLetters.current ?: LocalDensity.current.fontScale) >= 1.4f
    Dialog({ if (!said[0]) no() }, DialogProperties(usePlatformDefaultWidth = false)) {
        val c = Ui.c; val still = Ui.still; val d = rememberDrop(); val scope = rememberCoroutineScope(); val tap = haptics()
        val thread = if (danger) c.danger else (LocalDye.current?.solid ?: c.lineStrong)
        val rip = remember { Animatable(0f) }; val fall = remember { Animatable(0f) }
        val layer = rememberGraphicsLayer(); val torn = remember { RipEdge() }; var seamY by remember { mutableFloatStateOf(0f) }; var way by remember { mutableFloatStateOf(1_600f) }
        val pad = with(LocalDensity.current) { TOP.toPx() }
        fun done() { if (!said[1]) { said[1] = true; yes() } }
        fun tear() {
            if (said[0]) return
            said[0] = true
            if (still || !danger) return done()
            tap.play(Tap.THRESHOLD)
            scope.launch { rip.animateTo(1f, tween((190 * (1 - rip.value)).toInt().coerceAtLeast(30))); fall.animateTo(1f, tween(110, easing = LinearEasing)); done() }
        }
        DisposableEffect(Unit) { onDispose { if (said[0]) done() } } // the page went while it was being torn: what was said counts
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { if (!said[0]) no() } }.imePadding().padding(horizontal = 24.dp, vertical = if (lies) 12.dp else 24.dp), Alignment.Center) {
            Column(
                Modifier.widthIn(max = if (lies) 600.dp else 460.dp).fillMaxWidth().semantics { paneTitle = title }.pointerInput(Unit) { detectTapGestures { } }
                    .onPlaced { if (it.isAttached) way = it.positionInRoot().y + it.size.height }
                    .graphicsLayer { translationY = -way * d.above(); rotationZ = d.swing(); transformOrigin = TransformOrigin(0.5f, -1f) }
                    .drawWithContent {
                        val q = rip.value; val down = fall.value
                        threads(size.width, 0f, -size.height * 4, thread, rest = d.rest())
                        if (q <= 0f) { torn.edge = null; return@drawWithContent drawContent() }
                        val tip = size.width * q; val step = 9.dp.toPx()
                        val line = torn.edge?.takeIf { torn.size == size && torn.y == seamY } ?: Path().apply { moveTo(-60f, seamY); var x = 0f; var i = 0; while (x <= size.width + step) { lineTo(x, seamY + (if (i % 2 == 0) -4 else 4).dp.toPx() * (0.6f + 0.8f * lot(i))); x += step; i++ }; lineTo(size.width + 60f, seamY); lineTo(size.width + 60f, size.height * 2); lineTo(-60f, size.height * 2); close() }.also { torn.edge = it; torn.size = size; torn.y = seamY; layer.record { this@drawWithContent.drawContent() } } // the sheet and its edge are taken once, as it begins to tear
                        clipPath(line, ClipOp.Difference) { drawLayer(layer) }
                        translate(24.dp.toPx() * down, size.height * 0.9f * down * down) { rotate(-15f * q - 16f * down, Offset(tip, seamY)) {
                            translate(3.dp.toPx(), 8.dp.toPx()) { clipPath(line) { drawRoundRect(Color.Black, cornerRadius = CornerRadius(28.dp.toPx()), alpha = 0.18f) } }
                            clipPath(line) { drawLayer(layer) }
                        } }
                        var x = step / 2; var i = 0 // the ends of the torn thread
                        while (x < tip) { drawLine(thread, Offset(x, seamY), Offset(x + (lot(i) - 0.5f) * step * 1.6f, seamY + (8f + 13f * lot(i + 7)).dp.toPx()), 2.dp.toPx(), StrokeCap.Round); x += step; i++ }
                    }
                    .drawBehind {
                        val o = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(28.dp.toPx()))) }
                        shade(o, 16.dp.toPx()); drawPath(o, c.surface)
                        val i = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size).deflate(6.dp.toPx()), CornerRadius(23.dp.toPx()))) }
                        drawPath(i, thread, 0.85f, Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = seam()))
                    }.padding(top = TOP, bottom = 14.dp),
            ) {
                val words = rememberScrollState()
                val stands = if (head == null) Modifier else Modifier.fillMaxWidth(); val set = if (head == null) null else TextAlign.Center
                if (!tight) { head?.invoke(); Say(title, Type.title, stands.padding(horizontal = 24.dp).semantics { heading() }, align = set) }
                Column(Modifier.weight(1f, false).goesOn(words, c.surface).verticalScroll(words).padding(start = 24.dp, end = 24.dp, top = if (tight) 0.dp else 12.dp, bottom = 10.dp), Arrangement.spacedBy(12.dp)) {
                    if (tight) { if (head != null) Box(Modifier.toTheEdge(24.dp)) { head() }; Say(title, Type.title, stands.semantics { heading() }, align = set) }
                    body()
                }
                if (danger) Box(Modifier.fillMaxWidth().height(34.dp).onPlaced { seamY = pad + it.positionInParent().y + it.size.height / 2 }.clearAndSetSemantics { }.then(if (still) Modifier else Modifier.pointerInput(Unit) {
                    detectHorizontalDragGestures(onDragEnd = { if (rip.value > 0.6f) tear() else scope.launch { rip.animateTo(0f, Motion.tie()) } }, onDragCancel = { if (!said[0]) scope.launch { rip.animateTo(0f, Motion.soft()) } }) { ch, _ -> ch.consume(); if (!said[0]) { val to = (ch.position.x / size.width).coerceIn(0f, 1f); scope.launch { rip.snapTo(to) } } }
                }).drawBehind {
                    val y = size.height / 2
                    drawLine(thread, Offset(6.dp.toPx(), y), Offset(size.width - 6.dp.toPx(), y), 2.4.dp.toPx(), StrokeCap.Round, seam())
                    if (rip.value <= 0f) { val x = 26.dp.toPx(); drawCircle(c.surface, 9.dp.toPx(), Offset(x, y)); drawCircle(thread, 8.dp.toPx(), Offset(x, y)); for (k in 0..1) drawLine(c.onDanger, Offset(x - 2.5.dp.toPx() + k * 3.5.dp.toPx(), y - 3.dp.toPx()), Offset(x + 0.5.dp.toPx() + k * 3.5.dp.toPx(), y), 1.6.dp.toPx(), StrokeCap.Round).also { drawLine(c.onDanger, Offset(x - 2.5.dp.toPx() + k * 3.5.dp.toPx(), y + 3.dp.toPx()), Offset(x + 0.5.dp.toPx() + k * 3.5.dp.toPx(), y), 1.6.dp.toPx(), StrokeCap.Round) } }
                })
                FlowRow(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp, Alignment.End), Arrangement.spacedBy(8.dp)) { buttons({ tear() }) }
            }
        }
    }
}
