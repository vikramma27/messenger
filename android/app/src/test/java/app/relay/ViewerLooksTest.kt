package app.relay

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.provider.Settings.Global
import android.view.Surface
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Theme
import app.relay.ui.AppTheme
import app.relay.ui.Frame
import app.relay.ui.IconBtn
import app.relay.ui.Glow
import app.relay.ui.LocalHaptics
import app.relay.ui.Lightbox
import app.relay.ui.Photo
import app.relay.ui.Playback
import app.relay.ui.Say
import app.relay.ui.Type
import app.relay.ui.VideoStage
import app.relay.ui.Zoom
import app.relay.ui.onePiece
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The light box, the film, the sound room and the PDF book in every state: pictures in build/shots/viewer. Names are roles only. */
@RunWith(RobolectricTestRunner::class)
class ViewerLooksTest {
    @get:Rule val rule = createComposeRule()

    private var dark by mutableStateOf(false)
    private var still by mutableStateOf(true)
    private var shown by mutableStateOf<(@Composable () -> Unit)?>(null)

    /** A pretend player: it never plays sound; its state is what the screen draws. */
    class FakePlayback(len: Long = 95_000L, at: Long = 31_000L, playing: Boolean = false, w: Float = 16f / 9) : Playback() {
        init { ready = true; length = len; this.at = at; this.playing = playing; aspect = w }
        override fun play() { playing = true; ended = false }
        override fun pause() { playing = false }
        override fun seek(to: Long) { at = to.coerceIn(0, length) }
        override fun speed(x: Float) { speed = x }
        override fun loop(on: Boolean) { loop = on }
        override fun mute(on: Boolean) { muted = on }
        override fun surface(s: Surface?) = Unit
        override fun release() = Unit
        fun fail() { failed = true }
        fun end() { ended = true; playing = false; at = length }
    }

    /** A made-up photo: an evening sky over a dark hill, so the room takes warm and deep colours. */
    private fun photo(side: Int, top: Int = 0xFFE9A15A.toInt(), low: Int = 0xFF2C3C5A.toInt(), tall: Boolean = false): Bitmap {
        val w = if (tall) side * 3 / 4 else side; val h = if (tall) side else side * 2 / 3
        val b = Bitmap.createBitmap(w.coerceAtLeast(8), h.coerceAtLeast(8), Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawRect(0f, 0f, b.width.toFloat(), b.height.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, 0f, b.height.toFloat(), top, low, Shader.TileMode.CLAMP) })
        val hill = android.graphics.Path().apply { moveTo(0f, b.height * 0.72f); quadTo(b.width * 0.45f, b.height * 0.52f, b.width.toFloat(), b.height * 0.7f); lineTo(b.width.toFloat(), b.height.toFloat()); lineTo(0f, b.height.toFloat()); close() }
        c.drawPath(hill, Paint().apply { color = 0xFF16202C.toInt(); isAntiAlias = true })
        c.drawCircle(b.width * 0.7f, b.height * 0.38f, b.width * 0.06f, Paint().apply { color = 0xFFFFE3B0.toInt(); isAntiAlias = true })
        return b
    }

    /** A made-up PDF page: a heading and grey lines of text on white. */
    private fun page(side: Int, n: Int): Bitmap {
        val h = side; val w = (side / 1.414f).toInt()
        val b = Bitmap.createBitmap(w.coerceAtLeast(8), h.coerceAtLeast(8), Bitmap.Config.ARGB_8888)
        val c = Canvas(b); c.drawColor(android.graphics.Color.WHITE)
        val p = Paint().apply { color = 0xFF333333.toInt(); isAntiAlias = true }
        c.drawRect(w * 0.1f, h * 0.08f, w * 0.7f, h * 0.11f, p)
        p.color = 0xFFB8B8B8.toInt()
        var y = h * 0.16f
        while (y < h * 0.9f) { c.drawRect(w * 0.1f, y, w * (if ((y * n).toInt() % 7 == 0) 0.6f else 0.9f), y + h * 0.01f, p); y += h * 0.025f }
        return b
    }

    @Composable
    private fun Stage() {
        val body = shown ?: return
        AppTheme(if (dark) Theme.DARK else Theme.LIGHT, 1f, still) { CompositionLocalProvider(LocalHaptics provides false) { body() } }
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.performSemanticsActionCustom(label: String) {
        val a = fetchSemanticsNode().config[SemanticsActions.CustomActions].first { it.label == label }
        rule.runOnIdle { a.action() }
    }

    private fun settle() = repeat(6) { Thread.sleep(60); rule.waitForIdle() }
    private fun shot(name: String) = captureScreenRoboImage("build/shots/viewer/$prefix-$name${if (dark) "-dark" else ""}.png")

    private val warm = listOf(0xFFE9A15A.toInt() to 0xFF2C3C5A.toInt(), 0xFF8FB8D8.toInt() to 0xFF3D6B4A.toInt(), 0xFFD8C6B0.toInt() to 0xFF6B4A3A.toInt(), 0xFF4A6A8A.toInt() to 0xFF1A2430.toInt(), 0xFFE8D0D8.toInt() to 0xFF8A5A6A.toInt())
    private var frame: Frame? = null
    private var prefix = "phone"

    @Composable
    private fun Photos(start: Int = 1, words: String = "") = Lightbox(
        warm.size, start, key = { "p$it" }, onClose = {},
        glow = { i -> Glow.of(photo(64, warm[i].first, warm[i].second)) },
        head = { Say("Contact", Type.titleSmall, color = LocalContentColor.current); Say("Yesterday, 19:42", Type.caption, color = LocalContentColor.current) },
        foot = { if (words.isNotEmpty()) app.relay.ui.PictureWords(words) },
        thumb = { i -> androidx.compose.foundation.Image(photo(80, warm[i].first, warm[i].second).asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop) },
    ) { i, _ -> frame = this; Photo("p$i", { side -> photo(side, warm[i].first, warm[i].second, tall = i == 2) }, this) }

    @Composable
    private fun FilmPage(pb: Playback, sound: Boolean = false) = Lightbox(1, 0, key = { "f" }, onClose = {}, film = { true },
        head = { Say(if (sound) "Evening song.mp3" else "Contact", Type.titleSmall, color = LocalContentColor.current) }) { _, front ->
        frame = this
        VideoStage(pb, front, this, title = if (sound) "Evening song" else "Video", sound = sound, autoplay = false)
    }

    @Composable
    private fun Book() = Lightbox(6, 2, key = { "d$it" }, onClose = {},
        head = { i -> Say("Lease agreement.pdf", Type.titleSmall, color = LocalContentColor.current); Say("Page ${i + 1} of 6", Type.caption, color = LocalContentColor.current) },
        thumb = { i -> androidx.compose.foundation.Image(page(120, i).asImageBitmap(), null, Modifier.fillMaxSize()) }, what = "Pages",
    ) { i, _ -> Box(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 72.dp)) { Photo("d$i", { side -> page(side, i) }, this@Lightbox, label = "Page ${i + 1} of 6") } }


    private fun all(themes: List<Boolean> = listOf(false, true), states: List<Pair<String, @Composable () -> Unit>>, at: String = "phone") {
        prefix = at
        rule.setContent { Stage() }
        for ((name, body) in states) for (d in themes) {
            shown = null; rule.waitForIdle()
            dark = d; shown = body; settle()
            shot(name)
        }
    }

    private fun states(): List<Pair<String, @Composable () -> Unit>> = listOf(
        "photo" to @Composable { Photos() },
        "photo-words" to @Composable { Photos(2, "The view from the top, just before the rain came in.") },
        "film" to @Composable { FilmPage(FakePlayback()) },
        "film-ended" to @Composable { FilmPage(FakePlayback().also { it.end() }) },
        "film-failed" to @Composable { FilmPage(FakePlayback().also { it.fail() }) },
        "film-tall" to @Composable { FilmPage(FakePlayback(w = 9f / 16)) },
        "sound" to @Composable { FilmPage(FakePlayback(len = 214_000, at = 64_000), sound = true) },
        "pdf" to @Composable { Book() },
    )

    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun phone() {
        all(states = states())
        // What a screen reader is offered.
        dark = false; shown = { Photos() }; settle()
        val acts = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)).fetchSemanticsNodes(false).flatMap { n -> n.config[SemanticsActions.CustomActions].map { it.label } }
        println("VIEWER ACTIONS: $acts")
        assertTrue("next and previous are reachable without swiping", acts.containsAll(listOf("Next", "Previous")))
        assertTrue("a picture can be looked at closely without pinching", "Look closer" in acts)
        shown = { FilmPage(FakePlayback()) }; settle()
        val pos = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).fetchSemanticsNodes(false).mapNotNull { it.config.getOrNull(SemanticsProperties.StateDescription) }
        println("FILM POSITION WORDS: $pos")
        assertTrue("the place in the film is said in words", pos.any { it == "00:31 of 01:35" })
    }

    /** A short sound of another app pauses the film and it goes on after it; not when the page was left meanwhile, and not when it was paused by hand. */
    @Test fun aFilmGoesOnAfterAShortSoundOnlyWhileItIsLookedAt() {
        val here = object : androidx.lifecycle.LifecycleOwner { val r = androidx.lifecycle.LifecycleRegistry(this); override val lifecycle get() = r }
        rule.runOnUiThread { here.r.currentState = androidx.lifecycle.Lifecycle.State.RESUMED }
        val pb = FakePlayback(playing = true)
        rule.setContent { Stage() }
        shown = { CompositionLocalProvider(androidx.lifecycle.compose.LocalLifecycleOwner provides here) { FilmPage(pb) } }; settle()
        val sound = org.robolectric.Shadows.shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>().getSystemService(android.media.AudioManager::class.java))
        fun other(change: Int) { rule.runOnUiThread { sound.lastAudioFocusRequest.listener.onAudioFocusChange(change) }; settle() }
        other(android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT); assertEquals(false, pb.playing)
        other(android.media.AudioManager.AUDIOFOCUS_GAIN); assertTrue("on again", pb.playing)
        other(android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        rule.runOnUiThread { here.r.currentState = androidx.lifecycle.Lifecycle.State.CREATED } // the app is left during the call
        other(android.media.AudioManager.AUDIOFOCUS_GAIN); assertEquals("nothing sounds from an app that was left", false, pb.playing)
        rule.runOnUiThread { here.r.currentState = androidx.lifecycle.Lifecycle.State.RESUMED; pb.toggle() }; settle(); assertTrue(pb.playing)
        other(android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT); rule.runOnUiThread { pb.toggle(); pb.toggle() }; settle()
        assertEquals("started and paused by hand meanwhile", false, pb.playing)
        other(android.media.AudioManager.AUDIOFOCUS_GAIN); assertEquals(false, pb.playing)
    }

    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun moments() {
        prefix = "moment"
        rule.setContent { Stage() }
        // Pulled half way down: the picture gets smaller and the room fades.
        dark = false; shown = { Photos() }; settle()
        frame!!.drag(Offset(0f, 520f)); settle(); shot("photo-pulled")
        // Closer: two taps on the sun.
        shown = null; rule.waitForIdle(); shown = { Photos() }; settle()
        rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Photo")), useUnmergedTree = true)[1].performSemanticsActionCustom("Look closer") // [1]: the one in front; its neighbours wait beside it
        settle(); shot("photo-close")
        // Bars hidden: only the picture.
        frame!!.tap(); settle(); shot("photo-bare")
        // A film playing with the controls shown, then a double tap forward.
        val pb = FakePlayback(playing = false)
        shown = null; rule.waitForIdle(); shown = { FilmPage(pb) }; settle()
        rule.mainClock.autoAdvance = false
        rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Video")), useUnmergedTree = true)[0].performSemanticsActionCustom("Forward 10 seconds")
        repeat(6) { rule.mainClock.advanceTimeByFrame() }; rule.waitForIdle(); shot("film-skip")
        rule.mainClock.autoAdvance = true
        assertEquals("ten seconds on", 41_000L, pb.at)
    }

    @Config(qualifiers = "w892dp-h412dp-xhdpi")
    @Test fun landscape() = all(listOf(false, true), states().filter { it.first in setOf("photo", "film", "pdf", "sound") }, "wide")

    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun small() = all(listOf(false), states().filter { it.first in setOf("photo-words", "film", "sound", "pdf") }, "small")

    @Config(qualifiers = "w1280dp-h800dp-mdpi")
    @Test fun tablet() = all(listOf(true), states().filter { it.first in setOf("photo", "film", "pdf") }, "tablet")

    @Config(qualifiers = "w412dp-h892dp-xhdpi", fontScale = 2f)
    @Test fun largeText() = all(listOf(false), states().filter { it.first in setOf("photo-words", "film", "sound", "pdf") }, "large")

    /** With movement on: the page turn half way, the next picture coming over the last one. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun turning() {
        Global.putFloat(ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f)
        still = false; prefix = "moment"
        rule.setContent { Stage() }
        shown = { Photos(1) }; settle()
        rule.mainClock.autoAdvance = false
        rule.onAllNodes(SemanticsMatcher("light box") { n -> n.config.getOrNull(SemanticsActions.CustomActions)?.any { it.label == "Next" } == true }, useUnmergedTree = true)[0].performSemanticsActionCustom("Next")
        for (t in listOf(80L, 160L, 600L)) { rule.mainClock.advanceTimeBy(if (t == 80L) 80 else t - 80); rule.waitForIdle(); shot("turn-${t}ms") }
        rule.mainClock.autoAdvance = true
    }

    // ---- a page taller than the screen

    /** A page of a screen: numbered lines on an even ground, a green strip at its very top and a blue one at its very end. */
    private fun sheet(w: Int, h: Int) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
        val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 34f; color = 0xFF1E1E1E.toInt() }
        c.drawColor(0xFFFAF7F0.toInt())
        for ((i, y) in (80 until h - 30 step 60).withIndex()) for (x in 40 until w step 1080) c.drawText("${i + 1}. The boat leaves at half past seven, bring a coat, and the keys", x.toFloat(), y.toFloat(), p)
        p.color = STRIP_TOP; c.drawRect(0f, 0f, w.toFloat(), 24f, p); p.color = STRIP_LOW; c.drawRect(0f, h - 24f, w.toFloat(), h.toFloat(), p)
    }

    @Composable
    private fun Pages(start: Int) {
        val all = androidx.compose.runtime.remember { listOf(photo(900), sheet(1080, 2340), sheet(1080, 9000)) }
        Lightbox(
            all.size, start, key = { "s$it" }, onClose = {}, glow = { i -> Glow.of(all[i]) },
            head = { Say("Contact", Type.titleSmall, color = LocalContentColor.current); Say("Today, 21:43", Type.caption, color = LocalContentColor.current) },
            tools = { IconBtn(R.drawable.ic_forward, "Forward", tint = LocalContentColor.current) {}; IconBtn(R.drawable.ic_more_vert, "More", tint = LocalContentColor.current) {} },
            thumb = { i -> androidx.compose.foundation.Image(all[i].asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop) },
        ) { i, _ -> if (i == start) frame = this; Photo("s$i", { all[i] }, this) }
    }
    private fun seen(name: String): Bitmap { shot(name); return android.graphics.BitmapFactory.decodeFile("build/shots/viewer/$prefix-$name${if (dark) "-dark" else ""}.png") }
    private fun apart(a: Int, b: Int) = listOf(16, 8, 0).maxOf { kotlin.math.abs((a shr it and 255) - (b shr it and 255)) }
    /** How uneven the ground is in a part of the picture: the largest step within one row, in shades of 255. */
    private fun uneven(b: Bitmap, x: IntRange, y: IntRange) = y.maxOf { r -> x.maxOf { apart(b.getPixel(it, r), b.getPixel(x.first, r)) } }

    /** Seen on a phone: the name and the day lay on the writing of the page, and nobody could read either. */
    private fun pages(at: String) {
        prefix = at; rule.setContent { Stage() }; val wrong = ArrayList<String>()
        for (d in listOf(false, true)) {
            shown = null; rule.waitForIdle(); dark = d; shown = { Pages(1) }; settle()
            val dp = rule.density.density; val bar = with(rule.density) { rule.onNodeWithContentDescription("Back").getUnclippedBoundsInRoot().bottom.toPx() }.toInt(); val say = if (d) "$at, night" else "$at, day"
            var b = seen("page"); val w = b.width; val h = b.height
            val first = (0 until h).firstOrNull { apart(b.getPixel(w / 2, it), STRIP_TOP) < 40 } ?: -1
            if (first < bar) wrong += "$say: the page begins at $first, and the bar ends at $bar"
            val last = (h - 1 downTo 0).firstOrNull { apart(b.getPixel(w / 2, it), STRIP_LOW) < 40 } ?: h; val thread = h - (66 * dp).toInt()
            if (last > thread) wrong += "$say: the page ends at $last, and the thread is at $thread"
            rule.onRoot().performTouchInput { doubleClick(Offset(w / 2f, h * 0.5f)) }; settle()
            rule.onRoot().performTouchInput { swipe(Offset(w / 2f, h * 0.6f), Offset(w / 2f, h * 0.6f - 70 * dp), 400) }; settle()
            b = seen("page-read")
            // between the words and the signs of the bar, and beside the small pictures
            uneven(b, w * 55 / 100..w * 70 / 100, (4 * dp).toInt() until bar).let { if (it > 6) wrong += "$say: the writing is seen through the bar, $it shades" }
            uneven(b, w * 3 / 100..w * 18 / 100, h - (56 * dp).toInt()..h - 4).let { if (it > 6) wrong += "$say: the writing is seen through the thread, $it shades" }
            frame!!.tap(); settle(); b = seen("page-bare")
            if (uneven(b, w * 10 / 100..w * 70 / 100, (4 * dp).toInt()..bar) < 60) wrong += "$say: a touch does not take the bar away"
            // A page of many screens: read somewhere in its middle, it stays where it is when the bars go.
            shown = null; rule.waitForIdle(); shown = { Pages(2) }; settle(); seen("strip")
            rule.onRoot().performTouchInput { doubleClick(Offset(w / 2f, h * 0.6f)) }; settle()
            fun middle(b: Bitmap) = (h * 45 / 100..h * 55 / 100 step 3).flatMap { y -> (w / 10..w * 9 / 10 step 7).map { x -> b.getPixel(x, y) } }
            val before = middle(seen("strip-read")); frame!!.tap(); settle(); val after = middle(seen("strip-bare"))
            val moved = before.indices.count { apart(before[it], after[it]) > 60 } * 100 / before.size
            if (moved > 2) wrong += "$say: the page moved when the bars went, $moved %"
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun aPageAsTallAsTheScreenIsNotCoveredByTheBars() = pages("tall")
    @Config(qualifiers = "w320dp-h640dp-xhdpi", fontScale = 1.5f)
    @Test fun aTallPageOnASmallScreenWithLargeLetters() = pages("tall-small")
    @Config(qualifiers = "w800dp-h1280dp-mdpi")
    @Test fun aTallPageOnATablet() = pages("tall-tablet")

    /** Two taps bring a long page to the width of the screen, neither narrower nor wider, and what was touched stays under the finger. */
    @Test fun twoTapsBringALongPageToTheWidthOfTheScreen() {
        val wrong = ArrayList<String>()
        for ((name, w, h) in listOf(Triple("a little longer than the screen", 1080, 2700), Triple("long", 1080, 9000), Triple("very long", 1080, 16_000), Triple("a panorama", 9000, 1000))) {
            val z = Zoom().apply { resize(Size(1080f, 2340f)); aspect = w.toFloat() / h }
            val at = if (h > w) Offset(540f, 1400f) else Offset(700f, 1170f); val before = z.onPicture(at)
            kotlinx.coroutines.runBlocking { z.toggle(at, true) }
            val f = z.fit(); val across = if (h > w) f.width * z.scale / 1080f else f.height * z.scale / 2340f; val after = z.onPicture(at)
            if (across !in 0.98f..1.02f) wrong += "$name: it takes ${(across * 100).toInt()} % of the screen"
            if ((after - before).getDistance() > 0.002f) wrong += "$name: $before was touched, and now $after lies there"
        }
        // A photo comes closer as before.
        val z = Zoom().apply { resize(Size(1080f, 2340f)); aspect = 0.75f }; kotlinx.coroutines.runBlocking { z.toggle(Offset(540f, 1170f), true) }
        if (z.scale != 2.5f) wrong += "a photo: ${z.scale} times"
        assertEquals(emptyList<String>(), wrong)
    }

    // ---- a picture longer than the graphics chip takes in one piece

    /** Before Android 9 a picture longer than the chip takes in one piece is left out, without a word. This ground does the same. */
    private class Weak(on: Bitmap, private val most: Int) : Canvas(on) {
        private fun can(b: Bitmap) = b.width <= most && b.height <= most
        override fun drawBitmap(b: Bitmap, from: android.graphics.Rect?, to: android.graphics.Rect, p: Paint?) { if (can(b)) super.drawBitmap(b, from, to, p) }
        override fun drawBitmap(b: Bitmap, from: android.graphics.Rect?, to: android.graphics.RectF, p: Paint?) { if (can(b)) super.drawBitmap(b, from, to, p) }
        override fun drawBitmap(b: Bitmap, left: Float, top: Float, p: Paint?) { if (can(b)) super.drawBitmap(b, left, top, p) }
    }
    /** The page as a phone draws it whose chip takes [most] dots. */
    private fun drawn(most: Int): Bitmap {
        rule.waitForIdle(); val v = (rule.onRoot().fetchSemanticsNode().root as androidx.compose.ui.platform.ViewRootForTest).view
        return Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { b -> rule.runOnUiThread { v.draw(Weak(b, most)) } }
    }
    private fun keep(b: Bitmap, name: String) = java.io.File("build/shots/viewer/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }

    /** Seen on Android 8.0: a page of 9000 dots had arrived whole, and the large look stayed blank. */
    @Config(qualifiers = "w412dp-h892dp-xhdpi")
    @Test fun aPageLongerThanTheChipTakesIsThereAndWithoutALine() {
        rule.setContent { Stage() }; val wrong = ArrayList<String>(); val whole = onePiece
        try {
            for ((name, page) in listOf("long page" to sheet(1080, 9000), "panorama" to sheet(5000, 800), "large plan" to sheet(2600, 2900), "photo" to photo(600))) {
                /** As it comes, at twice two taps, and moved on by a crooked way while it is close. */
                fun looks(most: Int): List<Bitmap> {
                    onePiece = most; shown = null; rule.waitForIdle(); shown = { Box(Modifier.fillMaxSize()) { Photo("$name/$most", { page }, null) } }; settle()
                    val all = arrayListOf(drawn(most)); val w = all[0].width; val h = all[0].height
                    rule.onRoot().performTouchInput { doubleClick(Offset(w * 0.45f, h * 0.52f)) }; settle(); all += drawn(most)
                    for (k in 1..3) { rule.onRoot().performTouchInput { swipe(Offset(w * 0.6f, h * 0.7f), Offset(w * 0.6f - 37f * k, h * 0.7f - 211f * k), 400) }; settle(); all += drawn(most) }
                    return all
                }
                val right = looks(Int.MAX_VALUE); val pieces = looks(700)
                for (k in right.indices) {
                    val a = right[k]; val b = pieces[k]; val x = IntArray(a.width * a.height).also { a.getPixels(it, 0, a.width, 0, 0, a.width, a.height) }; val y = IntArray(x.size).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
                    val far = x.indices.maxOf { if (x[it] == y[it]) 0 else apart(x[it], y[it]) }; println("PIECES $name $k: $far shades")
                    if (k < 2) { keep(a, "whole-${name.replace(' ', '-')}-$k"); keep(b, "pieces-${name.replace(' ', '-')}-$k") }
                    if (name == "photo" && far > 0) wrong += "a photo that fits is drawn differently than before, look $k: $far shades"
                    if (far > 8) wrong += "$name, look $k: $far shades away from the whole picture, in ${x.indices.count { apart(x[it], y[it]) > 8 } * 100L / x.size} % of the screen"
                }
            }
        } finally { onePiece = whole }
        assertEquals(emptyList<String>(), wrong)
    }
}
private const val STRIP_TOP = 0xFF1E9E5A.toInt()
private const val STRIP_LOW = 0xFF2850C8.toInt()
