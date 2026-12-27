package app.relay

import android.app.KeyguardManager
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import app.relay.core.Contact
import app.relay.core.Bond
import app.relay.core.Chat
import app.relay.core.ChatKind
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.Vault
import app.relay.ui.Page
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

/** The lock of the whole app with the person's own code, by touch. The phone's own lock and a finger need Android itself: see the emulator run. */
@RunWith(RobolectricTestRunner::class)
class LockTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay

    @Before fun setUp() {
        relay = Relay()
        rule.work { e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        rule.see("Chats")
        privacy()
    }
    @After fun tearDown() { app.phone.close(); relay.close() }

    /** This phone has neither a screen lock nor a finger. */
    private fun noLock() {
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(false)
        org.robolectric.shadow.api.Shadow.extract<org.robolectric.shadows.ShadowBiometricManager>(app.getSystemService(android.hardware.biometrics.BiometricManager::class.java)).setCanAuthenticate(false)
    }
    private fun privacy() = rule.runOnUiThread { rule.activity.nav!!.go(Page.Settings("privacy")) }
    private fun code(c: String) { c.forEach { rule.tap(it.toString()) }; rule.tap("Continue") }
    private fun choose(c: String) { rule.tap("Lock the app"); rule.tap("A code of your own"); rule.see("Choose a code"); code(c); rule.see("The same code again"); code(c); rule.see("A code of your own") }

    /** This phone has no lock of its own: the code goes on guarding the hidden chats when the app is no longer locked. */
    @Test fun theCodeStaysForHiddenChats() {
        noLock(); choose("258025")
        rule.work { e.tx { put(Contact("c1", "Contact", bond = Bond.FRIEND)); put(Chat("c1", ChatKind.DIRECT, locked = true)) } }
        rule.tap("Lock the app"); rule.see("Stop locking the app"); code("258025")
        rule.see("Your code stays: it guards your hidden chats.")
        assertTrue("still guarded", app.graph.code.on.value); assertFalse(e.settings.value.lock)
        // The same code locks the app again, but only for somebody who still knows it: a forgotten one would lock the owner out for good.
        rule.tap("Lock the app"); rule.tap("A code of your own")
        rule.see("Your code for this app"); code("111111"); rule.see("Wrong code"); assertFalse("not with a wrong one", e.settings.value.lock)
        code("258025"); rule.see("Lock after"); assertTrue(e.settings.value.lock)
    }

    @Test fun aCodeOfOnesOwn() {
        rule.tap("Lock the app")
        rule.see("What opens the app?")
        rule.shot("lock-1-choice")
        rule.tap("A code of your own")
        rule.see("Choose a code"); code("258025")
        rule.see("The same code again"); code("258026"); rule.see("The two codes differ")
        rule.shot("lock-2-differ")
        code("258025"); code("258025")
        rule.see("Lock after")
        rule.waitUntil(20_000) { rule.waitForIdle(); e.settings.value.lock && app.graph.code.on.value }
        rule.shot("lock-3-settings")

        app.graph.lock.shown.value = true
        rule.see("Forgot the code?")
        assertFalse("nothing of the app is left on the screen", rule.words().contains("Lock after"))
        assertFalse("no message of the app lies over the lock", rule.words().contains("Your code is set."))
        rule.shot("lock-4-locked")
        code("111111"); rule.see("Wrong code")
        code("258025")
        rule.see("Lock after") // the person is back where they were

        rule.tap("Change the code")
        rule.see("Your code for this app"); code("258025")
        rule.see("Choose a code"); code("1470"); code("1470")
        rule.see("Your code is set.") // asking the lock again and again until it opens would itself count as guessing
        assertEquals(Vault.Answer.Open, kotlinx.coroutines.runBlocking { app.graph.code.check("1470") })

        rule.tap("Lock the app") // off: asks first
        rule.see("Your code for this app"); code("9999"); rule.see("Wrong code"); assertTrue(e.settings.value.lock)
        code("1470")
        try { rule.waitUntil(20_000) { rule.waitForIdle(); !e.settings.value.lock && !app.graph.code.on.value } } catch (x: Throwable) { throw AssertionError("still locked: ${e.settings.value.lock}, code kept: ${app.graph.code.on.value}. There is: ${rule.words()}", x) }
    }

    /** Not even the count of the tries can be written: it is said and the app goes on. It is no free guess either: nothing opens. */
    @Test fun aFullPhoneIsSaidAtTheLock() {
        val aside = java.io.File(app.noBackupFilesDir, "app.code.new").toPath() // what is written before it takes the place of the old one
        fun full(on: Boolean) { java.nio.file.Files.deleteIfExists(aside); if (on) java.nio.file.Files.createSymbolicLink(aside, java.nio.file.Path.of("/dev/full")) }
        full(true)
        rule.tap("Lock the app"); rule.tap("A code of your own")
        code("258025"); rule.see("The same code again"); code("258025")
        rule.see("This phone is full. Free some space, then try again.")
        assertFalse("no lock that nobody could open", app.graph.code.on.value || e.settings.value.lock)
        full(false)
        code("258025"); rule.see("Lock after")
        app.graph.lock.shown.value = true
        rule.see("Forgot the code?")
        full(true)
        code("258025"); rule.see("This phone is full. Free some space, then try again.")
        rule.shot("lock-6-full")
        assertTrue("still locked", app.graph.lock.shown.value)
        full(false)
        code("258025"); rule.see("Lock after")
    }

    @Test fun guessingMakesOneWait() {
        choose("258025")
        app.graph.lock.shown.value = true
        rule.see("Forgot the code?")
        repeat(4) { code("0000"); rule.see("Wrong code") }
        code("0000"); rule.see("Try again in")
        rule.shot("lock-5-wait")
        assertTrue(app.graph.lock.shown.value)
    }

    /** Hidden chats, the recovery key and the end of the account ask for the same code: the phone's PIN is not enough for them either. */
    @Test fun theCodeGuardsWhatIsHiddenToo() {
        choose("258025")
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Archive(true)) }
        rule.see("Your code for this app"); rule.tap("Close")
        rule.see("Confirm that it is you.")
        rule.tap("Open"); code("258025")
        rule.see("No hidden chats")
    }

    /** Leaving the app for long enough locks it, coming back at once does not. */
    @Test fun itLocksAfterAWhile() {
        choose("258025")
        rule.work { e.save { it.copy(lockAfter = 60) } }
        val lock = app.graph.lock
        lock.left(); lock.back(); assertFalse(lock.shown.value)
        lock.left(); android.os.SystemClock.setCurrentTimeMillis(android.os.SystemClock.uptimeMillis() + 61_000); lock.back()
        assertTrue(lock.shown.value)
        assertEquals("also when the app starts anew", true, lock.run { shown.value = false; begin(e); shown.value })
    }

    @Test fun withoutALockOnThePhone() {
        noLock()
        rule.tap("Lock the app")
        rule.see("This phone has no screen lock yet"); rule.tap("The phone's lock")
        assertEquals(android.provider.Settings.ACTION_SECURITY_SETTINGS, shadowOf(rule.activity).nextStartedActivity.action)
        assertFalse(e.settings.value.lock)
        rule.work { e.save { it.copy(lock = true) } } // it was there once, and somebody took it away
        app.graph.lock.shown.value = true
        rule.see("This phone has no screen lock any more")
        rule.shot("lock-6-no-phone-lock")
    }

    /** On a low phone the button under the keys lay below the edge, wholly so where the title has two lines: the digits were typed, and nothing told how to go on. */
    @Config(qualifiers = "w360dp-h592dp-xhdpi")
    @Test fun theButtonUnderTheKeysIsInSightOnASmallPhone() {
        fun whole(what: String) = rule.onAllNodes(hasText("Continue") and hasClickAction()).onLast().fetchSemanticsNode().let { n -> assertEquals("Continue is cut off: $what", n.size.height.toFloat(), n.boundsInRoot.height, 1f) }
        rule.tap("Lock the app"); rule.tap("A code of your own"); rule.see("Choose a code"); whole("one line"); rule.shot("lock-small-one"); code("258025"); rule.see("The same code again"); code("258025"); rule.see("A code of your own")
        rule.runOnUiThread { rule.activity.confirm("Delete your Wagtongue account") { } }; rule.see("Your code for this app"); whole("two lines"); rule.shot("lock-small-two")
    }

    private fun look(name: String) { choose("258025"); app.graph.lock.shown.value = true; rule.see("Forgot the code?"); rule.shot(name) }
    @Config(qualifiers = "w320dp-h640dp-xhdpi", fontScale = 2f)
    @Test fun smallWithLargeText() = look("lock-small-large")
    @Config(qualifiers = "w1280dp-h800dp-mdpi")
    @Test fun onATablet() { rule.work { e.save { it.copy(theme = Theme.DARK) } }; look("lock-tablet") }
}
