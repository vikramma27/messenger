package app.relay

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ApplicationProvider
import app.relay.core.FileKind
import app.relay.core.FileState
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.SHELF
import app.relay.core.StickerFile
import app.relay.core.StickerName
import app.relay.core.Theme
import app.relay.core.Webp
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.until
import app.relay.ui.BringIn
import app.relay.ui.Brought
import app.relay.ui.FreeSets
import app.relay.ui.NotWhole
import app.relay.ui.Page
import app.relay.ui.Yarnfolk
import app.relay.ui.plainName
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The shelf as a person uses it, what others get from it, and what is brought in from elsewhere. Pictures in build/shots/shelf-*. */
@RunWith(RobolectricTestRunner::class)
class ShelfTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<BenchApp>()
    private val e get() = app.phone.e
    private val nav get() = rule.activity.nav!!
    private lateinit var relay: Relay
    private lateinit var contact: Phone
    private lateinit var docs: PhoneDocs

    @Before fun setUp() {
        Brought.now = null; relay = Relay()
        rule.work { e.wanted.value = true; e.account.join(relay.door(), "local_user", "Local User"); e.save { it.copy(introDone = true, backupNoted = true, theme = Theme.LIGHT) } }
        contact = rule.work { relay.join("Contact", "contact_one") }; rule.work { befriend(app.phone, contact) }
        rule.see("Chats"); docs = Robolectric.buildContentProvider(PhoneDocs::class.java).create("docs.test").get(); docs.dir = File(app.cacheDir, "docs").apply { deleteRecursively(); mkdirs() }
    }
    @After fun tearDown() { contact.close(); app.phone.close(); relay.close() }

    /** The bench rolls a page until what is touched is seen whole; the sheet of a tablet on its side never gets there, so here the touch goes straight to it. */
    private fun press(name: String) { rule.see(name); rule.onAllNodes(hasContentDescription(name) or hasText(name)).onLast().performClick(); rule.waitForIdle() }
    private fun shelf() { rule.runOnUiThread { nav.talk(contact.id) }; rule.see("Message"); press("Attach"); rule.see("Sticker"); if (size == "-tablet") rule.shot("shelf-attach$size-day"); press("Sticker"); rule.see("Draw one"); rule.see("Yes and no") }
    /** What the search found: it waits a moment for the next letter, and only then what lay there before is gone. */
    private fun found(word: String) { rule.write("A word or an emoji", word); rule.mainClock.advanceTimeBy(300); rule.holds("only what fits $word") { rule.onAllNodes(hasText("Draw one") or hasText("Bring in stickers")).fetchSemanticsNodes(false).isEmpty() } }
    private fun to(what: String) { rule.onNode(GRID).performScrollToNode(hasContentDescription(what) or hasText(what)); rule.waitForIdle() }
    /** Touches the sign of a pack in the row below, which is longer than the screen. */
    private fun lot(name: String) { rule.onNode(SIGNS).performScrollToNode(hasContentDescription(name)); rule.waitForIdle(); rule.tap(name) }
    /** The stickers in the messages of this phone with the other one. */
    private suspend fun Phone.stickers(with: Phone) = e.tx { latest(with.e.me.value!!.id, 50) }.flatMap { it.files }.filter { it.kind == FileKind.STICKER }
    private fun arrived(says: String) = rule.work { var f: app.relay.core.FileRow? = null; until("it arrives") { f = contact.stickers(app.phone).firstOrNull { says in it.name && it.state == FileState.READY }; f != null }; f!! }
    private fun theme(t: Int) { rule.work { e.save { it.copy(theme = t) } }; rule.waitForIdle() }
    private val size: String get() { val c = rule.activity.resources.configuration; return (if (c.screenWidthDp < 340) "-320" else if (c.screenWidthDp > 700) "-tablet" else "") + if (c.fontScale > 1.5f) "-large" else "" }
    private fun look(page: String) { for ((t, n) in listOf(Theme.LIGHT to "day", Theme.DARK to "night")) { theme(t); Thread.sleep(500); rule.shot("shelf-$page$size-$n") }; theme(Theme.LIGHT); assertEquals("on $page$size", emptyList<String>(), rule.stumbles()); assertEquals("on $page$size", emptyList<String>(), rule.crooked()) }

    // ---- the shelf

    private fun looks() {
        rule.work { e.stickers.like("own:kovam", true); e.stickers.use("own:haha-button"); e.stickers.use("own:meals"); e.chats.keepSticker(e.media.prepare(FileKind.STICKER, "image/webp", width = 200, height = 200) { it.write(still(0)) }) }
        shelf(); rule.see("Used lately"); Thread.sleep(900); look("top")
        rule.tap("Laughing"); Thread.sleep(900); look("laughing"); lot("Festivals"); Thread.sleep(900); look("festivals"); to("Fluent Emoji"); Thread.sleep(600); look("fluent")
        to("Bring in stickers"); look("end")
        rule.tap("Search stickers"); found("sirippu"); rule.see("Sticker: "); rule.holds("the best find is seen, from the end of the shelf too") { rule.onNode(GRID).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value() == 0f }; Thread.sleep(700); look("search")
        rule.tap("End the search"); rule.runOnUiThread { nav.go(Page.Bring()) }; rule.see("A sticker file"); look("bring")
    }
    @Test @Config(qualifiers = "w360dp-h740dp-xhdpi") fun theShelfLooksGood() = looks()
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun theShelfLooksGoodSmall() = looks()
    @Test @Config(qualifiers = "w360dp-h740dp-xhdpi", fontScale = 2f) fun theShelfLooksGoodLarge() = looks()
    @Test @Config(qualifiers = "w1000dp-h700dp-land-xhdpi") fun theShelfLooksGoodOnATablet() = looks()

    /** The two ways to make one's own stay first, before everything that is ready-made. */
    @Test fun drawOneAndFromAPhotoStandFirst() {
        rule.work { e.stickers.use("own:meals") }; shelf(); rule.see("From a photo")
        val own = listOf("Draw one", "From a photo").map { t -> rule.onAllNodes(hasText(t)).fetchSemanticsNodes().single().boundsInRoot }
        val first = rule.onAllNodes(hasContentDescription("Sticker: ", substring = true)).fetchSemanticsNodes().minOf { it.boundsInRoot.top }
        assertTrue("$own $first", own.all { it.bottom <= first })
    }

    @Test fun oneOfOursIsSentAsAnOrdinaryFileWithItsMeaning() {
        shelf(); val o = rule.work { Yarnfolk.find(app, "ok-button")!! }; to("Sticker: ${o.means}"); rule.tap("Sticker: ${o.means}")
        val f = arrived("ok-button"); assertEquals(FileKind.STICKER, f.kind); assertEquals("image/webp", f.mime); assertEquals(o.means, StickerName.read(f.name)!!.means)
        val b = contact.e.media.open(f).use { it.readBytes() }; assertTrue(Webp.look(b).moves); assertTrue("${b.size}", b.size < 500_000)
        rule.see("Sticker: ${o.means}"); assertEquals(listOf("own:ok-button"), rule.work { e.stickers.used.first() })
        assertTrue(plainName(f).let { it.startsWith("sticker ") && it.endsWith(".webp") && "~" !in it })
    }

    @Test fun oneOfTheFreeSetIsSentAsItLies() {
        shelf(); to("Sticker: red heart"); rule.tap("Sticker: red heart"); val f = arrived("fl-red-heart")
        assertEquals("image/webp", f.mime); assertEquals(256, f.width)
    }

    @Test fun ofFiveHundredOnlyThoseThatAreSeenAreThere() {
        val one = still(1); val f = rule.work { e.media.prepare(FileKind.STICKER, "image/webp", width = 200, height = 200) { it.write(one) } }
        rule.work { e.tx { for (i in 0 until 500) add(f.copy(message = SHELF, name = "many-$i", state = FileState.READY)) } }
        val began = System.nanoTime(); shelf(); val took = (System.nanoTime() - began) / 1_000_000; println("SHELF OF 500: open after $took ms"); assertTrue("$took ms", took < 15_000)
        lot("My own"); val there = rule.onAllNodes(hasContentDescription("Sticker")).fetchSemanticsNodes(false).size; println("SHELF OF 500: $there of them there"); assertTrue("$there", there in 3..60)
        to("Laughing"); rule.see("Laughing")
    }

    /** What was used lately stands first in the row, and is seen there when the shelf opens: it lay hidden to the left of the edge. */
    @Test fun theRowOfSignsBeginsWithItsFirst() {
        rule.work { e.stickers.use("own:ok-button") }; shelf(); rule.see("Used lately"); Thread.sleep(500); rule.waitForIdle()
        assertEquals(0f, rule.onNode(SIGNS).fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange].value()); assertTrue("it is in sight", rule.onAllNodes(hasContentDescription("Used lately")).fetchSemanticsNodes().any { it.boundsInRoot.width > 40f })
    }

    /** At the lower edge Android takes a finger that moves sideways as its own: it changes to the next app, and the row did not move (visit 52400687941). */
    @Test fun theRowOfSignsLiesOverTheStickers() {
        shelf(); val row = rule.onNode(SIGNS).fetchSemanticsNode().boundsInRoot; val grid = rule.onNode(GRID).fetchSemanticsNode().boundsInRoot
        assertTrue("$row over $grid", row.height > 0 && row.bottom <= grid.top + 1); assertTrue("far from the edge", row.bottom < rule.onRoot().fetchSemanticsNode().boundsInRoot.bottom - 48 * rule.density.density)
    }

    @Test fun theRowOfSignsFollowsTheFinger() {
        shelf(); val row = rule.onNode(SIGNS); fun at() = row.fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange].value()
        assertEquals(0f, at()); repeat(8) { row.performTouchInput { swipe(centerRight.copy(x = right - 20f), centerLeft.copy(x = left + 20f), 400) }; rule.waitForIdle() }
        assertTrue("the last sign is reached, and the row stays there: ${at()}", rule.onAllNodes(hasContentDescription("Noto Emoji")).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun theSearchKnowsTamilHindiAndEmoji() {
        shelf(); rule.tap("Search stickers")
        for (q in listOf("saapadu", "kovam", "சரி", "हाँ", "😂")) { found(q); rule.holds("something for $q") { rule.onAllNodes(hasContentDescription("Sticker: ", substring = true)).fetchSemanticsNodes(false).isNotEmpty() } }
        rule.write("A word or an emoji", "qwrtz"); rule.see("Nothing is found for this word"); rule.tap("End the search"); rule.see("Draw one")
    }

    @Test fun heldForLongItCanBecomeAFavouriteAndShowsItsPack() {
        shelf(); val o = rule.work { Yarnfolk.find(app, "ok-button")!! }; val says = "Sticker: ${o.means}"; to(says)
        rule.onAllNodes(hasContentDescription(says)).onFirst().performTouchInput { longClick() }; rule.see("Add to the favourites"); Thread.sleep(300); look("held")
        rule.tap("Add to the favourites"); rule.holds("it is liked") { runBlocking { e.stickers.liked.first() } == listOf("own:ok-button") }
        rule.onNode(GRID).performScrollToNode(hasText("Favourites")); rule.see("Favourites")
    }

    // ---- while writing

    @Test fun aShortWordOffersStickersAndOneTouchEndsThat() {
        rule.runOnUiThread { nav.talk(contact.id) }; rule.see("Message"); rule.write("Message", "ok"); rule.see("No stickers while writing"); Thread.sleep(500); look("hint")
        rule.write("Message", "ok I will be there at five"); rule.gone("No stickers while writing"); rule.write("Message", "okra"); Thread.sleep(600); rule.waitForIdle(); rule.gone("No stickers while writing")
        rule.write("Message", "ok"); rule.see("No stickers while writing"); rule.tap("No stickers while writing"); rule.gone("No stickers while writing"); assertFalse(e.settings.value.stickerHints)
        rule.write("Message", "lol"); Thread.sleep(600); rule.waitForIdle(); rule.gone("No stickers while writing")
    }

    @Test fun anOfferedStickerTakesThePlaceOfTheWord() {
        rule.runOnUiThread { nav.talk(contact.id) }; rule.see("Message"); rule.write("Message", "lol"); rule.see("No stickers while writing")
        rule.onAllNodes(hasContentDescription("Sticker: ", substring = true)).onFirst().performTouchInput { down(center); up() }
        arrived("sticker "); rule.holds("the field is empty") { rule.onAllNodes(FIELD).fetchSemanticsNodes().last().config.getOrNull(SemanticsProperties.EditableText)?.text.isNullOrEmpty() }
        assertTrue("the word itself was not sent", rule.work { contact.stickers(app.phone).size } == 1)
    }

    // ---- received

    @Test fun aReceivedOneOfOursIsKeptAsAFavouriteAndShowsItsPack() {
        val o = rule.work { Yarnfolk.find(app, "meals")!! }; val b = rule.work { Yarnfolk.file(app, o) }
        rule.work { contact.e.chats.send(e.me.value!!.id, "", listOf(contact.e.media.prepare(FileKind.STICKER, "image/webp", width = 400, height = 400) { it.write(b) }.copy(name = StickerName.of(o.id, o.means)))) }
        rule.runOnUiThread { nav.talk(contact.id) }; val says = "Sticker: ${o.means}"; rule.see(says)
        rule.holds("it is loaded") { runBlocking { app.phone.stickers(contact).any { it.state == FileState.READY } } }
        rule.onAllNodes(hasContentDescription(says)).onLast().performTouchInput { longClick() }; rule.see("See the whole pack"); rule.tap("Keep this sticker")
        rule.holds("it is liked") { runBlocking { e.stickers.liked.first() } == listOf("own:meals") }; assertEquals("no second file", 0, rule.work { e.tx { shelf().size } })
        rule.onAllNodes(hasContentDescription(says)).onLast().performTouchInput { longClick() }; rule.tap("See the whole pack"); rule.see("Eating")
    }

    /** Whatever another phone writes into the name, nothing of it steers this app. */
    @Test fun aStrangeNameIsJustASticker() {
        rule.work { contact.e.chats.send(e.me.value!!.id, "", listOf(contact.e.media.prepare(FileKind.STICKER, "image/webp", width = 200, height = 200) { it.write(still(1)) }.copy(name = "sticker \u202Eabc\n<b>~../../x.webp"))) }
        rule.runOnUiThread { nav.talk(contact.id) }; rule.see("Sticker: abc"); rule.holds("it is loaded") { runBlocking { app.phone.stickers(contact).any { it.state == FileState.READY } } }
        rule.onAllNodes(hasContentDescription("Sticker: abc", substring = true)).onLast().performTouchInput { longClick() }; rule.see("Keep this sticker"); assertTrue("See the whole pack" !in rule.words())
    }

    // ---- brought in

    private fun still(i: Int, side: Int = 200): ByteArray { val b = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888); Canvas(b).drawCircle(side / 2f, side / 2f, side * 0.45f, Paint().apply { color = android.graphics.Color.HSVToColor(floatArrayOf(i * 47f % 360, 0.7f, 0.85f)) }); return ByteArrayOutputStream().also { @Suppress("DEPRECATION") b.compress(Bitmap.CompressFormat.WEBP, 90, it) }.toByteArray() }
    private fun moving(i: Int) = Webp.moving(200, 200, listOf(Webp.Frame(still(i), 0, 0, 100), Webp.Frame(still(i + 1), 0, 0, 100)), 0)
    private fun zip(vararg all: Pair<String, ByteArray>) = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> all.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } } }.toByteArray()
    private fun put(name: String, b: ByteArray): Uri { File(docs.dir, name).apply { parentFile!!.mkdirs(); writeBytes(b) }; return DocumentsContract.buildDocumentUri("docs.test", name) }
    private fun shared(vararg u: Uri) = rule.arrives(Intent(app, MainActivity::class.java).apply { if (u.size == 1) { action = Intent.ACTION_SEND; putExtra(Intent.EXTRA_STREAM, u[0]) } else { action = Intent.ACTION_SEND_MULTIPLE; putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(u.toList())) }; type = "*/*" })

    @Test fun aSharedStickerFileIsShownFirstAndThenKept() {
        shared(put("tea.wastickers", zip("title.txt" to "Tea time".toByteArray(), "author.txt" to "Guest".toByteArray(), "tray.png" to png(), "1.webp" to moving(0), "2.webp" to still(3), "3.webp" to still(3), "4.webp" to "broken".toByteArray())))
        rule.see("Tea time"); rule.see("1 file could not be read."); Thread.sleep(400); look("found"); assertEquals("nothing is kept unasked", 0, rule.work { e.tx { shelf().size } })
        rule.tap("Keep 2 stickers"); rule.see("2 stickers lie beside the emoji now."); assertEquals(2, rule.work { e.tx { shelf().size } })
        shelf(); to("Tea time"); rule.see("Guest"); look("brought")
        rule.tap("Remove the pack Tea time"); rule.tap("Remove"); rule.holds("the pack is gone") { runBlocking { e.tx { shelf().size } } == 0 }
    }

    @Test fun aStickerFileOpenedInAnotherAppComesToTheSamePage() {
        val u = put("open.wastickers", zip("title.txt" to "Opened".toByteArray(), "1.webp" to still(2)))
        rule.arrives(Intent(app, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setDataAndType(u, "application/octet-stream")); rule.see("Opened"); rule.see("Keep 1 sticker")
    }

    @Test fun sharedPicturesCanBeKeptInsteadOfSent() {
        shared(put("a.webp", still(1)), put("b.webp", moving(4))); rule.see("Send to"); rule.see("Keep as stickers"); look("shared"); rule.tap("Keep as stickers"); rule.tap("Keep 2 stickers"); rule.see("2 stickers lie beside the emoji now.")
        shared(put("a.webp", still(1))); rule.tap("Keep as a sticker"); rule.tap("Keep 1 sticker"); rule.see("Nothing new was kept. 1 was there already.")
    }

    @Test fun aDamagedOrForeignFileSaysSoAndChangesNothing() {
        for ((n, b) in listOf("text.wastickers" to "hello".toByteArray(), "empty.wastickers" to ByteArray(0), "cut.wastickers" to zip("1.webp" to still(1)).copyOf(60))) { shared(put(n, b)); rule.see("This is no sticker file, or it is damaged."); rule.runOnUiThread { nav.home() }; rule.waitForIdle() }
        shared(put("none.wastickers", zip("readme.md" to "x".toByteArray()))); rule.see("No sticker was found there."); assertEquals(0, rule.work { e.tx { shelf().size } })
    }

    @Test fun aChosenFolderGivesOnlyItsStickers() {
        put("Stickers/one.webp", still(1)); put("Stickers/deep/two.webp", moving(2)); put("Stickers/photo.jpg", png()); put("Stickers/x.was", "x".toByteArray()); put("Stickers/bad.webp", "bad".toByteArray()); put("Stickers/.hidden/three.webp", still(5))
        val p = rule.work { BringIn.folder(app, DocumentsContract.buildTreeDocumentUri("docs.test", "Stickers")) }
        assertEquals("Stickers", p.title); assertEquals(2, p.stickers.size); assertEquals(1, p.broken); assertEquals(1, p.strange)
    }

    /** A photo of 12 million dots, and a picture that claims to be far larger than it is: small, or left out, never the end of the app. */
    @Test fun hugePicturesBecomeSmallOrAreLeftOut() {
        val big = Bitmap.createBitmap(4000, 3000, Bitmap.Config.RGB_565).let { b -> b.eraseColor(0xFF3366CC.toInt()); ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray() }
        val lie = png().also { for (i in 16..23) it[i] = if (i % 4 == 2) 0x7F else 0 }
        val p = rule.work { BringIn.pictures(app, listOf(put("big.jpg", big), put("lie.png", lie))) }; val all = rule.work { p.stickers.mapNotNull { BringIn.ready(it) } }
        assertEquals(1, all.size); assertTrue("${all[0].width} x ${all[0].height}", maxOf(all[0].width, all[0].height) <= 512); assertEquals("image/webp", all[0].mime)
    }

    /** The keyboard gives stickers and pictures the same way; only what looks like a sticker goes out as one. */
    @Test fun onlyAStickerFromTheKeyboardIsASticker() {
        fun of(n: String, b: ByteArray) = rule.work { BringIn.fromKeys(app, put(n, b)) }
        assertEquals("image/webp", of("a.webp", moving(1))!!.mime); assertTrue(of("b.webp", still(1)) != null); assertTrue(of("c.png", png()) != null)
        val full = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888).let { b -> b.eraseColor(-0x10000); ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 90, it) }.toByteArray() }
        assertNull("a screenshot is a picture", of("d.png", full)); assertNull(of("e.gif", "GIF89a".toByteArray())); assertNull(of("f.webp", still(1, 900)))
    }
    private fun png() = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888).let { b -> Canvas(b).drawCircle(48f, 48f, 40f, Paint().apply { color = -0xff0100 }); ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 90, it) }.toByteArray() }

    // ---- the pack from our website

    @Test fun thePackFromTheWebsiteIsTakenOnlyWhole() {
        val good = zip("1f602.webp" to moving(1), "2764-fe0f.webp" to moving(3), "../evil.webp" to still(1)); val answer = arrayOf(good); var asked = 0
        val site = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { createContext("/stickers/noto.zip") { x -> asked++; val b = answer[0]; if (b.isEmpty()) x.sendResponseHeaders(404, -1) else { x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }; x.close() }; start() }
        try {
            val sum = MessageDigest.getInstance("SHA-256").digest(good).joinToString("") { "%02x".format(it) }
            val f = FreeSets(app, "http://127.0.0.1:${site.address.port}/") { set -> if (set == "noto") "Z\t${good.size}\t$sum\nF\t1f602\tlaughs tears\t\uD83D\uDE02\tlol haha\nF\t2764-fe0f\tbeating heart\t❤️\tlove heart\n" else "" }
            runBlocking {
                f.look(); assertFalse(f.here.value)
                answer[0] = good.clone().also { it[good.size / 2] = (it[good.size / 2] + 1).toByte() }; assertThrows(NotWhole::class.java) { runBlocking { f.fetch() } }
                answer[0] = good + ByteArray(9); assertThrows(NotWhole::class.java) { runBlocking { f.fetch() } }
                answer[0] = good.copyOf(100); assertThrows(NotWhole::class.java) { runBlocking { f.fetch() } }
                answer[0] = ByteArray(0); assertThrows(java.io.IOException::class.java) { runBlocking { f.fetch() } }
                assertFalse(f.here.value); assertTrue("nothing is left behind", File(app.noBackupFilesDir, "stickers").listFiles().orEmpty().isEmpty())
                answer[0] = good; f.fetch(); assertTrue(f.here.value); assertTrue(Webp.look(f.bytes(f.noto[1])).moves); assertNull(f.going.value)
                val n = asked; f.fetch(); assertEquals("it is not loaded twice", n, asked); assertFalse("nothing lies outside of its place", File(app.noBackupFilesDir, "evil.webp").exists() || File(app.noBackupFilesDir, "stickers/evil.webp").exists())
                f.drop(); assertFalse(f.here.value)
            }
        } finally { site.stop(0) }
    }

    companion object {
        private val SIGNS = SemanticsMatcher("the row of signs") { n -> n.config.getOrNull(SemanticsActions.ScrollToIndex) != null && n.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange) != null && n.children.any { c -> c.config.getOrNull(SemanticsProperties.Role) == Role.Tab } }
        private val GRID = SemanticsMatcher("the grid of the shelf") { n -> n.config.getOrNull(SemanticsActions.ScrollToIndex) != null && n.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null && n.children.any { c -> any(c) } }
        private fun any(n: androidx.compose.ui.semantics.SemanticsNode): Boolean = n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.startsWith("Sticker") } || n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text in setOf("Draw one", "Noto Emoji", "Bring in stickers") } || n.children.any(::any)
        private val FIELD = SemanticsMatcher("the field for a message") { n -> n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains("Message") && n.config.getOrNull(SemanticsActions.SetText) != null }
    }
}

/** Android's folders, as another app gives them: a document is named by its way below [dir]. */
class PhoneDocs : ContentProvider() {
    lateinit var dir: File
    private fun of(u: Uri) = File(dir, DocumentsContract.getDocumentId(u))
    private fun kind(f: File) = if (f.isDirectory) Document.MIME_TYPE_DIR else when (f.extension) { "webp" -> "image/webp"; "png" -> "image/png"; "jpg" -> "image/jpeg"; else -> "application/octet-stream" }
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?): Cursor {
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE); val c = MatrixCursor(cols)
        val all = if (uri.lastPathSegment == "children") of(uri).listFiles().orEmpty().sortedBy { it.name } else listOf(of(uri))
        all.forEach { f -> c.addRow(cols.map { k -> when (k) { Document.COLUMN_DOCUMENT_ID -> f.relativeTo(dir).path; Document.COLUMN_DISPLAY_NAME -> f.name; Document.COLUMN_MIME_TYPE -> kind(f); Document.COLUMN_SIZE -> f.length(); else -> null } }) }
        return c
    }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor = ParcelFileDescriptor.open(of(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    override fun getType(uri: Uri) = kind(of(uri))
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
}
