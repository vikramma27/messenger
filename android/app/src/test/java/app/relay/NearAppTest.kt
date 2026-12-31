package app.relay

import android.app.Notification
import android.app.NotificationManager
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.SendState
import app.relay.core.SunPlace
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Page
import app.relay.ui.clothWords
import app.relay.ui.greetingWords
import org.junit.After
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneId

/** What is only between two people, touched as they touch it: support without words, greetings, a later answer, patches, a question asked before. */
@RunWith(RobolectricTestRunner::class)
class NearAppTest {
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
    @After fun tearDown() { runCatching { b.close() }; runCatching { relay.close() } }

    private fun go(p: Page) { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(p) }; rule.waitForIdle() }
    private fun home() { rule.runOnUiThread { rule.activity.nav!!.home() }; rule.waitForIdle() }
    private fun mine() = rule.work { e.nears.of(b.id) }
    private fun theirs() = rule.work { b.e.nears.of(app.phone.id) }
    private fun titles() = notes.activeNotifications.mapNotNull { it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() }
    private fun press(text: String) { rule.see(text).performTouchInput { longClick() }; rule.waitForIdle() }

    @Test fun supportWithoutAWordAndItsAnswer() {
        go(Page.Near(b.id)); rule.see("Your thread glows for Host"); rule.tap("I could use some support"); rule.holds("the other phone knows") { theirs().theirs.support > 0 }
        rule.work { b.e.nears.here(app.phone.id) }; rule.see("Host is here for you"); rule.shot("near-1-support")
        go(Page.Talk(b.id)); rule.see("Host is here for you"); rule.tap("Put it out"); rule.gone("Host is here for you"); rule.holds("out on the other phone") { theirs().theirs.support == 0L }
    }

    @Test fun theirsGlowsInTheListAndIsAnsweredInTheChat() {
        home(); rule.work { b.e.nears.support(app.phone.id, true) }; rule.holds("a quiet sign") { "Host could use some support" in titles() }; rule.shot("near-2-glow")
        go(Page.Talk(b.id)); rule.see("Host could use some support"); rule.shot("near-3-strip"); rule.tap("I am here"); rule.see("They know that you are here"); rule.holds("heard") { theirs().let { it.theirs.heard == it.mine.support } }
        rule.work { b.e.nears.support(app.phone.id, false) }; rule.gone("Host could use some support"); rule.holds("the sign went, too") { "Host could use some support" !in titles() }
    }

    @Test fun greetingsNeedBothAndComeWithTheirScene() {
        go(Page.Near(b.id)); rule.tap("Good morning and good night"); rule.see("Waits until Host turns it on, too"); rule.see("Good morning at")
        rule.work { b.e.nears.greet(app.phone.id, true) }; rule.see("They go out by themselves"); rule.shot("near-4-greetings")
        rule.tap("Your words"); rule.write("In the morning", "Rise and shine"); rule.tap("Save"); rule.holds("kept") { mine().wordsMorning == "Rise and shine" }
        val zone = ZoneId.systemDefault(); val day = LocalDate.now(zone).plusDays(1)
        rule.holds("both, there as well") { theirs().greeting }
        rule.work { b.e.nears.due(day.atTime(7, 0).atZone(zone).toInstant().toEpochMilli(), zone) { greetingWords(it, "ta") }; b.e.nears.due(day.atTime(22, 0).atZone(zone).toInstant().toEpochMilli(), zone) { greetingWords(it, "en") } }
        go(Page.Talk(b.id)); rule.see("காலை வணக்கம்"); rule.see("Good night"); rule.see("Sunrise"); rule.see("Moonlight"); rule.shot("near-5-scenes")
        rule.work { e.nears.due(day.atTime(7, 5).atZone(zone).toInstant().toEpochMilli(), zone) { greetingWords(it, "en") } }; rule.see("Rise and shine")
    }

    private fun together() { rule.work { e.nears.greet(b.id, true); b.e.nears.greet(app.phone.id, true) }; rule.holds("both") { mine().greeting } }

    @Test fun theGreetingGoesWithTheSunOfACity() {
        together(); go(Page.Near(b.id)); rule.tap("Good morning at"); rule.see("A time of the clock"); rule.shot("points-3-when"); rule.tap("Sunrise"); rule.see("Whose sun?"); rule.shot("points-3-place"); assertEquals(emptyList<String>(), rule.stumbles())
        rule.write("A city", "Tromso"); rule.tap("Tromso"); rule.holds("chosen") { mine().sunMorning && rule.work { e.nears.place()?.name } == "Tromso" }; rule.see("Sunrise"); rule.see("Sun of")
        rule.tap("Sun of"); rule.write("A city", "nowhere"); rule.see("Not in the list."); rule.write("A city", "Chenn"); rule.tap("Chennai"); rule.holds("changed") { rule.work { e.nears.place()?.name } == "Chennai" }; rule.holds("the sheet is gone: before that no finger reaches the page") { "Whose sun?" !in rule.words() }
        rule.tap("Good night at"); rule.tap("Sunset"); rule.holds("both with the sun") { mine().run { sunMorning && sunNight } }; rule.see("Sunset"); rule.shot("points-3-far")
        rule.tap("Good morning at"); rule.tap("A time of the clock"); rule.see("Choose"); assertTrue("until another time is chosen, the sun stays", mine().sunMorning)
    }

    @Test fun theTimesOfTheSunStandOnThePage() {
        val before = java.util.TimeZone.getDefault(); java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Kolkata"))
        try {
            rule.work { e.nears.place(SunPlace(13.1, 80.3, "Chennai")); e.nears.sun(b.id, true, true); e.nears.sun(b.id, false, true) }; together(); go(Page.Near(b.id))
            rule.see("Sunrise"); rule.see("Sunset"); assertFalse(rule.words(), "far from the clock" in rule.words()); rule.shot("points-3-sun")
        } finally { java.util.TimeZone.setDefault(before) }
    }

    @Test fun whereThePhoneIsOnlyAfterAYes() {
        together(); go(Page.Near(b.id)); rule.tap("Good night at"); rule.tap("Sunset"); rule.tap("About where this phone is")
        rule.holds("Android asks, for the rough place only") { org.robolectric.Shadows.shadowOf(rule.activity).lastRequestedPermission?.requestedPermissions?.toList() == listOf(android.Manifest.permission.ACCESS_COARSE_LOCATION) }
        assertTrue("nothing is chosen before a yes", !mine().sunNight && rule.work { e.nears.place() } == null)
    }

    @org.robolectric.annotation.Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun theSunOnTheNarrowestPhone() { rule.work { e.nears.place(SunPlace(-89.0, 0.0, "South Pole")); e.nears.sun(b.id, true, true); e.save { it.copy(textScale = 1.6f) } }; together(); go(Page.Near(b.id)); rule.see("Sunrise."); rule.shot("points-3-narrow"); assertEquals(emptyList<String>(), rule.stumbles()); assertEquals(emptyList<String>(), rule.crooked()) }

    @Test fun anAnswerIsPutOffAndTheOtherOneSeesIt() {
        val g = rule.work { b.e.chats.send(app.phone.id, "Shall we take the early train?") }; go(Page.Talk(b.id)); press("Shall we take the early train?"); rule.tap("I answer later")
        rule.see("You answer later"); rule.shot("near-6-later"); rule.holds("the other phone knows") { g in theirs().promised }
        rule.work { e.chats.send(b.id, "Yes, the early one") }; rule.gone("You answer later"); rule.holds("answered") { g !in theirs().promised }
        val h = rule.work { e.chats.send(b.id, "Which platform?") }; rule.holds("there") { b.e.dao.message(h) != null }; rule.work { b.e.nears.promise(b.e.dao.message(h)!!, true) }; rule.see("Host has seen it and answers later")
    }

    @Test fun aPatchIsSewnAndOneComes() {
        go(Page.Near(b.id)); rule.tap("Sew on a thank-you"); rule.see("A thank-you for Host"); rule.tap("You listened"); rule.write("What for", "For the long call"); rule.shot("near-7-sew"); rule.tap("Sew it on")
        rule.see("For the long call"); rule.holds("arrived") { theirs().patches.singleOrNull()?.text == "For the long call" }
        home(); rule.work { b.e.nears.thank(app.phone.id, 5, "") }; rule.holds("told") { "Host sewed on a thank-you" in titles() }
        go(Page.Near(b.id)); rule.see("Proud of you"); rule.see("From Host"); rule.shot("near-8-cloth"); val x = rule.stumbles(); assertTrue(x.joinToString(), x.isEmpty())
    }

    /** The cloth lies far down on the page. */
    private fun loom() { rule.see("Count them together").performScrollTo(); rule.waitForIdle() }

    @Test fun theClothOfTheTwoGrows() {
        rule.work { repeat(4) { e.nears.thank(b.id, it, "") } }; go(Page.Near(b.id)); rule.see("4 thank-yous between you"); rule.see("1 more thank-you and it is a ribbon."); loom(); rule.shot("points-4-four")
        rule.work { until("they came") { b.e.nears.of(app.phone.id).sewn == 4 }; b.e.nears.thank(app.phone.id, 2, "For the soup") }; rule.see("5 thank-yous between you"); rule.see("It has just become a ribbon."); loom(); rule.shot("points-4-ribbon"); assertEquals(emptyList<String>(), rule.crooked())
        rule.work { b.e.nears.count(app.phone.id, false) }; rule.see("Host does not want it"); rule.gone("5 thank-yous between you"); loom(); rule.shot("points-4-off")
        rule.work { b.e.nears.count(app.phone.id, true) }; rule.see("5 thank-yous between you"); rule.tap("Count them together"); rule.holds("off for both") { !theirs().theirs.counts }; rule.see("Off for both of you")
    }
    @org.robolectric.annotation.Config(qualifiers = "w320dp-h568dp-night-xhdpi") @Test fun theClothOnTheNarrowestPhone() { rule.work { repeat(7) { e.nears.thank(b.id, it % 6, "") }; e.save { it.copy(textScale = 1.6f) } }; go(Page.Near(b.id)); rule.see("7 thank-yous between you"); loom(); rule.shot("points-4-narrow"); assertEquals(emptyList<String>(), rule.stumbles()); assertEquals(emptyList<String>(), rule.crooked()) }
    @Test fun theClothHasWordsForEveryNumber() {
        assertEquals("The loom is set up. 5 more thank-yous and it is a ribbon.", clothWords(0)); assertEquals("The first threads are in. 4 more thank-yous and it is a ribbon.", clothWords(1)); assertEquals("It is a scarf by now. 1 more thank-you and it is a shawl.", clothWords(49)); assertEquals("It is a sky of cloth by now.", clothWords(5_000))
    }

    @Test fun aQuestionAskedBeforeLeadsThere() {
        val g = rule.work { e.chats.send(b.id, "When does the train to Madurai leave?").also { g -> until("it is there, and that has come back") { (e.dao.message(g)?.state ?: 0) >= SendState.DELIVERED }; e.tx { update(message(g)!!.copy(at = e.now() - 2 * 86_400_000L)) } } }
        go(Page.Talk(b.id)); rule.write("Message", "When does the Madurai train leave?"); rule.see("You asked this before"); rule.shot("near-9-before"); rule.tap("Show"); assertEquals(g, rule.work { e.nears.asked(b.id, "When does the Madurai train leave?") }?.guid)
        rule.tap("Not now"); rule.gone("Not now")
        rule.work { e.save { it.copy(askedBefore = false) } }; rule.write("Message", ""); rule.write("Message", "When does the Madurai train leave now?"); rule.mainClock.advanceTimeBy(2_000); rule.waitForIdle(); assertTrue("You asked this before" !in rule.words())
    }

    @Test fun aHiddenChatSaysNothingOutside() {
        rule.work { e.chats.change(b.id) { it.copy(locked = true) } }; home(); rule.work { b.e.nears.support(app.phone.id, true) }
        rule.holds("told without a name") { "Your contact could use some support" in titles() }; assertTrue(titles().none { "Host" in it })
    }
}
