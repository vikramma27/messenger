package app.relay

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import app.relay.core.StickerWords
import app.relay.core.Webp
import app.relay.ui.Yarnfolk
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The stickers of our own, each of them: read, painted, whole at rest, and as the file that others get. */
@RunWith(RobolectricTestRunner::class)
class YarnfolkTest {
    private val c get() = RuntimeEnvironment.getApplication()
    private val side = 128
    private fun Bitmap.dots() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
    private fun keep(b: Bitmap, name: String) { File("build/shots").mkdirs(); FileOutputStream("build/shots/$name.png").use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }

    @Test fun theLibraryIsWhole() = runBlocking {
        val all = Yarnfolk.all(c)
        assertTrue("${all.size}", all.size >= 300); assertEquals("each has its own number", all.size, all.map { it.id }.toSet().size)
        assertEquals("every pack has stickers, and every sticker a pack", Yarnfolk.PACKS.map { it.id }.toSet(), all.map { it.pack }.toSet())
        for (o in all) { assertTrue(o.id, Regex("[a-z0-9][a-z0-9-]{0,39}").matches(o.id)); assertTrue("${o.id} says what it means", o.means.length in 5..60 && o.faces.isNotEmpty() && o.find.size > 1); assertTrue("${o.id} ${o.millis}", o.millis in 500..4000) }
    }

    /** In a chat a sticker is 120 dp wide or more. The maker measures the small letters of each word there and writes it down; none may be lower than 8 dp. */
    @Test fun everyWordCanBeReadInAChat() {
        val all = listOf("own", "folk").flatMap { f -> c.assets.open("stickers/$f.txt").use { it.readBytes().decodeToString() }.lines() }.filter { it.isNotEmpty() }.map { it.split('\t') }
        assertEquals("a word without its height, or a height without a word", emptyList<String>(), all.filter { x -> x[4].any { it.isLetter() } == (x[8] == "-") }.map { it[1] })
        assertEquals(emptyList<String>(), all.filter { it[8] != "-" && it[8].toFloat() < 8f }.map { "${it[1]} ${it[8]}" })
    }

    /** At no moment is one empty or cut off at the edge, and the end goes over into the beginning. */
    @Test fun everyOneIsPaintedWholeAndMoves() = runBlocking {
        val all = Yarnfolk.all(c); val day = Bitmap.createBitmap(14 * 148, (all.size + 13) / 14 * 148, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFEFECE5.toInt()) }
        val night = day.copy(Bitmap.Config.ARGB_8888, true).apply { eraseColor(0xFF1E1B18.toInt()) }; val worst = ArrayList<String>()
        all.forEachIndexed { i, o ->
            val d = Yarnfolk.drawn(c, o); val first = d.bitmap(side).dots()
            assertTrue("${o.id} is empty", first.count { it ushr 24 > 200 } > side * side / 12)
            val end = d.bitmap(side, 1f).dots() // rays that turned by one place are the same picture with edges rounded another way: what counts is a jump that is seen
            val jumps = first.indices.count { n -> listOf(0, 8, 16, 24).any { k -> kotlin.math.abs((first[n] ushr k and 255) - (end[n] ushr k and 255)) > 48 } }
            if (jumps > side * side / 500) worst += "${o.id} does not end where it began: $jumps dots"
            var moved = false
            for (k in 0..7) { val p = d.bitmap(side, k / 8f).dots(); if (!p.contentEquals(first)) moved = true; for (n in 0 until side) if (listOf(p[n], p[n * side], p[(side - 1) * side + n], p[n * side + side - 1]).any { it ushr 24 > 60 }) worst += "${o.id} at $k" }
            assertTrue("${o.id} stands still", moved)
            for (b in listOf(day, night)) Canvas(b).drawBitmap(d.bitmap(140), i % 14 * 148f + 4, i / 14 * 148f + 4, null)
        }
        keep(day, "stickers-own-day"); keep(night, "stickers-own-night"); assertEquals("over the edge, or a jump at the end", emptyList<String>(), worst.distinctBy { it.substringBefore(' ') })
    }

    /** What another phone gets is an ordinary picture file: small, looked through without fault by the rules for files from elsewhere, and whole for an app that shows only its first picture. */
    @Test fun aSentOneIsAnOrdinaryFile() = runBlocking {
        var most = 0; val said = ArrayList<String>()
        for (o in Yarnfolk.all(c).filterIndexed { i, _ -> i % 9 == 0 }) {
            val t = System.nanoTime(); val b = Yarnfolk.file(c, o); val l = Webp.look(b); most = maxOf(most, b.size)
            said += "${o.id} ${b.size / 1024} KB ${l.frames} frames ${(System.nanoTime() - t) / 1_000_000} ms"
            assertTrue("${o.id} moves", l.moves); assertEquals(Yarnfolk.SENT, l.width); assertTrue("${l.millis} of ${o.millis}", l.millis in o.millis - 100L..o.millis)
            val still = BitmapFactory.decodeByteArray(b, 0, b.size); assertEquals("an older phone shows it as a picture", Yarnfolk.SENT, still.width)
            assertTrue("and it is clear around the sticker", still.getPixel(0, 0) ushr 24 == 0 && still.dots().count { it ushr 24 > 200 } > 10_000)
            assertArrayEquals("the second time it is there already", b, Yarnfolk.file(c, o))
        }
        println("STICKER FILES: $said"); assertTrue("$most bytes", most < 500_000)
    }

    /** A cut file from before, or one of an ended app, is not sent. */
    @Test fun aHalfWrittenFileIsMadeAgain() = runBlocking {
        val o = Yarnfolk.all(c).first(); val b = Yarnfolk.file(c, o); val f = File(c.cacheDir, "stickers").listFiles()!!.single { it.name.startsWith(o.id + "-") }
        f.writeBytes(b.copyOf(b.size / 2)); assertArrayEquals(b, Yarnfolk.file(c, o))
    }

    @Test fun theyAreFoundByWhatOneWouldType() = runBlocking {
        val all = Yarnfolk.all(c); val packs = Yarnfolk.PACKS.associateBy { it.id }
        fun found(q: String) = all.filter { StickerWords.fits(q, it.find + it.text + it.means + packs.getValue(it.pack).find, it.faces) > 0 }.map { it.id }
        for ((q, id) in listOf("saapadu" to "meals", "sirippu" to "haha-button", "kovam" to "kovam", "saaptiya" to "saaptiya", "சரி" to "sari-yarn", "नमस्ते" to "namaste", "😂" to "haha-button", "good night" to "good-night", "ok" to "ok-button", "thanks" to "nandri", "biryani" to "biryani", "exam" to "exam")) assertTrue("$q: ${found(q)}", id in found(q))
        assertEquals("nothing is invented", emptyList<String>(), found("qwrtz"))
    }
}
