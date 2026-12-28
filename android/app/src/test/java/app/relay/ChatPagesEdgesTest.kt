package app.relay

import android.app.AlarmManager
import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Chats
import app.relay.core.Engine
import app.relay.core.FileKind
import app.relay.core.Meet
import app.relay.core.Missed
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Reminder
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.online
import app.relay.core.until
import app.relay.ui.Page
import app.relay.ui.Wallcloth
import app.relay.ui.Walls
import kotlinx.coroutines.async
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayOutputStream
import java.io.File

/** More edges of the chat pages: searching, emoji, reminders, lists, wallpaper, limits, and what the other person takes away meanwhile. */
@RunWith(RobolectricTestRunner::class)
class ChatPagesEdgesTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private val me get() = e.me.value!!.id
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() {
        relay = Relay()
        other = rule.work { relay.join("Contact", "contact_one") }
        rule.work { e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(bench.phone, other) }
        rule.see("Chats")
    }
    @After fun tearDown() { other.close(); bench.phone.close(); relay.close() }

    private fun go(p: Page) { rule.runOnUiThread { rule.activity.nav!!.go(p) }; rule.waitForIdle() }
    private fun talk() { rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("Message") }
    private fun back() { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
    private fun hears(text: String) = rule.work { other.e.chats.send(me, text).also { g -> until("it arrives") { e.dao.message(g) != null } } }
    private fun picture(color: Int) = Bitmap.createBitmap(320, 480, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
    private fun jpg() = ByteArrayOutputStream().also { picture(Color.BLUE).compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()

    @Test fun searchSaysNothingFoundOnlyOnceItHasLooked() {
        hears("The cake is in the kitchen")
        rule.tap("Search")
        rule.see("The service cannot search them")
        rule.mainClock.autoAdvance = false
        rule.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("kitchen")
        repeat(5) { rule.mainClock.advanceTimeBy(20); assertFalse("said before it has looked", "Nothing found" in rule.words()) }
        rule.mainClock.autoAdvance = true
        rule.see("The cake is in the")
        rule.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("quixotic")
        rule.see("Nothing found")
        rule.see("Try a shorter word")
    }

    /** One goes on writing while the store still looks, and takes the letter back: what was cut short has not found "nothing". */
    @Test fun aLookThatIsCutShortIsNoAnswer() {
        hears("The cake is in the kitchen"); rule.tap("Search"); rule.see("The service cannot search them")
        val busy = java.util.concurrent.CountDownLatch(1); val held = java.util.concurrent.CountDownLatch(1); e.scope.launch { e.tx { held.countDown(); busy.await() } }; held.await()
        rule.mainClock.autoAdvance = false
        fun type(word: String, ms: Int) { rule.onAllNodes(hasSetTextAction()).onLast().performTextReplacement(word); repeat(ms / 16) { rule.waitForIdle(); rule.mainClock.advanceTimeByFrame() }; rule.waitForIdle() }
        type("kitchen", 240); type("kitchens", 48); type("kitchen", 48); busy.countDown() // the first look waits for the store when the second word comes
        repeat(3) { Thread.sleep(80); rule.waitForIdle(); rule.mainClock.advanceTimeByFrame(); assertFalse("the look that was cut short speaks", "Nothing found" in rule.words()) }
        rule.mainClock.autoAdvance = true; rule.see("The cake is in the")
    }

    /** A busy phone hands over the finger's coming and going at once: how long it was down stands in the touch itself, and a message that was held opens its menu. */
    @Test fun aMessageHeldWhileThePhoneIsBusyOpensItsMenu() {
        hears("The boat leaves at nine"); talk()
        val at = rule.see("The boat leaves at nine").fetchSemanticsNode().boundsInWindow.center
        fun touch(ms: Long) = rule.runOnUiThread {
            val t = SystemClock.uptimeMillis(); val page = rule.activity.window.decorView
            for ((what, late) in listOf(MotionEvent.ACTION_DOWN to 0L, MotionEvent.ACTION_UP to ms)) { val m = MotionEvent.obtain(t, t + late, what, at.x, at.y, 0); page.dispatchTouchEvent(m); m.recycle() }
        }
        touch(900); rule.see("More reactions"); rule.shot("held-while-busy")
        back(); rule.gone("More reactions")
        touch(120); rule.waitForIdle(); rule.mainClock.advanceTimeBy(1_000); assertFalse("a short touch holds nothing", "More reactions" in rule.words())
    }

    @Test fun backClosesTheEmojiBeforeTheChat() {
        talk()
        rule.tap("Emoji")
        rule.see("Stickers")
        back()
        rule.gone("Stickers")
        rule.see("Message") // still in the chat
        back()
        rule.see("Chats")
    }

    @Test fun aReminderForAnEventIsMovedAndNeverDoubled() {
        val g = rule.work { other.e.chats.sendMeet(me, Meet("Dinner at eight", e.now() + 2 * Engine.DAY)).also { g -> until("it arrives") { e.dao.message(g) != null } } }
        talk()
        rule.see("Dinner at eight")
        rule.tap("Remind me")
        rule.work { until("one reminder") { e.dao.remindersOf(g).size == 1 } }
        repeat(3) { rule.tap("Remind me") }
        rule.work { quiet() }
        assertEquals("still one", 1, rule.work { e.tx { remindersOf(g) } }.size)
    }

    /** With the calendar and the two cords, as a person sets it. */
    @Test fun aMissedReminderGivenAnotherTimeRingsThen() {
        rule.work { e.tx { put(Reminder(text = "Call the Host", at = System.currentTimeMillis() - 3_600_000, missed = Missed.TOLD)) } }
        go(Page.Reminders)
        rule.see("Missed")
        assertNull("nothing is planned for it", rule.work { e.tx { nextReminder() } })
        rule.tap("Another time")
        val tomorrow = java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_YEAR, 1); set(java.util.Calendar.HOUR_OF_DAY, 9); set(java.util.Calendar.MINUTE, 30); set(java.util.Calendar.SECOND, 0) }
        rule.pick(java.time.LocalDate.now().plusDays(1), 9, 30)
        rule.tap("Remind me tomorrow at")
        rule.work { until("planned") { e.tx { nextReminder() } != null } }
        val at = rule.work { e.tx { nextReminder() } }!!
        assertTrue("tomorrow at half past nine", at / 1_000 == tomorrow.timeInMillis / 1_000)
        rule.gone("Missed")
        rule.waitUntil(10_000) { shadowOf(bench.getSystemService(AlarmManager::class.java)).scheduledAlarms.any { it.triggerAtMs == at } }
    }

    /** A page asks for a plan and is gone before its work is taken up again: the next plan still gets its turn. It waited for ever, and no reminder was set any more. */
    @Test fun aPlanWhosePageIsGoneHoldsNobodyUp() {
        val at = System.currentTimeMillis() + 30 * 60_000L
        rule.work { e.tx { put(Reminder(text = "Call the Host", at = at)) } }
        // what a page starts goes on only when its own thread takes it up; this one takes up the beginning and then nothing any more
        val taken = java.util.concurrent.atomic.AtomicInteger()
        val gone = object : kotlinx.coroutines.CoroutineDispatcher() { override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) { if (taken.getAndIncrement() == 0) block.run() } }
        kotlinx.coroutines.CoroutineScope(gone).launch { app.relay.work.Timers.plan(bench, e) }
        assertEquals("the next one has its turn", true, rule.work { kotlinx.coroutines.withTimeoutOrNull(8_000) { app.relay.work.Timers.plan(bench, e); true } })
        assertTrue(shadowOf(bench.getSystemService(AlarmManager::class.java)).scheduledAlarms.any { it.triggerAtMs == at })
    }

    /** Many changes at once: the alarm that stays is the one for what is planned now, never an older look at the list. */
    @Test fun theAlarmIsAlwaysThatOfTheNextReminder() {
        val from = System.currentTimeMillis() + 40 * 60_000L
        rule.work { kotlinx.coroutines.coroutineScope { repeat(24) { k -> launch(kotlinx.coroutines.Dispatchers.IO) {
            e.tx { put(Reminder(text = "Number $k", at = from - k * 60_000L)) }; app.relay.work.Timers.plan(bench, e)
        } } } }
        assertEquals(from - 23 * 60_000L, rule.work { e.tx { nextReminder() } })
        assertEquals("the first of them wakes the phone", listOf(from - 23 * 60_000L), shadowOf(bench.getSystemService(AlarmManager::class.java)).scheduledAlarms.map { it.triggerAtMs }.filter { it in from - 60 * 60_000L..from })
    }

    @Test fun whatWasTypedForAListComesBackWhenItCannotGo() {
        val l = rule.work { e.chats.createList(other.id, "Groceries") }
        go(Page.OneList(l))
        rule.see("Nothing on it yet")
        rule.write("Add something", "Oat milk")
        rule.work { e.chats.remove(other.id) }
        rule.tap("Add")
        rule.see("You are not connected with this person any more.")
        assertTrue("the words are back in the field: ${rule.words()}", "Oat milk" in rule.words())
        assertTrue("and not on the list", rule.work { e.tx { allItems(l) } }.isEmpty())
    }

    @Test fun aListTheOtherPersonDeletesClosesItsPageAndSaysSo() {
        val l = rule.work { other.e.chats.createList(me, "Groceries").also { l -> until("it arrives") { e.dao.list(l) != null } } }
        go(Page.OneList(l))
        rule.see("Nothing on it yet")
        rule.work { other.e.chats.changeList(other.e.dao.list(l)!!.copy(gone = true)) }
        rule.see("The list was deleted.")
        rule.gone("Nothing on it yet")
    }

    @Test fun aPhotoThatOpensOnceOffersNoForwarding() {
        hears("An ordinary message")
        rule.work { other.e.chats.send(me, "", listOf(other.e.media.prepare(FileKind.IMAGE, "image/jpeg", once = true) { it.write(jpg()) })).also { g -> until("it arrives") { e.dao.files(g).isNotEmpty() } } }
        talk()
        rule.see("An ordinary message").performTouchInput { longClick() }
        rule.see("Forward")
        back(); talk() // the menu has a window of its own; this test's way back goes past it and closes the chat
        rule.see("Tap to open once").performTouchInput { longClick() }
        rule.see("Delete"); rule.see("Reply")
        assertFalse("it is for one look by one person", "Forward" in rule.words())
    }

    @Test fun aTextAboveTheLimitIsRefusedWithWordsAndStaysInTheField() {
        talk()
        val long = "word ".repeat(Chats.MAX_TEXT / 5) + "end"
        rule.write("Message", long)
        rule.tap("Send")
        rule.see("This text is too long for one message.")
        rule.waitUntil(10_000) { "word word word" in rule.words() }
        assertTrue("nothing went", rule.work { e.dao.latest(other.id, 20) }.none { "word word" in it.message.body })
        rule.write("Message", long.takeLast(Chats.MAX_TEXT)) // the longest one that goes
        rule.tap("Send")
        rule.work { until("whole on the other phone") { other.text(me).any { it.body.length >= Chats.MAX_TEXT - 1 } } }
    }

    @Test fun theBarOfAnAnswerGoesWhenItsMessageIsDeleted() {
        val g = hears("Never mind this")
        talk()
        rule.see("Never mind this").performTouchInput { longClick() }
        rule.tap("Reply")
        rule.see("Replying to")
        rule.work { other.e.chats.delete(listOf(other.e.dao.message(g)!!), everywhere = true) }
        rule.waitUntil(20_000) { rule.waitForIdle(); "Replying to" !in rule.words() }
        rule.write("Message", "An answer of its own")
        rule.tap("Send")
        rule.work { until("it goes without a quote") { other.text(me).any { it.body == "An answer of its own" && it.reply.isEmpty() } } }
    }

    /** The folder on screen is removed on this person's other phone: the list does not stay empty under a filter nobody sees. */
    @Test fun aFolderRemovedElsewhereLeavesAllChats() {
        rule.work { e.chats.change(other.id) { it.copy(lastAt = e.now()) } }
        val empty = rule.work { e.chats.folder("Work", emptyList()) }
        rule.tap("Work")
        rule.gone("Contact")
        rule.work { e.chats.dropFolder(empty) }
        rule.see("Contact")
        rule.gone("Work")
    }

    /** Another folder gets the place of a removed one, or keeps being shown: the choice survives turning the phone and coming back. */
    @Test fun aChosenFolderStaysChosenWhenThePageComesBack() {
        val work = rule.work { e.chats.folder("Work", emptyList()) }
        rule.tap("Work")
        rule.gone("Contact")
        rule.activityRule.scenario.recreate()
        rule.see("Work")
        rule.waitForIdle()
        rule.gone("Contact")
        rule.work { e.chats.folder("Work", listOf(other.id), work) }
        rule.see("Contact")
    }

    @Test fun thePhotoOfAllChatsBecomesThisChatsOwn() {
        val walls = Walls.of(bench)
        rule.work { walls.set("", Wallcloth.PHOTO, picture(Color.rgb(40, 110, 150))) }
        go(Page.Info(other.id))
        rule.tap("Wallpaper")
        rule.tap("Set for this chat")
        rule.waitUntil(20_000) { rule.waitForIdle(); walls.choice.value[other.id]?.weave == Wallcloth.PHOTO }
        assertNotNull("its own photo, not an empty page", rule.work { walls.photo(other.id) })
        rule.work { walls.clear("") }
        assertNotNull("also when the one for all chats goes", rule.work { walls.photo(other.id) })
    }

    @Test fun aWallpaperThatCannotBeSavedSaysSoAndLeavesTheOldOne() {
        val walls = Walls.of(bench)
        rule.work { walls.set(other.id, Wallcloth.PHOTO, picture(Color.RED)); walls.set("", Wallcloth.PHOTO, picture(Color.GREEN)) }
        val dir = File(bench.filesDir, "wallpaper")
        val before = dir.listFiles()!!.associate { it.name to it.readBytes().toList() }
        // As on a full phone: nothing new can be written there.
        for (n in before.keys) File(dir, "$n.new/x").mkdirs()
        val why = rule.work { runCatching { walls.set(other.id, Wallcloth.PHOTO, picture(Color.BLUE)) } }
        assertTrue("it is not said to be done", why.isFailure)
        assertEquals("the old photos are whole", before, dir.listFiles()!!.filter { it.isFile }.associate { it.name to it.readBytes().toList() })
        assertNotNull(rule.work { walls.photo(other.id) })
    }

    /** Everything that was shared in a chat, by its kind, reached from the chat; each leads to what it is, or back to where it was said. */
    @Test fun whatWasSharedIsFoundByItsKind() {
        val third = rule.work { relay.join("Guest", "guest_one").also { befriend(bench.phone, it) } }
        try {
            val sent = rule.work {
                val m = other.e.media; val photo = m.prepare(FileKind.IMAGE, "image/jpeg", "boat.jpg", 320, 480) { it.write(jpg()) }
                val plan = m.prepare(FileKind.FILE, "text/plain", "harbour plan.txt") { it.write("North quay".encodeToByteArray()) }
                val voice = m.prepare(FileKind.VOICE, "audio/ogg", millis = 7_000) { it.write(ByteArray(900) { 1 }) }
                val all = listOf(other.e.chats.send(me, "", listOf(photo)), other.e.chats.send(me, "", listOf(plan)), other.e.chats.send(me, "", listOf(voice)), other.e.chats.send(me, "Look at https://example.com/timetable first"))
                val theirs = third.e.chats.send(me, "", listOf(third.e.media.prepare(FileKind.FILE, "text/plain", "other plan.txt") { it.write("South quay".encodeToByteArray()) }))
                until("all of it is here") { (all + theirs).all { e.dao.message(it) != null } }; all
            }
            talk(); rule.tap("More"); rule.tap("Photos, files and links")
            rule.see("Shared here"); rule.see("Photo, ")
            rule.tap("Documents"); rule.see("harbour plan.txt"); assertFalse("the photo is not among them", "Photo, " in rule.words()); assertFalse("of another chat", "other plan.txt" in rule.words())
            rule.tap("Voice"); rule.see("Voice message"); rule.see("0:07"); rule.gone("harbour plan.txt")
            rule.tap("Links"); rule.see("example.com/timetable"); rule.shot("gallery-links-full")
            rule.tap("Show in chat")
            assertEquals("back to the message with it", Page.Talk(other.id, sent.last()), rule.activity.nav!!.stack.last())
            go(Page.Gallery(null)); rule.tap("Documents"); rule.see("harbour plan.txt"); rule.see("other plan.txt") // from the settings: of all chats
            go(Page.Gallery(other.id)); rule.tap("Photo, "); rule.see("Photo") // and a photo opens large
            assertTrue("${rule.activity.nav!!.stack.last()}", rule.activity.nav!!.stack.last() is Page.Viewer)
        } finally { third.close() }
    }

    /** Taken off the account on another phone: it is said, the chats stay readable, and nothing pretends to be connected. */
    @Test fun aPhoneThatWasSignedOutSaysSoAndKeepsItsChats() {
        hears("The cake is in the kitchen")
        val tablet = Phone("Tablet")
        try {
            rule.work {
                val code = e.account.openLink()
                val joining = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).async { tablet.e.account.link(code) {} }
                e.account.admit(code, e.account.awaitNewcomer(code)!!, history = true); joining.await(); tablet.online()
                tablet.e.account.removeDevice(e.me.value!!.device)
            }
            rule.see("This phone was signed out on"); rule.see("Link it again"); rule.shot("signed-out")
            rule.tap("Read the chats here")
            rule.see("Contact"); rule.tap("Contact"); rule.see("The cake is in the kitchen")
        } finally { tablet.close() }
    }

    private suspend fun quiet() = kotlinx.coroutines.delay(700)
}
