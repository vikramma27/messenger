package app.relay

import android.app.Notification
import android.app.NotificationManager
import android.media.AudioManager
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.Call
import app.relay.calls.Route
import app.relay.calls.Seat
import app.relay.calls.Stage
import app.relay.core.FileKind
import app.relay.core.Kv
import app.relay.core.ListenBook
import app.relay.core.ListenEar
import app.relay.core.ListenLink
import app.relay.core.ListenLoop
import app.relay.core.Listens
import app.relay.core.MessageKind
import app.relay.core.Phone
import app.relay.core.Receipts
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.json
import app.relay.core.until
import app.relay.ui.OWN_FILES
import app.relay.ui.Page
import app.relay.ui.apartWords
import app.relay.ui.partnerWords
import app.relay.work.Hush
import app.relay.work.RoomVoice
import java.nio.channels.SeekableByteChannel
import kotlinx.coroutines.launch
import app.relay.core.b64
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A player without a loudspeaker, which runs by the clock of the computer. */
class FakeRoomVoice : RoomVoice {
    private var from = 0.0; private var since = 0.0; private var x = 1f
    var plays = false; var loud = 1f; var call = false; var released = false; var bytes = 0L; val seeks = ArrayList<Long>(); var broken = false
    private fun t() = System.nanoTime() / 1e6
    private fun exact() = if (plays) from + (t() - since) * x else from
    override fun open(source: () -> SeekableByteChannel) { source().use { bytes = it.size() } }
    override val ready get() = !broken
    override val failed get() = broken
    override val ended = false
    override val at get() = exact().toLong()
    override fun start() { if (!plays) { since = t(); plays = true } }
    override fun pause() { from = exact(); plays = false }
    override fun seek(to: Long) { seeks += to; from = to.toDouble(); since = t() }
    override fun speed(x: Float) { from = exact(); since = t(); this.x = x }
    override fun loud(x: Float) { loud = x }
    override fun way(call: Boolean) { this.call = call }
    override fun release() { released = true; plays = false }
}

/** The listening room as a person touches it: opening, the invitation, the strip, the page, calls, headphones, an older app, a hidden chat. */
@RunWith(RobolectricTestRunner::class)
class ListenAppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val graph get() = app.graph as BenchGraph
    private val room get() = graph.room
    private val voices get() = graph.roomVoices
    private lateinit var relay: Relay
    private lateinit var b: Phone
    private val notes get() = app.getSystemService(NotificationManager::class.java)

    @Before fun setUp() {
        quietRig(); relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        b = rule.work { relay.join("Host", "host") }; rule.work { befriend(app.phone, b) }; rule.see("Chats")
    }
    @After fun tearDown() { runCatching { b.close() }; runCatching { relay.close() } }

    private fun go(p: Page) { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(p) }; rule.waitForIdle() }
    private fun mine() = rule.work { e.listens.of(b.id) }
    private fun theirs() = rule.work { b.e.listens.of(app.phone.id) }
    private fun titles() = notes.activeNotifications.mapNotNull { it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() }
    private fun song(from: Phone, to: String, name: String = "Evening song.mp3", millis: Long = 200_000): String = rule.work {
        val f = from.e.media.prepare(FileKind.AUDIO, "audio/mpeg", name, 0, 0, millis, WAVE) { it.write(ByteArray(9_000) { i -> (i % 77).toByte() }) }
        from.e.chats.send(to, "", listOf(f)).also { g -> val other = if (from === b) app.phone else b; until("the message is there") { other.e.tx { files(g) }.size == 1 } } // music is not fetched by itself: the room does that
    }
    /** The other one has opened a room, and this phone is in it. */
    private fun together(): String { val g = song(b, app.phone.id); rule.work { b.e.listens.start(app.phone.id, g) }; go(Page.Listen(b.id)); rule.tap("Join"); rule.holds("both inside") { mine().partner != 0 && theirs().partner != 0 && room.now.value != null }; return g }
    private fun plays() { rule.tap("Play for both"); rule.holds("it plays") { voices.lastOrNull()?.plays == true } }
    private fun call(chat: String, stage: Stage = Stage.ON) = Call("call", chat, false, true, app.phone.id, "Host", null, e.now(), false).also { c -> c.stage = stage; c.seats += Seat(chat, "Host", null); rule.runOnUiThread { graph.calls.now.value = c } }

    @Test fun aRoomIsOpenedFromASongAndBothPressIt() {
        val g = song(app.phone, b.id); go(Page.Talk(b.id)); rule.see("Evening song").performTouchInput { longClick() }; rule.tap("Listen together")
        rule.see("Host is invited and not in the room yet"); assertEquals(g, mine().tracks.single().guid); assertFalse(mine().state.playing); rule.shot("room-1-opened")
        rule.work { b.e.listens.join(app.phone.id) }
        rule.see("Host is in the room"); plays(); assertTrue("the encrypted file is read", voices.last().bytes == 9_000L); rule.holds("there as well") { theirs().state.playing }
        rule.see("Pause for both"); rule.shot("room-2-plays"); rule.work { b.e.listens.pause(app.phone.id) }; rule.see("Play for both"); rule.holds("their pause counts here") { !voices.last().plays }
        rule.tap("To the beginning, or the song before"); rule.holds("at the beginning, on both") { theirs().state.place == 0L }; assertEquals("no line that a newer app is needed", 0, rule.work { b.e.dao.latest(app.phone.id, 50) }.count { it.message.kind == MessageKind.NEWER })
    }

    @Test fun anInvitationIsToldAndNothingPlaysBeforeJoining() {
        val g = song(b, app.phone.id); rule.work { b.e.listens.start(app.phone.id, g); b.e.listens.play(app.phone.id) }; rule.holds("told") { "Host invites you to listen together" in titles() }; assertTrue(voices.isEmpty())
        go(Page.Talk(b.id)); rule.see("Host invites you to listen together"); rule.shot("room-3-strip"); rule.tap("Look"); rule.see("Not now"); rule.shot("room-4-invited"); assertTrue(voices.isEmpty())
        rule.tap("Join"); rule.holds("then it plays, where the other one is") { voices.lastOrNull()?.plays == true }; rule.holds("the invitation is gone") { "Host invites you to listen together" !in titles() }
        go(Page.Talk(b.id)); rule.see("Listening room"); rule.tap("Pause for both"); rule.holds("paused on both") { !theirs().state.playing }; rule.shot("room-5-inside")
    }

    @Test fun notNowIsToldAndLeavingEndsTheSound() {
        val g = song(b, app.phone.id); rule.work { b.e.listens.start(app.phone.id, g) }; go(Page.Listen(b.id)); rule.tap("Not now"); rule.see("Choose music"); rule.holds("they know") { theirs().refused }
        rule.work { b.e.listens.invite(app.phone.id) }; rule.tap("Join"); rule.holds("inside") { theirs().partner != 0 }; plays(); val v = voices.last(); rule.tap("Leave the room"); rule.holds("silent") { v.released && room.now.value == null }
        rule.see("The room is still open"); rule.holds("the other one goes on") { theirs().let { it.inside && it.partner == 0 && it.state.playing } }; rule.shot("room-6-left")
    }

    @Test fun musicIsChosenFromTheChat() {
        song(b, app.phone.id, "First.mp3"); song(b, app.phone.id, "Second.mp3"); go(Page.Listen(b.id)); rule.see(OWN_FILES.take(40)); rule.shot("room-14-closed"); rule.tap("Choose music"); rule.see("FROM THIS CHAT"); rule.see("From this phone"); rule.shot("room-7-choose")
        rule.tap("First"); rule.holds("open") { mine().inside }; rule.tap("Add music"); rule.see("FROM THIS CHAT"); rule.tap("Second"); rule.holds("two tracks, on both") { mine().tracks.size == 2 && theirs().tracks.size == 2 }
        rule.work { b.e.listens.join(app.phone.id) }
        rule.tap("Next song"); rule.holds("the next one, on both") { theirs().state.track == mine().tracks[1].key }; rule.shot("room-8-two")
    }

    @Test fun headphonesPulledOutRestForBoth() {
        together(); plays(); rule.runOnUiThread { room.unplugged() }; assertEquals("silent at once", 0f, voices.last().loud); rule.holds("both rest") { !voices.last().plays && !theirs().state.playing }
    }

    @Test fun anotherSoundTakesItForAMomentOrForGood() {
        together(); plays(); rule.runOnUiThread { room.changed(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) }; rule.holds("silent here") { voices.last().loud == 0f && room.now.value!!.hush == Hush.OTHER }; assertTrue("it goes on for the other", theirs().state.playing)
        rule.runOnUiThread { room.changed(AudioManager.AUDIOFOCUS_GAIN) }; rule.holds("back, at the right place") { voices.last().loud > 0.9f && voices.last().plays }
        rule.runOnUiThread { room.changed(AudioManager.AUDIOFOCUS_LOSS) }; rule.holds("another app plays now: both rest") { !theirs().state.playing }
    }

    @Test fun besideACallItIsHeardOnlyThroughHeadphones() {
        together(); plays(); val v = voices.last(); val studio = graph.outside
        call(b.id); rule.holds("silent without headphones") { v.loud == 0f && room.now.value!!.hush == Hush.NO_HEADPHONES }; assertTrue("it goes on for both", mine().state.playing); rule.see("without headphones the microphone would hear the music"); rule.shot("room-9-call")
        rule.runOnUiThread { studio.route.now.value = Route.Way("1", "Speaker", Route.Kind.SPEAKER) }; Thread.sleep(300); rule.waitForIdle(); assertEquals("not over the loudspeaker", 0f, v.loud)
        rule.runOnUiThread { studio.route.now.value = Route.Way("2", "Lamp", Route.Kind.BLUETOOTH) }; rule.see("Do you hear this call through headphones?"); assertEquals("not before that is said", 0f, v.loud); rule.shot("room-10-headphones")
        rule.tap("Yes, these are headphones"); rule.holds("heard, a little lower, the way the call goes") { v.loud in 0.5f..0.7f && v.call }
        val c = graph.calls.now.value!!; rule.runOnUiThread { repeat(4) { c.seats[0].voice.add(1f) } }; rule.holds("lower while somebody speaks") { v.loud in 0.1f..0.2f }; rule.runOnUiThread { c.seats[0].voice.rest() }; rule.holds("and back") { v.loud > 0.5f }
        rule.runOnUiThread { room.unplugged() }; assertEquals("pulled out: silent at once", 0f, v.loud); assertTrue("and the call's music is not stopped for the other", mine().state.playing)
        rule.runOnUiThread { graph.calls.now.value = null }; rule.holds("after the call as before") { v.loud > 0.9f && !v.call }
    }

    @Test fun aCallWithSomebodyElseRestsIt() {
        val c = rule.work { relay.join("Guest", "guest").also { befriend(app.phone, it) } }
        try { together(); plays(); call(c.id); rule.holds("both rest") { !voices.last().plays && !theirs().state.playing }; rule.tap("Play for both"); Thread.sleep(300); assertFalse("not during the call", mine().state.playing); rule.runOnUiThread { graph.calls.now.value = null }; Thread.sleep(300); rule.waitForIdle(); assertFalse("and not by itself after it", mine().state.playing) } finally { c.close() }
    }

    @Test fun anOlderAppIsNamedAndNoRoomIsLeft() {
        val g = song(app.phone, b.id); go(Page.Listen(b.id)); rule.work { e.listens.start(b.id, g); until("answered") { e.listens.of(b.id).knows } }
        // As an older app answers: with a confirmation, and without the word that a new one says.
        rule.work { e.tx { put(Kv(Listens.KEY + b.id, json.encodeToString(ListenBook.serializer(), json.decodeFromString(ListenBook.serializer(), kv(Listens.KEY + b.id)!!.decodeToString()).copy(knows = false)).encodeToByteArray())) }; val i = e.listens.of(b.id).invite; b.e.whisper(listOf(app.phone.id), Receipts(false, listOf(i))) }
        rule.see("Host has an older version of the app"); rule.holds("nothing is open") { room.now.value == null }; rule.shot("room-11-older")
    }

    @Test fun aHiddenChatSaysNothingOutside() {
        val g = song(b, app.phone.id); rule.work { e.chats.change(b.id) { it.copy(locked = true) }; b.e.listens.start(app.phone.id, g) }; rule.holds("told without a name") { "Your contact invites you to listen together" in titles() }
        rule.work { e.listens.join(b.id); e.listens.play(b.id) }; rule.holds("plays") { voices.lastOrNull()?.plays == true }; rule.holds("neither name nor music, also not in the note of the file that came before") { titles().none { "Host" in it || "Evening" in it } }
    }

    @Test fun aDamagedFileIsNamedAndTheOtherOneGoesOn() {
        graph.roomBroken = true; together(); rule.see("This phone cannot play this file"); rule.tap("Play for both"); rule.holds("for the other it plays") { theirs().state.playing }; rule.shot("room-12-damaged")
    }

    @Test fun aBlockedPersonIsInNoRoom() { together(); plays(); val v = voices.last(); rule.work { e.chats.block(b.id, true) }; rule.holds("over") { v.released && mine().over } }

    @Test fun afterHoursItClosesByItself() {
        together(); rule.work { e.tx { put(Kv(Listens.KEY + b.id, json.encodeToString(ListenBook.serializer(), json.decodeFromString(ListenBook.serializer(), kv(Listens.KEY + b.id)!!.decodeToString()).copy(pressed = e.now() - Listens.IDLE)).encodeToByteArray())) } }; rule.holds("closed") { room.now.value == null && mine().over }
    }

    @Test @Config(qualifiers = "w320dp-h568dp-night", fontScale = 1.5f) fun onASmallPhoneWithLargeLettersEverythingIsReached() {
        together(); plays(); rule.shot("room-13-small"); assertEquals(emptyList<String>(), rule.stumbles()); rule.tap("Leave the room"); rule.see("The room is still open"); assertEquals(emptyList<String>(), rule.stumbles())
    }

    /** Both in a room with [many] songs, some way into the first. */
    private fun queued(many: Int): List<String> {
        val all = List(many) { song(app.phone, b.id, listOf("Evening song", "Rain on the roof", "Long road", "Harvest", "Lamp light")[it % 5] + ".mp3") }
        rule.work { e.listens.start(b.id, all[0]); until("invited") { b.e.listens.of(app.phone.id).open(b.e.now()) } }; go(Page.Listen(b.id)); rule.see("Host is invited")
        rule.work { b.e.listens.join(app.phone.id); until("in") { e.listens.of(b.id).partner != 0 }; all.drop(1).forEach { e.listens.start(b.id, it, turn = false) } }
        rule.holds("the queue is here") { theirs().tracks.size == many }; rule.work { e.listens.seek(b.id, 118_000) }; rule.holds("its place") { room.now.value?.at == 118_000L }; return all.map { "$it#0" }
    }
    private fun order() = theirs().tracks.map { it.key }

    @Test fun theQueueIsChangedByTouchAndTheOtherOneHasTheSame() {
        val k = queued(3); val g = song(b, app.phone.id, "From the other side.mp3"); rule.work { b.e.listens.start(app.phone.id, g, turn = false) }; rule.see("Host added it"); assertEquals(emptyList<String>(), rule.stumbles()); assertEquals(emptyList<String>(), rule.crooked())
        rule.tap("Change From the other side"); rule.tap("Play it next"); rule.holds("moved, on both") { order() == listOf(k[0], "$g#0", k[1], k[2]) }
        rule.tap("Change Long road"); rule.tap("Move up"); rule.holds("one up") { order() == listOf(k[0], "$g#0", k[2], k[1]) }; rule.tap("Change Rain on the roof"); rule.tap("Take it out"); rule.holds("out") { order() == listOf(k[0], "$g#0", k[2]) }
        rule.tap("Repeat"); rule.see("Repeats all"); rule.holds("there, too") { theirs().state.loop == ListenLoop.ALL }; rule.shot("room-15-queue"); rule.tap("Repeats all"); rule.see("Repeats this song"); rule.tap("Repeats this song"); rule.holds("off again") { theirs().state.loop == ListenLoop.NONE }
        rule.tap("Long road"); rule.holds("it plays") { theirs().state.let { it.track == k[2] && it.playing } }
    }
    @Test fun aSongIsPulledToAnotherPlace() {
        val k = queued(3); rule.see("Rain on the roof").performScrollTo().performTouchInput { down(center); advanceEventTime(900); moveBy(androidx.compose.ui.geometry.Offset(0f, 20f)); repeat(4) { moveBy(androidx.compose.ui.geometry.Offset(0f, height * 0.9f)); advanceEventTime(30) }; up() }
        rule.holds("lower now, on both") { order().indexOf(k[1]) == 2 && mine().tracks.map { it.key } == order() }
    }
    @Test fun signsFlyOnBothPhonesAndTooManyAreSaid() {
        queued(1); plays(); val seen = java.util.Collections.synchronizedList(ArrayList<Int>()); val job = graph.scope.launch { b.e.listens.flights.collect { if (!it.mine) seen += it.cry.kind } }
        rule.tap("Heart"); rule.holds("there") { 1 in seen }; rule.work { b.e.listens.cry(app.phone.id, 2) }; rule.see("Host: Spark"); rule.shot("room-16-signs")
        rule.tap("Say"); rule.see("They fly over the picture"); rule.shot("room-17-words"); rule.tap("This part!"); rule.holds("words, too") { 0 in seen }; repeat(9) { rule.tap("Dance") }; rule.see("A little slower"); job.cancel()
    }
    /** The page can be open before the name is known, and a name can change while it is open. */
    @Test fun aSignIsSaidWithTheNameOfNow() {
        queued(1); plays(); rule.work { e.tx { put(contact(b.id)!!.copy(alias = "Guest")) } }; rule.see("Guest is in the room")
        rule.work { b.e.listens.cry(app.phone.id, 2) }; rule.see("Guest: Spark")
    }
    @Test fun theLargePictureIsLeftAgain() {
        queued(2); plays(); rule.tap("Large picture"); rule.see("Small picture"); rule.see("Pause for both"); rule.shot("room-18-large"); assertEquals(emptyList<String>(), rule.stumbles()); rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.see("Leave the room")
    }
    @Test @Config(qualifiers = "w640dp-h340dp-land-night") fun lyingDownAtNight() { queued(3); plays(); rule.see("Queue".uppercase()); rule.shot("room-19-lying"); rule.tap("Large picture"); rule.see("Small picture"); rule.see("Pause for both"); rule.shot("room-20-lying-large"); assertEquals(emptyList<String>(), rule.stumbles()) }
    @Test @Config(qualifiers = "w900dp-h1200dp") fun onATablet() { queued(5); plays(); rule.see("Leave the room"); rule.shot("room-21-tablet"); assertEquals(emptyList<String>(), rule.stumbles()) }
    @Test @Config(qualifiers = "w320dp-h568dp", fontScale = 2f) fun withLettersTwiceAsLarge() { queued(2); rule.see("Add music"); rule.shot("room-22-letters"); assertEquals(emptyList<String>(), rule.stumbles()); rule.tap("Large picture"); rule.see("Small picture"); rule.shot("room-23-letters-large"); assertEquals(emptyList<String>(), rule.stumbles()) }
    @Test @Config(qualifiers = "night") fun withLessMovementNothingRuns() { rule.work { e.save { it.copy(reduceMotion = true) } }; queued(2); plays(); rule.work { b.e.listens.cry(app.phone.id, 5) }; rule.see("Host: Tear"); rule.shot("room-24-still-night") }
    @Test fun theQueueOfLastTimeIsOffered() {
        queued(2); rule.work { b.e.listens.leave(app.phone.id); until("alone") { e.listens.of(b.id).partner == 0 } }; rule.tap("Leave the room"); rule.see("Go on with last time: 2 songs"); rule.shot("room-25-again"); rule.tap("Go on with last time: 2 songs"); rule.see("Host is invited and not in the room yet"); assertEquals(2, mine().tracks.size)
    }
    @Test fun anOlderAppIsToldOfInTheRoom() {
        queued(1); rule.work { b.close(); e.tx { val k = Listens.KEY + b.id; put(Kv(k, json.encodeToString(ListenBook.serializer(), json.decodeFromString(ListenBook.serializer(), kv(k)!!.decodeToString()).copy(wise = false)).encodeToByteArray())) } }
        rule.see("It hears one song after the other"); assertFalse("no signs for it", "Heart" in rule.words()); rule.shot("room-26-older-inside")
    }

    @Test fun theDistanceIsSaidHonestly() {
        assertTrue("still being measured" in apartWords(null, ListenLink(off = 3))); val l = ListenLink(off = -12).with(ListenLink.Trip(1, 80, 500)); val w = apartWords(20, l)
        assertTrue(w, "About 32 ms apart" in w && "within ${l.sure} ms" in w && "cannot be measured" in w); assertNotNull(l.sure)
        val x = ListenBook("r", partner = 1); assertTrue("does not answer" in partnerWords(x, ListenLink(heard = 1), "Host", 200_000)); assertTrue("on its way" in partnerWords(x, ListenLink(ear = ListenEar.COMING), "Host", 1)); assertTrue("cannot play" in partnerWords(x, ListenLink(ear = ListenEar.BROKEN), "Host", 1))
        assertTrue("does not want" in partnerWords(ListenBook("r", refused = true), ListenLink(), "Host", 1)); assertTrue("No answer from their phone yet" in partnerWords(ListenBook("r"), ListenLink(), "Host", 1))
    }
}

/** How loud a song is where, as the app stores it: quiet, then it rises and falls. */
private val WAVE = ByteArray(96) { (46 + 40 * kotlin.math.sin(it * 0.31) * kotlin.math.sin(it * 0.07)).toInt().toByte() }.b64()
