package app.relay

import android.app.Activity
import android.app.NotificationManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.view.WindowCompat
import androidx.test.core.app.ApplicationProvider
import app.relay.ai.Assistant
import app.relay.ai.MODELS
import app.relay.ai.Model
import app.relay.calls.Call
import app.relay.calls.Seat
import app.relay.calls.Stage
import app.relay.core.CallEnd
import app.relay.core.CallRow
import app.relay.core.Chats
import app.relay.core.Everyone
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.FileState
import app.relay.core.Message
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Export
import app.relay.ui.Outside
import app.relay.ui.Page
import app.relay.ui.Resume
import app.relay.ui.Spot
import app.relay.ui.Talk
import app.relay.ui.Turn
import app.relay.ui.Wallcloth
import app.relay.ui.Walls
import app.relay.work.Notifier
import app.relay.work.Voice
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException

/** Rare moments of the other pages: sharing, the assistant, files that go while they are looked at, chosen sounds, long lists, pickers and the lock. */
@RunWith(RobolectricTestRunner::class)
class PagesEdgesTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val me get() = e.me.value!!.id
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() {
        Talk.turns.clear()
        relay = Relay()
        other = rule.work { relay.join("Contact", "contact_one") }
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(app.phone, other) }
        rule.see("Chats")
    }
    @After fun tearDown() { Talk.turns.clear(); other.close(); app.phone.close(); relay.close() }

    private fun waitFor(what: String, ok: () -> Boolean) = try { rule.waitUntil(20_000) { rule.waitForIdle(); ok() } } catch (x: Throwable) { throw AssertionError("$what. There is: ${rule.words()}", x) }
    private fun go(p: Page) { rule.runOnUiThread { nav.home(); nav.go(p) }; rule.waitForIdle() }
    private fun talk() { rule.runOnUiThread { nav.talk(other.id) }; rule.see("Message") }
    private fun assistant() { rule.work { e.save { it.copy(ai = true) } }; rule.runOnUiThread { nav.home(); nav.tab = Spot.ASSISTANT }; rule.see("Runs on this phone. It reads") }
    private fun hears(text: String) = rule.work { other.e.chats.send(me, text).also { g -> until("it arrives") { e.dao.message(g) != null } } }
    private fun jpg(color: Int = 0xFF336699.toInt()) = ByteArrayOutputStream().also { Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    /** A file from the other person, here on this phone; its message. */
    private fun gets(kind: Int, mime: String, name: String, bytes: ByteArray): String = rule.work {
        other.e.chats.send(me, "", listOf(other.e.media.prepare(kind, mime, name) { it.write(bytes) })).also { g ->
            until("the file's message") { e.dao.files(g).isNotEmpty() }
            e.media.fetch(e.dao.files(g).single().id)
            until("the file is here") { e.dao.files(g).single().state == FileState.READY }
        }
    }
    private fun share(text: String, vararg to: String) = rule.arrives(Intent(app, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        .apply { to.firstOrNull()?.let { putExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID, it) } })
    private fun asked(): Intent { var i: Intent? = null; waitFor("a picker opens") { i = shadowOf(rule.activity).nextStartedActivityForResult?.intent; i != null }; return i!! }
    private fun answer(i: Intent, back: Uri?) = rule.runOnUiThread { shadowOf(rule.activity).receiveResult(i, if (back == null) Activity.RESULT_CANCELED else Activity.RESULT_OK, back?.let { Intent().setData(it) }) }

    // ---- sharing

    /** Shared, a chat ticked, then Android ended the app: what is shared next has nothing ticked. */
    @Test fun whatWasTickedForAnotherShareIsNotTickedAgain() {
        share("The first"); rule.see("Send to")
        rule.tap("Contact"); rule.see("Chosen")
        app.graph.lock.shown.value = true; rule.waitForIdle() // locked: the choice is kept for the way back
        (Outside::class.java.getDeclaredField("all").apply { isAccessible = true }.get(Outside) as HashMap<*, *>).clear() // the process ended: it knows nothing any more
        rule.runOnUiThread { nav.home() }
        app.graph.lock.shown.value = false; rule.waitForIdle()
        share("The second"); rule.see("Send to"); rule.see("Contact")
        assertFalse("nothing is chosen: ${rule.words()}", rule.words().contains("Chosen"))
    }

    @Test fun oneChatThatTakesNothingDoesNotStopTheOthers() {
        val g = rule.work { other.e.chats.createGroup("Choir", listOf(me)).also { g -> other.e.chats.setQuiet(g, true); until("the group, where only admins write") { e.dao.chat(g)?.let { Everyone.quiet(it.everyone) } == true } } }
        share("Rehearsal at eight"); rule.see("Send to")
        rule.tap("Choir"); rule.tap("Note to self"); rule.tap("Contact")
        rule.tap("Send to 3 chats")
        rule.see("Sent to 2 chats. 1 chat did not take it")
        assertEquals("only that one is still ticked", 1, rule.onAllNodes(hasContentDescription("Chosen"), useUnmergedTree = true).fetchSemanticsNodes().size)
        assertTrue(e.dao.latest(other.id, 5).any { it.message.body == "Rehearsal at eight" }); assertTrue(e.dao.latest(me, 5).any { it.message.body == "Rehearsal at eight" })
        assertTrue(e.dao.latest(g, 5).none { it.message.body == "Rehearsal at eight" })
        rule.tap("Send") // again, to the one: said, and nobody gets it twice
        rule.see("Only admins")
        assertEquals(1, e.dao.latest(other.id, 9).count { it.message.body == "Rehearsal at eight" })
    }

    @Test fun aSharedTextThatIsTooLongIsCutWithAWord() {
        share("a".repeat(Chats.MAX_TEXT + 500), other.id)
        rule.see("The shared text is longer than a message can be. The end was left out.")
        rule.tap("Send")
        waitFor("it goes") { e.dao.latest(other.id, 5).any { it.message.mine && it.message.body.length == Chats.MAX_TEXT } }
    }

    @Test fun aHiddenChatIsNotOfferedForSharing() {
        rule.work { e.chats.change(other.id) { it.copy(locked = true) } }
        share("For somebody"); rule.see("Send to"); rule.see("Note to self")
        assertFalse(rule.words(), rule.words().contains("Contact"))
        rule.write("Search", "Cont"); rule.waitForIdle()
        assertEquals("not by looking for it either", 0, rule.onAllNodes(hasText("Contact")).fetchSemanticsNodes().size)
    }

    // ---- the assistant

    /** A chat is hidden: what the assistant was asked about it goes from its page, and it is not offered inside that chat. */
    @Test fun theAssistantForgetsAChatThatIsHidden() {
        hears("The surprise is on Sunday")
        rule.work { e.save { it.copy(ai = true) } }
        talk(); rule.tap("More"); rule.see("Ask about this chat")
        rule.tap("Ask about this chat")
        rule.see("Reading: Contact")
        rule.runOnUiThread { Talk.turns += Turn(Assistant.Task.SUM, "Sum up Contact", "", other.id).apply { text = "A surprise is planned"; busy = false } }
        rule.see("A surprise is planned")
        rule.work { e.chats.change(other.id) { it.copy(locked = true) } }
        rule.gone("A surprise is planned")
        waitFor("no chat is read any more") { app.graph.assistant.scope.value == null }
        assertFalse(rule.words(), rule.words().contains("Contact"))
        rule.runOnUiThread { nav.home(); nav.talk(other.id) }; rule.see("Message"); rule.tap("More"); rule.see("Search")
        assertFalse("not offered: ${rule.words()}", rule.words().contains("Ask about this chat"))
    }

    @Test fun aDeletedMessageDoesNotStayReadableUnderAnAnswer() {
        val g = hears("The cake is in the kitchen")
        assistant()
        rule.write("Ask about your chats", "Where is the cake?"); rule.tap("Send")
        rule.see("From one message"); rule.see("The cake is in the kitchen")
        rule.work { other.e.chats.delete(listOf(other.e.dao.message(g)!!), everywhere = true) }
        rule.see("Message deleted")
        rule.gone("The cake is in the kitchen")
    }

    @Test fun whatWasTypedForTheAssistantWaitsThroughTheLockAndTheSettings() {
        assistant()
        rule.write("Ask about your chats", "When did we want to meet")
        app.graph.lock.shown.value = true; rule.waitForIdle(); app.graph.lock.shown.value = false; rule.waitForIdle()
        rule.see("When did we want to meet")
        rule.runOnUiThread { nav.go(Page.Settings("assistant")) }; rule.waitForIdle(); rule.runOnUiThread { nav.back() }
        rule.see("When did we want to meet")
    }

    /** Asked, and the keyboard is still there: the head of the page had left the talk a strip in which not even the question was whole. */
    @Test fun theAnswerIsSeenAtOnceAlsoOverTheKeyboard() {
        hears("The picnic is on Sunday at ten by the lake")
        assistant()
        rule.keyboard(300)
        rule.write("Ask about your chats", "When is the picnic?"); rule.tap("Send")
        waitFor("an answer") { Talk.turns.lastOrNull()?.busy == false }
        rule.shot("assistant-over-the-keyboard")
        assertTrue("the answer is whole in sight: ${rule.words()}", rule.whole("These messages fit your question"))
        assertTrue("and where it comes from", rule.whole("by the lake"))
        rule.keyboard(0); rule.shot("assistant-after-the-keyboard")
        assertTrue("the question too, once the keyboard is gone", rule.whole("When is the picnic?") && rule.whole("These messages fit your question"))
    }

    @Test fun theListFollowsAGrowingAnswerUntilThePersonScrollsUp() {
        assistant()
        val t = Turn(Assistant.Task.ASK, "Tell me a story", "", null)
        var n = 0
        fun grow(by: Int) = repeat(by) { n++; rule.runOnUiThread { t.text += "Line $n of the story.\n" }; rule.waitForIdle() }
        val list = rule.onNode(hasScrollToIndexAction())
        fun atEnd() = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].let { it.value() >= it.maxValue() }
        fun top() = rule.onNode(hasText("Line 1 of the story.", substring = true)).fetchSemanticsNode().positionInRoot.y
        rule.runOnUiThread { Talk.turns += t }
        grow(50)
        assertTrue("the list followed: the first of fifty lines has left at the top", top() < 0)
        assertTrue("its end is in sight", atEnd())
        list.performTouchInput { swipeDown() }; rule.waitForIdle()
        val stood = top()
        grow(10)
        assertEquals("nobody is pulled away from what they read", stood, top(), 1f)
        assertFalse(atEnd())
        repeat(4) { list.performTouchInput { swipeUp() }; rule.waitForIdle() }
        assertTrue("back at the end", atEnd())
        grow(10)
        assertTrue("it follows again", atEnd())
        list.performTouchInput { swipeDown() }; rule.waitForIdle()
        rule.runOnUiThread { Talk.turns += Turn(Assistant.Task.ASK, "And another", "", null).apply { text = "Once more."; busy = false } }; rule.waitForIdle()
        assertTrue("something new is always shown", rule.whole("Once more."))
    }

    @Test fun aQuestionOfSignsAloneIsAnsweredWithNothingFound() {
        hears("Good morning 🙂")
        assistant()
        rule.write("Ask about your chats", "🙂 ?!"); rule.tap("Send")
        rule.see("I found nothing about this in your chats.")
    }

    /** Voice can only be typed with Android's own recogniser: a model that hears recordings makes no "Speak" button. */
    @Test fun speakIsOnlyOfferedWhereTheRecogniserIs() {
        val m = MODELS.first { it.hears }
        val models = app.graph.assistant.models
        models.file(m).apply { parentFile!!.mkdirs(); writeText("model") }
        org.robolectric.shadows.ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(false)
        try {
            assistant()
            assertTrue("it writes voice messages down", app.graph.assistant.canHear); assertFalse(app.graph.assistant.ears.can)
            assertEquals("a button that only gives an error", 0, rule.onAllNodes(hasContentDescription("Speak")).fetchSemanticsNodes().size)
        } finally { models.drop(m) }
    }

    /** A model was stopped half way and is on no list any more: it can still be found and removed. */
    @Test fun aHalfModelThatIsOnNoListCanBeRemoved() {
        val models = app.graph.assistant.models
        val m = Model("old-one", "An older model", "", "http://127.0.0.1:9/", 900_000_000, "00", 1, 100)
        models.note(m); File(models.file(m).parentFile, "old-one.part").writeBytes(ByteArray(2_000))
        assertEquals(listOf("old-one"), models.begun().map { it.id })
        rule.work { e.save { it.copy(ai = true) } }
        go(Page.Settings("assistant"))
        rule.tap("Remove An older model"); rule.see("It frees"); rule.tap("Remove")
        waitFor("nothing of it is left") { models.started(m) == 0L && models.begun().isEmpty() }
    }

    // ---- what is looked at goes away

    @Test fun aPictureAndADocumentDeletedWhileTheyAreOpenCloseTheirPages() {
        val p = gets(FileKind.IMAGE, "image/jpeg", "", jpg())
        go(Page.Viewer(e.dao.files(p).single().id, other.id)); rule.see("Photo")
        rule.work { other.e.chats.delete(listOf(other.e.dao.message(p)!!), everywhere = true) }
        rule.see("This was deleted."); rule.see("Chats")
        val d = gets(FileKind.FILE, "application/pdf", "Plan.pdf", ByteArray(4_000) { 32 })
        go(Page.Look(e.dao.files(d).single().id)); rule.see("Plan")
        rule.work { other.e.chats.delete(listOf(other.e.dao.message(d)!!), everywhere = true) }
        rule.see("This was deleted."); rule.see("Chats")
        assertEquals(Page.Home, nav.stack.last())
    }

    /** One of three goes while another is looked at: the page stays where it is. */
    @Test fun anotherPictureDeletedLeavesTheOneThatIsLookedAt() {
        val all = listOf(0xFF992222, 0xFF229922, 0xFF222299).map { gets(FileKind.IMAGE, "image/jpeg", "", jpg(it.toInt())) }
        go(Page.Viewer(e.dao.files(all[1]).single().id, other.id)); rule.see("Photo")
        rule.work { other.e.chats.delete(listOf(other.e.dao.message(all[0])!!), everywhere = true); until("gone") { e.dao.message(all[0])!!.deleted } }
        rule.waitForIdle(); Thread.sleep(300); rule.waitForIdle()
        assertTrue("still open", nav.stack.last() is Page.Viewer); assertFalse(rule.words().contains("This was deleted."))
    }

    @Test fun aPictureThatIsNoPictureSaysSo() {
        val p = gets(FileKind.IMAGE, "image/jpeg", "", ByteArray(5_000) { (it * 31 % 251).toByte() })
        go(Page.Viewer(e.dao.files(p).single().id, other.id))
        rule.see("This picture is damaged and cannot be shown.")
    }

    // ---- sounds and wallpapers

    /** The sound picked for messages, and the one of a chat, are deleted from the phone: messages are heard again, with the app's own. */
    @Test fun aChosenSoundThatWasDeletedIsReplacedAndSaid() {
        val android = app.getSystemService(NotificationManager::class.java)
        fun sound(prefix: String) = android.notificationChannels.filter { it.id.startsWith(prefix) }.map { it.sound }
        Robolectric.setupContentProvider(Bell::class.java, "bell.test"); Bell.there = true
        val bell = Uri.parse("content://bell.test/ding.ogg"); val loom = Uri.parse("android.resource://${app.packageName}/raw/v_loom")
        rule.work { e.save { it.copy(messageTone = "$bell", messageRound = it.messageRound + 1) }; e.chats.change(other.id) { it.copy(tone = "$bell", toneRound = 1) } }
        waitFor("the chosen one is used") { sound("${Notifier.MESSAGES}.") == listOf(bell) }
        hears("The first"); waitFor("and the chat's own") { sound("chat.") == listOf(bell) || android.notificationChannels.any { it.id.contains(other.id) && it.sound == bell } }
        Bell.there = false
        hears("The second")
        rule.see("The sound you chose for messages is no longer on this phone. Loom plays instead.")
        assertEquals(Voice.LOOM.key, e.settings.value.messageTone)
        waitFor("both are heard again") { sound("${Notifier.MESSAGES}.") == listOf(loom) && android.notificationChannels.filter { it.id.contains(other.id) }.map { it.sound } == listOf(loom) }
        assertEquals(Voice.LOOM.key, rule.work { e.dao.chat(other.id) }!!.tone)
    }

    /** One that the app merely may not read is left alone: Android itself may still play it. */
    @Test fun aSoundThatOnlyAndroidMayReadStays() {
        Robolectric.setupContentProvider(Bell::class.java, "bell.test"); Bell.there = true; Bell.shut = true
        try {
            rule.work { e.save { it.copy(messageTone = "content://bell.test/ding.ogg") }; app.graph.notifier.lost(e) }
            assertEquals("content://bell.test/ding.ogg", e.settings.value.messageTone)
        } finally { Bell.shut = false }
    }

    @Test fun aChatsWallpaperGoesWithItAndALostPhotoLeavesPlainGround() {
        val walls = Walls.of(app); val dir = File(app.filesDir, "wallpaper")
        val photo = Bitmap.createBitmap(30, 20, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF7FB2E5.toInt()) }
        rule.work { walls.set(other.id, Wallcloth.PHOTO, photo) }
        assertEquals(1, dir.listFiles()!!.size)
        dir.listFiles()!!.single().writeBytes(ByteArray(50)) // damaged
        hears("Readable all the same")
        talk(); rule.see("Readable all the same")
        assertNull(rule.work { walls.photo(other.id) })
        rule.work { e.chats.clear(other.id, true) }
        waitFor("its photo and its name are gone") { dir.listFiles()!!.isEmpty() && other.id !in walls.choice.value }
        assertTrue("not in the settings either", app.getSharedPreferences("wallpaper", 0).all.isEmpty())
    }

    // ---- long lists

    @Test fun longListsHaveMoreAndSaySo() {
        rule.work { e.tx {
            repeat(60) { i -> add(Message(guid = "f$i", chat = other.id, sender = other.id, mine = false, at = 1_000_000L + i, body = "")); add(FileRow(message = "f$i", kind = FileKind.FILE, mime = "application/pdf", name = "report-$i.pdf", size = 100, key = "", state = FileState.REMOTE)) }
            repeat(305) { i -> add(Message(guid = "l$i", chat = other.id, sender = other.id, mine = false, at = 2_000_000L + i, body = "https://example.org/page$i")) }
            repeat(505) { i -> put(CallRow("c$i", other.id, other.id, false, false, 3_000_000L + i * 60_000, 3_000_000L + i * 60_000, 3_000_000L + i * 60_000 + 5_000, CallEnd.DONE)) }
        } }
        fun list() = rule.onAllNodes(hasScrollToIndexAction()).onLast()
        rule.tap("Search"); rule.write("", "report-"); rule.see("FILES, THE NEWEST 50")
        list().performScrollToNode(hasText("Show more files")); rule.tap("Show more files")
        list().performScrollToNode(hasText("report-0.pdf"))
        rule.runOnUiThread { nav.home(); nav.tab = Spot.CALLS }; rule.see("Calls")
        list().performScrollToNode(hasText("Show more")); rule.tap("Show more")
        waitFor("no more of them") { runCatching { list().performScrollToNode(hasText("Show more")) }.isFailure }
        val links = rule.work { e.dao.linksFlow(other.id, 301).first() }
        assertEquals("one more than is shown says that there are more", 301, links.size)
    }

    // ---- saving a chat outside

    /** One file cannot be read any more: the others and the words go in, and it is counted. */
    @Test fun anUnreadableFileDoesNotStopTheExport() {
        hears("Here is the plan")
        val bad = gets(FileKind.IMAGE, "image/jpeg", "", jpg()); gets(FileKind.IMAGE, "image/jpeg", "", jpg(0xFF884400.toInt()))
        assertTrue(e.files.file(e.dao.files(bad).single().path!!).delete())
        val out = ByteArrayOutputStream()
        val left = rule.work { Export.write(e, other.id, out) }
        val names = ArrayList<String>(); var text = ""
        java.util.zip.ZipInputStream(out.toByteArray().inputStream()).use { z -> while (true) { val x = z.nextEntry ?: break; names += x.name; if (x.name == "chat.txt") text = z.readBytes().decodeToString() } }
        assertEquals(1, left); assertEquals(1, names.count { it.startsWith("media/") })
        assertTrue(text, "Here is the plan" in text && "(photo could not be read)" in text)
    }

    /** The place fills up while the chat is saved: it is said, and no half file stays there. */
    @Test fun anExportThatFindsNoRoomLeavesNoHalfFile() {
        hears("Here is the plan")
        Robolectric.setupContentProvider(FullShelf::class.java, "shelf.test"); FullShelf.deleted = 0
        go(Page.Info(other.id)); rule.tap("Export the chat"); rule.tap("Another place")
        val i = asked()
        assertTrue("gone to choose a place: the lock knows", app.graph.lock.tripping)
        answer(i, Uri.parse("content://shelf.test/document/chat.zip"))
        waitFor("the half file is taken away") { FullShelf.deleted == 1 }
        assertFalse("not called done: ${rule.words()}", rule.words().contains("The chat was exported"))
        assertFalse(app.graph.lock.tripping)
    }

    // ---- the lock, and the way back

    /** "Lock at once": choosing a picture for the wallpaper is a way out and back, not an absence. */
    @Test fun choosingAPictureDoesNotLockTheApp() {
        rule.work { e.save { it.copy(lock = true, lockAfter = 0) } }
        app.graph.lock.shown.value = false
        go(Page.Settings("look")); rule.tap("Wallpaper"); rule.see("For all chats, on this phone.")
        rule.tap("Your photo"); rule.tap("Use Android's window")
        val i = asked()
        assertTrue("the lock knows of it", app.graph.lock.tripping)
        rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2)) // Android calls an app left only after a moment
        answer(i, null)
        rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        assertFalse(app.graph.lock.tripping)
        // Nothing chosen: that is an absence like any other, and "at once" means at once.
        assertTrue(app.graph.lock.shown.value)
    }

    /** The only chat is hidden: the row for it stands over the empty page, and the last button of that page was cut off by the bar below. The size is that of a small phone without its clock and its line for the finger. */
    @org.robolectric.annotation.Config(qualifiers = "w360dp-h592dp-xhdpi") @Test fun theEmptyPageLeavesRoomForTheRowOfHiddenChats() {
        rule.work { e.chats.change(other.id) { it.copy(locked = true) } }; rule.runOnUiThread { nav.home() }
        rule.see("No threads yet"); rule.see("Hidden chats"); rule.shot("hidden-and-empty")
        for (name in listOf("Invite someone", "Scan an invitation")) {
            val n = rule.onAllNodes(hasText(name) and hasClickAction()).onLast().fetchSemanticsNode()
            assertEquals("$name is cut off", n.size.height.toFloat(), n.boundsInRoot.height, 1f)
        }
    }

    /** Android's own three buttons stood in the middle of the words that scroll away under them. */
    @Test fun nothingShowsBetweenAndroidsButtons() {
        val d = app.resources.displayMetrics.density
        /** How far what is drawn in the lowest [high] dp is from the colour that is there most. */
        fun mixed(high: Int): Int {
            rule.waitForIdle(); val f = File.createTempFile("buttons", ".png"); captureScreenRoboImage(f.path); val b = android.graphics.BitmapFactory.decodeFile(f.path)
            val px = (high * d).toInt() - 4; val all = IntArray(b.width * px).also { b.getPixels(it, 0, b.width, 0, b.height - px, b.width, px) }; val ground = all.toList().groupingBy { it }.eachCount().maxByOrNull { it.value }!!.key
            return all.maxOf { p -> listOf(16, 8, 0).maxOf { s -> kotlin.math.abs((p shr s and 255) - (ground shr s and 255)) } }
        }
        for (theme in listOf(Theme.LIGHT, Theme.DARK)) {
            rule.work { e.save { it.copy(theme = theme) } }
            go(Page.Settings("notifications")); rule.see("Notifications")
            rule.buttons(48, bare = true); assertTrue("words lie there, theme $theme: ${mixed(48)}", mixed(48) > 120)
            rule.buttons(48); rule.shot("under-the-buttons-$theme"); val far = mixed(48); assertTrue("words show between the buttons, theme $theme: $far", far <= 24)
            rule.runOnUiThread { nav.back() }; rule.waitForIdle()
        }
    }

    /** During a call its green line stands under the clock. The page below it left the room of the clock free a second time, and the clock was dark on dark green. */
    @Test fun aPageBeginsRightBelowTheLineOfACall() {
        val d = app.resources.displayMetrics.density
        fun head() = rule.onAllNodes(hasText("New chat")).onFirst().fetchSemanticsNode().boundsInRoot.top / d
        fun line() = rule.onAllNodes(SemanticsMatcher("the line of the call") { n -> n.config.getOrNull(SemanticsActions.OnClick)?.label == "Return to the call" }).onFirst().fetchSemanticsNode().boundsInRoot
        fun bars() = rule.activity.window.let { w -> WindowCompat.getInsetsController(w, w.decorView) }
        for (theme in listOf(Theme.LIGHT, Theme.DARK)) {
            val day = theme == Theme.LIGHT
            rule.work { e.save { it.copy(theme = theme) } }
            go(Page.NewChat); rule.see("New chat"); rule.clock(32) // a page of paper
            val free = head() - 32
            assertEquals("signs without a call, theme $theme", day, bars().isAppearanceLightStatusBars)
            rule.runOnUiThread { app.graph.calls.now.value = Call("c1", other.id, false, true, other.id, "Contact", null, e.now(), false).also { it.seats += Seat(other.id, "Contact", null); it.stage = Stage.ON } }
            rule.waitForIdle()
            rule.shot("under-the-call-$theme")
            assertEquals("the line begins at the top", 0f, line().top, 1f)
            assertEquals("room between the line and the head of the page, theme $theme", free, head() - line().bottom / d, 1f)
            assertEquals("signs on the line, theme $theme", !day, bars().isAppearanceLightStatusBars) // white on dark green by day, dark on light green at night
            assertEquals("signs at the bottom, theme $theme", day, bars().isAppearanceLightNavigationBars)
            // A page on colour has a wish of its own; the line stays the line, also after that page has gone.
            rule.runOnUiThread { nav.go(Page.NewStatus(false)) }; rule.waitForIdle()
            assertEquals("signs on the line over a page on colour, theme $theme", !day, bars().isAppearanceLightStatusBars)
            rule.runOnUiThread { nav.back() }; rule.waitForIdle()
            assertEquals("signs on the line after it, theme $theme", !day, bars().isAppearanceLightStatusBars)
            rule.runOnUiThread { app.graph.calls.now.value = null }; rule.waitForIdle()
            assertEquals("the page has its place again, theme $theme", free, head() - 32, 1f)
            assertEquals("signs after the call, theme $theme", day, bars().isAppearanceLightStatusBars)
        }
    }

    /** A small phone: the button under the wallpapers is in sight without a push, and the groups of the safety code stand whole, for whoever reads them out. */
    @Config(qualifiers = "w360dp-h592dp-xhdpi") @Test fun aSmallPhoneShowsTheWallpaperButtonAndWholeDigits() {
        rule.runOnUiThread { nav.go(Page.Safety(other.id)) }; rule.see("I compared the digits"); assertEquals(emptyList<String>(), rule.crooked()); rule.shot("small-safety")
        rule.runOnUiThread { nav.home(); nav.go(Page.Settings("look")) }; rule.tap("Wallpaper"); rule.see("Set for all chats"); rule.shot("small-wallpaper")
        val cut = ArrayList<String>()
        fun whole(what: String) = rule.onAllNodes(hasText(what) and hasClickAction()).onLast().fetchSemanticsNode().let { n -> if (n.boundsInRoot.height < n.size.height - 1f) cut += "$what: ${n.boundsInRoot.height} of ${n.size.height}" }
        whole("Set for all chats")
        rule.runOnUiThread { nav.home(); nav.go(Page.Vault) }; rule.see("Choose a PIN"); rule.shot("small-vault-first"); whole("Choose a PIN")
        assertEquals("cut off", emptyList<String>(), cut)
    }

    /** 360 x 640 dp less Android's bar with three buttons: the example kept its full height there, and the names under the wallpapers were cut through the middle. */
    @Config(qualifiers = "w360dp-h566dp-xhdpi") @Test fun theNamesUnderTheWallpapersStandWhole() {
        fun whole(what: String) = rule.onAllNodes(hasText(what), useUnmergedTree = true).onLast().fetchSemanticsNode().let { n -> assertTrue("$what: ${n.boundsInRoot.height} of ${n.size.height}", n.size.height > 0 && n.boundsInRoot.height >= n.size.height - 1f) }
        rule.runOnUiThread { nav.go(Page.Settings("look")) }; rule.tap("Wallpaper"); rule.see("Set for all chats"); rule.shot("small-wallpaper-buttons"); whole("Plain weave"); whole("Set for all chats"); whole("Yes. Leaving at noon.")
        // One of a single chat has a second button below, and that one was cut through the middle as well.
        rule.work { Walls.of(app).set(other.id, Wallcloth.TWILL, null) }
        rule.runOnUiThread { nav.home(); nav.go(Page.Info(other.id)) }; rule.see("Wallpaper"); rule.tap("Wallpaper"); rule.see("Plain weave"); rule.shot("small-wallpaper-chat"); whole("Plain weave"); whole("Yes. Leaving at noon."); whole("Set for this chat"); whole("Use the one for all chats")
    }

    /** A sheet with more in it than fits, on the smallest phone with the largest text: the last button is still reached. */
    @Config(qualifiers = "w320dp-h480dp-xhdpi", fontScale = 2f) @Test fun theLastButtonOfALongSheetIsReached() {
        fun last(text: String) { rule.see(text); rule.onAllNodes(hasText(text) and hasClickAction()).onLast().performScrollTo().assertIsDisplayed() }
        rule.runOnUiThread { nav.go(Page.Settings("privacy")) }
        rule.tap("Delete my account"); rule.see("Delete your account?"); rule.write("Type DELETE", "DELETE"); last("Delete everything"); rule.shot("sheet-long-delete")
        rule.runOnUiThread { nav.home(); nav.go(Page.Settings("look")) }
        rule.tap("Wallpaper"); last("Set for all chats"); rule.shot("sheet-long-wallpaper"); assertEquals("words broken in the middle", emptyList<String>(), rule.crooked())
    }

    /** The app's short messages stand at the bottom of the page, behind an open sheet: the sheet says them, too. */
    @Test fun whatIsSaidWhileASheetIsOpenIsSeen() {
        val g = rule.work { e.chats.createGroup("Circle", listOf(other.id)) }
        fun said(t: String) = rule.onAllNodes(hasText(t)).fetchSemanticsNodes(false).size
        rule.runOnUiThread { nav.go(Page.Info(g)) }
        rule.tap("Link"); rule.tap("Make a link"); rule.tap("Copy")
        rule.holds("on the page and on the sheet") { said("Copied") == 2 }; rule.shot("sheet-said")
        rule.tap("Close"); rule.holds("only on the page") { said("Copied") <= 1 }
    }

    @Test fun twoQuickTouchesOnTheArrowCloseOnePage() {
        rule.runOnUiThread { nav.go(Page.Settings()); nav.go(Page.Settings("look")) }
        rule.see("Wallpaper")
        val back = rule.onAllNodes(hasContentDescription("Back")).fetchSemanticsNodes().last().config[SemanticsActions.OnClick].action!!
        rule.runOnUiThread { back(); back() }
        rule.waitForIdle()
        assertEquals(Page.Settings(), nav.stack.last())
        rule.tap("Back")
        assertFalse("the next page closes with the next touch", nav.stack.last() == Page.Settings())
    }

    /** A drawing that was left on purpose is gone; one that the lock covered is there again. */
    @Test fun aDrawingLeftOnPurposeIsGone() {
        fun line() = rule.onNode(hasContentDescription("Drawing sheet")).performTouchInput { down(center); moveTo(center + Offset(60f, 40f)); up() }
        go(Page.Sketch(other.id)); rule.see("Draw with a finger"); line(); rule.gone("Draw with a finger")
        app.graph.lock.shown.value = true; rule.waitForIdle(); app.graph.lock.shown.value = false; rule.waitForIdle()
        rule.see("Drawing sheet"); assertFalse("still drawn", rule.words().contains("Draw with a finger"))
        rule.tap("Back"); rule.see("Leave the drawing?"); rule.tap("Leave")
        go(Page.Sketch(other.id)); rule.see("Draw with a finger")
    }

    /** Where films were left: only the two hundred newest, and never one of those instead of an old one. */
    @Test fun theOldestPlacesInFilmsAreForgottenFirst() {
        for (i in 1..205) { Resume.keep(app, "film-$i", 10_000L + i, 90_000); Thread.sleep(2) }
        assertEquals("the oldest are forgotten", 0L, Resume.at(app, "film-1")); assertEquals(0L, Resume.at(app, "film-4"))
        for (i in 6..205) assertEquals("film-$i", 10_000L + i, Resume.at(app, "film-$i"))
        Resume.keep(app, "film-6", 20_000, 90_000); Thread.sleep(2) // watched again: it is a new one now
        Resume.keep(app, "film-300", 5_000, 90_000); Resume.keep(app, "film-301", 5_000, 90_000)
        assertEquals(20_000L, Resume.at(app, "film-6"))
        Resume.keep(app, "film-6", 89_000, 90_000)
        assertEquals("seen to the end: forgotten", 0L, Resume.at(app, "film-6"))
    }
}

/** A sound on the phone that the test can take away. */
class Bell : ContentProvider() {
    companion object { @Volatile var there = true; @Volatile var shut = false }
    override fun onCreate() = true
    override fun openFile(u: Uri, mode: String): ParcelFileDescriptor {
        if (shut) throw SecurityException("not for you")
        if (!there) throw FileNotFoundException("No item at $u")
        val f = File(context!!.cacheDir, "bell.ogg").apply { writeBytes(ByteArray(100)) }
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun getType(u: Uri) = "audio/ogg"
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}

/** A place for files without any room: whatever is written there fails. */
class FullShelf : ContentProvider() {
    companion object { @Volatile var deleted = 0 }
    override fun onCreate() = true
    override fun openFile(u: Uri, mode: String): ParcelFileDescriptor = ParcelFileDescriptor.open(File(context!!.cacheDir, "full.zip").apply { writeBytes(ByteArray(0)) }, ParcelFileDescriptor.MODE_READ_ONLY) // each write is refused
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle { if ("deleteDocument" in method) deleted++; return Bundle() }
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun getType(u: Uri) = "application/zip"
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}
