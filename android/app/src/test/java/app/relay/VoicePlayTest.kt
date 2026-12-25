package app.relay

import android.app.NotificationManager
import android.content.Intent
import android.media.AudioManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.relay.core.FileKind
import app.relay.core.FileState
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.online
import app.relay.core.until
import app.relay.ui.Recorder
import app.relay.ui.Rig
import app.relay.ui.length
import app.relay.work.VoiceService
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Listening to voice messages: one after another, each once, at the chosen speed; paused by pulled-out headphones; at the ear; outside the chat. */
@RunWith(RobolectricTestRunner::class)
class VoicePlayTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val voice get() = app.graph.voice
    private val me get() = e.me.value!!.id
    private lateinit var relay: Relay
    private lateinit var other: Phone
    private lateinit var ear: FakeEar

    @Before fun setUp() {
        ear = quietRig()
        relay = Relay()
        other = runBlocking { relay.join("Contact", "contact_one") }
        rule.work { e.account.join(relay.door(), "local_user", "Local User"); app.phone.online(); befriend(app.phone, other); e.save { it.copy(introDone = true) } }
        rule.see("Chats")
    }
    @After fun tearDown() { rule.runOnUiThread { voice.stop() }; other.close(); app.phone.close(); relay.close() }

    /** The other person sends voice messages of these lengths, in this order. */
    private fun voices(vararg seconds: Int) = rule.work {
        seconds.forEach { s ->
            other.e.chats.send(me, "", listOf(other.e.media.prepare(FileKind.VOICE, "audio/ogg", millis = s * 1000L, wave = Recorder.wave(listOf(20, 80, 50, 90, 30))) { it.write(ByteArray(3000) { b -> b.toByte() }) }))
            delay(20)
        }
        until("voices here") { e.dao.latest(other.id, 50).flatMap { it.files }.count { it.kind == FileKind.VOICE && it.state == FileState.READY && it.path != null } == seconds.size }
    }

    private fun open() { rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("Record a voice message") }

    private val play = hasContentDescription("Play") and hasClickAction()

    /** Taps play on the oldest of [n] voice messages: the highest on the page. */
    private fun playOldest(n: Int) {
        rule.idleUntil(20_000) { rule.onAllNodes(play).fetchSemanticsNodes().size >= n }
        val all = rule.onAllNodes(play).fetchSemanticsNodes()
        val top = all.minBy { it.boundsInRoot.top }
        clicked = "${all.size} play buttons, at ${all.map { it.boundsInRoot }}"
        rule.onNode(SemanticsMatcher("the oldest") { it.id == top.id }).performClick()
    }

    private fun playing(count: Int) = try { rule.idleUntil(5_000) { FakeSound.all.size == count && FakeSound.all[count - 1].playing } }
        catch (x: Throwable) { throw AssertionError("sounds ${FakeSound.all.map { it.playing }}, now ${voice.now.value?.let { "${it.file.millis} ${it.playing}" }}, clicked $clicked. There is: ${rule.words()}", x) }
    private var clicked = "" 

    @Test fun eachPlaysOnceInTurnAtTheChosenSpeed() {
        voices(4, 5, 6)
        open()
        playOldest(3)
        playing(1)
        assertEquals(4_000L, voice.now.value!!.file.millis)
        rule.runOnUiThread { voice.faster() }
        assertEquals(1.5f, FakeSound.all[0].speeds.last())

        rule.runOnUiThread { FakeSound.all[0].end() }
        playing(2)
        assertEquals("the second follows the first", 5_000L, voice.now.value!!.file.millis)
        assertEquals("the speed stays", 1.5f, FakeSound.all[1].speeds.last())

        rule.runOnUiThread { FakeSound.all[1].end() }
        playing(3)
        assertEquals("then the third, not the second again", 6_000L, voice.now.value!!.file.millis)

        rule.runOnUiThread { FakeSound.all[2].end() }
        rule.idleUntil(5_000) { voice.now.value == null }
        Thread.sleep(500); rule.waitForIdle()
        assertEquals("silence after the last", 3, FakeSound.all.size)
        assertEquals("the speed is kept for next time", 1.5f, app.getSharedPreferences("voice", 0).getFloat("speed", 1f))
    }

    @Test fun pulledHeadphonesPauseAndTheEarTakesOver() {
        voices(9)
        open()
        playOldest(1)
        playing(1)
        FakeSound.all[0].position = 1_200
        app.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        rule.idleUntil(5_000) { voice.now.value?.playing == false }
        assertFalse("not a word on the loudspeaker", FakeSound.all[0].playing)
        assertEquals(1_200L, voice.now.value!!.at)

        rule.runOnUiThread { voice.resume() }
        playing(1)
        rule.runOnUiThread { ear.heard!!(true) }
        playing(2)
        assertTrue("on the earpiece", FakeSound.all[1].ear)
        assertTrue("the screen is dark", ear.dark)
        assertEquals("from the same place", 1_200L, FakeSound.all[1].position)
        assertTrue(voice.now.value!!.ear)
        rule.shot("voice-at-the-ear")

        rule.runOnUiThread { ear.heard!!(false) }
        playing(3)
        assertFalse("away from the ear: the speaker again", FakeSound.all[2].ear)
        assertFalse(ear.dark)
    }

    /** A sound file comes without a measure of its loudness: the phone listens through it once, and keeps what it heard. */
    @Test fun aSoundFileIsHeardThroughOnceForItsYarn() {
        val heard = java.util.concurrent.atomic.AtomicInteger()
        val shape = Recorder.wave(listOf(10, 90, 30, 70))
        Rig.listen = { s -> assertEquals("the whole file, readable", 3000L, s.size); heard.incrementAndGet(); shape }
        rule.work {
            e.save { it.copy(autoMobile = it.autoMobile + FileKind.AUDIO) } // a test phone counts as one on mobile data, where songs wait for a touch
            other.e.chats.send(me, "", listOf(other.e.media.prepare(FileKind.AUDIO, "audio/mpeg", name = "song.mp3", millis = 60_000) { it.write(ByteArray(3000) { b -> b.toByte() }) }))
            until("the song is here") { e.dao.latest(other.id, 50).flatMap { it.files }.any { it.kind == FileKind.AUDIO && it.state == FileState.READY && it.path != null } }
        }
        open()
        fun wave() = runBlocking { e.dao.latest(other.id, 50) }.flatMap { it.files }.first { it.kind == FileKind.AUDIO }.wave
        rule.idleUntil(10_000) { wave() == shape }
        rule.runOnUiThread { rule.activity.nav!!.back() }; rule.see("Chats")
        open(); Thread.sleep(300); rule.waitForIdle()
        assertEquals("once is enough", 1, heard.get())
    }

    @Test fun dragAlongTheStringBeforeTheFirstPlay() {
        voices(8)
        open()
        rule.see("${length(8_000)} long")
        val string = rule.onNode(hasContentDescription("${length(8_000)} long"), useUnmergedTree = true)
        string.assert(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
        string.performTouchInput { down(centerLeft + Offset(2f, 0f)); moveTo(center + Offset(-1f, 0f)); up() }
        rule.idleUntil(5_000) { voice.marks.value.values.singleOrNull()?.let { it in 3_000..5_000 } == true }
        rule.shot("voice-dragged")
        playOldest(1)
        playing(1)
        rule.idleUntil(5_000) { FakeSound.all[0].position in 3_000..5_000 }
        string.performSemanticsAction(SemanticsActions.SetProgress) { it(0.25f) }
        assertEquals("a screen reader moves it too", 2_000L, FakeSound.all[0].position)
    }

    @Test fun goesOnOutsideTheChatAndEndsItself() {
        voices(4, 5)
        open()
        playOldest(2)
        playing(1)
        rule.idleUntil(5_000) { voice.now.value?.more == true }
        // Other parts of the app start their own services; the voice one is among them.
        val started = generateSequence { shadowOf(app).nextStartedService }.firstOrNull { it.component?.className == VoiceService::class.java.name }
        assertNotNull("the voice goes on in a service of its own", started)
        val s = Robolectric.buildService(VoiceService::class.java, started!!).create().startCommand(0, 1).get()
        val nm = shadowOf(app.getSystemService(NotificationManager::class.java))
        fun actions() = (nm.getNotification(VoiceService.ID) ?: shadowOf(s).lastForegroundNotification)?.actions.orEmpty().map { it.title.toString() }
        rule.idleUntil(5_000) { actions() == listOf("Pause", "Next", "Stop") }

        rule.runOnUiThread { rule.activity.nav!!.home() }
        rule.see("Chats")
        assertTrue("it goes on outside the chat", voice.now.value!!.playing)

        s.onStartCommand(Intent(app, VoiceService::class.java).setAction(VoiceService.PAUSE), 0, 2)
        assertFalse(voice.now.value!!.playing)
        rule.idleUntil(5_000) { actions().firstOrNull() == "Play" }
        s.onStartCommand(Intent(app, VoiceService::class.java).setAction(VoiceService.NEXT), 0, 3)
        playing(2)
        assertEquals(5_000L, voice.now.value!!.file.millis)
        rule.idleUntil(5_000) { actions() == listOf("Pause", "Stop") }

        rule.runOnUiThread { FakeSound.all[1].end() }
        rule.idleUntil(5_000) { voice.now.value == null }
        rule.idleUntil(5_000) { shadowOf(s).isStoppedBySelf }
    }
}
