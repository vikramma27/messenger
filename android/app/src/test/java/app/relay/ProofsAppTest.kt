package app.relay

import android.app.Activity
import android.app.NotificationManager
import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.text.SpannableString
import android.text.style.StyleSpan
import android.webkit.MimeTypeMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.test.core.app.ApplicationProvider
import app.relay.calls.PhoneOutside
import app.relay.core.CallEnd
import app.relay.core.CallRow
import app.relay.core.FileKind
import app.relay.core.FileState
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.SendState
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.foreign
import app.relay.ui.Attach
import app.relay.ui.Page
import app.relay.ui.Shrink
import app.relay.work.Notifier
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowMediaMetadataRetriever
import org.robolectric.shadows.util.DataSource
import java.io.File
import java.time.Duration

/** One requirement, one test: mute, archive, what others see, sending, sharing from outside, storage. By touch where a person touches. */
@RunWith(RobolectricTestRunner::class)
class ProofsAppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val me get() = e.me.value!!.id
    private val android get() = app.getSystemService(NotificationManager::class.java)
    private lateinit var relay: Relay
    private lateinit var b: Phone

    @Before fun setUp() {
        relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true) } }
        b = rule.work { relay.join("Contact", "contact_one") }
        rule.work { befriend(app.phone, b) }
        rule.see("Chats")
        shadowOf(MimeTypeMap.getSingleton()).apply { addExtensionMimeTypeMapping("jpg", "image/jpeg"); addExtensionMimeTypeMapping("gif", "image/gif"); addExtensionMimeTypeMapping("mp4", "video/mp4") }
    }
    @After fun tearDown() { b.close(); app.phone.close(); relay.close() }

    private fun waitFor(what: String, ok: () -> Boolean) = try { rule.waitUntil(20_000) { rule.waitForIdle(); ok() } } catch (x: Throwable) { throw AssertionError("$what. There is: ${rule.words()}", x) }
    /** A moment in which something that should not happen would have happened. */
    private fun moment() { repeat(30) { Thread.sleep(50); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)) }; rule.waitForIdle() }
    private fun go(p: Page) { rule.runOnUiThread { rule.activity.nav!!.home(); rule.activity.nav!!.go(p) }; rule.waitForIdle() }
    private fun home() { rule.runOnUiThread { rule.activity.nav!!.home() }; rule.waitForIdle() }
    private fun talk() { rule.runOnUiThread { rule.activity.nav!!.talk(b.id) }; rule.see("Message") }
    private fun writes(words: String) { rule.work { b.e.chats.send(me, words); until("it arrives") { e.dao.latest(b.id, 20).any { it.message.body == words } } } }
    private fun shown(tag: String) = android.activeNotifications.any { it.tag == tag }

    /** 112: a muted chat stays quiet, its messages, reactions and missed calls; turned back on it speaks again. */
    @Test fun aMutedChatStaysQuiet() {
        writes("Before muting")
        waitFor("a notification while not muted") { shown(b.id) }
        talk()
        rule.tap("More"); rule.tap("Mute"); rule.tap("Until I turn it back on")
        waitFor("muted") { e.dao.chat(b.id)!!.mutedUntil == Long.MAX_VALUE }
        rule.work { e.chats.send(b.id, "Mine"); until("there") { b.text(me).any { it.body == "Mine" } } }
        home()
        android.cancelAll()
        writes("Quietly")
        rule.work { b.e.chats.react(b.text(me).first { it.body == "Mine" }, "👍"); until("the reaction") { e.dao.latest(b.id, 20).any { it.message.body == "Mine" && it.reactions.isNotEmpty() } } }
        PhoneOutside(app.graph).missed(CallRow("call-1", b.id, b.id, false, false, e.now() - 5_000, endedAt = e.now(), end = CallEnd.MISSED, seen = false), "Contact")
        moment()
        assertEquals("nothing at all: ${android.activeNotifications.map { it.tag }}", 0, android.activeNotifications.count { it.tag?.endsWith(b.id) == true })
        rule.work { e.chats.change(b.id) { it.copy(mutedUntil = 0) } }
        writes("Loud again")
        waitFor("a notification again") { shown(b.id) }
    }

    /** 113: put away it leaves the list and waits in the archive; a new message brings it back, unless it is muted. */
    @Test fun archivingPutsAChatAway() {
        writes("Keep this")
        rule.see("Keep this")
        rule.onAllNodes(hasText("Contact")).onFirst().performTouchInput { longClick() }
        rule.tap("Archive")
        waitFor("archived") { e.dao.chat(b.id)!!.archived }
        rule.gone("Keep this")
        rule.tap("Archived")
        rule.see("Keep this")
        writes("Back again")
        waitFor("a new message brings it back") { !e.dao.chat(b.id)!!.archived }
        home()
        rule.see("Back again")
        rule.work { e.chats.change(b.id) { it.copy(archived = true, mutedUntil = Long.MAX_VALUE) } }
        writes("Muted and away")
        moment()
        assertTrue("muted, it stays in the archive", e.dao.chat(b.id)!!.archived)
        rule.gone("Muted and away")
    }

    /** 261: with "online and last seen" off the person does not see the other's either; typing is its own switch. */
    @Test fun lastSeenAndTypingAreSwitchedOffByTouch() {
        talk()
        rule.work { b.e.chats.hereIAm(listOf(me)) }
        rule.see("Online")
        go(Page.Settings("privacy"))
        rule.tap("Online and last seen")
        rule.tap("Typing")
        waitFor("both off") { !e.settings.value.presence && !e.settings.value.typing }
        talk()
        rule.see("Encrypted")
        rule.gone("Online")
    }

    private fun picture(name: String, width: Int): Uri {
        val f = File(app.cacheDir, name)
        f.outputStream().use { Bitmap.createBitmap(width, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF2E6F95.toInt()) }.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        // The first use of the picture library loads parts of Java; from a background thread the test's Java cannot find them and ends the run.
        rule.runOnUiThread { ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)) }
        return Uri.fromFile(f)
    }

    /** Files picked from the gallery, the way Android hands them back. */
    private fun pick(vararg uris: Uri) {
        rule.tap("Attach"); rule.tap("Gallery")
        var i: Intent? = null
        rule.waitUntil(10_000) { rule.waitForIdle(); i = shadowOf(rule.activity).nextStartedActivityForResult?.intent; i != null }
        val data = if (uris.size == 1) Intent().setData(uris[0]) else Intent().apply { clipData = ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } } }
        rule.runOnUiThread { shadowOf(rule.activity).receiveResult(i!!, Activity.RESULT_OK, data) }
        rule.see(if (uris.size > 1) "Words for all of them" else "Add words")
    }

    /** M7: of several pictures one is taken out, the order is changed, and each gets its own words. */
    @Test fun severalPicturesAreSortedAndCaptioned() {
        talk()
        pick(picture("one.jpg", 600), picture("two.jpg", 500), picture("three.jpg", 400))
        rule.see("1 of 3")
        rule.tap("Take this one out")
        rule.see("1 of 2")
        val later = rule.onAllNodes(hasContentDescription("Picture 1 of 2")).onFirst().fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == "Move later" }
        rule.runOnUiThread { later.action() }
        rule.waitForIdle()
        rule.tap("Words for all")
        rule.tap("Picture 1 of 2")
        rule.write("Words for this one", "The first")
        rule.tap("Picture 2 of 2")
        rule.see("2 of 2")
        rule.write("Words for this one", "The second")
        rule.tap("Send")
        fun sent() = e.dao.latest(b.id, 10).filter { it.message.mine && it.files.isNotEmpty() }.reversed()
        waitFor("two pictures, made") { sent().size == 2 && sent().all { it.files.single().path != null } } // until then a stand-in with the size of the small preview
        assertEquals("in the new order, each with its own words", listOf("The first" to 400, "The second" to 500), sent().map { it.message.body to it.files.single().width })
    }

    /** One is taken out while the others are still being opened: they stay pictures. They were taken for unreadable then and went as files, as large as they are. */
    @Test fun aPictureTakenOutWhileTheOthersAreStillBeingOpened() {
        val dir = File(app.cacheDir, "slow").apply { mkdirs() }
        listOf("one.jpg" to 600, "two.jpg" to 500, "three.jpg" to 400).forEach { (n, w) -> File(picture(n, w).path!!).copyTo(File(dir, n), overwrite = true) }
        val gate = CountDownLatch(1)
        Robolectric.buildContentProvider(SlowPictures::class.java).create("slow.pictures").get().apply { this.dir = dir; this.gate = gate }
        talk()
        pick(*listOf("one.jpg", "two.jpg", "three.jpg").map { Uri.parse("content://slow.pictures/$it") }.toTypedArray())
        rule.see("1 of 3")
        rule.tap("Take this one out")
        rule.see("1 of 2")
        gate.countDown()
        waitFor("the small pictures, opened") { rule.onAllNodes(hasContentDescription("Please wait")).fetchSemanticsNodes(false).isEmpty() }
        moment()
        rule.tap("Send")
        fun sent() = e.dao.latest(b.id, 10).filter { it.message.mine && it.files.isNotEmpty() }.flatMap { it.files }
        waitFor("two pictures, made") { sent().size == 2 && sent().all { it.path != null } }
        assertEquals("they go as pictures", listOf(FileKind.IMAGE to 500, FileKind.IMAGE to 400), sent().map { it.kind to it.width })
    }

    /** M6: "Sound off" and the chosen part are kept with the picture, and the encoder is told exactly that. */
    @Test fun aVideoIsCutAndMutedBeforeItGoes() {
        val f = File(app.cacheDir, "clip.mp4").apply { writeBytes(ByteArray(4000) { it.toByte() }) }
        val uri = Uri.fromFile(f)
        ShadowMediaMetadataRetriever.addMetadata(DataSource.toDataSource(app, uri), MediaMetadataRetriever.METADATA_KEY_DURATION, "30000")
        talk()
        pick(uri)
        rule.see("Sound off")
        val sliders = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
        sliders.onLast().performSemanticsAction(SemanticsActions.SetProgress) { it(20_000f) }
        sliders.onFirst().performSemanticsAction(SemanticsActions.SetProgress) { it(5_000f) }
        rule.tap("Sound off")
        rule.see("00:05 – 00:20")
        // The lock takes the page away; what it keeps is what it will send.
        app.graph.lock.shown.value = true; rule.waitForIdle()
        val desk = File(app.noBackupFilesDir, "send-page").listFiles().orEmpty().single()
        val kept = app.graph.secrets.open(desk.readBytes()).decodeToString()
        assertTrue(kept, "\"from\":5000" in kept && "\"to\":20000" in kept && "\"mute\":true" in kept)

        val told = Shrink.item(uri, false, Shrink.Cut(5_000, 20_000, true))
        assertTrue("no sound", told.removeAudio)
        assertEquals(5_000, told.mediaItem.clippingConfiguration.startPositionMs)
        assertEquals(20_000, told.mediaItem.clippingConfiguration.endPositionMs)
        assertFalse("with sound when not asked", Shrink.item(uri, false, Shrink.Cut()).removeAudio)
    }

    /** A quarter of an hour of film is more than the service takes: said before anything goes, with what to do, and the page stays. */
    @Test fun aVideoAboveTheLimitIsRefusedBeforeItGoes() {
        val f = File(app.cacheDir, "long.mp4").apply { java.io.RandomAccessFile(this, "rw").use { it.setLength(3_000_000_000) } } // two hours: about 2.5 GB as it would go
        val uri = Uri.fromFile(f)
        ShadowMediaMetadataRetriever.addMetadata(DataSource.toDataSource(app, uri), MediaMetadataRetriever.METADATA_KEY_DURATION, "7200000")
        talk()
        pick(uri)
        rule.see("Sound off")
        rule.tap("Send")
        rule.see("make it shorter")
        rule.see("Sound off")
        assertTrue("nothing went", rule.work { e.dao.latest(b.id, 5).none { e.dao.files(it.message.guid).isNotEmpty() } })
        f.delete()
    }

    /** B3: view once holds for a moving picture too, and a picture that cannot be read is refused instead of going as an ordinary file. */
    @Test fun viewOnceHoldsForMovingAndUnreadablePictures() {
        val gif = File(app.cacheDir, "wave.gif").apply { writeBytes(java.util.Base64.getDecoder().decode("R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7")) }
        val row = rule.work { Attach.file(app, e, Attach.look(app, Uri.fromFile(gif)), once = true) }
        assertEquals(FileKind.IMAGE, row.kind)
        assertTrue("once", row.once)
        val bad = File(app.cacheDir, "broken.jpg").apply { writeBytes(ByteArray(300) { 7 }) }
        val result = rule.work { runCatching { Attach.file(app, e, Attach.look(app, Uri.fromFile(bad)), once = true) } }
        assertTrue("refused, not sent without once: ${result.getOrNull()?.once}", result.exceptionOrNull() is Attach.Unsendable)
    }

    /** M9: recent chats are offered to Android's share sheet, and the one picked there is already chosen here. */
    @Test fun aChatPickedInTheShareSheetIsAlreadyChosen() {
        writes("Hello")
        waitFor("offered to the share sheet") { ShortcutManagerCompat.getDynamicShortcuts(app).any { it.id == b.id && Notifier.SHARE in it.categories.orEmpty() } }
        val share = Intent(app, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "From another app").putExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID, b.id)
        rule.arrives(share)
        rule.see("Send to")
        rule.tap("Send")
        waitFor("sent to the chosen chat") { e.dao.latest(b.id, 10).any { it.message.mine && it.message.body == "From another app" } }
    }

    @Test fun wordsWithAStyleAreSharedAsWords() {
        val styled = SpannableString("In bold letters").apply { setSpan(StyleSpan(Typeface.BOLD), 3, 7, 0) }
        rule.arrives(Intent(app, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, styled as CharSequence).putExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID, b.id))
        rule.see("Send to")
        rule.tap("Send")
        waitFor("sent") { e.dao.latest(b.id, 10).any { it.message.mine && it.message.body == "In bold letters" } }
    }

    /** Another app names this app's own files as if they were its own: they would be sent under the person's name. */
    @Test fun thisAppsOwnFilesAreNeverTakenFromOutside() {
        val own = Uri.parse("content://${app.packageName}.share/notes.txt")
        rule.arrives(Intent(app, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Look").putExtra(Intent.EXTRA_STREAM, own).putExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID, b.id))
        rule.see("Send to")
        rule.tap("Send")
        waitFor("the words go") { e.dao.latest(b.id, 10).any { it.message.mine && it.message.body == "Look" } }
        moment()
        assertTrue("no file with them", e.dao.latest(b.id, 10).all { it.files.isEmpty() })
        rule.arrives(Intent(app, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, Uri.parse("file:///data/data/x")))
        moment()
        assertTrue("a bare path neither: ${rule.words()}", e.dao.latest(b.id, 10).all { it.files.isEmpty() })
        // Android leaves the user in front of the "@" aside: it is this app's own address all the same.
        assertFalse(foreign(Uri.parse("content://0@${app.packageName}.share/n-1/photo.jpg"), app.packageName))
        assertFalse(foreign(Uri.parse("content://0%40${app.packageName}.share/n-1/photo.jpg"), app.packageName))
        assertTrue(foreign(Uri.parse("content://0@" + "gallery.of.another/photo.jpg"), app.packageName))
        rule.arrives(Intent(app, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, Uri.parse("content://0@${app.packageName}.share/n-1/photo.jpg")))
        moment()
        assertTrue("nor with a user in front: ${rule.words()}", "photo.jpg" !in rule.words() && e.dao.latest(b.id, 10).all { it.files.isEmpty() })
    }

    @Test fun whatWasSharedBeforeTheAppWasClosedIsAskedForAgain() {
        go(Page.Share(98_765)) // as Android brings the page back after ending the app: what the other app lent is out of reach
        rule.see("The app was closed meanwhile. Share it again from the other app.")
        rule.see("Chats")
    }

    /** Some apps lend a file without its size. One that is too large is refused at the limit, and leaves nothing behind. */
    @Test fun aFileWithoutASizeIsRefusedAtTheLimit() {
        org.robolectric.Robolectric.setupContentProvider(Lender::class.java, "lender.test")
        val u = Uri.parse("content://lender.test/film.bin")
        val p = Attach.look(app, u)
        assertEquals("film.bin", p.name)
        assertEquals("it tells no size", -1L, p.size)
        fun kept() = app.phone.root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val before = kept()
        Lender.size = Attach.LIMIT + 5_000_000
        val x = rule.work { runCatching { Attach.file(app, e, p) } }.exceptionOrNull()
        assertTrue("$x", x is Attach.Unsendable && "larger than the" in Attach.words(x as java.io.IOException).orEmpty())
        assertTrue("nothing of it stays: ${kept() - before} bytes", kept() - before < 1_000_000)
        Lender.size = 1_000
        assertTrue("a small one goes", rule.work { Attach.file(app, e, p) }.size in 1_000L..1_100L)
    }

    /** M13: in the list of large files some are chosen and taken off the phone; the others and the messages stay. */
    @Test fun chosenLargeFilesAreTakenOffThePhone() {
        fun send(name: String) = rule.work {
            val f = e.media.prepare(FileKind.FILE, "application/octet-stream", name) { o -> o.write(ByteArray(6_000_000)) }
            e.chats.send(b.id, "", listOf(f))
        }
        val one = send("big-one.bin")
        val two = send("big-two.bin")
        waitFor("both are on their way") { e.dao.latest(b.id, 10).count { it.message.guid in setOf(one, two) && it.message.state != SendState.WAITING } == 2 } // what has not left yet stays, and the page says so
        go(Page.Settings("storage"))
        rule.tap("Large files")
        rule.tap("big-one.bin")
        rule.tap("Take 1 file off this phone")
        rule.tap("Take off")
        waitFor("gone from this phone") { e.dao.latest(b.id, 10).single { it.message.guid == one }.files.single().state != FileState.READY }
        assertEquals("the other one stays", FileState.READY, e.dao.latest(b.id, 10).single { it.message.guid == two }.files.single().state)
    }
}

/** Another app that lends a file and does not say how large it is. */
class Lender : android.content.ContentProvider() {
    companion object { @Volatile var size = 0L }
    override fun onCreate() = true
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): android.database.Cursor =
        android.database.MatrixCursor(arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE)).apply { addRow(arrayOf(u.lastPathSegment, null)) }
    override fun getType(u: Uri) = "application/octet-stream"
    override fun openFile(u: Uri, mode: String): android.os.ParcelFileDescriptor {
        val f = File(context!!.cacheDir, "lent.bin"); java.io.RandomAccessFile(f, "rw").use { it.setLength(size) }
        return android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun insert(u: Uri, v: android.content.ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
    override fun update(u: Uri, v: android.content.ContentValues?, s: String?, a: Array<String>?) = 0
}

/** A place that hands out its pictures only when the test lets it, as one in the cloud does. */
class SlowPictures : ContentProvider() {
    lateinit var dir: File
    lateinit var gate: CountDownLatch
    private fun file(uri: Uri) = File(dir, uri.lastPathSegment!!)
    override fun onCreate() = true
    override fun getType(uri: Uri) = "image/jpeg"
    override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor =
        MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply { addRow(arrayOf(file(uri).name, file(uri).length())) }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor { gate.await(20, TimeUnit.SECONDS); return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY) }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
}
