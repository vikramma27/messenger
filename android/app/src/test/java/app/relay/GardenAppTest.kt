package app.relay

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.semantics.SemanticsActions
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Garden
import app.relay.core.GardenGift
import app.relay.core.GardenJar
import app.relay.core.GardenShelf
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.WorldCard
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.core.world
import app.relay.ui.Page
import app.relay.worlds.GardenArt
import app.relay.worlds.GardenHand
import app.relay.worlds.GardenView
import app.relay.worlds.SEASON_NAMES
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The small garden, touched as it is touched. */
@RunWith(RobolectricTestRunner::class)
class GardenAppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val shelf get() = GardenShelf(e)
    private lateinit var relay: Relay

    @Before fun setUp() { quietRig(); relay = Relay(); rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }; rule.see("Chats") }
    @After fun tearDown() { runCatching { relay.close() } }

    private fun go(p: Page) { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(p) }; rule.waitForIdle() }
    private fun tags() = rule.work { shelf.tags.first() }
    /** A garden that has lived for a while already. */
    private fun put(id: String, start: Int = 0, number: Int = 7919, days: Int = 34, hours: Int = 12, name: String = "Our meadow", gift: GardenGift? = null) { val g = Garden(start, number); g.run(days); repeat(hours * Garden.DAY / 24) { g.step() }; rule.work { shelf.add(GardenJar(id, name, g, gift = gift)) } }
    /** As if the page had been closed for so long. */
    private fun aged(id: String, millis: Long) = rule.work { val j = shelf.open(id)!!; shelf.keep(id, GardenShelf.pack(j, e.now() - millis)) }
    private fun open(name: String = "Our meadow") { go(Page.Garden()); rule.see("$name, as you left it"); rule.tap(name); rule.see("The garden on day") }
    private fun glass() = rule.onAllNodes(hasContentDescription("The garden on day", substring = true)).onLast()
    private fun menu(what: String) { rule.tap("More"); rule.tap(what) }

    @Test fun aGardenFromItsBeginningToItsBands() {
        go(Page.Worlds); rule.tap("Small garden"); rule.see("BEGIN A NEW ONE"); rule.see("A meadow"); rule.shot("garden-1-shelf"); rule.tap("Meadow"); rule.write("Number", ""); rule.see("A number from 1 to"); rule.write("Number", "0"); rule.see("A number from 1 to")
        rule.write("Number", "7919"); rule.write("Name", "By the window"); rule.shot("garden-2-new"); rule.tap("Begin"); rule.see("Day 0, spring"); rule.shot("garden-3-first-day"); rule.tap("Let the time stand")
        menu("Ten days ahead"); rule.see("Day 10, summer"); menu("Ten days ahead"); rule.see("Day 20, autumn"); menu("Ten days ahead"); rule.see("Day 30, winter"); rule.shot("garden-4-winter")
        rule.tap("Diary"); rule.see("The garden began with 24 grazers"); rule.shot("garden-5-diary"); shut(); menu("Bands of the past"); rule.see("HOW THEY CHANGED"); rule.shot("garden-6-bands"); shut(); menu("Things to try"); rule.see("30 of 100"); rule.shot("garden-7-tasks"); shut()
        back(); rule.see("YOUR GARDENS"); rule.see("Day 30."); assertEquals("By the window", tags().single().name); rule.see("By the window, as you left it"); rule.shot("garden-8-kept"); rule.tap("Give By the window away"); rule.tap("Give it away"); rule.holds("gone") { tags().isEmpty() }
    }
    /** The sheet has a window of its own: it is put away as a finger does it. */
    private fun shut() { rule.onAllNodes(hasContentDescription("Close sheet")).onLast().performSemanticsAction(SemanticsActions.OnClick); rule.gone("Close sheet") }
    private fun back() { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }

    @Test fun anAnimalIsTouchedNamedAndItsFamilyIsSeen() {
        put("a", days = 60); open(); rule.tap("Let the time stand"); menu("Who lives here"); rule.see("Hunters"); rule.shot("garden-9-who"); rule.tap("Grazer "); rule.see("WHAT IT WAS BORN WITH"); rule.write("Give it a name", "Pearl"); rule.tap("Keep the name"); rule.shot("garden-10-life"); rule.see("Pearl"); rule.see("THE THREAD OF ITS MOTHERS"); rule.shot("garden-11-family")
        shut(); rule.see("Pearl"); rule.shot("garden-12-chosen"); rule.tap("Let it go"); back(); rule.holds("the name is kept") { rule.work { shelf.open("a")!!.garden.names.values.toList() } == listOf("Pearl") }
    }
    @Test fun aFingerPicksWhoeverIsThere() {
        put("a"); open(); rule.tap("Let the time stand"); rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED); rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED); rule.see("The garden on day"); val g = rule.work { shelf.open("a")!!.garden }; val art = GardenArt(app.resources.displayMetrics.density); val size = glass().fetchSemanticsNode().size; art.fit(size.width.toFloat(), size.height.toFloat(), 0); val i = (0 until Garden.BEINGS).first { g.kind[it] != 0 }
        glass().performTouchInput { click(androidx.compose.ui.geometry.Offset(art.atX(g.x[i], g.y[i]), art.atY(g.y[i]) - 8)) }; rule.waitForIdle(); art.follow(g, 0f)
        assertTrue("at ${art.atX(g.x[i], g.y[i])} ${art.atY(g.y[i])} of $size stands ${art.hit(g, art.atX(g.x[i], g.y[i]), art.atY(g.y[i]) - 8, 60f)}: ${rule.words()}", "Let it go" in rule.words())
        rule.tap("Rain"); glass().performTouchInput { click() }; back(); rule.holds("the finger let it rain") { rule.work { shelf.open("a")!!.garden.touched > 0 } }
    }
    @Test fun aGardenIsSentAndGrown() {
        val b = rule.work { relay.join("Host", "host") }; try {
            rule.work { befriend(app.phone, b) }; put("a", days = 41); open(); menu("Send to a chat"); rule.see("Send to"); rule.tap("Host"); rule.tap("Done"); rule.see("Sent")
            rule.work { until("it came") { b.e.dao.latest(app.phone.id, 40).any { it.message.world() != null } } }; val w = rule.work { b.e.dao.latest(app.phone.id, 40).firstNotNullOf { it.message.world() } }; assertEquals("Our meadow", w.title); assertEquals(40, GardenGift.read(w.seed)!!.day)
            val theirs = GardenGift.of(Garden(Garden.POND, 88).also { it.run(30) }); rule.work { b.e.chats.send(app.phone.id, "A small garden", world = WorldCard(WorldCard.GARDEN, "By the pond", theirs.text())) }; go(Page.Talk(b.id)); rule.see("By the pond"); rule.see("A pond under glass"); rule.shot("garden-13-chat"); rule.tap("By the pond")
            rule.see("How this garden begins"); rule.shot("garden-14-sent"); rule.tap("Grow the same one"); rule.see("Day 0, spring"); rule.tap("Let the time stand"); repeat(3) { menu("Ten days ahead"); rule.see("Day ${(it + 1) * 10}") }; menu("Bands of the past"); rule.see("both gardens were the same"); rule.shot("garden-15-compared"); shut(); back(); rule.see("Go on with yours, day 30")
        } finally { b.close() }
    }
    @Test fun aGardenThatCannotBeRead() { go(Page.Garden("g7;new")); rule.see("After an update you can grow it here"); go(Page.Garden("nonsense")); rule.see("What came is damaged"); rule.tap("Your own gardens"); rule.see("BEGIN A NEW ONE") }
    @Test fun whatHappenedMeanwhile() {
        put("a", days = 24); aged("a", 2 * 3_600_000L); open(); rule.see("While you were away"); rule.see("12 days went by"); rule.see("Winter came"); rule.shot("garden-16-away"); rule.tap("Look at it"); rule.see("Day 36, winter"); back()
        aged("a", 90 * 86_400_000L); open(); rule.see("60 days went by"); rule.tap("The whole diary"); rule.see("Day 9")
    }
    @Test fun itWaitsWhenItIsToldTo() { put("a", days = 24); open(); menu("Let it wait while I am away"); rule.see("It stands still while you are away"); back(); rule.holds("kept") { tags().single().waits }; aged("a", 86_400_000L); open(); rule.see("Day 24"); assertTrue(rule.words(), "While you were away" !in rule.words()) }
    @Test fun turnedAndLeftItIsKept() {
        put("a", days = 12); open(); rule.tap("Let the time stand"); menu("Ten days ahead"); rule.see("Day 22"); rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED); rule.holds("kept") { tags().single().day == 22 }
        val at = rule.work { shelf.open("a")!!.garden.time }; rule.mainClock.advanceTimeBy(20_000); assertEquals("nothing runs out of sight", at, rule.work { shelf.open("a")!!.garden.time })
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED); rule.see("Day 22"); rule.see("Let the time go on"); rule.activityRule.scenario.recreate(); rule.see("Day 22, autumn"); rule.see("Let the time go on")
    }
    @Test fun aGardenThatIsGone() { put("a"); open(); rule.work { shelf.drop("a") }; rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED); rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED); rule.see("This garden is no longer here"); rule.tap("To your gardens"); rule.see("BEGIN A NEW ONE") }
    @Test fun withLessMovementTheTimeStillGoesOn() { put("a", days = 3, hours = 23); open(); rule.see("Day 3"); rule.tap("Pace"); rule.tap("Pace"); for (i in 0..20) { rule.mainClock.advanceTimeBy(1_100); rule.waitForIdle(); if ("Day 3" !in rule.words()) return }; throw AssertionError(rule.words()) }
    @Test fun withoutSeeingThePicture() {
        put("a", days = 12); open(); rule.tap("Let the time stand"); fun does() { glass().performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }
        val before = rule.work { shelf.open("a")!!.garden }; for (t in listOf("Rain", "Warmth", "Wind", "Seeds", "Grazers", "Hunters")) { rule.tap(t); does() }; rule.shot("garden-17-hand"); rule.see("${before.grazers + 2} grazers"); rule.tap("Look"); does(); rule.see("Who lives here"); shut(); back()
        rule.holds("kept") { rule.work { shelf.open("a")!!.garden.touched > 0 } }; val d = rule.work { shelf.open("a")!!.garden.diary.map { it.words } }; for (w in listOf("You let it rain.", "You warmed the ground.", "You made wind.", "You let in 2 grazers.", "You let in 2 hunters.")) assertTrue("$w is missing in $d", w in d)
    }

    /** Every hour, season, weather and beginning, with as many animals as there may be; also for the eye. */
    @Test fun everyLightAndSeason() {
        val dp = 2f; val w = 720; val h = 900; java.io.File("build/shots").mkdirs()
        for (s in 0 until Garden.STARTS) {
            val g = Garden(s, 7919); g.run(12); repeat(50) { g.letIn(Garden.GRAZER, if (s == Garden.DESERT) 700f else 180f, 500f); g.letIn(Garden.HUNTER, 800f, 450f); repeat(20) { g.step() } }
            val art = GardenArt(dp); val view = GardenView().also { it.page = android.graphics.Color.WHITE; it.clock = 4f }; art.fit(w.toFloat(), h.toFloat(), s); art.sew(g); val whole = Bitmap.createBitmap(w * 4, h, Bitmap.Config.ARGB_8888); val c = Canvas(whole)
            for (n in 0..3) {
                while ((g.time % Garden.DAY) / 60 != listOf(2, 3, 0, 2)[n] || g.season != listOf(1, 2, 2, 3)[n] || g.time % 60 < 20) g.step()
                if (n == 1) while (g.rain == 0) g.step(); if (n == 0) { view.hand = GardenHand.RAIN; view.handX = 300f; view.handY = 600f } else view.hand = null
                view.chosen = g.id[(0 until Garden.BEINGS).first { g.kind[it] != 0 }]; art.follow(g, 0f); c.save(); c.translate(w * n.toFloat(), 0f); c.clipRect(0, 0, w, h); art.draw(c, g, view); c.restore()
            }
            java.io.File("build/shots/garden-art-$s.png").outputStream().use { whole.compress(Bitmap.CompressFormat.PNG, 90, it) }
            val seen = HashSet<Int>(); for (x in 0 until w * 4 step 17) for (y in 0 until h step 17) seen += whole.getPixel(x, y); assertTrue("${SEASON_NAMES[g.season]} ${seen.size}", seen.size > 200)
        }
        // In movement: many pictures one after the other. How long they take here is only written down, not judged.
        val g = Garden(0, 7919); g.run(20); val art = GardenArt(dp); val view = GardenView(); art.fit(w.toFloat(), h.toFloat(), 0); art.sew(g); val c = Canvas(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888))
        val t0 = System.nanoTime(); repeat(120) { g.step(); art.follow(g, .016f); view.clock += .016f; art.draw(c, g, view) }; println("GARDEN picture ${(System.nanoTime() - t0) / 120_000} us with ${g.grazers + g.hunters} animals, ${g.plants} plants")
    }

    private fun looks(name: String) {
        put("a", days = 34); fun check(what: String) { rule.shot("garden-$name-$what"); val x = rule.stumbles() + rule.crooked(); assertTrue("$what: " + x.joinToString(), x.isEmpty()) }
        go(Page.Garden()); rule.see("Our meadow, as you left it"); check("shelf"); rule.tap("Our meadow"); rule.see("The garden on day"); rule.tap("Let the time stand"); check("room"); assertTrue("the glass has room", glass().fetchSemanticsNode().size.height > 150 * app.resources.displayMetrics.density)
        for (m in listOf("Who lives here", "Bands of the past", "Things to try")) { menu(m); rule.waitForIdle(); check(m.substringBefore(' ')); shut() }; menu("Who lives here"); rule.tap("Grazer "); rule.see("WHAT IT WAS BORN WITH"); check("life"); shut(); rule.see("Let it go"); check("chosen"); go(Page.Garden(GardenGift.of(Garden(2, 5)).text())); rule.see("How this garden begins"); check("sent")
    }
    @Test fun looksAsUsual() = looks("usual")
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun looksSmallWithLargeText() = looks("small-large")
    @Config(qualifiers = "night") @Test fun looksAtNight() = looks("night")
    @Config(qualifiers = "w1000dp-h700dp-xhdpi") @Test fun looksOnATablet() = looks("tablet")
    @Config(qualifiers = "w740dp-h360dp-land-xhdpi") @Test fun looksLyingDown() = looks("lying")
}
