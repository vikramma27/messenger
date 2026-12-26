package app.relay

import android.provider.Settings.Global
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Online
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.mono
import app.relay.core.until
import app.relay.games.Draft
import app.relay.games.about
import app.relay.games.action
import app.relay.games.gameKinds
import app.relay.games.loftRows
import app.relay.games.nextScene
import app.relay.ui.Page
import app.relay.ui.Spot
import app.relay.ui.gameName
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The scenes of the quiet pages: the games unroll from their cord and play a little, the threads of the chats run through the
 * assistant's eye, and under a short list of chats they run on to the pencil. Everything can be used from the first moment,
 * comes to rest, and stands still at once for whoever wants no movement.
 */
@RunWith(RobolectricTestRunner::class)
class ScenesTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val nav get() = rule.activity.nav!!
    private val games = listOf("Hushword", "Beadfall", "Homeward", "Shades", "Rosewood", "Hemline", "Twofold")
    /** What is said about the games and ends in dots. */
    private fun cut(words: (String) -> String) = gameKinds.map(words).filter { text ->
        rule.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes(false).any { n ->
            val laid = ArrayList<androidx.compose.ui.text.TextLayoutResult>(); n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(laid)
            laid.any { l -> l.lineCount > 0 && l.isLineEllipsized(l.lineCount - 1) }
        }
    }
    /** The names of games that need more width than they have: they end in dots. */
    private fun shortened() = games.filter { name ->
        rule.onAllNodes(hasText(name), useUnmergedTree = true).fetchSemanticsNodes(false).any { n ->
            val laid = ArrayList<androidx.compose.ui.text.TextLayoutResult>()
            n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(laid)
            laid.any { l -> l.multiParagraph.intrinsics.maxIntrinsicWidth.also { println("$name needs $it and has ${l.size.width}, in ${l.lineCount} lines") } > l.size.width + 1 }
        }
    }
    private lateinit var relay: Relay
    private val folk = ArrayList<Phone>()

    /** The test phone stands still otherwise; it is told before the app starts. */
    init { Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f) }

    @Before fun setUp() {
        relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true, backupNoted = true) } }
        rule.see("Chats")
    }
    @After fun tearDown() { folk.forEach(Phone::close); app.phone.close(); relay.close() }

    private fun meet(vararg names: String) = names.forEach { n ->
        val p = rule.work { relay.join(n, n.lowercase().replace(' ', '_') + "_one") }; folk += p
        rule.work { befriend(app.phone, p); val g = p.e.chats.send(e.me.value!!.id, "Good morning"); until("it arrives") { e.dao.message(g) != null } }
    }
    private fun at(s: Spot) = rule.runOnUiThread { nav.home(); nav.tab = s }
    /** Pictures while it moves, at these times after the page was opened. */
    private fun film(name: String, open: () -> Unit, vararg times: Long) {
        rule.mainClock.autoAdvance = false
        open(); rule.waitForIdle(); var now = 0L
        for (t in times) { rule.mainClock.advanceTimeBy(t - now); now = t; rule.shot("$name-$t") }
        rule.mainClock.autoAdvance = true; rule.waitForIdle()
    }
    private fun look(dark: Boolean, still: Boolean = false) = rule.work { e.save { it.copy(theme = if (dark) Theme.DARK else Theme.LIGHT, reduceMotion = still) } }

    @Test fun theGamesUnrollFromTheirCord() {
        look(false)
        film("scene-play", { at(Spot.PLAY) }, 250, 500, 750, 1000, 1500, 2600, 4200, 4800, 5400)
        games.forEach { rule.see(it) }
        rule.shot("scene-play-rest")
        // The second visit: they hang already.
        at(Spot.CHATS); rule.waitForIdle()
        film("scene-play-again", { at(Spot.PLAY) }, 300, 600)
        look(true); rule.waitForIdle(); rule.shot("scene-play-dark")
    }

    /** However many games there are, no row has a gap: the first cloth is as broad as two when one place would stay empty. */
    @Test fun theClothsFillTheirRows() {
        fun rows(n: Int, columns: Int) = loftRows(List(n) { "g$it" }, columns).map { r -> r.map { it.wide } }
        assertEquals(listOf(listOf(1, 1), listOf(1, 1)), rows(4, 2))
        assertEquals(listOf(listOf(2), listOf(1, 1), listOf(1, 1), listOf(1, 1)), rows(7, 2))
        assertEquals(listOf(listOf(2, 1, 1), listOf(1, 1, 1, 1)), rows(7, 4))
        assertEquals(listOf(listOf(1, 1, 1, 1), listOf(1)), rows(5, 4))
        assertEquals(emptyList<List<Int>>(), rows(0, 2))
        for (n in 1..12) for (c in 1..4) assertEquals("each game hangs once: $n in $c", (0 until n).toList(), loftRows(List(n) { "g$it" }, c).flatten().map { it.n })
    }

    /** Only a cloth on the screen plays its scene, one after the other, round and round. */
    @Test fun onlyWhatIsSeenPlays() {
        assertEquals(0, nextScene(-1, 7, setOf(0, 1, 2)))
        assertEquals(2, nextScene(0, 7, setOf(0, 2)))
        assertEquals("round again", 0, nextScene(2, 7, setOf(0, 2)))
        assertEquals("the only one plays again", 5, nextScene(5, 7, setOf(5)))
        assertEquals(null, nextScene(3, 7, emptySet()))
    }

    /** All games in the sheet of a chat, on the smallest phone with larger letters: the last one is reached and opens. */
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 1.3f) @Test fun theLastGameInTheSheetIsReached() {
        meet("Contact"); look(false)
        val chat = folk[0].id
        rule.runOnUiThread { nav.go(Page.Talk(chat)) }; rule.see("Good morning")
        rule.tap("Attach"); rule.tap("Game"); rule.see("Play together")
        val last = rule.onNode(hasText(gameName(gameKinds.last())) and hasClickAction())
        last.performScrollTo(); rule.waitForIdle(); rule.shot("scene-play-sheet-end")
        last.assertIsDisplayed().performClick(); rule.waitForIdle()
        assertEquals(Page.NewGame(gameKinds.last(), chat), nav.stack.last())
    }

    /** Probe: the same touch many times, at several moments, with what lay under the finger. */
    @Test fun probeTheTouch() {
        look(false)
        val lost = mutableListOf<String>()
        for (n in 0 until 40) {
            val wait = listOf(700L, 300L, 500L, 900L)[n % 4]
            at(Spot.CHATS); rule.waitForIdle()
            rule.mainClock.autoAdvance = false
            at(Spot.PLAY); rule.waitForIdle(); rule.mainClock.advanceTimeBy(wait)
            val all = rule.onAllNodes((hasText("Homeward") or hasContentDescription("Homeward")) and hasClickAction())
            val count = all.fetchSemanticsNodes().size
            val before = all.fetchSemanticsNodes().lastOrNull()?.boundsInRoot
            if (count > 0) all.onLast().performClick()
            val after = all.fetchSemanticsNodes().lastOrNull()?.boundsInRoot
            rule.mainClock.autoAdvance = true; rule.waitForIdle()
            val got = nav.stack.last()
            println("PROBE $n wait=$wait count=$count before=$before after=$after got=$got")
            if (got != Page.NewGame("ludo")) lost += "$n/$wait: count=$count $before -> $after, $got"
        }
        assertEquals("lost touches", emptyList<String>(), lost)
    }

    /** Nobody waits for the show: a game can be opened while its cloth is still coming down. */
    @Test fun aGameOpensWhileItsClothStillUnrolls() {
        look(false)
        rule.mainClock.autoAdvance = false
        at(Spot.PLAY); rule.waitForIdle(); rule.mainClock.advanceTimeBy(700)
        rule.onAllNodes((hasText("Homeward") or hasContentDescription("Homeward")) and hasClickAction()).onLast().performClick()
        rule.mainClock.autoAdvance = true; rule.waitForIdle()
        assertEquals(Page.NewGame("ludo"), nav.stack.last())
        rule.see("Bring your four pieces"); rule.shot("scene-new-game")
    }

    @Test fun whoWantsNoMovementSeesTheGamesAtOnce() {
        look(false, still = true)
        rule.work { until("the service has said which games there are") { e.online.value == Online.ON && app.graph.tables.fresh.value } } // the words about it would change meanwhile
        rule.mainClock.autoAdvance = false
        at(Spot.PLAY); rule.waitForIdle(); rule.mainClock.advanceTimeBy(400)
        rule.shot("scene-play-still")
        val then = rule.words(); rule.mainClock.advanceTimeBy(8_000)
        assertEquals("nothing changes any more", then, rule.words())
        rule.mainClock.autoAdvance = true
    }

    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theGamesOnASmallPhone() { look(false); at(Spot.PLAY); games.forEach { rule.see(it) }; rule.shot("scene-play-small"); assertEquals("names that are cut", emptyList<String>(), shortened())
        assertEquals("words about a game that are cut", emptyList<String>(), cut { about(it) }) }
    @Config(qualifiers = "w900dp-h1200dp-xhdpi") @Test fun theGamesOnATablet() { look(false); at(Spot.PLAY); games.forEach { rule.see(it) }; rule.shot("scene-play-tablet"); firstCloth()
        // The cords of the Play page ended as stubs in the bar at the left, across its line.
        val b = android.graphics.BitmapFactory.decodeFile("build/shots/scene-play-tablet.png"); val x = 2 * 77; assertEquals("the whole screen is in the picture", 1800, b.width)
        val own = rule.onAllNodes(androidx.compose.ui.test.SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Tab)).fetchSemanticsNodes().map { it.boundsInRoot }
        assertEquals("rows where something stands in the bar", emptyList<Int>(), (0 until b.height).filter { y -> own.none { y >= it.top && y <= it.bottom } && android.graphics.Color.red(b.getPixel(x, y)) < 128 }) }
    /** The sentence and the number of people on the broad cloth: on a phone of 360 dp, and beside the list on a tablet, the last line was cut by the hem. */
    private fun firstCloth() { for (t in listOf(about("carrom"), "2 to 4 people")) {
        val laid = ArrayList<androidx.compose.ui.text.TextLayoutResult>()
        rule.onAllNodes(hasText(t), useUnmergedTree = true).fetchSemanticsNodes().forEach { it.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(laid) }
        assertTrue("$t is there", laid.isNotEmpty()); assertTrue("\"$t\" is cut", laid.none { it.didOverflowHeight || it.isLineEllipsized(it.lineCount - 1) })
    } }
    @Config(qualifiers = "w360dp-h800dp-xhdpi") @Test fun theFirstClothOnAUsualSmallPhone() { look(false); at(Spot.PLAY); games.forEach { rule.see(it) }; rule.shot("scene-play-360"); firstCloth() }
    @Config(qualifiers = "w412dp-h892dp-xhdpi", fontScale = 1.2f) @Test fun theFirstClothWithSomewhatLargerLetters() { look(false); at(Spot.PLAY); games.forEach { rule.see(it) }; rule.shot("scene-play-120"); firstCloth() }
    @Config(fontScale = 2f) @Test fun theGamesInLargeText() { look(false); at(Spot.PLAY); games.forEach { rule.see(it) }; rule.shot("scene-play-large-text"); assertEquals("names that are cut", emptyList<String>(), shortened()) }

    @Test fun theThreadsOfTheChatsRunThroughTheEye() {
        meet("Contact", "Host", "Guest")
        look(false); rule.work { e.save { it.copy(ai = true) } }
        film("scene-spindle", { at(Spot.ASSISTANT) }, 300, 600, 900, 1500)
        rule.see("Ask your chats"); rule.see("Sum up a chat"); rule.shot("scene-spindle-rest")
        rule.write("Ask about your chats", "Good morning"); rule.tap("Send")
        rule.see("Good morning"); rule.waitForIdle(); rule.shot("scene-spindle-answered")
        rule.gone("Ask your chats") // the page is there for the answer now
        look(true); rule.waitForIdle(); rule.shot("scene-spindle-dark")
    }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theAssistantOnASmallPhone() { look(false); rule.work { e.save { it.copy(ai = true) } }; at(Spot.ASSISTANT); rule.see("Draft a reply"); rule.gone("Ask your chats"); rule.shot("scene-spindle-small") }
    @Config(fontScale = 2f) @Test fun theAssistantInLargeText() { look(false); rule.work { e.save { it.copy(ai = true) } }; at(Spot.ASSISTANT); rule.see("Draft a reply"); rule.gone("Ask your chats"); rule.shot("scene-spindle-large-text") }

    /** Hushword for two: the room opens, the other one's letters come, their guess is woven in, and what it found flies to its cloth on the way and to its finder. */
    @Test fun fourWordsOnOneTable() {
        look(false); meet("Contact"); val o = folk[0]
        val t = rule.work { app.graph.tables.create("words").also { o.e.net().joinRoom(it.id, it.secret) } }
        rule.runOnUiThread { nav.home(); nav.go(Page.Game(t.id)) }; o.e.net().at(t.id)
        rule.see("Four words in a row"); rule.shot("scene-four-lobby")
        fun now() = app.graph.tables.rooms.value.getValue(t.id)
        rule.mainClock.autoAdvance = false
        film("scene-four-open", { rule.work { app.graph.tables.op(t.id, "start"); until("it runs") { now().fourWords } } }, 300, 900, 1600, 2600, 4200)
        rule.waitUntil(20_000) { rule.waitForIdle(); mono() > now().got + now().startsIn }
        rule.mainClock.autoAdvance = false
        rule.work { o.e.net().tell(t.id, "draft", Draft(0, "stor").number); until("their letters") { app.graph.tables.drafts.value[t.id]?.isNotEmpty() == true } }
        rule.mainClock.advanceTimeBy(900); rule.shot("scene-four-typing")
        film("scene-four-guess", { rule.work { o.e.net().tell(t.id, "draft", Draft(0, "store").number); o.e.net().play(t.id, action("guess") { put("cloth", 0); put("word", "store") }); o.e.net().tell(t.id, "draft", Draft(0, "").number); until("their row") { now().game.toString().contains("store") } } }, 400, 800, 1200, 1700, 2100, 2600)
        rule.see("Send the guess")
        look(true); rule.waitForIdle(); rule.shot("scene-four-dark")
    }

    @Test fun theThreadsOfAFewChatsRunOnToThePencil() {
        look(false)
        meet("Contact"); rule.see("Contact"); rule.waitForIdle(); rule.shot("scene-ends-1")
        rule.see("Bring somebody in")
        meet("Host"); rule.see("Host"); rule.waitForIdle(); rule.shot("scene-ends-2")
        meet("Guest"); rule.see("Guest"); rule.gone("Bring somebody in"); rule.waitForIdle(); rule.shot("scene-ends-3")
        at(Spot.CALLS); rule.waitForIdle()
        at(Spot.CHATS); rule.waitForIdle()
        look(true); rule.waitForIdle(); rule.shot("scene-ends-dark")
        // The decoration takes no touch from what lies below it, and the pencil still opens its sheet.
        rule.tap("New chat"); rule.see("Show my invitation")
        assertTrue(rule.words().contains("New group"))
    }
}
