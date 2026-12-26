package app.relay.games

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** The great letters are sewn once and then only moved: worked out anew in each frame they stopped a whole phone at the end of a game. */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
class SewnTest {
    private fun box(by: Float) = Path().apply { addRect(Rect(-30f - by, -20f - by, 30f + by, 20f + by)) }
    private fun cut() = Cut(box(0f), box(4f), box(-6f), box(-6f), Stroke(2f), Stroke(1f))
    private fun shown(cut: Cut, color: Color): List<Int> {
        val to = ImageBitmap(120, 100)
        CanvasDrawScope().draw(Density(2f), LayoutDirection.Ltr, Canvas(to), Size(120f, 100f)) { translate(60f, 50f) { cutCloth(cut, SolidColor(color), color) } }
        val b = to.asAndroidBitmap(); return IntArray(120 * 100).also { b.getPixels(it, 0, 120, 0, 0, 120, 100) }.toList()
    }

    @Test fun aSewnWordIsWorkedOutOnce() {
        val c = cut(); val first = shown(c, Color.Red)
        assertTrue("nothing is drawn", first.any { it != 0 })
        for (p in listOf(c.face, c.border, c.hem, c.stitches)) p.rewind() // whoever works it out anew has nothing left to draw
        assertEquals(first, shown(c, Color.Red))
    }

    @Test fun anotherColourIsSewnAnew() { val c = cut(); val red = shown(c, Color.Red); assertTrue(red != shown(c, Color.Blue)) }

    @Test fun nothingToSewDrawsNothing() = assertTrue(shown(Cut(Path(), Path(), Path(), Path(), Stroke(2f), Stroke(1f)), Color.Red).all { it == 0 })

    /** The shadow falls down and to the right of the cloth: it must not be cut off with the picture. */
    @Test fun theShadowIsWhole() {
        val dark = shown(cut(), Color.Red); val foot = (50 + 24 + 6) * 120 + 60 // under the border, 3.4 stitches of 2 further down at most
        assertTrue("no shadow under the cloth", dark[foot] ushr 24 in 1..254)
    }
}
