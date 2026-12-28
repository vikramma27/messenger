package app.relay.core

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.nio.file.Files as JFiles

/** The chats at two places: the whole copy at the first, the chats and the card at the second, and one code for both. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BesideTest {
    private lateinit var relay: Relay
    private lateinit var first: FolderShelf
    private lateinit var second: FolderShelf
    private val phones = ArrayList<Phone>()
    private val code = "482915"

    @Before fun up() { relay = Relay(); first = FolderShelf(JFiles.createTempDirectory("first").toFile(), "Blomp"); second = FolderShelf(JFiles.createTempDirectory("second").toFile()) }
    @After fun down() { phones.forEach { it.close() }; relay.close(); first.dir.deleteRecursively(); second.dir.deleteRecursively() }

    private suspend fun person(name: String, handle: String) = relay.join(name, handle).also { phones += it; it.e.attic.shelf = { first } }
    private fun fresh(name: String = "New phone") = Phone(name).also { phones += it; it.e.attic.shelf = { first } }
    private suspend fun Phone.photo(n: Int) = e.chats.send(id, "photo $n", listOf(e.media.prepare(FileKind.IMAGE, "image/jpeg") { it.write(ByteArray(60_000) { i -> (i * n).toByte() }) }))
    private suspend fun Phone.quiet() = until("everything of $name has gone") { e.dao.outboxFlow().first() == 0 }
    private suspend fun Phone.both() { e.attic.begin(first, code); e.save { it.copy(atticBeside = true) }; e.attic.saveBeside(second); assertTrue(e.attic.save(first)) }
    private fun gone(p: Phone) { p.close(); phones -= p }
    private suspend fun why(block: suspend () -> Unit): Throwable = runCatching { block() }.exceptionOrNull() ?: error("nothing went wrong")
    private fun FolderShelf.has() = listOf("key", "chats-", "f-").map { names(it).size }

    @Test fun theChatsGoToBothAndPhotosToTheFirst() = runBlocking {
        val a = person("Host", "host"); a.photo(3); a.e.chats.send(a.id, "Lamp oil"); a.quiet(); a.both()
        assertEquals(listOf(1, 1, 1), first.has()); assertEquals("no photo at the second", listOf(1, 1, 0), second.has())
        assertFalse(a.e.attic.besideDue()); assertFalse(a.e.attic.due())
        a.e.chats.send(a.id, "Two wicks"); a.quiet(); assertTrue(a.e.attic.besideDue()); repeat(3) { a.e.chats.send(a.id, "more $it"); a.quiet(); a.e.attic.saveBeside(second); a.e.attic.save(first) }
        assertEquals(listOf(1, 2, 1), first.has()); assertEquals("the last ones only", listOf(1, Attic.KEPT, 0), second.has())
    }

    @Test fun troubleAtOneNeverStopsTheOther() = runBlocking {
        val a = person("Host", "host"); a.e.chats.send(a.id, "Lamp oil"); a.quiet(); a.both(); a.e.chats.send(a.id, "Two wicks"); a.quiet()
        second.trouble = { ShelfTrouble(ShelfTrouble.Why.ASK) }; why { a.e.attic.saveBeside(second) }; assertTrue(a.e.attic.save(first))
        a.e.settings.value.run { assertEquals(Attic.ASK, atticBesideError); assertEquals("the first one knows nothing of it", "", atticError); assertTrue(attic && atticBeside) }
        second.trouble = null; a.e.chats.send(a.id, "Three"); a.quiet(); first.trouble = { ShelfTrouble(ShelfTrouble.Why.GONE, "", "Blomp") }
        a.e.attic.saveBeside(second); why { a.e.attic.save(first) }; a.e.settings.value.run { assertEquals("", atticBesideError); assertEquals(Attic.OTHER, atticError); assertTrue(atticBesideLast > 0) }
        assertFalse("the second has the newest", a.e.attic.besideDue()); assertTrue(a.e.attic.due())
    }

    @Test fun whenTheFirstIsGoneTheSecondOpensWithTheSameCode() = runBlocking {
        val a = person("Host", "host"); val g = a.photo(3); a.e.chats.send(a.id, "Lamp oil"); a.quiet(); a.both(); val id = a.id; gone(a)
        first.dir.listFiles()!!.forEach { it.delete() }
        val n = fresh(); n.e.attic.shelf = { second }; assertEquals(9, (why { n.e.attic.open(second, relay.door(), "000001") } as Attic.WrongCode).left)
        n.e.attic.open(second, relay.door(), code); n.online(); assertEquals(id, n.id); assertTrue(n.text(id).any { it.body == "Lamp oil" })
        n.e.settings.value.run { assertTrue(attic && !atticBeside); assertEquals("it goes on there", "", atticPlace); assertEquals("and knows where the photos lay", "Blomp", atticBefore) }
        assertTrue("the photo is not said to be there", n.e.dao.files(g).single().state != FileState.READY); assertTrue(n.e.attic.save(second)); assertEquals(1, second.names("key").size)
    }

    /** The second place opened the chats, and the first one is still there: connected again it goes on, with the same code, and the photos come back. */
    @Test fun fromTheSecondBackToTheFirst() = runBlocking {
        val a = person("Host", "host"); val g = a.photo(3); a.quiet(); a.both(); val id = a.id; gone(a)
        val n = fresh(); n.e.attic.shelf = { second }; n.e.attic.open(second, relay.door(), code); n.online(); assertEquals(id, n.id)
        assertEquals("the same code: this phone came out of it", Attic.Found.MINE, n.e.attic.look(first)); assertTrue(n.e.attic.known())
        n.e.attic.forget(); n.e.attic.shelf = { first }; n.e.attic.goOn(first); n.e.settings.value.run { assertEquals("Blomp", atticPlace); assertEquals("", atticBefore) }
        assertTrue(n.e.attic.save(first)); assertEquals(1, first.names("f-").size); assertEquals("one card, and it names this phone", Attic.Found.MINE, n.e.attic.look(first)); assertEquals(1, first.names("key").size)
        until("the photo comes back") { n.e.dao.files(g).single().state == FileState.READY }
        gone(n); val m = fresh("Another"); m.e.attic.open(first, relay.door(), code); assertEquals(id, m.id)
    }

    @Test fun aNewCodeIsForBoth() = runBlocking {
        val a = person("Host", "host"); a.e.chats.send(a.id, "Lamp oil"); a.quiet(); a.both(); a.e.attic.begin(first, "730264")
        // The second place has not heard of it yet, and is not shut out.
        val n = fresh(); assertEquals(9, (why { n.e.attic.open(second, relay.door(), "000001") } as Attic.WrongCode).left); a.e.attic.saveBeside(second); a.e.attic.save(first)
        val id = a.id; gone(a); assertTrue(why { n.e.attic.open(second, relay.door(), code) } is Attic.WrongCode); n.e.attic.shelf = { second }; n.e.attic.open(second, relay.door(), "730264"); assertEquals(id, n.id)
    }

    @Test fun whatAnotherAccountKeepsThereIsNotTouched() = runBlocking {
        val b = person("Guest", "guest"); b.photo(5); b.quiet(); b.e.attic.shelf = { second }; b.e.attic.begin(second, "730264"); b.e.attic.save(second)
        val a = person("Host", "host"); a.e.chats.send(a.id, "Lamp oil"); a.quiet(); a.e.attic.begin(first, code); a.e.save { it.copy(atticBeside = true) }
        assertTrue(why { a.e.attic.saveBeside(second) } is IOException); a.e.settings.value.run { assertEquals(Attic.MOVED, atticBesideError); assertFalse(atticBeside); assertTrue(attic) }
        a.e.attic.endBeside(second); assertEquals("of somebody else", listOf(1, 1, 1), second.has())
        a.e.save { it.copy(atticBeside = true) }; a.e.attic.saveBeside(second, take = true); assertEquals("replaced, as the person said", listOf(1, 1, 0), second.has()); assertEquals(Attic.Found.MINE, a.e.attic.look(second))
        a.e.attic.endBeside(second); assertEquals(0, second.names("").size); assertEquals("the first one stays", 1, first.names("key").size)
    }

    /** The copy lay whole at the second place before: what was there of this account stays, and the card is the new one. */
    @Test fun movedFromTheSecondToTheFirst() = runBlocking {
        val a = person("Host", "host"); a.photo(3); a.quiet(); a.e.attic.shelf = { second }; a.e.attic.begin(second, code); a.e.attic.save(second); assertEquals(listOf(1, 1, 1), second.has())
        a.e.attic.forget(); a.e.attic.shelf = { first }; a.both(); assertEquals(listOf(1, 1, 1), first.has()); assertEquals(1, second.names("key").size); assertEquals("the photos of before are not deleted", 1, second.names("f-").size)
        val id = a.id; gone(a); val n = fresh(); n.e.attic.shelf = { second }; n.e.attic.open(second, relay.door(), code); assertEquals(id, n.id)
    }
}
