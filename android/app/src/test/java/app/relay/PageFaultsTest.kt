package app.relay

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Bond
import app.relay.core.LinkCard
import app.relay.core.ListItem
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Shared
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.newId
import app.relay.core.until
import app.relay.ui.Page
import app.relay.ui.WebCard
import app.relay.ui.minuteWords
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

/** Pages that offered what does nothing, kept silent, or led somewhere else: what the first review of 1.2.0 found by reading them. */
@RunWith(RobolectricTestRunner::class)
class PageFaultsTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() {
        relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        other = rule.work { relay.join("Contact", "contact_one") }; rule.work { befriend(app.phone, other) }
        rule.see("Chats")
    }
    @After fun tearDown() { WebCard.stand = null; other.close(); app.phone.close(); relay.close() }

    private fun go(p: Page) { rule.runOnUiThread { nav.home(); nav.go(p) }; rule.waitForIdle() }
    private fun talk(chat: String = other.id) { rule.runOnUiThread { nav.home(); nav.talk(chat) }; rule.see("Attach") }
    private fun top() = nav.stack.last()
    /** The chat, opened afresh with nothing picked, and the list gone: its row carries the same words. */
    private fun open(chat: String, says: String) { rule.runOnUiThread { nav.home() }; rule.see("New chat"); rule.runOnUiThread { nav.talk(chat) }; rule.gone("New chat"); rule.see(says) }
    private fun hold(text: String) { rule.see(text).performTouchInput { longClick() }; rule.waitForIdle() }

    /** What it asks before a message is deleted, for one that is held and for one that is picked. */
    private fun asked(text: String, back: () -> Unit): List<String> {
        hold(text); rule.tap("Delete"); rule.see("Delete this message?"); val held = rule.words(); rule.tap("Cancel"); rule.gone("Delete this message?"); back()
        hold(text); rule.tap("Select"); rule.tap("Delete"); rule.see("Delete this message?"); val picked = rule.words(); rule.tap("Cancel"); rule.gone("Delete this message?"); back()
        return listOf(held, picked)
    }

    @Test fun deletingForEverybodyIsOfferedOnlyWhereItReachesSomebody() {
        rule.work { e.chats.send(other.id, "Bring both books") }
        open(other.id, "Bring both books"); assertEquals("held, picked: offered while it reaches them", listOf(true, true), asked("Bring both books") { open(other.id, "Bring both books") }.map { "Delete for everybody" in it })
        rule.work { e.chats.block(other.id, true); until("no contact any more") { e.tx { contact(other.id) }?.bond != Bond.FRIEND } }
        open(other.id, "Bring both books"); val asked = asked("Bring both books") { open(other.id, "Bring both books") }
        assertEquals("held, picked: offered though it reaches nobody", listOf(false, false), asked.map { "Delete for everybody" in it })
        assertEquals("the own copy can go", listOf(true, true), asked.map { "Delete for me" in it })
    }

    @Test fun deletingForEverybodyIsNotOfferedInAGroupOneHasLeft() {
        val g = rule.work { e.chats.createGroup("Weekend circle", listOf(other.id)).also { e.chats.send(it, "I bring the bread") } }
        rule.work { e.chats.leave(g) }
        open(g, "I bring the bread")
        assertEquals("held, picked: offered though it reaches nobody", listOf(false, false), asked("I bring the bread") { open(g, "I bring the bread") }.map { "Delete for everybody" in it })
    }

    @Test fun theNoticesOfBackupAndStorageLeadToTheirPages() {
        for ((door, page) in listOf("backup" to Page.Backup, "storage" to Page.Settings("storage"))) {
            rule.runOnUiThread { rule.activity.door.value = Door.Open(door) }
            rule.holds("the door \"$door\" leads to its page, not to ${top()}") { top() == page }
        }
    }

    @Test fun theReminderOfACopyTellsTheTruth() {
        rule.work { e.chats.send(other.id, "Bring both books") }
        rule.see("Keep a copy of your chats")
        assertFalse("a copy in the own cloud opens without the key: ${rule.words()}", "Without it nobody can" in rule.words())
        rule.tap("Keep a copy of your chats"); rule.holds("the page of the backup") { top() == Page.Backup }
    }

    @Test fun takingOutWhatIsDoneSaysWhenNothingIs() {
        val id = rule.work { e.together.create(other.id, Shared.LIST, "Shopping").also { l -> e.chats.putItem(e.dao.list(l)!!, ListItem(newId(), l, "Milk", false, 1.0, e.now(), e.me.value!!.id)) } }
        go(Page.OneList(id)); rule.see("Milk"); rule.tap("More"); rule.tap("Take out what is done")
        rule.see("Nothing is done yet"); rule.see("Milk")
    }

    @Test fun theOnlyTimeOfAReminderStaysAndSaysWhy() {
        go(Page.Nudge(other.id)); val t = minuteWords(app, 18 * 60)
        rule.tap(t); rule.see("A reminder needs at least one time"); rule.see(t)
    }

    @Test fun aLinkWithoutABrowserIsSaid() {
        WebCard.stand = { url -> LinkCard(url, "A quiet page") }
        rule.work { e.save { it.copy(linkPreviews = true) } }
        talk(); rule.write("Message", "Look: https://example.org/one"); rule.see("A quiet page", 30); rule.tap("Send"); rule.holds("it is sent") { hasField("") }
        shadowOf(app).checkActivities(true) // as Android does it: an intent nobody takes is refused
        rule.tap("A quiet page"); rule.see("There is no browser on this phone")
    }
    private fun hasField(text: String) = rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes(false).any { it.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.EditableText) { androidx.compose.ui.text.AnnotatedString("?") }.text == text }

    @Test fun aSearchAmongTheChatsThatFindsNothingSaysSo() {
        rule.work { e.chats.send(other.id, "Bring both books") }
        val m = rule.work { app.phone.text(other.id).single { it.body == "Bring both books" } }
        go(Page.Forward(listOf(m.guid))); rule.see("Contact"); assertFalse("No chat has this name" in rule.words())
        rule.onAllNodes(hasSetTextAction() and hasText("Search")).onLast().performTextReplacement("zzz")
        rule.see("No chat has this name"); rule.shot("no-chat-has-this-name")
    }

    @Test fun thePageOfAMessageThatIsDeletedCloses() {
        rule.work { e.chats.send(other.id, "Bring both books") }
        val m = rule.work { app.phone.text(other.id).single { it.body == "Bring both books" } }
        rule.runOnUiThread { nav.talk(other.id); nav.go(Page.MessageInfo(m.guid)) }; rule.see("Details"); rule.see("Sent")
        rule.work { e.chats.delete(listOf(m), false) }
        rule.holds("the page of a message that is gone closes; in front is ${top()}") { top() !is Page.MessageInfo }
        rule.see("This was deleted"); assertTrue("back to the chat, not further: ${top()}", (top() as? Page.Talk)?.chat == other.id)
    }

    @Test fun savingAGroupTwiceGoesBackOnce() {
        val g = rule.work { e.chats.createGroup("Weekend circle", listOf(other.id)) }
        rule.runOnUiThread { nav.talk(g); nav.go(Page.Info(g)); nav.go(Page.EditGroup(g)) }; rule.see("Edit group")
        val save = rule.onAllNodes(hasText("Save") and hasClickAction()).onLast().fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        rule.runOnUiThread { save(); save() }
        rule.holds("the page is closed") { top() !is Page.EditGroup }
        repeat(20) { rule.waitForIdle(); Thread.sleep(20) }
        assertEquals("one page back", Page.Info(g), top())
    }
}
