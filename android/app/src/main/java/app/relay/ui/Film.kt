package app.relay.ui

import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape as Outline
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.ui.NavDisplay
import androidx.compose.animation.SharedTransitionLayout
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

// "Threads": the movement of the whole app. What is touched pulls a thread, what arrives is woven in, what leaves is unpicked.
// Every movement starts where the touch was and ends where the thing lives; nothing moves while a person only reads.

/** How long things take, in one place. Most answers to a touch lie between 200 and 350 ms. */
object Film {
    const val PAGE = 340 // a row becomes a page
    const val BACK = 290 // a page becomes its row again
    const val LIFT = 340 // a picture or a status grows out of the place it was in
    const val PLACE = 340 // the room turns to the next place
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
        if (way.straight) return EnterTransition.None togetherWith ExitTransition.None
        if (still) return fadeIn(tween(STILL)) togetherWith fadeOut(tween(STILL))
        val lift = lifted(way.page(way.upper))
        // The page grows out of the row that was touched, and goes back into it: [Pane] draws that, so nothing is moved here.
        if (!lift && way.origin(way.upper) != null) return ContentTransform(EnterTransition.None, stays(if (pop) BACK else PAGE), targetContentZIndex = if (pop) -1f else 0f)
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

    /** From one place of the bar to the next: the whole room turns. Each place draws its own part of it ([RoomTurn]), so nothing is moved here. */
    fun place(by: Int, still: Boolean): ContentTransform =
        if (still || by == 0) fadeIn(tween(STILL)) togetherWith fadeOut(tween(STILL)) else EnterTransition.None togetherWith stays(PLACE)

    /** What leaves stays there until its own movement is over. */
    private fun stays(ms: Int): ExitTransition = fadeOut(tween(ms, easing = LinearEasing), 0.999f)
}

/** The pages: pulled in on a thread and let go on it; a photo or a status grows out of the place it was shown in. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun PageStage(stack: List<NavKey>, onBack: () -> Unit, entries: (NavKey) -> NavEntry<NavKey>, /** Whether a page that comes on top is simply there, without a movement. */ atOnce: (NavKey?) -> Boolean = { false }) {
    val still = Ui.still
    val way = remember { Course() }
    val touch = LocalTouch.current
    remember(stack.lastOrNull(), stack.size) { way.apply { straight = atOnce(stack.lastOrNull()); top(stack.lastOrNull(), stack.size, if (still) null else touch) } }
    SharedTransitionLayout(Modifier.onPlaced { way.stage = it }) {
        CompositionLocalProvider(LocalStage provides this, LocalCourse provides way) {
            NavDisplay(
                stack, onBack = onBack, transitionSpec = { way.goes(initialState.key(), targetState.key(), false); Film.page(way, false, still) },
                popTransitionSpec = { way.goes(initialState.key(), targetState.key(), true); Film.page(way, true, still) },
                predictivePopTransitionSpec = { way.goes(initialState.key(), targetState.key(), true); Film.page(way, true, still, finger = true) },
                entryProvider = { k -> val e = entries(k); way.knows(e.contentKey, k); NavEntry(k, e.contentKey, e.metadata) { Pane(k, way, stack, e.contentKey) { e.Content() } } },
            )
        }
    }
}

private fun androidx.navigation3.scene.Scene<NavKey>.key() = entries.lastOrNull()?.contentKey

/** Which way the pages are going: set when a movement begins, read only while drawing. */
class Course {
    /** The page that comes or goes, and the one below it: the same two on the way there, on the way back and under the finger. */
    internal var upper: Any? = null; internal var lower: Any? = null; internal var pop = false
    /** The page now on top came without a movement: it is there from its first picture on. */
    internal var straight = false
    private var high = 1; private var last: NavKey? = null
    internal var stage: LayoutCoordinates? = null
    internal var dp = 1f
    /** The rows that know which page they lead to, as they lie now: a page goes back into its row, also when the list has moved meanwhile. */
    internal val rows = HashMap<String, Array<LayoutCoordinates?>>()
    private val pages = HashMap<Any, NavKey>()
    private val origins = HashMap<NavKey, Rect>()
    private var under: String? = null

    internal fun goes(from: Any?, to: Any?, back: Boolean) { pop = back; upper = if (back) from else to; lower = if (back) to else from }
    internal fun knows(key: Any, page: NavKey) { pages[key] = page }
    internal fun page(key: Any?): NavKey? = pages[key]

    /** Called with the page now on top, before the pages are drawn. [touch]: what was touched last is what a new page grows out of. */
    internal fun top(k: NavKey?, depth: Int, touch: Touched?) {
        if (k != null && k != last && depth >= high) { val o = touch?.let { t -> t.takeIf { it.fresh }?.let(::origin) ?: seam() }; if (o != null) origins[k] = o else origins.remove(k) }
        last = k; high = depth
    }

    /** The row that was touched, or a place as large as a finger where there is no row. */
    private fun origin(t: Touched): Rect? {
        val s = stage?.takeIf { it.isAttached } ?: return null
        val at = s.localPositionOf(s.findRootCoordinates(), t.at)
        if (at.x < -8 * dp || at.y < 0f || at.x > s.size.width || at.y > s.size.height) return null // touched beside the pages, as in the list of a wide screen
        under?.let { rows[it] }?.get(0)?.takeIf { it.isAttached }?.let { r -> s.localBoundingBoxOf(r, false).let { if (it.contains(at)) return it } }
        return if (at.y < 96 * dp) Rect(at, 26 * dp) else Rect(12 * dp, at.y - 34 * dp, s.size.width - 12 * dp, at.y + 34 * dp)
    }
    /** A page that nobody touched for, as from a notification, is let out of the seam at the foot of the stage. */
    private fun seam(): Rect? = stage?.takeIf { it.isAttached && it.size.width > 0 }?.size?.let { Rect(28 * dp, it.height - 88 * dp, it.width - 28 * dp, it.height - 74 * dp) }
    internal fun touched(row: String) { under = row }

    /** Where the page with this key came from, as it lies now; null for the first page of a start. */
    internal fun origin(key: Any?): Rect? {
        val k = pages[key] ?: return null; val was = origins[k] ?: return null
        val row = (k as? Page)?.let(::rowOf)?.let { rows[it] }?.get(0)?.takeIf { it.isAttached } ?: return was
        return stage?.takeIf { it.isAttached }?.localBoundingBoxOf(row, false)?.takeIf { it.height > 8f } ?: was
    }
}
internal val LocalCourse = staticCompositionLocalOf<Course?> { null }

/** The row that leads to a page: a chat or a person. */
internal fun rowOf(p: Page): String? = when (p) { is Page.Talk -> p.jump?.let { "hit/$it" } ?: "chat/${p.chat}"; is Page.Info -> "call/${p.chat}"; else -> null }

/** This row leads to the page named [key] (see [rowOf]): the page grows out of it and goes back into it. */
@Composable
internal fun Modifier.leads(key: String): Modifier {
    val way = LocalCourse.current ?: return this
    val at = remember(key) { arrayOfNulls<LayoutCoordinates>(1) }
    DisposableEffect(way, key) { way.rows[key] = at; onDispose { if (way.rows[key] === at) way.rows.remove(key) } }
    return onPlaced { at[0] = it }.pointerInput(way, key) { awaitPointerEventScope { while (true) if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) way.touched(key) } }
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
fun Pane(key: NavKey, way: Course, stack: List<NavKey>, id: Any = key, content: @Composable () -> Unit) {
    val scope = LocalNavAnimatedContentScope.current
    val still = Ui.still
    val dye = Ui.dye.solid
    val t = scope.transition
    val away = t.animateFloat({ if (way.straight) androidx.compose.animation.core.snap() else tween(if (way.pop) Film.BACK else Film.PAGE, easing = LinearEasing) }, label = "edge") { if (it == EnterExitState.Visible) 0f else 1f }
    val lift = remember(key) { Film.lifted(key) }
    // A page on its way out takes no more touches: the second tap of a double tap on "Send" would send the same thing once more.
    // Asked at each touch and of the stack itself: the movement begins some frames after the page was let go.
    val held = Modifier.pointerInput(key, stack, t) { awaitPointerEventScope { while (true) {
        val touch = awaitPointerEvent(PointerEventPass.Initial)
        if (key !in stack || t.targetState != EnterExitState.Visible) touch.changes.forEach { it.consume() }
    } } }
    val c = Ui.c
    val edge = (key as? Page)?.ofChat?.let { dyeOf(it).solid } ?: dye
    val dp = androidx.compose.ui.platform.LocalDensity.current.density
    way.dp = dp
    /** Whether this page is the one that grows or shrinks, and out of what; otherwise it lies below and steps back. */
    fun origin(): Rect? = if (!still && !lift && !way.straight && way.upper == id) way.origin(id) else null
    fun below() = !still && !way.straight && way.lower == id && !Film.lifted(way.page(way.upper)) && way.origin(way.upper) != null
    val grown = remember { Path() }
    // The movement is only a picture: from the first frame the page takes touches where its parts will stand, and nothing slips away under a finger.
    val sheet = rememberGraphicsLayer()
    CompositionLocalProvider(LocalPane provides scope) {
        Box(Modifier.fillMaxSize().then(held).drawWithContent {
            val a = away.value
            // The page below steps back into the dark of the room.
            if (a > 0.002f && a < 0.998f && below()) drawRect(if (c.dark) Color.Black else Color(0xFF241D17))
            drawContent()
            val o = if (a > 0.002f && a < 0.998f) origin() else null
            if (o != null) { // the hem of the growing page, sewn in the colour of whoever it belongs to
                val u = grow(1f - a); val r = o.opened(size, u, dp); val round = CornerRadius(26f * dp * (1f - u * u))
                grown.rewind(); grown.addRoundRect(RoundRect(r, round))
                cord(grown, edge.copy(alpha = (1.6f * (1f - u)).coerceAtMost(1f)), (7f - 4f * u) * dp, false)
            }
        }.drawWithContent {
            val a = away.value; val o = if (a > 0.002f) origin() else null
            if (o == null && !(a > 0.002f && below())) return@drawWithContent drawContent()
            sheet.record { this@drawWithContent.drawContent() }
            sheet.clip = true
            if (o != null) {
                val u = grow(1f - a); val r = o.opened(size, u, dp); val left = 1f - u * u
                sheet.translationY = r.top; sheet.alpha = if (a >= 0.998f) 0f else (0.25f + 5f * (1f - a)).coerceAtMost(1f); sheet.shadowElevation = 34f * dp * (1f - u * u * u)
                sheet.scaleX = 1f; sheet.scaleY = 1f; sheet.rotationX = 0f; sheet.setRoundRectOutline(Offset(r.left, 0f), Size(r.width, r.height), 26f * dp * left)
            } else {
                val b = Film.glide.transform(a); sheet.scaleX = 1f - 0.13f * b; sheet.scaleY = sheet.scaleX; sheet.rotationX = 5f * b; sheet.cameraDistance = 14f
                sheet.translationY = 0f; sheet.alpha = 1f; sheet.shadowElevation = 0f; sheet.setRoundRectOutline(Offset.Zero, size, 30f * dp * b)
            }
            drawLayer(sheet)
        }.graphicsLayer { }.then(if (lift) Modifier else Modifier.background(c.bg)).drawWithContent {
            drawContent()
            if (still || lift || way.straight) return@drawWithContent
            val a = away.value
            if (a <= 0.002f || a >= 0.998f) return@drawWithContent
            if (below()) return@drawWithContent drawRect(Color.Black.copy(alpha = 0.46f * Film.glide.transform(a)))
            if (origin() != null) return@drawWithContent
            val coming = t.targetState == EnterExitState.Visible
            val w = 6f * density; val x = w / 2; val h = size.height
            if (coming && !way.pop) {
                val u = 1f - a // 0 off the screen, 1 landed
                val bow = 34f * density * sin(2.5f * PI.toFloat() * u) * (1f - u)
                cord(Path().apply { moveTo(x, -w); quadraticTo(x + 2 * bow, h * 0.46f, x, h + w) }, dye.copy(alpha = (1f - u * u * u).coerceIn(0f, 1f)), w, false)
                drawCircle(dye.copy(alpha = (1f - u).coerceIn(0f, 1f)), 9f * density, Offset(x + bow, h * 0.46f))
            } else if (!coming && way.pop) {
                val slack = 44f * density * a
                cord(Path().apply { moveTo(x, -w); quadraticTo(x - 2 * slack, h * 0.5f, x, h + w) }, dye.copy(alpha = (1f - a).coerceIn(0f, 1f)), w, false)
            }
        }) { content() }
    }
}

/** The pace of a page that grows: the row stands out first, then it opens quickly and comes to rest softly. */
private fun grow(u: Float) = Film.glide.transform(u.coerceIn(0f, 1f))

/** The row as it becomes the whole page: at first it stands out a little on all sides, as if lifted off the list. */
private fun Rect.opened(page: Size, u: Float, dp: Float): Rect {
    val up = 9f * dp * sin(PI.toFloat() * minOf(1f, u * 2.4f)).coerceAtLeast(0f)
    return Rect(left * (1f - u) - up, (top - up) * (1f - u), right + (page.width - right) * u + up, bottom + (page.height - bottom) * u + up)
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
fun Modifier.hung(color: Color): Modifier {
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
fun androidx.compose.foundation.lazy.LazyItemScope.woven(/** False: the place of the row is worked out for every frame just now. */ free: Boolean = true): Modifier = if (Ui.still) Modifier else Modifier.animateItem(
    tween(Film.WEAVE, easing = LinearEasing), if (free) androidx.compose.animation.core.spring(0.9f, 500f, androidx.compose.ui.unit.IntOffset.VisibilityThreshold) else null, tween(Film.UNPICK, easing = LinearEasing),
)

/** Names of the things that travel between pages, so both sides spell them the same way. */
object Travel {
    fun face(id: String) = "face/$id"
    fun status(id: String) = "status/$id"
    fun file(id: Long) = "file/$id"
}
