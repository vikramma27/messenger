package app.relay.core

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    /** A file nobody can press together, so that every byte has to travel. */
    private val film = ByteArray(6 shl 20).also { java.util.Random(7).nextBytes(it) }
    private fun Phone.content(id: Long) = e.media.open(e.dao.file(id)!!).use { it.readBytes() }

    private suspend fun behind(wire: Wire, name: String) = Phone(name).also { phones += it; it.e.account.join(wire.door(), name.lowercase(), name); it.online() }

    /** Lost in the middle: with a word (the other end closed it) or without (the phone left the Wi-Fi). What had arrived is not sent again. */
    @Test fun aFileOnItsWayUpGoesOnWhereItsConnectionBroke() = runBlocking {
        val a = person("Host")
        for (silently in listOf(false, true)) Wire(relay).use { wire ->
            val b = behind(wire, if (silently) "Guest_two" else "Guest_one"); befriend(a, b)
            until("caught up") { b.e.caughtUp.value }
            val f = b.e.media.prepare(FileKind.FILE, "application/octet-stream", "film.bin") { it.write(film) }
            wire.carried.set(0); wire.breakAfter(3L shl 20, silently)
            val g = b.e.chats.send(a.id, "", listOf(f))
            if (silently) { until("it stands still") { wire.carried.get() > 2 shl 20 }; delay(500); b.e.kick() } // as the app does when the network changes
            until("it is sent (silently: $silently)", 45) { b.e.dao.message(g)!!.state in SendState.SENT..SendState.READ }
            assertTrue("the first half only once: ${wire.carried.get()}", wire.carried.get() < 8L shl 20)
            until("the other has it") { a.e.dao.files(g).singleOrNull()?.state == FileState.READY }
            assertTrue("every byte is right", a.content(a.e.dao.files(g).single().id).contentEquals(film))
        }
    }

    @Test fun aFileOnItsWayDownGoesOnWhereItsConnectionBroke() = runBlocking {
        val a = person("Host")
        for (silently in listOf(false, true)) Wire(relay).use { wire ->
            val b = behind(wire, if (silently) "Guest_two" else "Guest_one"); befriend(a, b)
            b.e.save { it.copy(autoWifi = emptySet()) }
            val f = a.e.media.prepare(FileKind.FILE, "application/octet-stream", "film.bin") { it.write(film) }
            val g = a.e.chats.send(b.id, "", listOf(f))
            until("the news arrives", 45) { b.e.dao.files(g).isNotEmpty() }
            val id = b.e.dao.files(g).single().id
            wire.carried.set(0); wire.breakAfter(3L shl 20, silently)
            val got = async { b.e.media.fetch(id) }
            if (silently) { until("it stands still") { wire.carried.get() > 2 shl 20 }; delay(500); b.e.kick() }
            assertEquals("by itself, without a tap (silently: $silently)", FileState.READY, got.await())
            assertTrue("the first half only once: ${wire.carried.get()}", wire.carried.get() < 8L shl 20)
            assertTrue("every byte is right", b.content(id).contentEquals(film))
        }
    }

    /** Android ends the app in the middle: it does not load for ever afterwards, and what is here already stays. */
    @Test fun aDownloadTheAppDidNotSurviveIsTakenUpAgain() = runBlocking {
        val a = person("Host")
        Wire(relay).use { wire ->
            val b = behind(wire, "Guest"); befriend(a, b)
            b.e.save { it.copy(autoWifi = emptySet()) }
            val g = a.e.chats.send(b.id, "", listOf(a.e.media.prepare(FileKind.FILE, "application/octet-stream", "film.bin") { it.write(film) }))
            until("the news arrives", 45) { b.e.dao.files(g).isNotEmpty() }
            val id = b.e.dao.files(g).single().id
            wire.breakAfter(3L shl 20, silently = true)
            b.e.scope.async { b.e.media.fetch(id) }
            until("half of it is here") { b.e.dao.file(id)!!.let { it.state == FileState.LOADING && it.path != null && b.e.files.part(it.path!!).length() > 2 shl 20 } }
            b.down(); b.up(); b.online()
            assertEquals("it waits for a tap again", FileState.REMOTE, b.e.dao.file(id)!!.state)
            wire.carried.set(0)
            assertEquals(FileState.READY, b.e.media.fetch(id))
            assertTrue("only the rest came: ${wire.carried.get()}", wire.carried.get() < 5L shl 20)
            assertTrue(b.content(id).contentEquals(film))
        }
    }

    @Test fun twoTapsAreOneDownload() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        a.e.save { it.copy(autoWifi = emptySet()) }
        val id = fileFor(a, b, "note.txt")
        val times = java.util.concurrent.atomic.AtomicInteger()
        a.e.media.downloaded = { times.incrementAndGet(); Thread.sleep(300) }
        val all = List(3) { async { a.e.media.fetch(id) } }.map { it.await() }
        assertEquals(List(3) { FileState.READY }, all)
        assertEquals("fetched once", 1, times.get())
        assertEquals("a later tap finds it here", FileState.READY, a.e.media.fetch(id)); assertEquals(1, times.get())
    }

    @Test fun troubleOfThePhoneIsNotCalledNoConnection() {
        assertEquals(LoadTrouble.FULL, LoadTrouble.of(IOException("ENOSPC (No space left on device)")))
        assertEquals(LoadTrouble.OFFLINE, LoadTrouble.of(java.net.UnknownHostException("relay")))
        assertEquals(LoadTrouble.PHONE, LoadTrouble.of(IOException("EROFS (Read-only file system)")))
    }
}
