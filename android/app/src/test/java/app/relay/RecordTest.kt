package app.relay

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.Calls
import app.relay.calls.Place
import app.relay.calls.Stage
import app.relay.core.Phone
import app.relay.core.Recorded
import app.relay.core.Recording
import app.relay.core.RecordingState
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.record.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/** Calls between two phones of the bench, recorded by one of them. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class RecordTest {
    private lateinit var relay: Relay
    private lateinit var a: CallTest.Side
    private lateinit var b: CallTest.Side

    private fun tick(real: Long, moved: Long = real) { Thread.sleep(real); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(moved)) }
    private fun <T> work(block: suspend CoroutineScope.() -> T): T {
        val x = CoroutineScope(Dispatchers.IO).async(block = block); val end = System.currentTimeMillis() + 60_000
        while (!x.isCompleted) { tick(5); check(System.currentTimeMillis() < end) { "work takes too long" } }
        return runBlocking { x.await() }
    }
    private fun wait(what: String, seconds: Int = 20, ok: () -> Boolean) { val end = System.currentTimeMillis() + seconds * 1000; while (!ok()) { tick(5); check(System.currentTimeMillis() < end) { "timed out: $what; A ${a.call?.stage} '${a.call?.note}', B ${b.call?.stage}" } } }

    @Before fun setUp() { Air.down = false; Air.slow = 0; Air.wires.clear(); relay = Relay(); a = CallTest.Side(work { relay.join("Host", "host_one") }); b = CallTest.Side(work { relay.join("Guest", "guest_one") }); work { befriend(a.phone, b.phone) } }
    @After fun tearDown() { a.phone.close(); b.phone.close(); relay.close() }

    private fun set(change: (app.relay.core.Settings) -> app.relay.core.Settings) = work { a.phone.e.save { change(it.copy(recordTold = true)) } }
    private fun connect(video: Boolean = false) {
        a.graph.scope.launch { a.calls.ring(b.phone.id, video) }
        wait("ringing") { b.call?.stage == Stage.ASKING }; b.calls.answer(video)
        wait("both hear each other") { a.call?.stage == Stage.ON && b.call?.stage == Stage.ON }
    }
    private val tape get() = a.graph.tape
    private fun rows(): List<Recording> = work { a.phone.e.tx { recordings() } }
    private fun tone(hz: Double) = ByteArray(960).also { x -> for (i in 0 until 480) { val v = (sin(2 * PI * hz * i / 48000) * 9000).toInt(); x[i * 2] = v.toByte(); x[i * 2 + 1] = (v shr 8).toByte() } }
    /** Both talk for so long in real time, as WebRTC would bring it. */
    private fun talk(ms: Int, me: Boolean = true, they: Boolean = true) { val begin = System.nanoTime(); for (i in 1..ms / 10) { if (me) a.studio.tap(tone(400.0), 48_000, 1); if (they) a.studio.wires.last().sound(tone(800.0)); while (System.nanoTime() - begin < i * 10_000_000L) tick(1) } }
    private fun started() = wait("the recording begins") { tape.now.value != null }
    private fun hangUp() { a.calls.hangUp(); wait("the recording is closed") { rows().all { it.state == RecordingState.DONE } } }
    /** The loudness of every block of what was recorded, as the stand-in for the encoder writes it. */
    private fun loud(r: Recording): List<Int> = tape.open(r)!!.let { x -> x.pieces.flatMap { p -> val b = java.nio.ByteBuffer.wrap(x.body(p)); List(p.sounds.size) { b.getShort().toInt().also { b.getShort() } } }.also { x.close() } }

    @Test fun offAsDelivered() { connect(); talk(500); assertNull(tape.now.value); hangUp(); assertEquals(0, rows().size); assertFalse(a.graph.reels.dir.exists()) }

    @Test fun everyCallIsRecordedByItself() {
        set { it.copy(recordVoice = Recorded.EVERY) }
        connect(); started(); talk(3_000); hangUp()
        val r = rows().single()
        assertEquals("Guest", r.title); assertTrue("${r.millis} ms", r.millis in 2_500..6_000); assertEquals(listOf("me", b.phone.id), r.who.map { it.id }); assertTrue(r.bytes > 0); assertFalse(r.torn)
        val l = loud(r); assertTrue("nothing is heard: $l", l.count { it > 5_000 } > 90)
        assertEquals(listOf(r.file), a.graph.reels.dir.list()!!.toList()); assertFalse("Guest" in r.file)
        val raw = File(r.uri).readBytes().toString(Charsets.ISO_8859_1); assertFalse("Guest" in raw || b.phone.id in raw)
    }

    @Test fun onlyTheChosenPerson() {
        set { it.copy(recordVoice = Recorded.CHOSEN) }; connect(); talk(300); assertNull(tape.now.value); a.calls.hangUp(); wait("over") { a.call == null }
        set { it.recording(b.phone.id, false, true) }; connect(); started(); talk(500); hangUp(); assertEquals(1, rows().size)
    }

    @Test fun neverForThisPersonCounts() { set { it.copy(recordVoice = Recorded.EVERY).recording(b.phone.id, false, false) }; connect(); talk(500); assertNull(tape.now.value) }

    @Test fun theKeyInTheCallStartsAndStops() {
        connect(); talk(200); tape.hand(a.call!!, true); started(); talk(1_000); tape.hand(a.call!!, false); wait("closed") { rows().singleOrNull()?.state == RecordingState.DONE }
        assertNull(tape.now.value); talk(300); assertNull(tape.now.value); assertEquals(Stage.ON, a.call!!.stage)
        tape.hand(a.call!!, true); started(); talk(500); hangUp(); assertEquals(2, rows().size)
    }

    @Test fun stoppedByHandItStaysStopped() { set { it.copy(recordVoice = Recorded.EVERY) }; connect(); started(); talk(500); tape.hand(a.call!!, false); talk(500); a.calls.mute(true); a.calls.mute(false); tick(10, 9_000); assertNull(tape.now.value) }

    @Test fun mutedIsSilent() {
        set { it.copy(recordVoice = Recorded.EVERY) }; connect(); started(); talk(800, they = false); a.calls.mute(true); talk(1_500, they = false); hangUp()
        val l = loud(rows().single()); assertTrue("$l", l.count { it > 3_000 } in 25..50)
    }

    /** Nothing about it leaves the phone: the other side hears the same signals as in a call that is not recorded. */
    @Test fun theOthersAreToldNothing() {
        set { it.copy(recordVoice = Recorded.EVERY) }; connect(); started(); talk(300)
        val got = java.util.concurrent.CopyOnWriteArrayList<String>(); val ear = CoroutineScope(Dispatchers.IO).launch { b.phone.e.events.collect { got += it.toString() } }
        talk(300); tape.hand(a.call!!, false); talk(300); tape.hand(a.call!!, true); started(); talk(500); ear.cancel()
        assertEquals("starting or stopping sent something", emptyList<String>(), got.toList())
    }

    @Test fun onHoldItRests() {
        set { it.copy(recordVoice = Recorded.EVERY) }; connect(); started(); talk(600); a.calls.hold(true); assertTrue(tape.now.value!!.resting); talk(1_500); a.calls.hold(false); assertFalse(tape.now.value!!.resting); talk(600); hangUp()
        val r = rows().single(); assertTrue("${r.millis}", r.millis < 2_300); val x = tape.open(r)!!; assertEquals(1, x.meta!!.rests.size); x.close()
    }

    @Test fun aFullPhoneSaysSoAndTheCallGoesOn() {
        a.graph.reels.room = 400_000_000; set { it.copy(recordVoice = Recorded.EVERY) }; connect(); wait("it is said") { a.call!!.note.startsWith("Not recorded") }; assertEquals(0, rows().size); assertEquals(Stage.ON, a.call!!.stage)
    }

    @Test fun fullWhileItRunsItIsClosedAndTheCallGoesOn() {
        set { it.copy(recordVoice = Recorded.EVERY) }; connect(); started(); talk(1_200); a.graph.reels.room = 100_000_000; talk(2_500)
        wait("closed") { tape.now.value == null && rows().single().state == RecordingState.DONE }; assertEquals(Stage.ON, a.call!!.stage); assertTrue(a.call!!.note.startsWith("The recording was closed")); assertTrue(rows().single().millis > 1_000)
    }

    /** The app is ended in the middle: another start of the app finds the file and closes it. */
    @Test fun endedInTheMiddleItIsClosedAtTheNextStart() {
        set { it.copy(recordVoice = Recorded.EVERY) }; connect(); started(); talk(3_200)
        val r = rows().single(); assertEquals(RecordingState.RUNNING, r.state)
        val copy = File(a.graph.reels.dir, "copy").also { File(r.uri).copyTo(it) }; hangUp(); copy.copyTo(File(r.uri), true); copy.delete() // the file as it was at that moment
        work { a.phone.e.tx { put(r) } }
        val next = Tape(a.graph, a.graph.reels, ::PlainCoder); work { next.closeOpen(a.phone.e) }
        val x = rows().single(); assertEquals(RecordingState.DONE, x.state); assertTrue(x.torn); assertTrue("${x.millis}", x.millis > 1_800); assertTrue(loud(x).any { it > 5_000 })
    }

    /** The list is empty after a new installation. The recovery key finds everything again: who, when, name, note, star. */
    @Test fun aNewInstallationFindsThemAgain() {
        val key = work { a.phone.e.account.newRecoveryKey().also { a.phone.e.account.setRecoveryKey(it) } }
        set { it.copy(recordVoice = Recorded.EVERY) }; connect(); started(); talk(1_500); hangUp()
        val r = rows().single(); work { tape.change(r.id) { it.copy(name = "Plans", note = "Friday", star = true) } }
        val before = rows().single(); work { a.phone.e.tx { dropRecording(r.id) } }
        val next = Tape(a.graph, a.graph.reels, ::PlainCoder)
        assertEquals(1, work { next.find(a.graph.reels.dir.path, "0".repeat(30)) }.shut); assertEquals(0, rows().size)
        assertEquals(1, work { next.find(a.graph.reels.dir.path, key) }.new)
        assertEquals(before.copy(heard = 0), rows().single().copy(bytes = before.bytes)); assertEquals(0, work { next.find(a.graph.reels.dir.path, key) }.new)
    }

    @Test fun aRecoveryKeyMadeLaterOpensOlderOnes() {
        set { it.copy(recordVoice = Recorded.EVERY) }; connect(); started(); talk(700); hangUp(); assertEquals("", rows().single().sealedFor)
        val key = work { a.phone.e.account.newRecoveryKey().also { a.phone.e.account.setRecoveryKey(it) } }; work { tape.reseal(a.phone.e) }
        val r = rows().single(); assertEquals(Tape.mark(key), r.sealedFor); a.graph.reels.open(r.uri).use { assertArrayEquals(r.key, Reel.keyOf(it, key)) }
    }

    @Test fun oldOnesGoAndStarredOnesStay() {
        set { it.copy(recordVoice = Recorded.EVERY) }; connect(); started(); talk(500); hangUp(); wait("over") { a.call == null }; connect(); started(); talk(500); hangUp()
        val (x, y) = rows(); work { a.phone.e.tx { put(x.copy(startedAt = 0, star = true)); put(y.copy(startedAt = 0)) } }
        work { tape.clear() }; assertEquals(2, rows().size)
        set { it.copy(recordKeep = 30) }; work { tape.clear() }
        assertEquals(listOf(x.id), rows().map { it.id }); assertFalse(File(y.uri).exists()); assertTrue(File(x.uri).exists())
    }

    @Test fun aCallThatEndsAtOnceLeavesNothingHalf() {
        set { it.copy(recordVoice = Recorded.EVERY) }; connect(); a.calls.hangUp(); wait("over") { a.call == null }; tick(50, 3_000); wait("nothing is left open") { tape.now.value == null && rows().none { it.state == RecordingState.RUNNING } }
        assertEquals("a file without a line, or a line without a file", rows().map { it.file }.sorted(), a.graph.reels.dir.list().orEmpty().sorted())
    }

    @Test fun twoCallsAreTwoRecordings() {
        set { it.copy(recordVoice = Recorded.EVERY) }; repeat(2) { connect(); started(); talk(700); hangUp(); wait("over") { a.call == null }; tick(20, 1_500) }
        val r = rows(); assertEquals(2, r.size); assertEquals(2, r.map { it.file }.toSet().size); assertEquals("each file has a key of its own", 2, r.map { it.secret }.toSet().size)
    }

    @Test fun thePhoneOfTheOtherKeepsNothing() { set { it.copy(recordVoice = Recorded.EVERY) }; connect(); started(); talk(500); hangUp(); assertEquals(0, work { b.phone.e.tx { recordings() } }.size); assertFalse(b.graph.reels.dir.exists()) }

    @Test fun itGoesOnWhereItWasLeftAndStopsForACall() {
        set { it.copy(recordVoice = Recorded.EVERY) }; connect(); started(); talk(700); hangUp(); wait("over") { a.call == null }
        val r = rows().single().copy(millis = 60_000, heard = 20_000); work { a.phone.e.tx { put(r) } }; var said: String? = "?"; val l = tape.listen
        a.graph.scope.launch { said = l.open(r) }; wait("it is open") { said == null }; val p = l.now.value!!.play as ReelPlayback; assertEquals(20_000L, p.at)
        p.play(); tick(20, 300); assertTrue(p.playing); set { it.copy(recordVoice = Recorded.NEVER) }; connect(); wait("nothing is played over a call") { !p.playing }
        a.calls.hangUp(); p.to(33_000); l.close(); wait("the place is kept") { rows().single().heard == 33_000L }; assertTrue(p.released)
    }

    @Test fun ofTwoOpenedAtOnceTheLastOneCounts() {
        set { it.copy(recordVoice = Recorded.EVERY) }; repeat(2) { connect(); started(); talk(500); hangUp(); wait("over") { a.call == null }; tick(20, 1_500) }
        val (x, y) = rows(); val l = tape.listen; val said = arrayOf<String?>("?", "?")
        a.graph.scope.launch { said[0] = l.open(x) }; a.graph.scope.launch { said[1] = l.open(y) }
        wait("both have answered") { said.none { it == "?" } }; assertEquals(y.id, l.now.value!!.r.id)
        assertEquals("a player is left over that nobody can reach", 1, a.graph.players.count { !it.released }); l.close(); assertTrue(a.graph.players.all { it.released })
    }

    @Test fun deletedWhileItPlays() {
        set { it.copy(recordVoice = Recorded.EVERY) }; connect(); started(); talk(700); hangUp(); val r = rows().single(); var said: String? = "?"
        a.graph.scope.launch { said = tape.listen.open(r) }; wait("it is open") { said == null }; val p = tape.listen.now.value!!.play as ReelPlayback
        work { tape.delete(r) }; assertTrue(p.released); assertNull(tape.listen.now.value); assertEquals(0, rows().size); assertFalse(File(r.uri).exists())
    }

    private fun film() = a.graph.films.single()

    @Test fun aVideoCallHasItsPicture() {
        set { it.copy(recordVideo = Recorded.EVERY) }; connect(true); started(); wait("the picture") { a.graph.films.isNotEmpty() }; talk(1_500)
        wait("both are in it") { film().shown.size == 2 }; assertEquals(listOf(false, true), film().shown.map { it.own }); assertEquals("Guest", film().shown[0].name); assertTrue(tape.now.value!!.picture)
        film().draw(); talk(300); film().draw(); hangUp()
        assertTrue("the encoder is left running", film().stopped); assertTrue(rows().single().video)
        val x = tape.open(rows().single())!!; assertEquals(2, x.pieces.sumOf { it.looks.size }); x.close()
    }

    @Test fun onlyTheVoicesOfAVoiceCall() { set { it.copy(recordVoice = Recorded.EVERY, recordVideo = Recorded.EVERY) }; connect(); started(); talk(600); assertEquals(0, a.graph.films.size); hangUp(); assertFalse(rows().single().video) }

    @Test fun becomesAVideoCallThePictureOnlyWhereItIsWanted() {
        set { it.copy(recordVoice = Recorded.EVERY) }; connect(); started(); talk(300); a.calls.camera(true); talk(300); tick(20, 2_500)
        assertEquals("video calls are not recorded", 0, a.graph.films.size); assertNotNull("the voices go on", tape.now.value)
        tape.hand(a.call!!, true); wait("by hand the picture too") { a.graph.films.size == 1 }
    }

    @Test fun aPhoneWithoutAnEncoderRecordsTheVoicesAndSaysSo() {
        a.graph.canFilm = false; set { it.copy(recordVideo = Recorded.EVERY) }; connect(true); started(); wait("it is said") { a.call!!.note.startsWith("Only the voices") }; assertFalse(tape.now.value!!.picture)
        talk(800); hangUp(); assertFalse(rows().single().video); assertTrue(rows().single().millis > 500)
    }

    @Test fun aPictureThatFailsLeavesTheVoices() {
        set { it.copy(recordVideo = Recorded.EVERY) }; connect(true); started(); wait("the picture") { a.graph.films.isNotEmpty() }; talk(500); film().draw(); film().failed()
        wait("it is said") { a.call!!.note.startsWith("The picture is no longer") }; assertEquals(Stage.ON, a.call!!.stage); talk(1_500); assertEquals("not tried again and again", 1, a.graph.films.size); hangUp()
        assertTrue(rows().single().millis > 1_500)
    }

    @Test fun aCameraThatIsOffShowsTheFace() {
        set { it.copy(recordVideo = Recorded.EVERY) }; connect(true); started(); wait("both are in it") { a.graph.films.isNotEmpty() && film().shown.size == 2 }
        a.calls.camera(false); tick(20, 2_500); assertNull(film().shown.single { it.own }.picture); assertTrue(film().shown.all { it.face.width > 0 && it.cloth != 0 })
    }

    @Test fun aHiddenChatIsNotInTheList() {
        set { it.copy(recordVoice = Recorded.EVERY).recording(b.phone.id, false, true) }; work { a.phone.e.chats.change(b.phone.id) { it.copy(locked = true) } }
        connect(); started(); talk(500); hangUp()
        assertEquals(0, work { a.phone.e.dao.recordingsFlow(null).first() }.size); assertEquals(1, work { a.phone.e.dao.recordingsFlow(b.phone.id).first() }.size)
    }
}
