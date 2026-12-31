package app.relay.core

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.file.Files as JFiles

/** The first cloud is full: photos and files go on in the second one, and each is found where it lies. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OverflowTest {
    private lateinit var relay: Relay
    private lateinit var first: FolderShelf
    private lateinit var second: FolderShelf
    private val phones = ArrayList<Phone>()
    private val code = "482915"

    @Before fun up() { relay = Relay(); first = FolderShelf(JFiles.createTempDirectory("first").toFile(), "Blomp"); second = FolderShelf(JFiles.createTempDirectory("second").toFile()) }
    @After fun down() { phones.forEach { it.close() }; relay.close(); first.dir.deleteRecursively(); second.dir.deleteRecursively() }

    private fun Phone.ways() { phones += this; e.attic.shelf = { first }; e.attic.second = { second } }
    private suspend fun person() = relay.join("Host", "host").also { it.ways() }
    private fun fresh(name: String = "New phone") = Phone(name).also { it.ways() }
    private fun bytes(n: Int) = ByteArray(BIG) { i -> (i * n).toByte() }
    private suspend fun Phone.photo(n: Int): String = e.chats.send(id, "photo $n", listOf(e.media.prepare(FileKind.IMAGE, "image/jpeg") { it.write(bytes(n)) })).also { quiet() }
    private suspend fun Phone.quiet() = until("everything of $name has gone") { e.dao.outboxFlow().first() == 0 }
    private suspend fun Phone.row(g: String) = e.dao.files(g).single()
    private suspend fun Phone.content(g: String) = row(g).let { f -> if (f.state != FileState.READY) null else e.media.open(f).use { it.readBytes() } }
    private suspend fun Phone.both() { e.attic.begin(first, code); e.save { it.copy(atticBeside = true) }; e.attic.saveBeside(second); assertTrue(e.attic.save(first)) }
    private suspend fun Phone.copy() { e.attic.saveBeside(second); assertTrue(e.attic.save(first)) }
    private suspend fun Phone.cloud() = e.attic.cloud().first()!!
    private fun FolderShelf.files() = names("f-").size
    private fun FolderShelf.full(but: Long = 0) { limit = dir.listFiles()!!.sumOf { it.length() } + but }
    private fun gone(p: Phone) { p.close(); phones -= p }
    private suspend fun why(block: suspend () -> Unit): Throwable = runCatching { block() }.exceptionOrNull() ?: error("nothing went wrong")

    /** One photo at the first place, then no room there for another one, and one more at the second. */
    private suspend fun spilled(): Triple<Phone, String, String> {
        val a = person(); val one = a.photo(3); a.both(); first.full(BIG / 2L)
        val two = a.photo(5); a.copy()
        return Triple(a, one, two)
    }

    @Test fun whenTheFirstIsFullTheyGoOnAtTheSecond() = runBlocking {
        val (a, _, two) = spilled()
        assertEquals(1, first.files()); assertEquals(1, second.files())
        assertEquals("nothing is wrong", "", a.e.settings.value.atticError)
        a.cloud().run { assertEquals(1, files); assertEquals(1, over); assertEquals(a.row(two).size, overBytes); assertFalse(full) }
        assertEquals("as it lies encrypted on the phone", a.row(two).hash, Attic.print(second.files("f-").single()))
        first.taken.clear(); second.taken.clear(); a.e.chats.send(a.id, "Lamp oil"); a.quiet(); a.copy()
        assertEquals("nothing goes up twice", 0, (first.taken + second.taken).count { it.startsWith("f-") })
        assertFalse(a.e.attic.due())
        // Room at the first again: what is new goes there, and what lies at the second stays there.
        first.limit = -1; a.photo(7); a.copy(); assertEquals(2, first.files()); assertEquals(1, second.files())
    }

    @Test fun aNewPhoneFindsEachWhereItLies() = runBlocking {
        val (a, one, two) = spilled(); gone(a)
        val n = fresh(); n.e.attic.second = { null }; n.e.attic.open(first, relay.door(), code); n.online()
        until("the one at the first place") { n.content(one) != null }
        assertEquals("it is known that one lies at the other place", 1, n.e.attic.onlyThere(first = false).size)
        n.e.dao.files(two).single().let { n.e.media.fetch(it.id) }; assertEquals("not connected yet", LoadTrouble.BEYOND, n.e.media.whyNow(n.row(two).id)); assertEquals(FileState.FAILED, n.row(two).state)
        n.e.attic.second = { second }; assertEquals(FileState.READY, n.e.media.fetch(n.row(two).id)); assertArrayEquals(bytes(5), n.content(two)); assertArrayEquals(bytes(3), n.content(one))
        n.e.save { it.copy(atticBeside = true) }; first.taken.clear(); second.taken.clear(); n.copy()
        assertEquals("and lays down nothing twice", 0, (first.taken + second.taken).count { it.startsWith("f-") }); assertEquals(1, n.cloud().over)
    }

    @Test fun aNewPhoneThatBeginsAtTheSecondGetsBoth() = runBlocking {
        val (a, one, two) = spilled(); gone(a)
        val n = fresh(); n.e.attic.shelf = { second }; n.e.attic.second = { null }; n.e.attic.open(second, relay.door(), code); n.online()
        until("the one that lies there") { n.content(two) != null }; assertTrue(n.content(one) == null)
        n.e.attic.forget(); n.e.attic.shelf = { first }; n.e.attic.second = { second }; n.e.attic.goOn(first); n.e.save { it.copy(atticBeside = true) }
        until("the other one follows") { n.e.media.fetch(n.row(one).id); n.content(one) != null }
        second.taken.clear(); first.full(BIG / 2L); n.copy(); assertEquals("it lies at the second already", 0, second.taken.count { it.startsWith("f-") }); assertEquals(1, first.files()); assertEquals(1, second.files())
    }

    @Test fun bothFullIsSaidAndGoesOnLater() = runBlocking {
        val (a) = spilled(); second.full(BIG / 2L); a.photo(7); a.e.attic.saveBeside(second)
        assertEquals(ShelfTrouble.Why.FULL, (why { a.e.attic.save(first) } as ShelfTrouble).why)
        assertEquals(Attic.FULL, a.e.settings.value.atticError); assertEquals("the chats are there", "", a.e.settings.value.atticBesideError)
        a.cloud().run { assertTrue(full); assertEquals(1, files); assertEquals(1, over) }; assertTrue(a.e.attic.due())
        second.limit = -1; a.copy(); assertEquals("", a.e.settings.value.atticError); assertEquals(2, second.files()); assertFalse(a.cloud().full)
    }

    /** The mail of the person lives in the second place, too. */
    @Test fun theLastGigabyteOfTheSecondStaysFree() = runBlocking {
        val a = person(); a.photo(3); a.both(); first.full(BIG / 2L); a.photo(5)
        second.room = Shelf.Room(0, Attic.SPARE + 1_000); a.e.attic.saveBeside(second); assertTrue(why { a.e.attic.save(first) } is ShelfTrouble); assertEquals(0, second.files()); assertTrue(a.cloud().full)
        second.room = Shelf.Room(0, Attic.SPARE + 2 * BIG); a.copy(); assertEquals(1, second.files())
    }

    /** Photos leave the chats of tomorrow some room at the first place, once there is a second. */
    @Test fun theFirstKeepsRoomForTheChats() = runBlocking {
        val a = person(); a.photo(3); a.both(); a.photo(5); first.room = Shelf.Room(1_000, 1_000L + (64L shl 20))
        a.copy(); assertEquals(1, first.files()); assertEquals(1, second.files())
    }

    @Test fun withoutASecondPlaceItIsAsBefore() = runBlocking {
        val a = person(); a.photo(3); a.e.attic.begin(first, code); a.e.attic.save(first); first.full(BIG / 2L); a.photo(5)
        assertTrue(why { a.e.attic.save(first) } is ShelfTrouble); assertEquals(Attic.FULL, a.e.settings.value.atticError); assertEquals("nobody said yes to it", 0, second.names("").size)
        // Its room is used to the end: nothing else could hold them.
        first.limit = -1; first.room = Shelf.Room(1_000, 2_000L + BIG); assertTrue(a.e.attic.save(first)); assertEquals(2, first.files())
    }

    @Test fun halfSentIsSentOnceMoreAndNeverTwice() = runBlocking {
        val a = person(); a.photo(3); a.both(); first.full(BIG / 2L); a.photo(5); a.photo(7)
        a.e.attic.saveBeside(second); second.breaksAfter = 1; assertTrue(why { a.e.attic.save(first) } is ShelfTrouble)
        assertEquals("one arrived", 1, second.files()); assertEquals("the second place is what needs help", Attic.OTHER, a.e.settings.value.atticBesideError)
        second.breaksAfter = -1; a.copy(); assertEquals(2, second.files()); assertEquals(2, second.names("f-").toSet().size); assertEquals("", a.e.settings.value.run { atticError + atticBesideError })
        // It arrived, but the app ended before that was written down.
        val h = a.e.tx { kvStarting(Attic.OVER) }.first(); a.e.tx { put(Kv(h.k, ("+" + h.v.decodeToString()).encodeToByteArray())) }
        second.taken.clear(); a.copy(); assertEquals(0, second.taken.count { it.startsWith("f-") }); assertEquals(2, a.cloud().over)
    }

    @Test fun whileTheSecondIsClosedNothingIsSentAgain() = runBlocking {
        val (a) = spilled(); second.trouble = { ShelfTrouble(ShelfTrouble.Why.ASK) }; first.limit = -1; first.taken.clear(); a.photo(7)
        assertTrue(a.e.attic.save(first)); assertEquals("only the new one", 1, first.taken.count { it.startsWith("f-") }); assertEquals(1, a.cloud().over); assertEquals("", a.e.settings.value.atticError)
        first.full(BIG / 2L); a.photo(9); assertTrue(why { a.e.attic.save(first) } is ShelfTrouble); assertEquals(Attic.FULL, a.e.settings.value.atticError)
        second.trouble = null; a.copy(); assertEquals(2, second.files())
    }

    @Test fun goneFromTheSecondItIsLaidDownAnew() = runBlocking {
        val (a) = spilled(); second.files("f-").forEach { it.delete() }; a.copy(); assertEquals(1, second.files()); assertEquals(0, a.cloud().lost)
    }

    @Test fun whatIsDeletedLeavesTheSecondToo() = runBlocking {
        val (a, _, two) = spilled(); a.e.chats.delete(listOf(a.e.dao.message(two)!!), true); a.quiet(); a.copy(); assertEquals(0, second.files()); assertEquals(0, a.cloud().over); assertEquals(1, first.files())
        a.photo(7); a.copy(); assertEquals(1, second.files()); a.e.save { it.copy(atticMedia = false) }; a.copy(); assertEquals("without photos and files", 0, second.files() + first.files())
    }

    @Test fun whatLiesAtTheSecondMayLeaveThePhoneAndComesBack() = runBlocking {
        val (a, _, two) = spilled(); a.copy(); val f = a.row(two)
        assertEquals(1, a.e.space.clear(first, listOf(f.id)).files); assertTrue(a.content(two) == null); assertTrue("asked at that place", second.pinned.isNotEmpty())
        a.copy(); assertEquals("it stays there", 1, second.files()); assertEquals(1, a.e.attic.onlyThere(first = false).size); assertEquals(0, a.e.attic.onlyThere(second = false).size)
        // The person wants nothing at the second place any more: first it comes back.
        assertEquals(1, (why { a.e.attic.endBeside(second) } as Attic.OnlyThere).files); assertEquals(1, second.files())
        assertEquals(0, a.e.space.bringBack(1L shl 40, first = false)); assertArrayEquals(bytes(5), a.content(two))
        a.e.attic.endBeside(second); assertEquals(0, second.names("").size); a.e.save { it.copy(atticBeside = false) }
        first.limit = -1; assertTrue(a.e.attic.due()); assertTrue(a.e.attic.save(first)); assertEquals("now it lies at the first", 2, first.files()); assertEquals(0, a.cloud().over)
    }

    @Test fun aDamagedOneAtTheSecondDoesNotLetThePhoneForget() = runBlocking {
        val (a, _, two) = spilled(); a.copy(); second.files("f-").single().let { f -> f.writeBytes(f.readBytes().also { it[100] = (it[100] + 1).toByte() }) }
        assertEquals(0, a.e.space.clear(first, listOf(a.row(two).id)).files); assertArrayEquals(bytes(5), a.content(two))
        a.copy(); assertEquals("and a whole one takes its place", listOf(a.row(two).hash), second.files("f-").map { Attic.print(it) })
    }

    /** The chats of somebody else lie at the second place: nothing of this person goes there. */
    @Test fun nothingGoesToAPlaceWithoutTheChats() = runBlocking {
        val a = person(); a.photo(3); a.e.attic.begin(first, code); a.e.save { it.copy(atticBeside = true) }; a.e.attic.save(first); first.full(BIG / 2L); a.photo(5)
        assertTrue(why { a.e.attic.save(first) } is ShelfTrouble); assertEquals(0, second.names("").size); a.copy(); assertEquals(1, second.files())
    }

    companion object { private const val BIG = 600_000 }
}
