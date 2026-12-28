package app.relay

import app.relay.core.Attic
import app.relay.core.FileKind
import app.relay.core.FileState
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.Shelf
import app.relay.core.ShelfTrouble
import app.relay.core.ShelfTrouble.Why
import app.relay.core.join
import app.relay.core.online
import app.relay.core.until
import app.relay.work.Blomp
import app.relay.work.PieceShelf
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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

/** The person's room at Blomp, played by [PlayedSwift]. The real one is asked by [LiveBlompTest] alone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BlompTest {
    private lateinit var dir: File
    private val far = PlayedSwift()
    private var time = 1_790_000_000_000L

    @Before fun up() { dir = Files.createTempDirectory("blomp").toFile() }
    @After fun down() { far.close(); dir.deleteRecursively() }

    private fun blomp(word: String = far.opens, seen: String = "seen", doors: Blomp.Doors = far.doors(), mail: String = far.mail) = Blomp(File(dir, seen), mail, word, "Wagtongue", doors, nap = 1, piece = 100_000, clock = { time++ })
    private fun file(size: Int, seed: Int = 1) = File(dir, "f$size-$seed").apply { writeBytes(ByteArray(size) { (it * seed + it / 251).toByte() }) }
    private fun why(block: suspend () -> Unit): Throwable = runBlocking { runCatching { block() }.exceptionOrNull() ?: error("nothing went wrong") }
    private fun trouble(block: suspend () -> Unit): Why = why(block).let { (it as? ShelfTrouble)?.why ?: throw AssertionError("another trouble", it) }

    @Test fun whatGoesUpComesBackAndGoesAway() = runBlocking {
        val d = blomp(); assertEquals(emptyList<Shelf.Item>(), d.list())
        val f = file(60_000); val i = d.put("f-one", f); d.put("chats-0001", file(5_000, 3)); d.put("empty", file(0))
        assertEquals(Attic.print(f), i.print); assertEquals("nothing is read back: the place compared it", 0, far.count("GET /${far.mail}/"))
        assertEquals("empty chats-0001 f-one", d.list().joinToString(" ") { it.name }); assertEquals(i, d.list().last()); assertEquals("one door for all of it", listOf("v2"), far.entered)
        val to = File(dir, "back"); var heard = 0L; d.get(i, to) { heard = it }; assertArrayEquals(f.readBytes(), to.readBytes()); assertEquals(60_000L, heard)
        for (can in listOf(true, false)) { far.ranges = can; to.writeBytes(f.readBytes().copyOf(20_000)); d.get(i, to); assertArrayEquals(f.readBytes(), to.readBytes()) }
        d.drop(i.id); d.drop(i.id); assertEquals(2, d.list().size); assertNull(d.pin(i.id)); assertEquals(Why.GONE, trouble { to.delete(); d.get(i, to) })
        // A phone that never saw it reads it once before it relies on it.
        val j = d.list().first { it.name == "chats-0001" }; val other = blomp(seen = "other"); assertEquals("", other.list().first { it.id == j.id }.print); assertEquals(j, other.pin(j.id)); assertEquals(j.print, other.list().first { it.id == j.id }.print)
    }

    @Test fun aLargeFileGoesInPiecesAndABreakCostsOneOfThem() = runBlocking {
        val f = file(950_000); far.cutFrom = 4
        val broke = why { blomp().put("f-film", f) }; far.cutFrom = Int.MAX_VALUE; assertTrue("$broke", broke is IOException && broke !is ShelfTrouble)
        assertEquals(3, far.ours().size); assertEquals("half a file is none", 0, blomp().list().size); val before = far.count("PUT")
        // The app was ended meanwhile, and even what it remembered is gone: the marks there say which pieces are right.
        val d = blomp(seen = "anew"); val i = d.put("f-film", f); assertEquals(Attic.print(f), i.print)
        assertEquals("only what was missing went up", 7, far.count("PUT") - before); assertEquals("and nothing came down", 0, far.count("GET /${far.mail}/")); assertEquals(10, far.ours().size)
        val to = File(dir, "back").apply { writeBytes(f.readBytes().copyOf(455_555)) }; d.get(i, to); assertArrayEquals(f.readBytes(), to.readBytes()); d.drop(i.id); assertEquals(0, far.ours().size)
    }

    @Test fun aByteThatTurnedOverOnTheWayIsFound() = runBlocking {
        val d = blomp(); val f = file(250_000); far.spoils = 1; val i = d.put("f-one", f); assertEquals("one piece twice", 4, far.count("PUT")); assertEquals(Attic.print(f), i.print)
        far.spoils = 99; assertEquals(Why.ODD, trouble { d.put("f-two", file(1_000)) }); far.spoils = 0; assertEquals(listOf("f-one"), d.list().map { it.name })
        // Changed or cut there by somebody: nobody relies on it.
        val second = far.ours().single { it.endsWith("~2") }; val good = far.files.getValue(second); far.files[second] = good.copyOf().also { it[7] = 99 }
        assertEquals("", d.list().single().print); assertTrue(d.pin(i.id)!!.print != i.print); far.files[second] = good; assertEquals(i, d.pin(i.id)); far.files[second] = good.copyOf(9); assertNull(d.pin(i.id)); assertEquals(0, d.list().size)
    }

    @Test fun aTokenThatEndsInTheMiddleIsExchangedOnce() = runBlocking {
        val d = blomp(); far.holds = 4; val f = file(950_000); val i = d.put("f-film", f); assertEquals(Attic.print(f), i.print); assertTrue("${far.entered}", far.entered.size in 3..5)
        far.holds = Int.MAX_VALUE; far.endTokens(); val before = far.entered.size
        listOf(1, 2, 3, 4, 5, 6).map { async { d.pin(i.id) } }.awaitAll().forEach { assertEquals(i, it) }; assertEquals("six at once, and one goes to the door", before + 1, far.entered.size)
        // A new one that is not taken either: that is not the password.
        far.holds = 0; far.endTokens(); val tries = far.entered.size; assertEquals(Why.ODD, trouble { d.pin(i.id) }); assertEquals(tries + 1, far.entered.size)
    }

    @Test fun theDoorSaysWhy() = runBlocking {
        assertEquals("", (why { blomp("wrong").list() } as ShelfTrouble).also { assertEquals(Why.ASK, it.why) }.detail)
        for ((said, detail) in listOf("The account is locked for user: 1" to Blomp.LOCKED, "User is disabled: 1" to Blomp.CLOSED, "The password is expired and needs to be changed for user: 1." to Blomp.OLD)) {
            far.refusal = said; assertEquals(said, detail, (why { blomp("wrong").list() } as ShelfTrouble).detail) }
        far.allowed = false; assertEquals(Blomp.SHUT, (why { blomp().list() } as ShelfTrouble).also { assertEquals(Why.ASK, it.why) }.detail); far.allowed = true
        assertEquals("never the other way in after a wrong password", setOf("v2"), far.entered.toSet())
        // The older way in is taken down: the newer one does the same.
        far.older = false; far.entered.clear(); val d = blomp(); d.put("f-one", file(9)); assertEquals(1, d.list().size); assertEquals(listOf("v2", "v3"), far.entered)
        assertEquals(Why.ASK, trouble { blomp("wrong").list() }); far.newer = false; assertEquals(Why.ODD, trouble { blomp().list() }); far.newer = true
        far.older = true; far.door += listOf(503, 429); assertEquals(1, blomp().list().size); far.door += List(9) { 503 }; assertEquals(Why.BUSY, trouble { blomp().list() }); assertEquals("bounded", 4, far.door.size)
    }

    /** The daily copy, and every photo somebody looks at, would otherwise try the wrong password until the account is locked. */
    @Test fun aWrongPasswordIsNotTriedAgainAndAgain() = runBlocking {
        val d = blomp(); d.put("f-one", file(9)); val right = far.opens; far.opens = "changed there"; far.endTokens(); far.entered.clear()
        repeat(30) { assertEquals(Why.ASK, trouble { d.list() }) }; assertEquals(1, far.entered.size)
        time += 1_900_000; repeat(5) { assertEquals(Why.ASK, trouble { d.list() }) }; assertEquals("half an hour later once more", 2, far.entered.size)
        time += 1_900_000; assertEquals(Why.ASK, trouble { d.list() }); assertEquals("and then after a longer time", 2, far.entered.size)
        // Who presses "Connect" is always listened to; and once it is right again, all is as before.
        assertEquals(Why.ASK, trouble { d.trial(dir) }); assertEquals(3, far.entered.size); far.opens = right; d.trial(dir); assertEquals(1, d.list().size)
    }

    @Test fun whatThePlaceSaysIsUnderstood() = runBlocking {
        val d = blomp(); d.put("f-one", file(10)); for (code in listOf(498, 429, 503, 408)) { far.bad += code; assertEquals("asked again after $code", 1, d.list().size) }
        far.bad += List(9) { 503 }; assertEquals(Why.BUSY, trouble { d.list() }); assertEquals("bounded", 4, far.bad.size); far.bad.clear(); far.bad += 418; assertEquals(Why.ODD, trouble { d.list() }); far.bad += 302; assertEquals("followed nowhere", Why.ODD, trouble { d.list() })
        far.quota = 1_000; assertEquals(Why.FULL, trouble { d.put("f-two", file(2_000)) }); assertEquals(Shelf.Room(10, 1_000), d.room()); far.tellsQuota = false; assertEquals("the limit is not told", Shelf.Room(10, null), d.room()); far.quota = -1
        far.bad += 507; assertEquals(Why.FULL, trouble { d.put("f-two", file(9)) })
        far.close(); val x = why { d.list() }; assertTrue("$x", x is IOException && x !is ShelfTrouble)
    }

    @Test fun theContainerIsMadeWhereItIsMissing() = runBlocking {
        far.container = false; val d = blomp(); assertEquals(0, d.list().size); assertNull(d.room()); far.makes = false; assertEquals(Blomp.SHUT, (why { d.put("f-one", file(9)) } as ShelfTrouble).detail)
        far.makes = true; d.trial(dir); assertTrue(far.container); assertEquals("nothing is left of the trial", 0, far.files.size)
        // Typed with other capitals: the container has the name that Blomp knows.
        assertEquals(0, blomp(mail = far.mail.uppercase()).list().size)
    }

    /** What the person keeps there besides is not touched, not even looked at. */
    @Test fun whatIsNotOursIsLeftAlone() = runBlocking {
        val own = listOf("holiday.jpg", "Wagtongue", "Wagtongue.txt", "Wagtongue old/f-one", "Wagtongue/letter.pdf", "Wagtongue/pictures/one~1~1~1~1", "zebra/a").onEach { far.files[it] = ByteArray(5) }
        val d = blomp(); val i = d.put("f-one", file(250_000)); assertEquals(listOf(i), d.list()); time += 40 * 86_400_000L; assertEquals(listOf(i), d.list()); d.drop(i.id); d.trial(dir); assertEquals(own.toSet(), far.files.keys.toSet())
        assertTrue("the account above is never asked, nor another container", far.asks.all { it.substringAfter(' ').let { p -> p == "/${far.mail}" || p.startsWith("/${far.mail}/Wagtongue/") } })
    }

    @Test fun aLongListComesInPages() = runBlocking {
        val d = blomp(); repeat(7) { d.put("f-$it", file(10 + it)) }; for (n in listOf(1, 2, 3, 7, 100)) { far.page = n; assertEquals("$n at a time", 7, d.list().size) }
    }

    @Test fun aListThatIsBehindTakesNothingAway() = runBlocking {
        val d = blomp(); val i = d.put("f-film", file(250_000)); time += 60 * 86_400_000L; far.late += far.ours()[1]; assertEquals("not whole, by the list", 0, d.list().size); assertEquals("but nothing went", 3, far.ours().size)
        far.late.clear(); assertEquals(listOf(i.id), d.list().map { it.id }); far.files.remove(far.ours()[1]); d.list(); assertEquals("what is really not whole goes after two weeks", 0, far.ours().size)
    }

    /** The catalog names an address without encryption: https is tried there, then Blomp's own address, and nothing is ever said in the open. */
    @Test fun nothingGoesOverAnOpenLine() = runBlocking {
        far.named = far.openLine(); blomp().trial(dir); assertEquals("by Blomp's own address", emptyList<String>(), far.overheard)
        far.swift = false; assertEquals(Why.ODD, trouble { blomp().list() }); assertEquals(emptyList<String>(), far.overheard); far.named = null; assertEquals("no Swift there", Why.ODD, trouble { blomp().list() })
        val shut = Blomp.Doors(far.openLine()); far.entered.clear(); assertTrue(why { blomp(doors = shut).list() } is IllegalStateException); assertEquals(emptyList<String>(), far.overheard); assertTrue(Blomp.Doors().enter == "https://authenticate.blomp.com" && Blomp.Doors().front == "https://storage.blomp.com" && Blomp.Doors().plain.isEmpty())
        for (d in listOf("ftp://127.0.0.1", "nonsense", "https://a:b" + "@127.0.0.1")) { far.named = d; assertEquals(d, Why.ODD, trouble { blomp().list() }) }
        val x = why { blomp("the wrong word").list() }; assertFalse("$x", far.mail in "$x" || "the wrong word" in "$x")
    }

    /** The same steps as at the real place, and what they say: nothing in it tells whose account it is. */
    @Test fun everyStepOfTheLiveCheck() = runBlocking {
        val said = ArrayList<String>(); fun check(word: String = far.opens) = runBlocking { said.clear(); BlompCheck(far.mail, word, far.doors(), dir, 1, large = 950_000, pieces = 100_000) { said += it }.run() }
        check().let { assertTrue(said.joinToString("\n"), it) }; println(said.joinToString("\n")); assertTrue(said.any { it == "go on after a break: passed, 2 of 3 pieces sent again" }); assertTrue(said.any { "3600 seconds" in it }); assertTrue(said.any { it.startsWith("a large file: passed, 0 MB in 10 pieces, 6 sent again after the break, up ") }); assertEquals("nothing is left", 0, far.files.size); assertTrue(said.last() == "everything passed")
        for (s in listOf(far.mail, "local.user", far.opens, "gAAAA", "/v1", "AUTH")) assertFalse(s, said.any { s in it })
        assertFalse(check("not this one")); assertEquals("sign in: FAILED, status 401, ask", said.first()); assertEquals(1, said.size)
        far.quota = 500_000; assertFalse(check()); println(said.joinToString("\n")); assertTrue(said.any { it.startsWith("go on after a break: FAILED") }); assertEquals("the folder goes after a failure, too", 0, far.files.size); assertTrue(said.last() == "not everything passed")
    }

    @Test fun aLostPhoneComesBackFromThere() = runBlocking {
        val relay = Relay(); val phones = ArrayList<Phone>()
        try {
            val a = relay.join("Host", "host").also { phones += it }; val d = blomp(); a.e.attic.shelf = { d }
            val g = a.e.chats.send(a.id, "Lamp oil", listOf(a.e.media.prepare(FileKind.VIDEO, "video/mp4", "holiday.mp4") { it.write(ByteArray(300_000) { i -> (i * 3 + i / 251).toByte() }) })); until("sent") { a.e.dao.outboxFlow().first() == 0 }
            a.e.attic.begin(d, "482915"); assertTrue(a.e.attic.save(d)); assertEquals(Attic.Found.MINE, a.e.attic.look(d)); assertTrue(far.files.values.none { "Lamp oil" in String(it, Charsets.ISO_8859_1) })
            val id = a.id; a.close(); phones -= a; val n = Phone("New phone").also { phones += it }; val again = blomp(seen = "new"); n.e.attic.shelf = { again }
            n.e.attic.open(again, relay.door(), "482915"); n.online(); assertEquals(id, n.id); assertEquals("Blomp", n.e.settings.value.atticPlace); until("the video came back") { n.e.dao.files(g).singleOrNull()?.state == FileState.READY }
        } finally { phones.forEach { it.close() }; relay.close() }
    }
}
