package app.relay

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.Call
import app.relay.calls.Seat
import app.relay.calls.Stage
import app.relay.core.FileKind
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Page
import app.relay.ui.Recorder
import app.relay.worlds.ShapeLive
import app.relay.worlds.ShapeLook
import app.relay.worlds.ShapePcm
import app.relay.worlds.ShapePress
import app.relay.worlds.ShapeRig
import app.relay.worlds.ShapeScore
import app.relay.worlds.ShapeShow
import app.relay.worlds.ShapeTone
import app.relay.worlds.pretended
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import kotlin.math.PI
import kotlin.math.sin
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

/** Shapes of sound as a person touches it: where the sound comes from, the showing, the video, and that everything is given back. */
@RunWith(RobolectricTestRunner::class)
class ShapesAppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay
    private lateinit var b: Phone
    private val before = listOf<Any>(ShapeRig.reader, ShapeRig.mic, ShapeRig.sound, ShapeRig.presses)

    private class Room : ShapeLive { override val rate = 48_000; var closed = false; lateinit var heard: (ShortArray, Int) -> Unit; lateinit var lost: () -> Unit; override fun start(heard: (ShortArray, Int) -> Unit, lost: () -> Unit) { this.heard = heard; this.lost = lost }; override fun close() { closed = true } }
    private val rooms = ArrayList<Room>(); private var taken = false; private var readers = 0; private var broken: (() -> Unit)? = null

    @Before fun setUp() {
        quietRig(); FakeSound.length = 40_000; FakePress.all.clear(); relay = Relay()
        ShapeRig.reader = { _, score, no -> readers++; broken = no; val from = score.turn(); score.begin(from); val m = ByteArray(ShapeTone.SIZE); for (i in 0 until 3_000) { pretended(i, m); score.add(m) }; AutoCloseable { readers-- } }
        ShapeRig.mic = { if (taken) null else Room().also { rooms += it } }
        ShapeRig.sound = { _, _, millis, _ -> ShapePcm(48_000, 1, ShortArray((millis * 48).toInt())) }
        ShapeRig.presses = { _, _ -> listOf({ FakePress(336, 720) }) }
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        b = rule.work { relay.join("Host", "host") }; rule.work { befriend(app.phone, b) }; rule.see("Chats")
    }
    @Suppress("UNCHECKED_CAST") @After fun tearDown() {
        ShapeRig.reader = before[0] as (() -> android.media.MediaDataSource, ShapeScore, () -> Unit) -> AutoCloseable; ShapeRig.mic = before[1] as () -> ShapeLive?
        ShapeRig.sound = before[2] as (() -> android.media.MediaDataSource, Long, Long, () -> Boolean) -> ShapePcm; ShapeRig.presses = before[3] as (Float, Float) -> List<() -> ShapePress>
        runCatching { b.close() }; runCatching { relay.close() }
    }

    private fun go(p: Page) { rule.runOnUiThread { nav.home(); nav.go(p) }; rule.waitForIdle() }
    private fun send(kind: Int = FileKind.AUDIO, name: String = "Evening song.mp3", once: Boolean = false): String = rule.work {
        val wave = Recorder.wave(List(40) { 20 + it * 37 % 70 }); val f = e.media.prepare(kind, if (kind == FileKind.VOICE) "audio/ogg" else "audio/mpeg", name, 0, 0, 40_000, wave, once = once) { it.write(ByteArray(9_000) { i -> (i % 77).toByte() }) }; e.chats.send(b.id, "", listOf(f))
    }
    private fun row(guid: String) = rule.work { e.tx { files(guid).single() } }
    private val show: ShapeShow get() = ShapeRig.last!!
    /** So many seconds go by, for the player and for the picture: the bench has no clock for pictures without an end. */
    private fun pass(seconds: Float) { rule.runOnUiThread { val s = show; repeat((seconds * 60).toInt()) { FakeSound.all.lastOrNull()?.let { x -> if (x.playing) x.position += if (it % 3 == 0) 16 else 17 }; s.frame(1.0001f / 60) } }; rule.waitForIdle() }
    private fun opened(kind: Int = FileKind.AUDIO): String { val g = send(kind, if (kind == FileKind.VOICE) "" else "Evening song.mp3"); go(Page.Shapes(row(g).id)); rule.see("Pause"); return g }
    private fun allowed() = shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
    private fun listening(): Room { allowed(); go(Page.Shapes()); rule.tap("This room"); rule.see("Stop listening"); return rooms.last() }
    private fun call() = Call("call", b.id, false, true, app.phone.id, "Host", null, e.now(), false).also { c -> c.stage = Stage.ON; c.seats += Seat(b.id, "Host", null); rule.runOnUiThread { app.graph.calls.now.value = c }; rule.waitForIdle() }
    private fun films() = File(app.noBackupFilesDir, "camera").listFiles().orEmpty().toList()
    private fun state(s: Lifecycle.State) { rule.activityRule.scenario.moveToState(s); if (s == Lifecycle.State.RESUMED) rule.waitForIdle() }

    // ---- where the sound comes from

    @Test fun aSongOfTheChatLeadsThere() {
        send(); go(Page.Talk(b.id)); rule.see("Evening song").performTouchInput { longClick() }; rule.tap("See it as shapes"); rule.see("Pause"); rule.see("Evening song"); assertTrue(FakeSound.all.last().playing)
        rule.tap("Back"); rule.see("Host"); rule.holds("given back") { FakeSound.all.last().released && readers == 0 }
    }
    @Test fun aVoiceMessageLeadsThereAndWordsDoNot() {
        rule.work { e.chats.send(b.id, "Only words") }; go(Page.Talk(b.id)); rule.see("Only words").performTouchInput { longClick() }; rule.see("Remind me"); assertFalse("See it as shapes" in rule.words())
        opened(FileKind.VOICE); rule.see("Voice message")
    }
    @Test fun whatIsHeardOnlyOnceIsNotShown() { val g = send(FileKind.VOICE, "", once = true); go(Page.Shapes(row(g).id)); rule.see("no longer on this phone"); assertTrue(FakeSound.all.isEmpty()) }
    @Test fun aNumberThatDoesNotExistIsSaid() { go(Page.Shapes(987_654)); rule.see("no longer on this phone"); assertTrue(nav.stack.lastOrNull() !is Page.Shapes) }
    @Test fun aSoundThatIsDeletedMeanwhileIsGoneHereToo() { val g = opened(); rule.work { e.chats.delete(listOf(e.dao.message(g)!!), true) }; rule.see("This sound was deleted."); rule.holds("closed") { FakeSound.all.last().released && nav.stack.lastOrNull() !is Page.Shapes } }

    private fun give(name: String, type: String) {
        var i: Intent? = null; rule.holds("Android's list of files comes") { generateSequence { shadowOf(rule.activity).nextStartedActivityForResult?.intent }.find { it.action == Intent.ACTION_OPEN_DOCUMENT }?.let { i = it }; i != null }
        Robolectric.setupContentProvider(SoundPapers::class.java, "soundpapers"); SoundPapers.all[name] = type; val u = Uri.parse("content://soundpapers/${Uri.encode(name)}"); shadowOf(app.contentResolver).registerInputStream(u, ByteArrayInputStream(ByteArray(3_000)))
        rule.runOnUiThread { shadowOf(rule.activity).receiveResult(i!!, Activity.RESULT_OK, Intent().setData(u)) }; rule.waitForIdle()
    }
    @Test fun aSoundOfThePhoneIsChosenAndSomethingElseRefused() {
        go(Page.Shapes()); rule.tap("A sound of this phone"); give("Garden.pdf", "application/pdf"); rule.see("This is no music or sound file."); rule.tap("A sound of this phone"); give("River.mp3", "audio/mpeg"); rule.see("River"); rule.see("Pause"); rule.tap("Back"); rule.see("WHAT DO YOU WANT TO SEE?")
    }
    @Test fun aSoundThatCannotBeReadIsSaid() { opened(); rule.runOnUiThread { FakeSound.all.last().fail() }; rule.see("This phone cannot read this sound"); assertTrue(FakeSound.all.last().released); assertFalse("no button without a use", "(Play)" in rule.words()); rule.shot("shapes-9-broken"); opened(); rule.runOnUiThread { broken!!() }; rule.see("This phone cannot read this sound") }

    // ---- the microphone

    @Test fun theMicrophoneIsAskedForAndTheAnswerCounts() {
        go(Page.Shapes()); rule.tap("This room"); rule.see("Use the microphone?"); assertNull("nothing before the touch", shadowOf(rule.activity).lastRequestedPermission); rule.tap("Not now"); rule.gone("Use the microphone?"); assertTrue(rooms.isEmpty())
        rule.tap("This room"); rule.tap("Continue"); rule.holds("Android asks") { shadowOf(rule.activity).lastRequestedPermission?.requestedPermissions?.toList() == listOf(Manifest.permission.RECORD_AUDIO) }
        val asked = shadowOf(rule.activity).lastRequestedPermission; rule.runOnUiThread { rule.activity.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, intArrayOf(android.content.pm.PackageManager.PERMISSION_DENIED)) }; rule.see("Open settings"); assertTrue(rooms.isEmpty())
        rule.tap("Not now"); listening()
    }
    @Test fun theRoomMovesThePictureAndNothingIsKept() {
        val r = listening(); val b = ShortArray(800); var t = 0
        rule.runOnUiThread { repeat(120) { for (i in b.indices) b[i] = (20_000 * sin(2 * PI * 90 * t++ / 48_000)).toInt().toShort(); r.heard(b, 800); show.frame(1.0001f / 60) } }
        assertTrue("bass: ${show.world!!.level[ShapeTone.BASS]}", show.world!!.level[ShapeTone.BASS] > 0.4f); assertTrue(show.world!!.level[ShapeTone.TREBLE] < 0.3f)
        rule.tap("Stop listening"); assertTrue(r.closed); rule.see("Listen"); assertTrue(films().isEmpty())
    }
    @Test fun anotherAppHasOrTakesTheMicrophone() { val r = listening(); rule.runOnUiThread { r.lost() }; rule.see("Another app took the microphone."); assertTrue(r.closed); taken = true; rule.tap("Listen"); rule.see("The microphone is in use by another app."); assertFalse(show.playing) }
    @Test fun aVideoOfTheRoomHasItsSound() {
        val r = listening(); rule.tap("Make a video"); rule.runOnUiThread { val b = ShortArray(800) { 1_234 }; repeat(120) { r.heard(b, 800); show.frame(1.0001f / 60) } }; rule.tap("Finish the video"); rule.see("Your video is ready"); assertTrue("not heard any longer", r.closed)
        val p = FakePress.all.last(); assertEquals(60, p.times.size); assertEquals(96_000f, p.sound!!.frames.toFloat(), 1_000f); assertEquals(1_234, p.sound!!.data[5_000].toInt()); rule.tap("Throw it away"); rule.holds("gone") { films().isEmpty() }
    }

    // ---- given back

    @Test fun putAwayItStopsAndWaits() {
        opened(); pass(3f); val s = FakeSound.all.last(); state(Lifecycle.State.CREATED); assertTrue(s.released); assertEquals(0, readers); state(Lifecycle.State.RESUMED); rule.see("Play"); assertFalse(show.playing)
        rule.tap("Play"); assertTrue(FakeSound.all.last() !== s && FakeSound.all.last().playing); assertEquals("from the same place", 3_000f, FakeSound.all.last().position.toFloat(), 150f)
    }
    @Test fun putAwayTheMicrophoneIsFree() { val r = listening(); state(Lifecycle.State.CREATED); assertTrue(r.closed); state(Lifecycle.State.RESUMED); rule.see("Listen"); assertEquals("it does not begin by itself", 1, rooms.size) }
    @Test fun aCallStopsItAndNoneBeginsBesideIt() {
        val r = listening(); call(); assertTrue(r.closed); assertFalse(show.playing); rule.runOnUiThread { show.play() }; rule.see("End the call first."); assertEquals(1, rooms.size)
        rule.runOnUiThread { app.graph.calls.now.value = null }; rule.waitForIdle(); rule.runOnUiThread { show.play() }; assertEquals(2, rooms.size)
    }
    @Test fun lockedNothingGoesOn() {
        val r = listening(); rule.runOnUiThread { app.graph.lock.shown.value = true }; rule.gone("Stop listening"); assertTrue(r.closed); assertNull("nothing of it is left", ShapeRig.last)
        rule.runOnUiThread { app.graph.lock.shown.value = false }; rule.see("Listen"); assertEquals("it does not begin by itself", 1, rooms.size)
    }
    @Test fun anotherSoundTakesIt() {
        opened(); val l = shadowOf(app.getSystemService(AudioManager::class.java)).lastAudioFocusRequest; assertNotNull(l)
        rule.runOnUiThread { l.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS) }; rule.see("Play"); assertFalse(FakeSound.all.last().playing); rule.tap("Play"); assertTrue(FakeSound.all.last().playing)
        rule.runOnUiThread { app.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY)) }; rule.holds("the headphones are out") { !FakeSound.all.last().playing }
    }

    // ---- the showing

    @Test fun theEndLeadsBackToTheBeginning() { opened(); pass(2f); rule.runOnUiThread { FakeSound.all.last().end() }; rule.see("Play"); assertEquals(0L, show.at); rule.tap("Play"); assertTrue(FakeSound.all.last().playing) }
    @Test fun thePictureKeepsWithTheSound() { opened(); pass(5f); assertEquals(FakeSound.all.last().position.toFloat(), show.at.toFloat(), 80f); rule.runOnUiThread { show.seek(0.5f) }; assertEquals(20_000L, FakeSound.all.last().position); pass(1f); assertEquals(21_000f, show.at.toFloat(), 120f) }
    @Test fun aTouchHidesTheButtonsAndBringsThem() {
        opened(); val m = hasContentDescription("moved by the sound", substring = true); rule.onNode(m).performSemanticsAction(SemanticsActions.OnClick); rule.gone("Pause"); rule.shot("shapes-8-bare"); rule.onNode(m).performSemanticsAction(SemanticsActions.OnClick); rule.see("Pause")
    }
    @Test fun aFingerStirs() { opened(); pass(1f); rule.onNode(hasContentDescription("moved by the sound", substring = true)).performTouchInput { down(center); moveBy(androidx.compose.ui.geometry.Offset(200f, 100f)) }; pass(0.5f); assertTrue(show.world!!.force > 0.8f); rule.onNode(hasContentDescription("moved by the sound", substring = true)).performTouchInput { up() }; pass(4f); assertTrue(show.world!!.force < 0.01f); rule.see("Pause") }
    @Test fun coloursAndLookStay() {
        opened(); rule.tap("Bells"); rule.tap("Colours and calm"); rule.see("Number 1"); rule.shot("shapes-5-colours"); rule.tap("Woad"); assertEquals(listOf(5, 1, 7, 3, 4), show.dyes.toList()); rule.tap("Marigold"); assertEquals(listOf(5, 7, 3, 4), show.dyes.toList())
        go(Page.Shapes()); opened(); assertEquals(ShapeLook.BELLS.ordinal, show.look); assertEquals(listOf(5, 7, 3, 4), show.dyes.toList())
    }
    @Test fun withoutMovementItIsCalm() { opened(); assertTrue("the bench has movement switched off", show.calm && show.world!!.calm); rule.tap("Colours and calm"); rule.see("asks for less movement") }
    @Test fun nothingIsDrawnWhereNothingSounds() { opened(); pass(1f); rule.tap("Pause"); pass(6f); assertFalse(show.awake); rule.tap("Play"); assertTrue(show.awake) }

    // ---- the video

    private fun filmed(seconds: Float = 2f) { opened(); pass(1f); rule.tap("Make a video"); pass(seconds); rule.see("Finish the video"); rule.tap("Finish the video") }
    @Test fun aVideoIsMadeAndSent() {
        filmed(); rule.see("Your video is ready"); assertFalse(FakeSound.all.last().playing); assertEquals(60f, FakePress.all.last().times.size.toFloat(), 1f); assertEquals(2_000f, FakePress.all.last().sound!!.frames / 48f, 40f); rule.shot("shapes-7-ready")
        rule.tap("Send it to a chat"); rule.see("Send to"); assertTrue(nav.stack.last() is Page.Share); assertEquals("it goes along", 1, films().size)
    }
    @Test fun aVideoEndsByItselfAfterThirtySeconds() { opened(); rule.tap("Make a video"); pass(31f); rule.see("Your video is ready"); assertEquals(900, FakePress.all.last().times.size) }
    @Test fun aVideoIsSaved() { filmed(); rule.tap("Save it on this phone"); rule.see("In Downloads"); rule.see("Your video") }
    @Test fun aVideoThatIsTooShortIsSaid() { filmed(0.3f); rule.see("That was too short for a video."); assertTrue(FakePress.all.isEmpty()) }
    @Test fun makingIsCancelled() {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>(); ShapeRig.presses = { _, _ -> listOf({ FakePress(336, 720, gate = gate) }) }; filmed(); rule.see("Your video is being made"); rule.shot("shapes-6-making"); rule.tap("Cancel"); gate.complete(Unit); rule.see("Play"); rule.holds("no file") { films().isEmpty() }; rule.tap("Play"); assertTrue(show.playing)
    }
    @Test fun leavingWhileItIsMadeLeavesNothing() { val gate = kotlinx.coroutines.CompletableDeferred<Unit>(); ShapeRig.presses = { _, _ -> listOf({ FakePress(336, 720, gate = gate) }) }; filmed(); rule.see("Your video is being made"); state(Lifecycle.State.CREATED); gate.complete(Unit); state(Lifecycle.State.RESUMED); rule.see("The video was not finished."); rule.holds("no file") { films().isEmpty() } }
    @Test fun aPhoneWithoutAnEncoderOffersAPicture() {
        ShapeRig.presses = { _, _ -> listOf({ FakePress(336, 720, -1) }) }; filmed(); rule.see("This phone cannot make the video"); rule.tap("Make a picture"); rule.see("Your picture is ready"); val f = films().single(); assertEquals("jpg", f.extension); assertTrue(f.length() > 10_000)
    }
    @Test fun theSoundOfAVideoCannotBeRead() { ShapeRig.sound = { _, _, _, _ -> throw IOException("torn") }; filmed(); rule.see("The video could not be made from this sound."); rule.holds("no file") { films().isEmpty() } }

    // ---- how it looks

    private fun looks(name: String) {
        fun check(what: String) { rule.mainClock.advanceTimeBy(3_000); rule.shot("shapes-$name-$what"); val x = rule.stumbles() + rule.crooked(); assertTrue("$what: " + x.joinToString(), x.isEmpty()) }
        go(Page.Shapes()); rule.see("Shapes of sound"); check("1-choose"); opened(); rule.runOnUiThread { show.calm(false) }
        for (l in ShapeLook.entries) { rule.runOnUiThread { show.choose(l.ordinal) }; pass(5f); check("2-${l.name.lowercase()}") }
        rule.tap("Colours and calm"); rule.see("Number 1"); check("3-colours")
    }
    @Test fun looksAsUsual() = looks("day")
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun looksSmallWithLargeText() = looks("small-large")
    @Config(qualifiers = "night") @Test fun looksAtNight() = looks("night")
    @Config(qualifiers = "w1000dp-h700dp-xhdpi") @Test fun looksOnATablet() = looks("tablet")
    @Config(qualifiers = "w780dp-h360dp-xhdpi") @Test fun looksLyingDown() = looks("lying")
}

/** The files of another app, with a name and a size, as Android's own list gives them. */
class SoundPapers : android.content.ContentProvider() {
    companion object { val all = java.util.concurrent.ConcurrentHashMap<String, String>() }
    override fun onCreate() = true
    override fun getType(u: Uri) = all[u.lastPathSegment]
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = android.database.MatrixCursor(arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE)).apply { addRow(arrayOf<Any?>(u.lastPathSegment, 3_000L)) }
    override fun insert(u: Uri, v: android.content.ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
    override fun update(u: Uri, v: android.content.ContentValues?, s: String?, a: Array<String>?) = 0
}
