package app.relay

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.session.MediaSession
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.FileState
import app.relay.core.Phone
import app.relay.core.Preview
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.online
import app.relay.core.until
import app.relay.ui.Mic
import app.relay.ui.Recorder
import app.relay.ui.Rig
import app.relay.work.VoiceService
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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
import java.io.File
import java.time.Duration

/** Rare moments of recording and listening: a call, a damaged file, a full phone, an unknown length, another app that takes the sound, a hidden chat. */
@RunWith(RobolectricTestRunner::class)
class VoiceEdgesTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val voice get() = app.graph.voice
    private val me get() = e.me.value!!.id
    private val audio get() = shadowOf(app.getSystemService(AudioManager::class.java))
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() {
        quietRig()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        relay = Relay()
        other = runBlocking { relay.join("Contact", "contact_one") }
        rule.work { e.account.join(relay.door(), "local_user", "Local User"); app.phone.online(); befriend(app.phone, other); e.save { it.copy(introDone = true) } }
        rule.see("Chats")
    }
    @After fun tearDown() { rule.runOnUiThread { voice.stop() }; other.close(); app.phone.close(); relay.close() }

    private fun open() { rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("Record a voice message") }
    /** Sounds from the other person, here on this phone, in the order they were sent. */
    private fun sounds(vararg millis: Long, kind: Int = FileKind.VOICE): List<FileRow> = rule.work {
        e.save { it.copy(autoMobile = it.autoMobile + FileKind.AUDIO) }
        millis.forEach { m ->
            other.e.chats.send(me, "", listOf(other.e.media.prepare(kind, if (kind == FileKind.VOICE) "audio/ogg" else "audio/mpeg", name = if (kind == FileKind.VOICE) "" else "song.mp3", millis = m,
                wave = if (kind == FileKind.VOICE) Recorder.wave(listOf(20, 80, 50, 90, 30)) else "") { it.write(ByteArray(3000) { b -> b.toByte() }) }))
            delay(20)
        }
        fun here(f: FileRow) = f.kind == kind && f.state == FileState.READY && f.path != null
        until("sounds here") { e.dao.latest(other.id, 50).flatMap { it.files }.count(::here) == millis.size }
        e.dao.latest(other.id, 50).sortedBy { it.message.at }.flatMap { it.files }.filter(::here)
    }
    private fun play(f: FileRow) = rule.runOnUiThread { voice.play(e, f, other.id, "Contact") }
    private fun sound(n: Int) = FakeSound.all[n]
    private fun changed(focus: Int) = rule.runOnUiThread { audio.lastAudioFocusRequest.listener.onAudioFocusChange(focus) }
    /** The service that Android starts for what plays, and what it shows. */
    private fun service() = Robolectric.buildService(VoiceService::class.java, Intent(app, VoiceService::class.java)).create().startCommand(0, 1).get()
    private fun note(s: VoiceService): Notification? = shadowOf(app.getSystemService(NotificationManager::class.java)).getNotification(VoiceService.ID) ?: shadowOf(s).lastForegroundNotification
    private fun Notification?.title() = this?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    // ---- listening

    @Test fun duringACallNothingPlaysOverIt() {
        val f = sounds(4_000).single()
        open()
        rule.mainClock.autoAdvance = false // the chat is still on screen when the call begins
        app.graph.scope.launch { app.graph.calls.ring(other.id, false) }
        val end = System.currentTimeMillis() + 20_000
        while (!app.graph.calls.busy.value) { rule.waitForIdle(); Thread.sleep(20); check(System.currentTimeMillis() < end) { "no call" } }
        play(f)
        rule.mainClock.autoAdvance = true
        rule.see("End the call first. Then you can listen.")
        assertTrue("not a sound", FakeSound.all.isEmpty()); assertNull(voice.now.value)
        rule.runOnUiThread { app.graph.calls.hangUp() }
        rule.idleUntil(20_000) { !app.graph.calls.busy.value }
        play(f)
        assertTrue("after the call it plays", sound(0).playing)
    }

    /** What was paused when the call came does not start during it either, from the lock screen or anywhere. */
    @Test fun whatWasPausedDoesNotGoOnDuringACall() {
        val f = sounds(9_000).single()
        play(f); sound(0).position = 2_000
        rule.runOnUiThread { voice.pause() }
        app.graph.scope.launch { app.graph.calls.ring(other.id, false) }
        rule.idleUntil(20_000) { app.graph.calls.busy.value }
        rule.runOnUiThread { voice.resume() }
        assertFalse(sound(0).playing); assertFalse(voice.now.value!!.playing)
        rule.runOnUiThread { app.graph.calls.hangUp() }
    }

    @Test fun aDamagedRecordingSaysSoAndNothingStaysOpen() {
        val (a, b) = sounds(4_000, 5_000)
        open()
        play(a)
        rule.runOnUiThread { sound(0).fail() }
        rule.see("This recording cannot be played. It may be damaged.")
        assertNull(voice.now.value); assertTrue(sound(0).released)
        // Android starts the service only now: it has to come to the front once, or the app is ended, and goes at once.
        val s = service()
        assertEquals("in front once", VoiceService.ID, shadowOf(s).lastForegroundNotificationId) // the notification itself is taken away again at once
        assertTrue("and gone", shadowOf(s).isStoppedBySelf)
        play(b)
        assertTrue("the next one plays", sound(1).playing)
    }

    @Test fun anotherAppThatKeepsTheSoundIsRespected() {
        val f = sounds(4_000).single()
        open()
        audio.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        play(f)
        rule.see("Another app uses the sound right now, such as a phone call.")
        assertFalse(sound(0).playing); assertFalse(voice.now.value!!.playing)
        audio.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        rule.runOnUiThread { voice.resume() }
        assertTrue("later it plays", sound(0).playing)
    }

    /** A spoken direction takes the sound for a moment: it goes on after it. A call takes it for good: it stays paused. */
    @Test fun aShortSoundPausesAndACallEndsIt() {
        val f = sounds(9_000).single()
        play(f); assertTrue(sound(0).playing)
        changed(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        assertFalse(sound(0).playing)
        changed(AudioManager.AUDIOFOCUS_GAIN)
        assertTrue("on again by itself", sound(0).playing)
        changed(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertTrue("a short tone only makes it quieter", sound(0).playing)
        // Paused by hand while something else sounds: it does not start again.
        changed(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        rule.runOnUiThread { voice.pause() }
        changed(AudioManager.AUDIOFOCUS_GAIN)
        assertFalse("paused on purpose", sound(0).playing)
        rule.runOnUiThread { voice.resume() }
        changed(AudioManager.AUDIOFOCUS_LOSS)
        assertFalse(sound(0).playing)
        changed(AudioManager.AUDIOFOCUS_GAIN)
        assertFalse("after a call nothing starts by itself", sound(0).playing)
    }

    @Test fun aSecondSoundStopsTheFirstAndBothRememberTheirPlace() {
        val (a, b) = sounds(9_000, 8_000)
        play(a); sound(0).position = 3_000
        play(b)
        assertTrue("only one is open", sound(0).released); assertTrue(sound(1).playing)
        assertEquals(b.id, voice.now.value!!.file.id)
        sound(1).position = 2_000
        play(a)
        assertEquals("from where it was left", 3_000L, sound(2).position)
        assertEquals("the other one too", 2_000L, voice.marks.value[b.id])
    }

    /** Some songs come without their length. Nothing jumps to the beginning; once it plays, the player knows. */
    @Test fun aSongOfUnknownLengthLearnsItFromThePlayer() {
        val f = sounds(0, kind = FileKind.AUDIO).single()
        assertEquals(0L, f.millis)
        rule.runOnUiThread { voice.seek(f, 0.5f) }
        assertTrue("no place in something without a length", voice.marks.value.isEmpty())
        FakeSound.length = 60_000
        play(f)
        assertEquals(60_000L, voice.now.value!!.file.millis)
        rule.runOnUiThread { voice.seek(f, 0.5f) }
        assertEquals(30_000L, sound(0).position); assertEquals(30_000L, voice.now.value!!.at)
        sound(0).position = 45_000
        rule.runOnUiThread { voice.pause() }
        assertEquals("the place is kept", 45_000L, voice.marks.value[f.id])
        open()
        rule.see("1:00")
    }

    @Test fun aFullPhoneLeavesASongWithoutItsMeasureAndNothingElseHappens() {
        rule.work { e.tx { e.db.openHelper.writableDatabase.execSQL("CREATE TEMP TRIGGER full BEFORE UPDATE OF wave ON FileRow WHEN NEW.wave<>OLD.wave BEGIN SELECT RAISE(FAIL, 'database or disk is full'); END") } }
        val asked = java.util.concurrent.atomic.AtomicInteger()
        Rig.listen = { asked.incrementAndGet(); Recorder.wave(listOf(10, 90)) }
        val f = sounds(60_000, kind = FileKind.AUDIO).single()
        open()
        rule.idleUntil(10_000) { asked.get() == 1 }
        Thread.sleep(300); rule.waitForIdle()
        assertEquals("an even yarn", "", rule.work { e.tx { file(f.id) } }!!.wave)
        play(f)
        assertTrue("and it plays", sound(0).playing)
    }

    // ---- outside the app

    /** The lock screen shows nothing of a hidden chat, and no name where notifications show none. */
    @Test fun theControlsOutsideTheAppKeepTheNameOfAHiddenChat() {
        val f = sounds(60_000).single()
        rule.work { e.chats.change(other.id) { it.copy(locked = true) } }
        play(f)
        val s = service()
        rule.idleUntil(5_000) { note(s)?.actions?.isNotEmpty() == true }
        Thread.sleep(300); rule.waitForIdle()
        assertEquals("Voice message", note(s).title())
        rule.work { e.chats.change(other.id) { it.copy(locked = false) } }
        rule.idleUntil(5_000) { note(s).title() == "Contact" }
        rule.work { e.save { it.copy(preview = Preview.NOTHING) } }
        rule.idleUntil(5_000) { note(s).title() == "Voice message" }
        rule.runOnUiThread { voice.stop() }
        rule.idleUntil(5_000) { shadowOf(s).isStoppedBySelf }
    }

    /** The bar in Android's media controls is dragged: the voice goes there, and the bar says so. */
    @Test fun theBarInAndroidsControlsMovesTheVoice() {
        val f = sounds(60_000).single()
        play(f)
        val s = service()
        val session = VoiceService::class.java.getDeclaredField("session").apply { isAccessible = true }.get(s) as MediaSession
        val handler = MediaSession::class.java.getDeclaredField("mCallback").apply { isAccessible = true }.get(session)!!
        val bar = handler.javaClass.getDeclaredField("mCallback").apply { isAccessible = true }.get(handler) as MediaSession.Callback
        rule.runOnUiThread { bar.onSeekTo(42_000) }
        assertEquals(42_000L, sound(0).position); assertEquals(42_000L, voice.now.value!!.at)
        rule.runOnUiThread { bar.onPause() }; assertFalse(sound(0).playing)
        rule.runOnUiThread { bar.onPlay() }; assertTrue(sound(0).playing)
        rule.runOnUiThread { bar.onStop() }; assertNull(voice.now.value)
    }

    @Test fun pausedForTenMinutesItLetsThePhoneRest() {
        val f = sounds(60_000).single()
        play(f)
        val s = service()
        rule.idleUntil(5_000) { note(s)?.actions?.isNotEmpty() == true }
        rule.runOnUiThread { voice.pause() }
        rule.idleUntil(5_000) { note(s)?.actions?.firstOrNull()?.title?.toString() == "Play" }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(9))
        assertNotNull("not yet", voice.now.value)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(2))
        rule.idleUntil(5_000) { voice.now.value == null && shadowOf(s).isStoppedBySelf }
    }

    // ---- recording

    private fun record() {
        rule.onNode(hasContentDescription("Record a voice message")).performSemanticsAction(SemanticsActions.OnClick)
        rule.see("Delete the recording")
    }

    /** The phone filled up while something was said: the file is of no use. It is said, and the next one works. */
    @Test fun aRecordingThatCouldNotBeKeptIsSaid() {
        class Lost(c: Context, private val m: FakeMic = FakeMic(c)) : Mic by m { override fun finish(): Triple<File, Long, String>? { m.cancel(); return null } }
        Rig.mic = { Lost(it) }
        open(); record()
        Thread.sleep(900)
        rule.tap("Send")
        rule.see("The recording could not be kept. This phone may be full")
        rule.see("Record a voice message")
        assertTrue("nothing went", rule.work { e.dao.latest(other.id, 20) }.none { it.files.isNotEmpty() })
        Rig.mic = { FakeMic(it) }
        record(); Thread.sleep(900); rule.tap("Send")
        rule.work { until("the next one goes") { e.dao.latest(other.id, 20).any { it.files.isNotEmpty() } } }
    }

    /** The draft cannot be written down (here: something is in the way of its folder). The app goes on and says it. */
    @Test fun aDraftThatCannotBeWrittenDownIsSaid() {
        File(app.filesDir, "voice-drafts").apply { deleteRecursively(); writeText("in the way") }
        open(); record()
        Thread.sleep(900)
        rule.tap("Stop and listen")
        rule.see("This phone is full, so the draft cannot be kept. Send it now, or free up space first.")
        assertTrue(voice.drafts.chats.value.isEmpty())
        assertTrue("no readable file is left", app.cacheDir.listFiles { f -> f.name.startsWith("voice") && f.name.endsWith(".ogg") }.orEmpty().isEmpty())
        // It is still in the hand: it can be heard and sent.
        rule.see("Listen")
        rule.tap("Send the voice message")
        rule.work { until("it goes") { e.dao.latest(other.id, 20).any { it.message.mine && it.files.isNotEmpty() } } }
        rule.see("Record a voice message")
    }

    /** The app was ended in the middle of a recording: at the next start the piece is taken away, one that runs now is not. */
    @Test fun aRecordingCutOffWithTheAppDoesNotLieThere() {
        val old = File.createTempFile("voice", ".ogg", app.cacheDir).apply { writeBytes(ByteArray(3_000)); setLastModified(System.currentTimeMillis() - 60_000) }
        val now = File.createTempFile("voice", ".ogg", app.cacheDir).apply { writeBytes(ByteArray(3_000)) }
        val other = File(app.cacheDir, "voices.txt").apply { writeText("not a recording"); setLastModified(System.currentTimeMillis() - 60_000) }
        Recorder.sweep(app)
        assertFalse(old.exists()); assertTrue(now.exists()); assertTrue(other.exists())
        now.delete(); other.delete()
    }
}
