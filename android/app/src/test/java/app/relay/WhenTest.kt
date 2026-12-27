package app.relay

import android.provider.Settings
import android.provider.Settings.Global
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Reminder
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Cal
import app.relay.ui.Daylight
import app.relay.ui.Page
import app.relay.ui.named
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.TimeZone
import app.relay.ui.clock as told

/** Choosing a day and a time in the app's own calendar and on its two cords: by touch, by typing, by a screen reader, on every size of screen. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h892dp-xhdpi")
class WhenTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private var other: Phone? = null
    private val zone0 = TimeZone.getDefault()
    private val today = LocalDate.of(2030, 3, 14) // a Thursday

    @Before fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        Cal.held = Cal.at(today, 10 * 60 + 20); Daylight.held = 10f
        relay = Relay()
        rule.work { e.account.join(relay.door(), "guest_one", "Guest"); e.save { it.copy(introDone = true, backupNoted = true, theme = Theme.LIGHT) } }
        rule.see("Chats")
    }
    @After fun tearDown() { TimeZone.setDefault(zone0); Cal.held = null; Daylight.held = null; other?.close(); app.phone.close(); relay.close() }

    private fun go(p: Page) { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(p) }; rule.waitForIdle() }
    /** Back goes to the window in front, which is the sheet. */
    private fun back() { rule.runOnUiThread { (org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.activity.ComponentDialog).onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
    private fun contact(): Phone = other ?: rule.work { relay.join("Contact", "contact_one") }.also { p -> other = p; rule.work { befriend(app.phone, p) } }
    private fun next() = rule.work { e.tx { nextReminder() } }
    /** A new reminder, up to the question when. */
    private fun ask() { go(Page.Reminders); rule.tap("New reminder"); rule.write("Remind me of", "Water the plants"); rule.tap("Save"); rule.see("When?"); rule.waitForIdle() }
    /** One that stands there already is given another time. */
    private fun askAnother(at: Long) { rule.work { e.tx { put(Reminder(text = "Water the plants", at = at)) } }; go(Page.Reminders); rule.tap("Another time"); rule.see("Remind me ") }
    private fun at(day: LocalDate, hour: Int, minute: Int) = Cal.at(day, hour * 60 + minute)
    private fun said(day: String, at: Long) = "Remind me $day at ${told(app, at)}"
    private fun whole(on: Boolean) { Settings.System.putString(app.contentResolver, Settings.System.TIME_12_24, if (on) "24" else "12") }
    private fun node(name: String): SemanticsNodeInteraction = rule.onAllNodes(hasContentDescription(name)).onLast()
    private fun state(name: String) = node(name).fetchSemanticsNode().config[SemanticsProperties.StateDescription]
    private fun there(text: String) = rule.onAllNodes(hasText(text, substring = true) or hasContentDescription(text, substring = true)).fetchSemanticsNodes(false).isNotEmpty()
    private fun off(text: String) = rule.onAllNodes(hasText(text, substring = true) or hasContentDescription(text, substring = true)).fetchSemanticsNodes(false).last().config.getOrNull(SemanticsProperties.Disabled) != null
    private fun fine(where: String) { assertEquals(where, emptyList<String>(), rule.stumbles()); assertEquals(where, emptyList<String>(), rule.crooked()) }

    // ---- by touch

    @Test fun aDayAndATimeAreChosenAndArrive() {
        ask()
        rule.see(said("today", at(today, 11, 20)))
        rule.pick(LocalDate.of(2030, 4, 2), 18, 45)
        fine("the sheet")
        val then = at(LocalDate.of(2030, 4, 2), 18, 45)
        rule.tap(said(named("EEEdMMM", LocalDate.of(2030, 4, 2)), then))
        rule.see("Water the plants"); rule.gone("Later month"); rule.gone("When?")
        rule.work { until("planned") { e.tx { nextReminder() } == then } }
    }

    @Test fun whoClosesItChangesNothing() {
        val was = at(LocalDate.of(2030, 3, 20), 8, 0)
        askAnother(was)
        for (way in listOf({ rule.tap("Close") }, { back() })) {
            if (!there("Later month")) rule.tap("Another time")
            rule.pick(LocalDate.of(2030, 3, 28), 22, 15)
            way(); rule.gone("Later month")
            assertEquals("nothing is changed", was, next())
        }
        rule.tap("Another time"); rule.see(said(named("EEEdMMM", LocalDate.of(2030, 3, 20)), was)) // and begins with its own time again
    }

    @Test fun whatIsOverIsNotTaken() {
        ask()
        assertTrue("yesterday cannot be touched", off(rule.dayName(today.minusDays(1)))); assertFalse("today can", off(rule.dayName(today)))
        assertTrue("no month before this one", off("Earlier month"))
        rule.cord("Hour", 8)
        rule.tap("Remind me today at")
        rule.see("Choose a time that is still to come.")
        assertTrue("the sheet stays open", there("Later month")); assertNull(next())
        rule.pick(today.plusDays(1)); rule.tap("Remind me tomorrow at")
        rule.work { until("planned") { e.tx { nextReminder() } == at(today.plusDays(1), 8, 20) } }
    }

    /** The sheet is open over midnight: "today" becomes yesterday and is not taken any more. */
    @Test fun openOverMidnight() {
        Cal.held = at(today, 23, 50); ask()
        rule.see("Remind me tomorrow at"); rule.pick(today, 23, 55); rule.see("Remind me today at")
        rule.runOnUiThread { Cal.held = at(today.plusDays(1), 0, 1) }; rule.waitForIdle()
        assertTrue(off(rule.dayName(today)))
        rule.tap("Remind me "); rule.see("still to come"); assertNull(next())
        rule.pick(today.plusDays(1), 0, 30); rule.tap("Remind me today at")
        rule.work { until("planned") { e.tx { nextReminder() } == at(today.plusDays(1), 0, 30) } }
    }

    /** Whoever travels with the sheet open means the time on the clock before them. */
    @Test fun anotherTimeZoneWhileItIsOpen() {
        val day = today.plusDays(3); ask(); rule.pick(day, 18, 45)
        val berlin = at(day, 18, 45); rule.runOnUiThread { TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata")) }
        rule.tap("Remind me "); rule.gone("When?"); val there = at(day, 18, 45)
        assertEquals("three hours and a half, or four and a half", 4 * 3_600_000L + 1_800_000L, berlin - there)
        rule.work { until("planned") { e.tx { nextReminder() } == there } }
    }

    @Test fun theMonthsPass() {
        ask()
        rule.see(named("LLLLyyyy", today))
        repeat(3) { rule.tap("Later month") }
        rule.see(named("LLLLyyyy", today.plusMonths(3))); rule.see(rule.dayName(LocalDate.of(2030, 6, 30)))
        rule.tap("Earlier month"); rule.see(named("LLLLyyyy", today.plusMonths(2)))
        node(rule.dayName(LocalDate.of(2030, 5, 15))).performTouchInput { swipe(center, center - Offset(300.dp.toPx(), 0f), 120) }; rule.waitForIdle()
        rule.see(named("LLLLyyyy", today.plusMonths(3)))
        rule.see(said("today", at(today, 11, 20))) // looking on changes nothing
    }

    @Test fun aCordIsPulledAndTouched() {
        ask()
        fun minute() = node("Minute").fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current.toInt()
        val was = minute()
        node("Minute").performTouchInput { down(center); repeat(12) { moveBy(Offset(0f, -12.dp.toPx())) }; advanceEventTime(400); moveBy(Offset(0f, -0.1f)); up() }; rule.waitForIdle()
        assertTrue("pulled up by four steps, less the first bit: $was, now ${minute()}", minute() - was in 3..4)
        val now = minute()
        node("Minute").performTouchInput { down(center + Offset(0f, 36.dp.toPx())); up() }; rule.waitForIdle()
        assertEquals("the word below the knot is touched", now + 1, minute())
        rule.cord("Minute", 59); node("Minute").performTouchInput { down(center + Offset(0f, 36.dp.toPx())); up() }; rule.waitForIdle()
        assertEquals("after the last comes the first", 0, minute())
        rule.see(said("today", at(today, 11, 0))) // and the hour stays what it was
    }

    /** Two touches one after the other, before the sheet is gone: one reminder. */
    @Test fun touchedTwiceItIsOne() {
        ask()
        rule.runOnUiThread {
            val go = rule.onAllNodes(hasText("Remind me today at", substring = true)).fetchSemanticsNodes(false).last().config[SemanticsActions.OnClick].action!!
            go(); go()
        }
        rule.work { until("planned") { e.tx { nextReminder() } != null }; kotlinx.coroutines.delay(700) }
        assertEquals(1, rule.work { e.db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM Reminder").use { it.moveToFirst(); it.getInt(0) } })
    }

    // ---- by typing

    @Test fun typedToTheMinute() {
        ask()
        rule.tap("Type it")
        rule.see("What you leave empty stays as it is.")
        rule.write("Day", "5"); rule.write("Hour", "7"); rule.write("Minute", "05"); rule.tap("PM")
        val then = at(LocalDate.of(2030, 4, 5), 19, 5) // the 5th of March is over
        rule.see(said(named("EEEdMMM", LocalDate.of(2030, 4, 5)), then)); fine("typed")
        rule.write("Month", "2"); rule.write("Day", "31"); rule.see("There is no such day."); assertTrue(off("There is no such day"))
        rule.write("Month", ""); rule.write("Day", "5"); rule.write("Minute", "75"); rule.see("There is no such time.")
        rule.write("Minute", "05")
        rule.tap("Show the calendar"); rule.see(rule.dayName(LocalDate.of(2030, 4, 5))); assertEquals("5", state("Minute").trimStart('0'))
        rule.tap("Remind me "); rule.work { until("planned") { e.tx { nextReminder() } == then } }
    }

    /** The hours of the thread go before they reach the row of days: whatever is chosen, that row looks the same. */
    @Test fun noHourLiesOverTheDays() {
        val p = contact(); rule.runOnUiThread { rule.activity.nav!!.talk(p.id) }; rule.write("Message", "Good morning"); rule.tap("Send later"); rule.see("Type a time")
        fun above(minute: Int): List<Int> {
            rule.cord("Time", minute); rule.shot("when/quick-$minute"); val b = node("Time").fetchSemanticsNode().boundsInWindow; val high = (24 * rule.density.density).toInt()
            val i = android.graphics.BitmapFactory.decodeFile("build/shots/when/quick-$minute.png"); return IntArray(b.width.toInt() * high).also { i.getPixels(it, 0, b.width.toInt(), b.left.toInt(), b.top.toInt() - high, b.width.toInt(), high) }.toList()
        }
        val rest = above(1440 + 720); for (off in listOf(30, 45, 50)) assertEquals("$off minutes later", rest, above(1440 + 720 + off))
    }

    /** "Send later", to the minute: the keyboard is there at once, and the words go out at that time. */
    @Test fun aMessageForLaterIsTypedToTheMinute() {
        Cal.held = null // the message is held against the real clock
        val p = contact(); val then = LocalDate.now().plusDays(40)
        rule.runOnUiThread { rule.activity.nav!!.talk(p.id) }; rule.write("Message", "Good morning"); rule.tap("Send later"); rule.tap("Type a time")
        rule.write("Day", "${then.dayOfMonth}"); rule.write("Month", "${then.monthValue}"); rule.write("Year", "${then.year}"); rule.write("Hour", "23"); rule.write("Minute", "7")
        rule.tap("Send ${named(if (then.year == LocalDate.now().year) "EEEdMMM" else "EEEdMMMyyyy", then)}")
        rule.gone("Type it"); rule.gone("Type a time")
        val due = at(then, 23, 7) // messages are timed by the common clock, which may be some moments off this one
        rule.work { until("it waits") { e.tx { dueLater(due + 5_000) }.size == 1 } }; assertTrue(rule.work { e.tx { dueLater(due - 5_000) } }.isEmpty())
    }

    // ---- the clock of this phone

    @Test fun aPhoneThatCountsTwentyFourHours() {
        whole(true); ask()
        rule.cord("Hour", 18); rule.cord("Minute", 5)
        assertEquals("18", state("Hour")); assertEquals("05", state("Minute")); assertFalse(there("PM"))
        rule.see("Remind me today at 18:05"); rule.tap("Type it"); assertFalse(there("PM")); rule.write("Hour", "0"); rule.write("Minute", "0"); rule.write("Day", "15")
        rule.see("Remind me tomorrow at 00:00"); rule.shot("when/typed-24")
        rule.tap("Remind me "); rule.work { until("planned") { e.tx { nextReminder() } == at(today.plusDays(1), 0, 0) } }
    }

    /** In the night when the clocks go forward half past two does not exist: the button says what it will be. */
    @Test fun theHourThatIsLeftOut() {
        whole(true); ask()
        rule.pick(LocalDate.of(2030, 3, 31), 2, 30); rule.see("at 03:30"); rule.tap("Remind me ")
        rule.work { until("planned") { e.tx { nextReminder() } == java.time.Instant.parse("2030-03-31T01:30:00Z").toEpochMilli() } }
    }

    // ---- by a screen reader

    @Test fun aScreenReaderFindsItsWay() {
        ask()
        assertTrue(there("Today, ${rule.dayName(today)}")); assertEquals("11 AM", state("Hour").replace('\u00A0', ' ').replace('\u202F', ' ')); assertEquals("20", state("Minute"))
        fun act(cord: String, name: String) { rule.runOnUiThread { node(cord).fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == name }.action() }; rule.waitForIdle() }
        act("Hour", "One hour later"); act("Minute", "Ten minutes earlier"); act("Minute", "One minute later")
        rule.see(said("today", at(today, 12, 11)))
        val days = rule.onAllNodes(SemanticsMatcher("a day") { n -> n.config.getOrNull(SemanticsProperties.ContentDescription)?.any { "2030" in it } == true }).fetchSemanticsNodes(false)
        assertEquals("each day of the month once", 31, days.count { n -> n.config[SemanticsProperties.ContentDescription].any { "March" in it } })
        assertEquals("one is chosen", 1, days.count { it.config.getOrNull(SemanticsProperties.Selected) == true })
    }

    // ---- what is chosen waits

    @Test fun turningThePhoneAndTheLockKeepIt() {
        ask(); rule.pick(LocalDate.of(2030, 5, 9), 21, 40)
        val words = said(named("EEEdMMM", LocalDate.of(2030, 5, 9)), at(LocalDate.of(2030, 5, 9), 21, 40)); rule.see(words)
        rule.activityRule.scenario.recreate(); rule.see(words)
        app.graph.lock.shown.value = true; rule.waitForIdle(); app.graph.lock.shown.value = false; rule.waitForIdle(); rule.see(words)
        rule.tap("Type it"); rule.write("Minute", "41"); rule.activityRule.scenario.recreate()
        rule.tap("Remind me "); rule.work { until("planned") { e.tx { nextReminder() } == at(LocalDate.of(2030, 5, 9), 21, 41) } }
    }

    // ---- events, and reminders of a chat

    @Test fun theTimeOfAnEvent() {
        val p = contact(); go(Page.Meeting(p.id)); rule.write("What is it?", "Dinner"); rule.tap("Tap to change the time"); rule.see("When is it?")
        rule.pick(LocalDate.of(2030, 4, 20), 19, 30); rule.tap("Set for "); rule.gone("When is it?"); rule.see("Dinner")
        rule.tap("Send to the chat"); val then = at(LocalDate.of(2030, 4, 20), 19, 30)
        rule.work { until("the event arrives with its time") { p.e.dao.latest(app.phone.id, 10).any { "$then" in it.toString() } } }
    }

    @Test fun theDaysAndTimesOfAReminderInAChat() {
        Cal.held = null
        val p = contact(); val now = LocalDate.now()
        go(Page.Nudge(p.id)); rule.write("Remind of", "Water the plants"); rule.tap("Every day")
        rule.tap("Other time"); rule.see("Hour"); assertFalse("a time has no day", there("Later month")); rule.cord("Hour", 6); rule.cord("Minute", 35); rule.shot("when/only-a-time"); rule.tap("Choose "); rule.gone("Minute")
        rule.tap("Until"); rule.see("Until which day?"); assertFalse(there("Minute")); rule.pick(now.plusDays(45)); rule.shot("when/only-a-day"); rule.tap("Choose "); rule.gone("Until which day?")
        // Later than its end: the end goes along.
        rule.tap("From"); rule.see("From which day?"); rule.pick(now.plusDays(60)); rule.tap("Choose "); rule.gone("From which day?")
        rule.tap("Set the reminder"); rule.see("Reminder set")
        rule.holds("kept") { e.dao.liveNudges().size == 1 }
        val n = e.dao.liveNudges().single()
        assertTrue("the time is among them", 6 * 60 + 35 in n.clock); assertEquals(now.plusDays(60).toEpochDay(), n.start); assertEquals(n.start, n.end)
    }

    // ---- how it looks

    private fun looks(name: String, both: Boolean = true) {
        for (night in if (both) listOf(false, true) else listOf(false)) {
            Daylight.held = if (night) 22.5f else 10f; rule.work { e.save { it.copy(theme = if (night) Theme.DARK else Theme.LIGHT) } }; rule.waitForIdle()
            val t = if (night) "night" else "day"
            if (there("Later month")) { rule.shot("when/$name-$t"); fine("$name $t") }
            if (!there("Minute")) { rule.tap("Time"); rule.shot("when/$name-time-$t"); fine("$name time $t"); rule.tap("Day") }
        }
        rule.tap("Type it"); rule.shot("when/$name-typed"); fine("$name typed"); rule.tap("Show the calendar")
        assertTrue("the button is in sight", rule.whole("Remind me Thu"))
    }

    @Test fun onAPhone() { ask(); rule.pick(LocalDate.of(2030, 3, 21), 18, 45); looks("phone") }

    @Config(qualifiers = "w320dp-h568dp-xhdpi")
    @Test fun onASmallPhone() { ask(); rule.pick(LocalDate.of(2030, 3, 21), 18, 45); looks("small") }

    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f)
    @Test fun onASmallPhoneWithLargeText() { ask(); rule.pick(LocalDate.of(2030, 3, 21), 18, 45); looks("small-large") }

    @Test fun withLargeText() { rule.work { e.save { it.copy(textScale = 1.6f) } }; ask(); rule.pick(LocalDate.of(2030, 3, 21), 18, 45); looks("large") }

    @Config(qualifiers = "w800dp-h360dp-land-xhdpi")
    @Test fun lyingDown() { ask(); rule.pick(LocalDate.of(2030, 3, 21), 18, 45); looks("lying") }

    @Config(qualifiers = "w840dp-h1200dp-xhdpi")
    @Test fun onATablet() { ask(); rule.pick(LocalDate.of(2030, 3, 21), 18, 45); looks("tablet") }

    /** A language with long names, a week that begins on Monday, and the day before the month. */
    @Config(qualifiers = "de-rDE-w360dp-h780dp-xhdpi")
    @Test fun inAnotherLanguage() {
        ask(); rule.pick(LocalDate.of(2030, 9, 30), 7, 5); rule.shot("when/german"); fine("german")
        val monday = node(rule.dayName(LocalDate.of(2030, 9, 30))).fetchSemanticsNode().boundsInRoot; val sunday = node(rule.dayName(LocalDate.of(2030, 9, 29))).fetchSemanticsNode().boundsInRoot
        assertTrue("Monday stands first, Sunday last", monday.left < sunday.left && monday.top > sunday.top)
    }

    // ---- how it moves

    @Test fun howTheSheetMoves() {
        ask()
        Global.putFloat(app.contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED); rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED); rule.waitForIdle()
        rule.mainClock.autoAdvance = false; pass(1_500)
        moments("month", { node("Later month").performClick() }, 48, 112, 192); pass(1_000); shot("month-rest")
        rule.onAllNodes(hasContentDescription(rule.dayName(LocalDate.of(2030, 3, 30)))).fetchSemanticsNodes(false).forEach { assertTrue("nothing of the month before looks in at the edge: ${it.boundsInRoot}", it.boundsInRoot.width <= 0f) }
        node("Earlier month").performClick(); pass(1_000)
        moments("button", { node(rule.dayName(LocalDate.of(2030, 3, 26))).performClick() }, 64, 144, 240, 400); pass(1_000)
        moments("cord", { node("Minute").performTouchInput { down(center); repeat(5) { moveBy(Offset(0f, -30.dp.toPx())) }; up() } }, 32, 96, 240, 640); pass(2_000)
        shot("rest")
        rule.mainClock.autoAdvance = true
    }
    private fun pass(ms: Long) { rule.waitForIdle(); rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }
    private fun shot(name: String) = captureScreenRoboImage("build/shots/when/film-$name.png")
    private fun moments(name: String, go: () -> Unit, vararg at: Long) { go(); var was = 0L; at.forEach { t -> pass(t - was); was = t; shot("$name-${t}ms") } }
}
