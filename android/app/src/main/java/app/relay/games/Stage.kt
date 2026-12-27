package app.relay.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import app.relay.ui.Dye
import app.relay.ui.Knot
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.Whole
import app.relay.ui.cloth
import app.relay.ui.cord
import app.relay.ui.forText
import app.relay.ui.gameName
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.delay

// The still stage every game stands on. Nothing on it scrolls and nothing changes its place:
// the call strip, the seats, the board, one status line and my controls each have a reserved room,
// and a game fills its rooms without making them grow. On another's turn my controls rest where they are.
//
// The cinema lies over and under the rooms, never between them: each game has its own world behind the stage
// (its ground, light and air), an opening that lifts away like a cloth, the light that walks from seat to seat
// when the turn passes, and a finale that hangs a banner over the table. None of these moves a room.

/** During a call: the live picture of the person with this account, made by the calls builder. Null: no call. */
val LocalSeatVideo = staticCompositionLocalOf<((String, Modifier) -> (@Composable () -> Unit)?)?> { null }

/** During a call: one thin strip at the top of the table (who is in the call, mute, hang up). Null: no call. */
val LocalCallStrip = compositionLocalOf<(@Composable () -> Unit)?> { null }

private val STRIP = 44.dp
/** What stands around the board on a phone held upright, besides the controls: the line of what happens, and the gaps. */
private val AROUND = 72.dp
/** The row of places above it. */
private val PLACES = 50.dp
/** How much higher the places of the seats may be on this stage without taking anything from the board. */
private val LocalRoomy = compositionLocalOf { 0.dp }

/** The controls of a game when they give the board their room, as high as [GameStage] makes them at the normal size of text. */
internal fun slimControls(kind: String): Dp = when (kind) { "ludo" -> 114.dp; "beads", "carrom" -> 52.dp; "words" -> 150.dp; "pairs" -> 54.dp; else -> 56.dp }

/** The column for the turn and the keys beside the board, on a stage of the width [w] that lies down. */
internal fun sideColumn(w: Dp): Dp = if (w >= 900.dp) 400.dp else 320.dp

/** How high the banner of the finale hangs into the stage: its cords and its cloth, grown with large text. */
internal fun bannerHigh(fs: Float, low: Boolean = false): Dp = cordsHigh(low) + (if (low) 92.dp else 126.dp) * fs
private fun cordsHigh(low: Boolean) = if (low) 10.dp else 22.dp
/** An upright stage so low that the cards of the end would hide the board between them (a phone up to about 360 x 740 dp): there they take their small form. */
internal fun lowStage(w: Dp, h: Dp) = w <= h * 1.3f && h < 660.dp
internal val LocalLow = compositionLocalOf { false }
/** See [GameStage], tight. */
internal val LocalTight = compositionLocalOf { false }

/**
 * The cards of the finale lie over the board. A board that wants to be seen whole in the end
 * becomes [share] of its size and moves its middle by [x] and [y]: then it lies free between them.
 */
internal data class Clear(val share: Float, val x: Dp, val y: Dp)
internal val LocalClear = compositionLocalOf<Clear?> { null }
/** Beside the keys only the banner hangs over it. On a stage of [w] by [h]: a board of the size [side] whose top is at [top] and whose middle is at [middle]. */
internal fun underBanner(w: Dp, h: Dp, side: Dp, top: Dp, middle: Dp, fs: Float): Clear? {
    val free = maxOf(top + side - bannerHigh(fs) - 8.dp, side * 0.4f)
    if (free >= side) return null
    val banner = if (w > h * 1.3f) 12.dp + min(520.dp, (w - 40.dp) / 2) / 2 else middle
    return Clear(free / side, maxOf(banner, free / 2 + 8.dp) - middle, (side - free) / 2)
}
/** Upright the banner hangs above it and the result rises from below: only what lies between [from] and [to] is free. Null: it lies free already, or there is no place worth it. */
internal fun betweenCards(side: Dp, top: Dp, from: Dp, to: Dp): Clear? {
    val free = min(to - from, side)
    if (top >= from && top + side <= to || free < side * 0.4f) return null
    val middle = top + side / 2
    return Clear(free / side, 0.dp, minOf(maxOf(middle, from + free / 2), to - free / 2) - middle)
}

/** The [board] of a finished game beside or between the cards of the end: where [clear] says so it becomes smaller and moves, and lies whole. */
@Composable
private fun GivesWay(clear: Clear?, board: @Composable () -> Unit) {
    val move = tween<Float>(if (Ui.still) 0 else 620)
    val share by animateFloatAsState(clear?.share ?: 1f, move, label = "the board gives way")
    val down by animateFloatAsState(clear?.y?.value ?: 0f, move, label = "up or down")
    val over by animateFloatAsState(clear?.x?.value ?: 0f, move, label = "to the side")
    Box(Modifier.fillMaxSize().graphicsLayer { scaleX = share; scaleY = share; translationX = over.dp.toPx(); translationY = down.dp.toPx() }.testTag("lying")) { board() }
}

/** The board a phone of the width [w] should show; the height the whole stage needs for it, with [others] playing who are not in the call. */
internal fun boardWish(kind: String, w: Dp): Dp = min(w - 16.dp, 640.dp) * (if (kind == "ludo" || kind == "beads" || kind == "carrom" || kind == "boxes") 1f else 0.95f)
internal fun stageWish(kind: String, w: Dp, fs: Float, others: Boolean): Dp { val f = fs.coerceIn(1f, 1.5f); return boardWish(kind, w) + slimControls(kind) * f + AROUND * f + if (others) PLACES * f + 4.dp else 0.dp }

/** One person in the room of a call at the table: their seat (-1: in the call but not seated), name, score line, turn and win. [waiting]: not begun, the line only says who is host and who a guest. */
@androidx.compose.runtime.Immutable
class RoomCard(val account: String, val seat: Int, val name: String, val note: String, val active: Boolean, val won: Boolean = false, val waiting: Boolean = false, val points: Points? = null, val leads: Boolean = false)

/**
 * During a call the table is a room with everybody in the call in it: their live pictures (or faces with a ring that moves
 * with the voice) stay above the table, or beside it on a wide screen, from the lobby to the end of the game. Given by the
 * calls builder; null: no call. [accounts]: who is in the call, me too. [grown]: the account whose picture was touched to see
 * it large. [room] draws the room in the place the page gives it ([wide]: a column beside the table).
 */
class CallRoomUi(
    val accounts: Set<String>,
    val grown: androidx.compose.runtime.MutableState<String?>,
    val room: @Composable (cards: List<RoomCard>, wide: Boolean, modifier: Modifier) -> Unit,
    /** Whether the phone of this account in the call shows this table now (it said so to the call). */
    val atTable: (String) -> Boolean = { false },
)

val LocalCallRoom = compositionLocalOf<CallRoomUi?> { null }

/** The seats of a game tell the page what the room says of each person (score, turn); the page gives where to tell it. */
val LocalRoomCards = compositionLocalOf<androidx.compose.runtime.MutableState<List<SeatChip>>?> { null }

/** Tells the page's room the seats as the game shows them, once each time they change. */
@Composable
private fun Publish(list: List<SeatChip>) {
    val to = LocalRoomCards.current ?: return
    androidx.compose.runtime.SideEffect {
        fun k(x: List<SeatChip>) = x.map { "${it.seat}|${it.name}|${it.note}|${it.active}|${it.points?.now}|${it.points?.near}" }
        if (k(to.value) != k(list)) to.value = list
    }
}

/** The seats whose person is not in the room of the call (somebody played by the app, or not in the call): they keep their places. */
@Composable
private fun outsideRoom(seats: List<Int>, accounts: List<String>): List<Int> {
    val room = LocalCallRoom.current ?: return seats
    return seats.filter { accounts.getOrElse(it) { "" } !in room.accounts }
}

/** A seat's face: the live picture in a call, else the seat's mark on its colour. */
@Composable
fun SeatFace(account: String, modifier: Modifier, seat: Int = -1) {
    val video = LocalSeatVideo.current?.invoke(account, modifier)
    if (video != null) { video(); return }
    Box(modifier.clip(CircleShape).background(Ui.c.surface2), Alignment.Center) { if (seat >= 0) Mark(seat, 16.dp) }
}

/**
 * During a call, for tables without a row of places (Shades, Hushword): the faces of everybody at the table in one band,
 * large enough to see a reaction; the one whose turn it is wears their colour. Nothing outside a call.
 */
@Composable
fun CallFaces(accounts: List<String>, all: List<Int>, turn: Int, me: Int, names: List<String> = emptyList()) {
    Publish(all.map { SeatChip(it, nameAt(names, it), "", it == turn) })
    val seats = outsideRoom(all, accounts)
    if (LocalSeatVideo.current == null || seats.isEmpty()) return
    val fs = LocalDensity.current.fontScale.coerceIn(1f, 1.4f)
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("call-faces")) {
        val n = seats.size
        val big = minOf(84.dp, (maxWidth - 10.dp * (n - 1)) / (n - 0.25f))
        Row(Modifier.fillMaxWidth().height(big + 6.dp * fs), Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            seats.forEach { s ->
                // my own picture a little smaller: the others' faces are the ones to watch
                val d = if (s == me) big * 0.75f else big
                val lit = s == turn
                Box(Modifier.size(d + 6.dp).then(if (lit) Modifier.border(3.dp, seatColor(s), CircleShape) else Modifier), Alignment.Center) {
                    SeatFace(accounts.getOrElse(s) { "" }, Modifier.size(d), s)
                    Box(Modifier.align(Alignment.BottomEnd).size(20.dp).clip(CircleShape).background(Color.White), Alignment.Center) { Mark(s, 13.dp) }
                }
            }
        }
    }
}

/**
 * Everybody at the table in equal places; the one whose turn it is is lit. Fixed height for the whole game.
 * When names would not fit in one row (four players, or large text) the places stand in two rows of two.
 * The handover: a bead of light runs along a thread from the seat that played to the seat that plays next.
 */
@Composable
fun SeatRow(all: List<SeatChip>, accounts: List<String>, reel: Reel? = null, modifier: Modifier = Modifier, high: Boolean = false) {
    Publish(all)
    val tallies = all.map { p -> p.points?.let { tallyOf(p.seat, it, seatColor(p.seat)) } }
    // In a call the room above the table carries the faces, names and scores of everybody in it; the rest keep their places here.
    val out = outsideRoom(all.map { it.seat }, accounts)
    val list = all.filter { it.seat in out }
    if (list.isEmpty()) return
    val tally = list.map { p -> tallies[all.indexOf(p)] }
    val leads = leader(all.map { it.seat to it.points })
    val most = all.maxOf { it.points?.now ?: 0 }
    val gold = goldNow
    // The leader's sign goes from one place to the next; the first time it is simply there.
    val still = Ui.still
    val round = LocalReel.current?.act?.id
    val sign = remember(round) { Sash(leads) }
    LaunchedEffect(sign, leads) { sign.goes(leads, still) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val c = Ui.c
    val fs = LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
    val large = LocalDensity.current.fontScale > 1.6f // the seats grow no more, the letters do
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val n = list.size.coerceAtLeast(1)
        val gap = 6.dp
        val each = (maxWidth - gap * (n - 1)) / n
        val two = n >= 3 && each < 118.dp * fs
        val cols = if (two) (if (n > 4 && !high) 3 else 2) else n // five and six stand in two lines, or in three where there is height for them
        // In a call the places become windows: the faces large enough to see a reaction, for the whole call.
        val call = LocalSeatVideo.current != null
        val face = if (call) (if (two) 48.dp else minOf(76.dp, each * 0.46f)) else if (two) 24.dp else 30.dp
        // Where height is scarce the place is as high as its two lines, and no higher.
        val high = if (scarce) maxOf(if (two) 40.dp else 48.dp, seatHigh + 5.dp) else maxOf((if (two) 40.dp else 48.dp) * fs + (if (two && cols > 2 && fs >= 1.3f) 5.dp else 0.dp), seatHigh) // the note stays above the light of the turn, with the largest letters too
        // Where the stage has height to spare, and the board keeps all of its own, the places are taller, for a number one can read from across the room.
        val more = LocalRoomy.current
        val spare = more > 0.dp && !call && !two && list.any { it.points != null && it.points.stuff != Stuff.LETTER && it.points.stuff != Stuff.PAIR }
        val h = if (call) maxOf(face + 10.dp, high) else if (spare) high + more else high
        val wish = if (spare) (if (more > 20.dp) 42.dp else 34.dp) else if (two && cols > 2) 19.dp else 25.dp * (if (each >= 170.dp || two && maxWidth >= 360.dp) fs.coerceAtMost(1.3f) else 1f)
        // The name comes first. Where it has no room beside the face and the number, the number becomes a little smaller; then the sign of the seat stands small
        // under the name instead of the face; then the number goes on becoming smaller.
        val ruler = rememberTextMeasurer(8); val density = LocalDensity.current; val probe = digitsOf(20.dp)
        val name = remember(list.map { it.name }, density) {
            fun wide(s: String) = with(density) { (ruler.measure(s, Type.labelSmall.forText(s).let { it.copy(fontSize = it.fontSize * if (density.fontScale > 1.5f) 0.52f else 0.62f) }, softWrap = false, maxLines = 1, density = density).size.width + 3).toDp() }
            minOf(list.maxOf { wide(it.name) }, wide("Computer 44"))
        }
        val digits = list.maxOf { it.points?.let { p -> places(p) } ?: 0 }
        val inner = (maxWidth - gap * (cols - 1)) / cols - 12.dp
        fun fits(f: Dp, d: Dp) = inner - (if (f > 0.dp) f + 6.dp else 0.dp) - (if (digits > 0) d * (digits * probe.step / probe.high) + 6.dp else 0.dp) >= name
        val slim = digits > 0 && (narrow(two, cols) || !fits(face, wish * 0.84f))
        val digit = listOf(1f, 0.92f, 0.84f, 0.76f, 0.68f).map { wish * it }.let { all -> all.firstOrNull { fits(if (slim) 0.dp else face, it) } ?: all.last() }
        val colors = list.map { seatColor(it.seat) }
        val seats = list.map { it.seat }
        Column(
            Modifier.fillMaxWidth().drawWithCache {
                // The way of the light for the act on screen: worked out once per act, drawn every frame of the handover.
                val pace = reel?.pace
                val gapPx = gap.toPx(); val hPx = h.toPx()
                val w = (size.width - gapPx * (cols - 1)) / cols
                fun foot(i: Int) = Offset((i % cols) * (w + gapPx) + w / 2, (i / cols) * (hPx + gapPx) + hPx - 2.dp.toPx())
                val to = if (pace != null && pace.handAt >= 0) seats.indexOf(pace.handTo) else -1
                val from = if (pace != null && pace.handAt >= 0) seats.indexOf(pace.handFrom) else -1
                val a = if (from >= 0) foot(from) else Offset.Unspecified
                val b = if (to >= 0) foot(to) else Offset.Unspecified
                val lift = if (from >= 0 && to >= 0 && from / cols == to / cols) -10.dp.toPx() else 0f
                val ctrl = if (a.isSpecified && b.isSpecified) Offset((a.x + b.x) / 2, (a.y + b.y) / 2 + lift + 14.dp.toPx()) else Offset.Zero
                val way = Path().apply { if (a.isSpecified && b.isSpecified) { moveTo(a.x, a.y); quadraticTo(ctrl.x, ctrl.y, b.x, b.y) } }
                val color = if (to >= 0) colors[to] else c.ink
                val faint = Stroke(1.2f.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx())))
                val r = 4.dp.toPx()
                fun top(seat: Int) = seats.indexOf(seat).let { i -> if (i < 0) null else Offset((i % cols) * (w + gapPx) + (if (slim) w - 6.dp.toPx() - digit.toPx() * digits * probe.step / probe.high / 2 else (6.dp + face / 2).toPx()), (i / cols) * (hPx + gapPx) + (if (slim) 5.dp.toPx() else (hPx - face.toPx()) / 2 - 1.dp.toPx())) }
                val told = tally.mapIndexed { i, t -> t?.takeIf { it.gain != 0 }?.let { glyphs(context, (if (it.gain > 0) "+" else "-") + kotlin.math.abs(it.gain), 15.dp.toPx()).let { s -> s.getBounds().width to gainCut(s, if ((it.gain < 0) == (list[i].points?.less == true)) gold else c.danger, c.surface, 15.dp.toPx()) } } }
                onDrawWithContent {
                    drawContent()
                    // The leader's sign on the face, or on the number where there is no face, and on its way when the lead changes hands.
                    val k = sign.x.value; val a0 = top(sign.from); val b0 = top(sign.to); val size0 = 7.5f.dp.toPx()
                    if (k >= 1f || a0 == null) { if (b0 != null) crown(b0, size0, gold, c.surface, if (a0 == null) k else 1f) }
                    else if (b0 == null) crown(a0, size0, gold, c.surface, 1f - k)
                    else { val e = inOut(k); val high0 = sin(PI.toFloat() * k); crown(a0 + (b0 - a0) * e + Offset(0f, -high0 * 16.dp.toPx()), size0 * (1f + 0.9f * high0), gold, c.surface, 1f) }
                    // "+10" lifts off beside the number it was added to and stays in its own place: above it stands the name of the page.
                    told.forEachIndexed { i, cut ->
                        val t = tally[i]; val p = list[i].points
                        if (cut != null && t != null && p != null) lifted(cut.second, Offset((i % cols) * (w + gapPx) + w - 12.dp.toPx() - digit.toPx() * digits * probe.step / probe.high - cut.first / 2, (i / cols) * (hPx + gapPx) + if (t.gain > 0) hPx else 0f), t.lit.value, t.gain > 0, 15.dp.toPx())
                    }
                    val ms = reel?.ms ?: REST
                    if (ms == REST || pace == null || pace.handAt < 0 || !a.isSpecified || !b.isSpecified) return@onDrawWithContent
                    val x = span(ms, pace.handAt, pace.handAt + HANDOVER)
                    if (x <= 0f || x >= 1f) return@onDrawWithContent
                    drawPath(way, color.copy(alpha = 0.45f * sin(PI.toFloat() * x)), style = faint)
                    val e = inOut(x)
                    // The bead of light and its tail: a few drops along the curve behind it.
                    for (k in 5 downTo 0) {
                        val u = (e - k * 0.045f).coerceIn(0f, 1f)
                        val q = 1 - u
                        val p = Offset(q * q * a.x + 2 * q * u * ctrl.x + u * u * b.x, q * q * a.y + 2 * q * u * ctrl.y + u * u * b.y)
                        val fade = (1f - k / 6f) * (1f - span(ms, pace.handAt + HANDOVER - 90, pace.handAt + HANDOVER))
                        if (k == 0) drawCircle(color.copy(alpha = 0.25f * fade), r * 3.2f, p)
                        drawCircle(if (k == 0) Color.White.copy(alpha = 0.9f * fade) else color.copy(alpha = 0.6f * fade), r * (1f - k * 0.12f), p)
                    }
                }
            },
            Arrangement.spacedBy(gap),
        ) {
            list.chunked(cols).forEach { line ->
                Row(Modifier.fillMaxWidth().height(h), Arrangement.spacedBy(gap), Alignment.CenterVertically) {
                    line.forEach { p -> Chip(p, accounts, reel, face, Modifier.weight(1f), two && (cols > 2 || fs >= 1.3f), two && cols == 2 && large, tally[list.indexOf(p)], digit, most, leads == p.seat, slim) }
                    repeat(cols - line.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun Chip(p: SeatChip, accounts: List<String>, reel: Reel?, face: Dp, modifier: Modifier, narrow: Boolean, close: Boolean, tally: LiveScore? = null, digit: Dp = 25.dp, most: Int = 0, leads: Boolean = false, slim: Boolean = false) {
    val c = Ui.c
    val color = seatColor(p.seat)
    // Away: the person has left the table's screen; their place stays, dimmed, and lives again when they come back.
    val away = isAway(p.seat)
    val burn = LocalBurn.current
    val flights = LocalFlights.current
    val gold = goldNow
    val shine = glowNow
    // The gold comes with the number, not before it.
    val near by remember(tally, p.points?.near, p.points?.now) { derivedStateOf { p.points?.near == true && tally?.value?.value == p.points.now.toFloat() } }
    Row(
        modifier.fillMaxHeight().graphicsLayer {
            alpha = if (away) 0.5f else 1f
        }.then(if (p.active) Modifier.beats(burn) else Modifier).clip(Shape.s) // the last seconds beat in the seat too
            .background(c.surface)
            .drawBehind {
                // One step before the victory the place lies in gold: it stands still, and says so all the same.
                if (near) drawRect(Brush.horizontalGradient(listOf(shine.copy(alpha = 0.10f), shine.copy(alpha = 0.45f))))
                // What has just arrived lights the whole place for a moment.
                val lit = tally?.lit?.value ?: 1f
                if (lit < 1f && tally != null) drawRect((if ((tally.gain < 0) == p.points?.less) shine else c.danger).copy(alpha = 0.6f * (1f - lit) * (1f - lit)))
                // The seat catches the light as the bead of the handover arrives, and the one before lets it go.
                val ms = reel?.ms ?: REST
                val hand = reel?.pace
                var glow = if (p.active) 1f else 0f
                if (hand != null && ms != REST && hand.handAt >= 0 && ms >= hand.handAt) {
                    val x = span(ms, hand.handAt, hand.handAt + HANDOVER)
                    val y = span(ms, hand.handAt + HANDOVER * 11 / 20, hand.handAt + HANDOVER)
                    glow = if (hand.handTo == p.seat) out3(y) else if (p.active || hand.handFrom == p.seat) 1f - x else 0f
                    if (hand.handTo == p.seat && y > 0f && y < 1f) drawCircle(color.copy(alpha = 0.3f * (1f - y)), size.width * (0.2f + 0.8f * out3(y)), Offset(size.width / 2, size.height))
                }
                if (p.active && burn != null && burn.hot) glow = maxOf(glow, 1f + 2.2f * burn.beat() * burn.own)
                if (glow > 0f) {
                    drawRoundRect(color.copy(alpha = 0.16f * glow), Offset.Zero, size, CornerRadius(12.dp.toPx()))
                    drawRoundRect(color.copy(alpha = minOf(1f, glow)), Offset(2.dp.toPx(), size.height - 4.dp.toPx()), Size((size.width - 4.dp.toPx()) * minOf(1f, glow), 2.5.dp.toPx()), CornerRadius(2.dp.toPx()))
                }
            }
            .border(if (near) 1.5f.dp else 1.dp, if (near) gold else if (p.active) color else c.line, Shape.s).padding(horizontal = 6.dp)
            .semantics(mergeDescendants = true) { contentDescription = "${p.name}, ${shapeNames[p.seat % 6]}" + (if (p.note.isNotEmpty()) ", ${p.note}" else "") + (if (leads) ", leads" else "") + if (p.active) ", playing now" else "" },
        Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
    ) {
        if (!slim || tally == null) SeatFace(accounts.getOrElse(p.seat) { "" }, Modifier.size(face), p.seat)
        // With the largest letters in a low seat the two lines stand closer: the tails of the lower one lay on the edge.
        Column(Modifier.weight(1f), Arrangement.spacedBy(if (close) (-6).dp else 0.dp)) {
            // Smaller rather than cut; where even that is not enough the end stays: "Computer 4" and "Computer 5" must not look the same.
            Whole(p.name, Type.labelSmall, least = if (LocalDensity.current.fontScale > 1.5f) 0.5f else 0.6f, dots = if (narrow) TextOverflow.MiddleEllipsis else TextOverflow.Ellipsis)
            val pts = p.points
            val both = pts != null && !slim && p.rest != p.note && LocalDensity.current.fontScale <= 1.3f // "owes 1" stands beside the way to the goal; "Left" stands alone, and so does everything in large letters
            if (pts == null || tally == null || p.rest.isNotEmpty() && !both) Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (slim && tally != null) Mark(p.seat, 12.dp)
                Whole(p.rest.ifEmpty { " " }, Type.meta, color = c.text2, least = if (LocalDensity.current.fontScale > 1.3f) 0.5f else 0.92f)
            }
            else Row(Modifier.fillMaxWidth().heightIn(min = lineHigh(Type.meta)), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                if (slim) Mark(p.seat, 12.dp)
                ScoreWay(pts, tally, most, color, Modifier.weight(1f).height(if (digit > 30.dp) 13.dp else 10.dp))
                if (p.rest.isNotEmpty()) Whole(p.rest, Type.meta, color = c.text2, least = 0.92f)
            }
        }
        if (p.points != null && tally != null) ScoreNumber(p.points, tally, color, digit, Modifier.onGloballyPositioned { flights?.posts?.put(p.seat, it) })
    }
}

/** Three places side by side leave no room for a face beside the number: the sign of the seat stands small under the name. */
private fun narrow(two: Boolean, cols: Int) = two && cols > 2

/** Where the leader's sign is: on its way [from] one seat [to] another while [x] is below 1. -1: nobody leads. */
private class Sash(start: Int) {
    var from by mutableStateOf(-1); var to by mutableStateOf(start)
    val x = androidx.compose.animation.core.Animatable(1f)
    suspend fun goes(seat: Int, still: Boolean) {
        if (seat == to) { x.snapTo(1f); return }
        if (still) { from = -1; to = seat; x.snapTo(1f); return }
        kotlinx.coroutines.delay(FLIGHT.toLong()) // the number that decides it arrives first
        x.snapTo(0f); from = to; to = seat
        x.animateTo(1f, tween(620))
    }
}

/** How high one line of [s] is. Large sizes grow less than small ones, but a line stays as high as its letters ask for. */
@Composable
internal fun lineHigh(s: TextStyle): Dp = with(LocalDensity.current) { maxOf(s.lineHeight.toDp(), s.fontSize.toDp() * (s.lineHeight.value / s.fontSize.value)) }

/** A low phone held upright, large letters, and the faces of a call above the table: there every bit of height is the board's. */
internal val scarce: Boolean @Composable get() = LocalTight.current || LocalCallRoom.current != null && LocalDensity.current.fontScale >= 1.3f && LocalConfiguration.current.let { it.screenHeightDp < 700 && it.screenHeightDp > it.screenWidthDp }

/** What a seat needs for its name and the line under it, with the letters of this phone. */
internal val seatHigh: Dp @Composable get() = lineHigh(Type.labelSmall) + lineHigh(Type.meta) + 7.dp

/** The room of [StatusLine]. Where height is scarce its words are smaller, never smaller than in the usual size of text. */
internal val statusHigh: Dp @Composable get() = (lineHigh(Type.bodySmall) * 2 + 4.dp).let { if (scarce) minOf(it, 48.dp) else it }

/** The column beside a board with keys: how high a row of [keys] is, whether the [offer] to call has room above them, and how high the line of [news] is. */
internal class SideKeys(val keys: Dp, val offer: Boolean, val news: Dp)

/** A key lower than this is hard to hit; the news gives it room before that. */
private val HANDY = 34.dp

/**
 * On a phone that lies down the keys stand beside the board, and under Android's bars, the title and the line of news hardly 200 dp are left:
 * how high each of three rows of keys can be there, [most] at the best, and whether the offer to call has room above them. [rest]: what else
 * stands in that column, with its gaps. [news]: the room of the [StatusLine], 0 without one; two lines of the largest text would take a third
 * of all there is, so it gives way until the keys can be hit: its words are then smaller, never smaller than in the usual size of text.
 */
@Composable
internal fun sideKeys(high: Dp, rest: Dp, news: Dp, most: Dp): SideKeys {
    val keyGaps = 12.dp
    val column = high - WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() - 16.dp - 8.dp - keyGaps - rest - if (news > 0.dp) 8.dp else 0.dp // the edges of the page and the gaps between what stands there
    val offered = if (LocalCallStrip.current != null) (column - news - STRIP - 8.dp) / 3 else (column - news) / 3
    val keeps = LocalCallStrip.current == null || offered >= min(HANDY, most)
    if (keeps && offered >= min(HANDY, most)) return SideKeys(offered.coerceAtMost(most), true, news)
    val line = if (news > 0.dp) (column - min(HANDY, most) * 3).coerceIn(min(news, 46.dp), news) else 0.dp // 46: two lines of the usual size
    return SideKeys(((column - line) / 3).coerceIn(27.dp, most), keeps, line)
}

/** One line of what is happening, in a room for two lines that never grows. */
@Composable
fun StatusLine(text: String, modifier: Modifier = Modifier, color: Color = Ui.c.text2) {
    val h = statusHigh
    val fs = LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
    val now = LocalTurnClock.current
    val burn = LocalBurn.current
    androidx.compose.runtime.DisposableEffect(burn) { onDispose { burn?.spots?.let { it.remove(StageSpot.NEWS); it.remove(StageSpot.WORDS); it.remove(StageSpot.CLOCK) } } }
    Box(modifier.fillMaxWidth().height(h).testTag("status").spot(burn, StageSpot.NEWS), Alignment.Center) {
        // The words keep room at both sides for the turn clock's seconds, so they stand in the same place with a clock or without.
        Whole(text, Type.bodySmall.copy(textAlign = TextAlign.Center), Modifier.padding(horizontal = CLOCK_SIDE * fs).spot(burn, StageSpot.WORDS).semantics { liveRegion = LiveRegionMode.Polite }, color, if (scarce) 0.5f else 0.6f, 2)
        val each = LocalTurnSeconds.current
        if (now != null && now.total > 0) TurnClock(now, LocalStageKind.current, Modifier.matchParentSize())
        else if (each > 0) RestingClock(each, Modifier.align(Alignment.CenterEnd).height(h))
        CheerKey(Modifier.align(Alignment.CenterStart).size(CLOCK_SIDE * fs, h))
    }
}

/** How the game ended for the one holding the phone. */
enum class Mood { WIN, LOSS, DRAW }

/** The finale: [mood], the dyes of the winner (or of the two who drew), the big words and one line under them. */
class Finish(val mood: Mood, val dye: Dye, val other: Dye, val title: String, val line: String)

/** The ending of a finished game, worked out from the service's result. */
@Composable
fun finishOf(kind: String, result: kotlinx.serialization.json.JsonObject?, names: List<String>, me: Int, win: String): Finish? {
    if (result == null) return null
    val won = if ("winners" in result) result.ints("winners") else listOf(result.int("winner")).filter { it >= 0 }
    val title = outcome(kind, result, names)
    val ranks = result.ints("ranks")
    return when {
        won.isEmpty() -> Finish(Mood.DRAW, seatDye(ranks.getOrElse(0) { 0 }), seatDye(ranks.getOrElse(1) { 1 }), title, when (kind) { "words" -> "The word kept its secret."; FOUR -> "The words kept their secret."; else -> "Even, this time." })
        me in won -> Finish(Mood.WIN, seatDye(me), seatDye(won.firstOrNull { it != me } ?: me), title, win)
        else -> Finish(Mood.LOSS, seatDye(won.first()), seatDye(won.first()), title, if (me >= 0) "Well played." else win)
    }
}

/**
 * The stage. [controls] get [controlsHeight] (grown with large text) at the bottom, in the thumb's reach;
 * the board takes all the rest. Where that would not leave it the width of the phone, and always in a call, the controls are the slim ones
 * ([slimHeight], and they are told so): the board comes first. Wide screens put the board on the left and seats, status and controls beside it.
 * [over] lies on top of the board: it never pushes anything.
 * [kind] chooses the world behind the table; [opening] (the table's id while it is fresh) plays the opening once;
 * [ending] hangs the finale over the whole stage once [ready] (the board's own last act has played), with [header]
 * (the page's result card, where the score between two people turns over) rising under it.
 */
@Composable
fun GameStage(
    seats: (@Composable () -> Unit)?,
    board: @Composable () -> Unit,
    status: (@Composable () -> Unit)?,
    controls: @Composable (slim: Boolean) -> Unit,
    controlsHeight: Dp,
    slimHeight: Dp = controlsHeight,
    over: @Composable () -> Unit = {},
    square: Boolean = true,
    least: Dp = 0.dp, // the controls stand beside the board only where so much of the width stays for it
    light: Color = Color.Unspecified,
    kind: String = "",
    opening: Any? = null,
    cast: List<Pair<Int, String>> = emptyList(),
    ending: Finish? = null,
    ready: Boolean = true,
    givesWay: Boolean = false, // the finished board moves out from under the cards of the end by itself
    stacked: Boolean = false, // upright, the controls stay under the board also on a tablet: for a board that is higher than wide, and for one that is larger so
    tight: Boolean = false, // a low phone with large letters: every line around the board is as low as it can be read
    closing: Boolean = false, // the page of the end tells everything itself: the places step back everywhere, and its cards stand together in the middle
    header: @Composable () -> Unit = {},
) = Box(Modifier.fillMaxSize()) { val burn = remember { Burn() }; val flights = remember { Flights() }; CompositionLocalProvider(LocalBurn provides burn, LocalFlights provides flights, LocalStageLight provides light, LocalStageKind provides kind, LocalTight provides tight, LocalMyCheer provides remember { mutableStateOf<Sign?>(null) }) {
    // The last seconds of a turn: one clock for the ring, the thread round the board, the light of the room and the seat.
    KeepTime(burn)
    LocalBeat.current?.let { faces -> androidx.compose.runtime.SideEffect { if (faces.value !== burn) faces.value = burn } }
    val fire = if (light.isSpecified && light != Ui.c.text2) light else gameDye(kind).solid
    var beside by remember { mutableStateOf(false) }
    // When the result is there, the board's last words and its keys step back: else they shine through between its cards.
    // The end is a scene of its own, for whoever has seen the game run on this page. A table opened later is there as it ended.
    val story = LocalEnding.current
    val ran = remember { booleanArrayOf(false) }
    if (ending == null) ran[0] = true
    val calm = Ui.still
    var past by remember(ending != null) { mutableStateOf(!ran[0] || calm || story == null) }
    val ended = ending != null && ready && past
    val seen by animateFloatAsState(if (ended) 0f else 1f, tween(if (Ui.still || !ended) 0 else 240), label = "step back")
    val back = Modifier.graphicsLayer { alpha = seen }.then(if (ended) Modifier.clearAndSetSemantics { } else Modifier)
    // The end is told on a stage of its own that stays; the finished board lies there small, drawn from what is recorded here.
    val told = ending != null && ready && story != null
    val film = androidx.compose.ui.graphics.rememberGraphicsLayer().also { it.compositingStrategy = androidx.compose.ui.graphics.layer.CompositingStrategy.Offscreen } // a picture that is made smaller, not the whole drawing of the board anew at each size
    var boardIs by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val filmed = if (!told) Modifier else Modifier.onSizeChanged { boardIs = it }.drawWithContent { film.record { this@drawWithContent.drawContent() }; drawLayer(film) }
    // Where the board lies, and how high the result of the finale is, in pixels: a board that wants to be seen whole goes by it.
    var stageAt by remember { mutableFloatStateOf(0f) }
    var boardAt by remember { mutableFloatStateOf(0f) }
    var card by remember { mutableIntStateOf(0) }
    BoxWithConstraints(Modifier.fillMaxSize().testTag("stage").onGloballyPositioned { stageAt = it.positionInRoot().y }.spot(burn, StageSpot.STAGE).then(if (light.isSpecified || kind.isNotEmpty()) Modifier.world(kind, light) else Modifier).roomGlow(burn, fire)
        // "Time!" strikes the board, and that is felt: everything on the table gives a little. Only the drawing moves, no place and no touch.
        .drawWithContent { val j = burn.jolt; if (j == 0f) drawContent() else translate(top = j.dp.toPx()) { this@drawWithContent.drawContent() } }.graphicsLayer { }) {
        val strip = LocalCallStrip.current
        val fs = LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
        val inCall = LocalCallRoom.current != null
        // Upright, the banner of the end hangs over the seats and the offer to talk: half of them looked out above it. The faces of a call stay.
        val away = if (inCall && story == null) Modifier else back
        val sideWidth = sideColumn(maxWidth)
        // What an upright board cannot have: the line that offers a call, and Android's bar at the foot.
        val taken = (if (strip != null) STRIP + 6.dp else 0.dp) + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        // Beside the board only where that makes it larger: a low place (under a large face, in half a screen) is not a wide screen yet.
        // Under the faces of a call an upright tablet has no height for a column beside a large board: the keys go below where that makes the board larger.
        val below = inCall && square && maxHeight >= maxWidth * 0.8f && min(min(maxWidth - 16.dp, 640.dp), maxHeight - slimHeight * fs - AROUND * fs - taken) > min(maxWidth - sideWidth - 28.dp, maxHeight - 16.dp)
        val wide = maxWidth >= 720.dp && !below && (!stacked || maxWidth > maxHeight) || maxWidth > maxHeight && maxWidth - sideWidth - 28.dp >= least && min(maxWidth - sideWidth - 28.dp, maxHeight - 16.dp) > maxHeight - slimHeight * fs - AROUND * fs - taken
        SideEffect { beside = wide; if (strip == null) burn.spots.remove(StageSpot.OFFER); if (seats == null) burn.spots.remove(StageSpot.SEATS) }
        val slim = inCall || if (wide) maxHeight < 420.dp else maxHeight - controlsHeight * fs - AROUND * fs - PLACES * fs - taken < min(maxWidth - 16.dp, 640.dp) * 0.94f
        val across = maxWidth; val high = maxHeight
        val ctl = (if (slim) slimHeight else controlsHeight) * fs + if (wide && !slim && maxHeight >= 600.dp) 48.dp else 0.dp // a tall side column gives the words more room
        val rest = if (wide) maxHeight - ctl - AROUND * fs - PLACES * fs - 120.dp else maxHeight - ctl - AROUND * fs - PLACES * fs - taken - min(maxWidth - 16.dp, 640.dp)
        val roomy = if (inCall) 0.dp else if (min(maxWidth, maxHeight) >= 600.dp && rest >= 24.dp) 24.dp else if (!wide && rest >= 14.dp) 14.dp else 0.dp
        if (wide) Row(Modifier.fillMaxSize().navigationBarsPadding().padding(8.dp), Arrangement.spacedBy(12.dp)) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight(), Alignment.Center) {
                val side = if (square) min(maxWidth, maxHeight) else maxWidth
                val under = if (square) underBanner(across, high, side, 8.dp + (maxHeight - side) / 2, 8.dp + maxWidth / 2, fs) else null
                val foot = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp
                // On its side the banner hangs over the left half and the result stands in the right one: the board goes under the banner. An upright tablet has both cards in the middle.
                val clear = if (!ended || across > high * 1.3f) under else if (!square) null else with(LocalDensity.current) { betweenCards(side, 8.dp + (maxHeight - side) / 2, bannerHigh(fs, lowStage(across, high)) + 8.dp, high - foot - card.toDp()) }
                Box(Modifier.testTag("board").spot(burn, StageSpot.BOARD).onGloballyPositioned { flights.board = it }.then(filmed).then(if (square) Modifier.size(side) else Modifier.fillMaxSize())) { CompositionLocalProvider(LocalClear provides under.takeIf { story == null }) { if (givesWay) GivesWay(clear.takeIf { ended && story == null }, board) else board() }; if (!ended) BoardBurn(burn); Box(Modifier.fillMaxSize().padding(8.dp), Alignment.BottomCenter) { over() } }
            }
            Column(Modifier.width(sideWidth).fillMaxHeight(), Arrangement.spacedBy(8.dp)) {
                if (strip != null) Box(Modifier.fillMaxWidth().height(STRIP).spot(burn, StageSpot.OFFER)) { strip() }
                if (seats != null) Box(Modifier.fillMaxWidth().testTag("seats").spot(burn, StageSpot.SEATS).then(if (high < 480.dp || closing || story != null) away else Modifier)) { CompositionLocalProvider(LocalRoomy provides roomy) { seats() } } // on a phone on its side the result covers them
                if (status != null) Box(back) { status() }
                Spacer(Modifier.weight(1f))
                Box(Modifier.fillMaxWidth().height(ctl).testTag("controls").spot(burn, StageSpot.KEYS)) { Box(back.fillMaxSize()) { controls(slim) } }
            }
        } else Column(Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
            if (strip != null) Box(Modifier.fillMaxWidth().height(STRIP).spot(burn, StageSpot.OFFER).then(away)) { if (inCall || seen > 0f) strip() } // nobody calls by touching what is not there
            if (seats != null) Box(Modifier.widthIn(max = 720.dp).testTag("seats").spot(burn, StageSpot.SEATS).then(away)) { CompositionLocalProvider(LocalRoomy provides roomy) { seats() } }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                val side = if (square) min(min(maxWidth, maxHeight), if (stacked) 860.dp else 640.dp) else maxWidth
                val foot = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp
                val clear = if (!square || !ended || story != null || across > high * 1.3f) null else with(LocalDensity.current) { betweenCards(side, (boardAt - stageAt).toDp(), bannerHigh(fs, lowStage(across, high)) + 8.dp, high - foot - card.toDp()) }
                Box(Modifier.testTag("board").spot(burn, StageSpot.BOARD).onGloballyPositioned { boardAt = it.positionInRoot().y; flights.board = it }.then(filmed).then(if (square) Modifier.size(side) else Modifier.fillMaxSize())) { CompositionLocalProvider(LocalClear provides clear) { if (givesWay) GivesWay(clear, board) else board() }; if (!ended) BoardBurn(burn); Box(Modifier.fillMaxSize().padding(8.dp), Alignment.BottomCenter) { over() } }
            }
            if (status != null) Box(Modifier.widthIn(max = 720.dp).then(back)) { status() }
            Box(Modifier.widthIn(max = 720.dp).fillMaxWidth().height(ctl).testTag("controls").spot(burn, StageSpot.KEYS)) { Box(back.fillMaxSize()) { controls(slim) } }
        }
    }
    if (!ended) { Fuse(burn, fire); Patch(burn, fire, beside); RoomLight(burn, fire, beside) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { flights.stage = it }) { InFlight(flights) }
    if (told) EndStage(story!!, ending!!, !past, boardPrint(film, boardIs, Ui.c.bg, flights.framed), { past = true }, header)
    if (cast.isNotEmpty()) Cheers(cast.map { it.first }, cast.firstOrNull { it.second == "You" }?.first ?: -1) { s -> cast.firstOrNull { it.first == s }?.second ?: "Player" }
    if (ending != null && story == null) Finale(ending, ready, closing) { Box(Modifier.onSizeChanged { card = it.height }) { header() } }
    if (opening != null && kind.isNotEmpty()) Opening(kind, opening, cast)
} }

// ---- the worlds

/**
 * The world behind a game: its own ground, the light of whose turn it is, and the dusk at the edges.
 * Homeward: a courtyard in the evening, long light across woven ground. Beadfall: a loom room at dusk, the window's glow low
 * behind the frame. Rosewood: evening round one lamp. Hemline: a sewing table under a checked cloth. Shades: a card room at night, one lamp. Hushword: a weaver's window in the morning, the panes' shadow on the wall.
 * Twofold: a quiet room in the evening, one warm lamp above the tray.
 * Everything is drawn once per size; only the turn's light crossfades for 600 ms when the turn changes hands.
 */
@Composable
private fun Modifier.world(kind: String, light: Color): Modifier {
    val c = Ui.c
    val still = Ui.still
    val target = if (light.isSpecified) light else c.text2
    var from by remember { mutableStateOf(target) }
    var to by remember { mutableStateOf(target) }
    val k = remember { Animatable(1f) }
    LaunchedEffect(target) {
        if (target == to) return@LaunchedEffect
        from = lerp(from, to, k.value); to = target
        if (still) k.snapTo(1f) else { k.snapTo(0f); k.animateTo(1f, tween(600)) }
    }
    val dye = if (kind.isEmpty()) null else gameDye(kind)
    return drawWithCache {
        val w = size.width; val h = size.height
        val r = maxOf(w, h) * 0.75f
        val pool = Offset(w / 2, h * 0.28f)
        val poolFrom = Brush.radialGradient(listOf(from.copy(alpha = 0.22f), from.copy(alpha = 0.06f), Color.Transparent), pool, r)
        val poolTo = Brush.radialGradient(listOf(to.copy(alpha = 0.22f), to.copy(alpha = 0.06f), Color.Transparent), pool, r)
        val edge = Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = if (c.dark) 0.34f else 0.08f)), Offset(w / 2, h / 2), maxOf(w, h) * 0.8f)
        val dark = c.dark
        val ground: List<Pair<Brush, Path?>> = when (kind) {
            "ludo" -> buildList {
                // Evening in the courtyard: warm ground, three long shafts of light falling from the upper left.
                add(Brush.verticalGradient(listOf((dye?.tint ?: c.bg).copy(alpha = if (dark) 0.35f else 0.55f), c.bg)) to null)
                for (i in 0 until 3) {
                    val x0 = -w * 0.2f + i * w * 0.34f
                    val shaft = Path().apply { moveTo(x0, 0f); lineTo(x0 + w * 0.16f, 0f); lineTo(x0 + w * 0.62f, h); lineTo(x0 + w * 0.36f, h); close() }
                    add(Brush.linearGradient(listOf(Color.White.copy(alpha = if (dark) 0.05f else 0.32f), Color.Transparent), Offset(x0, 0f), Offset(x0 + w * 0.5f, h)) to shaft)
                }
            }
            "beads" -> listOf(
                // Dusk behind the loom: the sky darkens upwards, the last glow lies low behind the frame.
                Brush.verticalGradient(listOf(Color(if (dark) 0xFF1A1830 else 0xFFDCD7EC).copy(alpha = 0.9f), Color(if (dark) 0xFF2A1E26 else 0xFFF1E3D6).copy(alpha = 0.85f), Color(if (dark) 0xFF3B2A1C else 0xFFF7D9B6).copy(alpha = 0.9f))) to null,
                Brush.radialGradient(listOf(Color(0xFFF7AF44).copy(alpha = if (dark) 0.22f else 0.30f), Color.Transparent), Offset(w * 0.5f, h * 0.95f), w * 0.9f) to null,
            )
            "boxes" -> buildList {
                // The sewing table: a checked cloth in the game's green, and daylight falling on it from the top left.
                val green = dye?.solid ?: c.text2
                add(Brush.verticalGradient(listOf((dye?.tint ?: c.bg).copy(alpha = if (dark) 0.75f else 0.9f), c.bg)) to null)
                val check = 46.dp.toPx(); val band = SolidColor(green.copy(alpha = if (dark) 0.10f else 0.085f)); val line = SolidColor(green.copy(alpha = if (dark) 0.16f else 0.15f))
                for (upright in listOf(true, false)) {
                    val long = if (upright) w else h
                    val bands = Path(); val lines = Path()
                    var at = -check * 0.25f
                    while (at < long) {
                        for ((path, from, wide) in listOf(Triple(bands, at, check * 0.5f), Triple(lines, at + check * 0.72f, check * 0.045f)))
                            path.addRect(if (upright) androidx.compose.ui.geometry.Rect(from, 0f, from + wide, h) else androidx.compose.ui.geometry.Rect(0f, from, w, from + wide))
                        at += check
                    }
                    add(band to bands); add(line to lines)
                }
                add(Brush.radialGradient(listOf(Color.White.copy(alpha = if (dark) 0.07f else 0.45f), Color.Transparent), Offset(w * 0.15f, h * 0.05f), maxOf(w, h) * 0.8f) to null)
            }
            "vannam" -> listOf(Brush.verticalGradient(listOf(Color.Black.copy(alpha = if (dark) 0.45f else 0.10f), Color.Transparent, Color.Black.copy(alpha = if (dark) 0.35f else 0.06f))) to null)
            "words" -> buildList {
                // Morning at the weaver's window: cool light and the shadow of four panes slanting across the wall.
                add(Brush.verticalGradient(listOf((dye?.tint ?: c.bg).copy(alpha = if (dark) 0.30f else 0.45f), c.bg)) to null)
                val shade = Color.Black.copy(alpha = if (dark) 0.10f else 0.045f)
                for (i in 0 until 2) {
                    val x = w * (0.18f + i * 0.4f)
                    add(Brush.linearGradient(listOf(shade, Color.Transparent), Offset(x, 0f), Offset(x + w * 0.3f, h)) to Path().apply { moveTo(x, 0f); lineTo(x + w * 0.05f, 0f); lineTo(x + w * 0.35f, h); lineTo(x + w * 0.3f, h); close() })
                }
                add(Brush.linearGradient(listOf(shade, Color.Transparent), Offset(0f, h * 0.3f), Offset(w, h * 0.45f)) to Path().apply { moveTo(0f, h * 0.30f); lineTo(w, h * 0.42f); lineTo(w, h * 0.45f); lineTo(0f, h * 0.33f); close() })
            }
            "carrom" -> listOf(
                // Evening round one lamp: warm wood in the dark, the light hangs over the middle of the table and falls off to the walls.
                Brush.verticalGradient(listOf(Color(if (dark) 0xFF160C0A else 0xFFE9D3BF), Color(if (dark) 0xFF2A1613 else 0xFFF4E4D3), Color(if (dark) 0xFF1C100E else 0xFFDDBFA6))) to null,
                Brush.radialGradient(listOf(Color(0xFFFFD79A).copy(alpha = if (dark) 0.26f else 0.60f), Color(0xFFFFC777).copy(alpha = if (dark) 0.07f else 0.16f), Color.Transparent), Offset(w / 2, h * 0.46f), maxOf(w, h) * 0.55f) to null,
            )
            "pairs" -> listOf(
                // A quiet room in the evening: plum walls, and one warm lamp above the tray.
                Brush.verticalGradient(listOf((dye?.tint ?: c.bg).copy(alpha = if (dark) 0.42f else 0.75f), c.bg)) to null,
                Brush.radialGradient(listOf(Color(0xFFFFD98E).copy(alpha = if (dark) 0.20f else 0.50f), Color(0xFFFFD98E).copy(alpha = if (dark) 0.06f else 0.14f), Color.Transparent), Offset(w * 0.5f, h * 0.36f), maxOf(w, h) * 0.55f) to null,
            )
            else -> emptyList()
        }
        onDrawBehind {
            for ((brush, path) in ground) if (path == null) drawRect(brush) else drawPath(path, brush)
            val x = k.value
            if (x < 1f) drawRect(poolFrom, alpha = 1f - x)
            drawRect(poolTo, alpha = x)
            drawRect(edge)
        }
    }
}

// ---- the opening

private const val OPEN = 1500L

/**
 * The opening: the game's cloth fills the stage, its sign is stitched in, its name and the players stand on it,
 * then the cloth lifts away upwards and the table is there. About a second and a half; a tap lifts it at once.
 * Reduced motion: the cloth stands as long, then is gone without moving.
 */
@Composable
private fun Opening(kind: String, key: Any, cast: List<Pair<Int, String>>) {
    val still = Ui.still
    var gone by remember(key) { mutableStateOf(false) }
    // The shared count-in: the cloth stays down, with the seconds on it, until the first turn begins on both phones at once.
    val clock = LocalTurnClock.current
    val countEnd = clock?.let { if (it.opens > 0) it.at + it.opens else 0L } ?: 0L
    var count by remember(key) { mutableIntStateOf(0) }
    LaunchedEffect(countEnd) {
        var turns = 0
        while (countEnd > 0 && turns++ < 12) {
            val r = countEnd - app.relay.core.mono()
            count = if (r > 0) ((r + 999) / 1000).toInt() else 0
            if (r <= 0) break
            delay((r - 1) % 1000 + 1)
        }
        if (countEnd <= 0) count = 0
    }
    val endsAt by rememberUpdatedState(countEnd)
    if (gone) return
    val t = remember(key) { Animatable(0f) }
    LaunchedEffect(key) {
        val hold = 1000f / OPEN
        // one bounded wait for what is left of the count-in, never a loop of frames
        fun rest() = (endsAt - app.relay.core.mono()).coerceIn(0L, 10_000L)
        if (still) { val s = withFrameMillis { it }; while (withFrameMillis { it } - s < OPEN) Unit; delay(rest()) }
        else {
            t.animateTo(hold, tween(1000, easing = LinearEasing))
            delay(rest())
            t.animateTo(1f, tween((OPEN - 1000).toInt(), easing = LinearEasing))
        }
        gone = true
    }
    val dye = gameDye(kind)
    val on = dye.onCloth
    val name = gameName(kind)
    Box(
        Modifier.fillMaxSize().clipToBounds().testTag("opening")
            .graphicsLayer {
                val ms = (t.value * OPEN).toLong()
                val lift = if (still) 0f else inOut(span(ms, 1000, OPEN))
                translationY = -lift * size.height
            }
            .pointerInput(key) { detectTapGestures { gone = true } }
            .clearAndSetSemantics { contentDescription = "$name. " + cast.joinToString(", ") { it.second } + if (count > 0) ". The game begins in $count" else "" },
    ) {
        Box(Modifier.fillMaxSize().cloth(dye.cloth))
        // The hem: the cloth's lower edge, a running stitch and a shadow on the table below.
        Canvas(Modifier.fillMaxSize()) {
            val hem = size.height
            drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.28f), Color.Transparent), hem, hem + 18.dp.toPx()), Offset(0f, hem), Size(size.width, 18.dp.toPx()))
            drawLine(on.copy(alpha = 0.6f), Offset(0f, hem - 8.dp.toPx()), Offset(size.width, hem - 8.dp.toPx()), 1.6f.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx())))
        }
        Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Box(Modifier.size(132.dp).graphicsLayer {
                val ms = if (still) OPEN else (t.value * OPEN).toLong()
                val k = settle(span(ms, 0, 520))
                scaleX = 0.7f + 0.3f * k; scaleY = scaleX; alpha = span(ms, 0, 200)
            }, Alignment.Center) { Emblem(kind, 120.dp, on) }
            // A thread is drawn across under the sign and tied in the middle.
            Canvas(Modifier.fillMaxWidth().height(40.dp)) {
                val ms = if (still) OPEN else (t.value * OPEN).toLong()
                val x = out3(span(ms, 120, 760))
                val y = size.height / 2
                drawLine(on, Offset(size.width / 2 - size.width / 2 * x, y), Offset(size.width / 2 + size.width / 2 * x, y), 2.dp.toPx(), StrokeCap.Round)
                val k = settle(span(ms, 600, 900))
                if (k > 0f) drawCircle(on, 6.dp.toPx() * k, Offset(size.width / 2, y))
            }
            Box(Modifier.graphicsLayer {
                val ms = if (still) OPEN else (t.value * OPEN).toLong()
                val k = out3(span(ms, 180, 620))
                alpha = k; translationY = (1f - k) * 18.dp.toPx()
            }) { Say(name, Type.display, color = on, lines = 1) }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.graphicsLayer {
                val ms = if (still) OPEN else (t.value * OPEN).toLong()
                alpha = out3(span(ms, 380, 820))
            }, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                cast.take(4).forEach { (seat, who) ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(22.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.9f)), Alignment.Center) { Mark(seat, 14.dp) }
                        Say(who, Type.label, color = on, lines = 1)
                    }
                }
            }
            // the seconds of the count-in, in a room that is always there, so nothing moves when they go
            Box(Modifier.padding(top = 14.dp).height(64.dp), Alignment.Center) {
                if (count > 0) Say("$count", Type.display, color = on, lines = 1)
            }
        }
    }
}

// ---- the finale

private const val FINALE = 2000L

/**
 * The end of a table that has no story to tell ([LocalEnding] is empty): its result alone. Every finished game of the app has one, and ends on [EndStage].
 * The table dims at its foot, a banner on two cords drops over the top of the stage, and the page's result
 * (with the score between two people, which turns over there) rises from below.
 * Won: the banner is cloth in the winner's dye; it swings once on its cords, a knot is tied on it and a ripple runs through the weave.
 * Lost: plain paper with the winner's dye along its hem; it is lowered straight and slowly, without a swing.
 * Draw: two cloths, one of each dye, meet in the middle where one knot ties their two cords together.
 * A tap shows the end at once. Reduced motion: everything stands in its place at once.
 */
@Composable
private fun Finale(e: Finish, ready: Boolean, together: Boolean, header: @Composable () -> Unit) {
    val still = Ui.still
    val t = remember(e.title, e.mood) { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(ready, e.title) { if (ready && t.value < 1f) t.animateTo(1f, tween(FINALE.toInt(), easing = LinearEasing)) }
    val rain = remember(e.title, e.mood) { Animatable(if (still || e.mood != Mood.WIN) 1f else 0f) }
    LaunchedEffect(ready, e.title) { if (ready && rain.value < 1f) rain.animateTo(1f, tween(3200, 350, LinearEasing)) }
    if (!ready) return
    val scope = rememberCoroutineScope()
    val c = Ui.c
    val rising by remember(t) { derivedStateOf { t.value >= 0.42f } }
    val moving by remember(t) { derivedStateOf { t.value < 1f } }
    fun ms() = (t.value * FINALE).toLong()
    BoxWithConstraints(
        Modifier.fillMaxSize().clipToBounds().testTag("finale")
            .pointerInput(e.title) { detectTapGestures { scope.launch { t.snapTo(1f) }; scope.launch { rain.snapTo(1f) } } }
            .drawBehind {
                val k = out3(span(ms(), 0, 600))
                // The board lies whole beside the result there: it is not faded.
                val foot = if (size.width > size.height * 1.3f) 0.2f else 0.92f
                drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.10f * k), Color.Transparent, c.bg.copy(alpha = foot * k)), 0f, size.height))
            },
    ) {
        val low = lowStage(maxWidth, maxHeight)
        if (e.mood == Mood.WIN) Snippets(listOf(e.dye.solid, e.other.solid) + c.players) { rain.value }
        // Standing together, one below the other, and higher than the stage: on a tablet beside a list. Then they stand beside each other as well, so that the button is not under the edge.
        val roll = rememberScrollState()
        var over by remember(maxWidth, maxHeight) { mutableStateOf(false) }
        LaunchedEffect(roll, maxWidth, maxHeight) { snapshotFlow { roll.maxValue }.first { it in 1 until Int.MAX_VALUE }; over = true }
        val rise: @Composable (Modifier) -> Unit = { m ->
            if (rising) Box(
                m.widthIn(max = 640.dp).fillMaxWidth().graphicsLayer {
                    val k = out3(span(ms(), 840, 1500))
                    translationY = (1f - k) * 90.dp.toPx(); alpha = k
                }.verticalScroll(roll).navigationBarsPadding().padding(bottom = 8.dp),
            ) { CompositionLocalProvider(LocalLow provides low) { header() } }
        }
        // On a wide, low screen the banner hangs on the left and the result rises on the right, so neither covers the other.
        if (together) {
            if (maxWidth > maxHeight * 1.3f || over && maxWidth >= 720.dp) Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), Arrangement.spacedBy(16.dp)) {
                Middle({ ms() }, Modifier.weight(1f).fillMaxHeight()) { Banner(e, { ms() }, moving) }
                Box(Modifier.weight(1f).fillMaxHeight(), Alignment.Center) { rise(Modifier) }
            } else Middle({ ms() }, Modifier.fillMaxSize().padding(horizontal = 12.dp)) { Banner(e, { ms() }, moving, low); rise(Modifier) }
        } else if (maxWidth > maxHeight * 1.3f) Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), Arrangement.spacedBy(16.dp)) {
            Box(Modifier.weight(1f)) { Banner(e, { ms() }, moving) }
            Column(Modifier.weight(1f).fillMaxHeight()) { Spacer(Modifier.weight(1f)); rise(Modifier) }
        } else Column(Modifier.fillMaxSize().padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Banner(e, { ms() }, moving, low)
            Spacer(Modifier.weight(1f))
            rise(Modifier)
        }
    }
}

/**
 * The cards of the end together in the middle: first the banner alone, let down on long cords; as the result rises under it, it is drawn up to
 * make room. Where both have hardly room the banner hangs at the top and the result is moved with a finger.
 */
@Composable
private fun Middle(ms: () -> Long, modifier: Modifier, cards: @Composable () -> Unit) = androidx.compose.ui.layout.Layout(cards, modifier) { parts, room ->
    val loose = room.copy(minWidth = 0, minHeight = 0); val gap = 12.dp.roundToPx()
    val banner = parts[0].measure(loose)
    val result = parts.getOrNull(1)?.measure(loose.copy(maxHeight = (room.maxHeight - banner.height - gap).coerceAtLeast(0)))
    layout(room.maxWidth, room.maxHeight) {
        val alone = (room.maxHeight - banner.height) / 2f
        val both = if (result == null) alone else ((room.maxHeight - banner.height - gap - result.height) / 2f).coerceAtLeast(0f)
        val at = (alone + (both - alone) * out3(span(ms(), 840, 1500))) * out3(span(ms(), 120, 720))
        banner.place((room.maxWidth - banner.width) / 2, at.toInt())
        result?.place((room.maxWidth - result.width) / 2, (both + banner.height + gap).toInt())
    }
}

/** Won: short ends of thread in the colours of the table are thrown up and sail down, each turning in its own way. Once, and gone. */
@Composable
private fun Snippets(dyes: List<Color>, at: () -> Float) {
    val all = remember { val r = kotlin.random.Random(7); List(44) { FloatArray(7) { r.nextFloat() } } }
    Canvas(Modifier.fillMaxSize()) {
        val t = at(); if (t <= 0f || t >= 1f) return@Canvas
        all.forEachIndexed { i, x ->
            val u = (t - x[0] * 0.28f) / (0.55f + x[1] * 0.17f)
            if (u <= 0f || u >= 1f) return@forEachIndexed
            // Up from behind the banner, then down with the air under it.
            val y = size.height * (0.16f - 0.5f * u * (1 - u) * (0.4f + x[2]) + 1.05f * u * u)
            val sway = sin((u * (2f + 2f * x[3]) + x[4]) * 2 * PI.toFloat())
            val from = Offset(size.width * (0.5f + (x[5] - 0.5f) * (0.35f + 1.1f * out3(u))) + sway * 14.dp.toPx(), y)
            val turn = (x[6] * 6.28f) + u * 7f * (if (i % 2 == 0) 1 else -1); val l = (7 + 9 * x[2]).dp.toPx()
            val d = Offset(cos(turn), sin(turn)) * l; val bend = Offset(-d.y, d.x) * (0.55f * sway)
            drawPath(Path().apply { moveTo(from.x - d.x, from.y - d.y); quadraticTo(from.x + bend.x, from.y + bend.y, from.x + d.x, from.y + d.y) }, dyes[i % dyes.size].copy(alpha = minOf(1f, 5 * (1 - u))), style = Stroke((2.4f + 1.4f * x[1]).dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

@Composable
private fun Banner(e: Finish, ms: () -> Long, moving: Boolean, low: Boolean = false) {
    val c = Ui.c
    val fs = LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
    val win = e.mood == Mood.WIN
    val draw = e.mood == Mood.DRAW
    val on = if (e.mood == Mood.LOSS) c.text else e.dye.onCloth
    Column(
        Modifier.widthIn(max = 520.dp).fillMaxWidth().graphicsLayer {
            val x = ms()
            transformOrigin = TransformOrigin(0.5f, 0f)
            if (e.mood == Mood.LOSS) {
                val k = inOut(span(x, 150, 1050)) // lowered straight and slowly
                translationY = -(1f - k) * size.height * 1.2f
            } else {
                val k = settle(span(x, 120, 720))
                translationY = -(1f - k) * size.height * 1.2f
                // One swing on the cords, dying away.
                val s = span(x, 600, 1800)
                rotationZ = if (s > 0f && s < 1f) sin(s * PI.toFloat() * 3f) * 3.2f * exp(-3f * s) else 0f
            }
        }.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // The two cords it hangs from.
        val cordColor = if (e.mood == Mood.LOSS) c.lineStrong else e.dye.solid
        Canvas(Modifier.fillMaxWidth().height(cordsHigh(low))) {
            val a = size.width * 0.18f; val b = size.width * 0.82f
            val up = -2000.dp.toPx() // from above the stage, wherever the banner hangs
            drawLine(cordColor, Offset(a, up), Offset(a, size.height), 2.5.dp.toPx(), StrokeCap.Round)
            drawLine(cordColor, Offset(b, up), Offset(b, size.height), 2.5.dp.toPx(), StrokeCap.Round)
        }
        Box(Modifier.fillMaxWidth().height(bannerHigh(fs, low) - cordsHigh(low)).clip(Shape.l)) {
            when {
                draw -> Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxHeight().cloth(e.dye.cloth))
                    Box(Modifier.weight(1f).fillMaxHeight().cloth(e.other.cloth))
                }
                win -> Box(Modifier.fillMaxSize().cloth(e.dye.cloth, if (moving) 0.7f else 0f, null) { ms() / 90f })
                else -> Box(Modifier.fillMaxSize().background(c.surface).drawBehind {
                    drawRect(e.dye.solid, Offset(0f, size.height - 6.dp.toPx()), Size(size.width, 6.dp.toPx()))
                })
            }
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = if (low) 4.dp else 8.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                val knotColor = on
                val drawB = e.other.onCloth
                Spacer(Modifier.fillMaxWidth().height(if (low) 22.dp else 34.dp).drawWithCache {
                    // The knot is worked out once per size; while it is tied only the share of it changes.
                    val s = size.height / 7.6f
                    val k = Knot.running(size.width / 2, size.height / 2 - s * 0.4f, s, 3.5f.dp.toPx(), if (draw) size.width * 0.15f else size.width * 0.3f, if (draw) size.width * 0.85f else size.width * 0.7f)
                    onDrawBehind {
                        val share = if (e.mood == Mood.LOSS) 1f else span(ms(), 650, 1350)
                        k.upTo(share).forEach { cord(it, knotColor, 3.5f.dp.toPx()) }
                        if (draw) drawLine(drawB.copy(alpha = 0.7f), Offset(size.width * 0.5f, size.height * 0.9f), Offset(size.width * 0.85f, size.height * 0.9f), 2.dp.toPx(), StrokeCap.Round)
                    }
                })
                Whole(e.title, Type.headline.copy(textAlign = TextAlign.Center), color = on, least = 0.5f) // a long title with large text is smaller, never cut
                Whole(e.line, Type.bodySmall.copy(textAlign = TextAlign.Center), color = on) // there is room for one line: a long sentence is a little smaller, never cut
            }
        }
    }
}

/**
 * Answers a touch the moment a finger lands, as a phone's keyboard does: a second finger may land before the first is up,
 * and nothing that happens between down and up (a room update, a change of [enabled], an animation, a move of the finger)
 * takes the press back. [held] counts the fingers on it, for the look of a key that is down. Screen readers keep their click
 * through the semantics of the caller.
 */
@Composable
fun Modifier.onLand(enabled: Boolean, held: androidx.compose.runtime.MutableIntState? = null, press: () -> Unit): Modifier {
    val on = androidx.compose.runtime.rememberUpdatedState(enabled)
    // rememberUpdatedState would keep an older function that only equals the new one (a reference to a local function does)
    val act = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(press, androidx.compose.runtime.neverEqualPolicy()) }.also { it.value = press }
    return pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent()
                for (ch in e.changes) {
                    if (ch.changedToDownIgnoreConsumed()) {
                        if (on.value) { ch.consume(); held?.let { it.intValue++ }; act.value() }
                    } else if (ch.changedToUpIgnoreConsumed()) held?.let { if (it.intValue > 0) it.intValue-- }
                }
            }
        }
    }
}

