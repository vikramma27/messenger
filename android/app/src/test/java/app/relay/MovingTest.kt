package app.relay

import android.graphics.Bitmap
import android.graphics.Canvas
import app.relay.core.StickerName
import app.relay.core.StickerWords
import app.relay.core.Webp
import app.relay.ui.Free
import app.relay.ui.FreeSets
import app.relay.ui.Moving
import app.relay.ui.NotWhole
import app.relay.ui.Yarnfolk
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The moving emoji: those in the app and all in the packs of the website are read, painted and sent; and a pack that is not what was made is thrown away. */
@RunWith(RobolectricTestRunner::class)
class MovingTest {
    private val c get() = RuntimeEnvironment.getApplication()
    private val dir get() = File(c.noBackupFilesDir, "stickers")
    private val site = File("../../site/stickers")
    private fun Bitmap.dots() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
    private fun hash(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    /** Each on one sheet, for the eye; what is wrong with any of them comes back. */
    private fun painted(name: String, all: List<Pair<Free, () -> Moving>>): List<String> {
        val bad = ArrayList<String>(); val sheet = Bitmap.createBitmap(16 * 100, (all.size + 15) / 16 * 100, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFEFECE5.toInt()) }
        all.forEachIndexed { i, (f, open) ->
            val m = open(); val rest = m.bitmap(96); val px = rest.dots(); val full = px.count { it ushr 24 > 100 }
            if (full < 96 * 96 / 40) bad += "${f.id} is nearly empty at rest: $full"
            if ((1..6).all { m.bitmap(96, it / 7f).dots().contentEquals(px) }) bad += "${f.id} stands still"
            if (kotlin.math.abs(m.millis - f.millis) > 60) bad += "${f.id} takes ${m.millis} ms, the table says ${f.millis}"
            Canvas(sheet).drawBitmap(rest, i % 16 * 100f + 2, i / 16 * 100f + 2, null)
        }
        File("build/shots").mkdirs(); FileOutputStream("build/shots/stickers-moving-$name.png").use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return bad
    }

    @Test fun allThatLieInTheAppAreWhole() {
        val f = FreeSets(c); val names = c.assets.list("stickers/noto")!!.filter { it.endsWith(".json") }.toSet()
        assertTrue("${f.noto.size}", f.noto.size >= 100); assertEquals(f.noto.map { it.file + ".json" }.toSet(), names)
        assertEquals("each has its own number", (f.noto + f.packs.flatMap { it.all }).size, (f.noto + f.packs.flatMap { it.all }).map { it.id }.toSet().size)
        for (x in f.noto + f.packs.flatMap { it.all }) assertEquals("the name survives its way", x.id, StickerName.read(StickerName.of(x.id, x.means))!!.id)
        assertEquals(emptyList<String>(), painted("app", f.noto.map { x -> x to { runBlocking { f.moving(x) } } }))
    }

    /** What lies in site/stickers is what the app expects there, and every one in it can be painted. */
    @Test fun thePacksOfTheWebsiteAreWhatTheAppExpects() {
        val f = FreeSets(c); val bad = ArrayList<String>()
        for (p in f.packs) {
            val b = File(site, p.file).readBytes(); assertEquals(p.name, p.size, b.size.toLong()); assertEquals(p.name, p.sum, hash(b)); assertTrue("${p.name} has its label", f.label(p).use { it.read() } >= 0)
            ZipFile(File(site, p.file)).use { z -> assertEquals(p.all.map { it.file + ".json" }.toSet(), z.entries().asSequence().map { it.name }.toSet()); bad += painted(p.id, p.all.map { x -> x to { Moving.read(z.getInputStream(z.getEntry(x.file + ".json")), x.rest) } }) }
        }
        assertEquals(emptyList<String>(), bad)
    }

    /** Others get an ordinary picture file that every version shows, whole already in its first picture, and small enough for a slow line. */
    @Test fun aSentOneIsAnOrdinaryFile() = runBlocking {
        val f = FreeSets(c); val said = ArrayList<String>(); var most = 0
        for (x in f.noto.filterIndexed { i, _ -> i % 6 == 0 } + f.noto.sortedByDescending { it.millis }.take(3) + f.noto.filter { it.file in setOf("1f386", "1f389", "1f525") }) {
            val t = System.nanoTime(); val b = Yarnfolk.file(c, x.id) { f.moving(x) }; val l = Webp.look(b); most = maxOf(most, b.size); said += "${x.id} ${b.size / 1024} KB ${l.frames} pictures ${(System.nanoTime() - t) / 1_000_000} ms"
            assertTrue(x.id, l.moves && l.width == Yarnfolk.SENT); val first = android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size)
            if (first != null) assertTrue("${x.id} begins empty", first.dots().count { it ushr 24 > 100 } > first.width * first.height / 40)
        }
        println("MOVING, SENT: " + said.joinToString("; ")); assertTrue("the heaviest has $most", most < 800_000)
    }

    @Test fun aDamagedOneIsNoPicture() { for (t in listOf("", "{", "[]", "hello")) assertThrows(Exception::class.java) { Moving.read(ByteArrayInputStream(t.toByteArray())) } }

    // ---- fetching a pack

    private val drawing by lazy { c.assets.open("stickers/noto/1f602.json").use { it.readBytes() } }
    private fun zip(vararg all: Pair<String, ByteArray>) = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> all.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } } }.toByteArray()
    private fun table(b: ByteArray) = { set: String -> if (set == "noto") "P\ttea\tTea\ttea\t${b.size}\t${hash(b)}\t2\nF\ttea\t1f602\tlaughs\t\uD83D\uDE02\tlol\t2000\t0\nF\ttea\t2615\tcup\t☕\ttea\t2000\t0\n" else "" }
    /** A website that gives what [answer] says: null is "not there"; [slow] makes it stop after half. */
    private fun serving(answer: () -> ByteArray?, slow: Boolean = false, asked: () -> Unit = {}, go: (String) -> Unit) {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { executor = java.util.concurrent.Executors.newCachedThreadPool { r -> Thread(r).also { it.isDaemon = true } }; createContext("/stickers/") { x -> asked(); val b = answer(); runCatching { if (b == null) x.sendResponseHeaders(404, -1) else { x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { o -> if (slow) { o.write(b, 0, b.size / 2); o.flush(); Thread.sleep(8_000) } else o.write(b) } } }; x.close() }; start() }
        try { go("http://127.0.0.1:${s.address.port}/") } finally { s.stop(0) }
    }

    @Test fun aPackIsTakenOnlyWhole() {
        val good = zip("1f602.json" to drawing, "2615.json" to drawing, "../evil.json" to drawing); var answer: ByteArray? = good; var asked = 0
        serving({ answer }, asked = { asked++ }) { at -> runBlocking {
            val f = FreeSets(c, at, table(good)); f.look(); assertEquals(emptySet<String>(), f.here.value)
            answer = good.clone().also { it[good.size / 2] = (it[good.size / 2] + 1).toByte() }; assertThrows(NotWhole::class.java) { runBlocking { f.fetch("tea") } }
            answer = good + ByteArray(9); assertThrows(NotWhole::class.java) { runBlocking { f.fetch("tea") } }
            answer = good.copyOf(100); assertThrows(NotWhole::class.java) { runBlocking { f.fetch("tea") } }
            answer = ByteArray(0); assertThrows(NotWhole::class.java) { runBlocking { f.fetch("tea") } }
            answer = null; assertThrows(java.io.IOException::class.java) { runBlocking { f.fetch("tea") } }
            assertEquals(emptySet<String>(), f.here.value); assertEquals(emptyMap<String, Float>(), f.going.value); assertTrue("nothing is left behind", dir.listFiles().orEmpty().isEmpty())
            answer = good; f.fetch("tea"); assertEquals(setOf("tea"), f.here.value); assertEquals(emptyMap<String, Float>(), f.going.value); assertTrue(f.moving(f.packs[0].all[1]).millis > 0)
            val n = asked; f.fetch("tea"); assertEquals("it is not loaded twice", n, asked); assertEquals("only the pack itself lies there", listOf(f.packs[0].file), dir.list()!!.toList()); assertFalse(File(c.noBackupFilesDir, "evil.json").exists())
            val again = FreeSets(c, at, table(good)); again.look(); assertEquals("after a new start it is there", setOf("tea"), again.here.value)
            f.drop("tea"); assertEquals(emptySet<String>(), f.here.value); assertTrue(dir.listFiles().orEmpty().isEmpty())
        } }
    }

    /** The fingerprint is right, but one that the app knows is not in it: that is a fault of ours, and no pack with a hole is shown. */
    @Test fun aPackWithAHoleIsNotTaken() { val b = zip("1f602.json" to drawing); serving({ b }) { at -> val f = FreeSets(c, at, table(b)); assertThrows(NotWhole::class.java) { runBlocking { f.fetch("tea") } }; assertEquals(emptySet<String>(), f.here.value) } }

    @Test fun loadingCanBeEnded() {
        val good = zip("1f602.json" to drawing, "2615.json" to drawing)
        serving({ good }, slow = true) { at -> runBlocking {
            val f = FreeSets(c, at, table(good)); val job = async(Dispatchers.Default) { runCatching { f.fetch("tea") }.exceptionOrNull() }
            while ((f.going.value["tea"] ?: 0f) <= 0f) delay(20)
            f.fetch("tea"); assertTrue("a second touch changes nothing", "tea" in f.going.value)
            val t = System.nanoTime(); f.stop("tea"); job.join(); assertTrue("at once", System.nanoTime() - t < 4_000_000_000); assertTrue("${runCatching { job.await() }}", runCatching { job.await() }.let { it.exceptionOrNull() is CancellationException || it.getOrNull() is CancellationException })
            assertEquals(emptyMap<String, Float>(), f.going.value); assertEquals(emptySet<String>(), f.here.value); assertTrue(dir.listFiles().orEmpty().isEmpty())
        } }
    }

    /** What 1.9.2 had loaded in its own form, and a half pack of an app that was ended, are cleared away once. */
    @Test fun whatAnEarlierVersionLoadedGoes() = runBlocking {
        File(dir, "noto-0123456789ab").mkdirs(); File(dir, "noto-0123456789ab/1f602.webp").writeText("x"); File(dir, "faces-0.zip.part").writeText("half"); FreeSets(c).look(); assertEquals(emptyList<String>(), dir.list().orEmpty().toList())
    }

    @Test fun theyAreFoundInEveryTongue() {
        val f = FreeSets(c); fun found(q: String) = f.noto.filter { StickerWords.fits(q, it.find + it.means, listOf(it.face)) >= 4 }.map { it.file }
        for ((q, id) in listOf("laugh" to "1f602", "sirippu" to "1f602", "hasi" to "1f602", "சிரிப்பு" to "1f602", "हँसी" to "1f602", "kaadhal" to "2764-fe0f", "प्यार" to "2764-fe0f", "nandri" to "1f64f", "नमस्ते" to "1f64f", "மழை" to "1f327-fe0f", "mazhai" to "1f327-fe0f", "chai" to "2615", "kovam" to "1f621", "गुस्सा" to "1f621", "pirandhanaal" to "1f382", "\uD83D\uDD25" to "1f525")) assertTrue("$q: ${found(q)}", id in found(q))
        assertEquals("nothing is invented", emptyList<String>(), found("qwrtz"))
    }
}
