package app.relay.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape as Outline
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.ui.NavDisplay
import androidx.compose.animation.SharedTransitionLayout
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sign
import kotlin.math.sin

// "Threads": the movement of the whole app. What is touched pulls a thread, what arrives is woven in, what leaves is unpicked.
// Every movement starts where the touch was and ends where the thing lives; nothing moves while a person only reads.

/** How long things take, in one place. Most answers to a touch lie between 200 and 350 ms. */
object Film {
    const val PAGE = 320 // a page is pulled in
    const val BACK = 260 // a page is let go
    const val LIFT = 340 // a picture or a status grows out of the place it was in
    const val PLACE = 240 // from one place of the bar to the next
    const val STILL = 120 // everything, when the person wants no movement
    const val WEAVE = 300 // a message or a row is woven into its place
    const val UNPICK = 220 // something leaves
    const val DRAW = 520 // a thread is drawn out once, for an empty page

    val enter = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val leave = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    val glide = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** Pages that are not pulled from the side but grow out of something on the page below: a photo, a status. */
    fun lifted(k: NavKey?) = k is Page.Viewer || k is Page.Status

    /** A shared thing travels between its two places on this curve. */
    @OptIn(ExperimentalSharedTransitionApi::class)
    val travel = BoundsTransform { _, _ -> tween(LIFT, easing = glide) }

    /** Between pages. [pop] goes back; [finger] follows the predictive back gesture, so its pace is the finger's. */
    fun page(way: Course, pop: Boolean, still: Boolean, finger: Boolean = false): ContentTransform {
        way.pop = pop
        if (still) return fadeIn(tween(STILL)) togetherWith fadeOut(tween(STILL))
        val lift = lifted(if (pop) way.from else way.to)
        if (lift) return if (!pop) fadeIn(tween(LIFT / 2, easing = LinearEasing)) togetherWith fadeOut(tween(LIFT, LIFT / 3, LinearEasing))
        else ContentTransform(fadeIn(tween(BACK, easing = LinearEasing)), fadeOut(tween(BACK - 40, easing = LinearEasing)), targetContentZIndex = -1f)
        // Each page is opaque paper: the new one covers the old instead of shining through it.
        if (!pop) return (slideInHorizontally(tween(PAGE, easing = enter)) { it * 22 / 100 } + fadeIn(tween(PAGE / 2, easing = LinearEasing))) togetherWith
            (slideOutHorizontally(tween(PAGE, easing = enter)) { -it * 7 / 100 } + scaleOut(tween(PAGE, easing = enter), 0.97f) + fadeOut(tween(PAGE / 2, PAGE / 4, LinearEasing)))
        val ease = if (finger) LinearEasing else glide
        return ContentTransform(
            slideInHorizontally(tween(BACK, easing = ease)) { -it * 7 / 100 } + scaleIn(tween(BACK, easing = ease), 0.97f) + fadeIn(tween(BACK, easing = LinearEasing)),
            slideOutHorizontally(tween(BACK, easing = ease)) { it * 30 / 100 } + scaleOut(tween(BACK, easing = ease), if (finger) 0.9f else 0.96f) + fadeOut(tween(BACK, easing = LinearEasing)),
            targetContentZIndex = -1f,
        )
    }

    /** From one place of the bar to the next: the page follows the bead along the thread, in the same direction. */
    fun place(by: Int, still: Boolean): ContentTransform {
        if (still || by == 0) return fadeIn(tween(STILL)) togetherWith fadeOut(tween(STILL))
        val d = sign(by.toFloat()).toInt()
        return (slideInHorizontally(tween(PLACE, easing = enter)) { d * it / 9 } + fadeIn(tween(PLACE * 3 / 4, 40, LinearEasing))) togetherWith
            (slideOutHorizontally(tween(PLACE - 40, easing = leave)) { -d * it / 14 } + fadeOut(tween(PLACE / 2, easing = LinearEasing)))
    }
}

/** The pages: pulled in on a thread and let go on it; a photo or a status grows out of the place it was shown in. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun PageStage(stack: List<NavKey>, onBack: () -> Unit, entries: (NavKey) -> NavEntry<NavKey>) {
    val still = Ui.still
    val way = remember { Course() }
    way.top(stack.lastOrNull())
    SharedTransitionLayout {
        CompositionLocalProvider(LocalStage provides this) {
            NavDisplay(
                stack, onBack = onBack, transitionSpec = { Film.page(way, false, still) }, popTransitionSpec = { Film.page(way, true, still) },
                predictivePopTransitionSpec = { Film.page(way, true, still, finger = true) },
                entryProvider = { k -> val e = entries(k); NavEntry(k, e.contentKey, e.metadata) { Pane(k, way, stack) { e.Content() } } },
            )
        }
    }
}

/** Which way the pages are going: set when a movement begins, read only while drawing. */
class Course { var from: NavKey? = null; var to: NavKey? = null; var pop = false
    /** Called with the page now on top, before the pages are drawn. */
    fun top(k: NavKey?) { if (k != to) { from = to; to = k } }
}

/** True for the pages that follow the start at once: what the start drew last (the loose thread of the empty list) is already in place. */
val LocalLanded = staticCompositionLocalOf { false }

/** The pages share one stage, so that a face or a picture can travel from one page into the next. */
@OptIn(ExperimentalSharedTransitionApi::class)
val LocalStage = staticCompositionLocalOf<SharedTransitionScope?> { null }
/** The movement of the page around this part; null outside the pages (the list of a wide screen, tests of one part). */
val LocalPane = compositionLocalOf<AnimatedVisibilityScope?> { null }

/**
 * One page among the pages. While it is pulled in, a thread in the app's colour runs down its leading edge, taut while it travels;
 * it swings once when the page lands and is gone. A page that is let go is unpicked: its thread goes slack and falls away with it.
 */
@OptIn(androidx.compose.animation.ExperimentalAnimationApi::class)
@Composable
fun Pane(key: NavKey, way: Course, stack: List<NavKey>, content: @Composable () -> Unit) {
    val scope = LocalNavAnimatedContentScope.current
    val still = Ui.still
    val dye = Ui.dye.solid
    val t = scope.transition
    val away = t.animateFloat({ tween(if (way.pop) Film.BACK else Film.PAGE, easing = LinearEasing) }, label = "edge") { if (it == EnterExitState.Visible) 0f else 1f }
    val lift = remember(key) { Film.lifted(key) }
    // A page on its way out takes no more touches: the second tap of a double tap on "Send" would send the same thing once more.
    // Asked at each touch and of the stack itself: the movement begins some frames after the page was let go.
    val held = Modifier.pointerInput(key, stack, t) { awaitPointerEventScope { while (true) {
        val touch = awaitPointerEvent(PointerEventPass.Initial)
        if (key !in stack || t.targetState != EnterExitState.Visible) touch.changes.forEach { it.consume() }
    } } }
    CompositionLocalProvider(LocalPane provides scope) {
        Box(Modifier.fillMaxSize().then(held).then(if (lift) Modifier else Modifier.background(Ui.c.bg)).drawWithContent {
            drawContent()
            if (still || lift) return@drawWithContent
            val a = away.value
            if (a <= 0.002f || a >= 0.998f) return@drawWithContent
            val coming = t.targetState == EnterExitState.Visible
            val w = 2.2f * density; val x = w / 2; val h = size.height
            if (coming && !way.pop) {
                val u = 1f - a // 0 off the screen, 1 landed
                val bow = 16f * density * sin(2.5f * PI.toFloat() * u) * (1f - u)
                val p = Path().apply { moveTo(x, -w); quadraticTo(x + 2 * bow, h * 0.46f, x, h + w) }
                drawPath(p, dye.copy(alpha = (0.95f * (1f - u * u)).coerceIn(0f, 1f)), style = Stroke(w, cap = StrokeCap.Round))
                drawCircle(dye.copy(alpha = (1f - u).coerceIn(0f, 1f)), 3.6f * density, Offset(x + bow, h * 0.46f))
            } else if (!coming && way.pop) {
                val slack = 22f * density * a
                val p = Path().apply { moveTo(x, -w); quadraticTo(x - 2 * slack, h * 0.5f, x, h + w) }
                drawPath(p, dye.copy(alpha = (0.9f * (1f - a)).coerceIn(0f, 1f)), style = Stroke(w, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f * density, 5f * density), 9f * density * a)))
            }
        }) { content() }
    }
}

/**
 * The same thing on two pages: it travels from one place to the other instead of vanishing here and appearing there.
 * [bounds]: the two sides look different (a card that becomes a page); they cross-fade while the outline travels.
 * Nothing travels when the person wants no movement, or where the part is not on a page.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.shared(key: String, shape: Outline = RectangleShape, bounds: Boolean = false): Modifier {
    val stage = LocalStage.current ?: return this
    val pane = LocalPane.current ?: return this
    if (Ui.still) return this
    with(stage) {
        val s = rememberSharedContentState(key)
        return if (bounds) this@shared.sharedBounds(
            sharedContentState = s, animatedVisibilityScope = pane, enter = fadeIn(tween(Film.LIFT / 2, Film.LIFT / 6, LinearEasing)), exit = fadeOut(tween(Film.LIFT / 2, easing = LinearEasing)),
            boundsTransform = Film.travel, resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds, clipInOverlayDuringTransition = OverlayClip(shape),
        ) else this@shared.sharedElement(sharedContentState = s, animatedVisibilityScope = pane, boundsTransform = Film.travel, clipInOverlayDuringTransition = OverlayClip(shape))
    }
}

/** A short note drops in on its thread from above where it rests, and the thread along its top swings once. */
@Composable
fun Modifier.hung(color: androidx.compose.ui.graphics.Color): Modifier {
    val still = Ui.still
    val drop = remember { androidx.compose.animation.core.Animatable(if (still) 0f else 1f) }
    val pluck = rememberPluck()
    androidx.compose.runtime.LaunchedEffect(Unit) { if (!still) { coroutineScope { launch { drop.animateTo(0f, Motion.sag()) }; pluck.go() } } }
    return graphicsLayer { translationY = -14f * density * drop.value; alpha = 1f - drop.value.coerceIn(0f, 1f) * 0.6f }.drawWithContent {
        drawContent()
        if (!pluck.still) thread(Offset(10f * density, 1.5f * density), Offset(size.width - 10f * density, 1.5f * density), color, 2f * density, pluck, 5f * density, 1f)
    }
}

/**
 * A new message is woven in: mine rises out of the place where it was written, theirs comes off the thread at the left edge.
 * Plays once, only for a message that is new while the chat is open; drawn only, so the list does not lay itself out again.
 */
@Composable
fun Modifier.arrive(mine: Boolean, fresh: Boolean): Modifier {
    if (!fresh || Ui.still) return this
    val p = remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) { p.animateTo(1f, tween(Film.WEAVE, easing = Film.enter)) }
    return graphicsLayer {
        val k = 1f - p.value
        if (mine) { translationY = 30f * density * k; scaleX = 1f - 0.07f * k; scaleY = scaleX; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 1f) }
        else { translationX = -20f * density * k; scaleX = 1f - 0.05f * k; scaleY = scaleX; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f) }
        alpha = (p.value * 1.7f).coerceAtMost(1f)
    }
}

/** Rows that come into a list are woven in, rows that go are unpicked, and the others make room without a jump. */
@Composable
fun androidx.compose.foundation.lazy.LazyItemScope.woven(): Modifier = if (Ui.still) Modifier else Modifier.animateItem(
    tween(Film.WEAVE, easing = LinearEasing), androidx.compose.animation.core.spring(0.9f, 500f, androidx.compose.ui.unit.IntOffset.VisibilityThreshold), tween(Film.UNPICK, easing = LinearEasing),
)

/** Names of the things that travel between pages, so both sides spell them the same way. */
object Travel {
    fun face(id: String) = "face/$id"
    fun status(id: String) = "status/$id"
    fun file(id: Long) = "file/$id"
}
