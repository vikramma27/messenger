package app.relay

import android.app.NotificationManager
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.CallService
import app.relay.core.Online
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Wire
import app.relay.core.befriend
import app.relay.core.join
import app.relay.ui.Page
import app.relay.work.Delivery
import app.relay.work.LinkService
import app.relay.work.Notifier
import app.relay.work.SendService
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * How messages reach this phone. With Google's wake-up signal (a stand-in here, and the service's stand-in for Google)
 * there is no permanent notification; without it the app's own line keeps its quiet one. The change happens by itself,
 * also on an update from the app that had only its own line, and back when the person chooses "Without Google".
 */
@RunWith(RobolectricTestRunner::class)
class DeliveryTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private val push get() = bench.graph.pusher as FakePush
    private val delivery get() = bench.graph.delivery
    private lateinit var relay: Relay
    private var other: Phone? = null

    @Before fun setUp() { relay = Relay() }
    @After fun tearDown() { other?.close(); bench.phone.close(); relay.close() }

    private fun join(google: Boolean) {
        push.ready = google
        push.address = "address-local-user"
        rule.work { e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        rule.see("Chats")
    }

    private fun until(what: String, seconds: Int = 20, ok: () -> Boolean) =
        try { rule.waitUntil(seconds * 1000L) { rule.waitForIdle(); ok() } } catch (x: Throwable) { throw AssertionError("$what. There is: line ${LinkService.on}, google ${delivery.viaGoogle.value}, wake phones ${relay.count("wakePhones")}, app on screen ${bench.graph.visible.value}, held ${delivery.holding.value}, call ${bench.graph.calls.busy.value}, line wanted ${e.wanted.value}, line ${e.online.value}", x) }

    /** The app's own clock goes on; the test machine does not move it by itself. In one step: drawing every picture in between takes longer than the time itself. */
    private fun time(ms: Long) { org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(ms)); shadowOf(android.os.Looper.getMainLooper()).idle() }

    /** The app is left; the line closes after a moment. */
    private fun leave() {
        rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        until("the app has noticed that it was left") { time(1_000); !bench.graph.visible.value }
        until("the line is closed", 40) { time(2_000); e.online.value == Online.OFF }
    }

    private var line: org.robolectric.android.controller.ServiceController<LinkService>? = null

    /** What the own line shows while it runs: Robolectric does not start services by itself, so this does what Android would. */
    private fun permanent(): Boolean {
        if (LinkService.on && line == null) line = Robolectric.buildService(LinkService::class.java).create().startCommand(0, 1)
        if (!LinkService.on) { line?.destroy(); line = null }
        return bench.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id == Notifier.LINK }
    }

    private fun contact(): Phone = rule.work { relay.join("Contact", "contact").also { other = it; befriend(it, bench.phone) } }

    @Test fun withGoogleThereIsNoPermanentNotification() {
        join(google = true)
        until("the service took the address") { delivery.viaGoogle.value && relay.count("wakePhones") == 1 }
        until("the own line has stopped") { !LinkService.on }
        assertFalse("no permanent notification", permanent())
        // The app is left: the line closes after a moment; a message from somebody wakes the phone through Google.
        val c = contact()
        leave()
        rule.work { c.e.chats.send(bench.phone.id, "are you there") }
        until("woken through Google") { relay.wakes() == listOf("address-local-user") }
        bench.graph.delivery.hold(Delivery.AFTER_WAKE); e.kick() // what the wake-up does on the phone
        until("it arrives") { bench.phone.text(c.id).any { it.body == "are you there" } }
        assertFalse("still no permanent notification", permanent())
    }

    /** Coming back within the moment for which the line stays open was no news to the engine: a line lost meanwhile was then looked for a minute later. */
    @Test fun theEngineKnowsWhenSomebodyLooks() {
        join(google = true)
        until("on the screen") { e.watched.value }
        rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        until("left") { time(1_000); !e.watched.value }
        assertTrue("the line stays for a moment", e.wanted.value)
        rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        until("back again") { e.watched.value }
    }

    @Test fun withoutGoogleTheOwnLineKeepsItsQuietNotification() {
        join(google = false)
        until("the own line runs") { LinkService.on }
        assertTrue("its notification is there", permanent())
        assertEquals(0, relay.count("wakePhones"))
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Settings("delivery")) }
        rule.see("Stay connected")
        assertFalse("no choice that does not exist here", rule.words().contains("Without Google"))
    }

    /** Several installers were given away under one version: the page About tells them apart. */
    @Test fun aboutSaysWhichInstallerThisIs() {
        join(google = false)
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Settings("about")) }
        rule.see("Version ${BuildConfig.VERSION_NAME}, build ${BuildConfig.VERSION_CODE}")
    }

    @Test fun anUpdateFromTheOwnLineEndsThePermanentNotificationByItselfAndLosesNothing() {
        join(google = false) // the app as it was: only its own line
        until("the own line runs") { LinkService.on }
        val c = contact()
        rule.work { c.e.chats.send(bench.phone.id, "before the update") }
        until("it arrives over the own line") { bench.phone.text(c.id).any { it.body == "before the update" } }
        push.ready = true; delivery.newAddress() // the new app with Google services, as at its first start
        until("the service took the address") { delivery.viaGoogle.value }
        until("the permanent notification is gone, nobody asked") { !LinkService.on && !permanent() }
        rule.work { c.e.chats.send(bench.phone.id, "after the update") }
        until("and messages still arrive") { bench.phone.text(c.id).any { it.body == "after the update" } }
    }

    @Test fun fromWakeUpToOwnLineAndBackInTheSettings() {
        join(google = true)
        until("via Google") { delivery.viaGoogle.value && !LinkService.on }
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Settings("delivery")) }
        rule.see("Without Google")
        assertFalse("no battery question with Google", rule.words().contains("Battery saving"))
        rule.shot("delivery-1-google")
        rule.tap("Without Google")
        until("the own line at once") { !delivery.viaGoogle.value && LinkService.on }
        until("the service forgot the address") { relay.count("wakePhones") == 0 }
        rule.see("Stay connected"); rule.see("Battery saving")
        rule.shot("delivery-2-own-line")
        rule.tap("Without Google")
        until("Google again, the own line ends") { delivery.viaGoogle.value && !LinkService.on && relay.count("wakePhones") == 1 }
    }

    /** Android ends an app whose service is stopped between being asked for and coming to the foreground: a small file, or Google's yes right after the start. */
    @Test fun aServiceNotWantedAnyMoreComesToTheForegroundFirstAndThenEnds() {
        fun stopped(): Boolean { var any = false; while (shadowOf(bench).nextStoppedService != null) any = true; return any }
        rule.waitForIdle(); stopped()
        rule.runOnUiThread { LinkService.start(bench); LinkService.stop(bench); SendService.start(bench); SendService.stop(bench); CallService.start(bench); CallService.stop(bench) }
        assertFalse("stopped before it was there", stopped())
        val line = Robolectric.buildService(LinkService::class.java).create().startCommand(0, 1)
        val send = Robolectric.buildService(SendService::class.java).create().startCommand(0, 1)
        val call = Robolectric.buildService(CallService::class.java).create().startCommand(0, 1)
        assertTrue("the line ends by itself", shadowOf(line.get()).isStoppedBySelf)
        assertTrue("sending ends by itself", shadowOf(send.get()).isStoppedBySelf)
        assertTrue("and so does a call that is over already", shadowOf(call.get()).isStoppedBySelf)
        line.destroy(); send.destroy(); call.destroy()
    }

    @Test fun anAddressTheServiceRefusesKeepsTheOwnLineUntilGoogleGivesANewOne() {
        push.address = "dead-address"
        push.ready = true
        rule.work { e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        until("a new address was asked for") { push.renewed > 0 }
        assertFalse(delivery.viaGoogle.value)
        assertTrue("the own line stays meanwhile", LinkService.on)
        push.address = "address-fresh"; delivery.newAddress()
        until("the new one is taken") { delivery.viaGoogle.value && !LinkService.on && relay.count("wakePhones") == 1 }
        assertEquals("asked for once, not again and again", 1, push.renewed)
    }

    /** The app was frozen with its line open: when Google wakes it, the message is there before the phone may sleep again. */
    @Test fun aWakeUpOverALineThatDiedUnnoticedBringsTheMessage() {
        push.ready = true; push.address = "address-local-user"
        val wire = Wire(relay)
        try {
            rule.work { e.account.join(wire.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
            until("via Google") { delivery.viaGoogle.value && relay.count("wakePhones") == 1 }
            val c = contact()
            until("caught up") { e.caughtUp.value }
            wire.die()
            rule.work { c.e.chats.send(bench.phone.id, "ring ring") }
            until("the service has noticed and asks Google") { relay.wakes().isNotEmpty() }
            assertEquals("the phone still believes in its line", Online.ON, e.online.value)
            val google = kotlin.concurrent.thread { app.relay.work.woken(bench) } // Google's thread: the phone may sleep again when it ends
            until("the wake-up has done its work", 25) { !google.isAlive }
            assertTrue("the message is there when Google's thread ends: ${bench.phone.text(c.id).map { it.body }}", bench.phone.text(c.id).any { it.body == "ring ring" })
        } finally { wire.close() }
    }

    /** Google changes the address of a phone now and then, and does not always answer. */
    @Test fun aChangedAddressIsToldAndSilenceChangesNothing() {
        join(google = true)
        until("via Google") { delivery.viaGoogle.value }
        push.address = null; delivery.newAddress()
        repeat(10) { rule.waitForIdle(); Thread.sleep(50) }
        assertTrue("no permanent notification because Google is silent for a moment", delivery.viaGoogle.value && !LinkService.on)
        push.address = "address-second"; delivery.newAddress()
        val c = contact()
        leave()
        rule.work { c.e.chats.send(bench.phone.id, "to the new address") }
        until("woken at the new address") { relay.wakes() == listOf("address-second") }
    }
}
