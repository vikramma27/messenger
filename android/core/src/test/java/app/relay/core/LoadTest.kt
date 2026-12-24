package app.relay.core

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

/** A photo, video or file that does not load says why, and a tap tries again. */
@RunWith(RobolectricTestRunner::class)
class LoadTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it }

    private suspend fun fileFor(a: Phone, b: Phone, name: String): Long {
        val f = b.e.media.prepare(FileKind.FILE, "text/plain", name) { it.write("text of $name".encodeToByteArray()) }
        val g = b.e.chats.send(a.id, "", listOf(f))
        until("arrives") { a.e.dao.files(g).isNotEmpty() }
        return a.e.dao.files(g).single().id
    }

    @Test fun aFullPhoneSaysSoAndATapTriesAgain() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        a.e.media.downloaded = { throw IOException("write failed: ENOSPC (No space left on device)") }
        val id = fileFor(a, b, "note.txt")
        a.e.media.fetch(id) // it may already have tried by itself
        until("failed") { a.e.dao.file(id)!!.state == FileState.FAILED }
        assertEquals("a full phone, not the network", LoadTrouble.FULL, a.e.media.whyNow(id))
        a.e.media.downloaded = {}
        assertEquals("a tap tries again", FileState.READY, a.e.media.fetch(id))
        assertNull(a.e.media.whyNow(id))
    }

    @Test fun noConnectionIsSaid() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        a.e.media.downloaded = { throw java.net.ConnectException("Connection refused") }
        val id = fileFor(a, b, "note.txt")
        a.e.media.fetch(id)
        until("failed") { a.e.dao.file(id)!!.state == FileState.FAILED }
        assertEquals(LoadTrouble.OFFLINE, a.e.media.whyNow(id))
        a.e.media.downloaded = {}
        assertEquals(FileState.READY, a.e.media.fetch(id))
    }

    @Test fun aDamagedFileIsSaidAndComesAgain() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        a.e.media.downloaded = { it.writeBytes(byteArrayOf(1, 2, 3)) }
        val id = fileFor(a, b, "note.txt")
        a.e.media.fetch(id)
        until("failed") { a.e.media.whyNow(id) == LoadTrouble.DAMAGED }
        a.e.media.downloaded = {}
        a.e.media.fetch(id) // the sender's phone is asked for it again
        until("here after all") { a.e.dao.file(id)!!.state == FileState.READY }
        assertEquals("text of note.txt", a.e.media.open(a.e.dao.file(id)!!).use { it.readBytes().decodeToString() })
    }

    @Test fun troubleOfThePhoneIsNotCalledNoConnection() {
        assertEquals(LoadTrouble.FULL, LoadTrouble.of(IOException("ENOSPC (No space left on device)")))
        assertEquals(LoadTrouble.OFFLINE, LoadTrouble.of(java.net.UnknownHostException("relay")))
        assertEquals(LoadTrouble.PHONE, LoadTrouble.of(IOException("EROFS (Read-only file system)")))
    }
}
