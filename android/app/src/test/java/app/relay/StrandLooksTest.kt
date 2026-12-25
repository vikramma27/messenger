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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Theme
import app.relay.core.Writes
import app.relay.ui.AppTheme
import app.relay.ui.Handover
import app.relay.ui.LocalHaptics
import app.relay.ui.LocalLetters
import app.relay.ui.Needle
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.StrandMark
import app.relay.ui.Type
import app.relay.ui.TypingBubble
import app.relay.ui.Ui
import app.relay.ui.Writer
import app.relay.ui.knot
import app.relay.ui.pulledTight
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The strand (ui/Strand.kt) with a paused clock: every kind, day and night, the still sign and the change into the bubble, in build/shots/typing. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h892dp-xhdpi")
class StrandLooksTest {
    @get:Rule val rule = createComposeRule()

    private fun moving() = Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
    private fun pass(ms: Long) { var left = ms; while (left > 0) { val s = minOf(left, 16L); rule.mainClock.advanceTimeBy(s); left -= s }; rule.waitForIdle() }
    private fun shot(name: String) = rule.onNodeWithTag("lab").captureRoboImage("build/shots/typing/$name.png")

    private var writers by mutableStateOf(emptyList<Writer>())
    private var sent by mutableStateOf(false)
    private var hand = Handover()
    private class Look(val n: Int, val night: Boolean, val still: Boolean, val group: Boolean, val rtl: Boolean, val scale: Float)
    private var look by mutableStateOf(Look(0, false, false, false, false, 1f))
    private var set = false

    private fun w(id: String, name: String, kind: Writes = Writes.TEXT, pace: Int = 2, undo: Boolean = false, heard: Long = 1) = Writer(id, name, kind, pace, undo, heard)

    @Composable
    private fun Lab(night: Boolean, still: Boolean = false, group: Boolean = false, rtl: Boolean = false, scale: Float = 1f) = AppTheme(if (night) Theme.DARK else Theme.LIGHT, 1f, still) {
        val d = LocalDensity.current
        CompositionLocalProvider(LocalHaptics provides false, LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr, LocalDensity provides Density(d.density, scale), LocalLetters provides scale) {
            Column(Modifier.testTag("lab").width(412.dp).background(Ui.dye.ground).padding(top = 8.dp, bottom = 8.dp)) {
                Earlier("See you at six?")
                if (sent) Earlier("On my way, ten minutes", tied = true)
                TypingBubble(writers, group, remember(look.n) { hand })
            }
        }
    }

    /** A plain incoming message, placed like the real one (32 dp in, tie corner up left). */
    @Composable
    private fun Earlier(text: String, tied: Boolean = false) {
        val shape = RoundedCornerShape(Shape.tie, 20.dp, 20.dp, 20.dp)
        Box(Modifier.fillMaxWidth().padding(start = 32.dp, top = 12.dp)) {
            Box(Modifier.pulledTight(tied, shape, Ui.dye.solid).clip(shape).background(Ui.dye.tint).padding(horizontal = 14.dp, vertical = 10.dp)) { Say(text, Type.body) }
        }
    }

    private fun scene(name: String, night: Boolean, start: List<Writer>, ms: Long, still: Boolean = false, group: Boolean = false, rtl: Boolean = false, scale: Float = 1f, then: (() -> Unit)? = null, more: Long = 0) {
        moving()
        writers = emptyList(); sent = false; hand = Handover()
        rule.mainClock.autoAdvance = false
        look = Look(look.n + 1, night, still, group, rtl, scale)
        if (!set) { set = true; rule.setContent { val l = look; androidx.compose.runtime.key(l.n) { Lab(l.night, l.still, l.group, l.rtl, l.scale) } } }
        pass(32)
        writers = start
        pass(ms)
        then?.let { it(); pass(more) }
        shot(name + if (night) "-night" else "-day")
    }

    @Test fun wordsAtEveryPace() {
        for (night in listOf(false, true)) {
            scene("text-quick", night, listOf(w("a", "Contact", pace = 4)), 3_200)
            scene("text-slow", night, listOf(w("a", "Contact", pace = 1)), 4_200)
        }
    }

    @Test fun aPauseHangsAndTakingBackUnpicks() {
        for (night in listOf(false, true)) {
            scene("paused", night, listOf(w("a", "Contact", pace = 3)), 6_000)
            scene("undo", night, listOf(w("a", "Contact", pace = 3)), 3_000, then = { writers = listOf(w("a", "Contact", pace = 3, undo = true, heard = 2)) }, more = 1_400)
        }
    }

    @Test fun otherKinds() {
        for (night in listOf(false, true)) for (k in listOf(Writes.VOICE, Writes.PHOTO, Writes.DRAW, Writes.STICKER)) scene("kind-${k.name.lowercase()}", night, listOf(w("a", "Contact", k)), 1_100)
    }

    @Test fun aGroupBraidsAndNames() {
        for (night in listOf(false, true)) scene("group", night, listOf(w("g1", "Guest", pace = 3), w("g2", "Host", pace = 1), w("g3", "Player", Writes.VOICE)), 2_600, group = true)
        rule.onNodeWithContentDescription("3 people are writing").assertExists()
    }

    /** Two write; whoever gives the last sign stands first. Each thread keeps its colour all the same. */
    @Test fun everybodyKeepsTheirColourWhoeverGaveTheLastSign() {
        val a = w("g1", "Guest", pace = 3); val b = w("g2", "Host", pace = 1, heard = 2)
        scene("colours-1", false, listOf(a, b), 2_600, group = true)
        /** How many points of each strong colour the threads have, left of the names. */
        fun colours(name: String): Map<Int, Int> {
            shot(name)
            val p = android.graphics.BitmapFactory.decodeFile("build/shots/typing/$name.png")
            val n = HashMap<Int, Int>(); val hsv = FloatArray(3)
            for (x in 0 until p.width / 4) for (y in p.height / 2 until p.height) { android.graphics.Color.colorToHSV(p.getPixel(x, y), hsv); if (hsv[1] > 0.45f && hsv[2] > 0.25f) n.merge((hsv[0] / 20).toInt(), 1, Int::plus) }
            return n.filterValues { it > 40 }
        }
        val before = colours("colours-1")
        assertTrue("two colours: $before", before.size >= 2)
        writers = listOf(b.copy(heard = 3), a); pass(32)
        val after = colours("colours-2")
        assertTrue("the same colours in the same places: $before, then $after", before.keys == after.keys && before.all { (k, v) -> kotlin.math.abs(after[k]!! - v) < v / 4 + 30 })
        writers = listOf(b.copy(heard = 3)); pass(3_000) // the first one stops and is undone: the other's thread stays as it was
        assertTrue("one of the two is left", colours("colours-3").keys.let { it.isNotEmpty() && it.size < before.size && before.keys.containsAll(it) })
    }

    @Test fun stillLargeTextAndRightToLeft() {
        for (night in listOf(false, true)) scene("still", night, listOf(w("a", "Contact")), 300, still = true)
        scene("rtl-large-day", false, listOf(w("a", "Contact", pace = 3)), 2_400, rtl = true, scale = 1.3f)
        rule.onNodeWithContentDescription("Contact is typing").assertExists()
    }

    /** The strip of the change: the thread is pulled tight and the message stands in its place. */
    @Test fun theThreadBecomesTheBubble() {
        for (night in listOf(false, true)) {
            scene("tie-0-before", night, listOf(w("a", "Contact", pace = 3)), 2_400)
            assertTrue(hand.take("a"))
            sent = true; writers = emptyList()
            var was = 0L
            for (t in longArrayOf(16, 80, 160, 240, 340, 460)) { pass(t - was); was = t; shot("tie-${t}ms" + if (night) "-night" else "-day") }
        }
    }

    @Test fun marksForTheListAndTheBar() {
        moving()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            Row(Modifier.testTag("lab")) {
                for (night in listOf(false, true)) AppTheme(if (night) Theme.DARK else Theme.LIGHT, 1f, false) {
                    Column(Modifier.width(206.dp).background(Ui.c.bg).padding(16.dp), Arrangement.spacedBy(14.dp)) {
                        Writes.entries.forEach { k -> Row { StrandMark(w("m$k", "Contact", k, pace = 3), Ui.dye.solid, Modifier.padding(end = 6.dp)); Say(k.name.lowercase(), Type.bodySmall, color = Ui.dye.solid) } }
                    }
                }
            }
        }
        pass(1_300)
        shot("marks-day-and-night")
    }

    /** Two other directions that were weighed, drawn with the same needle: a seam under the last message, a small woven patch. */
    @Test fun sketches() {
        moving()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            AppTheme(Theme.LIGHT, 1f, false) {
                val n = remember { Needle(30, 7).also { it.fill(22) } }
                val dye = Ui.dye
                Column(Modifier.testTag("lab").width(412.dp).background(dye.ground).padding(vertical = 12.dp)) {
                    Say("seam", Type.caption, Modifier.padding(start = 32.dp))
                    Canvas(Modifier.fillMaxWidth().height(40.dp)) {
                        val y = 20.dp.toPx()
                        drawLine(dye.solid, Offset(10.dp.toPx(), y), Offset(32.dp.toPx(), y), 2.5.dp.toPx(), StrokeCap.Round)
                        for (k in 0 until n.count) { val a = 32.dp.toPx() + n.from(k) * density; drawLine(dye.solid, Offset(a, y), Offset(a + n.len(k) * density, y), 2.3.dp.toPx(), StrokeCap.Round) }
                        knot(Offset(10.dp.toPx(), y), dye.solid, dye.ground, open = true)
                    }
                    Say("patch", Type.caption, Modifier.padding(start = 32.dp, top = 12.dp))
                    Canvas(Modifier.fillMaxWidth().height(56.dp)) {
                        val x0 = 32.dp.toPx(); val top = 8.dp.toPx(); val wide = 72.dp.toPx(); val tall = 38.dp.toPx()
                        for (i in 0..8) { val x = x0 + wide * i / 8f; drawLine(dye.tint, Offset(x, top), Offset(x, top + tall), 1.5.dp.toPx()) }
                        for (r in 0 until 5) for (i in 0 until 8) if ((i + r) % 2 == 0 && r * 8 + i < n.count * 2) { val y = top + 4.dp.toPx() + r * 7.5.dp.toPx(); drawLine(dye.solid, Offset(x0 + wide * i / 8f, y), Offset(x0 + wide * (i + 1) / 8f, y), 2.3.dp.toPx(), StrokeCap.Round) }
                        knot(Offset(10.dp.toPx(), top + tall / 2), dye.solid, dye.ground, open = true)
                    }
                }
            }
        }
        pass(100)
        shot("sketch-seam-and-patch-day")
    }
}
