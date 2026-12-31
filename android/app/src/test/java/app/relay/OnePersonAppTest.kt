package app.relay

import android.app.Notification
import android.app.NotificationManager
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Story
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.onlyFor
import app.relay.core.until
import app.relay.ui.Page
import app.relay.ui.Spot
import app.relay.ui.StatusWho
import app.relay.ui.Unposted
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A status for one person, made and looked at with a finger. */
@RunWith(RobolectricTestRunner::class)
class OnePersonAppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private lateinit var b: Phone
    private lateinit var c: Phone

    @Before fun setUp() {
        quietRig(); relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        b = rule.work { relay.join("Host", "host") }; c = rule.work { relay.join("Guest", "guest") }; rule.work { befriend(app.phone, b); befriend(app.phone, c) }; rule.see("Chats")
    }
    @After fun tearDown() { runCatching { b.close() }; runCatching { c.close() }; runCatching { relay.close() } }

    private fun go(p: Page) { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(p) }; rule.waitForIdle() }
    private fun board() { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.tab = Spot.STATUS }; rule.waitForIdle() }
    private suspend fun Phone.of(who: String): List<Story> = e.dao.storiesFlow(who, 0).first()
    private fun mine() = rule.work { app.phone.of(app.phone.id) }
    private fun compose(text: String) { go(Page.NewStatus(false)); rule.see("All contacts"); rule.write("Words of your status", text) }

    @Test fun oneIsChosenAndTheNextStatusIsForAllAgain() {
        compose("Happy birthday"); rule.tap("All contacts"); rule.tap("One person"); rule.see("Only this person gets it"); rule.shot("one-1-choose"); rule.tap("Host")
        rule.see("Only Host"); rule.activityRule.scenario.recreate(); rule.see("Only Host"); rule.shot("one-2-chosen"); rule.tap("Share")
        rule.work { until("there") { b.of(app.phone.id).size == 1 } }; assertEquals(b.id, mine().single().guid.let { g -> rule.work { e.tx { onlyFor(g) } } })
        assertEquals("the usual choice is as it was", StatusWho.ALL, rule.work { e.tx { StatusWho.read(this).mode } })
        compose("For everybody"); rule.tap("Share"); rule.work { until("both") { b.of(app.phone.id).size == 2 && c.of(app.phone.id).size == 1 } }
        assertEquals("For everybody", rule.work { c.of(app.phone.id) }.single().text)
        board(); rule.see("only for Host"); rule.shot("one-3-mine")
    }

    @Test fun severalAgainAfterOneIsAllAgain() {
        compose("Hello"); rule.tap("All contacts"); rule.tap("One person"); rule.tap("Host"); rule.tap("Only Host"); rule.tap("Several"); rule.tap("Close sheet"); rule.see("All contacts")
        rule.tap("All contacts"); rule.tap("Guest"); rule.tap("Close sheet"); rule.see("Only Host") // one left of several is one person, too
        rule.tap("Share"); rule.work { until("there") { b.of(app.phone.id).size == 1 } }; assertEquals(b.id, rule.work { val g = b.of(app.phone.id).single().guid; b.e.tx { onlyFor(g) } })
    }

    @Test fun iSeeForWhomItIsAndWhatDeletingDoes() {
        rule.work { e.chats.postStory("Just you", 0, null, 24, emptySet(), only = b.id) }; go(Page.Status(app.phone.id))
        rule.see("Only for Host"); rule.tap("Delete this part for both of you"); rule.see("Host cannot see it any more"); rule.shot("one-4-delete"); rule.tap("Delete"); rule.holds("gone") { mine().isEmpty() }
    }

    @Test fun whoGetsItReadsThatItIsOnlyForThemAndAnswers() {
        rule.work { e.chats.changeContact(b.id) { it.copy(favourite = true) }; b.e.chats.postStory("Only we know", 1, null, 24, emptySet(), only = app.phone.id); until("here") { app.phone.of(b.id).size == 1 } }
        val notes = app.getSystemService(NotificationManager::class.java).activeNotifications.flatMap { n -> listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT).mapNotNull { n.notification.extras.getCharSequence(it)?.toString() } }
        assertTrue("the notification does not tell it: $notes", notes.none { "only" in it.lowercase() })
        board(); rule.see("only for you"); rule.shot("one-5-card"); go(Page.Status(b.id)); rule.see("Only for you"); rule.shot("one-6-seen")
        rule.write("Reply to Host", "Thank you"); rule.tap("Send"); rule.work { until("answered") { b.text(app.phone.id).any { it.body == "Thank you" } } }
    }

    /** Android ended the app while a photo for one person was made: offered again, it is for that person still, and not mixed with what was for all. */
    @Test fun whatDidNotGoOutIsStillForThatPerson() {
        fun uri(n: Int) = android.net.Uri.parse("content://gone/$n")
        Unposted.keep(app, "one", listOf(uri(1)), b.id); Unposted.keep(app, "all", listOf(uri(2), uri(3)))
        board(); rule.see("3 parts of your status did not go out"); rule.tap("Choose again"); rule.see("Only Host"); assertEquals("the others wait", 2, Unposted.count(app))
        val (rest, who) = Unposted.take(app); assertEquals(2, rest.size); assertNull(who); assertEquals(0, Unposted.count(app))
    }

    @Test fun removedMeanwhileNobodyGetsIt() {
        compose("Hello"); rule.tap("All contacts"); rule.tap("One person"); rule.tap("Host"); rule.see("Only Host"); rule.work { e.chats.remove(b.id) }; rule.see("Nobody"); rule.tap("Share")
        rule.see("You are not connected with this person any more."); assertTrue(mine().isEmpty()); assertTrue(rule.onAllNodes(hasText("Hello")).fetchSemanticsNodes(false).isNotEmpty())
    }

    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 1.6f) @Test fun onASmallPhoneWithLargeLettersItCanBeChosen() {
        compose("Hi"); rule.tap("All contacts"); rule.tap("One person"); rule.see("Host"); rule.shot("one-7-small"); assertEquals(emptyList<String>(), rule.stumbles()); assertEquals(emptyList<String>(), rule.crooked()); rule.tap("Guest"); rule.see("Only Guest")
    }
}
