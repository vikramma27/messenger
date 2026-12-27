package app.relay

import android.Manifest
import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import app.relay.core.FileKind
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.befriend
import app.relay.core.join
import app.relay.ui.Page
import app.relay.ui.PhoneBook
import app.relay.ui.PhonePictures
import app.relay.ui.Shot
import app.relay.ui.Thumbs
import app.relay.ui.day
import app.relay.ui.Ways
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** Choosing from the phone's pictures and its address book in windows of the app itself; and Android's windows for whoever says no. */
@RunWith(RobolectricTestRunner::class)
class GalleryTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private lateinit var relay: Relay
    private lateinit var other: Phone
    private lateinit var shelf: PhoneShelf

    @Before fun setUp() {
        relay = Relay()
        other = rule.work { relay.join("Contact", "contact_one") }
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(app.phone, other) }
        rule.see("Chats")
        shelf = Robolectric.buildContentProvider(PhoneShelf::class.java).create("media").get()
        shelf.dir = File(app.cacheDir, "shelf").apply { mkdirs() }
        Robolectric.buildContentProvider(PhoneNames::class.java).create("com.android.contacts")
        // Nine pictures, the newest is the widest; every third lies in another folder.
        for (i in 1L..9L) shelf.put(i, 300 + 10 * i.toInt(), if (i % 3 == 0L) "Screens" else "Camera")
    }
    @After fun tearDown() { other.close(); app.phone.close(); relay.close(); RuntimeEnvironment.setQualifiers("notnight") }

    private fun allow(vararg p: String) = shadowOf(app).grantPermissions(*p)
    private fun allowPhotos() = allow(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
    private fun talk() { rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see("Message") }
    private fun gallery() { talk(); rule.tap("Attach"); rule.tap("Gallery") }
    private fun pictures() = rule.onAllNodes(hasContentDescription("Photo, ", substring = true))
    private fun count() = pictures().fetchSemanticsNodes(false).size
    /** Android's question, answered. */
    private fun answer(yes: Boolean, vararg only: String) {
        val q = shadowOf(rule.activity).lastRequestedPermission!!
        val given = q.requestedPermissions.map { yes && (only.isEmpty() || it in only) }
        allow(*q.requestedPermissions.filterIndexed { i, _ -> given[i] }.toTypedArray())
        rule.runOnUiThread { rule.activity.onRequestPermissionsResult(q.requestCode, q.requestedPermissions, given.map { if (it) 0 else -1 }.toIntArray()) }
        rule.waitForIdle()
    }

    @Test fun ourOwnWordsComeBeforeAndroidsQuestion() {
        gallery()
        rule.see("Show your photos here?")
        assertNull("Android has not asked yet", shadowOf(rule.activity).lastRequestedPermission)
        rule.shot("gallery-question")
        rule.tap("Show my photos")
        assertTrue(Manifest.permission.READ_MEDIA_IMAGES in shadowOf(rule.activity).lastRequestedPermission!!.requestedPermissions)
        answer(true)
        rule.holds("the pictures") { count() == 9 }
    }

    @Test fun whoSaysNoGetsAndroidsWindowNowAndLater() {
        gallery(); rule.tap("Show my photos"); shadowOf(rule.activity).let { while (it.nextStartedActivityForResult != null) Unit }
        answer(false)
        rule.holds("Android's window opens") { shadowOf(rule.activity).nextStartedActivityForResult != null }
        assertTrue(Ways.refused(app, Ways.PHOTOS))
        rule.runOnUiThread { rule.activity.nav!!.home() }
        gallery()
        rule.holds("the next time at once") { shadowOf(rule.activity).nextStartedActivityForResult != null }
        rule.gone("Show your photos here?")
    }

    @Test fun theWayBackIsInTheSettings() {
        Ways.refuse(app, Ways.PHOTOS, true); Ways.refuse(app, Ways.PEOPLE, true)
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Settings("storage")) }
        rule.see("Address book in the app"); rule.tap("Photos in the app's own gallery"); answer(true)
        rule.holds("the app's own gallery again") { !Ways.refused(app, Ways.PHOTOS) }
        rule.tap("Address book in the app"); answer(false)
        rule.see("Android does not allow it."); assertTrue("Android said no: it stays as it was", Ways.refused(app, Ways.PEOPLE))
        rule.shot("settings-choosing")
        rule.tap("Photos in the app's own gallery"); rule.holds("and off by choice") { Ways.refused(app, Ways.PHOTOS) }
    }

    @Test fun picturesGoInTheOrderTheyWereTouched() {
        allowPhotos(); gallery()
        rule.holds("nine pictures") { count() == 9 }
        pictures()[4].performClick(); pictures()[0].performClick(); pictures()[2].performClick() // widths 350, 390, 370
        rule.see("3 of 20")
        rule.shot("gallery-chosen")
        pictures()[0].performClick() // out again: the others move up
        rule.see("2 of 20")
        rule.tap("Next")
        rule.see("1 of 2")
        rule.tap("Send")
        fun sent() = e.dao.latest(other.id, 10).filter { it.message.mine }.flatMap { it.files }.filter { it.kind == FileKind.IMAGE }.sortedBy { it.id }
        rule.holds("two pictures, made") { sent().size == 2 && sent().all { it.path != null } }
        assertEquals(listOf(350, 370), sent().map { it.width })
    }

    @Test fun aNewPictureAppearsByItselfAndADeletedOneGoes() {
        allowPhotos(); gallery()
        rule.holds("nine") { count() == 9 }
        pictures()[8].performClick(); rule.see("1 of 20")
        shelf.put(10, 400, "Camera"); app.contentResolver.notifyChange(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, null)
        rule.holds("ten") { count() == 10 }
        rule.see("1 of 20")
        shelf.rows.removeAll { it.id == 1L }; app.contentResolver.notifyChange(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, null)
        rule.holds("the chosen one is gone from the phone and from the choice") { count() == 9 && rule.onAllNodes(hasText("1 of 20")).fetchSemanticsNodes(false).isEmpty() }
    }

    @Test fun anAlbumShowsOnlyItsOwn() {
        allowPhotos(); gallery()
        rule.holds("nine") { count() == 9 }
        rule.tap("All photos and videos")
        rule.see("Screens"); rule.see("Camera"); rule.shot("gallery-albums")
        rule.tap("Screens")
        rule.holds("three") { count() == 3 }
        assertEquals(listOf("Screens" to 3, "Camera" to 6), rule.work { var x = emptyList<Pair<String, Int>>(); PhonePictures.read(app, true) { s -> x = s.albums.map { it.name to it.count } }; x })
    }

    @Test fun aPictureIsHeldToLookAtItAndChosenThere() {
        allowPhotos(); gallery()
        rule.holds("nine") { count() == 9 }
        pictures().onFirst().performTouchInput { longClick() }
        rule.see("Choose this one"); rule.shot("gallery-large")
        rule.tap("Choose this one"); rule.see("Number 1")
        rule.tap("Back"); rule.see("1 of 20")
    }

    /** The large look lies in a window of its own: the clock over it must be seen on its ground, by day and at night. */
    @Test fun theClockIsSeenOverTheHeldPicture() {
        allowPhotos()
        for (night in listOf(false, true)) {
            RuntimeEnvironment.setQualifiers("w411dp-h891dp-" + if (night) "night" else "notnight"); rule.activityRule.scenario.recreate(); rule.runOnUiThread { rule.activity.nav!!.home() }
            gallery(); rule.holds("nine") { count() == 9 }
            pictures().onFirst().performTouchInput { longClick() }; rule.see("Choose this one"); rule.waitForIdle()
            var top = false; var low = false
            rule.runOnUiThread { val w = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!; androidx.core.view.WindowCompat.getInsetsController(w, w.decorView).run { top = isAppearanceLightStatusBars; low = isAppearanceLightNavigationBars } }
            assertEquals("a dark clock on the light ground, night: $night", !night, top); assertEquals("and the signs below, night: $night", !night, low)
            rule.tap("Back"); rule.holds("the grid again") { count() == 9 }; rule.tap("Close")
        }
    }

    @Test fun onlySomePhotosWithAWayToMore() {
        allow(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED); gallery()
        rule.see("You let the app see some photos only."); rule.shot("gallery-some")
        rule.tap("Choose more")
        assertTrue("Android shows its choice again", Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED in shadowOf(rule.activity).lastRequestedPermission!!.requestedPermissions)
    }

    @Test fun theCameraIsTheFirstTile() {
        allowPhotos(); allow(Manifest.permission.CAMERA); gallery()
        rule.holds("nine") { count() == 9 }
        rule.onAllNodes(hasContentDescription("Camera")).onFirst().performClick()
        rule.holds("the way to the camera") { shadowOf(rule.activity).nextStartedActivityForResult?.intent?.action in listOf(MediaStore.ACTION_IMAGE_CAPTURE, MediaStore.ACTION_VIDEO_CAPTURE) }
    }

    @Test fun theTwentyFirstIsRefusedInWords() {
        for (i in 10L..30L) shelf.put(i, 320, "Camera")
        RuntimeEnvironment.setQualifiers("w800dp-h1280dp-notnight"); rule.activityRule.scenario.recreate()
        allowPhotos(); gallery(); rule.holds("all of them") { count() >= 21 }
        for (i in 0 until 21) pictures()[i].performClick()
        rule.see("Up to 20 at once."); rule.see("20 of 20")
    }

    @Test fun aFileThatIsNoPictureGoesAsAFile() {
        shelf.rows.clear(); shelf.rows += PhoneShelf.Row(1, 1, 0, "Camera", 0)
        allowPhotos(); gallery(); rule.holds("it is listed") { count() == 1 }
        pictures()[0].performClick(); rule.tap("Next")
        rule.see("This phone cannot show this picture.")
    }

    @Test fun aPhoneWithoutPicturesOffersTheCamera() {
        shelf.rows.clear(); allowPhotos(); gallery()
        rule.see("Camera"); assertEquals(0, count())
        rule.tap("Close"); rule.see("Message")
    }

    @Test fun aRightThatWasTakenAwayIsAskedForAgain() {
        allowPhotos(); gallery(); rule.holds("nine") { count() == 9 }; rule.tap("Close")
        shadowOf(app).denyPermissions(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
        rule.tap("Attach"); rule.tap("Gallery"); rule.see("Show your photos here?")
    }

    /** Ten thousand: the first ones are there at once, and only what is seen is made. */
    @Test fun tenThousandPicturesAreNotTenThousandLoads() {
        for (i in 10L..10_000L) shelf.rows += PhoneShelf.Row(i, 1, 320, "Camera", 0)
        allowPhotos(); talk(); rule.tap("Attach")
        val t = System.nanoTime(); rule.tap("Gallery")
        rule.holds("pictures are there") { count() > 6 }
        println("ten thousand: there after ${(System.nanoTime() - t) / 1_000_000} ms, small pictures made: ${shelf.made.get()}")
        Thread.sleep(500); rule.waitForIdle()
        assertTrue("made ${shelf.made.get()}", shelf.made.get() < 80)
        assertEquals(10_000, rule.work { var n = 0; PhonePictures.read(app, true) { n = it.all.size }; n })
    }

    /** Far down among very many: a picture that arrives meanwhile, or a new start of the page, must not throw away what is chosen there, nor the place. */
    @Test fun aNewPictureLeavesTheChosenOneAndThePlaceAmongTenThousand() {
        for (i in 10L..10_000L) shelf.rows += PhoneShelf.Row(i, 1, 320, "Camera", 0)
        allowPhotos(); gallery(); rule.holds("pictures are there") { count() > 6 }
        rule.holds("all of them") { runCatching { rule.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasContentDescription("Photo, ", substring = true))).performScrollToIndex(5_000) }.isSuccess }
        pictures()[4].performClick(); rule.see("1 of 20"); val before = days()
        fun same(what: String) { rule.see("1 of 20"); val now = days(); assertTrue("$what: $before were seen, and now $now", now.count { it in before } >= 6) }
        val reads = shelf.lists.get(); shelf.put(10_001, 400, "Camera"); app.contentResolver.notifyChange(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, null)
        rule.holds("the phone was asked again") { shelf.lists.get() > reads }; Thread.sleep(1_500); rule.waitForIdle()
        same("a new picture")
        rule.activityRule.scenario.recreate(); val t = System.nanoTime(); rule.holds("the pictures are back after a new start") { count() > 6 }
        println("ten thousand: back ${(System.nanoTime() - t) / 1_000_000} ms after a new start"); Thread.sleep(500); rule.waitForIdle()
        same("a new start")
    }

    /** In an album, too: the album, the choice and the place come back, and another album begins at its top. */
    @Test fun anAlbumAndItsChoiceComeBackAfterANewStart() {
        for (i in 10L..600L) shelf.rows += PhoneShelf.Row(i, 1, 320, if (i % 2 == 0L) "Screens" else "Camera", 0)
        allowPhotos(); gallery(); rule.holds("pictures are there") { count() > 6 }
        rule.tap("All photos and videos"); rule.tap("Screens"); rule.holds("the album") { count() > 6 }
        rule.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasContentDescription("Photo, ", substring = true))).performScrollToIndex(200); rule.waitForIdle()
        pictures()[4].performClick(); rule.see("1 of 20"); val before = days()
        rule.activityRule.scenario.recreate(); rule.holds("the pictures are back after a new start") { count() > 6 }; Thread.sleep(500); rule.waitForIdle()
        rule.see("Screens"); rule.see("1 of 20"); assertTrue("$before were seen, and now ${days()}", days().count { it in before } >= 6)
        rule.tap("Screens"); rule.tap("Camera"); rule.holds("the top of the other album") { days().firstOrNull().let { it != null && it !in before && it == newest("Camera") } }
        rule.see("1 of 20")
    }

    /** The knot at the edge goes as it came: it stays until nothing of it is seen any more, and is not cut off while it fades. */
    @Test fun theKnotAtTheEdgeFadesAway() {
        android.provider.Settings.Global.putFloat(app.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f); rule.activityRule.scenario.recreate() // with movement, as on most phones
        for (i in 10L..600L) shelf.rows += PhoneShelf.Row(i, 1, 320, "Camera", 0)
        allowPhotos(); gallery(); rule.holds("pictures are there") { count() > 6 }
        fun knot() = rule.onAllNodes(hasContentDescription("Through all pictures"))
        fun there() = knot().fetchSemanticsNodes(false).isNotEmpty()
        pictures()[7].performTouchInput { swipeUp() }; rule.holds("it is there while they move") { there() }
        val before = days(); rule.mainClock.autoAdvance = false
        knot().onFirst().performTouchInput { down(center); repeat(4) { moveBy(Offset(0f, 40f)) } }; rule.mainClock.advanceTimeBy(100)
        val said = rule.words(); assertTrue("the month with its whole year, for \"November 24\" is a day. There is: $said", Regex("[A-Z][a-z]+ 20\\d\\d\\b").containsMatchIn(said))
        knot().onFirst().performTouchInput { up() }
        var ms = 0; while (there() && ms < 5_000) { rule.mainClock.advanceTimeBy(16); ms += 16 }
        rule.mainClock.autoAdvance = true; rule.waitForIdle()
        println("the knot is gone $ms ms after it was let go"); assertTrue("it was drawn", days() != before)
        assertTrue("it stays 1400 ms and fades for 200 more, and was gone after $ms", ms in 1_550..2_500)
    }
    private fun newest(folder: String) = "Photo, " + day(1_700_000_000_000L + shelf.rows.filter { it.folder == folder }.maxOf { it.id } * 86_400_000L)
    private fun days() = pictures().fetchSemanticsNodes(false).map { it.config[SemanticsProperties.ContentDescription].first() }

    /** The phone is turned while a small picture is still on its way: the threads that make them are gone, and nothing falls over. */
    @Test fun aSmallPictureAskedForTooLateIsNoCrash() {
        val t = Thumbs(app, 200); t.close()
        assertNull(rule.work { t.get(Shot(9, false, 0, 0, 0)) })
    }

    // ---- at night, on a small phone, with large text

    @Test fun howItLooks() {
        allowPhotos()
        for ((name, q, letters) in listOf(Triple("day", "w411dp-h891dp-notnight", 1f), Triple("night", "w411dp-h891dp-night", 1f), Triple("small", "w320dp-h569dp-notnight", 1f), Triple("letters", "w360dp-h740dp-notnight", 2f), Triple("lying", "w891dp-h411dp-land-notnight", 1f), Triple("tablet", "w800dp-h1280dp-notnight", 1f))) {
            RuntimeEnvironment.setQualifiers(q); RuntimeEnvironment.setFontScale(letters)
            rule.activityRule.scenario.recreate(); rule.runOnUiThread { rule.activity.nav!!.home() }
            gallery(); rule.holds("pictures, $name") { count() > 1 }
            pictures()[1].performClick(); pictures()[0].performClick(); rule.see("2 of 20"); Thread.sleep(400)
            rule.shot("gallery-$name")
            val seen = android.graphics.BitmapFactory.decodeFile("build/shots/gallery-$name.png"); val round = (26 * letters.coerceIn(1f, 1.5f) * app.resources.displayMetrics.density).toInt()
            for (k in 0..1) { // the letters shrink until they fit, and only the picture says whether they did: digits in the middle, and nothing but the circle above and below them
                val at = pictures()[k].fetchSemanticsNode().positionOnScreen; val gap = (6 * app.resources.displayMetrics.density).toInt(); val x = at.x.toInt() + gap; val y = at.y.toInt() + gap; val edge = round / 8 + 1; val ground = seen.getPixel(x + round / 2, y + edge)
                fun far(c: Int) = maxOf(kotlin.math.abs((c shr 16 and 255) - (ground shr 16 and 255)), kotlin.math.abs((c and 255) - (ground and 255))) > 90
                val rows = (edge until round - edge).filter { r -> (round * 35 / 100..round * 65 / 100).any { far(seen.getPixel(x + it, y + r)) } }
                assertTrue("$name: number ${2 - k} in a circle of $round dots has its ink in the rows $rows", rows.size >= round / 4 && rows.first() > edge + 1 && rows.last() < round - edge - 2)
            }
            rule.tap("Close")
        }
        RuntimeEnvironment.setFontScale(1f)
    }

    // ---- the address book

    @Test fun oneNumberOfTheAddressBookIsChosenInTheApp() {
        rule.runOnUiThread { rule.activity.nav!!.go(Page.GiveCard(other.id)) }
        rule.tap("From your address book"); rule.see("Show your address book here?")
        assertNull(shadowOf(rule.activity).lastRequestedPermission)
        rule.shot("book-question")
        rule.tap("Show my address book"); answer(true)
        rule.see("Guest"); rule.see("Player"); assertFalse("nothing to give", "Host" in rule.words()); rule.shot("book-list")
        rule.write("Name or number", "555 010"); rule.gone("Player"); rule.see("Guest")
        rule.tap("Guest"); rule.see("+1 555 0100"); rule.tap("+1 555 0102")
        rule.see("Check before sending"); rule.see("+1 555 0102")
        assertFalse("nothing goes before Send", e.dao.latest(other.id, 10).any { it.message.mine && "555" in it.message.extra })
        rule.tap("Back"); rule.see("Your address book")
        assertEquals("the same number of two accounts stands there once", listOf("Guest 2", "Player 1", "Contact 1", "Local User 1"), PhoneBook.read(app).map { "${it.name} ${it.numbers.size}" })
    }

    @Test fun whoKeepsTheAddressBookClosedGetsAndroidsWindow() {
        rule.runOnUiThread { rule.activity.nav!!.go(Page.GiveCard(other.id)) }
        rule.tap("From your address book"); rule.tap("Use Android's window")
        rule.holds("Android's list") { shadowOf(rule.activity).nextStartedActivityForResult?.intent?.action == android.content.Intent.ACTION_PICK }
    }
}

/** The phone's list of pictures, as MediaStore answers. */
class PhoneShelf : ContentProvider() {
    class Row(val id: Long, val type: Int, val width: Int, val folder: String, val millis: Long)
    val rows = java.util.Collections.synchronizedList(ArrayList<Row>())
    val made = AtomicInteger()
    /** How often the whole list was asked for. */ val lists = AtomicInteger()
    lateinit var dir: File
    /** Holds back whoever weighs a photo, until a test lets go. */ @Volatile var gate: java.util.concurrent.CountDownLatch? = null
    fun put(id: Long, width: Int, folder: String) { rows += Row(id, 1, width, folder, 0); file(width) }
    private fun file(width: Int): File = if (width == 0) File(dir, "none.jpg").apply { writeText("not a picture") } else File(dir, "$width.jpg").also { f -> if (!f.exists()) f.outputStream().use { o -> Bitmap.createBitmap(width, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.HSVToColor(floatArrayOf(width * 7f % 360, 0.45f, 0.75f))) }.compress(Bitmap.CompressFormat.JPEG, 90, o) }
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)) }
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?): Cursor {
        val id = uri.lastPathSegment?.toLongOrNull(); if (id == null) lists.incrementAndGet()
        val cols = projection ?: arrayOf("_id"); val c = MatrixCursor(cols)
        val films = selection == null || "3" in selection
        synchronized(rows) { rows.sortedByDescending { it.id } }.filter { (id == null || it.id == id) && (films || it.type == 1) }.forEach { r ->
            c.addRow(cols.map { k -> when (k) { "_id" -> r.id; "media_type" -> r.type; "duration" -> r.millis; "datetaken" -> 1_700_000_000_000L + r.id * 86_400_000L; "date_modified" -> 1_700_000_000L; "bucket_id" -> r.folder.hashCode().toLong(); "bucket_display_name" -> r.folder; OpenableColumns.DISPLAY_NAME -> "picture-${r.id}.jpg"; OpenableColumns.SIZE -> file(r.width).length(); else -> null } })
        }
        return c
    }
    private fun of(uri: Uri): File { val id = ContentUris.parseId(uri); return file(rows.first { it.id == id }.width) }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        gate?.let { g -> if (Thread.currentThread().stackTrace.any { "weigh" in it.className || "weigh" in it.methodName }) g.await(30, java.util.concurrent.TimeUnit.SECONDS) }
        return ParcelFileDescriptor.open(of(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun openTypedAssetFile(uri: Uri, mimeTypeFilter: String, opts: Bundle?, signal: CancellationSignal?): AssetFileDescriptor { made.incrementAndGet(); return AssetFileDescriptor(openFile(uri, "r"), 0, AssetFileDescriptor.UNKNOWN_LENGTH) }
    override fun getType(uri: Uri) = "image/jpeg"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
}

/** The phone's address book: Guest has two numbers, one of them twice; Host has none. */
class PhoneNames : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?): Cursor = MatrixCursor(projection ?: arrayOf("lookup", "display_name", "data1")).apply {
        addRow(arrayOf("k1", "Guest", "+1 555 0100")); addRow(arrayOf("k1", "Guest", "+15550100")); addRow(arrayOf("k1", "Guest", "+1 555 0102")); addRow(arrayOf("k2", "Player", "+1 555 0177")); addRow(arrayOf("k3", "Host", null))
        addRow(arrayOf(null, "Contact", "+1 555 0190")); addRow(arrayOf("", "Local User", "+1 555 0191")) // just added: the phone has no key for them yet
    }
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
}
