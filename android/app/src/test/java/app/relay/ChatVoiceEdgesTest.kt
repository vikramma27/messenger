package app.relay

import android.Manifest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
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
import kotlinx.coroutines.runBlocking
import androidx.compose.ui.graphics.toArgb
import app.relay.ui.Day
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** A voice draft next to other things in the chat: a change of a message, throwing it away at once, emptying the chat. */
@RunWith(RobolectricTestRunner::class)
class ChatVoiceEdgesTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val voice get() = app.graph.voice
    private val me get() = e.me.value!!.id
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
    private fun draft() {
        rule.onNode(hasContentDescription("Record a voice message")).performSemanticsAction(SemanticsActions.OnClick)
        rule.see("Stop and listen")
        rule.tap("Stop and listen")
        rule.see("Send the voice message")
    }

    /** The dashed way up to "Lock" ran through the time of the last message: it has ground of its own now. */
    @Test fun theWayToHandsFreeHasGroundOfItsOwn() {
        open()
        val key = rule.onNode(hasContentDescription("Record a voice message")).fetchSemanticsNode().boundsInRoot
        rule.onNode(hasContentDescription("Record a voice message")).performTouchInput { down(center) }
        rule.see("Slide to cancel")
        val f = "build/shots/chat-way-to-lock.png"; captureScreenRoboImage(f)
        val b = android.graphics.BitmapFactory.decodeFile(f); val d = rule.density.density
        for (up in listOf(24, 40, 56)) assertEquals("$up dp above the key, beside the line", Integer.toHexString(Day.surface.toArgb()), Integer.toHexString(b.getPixel((key.center.x + 10 * d).toInt(), (key.top - up * d).toInt())))
        rule.runOnUiThread { voice.stop() }
    }

    @Test fun throwingAwayRightAfterStopAndListenLeavesNothing() {
        open()
        draft()
        rule.tap("Throw away the voice draft") // before it was sealed
        rule.see("Record a voice message")
        Thread.sleep(1_500); rule.waitForIdle() // the sealing has ended by now
        assertNull("nothing comes back", runBlocking { voice.drafts.get(other.id) })
        assertEquals(emptySet<String>(), voice.drafts.chats.value)
    }

    @Test fun aMessageCanBeChangedWhileAVoiceDraftWaits() {
        rule.work { e.chats.send(other.id, "See you at noon") }
        open()
        draft()
        rule.idleUntil(10_000) { voice.drafts.chats.value == setOf(other.id) }
        rule.see("See you at noon").performTouchInput { longClick() }
        rule.tap("Edit")
        rule.write("Message", "See you at one")
        rule.tap("Save")
        rule.work { until("the change arrives") { other.text(me).any { it.body == "See you at one" } } }
        rule.see("Send the voice message") // the draft is still there
    }

    @Test fun emptyingTheChatTakesItsVoiceDraft() {
        open()
        draft()
        rule.idleUntil(10_000) { voice.drafts.chats.value == setOf(other.id) }
        rule.work { e.chats.clear(other.id, false) }
        rule.idleUntil(10_000) { voice.drafts.chats.value.isEmpty() }
        rule.see("Record a voice message")
        assertNull(runBlocking { voice.drafts.get(other.id) })
    }

    @Test fun aVoiceMessageDeletedWhileItPlaysStops() {
        val g = rule.work { other.e.chats.send(me, "", listOf(other.e.media.prepare(FileKind.VOICE, "audio/ogg", millis = 9_000, wave = Recorder.wave(listOf(20, 80, 50))) { it.write(ByteArray(3000) { b -> b.toByte() }) })) }
        rule.work { until("it is here") { e.dao.files(g).singleOrNull()?.state == FileState.READY } }
        open()
        rule.idleUntil(20_000) { rule.onAllNodes(hasContentDescription("Play") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasContentDescription("Play") and hasClickAction()).performClick()
        rule.idleUntil(5_000) { FakeSound.all.singleOrNull()?.playing == true }
        rule.work { other.e.chats.delete(listOf(other.e.dao.message(g)!!), true) } // the sender takes it back
        rule.idleUntil(10_000) { voice.now.value == null }
    }
}
