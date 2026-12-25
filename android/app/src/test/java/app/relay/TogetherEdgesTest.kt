package app.relay

import android.app.AlarmManager
import android.app.DatePickerDialog
import android.app.NotificationManager
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Missed
import app.relay.core.Nudges
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Repeat
import app.relay.core.Shared
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Page
import app.relay.work.BootReceiver
import app.relay.work.Rings
import app.relay.work.Timers
import kotlinx.coroutines.flow.first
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
import org.robolectric.shadows.ShadowDialog
import java.time.LocalDate
import java.time.ZoneId
import java.util.TimeZone

/** Rare moments of notes, lists and reminders on screen: words that arrive while one types, a page left at once, an alarm missed, a chat erased meanwhile. */
@RunWith(RobolectricTestRunner::class)
class TogetherEdgesTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private val me get() = bench.phone.id
    private val android get() = bench.getSystemService(NotificationManager::class.java)
    private val alarms get() = shadowOf(bench.getSystemService(AlarmManager::class.java))
    private lateinit var relay: Relay
    private lateinit var b: Phone
    private val zone0 = TimeZone.getDefault()

    @Before fun setUp() {
        relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        b = rule.work { relay.join("Host", "host_one") }
        rule.work { befriend(bench.phone, b) }
        rule.see("Chats")
    }
    @After fun tearDown() { TimeZone.setDefault(zone0); runCatching { b.close() }; bench.phone.close(); relay.close() }

    private fun waitFor(what: String, seconds: Int = 20, ok: () -> Boolean) = try { rule.waitUntil(seconds * 1000L) { rule.waitForIdle(); shadowOf(Looper.getMainLooper()).idle(); ok() } } catch (x: Throwable) {
        throw AssertionError("$what. On screen: ${rule.words()}; shown: ${android.activeNotifications.map { it.tag }}", x)
    }
    private fun go(p: Page) { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(p) }; rule.waitForIdle() }
    private fun back() { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
    private fun type(text: String) { rule.onAllNodes(hasSetTextAction()).onLast().performTextReplacement(text); rule.waitForIdle() }
    private fun list(id: String) = runBlocking { e.dao.list(id) }
    private fun lockAndOpen() {
        bench.graph.lock.shown.value = true; rule.waitForIdle()
        bench.graph.lock.shown.value = false; rule.waitForIdle()
    }

    // ---- notes

    /** Somebody else's line arrives while this person is still writing: it is kept beside, on both phones. */
    @Test fun aLineThatArrivesWhileOneWritesIsNotLost() {
        val n = rule.work { b.e.together.create(me, Shared.NOTE, "Recipe", "Rice\nWater") }
        waitFor("the note") { list(n)?.body == "Rice\nWater" }
        go(Page.OneList(n)); rule.see("Last changed by Host")
        rule.mainClock.autoAdvance = false // the pause after the last letter does not end meanwhile
        rule.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("Rice\nWater\nPepper")
        rule.work { b.e.together.write(n, "Rice\nWater\nSalt"); until("arrived") { e.dao.list(n)!!.body.contains("Salt") } }
        rule.mainClock.autoAdvance = true
        waitFor("written down, the other line beside it") { list(n)!!.let { it.body == "Rice\nWater\nPepper" && it.other == "Salt" } }
        rule.see("Two versions"); rule.see("Host changed this note at the same time")
        rule.work { until("on the other phone too") { b.e.dao.list(n)!!.let { it.body.contains("Pepper") && it.other == "Salt" } } }
    }

    /** Left with the back gesture right after the last letter: it is written down. Opened and left without a change: nothing is sent. */
    @Test fun theLastLettersAreKeptWhenThePageIsLeftAtOnce() {
        val n = rule.work { e.together.create(b.id, Shared.NOTE, "Ideas", "One") }
        go(Page.OneList(n))
        rule.mainClock.autoAdvance = false
        rule.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("One\nTwo")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.mainClock.autoAdvance = true
        waitFor("written down") { list(n)!!.body == "One\nTwo" }
        val at = list(n)!!.bodyAt
        go(Page.OneList(n)); rule.see("Last changed by you"); back(); rule.waitForIdle()
        assertEquals("only looked at", at, list(n)!!.bodyAt)
    }

    @Test fun whatWasTypedInANoteOutlivesTheLock() {
        val n = rule.work { e.together.create(b.id, Shared.NOTE, "Ideas", "One") }
        go(Page.OneList(n))
        rule.mainClock.autoAdvance = false
        rule.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("One\nThree")
        bench.graph.lock.shown.value = true
        rule.mainClock.autoAdvance = true; rule.waitForIdle()
        bench.graph.lock.shown.value = false; rule.waitForIdle()
        rule.see("Three")
        waitFor("written down") { list(n)!!.body == "One\nThree" }
        assertTrue("no second version of one's own words", list(n)!!.other.isEmpty())
    }

    @Test fun aNoteAndALineThatAreTooLongAreCutWithAWord() {
        val n = rule.work { e.together.create(b.id, Shared.NOTE, "Ideas", "One") }
        go(Page.OneList(n))
        type("a".repeat(10_050))
        rule.see("A note holds 10,000 letters. The end was left out.")
        val l = rule.work { e.together.create(b.id, Shared.LIST, "Shopping") }
        go(Page.OneList(l)); rule.see("Nothing on it yet")
        rule.write("Add something", "b".repeat(500) + "cc")
        rule.tap("Add")
        rule.see("One line holds 500 letters. The rest is still in the field.")
        waitFor("the line") { runBlocking { e.dao.itemsFlow(l).first() }.singleOrNull()?.text?.length == 500 }
        rule.tap("Add")
        waitFor("the rest is a line of its own") { runBlocking { e.dao.itemsFlow(l).first() }.map { it.text }.contains("cc") }
    }

    // ---- the chat goes while its page is open

    @Test fun aListAndAReminderWhoseChatIsErasedCloseTheirPages() {
        val l = rule.work { e.together.create(b.id, Shared.LIST, "Shopping") }
        go(Page.OneList(l)); rule.see("Nothing on it yet")
        rule.work { e.chats.clear(b.id, true) }
        rule.see("The list was deleted.")
        rule.gone("Nothing on it yet")
        val r = rule.work { e.together.remind(b.id, "Water the plants", listOf(me), listOf(18 * 60), Repeat.DAILY, 0, LocalDate.now().toEpochDay(), 0) }
        go(Page.Nudge(b.id, r)); rule.see("Water the plants")
        rule.work { e.chats.clear(b.id, true) }
        rule.see("The reminder was stopped.")
        assertFalse("not turned into a new one: ${rule.words()}", rule.words().contains("New reminder"))
    }

    // ---- reminders

    /** "Both" is chosen, then the app is locked: it does not go back to the other person alone. */
    @Test fun forWhomStaysChosenThroughTheLock() {
        go(Page.Nudge(b.id, null))
        rule.write("Remind of", "Water the plants")
        rule.tap("Both"); rule.tap("Every day")
        lockAndOpen()
        rule.see("Water the plants")
        rule.tap("Set the reminder"); rule.see("Reminder set")
        waitFor("kept") { e.dao.liveNudges().size == 1 }
        assertEquals("for both", emptyList<String>(), e.dao.liveNudges().single().folk)
    }

    /** The phone was off all day: it does not ring in the evening, and it is not forgotten either. */
    @Test fun aReminderOfAChatThatWasMissedIsToldWhenTheAppOpens() {
        val z = ZoneId.systemDefault(); val yesterday = LocalDate.now().toEpochDay() - 1
        val r = rule.work { e.together.remind(b.id, "Water the plants", listOf(me), listOf(480), Repeat.DAILY, 0, yesterday, 0) }
        val eight = Nudges.instant(Nudges.slot(yesterday, 480), z)
        rule.work { e.together.plan(eight - 1_000); Rings.ring(bench, e, eight + 7 * 3_600_000L) }
        assertTrue("seven hours late: no sound", android.activeNotifications.none { it.tag == Rings.tag(r) })
        val m = rule.work { e.dao.remindersFlow().first() }.single()
        assertEquals("Water the plants", m.text); assertEquals(eight, m.at)
        rule.see("1 reminder while you were away")
        go(Page.Reminders); rule.see("Water the plants"); rule.see("Missed")
        waitFor("told once") { runBlocking { e.dao.reminder(m.id) }?.missed == Missed.TOLD }
        assertTrue("tomorrow it rings again", rule.work { e.dao.nudge(r) }!!.next > eight)
    }

    @Test fun withNotificationsOffAReminderIsToldInTheApp() {
        rule.work { e.save { it.copy(notify = false) } }
        val z = ZoneId.systemDefault(); val yesterday = LocalDate.now().toEpochDay() - 1
        rule.work { e.together.remind(b.id, "Water the plants", listOf(me), listOf(480), Repeat.DAILY, 0, yesterday, 0) }
        val eight = Nudges.instant(Nudges.slot(yesterday, 480), z)
        rule.work { e.together.plan(eight - 1_000); Rings.ring(bench, e, eight + 1_000) }
        assertEquals(1, rule.work { e.dao.remindersFlow().first() }.size)
    }

    /** The clock or the time zone was set: what is due rings, then everything is worked out anew. */
    @Test fun afterAFlightItRingsByTheClockOfTheNewPlace() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"))
        val tomorrow = LocalDate.now().toEpochDay() + 1
        val r = rule.work { e.together.remind(b.id, "Tablets", listOf(me), listOf(480), Repeat.ONCE, 0, tomorrow, 0).also { Timers.plan(bench, e) } }
        fun at(zone: String) = Nudges.instant(Nudges.slot(tomorrow, 480), ZoneId.of(zone))
        fun next() = alarms.scheduledAlarms.minOfOrNull { it.triggerAtMs }
        waitFor("set for eight in India") { next() == at("Asia/Kolkata") }
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/London"))
        bench.sendBroadcast(Intent(bench, BootReceiver::class.java).setAction(Intent.ACTION_TIMEZONE_CHANGED))
        waitFor("set for eight in London") { next() == at("Europe/London") && runBlocking { e.dao.nudge(r) }!!.next == at("Europe/London") }
        assertTrue("nothing rang on the way", android.activeNotifications.none { it.tag == Rings.tag(r) })
    }

    /** The phone is full when a reminder rings: it rings once, not at every look, and the next look comes later. */
    @Test fun onAFullPhoneAReminderRingsOnce() {
        val z = ZoneId.systemDefault(); val yesterday = LocalDate.now().toEpochDay() - 1
        val r = rule.work { e.together.remind(b.id, "Tablets", listOf(me), listOf(480), Repeat.DAILY, 0, yesterday, 0) }
        val eight = Nudges.instant(Nudges.slot(yesterday, 480), z)
        rule.work { e.together.plan(eight - 1_000) }
        rule.work { e.tx { e.db.openHelper.writableDatabase.execSQL("CREATE TEMP TRIGGER full BEFORE UPDATE ON Nudge BEGIN SELECT RAISE(FAIL, 'database or disk is full'); END") } }
        rule.work { runCatching { Rings.ring(bench, e, eight + 1_000) } }
        waitFor("it rings") { android.activeNotifications.any { it.tag == Rings.tag(r) } }
        android.cancelAll()
        rule.work { runCatching { Rings.ring(bench, e, eight + 2_000) } }
        assertTrue("not a second time", android.activeNotifications.none { it.tag == Rings.tag(r) })
        // There is room again: it is written down, and tomorrow is next.
        rule.work { e.tx { e.db.openHelper.writableDatabase.execSQL("DROP TRIGGER full") } }
        rule.work { Rings.ring(bench, e, eight + 3_000) }
        assertTrue(rule.work { e.dao.nudge(r) }!!.next > eight + 3_000)
        assertTrue("still said once", android.activeNotifications.none { it.tag == Rings.tag(r) })
    }

    /** The words of a reminder are typed, then the calendar is closed without a day: the words are still there. */
    @Test fun closingTheCalendarKeepsTheWords() {
        go(Page.Reminders)
        rule.tap("New reminder")
        rule.write("Remind me of", "Call the dentist")
        rule.tap("Save")
        rule.waitUntil(10_000) { rule.waitForIdle(); ShadowDialog.getLatestDialog() is DatePickerDialog }
        rule.runOnUiThread { ShadowDialog.getLatestDialog().cancel() }
        rule.see("Call the dentist")
        assertTrue(rule.work { e.dao.remindersFlow().first() }.isEmpty())
    }
}
