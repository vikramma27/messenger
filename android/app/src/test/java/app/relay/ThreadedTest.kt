package app.relay

import android.provider.Settings.Global
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Phone
import app.relay.core.Preview
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Daylight
import app.relay.ui.Page
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The thread that runs through Settings, one's own page and the details of a person or a group: it moves when there is a reason, takes no touch from anybody and comes to rest. */
@RunWith(RobolectricTestRunner::class)
class ThreadedTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay
    private lateinit var other: Phone
    private lateinit var third: Phone
    private lateinit var group: String

    @Before fun setUp() {
        relay = Relay(); Daylight.held = 10f
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true, backupNoted = true, theme = Theme.LIGHT) } }
        other = rule.work { relay.join("Contact", "contact_one") }; third = rule.work { relay.join("Guest", "guest_one") }
        group = rule.work {
            befriend(app.phone, other); befriend(app.phone, third)
            other.e.account.setProfile("Contact", "Rope and knots, every day", null, false, null); until("the line about them is here") { e.dao.contact(other.id)?.about?.isNotEmpty() == true }
            e.chats.createGroup("Rope makers", listOf(other.id, third.id))
        }
        rule.see("Chats")
    }
    @After fun tearDown() { Daylight.held = null; other.close(); third.close(); app.phone.close(); relay.close() }

    private fun moving() {
        Global.putFloat(app.contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED); rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle(); rule.mainClock.autoAdvance = false; pass(1_500)
    }
    private fun pass(ms: Long) { rule.waitForIdle(); rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }
    private fun all(text: String) = rule.onAllNodes(hasText(text, substring = true) or hasContentDescription(text, substring = true))
    private fun there(text: String) = all(text).fetchSemanticsNodes(false).isNotEmpty()
    private fun soon(text: String) { for (i in 0..60) { if (there(text)) return; Thread.sleep(40); pass(16) }; throw AssertionError("not there: $text. There is: ${rule.words()}") }
    private fun go(p: Page, sees: String) { rule.runOnUiThread { nav.home(); nav.go(p) }; soon(sees) }
    private fun top() = rule.runOnUiThread<Any?> { nav.stack.last() }

    /** What stands at the edge of the page, left of the cards: the thread and its knots, below the cloth. */
    private fun edge(name: String): Int {
        val shot = java.io.File("build/shots/film/edge-$name.png"); rule.waitForIdle(); captureScreenRoboImage(shot.path)
        val b = android.graphics.BitmapFactory.decodeFile(shot.path); val w = (15 * rule.activity.resources.displayMetrics.density).toInt(); val from = b.height / 2
        return IntArray(w * (b.height - from)).also { b.getPixels(it, 0, w, 0, from, w, b.height - from) }.contentHashCode()
    }

    @Test fun aTouchReachesTheRowWhileTheThreadStillComesDown() {
        moving(); go(Page.You, "Edit profile"); pass(120); all("Edit profile").onLast().performClick(); pass(48); assertTrue("reached at once", top() is Page.Profile)
    }

    @Test fun aTouchPlucksItAndItComesToRest() {
        moving(); go(Page.Settings("notifications"), "Reactions"); pass(4_000); val rest = edge("rest")
        all("Contact: New message").onLast().performClick(); pass(64); rule.shot("film/2-touched"); assertNotEquals("it swings", rest, edge("touched"))
        pass(3_000); assertEquals("and hangs as before", rest, edge("rest-again")); pass(2_000); assertEquals("for good", rest, edge("rest-later"))
        rule.work { assertEquals("the touch did what it says", Preview.NAME, e.settings.value.preview) }
    }

    /** Whoever holds the page with a finger and lets go has touched no row. The cloth is folded by then: half folded, it would go on to its next stand by itself. */
    @Test fun scrollingIsNoTouch() {
        moving(); go(Page.Settings("privacy"), "Typing"); pass(4_000)
        rule.onRoot().performTouchInput { down(Offset(centerX, height * 0.8f)); repeat(26) { moveBy(Offset(0f, -50f)) } }; pass(32); rule.shot("film/2-scrolled"); pass(4_000); val held = edge("held")
        rule.onRoot().performTouchInput { advanceEventTime(400); up() }; pass(64); assertEquals("nothing is plucked", held, edge("let-go"))
    }

    @Test fun comingBackEverythingIsTied() {
        moving(); go(Page.Settings(), "Text size and look"); pass(4_000); val rest = edge("before")
        rule.runOnUiThread { nav.go(Page.Settings("about")) }; pass(1_500); rule.runOnUiThread { nav.back() }; pass(450); assertEquals("nothing is tied a second time", rest, edge("back"))
    }

    @Test fun withLessMovementItStandsThereAtOnce() {
        rule.work { e.save { it.copy(reduceMotion = true) } }; moving(); go(Page.Settings(), "Text size and look"); pass(300); val first = edge("still"); pass(3_000); assertEquals(first, edge("still-later"))
        rule.onNode(hasText("Device")).performClick(); pass(64); assertEquals("a touch moves nothing", first, edge("still-touched")); rule.work { assertEquals("the touch did what it says", Theme.SYSTEM, e.settings.value.theme) }
    }

    /** What is switched off is said by the sign in the cloth. */
    @Test fun theSignInTheClothGoesWithTheSwitch() {
        moving(); go(Page.Settings("notifications"), "Messages, missed calls"); pass(3_000); rule.shot("film/2-sign-on"); all("Messages, missed calls").onLast().performClick()
        for ((i, t) in listOf(80L, 160L, 300L).withIndex()) { pass(t); rule.shot("film/2-sign-$i") }; pass(3_000); rule.shot("film/2-sign-off")
    }

    /** A handle is one word: it stays in one piece where it has no room beside the face, and the longest one is read to its end. */
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) fun theHandleOnTheCardStaysInOnePiece() {
        for (h in listOf("local_user", "a_handle_of_24_letters_x")) {
            rule.work { if (e.me.value?.handle != h) e.account.setHandle(h, false) }; go(Page.Settings(), "Text size and look"); rule.shot("film/2-card-${h.length}")
            val lines = rule.onAllNodes(hasText("@$h"), useUnmergedTree = true).fetchSemanticsNodes().flatMap { n -> ArrayList<TextLayoutResult>().also { n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(it) } }
            val dp = rule.activity.resources.displayMetrics.density; assertTrue("it is there", lines.isNotEmpty())
            assertEquals("$h stands on one line", listOf(1), lines.map { it.lineCount }.distinct()); assertTrue("$h is not cut", rule.uncut("@$h"))
            assertTrue("beside the face it would have had no room: ${lines[0].getLineRight(0) / dp} dp", lines[0].getLineRight(0) / dp > 320 - 2 * 16 - 2 * 20 - 64 - 24 - 2 * 16)
            assertEquals(emptyList<String>(), rule.stumbles() + rule.crooked())
        }
    }

    // ---- pictures

    private fun film(name: String, p: Page, sees: String) { go(p, sees); for (i in 1..7) { pass(if (i == 1) 160 else 120); rule.shot("film/2-$name-$i") }; pass(3_000); rule.shot("film/2-$name-rest") }
    @Test fun filmOfTheSettings() { moving(); film("settings", Page.Settings(), "Text size and look"); film("privacy", Page.Settings("privacy"), "Typing") }
    @Test fun filmOfOnesOwn() { moving(); film("you", Page.You, "Edit profile"); film("profile", Page.Profile, "Your mark") }
    @Test fun filmOfAPersonAndAGroup() {
        moving(); film("person", Page.Info(other.id), "Safety code")
        fun high(name: String) = rule.onAllNodes(hasText(name)).onLast().fetchSemanticsNode().boundsInRoot.top
        val video = high("Video"); val call = high("Call"); rule.onAllNodes(hasText("Video")).onLast().performTouchInput { down(center) }; pass(260); rule.shot("film/2-person-pressed")
        assertTrue("it gives way under the finger: $video, ${high("Video")}", high("Video") > video + 2); assertEquals("the one beside it does not", call, high("Call"), 0.5f)
        rule.onAllNodes(hasText("Video")).onLast().performTouchInput { cancel() }; pass(1_200); assertEquals("and comes back", video, high("Video"), 0.5f)
        rule.onRoot().performTouchInput { down(Offset(centerX, height * 0.8f)); repeat(8) { moveBy(Offset(0f, -40f)) } }; pass(48); rule.shot("film/2-person-scrolled"); rule.onRoot().performTouchInput { up() }; pass(2_000)
        film("group", Page.Info(group), "member")
    }

    private fun looks(name: String) {
        for ((light, t) in listOf("day" to Theme.LIGHT, "night" to Theme.DARK)) {
            rule.work { e.save { it.copy(theme = t) } }
            for ((n, p, sees) in listOf(Triple("settings", Page.Settings(), "Text size and look"), Triple("you", Page.You, "Edit profile"), Triple("person", Page.Info(other.id), "Safety code"), Triple("group", Page.Info(group), "member"), Triple("profile", Page.Profile, "Your mark"))) {
                go(p, sees); rule.shot("film/2-$name-$light-$n"); assertEquals("$name $n", emptyList<String>(), rule.stumbles() + rule.crooked())
                rule.onRoot().performTouchInput { down(Offset(centerX, height * 0.8f)); repeat(20) { moveBy(Offset(0f, -60f)) }; up() }; rule.waitForIdle(); rule.shot("film/2-$name-$light-$n-low")
            }
        }
    }
    @Test fun ordinary() = looks("usual")
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun onTheSmallestPhone() = looks("small")
    @Test @Config(qualifiers = "w780dp-h360dp-land-xhdpi") fun lyingDown() = looks("lying")
    @Test @Config(qualifiers = "w840dp-h1280dp-xhdpi") fun onATablet() = looks("tablet")
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun onTheSmallestPhoneWithTheLargestLetters() { RuntimeEnvironment.setFontScale(2f); rule.activityRule.scenario.recreate(); looks("small-large") }
}
