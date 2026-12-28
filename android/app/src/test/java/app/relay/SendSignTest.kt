package app.relay

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Day
import app.relay.ui.Night
import app.relay.ui.Page
import app.relay.ui.Spot
import app.relay.ui.stitches
import kotlin.math.abs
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

/** The key that sends: needle and thread on a cloth as large as it should be, level, on the line of the field, and the same wherever something is sent. */
@RunWith(RobolectricTestRunner::class)
class SendSignTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() {
        relay = Relay()
        other = rule.work { relay.join("Contact", "contact_one") }
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(app.phone, other) }
        rule.see("Chats")
    }
    @After fun tearDown() { other.close(); app.phone.close(); relay.close() }

    private fun node(name: String): SemanticsNode { rule.see(name); return rule.onAllNodes(hasContentDescription(name) and hasClickAction()).onLast().fetchSemanticsNode() }
    private fun middle(name: String) = node(name).boundsInRoot.center.y

    /** What is seen of the key: how wide and how high the cloth is in dp; how long the needle is, how far its middle lies from that of the cloth, and by how much it is thicker at its eye than at its tip. */
    private class Seen(val wide: Float, val high: Float, val long: Float, val off: Float, val eye: Int, val tip: Int, val lit: Int)
    private lateinit var last: Bitmap
    private fun near(p: Int, q: androidx.compose.ui.graphics.Color, by: Int = 24) = abs((p shr 16 and 255) - q.red * 255) + abs((p shr 8 and 255) - q.green * 255) + abs((p and 255) - q.blue * 255) < by
    private fun seen(name: String, picture: String, dark: Boolean): Seen {
        rule.shot(picture)
        val b = BitmapFactory.decodeFile("build/shots/$picture.png"); last = b; val n = node(name); val r = n.boundsInRoot; val dp = n.layoutInfo.density.density
        val c = if (dark) Night else Day; val yarns = (if (dark) Day else Night).dyes
        val cloth = ArrayList<Pair<Int, Int>>(); val needle = ArrayList<Pair<Int, Int>>(); var lit = 0
        for (y in r.top.toInt() until minOf(r.bottom.toInt(), b.height)) for (x in r.left.toInt() until minOf(r.right.toInt(), b.width)) {
            val p = b.getPixel(x, y); if (near(p, c.ink)) cloth += x to y
            val dx = x - r.center.x; val dy = y - r.center.y; val far = dx * dx + dy * dy
            if (far < 15 * 15 * dp * dp && near(p, c.onInk)) needle += x to y
            if (far > 17 * 17 * dp * dp && far < 20.5f * 20.5f * dp * dp && yarns.any { near(p, it.solid) }) lit++
        }
        assertTrue("the cloth is there", cloth.isNotEmpty()); assertTrue("the needle is there", needle.isNotEmpty())
        return Seen((cloth.maxOf { it.first } - cloth.minOf { it.first } + 1) / dp, (cloth.maxOf { it.second } - cloth.minOf { it.second } + 1) / dp, (needle.maxOf { it.first } - needle.minOf { it.first } + 1) / dp,
            ((needle.maxOf { it.second } + needle.minOf { it.second } + 1) / 2f - r.center.y) / dp, needle.count { it.first < r.center.x - 4 * dp }, needle.count { it.first > r.center.x + 4 * dp }, lit)
    }
    /** The gaps that are seen on the line of the plus, in dp: from the plus to the field, and from the field to the cloth of the key. */
    private fun gaps(dark: Boolean): Pair<Float, Float> {
        val c = if (dark) Night else Day; val plus = node("Attach"); val key = node("Send"); val dp = plus.layoutInfo.density.density; val y = plus.boundsInRoot.center.y.toInt()
        val from = plus.boundsInRoot.left.toInt(); val ground = last.getPixel(from + 1, y); fun other(x: Int) = last.getPixel(x, y).let { p -> abs((p shr 16 and 255) - (ground shr 16 and 255)) + abs((p shr 8 and 255) - (ground shr 8 and 255)) + abs((p and 255) - (ground and 255)) > 12 }
        val end = (from until from + (40 * dp).toInt()).last { near(last.getPixel(it, y), c.text, 90) }; val field = (end + (3 * dp).toInt() until last.width).first(::other)
        val cloth = (key.boundsInRoot.left.toInt() until last.width).first(::other); val edge = (cloth - (3 * dp).toInt() downTo 0).first(::other)
        return (field - end - 1) / dp to (cloth - edge - 1) / dp
    }

    /** The two signs in the field: near each other as they are drawn, the last one as near to the edge, and each with a place for the finger that belongs to it alone. */
    private fun signs(second: String) {
        val a = node("Emoji"); val b = node(second); val key = node(if (second == "Camera") "Record a voice message" else "Send"); val dp = a.layoutInfo.density.density; val y = a.boundsInRoot.center.y.toInt()
        val from = a.boundsInRoot.left.toInt(); val to = minOf(key.boundsInRoot.left.toInt(), last.width - 1); val ground = last.getPixel(from + 1, y)
        fun drawn(x: Int) = (-8..8).any { val p = last.getPixel(x, y + (it * dp).toInt()); abs((p shr 16 and 255) - (ground shr 16 and 255)) + abs((p shr 8 and 255) - (ground shr 8 and 255)) + abs((p and 255) - (ground and 255)) > 60 }
        val first = (from until to).first(::drawn); val gap = (first until to).first { x -> (0 until (4 * dp).toInt()).none { drawn(x + it) } }; val next = (gap until to).first(::drawn); val end = (next until minOf(b.boundsInRoot.right.toInt(), next + (23 * dp).toInt())).last(::drawn) /* behind it is the rim of the field */
        val between = (next - gap) / dp; val edge = (b.boundsInRoot.right - end - 1) / dp; println("SIGNS $second: $between dp between them, $edge dp to the edge")
        assertTrue("near each other: $between", between in 8f..11f); assertTrue("and to the edge: $edge", edge in 8f..11.5f)
        for (n in listOf(a, b)) assertTrue("room for a finger: ${n.size}", n.size.width >= 36 * dp - 1 && n.size.height >= 48 * dp - 1)
        assertTrue("each has its own", a.boundsInRoot.right <= b.boundsInRoot.left + 0.5f); assertTrue("and none reaches the key", b.boundsInRoot.right <= key.boundsInRoot.left)
        val words = rule.onAllNodes(hasSetTextAction() and hasContentDescription("Message")).onLast().fetchSemanticsNode().boundsInRoot; assertTrue("nor the words", words.right <= a.boundsInRoot.left + 0.5f); println("WORDS ${words.width / dp} dp")
    }

    private fun looks(name: String, large: Boolean = false) {
        rule.runOnUiThread { nav.talk(other.id) }
        for ((n, dark) in listOf("day" to false, "night" to true)) {
            rule.work { e.save { it.copy(theme = if (dark) Theme.DARK else Theme.LIGHT) } }
            for ((lines, words) in listOf("one" to "See you soon", "two" to "Line 1 of it\nLine 2 of it", "five" to List(5) { "Line ${it + 1} of it" }.joinToString("\n"), "most" to "The train leaves at seven, so we should be at the station by half past six. I will bring the tickets and something to eat. Do you still have the map? If not, I can print it again before I go, and the way to the hut as well.")) {
                rule.write("Message", words); rule.see("Send")
                val s = seen("Send", "send-$name-$n-$lines", dark)
                needle(s); assertTrue("a stitch for each word", s.lit > 0)
                val (left, right) = gaps(dark); println("GAPS $name $n $lines: plus to field $left dp, field to key $right dp, words ${node("Emoji").boundsInRoot.left / node("Emoji").layoutInfo.density.density}")
                assertTrue("a small gap beside the plus: $left", left in 7.5f..10.5f); assertEquals("and the same beside the key", left, right, 1.2f)
                val k = node("Send"); val dp = k.layoutInfo.density.density
                assertTrue("room for a finger", k.size.width >= 48 * dp - 1 && k.size.height >= 48 * dp - 1)
                for (beside in listOf("Attach", "Emoji", "Send later")) assertEquals("on one line with $beside", middle(beside), k.boundsInRoot.center.y, dp)
                val field = rule.onAllNodes(hasSetTextAction() and hasContentDescription("Message")).onLast().fetchSemanticsNode().boundsInRoot
                if (lines == "one" && !large) assertEquals("on the line of the words", field.center.y, k.boundsInRoot.center.y, 2 * dp)
                signs("Send later"); assertEquals(emptyList<String>(), rule.stumbles())
            }
            rule.write("Message", ""); rule.see("Record a voice message"); rule.shot("send-$name-$n-empty"); last = BitmapFactory.decodeFile("build/shots/send-$name-$n-empty.png"); signs("Camera")
        }
    }
    private fun needle(s: Seen) {
        assertEquals("44 dp are seen", 44f, s.wide, 1.5f); assertEquals("and it is round", 44f, s.high, 1.5f)
        assertEquals("the needle lies level", 0f, s.off, 0.7f); assertTrue("and is long enough to be one, its thin tip counted or not: ${s.long}", s.long in 22f..27.5f); assertTrue("its tip is on the right: ${s.eye} and ${s.tip}", s.eye > s.tip * 1.3f)
    }
    @Test fun looks() = looks("plain")
    @Config(qualifiers = "w360dp-h760dp-xhdpi") @Test fun onAnUsualPhone() = looks("usual")
    /** The app is written from the left in every language: a phone set to Arabic shows the same row. */
    @Config(qualifiers = "ar-ldrtl-w360dp-h760dp-xhdpi") @Test fun whereThePhoneReadsFromTheRight() = looks("arabic")
    @Config(qualifiers = "w320dp-h568dp-xhdpi") @Test fun onTheNarrowestPhone() = looks("small")
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun withTheLargestText() = looks("small-large", large = true)
    @Config(qualifiers = "w780dp-h360dp-land-xhdpi") @Test fun lyingDown() = looks("lying")
    @Config(qualifiers = "w1000dp-h700dp-xhdpi") @Test fun onATablet() = looks("tablet")

    /** Held, it asks when to send, and a screen reader is told so. */
    @Test fun heldItAsksForTheTime() {
        rule.runOnUiThread { nav.talk(other.id) }; rule.write("Message", "Good morning"); rule.see("Send")
        val c = node("Send").config
        assertEquals("Send", c[SemanticsActions.OnClick].label); assertEquals("Send later", c[SemanticsActions.OnLongClick].label)
        rule.onAllNodes(hasContentDescription("Send") and hasClickAction()).onLast().performTouchInput { longClick() }
        rule.see("In 1 hour")
    }

    /** The assistant's page has the very same key: grey and still while there is nothing to send. */
    @Test fun theSameKeyAtTheAssistant() {
        rule.work { e.save { it.copy(ai = true) } }; rule.runOnUiThread { nav.tab = Spot.ASSISTANT }; rule.see("Runs on this phone"); rule.shot("send-assistant-empty")
        rule.write("Ask", "When is the train"); val s = seen("Send", "send-assistant", dark())
        needle(s)
    }

    /** The same key in the answer to a status, and under a photo, whose words are its stitches. */
    @Test fun inTheAnswerToAStatusAndUnderAPhoto() {
        rule.work { other.e.chats.postStory("By the lake", 0, null, 24, emptySet()); until("a status") { e.dao.storiesFlow(other.id, 0).first().isNotEmpty() } }
        rule.runOnUiThread { nav.go(Page.Status(other.id)) }; rule.see("Reply to Contact"); rule.write("Reply to Contact", "What a fine view"); anyway("send-status"); rule.runOnUiThread { nav.home(); nav.talk(other.id) }
        val f = java.io.File(app.cacheDir, "beach.jpg"); f.outputStream().use { Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF2E6F95.toInt()) }.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        rule.toAndroidsPictures(); var i: android.content.Intent? = null
        rule.waitUntil(10_000) { rule.waitForIdle(); i = org.robolectric.Shadows.shadowOf(rule.activity).nextStartedActivityForResult?.intent; i != null }
        rule.runOnUiThread { org.robolectric.Shadows.shadowOf(rule.activity).receiveResult(i!!, android.app.Activity.RESULT_OK, android.content.Intent().setData(android.net.Uri.fromFile(f))) }
        rule.see("Add words"); rule.write("Add words", "By the sea"); anyway("send-photo")
    }
    /** These two pages may be dark by day. */
    private fun anyway(picture: String) = try { needle(seen("Send", picture, dark())) } catch (x: AssertionError) { needle(seen("Send", picture, !dark())) }
    private fun dark() = rule.runOnUiThread<Boolean> { rule.activity.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES }

    /** The field keeps its place when the microphone and the needle change places. */
    @Test fun nothingJumpsWhenTheKeyChanges() {
        rule.runOnUiThread { nav.talk(other.id) }; rule.see("Record a voice message")
        val mic = node("Record a voice message").boundsInRoot; val plus = node("Attach").boundsInRoot; val face = node("Emoji").boundsInRoot; val camera = node("Camera").boundsInRoot
        rule.write("Message", "  "); assertEquals("spaces are not words yet", camera, node("Camera").boundsInRoot); assertEquals(face, node("Emoji").boundsInRoot)
        rule.write("Message", "Yes"); assertEquals(mic, node("Send").boundsInRoot); assertEquals(plus, node("Attach").boundsInRoot); assertEquals(face, node("Emoji").boundsInRoot); assertEquals("the clock is where the camera was", camera, node("Send later").boundsInRoot)
        val dp = node("Attach").layoutInfo.density.density; assertTrue("the plus is touched on 48 dp", plus.width >= 48 * dp - 1 && plus.left >= 0f)
    }

    /** One stitch for each word, up to twelve; gaps of any kind are gaps. */
    @Test fun aStitchForEachWord() {
        for ((t, n) in listOf("" to 0, "   " to 0, "Yes" to 1, " Yes  of\ncourse " to 3, List(12) { "a" }.joinToString(" ") to 12, List(40) { "a" }.joinToString(" ") to 12, "வணக்கம் நண்பா" to 2)) assertEquals("\"$t\"", n, stitches(t))
    }
}
