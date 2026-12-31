package app.relay.core

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Stickers: what a file may say of itself, packs that are broken or want to fill the phone, words to find them by, and what the copies bring along. */
@RunWith(RobolectricTestRunner::class)
class StickerTest {
    private val open = ArrayList<AutoCloseable>()
    @After fun down() = open.reversed().forEach { it.close() }

    // ---- files made by hand: only their outside counts here

    private fun le(v: Int, n: Int) = ByteArray(n) { (v shr 8 * it).toByte() }
    private fun part(kind: String, b: ByteArray) = kind.toByteArray() + le(b.size, 4) + b + ByteArray(b.size % 2)
    private fun riff(vararg p: ByteArray) = p.fold(ByteArray(0)) { a, b -> a + b }.let { "RIFF".toByteArray() + le(it.size + 4, 4) + "WEBP".toByteArray() + it }
    /** The head of a picture without loss, and a few bytes instead of its dots. */
    private fun dots(w: Int, h: Int, salt: Int = 0) = part("VP8L", byteArrayOf(0x2F) + le((w - 1) or ((h - 1) shl 14), 4) + le(salt, 4))
    private fun still(w: Int = 512, h: Int = 512, salt: Int = 0) = riff(dots(w, h, salt))
    private fun head(w: Int, h: Int, flags: Int) = part("VP8X", byteArrayOf(flags.toByte(), 0, 0, 0) + le(w - 1, 3) + le(h - 1, 3))
    private fun frame(x: Int, y: Int, w: Int, h: Int, inner: ByteArray = dots(w, h)) = part("ANMF", le(x / 2, 3) + le(y / 2, 3) + le(w - 1, 3) + le(h - 1, 3) + le(80, 3) + byteArrayOf(2) + inner)
    private fun zip(vararg all: Pair<String, ByteArray>) = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> all.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } } }.toByteArray()
    private fun broken(b: ByteArray) { try { Webp.look(b); fail("taken") } catch (_: Webp.Broken) { } }
    private fun refused(why: String, b: ByteArray) { try { StickerFile.read(b.inputStream()); fail("taken") } catch (x: StickerFile.Unreadable) { assertEquals(why, x.why) } }

    @Test fun aPictureTellsItsSizeFromOutside() {
        Webp.look(still(512, 300)).let { assertEquals("512x300 1", "${it.width}x${it.height} ${it.frames}"); assertFalse(it.moves) }
        Webp.look(riff(head(512, 512, 0x12), part("ANIM", ByteArray(6)), frame(0, 0, 512, 512), frame(10, 20, 100, 50))).let { assertEquals(2, it.frames); assertEquals(160, it.millis); assertTrue(it.moves) }
        assertEquals("a small rest behind it does not matter", 512, Webp.look(still() + ByteArray(40)).width)
    }

    /** Lengths and sizes that lie: nothing is read outside the file, and nothing is believed that does not fit together. */
    @Test fun aFileThatLiesIsRefused() {
        val good = still()
        for (n in 0 until good.size) broken(good.copyOf(n))
        broken(good.clone().also { it[16] = 0x7F; it[19] = 0x7F })
        broken(good.clone().also { le(-1, 4).copyInto(it, 16) })
        broken(good.clone().also { it[20] = 0 }) // not the sign of a picture
        broken(still(1025, 10)); broken(still(16384, 16384))
        broken(riff(head(512, 512, 0), dots(300, 512)))
        broken(riff(head(512, 512, 2), frame(0, 0, 512, 512, dots(16000, 16000)))) // a small frame that holds a huge picture
        broken(riff(head(512, 512, 2), frame(500, 0, 100, 100)))
        broken(riff(head(512, 512, 2), frame(0, 0, 512, 512, ByteArray(0))))
        broken(riff(head(512, 512, 0)))
        broken(riff(head(8, 8, 2), *Array(Webp.FRAMES + 1) { frame(0, 0, 8, 8) }))
        broken(still() + ByteArray(Webp.BYTES))
        val r = java.util.Random(4); repeat(3_000) { val b = riff(head(64, 64, 0x12), part("ANIM", ByteArray(6)), frame(0, 0, 64, 64), frame(2, 2, 8, 8)); repeat(1 + r.nextInt(4)) { b[r.nextInt(b.size)] = r.nextInt().toByte() }; try { Webp.look(b); Webp.bare(b) } catch (_: Webp.Broken) { } }
    }

    @Test fun whereItIsFromIsTakenOut() {
        val b = riff(head(64, 64, 0x3E), part("ICCP", ByteArray(5)), part("ANIM", ByteArray(6)), frame(0, 0, 64, 64), part("EXIF", "secret place".toByteArray()), part("XMP ", "secret name".toByteArray()), part("ABCD", "more".toByteArray()))
        val n = Webp.bare(b)
        assertFalse(String(n, Charsets.ISO_8859_1).let { "secret" in it || "ICCP" in it || "ABCD" in it })
        assertEquals("only see-through and moving are said", 0x12, n[20].toInt()); assertEquals(1, Webp.look(n).frames)
        assertArrayEquals(still(), Webp.bare(still()))
    }

    @Test fun picturesBecomeOneThatMoves() {
        val lossy = riff(head(100, 60, 0x10), part("ALPH", ByteArray(3) { 7 }), part("VP8 ", byteArrayOf(0, 0, 0, 0x9D.toByte(), 1, 0x2A) + le(100, 2) + le(60, 2)))
        val b = Webp.moving(384, 384, listOf(Webp.Frame(still(384, 384), 0, 0, 80), Webp.Frame(lossy, 20, 40, 240)), 3)
        Webp.look(b).let { assertEquals("384x384 2 320", "${it.width}x${it.height} ${it.frames} ${it.millis}") }
        assertTrue("its clear dots come along", "ALPH" in String(b, Charsets.ISO_8859_1)); assertEquals("three times over", 3, b[String(b, Charsets.ISO_8859_1).indexOf("ANIM") + 12].toInt())
        assertArrayEquals(b, Webp.bare(b))
        try { Webp.moving(384, 384, listOf(Webp.Frame(lossy, 300, 0, 80)), 0); fail() } catch (_: IllegalArgumentException) { }
    }

    @Test fun aPackIsRead() {
        val exif = "II*\u0000{\"sticker-pack-name\":\"Tea time\",\"emojis\":[\"☕\",\"evil words\",\"😂\"]}".toByteArray()
        val p = StickerFile.read(zip("title.txt" to "Tea\n time\u202E".toByteArray(), "author.txt" to "Host".toByteArray(), "tray.png" to png(), "1.webp" to riff(head(512, 512, 8), dots(512, 512), part("EXIF", exif)), "2.webp" to still(salt = 2), "again.webp" to still(salt = 2)).inputStream())
        assertEquals("Tea time", p.title); assertEquals("Host", p.author); assertEquals("the small picture is no sticker, and doubles count once", 2, p.stickers.size)
        assertEquals(listOf("☕", "😂"), p.stickers[0].emoji); assertFalse("emojis" in String(p.stickers[0].bytes))
        assertEquals("without a title its own word counts", "Tea time", StickerFile.read(zip("a.webp" to riff(head(512, 512, 8), dots(512, 512), part("EXIF", exif))).inputStream()).title)
        assertEquals("a pack of pngs alone is one too", 1, StickerFile.read(zip("a.png" to png()).inputStream()).stickers.size)
    }

    private fun png() = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte()) + ByteArray(40)

    @Test fun whatIsBrokenInAPackIsCountedAndTheRestStays() {
        val p = StickerFile.read(zip("../../../databases/relay" to still(salt = 1), "a/b.webp" to still(salt = 2), "c.webp" to "no picture".toByteArray(), "d.webp" to still(2000, 2000), "e.webp" to ByteArray(Webp.BYTES + 5), "f.tgs" to ByteArray(9), "g.was" to ByteArray(9), "notes.doc" to ByteArray(9), ".hidden" to still(salt = 9)).inputStream())
        assertEquals("2 1 2 2", "${p.stickers.size} ${p.broken} ${p.heavy} ${p.strange}")
        assertEquals("more than a pack holds", 5, StickerFile.read(zip(*Array(StickerFile.MOST + 5) { "$it.webp" to still(salt = it) }).inputStream()).more)
    }

    /** A few kilobytes that become gigabytes, thousands of names, a cut file, and one that is none. */
    @Test fun aPackThatWantsToFillThePhoneIsStopped() {
        val much = ByteArray(16 shl 20)
        val before = System.nanoTime()
        refused("large", zip(*Array(20) { "$it.webp" to much }))
        assertTrue("quickly", System.nanoTime() - before < 20_000_000_000)
        refused("large", zip(*Array(700) { "$it.txt" to ByteArray(0) }))
        refused("broken", "this is a letter".toByteArray()); refused("broken", ByteArray(0))
        val whole = zip("1.webp" to still(salt = 1), "2.webp" to ByteArray(200_000).also { java.util.Random(1).nextBytes(it) })
        refused("broken", whole.copyOf(20))
        assertEquals("what came before the cut stays", 1, StickerFile.read(whole.copyOf(whole.size / 2).inputStream()).stickers.size)
    }

    @Test fun aNameSaysWhatItMeans() {
        StickerName.read(StickerName.of("ok-button", "button that laughs"))!!.let { assertEquals("ok-button", it.id); assertEquals("button that laughs", it.means) }
        assertEquals("", StickerName.of("", "")); assertNull(StickerName.read("a3f9hash")); assertNull(StickerName.read("")); assertNull(StickerName.read("sticker without an end")); assertNull(StickerName.read("sticker .webp")); assertNull(StickerName.read("sticker.webp")); assertNull(StickerName.read("sticker " + "b".repeat(900) + "~a.webp"))
        assertEquals("an older app saves it under this name", "sticker a b c~x.webp", StickerName.of("x", "a/b:c"))
        assertEquals("a place is no name", "", StickerName.read("sticker hello~../../x.webp")!!.id)
        assertEquals("one line, and not turned round", "a b c", StickerName.read("sticker a\nb\u202Ec~x.webp")!!.means)
        assertEquals(StickerName.MOST, StickerName.clean("w".repeat(500)).length); assertFalse(StickerName.clean("😂".repeat(100)).last().isHighSurrogate())
    }

    @Test fun wordsFindAStickerHoweverTheyAreWritten() {
        val food = listOf("spool that brings a full plate", "saapadu sapadu khana eaten", "சாப்பாடு ரெடி!"); val signs = listOf("🍛", "❤️")
        for (q in listOf("saapadu", "Saapaadu", "sapad", "சாப்பாடு", "khaana", "PLATE", "🍛", "❤", "full plate", "sáapadu")) assertTrue(q, StickerWords.fits(q, food, signs) > 0)
        for (q in listOf("", "  ", "kovam", "😡", "plate kovam", "x")) assertEquals(q, 0, StickerWords.fits(q, food, signs))
        assertTrue("a whole word before a beginning", StickerWords.fits("khana", food, signs) > StickerWords.fits("kha", food, signs))
        assertEquals("ok", StickerWords.hint(" ok! ")); assertEquals("சரி", StickerWords.hint("சரி"))
        for (t in listOf("", "a", "ok then", "https://a", "@host", "12", "a word that is far too long")) assertNull(t, StickerWords.hint(t))
    }

    // ---- the shelf

    private suspend fun one(): Phone { val r = Relay().also { open += it }; return r.join("Host", "host").also { p -> open += AutoCloseable { p.close() } } }
    private fun ready(salt: Int) = Stickers.Ready(still(salt = salt), "image/webp", 512, 512, listOf("☕"))

    @Test fun aPackComesIntoTheShelfOnceAndGoesAgain() = runBlocking {
        val a = one(); val s = a.e.stickers
        s.bring("Tea", "Host", List(3) { ready(it) }).let { assertEquals("3 0 0", "${it.kept} ${it.twice} ${it.left}") }
        s.bring("Tea", "Host", List(5) { ready(it) }).let { assertEquals("2 3 0", "${it.kept} ${it.twice} ${it.left}") }
        val p = s.packs.first().single(); assertEquals("Tea", p.title); assertEquals(5, p.items.size)
        val rows = a.e.tx { shelf() }; assertEquals(5, rows.size); assertArrayEquals(still(salt = 4), a.e.media.open(rows[0]).use { it.readBytes() })
        s.use(Stickers.Key.file(rows[0].name)); s.like(Stickers.Key.file(rows[0].name), true); s.like(Stickers.Key.own("ok-button"), true)
        s.drop(rows[0])
        assertEquals(4, s.packs.first().single().items.size); assertEquals(emptyList<String>(), s.used.first()); assertEquals(listOf("own:ok-button"), s.liked.first())
        assertEquals("what was thrown away may come back", 1, s.bring("Tea", "Host", listOf(ready(4))).kept)
        s.dropPack(p.id); assertEquals(0, a.e.tx { shelf() }.size); assertEquals(emptyList<Stickers.Pack>(), s.packs.first())
        assertEquals("and its files are gone", emptyList<String>(), rows.mapNotNull { it.path }.filter { a.e.files.file(it).exists() })
    }

    @Test fun theLastOnesUsedComeFirst() = runBlocking {
        val s = one().e.stickers
        for (i in 0..30) s.use("own:$i"); s.use("own:20")
        assertEquals(Stickers.RECENT, s.used.first().size); assertEquals(listOf("own:20", "own:30", "own:29"), s.used.first().take(3))
        s.like("own:1", true); s.like("own:2", true); s.like("own:1", true); assertEquals(listOf("own:1", "own:2"), s.liked.first()); s.like("own:1", false); assertEquals(listOf("own:2"), s.liked.first())
    }

    /** What a person collected comes along to a linked phone, and what that one has already is not replaced. */
    @Test fun packsAndFavouritesComeAlongToALinkedPhone() = runBlocking {
        val a = one(); a.e.stickers.bring("Tea", "Host", List(2) { ready(it) }); a.e.stickers.like("own:ok-button", true)
        val n = Phone("Tablet").also { p -> open += AutoCloseable { p.close() } }
        coroutineScope { val code = a.e.account.openLink(); val joining = async { n.e.account.link(code) {} }; a.e.account.admit(code, a.e.account.awaitNewcomer(code)!!, history = true); joining.await(); n.online() }
        assertEquals(listOf("own:ok-button"), n.e.stickers.liked.first()); assertEquals(2, n.e.stickers.packs.first().single().items.size)
        until("the stickers lie there") { n.e.tx { shelf() }.count { it.state == FileState.READY } == 2 }
    }

    /** One row of equal words: each finds what is told in English, a short one only when it is written just so, and no word leads to something quite different. */
    @Test fun wordsOfOtherTonguesFindTheSame() {
        fun fit(q: String, words: String) = StickerWords.fits(q, listOf(words), emptyList())
        for ((q, w) in listOf("kurangu" to "monkey", "bandar" to "monkey", "குரங்கு" to "monkey", "बंदर" to "monkey", "Mazhai" to "rain", "malai" to "rain", "दिल" to "heart", "naai" to "dog")) assertEquals(q, 4, fit(q, "small $w"))
        assertEquals("haath is a hand, hat is none", 0, fit("hat", "raised hand")); assertEquals(0, fit("man", "deer")); assertEquals("both words count", 0, fit("naai xyz", "dog")); assertEquals("English first", 5, fit("dog", "dog"))
        for (l in StickerTongues.rows) { val p = l.split('|'); assertEquals(l, 3, p.size); assertTrue(l, p.all { it.isNotBlank() }) }
    }
}
