package app.relay.calls

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.relay.ui.LocalLooks
import app.relay.ui.Night
import app.relay.ui.Ui
import org.webrtc.AudioTrackSink
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Who speaks in a call, shown as what a voice is everywhere in this app: thread spun from two strands. It comes out of the
 * middle under their picture (or out of their name, where several people share the screen) and runs outwards; it opens as
 * wide as the voice was loud at that moment, so what one sees is the voice itself. When they fall silent the thread is
 * drawn tight and goes. Only how loud a voice is comes here; the sound itself is kept nowhere, unless this person records the
 * call (record/Tape.kt).
 */

/** How loud one person was in the last seconds: [PACE] values a second, 0 to 1. Written where the sound arrives, read while drawing. */
@Stable
class Voice {
    private val past = FloatArray(KEPT)
    /** All values so far; the newest is at [count] - 1. */
    @Volatile private var count = 0
    @Volatile internal var last = 0L
        private set
    private var loudFor = 0
    private var stillFor = 0

    /** Whether they are speaking: not at a single knock, and not off in the pause between two words. */
    var speaks by mutableStateOf(false)
        private set

    /** [over]: how loud it has to be to count; higher for one's own microphone while the others are heard in the room. */
    fun add(loud: Float, over: Float = ENOUGH, now: Long = System.nanoTime()) {
        val v = loud.coerceIn(0f, 1f)
        past[count % KEPT] = v
        last = now
        count++
        if (v >= over) { loudFor++; stillFor = 0 } else { stillFor++; if (stillFor > 2) loudFor = 0 }
        if (!speaks && loudFor >= 3) speaks = true
        else if (speaks && stillFor >= REST) speaks = false
    }

    /** Nothing arrives any more (muted, on hold, the connection is gone): nobody speaks. */
    fun rest() { loudFor = 0; stillFor = REST; if (speaks) speaks = false }

    /** Called now and then by the call: a voice from which nothing came for a second is not speaking. */
    fun look(now: Long = System.nanoTime()) { if (speaks && now - last > 1_000_000_000L) rest() }

    /** How loud it was [back] values ago, smoothly between two of them. */
    fun near(back: Float): Float {
        val n = count
        if (n == 0) return 0f
        val b = back.coerceAtLeast(0f); val i = b.toInt(); val k = b - i
        fun one(j: Int): Float = if (j >= n || j >= KEPT - 2) 0f else past[(n - 1 - j) % KEPT]
        return one(i) * (1 - k) + one(i + 1) * k
    }

    /** The part of a step that has passed since the last value: what is drawn glides instead of jumping. */
    fun since(now: Long): Float = ((now - last).toFloat() / STEP).coerceIn(0f, 1f)

    companion object {
        /** Values a second. */
        const val PACE = 20
        private const val STEP = 1_000_000_000f / PACE
        private const val KEPT = 96
        /** About a whisper close to the microphone. */
        const val ENOUGH = 0.25f
        /** Above what a loudspeaker brings back into one's own microphone. */
        const val ABOVE_ECHO = 0.62f
        private const val REST = 14

        /** From how strong a sound is (0 to 1) to how loud it seems: 50 decibels under the loudest is nothing, 10 under it is all. */
        fun loud(strength: Double): Float = if (strength <= 0.0) 0f else ((20 * log10(strength) + 50) / 40).coerceIn(0.0, 1.0).toFloat()
    }
}

/** Measures sound while it passes: every twentieth of a second one number for how loud it was. Nothing of the sound is kept. */
internal class Meter(private val told: (Float) -> Unit) : AudioTrackSink {
    private var sum = 0.0
    private var n = 0
    private var frames = 0

    override fun onData(audioData: ByteBuffer, bitsPerSample: Int, sampleRate: Int, numberOfChannels: Int, numberOfFrames: Int, absoluteCaptureTimestampMs: Long) {
        if (bitsPerSample != 16) return
        audioData.order(ByteOrder.nativeOrder())
        val all = min(numberOfFrames * numberOfChannels, audioData.capacity() / 2)
        var i = 0
        while (i < all) { one(audioData.getShort(i * 2).toInt()); i += EACH }
        passed(numberOfFrames, sampleRate)
    }

    /** The same for the bytes of this phone's own microphone. */
    fun bytes(data: ByteArray, rate: Int, channels: Int) {
        val all = data.size / 2
        var i = 0
        while (i < all) { one((data[i * 2].toInt() and 0xff) or (data[i * 2 + 1].toInt() shl 8)); i += EACH }
        passed(all / max(1, channels), rate)
    }

    private fun one(sample: Int) { val x = sample / 32768.0; sum += x * x; n++ }

    private fun passed(more: Int, rate: Int) {
        frames += more
        if (rate <= 0 || frames < rate / Voice.PACE) return
        told(Voice.loud(sqrt(sum / max(1, n))))
        sum = 0.0; n = 0; frames = 0
    }

    private companion object { const val EACH = 4 } // every fourth sample says as much about the loudness
}

/** The colour of somebody's thread over a moving picture: the lighter dyes of the night, whatever the theme is. */
@Composable
internal fun filmDye(id: String): Color = Night.dyes[LocalLooks.current.dye(id)].solid

/** Drawn at thirty pictures a second only while somebody speaks and the page is seen. */
@Composable
private fun beat(on: Boolean): () -> Long {
    val seen = awake()
    val t = remember { mutableLongStateOf(0L) }
    LaunchedEffect(on, seen) {
        if (!on || !seen) return@LaunchedEffect
        var last = 0L
        while (true) withInfiniteAnimationFrameNanos { if (it - last > 30_000_000) { last = it; t.longValue = System.nanoTime() } }
    }
    return { t.longValue }
}

/** Where a voice comes out of: the middle, to both sides, or the left end. */
enum class Out { MIDDLE, START }

/**
 * The voice as thread. Nothing is drawn while [voice] is silent; [who] is what a screen reader finds there while it is not.
 * [color] is the colour of the one who speaks, [light] the second strand.
 */
@Composable
fun VoiceThread(voice: Voice, color: Color, light: Color, modifier: Modifier, out: Out = Out.MIDDLE, who: String = "", thick: Dp = 3.dp) {
    val still = Ui.still
    val on = voice.speaks
    val open by animateFloatAsState(if (on) 1f else 0f, if (still) snap() else tween(if (on) 160 else 420), label = "voice")
    if (open <= 0f && !on) return
    val time = beat(!still)
    val p = remember { Threads() }
    Canvas(modifier.then(if (on && who.isNotEmpty()) Modifier.semantics { contentDescription = "$who is speaking" } else Modifier.clearAndSetSemantics { })) {
        val now = time()
        val past = voice.since(now)
        voiceThread(p, { d -> if (still) 0.75f * (0.55f + 0.45f * sin(d * 0.9f)) else voice.near(d + 1 - past) }, if (still) 0f else (now % HOUR) / 1e9f, open, color, light, out, thick.toPx())
    }
}

private const val HOUR = 3_600_000_000_000L // a float keeps the turn of the strands smooth only for small numbers

/** The paths of one voice; made once. */
internal class Threads { val under = Path(); val whole = Path(); val over = Path() }

/** [loud] says how loud it was so many values ago. */
internal inline fun DrawScope.voiceThread(p: Threads, loud: (Float) -> Float, t: Float, open: Float, color: Color, light: Color, out: Out, wide: Float) {
    val mid = size.height / 2
    val from = if (out == Out.MIDDLE) size.width / 2 else 0f
    val far = if (out == Out.MIDDLE) size.width / 2 else size.width
    if (far <= 0f) return
    val step = 1.5.dp.toPx(); val pace = 6.dp.toPx() // how far the thread runs in one value
    val pitch = 30.dp.toPx() // one full twist
    val high = (mid - wide).coerceAtLeast(0f)
    for (side in if (out == Out.MIDDLE) SIDES else ONE) {
        p.under.rewind(); p.whole.rewind(); p.over.rewind()
        var d = 0f; var first = true; var above = false
        while (d <= far) {
            val edge = min(1f, (far - d) / (far * 0.35f)) // it thins out before the edge of the picture
            val near = min(1f, 0.35f + d / (10.dp.toPx())) // and comes out of one point
            val a = high * loud(d / pace) * edge * near * open
            val turn = (d / pitch - t * 0.9f) * 2 * PI.toFloat()
            val x = from + side * d; val y = a * sin(turn)
            val up = sin(turn + PI.toFloat() / 2) > 0
            if (first) p.whole.moveTo(x, mid - y) else p.whole.lineTo(x, mid - y)
            val q = if (up) p.over else p.under
            if (first || up != above) { q.moveTo(x, mid + y) } else q.lineTo(x, mid + y)
            if (!first && up != above) (if (above) p.over else p.under).lineTo(x, mid + y) // no gap where the strands change places
            above = up; first = false
            d += step
        }
        val s = Stroke(wide, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val dark = Stroke(wide + 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val shade = Color.Black.copy(alpha = 0.28f * open)
        drawPath(p.under, shade, style = dark); drawPath(p.under, color, alpha = open, style = s)
        drawPath(p.whole, shade, style = dark); drawPath(p.whole, light, alpha = open, style = s)
        drawPath(p.over, shade, style = dark); drawPath(p.over, color, alpha = open, style = s)
    }
}

internal val SIDES = intArrayOf(-1, 1)
internal val ONE = intArrayOf(1)

/** A frame of thread round the picture or the name of whoever speaks; it swells with the voice. */
@Composable
fun Modifier.voiceFrame(voice: Voice, color: Color, round: Dp, least: Dp = 2.dp): Modifier {
    val still = Ui.still
    val on = voice.speaks
    val open by animateFloatAsState(if (on) 1f else 0f, if (still) snap() else tween(if (on) 160 else 420), label = "frame")
    if (open <= 0f && !on) return this
    val time = beat(!still)
    return drawWithContent {
        drawContent()
        val now = time()
        val w = least.toPx() * (1f + if (still) 0.5f else 1.2f * voice.near(1 - voice.since(now)))
        drawRoundRect(color, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius((round.toPx() - w / 2).coerceAtLeast(0f)), Stroke(w), open)
    }
}
