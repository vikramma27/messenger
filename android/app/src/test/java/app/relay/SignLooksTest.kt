package app.relay

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import app.relay.games.Emblem
import app.relay.games.gameKinds
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** The small sign of each game, as it stands on the Play page, measured in the picture. Pictures in build/shots/signs. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w384dp-h832dp-xhdpi")
class SignLooksTest {
    @get:Rule val rule = createComposeRule()

    private var kind by mutableStateOf("words")
    private val edge = 40; private val side = 100 // dp: the sign has free room on every side
    private val white = 0xFFFFFFFF.toInt(); private val blue = 0xFF0000FF.toInt()

    private fun picture(k: String): Bitmap {
        kind = k; rule.waitForIdle()
        val f = File("build/shots/signs/$k.png"); captureScreenRoboImage(f.path)
        return BitmapFactory.decodeFile(f.path)
    }

    private fun show() = rule.setContent { Box(Modifier.fillMaxSize().background(Color.Blue).padding(edge.dp)) { Emblem(kind, side.dp, Color.White, Color.Blue) } }

    /** What is drawn outside its own square is cut off somewhere, or stands on the name beside it. */
    @Test fun everySignKeepsToItsSquareAndStandsInTheMiddle() {
        show()
        val bad = ArrayList<String>()
        for (k in gameKinds) {
            val b = picture(k); val px = b.width / 384f
            val marks = ArrayList<IntArray>()
            for (y in 0 until (180 * px).toInt()) for (x in 0 until (180 * px).toInt()) if (b.getPixel(x, y) != blue) marks += intArrayOf(x, y)
            assertTrue("$k is drawn", marks.size > 500)
            val left = marks.minOf { it[0] } / px - edge; val right = edge + side - (marks.maxOf { it[0] } + 1) / px
            val top = marks.minOf { it[1] } / px - edge; val low = edge + side - (marks.maxOf { it[1] } + 1) / px
            if (minOf(left, right, top, low) < -0.6f) bad += "$k leaves its square: $left left, $top above, $right right, $low below"
            if (kotlin.math.abs(left - right) > 2f) bad += "$k stands beside the middle: $left dp free on the left, $right on the right"
        }
        assertEquals("", bad.joinToString("\n"))
    }

    /** Three cards of a hand: the lines of the two behind went right through the one in front, and tangled there. */
    @Test fun theCardsOfShadesCoverEachOther() {
        show()
        val b = picture("vannam"); val px = b.width / 384f
        // Across the front card, above and below its own sign: one even colour between its two edges.
        for (h in listOf(0.26f, 0.58f, 0.64f)) {
            val y = ((edge + side * h) * px).toInt()
            val seen = ((edge + side * 0.37f) * px).toInt().rangeTo(((edge + side * 0.63f) * px).toInt()).map { b.getPixel(it, y) }.toSet()
            assertEquals("colours across the front card at $h: ${seen.map { Integer.toHexString(it) }}", 1, seen.size)
            assertTrue("it is the card, not its line", seen.single() != white)
        }
        // The cards behind end before the front one, with room between them.
        val y = ((edge + side * 0.45f) * px).toInt()
        for (x in listOf(0.28f, 0.72f)) assertEquals("room beside the front card", blue, b.getPixel(((edge + side * x) * px).toInt(), y))
    }
}
