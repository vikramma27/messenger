package app.relay

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL
import android.net.NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING
import android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED
import android.provider.Settings.ACTION_WIFI_SETTINGS
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Online
import app.relay.core.Relay
import app.relay.core.online
import app.relay.work.Net
import app.relay.work.Reach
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
import org.robolectric.shadows.ShadowNetworkCapabilities

/** What the phone's network is good for, and what is said about it. */
@RunWith(RobolectricTestRunner::class)
class NetTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private val all get() = bench.getSystemService(ConnectivityManager::class.java)
    private val network get() = all.activeNetwork!!
    private lateinit var relay: Relay

    @Before fun setUp() {
        relay = Relay()
        rule.work { e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        rule.see("Chats")
    }
    @After fun tearDown() { bench.phone.close(); relay.close() }

    private fun can(vararg what: Int): NetworkCapabilities = ShadowNetworkCapabilities.newInstance().also { c -> what.forEach { shadowOf(c).addCapability(it) } }

    /** Above the chats stands what is wrong, and what helps; it changes with the network while one looks at it. */
    @Test fun theLineAboveTheChatsNamesWhatIsWrong() {
        relay.down()
        rule.see("The service cannot be reached.", 40); rule.see("Retry")
        val net = bench.graph.net
        rule.runOnUiThread { net.onCapabilitiesChanged(network, can(NET_CAPABILITY_CAPTIVE_PORTAL)) }
        rule.see("This Wi-Fi wants you to sign in first."); rule.gone("Retry"); rule.shot("net-sign-in")
        rule.tap("Open Wi-Fi")
        assertEquals(ACTION_WIFI_SETTINGS, shadowOf(rule.activity).nextStartedActivity.action)
        rule.runOnUiThread { net.onCapabilitiesChanged(network, can()) }
        rule.see("This network has no internet at the moment."); rule.see("Retry"); rule.gone("Open Wi-Fi")
        rule.runOnUiThread { net.onLost(network) }
        rule.see("Waiting for the network."); rule.gone("Retry")
        relay.up()
        rule.runOnUiThread { net.onCapabilitiesChanged(network, can(NET_CAPABILITY_VALIDATED)) }
        rule.work { bench.phone.online() }
        rule.gone("The service cannot be reached.", 20)
    }

    /** Each attempt to connect took the line away for four seconds: with an attempt every few seconds it would blink. */
    @Test fun theLineStaysWhileTheAppTriesAgain() {
        relay.down()
        rule.see("The service cannot be reached.", 40)
        repeat(4) { n ->
            for (now in listOf(Online.CONNECTING, Online.OFF)) {
                rule.runOnUiThread { e.online.value = now }; rule.waitForIdle()
                assertTrue("attempt ${n + 1}, $now", rule.onAllNodes(hasText("The service cannot be reached.", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
            }
        }
        relay.up(); e.kick()
        rule.work { bench.phone.online() }
        rule.gone("The service cannot be reached. Messages will go when it is back.", 20)
    }

    /** Each page counted its own four seconds: the line slid in on every page anew and pushed the list down, and a touch meant for a chat met what stood above it. */
    @Test fun theLineStandsAtOnceOnEveryPage() {
        relay.down()
        rule.see("The service cannot be reached.", 40)
        fun there() = rule.onAllNodes(hasText("The service cannot be reached.", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        rule.runOnUiThread { rule.activity.nav!!.go(app.relay.ui.Page.Archive()) }; rule.waitForIdle(); rule.mainClock.advanceTimeBy(2_000); assertFalse("a page without the line", there())
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        repeat(20) { rule.mainClock.advanceTimeBy(100); rule.waitForIdle() } // two of the four seconds
        assertTrue("back in the list the line stands from the start", there())
        rule.mainClock.autoAdvance = true
        rule.shot("net-back-in-the-list")
        relay.up(); e.kick(); rule.work { bench.phone.online() }
        rule.gone("The service cannot be reached. Messages will go when it is back.", 20)
    }

    /** The sentence keeps room for whole words: beside a long key, with large letters on a small phone, it had a strip a few letters wide. */
    private fun roomFor(name: String, scale: Float) {
        rule.work { e.save { it.copy(textScale = scale) } }; relay.down(); rule.see("The service cannot be reached.", 40)
        rule.runOnUiThread { bench.graph.net.onCapabilitiesChanged(network, can(NET_CAPABILITY_CAPTIVE_PORTAL)) }
        rule.see("This Wi-Fi wants you to sign in first."); rule.see("Open Wi-Fi"); rule.shot("net-sign-in-$name")
        val said = rule.onAllNodes(hasText("This Wi-Fi wants you to sign in first.", substring = true), useUnmergedTree = true).fetchSemanticsNodes().first().size.width / rule.density.density
        assertTrue("$name: $said dp for the sentence", said >= 140f); assertEquals(name, emptyList<String>(), rule.stumbles())
        rule.tap("Open Wi-Fi"); assertEquals(ACTION_WIFI_SETTINGS, shadowOf(rule.activity).nextStartedActivity.action)
    }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theLineHasRoomOnTheNarrowestPhone() = roomFor("narrow", 1f)
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theLineHasRoomWithDoubleText() = roomFor("narrow-double", 2f)
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun theLineHasRoomWithDoubleTextOnAUsualPhone() = roomFor("double", 2f)

    /** After signing in it is the same network: the app tries again at once all the same, and only once. */
    @Test fun afterSigningInItTriesAgainAtOnce() {
        val net = Net(bench); var tries = 0
        net.listen { tries++ }; tries = 0
        net.onCapabilitiesChanged(network, can(NET_CAPABILITY_CAPTIVE_PORTAL)); assertEquals(Reach.SIGN_IN, net.reach.value); assertEquals(0, tries)
        net.onCapabilitiesChanged(network, can(NET_CAPABILITY_VALIDATED)); assertEquals(Reach.OPEN, net.reach.value); assertEquals(1, tries)
        net.onCapabilitiesChanged(network, can(NET_CAPABILITY_VALIDATED)); assertEquals("nothing new", 1, tries)
        net.onLost(network); assertEquals(Reach.NONE, net.reach.value)
        net.onAvailable(network); assertEquals(2, tries)
    }

    @Test fun abroadIsKnown() {
        shadowOf(all).setNetworkCapabilities(network, can(NET_CAPABILITY_VALIDATED, NET_CAPABILITY_NOT_ROAMING))
        assertFalse(bench.graph.net.roaming); assertFalse(e.media.roaming())
        shadowOf(all).setNetworkCapabilities(network, can(NET_CAPABILITY_VALIDATED))
        assertTrue(bench.graph.net.roaming); assertTrue("the app asks when a file arrives", e.media.roaming())
    }
}
