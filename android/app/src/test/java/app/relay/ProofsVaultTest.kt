package app.relay

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import android.webkit.MimeTypeMap
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import app.relay.core.Relay
import app.relay.core.Vault
import app.relay.core.VaultItem
import app.relay.core.VaultKind
import app.relay.ui.Page
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.time.Duration

/** The vault as the person uses it: things in and out, folders, locking by itself, and what it says about hiding. */
@RunWith(RobolectricTestRunner::class)
class ProofsVaultTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val vault get() = app.graph.vault
    private lateinit var relay: Relay

    @Before fun setUp() {
        relay = Relay()
        rule.work { app.phone.e.wanted.value = true; app.phone.e.account.join(relay.door(), "local_user", "Local User"); app.phone.e.save { it.copy(introDone = true) } }
        rule.see("Chats")
        shadowOf(MimeTypeMap.getSingleton()).apply { addExtensionMimeTypeMapping("jpg", "image/jpeg"); addExtensionMimeTypeMapping("mp4", "video/mp4"); addExtensionMimeTypeMapping("pdf", "application/pdf") }
        rule.work { vault.create("481516") }
        rule.runOnUiThread { rule.activity.nav!!.go(Page.Vault) }
        rule.see("Nothing here yet")
    }
    @After fun tearDown() { app.phone.close(); relay.close() }

    private fun waitFor(what: String, ok: () -> Boolean) = try { rule.waitUntil(20_000) { rule.waitForIdle(); ok() } } catch (x: Throwable) { throw AssertionError("$what. There is: ${rule.words()}", x) }
    private fun items(folder: Long = 0): List<VaultItem> = rule.work { vault.space!!.dao.items(folder, -1, "").first() }

    private fun source(name: String, bytes: ByteArray) = File(app.cacheDir, name).apply { writeBytes(bytes) }
    private fun words(name: String) = source(name, "VERYPRIVATEWORDS $name ".repeat(200).encodeToByteArray())

    /** Android's own picker hands these back. */
    private fun answer(vararg uris: Uri) {
        var i: Intent? = null
        rule.waitUntil(10_000) { rule.waitForIdle(); i = shadowOf(rule.activity).nextStartedActivityForResult?.intent; i != null }
        rule.runOnUiThread { shadowOf(rule.activity).receiveResult(i!!, Activity.RESULT_OK, Intent().setData(uris.single())) }
        rule.waitForIdle()
    }
    private fun add(kind: String, f: File) { rule.tap("Add"); rule.tap(kind); answer(Uri.fromFile(f)) }

    /** 182, 183, 188: a picture, a video and a document go in encrypted, and come out again as they were. */
    @Test fun picturesVideosAndDocumentsGoInAndOut() {
        val photo = File(app.cacheDir, "beach.jpg").apply { outputStream().use { Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF2E6F95.toInt()) }.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
        val video = words("clip.mp4")
        val doc = words("notes.pdf")
        add("Photos and videos from this phone", photo)
        rule.see("Photo beach.jpg")
        add("Photos and videos from this phone", video)
        rule.see("Video clip.mp4")
        add("Documents", doc)
        rule.see("notes.pdf")
        val all = items().associateBy { it.title }
        assertEquals(listOf(VaultKind.PHOTO, VaultKind.VIDEO, VaultKind.DOCUMENT), listOf("beach.jpg", "clip.mp4", "notes.pdf").map { all.getValue(it).kind })
        assertNotNull("a small picture of the photo", all.getValue("beach.jpg").thumb)
        for (f in listOf(photo, video, doc)) assertArrayEquals(f.name, f.readBytes(), vault.open(all.getValue(f.name)).use { it.readBytes() })
        val stored = File(app.phone.root, "vault").walkTopDown().filter { it.isFile }.toList()
        assertTrue("files were written", stored.size >= 4)
        assertTrue("nothing readable lies in the vault", stored.none { "VERYPRIVATEWORDS" in it.readBytes().decodeToString() })

        val out = File(app.cacheDir, "copy.pdf")
        rule.tap("notes.pdf"); rule.tap("More"); rule.tap("Save a readable copy"); rule.tap("Another place"); answer(Uri.fromFile(out))
        rule.see("A readable copy is saved")
        assertArrayEquals("the copy is the document", doc.readBytes(), out.readBytes())
    }

    /** The vault waits for the person only if they really go to the other app: whoever closes the question leaves it as any other time. */
    @Test fun aDocumentIsOpenedWithAnotherApp() {
        neighbour(app, "org.cork", "Cork", Intent.ACTION_VIEW); neighbour(app, "org.wool", "Wool", Intent.ACTION_VIEW)
        add("Documents", words("deed.pdf"))
        rule.tap("deed.pdf"); rule.tap("More"); rule.tap("Open with another app"); rule.see("Open with"); rule.see("Wool")
        assertFalse(app.graph.vaultStays)
        rule.tap("Close"); rule.gone("Wool"); assertFalse("nobody left", app.graph.vaultStays)
        rule.tap("More"); rule.tap("Open with another app"); rule.tap("Wool") // the document stayed open
        waitFor("it is opened") { app.graph.vaultStays }
    }

    /** 187: folders are made, filled, renamed and removed; removing one keeps what was in it. */
    @Test fun foldersKeepThingsApart() {
        rule.tap("More"); rule.tap("New folder"); rule.write("Name of the folder", "Taxes"); rule.tap("Save")
        rule.see("Taxes")
        add("Documents", words("form.pdf"))
        rule.tap("form.pdf"); rule.tap("More"); rule.tap("Move to a folder"); rule.tap("Taxes")
        waitFor("moved") { items().single().folder != 0L }
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() } // the document stays open while it moves
        rule.gone("form.pdf")
        rule.tap("Taxes")
        rule.see("form.pdf")
        rule.tap("More"); rule.tap("Rename this folder"); rule.write("Name of the folder", "Papers"); rule.tap("Save")
        rule.see("Papers")
        rule.tap("More"); rule.tap("Remove this folder")
        waitFor("back at the top, nothing lost") { items().single().folder == 0L }
        rule.see("form.pdf")
        rule.gone("Papers")
    }

    /** What Android's picker was asked for; the person is still choosing. */
    private fun chosen(): Intent {
        var i: Intent? = null
        rule.waitUntil(10_000) { rule.waitForIdle(); i = shadowOf(rule.activity).nextStartedActivityForResult?.intent; i != null }
        return i!!
    }
    private fun comes(i: Intent, u: Uri) { rule.runOnUiThread { shadowOf(rule.activity).receiveResult(i, Activity.RESULT_OK, Intent().setData(u)) }; rule.waitForIdle() }
    private fun shelf() = Shelf.also { it.files.clear(); it.broken = false; org.robolectric.Robolectric.setupContentProvider(Shelf::class.java, "shelf.test") }

    /** Choosing took so long that the vault locked itself: nothing goes in, and it is said. */
    @Test fun whatIsChosenAfterTheVaultLockedItselfIsNotTakenAndItIsSaid() {
        rule.tap("Add"); rule.tap("Documents")
        val i = chosen()
        rule.work { vault.close() }
        rule.see("digits entered")
        comes(i, Uri.fromFile(words("late.pdf")))
        rule.see("The vault locked itself meanwhile")
        rule.work { vault.unlock("481516") }
        rule.see("Nothing here yet")
        assertTrue(items().isEmpty())
    }

    /** Three are chosen and the second cannot be read: the others go in, it is said, and nobody has to choose them again. */
    @Test fun oneFileThatCannotBeReadDoesNotStopTheOthers() {
        rule.tap("Add"); rule.tap("Documents")
        val i = chosen()
        val all = listOf(words("one.pdf"), File(app.cacheDir, "away.pdf"), words("three.pdf")).map { ClipData.Item(Uri.fromFile(it)) }
        val clip = ClipData("chosen", arrayOf("application/pdf"), all[0]).apply { addItem(all[1]); addItem(all[2]) }
        rule.runOnUiThread { shadowOf(rule.activity).receiveResult(i, Activity.RESULT_OK, Intent().apply { clipData = clip }) }
        rule.see("1 of 3 could not go in. This file cannot be read.")
        assertEquals(listOf("one.pdf", "three.pdf"), items().map { it.title }.sorted())
        rule.shot("vault-one-of-three")
    }

    /** Taken with the vault's own camera and waiting for it to open: one that cannot be read holds up no other, and none goes in twice. */
    @Test fun whatWaitsForTheVaultGoesInOnce() {
        rule.work { vault.close() }; rule.see("digits entered")
        val dir = File(app.noBackupFilesDir, "camera").apply { mkdirs() }
        fun taken(n: Int) = File(dir, "v-${java.util.UUID.randomUUID()}.jpg").also { if (n == 2) it.mkdirs() else it.writeText("photo $n"); it.setLastModified(n * 1000L) } // the second is no file at all
        val (one, two, three) = (1..3).map(::taken)
        rule.work { vault.unlock("481516") }
        rule.see("1 of 3 could not go in")
        waitFor("both are in") { items().size == 2 }
        assertTrue("what went in lies nowhere readable any more", !one.exists() && !three.exists() && two.exists())
        rule.work { vault.close() }; rule.see("digits entered")
        rule.work { vault.unlock("481516") }
        rule.see("This file cannot be read")
        assertEquals("not a second time", 2, items().size)
    }

    /** Nothing more fits into the vault's database, as on a full phone; or it does again. */
    private fun full(on: Boolean) = rule.work {
        val s = vault.space!!
        val db = Vault.Space::class.java.getDeclaredField("db").apply { isAccessible = true }.get(s) as androidx.room.RoomDatabase
        db.runInTransaction { db.openHelper.writableDatabase.query("PRAGMA max_page_count=" + if (on) 1 else 1_000_000).use { it.moveToFirst() } }
    }

    /** On a full phone the app neither ends while a note is written nor closes the page with the words in it. */
    @Test fun aNoteThatCannotBeSavedIsSaidAndStays() {
        rule.tap("Add"); rule.tap("Note")
        full(true)
        val words = "What nobody else knows. ".repeat(1_000)
        rule.write("Note", words)
        rule.see("The note is not saved. This phone is full.")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.see("Leave without saving?"); rule.shot("vault-note-full")
        rule.tap("Stay"); rule.gone("Leave without saving?")
        rule.see("What nobody else knows.")
        full(false)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("kept once there is room") { items().singleOrNull()?.body == words }
        rule.see("Vault")
    }

    /** Locked and opened again while Android's list of files was still there: what is chosen goes into the vault that is open now. */
    @Test fun whatIsChosenGoesIntoTheVaultThatWasOpenedAgain() {
        rule.tap("Add"); rule.tap("Documents")
        val i = chosen()
        rule.work { vault.close() }
        rule.see("digits entered")
        rule.work { vault.unlock("481516") }
        rule.see("Nothing here yet")
        comes(i, Uri.fromFile(words("again.pdf")))
        rule.see("again.pdf")
        assertEquals("again.pdf", items().single().title)
    }

    /** The place for the readable copy was chosen after the vault had locked itself: the empty file Android made there goes again. */
    @Test fun aReadableCopyIntoALockedVaultLeavesNoEmptyFile() {
        val s = shelf()
        add("Documents", words("deed.pdf"))
        rule.tap("deed.pdf"); rule.tap("More"); rule.tap("Save a readable copy"); rule.tap("Another place")
        val i = chosen()
        rule.work { vault.close() }
        rule.see("digits entered")
        s.files += "deed.pdf" // Android makes it before it answers
        comes(i, Uri.parse("content://shelf.test/deed.pdf"))
        rule.see("The vault locked itself meanwhile")
        waitFor("the empty file is gone") { s.files.isEmpty() }
    }

    @Test fun aReadableCopyThatFailsHalfWayIsRemoved() {
        val s = shelf(); s.broken = true
        add("Documents", words("deed.pdf"))
        rule.tap("deed.pdf"); rule.tap("More"); rule.tap("Save a readable copy"); rule.tap("Another place")
        val i = chosen()
        s.files += "deed.pdf"
        comes(i, Uri.parse("content://shelf.test/deed.pdf"))
        waitFor("the cut file is gone") { s.files.isEmpty() }
        rule.see("That did not work. Try again.") // the vault never speaks to the service: a bad network is not to blame
        assertTrue("and nobody says it was saved: ${rule.words()}", "A readable copy is saved" !in rule.words())
        rule.shot("vault-copy-failed")
    }

    /** Some camera apps keep a second copy in the gallery, where everybody finds it: said before the photo is taken. */
    @Test fun theVaultsCameraNamesTheCopyInTheGallery() {
        shadowOf(app).grantPermissions(android.Manifest.permission.CAMERA)
        rule.tap("Add"); rule.tap("Take a photo or video")
        rule.see("gallery")
        rule.shot("vault-camera")
    }

    /** 190: a minute without a touch closes it; a touch starts the minute anew. */
    @Test fun itLocksByItselfWhenNothingHappens() {
        rule.mainClock.advanceTimeBy(40_000)
        rule.onRoot().performTouchInput { click(center) }
        rule.waitForIdle() // the screen takes note of the touch; the hand-moved clock alone would not let it
        rule.mainClock.advanceTimeBy(40_000)
        assertEquals("touched in between", Vault.State.OPEN, vault.state.value)
        rule.mainClock.advanceTimeBy(30_000)
        waitFor("locked by itself") { vault.state.value == Vault.State.LOCKED }
        rule.see("digits entered")
    }

    /** 190: leaving the app closes it at once. */
    @Test fun itLocksWhenTheAppIsLeft() {
        assertEquals(Vault.State.OPEN, vault.state.value)
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        val end = System.currentTimeMillis() + 10_000
        while (vault.state.value != Vault.State.LOCKED && System.currentTimeMillis() < end) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1)); Thread.sleep(50) }
        val process = androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.currentState
        assertEquals("the app on screen: ${app.graph.visible.value}, its process $process, waits for a picker: ${app.graph.vaultStays}", Vault.State.LOCKED, vault.state.value)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.see("digits entered")
    }

    /** 195: hiding is called hiding, never encryption. */
    @Test fun hidingIsNotCalledEncryption() {
        rule.tap("More"); rule.tap("PIN and fingerprint")
        rule.see("This hides; it is not stronger encryption.")
        rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(Page.Settings("privacy")) }
        rule.see("This hides the way in. It does not add encryption.")
    }
}

/** A place for documents, as another app offers it; with [broken] nothing can be written there. */
class Shelf : android.content.ContentProvider() {
    companion object { val files = java.util.concurrent.CopyOnWriteArraySet<String>(); @Volatile var broken = false }
    override fun onCreate() = true
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): android.database.Cursor? = null
    override fun getType(u: Uri) = "application/octet-stream"
    override fun openFile(u: Uri, mode: String): android.os.ParcelFileDescriptor {
        val f = File(context!!.cacheDir, "shelf-" + u.lastPathSegment).apply { createNewFile() }
        return android.os.ParcelFileDescriptor.open(f, if (broken) android.os.ParcelFileDescriptor.MODE_READ_ONLY else android.os.ParcelFileDescriptor.MODE_READ_WRITE)
    }
    override fun call(method: String, arg: String?, extras: android.os.Bundle?): android.os.Bundle? {
        if (method == "android:deleteDocument") @Suppress("DEPRECATION") files -= extras!!.getParcelable<Uri>("uri")!!.lastPathSegment!!
        return android.os.Bundle()
    }
    override fun insert(u: Uri, v: android.content.ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
    override fun update(u: Uri, v: android.content.ContentValues?, s: String?, a: Array<String>?) = 0
}
