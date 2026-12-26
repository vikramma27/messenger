package app.relay.games

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import app.relay.ui.Night
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.Whole
import app.relay.ui.paperOf
import kotlinx.coroutines.launch

// The stage that stays after the end of a game: the ribbons with their bow, the numbers and the names stand in the upper part of the page, small and whole,
// the finished board lies beside the facts like a photograph, and the way on is always in sight. It is the place where the great scene ends, not a page after it.

/** Which part of the page's result is asked for: all of it as one card; the score between two people, into which the ribbons run; what else there is to tell; the way on. */
internal enum class EndPart { ALL, KNOT, MORE, WAY }
internal val LocalEndPart = compositionLocalOf { EndPart.ALL }
/** The signs and names at the foot of the ribbons, where the card with the score is to carry them. */
internal val LocalEndFeet = compositionLocalOf<(@Composable (Color) -> Unit)?> { null }
/** The great scene still plays over it: what turns over there waits. */
internal val LocalEndHeld = compositionLocalOf { false }

/** What the board looked like when the game was over: drawn again from the same drawing, [size] pixels large, on the [ground] of the page. */
internal class BoardPrint(val layer: GraphicsLayer, val size: IntSize, val ground: Color)

/** Plays the end once if [play], calls [done] when it is over, and stands there from then on. [part] draws what the page has to say, one [EndPart] at a time. */
@Composable
internal fun EndStage(end: Ending, e: Finish, play: Boolean, photo: BoardPrint, done: () -> Unit, part: @Composable () -> Unit) {
    val still = Ui.still
    val at = remember { Animatable(if (play) 0f else EndPlan.WHOLE.toFloat()) }
    val plays = rememberUpdatedState(play); val finish = rememberUpdatedState(done)
    LaunchedEffect(Unit) { if (play) { at.animateTo(EndPlan.WHOLE.toFloat(), tween(EndPlan.WHOLE.toInt(), easing = LinearEasing)); finish.value() } }
    val ms: () -> Long = { if (plays.value) at.value.toLong() else EndPlan.WHOLE }
    val began = remember { play }
    if (play) EndSounds(end, e)
    // The stage that stays is laid out while the facts are read, unseen: the movement into it does not wait for it.
    val soon by remember { derivedStateOf { !plays.value || at.value >= EndPlan.FACTS + 500 } }
    val places = remember { Places() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val grown = remember { Animatable(0f) }
    var open by remember { mutableStateOf(false) }
    fun look(large: Boolean) { open = large; scope.launch { val to = if (large) 1f else 0f; if (still) grown.snapTo(to) else grown.animateTo(to, tween(340)) } }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().at { places.stage = it.topLeft }.pointerInput(Unit) { detectTapGestures { } }) {
        val lying = maxWidth > maxHeight * 1.2f
        val room = maxHeight; val wide = maxWidth
        // How much stands there goes by the height and by the letters: first the ribbons, then the title, then one fact after the other. The stage that stays says all of it.
        val letters = LocalDensity.current.fontScale; val lines = room / letters
        val low = if (lying) room < 440.dp || lines < 300.dp else room < 560.dp || lines < 440.dp
        val titleHigh = if (lying) (if (low) 84.dp else 150.dp) else min(room * 0.2f, 170.dp)
        val cut = titleCut(e, if (lying) (wide - 72.dp) * 0.46f else wide - 28.dp, titleHigh)
        val beside = lying && wide >= 560.dp // two halves are worth it only where each of them can carry a line
        EndCanvas(end, e, ms, places, cut, !began, end.knot && !beside)
        if (play) EndWords(end, e, ms, places, cut, titleHigh, lying, low, if (lying) lines >= 220.dp else !low, if (lying) (if (lines < 220.dp) 1 else 3) else if (lines < 360.dp) 1 else if (low) 2 else 3)
        if (soon) Box(
            Modifier.fillMaxSize().testTag(if (play) "finale-soon" else "finale").graphicsLayer { alpha = span(ms(), EndPlan.OUT + 280, EndPlan.WHOLE) }.then(if (play) Modifier.clearAndSetSemantics { } else Modifier),
        ) {
            CompositionLocalProvider(paperOf(Night), LocalContentColor provides Night.text, LocalEndHeld provides play, LocalLow provides (low || lowStage(wide, room))) { Stays(end, e, places, cut, beside, low, room, wide, photo, { look(true) }, part) }
        }
        val told = e.title + ". " + end.byPlace.joinToString(". ") { "${it.name}, ${it.words}" } + ". " + end.facts.joinToString(" ")
        if (play) Box(
            Modifier.fillMaxSize().testTag("end-show").clickable(remember { MutableInteractionSource() }, null) { finish.value() }
                .clearAndSetSemantics { contentDescription = told; onClick("Go to the result") { finish.value(); true } },
        )
        // The photograph taken into the hand: it grows from its place to the whole width, and a touch lays it back.
        val held by remember { derivedStateOf { open || grown.value > 0f } }
        if (held) {
            BackHandler(open) { look(false) }
            Spacer(
                Modifier.fillMaxSize().testTag("board-large").clickable(remember { MutableInteractionSource() }, null) { look(false) }
                    .clearAndSetSemantics { contentDescription = "The finished board, large"; onClick("Back to the result") { look(false); true } }
                    .drawBehind {
                        val k = inOut(grown.value); val from = places.here(places.picture) ?: return@drawBehind; val edge = 12.dp.toPx()
                        if (photo.size.width <= 0 || photo.size.height <= 0) return@drawBehind
                        drawRect(DARKNESS.copy(alpha = 0.94f * k))
                        val f = minOf((size.width - 2 * edge) / photo.size.width, (size.height - 2 * edge) / photo.size.height)
                        val whole = Size(photo.size.width * f, photo.size.height * f); val to = Rect(Offset((size.width - whole.width) / 2, (size.height - whole.height) / 2), whole)
                        val now = androidx.compose.ui.geometry.lerp(from, to, k)
                        drawRoundRect(photo.ground, now.topLeft - Offset(edge / 2, edge / 2), Size(now.width + edge, now.height + edge), CornerRadius(edge))
                        translate(now.left, now.top) { scale(now.width / photo.size.width, now.height / photo.size.height, Offset.Zero) { drawLayer(photo.layer) } }
                    },
            )
        }
    }
}

@Composable
private fun Stays(end: Ending, e: Finish, places: Places, cut: TitleCut?, beside: Boolean, low: Boolean, room: Dp, wide: Dp, photo: BoardPrint, look: () -> Unit, part: @Composable () -> Unit) {
    val density = LocalDensity.current; val letters = density.fontScale
    val knot = end.knot && !beside
    val column = if (beside) (wide - 60.dp) / 2 else min(wide - 28.dp, 640.dp)
    val line = !low
    val title: @Composable () -> Unit = {
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally) {
            val said = Modifier.clearAndSetSemantics { text = AnnotatedString(e.title); heading(); liveRegion = LiveRegionMode.Polite }
            // As much smaller as the page is: never wider than its column, and no higher than a tenth of the page.
            if (cut != null) { val most = if (beside) room * 0.2f else room * 0.115f; val own = with(density) { cut.high.toDp() }; val full = if (beside) (wide - 72.dp) * 0.46f else wide - 28.dp; Spacer(said.fillMaxWidth().height(own * minOf(1f, most.coerceIn(40.dp, 104.dp) / own, column / full)).at { places.titleB = it }) }
            else Whole(e.title, Type.headline.copy(textAlign = TextAlign.Center), said.fillMaxWidth(), CHALK, 0.5f, 2)
            if (line) Whole(e.line, Type.bodySmall.copy(textAlign = TextAlign.Center), Modifier.fillMaxWidth(), CHALK.copy(alpha = 0.9f), 0.7f)
        }
    }
    val placed = end.byPlace.joinToString(". ") { "${it.place}. ${it.name}, ${if (it.left) "left, " else ""}${it.words}" }
    val loom: @Composable () -> Unit = { Spacer(Modifier.fillMaxSize().padding(horizontal = if (knot) CARD_EDGE else 0.dp).testTag("ribbons-stay").clearAndSetSemantics { contentDescription = placed }.at { places.loomB = it }) }
    val feet: @Composable (Color) -> Unit = { Feet(end, { EndPlan.WHOLE }, low, true, it) }
    val told = (if (line) emptyList() else listOf(e.line)) + end.facts
    val rest: @Composable () -> Unit = {
        Box { when { knot -> CompositionLocalProvider(LocalEndPart provides EndPart.KNOT, LocalEndFeet provides feet) { part() }; beside && end.knot -> CompositionLocalProvider(LocalEndPart provides EndPart.KNOT) { part() }; !beside -> feet(CHALK) } }
        Box { Told(told, photo, places, column / letters >= 270.dp, if (low) 104.dp else 128.dp, look) }
        Box { CompositionLocalProvider(LocalEndPart provides EndPart.MORE) { part() } }
    }
    val way: @Composable () -> Unit = { Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().testTag("way-on"), Arrangement.spacedBy(6.dp)) { CompositionLocalProvider(LocalEndPart provides EndPart.WAY) { part() } } }
    if (beside) Row(Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(20.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight(), Arrangement.spacedBy(6.dp)) { title(); Box(Modifier.weight(1f).fillMaxWidth()) { loom() }; feet(CHALK) }
        Column(Modifier.weight(1f).fillMaxHeight(), Arrangement.spacedBy(8.dp)) { Moved(places, null, rest, low, Modifier.weight(1f)); way() }
    } else Column(Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        title(); Moved(places, loom, rest, low, Modifier.weight(1f).widthIn(max = 640.dp)); way()
    }
}

/** How far the words stand from the edge of the card with the score. */
internal val CARD_EDGE = 18.dp

/** What can be moved with a finger where it is higher than its place: the [loom] takes all the height the [rest] leaves, and never less than one can read. Its lower edge fades where there is more below. */
@Composable
private fun Moved(places: Places, loom: (@Composable () -> Unit)?, rest: @Composable () -> Unit, low: Boolean, modifier: Modifier) = BoxWithConstraints(modifier.fillMaxWidth().at { if (loom != null) places.view = it }) {
    val roll = rememberScrollState(); val view = constraints.maxHeight
    val least = with(LocalDensity.current) { (if (low) maxHeight * 0.42f else 150.dp).coerceIn(92.dp, 150.dp).roundToPx() }
    Box(Modifier.fillMaxSize().drawWithContent {
        drawContent(); val high = 30.dp.toPx()
        if (roll.canScrollForward) drawRect(Brush.verticalGradient(listOf(Color.Transparent, DARKNESS), size.height - high, size.height), Offset(0f, size.height - high), Size(size.width, high))
        if (roll.canScrollBackward) drawRect(Brush.verticalGradient(listOf(DARKNESS, Color.Transparent), 0f, high), Offset.Zero, Size(size.width, high))
    }.verticalScroll(roll)) {
        Layout({ if (loom != null) Box { loom() }; rest() }) { all, room ->
            val gap = 10.dp.roundToPx(); val w = room.maxWidth
            val others = all.drop(if (loom != null) 1 else 0).map { it.measure(Constraints(minWidth = w, maxWidth = w)) }
            val used = others.filter { it.height > 0 }.sumOf { it.height + gap }
            val high = if (loom == null) 0 else (view - used).coerceIn(least, maxOf(least, 460.dp.roundToPx()))
            val ribbons = if (loom == null) null else all[0].measure(Constraints.fixed(w, high))
            val total = if (loom == null) (used - gap).coerceAtLeast(0) else high + used
            layout(w, maxOf(total, view)) {
                var y = (view - total).coerceAtLeast(0) / 2
                if (ribbons != null) { ribbons.place(0, y); y += high + gap }
                others.forEach { if (it.height > 0) { it.place(0, y); y += it.height + gap } }
            }
        }
    }
}

/** The finished board as a photograph, and beside it what the game was made of; one below the other where the letters are too large for that. */
@Composable
private fun Told(facts: List<String>, photo: BoardPrint, places: Places, beside: Boolean, high: Dp, look: () -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val ratio = if (photo.size.height > 0 && photo.size.width > 0) photo.size.width.toFloat() / photo.size.height else 0f
    val most = maxWidth * if (beside) 0.46f else 0.8f
    val across = min(high * ratio, most)
    val board: @Composable () -> Unit = {
        if (ratio > 0f) Spacer(
            Modifier.padding(3.dp).size(across, across / ratio).at { places.picture = it }.testTag("board-small").border(1.5.dp, CHALK.copy(alpha = 0.55f), Shape.xs).padding(1.5.dp).clip(Shape.xs).background(photo.ground)
                .clickable(onClickLabel = "See it large", onClick = look).clearAndSetSemantics { contentDescription = "The finished board"; onClick("See it large") { look(); true } }
                .drawBehind { val f = size.width / photo.size.width; scale(f, f, Offset.Zero) { drawLayer(photo.layer) } },
        )
    }
    val words: @Composable (Modifier, TextAlign) -> Unit = { m, to -> Column(m, Arrangement.spacedBy(6.dp)) { facts.forEach { Say(it, Type.body, Modifier.fillMaxWidth(), CHALK, align = to) } } }
    if (beside) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { board(); words(Modifier.weight(1f), TextAlign.Start) }
    else Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) { words(Modifier.fillMaxWidth(), TextAlign.Center); board() }
}
