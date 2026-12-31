package app.relay

import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.Vibrator
import android.telecom.DisconnectCause
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.telecom.CallAttributesCompat
import androidx.core.telecom.CallControlResult
import androidx.core.telecom.CallControlScope
import androidx.core.telecom.CallException
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import app.relay.calls.Books
import app.relay.calls.Call
import app.relay.calls.CallService
import app.relay.calls.PhoneOutside
import app.relay.calls.Place
import app.relay.calls.Seat
import app.relay.calls.Stage
import app.relay.core.CallEnd
import app.relay.core.CallRow
import app.relay.core.Mention
import app.relay.core.Phone
import app.relay.core.Preview
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Page
import app.relay.work.BootReceiver
import app.relay.work.LinkService
import app.relay.work.Notifier
import app.relay.work.Voice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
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
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.util.DataSource
import java.lang.reflect.Proxy

/** The real phone around a call and around the messages, in its rare moments: a second call, a sound that is gone, silence, an app or a phone started again. */
@RunWith(RobolectricTestRunner::class)
class OutsideEdgesTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private val shade get() = bench.getSystemService(NotificationManager::class.java)
    private val audio get() = bench.getSystemService(AudioManager::class.java)
    @Suppress("DEPRECATION") private val shaker get() = shadowOf(bench.getSystemService(Vibrator::class.java))
    private lateinit var relay: Relay
    private lateinit var b: Phone

    @Before fun setUp() {
        relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        b = rule.work { relay.join("Host", "host_one") }
        rule.work { befriend(bench.phone, b) }
        rule.see("Chats")
    }
    @After fun tearDown() {
        bench.graph.calls.now.value = null; bench.graph.calls.waiting.value = null
        ShadowMediaPlayer.resetStaticState()
        b.close(); bench.phone.close(); relay.close()
    }

    private fun waitFor(what: String, ok: () -> Boolean) = try { rule.waitUntil(20_000) { rule.waitForIdle(); ok() } } catch (x: Throwable) {
        throw AssertionError("$what. Shown: ${shade.activeNotifications.map { "${it.tag} ${it.id}: " + said(it.notification) }}", x)
    }

    /** Every piece of text a notification carries, also inside its people and messages and in the content that the app draws. */
    private fun said(n: Notification): String {
        fun all(x: Any?): List<String> = when (x) {
            is CharSequence -> listOf(x.toString())
            is android.app.Person -> listOf(x.name.toString())
            is Bundle -> x.keySet().flatMap { all(@Suppress("DEPRECATION") x.get(it)) }
            is Array<*> -> x.flatMap(::all)
            is Iterable<*> -> x.flatMap(::all)
            else -> emptyList()
        }
        return (all(n.extras) + n.drawn(bench)).joinToString(" | ")
    }
    private fun shown(tag: String?, id: Int) = shade.activeNotifications.firstOrNull { it.tag == tag && it.id == id }?.notification
    private fun level(preview: Int, hidden: Boolean) = rule.work { e.save { it.copy(preview = preview) }; e.chats.change(b.id) { it.copy(locked = hidden) } }
    private fun call(id: String, stage: Stage, video: Boolean = false) = Call(id, b.id, false, false, b.id, "Host", null, e.now(), video).also { it.seats += Seat(b.id, "Host", null); it.stage = stage; if (stage == Stage.ON) it.seats[0].place = Place.ON }

    /** A second call rings softly inside the first: named as far as the level allows, never for a hidden chat, and never on a locked screen. */
    @Test fun aWaitingCallNamesNobodyOnALockedScreen() {
        val out = PhoneOutside(bench.graph)
        rule.work { bench.graph.code.set("2580") }
        for (hidden in listOf(false, true)) for (level in listOf(Preview.ALL, Preview.NAME, Preview.NOTHING)) {
            level(level, hidden)
            val second = call("second-$hidden-$level", Stage.ASKING)
            rule.runOnUiThread { bench.graph.calls.waiting.value = second; out.waiting(second) }
            waitFor("the second call, hidden $hidden, level $level") { shade.activeNotifications.any { "Calling while you are in a call" in said(it.notification) } }
            val n = shade.activeNotifications.first { "Calling while you are in a call" in said(it.notification) }.notification
            assertEquals("hidden $hidden, level $level: ${said(n)}", !hidden && level != Preview.NOTHING, "Host" in said(n))
            assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility)
            assertNotNull("a version for the locked screen", n.publicVersion)
            assertFalse("the locked screen: ${said(n.publicVersion)}", "Host" in said(n.publicVersion))
            rule.runOnUiThread { bench.graph.calls.waiting.value = null; out.waiting(null) }
            waitFor("gone with the call") { shade.activeNotifications.none { "Calling while you are in a call" in said(it.notification) } }
        }
    }

    /**
     * Android 12 and later refuse the look of a call (IllegalArgumentException) for a notification that neither belongs to a running service nor can fill
     * the screen: the note of a second call never appeared there, and could be answered only from the page of the first one.
     */
    @Test fun androidTakesTheNoteOfASecondCall() {
        val out = PhoneOutside(bench.graph); val second = call("taken", Stage.ASKING)
        rule.runOnUiThread { bench.graph.calls.waiting.value = second; out.waiting(second) }
        waitFor("the second call") { shade.activeNotifications.any { "Calling while you are in a call" in said(it.notification) } }
        val n = shade.activeNotifications.first { "Calling while you are in a call" in said(it.notification) }.notification
        for (x in listOf(n, n.publicVersion)) assertTrue("the look of a call needs a service or the way to a full page", x.extras.getString(Notification.EXTRA_TEMPLATE)?.contains("CallStyle") != true || x.fullScreenIntent != null || x.flags and Notification.FLAG_FOREGROUND_SERVICE != 0)
        assertEquals("quiet: it fills nothing while the first call runs", Notifier.ONGOING, n.channelId)
    }

    /** The page says "On hold" while an ordinary call of the phone goes before; the notification said "Call in progress", and its clock ran on. */
    @Test fun aHeldCallSaysSoOutsideTheApp() {
        val c = call("held", Stage.ON).also { it.answeredAt = System.currentTimeMillis() - 60_000 }
        val out = PhoneOutside(bench.graph)
        assertTrue("Call in progress" in said(rule.work { out.notification(c) }))
        rule.runOnUiThread { c.held = true }
        val n = rule.work { out.notification(c) }
        assertTrue(said(n), "On hold" in said(n)); assertFalse("no clock while it waits", n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        // the same when it waits at the other end
        rule.runOnUiThread { c.held = false; c.seats.forEach { it.held = true; it.device = 1; it.place = app.relay.calls.Place.ON } }
        assertTrue("there are others", c.rests); val there = rule.work { out.notification(c) }
        assertTrue(said(there), "On hold, on another call" in said(there)); assertFalse(there.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
    }

    /** Android wants the call's sign at once, before the app can ask its database: until then it names nobody. A hidden chat stays unnamed. */
    @Test fun theFirstSignOfACallNamesNobody() {
        rule.work { bench.graph.code.set("2580") }
        for (hidden in listOf(true, false)) {
            level(Preview.ALL, hidden)
            bench.graph.calls.now.value = call("now-$hidden", Stage.ON)
            val s = Robolectric.buildService(CallService::class.java).create()
            rule.runOnUiThread { s.startCommand(0, 1) }
            val first = shadowOf(s.get()).lastForegroundNotification
            assertNotNull("Android has its sign at once", first)
            assertFalse("the first one: ${said(first)}", "Host" in said(first))
            waitFor("the full one, hidden $hidden") { shown(null, Notifier.CALL)?.let { ("Host" in said(it)) == !hidden && "Call in progress" in said(it) } == true }
            assertFalse("the locked screen", "Host" in said(shown(null, Notifier.CALL)!!.publicVersion))
            assertFalse(shadowOf(s.get()).isStoppedBySelf)
            bench.graph.calls.now.value = null
            rule.runOnUiThread { s.startCommand(0, 2) }
            assertTrue("without a call the service ends by itself", shadowOf(s.get()).isStoppedBySelf)
            rule.runOnUiThread { s.destroy() }
        }
    }

    /** The app is open and somebody calls: Android's own sign came down over the page of the call and hid the name on it. */
    @Test fun theSignOfACallDoesNotLieOverItsPage() {
        val calls = bench.graph.calls; val out = PhoneOutside(bench.graph); val c = call("seen", Stage.ASKING)
        fun sign() = shown(null, Notifier.CALL)
        rule.runOnUiThread { bench.graph.visible.value = true; calls.now.value = c; out.announce(c) }
        rule.runOnUiThread { calls.watched = true }
        waitFor("quiet while the page is seen") { sign()?.channelId == Notifier.ONGOING }
        assertTrue("it can still be answered from the list", "Host" in said(sign()!!))
        rule.runOnUiThread { calls.watched = false }
        waitFor("the page is left, it still rings") { sign()?.channelId == Notifier.CALLS && sign()!!.fullScreenIntent != null }
        rule.runOnUiThread { calls.watched = true }
        waitFor("quiet again") { sign()?.channelId == Notifier.ONGOING }
        // the screen is switched off to have peace: nothing may light it again
        shadowOf(bench.getSystemService(android.os.PowerManager::class.java)).turnScreenOn(false)
        rule.runOnUiThread { calls.watched = false }; rule.work { delay(500) }
        assertEquals("still quiet", Notifier.ONGOING, sign()?.channelId)
        shadowOf(bench.getSystemService(android.os.PowerManager::class.java)).turnScreenOn(true); rule.runOnUiThread { calls.watched = true }
        // answered: this sign is not posted again
        shade.cancelAll(); rule.runOnUiThread { c.stage = Stage.ON; calls.watched = false }; rule.work { delay(500) }
        assertNull("no more ringing", sign())
        // another app is in front, or the page does not come: the sign is loud at once, or after a moment
        val other = call("unseen", Stage.ASKING)
        rule.runOnUiThread { bench.graph.visible.value = false; calls.now.value = other; out.announce(other) }
        waitFor("loud over another app") { sign()?.channelId == Notifier.CALLS }
        rule.runOnUiThread { calls.now.value = null }
    }

    @Test fun aMissedCallNamesNobodyWhereNothingMayBeSaid() {
        val out = PhoneOutside(bench.graph)
        rule.work { bench.graph.code.set("2580") }
        val tag = "m-${b.id}"
        fun missed(id: String, video: Boolean) = out.missed(CallRow(id, b.id, b.id, false, video, e.now(), end = CallEnd.MISSED), "Host")
        for (hidden in listOf(false, true)) for (level in listOf(Preview.ALL, Preview.NAME, Preview.NOTHING)) {
            level(level, hidden)
            missed("m-$hidden-$level", level == Preview.NAME)
            waitFor("the missed call, hidden $hidden, level $level") { shown(tag, Notifier.MESSAGE) != null }
            val n = shown(tag, Notifier.MESSAGE)!!
            assertTrue(said(n), (if (level == Preview.NAME) "Missed video call" else "Missed call") in said(n))
            assertEquals("hidden $hidden, level $level: ${said(n)}", !hidden && level != Preview.NOTHING, "Host" in said(n))
            if (n.visibility != Notification.VISIBILITY_PUBLIC) assertFalse("the locked screen", n.publicVersion?.let { "Host" in said(it) } == true)
            assertEquals("called back only where it is said who called", if (!hidden && level != Preview.NOTHING) listOf("Call back") else emptyList(), n.bigContentView.open(bench).presses())
            if (level == Preview.NAME && !hidden) {
                assertEquals("not on a locked screen", emptyList<String>(), n.publicVersion.bigContentView?.open(bench)?.presses().orEmpty())
                generateSequence { shadowOf(bench).nextStartedActivity }.toList()
                n.bigContentView.open(bench).press("Call back"); org.robolectric.shadows.ShadowLooper.idleMainLooper()
                val go = generateSequence { shadowOf(bench).nextStartedActivity }.firstNotNullOfOrNull { app.relay.calls.CallBack.from(bench, it) }
                assertEquals("rings the one who called, with a picture as they did", Door.Call(b.id, true), go)
            }
            shade.cancelAll()
        }
        // a muted person's call is not shouted about; the list of calls still has it
        level(Preview.ALL, false)
        rule.work { e.chats.change(b.id) { it.copy(mutedUntil = Long.MAX_VALUE) } }
        missed("muted", false); rule.work { delay(1_500) }
        assertNull("muted", shown(tag, Notifier.MESSAGE))
        rule.work { e.chats.change(b.id) { it.copy(mutedUntil = 0) }; e.save { it.copy(notify = false) } }
        missed("off", false); rule.work { delay(1_500) }
        assertNull("notifications are off", shown(tag, Notifier.MESSAGE))
    }

    /** The caller takes a message back, or the chat is hidden: neither makes a missed call unmissed. Opening the chat does, also when nothing in it was new. */
    @Test fun aMissedCallStandsUntilTheChatWasSeen() {
        val out = PhoneOutside(bench.graph); val tag = "m-${b.id}"
        val g = rule.work { b.e.chats.send(bench.phone.id, "At the gate") }
        waitFor("the message") { shown(b.id, Notifier.MESSAGE) != null }
        rule.work { e.chats.read(b.id) }; waitFor("it is read") { shown(b.id, Notifier.MESSAGE) == null }
        out.missed(CallRow("late", b.id, b.id, false, false, e.now(), end = CallEnd.MISSED), "Host")
        waitFor("the missed call") { shown(tag, Notifier.MESSAGE) != null }
        rule.work { b.e.chats.delete(listOf(b.e.dao.message(g)!!), true); until("it is taken back") { e.dao.message(g)?.deleted != false }; delay(1_500) }
        assertTrue("the missed call still stands, with its name", shown(tag, Notifier.MESSAGE)?.let { "Host" in said(it) } == true)
        rule.work { bench.graph.code.set("2580"); e.chats.change(b.id) { it.copy(locked = true) } }
        waitFor("hidden: it stands without the name") { shown(tag, Notifier.MESSAGE)?.let { "Host" !in said(it) && "Missed call" in said(it) } == true }
        rule.work { e.chats.read(b.id) }
        waitFor("the chat was seen") { shown(tag, Notifier.MESSAGE) == null }
    }

    /** What a ringing call plays: the chosen tone; the app's own voice when that one was deleted from the phone; nothing where the person wants silence. */
    @Test fun aCallIsHeardWhenItsToneIsGoneAndSilentWhereSilenceIsWanted() {
        val gone = Uri.parse("content://media/external/audio/media/404"); val there = Uri.parse("content://media/external/audio/media/7")
        val lost = setOf(DataSource.toDataSource(bench, gone), DataSource.toDataSource(bench, gone, null), DataSource.toDataSource(bench, gone, null, null))
        ShadowMediaPlayer.setMediaInfoProvider { d -> if (d in lost) null else ShadowMediaPlayer.MediaInfo(60_000, 0) }
        val made = java.util.concurrent.CopyOnWriteArrayList<MediaPlayer>()
        ShadowMediaPlayer.setCreateListener { p, _ -> made += p }
        fun playing() = made.filter { runCatching { it.isPlaying }.getOrDefault(false) }.map { shadowOf(it).sourceUri.toString() }
        shaker.setHasVibrator(true)
        val out = PhoneOutside(bench.graph)
        fun rings(tone: String, look: () -> Unit) {
            rule.work { e.save { it.copy(ringTone = tone) } }
            val c = call("rings-${made.size}-$tone", Stage.ASKING)
            rule.runOnUiThread { bench.graph.calls.now.value = c; out.incoming(c) }
            look()
            rule.runOnUiThread { c.stage = Stage.OVER; out.ended(c, CallEnd.MISSED); bench.graph.calls.now.value = null }
            assertEquals("quiet once it is over", emptyList<String>(), playing())
            assertFalse(shaker.isVibrating)
        }
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
        rings(there.toString()) { assertEquals("the chosen tone", listOf(there.toString()), playing()); assertTrue(shaker.isVibrating) }
        rings(gone.toString()) { assertEquals("the tone is gone: the app's own voice", 1, playing().size); assertTrue("${playing()}", playing().single().startsWith("android.resource://")) }
        rings(Voice.RAIN.key) { assertTrue("${playing()}", playing().single().endsWith("/r_rain")) }
        rings("silent") { assertEquals("no tone, but it shakes", emptyList<String>(), playing()); assertTrue(shaker.isVibrating) }
        audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE
        rings(there.toString()) { assertEquals("the phone only shakes", emptyList<String>(), playing()); assertTrue(shaker.isVibrating) }
        audio.ringerMode = AudioManager.RINGER_MODE_SILENT
        rings(there.toString()) { assertEquals("the phone is silent", emptyList<String>(), playing()); assertFalse(shaker.isVibrating) }
        // A wake-up of this person was not answered a moment ago, and a call was agreed to for that: then it rings like the alarm did.
        val wake = app.relay.core.WakeUp("w1", b.id, b.id, e.me.value!!.id, made = 1).copy(minute = 360, yes = app.relay.core.Yes.YES, here = true, state = app.relay.core.Woken.MISSED, stateAt = System.currentTimeMillis())
        rule.work { e.tx { put(wake); put(app.relay.core.Kv("wakeMore/w1", """{"call":true}""".encodeToByteArray())) } }
        rings(there.toString()) { rule.waitUntil(5_000) { rule.waitForIdle(); playing().size == 1 }; assertTrue(shaker.isVibrating) }
        rule.work { e.tx { put(wake.copy(stateAt = System.currentTimeMillis() - 31 * 60_000)) } }
        rings(there.toString()) { rule.work { delay(500) }; assertEquals("half an hour later it is silent again", emptyList<String>(), playing()) }
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
        shade.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        rings(there.toString()) { assertEquals("do not disturb", emptyList<String>(), playing()); assertFalse(shaker.isVibrating) }
        shade.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        rule.work { delay(1_000) } // the signs of the calls are still being drawn
    }

    /** An ordinary call of the phone rings or runs: this app knows, and rings softly instead (what follows from it: CallTest.duringAPhoneCallItRingsSoftly). */
    @Test fun anOrdinaryCallOfThePhoneIsNoticed() {
        val out = PhoneOutside(bench.graph)
        for ((mode, busy) in listOf(AudioManager.MODE_NORMAL to false, AudioManager.MODE_RINGTONE to true, AudioManager.MODE_IN_CALL to true, AudioManager.MODE_IN_COMMUNICATION to false)) {
            audio.mode = mode
            assertEquals("mode $mode", busy, out.sim)
        }
        audio.mode = AudioManager.MODE_NORMAL
    }

    /** Android's list of calls as a test plays it: [says] is its answer when it hears that both talk, and [over] ends its entry. */
    private inner class FakeBooks(private val says: (Int) -> CallControlResult) : Books {
        val asked = java.util.concurrent.CopyOnWriteArrayList<String>()
        @Volatile var ends: ((DisconnectCause) -> Unit)? = null
        /** Answered at a headset or in a car, and put on hold there; what Android says of the microphone. */
        @Volatile var answers: () -> Unit = {}
        @Volatile var halts: () -> Unit = {}
        val mutes = kotlinx.coroutines.flow.MutableSharedFlow<Boolean>(extraBufferCapacity = 8)
        private val gone = CompletableDeferred<Unit>()
        override suspend fun add(c: CallAttributesCompat, taken: suspend (Int) -> Unit, over: suspend (DisconnectCause) -> Unit, runs: suspend () -> Unit, rests: suspend () -> Unit, block: CallControlScope.() -> Unit) = coroutineScope {
            val here = coroutineContext
            answers = { launch { taken(CallAttributesCompat.CALL_TYPE_VIDEO_CALL) } }; halts = { launch { rests() } }
            ends = { why -> launch { over(why); gone.complete(Unit) } }
            block(Proxy.newProxyInstance(CallControlScope::class.java.classLoader, arrayOf(CallControlScope::class.java)) { _, m, _ ->
                when (m.name) {
                    "getCoroutineContext" -> here
                    "answer", "setActive" -> { asked += m.name; says(asked.size) }
                    "disconnect" -> { asked += m.name; gone.complete(Unit); CallControlResult.Success() }
                    "isMuted" -> mutes
                    "getAvailableEndpoints", "getCurrentCallEndpoint" -> emptyFlow<Any>()
                    else -> null
                }
            } as CallControlScope)
            gone.await()
            coroutineContext.cancelChildren()
        }
    }
    private fun registered(c: Call, books: FakeBooks): PhoneOutside {
        audio.mode = AudioManager.MODE_NORMAL
        val out = PhoneOutside(bench.graph, books)
        rule.runOnUiThread { bench.graph.calls.now.value = c; if (c.mine) out.outgoing(c) else out.incoming(c) }
        waitFor("Android has the call") { books.ends != null }
        return out
    }

    /**
     * Android ends its entry of a call by itself when its state did not change for five seconds: on a busy phone, and in newer versions of Android while it still
     * rings at the other end. Nobody hung up, so the call goes on, and the app looks after its sound itself. Whoever hangs up in a car or on a headset ends it.
     */
    @Test fun androidEndsItsOwnEntryAndTheCallGoesOn() {
        for (stage in listOf(Stage.CALLING, Stage.ON)) {
            val c = Call("mine-$stage", b.id, false, true, bench.phone.id, "Host", null, e.now(), false).also { it.seats += Seat(b.id, "Host", null); it.stage = stage }
            val books = FakeBooks { CallControlResult.Success() }; val out = registered(c, books)
            books.ends!!(DisconnectCause(DisconnectCause.ERROR, "state_timeout"))
            waitFor("$stage: its sound is the app's own now; ${audio.mode}, ${c.stage}") { audio.mode == AudioManager.MODE_IN_COMMUNICATION }
            assertEquals("the call is still there", stage, c.stage); assertTrue(bench.graph.calls.now.value === c)
            rule.runOnUiThread { out.ended(c, CallEnd.DONE); bench.graph.calls.now.value = null }
            assertEquals("the phone sounds as before", AudioManager.MODE_NORMAL, audio.mode)
        }
        val c = call("headset", Stage.ON); val books = FakeBooks { CallControlResult.Success() }; val out = registered(c, books)
        books.ends!!(DisconnectCause(DisconnectCause.LOCAL))
        waitFor("hung up on the headset") { c.stage == Stage.OVER }
        rule.runOnUiThread { out.ended(c, CallEnd.DONE); bench.graph.calls.now.value = null }
    }

    /** While it still rings here nothing of the sound changes: a phone in the mode of a call would ring in its earpiece. With the answer the call begins as always. */
    @Test fun androidForgetsACallThatRingsHere() {
        val c = call("rings", Stage.ASKING); val books = FakeBooks { CallControlResult.Success() }; val out = registered(c, books)
        books.ends!!(DisconnectCause(DisconnectCause.ERROR, "state_timeout")); rule.work { delay(1_000) }
        assertEquals("it rings on", Stage.ASKING, c.stage); assertEquals("loud", AudioManager.MODE_NORMAL, audio.mode)
        rule.runOnUiThread { c.stage = Stage.JOINING; out.answered(c) }
        waitFor("answered: the sound of a call") { audio.mode == AudioManager.MODE_IN_COMMUNICATION }
        rule.runOnUiThread { out.ended(c, CallEnd.DONE); bench.graph.calls.now.value = null }
    }

    /** A busy phone misses Android's own five seconds: it is told again that both talk. When it never takes it, its entry goes and the call stays. */
    @Test fun androidIsToldAgainThatBothTalk() {
        val late = CallControlResult.Error(CallException.ERROR_OPERATION_TIMED_OUT)
        for ((taken, name) in listOf(2 to "the second time", 99 to "never")) {
            val c = call("late-$taken", Stage.ASKING); val books = FakeBooks { n -> if (n < taken) late else CallControlResult.Success() }; val out = registered(c, books)
            rule.runOnUiThread { c.stage = Stage.JOINING; out.answered(c) }
            if (taken == 2) { waitFor("$name: ${books.asked}") { books.asked.size == 2 }; rule.work { delay(1_500) }; assertEquals(listOf("answer", "setActive"), books.asked.toList()); assertEquals("Android has it", AudioManager.MODE_NORMAL, audio.mode) }
            else { waitFor("$name: ${books.asked}") { audio.mode == AudioManager.MODE_IN_COMMUNICATION }; assertEquals("nothing half ringing stays with Android", "disconnect", books.asked.last()) }
            assertEquals("the call goes on", Stage.JOINING, c.stage)
            rule.runOnUiThread { out.ended(c, CallEnd.DONE); bench.graph.calls.now.value = null }
        }
    }

    /** Both ring each other at the same moment: one of the two calls gives way. Android's list keeps no entry of it that rings on for ever. */
    @Test fun aCallThatGivesWayLeavesAndroidsList() {
        val mine = Call("gives-way", b.id, false, true, bench.phone.id, "Host", null, e.now(), false).also { it.seats += Seat(b.id, "Host", null) }
        val all = java.util.concurrent.CopyOnWriteArrayList<FakeBooks>()
        val out = PhoneOutside(bench.graph) { c, taken, over, runs, rests, block -> val x = FakeBooks { CallControlResult.Success() }; all += x; x.add(c, taken, over, runs, rests, block) }
        rule.runOnUiThread { bench.graph.calls.now.value = mine; out.outgoing(mine) }
        waitFor("Android has the first") { all.size == 1 && all[0].ends != null }
        val theirs = call("theirs", Stage.ASKING)
        rule.runOnUiThread { bench.graph.calls.now.value = theirs; out.incoming(theirs) }
        waitFor("Android has the second") { all.size == 2 && all[1].ends != null }
        waitFor("the first is gone: ${all[0].asked}") { "disconnect" in all[0].asked }
        assertTrue("the second stays: ${all[1].asked}", "disconnect" !in all[1].asked)
        rule.runOnUiThread { out.ended(theirs, CallEnd.DONE); bench.graph.calls.now.value = null }
    }

    /** Too many people, or a screen Android does not hand over: the page says why nothing is shared, and the call goes on. */
    @Test fun sharingThatCannotBeginIsSaid() {
        val c = call("share", Stage.ON)
        bench.graph.calls.now.value = c
        rule.runOnUiThread { bench.graph.calls.share("a yes that Android took back") }
        assertEquals("Your screen cannot be shared at the moment", c.note)
        assertFalse(c.sharing)
        repeat(4) { n -> c.seats += Seat("guest-$n", "Guest $n", null).also { it.place = Place.ON; it.device = 1 } }
        rule.runOnUiThread { bench.graph.calls.share("yes") }
        assertEquals("Sharing works with up to 4 people, because somebody here has an older version of the app.", c.note)
        assertFalse(c.sharing)
        c.seats.forEach { it.can = 1 }
        repeat(4) { n -> c.seats += Seat("late-$n", "Guest $n", null).also { it.place = Place.ON; it.device = 1; it.can = 1 } }
        rule.runOnUiThread { bench.graph.calls.share("yes") }
        assertEquals("Sharing works with up to 8 people.", c.note)
        assertFalse(c.sharing)
        assertEquals(Stage.ON, c.stage)
    }

    /** The chat in sight needs no notification. Another page, or the app put away with the chat still open, does. */
    @Test fun theChatInSightShowsNoNotification() {
        fun says(words: String) = rule.work { b.e.chats.send(bench.phone.id, words); until(words) { e.dao.latest(b.id, 10).any { it.message.body == words } } }
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Talk(b.id)) }
        rule.waitUntil(20_000) { rule.waitForIdle(); e.open.value == b.id }
        says("In sight"); rule.see("In sight"); rule.work { delay(1_500) }
        assertNull("nothing for the chat in sight", shown(b.id, Notifier.MESSAGE))
        rule.runOnUiThread { rule.activity.nav!!.back() }
        rule.waitUntil(20_000) { rule.waitForIdle(); e.open.value == null }
        says("On another page")
        waitFor("shown on another page") { shown(b.id, Notifier.MESSAGE)?.let { "On another page" in said(it) } == true }
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Talk(b.id)) }
        waitFor("opened, so gone") { shown(b.id, Notifier.MESSAGE) == null }
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        waitFor("the app is put away") { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1)); !bench.graph.visible.value }
        says("Put away")
        waitFor("shown while the app is away") { shown(b.id, Notifier.MESSAGE)?.let { "Put away" in said(it) } == true }
    }

    /** A muted group stays silent until somebody names this person; the same for a group that may only speak up when they are named. */
    @Test fun aMutedGroupSpeaksUpOnlyWhenNamed() {
        val g = rule.work { b.e.chats.createGroup("Club", listOf(bench.phone.id)).also { g -> until("the group") { e.dao.chat(g) != null } } }
        fun says(words: String, named: Boolean) = rule.work {
            b.e.chats.send(g, words, mentions = if (named) listOf(Mention(bench.phone.id, 0, 11)) else emptyList())
            until(words) { e.dao.latest(g, 10).any { it.message.body == words } }
        }
        waitFor("the invitation's own notification may be there") { e.dao.chat(g) != null }
        fun quietThenNamed(why: String, n: Int) {
            rule.work { delay(1_000) }; shade.cancelAll()
            says("Plain words $n", false); rule.work { delay(1_500) }
            assertNull("$why: nothing for plain words", shown(g, Notifier.MESSAGE))
            says("@Local User come $n", true)
            waitFor("$why: named") { shown(g, Notifier.MESSAGE)?.let { "come $n" in said(it) } == true }
        }
        rule.work { e.chats.change(g) { it.copy(mutedUntil = Long.MAX_VALUE) } }
        quietThenNamed("muted", 1)
        rule.work { e.chats.change(g) { it.copy(mutedUntil = 0) }; e.save { it.copy(groupMentionsOnly = true) } }
        quietThenNamed("only when named", 2)
    }

    /** Android forgets every notification when the phone starts, and also when the app is updated. Both times the unread chats come back, quietly. */
    @Test fun unreadChatsAreShownAgainAfterARestartAndAfterAnUpdate() {
        rule.work { b.e.chats.send(bench.phone.id, "Still unread"); until("it arrives") { e.dao.latest(b.id, 10).any { it.message.body == "Still unread" } } }
        waitFor("shown") { shown(b.id, Notifier.MESSAGE) != null }
        fun began(action: String) { shade.cancelAll(); bench.sendBroadcast(Intent(bench, BootReceiver::class.java).setAction(action)) }
        for (action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) {
            began(action)
            waitFor("shown again after $action") { shown(b.id, Notifier.MESSAGE)?.let { "Still unread" in said(it) } == true }
        }
        assertTrue("the check every quarter of an hour is set up", WorkManager.getInstance(bench).getWorkInfosForUniqueWork(LinkService.CHECK).get().isNotEmpty())
        // a new time or time zone forgets nothing, so nothing is shown twice; a word that is not Android's does nothing at all
        for (action in listOf(Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, "somebody.else.SAYS")) {
            began(action); rule.work { delay(1_500) }
            assertNull(action, shown(b.id, Notifier.MESSAGE))
        }
    }

    /** Hidden: out of Android's share sheet and launcher at once, and a new message does not bring the chat back there. */
    @Test fun aHiddenChatLeavesTheShareSheet() {
        fun offered() = ShortcutManagerCompat.getShortcuts(bench, ShortcutManagerCompat.FLAG_MATCH_DYNAMIC or ShortcutManagerCompat.FLAG_MATCH_CACHED).any { it.id == b.id }
        rule.work { b.e.chats.send(bench.phone.id, "Hello"); until("it arrives") { e.dao.latest(b.id, 10).any { it.message.body == "Hello" } } }
        waitFor("offered") { offered() }
        rule.work { bench.graph.code.set("2580"); e.chats.change(b.id) { it.copy(locked = true) } }
        waitFor("hidden, so gone") { !offered() }
        waitFor("what stands there says neither who nor what") { shown(b.id, Notifier.MESSAGE)?.let { n -> said(n).let { "Host" !in it && "Hello" !in it } } != false }
        rule.work { b.e.chats.send(bench.phone.id, "Again"); until("it arrives") { e.dao.latest(b.id, 10).any { it.message.body == "Again" } }; delay(1_500) }
        assertFalse("a new message does not bring it back", offered())
        rule.work { e.chats.change(b.id) { it.copy(locked = false) } }
        waitFor("open again, offered again") { offered() }
    }

    private fun over(out: PhoneOutside, c: Call) = rule.runOnUiThread { out.ended(c, CallEnd.DONE); bench.graph.calls.now.value = null }

    /**
     * Android says "not muted" on its own as well, as when a headset is put on: that makes nobody heard who pressed "Mute" in the app. Its "muted" always
     * counts, also before the other one has answered, and only what came from there is lifted from there, never while the call is on hold.
     */
    @Test fun androidNeverLiftsTheMuteOfThePerson() {
        val calls = bench.graph.calls
        val c = call("mutes", Stage.ON).also { it.since = 1 }; val books = FakeBooks { CallControlResult.Success() }; val out = registered(c, books)
        waitFor("it listens") { books.mutes.subscriptionCount.value > 0 }
        fun says(muted: Boolean) { books.mutes.tryEmit(muted); rule.work { delay(200) } }
        rule.runOnUiThread { calls.mute(true) }
        says(false); assertTrue("muted by hand", c.muted)
        says(true); says(false); assertTrue("still by hand", c.muted)
        rule.runOnUiThread { calls.mute(false) }
        says(true); assertTrue("muted at the headset", c.muted)
        books.mutes.tryEmit(false); waitFor("and lifted there") { !c.muted }
        says(true); rule.runOnUiThread { calls.hold(true) }; says(false); rule.runOnUiThread { calls.hold(false) }
        assertTrue("a hold in between lifts nothing", c.muted)
        over(out, c)
        val early = call("early", Stage.CALLING); val more = FakeBooks { CallControlResult.Success() }; val o = registered(early, more)
        waitFor("it listens") { more.mutes.subscriptionCount.value > 0 }
        more.mutes.tryEmit(true); rule.work { delay(200) }
        assertTrue("muted at the headset while it still rang", early.muted)
        over(o, early)
    }

    /**
     * Muted at a headset, and then the headset is taken off or its battery is empty: Android forgets the "Mute" together with it and says "not muted". Nobody
     * pressed anything, so nobody is heard. Whoever presses at the device that muted is heard after a moment.
     */
    @Test fun aMuteAtTheHeadsetOutlivesTheHeadset() {
        val calls = bench.graph.calls; val ear = app.relay.calls.Route.Way("1", "Headset", app.relay.calls.Route.Kind.BLUETOOTH); val phone = app.relay.calls.Route.Way("2", "Phone", app.relay.calls.Route.Kind.EARPIECE)
        val c = call("outlives", Stage.ON).also { it.since = 1 }; val books = FakeBooks { CallControlResult.Success() }; val out = registered(c, books)
        waitFor("it listens") { books.mutes.subscriptionCount.value > 0 }
        calls.route.now.value = ear
        books.mutes.tryEmit(true); waitFor("muted at the headset") { c.muted }
        calls.route.now.value = phone; books.mutes.tryEmit(false); rule.work { delay(1_500) }
        assertTrue("the headset is gone, the mute is not", c.muted)
        books.mutes.tryEmit(true); rule.work { delay(200) }
        books.mutes.tryEmit(false); rule.work { delay(100) }; calls.route.now.value = ear; rule.work { delay(1_500) }
        assertTrue("the headset comes back in the same moment", c.muted)
        books.mutes.tryEmit(true); rule.work { delay(200) }; books.mutes.tryEmit(false)
        waitFor("pressed at the device that muted") { !c.muted }
        over(out, c); calls.route.now.value = null
    }

    /** Whoever answers at a headset, a watch or in a car does not see the page: they are heard, and not filmed. */
    @Test fun whoAnswersAtAHeadsetIsNotFilmed() {
        val c = call("headset-video", Stage.ASKING, true); val books = FakeBooks { CallControlResult.Success() }; val out = registered(c, books)
        books.answers()
        waitFor("answered") { c.stage != Stage.ASKING }
        assertFalse(c.camera)
        rule.runOnUiThread { bench.graph.calls.hangUp() }; over(out, c)
    }

    /** Android's answer to a call that is gone comes late: it answers no other, and puts no other on hold. */
    @Test fun aLateWordOfAndroidMeansNoOtherCall() {
        val c = call("gone", Stage.ASKING); val books = FakeBooks { CallControlResult.Success() }; val out = registered(c, books)
        val next = call("next", Stage.ASKING); rule.runOnUiThread { bench.graph.calls.now.value = next }
        books.answers(); books.halts(); rule.work { delay(300) }
        assertEquals(Stage.ASKING, next.stage); assertFalse(next.held)
        over(out, c)
    }

    /** "Mute" in the small window, pressed twice because the picture of the button came late, does not open the microphone again. */
    @Test fun muteInTheSmallWindowOnlyMutes() {
        val c = call("button", Stage.ON); rule.runOnUiThread { bench.graph.calls.now.value = c }
        val s = org.robolectric.Robolectric.buildService(CallService::class.java).create()
        for (n in 1..2) { s.get().onStartCommand(android.content.Intent(bench, CallService::class.java).setAction(CallService.MUTE), 0, n); assertTrue("press $n of Mute", c.muted) }
        for (n in 3..4) { s.get().onStartCommand(android.content.Intent(bench, CallService::class.java).setAction(CallService.UNMUTE), 0, n); assertFalse("press $n of Unmute", c.muted) }
        rule.runOnUiThread { bench.graph.calls.now.value = null }; s.destroy()
    }
}
