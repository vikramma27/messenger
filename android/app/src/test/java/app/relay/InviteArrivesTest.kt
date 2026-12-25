package app.relay

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Bond
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.join
import app.relay.core.until
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Somebody without the app opens an invitation, gets the app from its page and starts it for the first time: the invitation is there, and connects. */
@RunWith(RobolectricTestRunner::class)
class InviteArrivesTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    /** The page's own: here every page has a clipboard of its own, on a phone there is one for all. */
    private val clips get() = rule.activity.getSystemService(ClipboardManager::class.java)
    private val copied get() = clips.primaryClip?.getItemAt(0)?.text?.toString()
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() { relay = Relay(); other = runBlocking { relay.join("Contact", "contact_one") }; app.graph.home = relay.door(); rule.see("Begin") }
    @After fun tearDown() { other.close(); app.phone.close(); relay.close() }

    private fun invitation() = rule.work { other.e.account.friendCode(door = false) }

    /** What the page of the invitation does; then the app comes to the front, told to the window as Android tells it. */
    private fun copyAndCome(text: String) {
        val clip = ClipData.newPlainText("", text)
        clip.description.javaClass.getMethod("setTimestamp", Long::class.java).invoke(clip.description, ++copies) // Android notes when something was copied
        clips.setPrimaryClip(clip)
        for (front in listOf(false, true)) {
            rule.runOnUiThread { rule.activity.window.decorView.parent.let { w -> w.javaClass.getMethod("windowFocusChanged", Boolean::class.java).invoke(w, front) } }
            rule.waitForIdle()
            assertEquals("the page knows whether it is in front", front, rule.activity.hasWindowFocus())
        }
    }
    private var copies = 0L

    private fun joinsAndIsConnected() {
        rule.see("Contact will be your first contact")
        rule.write("Your name", "Local User")
        rule.tap("Continue")
        rule.see("Let it reach you")
        rule.work { until("both are connected without another touch") { other.e.dao.contact(e.me.value!!.id)?.bond == Bond.FRIEND && e.dao.contact(other.id)?.bond == Bond.FRIEND } }
    }

    @Test fun theInvitationThatLedToTheAppIsPickedUpAtTheFirstStart() {
        copyAndCome(invitation().web())
        joinsAndIsConnected()
        assertNull("used: it does not stay on the clipboard", copied?.ifEmpty { null })
    }

    @Test fun theWholeMessageMayHaveBeenCopied() {
        copyAndCome("Look! " + invitation().message("the app") + ".")
        joinsAndIsConnected()
    }

    @Test fun anythingElseThatWasCopiedIsLeftAlone() {
        copyAndCome("Milk, bread, https://example.com/#h=else")
        repeat(10) { rule.waitForIdle(); Thread.sleep(50) }
        rule.see("Begin")
        assertEquals("Milk, bread, https://example.com/#h=else", copied)
        copyAndCome(invitation().web()) // it did look: what is copied next is found
        rule.see("Contact will be your first contact")
    }

    @Test fun theWebAddressOfAnInvitationOpensInTheApp() {
        val i = Intent(Intent.ACTION_VIEW, invitation().web().toUri(), app, MainActivity::class.java)
        rule.arrives(i)
        joinsAndIsConnected()
    }
}
