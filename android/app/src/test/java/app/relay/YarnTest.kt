package app.relay

import android.provider.Settings.Global
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Theme
import app.relay.ui.AppTheme
import app.relay.ui.Bobbin
import app.relay.ui.Glyph
import app.relay.ui.Loud
import app.relay.ui.Loudness
import app.relay.ui.Recorder
import app.relay.ui.Glide
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Spinning
import app.relay.ui.Strands
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.YarnLine
import app.relay.ui.yarnRing
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sin

/** The voice as yarn (ui/Yarn.kt) with a paused clock: recording and hearing, day and night and without movement, in build/shots/yarn; and what it is reckoned from. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h892dp-xhdpi")
class YarnTest {
    @get:Rule val rule = createComposeRule()

    /** A made-up voice: words with pauses between them. */
    private fun voice(n: Int) = List(n) { i -> val u = i / n.toFloat(); (8 + 90 * abs(sin(u * 19)) * abs(sin(u * 47 + 1)) * (0.45f + 0.55f * abs(sin(u * 5 + 0.4f)))).toInt() }
    private val short = Recorder.wave(voice(60))
    private val long = Recorder.wave(voice(1200))

    private fun moving() = Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
    private fun pass(ms: Long) { var left = ms; while (left > 0) { val s = minOf(left, 16L); rule.mainClock.advanceTimeBy(s); left -= s } }

    private class Look(val what: Int, val night: Boolean, val still: Boolean)
    private var look by mutableStateOf<Look?>(null)
    private var set = false
    private fun shoot(name: String, what: Int, night: Boolean, still: Boolean = false) {
        moving(); rule.mainClock.autoAdvance = false
        look = Look(what, night, still)
        if (!set) { set = true; rule.setContent { look?.let { l -> androidx.compose.runtime.key(l) { AppTheme(if (l.night) Theme.DARK else Theme.LIGHT, 1f, l.still) { Lab(l) } } } } }
        pass(700)
        rule.onNodeWithTag("lab").captureRoboImage("build/shots/yarn/$name.png")
    }

    @Composable private fun Lab(l: Look) = Column(Modifier.testTag("lab").width(412.dp).background(if (l.what == 2) Color(0xFF101010) else Ui.c.bg).padding(16.dp), Arrangement.spacedBy(10.dp)) {
        when (l.what) { 0 -> Heard(); 1 -> Recorded(); else -> Rings(l.still) }
    }

    @Composable private fun Heard() {
        listOf(Triple("Not heard yet", null, false), Triple("Just begun", 300L, true), Triple("A third", 9_000L, true), Triple("Paused", 16_000L, false), Triple("Nearly over", 26_500L, true)).forEachIndexed { i, (words, at, plays) ->
            Say(words, Type.meta, color = Ui.c.text2)
            listOf(false, true).forEach { mine -> Piece(if (i % 2 == 0) long else short, at, plays, mine) }
        }
        Say("A sound file nobody has measured", Type.meta, color = Ui.c.text2)
        Piece("", 12_000L, true, false)
    }

    @Composable private fun Piece(wave: String, at: Long?, plays: Boolean, mine: Boolean) {
        val back = if (mine) Ui.dye.solid else Ui.c.surface; val ink = if (mine) Ui.dye.onSolid else Ui.c.text
        Row(Modifier.width(300.dp).clip(RoundedCornerShape(20.dp)).background(back).padding(8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Bobbin(1f - (at ?: 0L) / 30_000f, plays, 1f, if (mine) Ui.dye.onSolid else Ui.dye.solid, if (mine) Ui.dye.solid else Ui.dye.onSolid, Modifier.size(44.dp).clip(Shape.full)) {
                Glyph(if (plays) R.drawable.ic_pause else R.drawable.ic_play_arrow, tint = if (mine) Ui.dye.solid else Ui.dye.onSolid)
            }
            YarnLine(wave, 30_000L, at, plays, 1f, ink, back, Modifier.weight(1f)) {}
        }
    }

    @Composable private fun Recorded() {
        fun loud(n: Int, by: Float) = voice(200).takeLast(n).map { it / 100f * by }
        listOf(
            "The first moment" to Take(loud(6, 0.8f), 6, 0.7f, 300L, false, 0f), "A quiet voice" to Take(loud(120, 0.2f), 300, 0.12f, 15_000L, false, 0f),
            "A loud voice" to Take(loud(120, 1f), 300, 0.95f, 15_000L, false, 0f), "Paused" to Take(loud(120, 0.8f), 700, 0f, 35_000L, true, 0f),
            "On the way to throwing it away" to Take(loud(120, 0.8f), 700, 0.6f, 35_000L, false, 0.5f), "Let go here and it is gone" to Take(loud(120, 0.8f), 700, 0.6f, 35_000L, false, 1f),
            "Two minutes" to Take(loud(120, 0.8f), 2_400, 0.6f, 120_000L, false, 0f),
        ).forEach { (words, k) ->
            Say(words, Type.meta, color = Ui.c.text2)
            Spinning(k.loud, k.count, k.level, k.millis, k.rests, k.cut, if (k.rests) Ui.c.text3 else Ui.c.ink, Ui.c.bg, Ui.c.danger, Modifier.fillMaxWidth().height(36.dp))
        }
    }
    private class Take(val loud: List<Float>, val count: Int, val level: Float, val millis: Long, val rests: Boolean, val cut: Float)

    @Composable private fun Rings(still: Boolean) {
        val p = Strands()
        listOf(short to 0f, long to 0.35f, long to 0.92f).forEach { (wave, at) ->
            val loud = Loud(Recorder.bars(wave).toFloatArray())
            Box(Modifier.fillMaxWidth(), Alignment.Center) { Canvas(Modifier.size(248.dp)) { yarnRing(p, loud, size.minDimension / 2 - 13.dp.toPx(), at, !still && at > 0f, 4_321L, Color(0xFFB9B4F2), Color(0xFF101010)) } }
        }
    }

    @Test fun heardByDay() = shoot("heard-light", 0, false)
    @Test fun heardByNight() = shoot("heard-dark", 0, true)
    @Test fun heardWithoutMovement() = shoot("heard-still", 0, false, still = true)
    @Test fun recordedByDay() = shoot("recorded-light", 1, false)
    @Test fun recordedByNight() = shoot("recorded-dark", 1, true)
    @Test fun recordedWithoutMovement() = shoot("recorded-still", 1, false, still = true)
    @Test fun theRing() { shoot("ring", 2, true); shoot("ring-still", 2, true, still = true) }

    @Test fun theEyeRunsSmoothlyBetweenTwoReportsOfThePlayer() {
        val run = Glide()
        run.rest(1_000)
        var before = run.at; var most = 0f
        for (k in 0..120) { // two seconds at 60 pictures a second; the player speaks ten times a second
            val t = 5_000L + k * 16
            val now = run.go(t, 1_000L + (k / 6) * 96, 1f)
            assertTrue("never back: $before, $now", now >= before - 0.5f)
            if (k > 2) most = maxOf(most, now - before)
            before = now
        }
        assertTrue("no jump: $most", most < 40f)
        assertEquals(2_920f, run.at, 120f)
        assertEquals("a jump by the person is followed at once", 60_000f, run.go(7_000, 60_000, 1f), 1f)
        run.rest(5); assertEquals(5f, run.at, 0f)
    }

    @Test fun aSoundWithoutAMeasureIsAnEvenYarn() {
        val none = Loud(FloatArray(0)); assertEquals(none.at(0.1f), none.at(0.9f), 0f)
        val two = Loud(floatArrayOf(0f, 1f)); assertEquals(0.5f, two.at(0.5f), 0.001f); assertEquals(1f, two.at(3f), 0f); assertEquals(0f, two.at(-1f), 0f)
        assertEquals("nothing sent, nothing shown", 0, Recorder.bars("").size)
        assertEquals("not readable", 0, Recorder.bars("!!").size)
    }

    @Test fun aLongerVoiceHasMoreMeasuresAndAlwaysFitsTheMessage() {
        assertEquals(24, Recorder.bars(short).size)
        assertEquals(110, Recorder.bars(long).size)
        assertTrue("${long.length} characters, 400 are taken", long.length <= 400)
        assertEquals("the loudest is the measure", 1f, Recorder.bars(long).max(), 0.001f)
        assertEquals("", Recorder.wave(emptyList()))
        assertEquals("a single moment", 24, Recorder.bars(Recorder.wave(listOf(50))).size)
    }

    @Test fun howLoudAPieceOfSoundIs() {
        fun shorts(v: Int) = ByteBuffer.allocate(800).order(ByteOrder.nativeOrder()).also { b -> repeat(400) { b.putShort((if (it / 4 % 2 == 0) v else -v).toShort()) }; b.flip() }
        assertEquals(0.5f, Loudness.strength(shorts(16_384), false), 0.01f); assertEquals(0f, Loudness.strength(shorts(0), false), 0f)
        val f = ByteBuffer.allocate(1600).order(ByteOrder.nativeOrder()).also { b -> repeat(400) { b.putFloat(0.25f) }; b.flip() }
        assertEquals(0.25f, Loudness.strength(f, true), 0.01f)
        assertEquals(0f, Loudness.strength(ByteBuffer.allocate(0), false), 0f)
        val music = Recorder.bars(Loudness.shape(floatArrayOf(0.5f, 0.6f, 0.55f, 0.4f)))
        assertEquals("the loudest is full", 1f, music.max(), 0.001f); assertTrue("music still has thin places: $music", music.min() < 0.5f)
        assertTrue("silence is silence", Recorder.bars(Loudness.shape(FloatArray(30))).all { it == 0f })
    }
}
