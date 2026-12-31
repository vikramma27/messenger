package app.relay

import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.relay.ai.Tongues
import app.relay.calls.Call
import app.relay.calls.CallScreen
import app.relay.calls.LocalFilm
import app.relay.calls.Place
import app.relay.calls.Seat
import app.relay.calls.Stage
import app.relay.calls.TableCall
import app.relay.calls.Written
import app.relay.core.CallSignal
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.ui.Acts
import app.relay.ui.AppTheme
import app.relay.ui.LocalActs
import app.relay.ui.LocalHaptics
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

/** The band of captions as somebody sees and touches it: on every size of a phone it takes its own room and lies over nothing. */
@RunWith(RobolectricTestRunner::class)
class CaptionLooksTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val graph get() = bench.graph as BenchGraph
    private val e get() = bench.phone.e
    private lateinit var relay: Relay
    private lateinit var b: Phone
    private val said = CopyOnWriteArrayList<CallSignal>()

    @Before fun setUp() {
        relay = Relay(); rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        b = rule.work { relay.join("Contact", "contact_one") }; rule.work { befriend(bench.phone, b) }; rule.see("Chats"); graph.outside.post = { _, s -> said += s }
    }
    @After fun tearDown() { graph.calls.now.value = null; b.close(); bench.phone.close(); relay.close() }

    private fun call(video: Boolean) = Call("c1", b.id, false, false, b.id, "Contact", null, e.now(), video).also { c ->
        c.seats += Seat(b.id, "Contact", null).also { it.device = 1; it.place = Place.ON; it.can = 2; if (video) { it.camera = true; it.picture = "picture" } }
        c.stage = Stage.ON; c.since = android.os.SystemClock.elapsedRealtime(); c.camera = video; graph.calls.now.value = c
    }
    private var n = 0
    private val film: @Composable (Any?, Boolean, Modifier) -> Unit = { _, _, m -> Box(m.background(Color(0xFF7A6A58)).testTag("film")) }
    private fun show(theme: Int = Theme.LIGHT, scale: Float = 1f, page: @Composable () -> Unit) {
        val k = ++n; val acts = Acts(graph, graph.scope)
        rule.runOnUiThread { rule.activity.setContent { AppTheme(theme, scale, true) { CompositionLocalProvider(LocalActs provides acts, LocalHaptics provides false, LocalFilm provides film) { androidx.compose.runtime.key(k) { page() } } } } }; rule.waitForIdle()
    }
    /** The other phone answers that it shows the sign, and then speaks. */
    private fun on(c: Call, words: String = LONG) {
        if (c.captions.step == Written.Step.OFF) rule.runOnUiThread { assertEquals(null, graph.captions.start(c, Tongues.TAMIL)) }
        rule.holds("they are told") { said.any { it.what == "captions" && it.sdp.isNotEmpty() } }; val token = said.last { it.what == "captions" }.sdp
        rule.runOnUiThread { graph.captions.seen(c, c.seats[0], token) }; rule.holds("it listens") { graph.ears.begun > 0 && c.captions.step == Written.Step.ON }
        rule.work { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { graph.ears.says(words) } }; rule.see(words.takeLast(12))
    }
    private fun box(tag: String) = rule.onAllNodes(hasTestTag(tag), true).fetchSemanticsNodes(false).map { it.boundsInRoot }
    private fun clear(name: String) { val band = box("caption-band").single(); for (t in listOf("film", "own-small", "call-face", "film-face", "board")) for (x in box(t)) assertTrue("$name: $t at $x lies under the band $band", x.top >= band.bottom - 1 || x.height == 0f); assertTrue("$name: the band leaves most of the page", band.height < rule.activity.window.decorView.height * 0.36f) }

    private fun fits(name: String, scale: Float = 1f) {
        for ((look, theme) in listOf("light" to Theme.LIGHT, "dark" to Theme.DARK)) for (video in listOf(true, false)) {
            val c = call(video); show(theme, scale) { CallScreen(c, false, false, {}, {}) }; on(c); val kind = if (video) "video" else "voice"
            rule.see("End"); clear("$name $kind"); rule.shot("captions-$kind-$name-$look"); assertEquals(emptyList<String>(), rule.stumbles())
            rule.runOnUiThread { graph.captions.stop(c); c.seats[0].reads = "ta 1" }; rule.see("Contact has captions on"); clear("$name $kind sign"); rule.shot("captions-sign-$kind-$name-$look")
            rule.runOnUiThread { c.seats[0].reads = "" }; rule.waitForIdle(); assertTrue("without them the page is as before", box("caption-band").isEmpty()); said.clear(); graph.ears.begun = 0
        }
    }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun theBandLiesOverNothing() = fits("phone")
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theBandOnTheNarrowestPhone() = fits("narrow")
    @Config(qualifiers = "w892dp-h412dp-xhdpi") @Test fun theBandLyingDown() = fits("flat")
    @Config(qualifiers = "w360dp-h780dp-xhdpi") @Test fun theBandInLargeText() = fits("large", 1.6f)

    @Test fun fromTheMenuToTheWordsAndOffAgain() {
        val c = call(false); show { CallScreen(c, false, false, {}, {}) }; assertTrue("off until somebody wants them", c.captions.step == Written.Step.OFF && box("caption-band").isEmpty())
        rule.tap("More"); rule.tap("Captions"); rule.see("keeps nothing"); rule.tap("Tamil"); rule.see("Tamil has many errors"); rule.shot("captions-sheet"); rule.holds("remembered") { e.settings.value.callTongue == "ta" }
        rule.tap("Turn captions on"); rule.see("Telling Contact"); on(c, "vanakkam nanba"); rule.see("Contact · Tamil, with mistakes"); rule.tap("Turn captions off"); rule.gone("vanakkam nanba"); assertEquals(Written.Step.OFF, c.captions.step); rule.holds("they are told") { said.last { it.what == "captions" }.sdp.isEmpty() }
    }

    @Test fun theFileComesOnlyAfterAYes() {
        graph.ears.here.clear(); val c = call(false); show { CallScreen(c, false, false, {}, {}) }; rule.tap("More"); rule.tap("Captions"); rule.tap("Get "); rule.see("fetched once from GitHub"); rule.shot("captions-fetch"); assertEquals("nothing comes before the yes", null, graph.tongues.coming.value); rule.tap("Cancel"); assertEquals(null, graph.tongues.coming.value); assertTrue(said.none { it.what == "captions" })
    }

    @Test fun anOlderAppIsExplained() {
        val c = call(false).also { it.seats[0].can = 1 }; show { CallScreen(c, false, false, {}, {}) }; rule.tap("More"); rule.tap("Captions"); rule.see("older version of the app"); assertFalse("Turn captions on" in rule.words()); rule.shot("captions-older")
    }

    @Test fun aPhoneWithoutTheRecogniserOffersNothing() { graph.ears.can = false; val c = call(false); show { CallScreen(c, false, false, {}, {}) }; rule.tap("More"); rule.see("Open the chat"); assertFalse("Captions" in rule.words()) }

    /** Tamil letters need taller lines: the room is as high as whole lines of them, so that none is cut in half. */
    @Config(qualifiers = "w360dp-h780dp-xhdpi") @Test fun noLineIsCutInHalf() {
        for (scale in listOf(1f, 1.6f, 2f)) for ((script, words) in listOf("tamil" to TAMIL, "mixed" to "$TAMIL $LONG", "english" to LONG)) {
            val c = call(false); show(Theme.LIGHT, scale) { CallScreen(c, false, false, {}, {}) }; on(c, words)
            val room = box("caption-room").single().height; val lay = ArrayList<androidx.compose.ui.text.TextLayoutResult>()
            rule.onNode(hasTestTag("caption-words"), true).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action!!(lay)
            val l = lay.single(); val top = l.size.height - room; assertTrue("$script at $scale fills the room", l.lineCount >= 2 && top > 0)
            val off = (0 until l.lineCount).minOf { kotlin.math.abs(l.getLineTop(it) - top) }; assertTrue("$script at $scale: a line is cut by $off of ${l.getLineBottom(0) - l.getLineTop(0)}", off < 6f)
            rule.shot("captions-lines-$script-$scale"); rule.runOnUiThread { graph.captions.stop(c) }; rule.waitForIdle(); said.clear(); graph.ears.begun = 0
        }
    }

    /** Over a locked phone nothing that is said can be read, and a hidden chat names nobody. */
    @Test fun aLockedPhoneShowsNoWords() {
        val c = call(false); show { CallScreen(c, false, false, {}, {}) }; on(c, "a secret word"); rule.runOnUiThread { c.shut = true }; rule.see("Unlock the phone to read"); assertFalse("a secret word" in rule.words())
        rule.runOnUiThread { c.shut = false; c.veiled = true; c.seats[0].reads = "ta 1" }; rule.waitForIdle(); assertFalse("a secret word" in rule.words()); rule.see("Contact has captions on"); rule.runOnUiThread { c.veiled = false }; rule.see("a secret word")
    }

    /** At a game table the board moves down for the band, and stays the same board. */
    @Config(qualifiers = "w360dp-h640dp-xhdpi") @Test fun aGameIsNotCovered() {
        val c = call(true); var made = 0
        show { TableCall("t1") { androidx.compose.runtime.remember { made++ }; Box(Modifier.fillMaxSize().background(Color(0xFF3B6A50)).testTag("board")) } }
        val before = box("board").single(); on(c); clear("table"); assertTrue(box("board").single().height < before.height); assertEquals("the game was not begun anew", 1, made); rule.shot("captions-table")
        rule.runOnUiThread { graph.captions.stop(c) }; rule.waitForIdle(); assertEquals(before, box("board").single())
    }

    @Test fun theSmallWindowSaysItToo() { val c = call(true).also { it.seats[0].reads = "ta 1" }; show { Box(Modifier.size(180.dp, 320.dp)) { CallScreen(c, true, false, {}, {}) } }; rule.see("Contact has captions on"); rule.shot("captions-small") }

    private companion object { const val TAMIL = "நாங்கள் ஆற்றின் கரையில் நடந்து வருகிறோம். நீங்கள் மூலையில் காத்திருங்கள். ரயில் இன்று தாமதமாக வரும், அதனால் நேரம் இருக்கிறது."; const val LONG = "We take the longer way along the river and wait for you at the corner. The train is late today, so there is time enough. Bring the blue umbrella, it looks like rain." }
}
