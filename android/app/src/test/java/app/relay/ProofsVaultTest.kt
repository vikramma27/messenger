package app.relay

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import android.webkit.MimeTypeMap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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
        rule.tap("notes.pdf"); rule.tap("More"); rule.tap("Save a readable copy"); answer(Uri.fromFile(out))
        rule.see("A readable copy is saved")
        assertArrayEquals("the copy is the document", doc.readBytes(), out.readBytes())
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
        assertEquals("the app on screen: ${app.graph.visible.value}, its process $process, waits for a picker: ${app.graph.vaultStays}, pages open: ${pagesOpen()}", Vault.State.LOCKED, vault.state.value)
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
