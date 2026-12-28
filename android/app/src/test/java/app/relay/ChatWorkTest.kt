package app.relay

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderNode
import android.provider.Settings.Global
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.relay.ui.AppTheme
import app.relay.ui.Burning
import app.relay.ui.Fabric
import app.relay.ui.FirstKnot
import app.relay.ui.Flyby
import app.relay.ui.Lamp
import app.relay.ui.Lasso
import app.relay.ui.Garland
import app.relay.ui.LocalTheatre
import app.relay.ui.Pinning
import app.relay.ui.Reweave
import app.relay.ui.Stagecloth
import app.relay.ui.Theatre
import app.relay.ui.fabric
import app.relay.ui.feel
import app.relay.ui.rememberFabric
import app.relay.ui.row
import app.relay.ui.unpick
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * What the stage gives the canvas anew in each frame of a movement. Nothing complicated may be among it: letters, long or joined outlines, dashed lines,
 * soft shadows and layers as large as the page are worked out once, into a picture, and only that picture is moved.
 */
@RunWith(RobolectricTestRunner::class)
class ChatWorkTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val screen = Screen()
    @org.junit.After fun off() = screen.close()
    private lateinit var s: Theatre; private lateinit var f: Fabric
    @Before fun moves() { Global.putFloat(ApplicationProvider.getApplicationContext<BenchApp>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f) }

    /** One frame: what is new in it. */
    private class Work { var letters = 0; var outlines = 0; var points = 0; var dashed = 0; var soft = 0; var layers = 0; var pictures = 0; var calls = 0
        val heavy get() = letters + outlines + dashed + soft + layers
        override fun toString() = "letters $letters, long outlines $outlines (of $points points), dashed $dashed, soft $soft, layers $layers, new pictures $pictures, calls $calls" }

    /** Takes everything as a phone's canvas would, draws nothing and keeps the count. */
    private class Tally(private val wide: Int, private val high: Int) : android.graphics.Canvas(Bitmap.createBitmap(wide, high, Bitmap.Config.ALPHA_8)) {
        var now = Work(); private val known = HashMap<Path, Int>(); private val seen = HashSet<Any>()
        private var made = app.relay.ui.flatsMade
        fun frame() = now.also { it.pictures += app.relay.ui.flatsMade - made; made = app.relay.ui.flatsMade; now = Work() }
        override fun isHardwareAccelerated() = true
        private fun pen(p: Paint) { now.calls++; if (p.pathEffect != null) now.dashed++; if (p.maskFilter != null) now.soft++ }
        /** An outline that was there in the last frame just as it is now has cost its work already. */
        private fun outline(p: Path) { val a = p.approximate(1f); val h = a.contentHashCode(); if (known.put(p, h) != h) { now.points += a.size / 3; if (a.size / 3 > LONG) now.outlines++ } }
        private fun picture(x: Any) { now.calls++; if (x !is Bitmap && seen.add(x)) now.pictures++ }
        override fun drawPath(path: Path, paint: Paint) { pen(paint); outline(path) }
        override fun clipPath(path: Path): Boolean { outline(path); return true }
        override fun clipPath(path: Path, op: android.graphics.Region.Op): Boolean { outline(path); return true }
        override fun clipOutPath(path: Path): Boolean { outline(path); return true }
        override fun drawLine(a: Float, b: Float, c: Float, d: Float, paint: Paint) = pen(paint)
        override fun drawLines(pts: FloatArray, paint: Paint) = pen(paint)
        override fun drawLines(pts: FloatArray, offset: Int, count: Int, paint: Paint) = pen(paint)
        override fun drawCircle(x: Float, y: Float, r: Float, paint: Paint) = pen(paint)
        override fun drawOval(l: Float, t: Float, r: Float, b: Float, paint: Paint) = pen(paint)
        override fun drawOval(o: RectF, paint: Paint) = pen(paint)
        override fun drawArc(l: Float, t: Float, r: Float, b: Float, a: Float, w: Float, c: Boolean, paint: Paint) = pen(paint)
        override fun drawRect(l: Float, t: Float, r: Float, b: Float, paint: Paint) = pen(paint)
        override fun drawRect(r: RectF, paint: Paint) = pen(paint)
        override fun drawRect(r: Rect, paint: Paint) = pen(paint)
        override fun drawRoundRect(l: Float, t: Float, r: Float, b: Float, x: Float, y: Float, paint: Paint) = pen(paint)
        override fun drawRoundRect(r: RectF, x: Float, y: Float, paint: Paint) = pen(paint)
        override fun drawText(t: String, x: Float, y: Float, paint: Paint) { now.letters++ }
        override fun drawText(t: String, a: Int, b: Int, x: Float, y: Float, paint: Paint) { now.letters++ }
        override fun drawText(t: CharSequence, a: Int, b: Int, x: Float, y: Float, paint: Paint) { now.letters++ }
        override fun drawText(t: CharArray, a: Int, n: Int, x: Float, y: Float, paint: Paint) { now.letters++ }
        override fun drawTextRun(t: CharArray, a: Int, n: Int, c: Int, m: Int, x: Float, y: Float, rtl: Boolean, paint: Paint) { now.letters++ }
        override fun drawTextRun(t: CharSequence, a: Int, b: Int, c: Int, d: Int, x: Float, y: Float, rtl: Boolean, paint: Paint) { now.letters++ }
        override fun drawTextRun(t: android.graphics.text.MeasuredText, a: Int, b: Int, c: Int, d: Int, x: Float, y: Float, rtl: Boolean, paint: Paint) { now.letters++ }
        override fun drawBitmap(b: Bitmap, x: Float, y: Float, paint: Paint?) = picture(b)
        override fun drawBitmap(b: Bitmap, m: Matrix, paint: Paint?) = picture(b)
        override fun drawBitmap(b: Bitmap, from: Rect?, to: Rect, paint: Paint?) = picture(b)
        override fun drawBitmap(b: Bitmap, from: Rect?, to: RectF, paint: Paint?) = picture(b)
        override fun drawBitmapMesh(b: Bitmap, w: Int, h: Int, v: FloatArray, vo: Int, c: IntArray?, co: Int, paint: Paint?) = picture(b)
        override fun drawRenderNode(n: RenderNode) = picture(n.uniqueId)
        private fun layer(w: Float, h: Float): Int { if (w * h > wide * high / 4f) now.layers++; return save() }
        override fun saveLayer(l: Float, t: Float, r: Float, b: Float, paint: Paint?) = layer(r - l, b - t)
        override fun saveLayer(o: RectF?, paint: Paint?) = layer(o?.width() ?: wide.toFloat(), o?.height() ?: high.toFloat())
        override fun saveLayerAlpha(l: Float, t: Float, r: Float, b: Float, alpha: Int) = layer(r - l, b - t)
        override fun saveLayerAlpha(o: RectF?, alpha: Int) = layer(o?.width() ?: wide.toFloat(), o?.height() ?: high.toFloat())
        private companion object { /** A round corner, a thread in a bow or a heart is less; curled yarn, or all bubbles of the page in one, is more. */ const val LONG = 90 }
    }

    private fun page() {
        rule.mainClock.autoAdvance = false
        rule.setContent { AppTheme {
            val context = LocalGraphicsContext.current; val stage = remember { Theatre(context) }; s = stage
            CompositionLocalProvider(LocalTheatre provides stage) { Box(Modifier.fillMaxSize().background(Color.White)) {
                Column(Modifier.fillMaxSize().padding(bottom = 80.dp).onPlaced { stage.list = it }) {
                    for (i in 0..6) { val c = rememberFabric("m$i"); if (i == 4) f = c
                        Box(Modifier.row(c).fillMaxWidth().padding(8.dp)) { Box(Modifier.align(if (i % 2 == 0) Alignment.CenterEnd else Alignment.CenterStart).size(260.dp, if (i == 4) 150.dp else 60.dp).fabric(c).background(Color(0xFF2B2A28))) { BasicText("Number $i, and a few words more") } } }
                }
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(56.dp).padding(end = 60.dp).onPlaced { stage.field = it })
                Box(Modifier.align(Alignment.BottomEnd).size(56.dp).onPlaced { stage.button = it })
                Stagecloth(stage)
            } }
        } }
        // the bubbles must have been drawn: an act takes the picture that was seen last
        rule.waitForIdle(); repeat(3) { rule.mainClock.advanceTimeByFrame(); rule.waitForIdle(); screen.draw(rule.activity) }
        assertTrue("the bubbles are drawn", f.size.width > 100)
    }
    /** Plays it to its end and holds every frame against the rule. The first two may make the pictures. */
    private fun light(name: String, most: Int = 100, play: Theatre.() -> Unit) {
        page(); val root = s.page!!.size; val t = Tally(root.width, root.height); rule.runOnUiThread { s.play() } // what is made at the touch counts for the first frame
        val all = ArrayList<Work>(); val density = ApplicationProvider.getApplicationContext<BenchApp>().resources.displayMetrics.density
        for (k in 0 until most) {
            rule.mainClock.advanceTimeByFrame(); rule.waitForIdle(); screen.draw(rule.activity)
            if (k > 2 && !s.busy) break
            rule.runOnUiThread { CanvasDrawScope().draw(Density(density), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(t), Size(root.width.toFloat(), root.height.toFloat())) { s.draw(this) } }
            all += t.frame()
        }
        val late = all.drop(2); val worst = late.withIndex().maxBy { it.value.heavy * 1_000 + it.value.points }
        println("WORK $name: ${all.size} frames; the first: ${all.first()}; the worst after it (${worst.index + 2}): ${worst.value}; pictures made later: ${late.sumOf { it.pictures }}")
        assertTrue("$name lasts long enough to be looked at", all.size > 5)
        assertTrue("$name gives the canvas something complicated anew in ${late.count { it.heavy > 0 }} of ${late.size} frames, such as frame ${worst.index + 2}: ${worst.value}", worst.value.heavy == 0)
        assertTrue("$name makes its pictures at its beginning, not on the way: ${all.map { it.pictures }}", late.sumOf { it.pictures } <= 1)
    }

    @Test fun wordsThatFly() = light("sending") { thrown("Then I bring the big one, and the lamp for the evening, and a rope as long as the garden") }
    @Test fun aMessageThatFliesFromTheButton() = light("sending a picture") { land(f) }
    @Test fun wordsThatBecomeAMessage() = light("sending, with the message") { thrown("Then I bring the big one"); land(f) }
    @Test fun aClothThatComesApart() = light("taking back") { unpick(f, stays = true) }
    @Test fun aClothOfWhichNothingStays() = light("deleting for me") { unpick(f, stays = false) }
    @Test fun changedWords() = light("changing") { play(Reweave(f.take(), corner(f.place)!!, f.size, true, f)) }
    @Test fun aPin() = light("pinning") { play(Pinning(f, true)) }
    @Test fun aMessageThatBurns() = light("burning") { play(Burning(f, true)) }
    @Test fun daysThatFlyPast() = light("days") { play(Flyby((1..9).map { "Monday, $it December" }, true)) }
    @Test fun theLamp() = light("the lamp") { play(Lamp(f)) }
    @Test fun aThreadThatWeaves() { var v = 0f; light("weaving") { play(Lasso(f, Color.Red, 20f) { v += 0.02f; v }) } }
    @Test fun theFirstKnot() = light("the first knot") { play(FirstKnot(Color.Blue)) }
    @Test fun hearts() = light("hearts") { feel("\u2764\uFE0F", f, true) }
    @Test fun aLaughingMouth() = light("laughing") { feel("\uD83D\uDE02", f, true) }
    @Test fun aThumb() = light("the thumb") { feel("\uD83D\uDC4D", f, true) }
    @Test fun wonder() = light("wonder") { feel("\uD83D\uDE2E", f, true) }
    @Test fun tears() = light("tears") { feel("\uD83D\uDE22", f, true) }
    @Test fun thanks() = light("thanks") { feel("\uD83D\uDE4F", f, true) }
    @Test fun manyTogether() = light("many together", most = 200) { play(Garland(List(9) { listOf("\u2764\uFE0F", "\uD83D\uDE02", "\uD83D\uDC4D", "\uD83C\uDF89")[it % 4] to f.takeIf { _ -> it % 2 == 0 } })) }
    @Test fun anyOther() = light("any other") { feel("\uD83C\uDF89", f, true) }
}
