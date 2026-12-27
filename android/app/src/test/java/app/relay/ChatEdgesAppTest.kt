package app.relay

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.swipe
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.core.FileKind
import app.relay.core.FileState
import app.relay.core.MessageKind
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.json
import app.relay.core.Quote
import app.relay.core.until
import app.relay.ui.Page
import app.relay.ui.around
import java.io.File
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

/** The edges of a chat on screen: what was typed, chosen and answered survives the lock, turning the phone and failures. */
@RunWith(RobolectricTestRunner::class)
class ChatEdgesAppTest {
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
        shadowOf(MimeTypeMap.getSingleton()).addExtensionMimeTypeMapping("jpg", "image/jpeg")
    }
    @After fun tearDown() { other.close(); bench.phone.close(); relay.close() }

    private fun talk() { rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("Message") }
    private fun lockAndOpen() {
        bench.graph.lock.shown.value = true
        rule.waitForIdle()
        bench.graph.lock.shown.value = false
        rule.waitForIdle()
    }
    private fun code(c: String) { c.forEach { rule.tap(it.toString()) }; rule.tap("Continue") }
    private fun turn() { rule.activityRule.scenario.recreate(); rule.waitForIdle() }

    /** A photo picked from the gallery, the way Android hands it back. */
    private fun pick(): File {
        val f = File(bench.cacheDir, "beach.jpg")
        f.outputStream().use { Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF2E6F95.toInt()) }.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        rule.toAndroidsPictures()
        var i: Intent? = null
        rule.waitUntil(10_000) { rule.waitForIdle(); i = shadowOf(rule.activity).nextStartedActivityForResult?.intent; i != null }
        rule.runOnUiThread { shadowOf(rule.activity).receiveResult(i!!, Activity.RESULT_OK, Intent().setData(Uri.fromFile(f))) }
        rule.see("Add words")
        return f
    }

    @Test fun theSendPageKeepsWordsAndViewOnceThroughTheLockAndTurning() {
        talk()
        pick()
        rule.write("Add words", "For the album")
        rule.tap("View once")
        rule.see("It disappears after they close it")
        lockAndOpen()
        rule.see("For the album"); rule.see("It disappears after they close it")
        turn()
        rule.see("For the album"); rule.see("It disappears after they close it")
        rule.shot("edges-send-page-kept")
        rule.tap("Close")
        assertTrue("nothing of it stays after closing", File(bench.noBackupFilesDir, "send-page").listFiles().orEmpty().none { it.length() > 0 })
    }

    @Test fun aPictureThatCannotBeMadeGivesTheWordsBack() {
        talk()
        val f = pick()
        rule.write("Add words", "Look at this view")
        f.delete() // moved away or deleted in the gallery meanwhile
        rule.tap("Send")
        rule.see("Your words are back in the box.")
        rule.waitUntil(10_000) { rule.waitForIdle(); rule.words().contains("[Look at this view]") }
        rule.work { until("the draft is kept") { e.dao.chat(other.id)!!.draft == "Look at this view" } }
        assertTrue("nothing went out", rule.work { other.text(me).none { it.body == "Look at this view" } })
    }

    @Test fun anAnswerInProgressSurvivesTheLockAndTurning() {
        rule.work { other.e.chats.send(me, "Are you coming tonight?") }
        talk()
        rule.see("Are you coming tonight?").performTouchInput { longClick() }
        rule.tap("Reply")
        rule.see("Replying to")
        rule.write("Message", "Yes, at eight")
        lockAndOpen()
        rule.see("Replying to"); rule.see("Yes, at eight")
        turn()
        rule.see("Replying to"); rule.see("Yes, at eight")
        rule.tap("Send")
        rule.work { until("the answer arrives with its quote") { other.text(me).any { it.body == "Yes, at eight" && it.reply.isNotEmpty() } } }
        val q = json.decodeFromString(Quote.serializer(), other.text(me).first { it.body == "Yes, at eight" }.reply)
        assertEquals("Are you coming tonight?", q.text)
    }

    @Test fun aHiddenChatGivesNothingAwayAndClosesWhenTheAppGoes() {
        rule.work { e.chats.change(other.id) { it.copy(locked = true) } }
        rule.work { other.e.chats.send(me, "Only for you") }
        rule.work { until("it arrives") { e.dao.chat(other.id)!!.unread == 1 } }
        rule.runOnUiThread { rule.activity.nav!!.home() }
        rule.waitForIdle()
        assertFalse("the bar does not count the hidden chat", rule.words().contains("Chats, 1 new"))

        // A code of the app's own, as a person without a lock on the phone has it; then the hidden chats are opened with it.
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Settings("privacy")) }
        rule.tap("Lock the app"); rule.tap("A code of your own"); rule.see("Choose a code"); code("258025"); rule.see("The same code again"); code("258025"); rule.see("A code of your own")
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Archive(true)) }
        rule.see("Your code for this app"); rule.tap("Close")
        rule.see("Confirm that it is you.")
        rule.tap("Open"); code("258025")
        rule.see("Contact")
        // The app goes away and comes back at once: the app's lock does not come yet, the hidden chats close all the same.
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.see("Confirm that it is you.")
        assertFalse(rule.words().contains("Only for you"))
    }

    /** On a phone of the usual width the name of a group is read whole above the chat; it gets smaller before it is cut. */
    @Test @org.robolectric.annotation.Config(qualifiers = "w412dp-h892dp-420dpi") fun theNameOfAGroupIsReadWhole() {
        val g = rule.work { e.chats.createGroup("Weekend circle", listOf(other.id)) }
        rule.runOnUiThread { rule.activity.nav!!.talk(g) }
        rule.see("2 members · Encrypted")
        val laid = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        rule.onAllNodesWithText("Weekend circle", useUnmergedTree = true).onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(laid) }
        assertFalse("the name is cut", laid.single().hasVisualOverflow || laid.single().isLineEllipsized(0))
    }

    @Test fun aFoundWordIsSeenInALongTextWithoutSpaces() {
        val long = "x".repeat(300) + "needle" + "y".repeat(50)
        assertTrue(around(long, "needle").take(60).contains("needle"))
        val words = "word ".repeat(40) + "needle at the end"
        assertTrue(around(words, "needle").startsWith(" ").not() && around(words, "needle").take(50).contains("needle"))
    }

    @Test fun aViewOnceLookIsSpentTheMomentItIsShownEvenIfTheAppEnds() {
        val jpg = java.io.ByteArrayOutputStream().also { Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        val h = rule.work { other.e.chats.send(me, "", listOf(other.e.media.prepare(FileKind.IMAGE, "image/jpeg", once = true) { it.write(jpg) })) }
        val id = rule.work { until("it arrives") { e.dao.files(h).size == 1 }; e.dao.files(h).single().id }
        rule.work { e.media.fetch(id) }
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Viewer(id, null)) }
        rule.see("Opened once")
        // Still on screen: if the app ended now, nothing on the phone could show it again.
        val f = rule.work { e.dao.file(id)!! }
        assertTrue("counted as seen while it is shown", f.opened)
        assertEquals(FileState.GONE, f.state)
        rule.work { until("the sender reads Opened") { other.e.dao.files(h).single().opened } }
        turn() // Android makes the page anew, as after the app was ended
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Viewer(id, null)) }
        rule.see("This was opened already.")
        assertFalse(rule.words().contains("Opened once"))
    }

    @Test fun aPhotoFromTheCameraGoesAsTheAnswerInProgress() {
        shadowOf(bench).grantPermissions(Manifest.permission.CAMERA)
        rule.work { other.e.chats.send(me, "Show me the cake") }
        talk()
        rule.see("Show me the cake").performTouchInput { longClick() }
        rule.tap("Reply")
        rule.see("Replying to")
        rule.tap("Camera")
        var i: Intent? = null
        rule.waitUntil(10_000) { rule.waitForIdle(); i = shadowOf(rule.activity).nextStartedActivityForResult?.intent; i != null }
        val out = androidx.core.content.IntentCompat.getParcelableExtra(i!!, android.provider.MediaStore.EXTRA_OUTPUT, Uri::class.java)!!
        bench.contentResolver.openOutputStream(out)!!.use { Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF8A5A2B.toInt()) }.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        rule.runOnUiThread { shadowOf(rule.activity).receiveResult(i!!, Activity.RESULT_OK, null) }
        rule.tap("Send")
        rule.work { until("the photo arrives as the answer") { other.text(me).any { it.reply.isNotEmpty() && other.e.dao.files(it.guid).isNotEmpty() } } }
        val q = json.decodeFromString(Quote.serializer(), other.text(me).first { it.reply.isNotEmpty() }.reply)
        assertEquals("Show me the cake", q.text)
        rule.gone("Replying to")
    }

    @Test fun aPollBeingWrittenComesBackAfterTheLock() {
        talk()
        rule.tap("Attach"); rule.tap("Poll")
        rule.write("Question", "Lunch where?")
        lockAndOpen()
        rule.see("Lunch where?")
        rule.see("Several choices")
    }

    private fun sent(kind: Int) = rule.work { e.dao.latest(other.id, 50).count { it.message.kind == kind } }

    /** A habit of some people: every button is touched twice. The page is on its way out already when the second touch comes. */
    @Test fun aDoubleTapOnSendMakesOneEvent() {
        val page = Page.Meeting(other.id)
        rule.runOnUiThread { rule.activity.nav!!.go(page) }
        rule.write("What is it?", "Team dinner")
        val send = rule.see("Send to the chat")
        send.performScrollTo(); rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        try {
            send.performClick()
            rule.waitUntil(20_000) { rule.mainClock.advanceTimeByFrame(); rule.activity.nav!!.stack.last() != page }
            repeat(2) { rule.mainClock.advanceTimeByFrame() }
            rule.onNodeWithText("Send to the chat").performClick() // it is still there, sliding away
        } finally { rule.mainClock.autoAdvance = true }
        rule.work { e.chats.send(other.id, "After it"); until("what comes after") { other.text(me).any { it.body == "After it" } } }
        assertEquals("one event", 1, sent(MessageKind.MEET))
    }

    /** Both touches come before the page is drawn again. */
    @Test fun twoTouchesOnSendMakeOneCard() {
        rule.runOnUiThread { rule.activity.nav!!.go(Page.GiveCard(other.id)) }
        rule.tap("Type it in")
        rule.write("Name", "Contact Two"); rule.write("Phone number", "+1 555 0100")
        twice("Send")
        rule.gone("Check before sending")
        rule.work { e.chats.send(other.id, "After it"); until("what comes after") { other.text(me).any { it.body == "After it" } } }
        assertEquals("one card", 1, sent(MessageKind.CARD))
    }

    private fun twice(button: String) {
        val tap = rule.see(button).fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        rule.runOnUiThread { tap(); tap() }
    }

    @Test fun twoTouchesOnCreateMakeOneGroup() {
        rule.runOnUiThread { rule.activity.nav!!.go(Page.NewGroup()) }
        rule.write("Name", "Weekend trip"); rule.tap("Contact"); rule.see("MEMBERS: 2 WITH YOU")
        twice("Create")
        rule.gone("MEMBERS: 2 WITH YOU")
        rule.work { until("the other one is in it") { other.e.dao.chats().any { it.kind == 1 } } }
        assertEquals("one group", 1, rule.work { e.dao.chats().count { it.kind == 1 } })
    }

    /** The second touch made a second reminder, and closed the page behind this one too. */
    @Test fun twoTouchesOnSetTheReminderMakeOneAndGoBackOnce() {
        val before = rule.activity.nav!!.stack.toList()
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Talk(other.id)); rule.activity.nav!!.go(Page.Nudge(other.id, null)) }
        rule.write("Remind of", "Water the plants"); rule.tap("Every day")
        twice("Set the reminder")
        rule.see("Reminder set")
        assertEquals("one reminder", 1, rule.work { e.dao.liveNudges().size })
        assertEquals("back in the chat", before + Page.Talk(other.id), rule.activity.nav!!.stack.toList())
    }

    @Test fun anEventACardAndADrawingComeBackAfterTheLock() {
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Meeting(other.id)) }
        rule.write("What is it?", "Team dinner")
        lockAndOpen()
        rule.see("Team dinner")

        rule.runOnUiThread { rule.activity.nav!!.go(Page.GiveCard(other.id)) }
        rule.tap("Type it in")
        rule.write("Name", "Contact Two")
        lockAndOpen()
        rule.see("Check before sending"); rule.see("Contact Two")

        rule.runOnUiThread { rule.activity.nav!!.go(Page.Sketch(other.id)) }
        rule.onNodeWithContentDescription("Drawing sheet").performTouchInput { swipe(Offset(width * 0.2f, height * 0.2f), Offset(width * 0.8f, height * 0.7f), 300) }
        rule.onNodeWithContentDescription("Take the last line back").assertIsEnabled()
        lockAndOpen()
        rule.onNodeWithContentDescription("Take the last line back").assertIsEnabled()
    }

    @Test fun chatsChosenToForwardToAndNewWordsForAPlannedMessageComeBackAfterTheLock() {
        val g = rule.work { e.chats.send(other.id, "Pass this on") }
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Forward(listOf(g))) }
        rule.tap("Contact")
        rule.see("Chosen")
        lockAndOpen()
        rule.see("Chosen")

        rule.work { e.chats.schedule(other.id, System.currentTimeMillis() + 3 * 3_600_000, "See you at noon") }
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Waiting(other.id)) }
        rule.see("See you at noon")
        rule.tap("More"); rule.tap("Change the words")
        rule.see("Save")
        rule.write("", "See you at one") // the field of the sheet, the last one on screen
        lockAndOpen()
        rule.see("See you at one")
    }

    @Test fun twoPeopleWithTheSameNameAreToldApartAndNamesStayWithTheDraft() {
        rule.runOnUiThread {
            val w = app.relay.ui.Writing("")
            w.name("first", "@Contact", 0) { w.set("@Contact ") }
            w.name("second", "@Contact", 9) { w.set("@Contact @Contact ") }
            w.name("third", "@Contact", 0) { w.set("@Contact @Contact @Contact ") } // written in front of the others
            val all = w.text.text.toString()
            assertEquals(listOf("third" to 0, "first" to 9, "second" to 18), w.mentions(all).map { it.who to it.from })
            assertEquals("a name inside a longer one does not count", emptyList<String>(), w.mentions("@Contacts").map { it.who })
        }
        rule.work { e.chats.keepNames(other.id, "someone\u0001@Contact") }
        assertEquals("someone\u0001@Contact", rule.work { e.tx { with(e.chats) { namesOf(other.id) } } })
        rule.work { e.chats.clear(other.id, true) }
        assertEquals("", rule.work { e.tx { with(e.chats) { namesOf(other.id) } } })
    }

    /** "Message" on the card of a friend whose chat was deleted opens a chat one can write in, not an empty page. */
    @Test fun theCardOfAFriendOpensTheirChatAlsoAfterItWasDeleted() {
        rule.work {
            val x = e.dao.contact(other.id)!!
            e.chats.sendCard(me, app.relay.core.PersonCard("Contact", person = app.relay.core.Person(x.id, x.name, x.handle, "")))
            e.chats.clear(other.id, true)
        }
        rule.runOnUiThread { rule.activity.nav!!.talk(me) }
        fun way() = rule.onAllNodes(hasText("Message") and hasClickAction() and hasSetTextAction().not())
        rule.holds("the card is there") { way().fetchSemanticsNodes(false).isNotEmpty() }
        way().onFirst().performClick()
        rule.holds("their chat is in front") { (rule.activity.nav!!.stack.last() as? Page.Talk)?.chat == other.id }
        rule.write("Message", "Back again"); rule.tap("Send")
        rule.holds("it is written") { rule.work { e.dao.latest(other.id, 5).any { it.message.body == "Back again" } } }
    }

    @Test fun whilePickingATouchOnAPollPicksTheMessageAndDoesNotVote() {
        rule.work { other.e.chats.sendPoll(me, app.relay.core.Poll("Tea or coffee?", listOf("Tea", "Coffee"), false)) }
        talk()
        rule.see("Tea or coffee?").performTouchInput { longClick() }
        rule.tap("Select")
        rule.see("1")
        rule.tap("Coffee") // a choice of the poll: while picking it picks the message
        rule.waitForIdle()
        val g = rule.work { e.dao.latest(other.id, 5).first { it.message.kind == app.relay.core.MessageKind.POLL }.message.guid }
        assertEquals("no vote", null, rule.work { e.tx { ballot(g, me) } })
    }

    @Test fun anExportedChatHasTheWordsAndFilesButNeverAViewOnceLook() {
        val jpg = java.io.ByteArrayOutputStream().also { Bitmap.createBitmap(32, 24, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        rule.work { other.e.chats.send(me, "Here is the plan") }
        val pic = rule.work { other.e.chats.send(me, "", listOf(other.e.media.prepare(FileKind.IMAGE, "image/jpeg") { it.write(jpg) })) }
        val once = rule.work { other.e.chats.send(me, "", listOf(other.e.media.prepare(FileKind.IMAGE, "image/jpeg", once = true) { it.write(jpg) })) }
        rule.work { until("all here") { e.dao.files(pic).singleOrNull()?.state == FileState.READY && e.dao.files(once).size == 1 } }
        rule.work { e.media.fetch(e.dao.files(once).single().id) }
        val out = java.io.ByteArrayOutputStream()
        val left = rule.work { app.relay.ui.Export.write(e, other.id, out) }
        val entries = LinkedHashMap<String, ByteArray>()
        java.util.zip.ZipInputStream(out.toByteArray().inputStream()).use { z -> while (true) { val x = z.nextEntry ?: break; entries[x.name] = z.readBytes() } }
        val text = entries["chat.txt"]!!.decodeToString()
        assertTrue(text, text.contains("Contact: Here is the plan"))
        assertEquals("one photo, not the view-once one", 1, entries.keys.count { it.startsWith("media/") })
        assertTrue(entries.values.any { it.contentEquals(jpg) })
        assertTrue(text, text.contains("(a view-once photo, not exported)"))
        assertEquals(0, left)
    }
}
