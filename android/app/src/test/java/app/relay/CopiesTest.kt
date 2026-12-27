package app.relay

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.widget.ImageView
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.core.FileKind
import app.relay.core.FileState
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Page
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayOutputStream
import java.io.File

/** What arrives is laid into the phone's gallery where that is wanted, and nowhere else; and what the large look of a picture can do. */
@RunWith(RobolectricTestRunner::class)
class CopiesTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val me get() = e.me.value!!.id
    private lateinit var relay: Relay
    private lateinit var other: Phone
    private lateinit var album: PhoneAlbum

    @Before fun setUp() {
        shadowOf(MimeTypeMap.getSingleton()).apply { addExtensionMimeTypeMapping("jpg", "image/jpeg"); addExtensionMimeTypeMapping("webp", "image/webp"); addExtensionMimeTypeMapping("gif", "image/gif"); addExtensionMimeTypeMapping("mp4", "video/mp4") }
        album = Robolectric.buildContentProvider(PhoneAlbum::class.java).create("media").get().also { it.dir = File(app.cacheDir, "album").apply { mkdirs() } }
        relay = Relay()
        other = rule.work { relay.join("Contact", "contact_one") }
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(app.phone, other) }
        rule.see("Chats")
    }
    @After fun tearDown() { other.close(); app.phone.close(); relay.close() }

    private fun colour(c: Int) = ByteArrayOutputStream().also { Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(c) }.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    /** The other one sends a picture; back comes its message, once the picture is on this phone. */
    private fun comes(bytes: ByteArray, mime: String = "image/WebP", once: Boolean = false, kind: Int = FileKind.IMAGE, thumb: ByteArray? = null): String = rule.work {
        val g = other.e.chats.send(me, "", listOf(other.e.media.prepare(kind, mime, thumb = thumb, once = once) { it.write(bytes) }))
        until("the message") { e.dao.files(g).isNotEmpty() }
        e.media.fetch(e.dao.files(g).single().id); until("its picture") { e.dao.files(g).single().state == FileState.READY }
        g
    }
    private fun quiet() { repeat(20) { rule.waitForIdle(); Thread.sleep(50) } }

    @Test fun nothingIsLaidThereUnlessItIsWanted() {
        comes(colour(Color.RED)); quiet()
        assertEquals(0, album.rows.size)
    }

    @Test fun whatArrivesFromNowOnIsLaidThereOnce() {
        comes(colour(Color.RED))
        Thread.sleep(20); rule.runOnUiThread { rule.activity.nav!!.go(Page.Settings("storage")) }
        rule.tap("Save to the phone's gallery"); rule.holds("it is on") { e.settings.value.saveMedia > 0 }
        val blue = colour(Color.BLUE); comes(blue); comes(colour(Color.GREEN), "video/mp4", kind = FileKind.VIDEO)
        rule.holds("both are there") { album.rows.size == 2 && album.rows.none { it.pending } }
        val (picture, film) = album.rows.sortedBy { it.id }
        assertArrayEquals("the picture itself, readable", blue, album.file(picture.id).readBytes())
        assertEquals("image/webp", picture.type); assertTrue(picture.name, picture.name.endsWith(".webp")); assertTrue(picture.folder, picture.folder.startsWith("Pictures/"))
        assertTrue(film.name, film.name.endsWith(".mp4")); assertTrue(film.folder, film.folder.startsWith("Movies/"))
        comes(colour(Color.CYAN), once = true); quiet()
        assertEquals("what is seen once is never laid there", 2, album.rows.size)
        rule.work { e.save { it.copy(saveMedia = 0) } }; comes(colour(Color.GRAY)); quiet()
        assertEquals("switched off", 2, album.rows.size)
    }

    @Test fun aChatHasItsOwnChoice() {
        rule.work { e.save { it.copy(saveMedia = e.now()) } }
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Info(other.id)) }
        rule.tap("Save to the phone's gallery"); rule.shot("copies-choice"); rule.tap("Off")
        rule.holds("this chat: off") { e.settings.value.saveChats[other.id] == 0L }
        comes(colour(Color.RED)); quiet(); assertEquals(0, album.rows.size)
        rule.tap("Save to the phone's gallery"); rule.tap("As for all chats"); rule.holds("as for all") { other.id !in e.settings.value.saveChats }
        comes(colour(Color.BLUE)); rule.holds("the new one") { album.rows.any { !it.pending } }
    }

    @Test fun aHiddenChatAndWhatDisappearsStayInTheApp() {
        rule.work { e.save { it.copy(saveMedia = e.now()) }; e.chats.change(other.id) { it.copy(locked = true) } }
        comes(colour(Color.RED)); quiet(); assertEquals("a hidden chat", 0, album.rows.size)
        rule.work { e.chats.change(other.id) { it.copy(locked = false) }; other.e.chats.change(me) { it.copy(timer = 3_600) } }
        val g = comes(colour(Color.BLUE)); quiet()
        assertTrue("it disappears", e.dao.message(g)!!.let { it.timer > 0 || it.expiresAt > 0 })
        assertTrue("only the one from before, once the chat is no longer hidden", album.rows.size <= 1)
    }

    @Test fun aCopyStaysWhenItsMessageIsDeleted() {
        rule.work { e.save { it.copy(saveMedia = e.now()) } }; val g = comes(colour(Color.RED))
        rule.holds("laid there") { album.rows.size == 1 && !album.rows[0].pending }
        rule.work { e.chats.delete(listOf(e.dao.message(g)!!), false) }; quiet()
        assertEquals("the setting says so", 1, album.rows.size)
    }

    /** A backup brings the old pictures and the old setting: what lies in the phone's gallery already must not come a second time. */
    @Test fun whatIsOlderThanTheAppHereIsNotCopied() {
        val g = comes(colour(Color.RED))
        rule.work { e.tx { message(g)!!.let { update(it.copy(at = it.at - 86_400_000)) } }; e.save { it.copy(saveMedia = e.now() - 2 * 86_400_000) } }; quiet()
        assertEquals(0, album.rows.size)
        comes(colour(Color.BLUE)); rule.holds("what is new goes") { album.rows.size == 1 }
    }

    @Test fun aFullPhoneLeavesNothingCut() {
        rule.work { e.save { it.copy(saveMedia = e.now()) } }; album.full = true
        comes(colour(Color.RED)); quiet()
        assertEquals("what was begun is taken away again", 0, album.rows.size)
        album.full = false; comes(colour(Color.BLUE)); rule.holds("the next one goes") { album.rows.size == 1 && !album.rows[0].pending }
    }

    // ---- the large look

    @Test fun aPictureIsAnsweredFromItsLargeLook() {
        val g = comes(colour(Color.RED)); val f = e.dao.files(g).single()
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Viewer(f.id, other.id)) }
        rule.tap("More"); rule.tap("Reply")
        rule.see("Message"); rule.holds("above the field it says that a photo is answered") { rule.onAllNodes(hasText("Photo"), useUnmergedTree = true).fetchSemanticsNodes(false).isNotEmpty() }; rule.write("Message", "What a red"); rule.tap("Send")
        rule.holds("the answer names the picture") { e.dao.latest(other.id, 5).any { it.message.mine && it.message.body == "What a red" && g in it.message.reply } }
    }

    /** Above the field stands what is answered with its small picture, but never the picture of what may be seen once. */
    @Test fun whatIsSeenOnceIsNotShownAboveTheField() {
        val red = colour(Color.RED)
        /** Red dots in the strip right above the field, where the answered message stands. */
        fun reds(name: String): Int {
            rule.shot(name); val seen = android.graphics.BitmapFactory.decodeFile("build/shots/$name.png"); val dp = app.resources.displayMetrics.density
            val field = rule.onNode(hasSetTextAction() and hasContentDescription("Message")).fetchSemanticsNode().positionOnScreen.y
            return ((field - 60 * dp).toInt()..(field - 24 * dp).toInt()).sumOf { y -> (0 until seen.width).count { x -> seen.getPixel(x, y).let { Color.red(it) > 200 && Color.green(it) < 70 && Color.blue(it) < 70 } } }
        }
        fun answers(g: String) { rule.runOnUiThread { rule.activity.nav!!.home() }; rule.waitForIdle(); rule.runOnUiThread { rule.activity.nav!!.talk(other.id, reply = g) }; rule.see("Replying to") }
        answers(comes(red, thumb = red)); rule.holds("a photo stands there small") { reds("answer-photo") > 500 }
        rule.tap("Cancel"); rule.gone("Replying to")
        answers(comes(red, once = true, thumb = red)); quiet()
        val n = reds("answer-once"); assertTrue("$n dots of a picture that may be seen once", n < 50)
    }

    /** The way from the large look into its chat opens nothing that was shut: that look belongs to the hidden chat, is covered as the chat is, and closes with it. */
    @Test fun theLargeLookOfAHiddenChatClosesWithIt() {
        val f = e.dao.files(comes(colour(Color.RED))).single(); val nav = rule.activity.nav!!
        rule.work { e.chats.change(other.id) { it.copy(locked = true) } }
        fun secure() = rule.activity.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0
        fun leave() { rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED); rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED); rule.waitForIdle() }
        fun look() { rule.runOnUiThread { nav.talk(other.id); nav.go(Page.Viewer(f.id, other.id)) }; rule.holds("the large look is covered") { secure() } }
        look(); leave(); assertEquals("after leaving the large look", listOf<Any>(Page.Home), nav.stack.toList())
        look(); rule.tap("More"); rule.tap("Reply"); rule.see("Replying to"); assertTrue("the chat is covered", secure())
        leave(); assertEquals("after leaving the answer", listOf<Any>(Page.Home), nav.stack.toList())
    }

    private fun pictures(v: View): List<ImageView> = if (v is ImageView) listOf(v) else if (v is ViewGroup) (0 until v.childCount).flatMap { pictures(v.getChildAt(it)) } else emptyList()
    private fun moving(): Boolean { var ok = false; rule.runOnUiThread { ok = pictures(rule.activity.window.decorView).any { it.isShown && it.drawable is AnimatedImageDrawable } }; return ok }
    private fun large(bytes: ByteArray) {
        val f = e.dao.files(comes(bytes, "image/gif")).single()
        rule.runOnUiThread { ImageDecoder.decodeDrawable(ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes))); rule.activity.nav!!.go(Page.Viewer(f.id, other.id)) } // its first use loads parts of Java, which only the main thread finds here
    }
    @Test fun aGifMovesInItsLargeLook() {
        android.provider.Settings.Global.putFloat(app.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f); rule.activityRule.scenario.recreate() // with movement, as on most phones
        large(GIF)
        rule.holds("it is shown as one that moves") { moving() }
        rule.shot("viewer-gif")
    }
    @Test fun aGifStandsStillWhereNoMovementIsWanted() {
        large(GIF); rule.see("Photo"); quiet()
        assertTrue("it is shown", "Photo" in rule.words()); org.junit.Assert.assertFalse("and does not move", moving())
    }
}

/** Two pictures, red and green, each a fifth of a second: 2 x 2 dots. */
private val GIF: ByteArray = run {
    fun frame(colour: Int) = byteArrayOf(0x21, 0xF9.toByte(), 4, 0, 20, 0, 0, 0, 0x2C, 0, 0, 0, 0, 2, 0, 2, 0, 0, 2, 2) + (if (colour == 0) byteArrayOf(0x84.toByte(), 0x51) else byteArrayOf(0x8C.toByte(), 0x53)) + 0
    "GIF89a".encodeToByteArray() + byteArrayOf(2, 0, 2, 0, 0x80.toByte(), 0, 0, 200.toByte(), 30, 30, 30, 160.toByte(), 60) + byteArrayOf(0x21, 0xFF.toByte(), 11) + "NETSCAPE2.0".encodeToByteArray() + byteArrayOf(3, 1, 0, 0, 0) + frame(0) + frame(1) + 0x3B
}

/** The phone's gallery as MediaStore takes new things in. */
class PhoneAlbum : ContentProvider() {
    class Row(val id: Long, val name: String, val type: String, val folder: String, @Volatile var pending: Boolean)
    val rows = java.util.concurrent.CopyOnWriteArrayList<Row>()
    @Volatile var full = false
    lateinit var dir: File
    fun file(id: Long) = File(dir, "$id")
    override fun onCreate() = true
    override fun insert(uri: Uri, v: ContentValues?): Uri { val id = System.nanoTime(); rows += Row(id, v!!.getAsString("_display_name"), v.getAsString("mime_type"), v.getAsString("relative_path"), v.getAsInteger("is_pending") == 1); return ContentUris.withAppendedId(uri, id) }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor { if (full) throw java.io.FileNotFoundException("no room"); return ParcelFileDescriptor.open(file(ContentUris.parseId(uri)), ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE) }
    override fun update(uri: Uri, v: ContentValues?, selection: String?, args: Array<out String>?): Int { val id = ContentUris.parseId(uri); rows.first { it.id == id }.pending = v!!.getAsInteger("is_pending") == 1; return 1 }
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int { val id = ContentUris.parseId(uri); return if (rows.removeIf { it.id == id }) 1 else 0 }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?): Cursor = MatrixCursor(projection ?: arrayOf("_id"))
    override fun getType(uri: Uri) = rows.find { it.id == ContentUris.parseId(uri) }?.type
}
