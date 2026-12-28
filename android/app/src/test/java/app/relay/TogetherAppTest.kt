package app.relay

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Answer
import app.relay.core.Nudges
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Repeat
import app.relay.core.Shared
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Page
import app.relay.work.BootReceiver
import app.relay.work.DueReceiver
import app.relay.work.Notifier
import app.relay.work.Rings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Lists, notes and reminders of a chat, in the app: setting a reminder for somebody and seeing what became of it, a reminder
 * that rings on this phone while the other is off, also after a restart; a note changed by two at once; and how it all looks.
 */
@RunWith(RobolectricTestRunner::class)
class TogetherAppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private val android get() = bench.getSystemService(NotificationManager::class.java)
    private val alarms get() = shadowOf(bench.getSystemService(AlarmManager::class.java))
    private lateinit var relay: Relay
    private lateinit var b: Phone
    private val today get() = LocalDate.now().toEpochDay()

    @Before fun setUp() {
        relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        b = rule.work { relay.join("Host", "host_one") }
        rule.work { befriend(bench.phone, b) }
        rule.see("Chats")
    }
    @After fun tearDown() { runCatching { b.close() }; bench.phone.close(); relay.close() }

    private fun waitFor(what: String, seconds: Int = 20, ok: () -> Boolean) = try { rule.waitUntil(seconds * 1000L) { rule.waitForIdle(); shadowOf(Looper.getMainLooper()).idle(); ok() } } catch (x: Throwable) {
        throw AssertionError("$what. On screen: ${rule.words()}; shown: ${android.activeNotifications.map { it.tag }}", x)
    }
    private fun go(p: Page) { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(p) }; rule.waitForIdle() }
    private fun ringing(id: String): Notification? = android.activeNotifications.firstOrNull { it.tag == Rings.tag(id) }?.notification
    private fun Notification.words() = listOfNotNull(extras.getCharSequence(Notification.EXTRA_TITLE), extras.getCharSequence(Notification.EXTRA_TEXT)).joinToString(" | ")
    private fun nextAlarm() = alarms.scheduledAlarms.minOfOrNull { it.triggerAtMs } ?: 0L

    /** 18:00 next, by this phone's clock: today when it is still to come, else tomorrow. */
    private fun sixNext(): Long {
        val z = ZoneId.systemDefault()
        val now = ZonedDateTime.now(z)
        val s = Nudges.next(Repeat.DAILY, 0, today, 0, listOf(18 * 60), Nudges.slot(now.toLocalDate().toEpochDay(), now.hour * 60 + now.minute))!!
        return Nudges.instant(s, z)
    }

    /**
     * The owner's case. The Host sets "Take the tablets" at 6 pm for this person, then the Host's phone is off. This phone rings at
     * 6 pm by its own alarm, also after it was restarted with the app never opened since; "Done" reaches the Host when it is back.
     */
    @Test fun aReminderFromSomebodyRingsHereAtSixWhileTheirPhoneIsOff() {
        val me = bench.phone.id
        val r = rule.work { b.e.together.remind(me, "Take the tablets", listOf(me), listOf(18 * 60), Repeat.DAILY, 0, today, 0) }
        waitFor("arrived") { e.dao.nudge(r) != null }
        rule.work { b.down() } // the Host's phone is off from here on
        val six = sixNext()
        waitFor("this phone's own alarm is set for six") { nextAlarm() == six }
        assertEquals("one quiet line in the chat, nothing that rings each time", 1, e.dao.latest(b.id, 50).count { it.message.guid == "r-$r" })

        // Restarted: Android forgets alarms. The start of the phone sets it again, with nothing on screen.
        val go = PendingIntent.getBroadcast(bench, 0, Intent(bench, DueReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        bench.getSystemService(AlarmManager::class.java).cancel(go)
        assertEquals(0L, nextAlarm())
        bench.sendBroadcast(Intent(bench, BootReceiver::class.java).setAction(Intent.ACTION_BOOT_COMPLETED))
        waitFor("set again after the restart") { nextAlarm() == six }

        // Six o'clock.
        rule.work { Rings.ring(bench, e, six); app.relay.work.Timers.plan(bench, e) } // as the alarm's receiver does
        val n = ringing(r)
        assertNotNull("it rings", n)
        assertTrue(n!!.words(), n.words().contains("Host reminds you") && n.words().contains("Take the tablets"))
        assertEquals("the locked screen shows only that there is a reminder", "Reminder", n.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE))
        assertEquals("own buttons in the large content", listOf("Done", "In 10 minutes"), n.bigContentView.open(bench).presses())
        assertEquals("and while it comes down over another app", listOf("Done", "In 10 minutes"), n.headsUpContentView.open(bench).presses())
        assertEquals("a watch knows them too", listOf("Done", "In 10 minutes"), androidx.core.app.NotificationCompat.WearableExtender(n).actions.map { it.title.toString() })
        assertEquals(Notifier.channel(Rings.CHANNEL, e.settings.value), n.channelId)
        // Rang once for this time: nothing rings again at 6:01, and tomorrow at six is next.
        assertTrue(rule.work { e.together.due(six + 60_000) }.isEmpty())
        waitFor("tomorrow again") { nextAlarm() >= six + 23 * 3_600_000L }
        // "Done" from the notification, while the Host is still away; the Host learns it when the phone is back.
        n.headsUpContentView.open(bench).press("Done")
        waitFor("gone from the screen and answered") { ringing(r) == null && kotlinx.coroutines.runBlocking { e.tx { seenOf(r).find { it.who == me }?.state } } == Answer.DONE }
        rule.work { b.up() }
        rule.work { until("the Host sees it was done") { b.e.tx { seenOf(r).find { it.who == me }?.state } == Answer.DONE } }
    }

    /** A slow phone starts the ended app for an alarm, and its few seconds are over before the chats are open: the work must go on without them, or it would wait for the next check. */
    @Test fun anAlarmOnASlowPhoneIsNotForgotten() {
        fun left() = androidx.work.WorkManager.getInstance(bench).getWorkInfosForUniqueWork(app.relay.work.Timers.DUE).get()
        rule.work { app.relay.work.Timers.wake(bench) { e } }
        assertTrue("nothing is due: nothing is left to do", left().isEmpty())
        rule.work { app.relay.work.Timers.wake(bench, 200) { kotlinx.coroutines.awaitCancellation() } }
        assertEquals("the rest goes on by itself", 1, left().size)
    }

    /**
     * The time of a planned message comes while the app sleeps in the background and has no line: it noted "waits for a connection", and with that the
     * alarm that would have opened the line was taken back. The message lay there until somebody opened the app (visit 52407460597, also in 1.4.1).
     */
    @Test fun aPlannedMessageOpensTheLineItself() {
        fun left() = androidx.work.WorkManager.getInstance(bench).getWorkInfosForUniqueWork("later").get()
        relay.down(); waitFor("no line") { e.online.value != app.relay.core.Online.ON }
        val m = rule.work { e.chats.schedule(b.id, e.now() + 1_500, "Good night") }
        assertTrue("nothing is asked for before its time", left().isEmpty() && !bench.graph.delivery.holding.value)
        waitFor("it waits for a line") { kotlinx.coroutines.runBlocking { e.tx { later(m)?.failed } } == app.relay.core.Chats.OFFLINE }
        waitFor("the line is asked for") { bench.graph.delivery.holding.value }
        waitFor("and the work goes on without the app") { left().size == 1 }
        // The alarm that rings a moment later knows it too.
        androidx.work.WorkManager.getInstance(bench).cancelAllWork().result.get(); androidx.work.WorkManager.getInstance(bench).pruneWork().result.get()
        rule.work { app.relay.work.Timers.wake(bench) { e } }
        assertTrue("the alarm asks as well", left().isNotEmpty())
        relay.up(); rule.work { e.kick(); b.e.kick() }
        waitFor("it has come") { kotlinx.coroutines.runBlocking { b.e.dao.latest(e.me.value!!.id, 5) }.any { it.message.body == "Good night" } }
    }

    /** The one who sets it: from the chat's menu, for the other person, every day at six; then what became of it. */
    @Test fun settingAReminderForTheOtherPersonAndSeeingWhatBecameOfIt() {
        rule.work { b.down() } // their phone is off at first
        rule.runOnUiThread { rule.activity.nav!!.talk(b.id) }
        rule.tap("More"); rule.tap("Lists, notes and reminders")
        rule.see("Nothing kept here yet")
        rule.tap("New reminder")
        rule.write("Remind of", "Take the tablets")
        rule.see("Host"); rule.tap("Every day")
        rule.see("Every day at")
        rule.tap("Set the reminder")
        rule.see("Reminder set")
        val r = waitFor("kept") { e.dao.liveNudges().size == 1 }.let { e.dao.liveNudges().single() }
        assertEquals(listOf(b.id), r.folk)
        assertEquals(listOf(18 * 60), r.clock)
        rule.see("Not on their phone yet")
        rule.work { b.up() }
        rule.work { until("there") { b.e.dao.nudge(r.id) != null } }
        rule.tap("Take the tablets")
        rule.see("On their phone")
        rule.work { b.e.together.plan(System.currentTimeMillis()); b.e.together.answer(r.id, b.e.dao.nudge(r.id)!!.slot, Answer.DONE) }
        rule.see("Done for")
        // They turn it off on their phone: the one who set it sees that, nothing else.
        rule.work { b.e.together.turnOff(r.id, true) }
        rule.see("They turned this reminder off")
        // The chat itself has one line for it, with the way to it.
        rule.runOnUiThread { rule.activity.nav!!.talk(b.id) }
        rule.see("You set a reminder: Take the tablets")
    }

    /** Two change a note at the same moment: the newer stays, the rest waits beside it to be taken in. */
    @Test fun aNoteChangedByTwoAtOnceKeepsBoth() {
        val n = rule.work { e.together.create(b.id, Shared.NOTE, "Recipe", "Rice\nWater") }
        rule.work { until("there") { b.e.dao.list(n)?.body == "Rice\nWater" } }
        rule.work { relay.down(); e.together.write(n, "Rice\nWater\nSalt"); Thread.sleep(5); b.e.together.write(n, "Rice\nWater\nGinger"); relay.up() }
        waitFor("both here", 40) { e.dao.list(n)?.other == "Salt" }
        go(Page.OneList(n))
        rule.see("Two versions"); rule.see("Salt")
        rule.shot("together/note-two-versions")
        rule.tap("Take them in")
        waitFor("taken in") { e.dao.list(n)!!.let { it.other.isEmpty() && it.body.contains("Salt") && it.body.contains("Ginger") } }
        rule.work { until("on the other phone too") { b.e.dao.list(n)!!.let { it.other.isEmpty() && it.body.contains("Salt") } } }
    }

    /** Lists of every kind from the attach sheet's way and the chat's page; a to-do ticked on the other phone. */
    @Test fun everyKindFromThePage() {
        go(Page.Together(b.id))
        rule.tap("New list or note")
        rule.tap("To-do"); rule.write("Name", "Before the trip"); rule.tap("Create")
        rule.see("To-do list")
        val l = waitFor("made") { e.dao.listsOf(b.id).size == 1 }.let { e.dao.listsOf(b.id).single() }
        assertEquals(Shared.TODO, l.kind)
        rule.write("Add something", "Tickets"); rule.tap("Add")
        rule.work { until("on their phone, a to-do") { b.e.dao.list(l.id)?.kind == Shared.TODO && kotlinx.coroutines.runBlocking { b.e.tx { allItems(l.id) } }.size == 1 } }
    }

    // ---- how it looks: light, dark, a small phone, large text

    private fun scene(dark: Boolean, name: String) {
        if (dark) rule.work { e.save { it.copy(theme = Theme.DARK) } }
        val me = bench.phone.id
        rule.work {
            val r = e.together.remind(b.id, "Take the tablets", listOf(b.id), listOf(8 * 60, 20 * 60), Repeat.DAILY, 0, today, 0)
            until("there") { b.e.dao.nudge(r) != null }
            b.e.together.plan(System.currentTimeMillis()); b.e.together.answer(r, b.e.dao.nudge(r)!!.slot, Answer.DONE)
            until("done") { e.tx { seenOf(r).any { it.state == Answer.DONE } } }
            b.e.together.remind(me, "Call the bank", listOf(me), listOf(10 * 60), Repeat.WEEKDAYS, Nudges.weekday(java.time.DayOfWeek.MONDAY) or Nudges.weekday(java.time.DayOfWeek.THURSDAY), today, 0)
            val t = e.together.create(b.id, Shared.TODO, "Before the trip")
            e.chats.putItem(e.dao.list(t)!!, app.relay.core.ListItem("item-tickets00001", t, "Tickets", true, 1.0, 0, me))
            e.chats.putItem(e.dao.list(t)!!, app.relay.core.ListItem("item-passport0001", t, "Passport", false, 2.0, 0, me))
            e.together.create(b.id, Shared.BUCKET, "One day")
            e.together.create(b.id, Shared.NOTE, "Door code", "Ring twice, then wait")
            until("all there") { e.dao.liveNudges().size == 2 }
            r
        }.let { r ->
            go(Page.Together(b.id)); rule.see("Call the bank"); rule.shot("together/$name-page")
            go(Page.Nudge(b.id, r)); rule.see("Done for"); rule.shot("together/$name-reminder")
            go(Page.Nudge(b.id)); rule.see("Remind of"); rule.shot("together/$name-new")
            rule.runOnUiThread { rule.activity.nav!!.talk(b.id) }; rule.see("set a reminder"); rule.shot("together/$name-chat")
        }
    }

    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun looksLight() = scene(false, "light")
    @Config(qualifiers = "w412dp-h892dp-xhdpi") @Test fun looksDark() = scene(true, "dark")
    @Config(qualifiers = "w320dp-h640dp-xhdpi") @Test fun looksOnASmallPhone() = scene(false, "small")
    @Config(qualifiers = "w412dp-h892dp-xhdpi", fontScale = 2f) @Test fun looksWithLargeText() = scene(false, "large")
}
