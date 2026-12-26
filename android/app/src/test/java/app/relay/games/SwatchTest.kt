package app.relay.games

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** What stays the same is sewn once into a picture and then only moved: the figures of a score, "+3", and everything else that is a [Swatch]. */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
class SwatchTest {
    private fun shown(draw: DrawScope.() -> Unit): IntArray {
        val to = ImageBitmap(120, 100)
        CanvasDrawScope().draw(Density(2f), LayoutDirection.Ltr, Canvas(to), Size(120f, 100f)) { translate(60f, 50f) { draw() } }
        return IntArray(120 * 100).also { to.asAndroidBitmap().getPixels(it, 0, 120, 0, 0, 120, 100) }
    }
    private fun box(wide: Float) = Path().apply { addRect(Rect(-wide / 2, -10f, wide / 2, 10f)) }

    @Test fun itIsSewnOnce() {
        var sewn = 0; val s = Swatch(Rect(-20f, -10f, 20f, 10f)) { sewn++; drawRect(Color.Red, Offset(-20f, -10f), Size(40f, 20f)) }
        val first = shown { lay(s) }; assertTrue(first.any { it != 0 })
        repeat(5) { assertTrue(first.contentEquals(shown { lay(s) })) }
        shown { lay(s, 0.5f); lay(s, ink = ColorFilter.tint(Color.Blue)); lay(s, part = Rect(-5f, -5f, 5f, 5f)) }
        assertEquals("sewn anew", 1, sewn)
    }
    @Test fun nothingIsSewnBeforeItIsSeen() { var sewn = 0; val s = Swatch(Rect(0f, 0f, 9f, 9f)) { sewn++ }; shown { lay(s, 0f) }; assertEquals(0, sewn) }
    @Test fun onlyThePartThatIsAskedForIsShown() {
        val s = Swatch(Rect(-20f, -10f, 20f, 10f)) { drawRect(Color.Red, Offset(-20f, -10f), Size(40f, 20f)) }
        val part = shown { lay(s, part = Rect(0f, -100f, 100f, 100f)) }
        assertEquals("the half on the right", 20 * 20, part.count { it != 0 }); assertTrue(part.indices.filter { part[it] != 0 }.all { it % 120 >= 60 })
        assertTrue("two halves make the whole", shown { lay(s) }.contentEquals(shown { lay(s, part = Rect(-99f, -99f, 3f, 99f)); lay(s, part = Rect(3f, -99f, 99f, 99f)) }))
        assertTrue("nothing of it lies there", shown { lay(s, part = Rect(30f, 0f, 50f, 9f)) }.all { it == 0 })
    }
    /** A soft light may be a smaller picture, and fills its place all the same. */
    @Test fun aSmallPictureFillsItsPlace() { val s = Swatch(Rect(-20f, -10f, 20f, 10f), 0.25f) { drawRect(Color.Red, Offset(-20f, -10f), Size(40f, 20f)) }; assertEquals(40 * 20, shown { lay(s) }.count { it != 0 }) }

    @Test fun theFiguresAreSewnOnce() {
        val shapes = (0..9).map { box(4f + it) }; val d = Digits(shapes, box(3f), 20f)
        val first = shown { counter(47f, d, 20f, Color.Red) }; assertTrue(first.any { it != 0 })
        shapes.forEach { it.rewind() } // whoever works them out anew has nothing left to draw
        assertTrue(first.contentEquals(shown { counter(47f, d, 20f, Color.Red) }))
        val blue = shown { counter(47f, d, 20f, Color.Blue) }; assertEquals("the same figures in another dye", first.count { it != 0 }, blue.count { it != 0 }); assertTrue(!first.contentEquals(blue))
    }
    /** The rule by which the great moments are watched finds what is made anew, and leaves alone what is sewn when it is first seen. */
    @Test fun whatIsMadeForEachFrameIsFound() {
        fun picture() = android.graphics.Bitmap.createBitmap(30, 30, android.graphics.Bitmap.Config.ARGB_8888)
        fun frame(vararg p: android.graphics.Bitmap) = app.relay.Watcher(9, 9).also { w -> p.forEach { w.pictures[it] = "Burn.kt:1" } }
        val a = picture(); val b = picture(); val c = picture(); val same = List(6) { frame(a) }
        assertEquals("it stays", emptySet<String>(), app.relay.Watcher.madeAnew(frame(a), frame(a), same))
        assertEquals("two figures counted past", emptySet<String>(), app.relay.Watcher.madeAnew(frame(a), frame(a), listOf(frame(a), frame(b), frame(c), frame(c), frame(a), frame(b))))
        assertEquals("one for each frame", setOf("Burn.kt:1 a new picture in each frame"), app.relay.Watcher.madeAnew(frame(a), frame(a), List(6) { frame(picture()) }))
        assertEquals("one for the same moment", setOf("Burn.kt:1 a new picture of 30 by 30 for the same moment"), app.relay.Watcher.madeAnew(frame(a), frame(b), same))
    }
    @Test fun whatIsAddedIsSewnOnce() {
        val p = box(16f); val s = gainCut(p, Color.Red, Color.White, 10f)
        val first = shown { lifted(s, Offset.Zero, 0.3f, true, 10f) }; assertTrue(first.any { it != 0 }); p.rewind()
        assertTrue(first.contentEquals(shown { lifted(s, Offset.Zero, 0.3f, true, 10f) }))
    }
}
