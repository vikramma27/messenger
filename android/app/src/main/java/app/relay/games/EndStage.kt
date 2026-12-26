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
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import app.relay.ui.LocalLetters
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

/** What the board looked like when the game was over: drawn again from the same drawing, [size] pixels large from the point [from] of it, on the [ground] of the page. */
internal class BoardPrint(val layer: GraphicsLayer, val size: IntSize, val ground: Color, private val from: Offset = Offset.Zero) {
    fun draw(on: DrawScope, at: Offset, by: Float) = with(on) {
        translate(at.x, at.y) { scale(by, by, Offset.Zero) { clipRect(0f, 0f, this@BoardPrint.size.width.toFloat(), this@BoardPrint.size.height.toFloat()) { translate(-from.x, -from.y) { drawLayer(layer) } } } }
    }
}
/** [whole] is the place of the board, [part] what the board itself takes of it, if it does not fill it. */
internal fun boardPrint(layer: GraphicsLayer, whole: IntSize, ground: Color, part: Rect?): BoardPrint {
    val cut = part?.intersect(Rect(0f, 0f, whole.width.toFloat(), whole.height.toFloat()))?.takeIf { it.width >= 1f && it.height >= 1f } ?: return BoardPrint(layer, whole, ground)
    return BoardPrint(layer, IntSize(cut.width.toInt(), cut.height.toInt()), ground, cut.topLeft)
}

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
        val titleHigh = if (lying) (if (low) 84.dp else 150.dp) else min(8.dp * (room * 0.2f / 8.dp).toInt(), 170.dp) // in steps: while the faces of a call give way, not every frame needs a title of its own
        val cut = titleCut(e, if (lying) (wide - 72.dp) * 0.46f else wide - 28.dp, titleHigh)
        val form = formOf(end, wide, room, low, letters, photo)
        EndCanvas(end, e, ms, places, cut, !began, end.knot && form.sides != null && !form.beside, form.sides)
        if (play) EndWords(end, e, ms, places, cut, titleHigh, lying, low, if (lying) lines >= 220.dp else !low, if (lying) (if (lines < 220.dp) 1 else 3) else if (lines < 360.dp) 1 else if (low) 2 else 3)
        if (soon) Box(
            Modifier.fillMaxSize().testTag(if (play) "finale-soon" else "finale").graphicsLayer { alpha = span(ms(), EndPlan.OUT + 280, EndPlan.WHOLE) }.then(if (play) Modifier.clearAndSetSemantics { } else Modifier),
        ) {
            CompositionLocalProvider(paperOf(Night), LocalContentColor provides Night.text, LocalEndHeld provides play, LocalLow provides form.snug) { Stays(end, e, places, cut, form, low, photo, { look(true) }, part) }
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
                        val small = minOf(from.width / photo.size.width, from.height / photo.size.height); val half = Offset(photo.size.width * small / 2, photo.size.height * small / 2)
                        val now = androidx.compose.ui.geometry.lerp(Rect(from.center - half, from.center + half), to, k)
                        drawRoundRect(photo.ground, now.topLeft - Offset(edge / 2, edge / 2), Size(now.width + edge, now.height + edge), CornerRadius(edge))
                        photo.draw(this, now.topLeft, now.width / photo.size.width)
                    },
            )
        }
    }
}

/**
 * How the stage that stays is laid out in its room, [wide] by [room]. The finished [board] is never a stamp: more than half as wide as an upright page, and lying down as high
 * as the page. One or two ribbons stand at its [sides], as high as itself; more of them stand together, over it, or lying down [beside] it.
 */
private class Form(val wide: Dp, val room: Dp, val column: Dp, val beside: Boolean, val board: Dp, val high: Dp, val sides: Sides?, val snug: Boolean) {
    /** Many people and no height for their ribbons over the board: they stand beside it. */
    fun tight(n: Int, letters: Float) = n > 2 && !beside && (room < 480.dp || room < 640.dp && letters >= 1.5f)
}

@Composable
private fun formOf(end: Ending, wide: Dp, room: Dp, low: Boolean, letters: Float, photo: BoardPrint): Form {
    val n = end.lanes.size; val ratio = if (photo.size.width > 0 && photo.size.height > 0) photo.size.width.toFloat() / photo.size.height else 1f
    val beside = wide > room * 1.2f && wide >= 560.dp // two halves are worth it only where each of them can carry a line
    val snug = low || room < 740.dp
    if (!beside) {
        val column = min(wide - 28.dp, 760.dp); val board = wide * if (wide * BOARD / ratio > room * 0.55f) LEAST else BOARD // a high board a little smaller, so that it is whole
        return Form(wide, room, column, false, board, min(board / ratio, board * 1.3f), if (n > 2) null else sidesOf(end, if (n == 1) min(column - board - 10.dp, 96.dp) else (column - board - 16.dp) / 2), snug)
    }
    val half = (wide - 60.dp) / 2; val tall = room - 24.dp
    if (n > 2) { val high = min(tall - 64.dp * letters.coerceIn(1f, 1.5f), half * 0.8f / ratio).coerceAtLeast(120.dp); return Form(wide, room, half, true, high * ratio, high, null, snug) }
    val sides = sidesOf(end, (wide * 0.075f).coerceIn(48.dp, 96.dp)); val high = min(tall - sides.over, (wide * 0.56f - (sides.side + 8.dp) * n) / ratio).coerceAtLeast(100.dp)
    return Form(wide, room, wide - 60.dp - high * ratio - (sides.side + 8.dp) * n, true, high * ratio, high, sides, snug)
}
/** How much of an upright page the finished board is wide. */
private const val BOARD = 0.58f
private const val LEAST = 0.555f

@Composable
private fun Stays(end: Ending, e: Finish, places: Places, cut: TitleCut?, form: Form, low: Boolean, photo: BoardPrint, look: () -> Unit, part: @Composable () -> Unit) {
    val density = LocalDensity.current; val letters = density.fontScale
    val beside = form.beside; val sides = form.sides; val n = end.lanes.size
    val once = n > 1 || e.line != end.lanes[0].words // alone, the number and the word under the ribbon have said it
    val line = once && !form.snug
    val title: @Composable () -> Unit = {
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally) {
            val said = Modifier.clearAndSetSemantics { text = AnnotatedString(e.title); heading(); liveRegion = LiveRegionMode.Polite }
            // As much smaller as the page is: never wider than its column, and no higher than a tenth of the page.
            if (cut != null) {
                val most = form.room * if (beside) 0.2f else 0.115f; val own = with(density) { cut.high.toDp() }; val full = if (beside) (form.wide - 72.dp) * 0.46f else form.wide - 28.dp
                Spacer(said.fillMaxWidth().height(own * minOf(1f, most.coerceIn(40.dp, 104.dp) / own, form.column / full)).at { places.titleB = it })
            } else Whole(e.title, Type.headline.copy(textAlign = TextAlign.Center), said.fillMaxWidth(), CHALK, 0.5f, 2)
            if (line) Whole(e.line, Type.bodySmall.copy(textAlign = TextAlign.Center), Modifier.fillMaxWidth(), CHALK.copy(alpha = 0.9f), 0.7f)
        }
    }
    val placed = end.byPlace.joinToString(". ") { "${it.place}. ${it.name}, ${if (it.left) "left, " else ""}${it.words}" }
    val ribbons = Modifier.testTag("ribbons-stay").clearAndSetSemantics { contentDescription = placed }.at { places.loomB = it }
    val board: @Composable (Modifier, Dp) -> Unit = { m, high -> Board(photo, places, DpSize(form.board, high), look, m) }
    // What must stand below or above the board in the same view: a board higher than it is wide is a little less high for it, and still whole.
    fun high(view: Dp, need: Dp) = minOf(form.high, maxOf(view - need, minOf(form.high, form.board)))
    // On a low page the largest letters give way in the card, so that its one line can be read without moving it.
    val cardLetters = if (form.room < 640.dp) minOf(letters, 1.15f) else letters
    // The ribbons at the sides of the board, as high as itself, their bow and their numbers over it.
    val flanked: @Composable (Dp) -> Unit = { high ->
        Box(Modifier.size(form.board + (sides!!.side + 8.dp) * n, high + sides.over)) { Spacer(Modifier.fillMaxSize().then(ribbons)); board(Modifier.align(if (n == 1) Alignment.BottomStart else Alignment.BottomCenter), high) }
    }
    val feet: @Composable (Color) -> Unit = { ink ->
        // Many people on a very low page: the names alone, since the numbers stand over the ribbons already; what is saved is the board's.
        if (form.tight(n, letters)) CompositionLocalProvider(LocalDensity provides Density(density.density, minOf(letters, 1.3f))) { Feet(end, { EndPlan.WHOLE }, true, false, ink) }
        else if (sides == null) Feet(end, { EndPlan.WHOLE }, low, true, ink) else Corners(end, sides.side, low, ink)
    }
    val told = (if (line || !once) emptyList() else listOf(e.line)) + end.facts
    val card: @Composable (Boolean) -> Unit = { carries -> CompositionLocalProvider(LocalEndPart provides EndPart.KNOT, LocalEndFeet provides if (carries) feet else null, LocalDensity provides Density(density.density, cardLetters), LocalLetters provides cardLetters) { part() } }
    val more: @Composable () -> Unit = { Box { CompositionLocalProvider(LocalEndPart provides EndPart.MORE) { part() } } }
    val way: @Composable () -> Unit = { Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().testTag("way-on"), Arrangement.spacedBy(6.dp)) { CompositionLocalProvider(LocalEndPart provides EndPart.WAY) { part() } } }
    if (beside && sides != null) Row(Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
        flanked(form.high)
        Column(Modifier.weight(1f).fillMaxHeight(), Arrangement.spacedBy(8.dp)) { title(); Moved(null, null, 1, 0, { Box { if (end.knot) card(false) else Feet(end, { EndPlan.WHOLE }, low, true, CHALK) }; Facts(told); more() }, low, Modifier.weight(1f)); way() }
    } else if (beside) Row(Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(20.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight(), Arrangement.spacedBy(6.dp)) { title(); Spacer(Modifier.weight(1f).fillMaxWidth().then(ribbons)); feet(CHALK) }
        Column(Modifier.weight(1f).fillMaxHeight(), Arrangement.spacedBy(8.dp)) { Moved(null, null, 1, -1, { Told(told, (form.column - form.board - 14.dp) / letters >= 110.dp) { board(it, form.high) }; more() }, low, Modifier.weight(1f)); way() }
    } else Column(Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        title()
        if (sides != null) Moved(places, null, 2, 1, { view -> Box(Modifier, Alignment.TopCenter) { flanked(high(view, sides.over + 14.dp + (if (form.snug) 20.dp else 32.dp) + 80.dp * cardLetters)) }; Box { if (end.knot) card(true) else feet(CHALK) }; Facts(told); more() }, low, Modifier.weight(1f).widthIn(max = 760.dp))
        else if (form.tight(n, letters)) Moved(places, null, 2, -1, {
            // No height for the ribbons over the board: they stand beside it, each on its sign, and the names in one row below.
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                board(Modifier, form.high)
                Column(Modifier.weight(1f).height(form.high), Arrangement.spacedBy(4.dp)) {
                    Spacer(Modifier.weight(1f).fillMaxWidth().then(ribbons))
                    Row(Modifier.fillMaxWidth()) { end.lanes.forEach { Box(Modifier.weight(1f), Alignment.Center) { Mark(it.seat, 12.dp) } } }
                }
            }
            Box { feet(CHALK) }; Facts(told); more()
        }, low, Modifier.weight(1f).widthIn(max = 760.dp))
        else Moved(places, { Spacer(Modifier.fillMaxSize().then(ribbons)) }, 2, -1, { view -> Box { feet(CHALK) }; Told(told, (form.column - form.board - 14.dp) / letters >= 124.dp) { board(it, high(view, 140.dp + 46.dp * letters)) }; more() }, low, Modifier.weight(1f).widthIn(max = 760.dp))
        way()
    }
}

/** Signs and names under one or two ribbons at the sides of the board: in the corners below them, with the whole width between them for a long name. */
@Composable
private fun Corners(end: Ending, side: Dp, small: Boolean, ink: Color) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    if (end.lanes.size == 1) Spacer(Modifier.weight(1f))
    end.lanes.forEachIndexed { i, lane ->
        val to = if (i == 0 && end.lanes.size > 1) TextAlign.Start else TextAlign.End
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp), if (to == TextAlign.Start) Alignment.Start else Alignment.End) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp, if (to == TextAlign.Start) Alignment.Start else Alignment.End), Alignment.CenterVertically) {
                val sign: @Composable () -> Unit = { Mark(lane.seat, if (small) 14.dp else 18.dp) }; val name: @Composable () -> Unit = { Whole(lane.name, Type.label, Modifier.weight(1f, fill = false), ink, 0.5f) }
                if (to == TextAlign.Start) { sign(); name() } else { name(); sign() }
            }
            Foot(if (lane.left) "Left" else lane.words, Type.meta, ink.copy(alpha = 0.85f), to = to)
        }
    }
}

/** What the game was made of, in the stage that stays. */
@Composable
private fun Facts(facts: List<String>) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) { facts.forEach { Say(it, Type.bodySmall, Modifier.fillMaxWidth(), CHALK, align = TextAlign.Center) } }

/** What can be moved with a finger where it is higher than its place: the [loom] takes all the height the [rest] leaves, and never less than one can read. The [first] parts of
 *  the rest come before all others and stay whole: the ribbons give way for them, the [card] among them says only its one line where all of it has no room, and the lower edge, which fades where there is more below, never fades over them. */
@Composable
private fun Moved(places: Places?, loom: (@Composable () -> Unit)?, first: Int, card: Int, rest: @Composable (Dp) -> Unit, low: Boolean, modifier: Modifier) = BoxWithConstraints(modifier.fillMaxWidth().at { places?.view = it }) {
    val roll = rememberScrollState(); val view = constraints.maxHeight; val tall = maxHeight; val ends = remember { mutableIntStateOf(0) } // where the parts end that stay whole
    val least = with(LocalDensity.current) { (if (low) maxHeight * 0.42f else 150.dp).coerceIn(92.dp, 150.dp).roundToPx() }
    Box(Modifier.fillMaxSize().drawWithContent {
        drawContent(); val high = 30.dp.toPx()
        if (roll.canScrollBackward) drawRect(Brush.verticalGradient(listOf(DARKNESS, Color.Transparent), 0f, high), Offset.Zero, Size(size.width, high))
    }.verticalScroll(roll)) {
        Layout({ if (loom != null) Box { loom() }; rest(tall) }) { all, room ->
            val gap = 10.dp.roundToPx(); val w = room.maxWidth
            val fade = 22.dp.roundToPx(); var above = 0
            val others = all.drop(if (loom != null) 1 else 0).mapIndexed { i, it ->
                // Never less than its one line needs, also with a long name: that is moved into sight where it has no room.
                val most = if (i == card) maxOf(view - above - fade, (20.dp.toPx() + 92.sp.toPx()).toInt()) else Constraints.Infinity
                it.measure(Constraints(minWidth = w, maxWidth = w, maxHeight = most)).also { p -> if (p.height > 0) above += p.height + gap }
            }
            val used = others.filter { it.height > 0 }.sumOf { it.height + gap }
            // Where not everything fits, the names and the board below them come first; what is told after that can be moved into sight.
            val before = others.take(first).filter { it.height > 0 }.sumOf { it.height + gap }
            val high = if (loom == null) 0 else if (view - used >= least) (view - used).coerceAtMost(460.dp.roundToPx()) else (view - before - fade).coerceIn(92.dp.roundToPx(), maxOf(least, 180.dp.roundToPx()))
            val ribbons = if (loom == null) null else all[0].measure(Constraints.fixed(w, high))
            val total = if (loom == null) (used - gap).coerceAtLeast(0) else high + used
            layout(w, maxOf(total, view)) {
                var y = (view - total).coerceAtLeast(0) / 2; var end = 0
                if (ribbons != null) { ribbons.place(0, y); y += high + gap }
                others.forEachIndexed { i, p -> if (p.height > 0) { p.place(0, y); y += p.height; if (i < first && y <= view + 2.dp.roundToPx()) end = minOf(y, view); y += gap } }
                ends.intValue = end
            }
        }
    }
    val edge = 30.dp; fun faded(px: Float): Float { val free = (view - ends.intValue + roll.value).coerceAtLeast(0); return if (!roll.canScrollForward) 0f else minOf(px, free.toFloat()) }
    Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().layout { m, c -> val p = m.measure(Constraints.fixed(c.maxWidth, faded(edge.toPx()).toInt())); layout(p.width, p.height) { p.place(0, 0) } }.testTag("more-below").drawBehind {
        if (size.height > 0f) drawRect(Brush.verticalGradient(listOf(Color.Transparent, DARKNESS), 0f, size.height))
    })
}

/** The finished board as a photograph. A touch takes it into the hand. */
@Composable
private fun Board(photo: BoardPrint, places: Places, own: DpSize, look: () -> Unit, modifier: Modifier) = Spacer(
    modifier.size(own).at { places.picture = it }.testTag("board-small").clip(Shape.s).background(photo.ground)
        .clickable(onClickLabel = "See it large", onClick = look).clearAndSetSemantics { contentDescription = "The finished board"; onClick("See it large") { look(); true } }
        .drawBehind { if (photo.size.width > 0 && photo.size.height > 0) { val f = minOf(size.width / photo.size.width, size.height / photo.size.height); photo.draw(this, Offset((size.width - photo.size.width * f) / 2, (size.height - photo.size.height * f) / 2), f) } }.border(1.5.dp, CHALK.copy(alpha = 0.55f), Shape.s),
)

/** The finished board and beside it what the game was made of; one below the other where the letters are too large for that. */
@Composable
private fun Told(facts: List<String>, beside: Boolean, board: @Composable (Modifier) -> Unit) {
    // Beside the board stands as much as is as high as the board: rather a line less than a board that is pushed out of sight.
    if (beside) Layout({ Box { board(Modifier) }; facts.forEach { Say(it, Type.bodySmall, Modifier, CHALK) } }) { all, room ->
        val picture = all[0].measure(Constraints()); val gap = 14.dp.roundToPx(); val between = 8.dp.roundToPx(); val w = (room.maxWidth - picture.width - gap).coerceAtLeast(0)
        var high = 0; val said = all.drop(1).map { it.measure(Constraints(minWidth = w, maxWidth = w)) }.takeWhile { p -> val then = high + p.height + if (high > 0) between else 0; (then <= picture.height).also { if (it) high = then } }
        layout(room.maxWidth, picture.height) { picture.place(0, 0); var y = (picture.height - high) / 2; said.forEach { it.place(picture.width + gap, y); y += it.height + between } }
    }
    else { Box(Modifier.fillMaxWidth(), Alignment.TopCenter) { board(Modifier) }; Facts(facts) } // two parts, so that the board alone is what has to be whole
}
