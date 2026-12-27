package app.relay

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Chat
import app.relay.core.ChatKind
import app.relay.core.Contact
import app.relay.core.Message
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.ui.Spot
import app.relay.ui.Talk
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
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** The assistant's page finds what was said and takes the thing itself out of it, without any language model on the phone. */
@RunWith(RobolectricTestRunner::class)
class AssistantFindsTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() {
        Talk.turns.clear()
        relay = Relay()
        other = rule.work { relay.join("Contact", "contact_one") }
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true, ai = true) }; befriend(app.phone, other) }
        rule.see("Chats")
    }
    @After fun tearDown() { Talk.turns.clear(); other.close(); app.phone.close(); relay.close() }

    private val day = LocalDate.of(2026, 12, 3)
    private var n = 0
    /** Words of a chat, one a minute; what begins with "Me: " is this person's own. */
    private fun chat(id: String, name: String, vararg texts: String, from: LocalDate = day, locked: Boolean = false) = rule.work { e.tx {
        if (contact(id) == null) put(Contact(id, handle = name.lowercase(), name = name))
        if (chats().none { it.id == id }) put(Chat(id, ChatKind.DIRECT, locked = locked))
        val at = from.atTime(LocalTime.of(10, 0)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        texts.forEachIndexed { i, s -> add(Message(guid = "find-${n++}", chat = id, sender = if (s.startsWith("Me: ")) "" else id, mine = s.startsWith("Me: "), at = at + i * 60_000L, body = s.removePrefix("Me: "))) }
    } }
    private fun page() { rule.runOnUiThread { nav.home(); nav.tab = Spot.ASSISTANT }; rule.see("Runs on this phone.") }
    private fun ask(q: String, field: String = "Ask about your chats") { rule.write(field, q); rule.tap("Send"); rule.holds("an answer to \"$q\"") { Talk.turns.lastOrNull()?.let { !it.busy } == true } }
    /** The thing itself stands there alone, not only somewhere in a message. */
    private fun alone(text: String) = rule.holds("\"$text\" stands alone") { rule.onAllNodes(hasText(text)).fetchSemanticsNodes(false).isNotEmpty() }

    @Test fun aBirthdayIsTakenOutOfTheMessage() {
        chat("host", "Host", "Me: Are you coming on Friday?", "Yes. By the way, my birthday is on 14 March 1998", "Me: Noted!")
        chat("guest", "Guest", "My birthday is on 2 May")
        page(); ask("What is Host's birth date?")
        alone("14 March 1998")
        assertFalse("not somebody else's: ${rule.words()}", rule.words().contains("2 May"))
        rule.shot("assistant-finds-birthday")
        // The way to the very message.
        rule.onAllNodes(hasText("By the way", substring = true)).onFirst().performClick()
        rule.see("Are you coming on Friday?"); rule.see("Noted!")
    }

    /** Pointed at one chat, only its last fifty messages were read, and without a model not even those. */
    @Test fun oneChatIsReadFromItsBeginning() {
        chat("host", "Host", "The wifi password is Sunflower22", from = day.minusDays(90))
        chat("host", "Host", *Array(80) { "Good morning number $it" })
        chat("guest", "Guest", "The wifi password is Winter77")
        rule.runOnUiThread { app.graph.assistant.scope.value = "host" to "Host" }
        page(); ask("What was the wifi password?", "Ask about this chat")
        alone("Sunflower22")
        assertFalse("another chat was read: ${rule.words()}", rule.words().contains("Winter77"))
        assertFalse("the page tells of fifty messages: ${rule.words()}", rule.words().contains("last 50"))
        rule.shot("assistant-finds-one-chat")
    }

    @Test fun anAnswerIsTheNextMessage() {
        chat("host", "Host", "Me: When is your birthday?", "14 March", "Me: Thanks")
        page(); ask("When is Host's birthday?")
        alone("14 March")
    }

    @Test fun whatWasSaidAboutAWordIsQuoted() {
        chat("host", "Host", "The plumber comes on Monday morning, the kitchen tap drips", "Me: Thanks")
        page(); ask("What did we discuss about the plumber?")
        rule.holds("the sentence is quoted") { rule.onAllNodes(hasText("“The plumber comes on Monday morning, the kitchen tap drips”")).fetchSemanticsNodes(false).isNotEmpty() }
        rule.shot("assistant-finds-words")
    }

    @Test fun whatIsHiddenStaysHiddenAndWhatIsNotThereIsNotInvented() {
        chat("host", "Host", "My birthday is on 14 March 1998", locked = true)
        chat("guest", "Guest", "Lunch at noon")
        page(); ask("When is Host's birthday?")
        rule.see("I found nothing about this in your chats.")
        assertFalse(rule.words(), rule.words().contains("14 March"))
        ask("What is the wifi password?")
        assertEquals("invented nothing", "I found nothing about this in your chats.", Talk.turns.last().text)
        assertFalse("nobody takes that sentence along: ${rule.words()}", rule.words().split(" | ").any { it == "Copy" || it == "Insert in chat" })
    }

    /** Over the keyboard there is no room for the whole answer. When the keyboard goes, the page lies at its end again, with nothing cut off.
     * As on the phone where it was seen: high enough that the row of languages comes back below the head then and takes room away once more. */
    @Config(qualifiers = "w384dp-h832dp-xxhdpi") @Test fun whenTheKeyboardGoesTheAnswerIsWhole() {
        chat("host", "Host", "By the way, my birthday is on 14 March 1998", "The wifi password is Sunflower22", "The spare key is under the blue pot")
        page(); ask("When is Host's birthday?"); ask("What is the wifi password?")
        rule.keyboard(330); ask("Where is the spare key?"); alone("Under the blue pot")
        rule.keyboard(0)
        rule.holds("the page is at its end") { rule.onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes(false).last().config[SemanticsProperties.VerticalScrollAxisRange].let { it.value() >= it.maxValue() } }
        rule.shot("assistant-finds-keyboard-gone")
        // Whoever scrolls up in the talk stays there, whatever the keyboard does.
        repeat(6) { if (!rule.whole("When is Host's birthday?")) { rule.onAllNodes(hasScrollToIndexAction()).onLast().performTouchInput { swipeDown(startY = top + 5f, endY = bottom - 5f, durationMillis = 800) }; rule.waitForIdle() } }
        assertTrue("scrolled up: ${rule.words()}", rule.whole("When is Host's birthday?"))
        rule.keyboard(300); rule.keyboard(0)
        assertTrue("it jumped away: ${rule.words()}", rule.whole("When is Host's birthday?"))
    }

    /** The thing taken out goes together with its message. */
    @Test fun aDeletedMessageTakesItsAnswerAlong() {
        chat("host", "Host", "The spare key is under the blue pot")
        page(); ask("Where is the spare key?")
        alone("Under the blue pot")
        rule.work { e.chats.delete(listOf(e.dao.message("find-0")!!), everywhere = false) }
        rule.gone("Under the blue pot"); rule.see("Message deleted")
    }

    @Test fun tamilAndTanglish() {
        chat("host", "Host", "என் பிறந்தநாள் மார்ச் 14")
        chat("guest", "Guest", "kalyanam naalaiku kaalaila 7 mani")
        page(); ask("Host பிறந்தநாள் எப்போ?"); alone("மார்ச் 14")
        ask("kalyanam eppo?"); alone("naalaiku kaalaila 7 mani"); rule.see("4 December 2026")
        rule.shot("assistant-finds-tamil")
    }

    private fun looks(name: String, dark: Boolean = false) {
        rule.work { e.save { it.copy(theme = if (dark) Theme.DARK else Theme.LIGHT) } }
        chat("host", "Host", "By the way, my birthday is on 14 March 1998, and the party is at the lake house near the old bridge")
        chat("guest", "Guest", "Host's birthday is 14 March, we need a present")
        page(); ask("When is Host's birthday?"); alone("14 March 1998"); rule.shot("assistant-finds-$name")
        assertEquals("cut off", emptyList<String>(), rule.stumbles()); assertTrue("the answer is whole: ${rule.words()}", rule.onAllNodes(hasText("14 March 1998")).fetchSemanticsNodes(false).any { it.size.height > 0 && it.boundsInRoot.height >= it.size.height - 1 })
        assertTrue("and what was asked over it: ${rule.words()}", rule.whole("When is Host's birthday?"))
    }
    @Test fun looksInTheLight() = looks("light")
    @Test fun looksInTheDark() = looks("dark", dark = true)
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun looksOnASmallPhone() = looks("small")
    @Config(fontScale = 2f) @Test fun looksInLargeText() = looks("large-text")
    @Config(qualifiers = "w900dp-h1200dp-xhdpi") @Test fun looksOnATablet() = looks("tablet")
}
