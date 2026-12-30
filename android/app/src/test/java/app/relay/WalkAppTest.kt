package app.relay

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Body
import app.relay.core.DayPart
import app.relay.core.Extra
import app.relay.core.Kv
import app.relay.core.Offers
import app.relay.core.Phone
import app.relay.core.Quarters
import app.relay.core.Recorded
import app.relay.core.Relay
import app.relay.core.Span
import app.relay.core.Theme
import app.relay.core.Walk
import app.relay.core.WalkCard
import app.relay.core.WalkDay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.json
import app.relay.ui.Page
import app.relay.ui.steps
import app.relay.ui.tallyWords
import app.relay.ui.walkOf
import app.relay.work.Counted
import app.relay.work.StepReceiver
import app.relay.work.StepRecorder
import app.relay.work.StepSource
import app.relay.work.Strides
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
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
import org.robolectric.annotation.Config

/** The walk as a person meets it: the offer at the start and after an update, the page, a card and its way to somebody else. The step counter is one of the test. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w384dp-h832dp-xhdpi")
class WalkAppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val nav get() = rule.activity.nav!!
    private val steps = Pretended()
    private lateinit var relay: Relay
    private val others = ArrayList<Phone>()

    @Before fun setUp() { relay = Relay(); (app.graph as BenchGraph).home = relay.door() }
    @After fun tearDown() { others.forEach { it.close() }; app.phone.close(); relay.close() }

    private fun counts() { app.graph.strides.source = steps }
    private fun allow() = shadowOf(app).grantPermissions(Strides.PERMISSION)
    private fun answer(yes: Boolean) {
        val q = shadowOf(rule.activity).lastRequestedPermission!!; assertEquals(listOf(Strides.PERMISSION), q.requestedPermissions.toList()); if (yes) allow()
        rule.runOnUiThread { rule.activity.onRequestPermissionsResult(q.requestCode, q.requestedPermissions, intArrayOf(if (yes) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED)) }; rule.waitForIdle()
    }
    private fun signUp() = rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User") }
    private fun enter() { signUp(); rule.work { e.save { it.copy(introDone = true) } }; rule.see("Chats") }
    /** Somebody who has answered the offer long ago. */
    private fun settled() { enter(); rule.work { e.offers.done(Offers.WALK) }; counts(); allow() }
    private fun friend() = rule.work { relay.join("Contact", "contact_one") }.also { others += it; rule.work { befriend(app.phone, it) } }
    /** Through the four questions of the start to its last button. */
    private fun start() { repeat(6) { if ("Not now" in rule.words() && INVITES !in rule.words()) { rule.tap("Not now"); rule.mainClock.advanceTimeBy(1_500); rule.waitForIdle() } }; rule.tap("Start") }
    private fun on() = rule.work { e.walks.plan().on }
    private fun open(days: Int = 60) { rule.work { Invented.fill(e, days) }; page() }
    private fun page() { rule.runOnUiThread { nav.home(); nav.go(Page.Walk) }; rule.waitForIdle() }
    /** The page's own clock goes on: whatever wanted to come by itself has come. */
    private fun later() { repeat(3) { rule.mainClock.advanceTimeBy(1_000); rule.waitForIdle(); Thread.sleep(100) }; rule.waitForIdle() }
    private fun leave() { rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED); rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED); rule.waitForIdle() }
    private val yesterday get() = LocalDate.ofEpochDay(Walk.dayOf(Walk.slot(e.now(), ZoneId.systemDefault())) - 1)

    // ---- the offer

    @Test fun aNewPersonIsAskedOnceAtTheEndOfTheStart() {
        counts(); signUp(); rule.see("1 of 4"); start()
        rule.see(INVITES); rule.see("Counting begins the moment you turn it on"); rule.shot("walk-start"); assertEquals(emptyList<String>(), rule.stumbles()); assertNull("Android asks only after the yes", shadowOf(rule.activity).lastRequestedPermission?.takeIf { Strides.PERMISSION in it.requestedPermissions })
        rule.tap("Turn on"); answer(true)
        rule.see("No threads yet", 40); rule.holds("it counts") { on() }; assertFalse("nobody asks again", rule.work { e.offers.mayAsk(Offers.WALK, Offers.When.AT_ONCE) })
    }
    @Test fun oneTapLeadsPastTheOfferAndItDoesNotComeRightAgain() {
        counts(); signUp(); rule.see("1 of 4"); start(); rule.see(INVITES); rule.tap("Not now"); rule.see("No threads yet", 40)
        leave(); later(); assertFalse("not twice on one day", INVITES in rule.words()); assertFalse(on())
    }
    @Test fun aPhoneWithoutACounterIsNeverAsked() {
        signUp(); rule.see("1 of 4"); start(); rule.see("No threads yet", 40); leave(); later(); assertFalse(INVITES in rule.words())
        rule.runOnUiThread { nav.go(Page.You) }; rule.see("Starred messages"); assertFalse("nothing of it on the own page", "Your walk" in rule.words())
        page(); rule.see("This phone cannot count steps"); rule.gone("Turn on"); rule.shot("walk-none")
    }
    @Test fun whoComesFromAnotherPhoneIsAskedAtTheSamePlace() {
        counts(); val old = rule.work { relay.join("Local User", "local_user") }; others += old
        rule.work {
            e.wanted.value = true; val code = old.e.account.openLink(); val joining = CoroutineScope(Dispatchers.IO).async { e.account.link(code) {} }
            old.e.account.admit(code, old.e.account.awaitNewcomer(code)!!, history = true); joining.await()
        }
        rule.see("1 of 4", 40); start(); rule.see(INVITES); rule.tap("Not now"); rule.holds("the chats", 40) { "Chats" in rule.words() }
    }
    @Test fun aRestoredAccountThatCountedHasToAskAndroidAgain() {
        counts(); signUp(); rule.work { e.walks.begin(null) }; rule.see("1 of 4"); start()
        rule.see(INVITES); rule.tap("Turn on"); answer(true); rule.see("No threads yet", 40); assertTrue(on())
    }
    /** 1.4.1 has stored nothing of offers and of a walk: this is what its database looks like after the update. */
    @Test fun afterAnUpdateItIsOfferedAtTheFirstOpening() {
        counts(); enter(); assertNull(rule.work { e.tx { kv("offers") } }?.takeIf { "walk" in it.decodeToString() })
        rule.see(INVITES); rule.shot("walk-offer"); rule.tap("Not now"); rule.see("No threads yet"); assertFalse(INVITES in rule.words())
        assertFalse("the other offers wait for another day", rule.work { e.offers.mayAsk("another") }); leave(); later(); assertFalse(INVITES in rule.words())
    }
    @Test fun askedTwiceAtMost() {
        val day = 86_400_000L; val now = e.now()
        fun kept(vararg ago: Long) = Offers.Kept(since = now - 90 * day, asked = mapOf(Offers.WALK to ago.map { now - it * day }))
        fun shown(k: Offers.Kept): Boolean { rule.work { e.tx { put(Kv("offers", json.encodeToString(Offers.Kept.serializer(), k).encodeToByteArray())) } }; leave(); later(); return (INVITES in rule.words()).also { if (it) rule.tap("Not now") } }
        enter(); counts()
        assertFalse("three weeks are not over", shown(kept(20))); assertTrue("once more after three weeks", shown(kept(22))); assertFalse("and then never", shown(kept(80, 50)))
    }
    @Test fun nobodyIsAskedInAChat() {
        enter(); val x = friend(); rule.runOnUiThread { nav.talk(x.id) }; rule.waitForIdle(); counts(); leave(); later(); assertFalse(INVITES in rule.words())
        rule.runOnUiThread { nav.home() }; rule.see(INVITES)
    }
    @Test fun refusedItSaysWhatThatMeansAndGoesOnWhenItIsAllowedLater() {
        counts(); enter(); rule.see(INVITES); rule.tap("Turn on"); answer(false)
        rule.see("Android did not allow it"); rule.see("not about where you are"); rule.shot("walk-refused"); assertFalse(on())
        rule.tap("Ask again"); answer(false); rule.tap("Open Android's settings"); assertEquals(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, shadowOf(app).nextStartedActivity?.action)
        allow(); leave(); rule.holds("it goes on by itself") { on() }; rule.gone("Android did not allow it")
    }

    // ---- counting

    @Test fun whileThePageIsOpenEveryStepIsSeen() {
        counts(); allow(); enter(); rule.see(INVITES); rule.tap("Not now"); page(); rule.see(INVITES); rule.tap("Turn on"); rule.see("Nothing yet"); rule.shot("walk-first")
        steps.walk(40); rule.see("40 steps"); Thread.sleep(2_200); steps.walk(25); rule.see("65 steps")
    }
    @Test fun takenBackByAndroidThePageSaysSoAndKeepsWhatWasCounted() {
        counts(); enter(); rule.work { e.offers.done(Offers.WALK) }; open(); rule.see("Not counting now"); rule.see("What was counted before is still here"); rule.shot("walk-taken-back"); rule.tap("Allow"); answer(true); rule.gone("Not counting now")
    }
    @Test fun turnedOffItAsksWhatBecomesOfTheNumbers() {
        settled(); open()
        rule.tap("Count my steps"); rule.see("Stop counting?"); rule.shot("walk-off"); rule.tap("Stop and keep it"); rule.holds("off") { !on() }; assertTrue(rule.work { e.walks.first.first() } != null)
        rule.tap("Count my steps"); rule.holds("on again") { on() }; rule.tap("Count my steps"); rule.tap("Stop and delete it"); rule.holds("all gone") { rule.work { e.walks.first.first() } == null && !on() }
    }
    @Test fun deleteAllDeletesAllAndGoesOnCounting() {
        settled(); open(); rule.tap("Delete all of it"); rule.see("Nobody can bring it back"); rule.tap("Delete"); rule.holds("gone") { rule.work { e.walks.first.first() } == null }; assertTrue(on())
    }

    private suspend fun counted() = e.walks.days(0L..100_000L).first().values.sumOf { Walk.tally(it, DayPart.WHOLE.quarters, Body()).steps }
    /** Some phones give an app that rests in the background no number. The chip goes on counting, so the next look has them. */
    @Test fun aCounterThatSaysNothingInTheBackgroundLosesNothing() {
        counts(); allow(); enter(); val g = app.graph; rule.work { e.offers.done(Offers.WALK); g.strides.begin(e) }; steps.walk(300); org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMinutes(15))
        g.strides.source = object : StepSource { override val there = true; override fun counts() = kotlinx.coroutines.flow.flow<Counted> { kotlinx.coroutines.awaitCancellation() } }
        rule.work { g.strides.look(e) }; assertEquals("nothing is invented", 0L, rule.work { counted() })
        g.strides.source = steps; Thread.sleep(3_000); rule.work { g.strides.look(e) }; assertEquals("all of them come with the next look", 300L, rule.work { counted() })
    }
    @Test fun theNextLookComesAfterTheQuarterAndWakesNobody() {
        settled(); rule.work { app.graph.strides.begin(e) }
        fun mine() = shadowOf(app.getSystemService(android.app.AlarmManager::class.java)).scheduledAlarms.filter { shadowOf(it.operation).savedIntent.component?.className == StepReceiver::class.java.name }
        val a = mine().single(); assertEquals("the clock that lets a phone sleep", android.app.AlarmManager.ELAPSED_REALTIME, a.type); val wait = a.triggerAtTime - android.os.SystemClock.elapsedRealtime(); assertTrue("$wait", wait in 0..Walk.QUARTER + 2_000)
        rule.work { app.graph.strides.end(e, forget = false) }; assertEquals("turned off nothing is set any more", 0, mine().size)
    }
    @Test fun whatIsNotAllowedIsNotAsked() {
        var asked = 0; enter(); rule.work { e.offers.done(Offers.WALK); e.walks.begin(null) }
        app.graph.strides.source = object : StepSource { override val there = true; override fun counts() = steps.counts().also { asked++ } }; rule.work { app.graph.strides.look(e) }; assertEquals(0, asked)
        allow(); rule.work { app.graph.strides.look(e) }; assertTrue("allowed now", asked > 0) // the app that is open may have looked by itself, too
    }

    /** The recorder of the phone as Google's services bring it: what it wrote, and whether it was told to stop. */
    private class Wrote(var said: List<Recorded>?) : StepRecorder { var ended = false; override suspend fun read(from: Long, to: Long) = said?.filter { it.to > from }; override suspend fun end() { ended = true } }
    @Test fun whatTheRecorderSawStandsInThePlaceOfWhatTheCounterSaid() {
        settled(); val g = app.graph; val now = e.now(); val r = Wrote(emptyList()); g.strides.recorder = r; rule.work { g.strides.begin(e); g.strides.look(e) }
        rule.work { e.tx { put(WalkDay(Math.floorDiv(Walk.slot(now, ZoneId.systemDefault()), 96L), Quarters().also { it.add(0, 1, 1, false) }.bytes())) } }
        assertNotNull("it is asked from now on", rule.work { e.walks.checked.first() }); page(); rule.see("How it is counted").performScrollTo(); rule.tap("How it is counted"); rule.see("Google's step recorder on this phone counts along"); rule.shot("walk-how-recorder")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.work { g.strides.end(e, forget = false) }; assertTrue("turned off it writes no more", r.ended); assertNull(rule.work { e.walks.checked.first() })
    }
    @Test fun aRecorderThatDoesNotAnswerTakesNothingAway() {
        settled(); val g = app.graph; rule.work { g.strides.begin(e) }; org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMinutes(15)); steps.walk(300)
        g.strides.recorder = object : StepRecorder { override suspend fun read(from: Long, to: Long): List<Recorded>? = kotlinx.coroutines.awaitCancellation(); override suspend fun end() = Unit }
        rule.work { g.strides.look(e) }; assertEquals(300L, rule.work { counted() })
    }
    @Test fun theAppStaysWithTheCounterAsLongAsItCounts() {
        var held = 0; settled(); app.graph.strides.source = object : StepSource by steps { override fun hold() = kotlinx.coroutines.flow.flow<Unit> { held++; try { kotlinx.coroutines.awaitCancellation() } finally { held-- } } }
        rule.work { app.graph.strides.begin(e) }; rule.holds("it listens") { held == 1 }; rule.work { app.graph.strides.end(e, forget = false) }; rule.holds("it lets go") { held == 0 }
    }

    // ---- the views

    @Test fun dayWeekMonthAndYearAndTheirParts() {
        settled(); open(400); val days = rule.work { e.walks.days(yesterday.toEpochDay() - 400..yesterday.toEpochDay() + 1).first() }
        fun sum(d: LocalDate, p: DayPart) = Walk.tally((if (p == DayPart.WHOLE) Walk.calendar(days) else days)[d.toEpochDay()], p.quarters, Body())
        rule.see("Today"); rule.tap("Earlier"); rule.see("Yesterday")
        for (p in DayPart.entries) { rule.tap(p.name.lowercase().replace("whole", "whole day").replaceFirstChar(Char::uppercase)); if (sum(yesterday, p).known > 0) rule.see(steps(sum(yesterday, p).steps)) }
        rule.tap("Whole day")
        for (s in listOf("Week" to "This week", "Month" to "Best day", "Year" to LocalDate.ofEpochDay(yesterday.toEpochDay() + 1).year.toString())) { rule.tap(s.first); rule.see(s.second); assertEquals(emptyList<String>(), rule.stumbles()); assertEquals(emptyList<String>(), rule.crooked()) }
        rule.tap("Earlier"); rule.see((yesterday.plusDays(1).year - 1).toString())
    }
    @Test fun anHourTellsItsNumbersAlsoToWhoeverHearsThem() {
        settled(); rule.work { Invented.fill(e, 30); e.tx { put(WalkDay(yesterday.toEpochDay(), Quarters().also { q -> for (i in 0 until 96) q.add(i, if (i == 13) 1_000 else 0, if (i == 13) 600 else 0, false) }.bytes())) } }
        page(); rule.tap("Earlier"); rule.see(steps(1_000)); rule.see("Touch the band for its numbers")
        val band = rule.onAllNodes(hasContentDescription("The band: hours", substring = true)).onFirst(); band.performScrollTo()
        band.performSemanticsAction(SemanticsActions.SetProgress) { it(8f) }; rule.see(tallyWords(Walk.stroll(Span.DAY, DayPart.WHOLE, yesterday, yesterday.toEpochDay() * 96 + 200, mapOf(yesterday.toEpochDay() to Quarters().also { q -> for (i in 0 until 96) q.add(i, if (i == 13) 1_000 else 0, if (i == 13) 600 else 0, false) }), Body()).bars[8]).replaceFirstChar(Char::lowercase))
    }
    @Test fun aGoalAndWhatOneSaysAboutOneself() {
        settled(); open()
        rule.tap("A goal of your own"); rule.write("Steps a day", "12"); rule.see("From 500 to 50,000"); rule.write("Steps a day", "6000"); rule.tap("Save"); rule.see("6,000 steps a day")
        rule.tap("About you"); rule.write("Height in cm", "300"); rule.see("From 80 to 230"); rule.write("Height in cm", "182"); rule.write("Weight in kg", "80"); rule.tap("Save"); rule.see("182 cm, 80 kg")
        assertEquals(Body(182, 80, 0), rule.work { e.walks.plan().body })
    }
    @Test fun itIsFoundOnTheOwnPageAndInTheSettings() {
        // Something in the first quarter of today: between five and half past seven in the morning nothing was invented yet, and the page rightly said so.
        settled(); rule.work { Invented.fill(e, 40); e.tx { put(WalkDay(yesterday.toEpochDay() + 1, Quarters().also { it.add(0, 200, 120, false) }.bytes())) } }
        rule.runOnUiThread { nav.go(Page.You) }; rule.tap("Your walk"); rule.see("Make a card"); rule.runOnUiThread { nav.home(); nav.go(Page.Settings()) }; rule.tap("Your walk"); rule.see("Make a card")
    }

    // ---- a card for somebody

    @Test fun onlyWhatWasChosenIsSentAndOnlyOfTheEvening() {
        settled(); val x = friend(); rule.work { Invented.fill(e, 40) }; val day = yesterday
        rule.runOnUiThread { nav.go(Page.WalkMake(Span.DAY.ordinal, DayPart.WHOLE.ordinal, day.toEpochDay())) }; rule.see("A card of your walk"); rule.shot("walk-make")
        rule.tap("Loud"); rule.see("12:00\u00A0AM to").performScrollTo(); rule.tap("Evening"); rule.see("5:00\u00A0PM to"); rule.tap("Distance"); rule.write("Your words", "Along the canal"); assertEquals(emptyList<String>(), rule.stumbles())
        val sum = rule.work { Walk.tally(e.walks.days(day.toEpochDay()..day.toEpochDay()).first()[day.toEpochDay()], DayPart.EVENING.quarters, Body()) }
        rule.see("Your words: Along the canal"); rule.tap("Send to a chat"); rule.see("Send to"); rule.tap("Contact"); rule.tap("Send")
        rule.holds("it has arrived") { x.text(e.me.value!!.id).any { it.extra.isNotEmpty() } }
        val m = x.text(e.me.value!!.id).single { it.extra.isNotEmpty() }; val w = json.decodeFromString(Extra.serializer(), m.extra).walk!!
        assertEquals(WalkCard(look = 4, span = 0, part = 3, day = day.toEpochDay(), steps = sum.steps, bars = w.bars), w); assertEquals("the four hours of the evening", 4, w.bars.size)
        rule.see("Contact"); rule.see("A walk:"); rule.shot("walk-in-chat"); val mine = rule.work { e.tx { latest(x.id, 5) }.single { walkOf(it.message) != null }.message }
        rule.runOnUiThread { nav.go(Page.WalkSeen(x.id, mine.guid)) }; rule.see("This is all that was sent."); rule.see(steps(sum.steps)); assertFalse("the distance was not chosen", "on the way" in rule.words()); rule.shot("walk-large")
    }
    @Test fun aCardWithNothingOnItCannotBeSent() {
        settled(); rule.work { Invented.fill(e, 40) }; rule.runOnUiThread { nav.go(Page.WalkMake(0, 0, yesterday.toEpochDay())) }; rule.see("A card of your walk")
        for (t in listOf("Steps", "Distance", "The hours")) rule.tap(t); rule.see("Choose at least one thing for the card."); assertTrue(rule.onAllNodes(hasText("Send to a chat") and hasClickAction()).onFirst().fetchSemanticsNode().config.contains(androidx.compose.ui.semantics.SemanticsProperties.Disabled))
    }
    @Test fun aCardForTheStatusAndForAnotherApp() {
        settled(); rule.work { Invented.fill(e, 40) }; rule.runOnUiThread { nav.go(Page.WalkMake(1, 0, yesterday.toEpochDay())) }; rule.see("A card of your walk")
        while (shadowOf(app).nextStartedActivity != null) Unit
        rule.tap("Another app"); rule.holds("the share page") { app.graph.passing.value != null || shadowOf(app).nextStartedActivity != null }; rule.runOnUiThread { app.graph.passing.value = null }
        rule.tap("My status"); rule.holds("the page of the status") { nav.stack.last() is Page.NewStatus }
    }

    // ---- how it looks

    private fun looks(name: String, dark: Boolean = false) {
        settled(); val x = friend(); rule.work { e.save { it.copy(theme = if (dark) Theme.DARK else Theme.LIGHT) } }; open(400)
        rule.see("Today"); rule.tap("Earlier"); rule.see("Yesterday"); fun check(n: String) { rule.shot("walk-$name-$n"); assertEquals(n, emptyList<String>(), rule.stumbles()); assertEquals(n, emptyList<String>(), rule.crooked()) }
        check("day"); for (s in listOf("Week", "Month", "Year")) { rule.tap(s); rule.see("Touch the band for its numbers"); check(s.lowercase()) }
        rule.see("How it is counted").performScrollTo(); check("choices"); rule.tap("How it is counted"); check("how"); rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.runOnUiThread { nav.home(); nav.go(Page.WalkMake(0, 0, yesterday.toEpochDay())) }; rule.see("A card of your walk"); check("make"); rule.see("Only what is switched on").performScrollTo(); check("make-what"); rule.see("Your words").performScrollTo(); check("make-words")
        rule.runOnUiThread { nav.home(); nav.go(Page.WalkOffer) }; rule.see(INVITES); check("offer"); rule.runOnUiThread { nav.home(); nav.go(Page.You) }; rule.see("Your walk").performScrollTo(); check("you")
        assertNotNull(x)
    }
    @Test fun looksByDay() = looks("light")
    @Test fun looksAtNight() = looks("dark", dark = true)
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun looksOnASmallPhone() = looks("small")
    @Config(fontScale = 2f) @Test fun looksInLargeText() = looks("large-text")
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun looksOnASmallPhoneInLargeText() = looks("small-large")
    @Config(qualifiers = "w900dp-h1200dp-xhdpi") @Test fun looksOnATablet() = looks("tablet")
    @Config(qualifiers = "w832dp-h384dp-land-xhdpi") @Test fun looksLyingDown() = looks("lying")

    private companion object { const val INVITES = "See how far your day goes" }
}
