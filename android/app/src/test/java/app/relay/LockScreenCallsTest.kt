package app.relay

import android.app.NotificationManager
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Relay
import app.relay.core.join
import app.relay.ui.Spot
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowNotificationManager

/** Android's switch for calls over the locked screen. */
@Implements(NotificationManager::class)
class LockSwitch : ShadowNotificationManager() {
    @Implementation(minSdk = 34) fun canUseFullScreenIntent(): Boolean = on
    companion object { @Volatile var on = false }
}

/** Calls over the locked screen: Android alone allows and forbids them. The app says it once, can be told to be quiet, and knows that it was allowed before. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [LockSwitch::class])
class LockScreenCallsTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private val never = "Calls cannot show when locked"
    private val again = "Calls no longer show when locked"

    @Before fun setUp() {
        LockSwitch.on = false; relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        rule.see("Chats")
    }
    @After fun tearDown() { app.phone.close(); relay.close() }

    private fun gone(text: String) = rule.holds("not there: $text") { rule.onAllNodes(hasText(text)).fetchSemanticsNodes(false).isEmpty() }
    /** Android's own page is opened, something is chosen there, and the person comes back. */
    private fun android(allows: Boolean) {
        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        LockSwitch.on = allows
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED); rule.waitForIdle()
    }
    private fun calls() { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.tab = Spot.CALLS }; rule.see("No calls yet") }
    private fun chats() { rule.runOnUiThread { rule.activity.nav!!.tab = Spot.CHATS }; rule.waitForIdle() }

    @Test fun closedItStaysClosed() {
        android(false); calls(); rule.see(never); rule.shot("lock-calls-never")
        rule.tap("Not now"); gone(never)
        chats(); calls(); gone(never); android(false); gone(never)
    }

    @Test fun whatWasAllowedIsNotAskedAsIfForTheFirstTime() {
        android(true); calls(); gone(never)
        android(false); rule.see(again); gone(never); rule.shot("lock-calls-again")
        rule.tap("Not now"); gone(again); chats(); calls(); gone(again)
        // Allowed and taken away once more: that is news again.
        android(true); gone(again); android(false); rule.see(again)
    }

    /** It comes while the page is open, and stands below the cloth, not behind it. */
    @Test fun whatComesWhileThePageIsOpenIsSeen() {
        android(true); calls(); android(false); rule.see(again); rule.waitForIdle()
        val top = rule.onNode(hasText(again), useUnmergedTree = true).getUnclippedBoundsInRoot().top
        val list = rule.onAllNodes(hasScrollToNodeAction()).onFirst().getUnclippedBoundsInRoot().top
        assertTrue("it stands at $top, and the list begins at $list, under the cloth", top >= list)
    }

    @Test fun allowedOnTheWayIsKnownWithoutOpeningTheCalls() { android(true); chats(); android(false); calls(); rule.see(again) }

    /** A call that was missed long ago is not brought up again when the permission goes much later. */
    @Test fun anOldMissedCallIsNotBroughtUpAgain() {
        android(false); rule.work { e.save { it.copy(missedLocked = true) } }; chats(); rule.see("You missed a call on the lock screen")
        android(true); gone("You missed a call on the lock screen"); android(false); gone("You missed a call on the lock screen")
    }
}
