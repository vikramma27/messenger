package app.relay

import android.provider.Settings.Global
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Phone
import app.relay.core.Theme
import app.relay.core.until
import app.relay.ui.AppTheme
import app.relay.ui.Avatar
import app.relay.ui.LocalHaptics
import app.relay.ui.MyRing
import app.relay.ui.RingPose
import app.relay.ui.Say
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.myRing
import app.relay.ui.ringWords
import app.relay.ui.ringsOf
import app.relay.ui.statusRing
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The status ring: 1, 3 and 30 parts, unseen, partly seen and seen; one's own ring; the arrival frozen at three moments. Pictures in build/shots/ring. */
@RunWith(RobolectricTestRunner::class)
class RingLooksTest {
    @get:Rule val rule = createComposeRule()
    private val hour = 3_600_000L

    private fun moving() = Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)

    @Composable private fun Lab(night: Boolean, still: Boolean, content: @Composable () -> Unit) = AppTheme(if (night) Theme.DARK else Theme.LIGHT, 1f, still) {
        CompositionLocalProvider(LocalHaptics provides false) { Box(Modifier.fillMaxSize().background(Ui.c.bg).padding(16.dp)) { content() } }
    }

    @Composable private fun Face(id: String, parts: Int, fresh: Int, latest: Long, side: Int = 52) =
        Box(Modifier.size((side + 16).dp), Alignment.Center) { Box(Modifier.size(side.dp).statusRing(parts, fresh, Ui.c.dyes[Math.floorMod(id.hashCode(), Ui.c.dyes.size)].solid, latest, 4.dp)) { Avatar(id, "Contact", null, side.dp) } }

    @Composable private fun Mine(r: MyRing, side: Int = 52) =
        Box(Modifier.size((side + 16).dp), Alignment.Center) { Box(Modifier.size(side.dp).myRing(r, Ui.c.dyes[0].solid, 4.dp)) { Avatar("me", "Local User", null, side.dp) } }

    @Composable private fun Sheet() = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Say("Others: unseen · partly seen · seen", Type.caption, color = Ui.c.text2)
        listOf(1, 3, 30).forEach { n -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Face("a$n", n, n, 1); Face("b$n", n, (n + 1) / 2, 1); Face("c$n", n, 0, 1) } }
        Say("Mine: whole day · 9 h left · sending · not sent · new viewers", Type.caption, color = Ui.c.text2)
        val now = 1_000_000_000L
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Mine(MyRing(3, now, now + 24 * hour, now))
            Mine(MyRing(3, now, now + 9 * hour, now))
            Mine(MyRing(1, now, now + 20 * hour, now, sending = 0.6f))
            Mine(MyRing(2, now, now + 20 * hour, now, failed = true))
            Mine(MyRing(30, now, now + 3 * hour, now, news = true))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Face("small", 3, 2, 1, 38); Face("large", 3, 1, 1, 96) }
    }

    private fun sheet(name: String, night: Boolean) {
        rule.setContent { Lab(night, true) { Sheet() } }
        rule.waitForIdle()
        captureScreenRoboImage("build/shots/ring/$name-${if (night) "night" else "day"}.png")
    }

    @Config(qualifiers = "w360dp-h800dp-xhdpi") @Test fun ringsAt360Day() = sheet("360-rings", false)
    @Config(qualifiers = "w360dp-h800dp-night-xhdpi") @Test fun ringsAt360Night() = sheet("360-rings", true)
    @Config(qualifiers = "w360dp-h800dp-xhdpi", fontScale = 2f) @Test fun ringsLargeText() = sheet("360-rings-large-text", false)
    @Config(qualifiers = "w840dp-h1000dp-xhdpi") @Test fun ringsOnATablet() = sheet("tablet-rings", false)

    /** The arrival: the thread runs round from twelve o'clock, glows as it closes and rests; all under 700 ms. */
    @Config(qualifiers = "w360dp-h400dp-xhdpi") @Test fun arrivalAtThreeMoments() {
        moving()
        var latest by mutableLongStateOf(1L)
        rule.setContent { Lab(false, false) { Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { Face("arrive", 3, 3, latest, 96); Mine(MyRing(2, latest, latest + 20 * hour, latest), 96) } } }
        rule.mainClock.advanceTimeBy(2_000); rule.waitForIdle() // the turn on opening is over
        rule.mainClock.autoAdvance = false
        latest = 2L
        listOf(120L to "a-120ms", 300L to "b-420ms", 200L to "c-620ms").forEach { (by, name) ->
            rule.mainClock.advanceTimeBy(by); rule.waitForIdle()
            captureScreenRoboImage("build/shots/ring/arrival-$name.png")
        }
        rule.mainClock.advanceTimeBy(200); rule.waitForIdle()
        captureScreenRoboImage("build/shots/ring/arrival-d-rest.png")
        rule.mainClock.autoAdvance = true
    }

    /** The rings read the database every minute: they must stop with the engine, or they ask a closed one (when an account is deleted). */
    @Test fun theRingsStopWithTheEngine() {
        val phone = Phone("Local User phone", start = false)
        val engine = phone.e.scope.coroutineContext.job
        val looks = CoroutineScope(Dispatchers.IO)
        try {
            assertEquals("nothing runs yet", 0, engine.children.count())
            looks.launch { ringsOf(phone.e).collect { } }
            runBlocking { until("the rings run as a part of the engine", 5) { engine.children.count() > 0 } }
            phone.down()
            runBlocking { until("the rings ended with the engine", 5) { engine.children.none() } }
        } finally { looks.cancel(); phone.close() }
    }

    @Test fun theArrivalIsShortAndEndsAtRest() {
        assertEquals(0f, RingPose.arrive(0f).drawn, 0.001f)
        assertEquals(1f, RingPose.arrive(app.relay.ui.RingFilm.DRAWN).drawn, 0.001f)
        assertTrue("it glows as the thread closes", RingPose.arrive(0.78f).glow > 0.9f)
        assertEquals(1f, RingPose.arrive(1f).drawn, 0.001f); assertEquals(0f, RingPose.arrive(1f).glow, 0.001f)
        assertTrue(app.relay.ui.RingFilm.ARRIVE < 700)
        assertEquals(RingPose.REST.turn, RingPose.turn(1f).turn, 0.001f)
    }

    @Test fun screenReadersHearWhatIsNew() {
        assertEquals("New status", ringWords(1, 1))
        assertEquals("New status, 2 of 3 parts new", ringWords(3, 2))
        assertEquals("Status, seen", ringWords(3, 0))
    }
}
