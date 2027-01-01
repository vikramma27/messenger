package app.relay

import com.github.takahirom.roborazzi.captureScreenRoboImage
import android.provider.Settings.Global
import androidx.activity.BackEventCompat
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Bond
import app.relay.core.CallEnd
import app.relay.core.CallRow
import app.relay.core.Online
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Dawns
import app.relay.ui.Daylight
import app.relay.ui.Film
import app.relay.ui.Met
import app.relay.ui.Outside
import app.relay.ui.Page
import app.relay.ui.Spot
import app.relay.ui.spanOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The large movements of the places never stand in anybody's way: they take no touch, can be turned round, and come to rest. */
@RunWith(RobolectricTestRunner::class)
class PlacesTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() { relay = Relay(); Daylight.held = 10f }
    @After fun tearDown() { Daylight.held = null; if (::other.isInitialized) other.close(); app.phone.close(); relay.close() }

    private fun begin(friend: Boolean = true) {
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true, backupNoted = true, theme = Theme.LIGHT) } }
        if (friend) { other = rule.work { relay.join("Contact", "contact_one") }; rule.work { befriend(app.phone, other); other.e.chats.send(app.phone.id, "Bring both books"); until("arrives") { app.phone.text(other.id).any { it.body == "Bring both books" } } } }
        rule.see("Chats")
    }
    private fun moving() {
        Global.putFloat(app.contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED); rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle(); rule.mainClock.autoAdvance = false; pass(1_500)
    }
    private fun pass(ms: Long) { rule.waitForIdle(); rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }
    private fun all(text: String) = rule.onAllNodes(hasText(text, substring = true) or hasContentDescription(text, substring = true))
    private fun touch(text: String) = all(text).onLast().performClick()
    private fun there(text: String) = all(text).fetchSemanticsNodes(false).isNotEmpty()
    /** The store answers in its own time, which the paused clock does not know. */
    private fun soon(text: String) { for (i in 0..60) { if (there(text)) return; Thread.sleep(40); pass(16) }; throw AssertionError("not there: $text. There is: ${rule.words()}") }
    private fun go(p: Page) { rule.runOnUiThread { nav.home(); nav.go(p) }; rule.waitForIdle() }
    private fun top() = rule.runOnUiThread<Any?> { nav.stack.last() }
    private fun call(id: String, mine: Boolean, seconds: Int, end: Int) = CallRow(id, other.id, if (mine) app.phone.id else other.id, mine, false, e.now() - 3_600_000, if (seconds > 0) e.now() - 3_600_000 else 0, e.now() - 3_600_000 + seconds * 1000L, end, true)

    // ---- a row becomes its page

    @Test fun aTouchWhileThePageGrowsReachesThePage() {
        begin(); moving(); touch("Bring both books"); pass(16); Thread.sleep(300); pass(32); Thread.sleep(200); pass(48) // the chat is read meanwhile
        assertTrue(top() is Page.Talk); touch("Back"); pass(32); assertTrue("back at once", top() is Page.Home); pass(1_000); assertTrue(there("Bring both books"))
    }
    @Test fun halfWayBackAndLetGoTheChatStays() {
        begin(); moving(); touch("Bring both books"); pass(1_000)
        fun at(p: Float) = BackEventCompat(10f, 900f, p, BackEventCompat.EDGE_LEFT)
        val back = rule.activity.onBackPressedDispatcher
        rule.runOnUiThread { back.dispatchOnBackStarted(at(0f)) }; pass(16); rule.runOnUiThread { back.dispatchOnBackProgressed(at(0.5f)) }; pass(64)
        rule.runOnUiThread { back.dispatchOnBackCancelled() }; pass(1_000); assertTrue("the chat stays", top() is Page.Talk); assertTrue(there("Message"))
        rule.runOnUiThread { back.dispatchOnBackStarted(at(0f)) }; pass(16); rule.runOnUiThread { back.dispatchOnBackProgressed(at(0.7f)) }; pass(64)
        rule.runOnUiThread { back.onBackPressed() }; pass(1_000); assertTrue("let go to the end it is gone", top() is Page.Home)
    }
    @Test fun aRowThatIsGoneStillLetsItsPageGo() {
        begin(); moving(); touch("Bring both books"); pass(1_000)
        rule.work { e.chats.change(other.id) { it.copy(archived = true) } }; pass(200); rule.runOnUiThread { nav.back() }; pass(1_000); assertTrue(top() is Page.Home); assertTrue(there("Archived"))
    }
    @Test fun aPageThatNobodyTouchedForComesToo() { begin(); moving(); pass(3_000); rule.runOnUiThread { nav.go(Page.Info(other.id)) }; pass(1_000); soon("Safety code"); rule.runOnUiThread { nav.back() }; pass(1_000); assertTrue(top() is Page.Home) }

    /** A notice at the foot of a page lay over the round button for eight seconds, with a rim of it showing above. */
    @Test @Config(qualifiers = "w412dp-h892dp-xhdpi") fun theRoundButtonStandsClearOfANotice() {
        begin(); rule.see("New chat")
        fun button() = rule.onAllNodes(hasContentDescription("New chat")).onLast().fetchSemanticsNode().boundsInRoot
        val before = button()
        rule.runOnUiThread { app.graph.words.tryEmit("Something was put away") }; rule.see("Something was put away"); rule.waitForIdle(); rule.shot("a-notice-and-the-button")
        val said = rule.onAllNodes(hasText("Something was put away")).onLast().fetchSemanticsNode().boundsInRoot
        assertTrue("the button at ${button()} stands above the notice at $said", button().bottom <= said.top)
        rule.waitUntil(20_000) { !there("Something was put away") }; rule.waitForIdle()
        assertEquals("it comes down again", before.top, button().top, 1f)
    }

    /** The last chat was put away: the notice with "Undo" lay over the last line of the words on the page. */
    @Test @Config(qualifiers = "w412dp-h892dp-xhdpi") fun aNoticeCoversNoWordOfAnEmptyPage() {
        begin(); rule.work { e.chats.change(other.id) { it.copy(archived = true) } }; rule.see("All put away")
        rule.runOnUiThread { app.graph.words.tryEmit("Something was put away") }; rule.see("Something was put away"); rule.waitForIdle(); rule.shot("a-notice-and-the-words")
        fun at(what: SemanticsMatcher) = rule.onAllNodes(what).onLast().fetchSemanticsNode().boundsInRoot
        val words = at(hasText("Your chats are in the archive", substring = true)); val said = at(hasText("Something was put away")); val button = at(hasContentDescription("New chat"))
        assertTrue("the words at $words end above the notice at $said", words.bottom <= said.top)
        assertTrue("and the button at $button covers none of them", words.bottom <= button.top)
    }

    /** Something is shared from another app while a chat is open: the page to choose from takes the place of the chat, and nothing of the chat stays above it. */
    @Test @Config(qualifiers = "w412dp-h892dp-xhdpi") fun aPageThatTakesThePlaceOfAnotherIsAloneThere() {
        begin(); moving()
        for (i in 1..3) {
            rule.runOnUiThread { nav.talk(other.id) }; pass(1_500); soon("Message")
            rule.runOnUiThread { nav.home(); nav.go(Page.Share(Outside.keep("Number $i", emptyList(), null))) }; pass(1_500); soon("Send to"); pass(600)
            assertFalse("$i, the chat is gone: ${rule.words()}", there("Voice call")); touch("Contact"); pass(64); soon("Chosen")
            rule.onAllNodes(hasText("Send")).onLast().performClick(); rule.waitUntil(20_000) { pass(16); top() is Page.Talk }
            rule.waitUntil(20_000) { pass(16); app.phone.text(other.id).any { it.body == "Number $i" } }
        }
    }

    // ---- from place to place

    @Test fun theNextPlaceIsChosenWhileTheRoomStillTurns() {
        begin(); moving(); touch("Calls"); pass(64); touch("Play"); pass(16); assertEquals(Spot.PLAY, nav.tab); pass(1_500)
        assertTrue(there("Play")); assertFalse("nothing of the place between is left", there("No calls yet"))
    }
    @Test fun thereAndBackWhileItTurns() { begin(); moving(); touch("Calls"); pass(80); touch("Chats"); pass(1_500); assertEquals(Spot.CHATS, nav.tab); assertTrue(there("Bring both books")); touch("Bring both books"); pass(32); assertTrue(top() is Page.Talk) }
    @Test fun aTouchOnThePlaceThatIsJustComingIn() { begin(); moving(); touch("Calls"); pass(1_500); touch("Chats"); pass(176); soon("Bring both books"); assertTrue("it is still coming in", there("No calls yet")); touch("Bring both books"); pass(32); assertTrue("reached", top() is Page.Talk) }

    // ---- the cloth

    @Test fun theClothGathersFirstAndTheListComesAfter() {
        begin(); go(Page.Settings()); moving()
        fun title() = rule.onNodeWithText("Settings").fetchSemanticsNode().boundsInRoot
        val open = title(); rule.onRoot().performTouchInput { down(Offset(centerX, height * 0.8f)); repeat(12) { moveBy(Offset(0f, -60f)) }; up() }; pass(1_500)
        val slim = title(); assertTrue("the title goes up into the bar: $open $slim", slim.top < open.top - 40); assertTrue("and stays to be read", slim.height > 10)
        rule.onRoot().performTouchInput { down(Offset(centerX, height * 0.3f)); repeat(20) { moveBy(Offset(0f, 90f)) }; up() }; pass(2_500); assertEquals("pulled down it falls open again", open.top, title().top, 2f)
    }
    @Test fun halfWayItDecidesForOneSide() {
        begin(); go(Page.Settings()); moving(); fun top() = rule.onNodeWithText("Settings").fetchSemanticsNode().boundsInRoot.top
        val open = top(); rule.onRoot().performTouchInput { down(Offset(centerX, height * 0.8f)); moveBy(Offset(0f, -40f)); moveBy(Offset(0f, -30f)); up() }; pass(2_500); assertEquals("a small push springs back", open, top(), 2f)
    }
    @Test fun aGatheredClothStaysSoWhenThePageComesBack() {
        begin(); go(Page.Settings()); moving(); fun at() = rule.onNodeWithText("Settings").fetchSemanticsNode().boundsInRoot.top
        rule.onRoot().performTouchInput { down(Offset(centerX, height * 0.8f)); repeat(12) { moveBy(Offset(0f, -60f)) }; up() }; pass(1_500); val slim = at()
        rule.runOnUiThread { nav.go(Page.Settings("about")) }; pass(1_500); rule.runOnUiThread { nav.back() }; pass(1_500); assertEquals(slim, at(), 2f)
    }
    @Test fun whoPicksChatsKeepsTheListWhereItIs() {
        begin(); val row = all("Bring both books").onLast(); val was = row.fetchSemanticsNode().boundsInRoot.top
        row.performTouchInput { down(center); advanceEventTime(900); up() }; rule.see("Archive"); assertEquals("the rows do not jump", was, all("Bring both books").onLast().fetchSemanticsNode().boundsInRoot.top, 2f)
        rule.tap("Mute"); rule.see("Mute"); rule.shot("film/1-picked")
    }
    @Test fun theHourIsWhatThePhoneSays() {
        assertTrue(Daylight(6f).day); assertFalse(Daylight(5.9f).day); assertTrue(Daylight(19.4f).day); assertFalse(Daylight(19.5f).day); assertFalse(Daylight(0f).day)
        for (i in 0..95) { val d = Daylight(i / 4f); assertTrue("${d.at}: ${d.along} ${d.high}", d.along in 0f..1f && d.high >= -0.01f) }
        assertTrue("noon stands highest", Daylight(12.75f).high > 0.99f && Daylight(7f).high < 0.4f)
        val a = Daylight(23.99f).tint; val b = Daylight(0f).tint; assertEquals("midnight does not jump", a.red, b.red, 0.02f)
    }

    // ---- the opening

    @Test fun theOpeningTakesNoTouchAway() {
        begin(); moving(); Dawns.forget(app, true); rule.activityRule.scenario.recreate(); pass(48); soon("Bring both books"); touch("Bring both books"); pass(32); assertTrue("reached behind the opening", top() is Page.Talk)
    }
    @Test fun theKnotComesOnceADayAndTheClothOnceAStart() {
        Dawns.forget(app, true); assertTrue(Dawns.next(app)!!.first); assertEquals("turning the phone is no start", null, Dawns.next(app))
        Dawns.forget(app, false); assertFalse("the second start today is short", Dawns.next(app)!!.first)
    }

    // ---- day and night, colour, switches

    @Test fun nightIsChosenAtOnceAndHoldsNobodyUp() {
        begin(); go(Page.Settings()); moving(); touch("Night"); pass(32); rule.waitUntil(20_000) { pass(16); e.settings.value.theme == Theme.DARK }
        pass(100); touch("Back"); pass(32); assertTrue("a touch goes through the nightfall", top() is Page.Home); pass(2_000); assertTrue(there("Bring both books"))
    }
    @Test fun aSwitchIsStillASwitch() {
        begin(); go(Page.Settings("privacy")); val n = all("Typing").onFirst().fetchSemanticsNode()
        assertEquals(Role.Switch, n.config.getOrNull(SemanticsProperties.Role)); assertTrue(n.config.getOrNull(SemanticsProperties.ToggleableState) != null)
        rule.tap("Typing"); rule.holds("off") { !e.settings.value.typing }; rule.tap("Typing"); rule.holds("on") { e.settings.value.typing }
    }
    @Test fun twoTouchesOnASwitchWhileItIsStillTying() { begin(); go(Page.Settings("privacy")); moving(); val was = e.settings.value.typing; touch("Typing"); pass(48); rule.waitUntil(20_000) { pass(16); e.settings.value.typing != was }; touch("Typing"); rule.waitUntil(20_000) { pass(16); e.settings.value.typing == was } }

    // ---- calls

    @Test fun theThreadOfACallIsAsLongAsTheTalk() {
        assertTrue(spanOf(0) > 0f); assertTrue(spanOf(12_000) < spanOf(95_000)); assertTrue(spanOf(95_000) < spanOf(900_000)); assertTrue(spanOf(900_000) < spanOf(3_300_000)); assertEquals(1f, spanOf(36_000_000), 0f)
    }
    @Test fun theCallsAreReadOutAsBefore() {
        begin(); rule.work { e.chats.saveCall(call("a", true, 95, CallEnd.DONE)); e.chats.saveCall(call("b", false, 0, CallEnd.MISSED)) }
        rule.runOnUiThread { nav.tab = Spot.CALLS }; rule.see("Missed"); rule.see("2 calls, 1 min"); assertEquals(emptyList<String>(), rule.stumbles())
        rule.tap("Missed"); rule.holds("only the missed one") { all("1 min").fetchSemanticsNodes(false).isEmpty() && all("1 missed call").fetchSemanticsNodes(false).isNotEmpty() }
    }

    // ---- the vault

    @Test @Config(qualifiers = "w412dp-h892dp-xhdpi") fun whatTheClothsCoveredCanBeTouchedWhileTheyFall() {
        begin(false); rule.work { app.graph.vault.create("258025"); app.graph.vault.close() }; moving(); rule.runOnUiThread { nav.go(Page.Vault) }; pass(1_500)
        soon("Continue"); "258025".forEach { touch("$it"); pass(32) }; touch("Continue"); rule.waitUntil(20_000) { pass(16); app.graph.vault.space != null }; pass(64)
        touch("Add"); pass(400); assertTrue("the sheet of new things is open", there("Take a photo or video"))
    }
    @Test fun aWrongPinIsSaidAndTheNextTryGoesOnAtOnce() {
        begin(false); rule.work { app.graph.vault.create("258025"); app.graph.vault.close() }; moving(); rule.runOnUiThread { nav.go(Page.Vault) }; pass(1_500)
        soon("Continue"); "111111".forEach { touch("$it"); pass(32) }; touch("Continue"); rule.waitUntil(20_000) { pass(16); there("Wrong PIN") }
        touch("2"); pass(32); assertTrue("typed while the seam still shakes", there("1 digits entered"))
    }

    // ---- lost and found, search, meeting

    @Test fun aShortGapTearsNothingAndALongOneIsSaid() {
        begin(); relay.down(); rule.holds("not connected") { e.online.value != Online.ON }; rule.see("when it is back"); assertEquals(emptyList<String>(), rule.stumbles())
        relay.up(); rule.runOnUiThread { e.kick() }; rule.holds("back", 60) { e.online.value == Online.ON }; rule.gone("when it is back")
    }
    @Test fun whatIsFoundCanBeOpenedWhileItsThreadStillFalls() {
        begin(); moving(); touch("Search"); pass(600); rule.write("Search", "Contact"); rule.waitUntil(20_000) { pass(16); there("Bring both books") }; pass(48); touch("Bring both books"); pass(32); assertTrue(top() is Page.Talk)
    }
    @Test fun aMeetingTakesNoTouchAndGoesByItself() {
        begin(); moving(); rule.runOnUiThread { nav.met = Met(other.id, app.phone.id, "Contact", "Local User") }; pass(300); touch("Calls"); pass(16); assertEquals(Spot.CALLS, nav.tab); pass(2_000); assertEquals("gone", null, nav.met)
    }
    @Test fun aRequestThatIsAcceptedIsAMeeting() {
        begin(false); other = rule.work { relay.join("Contact", "contact_one") }; rule.work { other.e.chats.ask(app.phone.id, "Local User", "local_user"); until("asked") { e.tx { contact(other.id) }?.bond == Bond.ASKING } }
        go(Page.Asked); rule.tap("Accept"); rule.holds("a friend") { runCatching { rule.work { e.tx { contact(other.id) }?.bond == Bond.FRIEND } }.getOrDefault(false) }
    }

    // ---- repaired on the way

    @Test fun aBlockedPersonsRowLeadsToThem() {
        begin(); rule.work { e.chats.block(other.id, true) }; go(Page.Settings("privacy")); rule.tap("Blocked"); rule.see("Unblock"); rule.tap("Contact"); rule.holds("their page") { top() == Page.Info(other.id) }
    }
    @Test fun theDrivePageSaysThatWallpapersStay() { (app.graph as BenchGraph).google.possible = true; begin(false); go(Page.Backup); rule.see("Wallpapers are not in the copy") }

    // ---- without movement, turned, large, small

    @Test fun withoutMovementEverythingIsThereAtOnce() {
        begin(); rule.mainClock.autoAdvance = false; Dawns.forget(app, true); touch("Bring both books"); pass(Film.STILL + 80L); soon("Message"); rule.runOnUiThread { nav.home(); nav.tab = Spot.CALLS }; pass(Film.STILL + 80L); soon("No calls yet")
        go(Page.Settings()); pass(400); touch("Night"); rule.waitUntil(20_000) { pass(16); e.settings.value.theme == Theme.DARK }; assertTrue(there("Text size and look"))
    }
    @Test fun aWordChainBeginsFromThePageForPlaying() {
        begin(); rule.runOnUiThread { nav.tab = Spot.PLAY }; rule.tap("Word chain"); rule.see("Word chain with whom?"); rule.shot("film/1-chain-with"); rule.tap("Contact"); rule.holds("its page") { top() == Page.NewChain(other.id) }
    }
    /** In the sheet of things to send a word was broken in two: "Documen" and "t". */
    @Config(qualifiers = "w360dp-h640dp-xhdpi", fontScale = 2f) @Test fun withTheLargestLettersNoWordUnderABeadIsBroken() {
        begin(); go(Page.Talk(other.id)); rule.tap("Attach"); rule.see("Send something"); rule.shot("film/1-beads-large"); for (w in listOf("Document", "Countdown", "Location")) assertTrue(w, rule.uncut(w)); assertEquals(emptyList<String>(), rule.crooked())
    }
    /** Play, the assistant and the way to the settings lay below the edge of a phone on its side. */
    private fun everyPlaceIsInReach(name: String) {
        begin(); val high = rule.activity.resources.displayMetrics.heightPixels
        for (n in listOf("New chat", "You", "Chats", "Status", "Calls", "Play", "Assistant")) { val b = rule.onAllNodes(androidx.compose.ui.test.hasContentDescription(n, substring = n != "You") and androidx.compose.ui.test.hasClickAction()).fetchSemanticsNodes().map { it.boundsInRoot }; assertTrue("$n: $b of $high", b.any { it.height >= 40 && it.width >= 40 && it.bottom <= high }) }
        rule.shot("film/1-lying-$name"); rule.tap("Play"); assertEquals(Spot.PLAY, nav.tab); rule.tap("You"); rule.tap("Settings"); rule.holds("the settings") { top() is Page.Settings }
    }
    @Config(qualifiers = "w640dp-h360dp-land") @Test fun onASmallPhoneOnItsSideEveryPlaceIsInReach() = everyPlaceIsInReach("small")
    @Config(qualifiers = "w891dp-h411dp-land-xhdpi") @Test fun onALargePhoneOnItsSideEveryPlaceIsInReach() = everyPlaceIsInReach("large")
    @Test fun aTurnedPhoneKeepsThePlaceAndShowsItsList() {
        begin(); rule.runOnUiThread { nav.tab = Spot.CALLS }; rule.see("No calls yet"); RuntimeEnvironment.setQualifiers("w640dp-h360dp-land"); rule.activityRule.scenario.recreate(); rule.see("No calls yet"); assertEquals(Spot.CALLS, nav.tab); assertEquals(emptyList<String>(), rule.stumbles()); rule.shot("film/1-turned")
        rule.runOnUiThread { nav.tab = Spot.CHATS }; rule.see("Bring both books")
    }
    private fun picture(name: String): Int { val shot = java.io.File("build/shots/film/rest-$name.png"); captureScreenRoboImage(shot.path); val b = android.graphics.BitmapFactory.decodeFile(shot.path); val a = IntArray(b.width * b.height); b.getPixels(a, 0, b.width, 0, 0, b.width, b.height); return a.contentHashCode() }
    /** The thread between this phone and its cloud swings out and hangs: it swung for as long as the page was open, and every picture of the screen was drawn anew. */
    @Test fun theThreadOfTheBackupComesToRest() {
        (app.graph as BenchGraph).google.possible = true; begin(false); moving(); go(Page.Backup); pass(7_000)
        val a = picture("backup-1"); pass(1_000); val b = picture("backup-2"); pass(1_300); assertEquals("the page of the backup after nine seconds", listOf(a, a), listOf(b, picture("backup-3")))
    }
    /** Nothing moves for ever: two pictures two seconds apart are the same. */
    @Test fun atRestNothingIsDrawnAnew() {
        begin(); moving()
        for (s in Spot.entries.filter { it != Spot.ASSISTANT }) {
            rule.runOnUiThread { nav.tab = s }; pass(1_000); if (s == Spot.PLAY) rule.waitUntil(20_000) { pass(16); Thread.sleep(20); app.graph.tables.fresh.value } // until the answer comes the page shows that it waits; then ten small scenes play on the cloths, and it is quiet
            pass(if (s == Spot.PLAY) 45_000 else 4_000); val a = picture("$s-1"); pass(2_000); assertEquals("$s", a, picture("$s-2")) }
    }
    private fun every(name: String) {
        begin()
        for (s in Spot.entries) { rule.runOnUiThread { nav.home(); nav.tab = s }; rule.waitForIdle(); rule.shot("film/1-$name-${s.name.lowercase()}"); assertEquals("$name $s", emptyList<String>(), rule.stumbles() + rule.crooked()) }
        for (p in listOf(Page.You, Page.Settings(), Page.Settings("look"), Page.Settings("notifications"), Page.Info(other.id), Page.Profile)) { go(p); rule.shot("film/1-$name-${p::class.simpleName!!.lowercase()}${(p as? Page.Settings)?.section.orEmpty()}"); assertEquals("$name $p", emptyList<String>(), rule.stumbles() + rule.crooked()) }
    }
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun nothingIsCutOnTheSmallestPhone() = every("small")
    @Test @Config(qualifiers = "w840dp-h1280dp-xhdpi") fun nothingIsCutOnATablet() = every("tablet")
    @Test fun nothingIsCutWithLargeLetters() { RuntimeEnvironment.setFontScale(2f); rule.activityRule.scenario.recreate(); every("large") }
}
