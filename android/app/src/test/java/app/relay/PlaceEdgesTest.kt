package app.relay

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Content
import app.relay.core.Phone
import app.relay.core.Place
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.json
import app.relay.core.until
import app.relay.ui.Page
import app.relay.work.Notifier
import app.relay.work.PlaceService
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
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/** Sharing where the phone is, at its edges: the service in the background, with positions a test makes up (docs/audits/EDGES-MEDIA.md). */
@RunWith(RobolectricTestRunner::class)
class PlaceEdgesTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private val places get() = bench.getSystemService(LocationManager::class.java)
    private val notes get() = shadowOf(bench.getSystemService(NotificationManager::class.java))
    private lateinit var relay: Relay
    private lateinit var other: Phone
    private lateinit var service: PlaceService

    @Before fun setUp() {
        relay = Relay()
        other = rule.work { relay.join("Contact", "contact_one") }
        rule.work { e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(bench.phone, other) }
        rule.see("Chats")
        shadowOf(bench).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        shadowOf(places).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        ShadowSystemClock.advanceBy(Duration.ofMinutes(10)) // a phone that has been on for a while
    }
    @After fun tearDown() { PlaceService.shares.value = emptyMap(); other.close(); bench.phone.close(); relay.close() }

    private fun waitFor(what: String, ok: () -> Boolean) = try { rule.waitUntil(20_000) { rule.waitForIdle(); ok() } } catch (x: Throwable) { throw AssertionError(what, x) }
    private fun read(p: Phone, g: String) = json.decodeFromString(Content.serializer(), p.e.dao.message(g)!!.extra) as Place

    /** A share that runs [ms]; Robolectric does not start services by itself, so the test does it as Android would. */
    private fun share(ms: Long = 3_600_000): String {
        val end = e.now() + ms
        val g = rule.work { e.chats.sendPlace(other.id, Place(48.0, 16.0, 5f, until = end)).also { g -> until("it arrives") { other.e.dao.message(g) != null } } }
        rule.work { assertTrue(PlaceService.start(bench, g, end)) }
        rule.runOnUiThread { service = Robolectric.buildService(PlaceService::class.java, Intent(bench, PlaceService::class.java)).create().startCommand(0, 1).get() }
        waitFor("it listens") { shadowOf(places).getRequestLocationUpdateListeners().isNotEmpty() }
        return g
    }

    /** The phone moves; [after] seconds have passed on the clock nobody can set. */
    private fun here(lat: Double, after: Long = 20) {
        ShadowSystemClock.advanceBy(Duration.ofSeconds(after))
        val l = Location(LocationManager.GPS_PROVIDER).apply { latitude = lat; longitude = 16.0; accuracy = 5f; time = System.currentTimeMillis(); elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos() }
        rule.runOnUiThread { shadowOf(places).simulateLocation(l) }
        rule.waitForIdle()
    }
    private fun title() = notes.getNotification(Notifier.PLACE)?.extras?.getCharSequence("android.title")?.toString()
    private fun order(i: Intent?) { rule.runOnUiThread { service.onStartCommand(i, 0, 2) }; rule.waitForIdle() }
    private fun over() = shadowOf(service).isStoppedBySelf

    @Test fun aPhoneClockSetBackDoesNotStopThePositions() {
        val g = share()
        assertEquals("Sharing your location", title())
        here(48.1)
        waitFor("the first position is there") { read(other, g).lat == 48.1 }
        bench.phone.moved = -6 * 3_600_000L // the person sets the clock back six hours
        here(48.2)
        waitFor("the next one as well") { read(other, g).lat == 48.2 }
        assertFalse(over())
    }

    /** Who travels far over a map at one closeness: what lies behind is let go, what is in sight never. */
    @Test fun aMapKeepsOnlyWhatLiesAround() {
        val all = (0 until 400).map { Triple(16, 30_000 + it, 20_000) }
        fun at(i: Int) = (30_000 + i + 0.5) / (1 shl 16)
        val gone = app.relay.ui.passed(all, 16, at(395), 20_000.5 / (1 shl 16)).toSet()
        assertEquals("a quarter of a megabyte each", 80, all.size - gone.size)
        assertTrue("what is in sight stays", (all.takeLast(12)).none { it in gone })
        assertTrue("what lies far behind goes", all.take(300).all { it in gone })
        // The coarse square below the view stays, so that nothing turns white; finer ones are never drawn again.
        val below = Triple(14, (30_000 + 395) / 4, 5_000); val finer = Triple(18, (30_000 + 395) * 4, 80_000)
        app.relay.ui.passed(all + below + finer, 16, at(395), 20_000.5 / (1 shl 16)).let { assertTrue(below !in it); assertTrue(finer in it) }
        assertTrue("few are never touched", app.relay.ui.passed(all.take(100), 16, 0.0, 0.0).isEmpty())
        // The earth is round: just over the edge is near.
        assertTrue(Triple(16, 65_535, 20_000) !in app.relay.ui.passed(all + Triple(16, 65_535, 20_000), 16, 0.0, 20_000.5 / (1 shl 16)))
    }

    /** Without a connection the map says so instead of staying grey, and comes by itself. */
    @Test fun aMapThatCannotBeReachedSaysSoAndComesLater() {
        val before = app.relay.ui.Atlas.home
        val png = java.io.ByteArrayOutputStream().also { android.graphics.Bitmap.createBitmap(256, 256, android.graphics.Bitmap.Config.ARGB_8888).compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        var there = false
        val web = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { x -> if (there) { x.sendResponseHeaders(200, png.size.toLong()); x.responseBody.use { it.write(png) } } else { x.sendResponseHeaders(503, -1); x.close() } }
            start()
        }
        app.relay.ui.Atlas.home = "http://127.0.0.1:${web.address.port}"
        try {
            rule.runOnUiThread { rule.activity.nav!!.go(Page.PickPlace(other.id)) }
            rule.see("The map cannot be reached at the moment"); rule.shot("map-away")
            there = true; rule.mainClock.advanceTimeBy(11_000)
            waitFor("the map came by itself") { "The map cannot be reached" !in rule.words() }
        } finally { app.relay.ui.Atlas.home = before; web.stop(0) }
    }

    @Test fun stopWorksAlsoWhenTheMessageIsGone() {
        val g = share()
        rule.work { e.chats.delete(listOf(e.dao.message(g)!!), true) }
        order(Intent(bench, PlaceService::class.java).setAction("stop")) // the button in the notification
        waitFor("nothing is shared") { PlaceService.shares.value.isEmpty() && over() }
    }

    @Test fun aDeletedShareEndsWithTheNextPositionAndTheServiceWithIt() {
        val g = share()
        rule.work { e.chats.delete(listOf(e.dao.message(g)!!), true); until("gone there too") { other.e.dao.message(g)!!.deleted } }
        here(48.3)
        waitFor("no position is taken any more") { PlaceService.shares.value.isEmpty() && over() }
    }

    @Test fun stopInTheNotificationEndsItForBothSides() {
        val g = share()
        here(48.1)
        waitFor("a position is there") { read(other, g).lat == 48.1 }
        order(Intent(bench, PlaceService::class.java).setAction("stop"))
        waitFor("the other side sees the end") { read(other, g).until <= e.now() }
        assertTrue(over())
    }

    @Test fun aShareEndsByItselfWhenItsTimeIsOver() {
        share(3_000)
        waitFor("over") { PlaceService.shares.value.isEmpty() && over() }
    }

    /** Android ended the app and starts the service again, without a word about what was shared. */
    @Test fun aServiceStartedAgainKnowsWhatWasShared() {
        val g = share()
        PlaceService.shares.value = emptyMap()
        order(null)
        waitFor("it goes on") { g in PlaceService.shares.value }
        here(48.4)
        waitFor("with positions") { read(other, g).lat == 48.4 }
    }

    @Test fun locationSwitchedOffWhileSharingIsSaid() {
        share()
        rule.runOnUiThread { shadowOf(places).setLocationEnabled(false); shadowOf(places).setProviderEnabled(LocationManager.GPS_PROVIDER, false) }
        waitFor("said in the notification: ${title()}") { title() == "Your location is switched off" }
        rule.runOnUiThread { shadowOf(places).setLocationEnabled(true); shadowOf(places).setProviderEnabled(LocationManager.GPS_PROVIDER, true) }
        waitFor("and that it goes on: ${title()}") { title() == "Sharing your location" }
        assertFalse(over())
    }

    /** The way a person goes: "+", a place on the map, sent; and "+" opens the sheet once more. */
    @Test fun thePlusOpensAgainAfterAPlaceWasSent() {
        rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }
        for (n in 1..2) {
            rule.tap("Attach"); rule.see("Send something"); rule.tap("Location"); rule.see("Name it, like"); here(48.0 + n)
            rule.tap("Send this point"); rule.gone("Send this point"); rule.see("Chosen on the map")
            rule.tap("Attach"); rule.see("Send something"); rule.onAllNodes(hasContentDescription("Close sheet")).onLast().performTouchInput { click(Offset(centerX, 24f)) }; rule.gone("Send something") // above the sheet: on a small screen it covers the middle
        }
    }

    @Test fun aRefusedLocationLeadsToTheSettings() {
        shadowOf(bench).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        rule.runOnUiThread { rule.activity.nav!!.go(Page.PickPlace(other.id)) }
        rule.tap("Where I am")
        rule.waitUntil(10_000) { rule.waitForIdle(); shadowOf(rule.activity).lastRequestedPermission != null }
        val asked = shadowOf(rule.activity).lastRequestedPermission
        rule.runOnUiThread { rule.activity.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, IntArray(asked.requestedPermissions.size) { android.content.pm.PackageManager.PERMISSION_DENIED }) }
        rule.see("Android does not allow the app to know where you are.")
        rule.shot("place-refused")
        rule.tap("Open settings")
        assertEquals(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, shadowOf(bench).nextStartedActivity?.action)
    }

    @Test fun refusedNotificationsAreNamedBeforeSharing() {
        notes.setNotificationsEnabled(false)
        rule.runOnUiThread { rule.activity.nav!!.go(Page.PickPlace(other.id)) }
        rule.see("Notifications are off for this app.")
    }
}
