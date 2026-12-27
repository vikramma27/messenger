package app.relay

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Phone
import app.relay.core.Quote
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.json
import app.relay.core.until
import app.relay.ui.Attach
import app.relay.ui.EditSteps
import app.relay.ui.Layers
import app.relay.ui.OnceMore
import app.relay.ui.Page
import app.relay.ui.PhotoEdit
import app.relay.ui.PhotoLabel
import app.relay.ui.PhotoStroke
import app.relay.ui.Shrink
import kotlinx.coroutines.flow.first
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.FileNotFoundException
import java.io.IOException

/** Pictures and videos before they go, status videos and their lengths, and reactions to a status that arrive in the chat. */
@RunWith(RobolectricTestRunner::class)
class PicturesTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val bench get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = bench.phone.e
    private var relay: Relay? = null
    private var other: Phone? = null

    @After fun tearDown() { other?.close(); bench.phone.close(); relay?.close() }

    // ---- status videos: up to 90 seconds as they are, longer ones cut to a window or split in order

    private fun covers(parts: List<Shrink.Cut>, millis: Long) {
        var at = 0L
        for (p in parts) {
            assertEquals("no gap and no overlap", at, p.from)
            val end = if (p.to == 0L) millis else p.to
            assertTrue("each part at most 90 seconds: ${end - p.from}", end - p.from <= Shrink.STATUS_LONGEST)
            at = end
        }
        assertEquals("nothing left out", millis, at)
    }

    @Test fun statusLengths() {
        assertFalse(Shrink.tooLongForStatus(59_000)); assertEquals(1, Shrink.parts(59_000).size); covers(Shrink.parts(59_000), 59_000)
        assertFalse("90 seconds go as they are", Shrink.tooLongForStatus(90_000)); assertEquals(1, Shrink.parts(90_000).size)
        assertTrue("91 seconds do not", Shrink.tooLongForStatus(91_000))
        assertEquals("91 seconds: two parts, not one second on its own", 2, Shrink.parts(91_000).size); covers(Shrink.parts(91_000), 91_000)
        assertTrue(Shrink.parts(91_000).all { ((if (it.to == 0L) 91_000 else it.to) - it.from) > 45_000 })
        val ten = 10 * 60_000L
        assertEquals("10 minutes: seven parts", 7, Shrink.parts(ten).size); covers(Shrink.parts(ten), ten)
        // a window of 60 or 90 seconds stays inside the video
        assertEquals(Shrink.Cut(0, 60_000), Shrink.window(0, 60_000, ten))
        assertEquals(Shrink.Cut(ten - 90_000, 0), Shrink.window(ten, 90_000, ten))
        assertEquals("a short video is kept whole", Shrink.Cut(0, 0), Shrink.window(5_000, 90_000, 59_000))
        // splitting only the chosen part
        val some = Shrink.parts(ten, 30_000, 230_000)
        assertEquals(3, some.size); assertEquals(30_000, some.first().from); assertEquals(230_000, some.last().to)
    }

    /** Linking a phone without a network fails; the same code has to count again without leaving the page. */
    @Test fun theSameCodeCountsAgainAfterAWhile() {
        val x = OnceMore()
        assertTrue(x.takes("one", 10_000)); assertFalse("seen again at once", x.takes("one", 10_040)); assertFalse(x.takes("one", 13_900))
        assertTrue("after a while it counts again", x.takes("one", 14_100)); assertFalse(x.takes("one", 14_140))
        assertTrue("another one at once", x.takes("two", 14_200))
    }

    @Test fun videoSizeAndFrames() {
        assertEquals(720 to 1280, Shrink.outSize(1080, 1920, best = false))
        assertEquals(1920 to 1080, Shrink.outSize(3840, 2160, best = true))
        assertEquals(0 to 0, Shrink.outSize(0, 0, false))
        assertEquals("a small film is not blown up", 480 to 270, Shrink.outSize(480, 270, false))
        assertEquals("nor with HD", 270 to 480, Shrink.outSize(270, 480, true))
        assertEquals("one between the two keeps its size with HD", 1600 to 900, Shrink.outSize(1600, 900, true))
        assertEquals("the shorter side stays even", 478, Shrink.outSize(853, 479, false).second)
        val est = Shrink.estimate(60_000, 500_000_000, false, Shrink.Cut(0, 30_000))
        assertEquals("half a minute at the usual rate", (2_600_000L + 128_000) / 8 * 30, est)
        assertTrue("without sound it is smaller", Shrink.estimate(60_000, 500_000_000, false, Shrink.Cut(0, 30_000, true)) < est)
        assertEquals("never more than the original's share", 1_000_000L, Shrink.estimate(60_000, 2_000_000, false, Shrink.Cut(0, 30_000)))
    }

    // ---- the editor: layers stay where they belong through turning and cutting

    private fun picture(w: Int, h: Int, color: Int = Color.BLUE) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    @Test fun layersFollowTurnAndCut() {
        val b = picture(200, 100)
        val stroke = PhotoStroke(Color.RED, listOf(Offset(0.1f, 0.5f), Offset(0.2f, 0.5f)), false)
        val turned = Layers.render(b, PhotoEdit(turns = 1, strokes = listOf(stroke)))
        assertEquals("a quarter turn makes it tall", 100, turned.width); assertEquals(200, turned.height)
        // after a quarter turn to the right, the left middle of the photo is at the top middle
        assertEquals(Color.RED, turned.getPixel(50, 30))
        val cut = Layers.render(b, PhotoEdit(crop = Rect(0f, 0f, 0.5f, 1f), strokes = listOf(stroke)))
        assertEquals(100, cut.width); assertEquals(100, cut.height)
        assertEquals("the line is still on the part kept", Color.RED, cut.getPixel(30, 50))
        val free = Layers.render(b, PhotoEdit(angle = 10f, crop = Layers.inner(200, 100, 0, 10f)))
        assertTrue("a free turn with its cut leaves no white corner", listOf(free.getPixel(0, 0), free.getPixel(free.width - 1, free.height - 1)).none { it == Color.WHITE })
        assertTrue(Layers.inner(200, 100, 0, 10f)!!.width < 1f)
    }

    @Test fun wordsAndDrawingLieOverAVideo() {
        assertNull("nothing to lay over", Layers.over(720, 1280, PhotoEdit()))
        val look = PhotoEdit(labels = listOf(PhotoLabel("Hello", Offset(0.5f, 0.5f), 0.1f, color = Color.WHITE, pill = true)), strokes = listOf(PhotoStroke(Color.RED, listOf(Offset(0.1f, 0.1f)), true)))
        val o = Layers.over(720, 1280, look)!!
        assertEquals(720, o.width); assertEquals(1280, o.height)
        assertEquals("the pill of the words", 255, Color.alpha(o.getPixel(360 - 160, 640)))
        assertEquals("clear elsewhere", 0, Color.alpha(o.getPixel(20, 1260)))
        assertEquals("a blur cannot lie over a video", 0, Color.alpha(o.getPixel(72, 128)))
    }

    @Test fun undoAndRedo() {
        val s = EditSteps()
        assertFalse(s.canUndo)
        s.set(PhotoEdit(turns = 1)); s.begin(); s.set(PhotoEdit(turns = 1, angle = 3f)); s.set(PhotoEdit(turns = 1, angle = 7f)); s.end()
        assertEquals("a slider moved is one step", 7f, s.now.angle)
        s.undo(); assertEquals(0f, s.now.angle); assertEquals(1, s.now.turns)
        s.undo(); assertTrue(s.now.plain); assertFalse(s.canUndo)
        s.redo(); s.redo(); assertEquals(7f, s.now.angle); assertFalse(s.canRedo)
        s.undo(); s.set(PhotoEdit(turns = 2)); assertFalse("a new change drops what was ahead", s.canRedo)
    }

    // ---- what is said when a file cannot go

    @Test fun plainReasons() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertEquals(Attach.FULL, Attach.words(IOException("write failed: ENOSPC (No space left on device)")))
        assertEquals(Attach.UNREADABLE, Attach.words(FileNotFoundException("gone")))
        assertEquals(Attach.UNREADABLE, Attach.words(SecurityException("no permission")))
        assertEquals(Attach.BAD_VIDEO, Attach.words(IOException("x", Attach.Unsendable(Attach.BAD_VIDEO, null))))
        assertNull("the network keeps its own words", Attach.words(IOException("timeout")))
        assertNull(Attach.tooLarge(c, Attach.LIMIT))
        val big = Attach.tooLarge(c, Attach.LIMIT + 50L * 1048576)!!
        assertTrue(big, big.contains(app.relay.ui.size(c, Attach.LIMIT + 50L * 1048576)) && big.contains(app.relay.ui.size(c, Attach.LIMIT)))
    }

    // ---- link previews: the page's picture, small, never from a private address

    private fun serve(vararg files: Pair<String, ByteArray>): com.sun.net.httpserver.HttpServer =
        com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0).apply {
            for ((path, body) in files) createContext(path) { x -> x.responseHeaders.add("Content-Type", "image/png"); x.sendResponseHeaders(200, body.size.toLong()); x.responseBody.use { it.write(body) } }
            start()
        }

    @Test fun linkPictures() {
        assertEquals("https://example.com/a/b.png", app.relay.ui.WebCard.picture("https://example.com/a/page", """<meta property="og:image" content="b.png">"""))
        assertNull("only the web", app.relay.ui.WebCard.picture("https://example.com/", """<meta property="og:image" content="file:///etc/x.png">"""))
        assertNull(app.relay.ui.WebCard.picture("https://example.com/", "<p>no picture</p>"))
        val png = java.io.ByteArrayOutputStream().also { picture(2000, 1000).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val huge = ByteArray(app.relay.ui.WebCard.MAX_PICTURE.toInt() + 10)
        val web = serve("/p.png" to png, "/big.png" to huge)
        try {
            val url = "http://127.0.0.1:${web.address.port}"
            assertNull("this computer is a private address", app.relay.ui.WebCard.fetch("$url/p.png"))
            app.relay.ui.WebCard.local = true
            val b = app.relay.ui.WebCard.fetch("$url/p.png")!!
            assertTrue("made small: ${b.width}", maxOf(b.width, b.height) <= 480)
            assertNull("more than 1 MB is not read", app.relay.ui.WebCard.fetch("$url/big.png"))
        } finally { app.relay.ui.WebCard.local = false; web.stop(0) }
    }

    // ---- old versions read the new fields of a quote, and new versions read old quotes

    @kotlinx.serialization.Serializable private data class OldQuote(val id: String, val who: String, val text: String, val kind: Int = -1)

    @Test fun quotesReadBothWays() {
        val new = json.encodeToString(Quote.serializer(), Quote("g", "w", "Status", 1, "AQID", status = true))
        assertEquals(OldQuote("g", "w", "Status", 1), json.decodeFromString(OldQuote.serializer(), new))
        val old = json.encodeToString(OldQuote.serializer(), OldQuote("g", "w", "Hi"))
        assertEquals(Quote("g", "w", "Hi"), json.decodeFromString(Quote.serializer(), old))
        assertFalse(json.decodeFromString(Quote.serializer(), old).status)
    }

    // ---- reactions to a status arrive in the chat of the two, and can be taken back

    private suspend fun stories(who: String) = e.dao.storiesFlow(who, 0).first()

    private fun twoOfUs(): Phone {
        val r = Relay().also { relay = it }
        rule.work { e.account.join(r.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        rule.see("Chats")
        val o = rule.work { r.join("Contact", "contact_one") }.also { other = it }
        rule.work { befriend(bench.phone, o) }
        return o
    }

    @Test fun aReactionGoesToTheChatAndComesBack() {
        val o = twoOfUs()
        rule.work { o.e.chats.postStory("Morning", 0, null, 24, emptySet()) }
        rule.work { until("the status is here") { stories(o.id).isNotEmpty() } }
        rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.tab = app.relay.ui.Spot.STATUS }
        rule.see("NEW")
        rule.shot("status-tab-new")
        rule.tap("Contact, 1 new") // the card on the status place
        rule.see("Morning")
        rule.tap("React with a heart")
        rule.work { until("the heart is in their chat") { o.text(bench.phone.id).any { it.body == "❤️" } } }
        val got = o.text(bench.phone.id).first { it.body == "❤️" }
        val q = json.decodeFromString(Quote.serializer(), got.reply)
        assertTrue("it quotes the status", q.status)
        assertTrue(q.text.contains("Morning"))
        assertTrue("and stays in this chat too", bench.phone.text(o.id).any { it.body == "❤️" && it.mine })
        rule.see("Take back the heart")
        rule.shot("status-reacted")
        rule.tap("Take back the heart")
        rule.work { until("taken back on both sides") { o.text(bench.phone.id).none { it.body == "❤️" && !it.deleted } && bench.phone.text(o.id).none { it.body == "❤️" && !it.deleted } } }
        rule.see("React with a heart")
    }

    @Test fun aQuotedStatusOpensWhileItLives() {
        val o = twoOfUs()
        rule.work { o.e.chats.postStory("Evening", 0, null, 24, emptySet()) }
        rule.work { until("the status is here") { stories(o.id).isNotEmpty() } }
        val s = rule.work { stories(o.id) }.single()
        rule.work { e.chats.send(o.id, "Nice", reply = app.relay.core.Message(guid = s.guid, chat = s.who, sender = s.who, mine = false, at = s.at, body = "Status · Evening")) }
        rule.runOnUiThread { rule.activity.nav!!.talk(o.id) }
        rule.tap("Status · Evening")
        rule.see("Reply to Contact")
        rule.runOnUiThread { rule.activity.nav!!.talk(o.id) }
        rule.work { o.e.chats.deleteStory(o.e.dao.storiesFlow(o.id, 0).first().single()) }
        rule.work { until("gone here too") { e.tx { story(s.guid) } == null } }
        rule.tap("Status · Evening")
        rule.see("This status has ended.")
    }

    /** Holding a status still to read it, then letting go, is no tap: it does not jump to the next part. */
    @Test fun holdingAStatusAndLettingGoStaysOnThePart() {
        val o = twoOfUs()
        rule.work { o.e.chats.postStory("First part", 0, null, 24, emptySet()); kotlinx.coroutines.delay(20); o.e.chats.postStory("Second part", 0, null, 24, emptySet()) }
        rule.work { until("both are here") { stories(o.id).size == 2 } }
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Status(o.id)) }
        rule.see("First part").performTouchInput { longClick(durationMillis = 1500) }
        rule.waitForIdle()
        assertTrue("still the first part", rule.onAllNodes(androidx.compose.ui.test.hasText("Second part")).fetchSemanticsNodes(false).isEmpty())
    }

    /** Android ended the app while a status in parts was made: the status place offers the rest again, and can let it go. */
    @Test fun partsThatDidNotGoOutAreOfferedAgain() {
        twoOfUs()
        app.relay.ui.Unposted.keep(bench, "from-an-earlier-start", listOf(android.net.Uri.parse("content://gone/1"), android.net.Uri.parse("content://gone/2")))
        val now = app.relay.ui.Unposted.mark().also { app.relay.ui.Unposted.keep(bench, it, listOf(android.net.Uri.parse("content://gone/3"))) }
        assertEquals("what is being made now is not left over", 2, app.relay.ui.Unposted.count(bench))
        rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.tab = app.relay.ui.Spot.STATUS }
        rule.see("2 parts of your status did not go out")
        rule.tap("Choose again")
        rule.see("2 files") // the last look again, with the two that did not go
        assertEquals(0, app.relay.ui.Unposted.count(bench))
        app.relay.ui.Unposted.drop(bench, now)
    }

    /** One tap on the bin took a part away for everybody. It asks first, and the part waits meanwhile. */
    @Test fun deletingAPartOfMyStatusAsksFirst() {
        twoOfUs()
        rule.work { e.chats.postStory("Mine", 0, null, 24, emptySet()) }
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Status(e.me.value!!.id)) }
        rule.see("Mine")
        rule.tap("Delete this part for everybody")
        rule.see("Delete this part?")
        rule.tap("Cancel")
        assertEquals(1, rule.work { stories(e.me.value!!.id) }.size)
        rule.tap("Delete this part for everybody")
        rule.tap("Delete")
        rule.work { until("gone") { stories(e.me.value!!.id).isEmpty() } }
    }

    @Test fun theAudienceOfAStatusSurvivesANewPage() {
        val o = twoOfUs()
        rule.work { until("a friend") { e.tx { contact(o.id) } != null } }
        rule.runOnUiThread { rule.activity.nav!!.go(Page.NewStatus(false)) }
        rule.tap("All contacts")
        rule.tap("Contact")
        rule.tap("Close sheet") // the scrim of the sheet; Back would leave the page
        rule.see("0 of 1")
        rule.activityRule.scenario.recreate()
        rule.see("0 of 1")
    }
}

