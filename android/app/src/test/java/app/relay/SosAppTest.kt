package app.relay

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.media.AudioManager
import android.os.Looper
import android.service.quicksettings.Tile
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Phone
import app.relay.core.Place
import app.relay.core.Relay
import app.relay.core.SendState
import app.relay.core.SosRun
import app.relay.core.Soses
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Page
import app.relay.work.Notifier
import app.relay.work.PlaceService
import app.relay.work.Sos
import app.relay.work.SosKey
import app.relay.work.SosReceiver
import app.relay.work.SosTile
import app.relay.work.SosWidget
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** The silent SOS as it is touched: setup, the ways in, ten seconds to take it back, what the others see, and "I am safe" (docs/audits/EDGES-SOS.md). */
@RunWith(RobolectricTestRunner::class)
class SosAppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private lateinit var b: Phone
    private val notes get() = app.getSystemService(NotificationManager::class.java)

    @Before fun setUp() {
        quietRig(); relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        b = rule.work { relay.join("Host", "host") }; rule.work { befriend(app.phone, b) }; rule.see("Chats")
    }
    @After fun tearDown() { PlaceService.await(app, false); PlaceService.shares.value = emptyMap(); runCatching { b.close() }; runCatching { relay.close() }; Sos.now.value = null; Sos.setup.value = null; Sos.pause = 20_000 }

    private fun go(p: Page) { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(p) }; rule.waitForIdle() }
    private fun note(tag: String) = notes.activeNotifications.firstOrNull { it.tag == tag }?.notification
    private fun title(tag: String) = note(tag)?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
    private fun run() = rule.work { e.sos.run() }
    private fun ready() { rule.work { e.sos.prepare { it.copy(people = listOf(b.id), words = "Please come", place = false) } }; rule.holds("the ways in know it") { Sos.ready } }
    private fun later() { app.phone.moved += Soses.WAIT + 500 }
    /** Host presses and it goes out. */
    private fun theirs(test: Boolean = false) = rule.work {
        b.e.sos.prepare { it.copy(people = listOf(app.phone.id)) }; b.e.sos.press(test); b.moved += Soses.WAIT + 500
        b.e.sos.due { Sos.words(app, it) }!!.also { until("it is here") { e.sos.heard(b.id) != null } }
    }
    private fun key(action: Int, repeat: Int = 0) { rule.runOnUiThread { rule.activity.dispatchKeyEvent(KeyEvent(0, 0, action, KeyEvent.KEYCODE_VOLUME_DOWN, repeat)) } }

    @Test fun itIsSetUpAndSaysWhatItCannotDo() {
        go(Page.Settings()); rule.tap("Silent SOS"); rule.see("Nobody yet"); rule.see("This does not replace the emergency number 112"); rule.shot("sos-1-setup")
        rule.tap("Choose people"); rule.tap("Host"); rule.tap("Add 1"); rule.see("Remove Host"); rule.write("Your words", "Please come"); rule.tap("Send my place")
        rule.holds("kept") { rule.work { e.sos.setup() }.let { it.people == listOf(b.id) && it.words == "Please come" && !it.place } }; rule.shot("sos-2-chosen")
        rule.see("Volume down, held for three seconds").performScrollTo(); rule.shot("sos-3-ways"); rule.see("After a restart, unlock the phone once").performScrollTo(); rule.shot("sos-4-limits")
        val x = rule.stumbles(); assertTrue(x.joinToString(), x.isEmpty())
    }

    @Test fun oneTouchOnTheWidgetSendsItAndSafeEndsIt() {
        ready(); app.sendBroadcast(Intent(app, SosReceiver::class.java).setAction(SosReceiver.PRESS)); rule.see("Take it back"); rule.shot("sos-5-seconds")
        val n = note(Sos.TAG)!!; assertEquals("Goes out in ten seconds", title(Sos.TAG)); assertEquals(Sos.OWN, n.channelId); assertEquals(NotificationManager.IMPORTANCE_LOW, notes.getNotificationChannel(Sos.OWN).importance); assertNull(notes.getNotificationChannel(Sos.OWN).sound)
        later(); rule.holds("it is there") { rule.work { b.e.sos.heard(app.phone.id) } != null }; rule.holds("a discreet word") { title(Sos.TAG) == "Sent" }; assertTrue("nothing names anybody", "Host" !in "${n.extras.getCharSequence(Notification.EXTRA_TITLE)} ${n.extras.getCharSequence(Notification.EXTRA_TEXT)}")
        go(Page.Sos()); rule.see("YOUR SOS"); rule.holds("it arrived") { rule.words().let { "Arrived" in it || "Seen" in it } }; rule.shot("sos-6-sent"); rule.tap("I am safe"); rule.see("Are you safe?"); rule.runOnUiThread { }
        rule.tap("Not yet"); assertTrue(run()!!.out); rule.work { Sos.safe(app) }; rule.holds("they know") { (rule.work { b.e.sos.heard(app.phone.id) }?.safe ?: 0L) > 0L }; rule.holds("the quiet note goes") { note(Sos.TAG) == null }
    }

    @Test fun takenBackNobodyHearsOfIt() {
        ready(); rule.work { Sos.press(app) }; rule.tap("Take it back"); rule.gone("Take it back"); assertNull(run()); later(); rule.waitForIdle(); assertTrue(b.text(app.phone.id).isEmpty())
    }

    @Test fun pressedTwiceItGoesOutOnce() {
        ready(); rule.work { Sos.press(app); Sos.press(app) }; rule.see("Take it back"); later(); rule.holds("sent") { run()?.out == true }; rule.work { Sos.press(app) }; rule.waitForIdle(); assertEquals(1, rule.work { e.tx { latest(b.id, 50) } }.count { it.message.mine })
    }

    @Test fun theVolumeKeyHeldForThreeSeconds() {
        ready(); val audio = app.getSystemService(AudioManager::class.java); val was = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        key(KeyEvent.ACTION_DOWN); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1_000)); key(KeyEvent.ACTION_UP); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(SosKey.HOLD)); assertNull("a short press sends nothing", run()); assertTrue(audio.getStreamVolume(AudioManager.STREAM_MUSIC) <= was)
        key(KeyEvent.ACTION_DOWN); key(KeyEvent.ACTION_DOWN, 1); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(SosKey.HOLD + 100)); rule.holds("held: it counts") { run()?.counts == true }; key(KeyEvent.ACTION_UP)
        rule.work { e.sos.takeBack(); e.sos.prepare { it.copy(volume = false) } }; rule.holds("switched off") { Sos.setup.value?.volume == false }; key(KeyEvent.ACTION_DOWN); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(SosKey.HOLD + 100)); key(KeyEvent.ACTION_UP); assertNull(run())
    }

    @Test fun theTileSendsAndNamesNobody() {
        ready(); val t = Robolectric.buildService(SosTile::class.java).create().get(); rule.runOnUiThread { t.onStartListening() }; assertEquals("Tap to send", t.qsTile.subtitle); assertEquals(Tile.STATE_INACTIVE, t.qsTile.state)
        rule.runOnUiThread { t.onClick() }; rule.holds("it counts") { Sos.now.value?.counts == true }; rule.runOnUiThread { t.onStartListening() }; assertEquals(Tile.STATE_ACTIVE, t.qsTile.state); assertEquals("Silent SOS, Goes out", t.qsTile.contentDescription)
    }

    @Test fun theWidgetSaysWhereItStands() {
        fun drawn() = SosWidget.views(app).apply(app, null)
        rule.holds("known") { Sos.setup.value != null }; assertEquals("Tap to set it up", drawn().findViewById<TextView>(R.id.sos_says).text.toString()); assertEquals(View.GONE, drawn().findViewById<View>(R.id.sos_back).visibility)
        ready(); assertEquals("Tap to send", drawn().findViewById<TextView>(R.id.sos_says).text.toString()); rule.work { Sos.press(app) }; rule.holds("it counts") { Sos.now.value?.counts == true }
        assertEquals(View.VISIBLE, drawn().findViewById<View>(R.id.sos_back).visibility); assertNotNull(AppWidgetManager.getInstance(app))
    }

    @Test fun nobodyChosenOpensTheSetup() { assertFalse(rule.work { Sos.press(app) }); rule.arrives(app.graph.notifier.intent("sos")); rule.see("Nobody yet") }

    @Test fun withoutANetworkItSaysThatItWaits() {
        ready(); relay.down(); rule.work { Sos.press(app) }; later(); rule.holds("not sent yet") { title(Sos.TAG) == "Not sent yet" }; go(Page.Sos()); rule.see("Not sent yet"); rule.shot("sos-7-waits")
        relay.up(); e.kick(); rule.holds("it goes out by itself", 40) { title(Sos.TAG) == "Sent" }; rule.holds("it is there") { rule.work { b.e.sos.heard(app.phone.id) } != null }
    }

    @Test fun thePlaceFollowsAndEndsWithSafe() {
        ready(); shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION); val places = app.getSystemService(LocationManager::class.java)
        shadowOf(places).setProviderEnabled(LocationManager.GPS_PROVIDER, true); shadowOf(places).setLastKnownLocation(LocationManager.GPS_PROVIDER, Location(LocationManager.GPS_PROVIDER).apply { latitude = 48.0; longitude = 16.0; accuracy = 9f; time = System.currentTimeMillis() })
        rule.work { e.sos.prepare { it.copy(place = true, live = 60) }; Sos.press(app) }; later(); rule.holds("the place is on its way") { run()?.places?.size == 1 }; val g = run()!!.places.getValue(b.id)
        rule.holds("live") { g in PlaceService.shares.value }; rule.holds("it is there") { b.e.dao.message(g) != null }
        rule.work { Sos.safe(app) }; rule.holds("it is no longer live") { PlaceService.shares.value.isEmpty() }
    }

    @Test fun withoutThePermissionTheWordsGoAlone() {
        ready(); rule.work { e.sos.prepare { it.copy(place = true) }; Sos.press(app) }; later(); rule.holds("sent") { title(Sos.TAG) == "Sent" }; go(Page.Sos()); rule.see("Without your place"); assertTrue(run()!!.places.isEmpty())
    }

    @Test fun afterAnSosThisPhoneStaysQuiet() {
        ready(); rule.work { Sos.press(app) }; later(); rule.holds("sent") { title(Sos.TAG) == "Sent" }; assertTrue(Sos.hushed(app)); rule.work { Sos.safe(app) }; rule.holds("and rings again when they are safe") { !Sos.hushed(app) }
    }

    @Test fun somebodyCallsForHelp() {
        theirs(); rule.holds("unmistakable") { title(Sos.tag(b.id)) == "SOS from Host" }; val n = note(Sos.tag(b.id))!!; assertEquals(Sos.CHANNEL, n.channelId); assertEquals(Notification.CATEGORY_ALARM, n.category); assertEquals(NotificationManager.IMPORTANCE_HIGH, notes.getNotificationChannel(Sos.CHANNEL).importance)
        assertEquals("on a locked phone without a name", "Somebody calls for help", n.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        rule.arrives(app.graph.notifier.intent("sos/${b.id}")); rule.see("Host calls for help"); rule.see("Call Host"); rule.see("Call 112"); rule.see("No place yet"); rule.shot("sos-8-theirs"); rule.holds("looked at, the note goes") { note(Sos.tag(b.id)) == null }
        rule.work { b.e.sos.prepare { it.copy(place = true) }; b.e.chats.sendPlace(app.phone.id, Place(48.0, 16.0, 12f)) }; rule.see("Where Host was"); rule.shot("sos-9-place")
        rule.work { b.e.sos.safe(Sos.SAFE) }; rule.see("Host is safe"); rule.shot("sos-10-safe"); val x = rule.stumbles(); assertTrue(x.joinToString(), x.isEmpty())
        go(Page.Talk(b.id)); rule.see("SOS: words, place, call"); rule.see("The SOS is over"); rule.shot("sos-11-chat")
    }

    @Test fun nobodyLookedAndItRingsAgain() {
        Sos.pause = 300; theirs(); rule.holds("there") { note(Sos.tag(b.id)) != null }; val first = note(Sos.tag(b.id))!!; rule.holds("given to Android once more, and not silently") { note(Sos.tag(b.id)).let { it != null && it !== first && it.flags and Notification.FLAG_ONLY_ALERT_ONCE == 0 } }
        rule.work { Sos.look(app, e, b.id) }; rule.holds("looked at") { note(Sos.tag(b.id)) == null }; Thread.sleep(700); rule.waitForIdle(); assertNull("it stays away", note(Sos.tag(b.id)))
    }

    @Test fun aTestSaysSoEverywhere() {
        theirs(test = true); rule.holds("said") { title(Sos.tag(b.id)) == "Test: SOS from Host" }; go(Page.SosSeen(b.id)); rule.see("Only a test. Host is not in danger."); assertTrue("Call 112" !in rule.words()); rule.shot("sos-12-test")
        ready(); go(Page.Sos()); rule.tap("Send a test"); rule.see("A TEST RUNS"); later(); rule.holds("sent as one") { rule.work { b.e.sos.heard(app.phone.id) }?.test == true }; assertFalse(Sos.hushed(app)); rule.tap("End the test"); rule.gone("A TEST RUNS"); assertEquals(SosRun.OVER, run()!!.step)
    }

    @Test fun mutedForOnePersonItComesLikeAnyMessage() {
        go(Page.Info(b.id)); rule.tap("SOS of Host"); rule.holds("muted") { rule.work { e.sos.muted(b.id) } }; go(Page.Settings()); theirs(); rule.holds("a message") { note(b.id)?.channelId?.startsWith(Notifier.MESSAGES) == true }; assertNull(note(Sos.tag(b.id)))
    }

    @Test fun aMutedChatIsHeardAllTheSame() { rule.work { e.chats.change(b.id) { it.copy(mutedUntil = Long.MAX_VALUE) } }; theirs(); rule.holds("heard") { title(Sos.tag(b.id)) == "SOS from Host" } }

    @Test fun aHiddenChatNamesNobody() {
        rule.work { e.chats.change(b.id) { it.copy(locked = true) } }; theirs(); rule.holds("heard without a name") { title(Sos.tag(b.id)) == "SOS from Your contact" }; note(Sos.tag(b.id))!!.extras.let { x -> assertTrue("Host" !in "${x.getCharSequence(Notification.EXTRA_TITLE)} ${x.getCharSequence(Notification.EXTRA_TEXT)}") }
    }

    @Test fun hiddenWhileTheSosStandsItStaysWithoutTheName() {
        theirs(); rule.holds("heard") { title(Sos.tag(b.id)) == "SOS from Host" }; rule.work { e.chats.change(b.id) { it.copy(locked = true) } }; rule.holds("it stays, nameless") { title(Sos.tag(b.id)) == "SOS from Your contact" }
    }

    @Test fun safeTakesTheNoteAway() {
        theirs(); rule.holds("heard") { title(Sos.tag(b.id)) == "SOS from Host" }; rule.work { b.e.sos.safe(Sos.SAFE) }; rule.holds("safe") { title(Sos.tag(b.id)) == "Host is safe" }; assertEquals(Notifier.QUIET, note(Sos.tag(b.id))!!.channelId)
    }

    @Test fun afterARestartItStandsThereAgain() {
        theirs(); rule.holds("heard") { note(Sos.tag(b.id)) != null }; notes.cancelAll(); rule.work { app.graph.notifier.restore(e) }; assertEquals("SOS from Host", title(Sos.tag(b.id)))
    }

    @Test fun somebodyBlockedIsNamedInTheSetup() { ready(); rule.work { e.chats.block(b.id, true) }; go(Page.Sos()); rule.see("Blocked or no longer connected. Nothing reaches them."); assertFalse(rule.work { Sos.press(app) }) }

    @Test @Config(qualifiers = "w320dp-h480dp-xhdpi", fontScale = 1.6f) fun aSmallPhoneWithLargeLetters() {
        ready(); go(Page.Sos()); rule.see("Send a test").performScrollTo(); rule.shot("sos-13-small"); theirs(); go(Page.SosSeen(b.id)); rule.see("Call 112").performScrollTo(); rule.shot("sos-14-small-theirs")
        rule.work { Sos.press(app) }; rule.see("Take it back"); rule.shot("sos-15-small-strip"); rule.work { e.tx { latest(b.id, 5) } }.let { all -> assertTrue(all.none { it.message.mine && it.message.state == SendState.FAILED }) }
    }
}
