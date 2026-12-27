package app.relay

import android.app.Activity
import android.app.DownloadManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.relay.core.FileKind
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Theme
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.AppTheme
import app.relay.ui.Downloads
import app.relay.ui.Page
import app.relay.ui.WhereTo
import app.relay.ui.whole
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Saving asks in our own sheet and writes into the downloads by itself; Android's window comes only for another place. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h892dp-xhdpi")
class SavingTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val me get() = e.me.value!!.id
    private lateinit var relay: Relay
    private lateinit var other: Phone

    @Before fun setUp() {
        relay = Relay(); other = rule.work { relay.join("Contact", "contact_one") }
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) }; befriend(app.phone, other) }
        shadowOf(MimeTypeMap.getSingleton()).addExtensionMimeTypeMapping("pdf", "application/pdf")
        Robolectric.setupContentProvider(Drawer::class.java, MediaStore.AUTHORITY); Drawer.files.clear(); Drawer.broken = false; Drawer.gate = null
        rule.see("Chats")
    }
    @After fun tearDown() { other.close(); app.phone.close(); relay.close() }

    private fun comes(text: String, vararg names: String, type: String = "application/pdf"): String {
        val g = rule.work { other.e.chats.send(me, text, names.map { n -> other.e.media.prepare(FileKind.FILE, type, n) { it.write("paper $n".encodeToByteArray()) } }) }
        rule.work { until("the files are here") { e.dao.files(g).let { all -> all.size == names.size && all.all { f -> f.path != null || run { e.media.fetch(f.id); false } } } } }
        rule.runOnUiThread { rule.activity.nav!!.talk(other.id) }; rule.see(text); return g
    }
    private fun menu(text: String, deed: String) { rule.see(text).performTouchInput { longClick() }; rule.tap(deed) }
    private fun asked(): Intent { var i: Intent? = null; rule.holds("Android asks for a place") { i = shadowOf(rule.activity).nextStartedActivityForResult?.intent ?: i; i != null }; return i!! }

    @Test fun aFileGoesToTheDownloads() {
        comes("Here is the deed", "deed.pdf"); menu("Here is the deed", "Save to this phone")
        rule.see("Where should it be saved?"); assertEquals(emptyList<String>(), rule.stumbles()); assertTrue("nothing is made before the answer", Drawer.files.isEmpty())
        rule.tap("In Downloads"); rule.see("Saved in Downloads")
        val (v, f) = Drawer.files.values.single()
        assertEquals("deed.pdf", v.getAsString(MediaStore.MediaColumns.DISPLAY_NAME)); assertEquals("application/pdf", v.getAsString(MediaStore.MediaColumns.MIME_TYPE))
        assertEquals("Download/${app.getString(R.string.app_name)}", v.getAsString(MediaStore.MediaColumns.RELATIVE_PATH)); assertEquals("paper deed.pdf", f.readText())
    }

    private fun opened(): Intent { var i: Intent? = null; rule.holds("an app is opened") { i = shadowOf(rule.activity).nextStartedActivity ?: i; i != null }; return i!! }

    /** A zip, for example, has no app of its own on many phones: then "Open" shows where it lies. */
    @Test fun whatNoAppOpensIsShownInTheDownloads() {
        comes("Here is the deed", "deed.pdf"); menu("Here is the deed", "Save to this phone"); rule.tap("In Downloads"); rule.see("Saved in Downloads"); rule.tap("Open")
        assertEquals(DownloadManager.ACTION_VIEW_DOWNLOADS, opened().action); rule.gone("No app on this phone opens this kind of file.")
    }

    /** The notice offers to open the file. */
    @Test fun whatWasSavedIsOpenedAtOnce() {
        neighbour(app, "org.cork", "Cork", Intent.ACTION_VIEW, type = "application/pdf")
        comes("Here is the deed", "deed.pdf"); menu("Here is the deed", "Save to this phone"); rule.tap("In Downloads"); rule.see("Saved in Downloads"); rule.shot("saving/notice"); rule.tap("Open")
        val i = opened(); assertEquals("org.cork", i.component!!.packageName); assertEquals("application/pdf", i.type); assertTrue("it may read the file", i.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals("paper deed.pdf", app.contentResolver.openInputStream(i.data!!)!!.use { it.readBytes().decodeToString() }); rule.gone("Saved in Downloads")
    }

    /** Opening it is only an offer. */
    @Test fun theNoticeGoesByItself() {
        comes("Here is the deed", "deed.pdf"); menu("Here is the deed", "Save to this phone"); rule.tap("In Downloads"); rule.see("Saved in Downloads")
        rule.mainClock.advanceTimeBy(6_000); rule.see("Saved in Downloads"); rule.mainClock.advanceTimeBy(3_000); rule.gone("Saved in Downloads"); assertNull(shadowOf(rule.activity).nextStartedActivity)
    }

    /** Android's window answers when the menu of the message is long gone. */
    @Test fun aFileGoesToAnotherPlace() {
        comes("Here is the deed", "deed.pdf"); menu("Here is the deed", "Save to this phone"); rule.tap("Another place")
        val i = asked(); assertEquals(Intent.ACTION_CREATE_DOCUMENT, i.action); assertEquals("deed.pdf", i.getStringExtra(Intent.EXTRA_TITLE)); assertEquals("Android is told what it is", "application/pdf", i.type); assertTrue("the lock knows", app.graph.lock.tripping)
        val to = File(app.cacheDir, "copy.pdf")
        rule.runOnUiThread { shadowOf(rule.activity).receiveResult(i, Activity.RESULT_OK, Intent().setData(Uri.fromFile(to))) }
        rule.holds("it is written") { to.exists() && to.readText() == "paper deed.pdf" }; rule.see("Saved"); assertFalse(app.graph.lock.tripping); assertTrue(Drawer.files.isEmpty())
    }

    /**
     * Below Android 10 the downloads need Android's window, so it comes at once. Its downloads keep the type they are told, whatever the name ends with:
     * a PDF of "any kind" was opened by the calendar, but by no reader.
     */
    @Config(sdk = [28]) @Test fun onOldPhonesAndroidLearnsWhatTheFileIs() {
        comes("Here is the deed", "deed.pdf"); menu("Here is the deed", "Save to this phone")
        val i = asked(); assertEquals(Intent.ACTION_CREATE_DOCUMENT, i.action); assertEquals("deed.pdf", i.getStringExtra(Intent.EXTRA_TITLE)); assertEquals("application/pdf", i.type)
        val to = File(app.cacheDir, "old.pdf"); rule.runOnUiThread { shadowOf(rule.activity).receiveResult(i, Activity.RESULT_OK, Intent().setData(Uri.fromFile(to))) }
        rule.holds("it is written") { to.exists() && to.readText() == "paper deed.pdf" }; rule.see("Saved")
    }

    /** The ending says what a file is only where Android knows it. Else it stays what the sender called it. */
    @Test fun anUnknownEndingKeepsTheTypeItCameWith() {
        comes("Here is the deed", "deed.qqz", type = "application/x-deed"); menu("Here is the deed", "Save to this phone"); rule.tap("Another place")
        val i = asked(); assertEquals("deed.qqz", i.getStringExtra(Intent.EXTRA_TITLE)); assertEquals("application/x-deed", i.type)
        rule.runOnUiThread { shadowOf(rule.activity).receiveResult(i, Activity.RESULT_CANCELED, null) }
        menu("Here is the deed", "Save to this phone"); rule.tap("In Downloads"); rule.see("Saved in Downloads"); assertEquals("application/x-deed", Drawer.files.values.single().first.getAsString(MediaStore.MediaColumns.MIME_TYPE))
    }

    @Test fun aFileIsNeverSavedWithoutAType() {
        fun type(name: String, came: String): String? { Drawer.files.clear(); Downloads.make(app, name, came); return Drawer.files.values.single().first.getAsString(MediaStore.MediaColumns.MIME_TYPE) }
        for (came in listOf("", " ", "*/*", "deed")) for (name in listOf("deed.qqz", "deed", "deed.")) assertEquals("[$name] that came as [$came]", "application/octet-stream", type(name, came))
        assertEquals("the ending is known", "application/pdf", type("deed.PDF", "")); assertEquals("as other apps write it", "application/x-deed", type("deed.qqz", "Application/X-Deed"))
    }

    /** Several go into a folder that Android's window hands over; each is made there as what it is. */
    @Test fun aFolderLearnsWhatEachFileIs() {
        Robolectric.setupContentProvider(Cabinet::class.java, "cabinet.test"); Cabinet.made.clear()
        comes("Both papers", "one.pdf", "two.qqz", type = "application/x-deed"); menu("Both papers", "Save 2 files"); rule.tap("Another place")
        val i = asked(); assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, i.action)
        rule.runOnUiThread { shadowOf(rule.activity).receiveResult(i, Activity.RESULT_OK, Intent().setData(Uri.parse("content://cabinet.test/tree/papers"))) }
        rule.see("Saved 2 files"); assertEquals(mapOf("one.pdf" to "application/pdf", "two.qqz" to "application/x-deed"), Cabinet.made.toMap())
        assertEquals("paper one.pdf", File(app.cacheDir, "cabinet-one.pdf").readText())
    }

    @Test fun whatIsToBeSavedIsRememberedWhileThePhoneIsTurned() {
        comes("Here is the deed", "deed.pdf"); menu("Here is the deed", "Save to this phone"); rule.tap("Another place")
        var code = -1; rule.holds("Android asks for a place") { shadowOf(rule.activity).nextStartedActivityForResult?.let { code = it.requestCode }; code >= 0 }
        rule.activityRule.scenario.recreate(); rule.see("Here is the deed"); val to = File(app.cacheDir, "turned.pdf").apply { delete() }
        rule.runOnUiThread { rule.activity.activityResultRegistry.dispatchResult(code, Activity.RESULT_OK, Intent().setData(Uri.fromFile(to))) }
        rule.holds("it is written") { to.exists() && to.readText() == "paper deed.pdf" }; rule.see("Saved")
    }

    @Test fun theQuestionStaysWhileThePhoneIsTurned() {
        comes("Here is the deed", "deed.pdf"); menu("Here is the deed", "Save to this phone"); rule.see("Where should it be saved?")
        rule.activityRule.scenario.recreate(); rule.see("Where should it be saved?"); rule.tap("In Downloads"); rule.see("Saved in Downloads"); assertEquals("paper deed.pdf", Drawer.files.values.single().second.readText())
    }

    /** From the choice of the place to "Saved" it is never silent, however long it takes. */
    @Test fun aLargeFileSaysThatItTakesAWhile() {
        val g = comes("Here is the deed", "deed.pdf"); rule.work { e.tx { files(g).forEach { update(it.copy(size = 200L shl 20)) } } }
        val gate = CountDownLatch(1); Drawer.gate = gate; menu("Here is the deed", "Save to this phone"); rule.tap("In Downloads"); rule.see("Saving. A large file takes a while.")
        rule.mainClock.advanceTimeBy(30_000); rule.see("Saving. A large file takes a while."); rule.shot("saving/slow"); gate.countDown()
        rule.see("Saved in Downloads"); rule.gone("Saving. A large file takes a while.")
    }

    private fun pending() = Drawer.files.values.map { it.first.getAsInteger(MediaStore.MediaColumns.IS_PENDING) }

    /** If the app is ended in the middle, no cut file is seen in the downloads: Android keeps it hidden, and clears it away. */
    @Test fun nobodySeesAFileBeforeItIsWhole() {
        comes("Here is the deed", "deed.pdf"); val gate = CountDownLatch(1); Drawer.gate = gate; menu("Here is the deed", "Save to this phone"); rule.tap("In Downloads")
        rule.holds("a place is made") { Drawer.files.isNotEmpty() }; assertEquals("hidden while it is written", listOf(1), pending()); assertFalse("Saved in Downloads" in rule.words())
        gate.countDown(); rule.see("Saved in Downloads"); assertEquals(listOf(0), pending())
    }

    @Test fun aFileThatIsNotFinishedIsTakenAway() = runBlocking {
        val ok = Downloads.make(app, "one.txt", "text/plain"); whole(app, ok) { it.write(1) }; assertEquals(listOf(0), pending()); Drawer.files.clear()
        val full = Downloads.make(app, "two.txt", "text/plain"); assertTrue(runCatching { whole(app, full) { it.write(1); throw java.io.IOException("full") } }.isFailure); assertTrue("the phone is full", Drawer.files.isEmpty())
        val left = Downloads.make(app, "three.txt", "text/plain"); val begun = CompletableDeferred<Unit>()
        val job = launch(Dispatchers.Default) { whole(app, left) { it.write(1); begun.complete(Unit); awaitCancellation() } }
        begun.await(); job.cancelAndJoin(); assertTrue("the work was given up", Drawer.files.isEmpty())
    }

    @Test fun severalFilesGoTogether() {
        comes("Both papers", "one.pdf", "two.pdf"); menu("Both papers", "Save 2 files"); rule.tap("In Downloads"); rule.see("Saved 2 files in Downloads")
        rule.tap("Open"); assertEquals("several are shown where they lie", android.app.DownloadManager.ACTION_VIEW_DOWNLOADS, opened().action)
        assertEquals(setOf("paper one.pdf", "paper two.pdf"), Drawer.files.values.map { it.second.readText() }.toSet()); assertEquals(listOf(0, 0), pending())
    }

    @Test fun whatDoesNotBecomeWholeIsTakenAway() {
        comes("Here is the deed", "deed.pdf"); Drawer.broken = true; menu("Here is the deed", "Save to this phone"); rule.tap("In Downloads")
        rule.see("It could not be saved."); assertTrue("no half file stays", Drawer.files.isEmpty()); assertFalse("Saved in Downloads" in rule.words())
    }

    @Test fun aChatIsExportedToTheDownloads() {
        comes("Here is the deed", "deed.pdf"); rule.runOnUiThread { rule.activity.nav!!.go(Page.Info(other.id)) }
        rule.tap("Export the chat"); rule.tap("In Downloads"); rule.see("The chat was exported to Downloads.")
        val (v, f) = Drawer.files.values.single(); assertTrue(v.getAsString(MediaStore.MediaColumns.DISPLAY_NAME).endsWith(" chat.zip"))
        assertTrue("a whole zip", java.util.zip.ZipFile(f).use { z -> z.entries().asSequence().any { it.name == "chat.txt" } }); assertEquals(listOf(0), pending())
    }

    private fun look(name: String, theme: Int) {
        rule.runOnUiThread { rule.activity.setContentView(androidx.compose.ui.platform.ComposeView(rule.activity).apply { setContent { AppTheme(theme) { WhereTo({}, {}) {} } } }) }
        rule.see("Where should it be saved?"); rule.shot("saving/$name"); assertEquals(emptyList<String>(), rule.stumbles()); assertEquals(emptyList<String>(), rule.crooked())
    }
    @Test fun looksByDay() = look("day", Theme.LIGHT)
    @Test fun looksByNight() = look("night", Theme.DARK)
    @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 2f) @Test fun looksSmallWithLargeText() = look("small-large", Theme.LIGHT)
    @Config(qualifiers = "w892dp-h412dp-land-xhdpi") @Test fun looksLyingDown() = look("lying", Theme.DARK)
    @Config(qualifiers = "w1280dp-h800dp-land-mdpi") @Test fun looksOnATablet() = look("tablet", Theme.LIGHT)
}

/** Stands in for a folder of another app: the name and the type of each file that is made in it. */
class Cabinet : ContentProvider() {
    companion object { val made = ConcurrentHashMap<String, String>() }
    override fun onCreate() = true
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        if (method != "android:createDocument") return Bundle()
        val name = extras!!.getString(DocumentsContract.Document.COLUMN_DISPLAY_NAME)!!; made[name] = extras.getString(DocumentsContract.Document.COLUMN_MIME_TYPE)!!
        return Bundle().apply { putParcelable("uri", Uri.parse("content://cabinet.test/tree/papers/document/$name")) }
    }
    override fun openFile(u: Uri, mode: String): ParcelFileDescriptor = ParcelFileDescriptor.open(File(context!!.cacheDir, "cabinet-" + u.lastPathSegment).apply { delete(); createNewFile() }, ParcelFileDescriptor.MODE_READ_WRITE)
    override fun getType(u: Uri) = made[u.lastPathSegment]
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): android.database.Cursor? = null
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}

/** Stands in for Android's list of files. */
class Drawer : ContentProvider() {
    companion object { val files = ConcurrentHashMap<String, Pair<ContentValues, File>>(); @Volatile var broken = false; /** Closed: nothing can be written yet. */ @Volatile var gate: CountDownLatch? = null }
    override fun onCreate() = true
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): android.database.Cursor? = null
    override fun getType(u: Uri): String? = files[u.lastPathSegment]?.first?.getAsString(MediaStore.MediaColumns.MIME_TYPE)
    override fun insert(u: Uri, v: ContentValues?): Uri { val id = (files.size + 1).toString(); files[id] = v!! to File(context!!.cacheDir, "drawer-$id").apply { delete(); createNewFile() }; return Uri.withAppendedPath(u, id) }
    override fun openFile(u: Uri, mode: String): ParcelFileDescriptor = gate?.await(60, TimeUnit.SECONDS).let { ParcelFileDescriptor.open(files[u.lastPathSegment]!!.second, if (broken) ParcelFileDescriptor.MODE_READ_ONLY else ParcelFileDescriptor.MODE_READ_WRITE) }
    override fun delete(u: Uri, s: String?, a: Array<String>?) = if (files.remove(u.lastPathSegment) != null) 1 else 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?): Int { val x = files[u.lastPathSegment] ?: return 0; v?.let(x.first::putAll); return 1 }
}
