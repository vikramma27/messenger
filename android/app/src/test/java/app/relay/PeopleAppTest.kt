package app.relay

import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.ai.MODELS
import app.relay.core.Online
import app.relay.core.Phone
import app.relay.ui.Page
import app.relay.ui.Spot
import app.relay.core.Relay
import app.relay.core.join
import app.relay.core.until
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

    /** The invitation was taken, but the phone it came from sleeps: the list says what it waits for, until the chat opens by itself. */
    @Test fun whoWaitsForAnAnswerSeesItInTheList() {
        rule.work { e.account.join(relay.door(), "contact_one", "Contact"); e.save { it.copy(introDone = true) } }
        rule.see("No threads yet")
        rule.work {
            val code = old.e.account.friendCode(door = false)
            old.e.wanted.value = false; until("the other phone sleeps") { old.e.online.value == Online.OFF }
            e.chats.ask(code.user!!, code.who, key = code.key, secret = code.secret)
        }
        rule.see("Waiting for Local User")
        rule.shot("waiting-for-an-answer")
        rule.tap("Waiting for Local User")
        rule.see("WAITING FOR THEIR ANSWER"); rule.see("Take back")
        rule.runOnUiThread { rule.activity.nav!!.home() }
        old.e.wanted.value = true
        rule.gone("Waiting for Local User")
        rule.see("Local User")
    }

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

    private fun signedIn() {
        rule.work { e.account.join(relay.door(), "guest_one", "Guest"); e.save { it.copy(introDone = true, ai = true) } }
        rule.see("Chats")
    }

    /** A download that failed says why on the Assistant tab too, not only in the settings. */
    @Test fun theAssistantTabSaysWhyADownloadFailed() {
        signedIn()
        rule.runOnUiThread { rule.activity.nav!!.tab = Spot.ASSISTANT }
        rule.see("Simple helpers are on")
        app.graph.assistant.failed.value = IllegalStateException("no_space")
        rule.see("There is not enough free space on this phone.")
    }

    /** What was downloaded of a model before "Stop" can be removed, and the space comes back. */
    @Test fun aHalfDownloadedModelCanBeRemoved() {
        signedIn()
        val m = MODELS.first()
        val part = java.io.File(app.noBackupFilesDir, "models/${m.id}.part").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(4096)) }
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Settings("assistant")) }
        rule.tap("Remove ${m.name}")
        rule.see("Remove ${m.name}?")
        rule.tap("Remove")
        rule.waitUntil(10_000) { !part.exists() }
    }

    @Test fun aDeviceCodeOnAPhoneWithAnAccountSaysWhereItBelongs() {
        rule.work { e.account.join(relay.door(), "guest_one", "Guest"); e.save { it.copy(introDone = true) } }
        rule.see("Chats")
        val code = rule.work { old.e.account.openLink() }
        open(code.text(BuildConfig.SCHEME))
        rule.see("This code links a device")
    }
}
