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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Theme
import app.relay.ui.AppTheme
import app.relay.ui.Frame
import app.relay.ui.Glow
import app.relay.ui.LocalHaptics
import app.relay.ui.Lightbox
import app.relay.ui.Photo
import app.relay.ui.Playback
import app.relay.ui.Say
import app.relay.ui.Type
import app.relay.ui.VideoStage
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
}

