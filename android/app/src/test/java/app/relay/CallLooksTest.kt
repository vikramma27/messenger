package app.relay

import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.activity.compose.setContent
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.Call
import app.relay.calls.CallActivity
import app.relay.calls.CallChoices
import app.relay.calls.CallScreen
import app.relay.calls.Calls
import app.relay.calls.CallStrip
import app.relay.calls.Place
import app.relay.calls.Seat
import app.relay.calls.Stage
import app.relay.calls.TableAsk
import app.relay.calls.veiled
import app.relay.core.Phone
import app.relay.calls.TableCall
import app.relay.core.until
import app.relay.core.Bond
import app.relay.core.Member
import app.relay.core.Contact
import app.relay.core.ChatKind
import app.relay.core.Chat
import app.relay.core.Preview
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.games.gameKinds
import app.relay.ui.Acts
import app.relay.ui.AppTheme
import app.relay.ui.LocalActs
import app.relay.ui.LocalHaptics
import app.relay.ui.Ui
import app.relay.ui.gameName
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The call outside its page: the ask to a table on the line at the top and in the small window; whose call it is over a locked phone; the recent apps picture. */
@RunWith(RobolectricTestRunner::class)
class CallLooksTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private lateinit var b: Phone

    @Before fun setUp() {
        relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        b = rule.work { relay.join("Host", "host_one") }
        rule.work { befriend(app.phone, b) }
        rule.see("Chats")
    }
    @After fun tearDown() { app.graph.calls.now.value = null; b.close(); app.phone.close(); relay.close() }

    private fun call(stage: Stage = Stage.ON) = Call("c1", b.id, false, false, b.id, "Host", null, e.now(), false).also {
        it.seats += Seat(b.id, "Host", null); it.stage = stage; if (stage == Stage.ON) it.seats[0].place = Place.ON
    }

    private var shows = 0
    /** Every showing is a new page: nothing that was open on the one before stays open. */
    private fun show(theme: Int, scale: Float = 1f, content: @Composable () -> Unit) {
        val n = ++shows
        val acts = Acts(app.graph, app.graph.scope)
        rule.runOnUiThread { rule.activity.setContent { AppTheme(theme, scale, true) { CompositionLocalProvider(LocalActs provides acts, LocalHaptics provides false) { androidx.compose.runtime.key(n) { content() } } } } }
        rule.waitForIdle()
    }

    @Test fun theAskOnTheLineAndInTheSmallWindow() {
        val c = call().also { it.table = TableAsk("room", "secret", "ludo", "Host", false, false, b.id) }
        app.graph.calls.now.value = c
        for ((name, theme, scale) in listOf(Triple("light", Theme.LIGHT, 1f), Triple("dark", Theme.DARK, 1f), Triple("large", Theme.LIGHT, 1.6f))) {
            show(theme, scale) { Column { CallStrip(app.graph) } }
            rule.see("Host wants to play Homeward"); rule.see("Join"); rule.see("Not now")
            // While the ask stands the line still leads back to the call: it was the only way to hang up, and it was gone.
            assertTrue("no way back to the call ($name)", rule.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("back to the call") { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.OnClick)?.label == "Return to the call" }).fetchSemanticsNodes(false).isNotEmpty())
            rule.shot("call-ask-line-$name")
            show(theme, scale) { Box(Modifier.size(180.dp, 320.dp)) { CallScreen(c, true, false, {}, {}) } }
            rule.see("Asked to play")
            rule.shot("call-ask-small-$name")
        }
        c.atTable = "another"; c.sat = "another" // still at the table of the game before: the question is seen there as well
        show(Theme.LIGHT) { Column { CallStrip(app.graph) } }
        rule.see("Host wants to play Homeward"); rule.see("Not now")
        c.atTable = "room"; c.sat = "room"
        show(Theme.LIGHT) { Column { CallStrip(app.graph) } }
        assertFalse("at that very table nobody is asked", rule.words().contains("wants to play"))
        c.atTable = null; c.sat = null
        c.table = null
        show(Theme.LIGHT) { Column { CallStrip(app.graph) } }
        rule.see("Host")
        assertFalse("the plain line again", rule.words().contains("wants to play"))
    }

    /** The app is opened by hand while a call rings: the line at the top holds both answers, and a touch beside them opens the call's page. */
    @Test fun aRingingCallIsAnsweredFromTheLine() {
        for ((name, theme, scale) in listOf(Triple("light", Theme.LIGHT, 1f), Triple("dark", Theme.DARK, 1f), Triple("large", Theme.LIGHT, 1.6f))) {
            app.graph.calls.now.value = call(Stage.ASKING)
            show(theme, scale) { Column { CallStrip(app.graph) } }
            rule.see("Host"); rule.see("Incoming voice call"); rule.see("Decline"); rule.see("Accept")
            assertTrue("no way to the call's page ($name)", rule.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("the call's page") { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.OnClick)?.label == "Open the call" }).fetchSemanticsNodes().isNotEmpty())
            rule.shot("call-ringing-line-$name")
        }
        while (shadowOf(app).nextStartedActivity != null) { }
        rule.tap("Accept")
        shadowOf(app).nextStartedActivity.let { assertEquals("answered on the call's page, which asks for the microphone", CallActivity::class.java.name to CallActivity.ANSWER, it.component?.className to it.action) }
        rule.tap("Decline")
        rule.waitUntil(10_000) { rule.waitForIdle(); app.graph.calls.now.value?.stage.let { it == null || it == Stage.OVER } }
    }

    /**
     * Answered from a notification, the app wakes in the background and the page of the call is the first thing the graphics chip has to learn. With
     * everything in one picture a weak phone answered no touch for seven seconds, and Android ended the app and the call with it.
     */
    @Test fun thePageOfACallStandsBeforeItsCordsAreDrawn() {
        fun there(tag: String) = rule.onAllNodes(androidx.compose.ui.test.hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes(false).isNotEmpty()
        for (stage in listOf(Stage.JOINING, Stage.ASKING)) {
            val c = call(stage)
            rule.mainClock.autoAdvance = false
            show(Theme.LIGHT) { CallScreen(c, false, false, {}, {}) }
            val button = if (stage == Stage.ASKING) "Decline" else "End"; var frames = 0
            while (button !in rule.words() && frames++ < 10) { rule.mainClock.advanceTimeByFrame(); rule.waitForIdle() } // the page before this one goes with the next picture
            assertTrue("the name and the buttons stand in the first picture of the page ($stage, $frames): ${rule.words()}", "Host" in rule.words() && button in rule.words())
            assertFalse("the cords are in the first picture ($stage)", there("call-cords")); assertFalse("the face is in the first picture ($stage)", there("call-face"))
            repeat(10) { rule.mainClock.advanceTimeByFrame(); rule.waitForIdle() }
            assertTrue("the whole page after ten pictures ($stage)", there("call-cords") && there("call-face"))
            c.stage = Stage.ON; c.seats[0].place = Place.ON
            repeat(2) { rule.mainClock.advanceTimeByFrame(); rule.waitForIdle() }
            assertTrue("what stood there stays when they talk ($stage)", there("call-cords") && there("call-face"))
            rule.mainClock.autoAdvance = true
        }
    }

    @Test fun aHiddenChatsCallOverALockedPhone() {
        rule.work { app.graph.code.set("2580"); e.chats.change(b.id) { it.copy(locked = true) } }
        val c = call()
        assertTrue("a hidden chat over a locked phone", rule.work { app.graph.veiled(c, true) })
        assertFalse("unlocked it says whose", rule.work { app.graph.veiled(c, false) })
        c.veiled = true
        show(Theme.LIGHT) { CallScreen(c, false, false, {}, {}) }
        rule.see("Contact")
        assertFalse("no name on the page: ${rule.words()}", rule.words().contains("Host"))
        rule.shot("call-veiled")
        show(Theme.LIGHT) { Box(Modifier.size(180.dp, 320.dp)) { CallScreen(c, true, false, {}, {}) } }
        assertFalse("no name in the small window: ${rule.words()}", rule.words().contains("Host"))
        c.veiled = false
        show(Theme.LIGHT) { CallScreen(c, false, false, {}, {}) }
        rule.see("Host")

        // an ordinary chat at "Nothing": only while it rings
        rule.work { e.chats.change(b.id) { it.copy(locked = false) }; e.save { it.copy(preview = Preview.NOTHING) } }
        assertTrue("ringing at Nothing", rule.work { app.graph.veiled(call(Stage.ASKING), true) })
        assertFalse("answered, the person knows whom they talk to", rule.work { app.graph.veiled(call(), true) })
    }

    /** A running video hides the buttons after four seconds. What was opened from them stays until the person closes it: it used to go with them. */
    @Test fun aSheetStaysOpenWhileTheVideoRuns() {
        val c = call().also { it.seats[0].device = 1; it.seats[0].camera = true; it.seats[0].picture = "picture of Host" }
        show(Theme.LIGHT) { CallScreen(c, false, false, {}, {}) }
        fun later(ms: Long = 10_000) { rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }
        fun shown(name: String) = rule.onAllNodes(hasText(name)).fetchSemanticsNodes(false).isNotEmpty()
        assertTrue("the video runs: ${rule.words()}", shown("End") && !shown("Waiting for the others"))
        later()
        assertFalse("the buttons step aside: ${rule.words()}", shown("End"))
        rule.onAllNodes(isRoot()).onFirst().performTouchInput { click(center) }
        rule.tap("More"); rule.see("Play a game together")
        later()
        assertTrue("More is still open: ${rule.words()}", shown("Play a game together"))
        rule.tap("Play a game together"); rule.see("Play over the call")
        later()
        assertTrue("the games are still open: ${rule.words()}", shown("Play over the call"))
        rule.shot("call-games-over-video")
    }

    /** What More offers: always a new game; while a game runs the way back to it above that, for a guest as well. And the two questions of somebody who waits at a table. */
    @Test fun moreOffersTheWayBackAndANewGame() {
        for ((name, theme, scale) in listOf(Triple("light", Theme.LIGHT, 1f), Triple("dark", Theme.DARK, 1f), Triple("large", Theme.LIGHT, 1.6f))) {
            val c = call()
            show(theme, scale) { CallScreen(c, false, false, {}, {}) }
            assertFalse("no game, no line", "Back to the table" in rule.words())
            rule.tap("More"); rule.see("Play a game together"); assertFalse("$name: nothing to go back to: ${rule.words()}", "Back to the Beadfall table" in rule.words())
            for (mine in listOf(true, false)) {
                val g = call().also { it.table = TableAsk("room", "secret", "beads", "Host", mine, false, b.id); it.sat = "room" }
                show(theme, scale) { CallScreen(g, false, false, {}, {}) }
                rule.see("At the table: Beadfall"); rule.see("Back to the table"); assertTrue("$name: the name of the game is whole", rule.uncut("At the table: Beadfall"))
                rule.tap("More"); rule.see("Back to the Beadfall table"); rule.see("Play a game together"); rule.waitForIdle()
                fun top(text: String) = rule.onAllNodes(hasText(text)).onFirst().fetchSemanticsNode().positionInRoot.y
                assertTrue("the new game stands below", top("Back to the Beadfall table") < top("Play a game together"))
                if (mine) rule.shot("call-more-game-runs-$name")
            }
            for (again in listOf(true, false)) {
                val w = call().also { it.table = TableAsk("room", "secret", "beads", "Host", false, false, b.id, waits = true, again = again) }
                show(theme, scale) { CallScreen(w, false, false, {}, {}) }
                rule.see(if (again) "Host would like another round of Beadfall" else "Host waits at the table: Beadfall"); rule.see("Not now"); rule.see("Join")
                rule.shot("call-asked-${if (again) "again" else "waits"}-$name")
                rule.tap("More"); rule.see("Play a game together"); assertFalse("asked, not at the table", "Back to the Beadfall table" in rule.words())
            }
        }
    }

    /** Seven games over the call: in the order of the Play page, each whole, also with large text on a small phone; what is below is reached with the finger. */
    private fun games(look: String) {
        for ((name, theme, scale) in listOf(Triple("light", Theme.LIGHT, 1f), Triple("dark", Theme.DARK, 1f), Triple("large", Theme.LIGHT, 2f))) {
            show(theme, scale) { CallScreen(call(), false, false, {}, {}) }
            rule.tap("More"); rule.tap("Play a game together"); rule.see("Play over the call"); rule.waitForIdle(); rule.shot("call-games-$look-$name")
            val all = gameKinds.map { gameName(it) }
            for (g in all) rule.onAllNodes(hasText(g) and hasClickAction()).onFirst().performScrollTo() // the last one, too, can be brought up
            val now = all.map { g -> rule.onAllNodes(hasText(g) and hasClickAction()).onFirst().fetchSemanticsNode().positionInRoot.y } // where they stand to each other at one moment
            assertEquals("$look-$name: the order of the Play page", now.sorted(), now)
            for (g in all) assertTrue("$look-$name: $g is whole", rule.uncut(g))
            rule.shot("call-games-$look-$name-end")
        }
    }
    private fun choices(name: String, scale: Float = 1f) {
        for ((look, theme) in listOf("light" to Theme.LIGHT, "dark" to Theme.DARK)) {
            show(theme, scale) {
                val s by e.settings.collectAsState()
                Column(Modifier.fillMaxSize().background(Ui.c.bg).verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(12.dp)) { CallChoices(s, { change -> app.graph.scope.launch { e.save(change) } }, true) }
            }
            rule.onAllNodes(hasText("Video only on Wi-Fi")).onFirst().performScrollTo()
            rule.shot("call-choices-$name-$look")
            assertEquals(emptyList<String>(), rule.stumbles())
            val was = e.settings.value.callWifi
            rule.tap("Video only on Wi-Fi")
            rule.work { until("the choice is kept") { e.settings.value.callWifi != was } }
        }
    }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun theChoicesAboutCalls() = choices("phone")
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theChoicesAboutCallsOnTheNarrowestPhone() = choices("narrow")
    @Config(qualifiers = "w892dp-h412dp-xhdpi") @Test fun theChoicesAboutCallsLyingDown() = choices("flat")
    @Config(qualifiers = "w360dp-h780dp-xhdpi") @Test fun theChoicesAboutCallsInLargeText() = choices("large", 1.6f)
    @Config(qualifiers = "w840dp-h1000dp-xhdpi") @Test fun theChoicesAboutCallsOnATablet() = choices("tablet")

    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun gamesOverACall() = games("phone")
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun gamesOverACallOnASmallPhone() = games("small")

    /** One's own small picture is pulled to a corner. On a phone that lies down there was no lower place for it, and pulling it ended the call page. */
    private fun ownPicture(look: String) {
        val c = call().also { it.camera = true; it.seats[0].device = 1; it.seats[0].camera = true; it.seats[0].picture = "picture of Host" }
        show(Theme.LIGHT) { CallScreen(c, false, false, {}, {}) }
        fun own() = rule.onAllNodes(hasContentDescription("Your own video")).onFirst()
        fun at() = own().fetchSemanticsNode().boundsInRoot
        fun pull(x: Float, y: Float) { own().performTouchInput { down(center); repeat(20) { moveBy(androidx.compose.ui.geometry.Offset(x / 20, y / 20)) }; up() }; rule.waitForIdle() }
        val buttons = rule.onAllNodes(hasText("End")).onFirst().fetchSemanticsNode().boundsInRoot.top
        val page = rule.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().boundsInRoot
        val start = at()
        assertTrue("it begins at the right", start.right > page.width * 0.8f)
        pull(-3_000f, 3_000f)
        val low = at(); rule.shot("own-picture-$look")
        assertTrue("it goes to the left: $low", low.left < page.width * 0.2f)
        assertTrue("above the buttons, or at the top where there is no lower place: $low, buttons at $buttons", low.bottom <= buttons + 1 || kotlin.math.abs(low.top - start.top) < 2)
        assertTrue("whole on the page: $low in $page", low.top >= 0 && low.bottom <= page.bottom && low.height > 100)
        pull(3_000f, -3_000f)
        assertEquals("and back", start, at())
    }
    @Test fun onesOwnPictureGoesToAnyCorner() = ownPicture("tall")
    @Config(qualifiers = "w320dp-h568dp-xhdpi")
    @Test fun onesOwnPictureGoesToAnyCornerOnTheNarrowestPhone() = ownPicture("narrowest")
    @Config(qualifiers = "w780dp-h360dp-xhdpi")
    @Test fun onesOwnPictureGoesToAnyCornerLyingDown() = ownPicture("flat")

    /** On hold, or asked to a table: the notice stands above who is called, never on it. The name used to lie under it. */
    private fun noticesAndName(look: String) {
        fun box(text: String) = rule.onAllNodes(hasText(text)).onFirst().fetchSemanticsNode().boundsInRoot
        for ((name, theme, scale) in listOf(Triple("light", Theme.LIGHT, 1f), Triple("dark", Theme.DARK, 1f), Triple("large", Theme.LIGHT, 1.6f))) for (asked in listOf(false, true)) for (there in listOf(false, true)) {
            val c = call().also { if (there) it.seats.forEach { s -> s.held = true; s.device = 1 } else it.held = true; if (asked) it.table = TableAsk("room", "secret", "ludo", "Host", false, false, b.id) }
            show(theme, scale) { CallScreen(c, false, false, {}, {}) }
            val words = if (there) listOf("Host is on another call. This one is on hold, and nobody hears you until it goes on.") else listOf("On hold while another call is active", "Back to this call")
            words.forEach { rule.see(it) }; if (there) rule.gone("Back to this call")
            val at = "$look-$name-${if (asked) "asked" else "held"}${if (there) "-there" else ""}"
            rule.shot("call-notice-$at")
            val notices = listOfNotNull(*words.toTypedArray(), "Host has set a table: Homeward".takeIf { asked }, "Join".takeIf { asked }).map { it to box(it) }
            val state = if (there) "On hold, on another call" else "On hold"
            for (said in listOf(state, "Host")) {
                val own = box(said)
                assertTrue("$at: \"$said\" is seen: $own", own.width > 0 && own.height > 0)
                for ((what, there) in notices) assertFalse("$at: \"$what\" $there lies on \"$said\" $own", there.overlaps(own))
                assertTrue("$at: \"$said\" $own is above the buttons ${box("End")}", own.bottom <= box("End").top)
            }
            // The cords end in a white disc under the face: without a face they go too, or the name stands white on white.
            fun tagged(tag: String) = rule.onAllNodes(hasTestTag(tag), true).fetchSemanticsNodes(false).firstOrNull()?.boundsInRoot
            val face = tagged("call-face")
            if (face == null) assertTrue("$at: a disc without a face lies under the words", tagged("call-cords") == null)
            else for (said in listOf(state, "Host")) assertFalse("$at: the face $face lies under \"$said\" ${box(said)}", face.overlaps(box(said)))
        }
    }
    @Test fun aNoticeNeverCoversWhoIsCalled() = noticesAndName("tall")
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun aNoticeNeverCoversWhoIsCalledOnASmallPhone() = noticesAndName("small")
    @Config(qualifiers = "w892dp-h412dp-xhdpi")
    @Test fun aNoticeNeverCoversWhoIsCalledLyingDown() = noticesAndName("flat")

    /** "Stop video" stood in two lines and "Speaker" lost its last letter to a second one, each in a size of its own; "End" stood lower than the others. */
    @Config(qualifiers = "w392dp-h780dp-xhdpi")
    @Test fun everyButtonAndItsNameAreWhole() = buttons("usual", 1f)
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun everyButtonAndItsNameAreWholeOnASmallPhone() = buttons("small", 1f)
    @Config(qualifiers = "w320dp-h568dp-xhdpi")
    @Test fun everyButtonAndItsNameAreWholeOnTheNarrowestPhone() = buttons("narrowest", 1f)
    @Config(qualifiers = "w360dp-h780dp-xhdpi")
    @Test fun everyButtonAndItsNameAreWholeWithLargeText() = buttons("large", 1.4f)
    @Config(qualifiers = "w360dp-h780dp-xhdpi")
    @Test fun everyButtonAndItsNameAreWholeWithTheLargestText() = buttons("largest", 2f)

    private fun buttons(name: String, scale: Float) {
        val c = call().also { it.camera = true }
        show(Theme.LIGHT, scale) { CallScreen(c, false, false, {}, {}, {}) }
        rule.shot("call-buttons-$name")
        even(name, listOf("Mute", "Speaker", "Video", "More", "End"))
        assertEquals("a reader hears what it does", 1, rule.onAllNodes(hasContentDescription("Stop video")).fetchSemanticsNodes().size)
        val asks = Call("c2", b.id, false, false, b.id, "Host", null, e.now(), true).also { it.seats += Seat(b.id, "Host", null); it.stage = Stage.ASKING }
        show(Theme.LIGHT, scale) { CallScreen(asks, false, false, {}, {}, {}) }
        rule.shot("call-answers-$name")
        even("$name, answering", listOf("Decline", "Message", "Voice only", "Accept"))
    }

    /** The names under a row of buttons: whole, in one line, all of one size and on one height; the circles stand on one line, too. */
    private fun even(name: String, names: List<String>) {
        val d = app.resources.displayMetrics.density
        val keys = names.map { n -> rule.onAllNodes(hasText(n) and androidx.compose.ui.test.hasClickAction()).onFirst().fetchSemanticsNode().boundsInRoot }
        val words = names.zip(keys).map { (n, k) ->
            assertTrue("$name: $n is ${k.width / d} dp wide", k.width >= 60 * d - 1)
            assertTrue("$name: $n ends at ${k.right}", k.left >= 0 && k.right <= app.resources.displayMetrics.widthPixels)
            val word = rule.onAllNodes(hasText(n), useUnmergedTree = true).onFirst().fetchSemanticsNode()
            val laid = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            word.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult)?.action?.invoke(laid)
            assertEquals("$name: lines of $n", 1, laid.single().lineCount)
            assertFalse("$name: the name $n is shortened", laid.single().isLineEllipsized(0))
            val t = word.boundsInRoot
            assertTrue("$name: the name $n reaches into the corner: $t in $k", t.left - k.left >= 5 * d || k.bottom - t.bottom >= 4 * d - 1)
            laid.single().layoutInput.style.fontSize to t
        }
        assertEquals("$name: sizes of the names", 1, words.map { it.first }.toSet().size)
        assertTrue("$name: heights of the names ${words.map { it.second.top }}", words.maxOf { it.second.top } - words.minOf { it.second.top } <= 1)
        for ((l, r) in keys.zipWithNext()) assertTrue("$name: two buttons overlap: $l $r", l.right <= r.left + 1)
    }

    /** 32 people who talk, and eight who film: the page as it stands then. The name of the call, the people and the buttons are apart, and the list holds everybody. */
    private fun many(look: String) {
        fun box(text: String) = rule.onAllNodes(hasText(text)).onFirst().fetchSemanticsNode().boundsInRoot
        fun crowd(n: Int, video: Boolean) = Call("c7", "big", true, false, b.id, "Weekend circle", null, e.now(), video).also { c ->
            for (i in 1 until n) c.seats += Seat("g$i", listOf("Guest", "Contact", "Player", "Host")[i % 4] + " $i", null).also { it.place = Place.ON; it.device = i; it.muted = i % 5 == 0; if (video && i % 3 != 0) { it.camera = true; it.picture = "picture of $i" } }
            c.stage = Stage.ON; c.muted = true
        }
        for ((name, theme) in listOf("light" to Theme.LIGHT, "dark" to Theme.DARK)) {
            show(theme) { CallScreen(crowd(Calls.PEOPLE, false), false, false, {}, {}) }
            rule.see("Weekend circle"); rule.shot("call-many-$look-$name")
            val people = rule.onNodeWithTag("people").fetchSemanticsNode().boundsInRoot
            assertTrue("$look, $name: the people $people reach the buttons ${box("End")}", people.bottom <= box("End").top)
            assertTrue("$look, $name: the people $people begin above the name ${box("Weekend circle")}", people.top >= box("Weekend circle").bottom - 1)
            rule.onNode(androidx.compose.ui.test.SemanticsMatcher("everybody") { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.OnClick)?.label == "Show everybody in the call" }).performClick()
            rule.see("In the call"); rule.waitForIdle(); rule.shot("call-many-$look-$name-all")
            show(theme) { CallScreen(crowd(Calls.VIDEO_PEOPLE, true), false, false, {}, {}) }
            rule.waitForIdle(); rule.shot("call-many-$look-$name-films")
            assertTrue("$look, $name: one's own name is among the films: ${rule.words()}", rule.words().contains("You"))
        }
    }
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun aCallOfMany() = many("phone")
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun aCallOfManyOnASmallPhone() = many("small")

    /** The sheet behind the long press is a part of the buttons as well: a running video must not take it away. */
    @Test fun whatTheOthersSeeStaysOpenWhileTheVideoRuns() {
        val c = call().also { it.seats[0].device = 1; it.seats[0].camera = true; it.seats[0].picture = "picture of Host" }
        show(Theme.LIGHT) { CallScreen(c, false, false, {}, {}, {}) }
        rule.onNode(hasText("Video")).performTouchInput { longClick() }
        rule.see("What the others see")
        rule.mainClock.advanceTimeBy(10_000); rule.waitForIdle()
        assertTrue("still open: ${rule.words()}", rule.words().contains("What the others see"))
    }

    /** Nobody answered in a large group: "Call again" asks whom to ring; it does not just close. */
    @Test fun callAgainInALargeGroupAsksWhomToRing() {
        val all = (1..Calls.PEOPLE).map { "g$it" }
        rule.work { e.tx {
            put(Chat("big", ChatKind.GROUP, "Circle"))
            all.forEachIndexed { i, id -> put(Contact(id, "Guest ${i + 1}", bond = Bond.FRIEND)); put(Member("big", id, false)) }
        } }
        val c = Call("c9", "big", true, true, e.me.value!!.id, "Circle", null, e.now(), false).also { it.stage = Stage.OVER; it.note = "No answer" }
        app.graph.calls.now.value = c
        show(Theme.LIGHT) { CallScreen(c, false, false, {}, {}) }
        rule.tap("Call again")
        rule.see("Whom to ring"); rule.see("Up to 31 people besides you."); rule.see("Guest 1")
        assertEquals("the page waits for the answer", c, app.graph.calls.now.value)
    }

    /** Only the other one had a camera on: "Call again" is a voice call as before, and films nobody. */
    @Test fun callAgainFilmsNobodyWhoWasNotFilmed() {
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO, android.Manifest.permission.CAMERA)
        for ((mine, then) in listOf(false to false, true to true)) {
            val c = call(Stage.OVER).also { it.video = true; it.camera = mine; it.note = "The connection was lost" }
            app.graph.calls.now.value = c
            show(Theme.LIGHT) { CallScreen(c, false, false, {}, {}) }
            rule.tap("Call again"); rule.see("${if (mine) "Video" else "Voice"} call to"); assertEquals("not before the yes", c, app.graph.calls.now.value); rule.tap("Call")
            rule.holds("it rings") { app.graph.calls.now.value.let { it != null && it !== c } }
            assertEquals("filmed before: $mine", then, app.graph.calls.now.value!!.let { it.video && it.camera })
            rule.runOnUiThread { app.graph.calls.hangUp(); app.graph.calls.close() }
        }
    }

    /** The headset mutes between the drawing of the button and the touch: "Mute" never means "heard again". */
    @Test fun theMuteButtonDoesWhatItShows() {
        val c = call(); app.graph.calls.now.value = c
        show(Theme.LIGHT) { CallScreen(c, false, false, {}, {}) }
        rule.see("Mute")
        val press = rule.onAllNodes(hasText("Mute") and hasClickAction()).fetchSemanticsNodes(false).last().config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!
        rule.runOnUiThread { app.graph.calls.hush(c, true); press() }
        assertTrue("still muted", c.muted)
        rule.tap("Unmute"); assertFalse(c.muted)
    }

    /** The caller gives up while an answer is being written: the words wait in the chat; closing the sheet does not lose them either. */
    @Test fun wordsForTheCallerWaitInTheChatWhenTheRingingEnds() {
        val c = call(Stage.ASKING)
        app.graph.calls.now.value = c
        show(Theme.LIGHT) { CallScreen(c, false, false, {}, {}) }
        rule.tap("Message")
        rule.write("Write your own", "I will be there at six")
        rule.runOnUiThread { c.stage = Stage.OVER }
        rule.waitForIdle()
        rule.work { until("the draft", why = { e.tx { chat(b.id) }?.draft.orEmpty() }) { e.tx { chat(b.id) }?.draft == "I will be there at six" } }
    }

    /** The app's lock comes over a game table in a call: the person still sits there, nothing opens over the lock; leaving the table does lead back to the call. */
    @Test fun theLockOverATableChangesNothingAtIt() {
        val c = call()
        app.graph.calls.now.value = c
        val open = androidx.compose.runtime.mutableStateOf(true)
        show(Theme.LIGHT) {
            val locked = app.graph.lock.shown.collectAsState().value
            if (!locked && open.value) TableCall("t1") { androidx.compose.material3.Text("The board") }
        }
        rule.waitUntil(20_000) { c.atTable == "t1" }
        while (org.robolectric.Shadows.shadowOf(app).nextStartedActivity != null) Unit
        app.graph.lock.shown.value = true; rule.waitForIdle()
        assertEquals("still at the table", "t1", c.atTable)
        assertEquals("nothing opened over the lock", null, org.robolectric.Shadows.shadowOf(app).nextStartedActivity)
        app.graph.lock.shown.value = false; rule.waitForIdle()
        rule.see("The board")
        assertEquals("t1", c.atTable)
        rule.runOnUiThread { open.value = false }; rule.waitForIdle()
        assertEquals("left the table", null, c.atTable)
        assertEquals(CallActivity::class.java.name, org.robolectric.Shadows.shadowOf(app).nextStartedActivity?.component?.className)
    }

    /** The app is left at a table and opened again: somebody looks at the call again, and the camera that rested films. */
    @Test fun backAtTheTableTheCallIsLookedAtAgain() {
        val c = call(); app.graph.calls.now.value = c
        show(Theme.LIGHT) { TableCall("t1") { androidx.compose.material3.Text("The board") } }
        rule.holds("looked at") { c.atTable == "t1" && app.graph.calls.watched }
        rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        rule.runOnUiThread { app.graph.calls.watched = false; c.wanted = true } // as when the app is left
        rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        rule.holds("looked at again") { app.graph.calls.watched && !c.wanted }
        assertEquals("t1", c.atTable)
    }

    /** Android refused the camera or the microphone, for good or during the call: the page says so and leads to the settings; the call goes on. */
    @Test fun aRefusedCameraOrMicrophoneIsSaidWithTheWayToTheSettings() {
        val c = call()
        app.graph.calls.now.value = c
        for ((what, words) in listOf("camera" to "Android is not allowing the camera", "microphone" to "Android is not allowing the microphone")) {
            c.denied = what
            show(Theme.LIGHT) { CallScreen(c, false, false, {}, {}) }
            rule.see(words)
            rule.shot("call-refused-$what")
            rule.tap("Open settings")
            val i = org.robolectric.Shadows.shadowOf(app).nextStartedActivity
            assertEquals(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, i?.action)
            assertEquals("package:${app.packageName}", i?.data.toString())
            rule.tap("Not now")
            assertFalse("closed: ${rule.words()}", rule.words().contains(words))
            assertEquals(Stage.ON, c.stage)
        }
    }

    /** Sharing the screen sits out of the way: not in More, but behind a long press on Video, and as actions for screen readers. Stopping is always in sight. */
    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test fun theScreenIsSharedFromALongPressOnVideo() {
        val c = call()
        app.graph.calls.now.value = c
        var shared: Boolean? = null
        for ((name, theme) in listOf("light" to Theme.LIGHT, "dark" to Theme.DARK)) {
            show(theme) { CallScreen(c, false, false, {}, {}, { shared = it }) }
            rule.tap("More")
            rule.see("Open the chat"); rule.see("Add somebody"); rule.see("Play a game together")
            assertFalse("no screen sharing in More: ${rule.words()}", rule.words().contains("Share your screen"))
            show(theme) { CallScreen(c, false, false, {}, {}, { shared = it }) }
            rule.onNode(androidx.compose.ui.test.hasText("Video")).performTouchInput { longClick() }
            rule.see("What the others see"); rule.see("Front camera"); rule.see("Back camera"); rule.see("Share your screen")
            rule.shot("call-what-others-see-$name")
        }
        rule.tap("Share your screen")
        assertEquals("Android's question comes next", true, shared)
        assertFalse("refused or not yet answered: nothing is shared", c.sharing)

        // the same three for a screen reader, without a long press
        shared = null
        show(Theme.LIGHT) { CallScreen(c, false, false, {}, {}, { shared = it }) }
        val video = rule.onNode(androidx.compose.ui.test.hasText("Video"), useUnmergedTree = false)
        val names = video.fetchSemanticsNode().config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.CustomActions).orEmpty().map { it.label }
        assertEquals(listOf("Front camera", "Back camera", "Share your screen"), names)
        video.performCustomAccessibilityActionWithLabel("Share your screen")
        assertEquals(true, shared)

        // while sharing, stopping is in sight on the page
        c.sharing = true
        show(Theme.LIGHT) { CallScreen(c, false, false, {}, {}, { shared = it }) }
        rule.see("Stop")
        assertTrue(rule.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("stops sharing") { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.OnClick)?.label == "Stop sharing your screen" }).fetchSemanticsNodes().isNotEmpty())
        rule.shot("call-sharing-stop")
    }

    /** Android 8 to 12: with the app lock on, the window is secure while the app is away, and ordinary again on return. */
    @Config(sdk = [32])
    @Test fun theRecentAppsPictureHidesWithTheLock() {
        rule.work { e.save { it.copy(lock = true) } }
        fun secure() = rule.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
        rule.waitForIdle()
        assertFalse("screenshots possible in the app", secure())
        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        var away = false
        rule.activityRule.scenario.onActivity { away = it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0 }
        assertTrue("secure while away", away)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
        assertFalse("ordinary again", secure())
    }
}
