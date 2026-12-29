package app.relay.calls

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.games.LocalTurnClock
import app.relay.games.Mark
import app.relay.games.RoomCard
import app.relay.games.beats
import app.relay.games.cheer
import app.relay.games.seatColor
import app.relay.games.signOf
import app.relay.ui.Avatar
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Glyph
import app.relay.ui.LocalLetters
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.Whole
import app.relay.ui.forText
import kotlin.math.PI
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/*
 * The room at the table. In a call the people are not small circles beside their names: each one has a picture as large as
 * the phone allows while the board and the controls stay whole. Whose turn it is shows as light and a thread in their seat's
 * colour round their picture, and the thread shortens as their turn clock runs; name and score stand on the picture.
 * A touch makes a picture large, a second touch gives the board its room back. My own picture carries the call's buttons.
 * Every state of the call (camera off, weak connection, reconnecting, ringing, on hold) is told in the same place, so
 * nothing jumps. Pictures are never made anew when the turn changes: only what is drawn round them changes.
 */

/** Who holds the phone, as the room shows them; [picture] gives this phone's own camera picture when there is one. */
class Me(val id: String, val name: String, val avatar: String?, val picture: () -> Any?)

/** What the call's buttons in the room do. [route] null: only one way to hear. [fit]: the largest picture shown, in pixels. */
class RoomActs(
    val mute: () -> Unit = {},
    val camera: () -> Unit = {},
    val route: (() -> Unit)? = null,
    @DrawableRes val routeIcon: Int = R.drawable.ic_volume_up,
    val routeWords: String = "Sound from the phone",
    val end: () -> Unit = {},
    val page: () -> Unit = {},
    val resume: () -> Unit = {},
    val fit: (Int) -> Unit = {},
    /** Hears of every picture of somebody that is on the screen ([Calls.shows]). */
    val shows: ((Any, Any?, Int) -> Unit)? = null,
    /** The sound comes from the loudspeaker. */
    val loud: Boolean = false,
    val unshare: () -> Unit = {},
    /** This phone records the call: how that stands. */
    val reel: app.relay.record.Now? = null,
)

/** How a live picture is shown: the call's own view; the pictures of the tests give a drawn one. */
val LocalFilm = staticCompositionLocalOf<@Composable (Any?, Boolean, Modifier) -> Unit> { { t, mirror, m -> Film(t, mirror, m) } }

/** At most this many pictures; with more people in the call, those who spoke last stand in front. */
private const val MOST = 4

@Composable
fun CallRoom(c: Call, me: Me, cards: List<RoomCard>, wide: Boolean, grown: MutableState<String?>, acts: RoomActs, modifier: Modifier) {
    val others = c.seats.filter { it.place != Place.GONE }
    // Who spoke last, for a call of more than four: read once a second and a half, never per voice level.
    val spoke = remember { mutableStateMapOf<String, Long>() }
    if (others.size > MOST - 1) LaunchedEffect(c) {
        while (true) { val t = android.os.SystemClock.elapsedRealtime(); others.filter { it.level > 0.08f }.forEach { spoke[it.who] = t }; delay(1_500) }
    }
    val seatOf = { who: String -> cards.firstOrNull { it.account == who }?.seat?.takeIf { it >= 0 } ?: 99 }
    val chosen = (if (others.size > MOST - 1) others.sortedByDescending { spoke[it.who] ?: 0L }.take(MOST - 1) else others)
    // Seat order, me among them where I sit: the room is the table seen from above.
    val shown: List<Seat?> = (chosen + listOf<Seat?>(null)).sortedBy { s -> seatOf(s?.who ?: me.id) }
    val more = others.size - chosen.size
    val onTile = shown.size <= 2
    // The size each picture is shown at, so the others send no more than that.
    val sizes = remember { mutableStateMapOf<String, Int>() }
    LaunchedEffect(Unit) { snapshotFlow { sizes.values.maxOrNull() ?: 0 }.collectLatest { delay(300); if (it > 0) acts.fit(it) } }
    val big = grown.value
    val still = Ui.still

    Box(modifier.testTag("call-room")) {
        if (c.held) OnHold(shown.mapNotNull { s -> cards.firstOrNull { it.account == (s?.who ?: me.id) } }.filter { it.seat >= 0 && it.note.isNotEmpty() && !it.waiting }, acts)
        else Column(Modifier.fillMaxSize(), Arrangement.spacedBy(6.dp)) {
            if (!onTile) Box(Modifier.fillMaxWidth().height(40.dp).clip(Shape.s)) { TableStrip(c, acts) }
            val tiles: @Composable ((Float) -> Modifier, Int) -> Unit = { weigh, i ->
                val s = shown[i]
                val who = s?.who ?: me.id
                key(who) {
                    val w by animateFloatAsState(if (big == null) 1f else if (big == who) 3f else if (onTile) 1.25f else 0.9f, /* my strip carries the buttons */ if (still) snap() else tween(260), label = "share")
                    Tile(
                        c, s, me, cards.firstOrNull { it.account == who }, onTile && s == null, acts, if (i == shown.lastIndex) more else 0,
                        big == who, { grown.value = if (grown.value == who) null else who },
                        weigh(w).onSizeChanged { if (s != null) sizes[who] = maxOf(it.width, it.height) }, w,
                    )
                }
            }
            if (wide && shown.size > 2) {
                // A column beside the table: two rows of two.
                shown.indices.chunked(2).forEach { row -> Row(Modifier.fillMaxWidth().weight(1f), Arrangement.spacedBy(6.dp)) { row.forEach { i -> tiles({ Modifier.weight(it).fillMaxHeight() }, i) } } }
            } else if (wide) Column(Modifier.fillMaxWidth().weight(1f), Arrangement.spacedBy(6.dp)) { shown.indices.forEach { i -> tiles({ Modifier.weight(it).fillMaxWidth() }, i) } }
            else Row(Modifier.fillMaxWidth().weight(1f), Arrangement.spacedBy(6.dp)) { shown.indices.forEach { i -> tiles({ Modifier.weight(it).fillMaxHeight() }, i) } }
        }
    }
}

/** What gives way when the place is low or the letters are large: first the sentence, then the size of the letters. */
private val holdSteps = listOf(true to 1f, true to 0.85f, false to 1f, false to 0.85f, false to 0.72f, false to 0.6f, false to 0.5f, false to 0.42f)

/**
 * The call is on hold: nothing is sent and nothing heard, so there are no pictures to show. Their place, as large as before, says so, what everybody
 * has at the table ([cards]), and the way back. Nothing lies under the words, and none of them is cut. A touch beside the button opens the call page,
 * where the call can be ended.
 */
@Composable
private fun OnHold(cards: List<RoomCard>, acts: RoomActs) {
    val p = Ui.c
    BoxWithConstraints(Modifier.fillMaxSize().clip(Shape.m).background(p.surface2).clickable(onClickLabel = "Open the call page", onClick = acts.page)) {
        val beside = maxWidth > maxHeight * 1.7f // where the place is low the way back stands beside the words, and what everybody has below them, over the whole width
        val d = LocalDensity.current
        var step by remember(maxWidth, maxHeight, d.fontScale, cards.size) { mutableIntStateOf(0) }
        var fits by remember(maxWidth, maxHeight, d.fontScale, cards.size) { mutableStateOf(false) }
        val now = step
        val (sentence, scale) = holdSteps[now]
        // Higher than its place, or so narrow that "On hold" or what somebody has would break: the next step. It is drawn when it fits.
        val tight = remember(now, maxWidth, maxHeight, d.fontScale, cards.size) { BooleanArray(1) }
        val whole = Modifier.layout { m, k -> // asked of each by itself: a flowing row gives all of them side by side as its narrowest width
            if (k.maxWidth < m.minIntrinsicWidth(Constraints.Infinity)) tight[0] = true
            val all = m.measure(k); layout(all.width, all.height) { all.place(0, 0) }
        }
        val measured = Modifier.widthIn(max = 440.dp).layout { m, k ->
            val all = m.measure(k.copy(minHeight = 0, maxHeight = Constraints.Infinity))
            val ok = all.height <= k.maxHeight && !tight[0] || now == holdSteps.lastIndex
            if (ok) fits = true else step = now + 1
            layout(all.width, all.height.coerceAtMost(k.maxHeight)) { all.place(0, 0) }
        }.drawWithContent { if (fits) drawContent() }
        val words: @Composable (Modifier, Alignment.Horizontal) -> Unit = { m, side ->
            Column(m, Arrangement.spacedBy(2.dp), side) {
                val lines = if (beside) TextAlign.Start else TextAlign.Center
                Say("On\u00a0hold", Type.titleSmall, whole.semantics { liveRegion = LiveRegionMode.Polite }, p.text, align = lines)
                if (sentence) Say("Another call is active.", Type.caption, color = p.text2, align = lines)
            }
        }
        val points: @Composable (Alignment.Horizontal) -> Unit = { side -> if (cards.isNotEmpty()) FlowRow(Modifier, Arrangement.spacedBy(6.dp, side), Arrangement.spacedBy(4.dp)) { cards.forEach { Has(it, whole) } } }
        val back: @Composable () -> Unit = { Button("Back to this call", kind = Btn.TONAL, small = true, onClick = acts.resume) }
        CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale * scale), LocalLetters provides d.fontScale * scale) {
            Box(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 2.dp), Alignment.Center) {
                if (beside) Column(measured.fillMaxWidth(), Arrangement.spacedBy(2.dp)) {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { words(Modifier.weight(1f), Alignment.Start); back() }
                    points(Alignment.Start)
                } else Column(measured.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) { words(Modifier, Alignment.CenterHorizontally); points(Alignment.CenterHorizontally); back() }
            }
        }
    }
}

/** What one person has at the table, with the sign of their seat, in its colour while it is their turn. */
@Composable
private fun Has(card: RoomCard, modifier: Modifier) = Row(
    modifier.clip(Shape.full).background(if (card.active) seatColor(card.seat) else Ui.c.surface).padding(start = 3.dp, end = 9.dp, top = 2.dp, bottom = 2.dp)
        .semantics(mergeDescendants = true) { contentDescription = "${card.name}: ${card.note}" + if (card.leads) ", leads" else "" },
    Arrangement.spacedBy(5.dp), Alignment.CenterVertically,
) {
    Box(Modifier.size(20.dp).clip(CircleShape).background(Color.White), Alignment.Center) { Mark(card.seat, 13.dp) }
    Say(card.note.split(" \u00b7 ").joinToString(" \u00b7 ") { it.replace(' ', '\u00a0') }, Type.meta, color = if (card.active) Color.White else Ui.c.text)
}

/** The first [part] of the way round [b] with corners [r] large, from the end of the corner at the upper left down the left side and on: in lines and arcs, which cost a phone nothing. */
private fun DrawScope.rim(part: Float, b: Rect, r: Float, color: Color, thick: Float) {
    val arc = PI.toFloat() / 2 * r; val w = b.width - 2 * r; val h = b.height - 2 * r
    var left = part.coerceIn(0f, 1f) * (4 * arc + 2 * w + 2 * h); val stroke = Stroke(thick, cap = StrokeCap.Round)
    fun bend(x: Float, y: Float, from: Float) { if (left > 0f) drawArc(color, from, -90f * minOf(1f, left / arc), false, Offset(x, y), Size(2 * r, 2 * r), style = stroke); left -= arc }
    fun line(from: Offset, to: Offset, long: Float) { if (left > 0f && long > 0f) drawLine(color, from, from + (to - from) * minOf(1f, left / long), thick, StrokeCap.Round); left -= long }
    bend(b.left, b.top, -90f); line(Offset(b.left, b.top + r), Offset(b.left, b.bottom - r), h)
    bend(b.left, b.bottom - 2 * r, 180f); line(Offset(b.left + r, b.bottom), Offset(b.right - r, b.bottom), w)
    bend(b.right - 2 * r, b.bottom - 2 * r, 90f); line(Offset(b.right, b.bottom - r), Offset(b.right, b.top + r), h)
    bend(b.right - 2 * r, b.top, 0f); line(Offset(b.right - r, b.top), Offset(b.left + r, b.top), w)
}

/** The sign of whoever leads. */
@Composable
private fun Crown(onDye: Boolean) { val gold = if (onDye) app.relay.games.LEAD_NIGHT else app.relay.games.goldNow; val edge = if (onDye) Color.Black.copy(alpha = 0.5f) else Ui.c.surface; Canvas(Modifier.size(16.dp, 12.dp)) { with(app.relay.games.LeadSign) { draw(gold, edge) } } }

/** The game is over: the faces' row is low, and what lies on a picture keeps to its upper and lower third. */
internal val LocalRoomLow = staticCompositionLocalOf { false }

/** A plate stands in the lower corner of its picture, and grows out of it. */
private val PLATE: (Size) -> Offset = { Offset(0f, it.height) }

/** One person in the room. [controls]: the call's buttons, on my own picture. [w] the share it is given, for the words that fit. */
@Composable
private fun Tile(c: Call, s: Seat?, me: Me, card: RoomCard?, controls: Boolean, acts: RoomActs, more: Int, large: Boolean, onTap: () -> Unit, modifier: Modifier, w: Float) {
    val p = Ui.c
    val still = Ui.still
    val who = s?.who ?: me.id
    val name = card?.name?.takeIf { it.isNotEmpty() && s != null } ?: s?.name ?: "You"
    val camera = if (s == null) c.camera else s.camera
    val picture = if (s == null) me.picture() else s.picture
    val filmed = if (s == null) camera && picture != null else s.shown
    val seat = card?.seat ?: -1
    val color = if (seat >= 0) seatColor(seat) else p.lineStrong
    val active = card?.active == true
    val shape = RoundedCornerShape(16.dp)
    val state = when {
        s == null -> null
        s.place == Place.LOST -> "Reconnecting"
        s.place == Place.ASKED || s.place == Place.RINGING -> "Ringing"
        s.place == Place.JOINING || !s.here -> "Joining"
        s.held -> "On hold"
        else -> null
    }
    // The turn clock, as a thread that shortens round the picture of whose turn it is. Redrawn per frame only while it runs.
    val clock = LocalTurnClock.current?.takeIf { active && it.total > 0 }
    val ms = remember { mutableLongStateOf(app.relay.core.mono()) }
    if (clock != null) LaunchedEffect(clock) { while (true) { if (still) delay(1_000) else withFrameMillis { }; ms.longValue = app.relay.core.mono() } }
    val burn = app.relay.games.LocalBeat.current?.value?.takeIf { active } // the last seconds beat in the plate and in the thread round the picture
    // The win: a thread is thrown once round the winner's picture and tied at the top.
    val win = remember(who) { Animatable(if (card?.won == true) 1f else 0f) }
    LaunchedEffect(card?.won) { if (card?.won == true && win.value < 1f) { if (still) win.snapTo(1f) else win.animateTo(1f, tween(1_400, easing = LinearEasing)) } else if (card?.won != true) win.snapTo(0f) }
    val cheered = if (s != null && seat >= 0) signOf(seat, "cheer") else null
    val words = buildList {
        add(if (s == null) "You" else name)
        add("in the call")
        if (card?.note?.isNotEmpty() == true) add(card.note)
        if (card?.leads == true) add("leads")
        if (active) add("playing now")
        if (card?.won == true) add("won")
        if (state != null) add(state.lowercase())
        if (s != null && s.muted) add("microphone off")
        if (s != null && s.here && c.video && !s.camera) add(if (s.rests) "picture paused" else "camera off")
        if (s?.weak == true) add("weak connection")
    }.joinToString(", ")

    BoxWithConstraints(
        modifier
            .drawWithContent {
                drawContent()
                val inset = 1.5f.dp.toPx()
                val r = 16.dp.toPx()
                // Only simple lines and arcs: this is drawn in each frame while the time runs.
                fun whole(color: Color, thick: Float) = drawRoundRect(color, Offset(inset, inset), Size(size.width - 2 * inset, size.height - 2 * inset), CornerRadius(r - inset), Stroke(thick))
                if (!active && win.value <= 0f) { whole(p.line, 1.dp.toPx()); return@drawWithContent }
                val beat = burn?.let { it.beat() * it.own } ?: 0f
                val thick = (3.5f + 3f * beat).dp.toPx()
                if (active) {
                    val left = clock?.let { ((it.left - (ms.longValue - it.at)).toFloat() / it.total).coerceIn(0f, 1f) } ?: 1f
                    if (left >= 1f) whole(color, thick) else { whole(color.copy(alpha = 0.28f + 0.6f * beat), thick); rim(left, Rect(Offset(inset, inset), Size(size.width - 2 * inset, size.height - 2 * inset)), r - inset, color, thick) }
                }
                val k = win.value
                if (k > 0f) {
                    rim(k, Rect(Offset(inset, inset), Size(size.width - 2 * inset, size.height - 2 * inset)), r - inset, color, 5.dp.toPx())
                    if (k >= 1f) drawCircle(color, 6.dp.toPx(), Offset(size.width / 2, inset))
                }
            }
            .padding(2.dp)
            .clip(shape)
            .background(p.surface2)
            .clickable(onClickLabel = if (large) "Show smaller" else "Show larger", onClick = onTap)
            .semantics { contentDescription = words },
        Alignment.Center,
    ) {
        val small = minOf(maxWidth, maxHeight)
        val tileW = maxWidth
        val tileH = maxHeight
        // The buttons stand in one row above. Too narrow for them: hanging up gets the corner below, as long as the picture is high enough for two
        // rows. Narrower still, beside a face made large: one below the other, as small as they must be to stay on the picture.
        val count = if (acts.route != null) 4 else 3
        val over = LocalRoomLow.current
        val key = if (over) (tileH * 0.3f - 4.dp).coerceIn(32.dp, 40.dp) else 40.dp
        val fit = ((tileW - 4.dp) / (key + 4.dp)).toInt().coerceIn(1, count) // whole buttons side by side
        val slim = controls && fit < count - 1
        val apart = controls && fit == count - 1 && tileH >= 88.dp
        val timed = controls && tileW >= (count * 44 + 8 + 60).dp
        val tight = apart && tileW < 170.dp // beside the button to hang up there is room for the name or for the time, not for both
        val narrow = tight && tileW < 140.dp // not even for the name: it stands above that button, or, on a low picture, only the sign of the seat is left
        val raised = narrow && tileH >= 150.dp
        val bare = seat >= 0 && (narrow && !raised || !controls && tileW < 60.dp) // beside a large face the others are too narrow for a name
        // On a low picture the plate has one line and at most a quarter of the height, so that mouth and chin stay free; the face stands higher by half of it.
        val low = (over || tileH < 140.dp) && !slim && !narrow && !bare
        val plate = (tileH / 4).coerceIn(18.dp, 34.dp)
        val lift = if (low && !controls) plate / 2 else 0.dp
        // Their mark, also under the film: until its first picture is there, the place is not empty. The tile has said the name already.
        Box(
            if (filmed) Modifier.offset(y = -lift).size(small * 0.62f) else Modifier.offset(y = -lift).size(small * 0.62f).drawBehind {
                val level = (s?.level ?: 0f).coerceIn(0f, 1f) // read while drawing: the voice redraws the ring, nothing recomposes
                if (level > 0.02f) drawCircle(color.takeIf { seat >= 0 } ?: p.text2, size.minDimension / 2f + 3.dp.toPx() + level * 6.dp.toPx(), style = Stroke(2.dp.toPx() + level * 3.dp.toPx()))
            },
            Alignment.Center,
        ) { Avatar(who, name, s?.avatar ?: me.avatar.takeIf { s == null }, small * 0.62f, Modifier.testTag("tile-face").semantics { hideFromAccessibility() }) }
        if (filmed) LocalFilm.current(picture, s == null && c.front, (if (s != null) Modifier.watching(picture, acts.shows) else Modifier).then(if (lift > 0.dp) Modifier.offset(y = -lift).fillMaxWidth().requiredHeight(tileH + lift * 2) else Modifier.fillMaxSize())) // higher than its place, so that nothing is empty below
        // The light of whose turn it is falls in from the top of their picture.
        if (active) Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(color.copy(alpha = 0.30f), Color.Transparent), 0f, with(androidx.compose.ui.platform.LocalDensity.current) { (tileH * 0.35f).toPx() })))
        if (state != null) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (filmed) 0.45f else 0.18f)), Alignment.Center) {
            Say(state + if (state == "Reconnecting") "\u2026" else "", Type.labelSmall, Modifier.clip(Shape.full).background(p.surface.copy(alpha = 0.9f)).padding(horizontal = 10.dp, vertical = 4.dp), p.text, 1)
        }
        // What the call says of them, small, in the top corner.
        val flag = when {
            s == null -> null
            s.rests && state == null -> R.drawable.ic_wifi_off to "Picture paused"
            s.weak && state == null -> R.drawable.ic_wifi_off to "Weak connection"
            s.here && c.video && !s.camera -> R.drawable.ic_videocam_off to "Camera off"
            else -> null
        }
        if (flag != null && !controls) Row(
            Modifier.align(Alignment.TopStart).padding(6.dp).clip(Shape.full).background(p.surface.copy(alpha = 0.9f)).padding(horizontal = if (tileW < 120.dp) 4.dp else 8.dp, vertical = 3.dp),
            Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
        ) {
            Glyph(flag.first, size = 14.dp, tint = p.text2)
            if (tileW >= 120.dp) Say(flag.second, Type.meta, color = p.text, lines = 1)
        }
        if (cheered != null) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(34.dp).clip(CircleShape).background(p.surface.copy(alpha = 0.94f))) {
            Canvas(Modifier.fillMaxSize().padding(7.dp)) { cheer(cheered.value, Offset.Zero, size.width, p.text, color) }
        }
        // On a strip: as many side by side as make them largest, above the name.
        fun size(across: Int) = minOf(if (slim) 40.dp else key, (tileW - 4.dp) / across - 4.dp, (tileH - 4.dp - if (slim) 44.dp else 0.dp) / (if (slim) (count + across - 1) / across else 1) - 4.dp)
        val across = if (slim) (1..count).maxBy { size(it) } else if (apart) count - 1 else count
        val size = maxOf(size(across), 20.dp)
        if (controls) {
            Buttons(c, acts, timed, !apart, across, size, Modifier.align(Alignment.TopCenter))
            if (apart) Round(R.drawable.ic_call_end, "End the call", p.onDanger, acts.end, p.danger, Modifier.align(Alignment.BottomEnd).padding(4.dp), Modifier.size(key))
        }
        if (s != null && filmed) VoiceThread(s.voice, filmDye(who), Color.White, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp).height(26.dp), who = name, thick = 2.dp)
        if (low) {
            LowPlate(c, s, if (s == null) "You" else name, card, color, active, plate, tileW, if (!controls && tileW < 84.dp) tileW else tileW - if (apart) 56.dp else 10.dp, controls, timed, more, flag != null, cheered == null, acts)
            return@BoxWithConstraints
        }
        if (!controls && !bare && seat >= 0 && tileW < 104.dp) {
            TallPlate(if (s == null) "You" else name, card!!, color, active, s?.muted == true || s == null && c.muted, tileW, tileH, more)
            return@BoxWithConstraints
        }
        // Name and score on the picture, in their seat's colour while it is their turn. Its letters are as large as somebody wants them,
        // as long as its two lines stay below the buttons and the time beside my name leaves room for that.
        val here = LocalDensity.current
        val ruler = rememberTextMeasurer(12)
        val wide = tileW - if (apart && !raised) 56.dp else 12.dp
        val clear = tileH - 12.dp - if (!controls) 0.dp else if (slim) tileH - 50.dp else if (raised) 42.dp + size + 8.dp else size + 8.dp
        val beside = controls && !timed && !slim && !tight
        val called = if (s == null) "You" else name
        val nameStyle = Type.labelSmall.forText(called); val lineStyle = Type.meta
        val grown = remember(here, wide, clear, beside, called, bare) {
            if (bare) here.fontScale else listOf(1.8f, 1.6f, 1.45f, 1.3f, 1.15f, 1f).filter { it < here.fontScale }.let { listOf(here.fontScale) + it }.let { all ->
                all.firstOrNull { scale ->
                    val d = Density(here.density, scale)
                    val n = ruler.measure(called, nameStyle, softWrap = false, maxLines = 1, density = d); val t = ruler.measure("\u00b7 00:00", lineStyle, softWrap = false, maxLines = 1, density = d)
                    with(here) { n.size.height + t.size.height + 6.dp.roundToPx() <= clear.roundToPx() && (!beside || n.size.width + t.size.width + 46.dp.roundToPx() <= wide.roundToPx()) }
                } ?: all.last()
            }
        }
        CompositionLocalProvider(LocalDensity provides Density(here.density, grown), LocalLetters provides grown) { Row(
            Modifier.align(Alignment.BottomStart).padding(6.dp).padding(bottom = if (raised) 42.dp else 0.dp).widthIn(max = wide).testTag("tile-plate").beats(burn, from = PLATE).clip(Shape.s)
                .background(if (active) color else p.surface.copy(alpha = 0.92f))
                .then(if (controls && !timed) Modifier.clickable(onClickLabel = "Open the call page", onClick = acts.page) else Modifier)
                .padding(start = if (seat >= 0) 4.dp else 8.dp, end = if (bare) 4.dp else 8.dp, top = 3.dp, bottom = 3.dp),
            Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
        ) {
            if (seat >= 0) Box(Modifier.size(20.dp).clip(CircleShape).background(Color.White), Alignment.Center) { Mark(seat, 13.dp) }
            val ink = if (active) Color.White else p.text
            // The name comes first: the number stands beside it only where both are whole, else the score stays in words under it.
            val score = card?.points?.takeIf { !bare && !slim && tileW >= 104.dp }
            val probe = app.relay.games.digitsOf(20.dp); val now = LocalDensity.current
            val room = remember(now, wide, called, beside, score != null, s?.muted, c.muted) { with(now) {
                val n = ruler.measure(called, nameStyle.copy(fontSize = nameStyle.fontSize * 0.78f), softWrap = false, maxLines = 1, density = now).size.width.toDp()
                val time = if (beside) ruler.measure("\u00b7 00:00", lineStyle, softWrap = false, maxLines = 1, density = now).size.width.toDp() + 4.dp else 0.dp
                wide - 12.dp - 26.dp - 6.dp - n - time - if (s?.muted == true || s == null && c.muted) 17.dp else 0.dp
            } }
            fun wideAs(high: Dp) = if (score == null) 0.dp else high * (app.relay.games.places(score) * probe.step / probe.high)
            val tall = if (score == null) null else listOf(24.dp, 20.dp, 17.dp).filter { it < 20.dp || tileH >= 88.dp }.firstOrNull { wideAs(it) <= room }
            val counted = score.takeIf { tall != null }
            val tally = counted?.let { app.relay.games.tallyOf(seat, it, color, fly = false) }
            if (!bare) Column(Modifier.weight(1f, fill = false)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Whole(called, Type.labelSmall, Modifier.weight(1f, fill = false), ink, 0.75f)
                    if (beside) Since(c, "\u00b7 ", ink.copy(alpha = 0.85f))
                    if (s?.muted == true || (s == null && c.muted)) Glyph(R.drawable.ic_mic_off, size = 13.dp, tint = ink, label = null)
                }
                val note = card?.let { if (counted != null) it.note.removePrefix(counted.words).removePrefix(" \u00b7 ") else it.note }.orEmpty().let { if (tight || tileW < 104.dp) it.substringBefore(" \u00b7 ") else it }.ifEmpty { if (card == null && s != null) "In the call" else "" }
                val told = answerWords(c, card?.waiting == false).takeIf { controls && !timed }
                if (slim || tight && note.isEmpty()) Since(c, "", ink.copy(alpha = 0.85f))
                else if (told != null) Say(told, Type.meta, color = ink.copy(alpha = 0.85f), lines = 1)
                else if (note.isNotEmpty() && tileH >= 88.dp) Whole(note + if (more > 0) " \u00b7 $more more" else "", Type.meta, color = ink.copy(alpha = 0.85f), least = 0.7f)
                else if (more > 0) Say("$more more in the call", Type.meta, color = ink.copy(alpha = 0.85f), lines = 1)
                else if (counted != null && counted.goal > 0 && tileH >= 88.dp) app.relay.games.ScoreWay(counted, tally!!, 0, if (active) Color.White else color, Modifier.padding(vertical = 2.dp).width(if (tileW >= 150.dp) 72.dp else 44.dp).height(10.dp))
            }
            // The living score, large beside the name, as at the table without a call.
            val points = counted
            if (points != null) {
                if (card?.leads == true && wideAs(tall!!) + 22.dp <= room) Crown(active)
                app.relay.games.ScoreNumber(points, tally!!, if (active) Color.White else color, tall!!)
            }
        } }
    }
}

/**
 * The plate of a high and narrow picture, [across] by [tall]: the sign and the number, and below them the whole name, on one line or on two. Its
 * letters never have less than eleven of the usual size; what somebody has in words stands there only where that is whole too.
 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.TallPlate(called: String, card: RoomCard, color: Color, active: Boolean, muted: Boolean, across: Dp, tall: Dp, more: Int) {
    val p = Ui.c; val here = LocalDensity.current; val ruler = rememberTextMeasurer(24)
    val ink = if (active) Color.White else p.text; val inner = across - 16.dp; val style = Type.labelSmall.forText(called)
    // The largest letters with which every word is whole on two lines; one line where that makes them only a little smaller.
    val scale = remember(here, called, inner, tall) {
        val all = listOf(here.fontScale) + listOf(1.8f, 1.6f, 1.45f, 1.3f, 1.15f, 1f, 0.92f, 0.85f).filter { it < here.fontScale }; val room = with(here) { inner.toPx() } - 1f; val most = with(here) { (tall * 0.42f - 26.dp).toPx() }
        fun fits(k: Float, lines: Int): Boolean {
            val d = Density(here.density, k); if (called.split(' ').any { ruler.measure(it, style, softWrap = false, maxLines = 1, density = d).size.width > room }) return false
            val m = ruler.measure(called, style, maxLines = lines, density = d, constraints = Constraints(maxWidth = room.toInt().coerceAtLeast(1))); return !m.hasVisualOverflow && m.size.height <= most
        }
        val two = all.firstOrNull { fits(it, 2) } ?: 0.85f; val one = all.firstOrNull { fits(it, 1) } ?: 0f
        if (one >= two * 0.84f) one to 1 else two to 2
    }
    val now = remember(here, scale) { Density(here.density, scale.first) }
    val note = card.note.substringBefore(" \u00b7 "); val score = card.points; val probe = app.relay.games.digitsOf(20.dp)
    val said = remember(now, note) { with(here) { ruler.measure(note, Type.meta, softWrap = false, maxLines = 1, density = now).size.width.toDp() } }
    val free = inner - 22.dp - (if (muted) 16.dp else 0.dp) - if (more > 0) 20.dp else 0.dp
    fun wide(h: Dp) = h * (app.relay.games.places(score!!) * probe.step / probe.high)
    CompositionLocalProvider(LocalDensity provides now, LocalLetters provides scale.first) {
        Column(
            Modifier.align(Alignment.BottomStart).padding(4.dp).widthIn(max = across - 8.dp).testTag("tile-plate").beats(app.relay.games.LocalBeat.current?.value?.takeIf { active }, from = PLATE).clip(Shape.s).background(if (active) color else p.surface.copy(alpha = 0.92f)).padding(horizontal = 4.dp, vertical = 3.dp),
            Arrangement.spacedBy(1.dp),
        ) {
            Row(Modifier.heightIn(min = 18.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                Box(Modifier.size(18.dp).clip(CircleShape).background(Color.White), Alignment.Center) { Mark(card.seat, 12.dp) }
                if (score != null) {
                    val high = listOf(20.dp, 17.dp, 15.dp).firstOrNull { wide(it) <= free } ?: 13.dp
                    if (card.leads && wide(high) + 22.dp <= free) Crown(active)
                    app.relay.games.ScoreNumber(score, app.relay.games.tallyOf(card.seat, score, color, fly = false), if (active) Color.White else color, high)
                } else if (note.isNotEmpty() && said <= free) Say(note, Type.meta, color = ink.copy(alpha = 0.9f), lines = 1)
                if (muted) Glyph(R.drawable.ic_mic_off, size = 12.dp, tint = ink, label = null)
                if (more > 0) Say("+$more", Type.meta, color = ink, lines = 1)
            }
            Whole(called, Type.labelSmall, Modifier, ink, 0.9f, scale.second)
            if (score == null && note.isNotEmpty() && said > free && said <= inner) Say(note, Type.meta, color = ink.copy(alpha = 0.9f), lines = 1)
        }
    }
}

/**
 * The plate of a low picture, [high] at the most: one line with the sign, the name and the number (without one, what they have in words). Letters
 * and number are as large as that line allows. On a picture too narrow for all three ([wide] is what the plate may take of [across]) the number
 * stands in the upper corner instead, away from mouth and chin; on my own, where the call's buttons are, it is my name that is left out.
 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.LowPlate(
    c: Call, s: Seat?, called: String, card: RoomCard?, color: Color, active: Boolean, high: Dp, across: Dp, wide: Dp, controls: Boolean, timed: Boolean, more: Int, flagged: Boolean, corner: Boolean, acts: RoomActs,
) {
    val p = Ui.c; val here = LocalDensity.current; val ruler = rememberTextMeasurer(16)
    val bar = !controls && across < 84.dp // on the narrowest pictures the plate is a bar across the whole foot: only so a longer name is whole
    val seat = card?.seat ?: -1; val ink = if (active) Color.White else p.text; val ground = if (active) color else p.surface.copy(alpha = 0.92f)
    val muted = s?.muted == true || s == null && c.muted
    val text = answerWords(c, card?.waiting == false).takeIf { controls && !timed } ?: called
    val name = Type.labelSmall.forText(text)
    val scale = remember(here, high, text) {
        listOf(here.fontScale, 1.8f, 1.6f, 1.45f, 1.3f, 1.15f, 1f, 0.92f).filter { it <= here.fontScale }.firstOrNull { ruler.measure(text, name, softWrap = false, maxLines = 1, density = Density(here.density, it)).size.height <= with(here) { (high - 2.dp).toPx() } } ?: 0.85f
    }
    val least = if (text == called) (0.85f / scale).coerceIn(0.5f, 1f) else 0.7f // eleven of the usual size
    val now = remember(here, scale) { Density(here.density, scale) }
    val note = card?.note.orEmpty().substringBefore(" \u00b7 ")
    val mark = if (seat >= 0) minOf(high - 4.dp, 20.dp) else 0.dp
    val probe = app.relay.games.digitsOf(20.dp); val score = card?.points
    fun number(h: Dp) = h * (app.relay.games.places(score!!) * probe.step / probe.high)
    val sizes = listOf(24.dp, 20.dp, 17.dp, 15.dp, 13.dp, 11.dp).filter { it * 1.35f <= high }
    // What stands on the plate beside the name, and what of the picture is left for it.
    val said = remember(now, note) { with(here) { ruler.measure(note, Type.meta, softWrap = false, maxLines = 1, density = now).size.width.toDp() } }
    val named = remember(now, text) { with(here) { ruler.measure(text, name.copy(fontSize = name.fontSize * least), softWrap = false, maxLines = 1, density = now).size.width.toDp() } }
    val plain = wide - (if (bar) 8.dp else 13.dp) - if (muted) 16.dp else 0.dp
    fun fits(free: Dp): Dp? = if (score != null) sizes.firstOrNull { number(it) <= free } else if (note.isNotEmpty() && said <= free) 0.dp else null
    // The sign alone hides least: it goes up into the corner where that lets the name and the number stand together, or the name be whole.
    // On all narrow pictures alike, so that four of them side by side look the same.
    val up = !controls && seat >= 0 && (across < 104.dp || fits(plain - mark - named - 7.dp) == null && (fits(plain - named - 7.dp) != null || named > plain - mark && named <= plain))
    val room = if (seat >= 0 && !up) plain - mark else plain
    val beside = fits(room - named - 7.dp)
    val has = score != null || note.isNotEmpty()
    val nameless = beside == null && has && controls && text == called && fits(room) != null
    val free = across - (if (bar) 14.dp else 16.dp) - (if (flagged) 24.dp else 0.dp) - if (up) mark + 3.dp else 0.dp
    val above = if (beside == null && !controls && has) fits(free) else null
    val tally = score?.let { app.relay.games.tallyOf(seat, it, color, fly = false) }
    val what: @Composable (Dp, Dp) -> Unit = { tall, left ->
        if (score != null) {
            if (card?.leads == true && left >= number(tall) + 22.dp) Crown(active)
            app.relay.games.ScoreNumber(score, tally!!, if (active) Color.White else color, tall)
        } else Say(note, Type.meta, color = ink.copy(alpha = 0.9f), lines = 1)
    }
    val sign: @Composable () -> Unit = { Box(Modifier.size(mark).clip(CircleShape).background(Color.White), Alignment.Center) { Mark(seat, mark * 0.65f) } }
    CompositionLocalProvider(LocalDensity provides now, LocalLetters provides scale) {
        Row(
            (if (bar) Modifier.align(Alignment.BottomStart).fillMaxWidth() else Modifier.align(Alignment.BottomStart).padding(horizontal = 5.dp, vertical = minOf(5.dp, high / 5)).widthIn(max = wide)).height(high).testTag("tile-plate").beats(app.relay.games.LocalBeat.current?.value?.takeIf { active }, from = PLATE).clip(if (bar) androidx.compose.ui.graphics.RectangleShape else Shape.s).background(ground)
                .then(if (controls && !timed) Modifier.clickable(onClickLabel = "Open the call page", onClick = acts.page) else Modifier)
                .padding(start = if (seat >= 0 && !up || bar) if (bar) 4.dp else 3.dp else 7.dp, end = if (bar) 4.dp else 6.dp, bottom = if (bar) 2.dp else 0.dp), // the frame of a turn and of the winner lies on its foot
            if (bar) Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally) else Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
        ) {
            if (seat >= 0 && !up) sign()
            if (!nameless) Whole(text, Type.labelSmall, Modifier.weight(1f, fill = false), ink, least)
            if (muted) Glyph(R.drawable.ic_mic_off, size = 12.dp, tint = ink, label = null)
            if (nameless) what(fits(room)!!, room) else if (beside != null) what(beside, room - named - 7.dp)
        }
        if (corner && up && above == null && more == 0) Box(Modifier.align(Alignment.TopEnd).padding(5.dp)) { sign() }
        else if (corner && (above != null || more > 0)) Row(
            Modifier.align(Alignment.TopEnd).padding(4.dp).height(high).clip(Shape.s).background(ground).padding(horizontal = 4.dp), Arrangement.spacedBy(3.dp), Alignment.CenterVertically,
        ) {
            if (up) sign()
            if (above != null) what(above, free)
            if (more > 0) Say("+$more", Type.meta, color = ink, lines = 1)
        }
    }
}

/** The call's time beside my name, a part of its own: only this is drawn anew every second. */
@Composable
private fun Since(c: Call, before: String, color: Color) = Say(before + elapsed(c), Type.meta, color = color, lines = 1)

/**
 * The call's buttons on my own picture, in rows of [across]: the time if there is room for it (it opens the call page), microphone, camera,
 * sound and, if [end], hang up. Beside a face made large my picture is a narrow strip: then they stand one below the other.
 */
@Composable
private fun Buttons(c: Call, acts: RoomActs, timed: Boolean, end: Boolean, across: Int, size: Dp, modifier: Modifier) {
    val p = Ui.c
    val m = Modifier.size(size)
    val all = buildList<@Composable () -> Unit> {
        add { Round(if (c.muted) R.drawable.ic_mic_off else R.drawable.ic_mic, if (c.muted) "Unmute" else "Mute", if (c.muted) p.danger else p.text, acts.mute, size = m) }
        add { Round(if (c.camera) R.drawable.ic_videocam else R.drawable.ic_videocam_off, if (c.camera) "Stop video" else "Video", p.text, acts.camera, size = m) }
        acts.route?.let { add { Round(acts.routeIcon, acts.routeWords, p.text, it, size = m) } }
        if (end) add { Round(R.drawable.ic_call_end, "End the call", p.onDanger, acts.end, p.danger, size = m) }
    }
    Column(modifier.fillMaxWidth().padding(4.dp), Arrangement.spacedBy(4.dp), Alignment.End) {
        all.chunked(across).forEachIndexed { n, some ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp, Alignment.End), Alignment.CenterVertically) {
                if (timed && n == 0) {
                    Say(answerWords(c) ?: if (c.rests) "On hold" else elapsed(c), Type.meta, Modifier.clip(Shape.full).background(p.surface.copy(alpha = 0.9f)).clickable(onClickLabel = "Open the call page", onClick = acts.page).padding(horizontal = 8.dp, vertical = 4.dp), p.text, 1)
                    androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                }
                some.forEach { it() }
            }
        }
    }
}

@Composable
private fun Round(@DrawableRes icon: Int, label: String, tint: Color, onClick: () -> Unit, bg: Color = Ui.c.surface.copy(alpha = 0.92f), at: Modifier = Modifier, size: Modifier = Modifier.size(40.dp)) =
    Box(at.then(size).clip(CircleShape).background(bg).clickable(onClickLabel = label, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick), Alignment.Center) {
        Glyph(icon, size = 20.dp, tint = tint, label = label)
    }
