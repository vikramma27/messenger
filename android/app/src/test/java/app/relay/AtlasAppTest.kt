package app.relay

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeRight
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Atlas
import app.relay.core.AtlasGuesses
import app.relay.core.AtlasSeed
import app.relay.core.AtlasTime
import app.relay.core.AtlasTrail
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.WorldCard
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.world
import app.relay.ui.Page
import app.relay.worlds.AtlasStore
import app.relay.worlds.AtlasVoice
import app.relay.worlds.beats
import app.relay.worlds.offBy
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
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
import org.robolectric.annotation.Config

/** The History Atlas, touched as it is touched. */
@RunWith(RobolectricTestRunner::class)
class AtlasAppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private lateinit var b: Phone
    private val atlas: Atlas get() = rule.work { AtlasStore.get(app) }.atlas

    @Before fun setUp() {
        quietRig(); relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        b = rule.work { relay.join("Host", "host") }; rule.work { befriend(app.phone, b) }; rule.see("Chats")
    }
    @After fun tearDown() { runCatching { b.close() }; runCatching { relay.close() } }

    private fun go(p: Page) { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(p) }; rule.waitForIdle() }
    private fun open(seed: String = "") { go(Page.Atlas(seed)); rule.see("Time wheel") }
    private fun turnTo(year: Int) { rule.see("Time wheel"); wheel().performSemanticsAction(SemanticsActions.SetProgress) { it(AtlasTime.place(year.toFloat())) }; rule.waitForIdle() }
    /** The sharp picture of the coasts is made beside the screen. */
    private fun drawn() { rule.work { delay(1_600) }; rule.waitForIdle() }
    private fun map() = rule.onAllNodes(hasContentDescription("The map of", substring = true)).onLast()
    private fun wheel() = rule.onAllNodes(hasContentDescription("Time wheel")).onLast()
    private fun asks(id: String, guess: Int): String { val key = AtlasSeed.key(); val g = rule.work { b.e.chats.send(app.phone.id, "In which year was this?", world = WorldCard(WorldCard.ATLAS, "In which year? Something", AtlasSeed.Question(id, key, guess).text())) }; rule.holds("the question came") { rule.work { e.dao.message(g) } != null }; return key }
    private fun got() = rule.work { b.text(app.phone.id) }

    @Test fun theWheelMovesTimeAndTheMapWithIt() {
        open(); rule.see("The map of 1010"); rule.see("Cholas"); drawn(); rule.shot("atlas-1-map")
        turnTo(-250); rule.see("The map of 250 BC"); rule.see("Mauryas"); drawn(); rule.shot("atlas-2-maurya"); turnTo(150); rule.see("Rome"); drawn(); rule.shot("atlas-3-pepper")
        wheel().performTouchInput { swipeRight() }; rule.holds("the thumb goes back in time") { "The map of AD 150" !in rule.words() }
        turnTo(-9_999); rule.see("The map of 3000 BC"); turnTo(1949); rule.see("The map of 1949"); turnTo(2020); rule.holds("no realm of today") { "Realms:" !in rule.words() }
    }
    @Test fun timeRunsByItselfAndStandsWhenItIsTouched() {
        open(); rule.tap("Let the time run"); rule.holds("it runs") { "The map of 1010" !in rule.words() && "Let the time stand" in rule.words() }; rule.tap("Another pace"); rule.see("now 2 of 3"); rule.shot("atlas-20-runs")
        turnTo(1500); rule.see("Let the time run"); rule.see("The map of 1500"); turnTo(3000); rule.tap("Let the time run fast"); rule.holds("from today it begins again") { "BC" in rule.words() }; rule.tap("Let the time stand"); rule.see("Let the time run")
    }
    private fun trail() = rule.work { AtlasTrail.read(e) }
    private fun finds() = rule.work { AtlasStore.finds(app) }
    private fun more(what: String) { rule.tap("More"); rule.tap(what) }
    @Test fun aFindIsOpenedKeptAndLeadsToWhatLiesAround() {
        val f = finds(); open(); rule.tap("Search"); rule.write("Search the atlas", "lighthouse"); val i = f.search("lighthouse", 20).first(); rule.see("FINDS"); rule.tap(f.title(i)); rule.see("From an open collection, not checked by us"); drawn(); rule.shot("atlas-30-find")
        rule.holds("it is in the travels") { f.id(i) in trail().finds }; rule.tap("Around here"); rule.see("moments"); rule.shot("atlas-31-around"); rule.tap("150 km"); rule.tap("Only new ones"); androidx.test.espresso.Espresso.pressBack()
        rule.tap("Close the find"); rule.gone("Close the find")
    }
    @Test fun fiveQuestionsArePlayedToTheEnd() {
        open(); more("Five questions"); rule.see("Question 1 of 5"); rule.see("Which of the two was first?"); rule.shot("atlas-34-first")
        for (i in 1..5) { rule.see("Question $i of 5"); val w = rule.words()
            if ("In which year was this?" in w) rule.tap("I say") else if ("Touch the map" in w) { map().performTouchInput { down(Offset(width * 0.5f, height * 0.22f)); up() }; rule.see("It was here"); if (i < 4) { drawn(); rule.shot("atlas-35-place") }; rule.tap("It was here") } else { val n = atlas.cards.first { c -> c.title in w && rule.onAllNodes(hasText(c.title) and hasClickAction()).fetchSemanticsNodes(false).isNotEmpty() }; rule.tap(n.title) }
            rule.see("points"); rule.tap(if (i == 5) "See the result" else "Next question") }
        rule.see("of 500 points"); rule.shot("atlas-36-result"); rule.tap("Five more"); rule.see("Question 1 of 5"); rule.tap("End the questions"); rule.see("Card of the day")
    }
    @Test fun aJourneyIsToldHaltByHaltAndGoesOnLater() {
        val said = java.util.Collections.synchronizedList(ArrayList<String>()); val before = AtlasVoice.make; AtlasVoice.make = { object : app.relay.work.Mouth { override suspend fun say(text: String) { said += text; kotlinx.coroutines.awaitCancellation() }; override fun stop() {} } }
        try {
            val j = atlas.journeys.first(); open(); rule.tap("Journeys"); rule.see(j.title); rule.see("${j.stops.size} halts"); rule.shot("atlas-37-journeys"); rule.tap(j.title); rule.see(j.stops[0].told); rule.tap("Wait here"); rule.tap("The next halt"); rule.see(j.stops[1].told); drawn(); drawn(); rule.shot("atlas-38-halt")
            rule.tap("The next halt"); rule.see(j.stops[2].told); rule.tap("Read it out"); rule.tap("Go on by itself"); rule.holds("it is read out") { said.any { j.stops[2].told in it } }; rule.tap("Do not read it out"); rule.holds("the next comes by itself") { j.stops[3].told in rule.words() }; rule.tap("End the journey"); rule.gone("End the journey")
            rule.holds("kept") { (trail().journeys[j.id] ?: 0) >= 3 }; rule.tap("Journeys"); rule.see("You are at halt"); rule.tap(j.title); rule.see("End the journey"); rule.tap("The whole card"); rule.see("Checked against")
        } finally { AtlasVoice.make = before }
    }
    @Test fun myTownIsChosenAndKept() {
        open(); rule.tap("Near you"); rule.see("Which town is yours?"); rule.write("Town", "zzzz"); rule.see("This town is not in the list"); rule.write("Town", "Madurai"); rule.tap("Madurai"); rule.see("Around Madurai"); rule.shot("atlas-32-town"); rule.holds("kept") { trail().town?.name == "Madurai" }
        rule.see("Another town"); androidx.test.espresso.Espresso.pressBack(); rule.gone("Around Madurai"); rule.tap("Near you"); rule.see("Around Madurai")
    }
    @Test fun whatWasOpenedIsWovenAndCanBeEmptied() {
        open(); more("Something new"); rule.see("Checked against"); val n = trail().cards; rule.holds("one card") { trail().cards.size == 1 }; more("Your travels"); rule.see("1 of ${atlas.cards.size} cards"); rule.shot("atlas-33-travels")
        rule.tap("Something I have not seen"); rule.holds("another one") { trail().cards.size == 2 }; assertTrue(trail().cards.containsAll(n)); more("Your travels"); rule.tap("Empty the cloth"); rule.see("Empty the cloth?"); rule.tap("Empty"); rule.holds("empty") { trail().cards.isEmpty() }
    }
    @Test fun fromFarAwayTheMapIsABall() {
        open(); rule.tap("More"); rule.tap("The whole earth"); drawn(); drawn(); rule.shot("atlas-23-ball"); turnTo(150); drawn(); rule.shot("atlas-24-rome"); map().performTouchInput { swipe(center, center - Offset(250f, 0f)) }; drawn(); rule.shot("atlas-25-turned"); rule.see("The map of AD 150")
        map().performTouchInput { pinch(center - Offset(100f, 0f), center - Offset(140f, 0f), center + Offset(100f, 0f), center + Offset(140f, 0f)) }; drawn(); rule.shot("atlas-26-unrolls"); rule.tap("More"); rule.tap("Card of the day"); rule.see("Checked against"); drawn(); rule.shot("atlas-27-down")
    }
    @Test fun meanwhileLeadsToAnotherPlace() {
        val c = atlas.cards.first { it.year > 900 && atlas.meanwhile(it).size > 2 }; open(AtlasSeed.Moment(c.year, c.lat, c.lon, c.id).text()); rule.see("Meanwhile"); rule.shot("atlas-21-meanwhile"); val n = atlas.meanwhile(c).first(); rule.tap(n.title); rule.see(n.text)
    }
    @Test fun theWorldsAreFoundWithoutSearching() {
        rule.tap("Play"); rule.see("WORLDS TO EXPLORE"); rule.see("Today:"); drawn(); rule.shot("atlas-22-doors"); assertEquals(emptyList<String>(), rule.stumbles())
        for ((name, sign) in listOf("Gravity" to "Our sun and its planets", "Small garden" to "BEGIN A NEW ONE", "Atlas of history" to "Time wheel")) { rule.runOnUiThread { rule.activity.nav!!.home() }; rule.waitForIdle(); rule.tap("Play"); rule.tap(name); rule.see(sign) }
        go(Page.Settings("")); rule.tap("Worlds"); rule.see("Atlas of history")
    }
    @Test fun theMapIsDraggedAndPinched() {
        open(); drawn(); map().performTouchInput { swipe(center, center - Offset(90f, 40f)) }; rule.see("The map of 1010"); map().performTouchInput { pinch(center - Offset(40f, 0f), center - Offset(300f, 0f), center + Offset(40f, 0f), center + Offset(300f, 0f)) }; drawn(); rule.shot("atlas-4-near")
        repeat(4) { map().performTouchInput { pinch(center - Offset(320f, 0f), center - Offset(30f, 0f), center + Offset(320f, 0f), center + Offset(30f, 0f)) } }; drawn(); rule.shot("atlas-5-world"); rule.see("The map of 1010")
    }
    @Test fun theCardOfTheDayAndFromMomentToMoment() {
        open(); val c = atlas.ofDay(LocalDate.now())!!; rule.tap("Card of the day"); rule.see(c.text); rule.see("Checked against"); rule.see(c.sources[1].name); drawn(); rule.shot("atlas-6-card")
        val next = atlas.beside(c.year, c, true); rule.tap("The next moment"); rule.see(next?.text ?: "This is the last moment"); rule.tap("Close the card"); rule.gone("Close the card")
    }
    @Test fun aWorkOfACardIsOpenedInTheBrowser() { val c = atlas.search("thanjavur").first(); open(AtlasSeed.Moment(c.year, c.lat, c.lon, c.id).text()); rule.tap("Wikipedia")
        rule.holds("a page is asked for") { org.robolectric.Shadows.shadowOf(app).nextStartedActivity?.dataString.orEmpty().startsWith("https://en.wikipedia.org/") } }
    @Test fun somethingIsLookedFor() {
        open(); rule.tap("Search"); rule.write("Search the atlas", "zzzz"); rule.see("Nothing in the atlas has this"); rule.write("Search the atlas", "madurai"); val c = atlas.search("madurai").first(); rule.see(c.title); drawn(); rule.shot("atlas-7-search"); rule.tap(c.title); rule.see(c.text)
    }
    @Test fun twoAndThreePlacesOnOneCord() {
        open(); turnTo(-50); more("Side by side"); rule.see("Tamil Nadu"); rule.see("Europe"); drawn(); rule.shot("atlas-8-side"); rule.tap("East Asia"); rule.see("East Asia"); rule.shot("atlas-9-three")
        rule.tap("East Asia"); rule.tap("Europe"); rule.see("Two places at least"); rule.see("Time wheel"); rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.see("Card of the day")
        val all = beats(atlas, listOf("ta", "eu", "cn")); assertEquals("none is lost", atlas.cards.count { it.region in listOf("ta", "eu", "cn") }, all.sumOf { it.cards.count { c -> c != null } }); assertTrue(all.zipWithNext().all { (x, y) -> x.at <= y.at })
    }
    @Test fun aloneOneGuessesAndSeesHowFarOff() {
        open(); rule.tap("More"); rule.tap("Guess the year"); rule.see("In which year was this?"); assertFalse(rule.words(), "It was" in rule.words()); drawn(); rule.shot("atlas-10-guess"); turnTo(500); rule.tap("I say AD 500"); rule.see("It was"); rule.see("You: AD 500"); drawn(); rule.shot("atlas-11-answer")
        rule.tap("Ask somebody the same"); rule.see("Who shall guess?"); rule.tap("Host"); rule.tap("Done"); rule.holds("the question goes") { got().any { it.world()?.let { w -> AtlasSeed.of(w.seed) is AtlasSeed.Question } == true } }; val m = got().last { it.world() != null }; assertTrue("an older app reads words", "In which year was this?" in m.body && "AD 500" !in m.body)
        rule.tap("Another question"); rule.see("I say")
    }
    @Test fun aQuestionOfAnotherIsGuessedThenBothSee() {
        val c = atlas.cards.first { it.asks && it.year in 1000..1500 }; val key = asks(c.id, 1777); go(Page.Talk(b.id)); rule.see("In which year?"); drawn(); rule.shot("atlas-12-chat"); assertFalse("not before one's own guess", "1777" in rule.words()); rule.tap("In which year? Something")
        rule.see("The other one has guessed"); assertFalse("1777" in rule.words()); turnTo(1200); rule.tap("I say 1200"); rule.see("The other one: 1777"); rule.see("You are closer."); drawn(); rule.shot("atlas-13-both")
        rule.holds("the answer went") { got().any { m -> (m.world()?.let { AtlasSeed.of(it.seed) } as? AtlasSeed.Answer) == AtlasSeed.Answer(c.id, key, 1777, 1200) } }; assertTrue(got().any { "you said 1777, I said 1200" in it.body }); assertEquals(1200, rule.work { AtlasGuesses.flow(e, b.id, key).first() })
        go(Page.Talk(b.id)); rule.tap("In which year? Something"); rule.see("You: 1200"); assertFalse("one guess only", "I say" in rule.words())
    }
    @Test fun whoAskedWaitsAndIsShownTheAnswer() {
        val c = atlas.cards.first { it.asks }; go(Page.Atlas(AtlasSeed.Question(c.id, AtlasSeed.key(), 800).text(), b.id, true)); rule.see("You said AD 800."); go(Page.Atlas(AtlasSeed.Answer(c.id, AtlasSeed.key(), 800, 900).text(), b.id, false)); rule.see("You: AD 800"); rule.see("The other one: AD 900")
    }
    @Test fun aMomentIsSentAndOpened() {
        open(); val c = atlas.search("thanjavur").first(); rule.tap("Search"); rule.write("Search the atlas", "thanjavur"); rule.tap(c.title); rule.tap("Send this card"); rule.see("Send to"); rule.tap("Host"); rule.tap("Done"); rule.holds("it goes") { got().any { it.world()?.seed == AtlasSeed.Moment(c.year, c.lat, c.lon, c.id).text() } }; assertTrue("an older app reads the card", got().any { c.text in it.body })
        go(Page.Talk(b.id)); rule.see(c.title); drawn(); rule.shot("atlas-14-sent"); rule.tap("History. Tap to open"); rule.see(c.text)
    }
    @Test fun whatCannotBeReadOrIsNotHereIsSaid() {
        go(Page.Atlas("m1;nonsense")); rule.see("This moment cannot be read"); go(Page.Atlas(AtlasSeed.Question("a-card-of-later", AtlasSeed.key(), 5).text(), b.id)); rule.see("this version of the app does not have"); go(Page.Atlas(AtlasSeed.Moment(1500, 11f, 79f, "a-card-of-later").text())); rule.see("The map of 1500")
        val g = rule.work { b.e.chats.send(app.phone.id, "A look", world = WorldCard(WorldCard.ATLAS, "From a later version", "z9;1")) }; rule.holds("came") { rule.work { e.dao.message(g) } != null }; go(Page.Talk(b.id)); rule.see("This cannot be read here")
    }
    @Test fun afterTurningThePhoneOneIsWhereOneWas() {
        open(); val c = atlas.search("madurai").first(); rule.tap("Search"); rule.write("Search the atlas", "madurai"); rule.tap(c.title); rule.see(c.text); rule.activityRule.scenario.recreate(); rule.see(c.text); rule.see("The map of ${AtlasTime.words(c.year)}")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.gone("Close the card"); rule.see("Time wheel")
    }
    @Test fun theAtlasSaysWhatItIsAndWhatNot() { open(); rule.tap("More"); rule.tap("About this atlas"); rule.see("disputed"); rule.see("No borders of today's states"); rule.see("Natural Earth"); rule.see("${atlas.cards.size} cards"); drawn(); rule.shot("atlas-15-about") }
    @Test fun howFarOffIsSaidRightly() {
        val sure = atlas.cards.first { it.sure == 0 && it.year > 100 }; val about = atlas.cards.first { it.sure == 1 && it.year > 100 }
        assertEquals("exactly right", offBy(sure, sure.year)); assertEquals("1 year off", offBy(sure, sure.year + 1)); assertEquals("7 years off", offBy(sure, sure.year - 7)); assertEquals("as good as right", offBy(about, about.year + 7)); assertNotNull(atlas.byId[about.id])
    }

    private fun looks(name: String) {
        fun check(what: String) { drawn(); rule.shot("atlas-$name-$what"); val x = rule.stumbles() + rule.crooked(); assertTrue("$what: " + x.joinToString(), x.isEmpty()) }
        open(); check("map"); val c = atlas.search("thanjavur").first(); go(Page.Atlas(AtlasSeed.Moment(c.year, c.lat, c.lon, c.id).text())); rule.see(c.text); check("card"); assertTrue("the year is read to its end", rule.uncut(AtlasTime.words(c.year))); rule.tap("Close the card"); more("Side by side"); rule.see("Time wheel"); check("side")
        go(Page.Atlas()); rule.tap("Search"); rule.see("LOOK FOR"); check("search"); go(Page.Atlas(AtlasSeed.Question(c.id, AtlasSeed.key(), 800).text(), b.id)); rule.see("I say"); check("guess")
    }
    @Test fun looksAsUsual() = looks("usual")
    @Config(qualifiers = "w411dp-h891dp-night-xhdpi") @Test fun looksAtNight() = looks("night")
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun looksSmallWithLargeText() = looks("small-large")
    @Config(qualifiers = "w1280dp-h800dp-land-mdpi") @Test fun looksOnATablet() = looks("tablet")
    @Config(qualifiers = "w780dp-h360dp-land-xhdpi") @Test fun looksLyingDown() = looks("lying")
}
