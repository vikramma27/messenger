package app.relay

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.Call
import app.relay.core.Engine
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.FileState
import app.relay.core.Knot
import app.relay.core.KnotInside
import app.relay.core.KnotIs
import app.relay.core.Phone
import app.relay.core.Preview
import app.relay.core.Relay
import app.relay.core.ThreadBook
import app.relay.core.Threads
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Page
import app.relay.ui.Recorder
import app.relay.ui.Ways
import app.relay.work.Timers
import app.relay.worlds.LOOKS
import app.relay.worlds.firstDay
import app.relay.worlds.leftWords
import app.relay.worlds.threadState
import app.relay.worlds.today
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A countdown, touched as it is touched. */
@RunWith(RobolectricTestRunner::class)
class ThreadAppTest {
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
    @After fun tearDown() { app.graph.lock.shown.value = false; app.graph.calls.now.value = null; runCatching { b.close() }; runCatching { relay.close() } }

    private fun go(p: Page) { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(p) }; rule.waitForIdle() }
    private fun home() { rule.runOnUiThread { rule.activity.nav!!.home() }; rule.waitForIdle() }
    private fun titles() = notes.activeNotifications.mapNotNull { it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() }
    private fun words(t: String) = KnotInside(KnotInside.WORDS, t)
    private fun book(id: String) = rule.work { e.threads.of(b.id, id) }
    /** A picture with something on it. */
    private suspend fun Engine.photo(): FileRow { val p = Bitmap.createBitmap(640, 420, Bitmap.Config.ARGB_8888); for (y in 0 until 420) for (x in 0 until 640) p.setPixel(x, y, if ((x - 470) * (x - 470) + (y - 110) * (y - 110) < 3600) 0xFFFFD27A.toInt() else if (y > 250 + (x % 160 - 80) * (x % 160 - 80) / 90) 0xFF2F6B58.toInt() else 0xFF7FB2D8.toInt())
        return media.prepare(FileKind.IMAGE, "image/jpeg", width = 640, height = 420) { p.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
    /** The other one makes a countdown for this phone. */
    private fun theirs(first: Int, step: Int, vararg inside: Pair<KnotInside, Boolean>, knots: Int = inside.size, look: Int = 1, title: String = "Until we leave"): String {
        val id = rule.work { val p = b.e; val id = p.threads.plan(app.phone.id, title, look, (0 until knots).map { p.now() + (first + it * step) * 1000L }, true, false, false); inside.forEachIndexed { i, (x, lock) -> p.threads.fill(app.phone.id, id, i, x, lock, if (x.kind == KnotInside.PICTURE) p.photo() else null) }; p.threads.start(app.phone.id, id); id }
        rule.holds("it came") { book(id)?.knots?.size == inside.size && rule.work { e.dao.message(id) } != null }; return id
    }
    private fun pictureIsHere(id: String, n: Int) { val part = book(id)!!.knots.getValue(n).part; rule.holds("the picture is here") { rule.work { e.tx { files(part) } }.singleOrNull()?.state == FileState.READY } }
    /** Goes down the list to [text]. */
    private fun down(text: String) { rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text, substring = true)); rule.see(text) }
    private fun state(id: String, n: Int) = book(id)!!.state(n, e.now(), app.phone.id)

    @Test fun aCountdownIsMadeFilledAndSent() {
        go(Page.Talk(b.id)); rule.tap("Attach"); rule.tap("Countdown"); rule.see("A new countdown"); rule.tap("Trip"); rule.see("Until we leave"); rule.tap("One knot less"); rule.shot("thread-1-form"); rule.tap("Go on to the knots")
        rule.see("Touch a knot and tie something in"); val d = rule.work { e.threads.booksFlow(b.id).first() }.single(); assertTrue(d.draft); assertEquals(1, d.look); assertTrue(rule.words(), "Start it and send it" in rule.words())
        rule.tap("Empty. Touch to tie something in"); rule.write("Your words", "Pack the warm socks"); rule.shot("thread-2-sheet"); rule.tap("Tie it in"); rule.see("Words: Pack the warm socks"); rule.tap("Empty. Touch to tie something in"); rule.tap("Poll"); rule.write("Your question", "Window or aisle?"); rule.write("Choice 1", "Window"); rule.write("Choice 2", "Aisle"); rule.tap("Tie it in"); rule.see("A poll: Window or aisle?")
        rule.shot("thread-3-draft"); rule.tap("Start it and send it"); rule.holds("there") { rule.work { b.e.threads.of(app.phone.id, d.id) }?.knots?.size == 2 }; rule.see("The next knot opens in"); rule.shot("thread-4-running")
        go(Page.Talk(b.id)); rule.see("Until we leave"); rule.see("The next knot opens in"); rule.shot("thread-5-chat")
    }
    @Test fun aKnotIsDrawnOpenByFinger() {
        val id = theirs(6, 900, words("Good morning! Today we choose the way.") to false, words("Later") to false); go(Page.Thread(b.id, id)); rule.holds("its day") { state(id, 0) == KnotIs.READY }; val open = rule.see("Open the knot"); rule.shot("thread-6-ready")
        val r = open.fetchSemanticsNode().boundsInRoot; val k = app.resources.displayMetrics.density; val at = Offset(r.center.x, r.top - 85 * k)
        rule.onRoot().performTouchInput { down(at); repeat(6) { moveBy(Offset(0f, 12 * k), 30) } }; rule.waitForIdle(); rule.shot("thread-7-drawn"); assertEquals("not yet", KnotIs.READY, state(id, 0)); rule.onRoot().performTouchInput { repeat(10) { moveBy(Offset(0f, 12 * k), 30) }; up() }
        rule.see("Good morning! Today we choose the way."); assertEquals(KnotIs.OPEN, state(id, 0)); rule.mainClock.advanceTimeBy(2_000); rule.shot("thread-8-open"); assertEquals(KnotIs.SHUT, state(id, 1))
    }
    @Test fun aQuestionIsAnsweredAndThenTheNextOpens() {
        val id = theirs(5, 1, KnotInside(KnotInside.QUESTION, "Where did we meet?") to true, KnotInside(KnotInside.PICTURE, "There!") to false, KnotInside(KnotInside.POLL, "Again?", options = listOf("Yes", "Of course")) to false)
        rule.holds("all days") { state(id, 0) == KnotIs.READY && state(id, 2) != KnotIs.SHUT && book(id)!!.knots.values.all { it.key.isNotEmpty() } }; go(Page.Thread(b.id, id)); rule.see("Answer the question before it first"); rule.onAllNodes(hasText("Open the knot")).onFirst().performClick(); rule.write("Your answer", "By the sea"); rule.tap("Answer"); rule.holds("open") { state(id, 1) == KnotIs.READY || state(id, 1) == KnotIs.OPEN }
        rule.work { until("they read it") { b.e.threads.saidFlow(app.phone.id, id).first()[0].orEmpty().any { it.text == "By the sea" } } }; rule.work { e.threads.open(b.id, id, 1); e.threads.open(b.id, id, 2) }; rule.see("There!"); pictureIsHere(id, 1); down("Of course"); rule.tap("Of course"); down("1 of 1"); rule.mainClock.advanceTimeBy(2_000); rule.shot("thread-9-all")
        down("Look back at all of it"); rule.tap("Look back at all of it"); rule.see("3 of 3 knots are open"); rule.shot("thread-10-keepsake"); rule.tap("Send the picture to a chat"); rule.see("Send to"); val made = java.io.File(app.noBackupFilesDir, "camera").listFiles()!!.filter { it.extension == "jpg" }.maxBy { it.lastModified() }; made.copyTo(java.io.File("build/shots/thread-11-picture.jpg"), true)
        val p = android.graphics.BitmapFactory.decodeFile(made.path); assertEquals(1080, p.width); assertTrue("${p.height}", p.height in 1080..5400)
    }
    @Test fun itIsToldQuietlyAndAHiddenChatSaysNothing() {
        home(); val id = theirs(5, 900, words("Secret words") to false, words("x") to false); rule.holds("told", 30) { "A knot can be opened" in titles() }
        fun all() = notes.activeNotifications.joinToString { "${it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)} ${it.notification.extras.getCharSequence(Notification.EXTRA_TEXT)}" }
        assertTrue(all(), "Until we leave" in all() && "Secret words" !in all()); rule.work { e.threads.open(b.id, id, 0) }; rule.holds("gone once it is open") { "A knot can be opened" !in titles() }
        rule.work { e.chats.change(b.id) { it.copy(locked = true) } }; notes.cancelAll(); theirs(5, 900, words("Hidden words") to false, title = "Very private"); rule.holds("without a name", 30) { "A knot of a countdown can be opened" in titles() }; assertTrue(all(), "private" !in all() && "Host" !in all())
        rule.work { e.chats.change(b.id) { it.copy(locked = false) }; e.save { it.copy(preview = Preview.NAME) } }; notes.cancelAll(); theirs(5, 900, words("Named") to false, title = "Not shown"); rule.holds("only where", 30) { "A knot can be opened" in titles() }; assertTrue(all(), "Not shown" !in all() && "Host" in all())
    }
    @Test fun theAlarmLetsTheKeyGo() {
        val id = rule.work { val id = e.threads.plan(b.id, "Soon", 0, listOf(e.now() + 5_000), true, false, false); e.threads.fill(b.id, id, 0, words("Now")); e.threads.start(b.id, id); assertTrue("an alarm is due", e.threads.next()!! <= System.currentTimeMillis() + 6_000); id }
        rule.work { until("there") { b.e.threads.of(app.phone.id, id)?.knots?.size == 1 }; kotlinx.coroutines.delay(5_000); Timers.wake(app) { e }; until("the key is there") { b.e.threads.of(app.phone.id, id)!!.knots.getValue(0).key.isNotEmpty() } }
    }
    @Test fun whatIsDeletedIsSaidOnItsPage() { val id = theirs(600, 600, words("x") to false); go(Page.Thread(b.id, id)); rule.see("Until we leave"); rule.work { b.e.chats.delete(listOf(b.e.dao.message(id)!!), true) }; rule.see("This countdown is no longer on this phone.") }
    @Test fun itIsEndedAndThrownAway() {
        val id = rule.work { val id = e.threads.plan(b.id, "Soon", 0, listOf(e.now() + 600_000), true, false, false); e.threads.fill(b.id, id, 0, words("Never")); id }; go(Page.Thread(b.id, id)); rule.tap("Start it and send it"); rule.holds("sent") { book(id)?.draft == false }; rule.tap("More"); rule.tap("End it early"); rule.tap("End it"); rule.see("This countdown was ended early"); rule.holds("ended") { rule.work { b.e.threads.of(app.phone.id, id) }?.let { it.stopped > 0 && it.knots.isEmpty() } == true }
        val d = rule.work { e.threads.plan(b.id, "Draft", 0, listOf(e.now() + 600_000), true, false, false) }; go(Page.NewThread(b.id)); rule.tap("Draft"); rule.tap("More"); rule.tap("Throw it away"); rule.tap("Throw away"); rule.holds("gone") { book(d) == null }
    }

    // ---- a voice

    private fun back() { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
    private fun turn() { rule.activityRule.scenario.recreate(); rule.waitForIdle() }
    private fun recorded() = app.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("voice") && it.name.endsWith(".ogg") }
    private val tape = ByteArray(4_000) { (it % 97).toByte() }
    /** A countdown that nobody has got yet, with its first knot under the finger. */
    private fun sheet(first: Long = 6_000_000, start: Boolean = false): String {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO); recorded().forEach { it.delete() }; val id = rule.work { val id = e.threads.plan(b.id, "Soon", 0, listOf(e.now() + first, e.now() + first + 6_000_000), true, false, false); if (start) { e.threads.fill(b.id, id, 1, words("x")); e.threads.start(b.id, id) }; id }
        go(Page.Thread(b.id, id)); rule.see("Empty. Touch to tie something in"); rule.onAllNodes(hasText("Empty. Touch to tie something in", substring = true)).onFirst().performClick(); rule.see("Tie it in"); return id
    }
    private fun record() { rule.tap("Voice"); rule.tap("Record your voice"); rule.see("Recording 0:"); assertTrue("it records", FakeMic.all.last().millis > 0) }
    private fun assertMicIsBack() = rule.holds("the microphone is given back") { FakeMic.all.last().millis == 0L }

    @Test fun aVoiceIsRecordedTiedInAndHeardThere() {
        val id = sheet(20_000); record(); rule.shot("thread-12-records"); rule.tap("Recording"); rule.see("Your voice, 0:02"); assertMicIsBack(); rule.shot("thread-13-voice"); rule.tap("Tie it in"); rule.see("Your voice"); rule.holds("tied in") { book(id)?.knots?.size == 1 }; rule.holds("nothing readable is left lying") { recorded().isEmpty() }
        rule.tap("Start it and send it"); val far = app.phone.id; rule.work { until("fetched ahead", 40) { b.e.threads.of(far, id)?.knots?.get(0)?.let { k -> b.e.tx { files(k.part) }.singleOrNull()?.state == FileState.READY } == true }; until("its day", 40) { b.e.threads.of(far, id)!!.state(0, b.e.now(), b.id) == KnotIs.READY }; b.e.threads.open(far, id, 0) }
        val f = rule.work { val part = b.e.threads.of(far, id)!!.knots.getValue(0).part; b.e.tx { files(part) }.single() }; assertEquals(FileKind.VOICE, f.kind); assertEquals(2_500L, f.millis); assertTrue(f.wave.isNotEmpty()); assertTrue(tape.contentEquals(b.e.files.open(f.path!!, f.key).use { it.readBytes() }))
    }
    @Test fun aVoiceIsHeardOnceItsKnotIsOpen() {
        val id = rule.work { val p = b.e; val id = p.threads.plan(app.phone.id, "Until we leave", 1, listOf(p.now() + 5_000), true, false, false); p.threads.fill(app.phone.id, id, 0, KnotInside(KnotInside.VOICE, "Listen"), file = p.media.prepare(FileKind.VOICE, "audio/ogg", millis = 3_000, wave = Recorder.wave(listOf(10, 60, 90, 40))) { it.write(tape) }); p.threads.start(app.phone.id, id); id }
        rule.holds("it came") { book(id)?.knots?.size == 1 }; go(Page.Thread(b.id, id)); rule.holds("its day") { state(id, 0) == KnotIs.READY }; rule.tap("Open the knot"); rule.see("Listen"); pictureIsHere(id, 0); rule.tap("Play the voice"); rule.holds("it plays") { FakeSound.all.lastOrNull()?.playing == true }
        val s = FakeSound.all.last().source; val got = ByteArray(tape.size); assertEquals(tape.size.toLong(), s.size); assertEquals(tape.size, s.readAt(0, got, 0, got.size)); assertTrue(tape.contentEquals(got)); rule.see("Pause the voice"); rule.shot("thread-14-plays"); rule.tap("Pause the voice"); rule.holds("it rests") { !FakeSound.all.last().playing }
    }
    @Test fun theMicrophoneIsGivenBack() {
        sheet(); record(); rule.tap("Close sheet"); rule.gone("Tie it in"); assertMicIsBack(); rule.holds("nothing is kept of it") { recorded().isEmpty() }
        rule.onAllNodes(hasText("Empty. Touch to tie something in", substring = true)).onFirst().performClick(); record(); rule.tap("Clue"); assertMicIsBack(); rule.tap("Voice"); rule.see("Your voice, 0:02")
        rule.tap("Your voice, 0:02"); rule.see("Recording 0:"); rule.runOnUiThread { app.graph.calls.now.value = Call("c1", b.id, false, false, b.id, "Host", null, e.now(), false) }; assertMicIsBack(); rule.runOnUiThread { app.graph.calls.now.value = null }; rule.see("Your voice, 0:02"); /* the whole page is left */ back(); rule.holds("nothing is kept of it") { recorded().isEmpty() }
    }
    @Test fun aVoiceThatCannotBeTiedInIsNotLost() {
        sheet(9_000, start = true); record(); rule.tap("Recording"); rule.see("Your voice, 0:02"); rule.work { kotlinx.coroutines.delay(9_500) }; rule.tap("Tie it in"); rule.see("The day of this knot has come"); rule.see("Your voice, 0:02"); assertEquals(1, recorded().size)
    }

    // ---- the phone is turned

    @Test fun nothingWrittenIsLostWhenThePhoneIsTurned() {
        go(Page.NewThread(b.id)); rule.tap("Trip"); rule.write("Its title", "Off to the hills"); rule.tap("One knot less"); rule.tap("One knot less"); rule.see("the last on the last day"); val n = rule.words().substringAfter("(One knot less) |").substringBefore("|").trim(); rule.tap("The hour of each day"); turn(); rule.see("When do the knots open?"); rule.tap("Close sheet"); rule.gone("When do the knots open?")
        rule.see("Off to the hills"); assertEquals(rule.words(), n, rule.words().substringAfter("(One knot less) |").substringBefore("|").trim()); rule.tap("Go on to the knots"); rule.see("Touch a knot and tie something in"); assertEquals(1, rule.work { e.threads.booksFlow(b.id).first() }.single().look)
        rule.onAllNodes(hasText("Empty. Touch to tie something in", substring = true)).onFirst().performClick(); rule.tap("Poll"); rule.write("Your question", "Window or"); rule.write("Choice 1", "Window"); rule.tap("One more choice"); rule.write("Choice 3", "Roof"); rule.tap("Several choices"); turn()
        rule.see("Window or"); rule.see("Roof"); rule.see("Window"); rule.write("Choice 2", "Aisle"); rule.tap("Tie it in"); rule.see("A poll: Window or"); val x = rule.work { e.threads.booksFlow(b.id).first().single().let { k -> e.threads.rowsFlow(b.id, k.id).first().values.single().inside!! } }; assertEquals(listOf("Window", "Aisle", "Roof"), x.options); assertTrue(x.many)
    }
    @Test fun aChosenPictureStaysWhenThePhoneIsTurned() {
        val id = sheet(); val f = java.io.File(app.cacheDir, "chosen.jpg"); Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).also { it.eraseColor(0xFF2F6B58.toInt()) }.let { p -> f.outputStream().use { p.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
        rule.tap("Picture"); rule.tap("Choose a picture"); if (!Ways.refused(rule.activity, Ways.PHOTOS)) rule.tap("Use Android's window"); var i: Intent? = null; rule.holds("a picker opens") { i = shadowOf(rule.activity).nextStartedActivityForResult?.intent; i != null }
        rule.runOnUiThread { shadowOf(rule.activity).receiveResult(i!!, Activity.RESULT_OK, Intent().setData(Uri.fromFile(f))) }; rule.see("The picture you chose"); rule.write("A few words", "Green"); turn(); rule.see("The picture you chose"); rule.see("Green"); rule.tap("Tie it in"); rule.holds("tied in") { book(id)?.knots?.get(0)?.file == true }
    }
    @Test fun aRecordedVoiceStaysWhenThePhoneIsTurned() {
        val id = sheet(); record(); turn(); assertMicIsBack(); rule.see("Your voice, 0:02"); /* the lock of the app comes and goes */ app.graph.lock.shown.value = true; rule.gone("Tie it in"); app.graph.lock.shown.value = false; rule.see("Your voice, 0:02"); turn(); rule.see("Your voice, 0:02"); rule.tap("Tie it in"); rule.holds("tied in") { book(id)?.knots?.get(0)?.file == true }; rule.gone("Tie it in"); rule.holds("nothing readable is left lying") { recorded().isEmpty() }
    }
    @Test fun aKnotHalfDrawnStaysShutWhenThePhoneIsTurned() {
        val id = theirs(5, 900, KnotInside(KnotInside.QUESTION, "Who comes?") to false, words("Later") to false); go(Page.Thread(b.id, id)); rule.holds("its day") { state(id, 0) == KnotIs.READY }; val r = rule.see("Open the knot").fetchSemanticsNode().boundsInRoot; val k = app.resources.displayMetrics.density
        rule.onRoot().performTouchInput { down(Offset(r.center.x, r.top - 85 * k)); repeat(6) { moveBy(Offset(0f, 12 * k), 30) } }; turn(); rule.see("Open the knot"); assertEquals(KnotIs.READY, state(id, 0)); rule.tap("Open the knot"); rule.see("Who comes?"); assertEquals(KnotIs.OPEN, state(id, 0)); rule.write("Your answer", "All of"); turn(); rule.see("Who comes?"); rule.see("All of")
    }

    // ---- somebody is no longer there

    @Test fun whoIsGoneIsNotWaitedFor() {
        val room = rule.work { b.e.chats.createGroup("Circle", listOf(app.phone.id)).also { r -> until("the group") { e.dao.chat(r) != null } } }; val id = rule.work { val p = b.e; val id = p.threads.plan(room, "Until we leave", 1, listOf(p.now() + 6_000, p.now() + 900_000), true, false, false); p.threads.fill(room, id, 0, words("Never")); p.threads.fill(room, id, 1, words("Never")); p.threads.start(room, id); until("it came") { e.threads.of(room, id)?.knots?.size == 2 && e.dao.message(id) != null }; id }
        go(Page.Talk(room)); rule.see("The next knot opens in"); rule.work { b.e.chats.leave(room) }; rule.see("Its knots stay shut"); rule.holds("no strip") { "The next knot opens in" !in rule.words() }; assertFalse("no light", today(rule.work { e.threads.of(room, id)!! }, e.now(), app.phone.id)); rule.shot("thread-15-gone-chat")
        go(Page.Thread(room, id)); rule.see("Host is no longer in this group, so this knot stays shut"); rule.work { kotlinx.coroutines.delay(6_500) }; assertFalse(rule.words(), listOf("It waits for the phone", "opens when it is back", "Look back").any { it in rule.words() }); assertTrue("A knot can be opened" !in titles()); rule.shot("thread-16-gone")
    }
    @Test fun aBlockedContactIsNotWaitedFor() {
        val id = theirs(600, 600, words("Never") to false); go(Page.Thread(b.id, id)); rule.see("The next knot opens in"); rule.work { e.chats.block(b.id, true) }; rule.see("You have blocked Host, so this knot stays shut"); rule.holds("no time") { "The next knot opens in" !in rule.words() }; assertFalse(today(book(id)!!, e.now(), app.phone.id)); rule.shot("thread-17-blocked")
    }

    private fun looks(name: String) {
        val id = theirs(5, 1, KnotInside(KnotInside.QUESTION, "What do you look forward to most?") to false, KnotInside(KnotInside.PICTURE, "The bay") to false, words("One more night") to false)
        val far = theirs(5, 90_000, words("Hello") to false, words("Later") to false, knots = 5, look = 5, title = "Something is coming")
        rule.holds("its days") { (0..2).all { state(id, it) == KnotIs.READY } && state(far, 0) == KnotIs.READY }; rule.work { (0..1).forEach { e.threads.open(b.id, id, it) } }; pictureIsHere(id, 1)
        fun check(what: String) { rule.work { kotlinx.coroutines.delay(500) }; rule.waitForIdle(); rule.mainClock.advanceTimeBy(3_000); rule.shot("thread-$name-$what"); val x = rule.stumbles() + rule.crooked(); assertTrue("$what: " + x.joinToString(), x.isEmpty()) }
        home(); rule.see("Host"); check("list"); go(Page.Talk(b.id)); rule.see("Something is coming"); check("chat"); go(Page.NewThread(b.id)); rule.see("Its title"); check("form"); go(Page.Thread(b.id, far)); rule.see("Open the knot"); check("ready"); go(Page.Thread(b.id, id)); check("open")
        val d = rule.work { e.threads.plan(b.id, "Until your birthday", 0, (1..7).map { e.now() + it * Engine.DAY }, true, false, false) }; go(Page.Thread(b.id, d)); rule.see("Start it and send it"); check("draft"); rule.tap("Empty. Touch to tie something in"); rule.see("Tie it in"); check("sheet")
        rule.work { e.threads.open(b.id, id, 2) }; go(Page.Thread(b.id, id)); rule.tap("More"); rule.tap("Look back"); rule.see("3 of 3 knots are open"); check("keepsake")
    }
    @Test fun looksAsUsual() = looks("usual")
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun looksSmallWithLargeText() = looks("small-large")
    @Config(qualifiers = "w800dp-h360dp-land-xhdpi") @Test fun looksLying() = looks("lying")
    @Config(qualifiers = "night") @Test fun looksAtNight() = looks("night")
    @Config(qualifiers = "w900dp-h1200dp-xhdpi") @Test fun looksOnATablet() = looks("tablet")

    @Test fun wordsAndDays() {
        val h = Engine.HOUR; assertEquals("less than a minute", leftWords(20_000)); assertEquals("12 min", leftWords(12 * 60_000)); assertEquals("4 h 12 min", leftWords(4 * h + 12 * 60_000)); assertEquals("1 day", leftWords(24 * h)); assertEquals("3 days 4 h", leftWords(76 * h))
        val z = ZoneId.of("Asia/Kolkata"); val d = LocalDate.of(2027, 5, 1); assertEquals(d, firstDay(480, d.atTime(7, 0).atZone(z))); assertEquals("ten minutes are not enough", d.plusDays(1), firstDay(480, d.atTime(7, 55).atZone(z))); assertEquals(d.plusDays(1), firstDay(480, d.atTime(20, 0).atZone(z)))
        fun at(x: LocalDateTime) = x.atZone(z).toInstant().toEpochMilli()
        val k = ThreadBook("i", "c", "a", "t", 0, listOf(at(d.atTime(20, 0)), at(d.plusDays(1).atTime(20, 0))), true, made = 1, at = 1, knots = mapOf(0 to Knot("p", "a", 1, 1), 1 to Knot("q", "a", 1, 1)))
        assertTrue("on the day it glows", today(k, at(d.atTime(6, 0)), "b", z)); assertFalse("not the evening before", today(k, at(d.minusDays(1).atTime(23, 0)), "b", z)); assertFalse(today(k.copy(draft = true), at(d.atTime(6, 0)), "b", z)); assertEquals("The next knot opens in 2 h", threadState(k, at(d.atTime(18, 0)), "b")); assertEquals(Threads.LOOKS, LOOKS.size)
    }
}
