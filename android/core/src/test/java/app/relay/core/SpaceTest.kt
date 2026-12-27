package app.relay.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.nio.file.Files as JFiles

/** Files that leave this phone because they lie in the person's own cloud. Most of these tests try to make the app take away the last copy. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SpaceTest {
    private lateinit var relay: Relay
    private lateinit var cloud: FolderShelf
    private val phones = ArrayList<Phone>()
    private val code = "482 915"

    @Before fun up() { relay = Relay(); cloud = FolderShelf(JFiles.createTempDirectory("cloud").toFile()) }
    @After fun down() { phones.forEach { it.close() }; relay.close(); cloud.dir.deleteRecursively() }

    private suspend fun person(name: String, handle: String) = relay.join(name, handle).also { phones += it; it.e.attic.shelf = { cloud } }
    private fun fresh(name: String = "New phone") = Phone(name).also { phones += it; it.e.attic.shelf = { cloud } }
    private fun bytes(n: Int, size: Int = 60_000) = ByteArray(size) { i -> (i * n + i / 251).toByte() }
    private suspend fun Phone.send(chat: String, n: Int, kind: Int = FileKind.VIDEO, once: Boolean = false): String {
        val type = when (kind) { FileKind.VIDEO -> "video/mp4"; FileKind.IMAGE -> "image/jpeg"; FileKind.VOICE, FileKind.AUDIO -> "audio/ogg"; else -> "application/pdf" }
        return e.chats.send(chat, "number $n", listOf(e.media.prepare(kind, type, "f$n", once = once) { it.write(bytes(n)) }))
    }
    private suspend fun Phone.quiet() = until("everything of $name has gone") { e.dao.outboxFlow().first() == 0 }
    private fun Phone.row(g: String) = e.dao.files(g).single()
    private fun Phone.here(g: String) = row(g).let { it.state == FileState.READY && it.path != null && e.files.file(it.path!!).length() == it.size }
    /** Taken off the phone, and as it should be: no place on it any more, and nothing that says it is lost. */
    private fun Phone.left(g: String) = row(g).let { it.state == FileState.REMOTE && it.path == null }
    private fun Phone.content(g: String) = e.media.open(row(g)).use { it.readBytes() }
    private fun Phone.onDisk() = e.files.dir.listFiles().orEmpty().count { it.length() > 50_000 }
    private suspend fun Phone.ages(g: String, days: Long) {
        e.tx { update(message(g)!!.copy(at = e.now() - days * Engine.DAY)) }
        row(g).path?.let { e.files.file(it).setLastModified(System.currentTimeMillis() - days * Engine.DAY) }
    }
    private suspend fun Phone.state(f: (Attic.State) -> Attic.State) { val s = f(e.attic.state()!!); e.tx { put(Kv(Attic.KEY, json.encodeToString(Attic.State.serializer(), s).encodeToByteArray())) } }
    /** A message is gone on this phone alone: it ran out here first, or the news of its end has not reached the other phone yet. */
    private suspend fun Phone.forgets(g: String) = e.tx { with(e.chats) { erase(g) } }
    private suspend fun why(block: suspend () -> Unit): Throwable = runCatching { block() }.exceptionOrNull() ?: error("nothing went wrong")
    private suspend fun noCopy(p: Phone) = (why { p.e.space.byItself(cloud) } as Attic.NoCopy).why

    /** One person with a copy in the cloud, and [n] videos in the notes, sixty days old. They are on no other phone in the world. */
    private suspend fun keeper(n: Int = 1, days: Int = 30, saved: Boolean = true): Pair<Phone, List<String>> {
        val a = person("Host", "host")
        val all = (1..n).map { a.send(a.id, it) }; a.quiet(); all.forEach { a.ages(it, 60) }
        a.e.save { it.copy(clearAfter = days) }
        a.e.attic.begin(cloud, code)
        if (saved) assertTrue(a.e.attic.save(cloud))
        return a to all
    }
    private fun lies(a: Phone, g: String) = cloud.files("f-").first { it.length() == a.row(g).size && Attic.print(it) == a.row(g).hash }
    private suspend fun link(a: Phone, c: Phone) = coroutineScope {
        val open = a.e.account.openLink()
        val joining = async { c.e.account.link(open) {} }
        a.e.account.admit(open, a.e.account.awaitNewcomer(open)!!, history = true)
        joining.await(); c.online()
    }

    @Test fun anOldVideoLeavesAndATouchBringsItBack() = runBlocking {
        val (a, all) = keeper(2); val (g, h) = all; val size = a.row(g).size
        a.ages(h, 10)
        assertEquals(Space.Freed(1, size), a.e.space.byItself(cloud))
        assertTrue(a.left(g)); assertTrue("ten days are not old", a.here(h)); assertEquals(1, a.onDisk())
        assertEquals("a phone of the past does not clear it away there", 1, cloud.pinned.size)
        a.e.attic.save(cloud); assertEquals("and there it stays", 2, cloud.names("f-").size)
        assertEquals(FileState.READY, a.e.media.fetch(a.row(g).id)); assertArrayEquals(bytes(1), a.content(g))
        assertEquals("what was brought back stays as long again", 0, a.e.space.byItself(cloud).files); assertTrue(a.here(g))
        a.ages(g, 60); assertEquals("then it may go once more", 1, a.e.space.byItself(cloud).files)
    }

    @Test fun nothingLeavesWithoutTheChoice() = runBlocking {
        val (a, all) = keeper(1, days = 0)
        assertEquals(0, a.e.space.byItself(cloud).files); assertTrue(a.here(all[0]))
    }

    @Test fun halfACopyIsNoCopy() = runBlocking {
        val (a, all) = keeper(4); val f = all.map { lies(a, it) }
        f[0].writeBytes(f[0].readBytes().copyOf(30_000)) // broke off half-way
        f[1].writeBytes(f[1].readBytes().also { it[40_000] = (it[40_000] + 1).toByte() }) // as large as it should be, and one byte is wrong
        f[2].writeBytes(ByteArray(0))
        assertEquals("only the whole one", 1, a.e.space.byItself(cloud).files)
        assertEquals(listOf(true, true, true, false), all.map { a.here(it) })
        // The next copy repairs what is damaged there; then they may go, and every one of them comes back as it was.
        cloud.taken.clear(); a.e.attic.save(cloud)
        assertEquals("sent anew", 3, cloud.taken.count { it.startsWith("f-") }); assertEquals("and the damaged ones are gone", 4, cloud.names("f-").size)
        assertEquals(3, a.e.space.byItself(cloud).files)
        all.forEachIndexed { i, g -> assertEquals(FileState.READY, a.e.media.fetch(a.row(g).id)); assertArrayEquals(bytes(i + 1), a.content(g)) }
    }

    /** The bytes on this phone are damaged: what lies in the cloud then is damaged as well, however well it was sent. */
    @Test fun aFileThatIsDamagedHereIsNeverCalledSafe() = runBlocking {
        val (a, all) = keeper(1, saved = false); val file = a.e.files.file(a.row(all[0]).path!!)
        file.writeBytes(file.readBytes().also { it[9] = (it[9] + 1).toByte() }); a.ages(all[0], 60)
        assertTrue(a.e.attic.save(cloud)); assertEquals("nothing useless lies there", 0, cloud.names("f-").size)
        assertEquals(0, a.e.space.byItself(cloud).files); assertTrue(file.exists())
        cloud.taken.clear(); a.e.attic.save(cloud); assertEquals("and it is not sent again every few hours", 0, cloud.taken.count { it.startsWith("f-") })
    }

    @Test fun aPlaceThatDoesNotSayWhatItHoldsIsNotReliedOn() = runBlocking {
        cloud.prints = false
        val (a, all) = keeper(2)
        assertEquals("the copy itself works", 2, cloud.names("f-").size); assertEquals(Attic.OLD, noCopy(a))
        assertTrue(all.all { a.here(it) }); assertEquals(0L, a.e.space.known(all.map { a.row(it) }))
    }

    /** Such a place says in its list what was read there once. Right before a file leaves, the chats are asked for anew like the file itself. */
    @Test fun aListThatOnlyRemembersIsNotBelievedAboutTheChats() = runBlocking {
        val other = FolderShelf(JFiles.createTempDirectory("other").toFile(), "Koofr"); other.remembers = true
        val a = person("Host", "host"); val g = a.send(a.id, 1); a.quiet(); a.ages(g, 60); a.e.save { it.copy(clearAfter = 30) }
        a.e.attic.begin(other, code); assertTrue(a.e.attic.save(other)); assertEquals("Koofr", a.e.settings.value.atticPlace); other.list()
        other.files("chats-").forEach { it.writeBytes(ByteArray(it.length().toInt())) } // as long as before, and nothing in it
        assertEquals("without the chats a file there opens nothing", Attic.OLD, (why { a.e.space.byItself(other) } as Attic.NoCopy).why); assertTrue(a.here(g))
        assertEquals("another place is not asked at all", Attic.OLD, noCopy(a))
        a.send(a.id, 2); a.quiet(); a.e.attic.save(other); assertEquals("a new copy of the chats lies there", 1, a.e.space.byItself(other).files); assertTrue(a.left(g))
        other.dir.deleteRecursively(); Unit
    }

    @Test fun inAFullCloudOnlyWhatFoundRoomCounts() = runBlocking {
        val (a, all) = keeper(3, saved = false)
        cloud.breaksAfter = 2; cloud.breaks = { ShelfTrouble(ShelfTrouble.Why.FULL) } // the chats and one video
        assertTrue(why { a.e.attic.save(cloud) } is ShelfTrouble); assertEquals(Attic.FULL, a.e.settings.value.atticError)
        assertEquals(1, a.e.space.byItself(cloud).files)
        assertEquals("the other two are nowhere else", 2, all.count { a.here(it) })
        assertEquals(1, all.count { a.left(it) }); assertEquals(1, a.e.attic.onlyThere().size)
    }

    @Test fun deletedByHandThereAtTheLastMoment() = runBlocking {
        val (a, all) = keeper(2); val gone = lies(a, all[0])
        cloud.asked = { if (it == gone.name.substringAfter('_')) gone.delete() } // between the list and the question
        assertEquals(1, a.e.space.byItself(cloud).files)
        assertTrue(a.here(all[0])); assertTrue(a.left(all[1]))
        cloud.asked = {}; cloud.taken.clear(); a.e.attic.save(cloud); assertEquals("it goes up once more", 1, cloud.taken.count { it.startsWith("f-") })
        // Somebody deletes the other one there although it is nowhere else: the page says so, and nothing pretends that it can be had.
        lies(a, all[1]).delete(); a.e.attic.save(cloud)
        assertEquals(1, a.e.attic.cloud().first()!!.lost); assertEquals(FileState.GONE, a.e.media.fetch(a.row(all[1]).id))
        assertTrue("and what is here stays here", a.here(all[0]))
    }

    @Test fun whatIsDeletedThereMayStillBeOnAnotherPhone() = runBlocking {
        val a = person("Host", "host"); val b = person("Guest", "guest"); befriend(a, b)
        val g = b.send(a.id, 5); until("it came") { a.e.dao.files(g).singleOrNull()?.state == FileState.READY }
        a.ages(g, 60); a.e.save { it.copy(clearAfter = 30) }; a.e.attic.begin(cloud, code); a.e.attic.save(cloud)
        assertEquals(1, a.e.space.byItself(cloud).files)
        cloud.files("f-").forEach { it.delete() }
        until("the service has forgotten it") { relay.count("blobs") == 0 }
        assertEquals("the other phone of the chat is asked", FileState.ASKED, a.e.media.fetch(a.row(g).id))
        until("it is here again") { a.here(g) }; assertArrayEquals(bytes(5), a.content(g))
    }

    @Test fun withoutThePermissionNothingLeavesAndNothingIsCalledLost() = runBlocking {
        val (a, all) = keeper(2); a.ages(all[1], 5)
        assertEquals(1, a.e.space.byItself(cloud).files); a.ages(all[1], 60)
        cloud.trouble = { ShelfTrouble(ShelfTrouble.Why.ASK) }
        assertTrue(why { a.e.space.byItself(cloud) } is ShelfTrouble); assertTrue(a.here(all[1]))
        val id = a.row(all[0]).id; a.e.attic.missed()
        assertEquals(FileState.FAILED, a.e.media.fetch(id)); assertEquals("the person hears what to do", LoadTrouble.CLOUD, a.e.media.whyNow(id))
        cloud.trouble = { java.net.SocketException("no network") }
        assertEquals(FileState.FAILED, a.e.media.fetch(id)); assertEquals(LoadTrouble.OFFLINE, a.e.media.whyNow(id))
        cloud.trouble = null
        // Switched off, with everything left there: nothing more leaves, and what is there can still be had.
        a.e.attic.end(null, erase = false)
        assertEquals(0, a.e.space.byItself(cloud).files); assertTrue(a.here(all[1])); assertEquals(0L, a.e.space.known(listOf(a.row(all[1]))))
        a.e.attic.missed(); assertEquals(FileState.READY, a.e.media.fetch(id)); assertArrayEquals(bytes(1), a.content(all[0]))
    }

    @Test fun anAppThatEndsInTheMiddleLosesNothing() = runBlocking {
        val (a, all) = keeper(3); var n = 0
        cloud.asked = { if (++n == 2) throw CancellationException("the app is ended") }
        runCatching { a.e.space.byItself(cloud) }; cloud.asked = {}
        a.down(); a.up(); a.e.attic.shelf = { cloud }; a.online()
        assertEquals("one has gone, two are as they were", listOf(1, 2), listOf(all.count { a.left(it) }, all.count { a.here(it) }))
        // Ended after the row was written and before the file went: a file too many, which goes later.
        val g = all.first { a.here(it) }; val path = a.row(g).path!!
        a.e.tx { update(a.row(g).copy(path = null, state = FileState.REMOTE)) }
        assertEquals(FileState.READY, a.e.media.fetch(a.row(g).id))
        a.e.files.file(path).setLastModified(System.currentTimeMillis() - 2 * Engine.DAY); a.e.media.sweep()
        assertTrue(!a.e.files.file(path).exists()); assertTrue(a.here(g))
        assertEquals(1, a.e.space.byItself(cloud).files); assertEquals(2, all.count { a.left(it) })
        for (x in all) { a.e.media.fetch(a.row(x).id); assertArrayEquals(bytes(all.indexOf(x) + 1), a.content(x)) }
    }

    @Test fun anotherPhoneOfThePersonNeverTakesAwayWhatLiesOnlyThere() = runBlocking {
        val (a, all) = keeper(2); val (g, h) = all
        val c = fresh("Second"); link(a, c); until("the second phone has the videos") { c.here(g) && c.here(h) }
        c.ages(g, 60); c.ages(h, 60)
        assertEquals("the copy is not this phone's", Attic.OFF, noCopy(c.also { p -> p.e.save { it.copy(attic = true, clearAfter = 30) } }))
        a.ages(h, 5); assertEquals(1, a.e.space.byItself(cloud).files); assertTrue(a.left(g))
        // The second one takes the copy over, wants no received files there, no files at all, and deletes the message for itself.
        c.e.attic.begin(cloud, "730264"); cloud.taken.clear(); c.e.attic.save(cloud)
        assertEquals("the same bytes are not sent twice", 0, cloud.taken.count { it.startsWith("f-") }); assertEquals(2, cloud.names("f-").size)
        assertTrue(why { a.e.attic.save(cloud) } is IOException)
        assertEquals("the first one does not rely on it any more", 0, a.e.space.byItself(cloud).files); assertTrue(a.here(h))
        c.e.save { it.copy(atticMedia = false) }; c.e.attic.save(cloud); assertEquals(2, cloud.names("f-").size)
        c.forgets(g); c.e.attic.save(cloud); assertEquals(2, cloud.names("f-").size)
        assertEquals("the first phone still gets it from there", FileState.READY, a.e.media.fetch(a.row(g).id)); assertArrayEquals(bytes(1), a.content(g))
        // And the other way round: what the second one relies on is safe from the first.
        c.e.save { it.copy(atticMedia = true) }; c.ages(h, 60); c.e.attic.save(cloud); assertEquals(1, c.e.space.byItself(cloud).files); assertTrue(c.left(h))
        a.e.attic.begin(cloud, code); a.e.save { it.copy(atticKeep = Keep.MINE, atticMedia = false) }; a.e.attic.save(cloud)
        a.forgets(h); a.e.attic.save(cloud)
        c.e.attic.missed(); assertEquals(FileState.READY, c.e.media.fetch(c.row(h).id)); assertArrayEquals(bytes(2), c.content(h))
    }

    @Test fun withANewRecoveryKeyTheCopyHasToBeMadeAnewFirst() = runBlocking {
        val (a, all) = keeper(1)
        a.e.account.setRecoveryKey(a.e.account.newRecoveryKey())
        assertEquals(Attic.OLD, noCopy(a)); assertTrue(a.here(all[0]))
        a.e.attic.save(cloud); assertEquals(1, a.e.space.byItself(cloud).files)
        val key = a.e.account.recoveryKey()!!; a.close(); phones -= a
        val n = fresh(); n.e.attic.openWithKey(cloud, key); n.online()
        assertEquals("the new phone gets it", FileState.READY, n.e.media.fetch(n.row(all[0]).id)); assertArrayEquals(bytes(1), n.content(all[0]))
    }

    /** The keys of the files stand in the chats. Without those, the file in the cloud is noise. */
    @Test fun withoutAWholeCopyOfTheChatsNothingLeaves() = runBlocking {
        val (a, all) = keeper(1)
        val f = cloud.files("chats-").first(); val was = f.readBytes()
        f.writeBytes(was.copyOf(was.size - 40)); assertEquals(Attic.OLD, noCopy(a))
        f.delete(); assertEquals(Attic.OLD, noCopy(a))
        a.e.attic.save(cloud); cloud.files("key").forEach { it.delete() }; assertEquals("no card", Attic.OLD, noCopy(a)); assertTrue(a.here(all[0]))
        // A message the copy of the chats does not know yet stays, too, although its file lies there already.
        a.e.attic.save(cloud); val twin = a.e.media.copy(a.row(all[0])); val g = a.e.chats.send(a.id, "again", listOf(twin)); a.quiet(); a.ages(g, 60)
        assertEquals(1, a.e.space.byItself(cloud).files); assertTrue(a.here(g)); assertTrue(a.left(all[0]))
        // With ten wrong codes the card opens nothing any more.
        a.e.attic.save(cloud); a.state { it.copy(tries = 0) }; assertEquals(Attic.CODE, noCopy(a))
        assertTrue(a.here(g))
    }

    @Test fun whatIsMarkedPassingOrNotSentYetStays() = runBlocking {
        val a = person("Host", "host"); val b = person("Guest", "guest"); befriend(a, b)
        val star = a.send(b.id, 1); val photo = a.send(b.id, 2, FileKind.IMAGE); val voice = a.send(b.id, 3, FileKind.VOICE); val once = a.send(b.id, 4, once = true); val file = a.send(b.id, 5, FileKind.FILE)
        a.e.chats.change(b.id) { it.copy(timer = 86_400) }; val passing = a.send(b.id, 6); a.e.chats.change(b.id) { it.copy(timer = 0) }
        val planned = a.e.chats.schedule(b.id, a.e.now() + Engine.DAY, "later", listOf(a.e.media.prepare(FileKind.VIDEO, "video/mp4", "f7") { it.write(bytes(7)) }))
        a.quiet(); a.e.chats.star(listOf(a.e.dao.message(star)!!), true)
        a.e.attic.begin(cloud, code)
        a.e.wanted.value = false; until("offline") { a.e.online.value == Online.OFF }
        relay.down() // without its line the app still sends where it can: only a service that is not there keeps the message waiting for sure
        val waiting = a.send(b.id, 8)
        listOf(star, photo, voice, once, file, waiting).forEach { a.ages(it, 60) }
        a.e.tx { update(message(passing)!!.copy(at = a.e.now() - 60 * Engine.DAY)) }; a.row(passing).path?.let { a.e.files.file(it).setLastModified(System.currentTimeMillis() - 60 * Engine.DAY) }
        a.e.save { it.copy(clearAfter = 30) }; a.e.attic.save(cloud)
        assertEquals("only the plain file", 1, a.e.space.byItself(cloud).files); assertTrue(a.left(file))
        for (g in listOf(star, photo, voice, passing, planned, waiting)) assertNotNull(g, a.row(g).path)
        a.e.save { it.copy(clearPhotos = true) }; assertEquals("photos only when they are chosen, too", 1, a.e.space.byItself(cloud).files); assertTrue(a.left(photo))
        assertEquals("a starred file goes when the person picks it by hand", Space.Freed(1, a.row(star).size), a.e.space.clear(cloud, listOf(a.row(star).id)))
        assertEquals("never what waits to be sent", listOf(a.row(waiting).id), a.e.space.clear(cloud, listOf(a.row(waiting).id)).kept)
    }

    /** A file that goes only from phone to phone, and that the other one does not have yet: a copy in this person's cloud helps nobody else. It stays, also when it was chosen by hand. */
    @Test fun whatOnlyThisPhoneCanGiveTheOthersStays() = runBlocking {
        val a = person("Host", "host"); val b = person("Guest", "guest"); befriend(a, b)
        a.e.straight.over = 10_000; b.e.wanted.value = false; until("Guest is off") { b.e.online.value == Online.OFF }
        val g = a.send(b.id, 1); a.quiet()
        a.e.attic.begin(cloud, code); assertTrue(a.e.attic.save(cloud))
        assertTrue("it is not offered", a.e.space.ready(cloud, true).isEmpty())
        val r = a.e.space.clear(cloud, listOf(a.row(g).id))
        assertEquals("nor does it go when it is chosen", listOf(a.row(g).id), r.kept); assertTrue(a.here(g))
        assertEquals(0L, a.e.media.free(listOf(a.row(g)))); assertTrue(a.here(g))
    }

    /** "Free up space" and "off this phone" used to be undone by the next connection: files of the last month came back by themselves. */
    @Test fun whatWasTakenOffDoesNotComeBackByItself() = runBlocking {
        val a = person("Host", "host"); val b = person("Guest", "guest"); befriend(a, b)
        val g = b.send(a.id, 1); val h = b.send(a.id, 2); until("both came") { listOf(g, h).all { x -> a.e.dao.files(x).singleOrNull()?.state == FileState.READY } }
        a.e.media.free(listOf(a.row(g))); assertTrue(a.left(g))
        a.e.tx { update(a.row(h).copy(path = null, state = FileState.REMOTE)) } // missing for another reason
        a.e.media.catchUp(); until("the missing one comes") { a.here(h) }; delay(700)
        assertTrue("the other one waits for a touch", a.left(g))
        a.e.media.fetch(a.row(g).id); until("which brings it") { a.here(g) }
        assertNull(a.e.tx { kv(Space.CLEARED + a.row(g).hash) })
    }

    @Test fun whatLiesOnlyThereIsNotThrownAwayByAccident() = runBlocking {
        val a = person("Host", "host"); val b = person("Guest", "guest"); befriend(a, b)
        val mine = a.send(b.id, 1); val got = b.send(a.id, 2); val stays = b.send(a.id, 3)
        until("they came") { listOf(got, stays).all { x -> a.e.dao.files(x).singleOrNull()?.state == FileState.READY } }; a.quiet()
        listOf(mine, got).forEach { a.ages(it, 60) }; a.e.save { it.copy(clearAfter = 30) }
        a.e.attic.begin(cloud, code); a.e.attic.save(cloud); assertEquals(2, a.e.space.byItself(cloud).files)
        a.e.save { it.copy(atticKeep = Keep.MINE) }; a.e.attic.save(cloud)
        assertEquals("of the received ones only that leaves which is here", 2, cloud.names("f-").size); assertTrue(a.here(stays))
        a.e.save { it.copy(atticMedia = false) }; a.e.attic.save(cloud); assertEquals("what lies only there stays", 2, cloud.names("f-").size)
        val x = why { a.e.attic.end(cloud, erase = true) } as Attic.OnlyThere; assertEquals(2, x.files); assertEquals(a.row(mine).size + a.row(got).size, x.bytes)
        assertEquals("nothing is gone yet", 2, cloud.names("f-").size); assertTrue(a.e.settings.value.attic)
        assertEquals("no_space", why { a.e.space.bringBack(1_000) }.message)
        assertEquals(0, a.e.space.bringBack(1L shl 40)); assertTrue(a.here(mine) && a.here(got)); assertArrayEquals(bytes(2), a.content(got))
        a.e.attic.end(cloud, erase = true); assertEquals(0, cloud.names("").size); assertTrue(a.e.tx { kvStarting(Attic.HAS) }.isEmpty())
    }

    /** What the person chose may make room there first: without it the chats themselves would find none. */
    @Test fun aFullCloudIsRelievedBeforeTheChatsGoUp() = runBlocking {
        val a = person("Host", "host"); val b = person("Guest", "guest"); befriend(a, b)
        val got = b.send(a.id, 2); until("it came") { a.e.dao.files(got).singleOrNull()?.state == FileState.READY }
        a.e.attic.begin(cloud, code); a.e.attic.save(cloud); assertEquals(1, cloud.names("f-").size)
        cloud.limit = cloud.dir.listFiles()!!.sumOf { it.length() } + 1_000
        assertTrue(why { a.e.attic.save(cloud) } is ShelfTrouble); assertEquals(Attic.FULL, a.e.settings.value.atticError)
        a.e.save { it.copy(atticKeep = Keep.MINE) }; a.e.attic.save(cloud)
        assertEquals("", a.e.settings.value.atticError); assertEquals(0, cloud.names("f-").size); assertTrue(a.here(got))
    }

    @Test fun whatAnOlderVersionLeftThereIsTidiedOnce() = runBlocking {
        val (a, all) = keeper(2)
        a.e.tx { dropKvStarting(Attic.HAS) }; a.state { it.copy(listed = false) } // as an older version leaves it
        a.forgets(all[0]); a.e.attic.save(cloud)
        assertEquals(1, cloud.names("f-").size); assertEquals(1, a.e.space.byItself(cloud).files)
        a.forgets(all[1]); a.e.attic.save(cloud); assertEquals("deleted here, gone there", 0, cloud.names("f-").size)
    }

    @Test fun howLongTheRoomLasts() = runBlocking {
        val a = person("Host", "host"); val g = a.send(a.id, 1); a.quiet()
        assertNull("too early to say", a.e.space.pace())
        a.ages(g, 30); assertEquals(a.row(g).size / 30, a.e.space.pace())
        a.ages(g, 200); assertEquals("nothing in the last three months", 0L, a.e.space.pace())
        cloud.room = Shelf.Room(81, 100); a.e.attic.begin(cloud, code); a.e.attic.save(cloud)
        assertEquals(Attic.Cloud(1, a.row(g).size, 0, 81, 100), a.e.attic.cloud().first())
        assertTrue(Space.nearly(80, 100)); assertTrue(!Space.nearly(79, 100)); assertTrue("no limit", !Space.nearly(79, null))
    }
}
