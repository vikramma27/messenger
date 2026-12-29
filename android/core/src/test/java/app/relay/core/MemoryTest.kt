package app.relay.core

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The journal of a list: photos, videos and words that belong to one of its things, on every phone of the chat, and there to stay. */
@RunWith(RobolectricTestRunner::class)
class MemoryTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()
    private val bytes = ByteArray(60_000) { (it * 7).toByte() }

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it }
    private suspend fun pair(): Pair<Phone, Phone> { val a = person("Host"); val b = person("Guest"); befriend(a, b); return a to b }
    private suspend fun Phone.journal(chat: String, list: String) = e.dao.memoriesFlow(chat, Memory.MARK + "$list\"").first()
    private suspend fun Phone.looks(chat: String?, list: String = "") = e.dao.memoryLooksFlow(chat, Memory.MARK + if (list.isEmpty()) "" else "$list\"").first()
    private suspend fun Phone.wish(chat: String, id: String, text: String, list: String? = null): String {
        val l = list ?: e.together.create(chat, Shared.BUCKET, "One day")
        e.chats.putItem(e.dao.list(l)!!, ListItem(id, l, text, false, 1.0, 0, this.id)); return l
    }
    private suspend fun Phone.photo(kind: Int = FileKind.IMAGE) = e.media.prepare(kind, if (kind == FileKind.VIDEO) "video/mp4" else "image/jpeg", width = 40, height = 30) { it.write(bytes) }

    @Test fun whatIsAddedStandsInTheJournalOfBoth() = runBlocking {
        val (a, b) = pair()
        val l = a.wish(b.id, "item-lake0000001", "See the lake"); val other = a.wish(b.id, "item-hill0000001", "Climb the hill")
        until("there") { b.e.dao.allItems(l).size == 1 && b.e.dao.allItems(other).size == 1 }
        val g = a.e.chats.send(b.id, "Blue as the sky", listOf(a.photo(), a.photo(FileKind.VIDEO)), memory = Memory(l, "item-lake0000001", 20_000))
        until("on the other phone, with its files") { b.journal(a.id, l).singleOrNull()?.files?.let { f -> f.size == 2 && f.all { it.state == FileState.READY } } == true }
        val there = b.journal(a.id, l).single()
        assertEquals("the same thing of the same list, and its day", Memory(l, "item-lake0000001", 20_000), there.message.memory()); assertEquals("Blue as the sky", there.message.body)
        b.e.chats.send(a.id, "We should go again", memory = Memory(l, "item-lake0000001"))
        until("the answer is in the journal") { a.journal(b.id, l).size == 2 }
        assertTrue("another list has none of it", a.journal(b.id, other).isEmpty()); assertTrue(b.looks(null, other).isEmpty())
        assertEquals("both pictures, for the strip", 2, b.looks(a.id, l).size); assertEquals("and over all lists", 2, b.looks(null).size)
        a.e.chats.edit(a.e.dao.message(g)!!, "Bluer than the sky")
        until("changed") { b.journal(a.id, l).first().message.body == "Bluer than the sky" }
        assertEquals("a changed word loses nothing of it", 20_000, b.journal(a.id, l).first().message.memory()!!.day); assertEquals(20_000, a.journal(b.id, l).first().message.memory()!!.day)
        a.e.chats.delete(listOf(a.e.dao.message(g)!!), true)
        until("taken out on both") { b.journal(a.id, l).size == 1 && a.journal(b.id, l).size == 1 && b.looks(null).isEmpty() }
    }

    /** Messages of this chat disappear after two seconds. What was put into the journal does not, on neither phone, and changes nothing about the rest. */
    @Test fun aJournalStaysWhereMessagesDisappear() = runBlocking {
        val (a, b) = pair(); val l = a.wish(b.id, "item-lake0000001", "See the lake")
        a.e.chats.setTimer(b.id, 2); until("timer") { b.e.dao.chat(a.id)!!.timer == 2 }
        val passes = a.e.chats.send(b.id, "gone soon"); val stays = a.e.chats.send(b.id, "", listOf(a.photo()), memory = Memory(l, "item-lake0000001"))
        until("both there") { b.e.dao.message(passes) != null && b.e.dao.message(stays) != null }
        assertEquals("the chat keeps its choice", 2, b.e.dao.chat(a.id)!!.timer); assertEquals(0, b.e.dao.message(stays)!!.timer)
        b.e.chats.read(a.id)
        until("the usual one went") { a.e.dao.message(passes) == null && b.e.dao.message(passes) == null }
        assertNotNull(a.e.dao.message(stays)); assertNotNull(b.e.dao.message(stays)); assertEquals(1, b.journal(a.id, l).size); assertEquals(2, a.e.dao.chat(b.id)!!.timer)
    }

    @Test fun aGroupKeepsItTogetherAndForwardingTakesOnlyThePicture() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Player"); befriend(a, b); befriend(a, c)
        val g = a.e.chats.createGroup("Travel", listOf(b.id, c.id)); until("joined") { b.e.dao.chat(g) != null && c.e.dao.chat(g) != null }
        val l = a.wish(g, "item-lake0000001", "See the lake"); until("list") { b.e.dao.allItems(l).size == 1 && c.e.dao.allItems(l).size == 1 }
        val m = b.e.chats.send(g, "", listOf(b.photo()), memory = Memory(l, "item-lake0000001"))
        until("all three") { listOf(a, b, c).all { it.journal(g, l).size == 1 } }
        a.e.chats.forward(listOf(a.e.dao.message(m)!!), listOf(c.id))
        until("passed on") { c.text(a.id).isNotEmpty() }
        assertNull("in another chat it belongs to no list", c.text(a.id).last().memory())
    }

    /** When a thing was done stays, whatever is changed about it later; undone, it is forgotten. */
    @Test fun theDayItWasDoneStays() = runBlocking {
        val (a, b) = pair(); val l = a.wish(b.id, "item-lake0000001", "See the lake"); val row = a.e.dao.list(l)!!
        fun Phone.it() = e.dao.allItems(l).single()
        until("the list is there") { b.e.dao.allItems(l).size == 1 }
        a.e.chats.putItem(row, a.it()) { x -> x.copy(done = true) }; val at = a.it().doneAt
        assertTrue(at > 0); until("there too") { b.it().doneAt == at }
        Thread.sleep(5); b.e.chats.putItem(b.e.dao.list(l)!!, b.it()) { x -> x.copy(text = "See the large lake") }
        until("new words") { a.it().text == "See the large lake" }; assertEquals("the same day", at, a.it().doneAt); assertEquals(at, b.it().doneAt)
        a.e.chats.putItem(row, a.it()) { x -> x.copy(done = false) }; until("open again") { !b.it().done }; assertEquals(0, a.it().doneAt); assertEquals(0, b.it().doneAt)
    }

    /** What another phone may write there, and what it may not; and how an app without a journal is met. */
    @Test fun namesAndDaysAreLookedAt() {
        val now = 1_800_000_000_000
        assertNull(Memory("a\"b", "item").safe(now)); assertNull(Memory("", "item").safe(now)); assertNull(Memory("list", "x".repeat(65)).safe(now))
        assertEquals(0, Memory("list", "item", 99_999).safe(now)!!.day); assertEquals(0, Memory("list", "item", -3).safe(now)!!.day); assertEquals(20_000, Memory("list", "item", 20_000).safe(now)!!.day)
        fun extra(x: Extra) = json.encodeToString(Extra.serializer(), x)
        fun m(extra: String, kind: Int = MessageKind.TEXT) = Message(guid = "g", chat = "c", sender = "s", mine = false, at = 1, kind = kind, body = "", extra = extra)
        assertTrue("the mark is how it begins, or no journal finds anything", extra(Extra(memory = Memory("list", "item"))).contains(Memory.MARK + "list\""))
        assertEquals(Memory("list", "item"), m(extra(Extra(memory = Memory("list", "item")))).memory())
        assertNull(m("").memory()); assertNull("another kind", m(extra(Extra(memory = Memory("list", "item"))), MessageKind.CARD).memory()); assertNull("broken", m(Memory.MARK).memory())
        val words = Memory.MARK + "list\",\"item\":\"item\"}"
        assertTrue("written as words it is no mark", !extra(Extra(link = LinkCard("https://example.org", words))).contains(Memory.MARK))
        val old = json.decodeFromString(Content.serializer(), """{"t":"${json.encodeToString(Content.serializer(), ListEntry("l", "i", "Lake", true, 1.0, 5)).substringAfter("\"t\":\"").substringBefore('"')}","list":"l","item":"i","text":"Lake","done":true,"order":1.0,"at":5}""") as ListEntry
        assertEquals("an older app says no day", 0, old.doneAt)
    }

    /** Space is made of what lies in the cloud; the pictures of a journal are what one wants to find again without a line. */
    @Test fun makingRoomLeavesTheJournal() = runBlocking {
        val a = person("Host"); val l = a.wish(a.id, "item-lake0000001", "See the lake")
        val kept = a.e.chats.send(a.id, "", listOf(a.photo(FileKind.VIDEO)), memory = Memory(l, "item-lake0000001")); val usual = a.e.chats.send(a.id, "", listOf(a.photo(FileKind.VIDEO)))
        until("gone out") { a.e.dao.outboxFlow().first() == 0 }
        val may = a.e.dao.leaving(listOf(FileKind.VIDEO), Long.MAX_VALUE, true).map { it.file.message }
        assertTrue("the case this is about", usual in may); assertTrue("the journal stays", kept !in may)
    }
}
