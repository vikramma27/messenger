package app.relay

import android.graphics.BitmapFactory
import android.provider.Settings.Global
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.ai.Assistant.Task
import app.relay.ai.Brain
import app.relay.ai.Mind
import app.relay.core.Chat
import app.relay.core.ChatKind
import app.relay.core.Contact
import app.relay.core.Hit
import app.relay.core.Message
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.ui.Day
import app.relay.ui.Daylight
import app.relay.ui.Looks
import app.relay.ui.Night
import app.relay.ui.Spot
import app.relay.ui.Talk
import app.relay.ui.Turn
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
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

/** The thread the assistant spins runs from the spindle down beside the answer, is tied to the message it came from, and is cut when somebody stops it. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h892dp-xhdpi")
class NineAssistantTest {
    private companion object { const val ONLY = "Only this chat is read" }
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay
    private lateinit var other: Phone
    private var n = 0

    @Before fun setUp() {
        Talk.turns.clear(); Daylight.held = 10f
        relay = Relay()
        other = rule.work { relay.join("Contact", "contact_one") }
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true, ai = true, theme = Theme.LIGHT) }; befriend(app.phone, other) }
        rule.see("Chats")
        chat("host", "Host", "Me: When are you free?", "By the way, my birthday is on 14 March 1998", "The wifi password is Sunflower22")
        chat("guest_two", "Guest", "The spare key is under the blue pot")
        chat("player_two", "Player", "The boat leaves at six from the old bridge", "The boat is blue")
    }
    @After fun tearDown() { Talk.turns.clear(); Daylight.held = null; other.close(); app.phone.close(); relay.close() }

    private fun chat(id: String, name: String, vararg texts: String) = rule.work { e.tx {
        put(Contact(id, handle = name.lowercase(), name = name)); put(Chat(id, ChatKind.DIRECT))
        val at = LocalDate.of(2026, 12, 3).atTime(LocalTime.of(10, 0)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        texts.forEachIndexed { i, s -> add(Message(guid = "nine-${n++}", chat = id, sender = if (s.startsWith("Me: ")) "" else id, mine = s.startsWith("Me: "), at = at + i * 60_000L, body = s.removePrefix("Me: "))) }
    } }
    private fun look(night: Boolean) { Daylight.held = if (night) 22.5f else 10f; rule.work { e.save { it.copy(theme = if (night) Theme.DARK else Theme.LIGHT) } }; rule.waitForIdle() }
    private fun bothWays(block: (String) -> Unit) { for (night in listOf(false, true)) { look(night); block(if (night) "dark" else "light") } }
    private fun page() { rule.runOnUiThread { nav.home(); nav.tab = Spot.ASSISTANT }; rule.clock(24); rule.see("Runs on this phone") }
    /** The empty field says different words, by the room there is and by the chat that is read. */
    private fun ask(q: String) { rule.onAllNodes(hasSetTextAction()).onLast().performTextReplacement(q); rule.waitForIdle(); rule.tap("Send"); rule.holds("an answer to \"$q\"") { Talk.turns.lastOrNull()?.let { !it.busy } == true } }
    /** A model that is still writing. */
    private fun writes(text: String, chat: String? = null) = Turn(Task.ASK, "Tell me about the boat", "", chat).also { t -> t.text = text; rule.runOnUiThread { t.job = app.graph.scope.launch { try { awaitCancellation() } finally { t.busy = false } }; Talk.turns += t }; rule.waitForIdle() }
    private fun even() = rule.crooked().let { assertEquals("crooked", emptyList<String>(), it) }

    /** The dots of the thread's line, from the top to the bottom of the words [beside]. */
    private fun line(picture: String, beside: String): Set<Int> {
        val b = BitmapFactory.decodeFile("build/shots/$picture.png"); val at = rule.onAllNodes(hasText(beside)).onLast().fetchSemanticsNode().boundsInRoot; val x = (26 * rule.activity.resources.displayMetrics.density).toInt()
        return (at.top.toInt()..at.bottom.toInt()).map { b.getPixel(x, it) }.toSet()
    }

    @Test fun anEmptyPage() { page(); bothWays { t -> rule.shot("nine-assistant-empty-$t"); even() } }

    @Test fun anAnswerHangsOnTheThreadOfItsChat() {
        page(); ask("Where is the spare key?"); rule.see("Under the blue pot"); ask("When is Host's birthday?")
        bothWays { t ->
            rule.shot("nine-assistant-found-$t"); even()
            val dyes = (if (t == "dark") Night else Day).dyes
            assertTrue("$t: the dye of the chat it came from", dyes[Looks.natural("host")].solid.toArgb() in line("nine-assistant-found-$t", "14 March 1998"))
            assertFalse("$t: and not of another", dyes[Looks.natural("guest_two")].solid.toArgb() in line("nine-assistant-found-$t", "14 March 1998"))
        }
        assertTrue("whole: ${rule.words()}", rule.whole("When is Host's birthday?") && rule.whole("14 March 1998"))
        rule.tap("By the way"); rule.see("When are you free?") // the way to the message is as short as before
    }

    @Test fun severalChatsAreSeveralThreads() {
        fun hit(guid: String, name: String) = rule.work { Hit(e.dao.messageFlow(guid).first()!!.message, name, name) }
        page(); val found = listOf(hit("nine-3", "Guest"), hit("nine-5", "Player"))
        rule.runOnUiThread { Talk.turns += Turn(Task.ASK, "What is blue?", "What is blue?", null).apply { text = "The boat, and the pot over the spare key."; this.found = found; busy = false } }
        rule.see("The boat is blue"); rule.see("The spare key is")
        bothWays { t ->
            rule.shot("nine-assistant-several-$t"); even(); val dyes = (if (t == "dark") Night else Day).dyes; val on = line("nine-assistant-several-$t", "The boat, and the pot over the spare key.")
            for (id in listOf("guest_two", "player_two")) assertTrue("$t: the dye of $id", dyes[Looks.natural(id)].solid.toArgb() in on)
        }
    }

    /** A sentence out of one chat that lies beside others from it: the thread is that chat's. */
    @Test fun oneOfTwoMessagesHoldsTheAnswer() { page(); ask("What did we discuss about the boat?"); rule.see("The boat is blue"); bothWays { t -> rule.shot("nine-assistant-one-$t"); even() } }

    @Test fun nothingHoldsWhatWasNotFound() { page(); ask("What is the name of the dentist?"); rule.see("I found nothing about this"); bothWays { t -> rule.shot("nine-assistant-nothing-$t") } }

    @Test fun whoStopsItCutsTheThread() {
        fun key(name: String) = rule.onAllNodes(hasContentDescription(name)).onLast().fetchSemanticsNode().boundsInRoot
        page(); val send = key("Send")
        writes("The boat leaves at six from the old bridge. It is blue, and there are places for"); assertEquals("what stops it stands where the key to send was, as large", send, key("Stop"))
        bothWays { t -> rule.shot("nine-assistant-writes-$t") }
        rule.tap("Stop"); rule.see("Stopped"); rule.see("there are places for")
        bothWays { t -> rule.shot("nine-assistant-stopped-$t"); even() }
        ask("Where is the spare key?"); rule.see("The spare key is"); bothWays { t -> rule.shot("nine-assistant-after-stopped-$t") }
    }

    /** What the assistant can do in the app says what will happen, before it happens. */
    @Test fun aProposalSaysWhatWillHappen() {
        val id = other.id; val before = rule.work { e.chats.change(id) { it.copy(draft = "Dear Contact,") }; e.dao.newestId(id) }
        page(); rule.runOnUiThread { Talk.turns += Turn(Task.REPLY, "Draft a reply to Contact", "", id).apply { text = "Happy birthday! See you on Saturday."; busy = false } }
        rule.see("Nothing is sent."); bothWays { t ->
            rule.shot("nine-assistant-proposal-$t"); even()
            assertTrue("$t: it hangs on the thread of that chat", (if (t == "dark") Night else Day).dyes[Looks.natural(id)].solid.toArgb() in line("nine-assistant-proposal-$t", "Insert in chat"))
        }
        rule.tap("Insert in chat"); rule.holds("it stands in the field of that chat, behind what was begun") { "[Dear Contact,\nHappy birthday! See you on Saturday.]" in rule.words() }
        assertEquals("and nothing was sent", before, rule.work { e.dao.newestId(id) })
    }

    /** Scrolls up as a finger does, until the choice between all chats and one stands whole. */
    private fun up(what: String = "Only one chat") {
        for (i in 0 until 12) if (!rule.whole(what)) { rule.onAllNodes(hasScrollToNodeAction()).onLast().performTouchInput { swipeDown() }; rule.waitForIdle() }
        assertTrue("it is reached: ${rule.words()}", rule.whole(what))
    }
    /** The choice between all chats and one made way and is still there: up in the list a chat is chosen, and then all of them again. */
    private fun choice(name: String, keys: Int) {
        assertFalse("it made way: ${rule.words()}", rule.whole("Only one chat"))
        up()
        bothWays { t -> rule.shot("nine-assistant-$name-top-$t"); even() }
        rule.tap("Only one chat"); rule.see("Ask about which chat?"); rule.tap("Contact"); rule.see("Reading: Contact"); rule.keyboard(keys)
        assertTrue("what is chosen is in sight: ${rule.words()}", rule.whole("Reading: Contact")); rule.see("$ONLY: Contact"); rule.shot("nine-assistant-$name-chosen")
        rule.tap("Reading: Contact"); rule.gone("Reading: Contact  ✕"); rule.gone("$ONLY: Contact")
    }
    /** One chat was chosen before the question: the answer is whole all the same, the field says which chat is read, and the choice is up in the list. */
    private fun chosen(name: String, keys: Int, beside: Boolean = true) {
        page(); rule.runOnUiThread { app.graph.assistant.scope.value = "host" to "Host" }; rule.see("Reading: Host"); rule.keyboard(keys)
        if (beside) assertTrue("before the talk it stands beside the field: ${rule.words()}", rule.whole("Reading: Host"))
        ask("When is Host's birthday?"); assertFalse("it made way: ${rule.words()}", rule.whole("Reading: Host"))
        bothWays { t -> rule.shot("nine-assistant-$name-one-$t"); even(); if (beside) clear(t); assertTrue("$t: whose chat is read: ${rule.words()}", ONLY in rule.words()) }
        listOf("Ask about Host", "About Host").firstOrNull { rule.onAllNodes(hasText(it), useUnmergedTree = true).fetchSemanticsNodes(false).isNotEmpty() }?.let { assertTrue("\"$it\" is read to its end", rule.uncut(it)) }
        up("Reading: Host"); bothWays { t -> rule.shot("nine-assistant-$name-one-top-$t"); even() }
        rule.tap("Reading: Host"); rule.gone("$ONLY: Host"); rule.gone("Reading: Host  ✕")
    }
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun theAnswerOfAChosenChatIsWholeInLargeLetters() = chosen("large", 0)
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theAnswerOfAChosenChatIsWholeOverTheKeyboard() = chosen("keys", 260)
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theFieldAloneSaysWhichChatIsRead() = chosen("field", 390, beside = false)
    /** The answer lies whole between the head and the field, clear of the edge that fades. */
    private fun clear(t: String) {
        val list = rule.onAllNodes(hasScrollToNodeAction()).onLast().fetchSemanticsNode().boundsInRoot; val n = rule.onAllNodes(hasText("14 March 1998")).onFirst().fetchSemanticsNode()
        assertTrue("$t: ${n.boundsInRoot} of ${n.size} in $list", n.boundsInRoot.height >= n.size.height - 1 && n.boundsInRoot.top >= list.top + 20 && n.boundsInRoot.bottom <= list.bottom - 20)
    }
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun aLargeAnswerIsWholeOnASmallPhone() {
        page(); assertTrue("before the talk it stands beside the field", rule.whole("Only one chat"))
        ask("When is Host's birthday?"); bothWays { t -> rule.shot("nine-assistant-large-$t"); even(); clear(t) }
        choice("large", 0)
    }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun overTheKeyboardTheChoiceIsStillReached() {
        page(); ask("When is Host's birthday?"); rule.keyboard(260); bothWays { t -> rule.shot("nine-assistant-keys-$t"); even(); clear(t) }
        choice("keys", 260)
    }
    /** So little room that only the field stands over the keyboard. */
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun withOnlyTheFieldTheChoiceIsStillReached() {
        page(); ask("When is Host's birthday?"); rule.keyboard(390); rule.shot("nine-assistant-field-light"); up(); bothWays { t -> rule.shot("nine-assistant-field-top-$t") }
    }

    /** The small page over a chat: help with one message. [text]: what the model writes; null when there is none. */
    private fun sheet(name: String, text: String?) {
        text?.let { says -> val a = app.graph.assistant
            val b = object : Brain { override val name = "Model"; override val reach = 5_000; override fun ask(rules: String, text: String) = flowOf(says); override fun close() = Unit }
            a.javaClass.getDeclaredField("brain").apply { isAccessible = true }.set(a, b); a.mind.value = Mind.Ready(b.name)
        }
        rule.runOnUiThread { nav.talk("host") }; rule.see("By the way").performTouchInput { longClick() }
        rule.tap("Translate, explain or summarise"); rule.see("Help with this message"); rule.tap("Draft a reply"); rule.see(if (text != null) "Nothing is sent." else "This needs a language model")
        bothWays { t -> rule.shot("nine-assistant-$name-$t"); even() }
    }
    @Test fun helpWithOneMessage() = sheet("sheet", "Happy birthday in advance! I will bring the cake.")
    @Test fun helpWithOneMessageWithoutAModel() = sheet("sheet-none", null)
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun helpWithOneMessageOnASmallPhone() = sheet("sheet-small", "Happy birthday in advance! I will bring the cake.")

    /** Once the offer to lock the assistant has been answered; until then it stands above the four tasks (AssistantLockTest). */
    private fun narrow(name: String) {
        rule.work { e.save { it.copy(aiLockAsked = true) } }; page(); bothWays { t -> rule.shot("nine-assistant-$name-empty-$t"); even() }
        val list = rule.onAllNodes(hasScrollToNodeAction()).onLast().fetchSemanticsNode().boundsInRoot
        for (x in listOf("Sum up a chat", "Translate a text", "Rewrite my text", "Draft a reply")) {
            val n = rule.onAllNodes(hasText(x)).onLast().fetchSemanticsNode(); assertTrue("$x is in sight: ${n.boundsInRoot} of ${n.size} in $list", rule.whole(x) && rule.uncut(x) && n.boundsInRoot.bottom <= list.bottom - 20)
        }
        assertTrue("the words in the field are read to their end: ${rule.words()}", rule.uncut("Ask your chats"))
        ask("When is Host's birthday?"); bothWays { t -> rule.shot("nine-assistant-$name-found-$t"); even() }
        assertTrue("whole: ${rule.words()}", rule.whole("14 March 1998"))
        rule.keyboard(260); bothWays { t -> rule.shot("nine-assistant-$name-keyboard-$t") }; rule.keyboard(0)
    }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onASmallPhone() = narrow("small")
    @Config(qualifiers = "w900dp-h1200dp-xhdpi") @Test fun onATablet() { page(); ask("When is Host's birthday?"); rule.see("By the way"); rule.shot("nine-assistant-tablet") }

    /** The thread grows with the words, is tied when they are complete, and rests. */
    @Test fun itGrowsWithTheWordsAndRests() {
        page(); Global.putFloat(app.contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED); rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED); rule.waitForIdle(); rule.clock(24); rule.mainClock.autoAdvance = false
        fun pass(ms: Long) { rule.waitForIdle(); rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }
        fun shot(name: String) = "build/shots/nine-assistant-grows-$name.png".let { captureScreenRoboImage(it); BitmapFactory.decodeFile(it) }
        pass(2_000); val t = writes(""); pass(100); shot("1"); pass(300); shot("2")
        rule.runOnUiThread { t.text = "The boat leaves at six from the old bridge.\nIt is blue.\nThere are places for four people, and one of them is yours." }; pass(100); shot("3"); pass(400); shot("4")
        rule.runOnUiThread { t.busy = false }; pass(80); shot("5"); pass(200); shot("6"); pass(3_700); val end = shot("7"); pass(2_000); assertTrue("it rests after four seconds", end.sameAs(shot("7")))
    }
}
