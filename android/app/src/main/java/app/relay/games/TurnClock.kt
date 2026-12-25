package app.relay.games

import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.PowerManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.relay.R
import app.relay.core.Room as Table
import app.relay.ui.Say
import app.relay.ui.Tap
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.haptics
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

// The turn clock: the shuttle. Each turn a shuttle crosses the loom along the seam over the words of the table, laying a weft
// thread in the dye of whose turn it is, over and under the warp; every warp thread is a second. Calm while it glides; in the
// last third the warp ahead draws tight and stands taller; the last five warp threads are plucked one by one as the shuttle
// passes them (a pulse, and on my own turn a tick and a touch). Time up: the reed beats the row in, a flash along the whole
// width, and the word "Time". The light then walks to the next seat as at any handover.

/**
 * What the service said about the running turn clock; a new object for each word from the service. When [left] is more than
 * [total] the excess is a count-in before the first turn, shared by everybody: the seconds count down to the start.
 */
/** [at]: when [left] was true, on the app's own clock (mono). A [total] of 0: only the count-in, no turn is timed. */
class ClockNow(val total: Long, val left: Long, val mine: Boolean, val who: String, val at: Long = app.relay.core.mono())

/** Given by the page while a turn clock runs; the stage's status room shows it. Nobody gives it when the table plays without one. */
val LocalTurnClock = compositionLocalOf<ClockNow?> { null }

/** The dye of whose turn it is, given by the stage. */
internal val LocalStageLight = compositionLocalOf { Color.Unspecified }

/**
 * The running clock of a table that plays against the clock in seconds, or null (no clock, a clock in days, the game not on).
 * [total]: the turn's whole time when the service says it, else the smallest of the usual lengths that holds what is left.
 */
@Composable
fun clockOf(t: Table?, on: Boolean, total: Long = 0L): ClockNow? {
    if (t == null || !on || t.clock <= 0 && !t.quick && t.startsIn <= 0 || t.status != "playing" || t.timeLeft <= 0 && t.startsIn <= 0) return null
    val mine = t.myTurn() || (t.kind == "words" && t.you >= 0 && t.game?.objs("legal").orEmpty().isNotEmpty())
    val turn = t.game?.int("turn") ?: -1
    val who = if (t.kind == "words" || turn < 0) "Everybody" else nameAt(seatNames(t), turn)
    return remember(t.rev, t.timeLeft, t.startsIn, t.got, mine) {
        // Counted from when this phone heard it (less the way), not from when the page got round to it; a count-in comes first.
        val gone = if (t.got > 0) (app.relay.core.mono() - t.got).coerceAtLeast(0) else 0L
        // Four words begin together also without a timer: then there is a count-in and nothing after it ([ClockNow.total] is 0).
        val whole = if (total > 0 || t.clock <= 0 && !t.quick) total else listOf(10_000L, 15_000L, 30_000L, 60_000L).firstOrNull { it >= t.timeLeft } ?: t.timeLeft
        ClockNow(whole, t.startsIn.coerceAtLeast(0) + t.timeLeft - gone, mine, who)
    }
}

/** Which game's world the stage shows, given by the stage. */
internal val LocalStageKind = compositionLocalOf { "" }

/** Room kept at each side of the status words for the seconds, so the words never move when a clock comes or goes. */
internal val CLOCK_SIDE = 40.dp

private const val PLUCK = 5      // the rush: the last five seconds
private const val UP_MS = 1400L  // how long "time is up" stays
private const val MEND = 400f    // a correction from the service is mended in over this long, never a jump

private enum class Phase { COUNT, CALM, CLOSE, RUSH, UP }

/**
 * The turn clock. The times of [now] in ms; its left is what the service said when it arrived: it counts down from there on the
 * frame clock, and a new value is mended in without a jump. Draws into the box it is given: the weft along its top edge,
 * the seconds at its end. Nothing runs when it is not on screen.
 */
@Composable
fun TurnClock(now: ClockNow, kind: String, modifier: Modifier) {
    val total = now.total
    val mine = now.mine
    val who = now.who
    val c = Ui.c
    val context = LocalContext.current
    val saver = remember { context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true }
    val still = Ui.still || saver
    val life = LocalLifecycleOwner.current.lifecycle
    val tap = haptics()
    val light = LocalStageLight.current.takeIf { it.isSpecified } ?: c.ink
    val whole = total.coerceAtLeast(1000L)
    val clock = remember { Shuttle() }
    LaunchedEffect(now) { // each word from the service starts it again, also when the next turn has exactly the same time
        clock.arrive(now.left)
        if (now.left > total) {
            // The count-in: only the seconds change, once a second; nothing is woven yet, so no frame runs for it.
            var f = clock.frame
            clock.tick(f)
            while (clock.rest(f) > total) { val wait = ((clock.rest(f) - total - 1) % 1000) + 1; delay(wait); f += wait; clock.tick(f) }
            clock.arrive(clock.rest(f))
        }
        if (still) {
            // Plain: the seconds only, once a second.
            var f = clock.frame
            clock.tick(f)
            while (clock.rest(f) > -UP_MS) { val wait = ((clock.rest(f) % 1000) + 1000) % 1000 + 1; delay(wait); f += wait; clock.tick(f) }
        } else {
            while (true) { withFrameMillis { clock.tick(it) }; if (clock.rest(clock.frame) <= -UP_MS) break }
        }
    }
    val secs by remember { derivedStateOf { ((clock.rest(clock.frame) + 999) / 1000).coerceAtLeast(0).toInt() } }
    val phase by remember(whole) {
        derivedStateOf {
            val r = clock.rest(clock.frame)
            when { r > whole -> Phase.COUNT; r <= 0 -> Phase.UP; r <= PLUCK * 1000L -> Phase.RUSH; r <= whole / 3 -> Phase.CLOSE; else -> Phase.CALM }
        }
    }
    // Said aloud only at the start, at ten, at five and when time is up.
    val said by remember(who, mine) {
        derivedStateOf {
            val s = secs
            when {
                phase == Phase.UP -> "Time is up."
                phase == Phase.COUNT -> "Get ready."
                s <= 5 && whole > 6000 -> "5 seconds left."
                s <= 10 && whole > 11000 -> "10 seconds left."
                else -> (if (mine) "Your turn, " else "$who's turn, ") + "${(whole + 999) / 1000} seconds."
            }
        }
    }
    // My own turn only: in the rush a soft tick and a touch on each second, and one at the end; following the app's switches.
    val pool = remember(mine) { if (mine) SoundPool.Builder().setMaxStreams(1).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build() else null }
    val pluck = remember(pool) { pool?.load(context, R.raw.pluck, 1) ?: 0 }
    DisposableEffect(pool) { onDispose { pool?.release() } }
    LaunchedEffect(secs, phase, mine) {
        if (!mine || !life.currentState.isAtLeast(Lifecycle.State.RESUMED) || clock.fresh()) return@LaunchedEffect
        val loud = context.getSystemService(AudioManager::class.java)?.ringerMode == AudioManager.RINGER_MODE_NORMAL
        if (phase == Phase.RUSH && secs in 1..PLUCK) { tap.play(Tap.THRESHOLD); if (loud) pool?.play(pluck, 0.18f, 0.18f, 1, 0, 2f) }
        if (phase == Phase.UP && secs == 0) { tap.play(Tap.LOCK); if (loud) pool?.play(pluck, 0.3f, 0.3f, 1, 0, 0.75f) }
    }

    val fs = LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
    Box(modifier.clearAndSetSemantics { contentDescription = said; liveRegion = LiveRegionMode.Polite }) {
        Canvas(Modifier.fillMaxSize()) {
            val rest = clock.rest(clock.frame)
            weave(kind, whole, rest, light, c.lineStrong, c.text2, mine, still, CLOCK_SIDE.toPx() * fs)
        }
        // The seconds, at the end of the weft: words for those who need them, not colour alone.
        Box(Modifier.width(CLOCK_SIDE * fs).fillMaxHeight().align(Alignment.CenterEnd), Alignment.Center) {
            val rush = phase == Phase.RUSH
            Say(
                if (phase == Phase.UP) "Time" else if (phase == Phase.COUNT) "${(secs - (whole / 1000).toInt()).coerceAtLeast(1)}" else "${secs}s",
                (if (rush || phase == Phase.UP || phase == Phase.COUNT) Type.label else Type.labelSmall).copy(fontWeight = if (rush || phase == Phase.COUNT) FontWeight.Bold else FontWeight.Medium),
                Modifier.graphicsLayer {
                    if (still || !rush) return@graphicsLayer
                    val f = 1f - ((clock.rest(clock.frame) % 1000 + 1000) % 1000) / 1000f // 0 at a second's start
                    val s = 1f + 0.18f * exp(-6f * f); scaleX = s; scaleY = s
                },
                color = if (phase == Phase.CALM) c.text2 else if (mine) light else c.text,
                lines = 1,
            )
        }
    }
}

/** The clock's time on the frame clock; holds no state of its own but the frame, which only the draw phase reads. */
private class Shuttle {
    var frame by mutableLongStateOf(0L)
    private var t0 = -1L
    private var left0 = 0L
    private var off0 = 0L
    private var first = true
    fun arrive(left: Long) {
        val was = rest(frame)
        off0 = if (t0 >= 0 && was > 0) was - left else 0 // only a running clock is mended: one that is up starts anew, or it would end at once
        if (t0 >= 0) first = false
        left0 = left; t0 = -1
    }
    fun tick(f: Long) { if (t0 < 0) t0 = f; frame = f }
    fun fresh() = first && t0 < 0
    fun rest(f: Long): Long {
        val gone = if (t0 < 0) 0L else (f - t0).coerceAtLeast(0) // the frame time can come before the arrival: never run backwards
        val mend = (1f - gone / MEND).coerceIn(0f, 1f)
        return left0 - gone + (off0 * mend).toLong()
    }
}

private val shuttlePath = Path()

/** One row of weaving along the top edge: warp threads for the seconds, the weft laid behind the shuttle. */
private fun DrawScope.weave(kind: String, total: Long, rest: Long, dye: Color, line: Color, ink: Color, mine: Boolean, still: Boolean, side: Float) {
    val y = -3.dp.toPx() // in the gap above the words, not over their first line
    val x0 = side // the room at the start holds the cheer key
    val x1 = size.width - side
    if (x1 <= x0) return
    val n = (total / 1000).toInt().coerceIn(1, 60)
    val step = (x1 - x0) / n
    val p = (1f - rest.toFloat() / total).coerceIn(0f, 1f)
    val up = if (rest <= 0) (-rest / UP_MS.toFloat()).coerceIn(0f, 1f) else 0f
    if (up >= 1f) return
    val fade = 1f - up
    val close = rest <= total / 3
    val rush = rest <= PLUCK * 1000L && rest > 0
    val xs = if (still) x0 + (x1 - x0) * ((total - ((rest + 999) / 1000) * 1000).toFloat() / total).coerceIn(0f, 1f) else x0 + (x1 - x0) * p
    val weft = (if (close) 3f else 2.2f).dp.toPx() + if (rush) 1f.dp.toPx() else 0f
    val alpha = (if (mine) 1f else 0.75f) * (if (close) 1f else 0.7f) * fade
    // The warp: one thread for each second; ahead of the shuttle they stand taller as the end draws near.
    fun warp(k: Int) {
        val x = x0 + (k + 0.5f) * step
        val ahead = x > xs
        var h = (if (ahead && close) 5f else 3.5f).dp.toPx()
        // The last five are plucked as the shuttle passes: a short, dying shiver.
        var shiver = 0f
        val sec = n - k // which second this thread stands for, counted from the end
        if (!still && sec <= PLUCK && !ahead) {
            val since = (sec * 1000L - rest).toFloat() // ms since the shuttle passed it
            if (since in 0f..700f) { shiver = sin(since / 1000f * 2f * PI.toFloat() * 9f) * exp(-since / 160f) * 2.5f.dp.toPx(); h *= 1.4f }
        }
        if (rush && ahead && sec <= PLUCK) h *= 1.3f
        val col = if (ahead && rush) dye.copy(alpha = 0.55f * fade) else line.copy(alpha = (if (ahead) 0.9f else 0.6f) * fade)
        if (shiver == 0f) drawLine(col, Offset(x, y - h * 0.3f), Offset(x, y + h), 1.dp.toPx())
        else {
            shuttlePath.reset(); shuttlePath.moveTo(x, y - h * 0.3f); shuttlePath.quadraticTo(x + shiver, y + h * 0.35f, x, y + h)
            drawPath(shuttlePath, dye.copy(alpha = fade), style = Stroke(1.2f.dp.toPx()))
        }
    }
    // Under-crossings first, the weft over them, then the warp that lies over the weft: over, under, over.
    for (k in 0 until n) if (k % 2 == 1) warp(k)
    val end = if (up > 0f) x1 else xs
    if (end > x0) {
        val beat = if (up > 0f) (1f - up) else 0f
        drawLine(dye.copy(alpha = alpha), Offset(x0, y), Offset(end, y), weft, StrokeCap.Round)
        if (beat > 0f) drawLine(Color.White.copy(alpha = 0.6f * beat * beat), Offset(x0, y), Offset(x1, y), weft * (1f + 2f * beat), StrokeCap.Round)
        // Where the weft passes under a warp thread it shows a gap of the ground, so the row reads as woven.
        if (kind == "ludo") for (k in 0 until n) if (k % 2 == 0) {
            val x = x0 + (k + 0.5f) * step
            if (x < end) drawLine(Color.White.copy(alpha = 0.5f * fade), Offset(x - step * 0.18f, y), Offset(x - step * 0.05f, y), weft * 0.5f) // a stitch's sheen
        }
    }
    for (k in 0 until n) if (k % 2 == 0) warp(k)
    if (up > 0f) return
    // The shuttle, in the shape of each world, with a soft light that beats once a second in the rush.
    val r = 3.5f.dp.toPx()
    val frac = ((rest % 1000) + 1000) % 1000 / 1000f // 1 at a second's start, falling to 0
    if (rush && !still) drawCircle(dye.copy(alpha = 0.35f * frac), r * (1.6f + 2.2f * (1f - frac)), Offset(xs, y))
    when (kind) {
        "ludo" -> { // a needle, eye behind
            drawLine(ink, Offset(xs - r * 3f, y), Offset(xs + r * 1.2f, y), 1.4f.dp.toPx(), StrokeCap.Round)
            drawCircle(ink, r * 0.55f, Offset(xs - r * 2.4f, y), style = Stroke(1.dp.toPx()))
        }
        "beads" -> { drawCircle(dye, r * 1.15f, Offset(xs, y)); drawCircle(Color.White.copy(alpha = 0.7f), r * 0.35f, Offset(xs - r * 0.4f, y - r * 0.4f)) }
        "boxes" -> { // a pin, its head first
            drawLine(ink, Offset(xs - r * 3.2f, y), Offset(xs, y), 1.3f.dp.toPx(), StrokeCap.Round)
            drawCircle(dye, r * 1.05f, Offset(xs, y)); drawCircle(Color.White.copy(alpha = 0.7f), r * 0.32f, Offset(xs - r * 0.35f, y - r * 0.35f))
        }
        "vannam" -> { // a lamp's spark
            drawCircle(Color(0xFFFFD27A).copy(alpha = 0.45f), r * 1.8f, Offset(xs, y))
            drawCircle(Color(0xFFFFE6A8), r * 0.75f, Offset(xs, y))
        }
        "carrom" -> { drawCircle(dye, r * 1.3f, Offset(xs, y)); drawCircle(Color.White.copy(alpha = 0.9f), r * 0.75f, Offset(xs, y), style = Stroke(1.dp.toPx())) } // a small striker
        "pairs" -> { // a small folded cloth
            drawRoundRect(dye, Offset(xs - r * 1.15f, y - r * 1.25f), androidx.compose.ui.geometry.Size(r * 2.3f, r * 2.5f), androidx.compose.ui.geometry.CornerRadius(r * 0.35f))
            drawLine(Color.White.copy(alpha = 0.8f), Offset(xs, y - r * 1.05f), Offset(xs, y + r * 1.05f), 1.dp.toPx())
        }
        "words" -> drawLine(ink, Offset(xs, y - r * 1.2f), Offset(xs, y + r * 2.2f), 1.6f.dp.toPx(), StrokeCap.Round) // a caret
        else -> drawCircle(dye, r, Offset(xs, y))
    }
}
