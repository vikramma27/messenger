package app.relay

import android.provider.Settings.Global
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Message
import app.relay.core.MessageKind
import app.relay.core.Phone
import app.relay.core.SendState
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import com.github.takahirom.roborazzi.captureScreenRoboImage
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.semantics.getOrNull
import kotlinx.coroutines.runBlocking
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.onRoot
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The real page of a chat with two people in it, and a clock that is moved by hand. */
@RunWith(RobolectricTestRunner::class)
abstract class FilmBench {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    protected val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    protected val e get() = bench.phone.e
    protected val me get() = e.me.value!!.id
    protected lateinit var relay: Relay
    protected lateinit var other: Phone

    @Before fun setUpFilm() {
        relay = Relay()
        other = rule.work { relay.join("Contact", "contact_one") }
        rule.work { e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(bench.phone, other) }
        rule.see("Chats")
    }
    @After fun tearDownFilm() { screen?.close(); other.close(); bench.phone.close(); relay.close() }

    protected fun filled() {
        rule.work {
            other.e.chats.send(me, "Are you coming on Saturday?"); until("first") { e.tx { latest(other.id, 9) }.any { it.message.body.startsWith("Are you") } }
            e.chats.send(other.id, "Yes! I take the early train."); e.chats.send(other.id, "Shall I bring the big tent or the small one?")
            until("mine") { other.e.tx { latest(me, 9) }.count { !it.message.mine } >= 2 }
            other.e.chats.send(me, "The big one. There will be five of us, and it may rain in the night."); until("last") { e.tx { latest(other.id, 9) }.any { it.message.body.startsWith("The big") } }
        }
    }
    protected fun open(dark: Boolean, moving: Boolean = true) {
        rule.work { e.save { it.copy(theme = if (dark) Theme.DARK else Theme.LIGHT) } }
        if (moving) { Global.putFloat(bench.contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f); rule.activityRule.scenario.recreate(); rule.waitForIdle() }
        rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("The big one", 30)
        rule.work { other.e.chats.hereIAm(listOf(me)); until("both there") { other.e.live.value[me]?.online == true && e.live.value[other.id]?.online == true } }
        rule.waitForIdle()
    }
    protected fun there(text: String) = rule.onAllNodes(hasText(text, substring = true) or hasContentDescription(text, substring = true)).fetchSemanticsNodes(false).isNotEmpty()
    /** One frame after the other, with a little real time for what is stored and sent meanwhile. */
    protected fun frames(ms: Int, real: Long = 12) { repeat((ms + 8) / 16) { rule.mainClock.advanceTimeByFrame(); Thread.sleep(real); rule.waitForIdle(); screen?.draw(rule.activity) } }
    /** A screen that shows every frame, as on a phone. */
    protected var screen: Screen? = null
    protected fun waits(what: String, ok: () -> Boolean) { val end = System.currentTimeMillis() + 20_000; while (!ok()) { if (System.currentTimeMillis() > end) throw AssertionError("not so: $what. There is: ${rule.words()}"); frames(16, 20) } }
    /** Pictures of the whole screen at these moments, counted from now. */
    protected fun film(name: String, vararg at: Int) { var t = 0; at.forEach { m -> frames(m - t); t = m; captureScreenRoboImage("build/shots/film/$name-${"%04d".format(m)}.png") } }
    protected fun side(dark: Boolean) = if (dark) "night" else "day"
    protected suspend fun stored(text: String) = e.tx { latest(other.id, 20) }.first { it.message.body.startsWith(text) }.message
    protected fun hold(text: String) = rule.onAllNodes(hasContentDescription(text, substring = true)).onFirst()
    protected fun jpg() = java.io.ByteArrayOutputStream().also { o -> android.graphics.Bitmap.createBitmap(900, 660, android.graphics.Bitmap.Config.ARGB_8888).apply {
        val c = android.graphics.Canvas(this); val p = android.graphics.Paint(1)
        c.drawColor(0xFFBFD6E0.toInt()); p.color = 0xFFF0C46A.toInt(); c.drawCircle(690f, 160f, 74f, p); p.color = 0xFF6F8F86.toInt(); c.drawPath(android.graphics.Path().apply { moveTo(0f, 430f); lineTo(260f, 190f); lineTo(480f, 400f); lineTo(700f, 260f); lineTo(900f, 430f); lineTo(900f, 660f); lineTo(0f, 660f) }, p)
        p.color = 0xFF39584E.toInt(); c.drawRect(0f, 520f, 900f, 660f, p); p.color = 0xFFC4462F.toInt(); c.drawPath(android.graphics.Path().apply { moveTo(180f, 560f); lineTo(290f, 390f); lineTo(400f, 560f) }, p)
    }.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, o) }.toByteArray()
    /** Three weeks of messages, three on each day. */
    protected fun old() {
        rule.work {
            val now = System.currentTimeMillis()
            for (d in 24 downTo 1) for (n in 0..2) e.tx { add(Message(guid = "old-$d-$n", chat = other.id, sender = if (n == 1) e.me.value!!.id else other.id, mine = n == 1, at = now - d * 86_400_000L + n * 60_000, kind = MessageKind.TEXT, body = listOf("The path along the river was wet on day $d", "Then we go over the hill", "Good, I bring bread and apples")[n], state = SendState.READ, read = true)) }
        }
    }
    protected suspend fun oldOne(day: Int) = e.tx { latest(other.id, 200) }.first { it.message.body == "The path along the river was wet on day $day" }.message
    /** What is on the screen. */
    protected fun look(): android.graphics.Bitmap { rule.waitForIdle(); val f = java.io.File.createTempFile("look", ".png"); captureScreenRoboImage(f.path); return android.graphics.BitmapFactory.decodeFile(f.path).also { f.delete() } }
}

/**
 * Robolectric draws a window only when a picture is taken, and drops everything that was drawn right after it. A phone draws each frame and
 * keeps it: a cloth that is taken off the page is the one that was seen last. This screen does the same.
 */
class Screen : AutoCloseable {
    /** One renderer for each frame, as Robolectric does it for a picture; the last one stays until the next has taken the page over. */
    private class Shown(node: android.graphics.RenderNode) {
        private val paper = android.media.ImageReader.newInstance(16, 16, android.graphics.PixelFormat.RGBA_8888, 1)
        private val root = android.graphics.RenderNode("screen").apply { setPosition(0, 0, 16, 16); beginRecording().drawRenderNode(node); endRecording() }
        private val pen = android.graphics.HardwareRenderer().apply { setSurface(paper.surface); setContentRoot(root); createRenderRequest().syncAndDraw() }
        fun close() { pen.destroy(); paper.close() }
    }
    private var last: Shown? = null
    fun draw(a: android.app.Activity) = a.runOnUiThread {
        val node = android.view.View::class.java.getMethod("updateDisplayListIfDirty").invoke(a.window.decorView) as android.graphics.RenderNode
        val next = Shown(node); last?.close(); last = next
    }
    override fun close() { last?.close(); last = null }
}

/** The film of a chat: pictures at several moments of each movement, by day and by night. */
class ChatFilmTest : FilmBench() {
    @Before fun withAScreen() { screen = Screen() }
    private fun sending(dark: Boolean) {
        filled(); open(dark)
        rule.write("Message", "Then I bring the big one, and the lamp for the evening"); rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        captureScreenRoboImage("build/shots/film/1-send-${side(dark)}-before.png")
        rule.onNode(hasContentDescription("Send")).performClick()
        film("1-send-${side(dark)}", 48, 112, 192, 272, 352, 432, 528, 720, 1600)
        assertTrue(there("Then I bring the big one"))
        rule.mainClock.autoAdvance = true; rule.waitForIdle()
    }
    @Test fun sendingByDay() = sending(false)
    @Test fun sendingByNight() = sending(true)

    private fun arriving(dark: Boolean) {
        filled(); open(dark)
        rule.mainClock.autoAdvance = false
        rule.work { other.e.chats.send(me, "And bring the lamp, please. The one with the long cable, it is dark there behind the trees.") }
        waits("it is there") { there("And bring the lamp") }
        film("2-arrive-${side(dark)}", 32, 112, 192, 272, 352, 480, 640)
        rule.mainClock.autoAdvance = true; rule.waitForIdle()
    }
    @Test fun arrivingByDay() = arriving(false)
    @Test fun arrivingByNight() = arriving(true)

    private fun holding(dark: Boolean) {
        filled(); open(dark)
        rule.mainClock.autoAdvance = false
        hold("Shall I bring the big tent").performTouchInput { down(center) }
        frames(560) // the finger stays down
        film("3-hold-${side(dark)}", 32, 80, 144, 240, 400, 720)
        assertTrue("what can be done is there", there("More reactions"))
        assertTrue("the page behind is not there for a screen reader", !there("Contact: The big one"))
        val bead = rule.onNode(hasClickLabel("React with \u2764\uFE0F")).fetchSemanticsNode().boundsInRoot.center
        rule.onRoot().performTouchInput { moveTo(bead) }
        film("3-slide-${side(dark)}", 64, 240)
        rule.onRoot().performTouchInput { up() }
        waits("the heart is given") { bench.phone.let { runBlocking { e.tx { latest(other.id, 9) }.any { x -> x.reactions.isNotEmpty() } } } }
        film("4-heart-given-${side(dark)}", 96, 240, 416, 640, 880, 1500)
        rule.mainClock.autoAdvance = true; rule.waitForIdle()
        assertTrue("the message is back on the page", there("Shall I bring the big tent"))
    }
    @Test fun holdingByDay() = holding(false)
    @Test fun holdingByNight() = holding(true)

    /** The other one reacts while this one looks. */
    private fun feelings(dark: Boolean) {
        filled(); open(dark)
        val mine = rule.work { other.e.tx { latest(me, 9) }.first { it.message.body.startsWith("Yes!") }.message }
        rule.mainClock.autoAdvance = false
        for ((name, e) in listOf("heart" to "\u2764\uFE0F", "laugh" to "\uD83D\uDE02", "thumb" to "\uD83D\uDC4D", "wonder" to "\uD83D\uDE2E", "tears" to "\uD83D\uDE22", "thanks" to "\uD83D\uDE4F", "party" to "\uD83C\uDF89")) {
            rule.work { other.e.chats.react(mine, e) }
            waits("$name came") { runBlocking { bench.phone.e.tx { message(mine.guid) != null && latest(other.id, 9).any { x -> x.reactions.any { it.emoji == e } } } } }
            film("4-$name-${side(dark)}", 112, 224, 368, 560, 800, 1700)
        }
        rule.mainClock.autoAdvance = true; rule.waitForIdle()
    }
    @Test fun feelingsByDay() = feelings(false)
    @Test fun feelingsByNight() = feelings(true)


    private fun fates(dark: Boolean) {
        filled(); open(dark)
        val asks = rule.work { stored("Shall I") }; val train = rule.work { stored("Yes!") }
        rule.mainClock.autoAdvance = false; frames(160)
        rule.work { e.chats.edit(train, "Yes! I take the late train, there is more room in it.", emptyList()) }
        waits("changed") { there("late train") }
        film("5-edit-${side(dark)}", 80, 208, 352, 640)
        rule.work { e.chats.pin(asks, true) }
        waits("pinned") { there("Pinned") }
        film("5-pin-${side(dark)}", 96, 176, 256, 480, 720, 1300)
        rule.work { e.chats.delete(listOf(asks), true) }
        waits("deleted") { there("Message deleted") }
        film("5-delete-${side(dark)}", 80, 208, 352, 496, 640, 900)
        rule.mainClock.autoAdvance = true; rule.waitForIdle()
    }
    @Test fun fatesByDay() = fates(false)
    @Test fun fatesByNight() = fates(true)

    private fun time(dark: Boolean) {
        old()
        filled(); open(dark)
        rule.mainClock.autoAdvance = false
        val list = rule.onNode(hasContentDescription("Messages"))
        list.performTouchInput { swipeDown(durationMillis = 90) }
        film("7-scroll-${side(dark)}", 48, 160, 400, 1000)
        waits("at rest") { !there("no such words") }; frames(1200)
        // The pinned strip leads to a message of three weeks ago: the page flies there.
        rule.work { e.chats.pin(oldOne(21), true) }
        waits("the strip") { there("Pinned") }; frames(1300)
        rule.onNode(hasContentDescription("Newest message")).performClick(); frames(2500)
        rule.onNode(hasText("Pinned", substring = true)).performClick()
        film("7-fly-${side(dark)}", 80, 176, 272, 368, 480, 640, 880, 2600)
        assertTrue("it is on the page", rule.onAllNodes(hasContentDescription("wet on day 21", substring = true)).fetchSemanticsNodes(false).isNotEmpty())
        rule.mainClock.autoAdvance = true; rule.waitForIdle()
    }
    @Test fun timeByDay() = time(false)
    @Test fun timeByNight() = time(true)

    private fun first(dark: Boolean) {
        rule.work { e.save { it.copy(theme = if (dark) Theme.DARK else Theme.LIGHT) } }
        Global.putFloat(bench.contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f); rule.activityRule.scenario.recreate(); rule.waitForIdle()
        rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("Message")
        rule.write("Message", "Hello! It is me."); rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onNode(hasContentDescription("Send")).performClick()
        film("9-first-${side(dark)}", 208, 400, 640, 880, 1040, 1300, 1900)
        rule.mainClock.autoAdvance = true; rule.waitForIdle()
    }
    @Test fun theFirstMessageByDay() = first(false)
    @Test fun theFirstMessageByNight() = first(true)

    /** What is let down on threads: a menu, a sheet, a question, a notice. */
    private fun cloths(dark: Boolean) {
        filled(); open(dark)
        rule.mainClock.autoAdvance = false
        rule.onNode(hasContentDescription("More")).performClick(); film("8-menu-${side(dark)}", 80, 176, 320, 800)
        rule.onNode(hasText("Mute")).performClick(); film("8-sheet-${side(dark)}", 96, 176, 256, 336, 448, 1100)
        rule.mainClock.autoAdvance = true; rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
    }
    @Test fun clothsByDay() = cloths(false)
    @Test fun clothsByNight() = cloths(true)

    private fun question(dark: Boolean) {
        rule.work { e.save { it.copy(theme = if (dark) Theme.DARK else Theme.LIGHT) } }
        filled(); open(dark)
        val train = rule.work { stored("Yes!") }
        rule.mainClock.autoAdvance = false
        hold("Yes! I take").performTouchInput { down(center); }; frames(560); rule.onRoot().performTouchInput { up() }; frames(800)
        rule.onNode(hasText("Edit")).performClick(); frames(700)
        rule.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextReplacement(""); frames(100)
        rule.onNode(hasContentDescription("Save")).performClick()
        film("8-ask-${side(dark)}", 96, 192, 272, 352, 480, 1100)
        rule.onNode(hasText("Delete")).performClick()
        film("8-tear-${side(dark)}", 64, 128, 192, 240, 288)
        waits("it was deleted once") { there("Message deleted") }
        assertTrue(rule.work { e.tx { message(train.guid) }!!.deleted })
        rule.mainClock.autoAdvance = true; rule.waitForIdle()
    }
    @Test fun aQuestionIsTornByDay() = question(false)
    @Test fun aQuestionIsTornByNight() = question(true)


    private fun things(dark: Boolean) {
        filled(); open(dark)
        rule.mainClock.autoAdvance = false
        rule.work { other.e.chats.send(me, "", listOf(other.e.media.prepare(app.relay.core.FileKind.VOICE, "audio/ogg", millis = 14_000, wave = "adgkmpsvyvspmkgdadgkorux") { it.write(ByteArray(3_000) { b -> b.toByte() }) })) }
        waits("the voice") { there("Contact: Voice message") }
        film("6-voice-${side(dark)}", 208, 448, 640, 800, 1200)
        rule.work { val b = jpg(); other.e.chats.send(me, "", listOf(other.e.media.prepare(app.relay.core.FileKind.IMAGE, "image/jpeg", "hill.jpg") { it.write(b) })) }
        waits("the photo") { there("Photo") }
        film("6-photo-${side(dark)}", 96, 240, 400, 560, 720, 1500)
        rule.onAllNodes(hasContentDescription("Photo")).onFirst().performClick()
        film("6-open-${side(dark)}", 96, 224, 352, 700)
        rule.onRoot().performTouchInput { down(center); moveBy(androidx.compose.ui.geometry.Offset(60f, 200f)); moveBy(androidx.compose.ui.geometry.Offset(150f, 330f)) }
        film("6-pull-${side(dark)}", 48)
        rule.onRoot().performTouchInput { up() }
        film("6-back-${side(dark)}", 80, 176, 320, 800)
        rule.mainClock.autoAdvance = true; rule.waitForIdle()
    }
    @Test fun thingsByDay() = things(false)
    @Test fun thingsByNight() = things(true)
}

internal fun hasClickLabel(label: String) = androidx.compose.ui.test.SemanticsMatcher("click label $label") { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.OnClick)?.label == label }
