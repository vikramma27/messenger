package app.relay.core

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * Files as large as the app lets anybody send, and a little more. Most of such a file lies on the other phone already, as after a break, and only its
 * end travels: past the place where numbers of 32 bits run over. The rest are zeros that take no room on the disk, with pieces in between that tell
 * where they are.
 */
@RunWith(RobolectricTestRunner::class)
class TwoGigabytesTest {
    private lateinit var relay: Relay
    private val between = Between()
    private val phones = ArrayList<Phone>()
    private val edge = 1L shl 31
    private val size = 2_199_000_000L
    private val here = 2_100_000_000L
    private val marks = listOf(0L, 700_000_000L, edge - 5_000, edge + 40_000_000, size - 9_000)

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it; it.e.straight.cables = between; it.e.straight.firstPause = 100 }
    private fun Phone.file(guid: String) = e.dao.files(guid).single()
    private suspend fun Phone.step(guid: String, s: Straight.Step) = until("$name is at $s", 20, { "${e.straight.now.value}" }) { e.straight.now.value[file(guid).id]?.step == s }
    private fun piece(i: Int) = ByteArray(9_000) { (it * 31 + i * 7 + 1).toByte() }
    private fun fill(f: File, to: Long) = RandomAccessFile(f, "rw").use { o -> o.setLength(to); marks.forEachIndexed { i, at -> if (at + 9_000 <= to) { o.seek(at); o.write(piece(i)) } } }
    private fun print(f: File) = MessageDigest.getInstance("SHA-256").let { sha -> val b = ByteArray(1 shl 18); f.inputStream().use { s -> while (true) { val n = s.read(b); if (n < 0) break; sha.update(b, 0, n) } }; sha.digest().b64() }

    @Test fun theEndOfTheLargestFileGoesOnAfterABreakAndAWrongByteIsFoundThere() = runBlocking {
        assertTrue("the test goes to the end of what is allowed", size > Straight.LARGEST + Straight.LARGEST / 1000 && size > edge && size <= Straight.MOST && size > Straight.MOST - 2_000_000)
        assertTrue("and has too little memory for the whole file", Runtime.getRuntime().maxMemory() < size)
        val a = person("Host"); val b = person("Guest"); befriend(a, b); b.e.media.metered = { true }
        val made = a.e.media.prepare(FileKind.FILE, "application/zip", "archive.zip") { it.write(1) }
        val own = a.e.files.file(made.path!!); own.delete(); fill(own, size)
        val g = a.e.chats.send(b.id, "", listOf(made.copy(size = size, hash = print(own)))); until("the message is there") { b.e.dao.files(g).isNotEmpty() }
        assertEquals(size, b.file(g).size)
        // So much came before the line broke, or the app was ended.
        val id = b.file(g).id; val path = b.e.files.newPath(); fill(b.e.files.part(path), here); b.e.tx { update(file(id)!!.copy(path = path)) }
        // One byte too little room for what is still missing: nothing begins. Then there is just enough.
        val need = size - here + (200L shl 20)
        b.e.straight.room = { need - 1 }; b.e.straight.allow(id); b.step(g, Straight.Step.FULL); assertEquals(0L, between.carried.get())
        between.breaks = 30_000_000; between.spoils = 60_000_000
        b.e.straight.room = { need }; b.e.straight.look(true)
        until("the file is there", 600, { "${b.file(g).state} ${b.e.straight.now.value}" }) { b.file(g).state == FileState.READY }
        assertEquals("spoiled once", -1L, between.spoils); assertEquals("broken once", 2, between.lines)
        assertTrue("only the end and one piece again: ${between.carried.get()}", between.carried.get() < size - here + 10_000_000)
        assertTrue("never much on the way: ${between.most}", between.most < 5_000_000)
        val f = b.e.files.file(b.file(g).path!!); assertEquals(size, f.length())
        RandomAccessFile(f, "r").use { s -> marks.forEachIndexed { i, at -> val x = ByteArray(9_000); s.seek(at); s.readFully(x); assertArrayEquals("at $at", piece(i), x) } }
        assertEquals(0, relay.count("blobs"))
    }

    /** It is locked on the way in and read again at any place, as a video is, without what lies before. */
    @Test fun aFileThisLargeIsLockedAndReadAtAnyPlace() {
        val files = Files(File(System.getProperty("java.io.tmpdir"), "large-${newId()}"))
        try {
            val part = ByteArray(1_000_000) { (it * 13).toByte() }; val n = 2_180
            val s = files.store { o -> repeat(n) { i -> part[0] = i.toByte(); part[1] = (i shr 8).toByte(); o.write(part) } }
            assertEquals(files.file(s.path).length(), s.size); assertTrue("what the locking adds: ${s.size}", s.size in n * 1_000_000L..n * 1_001_000L)
            files.seek(s.path, s.key).use { c ->
                for (i in listOf(n - 1, 0, 2_147, 2_148, 1_000)) {
                    val x = ByteBuffer.allocate(50_000); c.position(i * 1_000_000L); while (x.hasRemaining()) check(c.read(x) >= 0) { "ended" }
                    part[0] = i.toByte(); part[1] = (i shr 8).toByte(); assertArrayEquals("piece $i", part.copyOf(50_000), x.array())
                }
            }
        } finally { files.dir.deleteRecursively() }
    }
}
