package app.relay.core

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.RandomAccessFile

/** Files too large for the service go straight from phone to phone. The line between the phones is a stand-in here; the service is the real one. */
@RunWith(RobolectricTestRunner::class)
class StraightTest {
    private lateinit var relay: Relay
    private val between = Between()
    private val phones = ArrayList<Phone>()
    private val size = 5_000_000
    private val bytes = ByteArray(size) { (it * 7 + it / 251).toByte() }

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private fun Phone.ready() { e.straight.cables = between; e.straight.over = 1_000_000; e.straight.firstPause = 100; e.straight.patience = 3_000; e.straight.stall = 3_000 }
    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it; it.ready() }
    private suspend fun Phone.film(name: String = "film.mp4", content: ByteArray = bytes, once: Boolean = false) = e.media.prepare(FileKind.VIDEO, "video/mp4", name, once = once) { it.write(content) }
    private fun Phone.file(guid: String) = e.dao.files(guid).single()
    private suspend fun Phone.has(guid: String, seconds: Int = 30) = until("$name has the file", seconds, { "${e.dao.files(guid).map { it.state }} ${e.straight.now.value}" }) { e.dao.files(guid).singleOrNull()?.state == FileState.READY }
    private suspend fun Phone.step(guid: String, s: Straight.Step) = until("$name is at $s", 20, { "${e.dao.files(guid).map { it.state }} ${e.straight.now.value}" }) { e.dao.files(guid).singleOrNull()?.let { e.straight.now.value[it.id]?.step } == s }
    private fun Phone.content(guid: String) = e.media.open(file(guid)).use { it.readBytes() }
    private suspend fun Phone.away() { e.wanted.value = false; until("$name is offline") { e.online.value == Online.OFF } }
    private suspend fun Phone.again() { e.wanted.value = true; online() }

    @Test fun aLargeFileGoesStraightAndTheServiceNeverSeesIt() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val g = a.e.chats.send(b.id, "our film", listOf(a.film()))
        b.has(g)
        assertArrayEquals(bytes, b.content(g)); assertEquals("our film", b.text(a.id).single().body)
        assertEquals("nothing of it lay at the service", 0, relay.count("blobs"))
        until("the sender hears that it has arrived") { b.id in a.e.straight.has(g, a.file(g).hash).first() }
        until("and nothing is left over") { a.e.straight.now.value.isEmpty() && b.e.straight.now.value.isEmpty() && a.e.dao.kvStarting("farAsked/").isEmpty() && b.e.dao.kvStarting("far/").isEmpty() }
        assertEquals("each byte once", a.file(g).size, between.carried.get())
    }

    /** Below the limit of the service nothing changes, also when both kinds are in one message. */
    @Test fun smallOnesGoAsBeforeAlsoBesideALargeOne() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val small = ByteArray(50_000) { it.toByte() }
        val g = a.e.chats.send(b.id, "both", listOf(a.film(), a.film("small.mp4", small)))
        until("both are there") { b.e.dao.files(g).let { f -> f.size == 2 && f.all { it.state == FileState.READY } } }
        val f = b.e.dao.files(g).first { it.name == "small.mp4" }; assertArrayEquals(small, b.e.media.open(f).use { it.readBytes() })
    }

    @Test fun whatBreaksOffGoesOnWhereItStopped() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        between.breaks = 3_400_000
        val g = a.e.chats.send(b.id, "", listOf(a.film())); b.has(g)
        assertArrayEquals(bytes, b.content(g)); assertEquals(2, between.lines)
        assertTrue("at most the last piece and what was under way came twice: ${between.carried.get()}", between.carried.get() < a.file(g).size + Straight.PIECE + 700_000)
    }

    /** A weak line breaks near the beginning again and again. What was asked for is not what went: the file comes whole, and on the same day. */
    @Test fun aLineThatBreaksTwelveTimesStillBringsTheFileToday() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        between.each = 300_000; between.often = 12
        val g = a.e.chats.send(b.id, "", listOf(a.film())); b.has(g, 90)
        assertArrayEquals(bytes, b.content(g)); assertEquals("each of them broke", 0, between.often); assertTrue("${between.lines}", between.lines >= 13)
        assertTrue("it goes on at the very byte: ${between.carried.get()}", between.carried.get() < a.file(g).size + 13 * 70_000)
    }

    /** What was handed to a line and lost with it is not held against the other phone either, or a long file never comes to its end. */
    @Test fun whatIsLostOnTheWayIsNotCountedAsGiven() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b); val long = ByteArray(24_000_000) { (it * 5 + it / 253).toByte() }
        between.each = 3_900_000; between.arrives = 600_000; between.often = 32 // the rest is longer than one line carries until the last of them has broken
        val g = a.e.chats.send(b.id, "", listOf(a.film(content = long))); b.has(g, 180)
        assertArrayEquals(long, b.content(g)); assertEquals(0, between.often)
    }

    /** Nobody keeps this phone busy for ever: five times the whole file a day, and then no more of it. */
    @Test fun nobodyDrawsTheWholeFileAgainAndAgain() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val g = a.e.chats.send(b.id, "", listOf(a.film())); b.has(g); val all = a.file(g).size
        repeat(4) { b.e.media.free(listOf(b.file(g))); b.e.media.fetch(b.file(g).id); b.has(g) }
        assertEquals(5 * all, between.carried.get()); val lines = between.lines
        b.e.media.free(listOf(b.file(g))); b.e.media.fetch(b.file(g).id); until("it is asked for once more") { between.lines > lines + 1 }
        until("it waits again") { b.file(g).state == FileState.ASKED }; assertEquals("nothing went", 5 * all, between.carried.get())
    }

    /** The phones do not hear that a line was closed. The word that the file is held back, and the word that it goes on, come through the service, and both count at once. */
    @Test fun aHoldAndItsEndAreHeardAlsoWhenTheLineJustFallsSilent() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b); between.slow = 10; between.silent = true; b.e.straight.stall = 120_000; b.e.straight.firstPause = 60_000
        val g = a.e.chats.send(b.id, "", listOf(a.film(content = ByteArray(60_000_000) { (it * 3).toByte() })))
        until("some of it is there") { between.carried.get() > 1_000_000 }; a.e.straight.hold(a.file(g).id); b.step(g, Straight.Step.THEIR_HOLD)
        val held = between.carried.get(); assertTrue("$held", held < 60_000_000); between.slow = 0
        a.e.straight.release(a.file(g).id); until("it goes on at once", 10) { between.carried.get() > held }; b.has(g, 60)
    }

    /** "Here" is heard also in the pause after a break. */
    @Test fun aWordThatComesInThePauseIsNotLost() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b); between.breaks = 3_400_000; b.e.straight.firstPause = 120_000
        val g = a.e.chats.send(b.id, "", listOf(a.film())); until("broken") { between.breaks == Long.MAX_VALUE && b.file(g).state == FileState.ASKED }
        a.e.straight.look(true); b.has(g, 20); assertArrayEquals(bytes, b.content(g))
    }

    /** The network under the line is gone without a word. A new one is there: nobody sits before the dead line until its time is up. */
    @Test fun aDeadLineIsLeftAsSoonAsThereIsANewNetwork() = runBlocking {
        for (whose in listOf(1, 0)) {
            between.slow = 10; val carried = between.carried.get()
            val a = person("Host$whose"); val b = person("Guest$whose"); befriend(a, b); b.e.straight.stall = 120_000
            val g = a.e.chats.send(b.id, "", listOf(a.film(content = ByteArray(60_000_000) { (it * 3).toByte() })))
            until("some of it is there") { between.carried.get() > carried + 1_000_000 }; between.mute(); between.slow = 0
            until("the sender gives up") { a.e.straight.now.value.isEmpty() }
            if (whose == 1) b.e.straight.look() else a.e.straight.look(true)
            b.has(g, 40)
        }
    }

    /** The other phone let it go on while this one was away, and that word came too late. A new line to the service is reason enough to ask again. */
    @Test fun whoWasAwayWhenItWasLetGoAsksAgain() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b); a.e.media.metered = { true }; b.e.straight.askAgain = 0
        val g = a.e.chats.send(b.id, "", listOf(a.film())); b.step(g, Straight.Step.THEIR_WIFI)
        a.e.media.metered = { false }; kotlinx.coroutines.delay(1_500); assertEquals("nobody has said a word", Straight.Step.THEIR_WIFI, b.e.straight.now.value[b.file(g).id]?.step)
        b.e.straight.look(); b.has(g)
    }

    /** Everything had come when the app was ended, only the comparing was not done yet: nothing is fetched a second time. */
    @Test fun whatCameWholeIsComparedAndNotFetchedAgain() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b); between.breaks = 3_400_000; b.e.straight.firstPause = 60_000
        val g = a.e.chats.send(b.id, "", listOf(a.film())); until("broken") { between.breaks == Long.MAX_VALUE && b.file(g).state == FileState.ASKED }
        a.e.files.file(a.file(g).path!!).copyTo(b.e.files.part(b.file(g).path!!), true); val before = between.carried.get()
        b.e.tx { dropKvStarting("farLast/") }; b.down(); b.up(); b.ready(); b.online(); b.has(g); assertArrayEquals(bytes, b.content(g)); assertEquals(before, between.carried.get())
    }

    /** A changed app at the other end sends without end: the line is given up before it fills the memory of this phone. */
    @Test fun aLineThatIsFloodedIsGivenUp() = runBlocking {
        val b = Basket(1_000_000); var n = 0
        while (n < 100 && b.put(ByteArray(60_000))) n++
        assertTrue("$n", n in 10..16); assertNull("what lay there is gone, too", b.got.receiveCatching().getOrNull()); assertFalse(b.put(ByteArray(1)))
        // As long as somebody takes it, any number may come; many tiny ones count as well.
        val c = Basket(1_000_000); repeat(1_000) { assertTrue(c.put(ByteArray(60_000))); assertEquals(60_000, (if (it % 2 == 0) c.got.tryReceive() else c.got.receiveCatching()).getOrNull()?.size) }
        val d = Basket(1_000_000); n = 0; while (n < 1_000_000 && d.put(ByteArray(0))) n++; assertTrue("$n", n < 100_000)
    }

    /** Wanted, stopped and wanted again, first without a network and then with one: it comes, and the other phone keeps no question of before. */
    @Test fun aChangeOfMindIsNotAskedTwice() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b); b.e.media.metered = { true }
        val g = a.e.chats.send(b.id, "", listOf(a.film())); until("the message is there") { b.e.dao.files(g).isNotEmpty() }
        val id = b.file(g).id; b.away(); repeat(2) { b.e.media.fetch(id); b.e.straight.stop(id) }; b.e.media.fetch(id); assertEquals(FileState.ASKED, b.file(g).state)
        b.again(); b.step(g, Straight.Step.WIFI); repeat(2) { b.e.straight.stop(id); b.e.media.fetch(id) }; b.e.straight.allow(id)
        b.has(g); assertArrayEquals(bytes, b.content(g)); assertEquals(1, between.lines); until("nothing is left") { a.e.dao.kvStarting("farAsked/").isEmpty() }
    }

    @Test fun itWaitsForThePhoneThatIsAwayAndForTheAppThatWasEnded() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        b.away(); val g = a.e.chats.send(b.id, "", listOf(a.film())); until("the words have gone") { a.e.dao.outboxFlow().first() == 0 }
        a.away(); b.again(); b.step(g, Straight.Step.WAITS); assertEquals(FileState.ASKED, b.file(g).state)
        // The app is ended on the phone that waits, and opened again: the wish is still there.
        b.down(); b.up(); b.ready(); b.online(); b.step(g, Straight.Step.WAITS)
        a.again(); b.has(g); assertArrayEquals(bytes, b.content(g))
    }

    @Test fun anAppEndedInTheMiddleGoesOnAfterwards() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        between.breaks = 3_400_000; b.e.straight.firstPause = 60_000
        val g = a.e.chats.send(b.id, "", listOf(a.film())); until("some of it is there") { between.breaks == Long.MAX_VALUE && b.file(g).state == FileState.ASKED }
        val part = b.e.files.part(b.file(g).path!!).length(); assertTrue("$part", part > 2_000_000)
        b.e.tx { dropKvStarting("farLast/") } // an hour later
        b.down(); b.up(); b.ready(); b.online(); b.has(g); assertArrayEquals(bytes, b.content(g))
        assertTrue("${between.carried.get()}", between.carried.get() < a.file(g).size + Straight.PIECE + 1_500_000)
    }

    /** A wrong byte is found by the fingerprint, and only the piece it lies in comes again. */
    @Test fun aWrongByteIsFoundAndOnlyItsPieceIsFetchedAgain() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        between.spoils = 2_345_678
        val g = a.e.chats.send(b.id, "", listOf(a.film())); b.has(g)
        assertArrayEquals(bytes, b.content(g)); assertEquals("spoiled once", -1L, between.spoils)
        assertTrue("${between.carried.get()}", between.carried.get() <= a.file(g).size + Straight.PIECE + 10_000)
    }

    /** The sender's own file was changed on their phone: it is not taken for what the message describes, and nothing half stays behind. */
    @Test fun aFileThatIsNotWhatTheMessageSaysIsNotTaken() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b); a.away()
        val g = a.e.chats.send(b.id, "", listOf(a.film()))
        RandomAccessFile(a.e.files.file(a.file(g).path!!), "rw").use { it.seek(1_500_000); it.write(ByteArray(100)) }
        a.again(); until("it is refused", 30) { b.e.dao.files(g).singleOrNull()?.state == FileState.FAILED }
        assertEquals(LoadTrouble.DAMAGED, b.e.media.whyNow(b.file(g).id)); assertNull(b.file(g).path)
        assertTrue(b.e.files.dir.listFiles().orEmpty().none { it.length() > 100_000 })
    }

    @Test fun withoutRoomNothingBeginsAndItComesOnceThereIsSome() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        b.e.straight.room = { 100_000_000 }
        val g = a.e.chats.send(b.id, "", listOf(a.film())); b.step(g, Straight.Step.FULL); assertEquals(0L, between.carried.get())
        b.e.straight.room = { 10_000_000_000 }; b.e.straight.look(true); b.has(g)
    }

    /** The phone's storage runs full in the middle, although there seemed to be enough: what came stays, nothing is shown as whole. */
    @Test fun aPhoneThatRunsFullInTheMiddleStopsAndGoesOnLater() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        between.breaks = 3_000_000; b.e.straight.firstPause = 1_500
        val g = a.e.chats.send(b.id, "", listOf(a.film())); until("broken") { between.breaks == Long.MAX_VALUE }
        b.e.straight.room = { 0 }; b.step(g, Straight.Step.FULL); assertEquals(FileState.ASKED, b.file(g).state)
        b.e.straight.room = { 10_000_000_000 }; b.e.straight.look(true); b.has(g); assertArrayEquals(bytes, b.content(g))
    }

    @Test fun overMobileDataNothingGoesWithoutTheWordOfThatPerson() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        b.e.media.metered = { true }; a.e.media.metered = { true }
        val g = a.e.chats.send(b.id, "", listOf(a.film())); until("the message is there") { b.e.dao.files(g).isNotEmpty() }
        assertEquals("a video does not load by itself over mobile data", FileState.REMOTE, b.file(g).state)
        assertEquals(FileState.ASKED, b.e.media.fetch(b.file(g).id)); b.step(g, Straight.Step.WIFI)
        b.e.straight.allow(b.file(g).id); b.step(g, Straight.Step.THEIR_WIFI); a.step(g, Straight.Step.WIFI); assertEquals(0L, between.carried.get())
        a.e.straight.allow(a.file(g).id); b.has(g)
    }

    /** Whoever hides their address in calls does not show it here either, unless they say so for this file. */
    @Test fun aHiddenAddressStaysHidden() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        a.e.save { it.copy(relayCalls = true) }
        val g = a.e.chats.send(b.id, "", listOf(a.film())); b.step(g, Straight.Step.THEIR_ADDRESS); a.step(g, Straight.Step.ADDRESS); assertEquals(0, between.lines)
        a.e.straight.allow(a.file(g).id); b.has(g)
    }

    @Test fun phonesThatCannotReachEachOtherSaySoAndTryAgain() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        between.blocked = true; b.e.straight.patience = 500; a.e.straight.patience = 500; b.e.straight.firstPause = 60_000
        val g = a.e.chats.send(b.id, "", listOf(a.film())); b.step(g, Straight.Step.NO_WAY)
        between.blocked = false; b.e.straight.look(true); b.has(g)
    }

    @Test fun whoStopsItKeepsWhatCameAndItDoesNotComeByItself() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        between.breaks = 3_000_000; b.e.straight.firstPause = 60_000
        val g = a.e.chats.send(b.id, "", listOf(a.film())); until("broken") { between.breaks == Long.MAX_VALUE && b.file(g).state == FileState.ASKED }
        b.e.straight.stop(b.file(g).id); assertEquals(FileState.REMOTE, b.file(g).state)
        b.away(); b.again(); kotlinx.coroutines.delay(1_000); assertEquals(FileState.REMOTE, b.file(g).state)
        until("the other phone does not wait for it any more") { a.e.dao.kvStarting("farAsked/").isEmpty() }
        b.e.media.fetch(b.file(g).id); b.has(g); assertArrayEquals(bytes, b.content(g))
    }

    @Test fun inAGroupItGoesToOneAfterTheOtherAndAnybodyWhoHasItHelps() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Player"); befriend(a, b); befriend(a, c)
        val room = a.e.chats.createGroup("Room", listOf(b.id, c.id)); until("both are in") { listOf(b, c).all { it.e.dao.chat(room) != null } }
        val g = a.e.chats.send(room, "", listOf(a.film())); b.has(g, 60); c.has(g, 60); assertArrayEquals(bytes, c.content(g))
        // The sender's phone is gone, one member lost the file: the other one has it.
        a.away(); b.e.media.free(listOf(b.file(g))); assertEquals(FileState.REMOTE, b.file(g).state)
        b.e.media.fetch(b.file(g).id); b.e.tx { dropKvStarting("farLast/") }; b.down(); b.up(); b.ready(); b.online()
        // Nobody but the sender is asked first; when the sender says that it is gone there, everybody is.
        a.e.tx { files(g).single().let { update(it.copy(state = FileState.GONE)) } }; a.again()
        b.has(g, 60); assertArrayEquals(bytes, b.content(g))
    }

    /** Asked twice, the sender's phone says twice that it is gone there. The second no does not speak for a member whom the question has not reached yet. */
    @Test fun whoWasNotAskedYetHasNotSaidNo() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Player"); befriend(a, b); befriend(a, c)
        val room = a.e.chats.createGroup("Room", listOf(b.id, c.id)); until("both are in") { listOf(b, c).all { it.e.dao.chat(room) != null } }
        val g = a.e.chats.send(room, "", listOf(a.film())); b.has(g, 60); c.has(g, 60)
        a.away(); b.e.media.free(listOf(b.file(g)))
        assertTrue("no phone of the other member is known here", b.e.tx { devices(c.id) }.isEmpty())
        val hash = b.file(g).hash; val host = a.e.me.value!!.device
        b.e.media.fetch(b.file(g).id)
        b.e.tx { with(b.e.straight) { repeat(2) { heard(a.id, host, null, room, Hand(Straight.NONE, g, hash)) } } }
        b.has(g, 60); assertArrayEquals(bytes, b.content(g))
    }

    /** Whoever deleted their account can say nothing any more: the file is not looked for without end. */
    @Test fun whoseAccountIsGoneIsNotWaitedFor() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Player"); befriend(a, b); befriend(a, c)
        val room = a.e.chats.createGroup("Room", listOf(b.id, c.id)); until("both are in") { listOf(b, c).all { it.e.dao.chat(room) != null } }
        val g = a.e.chats.send(room, "", listOf(a.film())); b.has(g, 60); c.has(g, 60)
        c.e.account.deleteAccount(); b.e.media.free(listOf(b.file(g)))
        a.e.tx { files(g).single().let { update(it.copy(state = FileState.GONE)) } }
        b.e.media.fetch(b.file(g).id)
        until("it says that nobody has it", 60, { "${b.file(g).state} ${b.e.straight.now.value}" }) { b.file(g).state == FileState.GONE }
        assertTrue("whoever is gone still stands in the group here", c.id in b.e.tx { members(room) })
    }

    @Test fun nobodyElseGetsItAndDeletedIsDeleted() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Player"); befriend(a, b); befriend(a, c)
        b.e.media.metered = { true }
        val g = a.e.chats.send(b.id, "", listOf(a.film())); until("the message is there") { b.e.dao.files(g).isNotEmpty() }
        // Somebody who knows its name and its fingerprint, but is not in that chat.
        c.e.express(listOf(a.id), Hand(Straight.ASK, g, a.file(g).hash)); kotlinx.coroutines.delay(1_500)
        assertEquals(0, a.e.dao.kvStarting("farAsked/").size); assertEquals(0, between.lines)
        // Seen once: never again, and never this way.
        val o = a.e.chats.send(b.id, "", listOf(a.film(once = true))); b.e.media.metered = { false }
        until("it is there") { b.e.dao.files(o).isNotEmpty() }; assertEquals(FileState.GONE, b.e.media.fetch(b.file(o).id))
        // Taken back while the other phone still waits.
        a.away(); b.e.media.fetch(b.file(g).id); b.step(g, Straight.Step.WAITS)
        a.e.chats.delete(listOf(a.e.dao.message(g)!!), true); a.again(); until("it is gone there") { b.e.dao.files(g).isEmpty() }
        until("and nobody waits any more") { b.e.straight.now.value.isEmpty() && b.e.dao.kvStarting("far/").isEmpty() }; assertEquals(0L, between.carried.get())
    }

    /** Nobody could ask for them later: they go to the service, which says openly when they are too large. */
    @Test fun aStatusAndWhatIsSeenOnceNeverWaitForAPhone() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        a.e.chats.postStory("", 0, a.film(), 24, emptySet()); until("the status lies at the service") { relay.count("blobs") == 1 }
        val g = a.e.chats.send(b.id, "", listOf(a.film(once = true))); until("the other one, too") { relay.count("blobs") == 2 }
        assertFalse(Straight.marked(a.file(g).blob)); assertEquals(0, between.lines)
    }

    /** What an app of before 1.2 reads: words that say what to do, and no file it could never get. */
    @Test fun anOlderAppReadsWhatToDo() {
        val far = FileRef(FileKind.VIDEO, "video/mp4", 240_000_000, Straight.mark("abc", 2), "key", "hash", "holiday.mp4")
        val near = far.copy(size = 1_000, blob = "small", name = "small.mp4")
        val p = Packet("id", 5, Text("look at @Guest", listOf(far, near), mentions = listOf(Mention("x", 8, 14)), timer = 60), shows = true)
        val raw = p.toBytes(); val plain = json.parseToJsonElement(raw.decodeToString(0, raw.indexOfLast { it != 0.toByte() })) as kotlinx.serialization.json.JsonObject
        val old = json.decodeFromJsonElement(Text.serializer(), kotlinx.serialization.json.JsonObject((plain.getValue("body") as kotlinx.serialization.json.JsonObject).filterKeys { it != "far" && it != "t" }))
        assertEquals("A video of 240 MB (holiday.mp4). Something this large goes straight from phone to phone, and this version of the app cannot do that yet. Update the app, then ask for it once more.\n\nlook at @Guest", old.text)
        assertEquals(listOf("small.mp4"), old.files.map { it.name }); assertTrue(old.mentions.isEmpty()); assertEquals(60, old.timer)
        val now = packetOf(raw)!!.body as Text
        assertEquals("look at @Guest", now.text); assertEquals(listOf("holiday.mp4", "small.mp4"), now.files.map { it.name }); assertEquals(1, now.mentions.size); assertNull(now.far); assertTrue(Straight.marked(now.files[0].blob))
        // The same inside what one phone hands to a new one of the same person.
        val past = packetOf(Packet("p", 6, Past("a", 1, 5, "w", p)).toBytes())!!.body as Past; assertEquals(2, (past.packet.body as Text).files.size)
        // A size nobody can mean is left out.
        assertTrue((packetOf(p.copy(body = Text("x", listOf(far.copy(size = Straight.MOST + 1)))).toBytes())!!.body as Text).files.isEmpty())
    }

    @Test fun aNewPhoneOfTheSamePersonGetsItToo() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val n = Phone("second").also { phones += it; it.ready() }
        coroutineScope { val open = a.e.account.openLink(); val joining = async { n.e.account.link(open) {} }; a.e.account.admit(open, a.e.account.awaitNewcomer(open)!!, history = true); joining.await() }; n.online()
        val g = b.e.chats.send(a.id, "", listOf(b.film())); a.has(g, 60); n.has(g, 60)
        val h = a.e.chats.send(b.id, "", listOf(a.film("own.mp4"))); n.has(h, 60); b.has(h, 60); assertArrayEquals(bytes, n.content(h))
    }

    /** Before everybody has it, it may not leave the sender's phone by itself: they can get it only here. */
    @Test fun theSendersCopyStaysUntilTheOthersHaveIt() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b); b.away()
        val cloud = FolderShelf(java.io.File(a.root, "cloud")); val g = a.e.chats.send(b.id, "", listOf(a.film())); until("gone") { a.e.dao.outboxFlow().first() == 0 }
        a.e.attic.begin(cloud, "482915"); a.e.attic.save(cloud)
        a.e.tx { update(message(g)!!.copy(at = a.e.now() - 90 * Engine.DAY)) }; a.e.files.file(a.file(g).path!!).setLastModified(System.currentTimeMillis() - 90 * Engine.DAY)
        a.e.save { it.copy(clearAfter = 30) }
        assertEquals(0, a.e.space.byItself(cloud).files); assertNotNull(a.file(g).path); assertTrue(a.e.space.ready(cloud, true).isEmpty())
        b.again(); b.has(g); until("the sender knows") { b.id in a.e.straight.has(g, a.file(g).hash).first() }
        assertEquals(1, a.e.space.byItself(cloud).files)
    }

    /** A file of an ordinary size, larger than the service takes, whole and with a break in the middle. The largest ones: [TwoGigabytesTest]. */
    @Test fun aFileOfAQuarterGigabyteGoesWhole() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b); listOf(a, b).forEach { it.e.straight.over = Straight.MOST_BY_SERVICE }
        between.breaks = 140_000_000
        val piece = ByteArray(1_000_000) { (it * 13).toByte() }
        val f = a.e.media.prepare(FileKind.FILE, "application/zip", "archive.zip") { o -> repeat(250) { i -> piece[0] = i.toByte(); o.write(piece) } }
        val g = a.e.chats.send(b.id, "", listOf(f)); b.has(g, 240)
        assertEquals(a.file(g).hash, b.file(g).hash); assertEquals(f.size, b.e.files.file(b.file(g).path!!).length()); assertEquals(2, between.lines)
        assertTrue(between.carried.get() < f.size + Straight.PIECE + 6_000_000); assertTrue("never much on the way: ${between.most}", between.most < 5_000_000)
        assertFalse(b.e.files.part(b.file(g).path!!).exists()); assertEquals(0, relay.count("blobs"))
    }

    /** The others get a large file only from this phone. As long as nobody has it, it does not leave to make room, or nobody could ever get it. */
    @Test fun theOnlyCopyOfALargeFileDoesNotLeaveThisPhone() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b); b.away()
        val g = a.e.chats.send(b.id, "", listOf(a.film())); until("the words have gone") { a.e.dao.outboxFlow().first() == 0 }
        assertEquals("nothing became free", 0L, a.e.media.free(listOf(a.file(g)))); assertEquals(FileState.READY, a.file(g).state)
        b.again(); b.has(g); assertArrayEquals(bytes, b.content(g))
        until("the sender hears that it has arrived") { b.id in a.e.straight.has(g, a.file(g).hash).first() }
        assertTrue("now it may go", a.e.media.free(listOf(a.file(g))) > 0); assertEquals(FileState.REMOTE, a.file(g).state)
    }

    /** Every chat gets a copy of its own of a forwarded file. When there is no room for all of them that is known before the first one gets anything. */
    @Test fun whatDoesNotFitIsNotForwardedToHalfOfTheChats() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Third"); befriend(a, b); befriend(a, c)
        val g = a.e.chats.send(a.id, "", listOf(a.film())); val m = a.e.tx { message(g)!! }; val size = a.file(g).size
        val before = a.e.files.dir.list().orEmpty().size
        a.e.straight.room = { size * 3 / 2 }
        val why = runCatching { a.e.chats.forward(listOf(m), listOf(b.id, c.id), "look at this") }.exceptionOrNull()
        assertEquals("no_space", why?.message); assertEquals(Trouble.FULL, Trouble.of(why!!))
        assertTrue("nobody got half of it", a.text(b.id).isEmpty() && a.text(c.id).isEmpty()); assertEquals("nothing is left over", before, a.e.files.dir.list().orEmpty().size)
        a.e.straight.room = { size * 3 }
        assertEquals(1, a.e.chats.forward(listOf(m), listOf(b.id, c.id)).sent)
    }

    /** The sender holds it back in the middle; that holds also after their app was closed, and a yes for mobile data does not lift it. */
    @Test fun theSenderHoldsItBackAndLetsItGoOn() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        between.breaks = 3_400_000; b.e.straight.firstPause = 1_500
        val g = a.e.chats.send(b.id, "", listOf(a.film())); until("broken") { between.breaks == Long.MAX_VALUE }
        val id = a.file(g).id; a.e.straight.hold(id); b.step(g, Straight.Step.THEIR_HOLD); a.step(g, Straight.Step.HELD); val before = between.carried.get()
        a.down(); a.up(); a.ready(); a.online(); a.step(g, Straight.Step.HELD); a.e.straight.allow(id); kotlinx.coroutines.delay(1_000)
        assertEquals("nothing went meanwhile", before, between.carried.get()); assertEquals(FileState.ASKED, b.file(g).state)
        a.e.straight.release(id); b.has(g); assertArrayEquals(bytes, b.content(g)); assertTrue("it went on where it stopped", between.carried.get() < a.file(g).size + Straight.PIECE + 1_500_000)
        until("nothing is left over") { a.e.straight.now.value.isEmpty() && a.e.dao.kvStarting("farHold/").isEmpty() }
    }

    /** Held back while it goes: it stops at once, not at the next look. */
    @Test fun heldBackWhileItGoesItStopsAtOnce() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b); between.slow = 10
        val g = a.e.chats.send(b.id, "", listOf(a.film(content = ByteArray(60_000_000) { (it * 3).toByte() })))
        until("some of it is there") { between.carried.get() > 1_000_000 }; a.e.straight.hold(a.file(g).id)
        b.step(g, Straight.Step.THEIR_HOLD); assertTrue("${between.carried.get()}", between.carried.get() < 60_000_000); between.slow = 0
        a.e.straight.release(a.file(g).id); b.has(g)
    }

    @Test fun whatCameCanBeThrownAway() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        between.breaks = 3_000_000; b.e.straight.firstPause = 60_000
        val g = a.e.chats.send(b.id, "", listOf(a.film())); until("broken") { between.breaks == Long.MAX_VALUE && b.file(g).state == FileState.ASKED }
        val f = b.file(g); assertTrue(b.e.straight.came(f) > 2_000_000)
        b.e.straight.discard(f.id); assertNull(b.file(g).path); assertEquals(FileState.REMOTE, b.file(g).state); assertFalse(b.e.files.part(f.path!!).exists())
        b.e.media.fetch(f.id); b.has(g); assertArrayEquals(bytes, b.content(g)); assertEquals("a whole file is not touched by it", FileState.READY, b.file(g).also { b.e.straight.discard(it.id) }.state); assertArrayEquals(bytes, b.content(g))
    }
}
