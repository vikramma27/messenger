package app.relay

import android.content.Intent
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Bond
import app.relay.core.Invite
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.ByNumber
import app.relay.ui.Page
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** An invitation straight to one phone number: the app for text messages opens with everything written, and the link connects. */
@RunWith(RobolectricTestRunner::class)
class InviteNumberTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() {
        relay = Relay(); other = runBlocking { relay.join("Contact", "contact_one") }
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        rule.see("Chats"); rule.runOnUiThread { rule.activity.nav!!.go(Page.InviteNumber) }
    }
    @After fun tearDown() { other.close(); app.phone.close(); relay.close() }

    private fun typed(n: String) { rule.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement(n); rule.waitForIdle() }
    private fun sent(): Intent { var i: Intent? = null; rule.holds("the app for text messages opens") { shadowOf(rule.activity).nextStartedActivity?.also { i = it }?.action == Intent.ACTION_SENDTO }; return i!! }
    private fun link(i: Intent) = Invite.parse(Regex("https?://\\S+").find(i.getStringExtra("sms_body")!!)!!.value.trimEnd('.'), BuildConfig.SCHEME)!!

    @Test fun theInvitationGoesToTheNumberAndConnects() {
        rule.see("From your address book"); rule.shot("invite-number"); typed("+91 555-010 0123"); rule.tap("Continue")
        rule.see("+915550100123"); rule.shot("invite-number-chosen"); rule.tap("Write the text message")
        val i = sent(); assertEquals("smsto", i.data!!.scheme); assertEquals("+915550100123", i.data!!.schemeSpecificPart)
        val got = link(i); assertEquals(e.me.value!!.id, got.user)
        rule.work { other.e.chats.ask(got.user!!, code.who, key = code.key, secret = code.secret); until("connected by the link") { e.dao.contact(other.id)?.bond == Bond.FRIEND } }
    }

    /** A code is good for one person: whoever is invited next gets another one. */
    @Test fun eachPersonGetsACodeOfTheirOwn() {
        typed("5550100123"); rule.tap("Continue"); rule.tap("Write the text message"); val one = link(sent())
        rule.tap("Back"); typed("5550100124"); rule.tap("Continue"); rule.tap("Write the text message"); val two = link(sent())
        assertNotEquals(one.secret, two.secret)
    }

    @Test fun onlyWhatCanBeDialledIsTaken() {
        for ((t, n) in listOf("+91 98765 43210" to "+919876543210", "(044) 555-0100" to "0445550100", "\u0be7\u0be8\u0be9\u0bea\u0beb\u0bec\u0bed\u0bee" to "12345678")) assertEquals(t, n, ByNumber.clean(t))
        for (t in listOf("", "12", "call me", "1234567890123456", "12+3456789", "*#06#", "555 0100;ext=1", "Guest 5550100")) assertNull(t, ByNumber.clean(t))
        typed("12"); rule.see("Continue"); rule.onNode(androidx.compose.ui.test.hasText("Continue")).fetchSemanticsNode().let { assertTrue("too short", androidx.compose.ui.semantics.SemanticsProperties.Disabled in it.config) }
    }

    @Test fun itIsFoundFromTheListOfPeople() {
        rule.runOnUiThread { rule.activity.nav!!.back(); rule.activity.nav!!.go(Page.NewChat) }; rule.tap("Invite by phone number"); rule.see("From your address book")
        assertNotNull(rule.activity.nav); rule.tap("Back"); rule.see("New chat")
    }
}
