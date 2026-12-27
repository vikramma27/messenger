package app.relay

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.FileState
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Straight
import app.relay.core.Straight.Step
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Attach
import app.relay.ui.farWords
import app.relay.ui.remains
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowActivity
import java.io.File

/** What a chat says about a file that goes straight from phone to phone, and what the person can decide about it. The limit is small here. */
@RunWith(RobolectricTestRunner::class)
class FarPageTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private val between get() = (bench.graph as BenchGraph).between
    private lateinit var relay: Relay
    private lateinit var b: Phone
    private val bytes = ByteArray(3_000_000) { (it * 7 + it / 251).toByte() }

    @Before fun setUp() { relay = Relay(); (bench.graph as BenchGraph).home = relay.door() }
    @After fun tearDown() { if (::b.isInitialized) b.close(); bench.phone.close(); relay.close() }

    private fun enter(mobile: Boolean = false) {
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        rule.see("Chats")
        b = rule.work { relay.join("Contact", "contact_one").also { befriend(bench.phone, it) } }
        b.e.straight.cables = between; b.e.straight.over = 1_000_000; e.straight.over = 1_000_000
        e.media.metered = { mobile }; e.media.roaming = { false }
        rule.runOnUiThread { rule.activity.nav!!.talk(b.id) }; rule.see("Message")
    }
    private fun gets(name: String, kind: Int = FileKind.FILE): String = rule.work {
        val g = b.e.chats.send(e.me.value!!.id, "", listOf(b.e.media.prepare(kind, if (kind == FileKind.VIDEO) "video/mp4" else "application/zip", name, width = 640, height = 360, millis = 95_000) { it.write(bytes) }))
        until("the message is there") { e.dao.files(g).isNotEmpty() }; g
    }
    private fun gives(name: String): String = rule.work { e.chats.send(b.id, "", listOf(e.media.prepare(FileKind.FILE, "application/zip", name) { it.write(bytes) })) }
    private fun row(g: String): FileRow = e.dao.files(g).single()

    /** Holds the message, saves its file, and returns what Android was asked for. */
    private fun saves(name: String): Int {
        // The file has only just come: a press at the moment the message is drawn anew does not count, so it is held once more.
        repeat(3) { if ("Save to this phone" !in rule.words()) { rule.see(name).performTouchInput { longClick() }; rule.waitForIdle() } }
        rule.tap("Save to this phone"); rule.gone("Save to this phone")
        if ("Another place" in rule.words()) rule.tap("Another place") // where the app asks first by itself
        var x: ShadowActivity.IntentForResult? = null
        rule.holds("Android asks for a place") { generateSequence { shadowOf(rule.activity).nextStartedActivityForResult }.firstOrNull { it.intent.action == Intent.ACTION_CREATE_DOCUMENT }?.let { x = it }; x != null }
        return x!!.requestCode
    }
    private fun chosen(code: Int): File = File(bench.cacheDir, "saved.zip").also { f -> f.delete(); rule.runOnUiThread { rule.activity.activityResultRegistry.dispatchResult(code, Activity.RESULT_OK, Intent().setData(Uri.fromFile(f))) } }

    /** The menu is gone by the time a place was chosen: before, nobody heard the answer, and an empty file stayed there. */
    @Test fun whatCameIsSavedFromTheMenuOfTheMessage() {
        enter(); val g = gets("archive.zip"); rule.holds("it came") { row(g).state == FileState.READY }
        val f = chosen(saves("archive.zip")); rule.holds("it is written") { f.length() == bytes.size.toLong() }; rule.see("Saved"); assertArrayEquals(bytes, f.readBytes())
    }
    @Test fun whatIsToBeSavedIsRememberedWhileThePhoneIsTurned() {
        enter(); val g = gets("archive.zip"); rule.holds("it came") { row(g).state == FileState.READY }
        val code = saves("archive.zip"); rule.activityRule.scenario.recreate(); rule.see("archive.zip")
        val f = chosen(code); rule.holds("it is written") { f.length() == bytes.size.toLong() }; assertArrayEquals(bytes, f.readBytes())
    }

    @Test fun overMobileDataThePersonDecides() {
        enter(mobile = true); val g = gets("archive.zip")
        rule.see("Tap to load"); rule.tap("Tap to load"); rule.see("straight from phone to phone"); rule.tap("Load")
        rule.see("Waits for Wi-Fi"); assertEquals(FileState.ASKED, row(g).state); assertEquals(0L, between.carried.get())
        e.wanted.value = false; rule.see("Waits for the network"); e.wanted.value = true; rule.see("Waits for Wi-Fi")
        rule.tap("Waits for Wi-Fi"); rule.shot("far-sheet-wifi"); rule.tap("Go now over mobile data")
        rule.holds("it comes") { row(g).state == FileState.READY }
        assertArrayEquals(bytes, rule.work { e.media.open(row(g)).use { it.readBytes() } }); rule.gone("Waits for Wi-Fi"); rule.gone("Tap to load")
    }

    @Test fun whoHidesTheirAddressIsAskedFirst() {
        enter(); rule.work { e.save { it.copy(relayCalls = true) } }; val g = gives("archive.zip")
        rule.see("Waits for your yes"); assertEquals(0, between.lines)
        rule.tap("Waits for your yes"); rule.see("You hide your internet address in calls."); rule.shot("far-sheet-address"); rule.tap("Go all the same")
        rule.see("Arrived"); assertEquals(FileState.READY, rule.work { b.e.dao.files(g).single().state })
    }

    @Test fun theSenderSeesWhenItHasArrived() {
        enter(); rule.work { b.e.wanted.value = false }; gives("archive.zip")
        rule.see("Goes when both phones are online"); assertEquals(0L, between.carried.get())
        rule.work { b.e.wanted.value = true }; rule.see("Arrived", 40)
    }

    /** "Not now" keeps what came, and nothing comes by itself afterwards. */
    @Test fun notNowMeansNotNow() {
        enter(mobile = true); val g = gets("archive.zip")
        rule.tap("Tap to load"); rule.tap("Load"); rule.tap("Waits for Wi-Fi"); rule.tap("Not now"); rule.see("Tap to load")
        assertEquals(FileState.REMOTE, row(g).state); assertTrue(rule.work { e.dao.kvStarting("far/") }.isEmpty())
    }

    /** What came of a file that nobody wants any more need not stay on the phone. */
    @Test fun whatCameCanBeDeleted() {
        enter(); between.breaks = 2_000_000; val g = gets("archive.zip")
        rule.holds("it broke off") { between.breaks == Long.MAX_VALUE }; between.blocked = true
        rule.tap("Looks for the other phone"); rule.tap("Not now"); rule.tap("Tap to load"); rule.see("Delete the "); rule.shot("far-sheet-came")
        val part = e.files.part(row(g).path!!); assertTrue(part.length() > 500_000); rule.tap("Delete the ")
        rule.holds("it is gone") { row(g).path == null && !part.exists() }; rule.see("Tap to load"); assertEquals(FileState.REMOTE, row(g).state)
    }

    @Test fun theSenderHoldsItBackAndLetsItGoOn() {
        enter(); rule.work { b.e.wanted.value = false }; val g = gives("archive.zip")
        rule.tap("Goes when both phones are online"); rule.tap("Not now"); rule.see("On hold")
        rule.work { b.e.wanted.value = true; until("the other one reads it") { b.e.straight.now.value.values.any { it.step == Step.THEIR_HOLD } } }
        assertEquals(0L, between.carried.get()); rule.tap("On hold"); rule.see("until you let it go on"); rule.shot("far-sheet-hold"); assertEquals(emptyList<String>(), rule.crooked())
        rule.tap("Go on"); rule.see("Arrived"); assertEquals(FileState.READY, rule.work { b.e.dao.files(g).single().state })
    }

    @Test fun everyStepHasPlainWords() {
        val f = FileRow(1, "m", FileKind.FILE, "a/b", 200, key = "", state = FileState.ASKED)
        for (s in Step.entries) { val w = farWords(f, Straight.Now(s, size = 200)); assertTrue("$s: $w", w.length in 3..45) }
        assertEquals("50 % · 2 minutes", farWords(f, Straight.Now(Step.GETS, "", 12_000, 24_000, 100)))
        assertEquals("never more than it is", "99 %", farWords(f, Straight.Now(Step.GETS, "", 200, 200)))
        assertEquals("Goes when both phones are online", farWords(f.copy(state = FileState.READY), null, 0, 3)); assertEquals("Arrived on 2 of 3 phones", farWords(f.copy(state = FileState.READY), null, 2, 3)); assertEquals("Arrived", farWords(f.copy(state = FileState.READY), null, 1, 1))
        assertEquals("less than a minute", remains(59)); assertEquals("1 minute", remains(60)); assertEquals("about 2 hours", remains(6_000))
    }

    /** The numbers people read about it: up to the size the tests cover in a chat, up to what the service takes elsewhere. */
    @Test fun theLimitIsTheSizeThatIsCovered() {
        assertEquals(2_000_000_000L, Attach.LIMIT); assertEquals(100L * 1_048_576, Attach.BY_SERVICE)
        assertNull(Attach.tooLarge(bench, 1_999_000_000)); assertTrue("2.0 GB" in Attach.tooLarge(bench, 2_001_000_000)!!)
        assertTrue("make it shorter" in Attach.tooLarge(bench, 120_000_000, video = true, most = Attach.BY_SERVICE)!!)
    }

    private fun looks(name: String, scale: Float = 1f, dark: Boolean = false) {
        enter(mobile = true); rule.work { e.save { it.copy(textScale = scale, theme = if (dark) Theme.DARK else Theme.LIGHT) } }
        b.e.media.metered = { true } // the other phone asks for nothing by itself: its question would write over what is pretended here
        val film = gets("holiday.mp4", FileKind.VIDEO); val zip = gets("All the photos of the summer.zip"); val own = gives("archive.zip")
        fun step(g: String, n: Straight.Now) { val id = row(g).id; rule.runOnUiThread { e.straight.now.value = e.straight.now.value + (id to n) }; rule.waitForIdle() }
        step(film, Straight.Now(Step.GETS, b.id, 120_000_000, 240_000_000, 900_000)); step(zip, Straight.Now(Step.NO_WAY, b.id)); step(own, Straight.Now(Step.THEIR_ADDRESS, b.id))
        // Lying down, or with very large letters, not all of them are on the screen at once.
        fun to(words: String) { rule.holds("\"$words\" is on the page") { runCatching { rule.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasText(words, substring = true)) }.isSuccess }; rule.see(words) } // the last message may only just be on its way to the page
        for ((i, w) in listOf("Waits for a yes on the other phone", "50 % · 2 minutes", "No way to the other phone right now").withIndex()) {
            to(w); assertEquals(emptyList<String>(), rule.crooked()); assertEquals(emptyList<String>(), rule.stumbles()); rule.shot("far-$name-$i")
        }
        val word = rule.onNodeWithText("50 % · 2 minutes", substring = true).takeIf { it.isDisplayed() }?.fetchSemanticsNode()?.boundsInRoot
        val sign = rule.onAllNodes(hasContentDescription("Tap to load"), useUnmergedTree = true).fetchSemanticsNodes(false).map { it.boundsInRoot }
        if (word != null) assertTrue("the words lie on the sign: $word $sign", sign.isNotEmpty() && sign.none { it.overlaps(word) })
        rule.tap("No way to the other phone right now"); rule.see("In the same Wi-Fi at home it usually works"); assertEquals(emptyList<String>(), rule.crooked()); rule.shot("far-$name-sheet")
    }

    @Test fun byDay() = looks("day")
    @Test fun byNight() = looks("night", dark = true)
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onASmallPhone() = looks("small")
    @Config(qualifiers = "w360dp-h740dp-xhdpi", fontScale = 2f) @Test fun withTheLargestLetters() = looks("large", 1.3f)
    @Config(qualifiers = "w780dp-h360dp-land-xhdpi") @Test fun lyingDown() = looks("lying")
    @Config(qualifiers = "w1000dp-h700dp-xhdpi") @Test fun onATablet() = looks("tablet", dark = true)
}
