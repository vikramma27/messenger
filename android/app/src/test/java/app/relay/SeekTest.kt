package app.relay

import android.graphics.BitmapFactory
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Message
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.SendState
import app.relay.core.befriend
import app.relay.core.join
import app.relay.ui.Page
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/** Finding a word in a chat, and going to a day, a month or a year of it. */
@RunWith(RobolectricTestRunner::class)
class SeekTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private val me get() = e.me.value!!.id
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() {
        relay = Relay()
        other = rule.work { relay.join("Contact", "contact_one") }
        rule.work { e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(bench.phone, other) }
        rule.see("Chats")
    }
    @After fun tearDown() { other.close(); bench.phone.close(); relay.close() }

    private fun talk() { rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("Message") }
    private fun at(day: String, hour: Int = 12) = LocalDate.parse(day).atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** One message for each day given here, with this text. */
    private fun wrote(vararg list: Pair<String, String>) = rule.work { e.tx { list.forEachIndexed { i, (day, text) -> add(Message(guid = "old-$day-$i", chat = other.id, sender = if (i % 2 == 0) me else other.id, mine = i % 2 == 0, at = at(day) + i * 60_000L, body = text, state = SendState.SENT)) } } }

    /** Weeks of talk around the messages that matter, so that nothing is on the screen by chance. */
    private fun much(from: String, days: Int) = LocalDate.parse(from).let { d -> wrote(*Array(days) { i -> d.plusDays(i.toLong()).toString() to "On day $i we said this and that." }) }

    private fun menu(text: String) { rule.tap("More"); rule.tap(text) }
    private fun seek(words: String) { menu("Search in this chat"); rule.write("Search in this chat", words) }

    /** How many points of the last picture have this colour. */
    private fun dots(shot: String, colour: Long): Int {
        val b = BitmapFactory.decodeFile(File("build/shots/$shot.png").path); val all = IntArray(b.width * b.height)
        b.getPixels(all, 0, b.width, 0, 0, b.width, b.height)
        return all.count { it == colour.toInt() }
    }
    /** The place is counted first, then the page goes there, and a long message unfolds: a picture until the mark is in it, for five seconds. */
    private fun marked(shot: String, what: String, least: Int = 200) {
        val end = System.nanoTime() + 5_000_000_000
        while (true) {
            rule.waitForIdle(); rule.mainClock.advanceTimeBy(500); rule.shot(shot)
            if (dots(shot, here) > least) return
            assertTrue(what, System.nanoTime() < end)
        }
    }
    private val here = 0xFFFFB02E; private val there = 0xFFFFE394

    @Test fun theMatchIsShownAndMarked() {
        much("2026-01-01", 40)
        wrote("2025-03-02" to "The harbour is quiet today", "2025-06-09" to "Meet me at the Harbour, by the harbour lights", "2025-11-20" to "No boats in the harbour")
        talk(); rule.gone("No boats in the harbour")
        seek("harb")
        rule.see("1 of 3"); rule.see("No boats in the harbour"); marked("seek-first", "the word is marked")
        rule.onNode(hasSetTextAction() and hasContentDescription("Search in this chat")).performImeAction()
        rule.waitForIdle(); rule.see("1 of 3"); rule.see("No boats in the harbour")
        rule.mainClock.advanceTimeBy(5_000); rule.waitForIdle(); rule.shot("seek-first-later")
        assertTrue("it stays marked", dots("seek-first-later", here) > 200)
        rule.tap("Older"); rule.see("2 of 3"); rule.see("by the harbour lights"); marked("seek-second", "both places in it", 400)
        rule.tap("Older"); rule.see("3 of 3"); rule.see("The harbour is quiet today")
        rule.tap("Older"); rule.see("1 of 3"); rule.see("No boats in the harbour")
        rule.tap("Newer"); rule.see("3 of 3")
        rule.tap("Back"); rule.gone("Older"); rule.waitForIdle(); rule.shot("seek-over")
        assertEquals("the search is over, no mark stays", 0, dots("seek-over", here) + dots("seek-over", there))
        assertTrue("still in the chat", rule.activity.nav!!.stack.last() is Page.Talk)
    }

    @Test fun aWordAtTheEndOfALongMessageIsBroughtIntoView() {
        wrote("2025-03-02" to List(120) { "This is line $it of a long story." }.joinToString("\n") + "\nand here stands the lantern")
        much("2025-04-01", 30)
        talk(); seek("lantern"); rule.see("1 of 1"); marked("seek-long", "the word itself is on the screen")
        rule.gone("Read more")
    }

    @Test fun fromTheCommonSearchAndBack() {
        much("2026-01-01", 30)
        wrote("2025-03-02" to "The harbour is quiet today", "2025-06-09" to "Boats in the harbour")
        rule.runOnUiThread { rule.activity.nav!!.home() }; rule.see("Chats")
        rule.tap("Search"); rule.write("Search chats and messages", "harbour"); rule.see("Boats in the harbour"); rule.shot("seek-common")
        assertTrue("marked in the list", dots("seek-common", there) > 200)
        rule.tap("The harbour is quiet today")
        rule.see("2 of 2"); rule.see("The harbour is quiet today"); rule.shot("seek-from-common")
        assertTrue("and in the chat", dots("seek-from-common", here) > 200)
        rule.tap("Newer"); rule.see("1 of 2"); rule.see("Boats in the harbour")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
        rule.see("Boats in the harbour"); rule.see("The harbour is quiet today")
        assertTrue("back at what was found", rule.activity.nav!!.stack.none { it is Page.Talk })
    }

    @Test fun nothingFoundLeavesNoMark() {
        wrote("2025-03-02" to "The harbour is quiet today")
        much("2025-04-01", 5)
        talk(); seek("harbour"); rule.see("1 of 1")
        rule.write("Search in this chat", "harbourmaster"); rule.see("Nothing found"); rule.shot("seek-none")
        assertEquals(0, dots("seek-none", here))
        rule.write("Search in this chat", "harbour"); rule.see("1 of 1")
        rule.tap("Clear"); rule.see("Marks every place"); rule.waitForIdle(); rule.shot("seek-cleared")
        assertEquals(0, dots("seek-cleared", here) + dots("seek-cleared", there))
    }

    @Test fun quickStepsEndAtTheLastOne() {
        val from = LocalDate.parse("2024-01-01")
        wrote(*Array(60) { i -> from.plusDays(i * 7L).toString() to "Harbour visit number $i." })
        talk(); seek("harbour"); rule.see("1 of 60")
        repeat(25) { rule.onAllNodes(hasContentDescription("Older"))[0].let { n -> rule.runOnUiThread { n.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!() } } }
        rule.see("26 of 60"); rule.see("Harbour visit number 34."); rule.waitForIdle(); rule.mainClock.advanceTimeBy(1_000); rule.waitForIdle(); rule.see("Harbour visit number 34.")
        marked("seek-quick", "the last one is marked")
    }

    /** The heading of a day stands high on the page, and the first message of what was chosen below it. */
    private fun arrivedAt(text: String) {
        rule.see(text)
        fun box() = rule.see(text).fetchSemanticsNode().boundsInRoot
        fun page() = rule.onAllNodes(hasContentDescription("Messages"))[0].fetchSemanticsNode().boundsInRoot
        fun high() = box().let { b -> val p = page(); b.top >= p.top - 1 && b.top < p.top + p.height * 0.45f }
        try { rule.waitUntil(5_000) { high() } } catch (_: androidx.compose.ui.test.ComposeTimeoutException) { } // it is shown first, and moved to the top with the next look
        rule.waitForIdle(); assertTrue("$text at ${box()} of ${page()}", high())
    }

    @Test fun toADayAMonthAndAYear() {
        wrote("2023-05-04" to "The very first words", "2024-02-10" to "Snow in February", "2024-02-28" to "Still cold", "2024-08-01" to "Summer at last", "2025-01-01" to "Happy new year")
        much("2026-01-01", 45)
        talk()
        menu("Go to a date"); rule.see("Earlier month"); rule.shot("date-day")
        rule.tap("Month"); rule.tap("Earlier year"); rule.tap("Earlier year"); rule.see("2024"); rule.shot("date-month")
        assertEquals("only months with messages can be touched", setOf("February 2024", "August 2024"), months())
        rule.tap("August 2024"); arrivedAt("Summer at last"); rule.shot("date-arrived")
        menu("Go to a date"); rule.tap("Year"); rule.shot("date-year"); rule.tap("2024"); arrivedAt("Snow in February")
        menu("Go to a date"); rule.tap("Month"); rule.tap("Earlier year"); rule.tap("Earlier year"); rule.tap("Day")
        rule.see("February 2024"); rule.tap("Wednesday, February 28, 2024"); arrivedAt("Still cold")
        menu("Go to a date"); rule.tap("The very first message"); arrivedAt("The very first words")
        // the same sheet from the search
        menu("Search in this chat"); rule.tap("Go to a date"); rule.tap("Year"); rule.tap("2025"); arrivedAt("Happy new year")
    }
    private fun months() = rule.onAllNodes(SemanticsMatcher("a month") { n -> n.config.getOrNull(SemanticsProperties.Role) != null && n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.endsWith(" 2024") } }).fetchSemanticsNodes().flatMap { it.config[SemanticsProperties.ContentDescription] }.toSet()

    @Test fun aChatWithNothingInItHasNoDates() {
        rule.work { e.chats.clear(other.id, false) }
        talk(); menu("Go to a date"); rule.see("Nothing was written here yet."); rule.gone("Earlier month")
    }

    /** How the texts were set that [which] picks. */
    private fun laid(which: (String) -> Boolean): List<TextLayoutResult> =
        rule.onAllNodes(SemanticsMatcher("a text") { SemanticsActions.GetTextLayoutResult in it.config }, useUnmergedTree = true).fetchSemanticsNodes(false).flatMap { n ->
            ArrayList<TextLayoutResult>().also { n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(it) }
        }.filter { which(it.layoutInput.text.text) }

    private fun looks(name: String) {
        much("2026-01-01", 40)
        wrote("2025-06-09" to "Meet me at the harbour, by the harbour lights")
        talk(); seek("harbour"); rule.see("1 of 1"); rule.see("by the harbour lights"); marked("seek-$name", "the word is marked", 100)
        val hint = laid { it == "Message" }; assertTrue("the word in the field is whole", hint.isNotEmpty() && hint.none { it.isLineEllipsized(0) })
        assertEquals(emptyList<String>(), rule.crooked())
        rule.tap("Go to a date"); rule.see("Earlier month"); rule.shot("date-$name-day"); assertEquals(emptyList<String>(), rule.crooked())
        val days = laid { it in setOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat") }
        assertEquals("seven names", 7, days.size); assertEquals("in one size", 1, days.map { it.layoutInput.style.fontSize }.distinct().size); assertTrue("read to their end", days.none { it.isLineEllipsized(0) || it.lineCount > 1 })
        rule.tap("Month"); rule.shot("date-$name-month"); assertEquals(emptyList<String>(), rule.crooked())
        rule.tap("Year"); rule.shot("date-$name-year"); assertEquals(emptyList<String>(), rule.crooked())
    }
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun withTheLargestLettersOnASmallPhone() = looks("large")
    @Config(qualifiers = "w780dp-h360dp-land-xhdpi") @Test fun lyingDown() = looks("land")
    @Config(qualifiers = "w800dp-h1280dp-xhdpi") @Test fun onATablet() = looks("tablet")
    @Config(qualifiers = "w412dp-h892dp-night-xhdpi") @Test fun atNight() = looks("night")
}
