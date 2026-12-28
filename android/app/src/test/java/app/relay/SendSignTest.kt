package app.relay

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.ui.Day
import app.relay.ui.Night
import app.relay.ui.Spot
import app.relay.ui.threadArrow
import java.io.File
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The key that sends: as large as the signs beside it, upright, on the line of the field, and the same wherever something is sent. */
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

    /** What is seen of the key: how wide and how high the cloth is in dp, and how far its arrow leans to one side. */
    private class Seen(val wide: Float, val high: Float, val lean: Float)
    private fun seen(name: String, picture: String, dark: Boolean): Seen {
        rule.shot(picture)
        val b = BitmapFactory.decodeFile("build/shots/$picture.png"); val n = node(name); val r = n.boundsInRoot; val dp = n.layoutInfo.density.density
        val c = if (dark) Night else Day
        fun near(p: Int, q: androidx.compose.ui.graphics.Color) = abs((p shr 16 and 255) - q.red * 255) + abs((p shr 8 and 255) - q.green * 255) + abs((p and 255) - q.blue * 255) < 24
        val cloth = ArrayList<Pair<Int, Int>>(); val mark = ArrayList<Int>()
        for (y in r.top.toInt() until minOf(r.bottom.toInt(), b.height)) for (x in r.left.toInt() until minOf(r.right.toInt(), b.width)) {
            val p = b.getPixel(x, y); if (near(p, c.ink)) cloth += x to y
            val dx = x - r.center.x; val dy = y - r.center.y; if (dx * dx + dy * dy < 14 * 14 * dp * dp && near(p, c.onInk)) mark += x
        }
        assertTrue("the cloth is there", cloth.isNotEmpty()); assertTrue("the arrow is there", mark.isNotEmpty())
        return Seen((cloth.maxOf { it.first } - cloth.minOf { it.first } + 1) / dp, (cloth.maxOf { it.second } - cloth.minOf { it.second } + 1) / dp, ((mark.average() + 0.5 - r.center.x) / dp).toFloat())
    }

    private fun looks(name: String, large: Boolean = false) {
        rule.runOnUiThread { nav.talk(other.id) }
        for ((n, dark) in listOf("day" to false, "night" to true)) {
            rule.work { e.save { it.copy(theme = if (dark) Theme.DARK else Theme.LIGHT) } }
            for ((lines, words) in listOf("one" to "See you at seven", "five" to List(5) { "Line ${it + 1} of it" }.joinToString("\n"))) {
                rule.write("Message", words); rule.see("Send")
                val s = seen("Send", "send-$name-$n-$lines", dark)
                assertEquals("as wide as its neighbours look", 40f, s.wide, 1.5f); assertEquals("and as high", 40f, s.high, 1.5f); assertEquals("it does not lean", 0f, s.lean, 0.5f)
                val k = node("Send"); val dp = k.layoutInfo.density.density
                assertTrue("room for a finger", k.size.width >= 48 * dp - 1 && k.size.height >= 48 * dp - 1)
                for (beside in listOf("Attach", "Emoji", "Send later")) assertEquals("on one line with $beside", middle(beside), k.boundsInRoot.center.y, dp)
                val field = rule.onAllNodes(hasSetTextAction() and hasContentDescription("Message")).onLast().fetchSemanticsNode().boundsInRoot
                if (lines == "one" && !large) assertEquals("on the line of the words", field.center.y, k.boundsInRoot.center.y, 2 * dp)
                assertEquals(emptyList<String>(), rule.stumbles())
            }
            rule.write("Message", ""); rule.see("Record a voice message"); rule.shot("send-$name-$n-empty")
        }
    }
    @Test fun looks() = looks("plain")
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
        rule.runOnUiThread { nav.tab = Spot.ASSISTANT }; rule.see("Ask"); rule.shot("send-assistant-empty")
        rule.write("Ask", "When is the train"); val s = seen("Send", "send-assistant", rule.runOnUiThread<Boolean> { rule.activity.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES })
        assertEquals(40f, s.wide, 1.5f); assertEquals(40f, s.high, 1.5f); assertEquals(0f, s.lean, 0.5f)
    }

    /** It is sewn from its end to its head: each moment has more thread than the one before, and nothing of it at the beginning. */
    @Test fun itIsSewnFromItsEndToItsHead() {
        val d = 6f; val side = (40 * d).toInt(); val steps = listOf(0f, 0.15f, 0.3f, 0.5f, 0.7f, 0.85f, 1f)
        val film = Bitmap.createBitmap(side * steps.size, side, Bitmap.Config.ARGB_8888); var before = -1; var top = side
        steps.forEachIndexed { i, k ->
            val im = ImageBitmap(side, side)
            CanvasDrawScope().draw(Density(d), LayoutDirection.Ltr, Canvas(im), Size(side.toFloat(), side.toFloat())) { drawCircle(Day.ink); threadArrow(Offset(side / 2f, side / 2f), k, Day.onInk, Night.dyes[0].solid) }
            val b = im.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false); var sewn = 0; var high = side
            for (y in 0 until side) for (x in 0 until side) { val dx = x - side / 2f; val dy = y - side / 2f; if (dx * dx + dy * dy < 16 * 16 * d * d && b.getPixel(x, y) shr 16 and 255 > 120) { sewn++; high = minOf(high, y) } }
            if (i == 0) assertEquals("nothing yet", 0, sewn)
            assertTrue("more thread at $k", sewn > before); assertTrue("it grows upward at $k", high <= top); before = sewn; top = high
            android.graphics.Canvas(film).drawBitmap(b, (i * side).toFloat(), 0f, null)
        }
        File("build/shots").mkdirs(); File("build/shots/send-sewn.png").outputStream().use { film.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
