package app.relay

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.os.Looper
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Answer
import app.relay.core.Event
import app.relay.core.Phone
import app.relay.core.Preview
import app.relay.core.Relay
import app.relay.core.Repeat
import app.relay.core.Told
import app.relay.core.Yes
import app.relay.core.Woken
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Page
import app.relay.work.Notifier
import app.relay.work.Rings
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.ZonedDateTime

/** What became of a reminder or a wake-up, in the app: wiped out of the notifications on one phone, told on the other, and rung once more. */
@RunWith(RobolectricTestRunner::class)
class ToldAppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private val notes get() = bench.getSystemService(NotificationManager::class.java)
    private lateinit var relay: Relay
    private lateinit var b: Phone

    @Before fun setUp() {
        relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        b = rule.work { relay.join("Host", "host_one") }; rule.work { befriend(bench.phone, b) }; rule.see("Chats")
    }
    @After fun tearDown() { runCatching { b.close() }; bench.phone.close(); relay.close() }

    private fun waitFor(what: String, ok: () -> Boolean) = try { rule.waitUntil(20_000) { rule.waitForIdle(); shadowOf(Looper.getMainLooper()).idle(); ok() } } catch (x: Throwable) { throw AssertionError("$what. On screen: ${rule.words()}; shown: ${notes.activeNotifications.map { it.tag to it.notification.extras.getCharSequence(Notification.EXTRA_TITLE) }}", x) }
    private fun go(p: Page) { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(p) }; rule.waitForIdle() }
    private fun note(tag: String): Notification? = notes.activeNotifications.firstOrNull { it.tag == tag }?.notification
    private fun title(id: String) = note(Notifier.NUDGED + id)?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
    private fun text(id: String) = note(Notifier.NUDGED + id)?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
    private fun buttons(id: String) = NotificationCompat.WearableExtender(note(Notifier.NUDGED + id)!!).actions
    private fun send(p: PendingIntent) { bench.sendBroadcast(shadowOf(p).savedIntent); shadowOf(Looper.getMainLooper()).idle() }
    private fun soon(by: Phone, to: Phone, text: String = "Take the tablets"): String {
        val t = ZonedDateTime.now().plusMinutes(2)
        val id = rule.work { by.e.together.remind(to.id, text, listOf(to.id), listOf(t.hour * 60 + t.minute), Repeat.ONCE, 0, t.toLocalDate().toEpochDay(), 0) }
        waitFor("there") { to.e.dao.nudge(id) != null }; return id
    }
    private fun theirs(id: String, who: Phone = bench.phone) = runBlocking { b.e.tx { seenOf(id).find { it.who == who.id } } }
    /** A reminder of the Host rings on this phone. */
    private fun rings(): String {
        val id = soon(b, bench.phone); rule.work { e.together.plan(System.currentTimeMillis()) }
        val at = e.dao.nudge(id)!!.next; rule.work { Rings.ring(bench, e, at) }; assertNotNull(note(Rings.tag(id))); waitFor("rang") { theirs(id)?.state == Answer.RANG }; return id
    }
    /** The Host does this with a reminder of mine, on their phone. */
    private fun does(id: String, state: Int) = rule.work {
        val t = b.e.together
        if (state == Answer.RANG) { t.plan(System.currentTimeMillis()); val at = b.e.dao.nudge(id)!!.next; t.rung(t.due(at).single { it.nudge.id == id }, true, at) }
        else { val slot = b.e.dao.nudge(id)!!.rang; if (state == Answer.DONE) t.answer(id, slot, state) else t.noticed(id, slot, state) }
        until("heard") { e.tx { seenOf(id).find { it.who == b.id } }?.state == state }
    }

    /** The owner's case, on the phone that is reminded: swiped away or taken with "Clear all", and the one who set it hears it. */
    @Test fun wipedOutOfTheNotificationsIsTold() {
        val id = rings(); val n = note(Rings.tag(id))!!; assertNotNull("Android is asked to say when it is wiped away", n.deleteIntent)
        notes.cancel(Rings.tag(id), 1); send(n.deleteIntent); waitFor("the Host hears it") { theirs(id)?.state == Answer.WIPED }
        // It is not lost: the app still asks, and answering it there counts.
        go(Page.Nudge(b.id, id)); rule.see("Rang at"); rule.see("who hears whether you answer it"); rule.shot("told/1-unanswered")
        waitFor("opened, later") { theirs(id)?.state == Answer.SEEN }; rule.tap("Done"); waitFor("answered inside the app") { theirs(id)?.state == Answer.DONE }; rule.gone("In 10 minutes")
    }

    @Test fun theListAsksTooAndLaterRingsAgain() {
        val id = rings(); go(Page.Together(b.id)); rule.see("In 10 minutes"); rule.shot("told/2-list"); waitFor("opened") { theirs(id)?.state == Answer.SEEN }
        rule.tap("In 10 minutes"); waitFor("put off") { theirs(id)?.state == Answer.LATER && e.dao.nudge(id)!!.snooze > System.currentTimeMillis() }; assertNull("its note goes", note(Rings.tag(id)))
    }

    /** The owner's rule: only reminders and wake-ups report back. A message, a voice message and a photo that are wiped away tell nobody anything. */
    @Test fun anOrdinaryNoteWipedAwayTellsNobody() {
        rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED); val me = bench.phone.id
        fun came(n: Int) = waitFor("$n are noted") { b.text(me).count { it.mine && it.state >= 2 } == n && note(b.id) != null }
        fun wiped(n: Int) {
            came(n); val before = b.text(me).map { it.guid to it.state }
            notes.activeNotifications.forEach { assertNull("nothing is asked of Android for ${it.tag}", it.notification.deleteIntent) }
            notes.cancelAll(); shadowOf(Looper.getMainLooper()).idle(); rule.work { e.kick(); kotlinx.coroutines.delay(700) }
            assertEquals("the ticks stay as they were", before, b.text(me).map { it.guid to it.state })
            assertTrue("no news there", runBlocking { b.e.tx { nudgesOf(me) } }.isEmpty())
        }
        rule.work { b.e.chats.send(me, "Lunch at one?") }; wiped(1)
        rule.work { b.e.chats.send(me, "", listOf(b.e.media.prepare(app.relay.core.FileKind.VOICE, "audio/ogg", millis = 9_000, wave = "adgkmpsv") { it.write(ByteArray(3_000)) })) }; wiped(2)
        rule.work { b.e.chats.send(me, "", listOf(b.e.media.prepare(app.relay.core.FileKind.IMAGE, "image/jpeg") { it.write(ByteArray(4_000) { i -> (i * 7).toByte() }) })) }; wiped(3)
    }

    /** On the phone of the one who set it: each word as a note, the newest in the place of the one before, and a way to ring once more. */
    @Test fun theNewsAndOnceMore() {
        val id = soon(bench.phone, b); does(id, Answer.RANG); does(id, Answer.WIPED); waitFor("told") { title(id) == "Host wiped your reminder away" }
        assertTrue(text(id), "Take the tablets" in text(id) && "No answer yet" in text(id)); assertEquals(listOf("Remind again"), buttons(id).map { it.title.toString() })
        go(Page.Nudge(b.id, id)); rule.see("Wiped away at"); rule.see("Remind again now"); rule.see("Only if it is not done"); rule.shot("told/3-sender"); waitFor("read on its page: the note goes") { note(Notifier.NUDGED + id) == null }
        rule.runOnUiThread { rule.activity.nav!!.home() }; does(id, Answer.SEEN); waitFor("opened") { title(id) == "Host opened your reminder" }; does(id, Answer.DONE); waitFor("done") { title(id) == "Host: done" }; assertTrue(buttons(id).isEmpty()); assertEquals("one note, not three", 1, notes.activeNotifications.count { it.tag.orEmpty().startsWith(Notifier.NUDGED) })
    }

    @Test fun remindAgainFromTheNote() {
        val id = soon(bench.phone, b); rule.work { b.e.together.plan(System.currentTimeMillis()); val at = b.e.dao.nudge(id)!!.next; val d = b.e.together.due(at).single(); b.e.together.rung(d, true, at); b.e.together.noticed(id, d.slot, Answer.WIPED) }
        waitFor("told") { title(id) == "Host wiped your reminder away" }; send(buttons(id).single().actionIntent!!); waitFor("it rings there once more") { b.e.dao.nudge(id)!!.snooze > 0 && note(Notifier.NUDGED + id) == null }
    }

    /** Nobody answers, and no word at all; the alarm of this phone looks after it by itself. */
    @Test fun silenceIsToldByItself() {
        val id = soon(bench.phone, b); does(id, Answer.RANG); rule.work { e.tx { seenOf(id).single { it.who == b.id }.let { put(it.copy(stateAt = it.stateAt - 16 * 60_000L)) } }; app.relay.work.Timers.missed(bench, e) }
        waitFor("left lying") { title(id) == "Host has not answered your reminder" }; assertEquals(listOf("Remind again"), buttons(id).map { it.title.toString() })
        rule.work { bench.graph.notifier.nudged(e, Event.Nudged(id, listOf(b.id), Told.NO_WORD)) }; assertEquals("No word from the phone of Host", title(id)); assertTrue(buttons(id).isEmpty())
        rule.work { bench.graph.notifier.nudged(e, Event.Nudged(id, listOf(b.id, "x"), Told.QUIET)) }; assertEquals("2 people have not answered your reminder", title(id))
    }

    /** A hidden chat and "show nothing" name nobody, and no button leads out of a hidden chat. */
    @Test fun hiddenNamesNobody() {
        val id = soon(bench.phone, b); does(id, Answer.RANG); does(id, Answer.WIPED); waitFor("told") { title(id) != null }
        rule.work { e.chats.change(b.id) { it.copy(locked = true) } }; waitFor("the one that stands there is emptied") { title(id) == "About a reminder" }
        rule.work { bench.graph.notifier.nudged(e, Event.Nudged(id, listOf(b.id), Answer.WIPED)) }; assertEquals("Your contact wiped your reminder away", title(id)); assertEquals("", text(id)); assertTrue(buttons(id).isEmpty())
        rule.work { e.chats.change(b.id) { it.copy(locked = false) }; e.save { it.copy(preview = Preview.NAME) }; bench.graph.notifier.nudged(e, Event.Nudged(id, listOf(b.id), Answer.WIPED)) }; assertEquals("Host wiped your reminder away", title(id)); assertTrue("Take the tablets" !in text(id))
    }

    /** What is told about a wake-up, in words. */
    @Test fun aWakeUpInWords() {
        val day = ZonedDateTime.now().toLocalDate().plusDays(1).toEpochDay(); val id = rule.work { e.wakes.ask(b.id, 360, Repeat.ONCE, 0, day) }; waitFor("there") { b.e.dao.wake(id) != null }
        rule.work { b.e.wakes.agree(id, true); b.e.wakes.plan(System.currentTimeMillis()) }; waitFor("agreed") { e.dao.wake(id)?.yes == Yes.YES }; val six = b.e.dao.wake(id)!!.next
        fun told(s: String) = waitFor(s) { note("w-$id")?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString() == s }
        rule.work { b.e.wakes.ringing(id, six) }; told("It rings for Host now"); rule.work { b.e.wakes.noticed(id, Woken.WIPED, six + 1_000) }; told("Host wiped the wake-up away")
        go(Page.Together(b.id)); rule.see("Host wiped it away, no answer yet"); rule.shot("told/4-wake"); rule.runOnUiThread { rule.activity.nav!!.home() }
        rule.work { b.e.wakes.noticed(id, Woken.SEEN, six + 2_000) }; told("Host opened the wake-up"); rule.work { b.e.wakes.accepted(id, six + 3_000) }; told("Host is getting up"); rule.work { b.e.wakes.nap(id, 5, six + 4_000) }; told("Host sleeps on a little"); rule.work { b.e.wakes.awake(id, six + 9_000) }; told("Host is awake")
    }
}
