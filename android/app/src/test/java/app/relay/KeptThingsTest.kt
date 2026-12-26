package app.relay

import android.content.Intent
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Later
import app.relay.core.ListItem
import app.relay.core.Phone
import app.relay.core.Preview
import app.relay.core.newId
import app.relay.core.Relay
import app.relay.core.Reminder
import app.relay.core.Shared
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.games.resigning
import app.relay.ui.Nav
import app.relay.ui.Page
import app.relay.ui.TakesTheSound
import app.relay.ui.Writing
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

/** What a person has typed or chosen on a page stays theirs: through the lock, a late answer, another choice; and what is hidden stays hidden. */
@RunWith(RobolectricTestRunner::class)
class KeptThingsTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay
    private lateinit var other: Phone
    private lateinit var third: Phone

    @Before fun setUp() {
        relay = Relay()
        other = rule.work { relay.join("Contact", "contact_one") }
        third = rule.work { relay.join("Guest", "guest_one") }
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(app.phone, other); befriend(app.phone, third) }
        rule.see("Chats")
    }
    @After fun tearDown() { other.close(); third.close(); app.phone.close(); relay.close() }

    private fun go(p: Page) { rule.runOnUiThread { nav.home(); nav.go(p) }; rule.waitForIdle() }
    /** The app's lock closes over the page and is opened again. */
    private fun lock() { app.graph.lock.shown.value = true; rule.waitForIdle(); app.graph.lock.shown.value = false; rule.waitForIdle() }
    private fun leave() { rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED); rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED); rule.waitForIdle() }

    /** Details, photos, lists: every page of a hidden chat closes when the app is left, not only the chat itself. A trip to the camera or a picker is no leaving. */
    @Test fun nothingOfAHiddenChatStaysOpenWhenTheAppIsLeft() {
        rule.work { e.chats.change(other.id) { it.copy(locked = true) } }
        for (top in listOf(Page.Info(other.id), Page.Gallery(other.id), Page.Together(other.id), Page.Safety(other.id))) {
            rule.runOnUiThread { nav.home(); nav.go(Page.Talk(other.id)); nav.go(top) }; rule.waitForIdle()
            app.graph.lock.trip(); leave()
            assertEquals("back from a picker, $top is still there", top, nav.stack.last())
            app.graph.lock.stayed(); leave()
            assertEquals("after leaving with $top open", listOf<Any>(Page.Home), nav.stack.toList())
        }
        rule.runOnUiThread { nav.go(Page.Archive(true)); nav.go(Page.Settings("privacy")) }; rule.waitForIdle(); leave()
        assertEquals("nor the open list under another page", listOf<Any>(Page.Home), nav.stack.toList())
        go(Page.Info(third.id)); leave()
        assertEquals("another chat's page stays", Page.Info(third.id), nav.stack.last())
    }

    /** Android's share sheet chose one chat, the person another; then the lock closed: it goes to the one the person chose. */
    @Test fun whoWasChosenInsteadIsStillChosenAfterTheLock() {
        rule.arrives(Intent(app, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "For the right one").putExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID, other.id))
        rule.see("Send to"); rule.see("Chosen")
        rule.tap("Contact"); rule.tap("Guest")
        lock()
        rule.see("Send to"); rule.tap("Send")
        rule.work { until("the right one has it") { third.text(e.me.value!!.id).any { it.body == "For the right one" } } }
        assertTrue("nobody else", other.text(e.me.value!!.id).none { it.body == "For the right one" })
    }

    @Test fun wordsOnEveryPageWaitThroughTheLock() {
        go(Page.NewGroup()); rule.write("Name", "The long walk"); rule.tap("Contact"); rule.see("MEMBERS: 2 WITH YOU")
        lock(); rule.see("The long walk"); rule.see("MEMBERS: 2 WITH YOU")

        go(Page.Info(other.id)); rule.tap("Your name for them"); rule.write("Your name for them", "The neighbour"); rule.write("Note", "Has the spare key")
        lock(); rule.see("The neighbour"); rule.see("Has the spare key"); rule.tap("Save")
        rule.work { until("saved") { e.dao.contact(other.id)?.alias == "The neighbour" } }

        go(Page.Together(other.id)); rule.tap("New list or note"); rule.write("Name", "Things for the boat")
        lock(); rule.see("Things for the boat")

        go(Page.Reminders); rule.tap("New reminder"); rule.write("Remind me of", "Water the plants")
        lock(); rule.see("Water the plants")

        go(Page.EditGroup(rule.work { e.chats.createGroup("Circle", listOf(other.id)) })); rule.write("Name", "Circle of six")
        lock(); rule.see("Circle of six")

        go(Page.OneList(rule.work { e.together.create(other.id, Shared.NOTE, "Door code") })); rule.tap("More"); rule.tap("Rename"); rule.write("Name of the note", "Code of the gate")
        lock(); rule.see("Code of the gate")

        rule.runOnUiThread { nav.home() }; rule.tap("Folder"); rule.write("Name", "Rowing club"); rule.see("A chat can be in several folders.")
        lock(); rule.see("Rowing club")
    }

    /** The key may be on paper already: the lock, or a look into another app, does not make another one. */
    @Test fun aNewRecoveryKeyStaysTheSameThroughTheLock() {
        fun key() = Regex("[0-9A-Z]{5} {2}[0-9A-Z]{5} {2}[0-9A-Z]{5}").findAll(rule.words()).joinToString { it.value }
        go(Page.Backup); rule.tap("Turn backups on"); rule.see("Your recovery key"); rule.shot("recovery-key")
        val one = key(); assertTrue("the key is shown: ${rule.words()}", one.length > 30)
        lock(); rule.see("Your recovery key"); assertEquals(one, key())
        leave(); assertEquals(one, key())
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
        rule.see("Turn backups on"); rule.tap("Turn backups on"); rule.see("Your recovery key")
        assertTrue("left on purpose: a fresh one", key() != one)
    }

    /** Work that ends late closes its own page, never the one that is in front by then. */
    @Test fun workThatEndsLateClosesOnlyItsOwnPage() {
        val n = Nav(mutableListOf(Page.Home, Page.Settings(), Page.Profile))
        n.back(); n.done(Page.Profile)
        assertEquals("the person went back first", listOf(Page.Home, Page.Settings()), n.stack)
        n.go(Page.Profile); n.done(Page.Profile)
        assertEquals("still in front: it closes", listOf(Page.Home, Page.Settings()), n.stack)
    }

    /** What the assistant wrote goes behind the words that stand in the field already. */
    @Test fun wordsOfTheAssistantGoBehindWhatIsWritten() {
        rule.runOnUiThread {
            val w = Writing("Hello")
            w.insert("See you at six."); assertEquals("Hello\nSee you at six.", w.draft)
            val empty = Writing(""); empty.insert("See you at six."); assertEquals("See you at six.", empty.draft)
        }
    }

    @Test fun chosenFiltersAreThereAfterComingBack() {
        rule.work { e.tx { put(Later("l1", other.id, e.now() + 3_600_000, "Good night")) } }
        rule.tap("Later"); rule.gone("Guest")
        rule.runOnUiThread { nav.go(Page.Talk(other.id)) }; rule.see("Message")
        rule.runOnUiThread { nav.back() }; rule.waitForIdle(); rule.see("Contact")
        rule.gone("Guest")
    }

    /** With the way in from the app's name, no page leads to the vault any more. */
    @Test fun aHiddenVaultIsNotListed() {
        go(Page.Settings("privacy")); rule.see("Open the vault")
        rule.work { e.save { it.copy(vaultHidden = true) } }; rule.gone("Open the vault")
    }

    /** A reminder of one's own that belongs to no chat: a touch opens its words. */
    @Test fun theWordsOfAReminderCanBeChanged() {
        rule.work { e.tx { put(Reminder(text = "Call the bank", at = System.currentTimeMillis() + 3_600_000)) } }
        go(Page.Reminders); rule.tap("Call the bank")
        rule.write("Remind me of", "Call the bank at nine"); rule.tap("Save")
        rule.see("Call the bank at nine")
        rule.work { until("kept") { e.dao.dueReminders(Long.MAX_VALUE).single().text == "Call the bank at nine" } }
    }

    /** Taking out what is done happens for everybody: it is said, and can be undone. */
    @Test fun whatWasTakenOutOfAListComesBackWithUndo() {
        val id = rule.work { e.together.create(other.id, Shared.LIST, "Shopping") }
        rule.work { val l = e.dao.list(id)!!; listOf("Bread" to true, "Milk" to false).forEach { (t, d) -> e.chats.putItem(l, ListItem(newId(), id, t, d, 1.0, e.now(), e.me.value!!.id)) } }
        go(Page.OneList(id)); rule.see("Bread")
        rule.tap("More"); rule.tap("Take out what is done"); rule.gone("Bread"); rule.see("1 thing taken out for everybody")
        rule.tap("Undo"); rule.see("Bread"); assertFalse(rule.words().contains("Nothing on it yet"))
    }

    @Test fun theMapSaysWhatThePointIsFor() {
        go(Page.Meeting(other.id)); rule.tap("Add a point on the map")
        rule.see("Use this point"); assertFalse(rule.words().contains("Send this point"))
        go(Page.PickPlace(other.id)); rule.see("Send this point")
    }

    /** A status video with its sound on asks music for silence, and gives the sound back when it is held, muted or closed. */
    @Test fun aStatusVideoTakesTheSoundAndGivesItBack() {
        val audio = shadowOf(app.getSystemService(android.media.AudioManager::class.java))
        val on = mutableStateOf(false)
        rule.runOnUiThread { rule.activity.setContent { TakesTheSound(on.value) } }; rule.waitForIdle()
        assertEquals("without sound nobody is asked", null, audio.lastAudioFocusRequest)
        rule.runOnUiThread { on.value = true }; rule.waitForIdle()
        val asked = audio.lastAudioFocusRequest.audioFocusRequest
        assertEquals("for a while only: the music goes on afterwards", android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT, asked.focusGain)
        assertEquals(null, audio.lastAbandonedAudioFocusRequest)
        rule.runOnUiThread { on.value = false }; rule.waitForIdle()
        assertEquals("given back", asked, audio.lastAbandonedAudioFocusRequest)
    }

    @Test fun resigningSaysWhatItMeansForThoseWhoStay() {
        assertEquals("You cannot come back to it. The other player wins.", resigning(2))
        assertEquals("You cannot come back to it. The others play on.", resigning(3))
    }

    @Test fun theLockPageSaysWhatNotificationsShow() {
        for ((level, words) in listOf(Preview.ALL to "Who and what", Preview.NAME to "Who, not what")) {
            rule.work { e.save { it.copy(lock = true, preview = level) } }
            go(Page.Settings("privacy")); rule.see("Notifications show"); rule.see(words)
        }
        rule.tap("Notifications show"); rule.see("WHAT THEY SHOW")
    }
}
