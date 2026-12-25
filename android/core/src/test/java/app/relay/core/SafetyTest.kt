package app.relay.core

import androidx.paging.PagingSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Hidden chats, the rules of groups, reminders, forwarding and the other promises the app makes. Real server, real encryption. */
@RunWith(RobolectricTestRunner::class)
class SafetyTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String) = relay.join(name, name.lowercase().replace(' ', '_')).also { phones += it }
    private suspend fun pair(): Pair<Phone, Phone> { val a = person("Host"); val b = person("Guest"); befriend(a, b); return a to b }
    private fun Phone.last(chat: String) = e.dao.latest(chat, 50).map { it.message }.first { it.kind != MessageKind.NOTICE }
    private suspend fun Phone.has(guid: String) = until("$name has $guid") { e.dao.message(guid) != null }
    private suspend fun <T : Any> PagingSource<Int, T>.all(): List<T> = (load(PagingSource.LoadParams.Refresh(null, 200, false)) as PagingSource.LoadResult.Page).data
    private fun extra(m: Message) = if (m.extra.isEmpty()) Extra() else json.decodeFromString(Extra.serializer(), m.extra)

    /**
     * End to end, looked at from the other end: while a message, a file and a picture of a place wait for a phone that is switched off, everything
     * the service has written on its disk is searched for them. The handle, which it has to know, is found, so the search does find things.
     */
    @Test fun theServiceHoldsNothingReadable() = runBlocking {
        val a = Phone("Host").also { phones += it; it.e.account.join(relay.door(), "keeper_of_lamps", "Contact 7391 of 2648"); it.online() }
        val b = relay.join("Guest", "guest", wired = true).also { phones += it }; befriend(a, b)
        until("nothing waits") { a.e.dao.outboxFlow().first() == 0 && b.e.dao.outboxFlow().first() == 0 }
        b.offline()
        val file = "Behind the third door on the left. ".repeat(3_000).encodeToByteArray()
        val ref = a.e.media.prepare(FileKind.FILE, "text/plain", "harbourplan.txt") { it.write(file) }
        val sent = listOf(a.e.chats.send(b.id, "Meet me at the lighthouse"), a.e.chats.send(b.id, "", listOf(ref)))
        a.e.chats.sendPlace(b.id, Place(12.9, 77.6, label = "Boathouse")); a.e.chats.sendPoll(b.id, Poll("Which harbour?", listOf("Northquay", "Southquay")))
        until("all of it lies with the service") { sent.all { a.e.dao.message(it)!!.state == SendState.SENT } && a.e.dao.outboxFlow().first() == 0 }
        assertTrue("it waits there", relay.count("queued") >= 4 && relay.count("blobs") == 1)
        relay.down()
        val disk = relay.dir.walkTopDown().filter { it.isFile }.map { it.readBytes() }.toList()
        // As it is, in two bytes a letter, or packed into letters at any of the three places where it may begin.
        fun holds(w: String) = ((0..2).map { (ByteArray(it) + w.encodeToByteArray()).b64().drop(if (it == 0) 0 else 4).dropLast(3).encodeToByteArray() } + w.encodeToByteArray() + w.toByteArray(Charsets.UTF_16LE)).any { x -> disk.any { it.has(x) } }
        assertTrue("the search finds what is there", holds("keeper_of_lamps"))
        for (w in listOf("lighthouse", "Behind the third door", "harbourplan", "Boathouse", "Northquay", "7391 of 2648")) assertFalse("readable on the service's disk: $w", holds(w))
        relay.up(); b.back()
        until("and the other phone reads it", 40) { b.e.dao.message(sent[0])?.body == "Meet me at the lighthouse" && b.e.dao.files(sent[1]).singleOrNull()?.name == "harbourplan.txt" }
    }

    /** Whether [x] stands somewhere in it. */
    private fun ByteArray.has(x: ByteArray): Boolean { var i = 0; while (i <= size - x.size) { var j = 0; while (j < x.size && this[i + j] == x[j]) j++; if (j == x.size) return true; i++ }; return false }

    /**
     * Somebody copies the state of a conversation off a phone once. It opens nothing from before (forward secrecy), and once both have written
     * again nothing of what comes later (post-compromise security). What comes right after the theft it does open: so the copy is a good one.
     */
    @Test fun aStolenCopyOpensNothingFromBeforeAndSoonNothingMore() = runBlocking {
        val (a, b) = pair()
        until("nothing waits") { a.e.dao.outboxFlow().first() == 0 && b.e.dao.outboxFlow().first() == 0 }
        for (p in listOf(a, b)) { p.e.wanted.value = false; until("off the line, so that nothing else is written between the two") { p.e.online.value == Online.OFF } }
        val one = a.e.need().device; val two = b.e.need().device
        suspend fun Phone.writes(other: Phone, text: String): Delivery {
            val mine = e.need().device; val theirs = other.e.need().device
            val s = e.tx { e.crypto.seal(id, mine, other.id, theirs, text.encodeToByteArray()) }
            return Delivery(guid = newId(), from = id, fromDevice = mine, kind = s.kind, body = s.body.std(), ts = 0)
        }
        suspend fun Phone.reads(d: Delivery): String { val mine = e.need().device; return e.tx { e.crypto.open(id, mine, d) }.decodeToString() }
        suspend fun round() { assertEquals("to", b.reads(a.writes(b, "to"))); assertEquals("fro", a.reads(b.writes(a, "fro"))) }
        round()
        val before = a.writes(b, "before"); assertEquals("before", b.reads(before))
        val copy = b.e.tx { session(a.id, one)!!.record }
        suspend fun thief(d: Delivery): String? = b.e.tx {
            val now = session(a.id, one)!!
            put(SessionRow(a.id, one, copy))
            val got = runCatching { b.e.crypto.open(b.id, two, d).decodeToString() }.getOrNull()
            put(now)
            got
        }
        assertNull("what was read before the theft", thief(before))
        val next = a.writes(b, "at once")
        assertEquals("what comes at once can still be opened with it", "at once", thief(next)); assertEquals("at once", b.reads(next))
        repeat(2) { round() }
        val later = a.writes(b, "later")
        assertNull("both have written since: the copy is worth nothing", thief(later)); assertEquals("later", b.reads(later))
    }

    /** F5, F6, B11: one rule in the database. Outside the chat nothing of it shows; inside it everything does. */
    @Test fun aHiddenChatLeavesNoTraceOutside() = runBlocking {
        val (a, b) = pair()
        val photo = a.e.media.prepare(FileKind.IMAGE, "image/jpeg", "beach.jpg") { it.write(ByteArray(5000) { i -> i.toByte() }) }
        val g = a.e.chats.send(b.id, "hello from the beach", listOf(photo))
        val link = a.e.chats.send(b.id, "see https://example.com/plan")
        b.has(g); b.e.chats.react(b.e.dao.message(g)!!, "👍")
        until("reaction") { a.e.dao.messageFlow(g).first()!!.reactions.isNotEmpty() }
        a.e.chats.star(listOf(a.e.dao.message(g)!!), true)
        a.e.chats.createList(b.id, "Shopping")
        a.e.chats.schedule(b.id, a.e.now() + 3_600_000, "see you tomorrow")
        a.e.chats.saveCall(CallRow("call-1", b.id, b.id, false, false, a.e.now() - 60_000, endedAt = a.e.now() - 50_000, end = CallEnd.MISSED, seen = false))
        a.e.tx { put(Reminder(text = "hello from the beach", at = a.e.now() + 3_600_000, chat = b.id, message = g)) }
        val group = a.e.chats.createGroup("Beach group", listOf(b.id))
        val kinds = listOf(FileKind.IMAGE, FileKind.VIDEO)

        fun shown() = runBlocking {
            listOf(a.e.chats.search("beach").size, a.e.dao.starredFlow().first().size, a.e.dao.listsFlow(null).first().size, a.e.dao.laterFlow(null).first().size,
                a.e.dao.callsFlow(9).first().size, a.e.dao.missedFlow().first(), a.e.dao.remindersFlow().first().size, a.e.dao.linksFlow(null, 9).first().size,
                a.e.dao.gallery(null, kinds).all().size, a.e.dao.sizesFlow(false).first().size, a.e.dao.heavyFlow(null, 0, 0).first().size, a.e.dao.shareFlow(10).first().count { it.id == b.id })
        }
        assertEquals("all there before", listOf(1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1), shown())
        assertEquals(1, a.e.dao.groupsWith(b.id).first().size)

        a.e.chats.change(b.id) { it.copy(locked = true) }
        a.e.chats.change(group) { it.copy(locked = true) }
        assertEquals("nothing of it outside", listOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0), shown())
        assertEquals("groups shared with a person", 0, a.e.dao.groupsWith(b.id).first().size)
        assertTrue("Android must forget it", a.e.dao.seenFlow().first().single { it.id == b.id }.hidden)

        // Inside the chat, reached through the lock, everything is there.
        assertEquals("search in the chat finds it", 1, a.e.chats.search("beach", b.id).size)
        assertEquals(1, a.e.dao.gallery(b.id, kinds).all().size)
        assertEquals(1, a.e.dao.linksFlow(b.id, 9).first().count { it.guid == link })
        assertEquals(1, a.e.dao.listsFlow(b.id).first().size)
        assertEquals(1, a.e.dao.laterFlow(b.id).first().size)
        assertEquals(listOf(b.id), a.e.dao.sizesFlow(true).first().map { it.chat })

        a.e.chats.change(b.id) { it.copy(locked = false) }
        assertEquals(1, a.e.chats.search("beach").size)
        assertFalse(a.e.dao.seenFlow().first().single { it.id == b.id }.hidden)
    }

    /** B9, B10, the creator, giving up one's own right. */
    @Test fun theRulesOfAGroupHoldOnEveryPhone() = runBlocking {
        val (a, b) = pair()
        val c = person("Player"); befriend(a, c)
        val id = a.e.chats.createGroup("Club", listOf(b.id, c.id))
        until("group") { b.e.dao.chat(id)?.creator == a.id && c.e.dao.chat(id)?.creator == a.id }

        // B9: only admins change the timer, also when a phone tries without asking its own.
        assertTrue(runCatching { b.e.chats.setTimer(id, 60) }.isFailure)
        b.e.tx { with(b.e.chats) { say(chat(id)!!, Timer(60)) } }
        b.e.chats.send(id, "marker one")
        until("marker") { c.text(id).any { it.body == "marker one" } && a.text(id).any { it.body == "marker one" } }
        assertEquals(0, c.e.dao.chat(id)!!.timer); assertEquals(0, a.e.dao.chat(id)!!.timer)

        // The creator stays: no later admin removes them or takes their right.
        a.e.chats.setAdmin(id, b.id, true)
        until("b is an admin") { b.e.dao.member(id, b.id)?.admin == true && c.e.dao.member(id, b.id)?.admin == true }
        assertTrue(runCatching { b.e.chats.removePerson(id, a.id) }.isFailure)
        assertTrue(runCatching { b.e.chats.setAdmin(id, a.id, false) }.isFailure)
        val people = listOf(Person(b.id, "Guest", "guest", b.e.crypto.identityKey.b64(), true), Person(c.id, "Player", "player", b.e.crypto.identityOf(c.id)!!.b64(), false))
        b.e.tx { with(b.e) { post(GroupState(maxOf(chat(id)!!.rev + 1, b.e.now()), "Club", people, creator = a.id), listOf(a.id, c.id), newId(), id, id) } }
        b.e.chats.send(id, "marker two")
        until("marker two") { c.text(id).any { it.body == "marker two" } }
        assertNotNull("the creator is still in", c.e.dao.member(id, a.id))
        assertTrue(c.e.dao.member(id, a.id)!!.admin)

        // Giving up one's own right is kept, here and everywhere.
        b.e.chats.setAdmin(id, b.id, false)
        until("b no longer an admin") { b.e.dao.member(id, b.id)?.admin == false && a.e.dao.member(id, b.id)?.admin == false && c.e.dao.member(id, b.id)?.admin == false }

        // B10: a late update that still lists a person who left does not bring them back.
        val before = c.e.dao.chat(id)!!.rev
        c.e.chats.leave(id)
        until("left") { c.id !in a.e.dao.members(id) }
        val again = listOf(Person(a.id, "Host", "host", a.e.crypto.identityKey.b64(), true), Person(b.id, "Guest", "guest", a.e.crypto.identityOf(b.id)!!.b64(), false),
            Person(c.id, "Player", "player", a.e.crypto.identityOf(c.id)!!.b64(), false))
        a.e.tx { with(a.e) { post(GroupState(before + 1, "Club", again, creator = a.id), listOf(c.id), newId(), id, id) } }
        a.e.chats.send(c.id, "marker three")
        until("marker three") { c.text(a.id).any { it.body == "marker three" } }
        assertTrue("still out", c.e.dao.chat(id)!!.left)
        a.e.chats.addPeople(id, listOf(c.id))
        until("a new addition counts") { c.e.dao.chat(id)?.left == false }
    }

    /** B12: a timer for every new chat is told to the other side; with two such timers the shorter counts on both. */
    @Test fun aDefaultTimerIsSharedByBothSides() = runBlocking {
        val a = person("Host"); a.e.save { it.copy(timer = 3600) }
        val b = person("Guest")
        befriend(a, b)
        until("both follow it") { a.e.dao.chat(b.id)?.timer == 3600 && b.e.dao.chat(a.id)?.timer == 3600 }
        val c = person("Player"); c.e.save { it.copy(timer = 600) }
        befriend(a, c)
        until("the shorter one") { a.e.dao.chat(c.id)?.timer == 600 && c.e.dao.chat(a.id)?.timer == 600 }
        delay(1000)
        assertEquals(600, a.e.dao.chat(c.id)!!.timer); assertEquals(600, c.e.dao.chat(a.id)!!.timer)
    }

    /** 261: typing, "online" and "last seen" switched off really send nothing, and typing alone does not show somebody as online. */
    @Test fun typingAndLastSeenSwitchedOffStaySilent() = runBlocking {
        val (a, b) = pair()
        b.e.save { it.copy(presence = false, typing = false) }
        a.e.chats.hereIAm(listOf(b.id)) // the other one is there, so that typing has somebody to go to
        until("the other is known to be there") { b.e.live.value[a.id]?.online == true }
        b.e.chats.hereIAm(listOf(a.id)); b.e.chats.typing(a.id, true)
        delay(1500)
        assertTrue("nothing at all: ${a.e.live.value[b.id]}", a.e.live.value[b.id].let { it == null || !it.online && it.seen == 0L && it.typingUntil == 0L })
        b.e.save { it.copy(typing = true) }
        b.e.chats.typing(a.id, true)
        until("typing is seen") { (a.e.live.value[b.id]?.typingUntil ?: 0) > 0 }
        assertFalse("but not shown as online", a.e.live.value[b.id]!!.online)
        b.e.save { it.copy(presence = true) }
        b.e.chats.hereIAm(listOf(a.id))
        until("online once allowed") { a.e.live.value[b.id]?.online == true }
    }

    /** B13: without own read receipts one does not see those of others. */
    @Test fun readReceiptsOffCountBothWays() = runBlocking {
        val (a, b) = pair()
        b.e.save { it.copy(readReceipts = false) }
        val g = b.e.chats.send(a.id, "did you see it?")
        a.has(g)
        until("delivered") { b.e.dao.message(g)?.state == SendState.DELIVERED }
        a.e.chats.read(b.id)
        delay(1500)
        assertEquals(SendState.DELIVERED, b.e.dao.message(g)!!.state)
        b.e.save { it.copy(readReceipts = true) }
        val h = b.e.chats.send(a.id, "and now?")
        a.has(h); a.e.chats.read(b.id)
        until("read") { b.e.dao.message(h)?.state == SendState.READ }
    }

    /** B14 and naming everybody: an answer to me counts as being named; admins may keep "everybody" to themselves. */
    @Test fun answersAndEverybodyCountAsBeingNamed() = runBlocking {
        val (a, b) = pair()
        val c = person("Player"); befriend(a, c)
        val id = a.e.chats.createGroup("Club", listOf(b.id, c.id))
        until("group") { b.e.dao.chat(id) != null && c.e.dao.chat(id) != null }
        val g = b.e.chats.send(id, "who brings the ball?")
        c.has(g)
        c.e.chats.send(id, "I do", reply = c.e.dao.message(g))
        until("an answer names me") { b.e.dao.chat(id)!!.mentions == 1 }
        assertEquals("not the others", 0, a.e.dao.chat(id)!!.mentions)

        b.e.chats.send(id, "@everybody game at six", mentions = listOf(Mention(Everyone.WHO, 0, 10)))
        until("everybody named") { a.e.dao.chat(id)!!.mentions == 1 && c.e.dao.chat(id)!!.mentions == 1 }
        a.e.chats.setEveryone(id, Everyone.ADMINS)
        until("the rule arrives") { b.e.dao.chat(id)?.everyone == Everyone.ADMINS && c.e.dao.chat(id)?.everyone == Everyone.ADMINS }
        assertTrue(runCatching { b.e.chats.send(id, "@everybody again", mentions = listOf(Mention(Everyone.WHO, 0, 10))) }.isFailure)
        a.e.chats.send(id, "@everybody from the admin", mentions = listOf(Mention(Everyone.WHO, 0, 10)))
        until("an admin may") { b.e.dao.chat(id)!!.mentions == 2 && c.e.dao.chat(id)!!.mentions == 2 }
    }

    /** B6, F11: forwarding fetches a file first and says what could not be had. */
    @Test fun forwardingGetsMissingFilesOrSaysSo() = runBlocking {
        val (a, b) = pair()
        val c = person("Player"); befriend(b, c)
        val bytes = ByteArray(40_000) { (it % 251).toByte() }
        val g = a.e.chats.send(b.id, "", listOf(a.e.media.prepare(FileKind.IMAGE, "image/jpeg", "a.jpg") { it.write(bytes) }))
        until("b has it") { b.e.dao.files(g).singleOrNull()?.state == FileState.READY }
        b.e.media.free(b.e.dao.files(g))
        val got = ArrayList<Int>()
        val r = b.e.chats.forward(listOf(b.e.dao.message(g)!!), listOf(c.id)) { got += it }
        assertEquals(Chats.Forwarded(1), r)
        assertEquals("it said what it was getting", listOf(1, 0), got)
        until("c has it", 40) { c.text(b.id).singleOrNull()?.let { m -> c.e.dao.files(m.guid).singleOrNull()?.state == FileState.READY } == true }

        until("the service has forgotten it", 40) { relay.count("blobs") == 0 && b.e.dao.held().isEmpty() && a.e.dao.held().isEmpty() }
        a.e.media.free(a.e.dao.files(g)); b.e.media.free(b.e.dao.files(g))
        Chats.FETCH_WAIT = 20_000
        val none = b.e.chats.forward(listOf(b.e.dao.message(g)!!), listOf(c.id))
        assertEquals("nothing went, and it says so", Chats.Forwarded(0, mapOf(FileKind.IMAGE to 1), 1), none)
        delay(500)
        assertEquals(1, c.text(b.id).size)
    }

    /** B15, B16: a reminder goes with its message and moves with its meeting, also when the other side moves it. */
    @Test fun remindersFollowWhatTheyAreAbout() = runBlocking {
        val (a, b) = pair()
        val g = a.e.chats.send(b.id, "dentist at five")
        b.has(g)
        b.e.tx { put(Reminder(text = "dentist at five", at = b.e.now() + 3_600_000, chat = a.id, message = g)) }
        a.e.chats.delete(listOf(a.e.dao.message(g)!!), true)
        until("gone with the message") { b.e.dao.remindersOf(g).isEmpty() }

        a.e.chats.setTimer(b.id, 2)
        until("timer") { b.e.dao.chat(a.id)!!.timer == 2 }
        val h = a.e.chats.send(b.id, "the code is 4411")
        b.has(h)
        b.e.tx { put(Reminder(text = "the code is 4411", at = b.e.now() + 3_600_000, chat = a.id, message = h)) }
        b.e.chats.read(a.id)
        until("gone when the message disappears") { b.e.dao.message(h) == null && b.e.dao.remindersOf(h).isEmpty() }
        a.e.chats.setTimer(b.id, 0)

        val from = a.e.now() + 2 * Engine.DAY
        val m = a.e.chats.sendMeet(b.id, Meet("Lunch", from))
        b.has(m)
        b.e.tx { put(Reminder(text = "Lunch", at = from - 3_600_000, chat = a.id, message = m)) }
        a.e.chats.changeMeet(a.e.dao.message(m)!!, Meet("Lunch later", from + 3_600_000))
        until("moved along") { b.e.dao.remindersOf(m).singleOrNull()?.let { it.at == from && it.text == "Lunch later" } == true }
        a.e.chats.changeMeet(a.e.dao.message(m)!!, Meet("Lunch later", from + 3_600_000, off = true))
        until("called off") { b.e.dao.remindersOf(m).isEmpty() }
    }

    /** The card of a link goes when an edit takes the link out. */
    @Test fun anEditWithoutTheLinkDropsItsCard() = runBlocking {
        val (a, b) = pair()
        val g = a.e.chats.send(b.id, "look https://example.com/a", link = LinkCard("https://example.com/a", "Example"))
        until("card") { b.e.dao.message(g)?.let { extra(it).link } != null }
        a.e.chats.edit(a.e.dao.message(g)!!, "look https://example.com/a again")
        until("kept while the link is there") { b.e.dao.message(g)!!.body.endsWith("again") }
        assertNotNull(extra(b.e.dao.message(g)!!).link)
        a.e.chats.edit(a.e.dao.message(g)!!, "never mind")
        assertNull(extra(a.e.dao.message(g)!!).link)
        until("gone at the other side") { b.e.dao.message(g)!!.body == "never mind" }
        assertNull(extra(b.e.dao.message(g)!!).link)
    }

    /** F19: a live location is stored, outlasts a restart, ends properly, and the other side knows how old it is. */
    @Test fun aLiveLocationGoesOnOrEndsHonestly() = runBlocking {
        val (a, b) = pair()
        val end = a.e.now() + 3_600_000
        val g = a.e.chats.sendPlace(b.id, Place(13.08, 80.27, until = end))
        assertEquals(mapOf(g to end), a.e.chats.liveShares())
        b.has(g)
        assertEquals("nothing moved yet", 0L, b.e.dao.message(g)!!.edited)
        a.e.chats.movePlace(g, 13.09, 80.28, 5f, end)
        until("moved, with its time") { b.e.dao.message(g)!!.edited > 0 && (json.decodeFromString(Content.serializer(), b.e.dao.message(g)!!.extra) as Place).lat == 13.09 }

        a.down(); a.up(); a.online()
        assertEquals("still there after a restart", mapOf(g to end), a.e.chats.liveShares())
        a.e.chats.movePlace(g, 13.09, 80.28, 5f, a.e.now())
        assertTrue(a.e.chats.liveShares().isEmpty())
        until("ended at the other side") { (json.decodeFromString(Content.serializer(), b.e.dao.message(g)!!.extra) as Place).until <= b.e.now() }
    }

    /** A live location ends for good when its message is deleted, or when the other person is blocked: not one more position goes. */
    @Test fun aLiveLocationStopsWhenDeletedOrBlocked() = runBlocking {
        val (a, b) = pair()
        val end = a.e.now() + 3_600_000
        val h = a.e.chats.sendPlace(b.id, Place(13.08, 80.27, until = end))
        a.e.chats.delete(listOf(a.e.dao.message(h)!!), everywhere = true)
        assertFalse("deleted: the share is over", a.e.chats.movePlace(h, 13.11, 80.30, 5f, end))
        val g = a.e.chats.sendPlace(b.id, Place(13.08, 80.27, until = end))
        b.has(g)
        assertTrue(a.e.chats.movePlace(g, 13.09, 80.28, 5f, end))
        until("moved") { (json.decodeFromString(Content.serializer(), b.e.dao.message(g)!!.extra) as Place).lat == 13.09 }
        a.e.chats.block(b.id, true)
        assertFalse("blocked: nothing more to them", a.e.chats.movePlace(g, 13.10, 80.29, 5f, end))
        delay(1500)
        assertEquals("the blocked side keeps the last position before the block", 13.09, (json.decodeFromString(Content.serializer(), b.e.dao.message(g)!!.extra) as Place).lat, 0.0)
    }

    /** Offline for a while: one newest position waits, not a pile; another app cannot make a live location last for ever. */
    @Test fun aLiveLocationSendsOneNewPositionAndHasAnEnd() = runBlocking {
        val (a, b) = pair()
        val end = a.e.now() + 3_600_000
        val g = a.e.chats.sendPlace(b.id, Place(13.08, 80.27, until = end))
        b.has(g)
        a.e.wanted.value = false; until("offline") { a.e.online.value == Online.OFF }
        for (i in 1..5) a.e.chats.movePlace(g, 13.0 + i / 100.0, 80.27, 5f, end)
        assertEquals("one waits", 1, a.e.tx { outboxMoves(g) }.size)
        a.e.wanted.value = true
        until("the newest arrives") { (json.decodeFromString(Content.serializer(), b.e.dao.message(g)!!.extra) as Place).lat == 13.05 }
        val t = 1_800_000_000_000L
        assertEquals(t + LONGEST_LIVE, Place(1.0, 2.0, until = t + 1000 * LONGEST_LIVE).capped(t).until)
        assertEquals("a place that is not live stays so", 0L, Place(1.0, 2.0).capped(t).until)
    }

    /** "Delete for me" can be taken back for a moment, then it is gone for good. */
    @Test fun deletingForMeCanBeUndone() = runBlocking {
        val (a, b) = pair()
        val g = a.e.chats.send(b.id, "oops")
        val m = a.e.dao.message(g)!!
        fun shown() = a.e.dao.latest(b.id, 10).any { it.message.guid == g }
        a.e.chats.delete(listOf(m), false)
        assertFalse(shown()); assertNotNull(a.e.dao.message(g))
        assertNull("not the last message any more", a.e.dao.chatListFlow().first().single { it.chat.id == b.id }.last?.takeIf { it.guid == g })
        a.e.chats.undoDelete(listOf(m))
        assertTrue(shown())
        a.e.chats.delete(listOf(m), false)
        until("gone for good", 15) { a.e.dao.message(g) == null }
    }

    /** Pins that end by themselves, polls that close, several folders, days and people to search by. */
    @Test fun pinsPollsFoldersDaysAndPeople() = runBlocking {
        val (a, b) = pair()
        val g = a.e.chats.send(b.id, "the plan")
        b.has(g)
        a.e.chats.pin(a.e.dao.message(g)!!, true, a.e.now() + 2_000)
        until("pinned there") { b.e.dao.message(g)!!.pinned > 0 && b.e.dao.message(g)!!.pinUntil > 0 }
        until("and over by itself", 15) { a.e.dao.message(g)!!.pinned == 0L && b.e.dao.message(g)!!.pinned == 0L }

        a.e.chats.sendPoll(b.id, Poll("Lunch?", listOf("Dosa", "Idli")))
        until("poll") { b.e.dao.latest(a.id, 1).single().message.kind == MessageKind.POLL }
        val poll = b.e.dao.latest(a.id, 1).single().message
        b.e.chats.vote(poll, listOf(1))
        until("vote") { a.e.dao.messageFlow(poll.guid).first()!!.ballots.any { it.who == b.id } }
        a.e.chats.closePoll(a.e.dao.message(poll.guid)!!)
        until("closed there") { b.e.chats.closed(b.e.dao.message(poll.guid)!!) }
        assertTrue(runCatching { b.e.chats.vote(poll, listOf(0)) }.isFailure)
        b.e.tx { with(b.e.chats) { say(chat(a.id)!!, Vote(poll.guid, listOf(0))) } }
        val marker = b.e.chats.send(a.id, "marker")
        a.has(marker)
        assertEquals("the answer stands", "1", a.e.dao.messageFlow(poll.guid).first()!!.ballots.single { it.who == b.id }.picks)

        val work = a.e.chats.folder("Work", listOf(b.id))
        val family = a.e.chats.folder("Family", listOf(b.id))
        assertEquals(setOf(work, family), a.e.dao.foldersOf(b.id).toSet())
        a.e.chats.folders(b.id, setOf(family))
        assertEquals(listOf(family), a.e.dao.foldersOf(b.id))
        a.e.chats.dropFolder(family)
        assertTrue(a.e.dao.foldersOf(b.id).isEmpty())

        val today = (a.e.now() + java.util.TimeZone.getDefault().getOffset(a.e.now())) / Engine.DAY
        assertTrue(today in a.e.chats.days(b.id))
        assertEquals(g, a.e.chats.firstFrom(b.id, 0))
        assertNull(a.e.chats.firstFrom(b.id, a.e.now() + Engine.DAY))

        val c = person("Player"); befriend(a, c)
        val id = a.e.chats.createGroup("Club", listOf(b.id, c.id))
        until("group") { b.e.dao.chat(id) != null }
        b.e.chats.send(id, "lunch at one")
        a.e.chats.send(id, "lunch at two")
        until("both") { c.text(id).size == 2 }
        assertEquals(listOf("lunch at one"), c.e.chats.search("lunch", id, b.id).map { it.message.body })
        assertEquals(listOf("lunch at one"), c.e.chats.search("", id, b.id).map { it.message.body })
        assertEquals(2, c.e.chats.search("lunch", id).size)
    }
}
