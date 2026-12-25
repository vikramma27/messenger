package app.relay

import android.view.WindowManager
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Relay
import app.relay.ui.Page
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.lang.ref.WeakReference

/** The screen kept out of screenshots and the list of recent apps, and pages that leave nothing behind when they close. */
@RunWith(RobolectricTestRunner::class)
class ProtectionTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay

    @Before fun setUp() {
        relay = Relay()
        rule.work { e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        rule.see("Chats")
    }
    @After fun tearDown() { app.phone.close(); relay.close() }

    private fun secure() = rule.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
    private fun waitSecure(on: Boolean) = try { rule.waitUntil(10_000) { rule.waitForIdle(); secure() == on } } catch (x: Throwable) { throw AssertionError("the screen block should be ${if (on) "on" else "off"}", x) }

    @Test fun theScreenBlockFollowsTheSettingAndPrivateChats() {
        assertEquals("off unless asked for", false, secure())
        rule.work { e.save { it.copy(hideScreen = true) } }
        waitSecure(true)
        rule.work { e.save { it.copy(hideScreen = false) } }
        waitSecure(false)
        rule.runOnUiThread { rule.activity.guard(true) } // a page that must never be in a screenshot, such as a hidden chat
        waitSecure(true)
        rule.runOnUiThread { rule.activity.guard(false) }
        waitSecure(false)
        rule.work { e.save { it.copy(hideScreen = true) } }
        rule.activityRule.scenario.recreate() // turned, or the system ended the page
        waitSecure(true)
    }

    @Test fun pagesOpenedAndClosedManyTimesLeaveNothingBehind() {
        val pages = listOf(Page.Settings("about"), Page.Settings("privacy"), Page.Settings("storage"), Page.Starred, Page.Lists, Page.Reminders, Page.Profile, Page.Archive())
        val gone = ArrayList<WeakReference<MainActivity>>()
        repeat(4) { round ->
            repeat(5) {
                for (p in pages) {
                    rule.runOnUiThread { rule.activity.nav!!.go(p) }
                    rule.waitForIdle()
                    rule.runOnUiThread { rule.activity.nav!!.back() }
                    rule.waitForIdle()
                }
            }
            if (round < 3) { gone += WeakReference(rule.activity); rule.activityRule.scenario.recreate(); rule.see("Chats") }
        }
        rule.see("Chats")
        val end = System.currentTimeMillis() + 15_000
        while (gone.any { it.get() != null } && System.currentTimeMillis() < end) {
            System.gc(); System.runFinalization(); rule.waitForIdle(); Thread.sleep(50)
        }
        assertEquals("pages of the app that were closed are still held in memory", 0, gone.count { it.get() != null })
    }
}
