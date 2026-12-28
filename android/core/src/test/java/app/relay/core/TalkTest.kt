package app.relay.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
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

/** Phones talking through the real server, with the real encryption. */
@RunWith(RobolectricTestRunner::class)
class TalkTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it }
    private suspend fun pair(): Pair<Phone, Phone> { val a = person("Host"); val b = person("Guest"); befriend(a, b); return a to b }
    private fun Phone.state(guid: String) = e.dao.message(guid)?.state

    /** Many people meet at the same time: no first message may get lost, however the steps of both sides fall together. */
    @Test fun manyPeopleMeetAtOnce() = runBlocking {
        val rounds = (System.getenv("MEET_ROUNDS") ?: "2").toInt()
        repeat(rounds) { r ->
            val all = (1..4).map { i -> async(Dispatchers.IO) { relay.join("Host", "host_${r}_$i") to relay.join("Guest", "guest_${r}_$i") } }.awaitAll()
            all.forEach { phones += it.first; phones += it.second }
            all.map { (a, b) -> async(Dispatchers.IO) {
                try { befriend(a, b) } catch (x: IllegalStateException) {
                    fun Phone.tale(other: String) = "$name online ${e.online.value} bond ${runBlocking { e.dao.contact(other)?.bond }} waiting ${runBlocking { e.dao.outboxFlow().first() }}"
                    throw AssertionError("round $r: ${a.tale(b.id)}\n${b.tale(a.id)}", x)
                }
            } }.awaitAll()
            all.forEach { it.first.close(); it.second.close() }; phones.clear()
        }
    }

    @Test fun aMovedClockDoesNotMoveMessages() = runBlocking {
        val (a, b) = pair()
        val true0 = b.e.now()
        a.moved = 7_200_000
        a.e.clockMoved()
        assertTrue("the common time stays", kotlin.math.abs(a.e.now() - b.e.now()) < 2_000)
        a.e.clockMoved() // Android may tell it twice
        val g = a.e.chats.send(b.id, "sent with a wrong clock")
        until("delivered") { a.state(g) == SendState.DELIVERED }
        assertTrue(b.text(a.id).single().at - true0 in 0..60_000)
    }

    @Test fun messagesArriveAndAreReadEditedAndDeleted() = runBlocking {
        val (a, b) = pair()
        val g = a.e.chats.send(b.id, "hello வணக்கம்")
        until("delivered") { a.state(g) == SendState.DELIVERED }
        val m = b.text(a.id).single()
        assertEquals("hello வணக்கம்", m.body)
        assertFalse(m.read)
        assertEquals(1, b.e.dao.chat(a.id)!!.unread)
        until("both phones sort by the server's clock") { a.e.dao.message(g)!!.at == m.at }

        b.e.chats.read(a.id)
        until("read") { a.state(g) == SendState.READ }
        assertEquals(0, b.e.dao.chat(a.id)!!.unread)

        b.e.chats.react(m, "👍")
        until("reaction") { a.e.dao.messageFlow(g).first()!!.reactions.singleOrNull()?.emoji == "👍" }
        b.e.chats.react(m, null)
        until("reaction gone") { a.e.dao.messageFlow(g).first()!!.reactions.isEmpty() }

        b.e.chats.pin(m, true)
        until("pinned") { a.e.dao.pinnedFlow(b.id).first().singleOrNull()?.guid == g }
        b.e.chats.pin(m, false)
        until("not pinned") { a.e.dao.pinnedFlow(b.id).first().isEmpty() }

        val r = b.e.chats.send(a.id, "reply", reply = m)
        until("reply") { a.e.dao.message(r) != null }
        assertEquals(g, json.decodeFromString(Quote.serializer(), a.e.dao.message(r)!!.reply).id)

        a.e.chats.edit(a.e.dao.message(g)!!, "changed")
        until("edit") { b.e.dao.message(g)!!.body == "changed" }
        assertTrue(b.e.dao.message(g)!!.edited > 0)
        assertEquals(listOf("hello வணக்கம்"), b.e.dao.oldTextFlow(g).first().map { it.body })

        b.e.chats.delete(listOf(b.e.dao.message(g)!!), everywhere = true) // not theirs: only disappears here
        until("gone here") { b.e.dao.message(g) == null }
        delay(300)
        assertFalse(a.e.dao.message(g)!!.deleted)
        b.e.chats.delete(listOf(b.e.dao.message(r)!!), everywhere = true)
        until("deleted there") { a.e.dao.message(r)!!.deleted && a.e.dao.message(r)!!.body.isEmpty() }
    }

    @Test fun aRequestMustBeAcceptedBeforeAnybodyCanWrite() = runBlocking {
        val a = person("Host"); val b = person("Guest")
        a.e.chats.ask(b.id, "Guest", note = "from the club")
        until("asked") { b.e.dao.contact(a.id)?.bond == Bond.ASKING }
        assertEquals("from the club", b.e.dao.contact(a.id)!!.hello)
        assertTrue(runCatching { a.e.chats.send(b.id, "too early") }.isFailure)
        b.e.chats.answer(a.id, true)
        until("friends") { a.e.dao.contact(b.id)?.bond == Bond.FRIEND }
        a.e.chats.send(b.id, "now")
        until("arrives") { b.text(a.id).size == 1 }

        b.e.chats.block(a.id, true)
        a.e.chats.send(b.id, "unheard")
        delay(1_000)
        assertEquals(1, b.text(a.id).size)
    }

    @Test fun aWrongKeyInAFriendCodeIsRefused() = runBlocking {
        val a = person("Host"); val b = person("Guest")
        val x = runCatching { a.e.chats.ask(b.id, key = Crypto.fingerprint(randomBytes(33))) }.exceptionOrNull()
        assertEquals("wrong_key", x?.message)
        assertNull(b.e.dao.contact(a.id))
    }

    /** The clock was set from an answer that took two seconds. */
    @Test fun whatIsWrittenNextStandsBelow() = runBlocking {
        val (a, b) = pair()
        a.e.setServerTime(a.e.now() - 2_000)
        val one = a.e.chats.send(b.id, "one")
        until("sent") { a.state(one)!! >= SendState.SENT }
        a.e.chats.send(b.id, "two")
        assertEquals(listOf("one", "two"), a.text(b.id).map { it.body })
        b.e.chats.send(a.id, "three")
        a.e.setServerTime(a.e.now() - 2_000)
        until("three") { a.text(b.id).any { it.body == "three" } }
        a.e.chats.send(b.id, "four")
        assertEquals("four", a.text(b.id).last().body)
    }

    @Test fun nothingIsLostWithoutNetworkOrServer() = runBlocking {
        val (a, b) = pair()
        b.e.wanted.value = false
        until("offline") { b.e.online.value == Online.OFF }
        val first = (1..5).map { a.e.chats.send(b.id, "m$it") }
        until("accepted") { first.all { a.state(it) == SendState.SENT } }

        relay.down()
        until("noticed") { a.e.online.value != Online.ON }
        (6..8).forEach { a.e.chats.send(b.id, "m$it") }
        assertEquals(SendState.WAITING, a.text(b.id).last().state)
        a.down(); a.up() // the queue survives the app being closed

        relay.up()
        a.e.kick()
        b.e.wanted.value = true
        until("all there", 40) { b.text(a.id).size == 8 }
        assertEquals((1..8).map { "m$it" }, b.text(a.id).map { it.body })
        until("delivered") { a.text(b.id).all { it.state == SendState.DELIVERED } }
    }

    @Test fun phonesThatLostStepRecoverByThemselves() = runBlocking {
        val (a, b) = pair()
        a.e.chats.send(b.id, "one")
        until("one") { b.text(a.id).size == 1 }
        until("quiet") { a.e.dao.outboxFlow().first() == 0 && b.e.dao.outboxFlow().first() == 0 }
        b.e.tx { dropAllSessions() } // as after a damaged database
        val g = a.e.chats.send(b.id, "two")
        until("recovered") { b.text(a.id).map { it.body } == listOf("one", "two") }
        assertEquals(MessageKind.TEXT, b.e.dao.message(g)!!.kind)
        b.e.chats.send(a.id, "three")
        until("other way") { a.text(b.id).any { it.body == "three" } }
        a.e.chats.send(b.id, "four")
        until("still fine") { b.text(a.id).any { it.body == "four" } }
    }

    @Test fun aChangedKeyOfAVerifiedPersonHoldsMessagesBack() = runBlocking {
        val (a, b) = pair()
        a.e.tx { put(contact(b.id)!!.copy(verified = true)) }
        // The server hands out another key for the same account: simulated by a different remembered one.
        until("quiet") { a.e.dao.outboxFlow().first() == 0 }
        a.e.tx { put(IdentityRow(b.id, org.signal.libsignal.protocol.IdentityKeyPair.generate().publicKey.serialize())); dropSessions(b.id); devices(b.id).forEach { dropDevice(b.id, it.device) } }
        val g = a.e.chats.send(b.id, "secret")
        until("held") { a.state(g) == SendState.FAILED }
        assertFalse(a.e.dao.contact(b.id)!!.verified)
        delay(500)
        assertTrue(b.text(a.id).isEmpty())
        a.e.acceptIdentity(b.id, verified = false)
        until("released") { b.text(a.id).singleOrNull()?.body == "secret" }
        until("state") { a.state(g)!! >= SendState.SENT && a.state(g) != SendState.FAILED }
    }

    @Test fun groups() = runBlocking {
        val (a, b) = pair()
        val c = person("Player"); befriend(a, c)
        val id = a.e.chats.createGroup("Family group", listOf(b.id, c.id))
        until("group") { b.e.dao.chat(id)?.title == "Family group" && c.e.dao.chat(id) != null }
        // b and c do not know each other and can still talk here.
        val g = b.e.chats.send(id, "hi all", mentions = listOf(Mention(c.id, 0, 2)))
        until("everybody") { a.text(id).size == 1 && c.text(id).size == 1 }
        assertEquals(1, c.e.dao.chat(id)!!.mentions)
        until("delivered to all") { b.state(g) == SendState.DELIVERED }
        a.e.chats.read(id)
        delay(500)
        assertEquals("not read by all yet", SendState.DELIVERED, b.state(g))
        c.e.chats.read(id)
        until("read by all") { b.state(g) == SendState.READ }

        assertTrue("only admins", runCatching { b.e.chats.editGroup(id, "Mine now", "") }.isFailure)
        a.e.chats.editGroup(id, "Weekend group", "plans")
        until("renamed") { b.e.dao.chat(id)!!.title == "Weekend group" && c.e.dao.chat(id)!!.about == "plans" }

        a.e.chats.removePerson(id, c.id)
        until("removed") { c.e.dao.chat(id)!!.left && c.id !in b.e.dao.members(id) }
        assertTrue(runCatching { c.e.chats.send(id, "still here?") }.isFailure)
        b.e.chats.send(id, "just us")
        until("two") { a.text(id).size == 2 }
        delay(300)
        assertEquals(1, c.text(id).size)

        a.e.chats.leave(id)
        until("new admin") { b.e.dao.member(id, b.id)?.admin == true && a.id !in b.e.dao.members(id) }
    }

    @Test fun attachmentsKeepEveryByte() = runBlocking {
        val (a, b) = pair()
        val bytes = randomBytes(3_000_000)
        val f = a.e.media.prepare(FileKind.FILE, "application/pdf", "plan.pdf") { it.write(bytes) }
        val once = a.e.media.prepare(FileKind.IMAGE, "image/jpeg", once = true) { it.write(bytes, 0, 1000) }
        val g = a.e.chats.send(b.id, "", listOf(f))
        val h = a.e.chats.send(b.id, "look once", listOf(once))
        until("downloaded", 40) { b.e.dao.files(g).singleOrNull()?.state == FileState.READY }
        assertArrayEquals(bytes, b.e.media.open(b.e.dao.files(g).single()).use { it.readBytes() })
        assertEquals("plan.pdf", b.e.dao.files(g).single().name)

        until("second message") { b.e.dao.files(h).size == 1 }
        val o = b.e.dao.files(h).single()
        assertEquals("not fetched before it is opened", FileState.REMOTE, o.state)
        assertEquals(FileState.READY, b.e.media.fetch(o.id))
        assertEquals(1000, b.e.media.open(b.e.dao.file(o.id)!!).use { it.readBytes() }.size)
        b.e.media.burn(b.e.dao.file(o.id)!!)
        assertEquals("", b.e.dao.file(o.id)!!.key)

        val again = b.e.dao.message(g)!!
        val c = person("Player"); befriend(b, c)
        b.e.chats.forward(listOf(again), listOf(c.id))
        until("forwarded", 40) { c.text(b.id).singleOrNull()?.let { m -> c.e.dao.files(m.guid).singleOrNull()?.state == FileState.READY && m.forwarded == 1 } == true }
    }

    @Test fun messagesDisappear() = runBlocking {
        val (a, b) = pair()
        a.e.chats.setTimer(b.id, 2)
        until("timer") { b.e.dao.chat(a.id)!!.timer == 2 }
        val g = a.e.chats.send(b.id, "soon gone")
        until("arrives") { b.e.dao.message(g) != null }
        until("gone at the sender") { a.e.dao.message(g) == null }
        assertNotNull("not before it is read", b.e.dao.message(g))
        b.e.chats.read(a.id)
        until("gone at the reader") { b.e.dao.message(g) == null }

        // The receipt of a fast phone overtakes the server's answer.
        a.e.tx {
            add(Message(guid = "overtaken", chat = b.id, sender = a.id, mine = true, at = 1, body = "gone too", state = SendState.DELIVERED, timer = 1))
            val t = a.e.now()
            sentAt("overtaken", t, first = true)
            assertEquals(SendState.DELIVERED, message("overtaken")!!.state)
            assertEquals("the server's clock counts", t, message("overtaken")!!.at)
            sentAt("overtaken", t + 5, first = false)
            assertEquals("a repeated sending moves nothing", t, message("overtaken")!!.at)
        }
        a.e.upkeep()
        until("gone although it was overtaken") { a.e.dao.message("overtaken") == null }
    }

    /** The other phone can have a message before the own one hears that it was sent. Taking it back in that moment must reach the other phone. */
    @Test fun takenBackWhileItIsBeingSent() = runBlocking {
        val (a, b) = pair()
        repeat(40) { i ->
            val g = a.e.chats.send(b.id, "Number $i")
            until("number $i") { b.e.dao.message(g) != null }
            a.e.chats.delete(listOf(a.e.dao.message(g)!!), everywhere = true)
        }
        until("all taken back") { b.text(a.id).none { it.body.startsWith("Number") && !it.deleted } }
    }

    @Test fun pollsListsPlacesAndStatus() = runBlocking {
        val (a, b) = pair()
        a.e.chats.sendPoll(b.id, Poll("Lunch?", listOf("Dosa", "Idli")))
        until("poll") { b.e.dao.latest(a.id, 1).single().message.kind == MessageKind.POLL }
        b.e.chats.vote(b.e.dao.latest(a.id, 1).single().message, listOf(1))
        until("vote") { a.e.dao.latest(b.id, 1).single().ballots.singleOrNull()?.picks == "1" }
        b.e.chats.vote(b.e.dao.latest(a.id, 1).single().message, listOf(0, 7, 1)) // no screen does this, but another app could
        until("one choice only") { a.e.dao.latest(b.id, 1).single().ballots.singleOrNull()?.picks == "0" }

        val l = a.e.chats.createList(b.id, "Shopping")
        until("list") { b.e.dao.list(l) != null }
        b.e.chats.putItem(b.e.dao.list(l)!!, ListItem("item-000000000001", l, "Milk", false, 1.0, 0, b.id))
        until("item") { a.e.dao.itemsFlow(l).first().singleOrNull()?.text == "Milk" }
        a.e.chats.putItem(a.e.dao.list(l)!!, a.e.dao.itemsFlow(l).first().single().copy(done = true))
        until("done") { b.e.dao.itemsFlow(l).first().single().done }

        val p = a.e.chats.sendPlace(b.id, Place(13.0, 80.2, 10f, "Beach", a.e.now() + 60_000))
        until("place") { b.e.dao.message(p) != null }
        a.e.chats.movePlace(p, 13.1, 80.3, 5f, a.e.now() + 60_000)
        until("moved") { (json.decodeFromString(Content.serializer(), b.e.dao.message(p)!!.extra) as Place).lat == 13.1 }

        a.e.chats.postStory("Good morning", 0, null, 24, emptySet())
        until("status") { b.e.dao.storiesFlow(a.id, b.e.now()).first().size == 1 }
        val s = b.e.dao.storiesFlow(a.id, b.e.now()).first().single()
        b.e.chats.seenStory(s)
        until("seen") { a.e.dao.viewersFlow(s.guid).first().size == 1 }
        a.e.chats.deleteStory(a.e.dao.story(s.guid)!!)
        until("status gone") { b.e.dao.story(s.guid) == null }

        // Whom I blocked has no status any more on my phone, also not among the muted ones.
        a.e.chats.postStory("Evening", 0, null, 24, emptySet())
        until("status again") { b.e.dao.storyGroupsFlow(b.e.now()).first().any { it.contact.id == a.id } }
        b.e.chats.block(a.id, true)
        assertTrue(b.e.dao.storyGroupsFlow(b.e.now()).first().none { it.contact.id == a.id })
        assertTrue(b.e.dao.storyGroupsAllFlow(b.e.now()).first().none { it.contact.id == a.id })
    }

    @Test fun messagesWaitForTheirTime() = runBlocking<Unit> {
        val (a, b) = pair()
        val pic = a.e.media.prepare(FileKind.IMAGE, "image/jpeg") { it.write(ByteArray(3000) { 5 }) }
        val soon = a.e.chats.schedule(b.id, a.e.now() + 2_500, "Happy birthday", listOf(pic))
        val moved = a.e.chats.schedule(b.id, a.e.now() + 3_600_000, "An hour later")
        val gone = a.e.chats.schedule(b.id, a.e.now() + 2_000, "Never")
        a.e.chats.cancelLater(gone)
        assertEquals("nothing goes out early", 0, b.text(a.id).size)
        assertEquals(listOf(soon, moved), a.e.dao.laterFlow(b.id).first().map { it.later.guid })
        assertEquals("the picture waits with it", 1, a.e.dao.laterFlow(b.id).first()[0].files.size)
        until("sent in time") { b.text(a.id).map { it.body } == listOf("Happy birthday") }
        until("with its picture") { b.e.dao.latest(a.id, 1).single().files.singleOrNull()?.state == FileState.READY }
        a.e.chats.rewriteLater(moved, "Now after all")
        a.e.chats.sendLaterNow(moved)
        until("sent at once") { b.text(a.id).map { it.body } == listOf("Happy birthday", "Now after all") }
        assertEquals(0, a.e.dao.laterFlow(null).first().size)

        // The time passes while the phone is off: up to twelve hours late it still goes, after that the person decides.
        a.e.chats.schedule(b.id, a.e.now() + 1_000, "A little late")
        val old = a.e.chats.schedule(b.id, a.e.now() + 1_000_000, "Too late")
        a.e.tx { put(later(old)!!.copy(at = a.e.now() - 13 * Engine.HOUR)) }
        a.down()
        Thread.sleep(1_500)
        a.up()
        until("late one arrives") { b.text(a.id).last().body == "A little late" }
        until("very late one is held") { a.e.dao.later(old)?.failed == "late" }
        a.e.chats.cancelLater(old)

        val lost = a.e.chats.schedule(b.id, a.e.now() + 900_000, "To nobody")
        a.e.chats.remove(b.id)
        until("no longer connected") { a.e.dao.contact(b.id)?.bond != Bond.FRIEND }
        a.e.dao.later(lost)?.let { l ->
            a.e.tx { put(l.copy(at = a.e.now() - 1)) }
            a.e.upkeep()
            until("reason is kept") { a.e.dao.later(lost)?.failed == "not_connected" }
        }
    }

    @Test fun cardsAndMeetings() = runBlocking {
        val (a, b) = pair()
        a.e.chats.sendCard(b.id, PersonCard("Plumber", listOf("+91 00000 00000")))
        a.e.chats.sendCard(b.id, a.e.chats.cardOf(b.id))
        until("cards") { b.e.dao.latest(a.id, 5).count { it.message.kind == MessageKind.CARD } == 2 }
        val person = (json.decodeFromString(Content.serializer(), b.e.dao.latest(a.id, 1).single().message.extra) as PersonCard).person!!
        assertEquals(b.id, person.id)
        val at = a.e.now() + 86_400_000
        val m = a.e.chats.sendMeet(b.id, Meet("Dinner", at, where = "At the station"))
        until("meeting") { b.e.dao.message(m)?.kind == MessageKind.MEET }
        b.e.chats.vote(b.e.dao.message(m)!!, listOf(1))
        until("answer") { a.e.dao.latest(b.id, 1).single().ballots.associate { it.who to it.picks } == mapOf(a.id to "0", b.id to "1") }
        b.e.chats.changeMeet(b.e.dao.message(m)!!, Meet("Not yours to move", at))
        a.e.chats.changeMeet(a.e.dao.message(m)!!, Meet("Dinner", at + 3_600_000))
        until("moved, and old answers are void") { b.e.dao.latest(a.id, 3).first { it.message.guid == m }.let { it.message.body == "Dinner" && it.ballots.size == 1 } }
        a.e.chats.changeMeet(a.e.dao.message(m)!!, Meet("Dinner", at + 3_600_000, off = true))
        until("called off") { (json.decodeFromString(Content.serializer(), b.e.dao.message(m)!!.extra) as Meet).off }
    }

    /** The card of an event changes where it stands, somewhere above: whoever means to come has to be told that it is off. */
    @Test fun anEventThatMovesOrIsCalledOffIsNews() = runBlocking {
        val (a, b) = pair()
        val at = a.e.now() + 86_400_000
        val m = a.e.chats.sendMeet(b.id, Meet("Dinner", at))
        until("the event") { b.e.dao.message(m) != null }
        b.e.chats.read(a.id)
        fun Phone.news(chat: String) = e.dao.latest(chat, 10).filter { it.message.kind == MessageKind.NOTICE }.map { json.decodeFromString(Notice.serializer(), it.message.extra) }.filter { it.what.startsWith("meet") }
        a.e.chats.changeMeet(a.e.dao.message(m)!!, Meet("Dinner", at, note = "Bring bread"))
        a.e.chats.changeMeet(a.e.dao.message(m)!!, Meet("Dinner", at + 3_600_000, note = "Bring bread"))
        until("told that it moved") { b.news(a.id).isNotEmpty() }
        assertEquals("a note alone is no news", listOf("meetMoved"), b.news(a.id).map { it.what })
        assertEquals("it counts like a message", 1, b.e.dao.chat(a.id)!!.unread)
        b.e.chats.read(a.id)
        assertEquals(0, b.e.dao.chat(a.id)!!.unread)
        a.e.chats.changeMeet(a.e.dao.message(m)!!, Meet("Dinner", at + 3_600_000, off = true))
        until("told that it is off") { b.e.dao.chat(a.id)!!.unread == 1 }
        assertEquals(Notice("meetOff", listOf(a.id), "$m Dinner"), b.news(a.id).first())
        assertEquals("who changed it sees the line, too", 2, a.news(b.id).size)
        assertEquals(0, a.e.dao.chat(b.id)!!.unread)
        assertEquals("a sleeping phone is woken for it", Wake.YES, Wake.of(MeetMove(m, Meet("Dinner", at))))
    }

    @Test fun searchFindsTamilAndEnglish() = runBlocking {
        val (a, b) = pair()
        a.e.chats.send(b.id, "மதிய உணவு எங்கே?")
        a.e.chats.send(b.id, "Lunch at Marina beach")
        assertEquals(1, a.e.chats.search("உணவு").size)
        assertEquals("beginning of a word", 1, a.e.chats.search("mari").size)
        assertEquals(1, a.e.chats.search("beach lunch", b.id).size)
        assertEquals("a quote is text, not a command", 0, a.e.chats.search("\"NOT OR").size)
    }

    @Test fun profileAndPicture() = runBlocking {
        val (a, b) = pair()
        val pic = a.e.media.prepare(FileKind.IMAGE, "image/jpeg") { it.write(ByteArray(5000) { 7 }) }
        a.e.account.setProfile("Host at home", "busy", pic)
        until("picture", 40) { b.e.dao.contact(a.id)!!.avatar != null }
        assertEquals("Host at home", b.e.dao.contact(a.id)!!.name)
        assertEquals(5000, b.e.media.open(b.e.dao.contact(a.id)!!.avatar!!).use { it.readBytes() }.size)
        a.e.account.setProfile("Host at home", "busy", dropPicture = true)
        until("picture gone") { b.e.dao.contact(a.id)!!.avatar == null }
    }

    @Test fun typingAndPresence() = runBlocking {
        val (a, b) = pair()
        b.e.open.value = a.id; b.e.look(true)
        a.e.chats.hereIAm(listOf(b.id))
        until("answers") { a.e.live.value[b.id]?.online == true && b.e.live.value[a.id]?.online == true }
        a.e.chats.typing(b.id, true)
        until("typing") { (b.e.live.value[a.id]?.typingUntil ?: 0) > b.e.now() }
        a.e.chats.send(b.id, "x")
        until("no longer") { b.e.live.value[a.id]?.typingUntil == 0L }
    }

    @Test fun goneMeansGone() = runBlocking {
        val (a, b) = pair()
        b.e.open.value = a.id; b.e.look(true)
        a.e.chats.hereIAm(listOf(b.id))
        until("both there") { b.e.live.value[a.id]?.online == true }
        a.e.chats.hereIAm(listOf(b.id), online = false) // the app left the screen
        until("gone at once") { b.e.live.value[a.id]?.online == false }
        // A phone that dies says nothing: "online" runs out by itself.
        b.e.presenceLimit = 1_500
        a.e.chats.hereIAm(listOf(b.id))
        until("there again") { b.e.live.value[a.id]?.online == true }
        a.e.wanted.value = false
        until("runs out without a word", 40) { b.e.live.value[a.id]?.online == false }
    }

    /**
     * A break in the connection wipes what a phone knows of the others, and what is said before the new one stands is lost. Both must see
     * each other again within seconds, or neither "online" nor "typing" shows for a minute after every change of network.
     */
    @Test fun aNewConnectionFindsBothThereAgain() = runBlocking {
        val (a, b) = pair()
        b.e.open.value = a.id; b.e.look(true)
        a.e.chats.hereIAm(listOf(b.id))
        until("both there") { a.e.live.value[b.id]?.online == true && b.e.live.value[a.id]?.online == true }
        a.e.wanted.value = false
        until("the connection is gone") { a.e.online.value == Online.OFF && a.e.live.value.isEmpty() }
        a.e.chats.hereIAm(listOf(b.id)) // the person comes back: said before the connection stands
        a.e.wanted.value = true
        until("the other is seen again", 12) { a.e.live.value[b.id]?.online == true }
        a.e.chats.typed(b.id)
        until("and typing arrives") { (b.e.live.value[a.id]?.typingUntil ?: 0) > b.e.now() }
        // Who left the screen stays away, also when a connection comes and goes behind it.
        a.e.chats.hereIAm(listOf(b.id), online = false)
        until("gone") { b.e.live.value[a.id]?.online == false }
        a.e.wanted.value = false
        until("gone too") { a.e.online.value == Online.OFF }
        a.e.wanted.value = true
        until("connected") { a.e.online.value == Online.ON }
        delay(2_500)
        assertEquals("nobody is said to be there", false, b.e.live.value[a.id]?.online)
    }

    private suspend fun quiet(p: Phone) = until("nothing waits") { p.e.dao.outboxFlow().first() == 0 }

    @Test fun aRefusedMessageSaysWhyAndTryAgainSendsIt() = runBlocking {
        val (a, b) = pair()
        quiet(a)
        var refuse = 1
        a.e.beforeSend = { if (refuse > 0) { refuse--; throw Refused(413, "too_large") } }
        val g = a.e.chats.send(b.id, "refused once")
        until("not sent") { a.state(g) == SendState.FAILED }
        assertEquals(Engine.WHY_LARGE, a.e.chats.why(g).first())
        delay(1_500)
        assertEquals("it does not go by itself", SendState.FAILED, a.state(g))
        a.e.chats.retry(g)
        until("try again really sends it") { a.state(g) == SendState.DELIVERED }
        assertEquals("refused once", b.text(a.id).single().body)
        assertNull("the reason goes with it", a.e.chats.why(g).first())

        // Over the limit of the free service it waits, and says so, then goes by itself.
        quiet(a)
        refuse = 1
        a.e.beforeSend = { if (refuse > 0) { refuse--; throw Refused(507, "quota_exceeded") } }
        val w = a.e.chats.send(b.id, "waits a little")
        until("waits with the reason") { a.e.chats.why(w).first() == Engine.WHY_LIMIT }
        assertEquals(SendState.WAITING, a.state(w))
        until("goes by itself", 30) { a.state(w) == SendState.DELIVERED }
        assertNull(a.e.chats.why(w).first())

        // Deleted instead: nothing of it stays behind.
        quiet(a)
        a.e.beforeSend = { throw Refused(400, "bad_request") }
        val d = a.e.chats.send(b.id, "never")
        until("not sent") { a.state(d) == SendState.FAILED }
        assertEquals(Engine.WHY_REFUSED, a.e.chats.why(d).first())
        a.e.chats.delete(listOf(a.e.dao.message(d)!!), everywhere = false)
        until("gone") { a.e.dao.message(d) == null && a.e.dao.outboxFlow().first() == 0 }
        assertNull(a.e.chats.why(d).first())
    }

    /** A photo at a limit of the free service waits, says so and goes by itself, as a text does; one that is refused for its size does not. */
    @Test fun aPhotoOverTheLimitWaitsAndGoesByItself() = runBlocking {
        val (a, b) = pair()
        quiet(a)
        a.e.media.pause = 1_000
        suspend fun photo() = a.e.media.prepare(FileKind.IMAGE, "image/jpeg") { it.write(ByteArray(5_000) { 7 }) }
        for (x in listOf(Refused(429, "rate_limited"), Refused(507, "quota_exceeded"))) {
            var refuse = 1
            a.e.media.beforeUpload = { if (refuse > 0) { refuse--; throw x } }
            val g = a.e.chats.send(b.id, "", listOf(photo()))
            until("waits with the reason") { a.e.chats.why(g).first() == Engine.WHY_LIMIT }
            assertEquals(SendState.WAITING, a.state(g))
            val t = a.e.chats.send(b.id, "a text goes meanwhile")
            until("the text is not held up") { a.state(t) == SendState.DELIVERED }
            until("goes by itself", 40) { a.state(g) == SendState.DELIVERED }
            assertNull(a.e.chats.why(g).first())
        }
        a.e.media.beforeUpload = { throw Refused(413, "too_large") }
        val big = a.e.chats.send(b.id, "", listOf(photo()))
        until("not sent") { a.state(big) == SendState.FAILED }
        assertEquals(Engine.WHY_LARGE, a.e.chats.why(big).first())
        a.e.media.beforeUpload = {}
        a.e.chats.retry(big)
        until("try again sends it") { a.state(big) == SendState.DELIVERED }
    }

    /** The service is busy, or has a fault: the message waits and goes by itself. A sign-in that ran out is renewed without a word. */
    @Test fun aBusyServiceIsAskedAgainAndAnOldSignInIsRenewed() = runBlocking {
        val (a, b) = pair()
        quiet(a)
        for (x in listOf(Refused(429, "rate_limited"), Refused(500, "internal"))) {
            var refuse = 1
            a.e.beforeSend = { if (refuse > 0) { refuse--; throw x } }
            val g = a.e.chats.send(b.id, "waits for ${x.status}")
            until("goes by itself after ${x.status}", 30) { a.state(g) == SendState.DELIVERED }
            assertEquals(0, refuse)
        }
        a.e.net().token = "${a.id}.1.of-yesterday"
        assertEquals(1, a.e.net().devices().devices.size)
        assertTrue(a.e.net().token != "${a.id}.1.of-yesterday")
    }

    /** The service speaks a newer language than this app: said as that, and nothing is opened. */
    @Test fun aServiceThatIsNewerThanTheAppSaysSo() = runBlocking {
        val r = Relay(vars = mapOf("PROTOCOL" to "2"))
        try {
            val p = Phone("Guest phone")
            try {
                val x = runCatching { p.e.account.join(r.door(), "guest_one", "Guest") }.exceptionOrNull()
                assertEquals("old_app", (x as Refused).code)
                assertNull(p.e.me.value); assertEquals(0, r.count("accounts"))
            } finally { p.close() }
        } finally { r.close() }
    }

    @Test fun aMessageToAnAccountThatNoLongerExistsFails() = runBlocking {
        val (a, b) = pair()
        b.e.net().deleteAccount() // without a word to anybody, as when the service loses it
        val g = a.e.chats.send(b.id, "anybody there?")
        until("not sent") { a.state(g) == SendState.FAILED }
        assertEquals(Engine.WHY_GONE, a.e.chats.why(g).first())
        assertEquals("nothing more can be written", Bond.STRANGER, a.e.dao.contact(b.id)!!.bond)
        assertTrue("the chat says so", a.e.dao.latest(b.id, 20).any { it.message.kind == MessageKind.NOTICE && "\"gone\"" in it.message.extra })
    }

    @Test fun notDeliveredInThirtyDays() = runBlocking {
        val (a, b) = pair()
        b.e.wanted.value = false
        until("away") { b.e.online.value == Online.OFF }
        val g = a.e.chats.send(b.id, "are you there?")
        a.e.chats.sendPoll(b.id, Poll("Lunch?", listOf("Dosa", "Idli"))); a.e.chats.sendPlace(b.id, Place(12.9, 77.6, label = "The gate"))
        val more = a.e.dao.latest(b.id, 10).map { it.message }.filter { it.kind == MessageKind.POLL || it.kind == MessageKind.PLACE }.map { it.guid }
        assertEquals(2, more.size)
        until("sent") { (more + g).all { a.state(it) == SendState.SENT } }
        a.moved = Engine.UNDELIVERED + Engine.DAY // a month goes by
        a.e.upkeep()
        until("not delivered") { a.state(g) == SendState.FAILED }
        until("the poll and the place neither") { more.all { a.state(it) == SendState.FAILED } }
        assertEquals(Engine.WHY_UNDELIVERED, a.e.chats.why(g).first())
        a.moved = 0
        a.e.chats.retry(g)
        b.e.wanted.value = true
        until("send again reaches the phone") { a.state(g) == SendState.DELIVERED }
        assertEquals(1, b.text(a.id).count { it.body == "are you there?" })
    }

    /** A message can be changed for a day. Later the app says why not, and a change that another app sends all the same is left aside. */
    @Test fun aMessageCanBeChangedForADayOnly() = runBlocking {
        val (a, b) = pair()
        val g = a.e.chats.send(b.id, "first")
        until("there") { b.text(a.id).any { it.body == "first" } }
        a.moved = Chats.EDIT_TIME - 60_000
        a.e.chats.edit(a.e.dao.message(g)!!, "second")
        until("changed on both") { listOf(a, b).all { it.e.dao.message(g)?.body == "second" } }
        a.moved = Chats.EDIT_TIME + 60_000
        assertEquals("too_late", runCatching { a.e.chats.edit(a.e.dao.message(g)!!, "third") }.exceptionOrNull()?.message)
        assertEquals("second", a.e.dao.message(g)!!.body)
        a.moved = 0
        b.e.tx { message(g)!!.let { update(it.copy(at = it.at - Chats.EDIT_TIME - 120_000)) } } // for the other phone it is older than a day
        a.e.chats.edit(a.e.dao.message(g)!!, "third")
        a.e.chats.send(b.id, "after it")
        until("everything has arrived") { b.text(a.id).any { it.body == "after it" } }
        assertEquals("the change that came too late is left aside", "second", b.e.dao.message(g)!!.body)
    }

    @Test fun leavingDeletesTheAccount() = runBlocking {
        val (a, b) = pair()
        a.e.account.deleteAccount()
        until("told") { b.e.dao.contact(a.id)!!.bond == Bond.STRANGER }
        assertTrue(runCatching { b.e.chats.ask(a.id) }.isFailure)
    }
}
