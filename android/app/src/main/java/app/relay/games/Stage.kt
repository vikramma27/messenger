package app.relay.games

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Type
import app.relay.ui.Ui

// The still stage every game stands on. Nothing on it scrolls and nothing changes its place:
// the call strip, the seats, the board, one status line and my controls each have a reserved room,
// and a game fills its rooms without making them grow. On another's turn my controls rest where they are.

/** During a call: the live picture of the person with this account, made by the calls builder. Null: no call. */
val LocalSeatVideo = staticCompositionLocalOf<((String, Modifier) -> (@Composable () -> Unit)?)?> { null }

/** During a call: one thin strip at the top of the table (who is in the call, mute, hang up). Null: no call. */
val LocalCallStrip = compositionLocalOf<(@Composable () -> Unit)?> { null }

private val STRIP = 44.dp

/** A seat's face: the live picture in a call, else the seat's mark on its colour. */
@Composable
fun SeatFace(account: String, modifier: Modifier, seat: Int = -1) {
    val video = LocalSeatVideo.current?.invoke(account, modifier)
    if (video != null) { video(); return }
    Box(modifier.clip(CircleShape).background(Ui.c.surface2), Alignment.Center) { if (seat >= 0) Mark(seat, 16.dp) }
}

/** Everybody at the table in one row of equal places; the one whose turn it is is lit. Fixed height. */
@Composable
fun SeatRow(list: List<SeatChip>, accounts: List<String>, reel: Reel? = null, modifier: Modifier = Modifier) {
    val c = Ui.c
    val fs = LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
    Row(modifier.fillMaxWidth().height(48.dp * fs), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        list.forEach { p ->
            val color = seatColor(p.seat)
            Row(
                Modifier.weight(1f).fillMaxHeight().clip(Shape.s).background(c.surface)
                    .drawBehind {
                        // The handover: a light runs along the next seat while the turn passes to it.
                        val ms = reel?.ms ?: REST
                        val hand = reel?.pace
                        var glow = if (p.active) 1f else 0f
                        if (hand != null && ms != REST && hand.handAt >= 0 && ms >= hand.handAt) {
                            val x = span(ms, hand.handAt, hand.handAt + HANDOVER)
                            glow = if (hand.handTo == p.seat) out3(x) else if (p.active) 1f - x else 0f
                            if (hand.handTo == p.seat && x < 1f) drawRect(color.copy(alpha = 0.22f * (1f - x)), Offset.Zero, Size(size.width * out3(x), size.height))
                        }
                        if (glow > 0f) {
                            drawRoundRect(color.copy(alpha = 0.16f * glow), Offset.Zero, size, CornerRadius(12.dp.toPx()))
                            drawRoundRect(color.copy(alpha = glow), Offset(2.dp.toPx(), size.height - 4.dp.toPx()), Size((size.width - 4.dp.toPx()) * glow, 2.5.dp.toPx()), CornerRadius(2.dp.toPx()))
                        }
                    }
                    .border(1.dp, if (p.active) color else c.line, Shape.s).padding(horizontal = 6.dp)
                    .semantics(mergeDescendants = true) { contentDescription = "${p.name}, ${shapeNames[p.seat % 6]}" + (if (p.note.isNotEmpty()) ", ${p.note}" else "") + if (p.active) ", playing now" else "" },
                Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
            ) {
                SeatFace(accounts.getOrElse(p.seat) { "" }, Modifier.size(30.dp), p.seat)
                Column(Modifier.weight(1f)) {
                    Say(p.name, Type.labelSmall, lines = 1)
                    Say(p.note.ifEmpty { " " }, Type.meta, color = c.text2, lines = 1)
                }
            }
        }
    }
}

/** One line of what is happening, in a room for two lines that never grows. */
@Composable
fun StatusLine(text: String, modifier: Modifier = Modifier, color: androidx.compose.ui.graphics.Color = Ui.c.text2) {
    val h = with(LocalDensity.current) { (Type.bodySmall.lineHeight * 2).toDp() } + 4.dp
    Box(modifier.fillMaxWidth().height(h).testTag("status").semantics { liveRegion = LiveRegionMode.Polite }, Alignment.Center) {
        Say(text, Type.bodySmall, color = color, lines = 2, align = TextAlign.Center)
    }
}

/**
 * The stage. [controls] get [controlsHeight] (grown with large text) at the bottom, in the thumb's reach;
 * the board takes all the rest. Wide screens put the board on the left and seats, status and controls beside it.
 * [over] lies on top of the board (the result card): it never pushes anything.
 */
@Composable
fun GameStage(
    seats: @Composable () -> Unit,
    board: @Composable () -> Unit,
    status: @Composable () -> Unit,
    controls: @Composable () -> Unit,
    controlsHeight: Dp,
    over: @Composable () -> Unit = {},
    square: Boolean = true,
    light: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified,
) = BoxWithConstraints(Modifier.fillMaxSize().testTag("stage").then(if (light.isSpecified) Modifier.world(light) else Modifier)) {
    val strip = LocalCallStrip.current
    val fs = LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
    val wide = maxWidth >= 720.dp || maxWidth > maxHeight
    val ctl = controlsHeight * fs + if (wide && maxHeight >= 600.dp) 48.dp else 0.dp // a tall side column gives the words more room
    val sideWidth = if (maxWidth >= 900.dp) 400.dp else 320.dp
    if (wide) Row(Modifier.fillMaxSize().navigationBarsPadding().padding(8.dp), Arrangement.spacedBy(12.dp)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight(), Alignment.Center) {
            val side = if (square) min(maxWidth, maxHeight) else maxWidth
            Box(Modifier.testTag("board").then(if (square) Modifier.size(side) else Modifier.fillMaxSize())) { board(); Box(Modifier.fillMaxSize().padding(8.dp), Alignment.BottomCenter) { over() } }
        }
        Column(Modifier.width(sideWidth).fillMaxHeight(), Arrangement.spacedBy(8.dp)) {
            if (strip != null) Box(Modifier.fillMaxWidth().height(STRIP)) { strip() }
            seats()
            status()
            Spacer(Modifier.weight(1f))
            Box(Modifier.fillMaxWidth().height(ctl).testTag("controls")) { controls() }
        }
    } else Column(Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        if (strip != null) Box(Modifier.fillMaxWidth().height(STRIP)) { strip() }
        Box(Modifier.widthIn(max = 720.dp)) { seats() }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            val side = if (square) min(min(maxWidth, maxHeight), 640.dp) else maxWidth
            Box(Modifier.testTag("board").then(if (square) Modifier.size(side) else Modifier.fillMaxSize())) { board(); Box(Modifier.fillMaxSize().padding(8.dp), Alignment.BottomCenter) { over() } }
        }
        Box(Modifier.widthIn(max = 720.dp)) { status() }
        Box(Modifier.widthIn(max = 720.dp).fillMaxWidth().height(ctl).testTag("controls")) { controls() }
    }
}

/**
 * The world behind a game: a pool of light in the colour of whose turn it is, falling from above, and a dusk at the edges.
 * It moves only while the turn changes hands (about 600 ms), then rests.
 */
@Composable
private fun Modifier.world(light: androidx.compose.ui.graphics.Color): Modifier {
    val still = Ui.still
    val tint by androidx.compose.animation.animateColorAsState(light, androidx.compose.animation.core.tween(if (still) 0 else 600), label = "world")
    val dusk = Ui.c.text
    return drawWithCache {
        val r = maxOf(size.width, size.height) * 0.75f
        val pool = androidx.compose.ui.graphics.Brush.radialGradient(listOf(tint.copy(alpha = 0.20f), tint.copy(alpha = 0.06f), androidx.compose.ui.graphics.Color.Transparent), Offset(size.width / 2, size.height * 0.28f), r)
        val edge = androidx.compose.ui.graphics.Brush.radialGradient(listOf(androidx.compose.ui.graphics.Color.Transparent, dusk.copy(alpha = 0.07f)), Offset(size.width / 2, size.height / 2), maxOf(size.width, size.height) * 0.8f)
        onDrawBehind { drawRect(pool); drawRect(edge) }
    }
}
