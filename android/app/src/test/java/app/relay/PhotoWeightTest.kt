package app.relay

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.media.ExifInterface
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.FileState
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.Attach
import app.relay.ui.CLOSE
import app.relay.ui.decode
import app.relay.ui.inOnePiece
import app.relay.ui.onePiece
import app.relay.work.ShareProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Random

/** How a photo goes: how large, how heavy, under which type, and in HD only where somebody chose it. */
@RunWith(RobolectricTestRunner::class)
class PhotoWeightTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val me get() = e.me.value!!.id
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() {
        relay = Relay()
        other = rule.work { relay.join("Contact", "contact_one") }
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(app.phone, other) }
        rule.see("Chats")
        shadowOf(MimeTypeMap.getSingleton()).apply { addExtensionMimeTypeMapping("jpg", "image/jpeg"); addExtensionMimeTypeMapping("png", "image/png"); addExtensionMimeTypeMapping("webp", "image/webp") }
    }
    @After fun tearDown() { other.close(); app.phone.close(); relay.close() }

    // ---- what is pictured

    /** Like a photo: soft light, shapes with edges, and the grain of a camera. */
    private fun scene(w: Int, h: Int) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
        val c = Canvas(b); val r = Random(7); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, w * 0.3f, h.toFloat(), 0xFF7FA8C9.toInt(), 0xFF3C5A34.toInt(), Shader.TileMode.CLAMP) })
        repeat(400) { p.color = Color.rgb(60 + r.nextInt(150), 60 + r.nextInt(120), 40 + r.nextInt(100)); val x = r.nextFloat() * w; val y = r.nextFloat() * h; c.drawOval(x, y, x + w * 0.05f * r.nextFloat(), y + h * 0.05f * r.nextFloat(), p) }
        val dots = IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h) }
        for (i in dots.indices) { val n = (r.nextGaussian() * 3).toInt(); val d = dots[i]; dots[i] = Color.rgb((Color.red(d) + n).coerceIn(0, 255), (Color.green(d) + n).coerceIn(0, 255), (Color.blue(d) + n).coerceIn(0, 255)) }
        b.setPixels(dots, 0, w, 0, 0, w, h); b.setHasAlpha(false)
    }
    /** Like a page of a screen: even ground and letters. */
    private fun screen(w: Int, h: Int) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
        val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 34f; color = Color.rgb(30, 30, 30) }
        c.drawColor(Color.rgb(250, 247, 240)); var y = 60f
        while (y < h) { c.drawText("The boat leaves at half past seven, bring a coat", 40f, y, p); y += 58f }
        b.setHasAlpha(false)
    }
    private fun keep(name: String, b: Bitmap): Uri {
        val f = File(app.cacheDir, name)
        f.outputStream().use { b.compress(if (name.endsWith("png")) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 95, it) }
        rule.runOnUiThread { ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)) } // its first use loads parts of Java, which only the main thread finds here
        return Uri.fromFile(f)
    }
    private fun jpeg82(b: Bitmap) = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 82, it) }.size()
    private fun goes(u: Uri, hd: Boolean = false): Pair<FileRow, ByteArray> = rule.work { Attach.file(app, e, Attach.look(app, u), hd = hd).let { f -> f to e.media.open(f).use { it.readBytes() } } }
    private fun open(b: ByteArray) = BitmapFactory.decodeByteArray(b, 0, b.size)!!

    // ---- how large

    @Test fun howLargeAPictureGoes() {
        assertEquals("a photo of a camera", 2048 to 1536, Attach.fit(4000, 3000, 2048, 1080))
        assertEquals("the same in HD", 4000 to 3000, Attach.fit(4000, 3000, 4096, 1440))
        assertEquals("a small one stays as it is", 640 to 480, Attach.fit(640, 480, 2048, 1080))
        assertEquals("a page of the screen keeps every dot", 1080 to 2340, Attach.fit(1080, 2340, 2048, 1080))
        assertEquals("a page of three screens keeps every dot", 1080 to 7_000, Attach.fit(1080, 7_000, 2048, 1080))
        assertEquals("a long page stays readable", 983 to 8_192, Attach.fit(1080, 9_000, 2048, 1080))
        for ((w, h) in listOf(1080 to 40_000, 12_000 to 9_000, 65_000 to 400, 400 to 65_000, 30_000 to 30_000, 1 to 65_000, 16_000 to 2_500)) for ((side, least) in listOf(2048 to 1080, 4096 to 1440)) {
            val (x, y) = Attach.fit(w, h, side, least)
            assertTrue("$w x $h goes as $x x $y: more dots than the other phone opens", x.toLong() * y <= 16_800_000)
            assertTrue("$w x $h goes as $x x $y: longer than a phone with Android 8 and version 1.1.0 draws", x in 1..8_192 && y in 1..8_192)
            assertTrue("$w x $h goes as $x x $y: larger than it is", x <= w && y <= h)
        }
    }

    /** In a chat a picture is drawn as it was opened: never longer than the phone draws in one piece. */
    @Test fun noPictureOfAPageIsLongerThanThePhoneDraws() {
        assertEquals(4096, inOnePiece(26)); assertEquals(4096, inOnePiece(27)); assertEquals("the system divides it itself", Int.MAX_VALUE, inOnePiece(28))
        val whole = onePiece; val out = java.io.ByteArrayOutputStream(); Bitmap.createBitmap(300, 2001, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, out)
        try {
            for ((most, long) in listOf(4096 to 2001..2001, 2000 to 1000..1001, 600 to 500..501)) {
                onePiece = most; val b = decode({ out.toByteArray().inputStream() }, 720)!!
                assertTrue("a chip that takes $most: ${b.width} x ${b.height}", b.height in long)
            }
            assertEquals("looked at closely it is divided, and keeps every dot", 2001, decode({ out.toByteArray().inputStream() }, 720, CLOSE)!!.height)
        } finally { onePiece = whole }
    }

    // ---- how heavy, and as what

    @Test fun aPhotoTakesClearlyLessRoomThanBefore() {
        val b = scene(3000, 2000)
        val (f, bytes) = goes(keep("scene.jpg", b))
        val before = jpeg82(Bitmap.createScaledBitmap(b, 2048, 1365, true))
        assertEquals("image/WebP", f.mime)
        assertEquals("no name, or it would be found and listed under it", "", f.name)
        assertEquals("as large as it says", 2048 to 1365, f.width to f.height)
        open(bytes).let { assertEquals(2048 to 1365, it.width to it.height) }
        assertTrue("${bytes.size} bytes, before $before", bytes.size < before * 0.85)
    }

    @Test fun aPageOfTheScreenStaysAsItIsToTheDot() {
        val b = screen(1080, 2340)
        val (_, bytes) = goes(keep("page.png", b))
        val there = open(bytes)
        assertEquals(1080 to 2340, there.width to there.height)
        val want = IntArray(1080 * 2340).also { b.getPixels(it, 0, 1080, 0, 0, 1080, 2340) }; val got = IntArray(want.size).also { there.getPixels(it, 0, 1080, 0, 0, 1080, 2340) }
        assertEquals("dots that changed", 0, want.indices.count { want[it] != got[it] })
        assertTrue("${bytes.size} bytes, before ${jpeg82(b)}", bytes.size < jpeg82(b))
    }

    @Test fun aTurnedPhotoStandsUprightAndSaysNoPlace() {
        val u = keep("turned.jpg", scene(1200, 800))
        ExifInterface(u.path!!).apply { setAttribute(ExifInterface.TAG_ORIENTATION, "6"); setAttribute(ExifInterface.TAG_GPS_LATITUDE, "10/1,30/1,0/1"); setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N"); setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "20/1,15/1,0/1"); setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "E"); saveAttributes() }
        assertTrue("the original tells the place", Attach.placed(app, Attach.look(app, u)))
        val (f, bytes) = goes(u)
        assertEquals(800 to 1200, f.width to f.height)
        open(bytes).let { assertEquals("upright for everybody", 800 to 1200, it.width to it.height) }
        val chunks = bytes.toString(Charsets.ISO_8859_1)
        assertFalse("nothing of the camera's notes goes along", "EXIF" in chunks || "Exif" in chunks || "XMP " in chunks)
    }

    // ---- pictures that move

    private fun le(n: Int, bytes: Int) = ByteArray(bytes) { (n shr (8 * it)).toByte() }
    private fun chunk(name: String, b: ByteArray) = name.encodeToByteArray() + le(b.size, 4) + b + ByteArray(b.size % 2)
    /** A WebP of [colours], one after the other, put together by hand: Android can read such files, not write them. */
    private fun film(vararg colours: Int): ByteArray {
        val parts = colours.map { x -> ByteArrayOutputStream().also { Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(x) }.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 50, it) }.toByteArray().let { it.copyOfRange(12, it.size) } }
        val size = le(63, 3) + le(47, 3)
        val all = chunk("VP8X", byteArrayOf(2, 0, 0, 0) + size) + chunk("ANIM", le(0, 4) + le(0, 2)) + parts.map { chunk("ANMF", le(0, 6) + size + le(100, 3) + byteArrayOf(0) + it) }.reduce(ByteArray::plus)
        return "RIFF".encodeToByteArray() + le(all.size + 4, 4) + "WEBP".encodeToByteArray() + all
    }
    @Test fun aWebpThatMovesGoesAsItIsAndAStillOneAsAPhoto() {
        val moving = film(Color.RED, Color.GREEN)
        val f = File(app.cacheDir, "moves.webp").apply { writeBytes(moving) }
        val (sent, bytes) = goes(Uri.fromFile(f))
        assertTrue("every picture of it", moving.contentEquals(bytes))
        assertEquals("the type that makes it move, also on phones with the version before", "image/webp", sent.mime)
        val still = File(app.cacheDir, "still.webp").apply { outputStream().use { screen(500, 300).compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 50, it) } }
        assertFalse(Attach.moving(Attach.look(app, Uri.fromFile(still))))
        assertEquals("image/WebP", goes(Uri.fromFile(still)).first.mime)
    }

    /** Android looks for apps letter by letter: one that asks for "image/webp" would not be offered for "image/WebP". */
    @Test fun outsideTheAppAPhotoHasTheTypeAllOthersWrite() {
        val f = goes(keep("scene.jpg", scene(400, 300))).first
        while (shadowOf(app).nextStartedActivity != null) { }
        ShareProvider.send(app, listOf(Triple("photo", f.mime) { e.media.open(f) }))
        @Suppress("DEPRECATION") val sent = shadowOf(app).nextStartedActivity!!.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals("shared", "image/webp", sent.type)
        @Suppress("DEPRECATION") val u = sent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!
        assertEquals("asked of the file itself", "image/webp", app.contentResolver.getType(u))
        ShareProvider.view(app, "photo", f.mime) { e.media.open(f) }
        @Suppress("DEPRECATION") val seen = shadowOf(app).nextStartedActivity!!.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals("opened with another app", "image/webp", seen.type)
    }

    @Test fun whatIsNothingInAPictureIsWhite() {
        val b = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).apply { Canvas(this).drawRect(0f, 0f, 100f, 200f, Paint().apply { color = Color.RED }) }
        val seen = open(goes(keep("cut.png", b)).second)
        assertEquals("on white, never on black", Color.WHITE, seen.getPixel(200, 100) or 0x030303)
        assertTrue("what is there stays", Color.red(seen.getPixel(50, 100)) > 240 && Color.blue(seen.getPixel(50, 100)) < 16)
    }

    // ---- HD for one sending

    private fun pick(u: Uri) {
        rule.toAndroidsPictures()
        var i: Intent? = null
        rule.holds("a picker opens") { i = shadowOf(rule.activity).nextStartedActivityForResult?.intent; i != null }
        rule.runOnUiThread { shadowOf(rule.activity).receiveResult(i!!, Activity.RESULT_OK, Intent().setData(u)) }
        rule.see("Add words")
    }
    private fun chip(says: String) = rule.onAllNodes(hasText(says, substring = true))
    private fun wide(n: Int): Int = rule.work {
        fun all() = other.e.dao.latest(me, 10).flatMap { it.files }.filter { it.kind == FileKind.IMAGE }
        until("picture $n", 40) { all().size == n }
        val f = all().maxBy { it.id }
        other.e.media.fetch(f.id); until("its file") { all().first { it.id == f.id }.state == FileState.READY }
        open(other.e.media.open(all().first { it.id == f.id }).use { it.readBytes() }).width
    }

    @Test fun hdIsChosenForOneSendingAndTheNextStartsAsUsual() {
        val u = keep("wide.jpg", scene(3000, 2000))
        rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("Message")
        pick(u)
        rule.holds("the size is said") { chip("Standard · about").fetchSemanticsNodes(false).isNotEmpty() }
        chip("Standard · about").onFirst().performClick()
        rule.holds("HD with its own size") { chip("HD · about").fetchSemanticsNodes(false).isNotEmpty() }
        rule.tap("Send")
        assertEquals("in HD every dot goes", 3000, wide(1))
        assertFalse("the setting for all stays as it was", e.settings.value.bestQuality)
        rule.see("Message"); pick(keep("wide.jpg", scene(3000, 2000))) // a file is taken for a photo of the app's own camera, and goes once it is sent
        rule.holds("the next sending starts as usual") { chip("Standard").fetchSemanticsNodes(false).isNotEmpty() }
        rule.tap("Send")
        assertEquals("the usual size", 2048, wide(2))
    }

    @Test fun whoAlwaysSendsInHdStartsWithIt() {
        rule.work { e.save { it.copy(bestQuality = true) } }
        rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("Message")
        pick(keep("wide.jpg", scene(3000, 2000)))
        rule.holds("HD") { chip("HD").fetchSemanticsNodes(false).isNotEmpty() }
        chip("HD").onFirst().performClick()
        rule.holds("this one as usual") { chip("Standard").fetchSemanticsNodes(false).isNotEmpty() }
        rule.tap("Send")
        assertEquals(2048, wide(1))
        assertTrue("the setting for all stays as it was", e.settings.value.bestQuality)
    }

    /** The size comes a moment after the page. A finger that is on its way to "View once" must still find it there. */
    @Test fun theOtherButtonsStayWhereTheyAreWhenTheSizeComes() {
        val shelf = org.robolectric.Robolectric.buildContentProvider(PhoneShelf::class.java).create("media").get().also { it.dir = File(app.cacheDir, "shelf").apply { mkdirs() }; it.put(1, 1200, "Camera") }
        val gate = java.util.concurrent.CountDownLatch(1); shelf.gate = gate
        fun left() = rule.onAllNodes(hasText("View once")).onFirst().fetchSemanticsNode().boundsInRoot.left / app.resources.displayMetrics.density
        rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("Message")
        pick(android.content.ContentUris.withAppendedId(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, 1)); rule.see("View once")
        assertTrue("not weighed yet", chip("about").fetchSemanticsNodes(false).isEmpty())
        val before = left(); gate.countDown()
        rule.holds("the size is there") { chip("Standard · about").fetchSemanticsNodes(false).isNotEmpty() }
        assertEquals("it stays under the finger", before, left(), 24f)
    }

    /** What the button says must be about true, or nobody can choose by it. */
    @Test fun theSizeOnTheButtonIsAboutRight() {
        for ((name, b) in listOf("wide.jpg" to scene(3000, 2000), "tall.jpg" to scene(1500, 2600), "small.jpg" to scene(600, 400), "page.png" to screen(1080, 2340))) {
            val u = keep(name, b); val said = rule.work { Attach.weigh(app, Attach.look(app, u)) }!!
            for (hd in listOf(false, true)) { val real = goes(u, hd).second.size; println("$name HD $hd: said ${said.of(hd)}, it is $real"); assertTrue("$name: said ${said.of(hd)}, it is $real (HD: $hd)", said.of(hd) in real / 2..real * 2) }
            assertTrue("$name: HD is not the smaller one", said.best >= said.usual)
            assertEquals("half of the picture, about half of the bytes", said.usual / 2, said.of(false, 0.5f))
        }
    }

    /** Like the page that went on a phone on 26 December: numbered lines, an even ground, a dark strip above and one below. The button said 88 kB, and 200 kB went. */
    private fun numbered(h: Int) = Bitmap.createBitmap(1080, h, Bitmap.Config.ARGB_8888).also { b ->
        val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 34f }
        c.drawColor(Color.rgb(250, 247, 240)); p.color = Color.rgb(30, 30, 30)
        for ((i, y) in (80 until h - 30 step 60).withIndex()) c.drawText("${i + 1}. The boat leaves at half past seven, bring a coat", 50f, y.toFloat(), p)
        p.color = Color.rgb(60, 90, 70); c.drawRect(0f, 0f, 1080f, 30f, p); p.color = Color.rgb(150, 60, 40); c.drawRect(0f, h - 30f, 1080f, h.toFloat(), p); b.setHasAlpha(false)
    }
    /** A page of the screen with a photo in its middle, and nothing at all below. */
    private fun mixed() = numbered(2340).also { b -> Canvas(b).apply { drawBitmap(scene(1000, 700), 40f, 500f, null); drawRect(0f, 1500f, 1080f, 2340f, Paint().apply { color = Color.WHITE }) } }

    /** Six small pieces say little about a page of text: letters stand here and nothing there. So it is weighed as a whole, the way it goes. */
    @Test fun theSizeOnTheButtonIsRightForAPageOfText() {
        val wrong = ArrayList<String>()
        for ((name, b) in listOf("page.png" to numbered(2340), "long.png" to numbered(9000), "mixed.png" to mixed())) {
            val u = keep(name, b); val said = rule.work { Attach.weigh(app, Attach.look(app, u)) }!!
            for (hd in listOf(false, true)) { val real = goes(u, hd).second.size; println("$name HD $hd: said ${said.of(hd)}, it is $real"); if (said.of(hd) !in real * 9L / 10..real * 11L / 10) wrong += "$name (HD: $hd): said ${said.of(hd)}, it is $real" }
        }
        assertEquals("more than a tenth away", emptyList<String>(), wrong)
    }
}
