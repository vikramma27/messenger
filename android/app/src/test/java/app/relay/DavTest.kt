package app.relay

import app.relay.core.Attic
import app.relay.core.FileKind
import app.relay.core.FileState
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Shelf
import app.relay.core.ShelfTrouble
import app.relay.core.befriend
import app.relay.core.join
import app.relay.core.online
import app.relay.core.until
import app.relay.work.Dav
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.nio.file.Files

/** A place that speaks WebDAV, played on this computer. No real one was asked: nobody has opened an account anywhere. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DavTest : PlayedPlace() {
    private lateinit var dir: File

    @Before fun up() { dir = Files.createTempDirectory("dav").toFile() }
    @After fun down() { close(); dir.deleteRecursively() }

    private fun dav(word: String = "word for the app", piece: Long = 100_000) = Dav(File(dir, "seen"), "${base()}/my%20files", "local_user", word, "Wagtongue", nap = 1, piece = piece, clock = { time++ }, plain = true)
    private fun file(size: Int, seed: Int = 1) = File(dir, "f$size-$seed").apply { writeBytes(ByteArray(size) { (it * seed + it / 251).toByte() }) }
    private fun why(block: suspend () -> Unit): Throwable = runBlocking { runCatching { block() }.exceptionOrNull() ?: error("nothing went wrong") }

    @Test fun whatGoesUpComesBackAndGoesAway() = runBlocking {
        val d = dav(); assertEquals("no folder yet, and that is no trouble", emptyList<Shelf.Item>(), d.list())
        val f = file(60_000); val i = d.put("f-one", f); d.put("chats-0001", file(5_000, 3)); d.put("empty", file(0))
        assertEquals(Attic.print(f), i.print); assertEquals(1, count("MKCOL")); assertEquals("empty chats-0001 f-one", d.list().joinToString(" ") { it.name }) // the newest first
        assertEquals(listOf(i), d.list().filter { it.name == "f-one" })
        val to = File(dir, "back"); var heard = 0L; d.get(i, to) { heard = it }; assertArrayEquals(f.readBytes(), to.readBytes()); assertEquals(60_000L, heard)
        // Half of it was there already; also from a place that cannot begin in the middle; and a longer one is not what it should be.
        for (can in listOf(true, false)) { ranges = can; to.writeBytes(f.readBytes().copyOf(20_000)); d.get(i, to); assertArrayEquals(f.readBytes(), to.readBytes()) }
        to.appendBytes(ByteArray(9)); d.get(i, to); assertArrayEquals(f.readBytes(), to.readBytes())
        d.drop(i.id); d.drop(i.id); assertEquals(2, d.list().size); assertEquals(ShelfTrouble.Why.GONE, (why { to.delete(); d.get(i, to) } as ShelfTrouble).why); assertNull(d.pin(i.id))
    }

    @Test fun aLargeFileGoesInPiecesAndABreakCostsOneOfThem() = runBlocking {
        folders += "/my files/Wagtongue/"; val f = file(950_000); val d = dav(); d.put("other", file(10)); cutFrom = 5 // three pieces are there, the fourth breaks off
        val first = why { d.put("f-film", f) }; cutFrom = Int.MAX_VALUE
        assertTrue("$first", first is IOException); assertEquals("half a file is none", listOf("other"), d.list().map { it.name })
        val before = count("PUT")
        // The app was ended meanwhile: what was read back is remembered on the phone.
        val again = dav(); val gets = count("GET"); val i = again.put("f-film", f)
        assertEquals(Attic.print(f), i.print); val rest = count("PUT") - before; assertEquals("only what was missing went up", 7, rest); assertEquals("each new piece is read back once", rest, count("GET") - gets)
        assertEquals(10, ours().count { "f-film" in it }); assertEquals(listOf(i), again.list().filter { it.name == "f-film" })
        val to = File(dir, "back").apply { writeBytes(f.readBytes().copyOf(455_555)) }; again.get(i, to); assertArrayEquals(f.readBytes(), to.readBytes())
        assertEquals(i, dav().pin(i.id)); again.drop(i.id); assertEquals(1, ours().size)
    }

    @Test fun aByteThatTurnedOverOnTheWayIsFound() = runBlocking {
        folders += "/my files/Wagtongue/"; val d = dav(); val f = file(250_000); spoils = 1
        val i = d.put("f-one", f); assertEquals(Attic.print(f), i.print); assertEquals("one piece twice", 4, count("PUT")); assertEquals(i.print, d.list().single().print)
        spoils = 99; assertTrue(why { d.put("f-two", file(1_000)) } is IOException); spoils = 0
        assertEquals("nobody relies on what arrived otherwise", "", d.list().first { it.name == "f-two" }.print)
    }

    /** Somebody changes or deletes there by hand what this phone has laid down. */
    @Test fun whatIsChangedThereIsNoticedBeforeAnybodyReliesOnIt() = runBlocking {
        val d = dav(); val f = file(250_000); val i = d.put("f-one", f); val gets = count("GET")
        assertEquals(i, d.pin(i.id)); assertEquals("known by its mark, not read again", gets, count("GET"))
        val second = ours().single { it.endsWith("~2") }; val good = files.getValue(second).bytes
        files[second] = Lying(good.copyOf().also { it[70_000] = 1 })
        assertEquals("", d.list().single().print); assertTrue(d.read(d.list().single())!!.print != i.print); val now = d.pin(i.id)!!; assertTrue(now.print.isNotEmpty() && now.print != i.print)
        files[second] = Lying(good); assertEquals("the right bytes again", i.print, d.pin(i.id)!!.print)
        files[second] = Lying(good.copyOf(99_999)); assertNull(d.pin(i.id)); assertTrue(d.list().isEmpty())
        files.remove(second); assertNull(d.pin(i.id)); assertTrue(d.list().isEmpty())
    }

    @Test fun aPlaceWithoutMarksIsReadEachTimeSomebodyReliesOnIt() = runBlocking {
        marks = false; val d = dav(); val f = file(150_000); val i = d.put("f-one", f); assertEquals(Attic.print(f), i.print)
        assertEquals("the list goes by the time of the last change", i.print, d.list().single().print); var gets = count("GET"); assertEquals(i, d.read(i)); assertEquals(gets, count("GET"))
        assertEquals(i, d.pin(i.id)); assertEquals(gets + 2, count("GET"))
        times = false; assertEquals("", d.list().single().print); gets = count("GET"); assertEquals("not read again and again", "", d.read(i)!!.print); assertEquals(gets, count("GET")); assertEquals(i, d.pin(i.id))
        val at = ours().first(); files.getValue(at).bytes[7] = 99; assertTrue(d.pin(i.id)!!.print != i.print)
    }

    @Test fun whatThePlaceSaysIsUnderstood() = runBlocking {
        val d = dav(); d.put("f-one", file(10))
        assertEquals(ShelfTrouble.Why.ASK, (why { dav(word = "wrong").list() } as ShelfTrouble).why)
        for (code in listOf(423, 429, 503)) { bad += code; assertEquals("asked again after $code", 1, d.list().size) }
        bad += List(9) { 503 }; assertEquals(ShelfTrouble.Why.BUSY, (why { d.list() } as ShelfTrouble).why); bad.clear()
        // It is full, and says so; what there is of room it says as well.
        room = 1_000; assertEquals(ShelfTrouble.Why.FULL, (why { d.put("f-two", file(2_000)) } as ShelfTrouble).why); assertEquals(Shelf.Room(10, 1_000), d.room())
        room = -1; assertEquals("no limit", Shelf.Room(10, null), d.room()); limits = false; assertNull(d.room())
        // The password never goes to another address, and never over an open line.
        bad += 302; assertTrue(why { d.list() } is IOException); assertEquals(0, elsewhere)
        for (a in listOf("http://example.org/dav", "ftp://example.org", "example.org", "https://a:b" + "@example.org/")) assertTrue(a, why { Dav(File(dir, "x"), a, "u", "w", "Wagtongue") } is IllegalArgumentException)
        Dav(File(dir, "x"), " https://example.org/dav/ ", "u", "w", "Wagtongue"); Unit
    }

    @Test fun placesWriteTheirAnswersInDifferentWays() = runBlocking {
        val d = dav(); val f = file(120_000); val i = d.put("f-one", f)
        for ((s, w) in listOf("d:" to true, "" to false, "lp1:" to true)) { short = s; whole = w; assertEquals("$s $w", listOf(i), d.list()); assertEquals(i, d.pin(i.id)); assertEquals(120_000L, d.room()!!.used) }
    }

    /** The folder is the person's: something of their own may lie in it. */
    @Test fun whatIsNotOursIsLeftAlone() = runBlocking {
        val d = dav(); val i = d.put("f-one", file(1_000)); val own = listOf("holiday.txt", "a~b", "f-one~x~1~1~1", "f-one~1790000000000abcd~99~100~2").map { "/my files/Wagtongue/$it" }
        own.forEach { files[it] = Lying(ByteArray(5)) }; folders += "/my files/Wagtongue/pictures/"
        assertEquals(listOf(i), d.list()); time += 40 * 86_400_000L; d.list(); d.drop(i.id); assertEquals(own.toSet(), ours().toSet())
    }

    @Test fun whatBrokeOffLongAgoTakesNoRoomForEver() = runBlocking {
        val d = dav(); d.put("f-one", file(1_000)); cutFrom = 2; cut = 50; assertTrue(why { d.put("f-two", file(500)) } is IOException); cutFrom = Int.MAX_VALUE
        until("half of it lies there") { ours().size == 2 }; d.list(); assertEquals(2, ours().size)
        time += 15 * 86_400_000L; assertEquals(listOf("f-one"), d.list().map { it.name }); assertEquals(1, ours().size)
        // The person took the whole folder away: it is made again.
        files.clear(); folders -= "/my files/Wagtongue/"; assertTrue(d.list().isEmpty()); d.put("f-one", file(1_000)); assertEquals(1, d.list().size)
    }

    /** The whole copy over such a place, with everything around it: up, off the phone, back, and on a new phone after the old one was lost. */
    @Test fun theCopyLivesThereLikeInTheDrive() = runBlocking {
        val relay = Relay(); val phones = ArrayList<Phone>()
        try {
            val d = dav(); val a = relay.join("Host", "host").also { phones += it }; val b = relay.join("Guest", "guest").also { phones += it }; befriend(a, b); a.e.attic.shelf = { d }
            fun bytes(n: Int) = ByteArray(300_000) { (it * n + it / 251).toByte() }
            val g = listOf(3, 5).map { n -> a.e.chats.send(b.id, "film $n", listOf(a.e.media.prepare(FileKind.VIDEO, "video/mp4", "film$n.mp4") { it.write(bytes(n)) })) }
            until("all has gone") { a.e.dao.outboxFlow().first() == 0 }
            a.e.attic.begin(d, "482915"); assertTrue(a.e.attic.save(d)); assertEquals(2, a.e.attic.held().first)
            // One of the two is damaged there: it stays on the phone, the other one leaves it and comes back.
            val hurt = a.e.dao.files(g[0]).single(); val fine = a.e.dao.files(g[1]).single()
            val broken = d.list().single { it.print == hurt.hash }; files.getValue(ours().first { it.contains(broken.id) }).let { it.bytes[9] = (it.bytes[9] + 1).toByte(); it.mark = "\"other\"" }
            val freed = a.e.space.clear(d, listOf(hurt.id, fine.id)); assertEquals(1, freed.files); assertEquals(FileState.READY, a.e.dao.files(g[0]).single().state); assertNull(a.e.dao.files(g[1]).single().path)
            a.e.media.fetch(fine.id); until("it is back") { a.e.dao.files(g[1]).single().state == FileState.READY }; assertArrayEquals(bytes(5), a.e.media.open(a.e.dao.files(g[1]).single()).use { it.readBytes() })
            assertFalse("the damaged one is found", a.e.attic.save(d)); assertTrue("and laid down anew", a.e.attic.save(d)); assertEquals(1, d.list().count { it.print == hurt.hash }); assertEquals(2, d.list().count { it.name.startsWith("f-") })
            // A phone that has forgotten what it read, or a new one, reads it once.
            File(dir, "seen").delete(); val e = dav(); assertTrue(e.list().all { it.print.isEmpty() }); assertTrue(a.e.attic.save(e)); assertEquals(2, e.list().count { it.name.startsWith("f-") && it.print.isNotEmpty() })
            val who = a.id; a.close(); phones -= a
            val n = Phone("New phone").also { phones += it }; n.e.attic.shelf = { d }; n.e.attic.open(d, relay.door(), "482915"); n.online(); assertEquals(who, n.id)
            until("both films are there") { g.all { n.e.dao.files(it).singleOrNull()?.state == FileState.READY } }
            assertArrayEquals(bytes(3), n.e.media.open(n.e.dao.files(g[0]).single()).use { it.readBytes() }); assertFalse(n.e.settings.value.atticError.isNotEmpty())
        } finally { phones.forEach { it.close() }; relay.close() }
    }
}
