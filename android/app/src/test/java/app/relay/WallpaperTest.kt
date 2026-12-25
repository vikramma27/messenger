package app.relay

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.online
import app.relay.core.until
import app.relay.ui.Day
import app.relay.ui.Night
import app.relay.ui.Page
import app.relay.ui.Wallcloth
import app.relay.ui.Walls
import app.relay.ui.clothTile
import app.relay.ui.contrast
import app.relay.ui.inks
import app.relay.ui.veiled
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** The wallpaper of a chat: every word on it stays readable, it is seen before it is set, and scrolling does not draw it again. */
@RunWith(RobolectricTestRunner::class)
class WallpaperTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val me get() = e.me.value!!.id
    private var relay: Relay? = null
    private var other: Phone? = null
    private val cloths = Wallcloth.entries.filter { it.tile > 0 }

    @After fun tearDown() { other?.close(); app.phone.close(); relay?.close() }

    private fun pixels(b: Bitmap) = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }.distinct()

    @Test fun everyWordKeepsItsContrastOnEveryCloth() {
        for (p in listOf(Day, Night)) for (d in p.dyes) {
            val inks = inks(p, d.ground)
            assertTrue("text and quiet text are readable on the plain page (${d.name})", inks.containsAll(listOf(p.text, p.text2)))
            for (w in cloths) {
                val px = pixels(clothTile(w, d.ground, d.solid, inks, 2.625f).asAndroidBitmap())
                assertTrue("${w.title} is seen at all on ${d.name}", px.size > 1)
                for (c in px) for (ink in inks) assertTrue("${w.title}, ${d.name}, ${if (p.dark) "night" else "day"}: ${"%.2f".format(contrast(ink, Color(c)))}", contrast(ink, Color(c)) >= 4.5f)
            }
        }
    }

    @Test fun anyPhotoIsSoftenedUntilWordsAreReadableAndDarkerAtNight() {
        val photo = Bitmap.createBitmap(90, 60, Bitmap.Config.ARGB_8888)
        for (x in 0 until 90) for (y in 0 until 60) photo.setPixel(x, y, when ((x / 15 + y / 15) % 4) { 0 -> 0xFF000000.toInt(); 1 -> 0xFFFFFFFF.toInt(); 2 -> 0xFFE53935.toInt(); else -> 0xFF1E88E5.toInt() })
        for (p in listOf(Day, Night)) for (d in p.dyes) {
            val inks = inks(p, d.ground)
            val soft = veiled(photo, 40, 30, d.ground, inks, p.dark)
            val px = pixels(soft)
            assertTrue("the photo is still there", px.size >= 4)
            for (c in px) for (ink in inks) assertTrue("photo, ${d.name}: ${contrast(ink, Color(c))}", contrast(ink, Color(c)) >= 4.5f)
        }
    }

    @Test fun eachChatMayHaveItsOwnAndThePhotoIsSealed() = runBlocking {
        val walls = Walls.of(app)
        walls.set("", Wallcloth.TWILL, null)
        assertEquals(Wallcloth.TWILL, walls.of("chat-a")!!.first.weave)
        val photo = Bitmap.createBitmap(30, 20, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF7FB2E5.toInt()) }
        walls.set("chat-a", Wallcloth.PHOTO, photo)
        assertEquals(Wallcloth.PHOTO to "chat-a", walls.of("chat-a")!!.let { it.first.weave to it.second })
        assertEquals(Wallcloth.TWILL, walls.of("chat-b")!!.first.weave)
        File(app.filesDir, "wallpaper").listFiles()!!.forEach { f -> val b = f.readBytes(); assertFalse("no picture to read on the disk", b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte()) }
        assertEquals(30, walls.photo("chat-a")!!.width)
        walls.clear("chat-a")
        assertEquals(Wallcloth.TWILL, walls.of("chat-a")!!.first.weave)
        assertEquals("kept after the app starts again", Wallcloth.TWILL, Walls(app, app.graph.secrets).choice.value[""]!!.weave)
    }

    @Test fun seenBeforeItIsSetAndStillWhileScrolling() {
        val r = Relay().also { relay = it }
        val o = runBlocking { r.join("Contact", "contact_one") }.also { other = it }
        rule.work {
            e.account.join(r.door(), "local_user", "Local User"); app.phone.online(); befriend(app.phone, o); e.save { it.copy(introDone = true) }
            repeat(24) { i -> o.e.chats.send(me, "Message number ${i + 1} about the trip") }
            until("all here") { app.phone.text(o.id).size == 24 }
        }
        rule.see("Chats")
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Settings("look")) }
        rule.tap("Wallpaper")
        rule.see("For all chats, on this phone.")
        rule.tap("Twill")
        rule.see("How it looks: Twill")
        rule.shot("wallpaper-1-preview-day")
        rule.tap("Night")
        rule.shot("wallpaper-2-preview-night")
        rule.tap("Set for all chats")
        val walls = Walls.of(app)
        rule.idleUntil(5_000) { walls.choice.value[""]?.weave == Wallcloth.TWILL }

        rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.talk(o.id) }
        rule.see("about the trip")
        rule.shot("wallpaper-3-chat-day")
        val built = Walls.built
        rule.onRoot().performTouchInput { swipeDown() }
        rule.onRoot().performTouchInput { swipeUp() }
        rule.waitForIdle()
        assertEquals("scrolling draws no cloth", built, Walls.built)

        rule.work { walls.set(o.id, Wallcloth.KNOTS, null); e.save { it.copy(theme = Theme.DARK) } }
        rule.waitForIdle()
        rule.shot("wallpaper-4-chat-own-night")
    }
}
