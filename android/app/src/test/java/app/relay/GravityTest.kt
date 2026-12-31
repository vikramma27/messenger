package app.relay

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Phone
import app.relay.core.ReadySkies
import app.relay.core.Relay
import app.relay.core.Skies
import app.relay.core.Sky
import app.relay.core.SkyKind
import app.relay.core.SkyTasks
import app.relay.core.SkyText
import app.relay.core.SkyThrow
import app.relay.core.SkyTry
import app.relay.core.Theme
import app.relay.core.WorldCard
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.core.world
import app.relay.ui.Page
import app.relay.worlds.SkyArt
import app.relay.worlds.SkyBeat
import app.relay.worlds.SkyStage
import kotlin.math.abs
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
import org.robolectric.annotation.Config

/** The skies, touched as they are touched, and the page that leads to the worlds. */
@RunWith(RobolectricTestRunner::class)
class GravityTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private lateinit var b: Phone
    private val two = SkyText.write(ReadySkies.of("two")!!.begin())

    @Before fun setUp() {
        quietRig(); relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        b = rule.work { relay.join("Host", "host") }; rule.work { befriend(app.phone, b) }; rule.see("Chats")
    }
    @After fun tearDown() { rule.mainClock.autoAdvance = true; runCatching { b.close() }; runCatching { relay.close() } }

    private fun go(p: Page) { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(p) }; rule.waitForIdle() }
    private val cloth get() = rule.onAllNodes(hasContentDescription("The sky:", substring = true)).onLast()
    private fun pull(from: Offset, by: Offset, look: () -> Unit = {}) { cloth.performTouchInput { down(from); for (i in 1..8) moveTo(from + by * (i / 8f)) }; rule.waitForIdle(); look(); cloth.performTouchInput { up() }; rule.waitForIdle() }
    private fun clean(where: String) { assertEquals("$where: nothing to stumble over", emptyList<String>(), rule.stumbles()); assertEquals("$where: nothing cut", emptyList<String>(), rule.crooked()) }
    /** In a list that is longer than the screen. */
    private fun find(text: String) { rule.waitForIdle(); rule.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasText(text)); rule.tap(text) }
    private fun size() = cloth.fetchSemanticsNode().size
    private fun low() = Offset(size().width * 0.3f, size().height * 0.52f)

    // ---- throwing

    @Test fun aPlanetIsThrownAndTakenBack() {
        go(Page.Gravity()); rule.see("Our sun and its planets"); rule.see("8 planets"); rule.see("Pull back anywhere"); clean("the sky"); rule.shot("gravity-1-sky")
        pull(low(), Offset(-60f, 190f)) { rule.see("Speed "); rule.shot("gravity-2-aim") }; rule.see("9 planets"); assertFalse("Speed " in rule.words())
        rule.tap("One small step on"); rule.tap("One moment back"); rule.see("9 planets"); rule.tap("One moment back"); rule.see("8 planets")
    }
    @Test fun aThrowThatIsGivenUp() {
        go(Page.Gravity()); rule.see("8 planets"); val at = low()
        cloth.performTouchInput { down(at); moveTo(at + Offset(0f, 200f)); moveTo(at + Offset(0f, 120f)); moveTo(at + Offset(2f, 2f)); up() }; rule.waitForIdle(); assertTrue("brought back, not thrown", "8 planets" in rule.words())
        cloth.performTouchInput { down(at); moveTo(at + Offset(0f, 200f)); down(1, at + Offset(200f, 0f)); moveTo(1, at + Offset(260f, 0f)); up(1); up() }; rule.waitForIdle(); assertTrue("a second finger looks around", "8 planets" in rule.words())
        cloth.performTouchInput { down(at); moveTo(at + Offset(0f, 200f)); cancel() }; rule.waitForIdle(); assertTrue("8 planets" in rule.words()); assertFalse("Speed " in rule.words())
    }
    @Test fun whatIsThrownIsChosen() {
        go(Page.Gravity()); rule.see("8 planets"); for (k in listOf("Star", "Moon", "Comet", "Black hole")) rule.tap(k)
        rule.tap("Mass and colour"); rule.see("times the usual black hole"); rule.cord("Mass", 1); rule.see("2.7 times the usual black hole"); rule.tap("Rose"); clean("what is thrown"); rule.shot("gravity-3-throw")
        rule.tap("Aim by numbers"); rule.see("The dots in the sky"); clean("numbers"); rule.shot("gravity-3-numbers"); rule.tap("Throw"); rule.see("1 black hole")
    }
    @Test fun aRoundPathByNumbers() {
        go(Page.Gravity()); rule.see("8 planets"); rule.tap("Mass and colour"); rule.tap("Aim by numbers"); rule.see("Distance"); rule.cord("Distance", 420); rule.cord("Place", 180); rule.see("left, 180°"); rule.tap("A round path"); rule.see("It meets nothing"); rule.tap("Throw"); rule.see("9 planets")
        rule.tap("More"); rule.tap("What is in it"); rule.see("In this sky"); clean("the list"); rule.shot("gravity-4-list"); rule.tap("Star, Marigold"); rule.tap("Follow"); rule.see("Seen from the star"); clean("following"); rule.shot("gravity-5-follow"); rule.tap("Stop following"); rule.gone("Seen from the star")
    }
    @Test fun aBodyIsTouched() {
        go(Page.Gravity()); rule.see("8 planets"); rule.tap("Skies and tasks"); find("Two suns"); rule.see("2 stars and 2 planets"); rule.tap("More"); rule.tap("What is in it"); rule.tap("Planet, Woad"); rule.tap("Plum"); clean("one body"); rule.shot("gravity-6-body"); rule.tap("Take it away"); rule.see("2 stars and 1 planet"); rule.tap("One moment back"); rule.see("2 stars and 2 planets")
        rule.tap("Skies and tasks"); find("Ring of moons"); rule.see("34 moons"); val mid = size(); cloth.performTouchInput { down(Offset(mid.width / 2f, mid.height * 0.44f)); up() }; rule.see("Follow")
    }

    // ---- time

    @Test fun timeRunsOnlyWhenAsked() {
        go(Page.Gravity()); rule.see("Time stands still"); rule.cord("How fast time goes", 4); rule.mainClock.autoAdvance = false
        rule.tap("Let time go on"); rule.mainClock.advanceTimeBy(1_500); rule.see("It moves"); rule.tap("Stop the time"); rule.mainClock.advanceTimeBy(200); rule.see("Time stands still"); rule.mainClock.autoAdvance = true; rule.waitForIdle(); rule.shot("gravity-7-threads"); rule.tap("One moment back"); rule.see("8 planets")
    }
    @Test fun turnedAndComeBack() {
        go(Page.Gravity()); rule.see("8 planets"); pull(low(), Offset(-60f, 190f)); rule.see("9 planets"); rule.activityRule.scenario.recreate(); rule.see("9 planets"); rule.see("Our sun and its planets")
        go(Page.Worlds); rule.see("Gravity"); go(Page.Gravity()); rule.see("Where you left off"); rule.see("9 planets")
    }

    // ---- keeping and sending

    @Test fun aSkyIsKept() {
        go(Page.Gravity()); rule.see("8 planets"); rule.tap("Skies and tasks"); rule.tap("Mine"); rule.see("Skies that you keep are here"); rule.tap("Skies"); clean("skies"); rule.shot("gravity-8-skies"); find("Figure of eight"); rule.see("3 stars")
        rule.tap("More"); rule.tap("Keep this sky"); rule.write("Name", "Three friends"); rule.shot("gravity-9-keep"); rule.tap("Keep it"); rule.holds("it is kept") { rule.work { Skies(e).mine().first() }.singleOrNull()?.name == "Three friends" }; rule.see("Three friends")
        rule.tap("Skies and tasks"); rule.tap("Skies"); find("An empty sky"); rule.see("nothing yet"); rule.tap("Skies and tasks"); rule.tap("Mine"); clean("mine"); rule.tap("Three friends"); rule.see("3 stars")
        rule.tap("Skies and tasks"); rule.tap("Mine"); rule.tap("Take away Three friends"); rule.holds("gone") { rule.work { Skies(e).mine().first() }.isEmpty() }
    }
    @Test fun aSkyGoesToAContactAndComesBack() {
        go(Page.Gravity()); rule.see("8 planets"); rule.tap("Skies and tasks"); find("Two suns"); rule.see("2 stars"); rule.tap("More"); rule.tap("Send this sky"); rule.tap("Host"); rule.tap("Done")
        rule.work { until("it came") { b.text(app.phone.id).isNotEmpty() } }; val m = rule.work { b.text(app.phone.id).single() }; assertEquals(WorldCard.GRAVITY, m.world()!!.kind); assertEquals("Two suns", m.world()!!.title); assertTrue(m.body, "2 stars and 2 planets" in m.body && "newest version" in m.body); assertEquals(4, SkyText.read(m.world()!!.seed)!!.n)
        rule.work { b.e.chats.send(app.phone.id, "A sky", world = WorldCard(WorldCard.GRAVITY, "From Host", two)) }; go(Page.Talk(b.id)); rule.see("From Host"); rule.see("A sky. Tap to go on with it"); Thread.sleep(1500); rule.waitForIdle(); rule.shot("gravity-10-chat"); rule.tap("From Host"); rule.see("A sky you were sent"); rule.see("2 stars and 2 planets")
    }
    @Test fun aSkyThatIsNone() {
        for ((seed, says) in listOf("G1.zzz.0" to "did not arrive whole", "G7.abc.def" to "newer version")) { go(Page.Gravity(seed)); rule.see(says); clean(says); assertFalse("One moment back" in rule.words()) }
        rule.shot("gravity-11-none"); rule.tap("Begin with a sky of your own"); rule.see("8 planets")
        rule.work { b.e.chats.send(app.phone.id, "Broken", world = WorldCard(WorldCard.GRAVITY, "Broken", "G1.zzz.0")) }; go(Page.Talk(b.id)); rule.see("A sky that cannot be shown")
    }

    // ---- tasks

    @Test fun aTaskIsDone() {
        go(Page.Gravity()); rule.see("8 planets"); rule.tap("Skies and tasks"); rule.tap("Tasks"); rule.see("0 of ${SkyTasks.ALL.size * 3} stars"); clean("tasks"); rule.shot("gravity-12-tasks"); find("Once around"); rule.see("3 throws left"); clean("a task"); rule.shot("gravity-13-task")
        rule.cord("How fast time goes", 4); rule.tap("Aim by numbers"); rule.cord("Distance", 130); rule.tap("A round path"); rule.shot("gravity-14-numbers"); rule.mainClock.autoAdvance = false; rule.tap("Throw"); for (i in 0..60) { rule.mainClock.advanceTimeBy(100); if ("Done" in rule.words()) break }; rule.mainClock.autoAdvance = true
        rule.see("With one throw"); clean("done"); rule.shot("gravity-15-done"); rule.holds("the stars are kept") { rule.work { Skies(e).stars().first() } == mapOf("first" to 7) }
        rule.tap("Next: The far knot"); rule.see("5 throws left"); rule.shot("gravity-16-knot"); rule.tap("Skies and tasks"); rule.see("3 of ${SkyTasks.ALL.size * 3} stars")
    }
    @Test fun aTaskIsLostAndBegunAgain() {
        go(Page.Gravity()); rule.see("8 planets"); rule.tap("Skies and tasks"); rule.tap("Tasks"); find("Save the planet"); rule.cord("How fast time goes", 4); rule.mainClock.autoAdvance = false; rule.tap("Let time go on"); for (i in 0..40) { rule.mainClock.advanceTimeBy(100); if ("Not this time" in rule.words()) break }; rule.tap("Stop the time".takeIf { it in rule.words() } ?: "Once more"); rule.mainClock.autoAdvance = true
        if ("Not this time" in rule.words()) rule.tap("Once more"); rule.see("0 of 20"); rule.see("3 throws left")
    }
    @Test fun outsideThePatchOneLooksAround() { go(Page.Gravity()); rule.see("8 planets"); rule.tap("Skies and tasks"); rule.tap("Tasks"); find("The far knot"); rule.see("5 throws left"); pull(Offset(size().width * 0.2f, size().height * 0.35f), Offset(90f, 60f)); assertTrue("5 throws left" in rule.words()); assertTrue("Time stands still" in rule.words()) }

    // ---- the way to the worlds, and every look

    @Test fun fourWorldsHangThere() {
        go(Page.Worlds); clean("worlds"); rule.shot("gravity-worlds-day")
        for ((name, page) in listOf("Gravity" to Page.Gravity(), "Small garden" to Page.Garden(), "Atlas of history" to Page.Atlas(), "Shapes of sound" to Page.Shapes())) { go(Page.Worlds); rule.tap(name); assertEquals(page, rule.activity.nav!!.stack.last()) }
    }
    private fun looks(name: String) {
        go(Page.Worlds); clean("$name worlds"); rule.shot("gravity-worlds-$name"); go(Page.Gravity()); rule.see("8 planets"); clean("$name sky"); rule.shot("gravity-$name-sky")
        rule.tap("Mass and colour"); clean("$name throw"); rule.shot("gravity-$name-throw"); rule.tap("Aim by numbers"); rule.see("Distance"); clean("$name numbers"); rule.shot("gravity-$name-numbers"); rule.tap("Throw"); rule.see("9 planets")
        rule.tap("Skies and tasks"); clean("$name skies"); rule.shot("gravity-$name-skies"); rule.tap("Tasks"); find("Ten rounds"); rule.see("3 throws left"); clean("$name task"); rule.shot("gravity-$name-task")
    }
    @Test fun inTheDarkTheme() { rule.work { e.save { it.copy(theme = Theme.DARK) } }; looks("night") }
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onTheNarrowestPhone() = looks("small")
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun withTheLargestText() = looks("small-large")
    @Config(qualifiers = "w780dp-h360dp-land-xhdpi") @Test fun lyingDown() = looks("lying")
    @Config(qualifiers = "w1000dp-h700dp-xhdpi") @Test fun onATablet() = looks("tablet")

    // ---- the stage by itself

    private fun stage(make: () -> Sky, wide: Double = 430.0) = SkyStage(SkyArt.of(2f)).apply { fit(720f, 1200f, 0f, 0f, 0f); open(make(), wide) }
    @Test fun theDotsAreTrue() {
        val s = stage({ ReadySkies.of("two")!!.begin() }); s.aimAt(260.0, 100.0, -40.0, 120.0); assertFalse(s.ends); val was = s.sky.steps; s.letGo(); s.runs = false; assertEquals("aiming takes no time", was, s.sky.steps); assertEquals(5, s.sky.n)
        val hit = stage({ Sky().also { it.add(SkyKind.STAR, 4e6, 0.0, 0.0, 0.0, 0.0, 1) } }); hit.aimAt(300.0, 0.0, -400.0, 0.0); assertTrue("it says that it will hit", hit.ends); val id = hit.letGo(); hit.run(1_536); assertEquals("and it hits", -1, hit.sky.at(id))
    }
    @Test fun aThrowFromAPlanetMovesAlong() { val s = stage({ ReadySkies.of("two")!!.begin() }); s.go(s.sky.id[2]); val i = 2; s.aimAt(s.sky.x[i] + 20, s.sky.y[i], 0.0, 0.0); val id = s.letGo(); assertEquals(s.sky.vx[i], s.sky.vx[s.sky.at(id)], 0.01); assertEquals(s.sky.vy[i], s.sky.vy[s.sky.at(id)], 0.01) }
    @Test fun lookingAroundStaysInBounds() {
        val s = stage({ ReadySkies.of("solar")!!.begin() }); repeat(60) { s.pinch(300f, 500f, 1.5f, 40f, 9f) }; repeat(200) { s.slide(900f, 900f) }; assertTrue(s.fromX(0f).isFinite() && abs(s.fromX(0f)) < 32_000); repeat(90) { s.pinch(300f, 500f, 0.5f, 0f, 0f) }; s.look(); assertTrue("everything is in sight again", (0 until s.sky.n).all { s.toX(s.sky.x[it]) in 0f..720f && s.toY(s.sky.y[it]) in 0f..1200f })
        s.go(s.sky.id[3]); s.sky.take(s.sky.id[3]); s.run(1); assertEquals("whom one followed is gone", 0, s.follow); assertEquals(0, s.under(-5_000f, 0f))
    }
    @Test fun aFullSkyIsDrawnQuicklyAndWithoutRubbish() {
        val s = stage({ Sky().also { k -> k.add(SkyKind.STAR, 4e6, 0.0, 0.0, 0.0, 0.0, 1); for (i in 0 until 59) ReadySkies.circle(k, 1, SkyKind.MOON, 50.0, 90.0 + i * 8, i * 47.0, i % 8); for (i in 0 until 240) k.grain(300.0 + i, i * 1.0, 0.0, 90.0, i % 8) } }); s.pace = 4; s.runs = true
        var t = 1L; fun some(n: Int) { repeat(n) { t += 16_666_667; s.frame(t) } }; some(200)
        val bean = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean; val me = Thread.currentThread().id; val a = bean.getThreadAllocatedBytes(me); val from = System.nanoTime(); some(600); val each = (System.nanoTime() - from) / 600 / 1000; val made = (bean.getThreadAllocatedBytes(me) - a) / 600
        println("GRAVITY: a moment of a full sky at the highest speed takes $each us and makes $made bytes"); assertTrue("$made bytes for each picture", made < 1_000); assertTrue("$each us", each < 12_000)
        val c = Canvas(Bitmap.createBitmap(720, 1200, Bitmap.Config.ARGB_8888)); s.draw(c); s.aimAt(300.0, 100.0, 9.0, 90.0); s.draw(c)
    }
    @Test fun whatHappensIsHeardAndFelt() {
        val all = ArrayList<SkyBeat>(); fun hear(s: SkyStage) = s.apply { beat = { b, _ -> all += b } }
        hear(stage({ Sky().also { it.add(SkyKind.STAR, 4e6, 0.0, 0.0, 0.0, 0.0, 1) } })).run { aimAt(100.0, 0.0, -300.0, 0.0); letGo(); run(200) }; assertEquals(listOf(SkyBeat.THROW, SkyBeat.MERGE), all); all.clear()
        val t = SkyTry(SkyTasks.of("back")!!); hear(SkyStage(SkyArt.of(2f)).also { it.open(t) }).run { aimAt(37.0, 408.0, -87.0, 27.0); letGo(); run(3_000) }; assertEquals(listOf(SkyBeat.THROW, SkyBeat.KNOT, SkyBeat.DONE), all.take(3)); all.clear()
        val again = SkyTry.again(t.task, listOf(SkyThrow(0, 37f, 408f, -87f, 27f)), 3_000); hear(SkyStage(SkyArt.of(2f)).also { it.open(again) }).run(10); assertTrue("what is over is not told twice: $all", SkyBeat.DONE !in all && SkyBeat.KNOT !in all)
    }
}
