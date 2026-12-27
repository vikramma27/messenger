package app.relay.core

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.nio.file.Files as JFiles

/** The copy in the person's own cloud: what goes there, who can open it, and the way back to a new phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AtticTest {
    private lateinit var relay: Relay
    private lateinit var cloud: FolderShelf
    private val phones = ArrayList<Phone>()
    private val code = "482 915"

    @Before fun up() { relay = Relay(); cloud = FolderShelf(JFiles.createTempDirectory("cloud").toFile()) }
    @After fun down() { phones.forEach { it.close() }; relay.close(); cloud.dir.deleteRecursively() }

    private suspend fun person(name: String, handle: String) = relay.join(name, handle).also { phones += it; it.e.attic.shelf = { cloud } }
    private fun fresh(name: String = "New phone") = Phone(name).also { phones += it; it.e.attic.shelf = { cloud } }
    private suspend fun Phone.photo(chat: String, n: Int, size: Int = 60_000, once: Boolean = false): String {
        val f = e.media.prepare(FileKind.IMAGE, "image/jpeg") { it.write(ByteArray(size) { i -> (i * n).toByte() }) }
        return e.chats.send(chat, "photo $n", listOf(if (once) f.copy(once = true) else f))
    }
    private suspend fun Phone.quiet() = until("everything of $name has gone") { e.dao.outboxFlow().first() == 0 }
    private suspend fun Phone.bytes(g: String) = e.dao.files(g).single().let { f -> if (f.state != FileState.READY) null else e.media.open(f).use { it.readBytes() } }
    private fun gone(p: Phone) { p.close(); phones -= p }
    private suspend fun why(block: suspend () -> Unit): Throwable = runCatching { block() }.exceptionOrNull() ?: error("nothing went wrong")

    @Test fun aLostPhoneLosesNothing() = runBlocking {
        val a = person("Host", "host"); val b = person("Guest", "guest"); befriend(a, b)
        val shared = a.photo(b.id, 3); val own = a.photo(a.id, 7) // the photo in the notes is on no other phone in the world
        a.e.chats.send(a.id, "Lamp oil #home")
        a.e.save { it.copy(theme = Theme.DARK) }
        a.quiet()
        assertEquals(Attic.Found.NOTHING, a.e.attic.look(cloud))
        a.e.attic.begin(cloud, code)
        assertTrue(a.e.attic.save(cloud))
        assertEquals(Attic.Found.MINE, a.e.attic.look(cloud)); assertEquals(2, a.e.attic.held().first)
        assertTrue(a.e.settings.value.run { attic && atticLast > 0 && atticError.isEmpty() })
        val lost = a.id
        gone(a)

        val n = fresh()
        n.e.attic.open(cloud, relay.door(), "482915")
        n.online()
        assertEquals(lost, n.id); assertEquals(Theme.DARK, n.e.settings.value.theme)
        assertTrue(n.text(n.id).any { it.body == "Lamp oil #home" })
        until("the photos come by themselves") { n.bytes(shared) != null && n.bytes(own) != null }
        assertArrayEquals(ByteArray(60_000) { i -> (i * 7).toByte() }, n.bytes(own)); assertArrayEquals(ByteArray(60_000) { i -> (i * 3).toByte() }, n.bytes(shared))
        // The new phone goes on with the same copy, without being asked again, and sends nothing twice.
        assertTrue(n.e.settings.value.attic)
        n.photo(n.id, 9); n.quiet(); cloud.taken.clear()
        assertTrue(n.e.attic.save(cloud))
        assertEquals("only the new photo", 1, cloud.taken.count { it.startsWith("f-") }); assertEquals(3, cloud.names("f-").size)
        b.e.chats.send(n.id, "welcome back"); until("reached again") { n.text(b.id).any { it.body == "welcome back" } }
        // And the same code opens it once more.
        val id = n.id; gone(n)
        val m = fresh("Another"); m.e.attic.open(cloud, relay.door(), code); assertEquals(id, m.id)
    }

    @Test fun theCloudSeesNothingAndKnowsNobody() = runBlocking {
        val a = person("Host", "host"); val g = a.photo(a.id, 5); a.e.chats.send(a.id, "a very secret word"); a.quiet()
        a.e.attic.begin(cloud, code); a.e.attic.save(cloud)
        val key = a.e.account.recoveryKey()!!; val f = a.e.dao.files(g).single(); val st = a.e.attic.state()!!
        for (x in cloud.dir.listFiles()!!) {
            val all = x.name + "\n" + x.readBytes().toString(Charsets.ISO_8859_1)
            for ((what, secret) in listOf("a message" to "secret word", "the account" to a.id, "the name" to "host", "the recovery key" to key, "the key of a file" to f.key, "the hash of a file" to f.hash, "the way to the names" to st.names, "the lock" to st.lock, "the code" to "482915"))
                assertFalse("$what stands in ${x.name.substringAfter('_')}", all.contains(secret, ignoreCase = what == "the name" && x.length() < 1_000))
        }
        assertEquals(listOf(1, 1, 1), listOf("key", "chats-", "f-").map { cloud.names(it).size })
    }

    @Test fun aWrongCodeOpensNothingAndTenEndIt() = runBlocking {
        val a = person("Host", "host"); a.e.chats.send(a.id, "Lamp oil"); a.quiet()
        a.e.attic.begin(cloud, code); a.e.attic.save(cloud)
        val n = fresh()
        assertEquals("too short", "code", why { n.e.attic.open(cloud, relay.door(), "12345") }.message)
        for (left in 9 downTo 8) assertEquals(left, (why { n.e.attic.open(cloud, relay.door(), "000001") } as Attic.WrongCode).left)
        a.e.attic.save(cloud); assertEquals("the old phone sees that somebody tries", 2, a.e.attic.wrong()); assertEquals("", a.e.settings.value.atticError)
        for (left in 7 downTo 0) assertEquals(left, (why { n.e.attic.open(cloud, relay.door(), "000001") } as Attic.WrongCode).left)
        assertEquals("the right one comes too late", 0, (why { n.e.attic.open(cloud, relay.door(), code) } as Attic.WrongCode).left)
        assertNull("nothing of it is on this phone", n.e.me.value); assertTrue(n.e.tx { chats().isEmpty() })
        a.e.attic.save(cloud); assertEquals("and the person is told", Attic.CODE, a.e.settings.value.atticError)
        // A new code, and it opens again.
        a.e.attic.begin(cloud, "730264"); a.e.attic.save(cloud); assertEquals("", a.e.settings.value.atticError)
        val id = a.id; gone(a)
        n.e.attic.open(cloud, relay.door(), "730264"); assertEquals(id, n.id)
    }

    @Test fun whoForgotTheCodeOpensItWithTheRecoveryKey() = runBlocking {
        val a = person("Host", "host"); val own = a.photo(a.id, 4); a.quiet()
        a.e.attic.begin(cloud, code); a.e.attic.save(cloud)
        val key = a.e.account.recoveryKey()!!; val id = a.id; gone(a)
        val n = fresh()
        assertEquals("wrong_key", why { n.e.attic.openWithKey(cloud, n.e.account.newRecoveryKey()) }.message)
        n.e.attic.openWithKey(cloud, key.lowercase().chunked(5).joinToString(" ")); assertEquals(id, n.id)
        n.online(); until("the photo comes") { n.bytes(own) != null }
    }

    @Test fun whatIsDeletedOrPassingLeavesNoTraceThere() = runBlocking {
        val a = person("Host", "host"); val b = person("Guest", "guest"); befriend(a, b)
        val stays = a.photo(b.id, 1); val goes = a.photo(b.id, 2); a.photo(b.id, 3, once = true)
        a.e.chats.change(b.id) { it.copy(timer = 3600) }; a.photo(b.id, 4); a.e.chats.change(b.id) { it.copy(timer = 0) }
        a.quiet(); a.e.attic.begin(cloud, code); a.e.attic.save(cloud)
        assertEquals("not what is seen once, nor what passes", 2, cloud.names("f-").size)
        a.e.chats.delete(listOf(a.e.dao.message(goes)!!), true); a.quiet(); a.e.attic.save(cloud)
        assertEquals("the deleted one is gone there, too", 1, cloud.names("f-").size)
        a.e.save { it.copy(atticMedia = false) }; a.e.attic.save(cloud)
        assertEquals("without photos and files", 0, cloud.names("f-").size); assertEquals("the chats stay", 2, cloud.names("chats-").size)
        a.e.save { it.copy(atticMedia = true) }; a.e.attic.save(cloud); assertEquals(1, cloud.names("f-").size)
        assertTrue(a.bytes(stays) != null)
    }

    @Test fun oneOfTwoPhonesKeepsTheCopy() = runBlocking {
        val a = person("Host", "host"); a.photo(a.id, 6); a.quiet(); a.e.attic.begin(cloud, code); a.e.attic.save(cloud)
        val c = fresh("Second"); link(a, c)
        assertFalse("the second phone does not start by itself", c.e.settings.value.attic); assertNull(c.e.attic.state())
        assertEquals(Attic.Found.OTHER_PHONE, c.e.attic.look(cloud))
        c.e.attic.begin(cloud, "730264"); c.e.attic.save(cloud)
        assertTrue(why { a.e.attic.save(cloud) } is IOException)
        assertEquals(Attic.MOVED, a.e.settings.value.atticError); assertFalse("the first one stops", a.e.settings.value.attic)
        val before = cloud.names("").size; assertTrue("and does nothing more", a.e.attic.save(cloud)); assertEquals(before, cloud.names("").size)
        assertEquals("one card", 1, cloud.names("key").size)
    }

    @Test fun anotherAccountsCopyIsSeenBeforeItIsReplaced() = runBlocking {
        val a = person("Host", "host"); a.photo(a.id, 6); a.quiet(); a.e.attic.begin(cloud, code); a.e.attic.save(cloud)
        val b = person("Guest", "guest"); b.e.chats.send(b.id, "mine"); b.quiet()
        assertEquals(Attic.Found.OTHER_ACCOUNT, b.e.attic.look(cloud))
        b.e.attic.begin(cloud, "730264"); b.e.attic.save(cloud)
        assertEquals("nothing of the other one takes room", 0, cloud.names("f-").size); assertEquals(1, cloud.names("chats-").size)
        val n = fresh(); n.e.attic.open(cloud, relay.door(), "730264"); assertEquals(b.id, n.id)
    }

    @Test fun aCopyThatBreaksOffGoesOn() = runBlocking {
        val a = person("Host", "host"); repeat(5) { a.photo(a.id, it + 1) }; a.quiet(); a.e.attic.begin(cloud, code)
        cloud.breaksAfter = 3 // the chats and two photos
        assertTrue(why { a.e.attic.save(cloud) } is IOException); assertEquals(Attic.OTHER, a.e.settings.value.atticError); assertEquals(2, cloud.names("f-").size)
        assertTrue("the chats are safe already", a.e.settings.value.atticLast > 0); assertNull(a.e.attic.now.value)
        cloud.breaksAfter = -1; cloud.taken.clear()
        assertTrue(a.e.attic.save(cloud)); assertEquals("only what was missing", 3, cloud.taken.count { it.startsWith("f-") }); assertEquals("", a.e.settings.value.atticError)
        // Enough for now: the rest comes next time.
        repeat(3) { a.photo(a.id, it + 20) }; a.quiet(); var n = 0
        assertFalse(a.e.attic.save(cloud) { n++ < 1 }); assertEquals(6, cloud.names("f-").size)
        assertTrue(a.e.attic.save(cloud)); assertEquals(8, cloud.names("f-").size); assertEquals("the last two", 2, cloud.names("chats-").size)
        // What is wrong there has its own name.
        for ((why, word) in listOf(ShelfTrouble.Why.FULL to Attic.FULL, ShelfTrouble.Why.ASK to Attic.ASK, ShelfTrouble.Why.BUSY to Attic.OTHER)) {
            cloud.trouble = { ShelfTrouble(why) }; why { a.e.attic.save(cloud) }; assertEquals(word, a.e.settings.value.atticError)
        }
        cloud.trouble = null; a.e.attic.save(cloud); assertEquals("", a.e.settings.value.atticError)
    }

    @Test fun aDamagedCopyIsPassedOverForTheOneBefore() = runBlocking {
        val a = person("Host", "host"); a.e.chats.send(a.id, "first"); a.quiet(); a.e.attic.begin(cloud, code); a.e.attic.save(cloud)
        a.e.chats.send(a.id, "second"); a.quiet(); Thread.sleep(5); a.e.attic.save(cloud)
        cloud.files("chats-").first().let { it.writeBytes(it.readBytes().copyOf(it.length().toInt() - 40)) }
        gone(a); val n = fresh()
        n.e.attic.open(cloud, relay.door(), code)
        assertEquals(listOf("first"), n.text(n.id).map { it.body })
        cloud.files("chats-").forEach { it.writeBytes(ByteArray(50)) }
        val m = fresh("Third"); assertEquals("wrong_file", why { m.e.attic.open(cloud, relay.door(), code) }.message); assertNull(m.e.me.value)
        cloud.dir.listFiles()!!.forEach { it.delete() }; assertEquals("nothing", why { m.e.attic.open(cloud, relay.door(), code) }.message)
    }

    @Test fun aNewRecoveryKeyLeavesTheCodeAsItIs() = runBlocking {
        val a = person("Host", "host"); a.e.chats.send(a.id, "Lamp oil"); a.quiet(); a.e.attic.begin(cloud, code); a.e.attic.save(cloud)
        val old = a.e.account.recoveryKey()!!; a.e.account.setRecoveryKey(a.e.account.newRecoveryKey()); assertNotEquals(old, a.e.account.recoveryKey())
        a.e.attic.save(cloud); val id = a.id
        cloud.files("key").single().delete(); a.e.attic.save(cloud); assertEquals("somebody removed the card at Google: it is there again", 1, cloud.names("key").size)
        gone(a); val n = fresh(); n.e.attic.open(cloud, relay.door(), code); assertEquals(id, n.id)
    }

    @Test fun aPhotoOfTheNotesMayLeaveThePhoneOnceItLiesThere() = runBlocking {
        val a = person("Host", "host"); val own = a.photo(a.id, 8); a.quiet()
        fun row() = a.e.dao.files(own).single()
        assertEquals("nowhere else: it stays", 0L, a.e.media.free(listOf(row())))
        a.e.attic.begin(cloud, code); a.e.attic.save(cloud)
        assertTrue(a.e.media.free(listOf(row())) > 0); assertNull(row().path)
        assertEquals("and a touch brings it back", FileState.READY, a.e.media.fetch(row().id)); assertArrayEquals(ByteArray(60_000) { i -> (i * 8).toByte() }, a.bytes(own))
        a.e.media.free(listOf(row())); a.e.attic.save(cloud); assertEquals("what lies only there stays there", 1, cloud.names("f-").size)
        cloud.trouble = { java.net.SocketException("no network") }; assertEquals(FileState.FAILED, a.e.media.fetch(row().id))
        cloud.trouble = null; assertEquals(FileState.READY, a.e.media.fetch(row().id))
    }

    @Test fun switchedOffItIsLeftOrTakenAway() = runBlocking {
        val a = person("Host", "host"); a.photo(a.id, 8); a.quiet(); a.e.attic.begin(cloud, code); a.e.attic.save(cloud)
        a.e.attic.end(null, erase = false); assertFalse(a.e.settings.value.attic); assertEquals(3, cloud.names("").size)
        val before = cloud.names("chats-").size; a.e.attic.save(cloud); assertEquals("nothing more goes there", before, cloud.names("chats-").size)
        val n = fresh(); n.e.attic.open(cloud, relay.door(), code); assertEquals("left there, it still opens", a.id, n.id)
        assertTrue(why { n.e.attic.end(null, erase = true) } is ShelfTrouble); assertTrue("not off before it is gone", n.e.settings.value.attic)
        assertTrue("the photo lies nowhere else yet", why { n.e.attic.end(cloud, erase = true) } is Attic.OnlyThere); assertEquals(3, cloud.names("").size)
        n.e.attic.end(cloud, erase = true, lost = true); assertEquals(0, cloud.names("").size); assertNull(n.e.attic.state()); assertFalse(n.e.settings.value.attic)
    }

    /** From one place to another and back again: nothing is mixed up, and what lies at the place of before is not called lost or at hand. */
    @Test fun theCopyMovesToAnotherPlaceAndComesBack() = runBlocking {
        val koofr = FolderShelf(JFiles.createTempDirectory("koofr").toFile(), "Koofr")
        val a = person("Host", "host"); a.photo(a.id, 1); a.quiet()
        a.e.attic.begin(cloud, code); assertTrue(a.e.attic.save(cloud)); assertEquals(1, cloud.names("f-").size); assertEquals("", a.e.settings.value.atticPlace)
        assertEquals(Attic.Found.NOTHING, a.e.attic.look(koofr))
        assertTrue("nobody has chosen it yet", a.e.attic.save(koofr)); assertEquals("so nothing goes there", 0, koofr.names("").size)
        a.e.attic.begin(koofr, "730264"); assertEquals("Koofr", a.e.settings.value.atticPlace)
        cloud.taken.clear(); assertTrue(a.e.attic.save(cloud)); assertEquals("nothing new goes to the old place", 0, cloud.taken.size)
        assertTrue(a.e.attic.save(koofr)); assertEquals(1, koofr.names("f-").size); assertEquals(1, koofr.names("chats-").size); assertEquals("and there everything stays", 1, cloud.names("f-").size)
        assertEquals(Attic.Found.MINE, a.e.attic.look(cloud)); a.photo(a.id, 2); a.quiet()
        a.e.attic.goOn(cloud); assertEquals("", a.e.settings.value.atticPlace); assertTrue(a.e.attic.save(cloud)); assertEquals(2, cloud.names("f-").size); assertEquals(1, koofr.names("f-").size)
        assertEquals(1, cloud.names("key").size); assertEquals(0, a.e.attic.onlyThere().size)
        val n = fresh(); n.e.attic.open(cloud, relay.door(), "730264"); assertEquals("the new code opens it there as well", a.id, n.id); assertEquals("", n.e.settings.value.atticPlace)
        koofr.dir.deleteRecursively(); Unit
    }

    @Test fun codesThatEverybodyTriesFirstAreKnown() {
        for (c in listOf("111111", "121212", "123456", "654321", "000001")) assertTrue(c, Attic.plain(c))
        for (c in listOf("482915", "102938", "730264")) assertFalse(c, Attic.plain(c))
        assertEquals("482915", Attic.digits("482 915")); assertEquals("digits of every script", "482915", Attic.digits("௪௮௨௯௧௫"))
    }

    /** Links [c] to the account of [a], as with the camera. */
    private suspend fun link(a: Phone, c: Phone) = coroutineScope {
        val open = a.e.account.openLink()
        val joining = async { c.e.account.link(open) {} }
        a.e.account.admit(open, a.e.account.awaitNewcomer(open)!!, history = true)
        joining.await(); c.online()
    }
}
