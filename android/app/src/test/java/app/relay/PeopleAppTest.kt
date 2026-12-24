package app.relay

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.join
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Codes and links that come from outside the app: from the camera app, a message, a browser. */
@RunWith(RobolectricTestRunner::class)
class PeopleAppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private lateinit var old: Phone

    @Before fun setUp() { relay = Relay(); old = runBlocking { relay.join("Local User", "local_user") } }
    @After fun tearDown() { old.close(); app.phone.close(); relay.close() }

    private fun open(text: String) = rule.runOnUiThread { rule.activity.door.value = Door.Link(text) }

    /** The new phone reads the old one's code with the camera app: linking starts, and "Stop" over there is told here at once. */
    @Test fun aDeviceCodeFromOutsideStartsLinkingAndHearsStop() {
        app.graph.home = relay.door()
        rule.see("Begin")
        open("https://example.com/")
        rule.see("That is not an invitation")
        val code = rule.work { old.e.account.openLink() }
        open(code.text(BuildConfig.SCHEME))
        val who = rule.work { withTimeout(20_000) { old.e.account.awaitNewcomer(code) } }
        assertNotNull("the new phone answered the code", who)
        rule.see(who!!.check.chunked(3).joinToString(" "))
        rule.work { old.e.account.refuse(code) }
        rule.see("The other phone stopped the linking")
    }

    @Test fun aDeviceCodeOnAPhoneWithAnAccountSaysWhereItBelongs() {
        rule.work { e.account.join(relay.door(), "guest_one", "Guest"); e.save { it.copy(introDone = true) } }
        rule.see("Chats")
        val code = rule.work { old.e.account.openLink() }
        open(code.text(BuildConfig.SCHEME))
        rule.see("This code links a device")
    }
}
