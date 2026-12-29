package app.relay

import android.content.ClipboardManager
import android.media.AudioManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Engine
import app.relay.core.LinkCard
import app.relay.core.Meet
import app.relay.core.Message
import app.relay.core.MessageKind
import app.relay.core.Phone
import app.relay.core.Place
import app.relay.core.Poll
import app.relay.core.Relay
import app.relay.core.Reminder
import app.relay.core.Quote
import app.relay.core.SendState
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.json
import app.relay.core.until
import app.relay.ui.OnTheWay
import app.relay.ui.Page
import app.relay.ui.WebCard
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The chats at their edges, one test for each row of docs/audits/EDGES-CHAT.md that had none: each does what the person does. */
@RunWith(RobolectricTestRunner::class)
class ChatRowsEdgesTest {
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
    @After fun tearDown() { WebCard.stand = null; WebCard.pictures = null; WebCard.patience = 4_000; rule.runOnUiThread { bench.graph.voice.stop() }; other.close(); bench.phone.close(); relay.close() }

    private fun go(p: Page) { rule.runOnUiThread { rule.activity.nav!!.go(p) }; rule.waitForIdle() }
    private fun talk(chat: String = other.id) { rule.runOnUiThread { rule.activity.nav!!.talk(chat) }; rule.see("Message") }
    private fun hears(text: String) = rule.work { other.e.chats.send(me, text).also { g -> until("it arrives") { e.dao.message(g) != null } } }
    private fun says(text: String) = rule.work { e.chats.send(other.id, text).also { g -> until("it goes") { other.e.dao.message(g) != null } } }
    private fun press(text: String) = rule.see(text).performTouchInput { longClick() }
    private fun clip() = rule.activity.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString().orEmpty()

    /** The finger goes this many dp to the side over the message, and lets go. */
    private fun pull(text: String, dp: Int) { rule.see(text).performTouchInput { val by = dp * density; swipe(center.copy(x = center.x - by / 2), center.copy(x = center.x + by / 2), 250) }; rule.waitForIdle() }
    private fun side(text: String) = rule.see(text).fetchSemanticsNode().positionInRoot.x
    private val top get() = rule.activity.nav!!.stack.lastOrNull()
    private fun answering(text: String) = rule.see("Replying to").let { rule.words().split(text).size > 2 } // in the chat, and over the field

    /** The same for every message, whoever wrote it: to the right it is answered, to the left it is sent on. */
    @Test fun aSwipeToTheRightAnswersAndToTheLeftSendsOn() {
        val theirs = hears("Shall we meet at six"); val mine = says("Six is fine for me")
        talk()
        for ((text, guid) in listOf("Shall we meet at six" to theirs, "Six is fine for me" to mine)) {
            val at = side(text)
            fun back() = assertEquals("$text slides back to its place", at, side(text), 1f) // once it stayed pushed aside, and the next pull did nothing
            pull(text, 40); rule.gone("Replying to"); back() // half the way is nothing
            pull(text, -40); assertTrue("still in the chat", top !is Page.Forward); back()
            pull(text, 130); assertTrue("$text stands over the field", answering(text)); rule.shot("swipe-right"); rule.tap("Cancel"); rule.gone("Replying to"); back()
            pull(text, -130); assertEquals(Page.Forward(listOf(guid)), top); rule.shot("swipe-left")
            rule.runOnUiThread { rule.activity.nav!!.back() }; rule.see(text); rule.waitForIdle(); back()
        }
        // the answer really carries the message
        pull("Shall we meet at six", 130); rule.write("Message", "Yes, at six"); rule.tap("Send")
        rule.work { until("it is an answer") { other.text(me).any { it.body == "Yes, at six" && json.decodeFromString(Quote.serializer(), it.reply).id == theirs } } }
    }

    /** From the search to an old message, straight after something was sent: the page stays there, and goes down only for something new. */
    @Test fun aJumpRightAfterAnOwnMessageStaysWhereItLeads() {
        val old = rule.work { e.now() } - 200 * 60_000L
        rule.work { e.tx { repeat(60) { i -> add(Message(guid = "old-message-$i", chat = other.id, sender = me, mine = true, at = old + i * 60_000L, body = "Line number $i.", state = SendState.SENT)) } } }
        repeat(3) { n ->
            says("Just sent $n")
            rule.runOnUiThread { rule.activity.nav!!.talk(other.id, "old-message-${5 + n}") }
            rule.see("Line number ${5 + n}."); rule.waitForIdle(); rule.mainClock.advanceTimeBy(2_000); rule.waitForIdle()
            rule.see("Line number ${5 + n}."); rule.gone("Just sent $n")
        }
        rule.shot("jump-stays")
        rule.write("Message", "And this is new"); rule.tap("Send"); rule.see("And this is new") // own words are always seen
        rule.gone("Line number 7.")
    }

    @Test fun whatCannotBeAnsweredOrSentOnDoesNotMove() {
        val g = hears("Take this back please"); hears("Read this one"); hears("Still here")
        talk()
        rule.work { other.e.chats.delete(listOf(other.e.dao.message(g)!!), everywhere = true) }
        rule.see("Message deleted"); pull("Message deleted", 130); rule.gone("Replying to")
        pull("Message deleted", -130); assertTrue("nothing left to send on", top !is Page.Forward)
        rule.work { e.save { it.copy(swipeReply = false) } }
        pull("Still here", 130); rule.gone("Replying to"); pull("Still here", -130); assertTrue("switched off", top !is Page.Forward)
        rule.work { e.save { it.copy(swipeReply = true) } }
        // while messages are being picked a finger picks
        press("Still here"); rule.tap("Select"); pull("Read this one", 130); rule.gone("Replying to")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
        // blocked: nothing can be written, but what is there can be sent on
        rule.work { e.chats.block(other.id, true) }; rule.see("You blocked Contact.")
        pull("Still here", 130); rule.gone("Replying to")
        pull("Still here", -130); assertTrue("it can still be sent on", top is Page.Forward)
    }

    /** Everything the long press offers, on an own text and on somebody else's. */
    @Test fun theLongPressOffersEverythingThatFits() {
        hears("Bring the lamp"); says("I bring the lamp")
        talk()
        press("I bring the lamp"); rule.see("Delete")
        for (w in listOf("👍", "🙏", "More reactions", "Reply", "Copy", "Forward", "Pin for everybody", "Edit", "Star", "Remind me", "Details", "Select")) rule.see(w)
        rule.shot("press-mine"); rule.tap("Copy"); rule.gone("More reactions"); assertEquals("I bring the lamp", clip())
        press("Bring the lamp"); rule.see("Delete")
        for (w in listOf("Reply", "Copy", "Forward", "Star", "Remind me", "Select")) rule.see(w)
        rule.gone("Edit"); rule.gone("Details"); rule.shot("press-theirs")
        rule.tap("Reply"); assertTrue("it is answered", answering("Bring the lamp"))
    }

    @Test fun everyWordErasedFromAMessageOffersToDeleteIt() {
        val g = says("Never mind")
        talk()
        press("Never mind")
        rule.tap("Edit")
        rule.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("")
        rule.tap("Save")
        rule.see("Delete this message?")
        rule.shot("chat-edge-erased")
        rule.tap("Delete")
        rule.work { until("gone for both") { other.e.dao.message(g)?.deleted == true && e.dao.message(g)?.deleted == true } }
    }

    @Test fun severalMessagesAreCopiedWithWhoAndWhenOneOnlyWithItsWords() {
        hears("Bring the lamp"); says("And the rope")
        talk()
        press("Bring the lamp"); rule.tap("Select")
        rule.see("And the rope").performTouchInput { down(center); up() }
        rule.see("2")
        rule.tap("Copy")
        rule.waitUntil(10_000) { rule.waitForIdle(); "rope" in clip() }
        val lines = clip().lines()
        assertEquals(clip(), 2, lines.size)
        assertTrue(clip(), lines[0].startsWith("Contact, ") && lines[0].endsWith(": Bring the lamp") && lines[1].startsWith("You, ") && lines[1].endsWith(": And the rope"))
        press("Bring the lamp"); rule.tap("Select")
        rule.tap("Copy")
        rule.waitUntil(10_000) { rule.waitForIdle(); clip() == "Bring the lamp" }
    }

    @Test fun anArchivedChatTakenBackIsPinnedAsBefore() {
        val at = e.now()
        rule.work { e.chats.change(other.id) { it.copy(pinned = at) } }
        press("Contact")
        rule.tap("Archive")
        rule.work { until("archived") { e.dao.chat(other.id)!!.archived } }
        rule.tap("Undo")
        rule.work { until("back, and pinned") { e.dao.chat(other.id)!!.let { !it.archived && it.pinned == at } } }
        // With a finger that pushes the row away.
        rule.see("Contact").performTouchInput { swipe(Offset(right * 0.9f, centerY), Offset(-right * 1.5f, centerY), 200) }
        rule.work { until("archived by the swipe") { e.dao.chat(other.id)!!.archived } }
        rule.tap("Undo")
        rule.work { until("back, and pinned again") { e.dao.chat(other.id)!!.let { !it.archived && it.pinned == at } } }
    }

    @Test fun moreThanTwoHundredHitsAreSaidAndShown() {
        rule.work { e.tx { repeat(230) { n -> add(Message(guid = "many-$n", chat = other.id, sender = other.id, mine = false, at = e.now() - 1_000L * n, body = "lantern number $n", state = SendState.DELIVERED)) } } }
        rule.tap("Search")
        rule.see("The service cannot search them")
        rule.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("lantern")
        rule.see("MESSAGES, THE NEWEST 200")
        rule.shot("chat-edge-many-hits")
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Show more"))
        rule.tap("Show more")
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("lantern number 229", substring = true))
        assertFalse("nothing is held back any more", "Show more" in rule.words())
    }

    @Test fun theCardOfALinkClosedJustBeforeSendingStaysAway() {
        WebCard.stand = { url -> LinkCard(url, "A quiet page") }
        rule.work { e.save { it.copy(linkPreviews = true) } }
        talk()
        rule.write("Message", "Look: https://example.org/one")
        rule.see("A quiet page", 30)
        rule.tap("Send without the preview")
        rule.tap("Send")
        rule.work { until("it arrives without the card") { other.text(me).any { it.body.startsWith("Look:") && "A quiet page" !in it.extra } } }
        rule.write("Message", "And: https://example.org/two")
        rule.see("A quiet page", 30)
        rule.tap("Send")
        rule.work { until("the next one has its card") { other.text(me).any { it.body.startsWith("And:") && "A quiet page" in it.extra } } }
    }

    /** The page of a link never gives its picture: the words go without it after a few seconds, and what was written next does not overtake them. */
    @Test fun aSlowPageNeitherKeepsWordsBackNorMixesThemUp() {
        WebCard.stand = { url -> LinkCard(url, "A quiet page") }
        WebCard.pictures = { kotlinx.coroutines.awaitCancellation() }
        rule.work { e.save { it.copy(linkPreviews = true) } }
        talk()
        rule.write("Message", "First: https://example.org/slow")
        rule.see("A quiet page", 30)
        rule.tap("Send")
        rule.write("Message", "Then this")
        rule.tap("Send")
        rule.work { until("both arrive") { other.text(me).map { it.body }.let { all -> all.any { it.startsWith("First:") } && "Then this" in all } } }
        val both = rule.work { other.text(me) }.filter { it.body.startsWith("First:") || it.body == "Then this" }.sortedBy { it.at }
        assertEquals(listOf("First: https://example.org/slow", "Then this"), both.map { it.body })
        assertTrue("the card is there, without a picture", "A quiet page" in both[0].extra)
    }

    /** The app may be ended by force while the picture of a link is awaited: until the words are a message, they are kept as the draft. */
    @Test fun wordsOnTheirWayAreKeptUntilTheyAreAMessage() {
        val picture = kotlinx.coroutines.CompletableDeferred<Unit>()
        WebCard.stand = { url -> LinkCard(url, "A quiet page") }
        WebCard.pictures = { picture.await(); null }
        WebCard.patience = 120_000
        rule.work { e.save { it.copy(linkPreviews = true) } }
        talk()
        rule.write("Message", "First: https://example.org/slow")
        rule.see("A quiet page", 30)
        rule.tap("Send")
        fun kept(words: String) = rule.work { until("kept: $words", why = { "; there is: " + e.dao.chat(other.id)!!.draft }) { e.dao.chat(other.id)!!.draft == words } }
        kept("First: https://example.org/slow")
        rule.write("Message", "and then"); rule.mainClock.advanceTimeBy(1_600) // kept a second and a half after the last letter
        kept("First: https://example.org/slow\nand then")
        // The list and the page know what is on its way: neither shows it as something still to be sent.
        rule.runOnUiThread { rule.activity.nav!!.home() }
        rule.see("Draft:"); rule.see("and then"); assertFalse("First:" in rule.words())
        talk()
        rule.onNode(hasSetTextAction() and hasText("and then")).assertExists()
        picture.complete(Unit)
        rule.work { until("it arrives") { other.text(me).any { it.body.startsWith("First:") } } }
        kept("and then")
        assertEquals("once", 1, rule.work { other.text(me) }.count { it.body.startsWith("First:") })
        rule.tap("Send"); kept("")
        rule.work { until("the second too") { other.text(me).any { it.body == "and then" } } }
    }

    @Test fun whatIsOnItsWayStandsBeforeTheDraft() {
        val g = OnTheWay()
        assertEquals("typed", g.with("a", "typed"))
        g.put("a", "one"); g.put("a", "two"); g.put("b", "other")
        assertEquals("one\ntwo\ntyped", g.with("a", "typed")); assertEquals("one\ntwo", g.with("a", ""))
        assertEquals("typed", g.without("a", g.with("a", "typed"))); assertEquals("", g.without("a", "one\ntwo"))
        assertEquals("something else", g.without("a", "something else"))
        g.drop("a", "one"); assertEquals("two\ntyped", g.with("a", "typed"))
        g.drop("a", "two"); g.drop("a", "two"); assertEquals("typed", g.with("a", "typed")); assertEquals("other", g.with("b", ""))
    }

    @Test fun aPlaceDeletedWhileItsPageIsOpenClosesThePage() {
        val g = rule.work { other.e.chats.sendPlace(me, Place(48.2, 16.37, label = "The fountain")).also { g -> until("it arrives") { e.dao.message(g) != null } } }
        go(Page.SeePlace(g))
        rule.see("The fountain")
        rule.work { other.e.chats.delete(listOf(other.e.dao.message(g)!!), everywhere = true) }
        rule.see("This place is not there any more.")
        rule.see("Chats")
        go(Page.SeePlace("there-never-was-one"))
        rule.see("This place is not there any more.")
        rule.see("Chats")
    }

    @Test fun anEventDeletedWhileItIsBeingChangedIsNotSentAgain() {
        val g = rule.work { e.chats.sendMeet(other.id, Meet("Dinner at eight", e.now() + 2 * Engine.DAY)).also { g -> until("it arrives") { other.e.dao.message(g) != null } } }
        go(Page.Meeting(other.id, g))
        rule.see("Change the event")
        rule.work { e.chats.delete(listOf(e.dao.message(g)!!), everywhere = true); until("gone") { other.e.dao.message(g)?.deleted == true } }
        rule.see("Save the change").performSemanticsAction(SemanticsActions.OnClick)
        rule.see("This event is not there any more.")
        go(Page.Meeting(other.id, g))
        rule.see("This event is not there any more.")
        rule.see("Chats")
        assertTrue("still deleted for the other", rule.work { other.e.dao.message(g)!!.deleted })
    }

    @Test fun closingAPollAsksFirst() {
        val g = rule.work { e.chats.sendPoll(other.id, Poll("Which day?", listOf("Friday", "Saturday"))); until("there") { e.dao.latest(other.id, 5).any { it.message.kind == MessageKind.POLL } }; e.dao.latest(other.id, 5).first { it.message.kind == MessageKind.POLL }.message.guid }
        fun closed() = rule.work { "\"closed\":true" in e.dao.message(g)!!.extra }
        talk()
        rule.see("Which day?")
        rule.tap("Close")
        rule.see("Close the poll?")
        rule.shot("chat-edge-close-poll")
        rule.tap("Cancel")
        rule.gone("Close the poll?")
        assertFalse(closed())
        rule.tap("Close")
        rule.see("Close the poll?")
        rule.tap("Close")
        rule.waitUntil(10_000) { rule.waitForIdle(); closed() }
    }

    @Test fun remindersOfHiddenChatsAreOnlyCounted() {
        rule.work {
            e.chats.change(other.id) { it.copy(locked = true) }
            e.tx { put(Reminder(text = "The secret garden", at = System.currentTimeMillis() + Engine.DAY, chat = other.id)); put(Reminder(text = "Water the plants", at = System.currentTimeMillis() + Engine.DAY)) }
        }
        go(Page.Reminders)
        rule.see("Water the plants")
        rule.see("Reminders in hidden chats")
        assertFalse(rule.words(), "secret garden" in rule.words())
        rule.shot("chat-edge-hidden-reminders")
    }

    @Test fun mutingAndHearingAgain() {
        talk()
        rule.tap("More"); rule.tap("Mute"); rule.tap("For an hour")
        rule.work { until("muted") { e.dao.chat(other.id)!!.mutedUntil in e.now() + 3_500_000..e.now() + 3_700_000 } }
        rule.tap("More"); rule.tap("Turn sound back on")
        rule.work { until("heard again") { e.dao.chat(other.id)!!.mutedUntil <= e.now() } }
        go(Page.Info(other.id))
        rule.tap("Mute"); rule.tap("Until I turn it back on")
        rule.work { until("muted for ever") { e.dao.chat(other.id)!!.mutedUntil == Long.MAX_VALUE } }
        rule.see("Always")
        rule.tap("Mute"); rule.tap("Not muted")
        rule.work { until("the sheet has its way back too") { e.dao.chat(other.id)!!.mutedUntil <= e.now() } }
    }

    @Test fun theEleventhChatOfAForwardIsRefusedInWords() {
        val g = hears("Pass it on")
        rule.work { repeat(11) { n -> e.chats.createGroup("Group ${'a' + n}", listOf(other.id)) } }
        go(Page.Forward(listOf(g)))
        rule.see("Group k")
        for (n in 10 downTo 0) {
            rule.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasText("Group ${'a' + n}"))
            rule.tap("Group ${'a' + n}")
        }
        rule.see("Up to 10 chats at once.")
        rule.see("Forward to 10 chats")
    }

    /** A call of the phone, an alarm, another app: Android takes the sound away while something is being said. */
    @Test fun anotherSoundWhileRecordingLeavesADraft() {
        shadowOf(bench).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        quietRig()
        talk()
        rule.onNode(hasContentDescription("Record a voice message")).performSemanticsAction(SemanticsActions.OnClick)
        rule.see("Delete the recording")
        val asked = shadowOf(bench.getSystemService(AudioManager::class.java)).lastAudioFocusRequest
        rule.runOnUiThread { asked.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) }
        rule.see("It waits here as a draft")
        rule.see("Send the voice message")
        rule.idleUntil(10_000) { bench.graph.voice.drafts.chats.value == setOf(other.id) }
    }

    /** The other sound comes in the first moment: there is nothing worth keeping, and the app does not say that there is. */
    @Test fun anotherSoundInTheFirstMomentLeavesNothing() {
        shadowOf(bench).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        quietRig()
        app.relay.ui.Rig.mic = { c -> object : app.relay.ui.Mic by FakeMic(c) { override fun finish(): Triple<java.io.File, Long, String>? = null } } // as the real one within its first 0.7 seconds
        talk()
        rule.onNode(hasContentDescription("Record a voice message")).performSemanticsAction(SemanticsActions.OnClick)
        rule.see("Delete the recording")
        rule.runOnUiThread { shadowOf(bench.getSystemService(AudioManager::class.java)).lastAudioFocusRequest.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS) }
        rule.see("It was too short to keep")
        rule.onNode(hasContentDescription("Record a voice message")).performSemanticsAction(SemanticsActions.OnClick)
        rule.tap("Stop and listen")
        rule.see("That was too short.")
        rule.see("Record a voice message")
        assertEquals(emptySet<String>(), bench.graph.voice.drafts.chats.value)
    }

    private fun slide(text: String, by: Float) { rule.see(text).performTouchInput { swipe(center, center + Offset(by * density, 0f), 300) }; rule.waitForIdle() }

    /** The app speaks English and lies the same way round on every phone: it is slid as everywhere, and nothing is mirrored by half. */
    @Config(qualifiers = "ar-ldrtl-w411dp-h891dp-xhdpi")
    @Test fun onAPhoneReadFromTheRightItIsSlidAsEverywhere() {
        hears("Slide me"); talk()
        assertEquals("the page itself runs from the left", android.view.View.LAYOUT_DIRECTION_LTR, rule.activity.window.decorView.layoutDirection)
        slide("Slide me", -160f)
        assertTrue("to the left it is sent on, here too", top is Page.Forward)
        rule.runOnUiThread { rule.activity.nav!!.back() }; rule.see("Message")
        slide("Slide me", 160f)
        rule.see("Replying to")
        rule.shot("chat-edge-right-to-left")
    }

    /** Hebrew ends at the left, with its full stop there; a sentence that begins in English stays as it is. */
    @Test fun whatIsWrittenFromTheRightBeginsAtTheRight() {
        fun way(text: String): androidx.compose.ui.text.style.ResolvedTextDirection {
            val laid = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            rule.see(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(laid) }
            return laid.first().getParagraphDirection(0)
        }
        val hebrew = "\u05E9\u05DC\u05D5\u05DD, 12 \u05D9\u05DE\u05D9\u05DD."
        talk()
        rule.onAllNodes(hasSetTextAction()).onLast().performTextReplacement(hebrew)
        rule.waitForIdle()
        assertEquals("while it is typed", androidx.compose.ui.text.style.ResolvedTextDirection.Rtl, way(hebrew))
        rule.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("Hello")
        rule.waitForIdle()
        assertEquals("English again", androidx.compose.ui.text.style.ResolvedTextDirection.Ltr, way("Hello"))
        rule.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("")
        hears(hebrew); says("On time: $hebrew")
        rule.see("On time")
        rule.shot("chat-edge-hebrew")
    }

    @Test fun whatIsPinnedIsNamedByItsKind() {
        talk()
        fun pinned(expected: String, send: suspend () -> Unit) {
            val m = rule.work { send(); e.dao.latest(other.id, 1).single().message.also { e.chats.pin(it, true) } } // pinning writes a line of its own below it
            rule.waitUntil(10_000) { rule.waitForIdle(); val w = rule.words(); "Pinned \u00b7 You" in w && expected in w }
            rule.work { e.chats.pin(m, false) }
            rule.waitUntil(10_000) { rule.waitForIdle(); "Pinned \u00b7 You" !in rule.words() }
        }
        pinned("Poll: Which day?") { e.chats.sendPoll(other.id, Poll("Which day?", listOf("Friday", "Saturday"))) }
        pinned("Location") { e.chats.sendPlace(other.id, Place(48.2, 16.37)) }
        pinned("Event: Dinner") { e.chats.sendMeet(other.id, Meet("Dinner", e.now() + Engine.DAY)) }
    }

    @Test fun theEmojiGoWhenTheFieldIsTouched() {
        talk()
        rule.tap("Emoji")
        rule.see("Stickers")
        rule.onAllNodes(hasSetTextAction()).onLast().performTouchInput { down(center); up() }
        rule.gone("Stickers")
        rule.see("Emoji") // the button offers them again, not the keyboard
    }
}
