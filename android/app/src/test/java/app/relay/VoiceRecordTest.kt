package app.relay

import android.Manifest
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.core.FileKind
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.online
import app.relay.core.until
import app.relay.ui.VoiceDrafts
import kotlinx.coroutines.launch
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** Recording: a tap records hands free, the recording waits as a draft to be heard, nothing is lost on Back or when the app goes away; pasted pictures. */
@RunWith(RobolectricTestRunner::class)
class VoiceRecordTest {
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

    private fun open(shown: String = "Record a voice message") { rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see(shown) }

    /** What a screen reader does: the button's own click, no holding. */
    private fun tapToRecord() {
        val mic = rule.onNode(hasContentDescription("Record a voice message"))
        mic.assert(SemanticsMatcher("can be clicked") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Record hands free" })
        mic.performSemanticsAction(SemanticsActions.OnClick)
        rule.see("Delete the recording")
    }

    private fun drafted() = rule.idleUntil(10_000) { voice.drafts.chats.value == setOf(other.id) }

    @Test fun aTapRecordsHandsFreeAndTheDraftIsHeardBeforeItGoes() {
        open()
        tapToRecord()
        rule.see("Pause"); rule.see("Stop and listen"); rule.see("Send")
        rule.shot("record-1-hands-free")
        rule.tap("Stop and listen")
        rule.see("Send the voice message")
        drafted()
        rule.shot("record-2-draft")

        rule.tap("Listen")
        rule.idleUntil(5_000) { FakeSound.all.singleOrNull()?.playing == true }
        assertEquals("Voice draft", voice.now.value!!.name)
        rule.runOnUiThread { voice.pause() }

        rule.runOnUiThread { rule.activity.nav!!.home() }
        rule.see("Voice draft")
        rule.shot("record-3-list")

        // Killed and started again: the draft is read from the phone, and only this phone can read it.
        val again = VoiceDrafts(File(app.filesDir, "voice-drafts"), app.graph.secrets)
        runBlocking { again.load() }
        assertEquals(setOf(other.id), again.chats.value)
        val d = runBlocking { again.get(other.id) }!!
        val plain = d.bytes.copyOfRange(0, 64)
        File(app.filesDir, "voice-drafts").listFiles()!!.forEach { f -> assertFalse("sealed on the phone: ${f.name}", f.readBytes().asList().windowed(64).any { it == plain.asList() }) }

        open("Send the voice message")
        rule.tap("Send the voice message")
        rule.work { until("the voice message arrives") { other.e.dao.latest(me, 20).any { m -> m.files.any { it.kind == FileKind.VOICE && it.millis == d.millis } } } }
        rule.idleUntil(10_000) { voice.drafts.chats.value.isEmpty() }
        rule.gone("Send the voice message")
    }

    /** Held, the button shows the way to hands free: a thread up to an open knot, and the word above it. */
    private fun theWordIsClearOfTheKnot(shot: String) {
        open()
        val mic = hasContentDescription("Record a voice message")
        val button = rule.onNode(mic).fetchSemanticsNode().boundsInRoot
        rule.onNode(mic).performTouchInput { down(center) }
        try {
            rule.idleUntil(5_000) { rule.onAllNodes(hasTestTag("lock")).fetchSemanticsNodes().isNotEmpty() }
            rule.shot(shot)
            val word = rule.onNode(hasTestTag("lock")).fetchSemanticsNode().boundsInRoot
            val dp = rule.density.density
            val knot = button.top - (75 + 9) * dp // its middle, and how far it reaches when the finger is there
            assertTrue("the word ends at ${word.bottom}, the knot begins at $knot", word.bottom <= knot)
            assertTrue("the word $word leaves the screen", word.left >= 0 && word.right <= rule.activity.window.decorView.width)
        } finally { rule.onNode(mic).performTouchInput { up() } }
    }

    @Test fun theWordLockIsReadWhileTheButtonIsHeld() = theWordIsClearOfTheKnot("record-5-held")

    @Config(qualifiers = "w360dp-h800dp-xhdpi", fontScale = 2f)
    @Test fun theWordLockIsReadInLargeText() = theWordIsClearOfTheKnot("record-6-held-large")

    private val key = hasContentDescription("Record a voice message")
    private fun held() { rule.onNode(key).performTouchInput { down(center); advanceEventTime(400) }; rule.see("Slide to cancel") }
    private fun goes(x: Int, y: Int = 0) = rule.onNode(key).performTouchInput { val d = density; repeat(8) { moveBy(androidx.compose.ui.geometry.Offset(x * d / 8, y * d / 8)) } }
    private fun nothingWent() {
        rule.see("Record a voice message")
        Thread.sleep(800); rule.waitForIdle()
        assertTrue("nothing went", rule.work { e.dao.latest(other.id, 20) }.none { it.files.isNotEmpty() })
    }
    private fun noDraft() = assertEquals("and nothing waits", emptySet<String>(), voice.drafts.chats.value)

    /** From half the way on the line says that letting go cancels, and then it must. It was sent. */
    @Test fun lettingGoAfterSlidingLeftSendsNothing() {
        open(); held(); goes(-50)
        rule.see("Let go to cancel")
        rule.shot("record-7-let-go")
        rule.onNode(key).performTouchInput { up() }
        rule.see("Not sent. The recording is deleted.")
        nothingWent(); noDraft()
    }

    @Test fun slidingAllTheWayCancelsUnderTheFinger() {
        open(); held(); goes(-90)
        rule.see("Not sent. The recording is deleted.")
        rule.onNode(key).performTouchInput { up() }
        nothingWent(); noDraft()
    }

    /** A thumb moves in a bow: far to the left and also far up is still to the left. It was recorded on, hands free. */
    @Test fun aBowToTheLeftCancelsAndDoesNotLock() {
        open(); held(); goes(-78, -70)
        rule.gone("Delete the recording")
        rule.onNode(key).performTouchInput { up() }
        nothingWent(); noDraft()
    }

    @Test fun aBowUpwardLocks() {
        open(); held(); goes(-40, -80)
        rule.see("Delete the recording")
        rule.onNode(key).performTouchInput { up() }
        rule.see("Stop and listen")
    }

    /** Thought better of it: back to the button, and it is sent as always. */
    @Test fun whoSlidesBackStillSends() {
        open(); held(); goes(-60); rule.see("Let go to cancel"); goes(60); rule.see("Slide to cancel")
        rule.onNode(key).performTouchInput { up() }
        rule.work { until("the voice message arrives") { other.e.dao.latest(me, 20).any { m -> m.files.any { it.kind == FileKind.VOICE } } } }
    }

    /** Android's own Back begins at the same edge and takes the finger away: the recording ran on, and the next touch sent it. */
    @Test fun aFingerTakenAwayNeverSends() {
        open(); held(); goes(-20)
        rule.onNode(key).performTouchInput { cancel() }
        rule.see("Send the voice message") // it waits, to be heard or thrown away
        drafted()
        assertTrue("nothing went", rule.work { e.dao.latest(other.id, 20) }.none { it.files.isNotEmpty() })
    }

    /** The words ran over the running time as the finger went to the left. */
    private fun theTimeStaysClear(shot: String) {
        open(); held()
        fun look(at: String) {
            rule.waitForIdle()
            val time = rule.onNode(hasTestTag("recorded")).fetchSemanticsNode().boundsInRoot
            val words = rule.onNode(hasTestTag("cancel")).fetchSemanticsNode().boundsInRoot
            assertTrue("$at: the words begin at ${words.left}, the time ends at ${time.right}", words.left >= time.right)
            assertTrue("$at: the time $time is whole", time.left >= 0 && time.width > 0)
            assertTrue("$at: the words end at ${words.right}", words.right <= rule.onNode(key).fetchSemanticsNode().boundsInRoot.left + 1)
            rule.shot("$shot-$at")
        }
        look("still"); goes(-34); look("on-the-way"); goes(-40); look("nearly")
        rule.onNode(key).performTouchInput { up() }
        nothingWent()
    }

    @Test fun theWordsNeverLieOverTheTime() = theTimeStaysClear("record-8-slide")

    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    @Test fun theWordsNeverLieOverTheTimeOnASmallPhone() = theTimeStaysClear("record-9-slide-small")

    @Config(qualifiers = "w360dp-h800dp-xhdpi", fontScale = 2f)
    @Test fun theWordsNeverLieOverTheTimeInLargeText() = theTimeStaysClear("record-10-slide-large")

    @Test fun backWhileRecordingAsksAndKeeps() {
        open()
        tapToRecord()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.see("Keep the recording?")
        rule.shot("record-4-back")
        rule.tap("Keep")
        rule.see("Voice draft")
        drafted()
    }

    /** Android ends a recording when the screen goes dark; hands free it can take minutes without a touch. */
    @Test fun theScreenStaysOnWhileRecordingHandsFree() {
        fun lit(v: android.view.View): Boolean = v.keepScreenOn || v is android.view.ViewGroup && (0 until v.childCount).any { lit(v.getChildAt(it)) }
        open()
        val page = rule.activity.window.decorView
        assertFalse("not while nothing is recorded", rule.runOnUiThread<Boolean> { lit(page) })
        tapToRecord()
        assertTrue(rule.runOnUiThread<Boolean> { lit(page) })
        rule.tap("Stop and listen")
        rule.see("Send the voice message")
        assertFalse("and it may go dark again", rule.runOnUiThread<Boolean> { lit(page) })
    }

    /** The other person ends the connection while something is being said: sending fails, the voice does not get lost. */
    @Test fun aVoiceMessageThatCannotGoWaitsAsADraft() {
        open()
        tapToRecord()
        rule.mainClock.autoAdvance = false // the page has not heard of it yet
        rule.work { e.chats.remove(other.id) }
        rule.onNode(hasContentDescription("Send")).performSemanticsAction(SemanticsActions.OnClick)
        rule.mainClock.autoAdvance = true
        drafted()
        assertNotNull(rule.work { voice.drafts.get(other.id) })
        assertTrue("nothing went", rule.work { e.dao.latest(other.id, 20) }.none { it.files.isNotEmpty() })
    }

    @Test fun duringACallNothingIsRecordedAndItIsSaid() {
        open()
        rule.mainClock.autoAdvance = false // the chat is still on screen when the call begins
        app.graph.scope.launch { app.graph.calls.ring(other.id, false) }
        val end = System.currentTimeMillis() + 20_000
        while (!app.graph.calls.busy.value) { rule.waitForIdle(); Thread.sleep(20); check(System.currentTimeMillis() < end) { "no call" } }
        rule.onNode(hasContentDescription("Record a voice message")).performSemanticsAction(SemanticsActions.OnClick)
        rule.mainClock.autoAdvance = true
        rule.see("End the call first. Then you can record.")
        assertTrue(voice.drafts.chats.value.isEmpty())
        rule.runOnUiThread { app.graph.calls.hangUp() }
    }

    @Test fun leavingTheAppKeepsTheRecording() {
        open()
        tapToRecord()
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        drafted()
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.see("Send the voice message")
        assertNotNull(runBlocking { voice.drafts.get(other.id) })
        rule.tap("Throw away the voice draft")
        rule.idleUntil(10_000) { voice.drafts.chats.value.isEmpty() }
        rule.see("Record a voice message")
    }

    @Test fun pastedPicturesGoTogetherAsPictures() {
        open()
        fun png(name: String): Uri {
            val f = File(app.cacheDir, "$name.png")
            f.outputStream().use { Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF3B5D4A.toInt()) }.compress(Bitmap.CompressFormat.PNG, 100, it) }
            return Uri.fromFile(f)
        }
        val clip = ClipData(ClipDescription("pictures", arrayOf("image/png")), ClipData.Item(png("one"))).apply { addItem(ClipData.Item(png("two"))) }
        app.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        rule.onAllNodes(hasSetTextAction()).onLast().performSemanticsAction(SemanticsActions.PasteText)
        rule.see("1 of 2")
        rule.shot("paste-two-pictures")
    }
}
