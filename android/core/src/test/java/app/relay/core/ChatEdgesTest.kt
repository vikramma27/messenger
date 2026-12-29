package app.relay.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The edges of a chat: what was typed, answered, changed or chosen stays right when something else happens at the same time. */
@RunWith(RobolectricTestRunner::class)
class ChatEdgesTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String, handle: String = name.lowercase()) = relay.join(name, handle).also { phones += it }
    private suspend fun pair(): Pair<Phone, Phone> { val a = person("Host"); val b = person("Guest"); befriend(a, b); return a to b }
    private suspend fun said(block: suspend () -> Unit): String? = try { block(); null } catch (x: Exception) { x.message }

    @Test fun aDraftStaysWhenAForwardArrivesInTheChat() = runBlocking {
        val (a, b) = pair()
        val g = a.e.chats.send(b.id, "worth passing on")
        a.e.chats.change(b.id) { it.copy(draft = "half a thought") }
        a.e.chats.forward(listOf(a.e.dao.message(g)!!), listOf(b.id))
        assertEquals("what was being written is still there", "half a thought", a.e.dao.chat(b.id)!!.draft)
    }

    @Test fun anAnswerToADeletedMessageDoesNotQuoteIt() = runBlocking {
        val (a, b) = pair()
        b.e.chats.send(a.id, "my address is secret")
        until("it arrives") { a.text(b.id).isNotEmpty() }
        val seen = a.text(b.id).single()
        b.e.chats.delete(listOf(b.text(a.id).single()), everywhere = true)
        until("deleted here too") { a.e.dao.message(seen.guid)?.deleted != false }
        val g = a.e.chats.send(b.id, "what?", reply = seen) // the answer was begun before it went
        assertEquals("nothing of the deleted words is sent again", "", a.e.dao.message(g)!!.reply)
        until("the answer arrives") { b.text(a.id).any { it.body == "what?" } }
        assertTrue(b.text(a.id).none { it.reply.contains("secret") })
    }

    @Test fun aChangeThatCannotBeMadeSaysWhy() = runBlocking {
        val (a, b) = pair()
        val g = a.e.chats.send(b.id, "first words")
        val m = a.e.dao.message(g)!!
        assertEquals("too_long", said { a.e.chats.edit(m, "x".repeat(Chats.MAX_TEXT + 1)) })
        assertEquals("empty", said { a.e.chats.edit(m, "   ") })
        a.e.chats.delete(listOf(m), everywhere = true)
        assertEquals("gone", said { a.e.chats.edit(m, "second words") })
        assertTrue(a.e.dao.message(g)!!.deleted)
    }

    /** Whoever left the group, or is connected no more, reaches nobody: it is said, instead of a message that only looks deleted on this phone. */
    @Test fun nothingIsDeletedForEverybodyFromOutside() = runBlocking {
        val (a, b) = pair()
        val g = a.e.chats.createGroup("Circle", listOf(b.id))
        val m = a.e.chats.send(g, "said in the group"); val d = a.e.chats.send(b.id, "said to one")
        until("both arrive") { b.text(g).isNotEmpty() && b.text(a.id).isNotEmpty() }
        a.e.chats.leave(g); a.e.chats.remove(b.id)
        assertEquals("left", said { a.e.chats.delete(listOf(a.e.dao.message(m)!!), everywhere = true) })
        assertEquals("not_connected", said { a.e.chats.delete(listOf(a.e.dao.message(d)!!), everywhere = true) })
        assertTrue("both stand as they were", listOf(m, d).none { a.e.dao.message(it)!!.deleted })
        a.e.chats.delete(listOf(m, d).map { a.e.dao.message(it)!! }, everywhere = false)
        assertTrue("on this phone they can go", listOf(m, d).all { x -> a.e.dao.message(x).let { it == null || it.away > 0 } })
    }

    @Test fun noReactionOnAMessageThatWent() = runBlocking {
        val (a, b) = pair()
        val g = a.e.chats.send(b.id, "soon gone")
        val m = a.e.dao.message(g)!!
        a.e.chats.delete(listOf(m), everywhere = false)
        a.e.chats.react(m, "👍")
        assertTrue(a.e.dao.messageFlow(g).first()?.reactions.orEmpty().isEmpty())
    }

    @Test fun twoQuickTapsOnAPollBothCount() = runBlocking {
        val (a, b) = pair()
        a.e.chats.sendPoll(b.id, Poll("Which days?", listOf("Monday", "Tuesday", "Wednesday"), many = true))
        val m = a.e.dao.latest(b.id, 5).first { it.message.kind == MessageKind.POLL }.message
        listOf(0, 2).map { i -> async(Dispatchers.IO) { a.e.chats.pick(m, i) } }.awaitAll() // the screen showed the same old choice to both taps
        assertEquals(setOf(0, 2), a.e.dao.ballot(m.guid, a.id)!!.picks.split(',').map { it.toInt() }.toSet())
        a.e.chats.pick(m, 0)
        assertEquals("a tap on a choice takes it back", "2", a.e.dao.ballot(m.guid, a.id)!!.picks)
        a.e.chats.sendPoll(b.id, Poll("Tea or coffee?", listOf("Tea", "Coffee")))
        val one = a.e.dao.latest(b.id, 5).first { it.message.kind == MessageKind.POLL && it.message.body == "Tea or coffee?" }.message
        a.e.chats.pick(one, 0); a.e.chats.pick(one, 1)
        assertEquals("one choice only", "1", a.e.dao.ballot(one.guid, a.id)!!.picks)
    }

    @Test fun aStickerIsKeptOnce() = runBlocking {
        val a = person("Host")
        val f = FileRow(message = "", kind = FileKind.STICKER, mime = "image/webp", size = 3, key = "", hash = "same-sticker", state = FileState.READY)
        a.e.chats.keepSticker(f); a.e.chats.keepSticker(f)
        assertEquals(1, a.e.dao.onShelf("same-sticker"))
    }

    @Test fun forwardingTakesWhatIsThereNowAndTheOtherChatsStillGetIt() = runBlocking {
        val (a, b) = pair()
        val c = person("Contact", "contact_one")
        befriend(a, c)
        val keep = a.e.dao.message(a.e.chats.send(b.id, "this one stays"))!!
        val gone = a.e.dao.message(a.e.chats.send(b.id, "this one went"))!!
        a.e.chats.delete(listOf(gone), everywhere = true)
        a.e.tx { put(contact(c.id)!!.copy(bond = Bond.STRANGER)) } // no longer connected with this one
        val r = a.e.chats.forward(listOf(keep, gone), listOf(c.id, b.id))
        assertEquals(1, r.refused)
        assertEquals(1, r.sent)
        assertEquals("the deleted one is not sent again", listOf("this one stays", "this one stays"), a.text(b.id).filter { !it.deleted }.map { it.body })
    }

    /** A line of one's own goes before what is passed on, to each chat, as a message of its own: the forwarded words stay as they were written. */
    @Test fun ownWordsGoBeforeWhatIsForwarded() = runBlocking {
        val (a, b) = pair()
        val c = person("Contact", "contact_one"); befriend(a, c)
        val g = b.e.chats.send(a.id, "The boat goes at nine."); until("it arrives") { a.e.dao.message(g) != null }
        val m = listOf(a.e.dao.message(g)!!)
        val r = a.e.chats.forward(m, listOf(b.id, c.id), "  Shall we?  ")
        assertEquals("the own line is not counted as forwarded", 1, r.sent)
        until("both have both") { listOf(b, c).all { it.text(a.id).takeLast(2).map { x -> x.body } == listOf("Shall we?", "The boat goes at nine.") } }
        assertEquals("only what was passed on says so", listOf(0, 1), c.text(a.id).takeLast(2).map { it.forwarded })
        // Nothing to pass on: then no lonely line goes either. And a chat that takes nothing gets neither.
        val empty = a.e.chats.send(b.id, "gone soon")
        until("it has gone out: one that has not is erased as a whole") { b.e.dao.message(empty) != null && a.e.tx { with(a.e) { !stillHere(message(empty)!!) } } }
        a.e.chats.delete(listOf(a.e.dao.message(empty)!!), everywhere = true)
        val before = a.text(c.id).size
        assertEquals(0, a.e.chats.forward(listOf(a.e.dao.message(empty)!!), listOf(c.id), "Look").sent); assertEquals(before, a.text(c.id).size)
        a.e.tx { put(contact(c.id)!!.copy(bond = Bond.STRANGER)) }
        assertEquals(1, a.e.chats.forward(m, listOf(c.id), "Look").refused); assertEquals(before, a.text(c.id).size)
        // As long as a message can be, not longer.
        a.e.chats.forward(m, listOf(b.id), "x".repeat(Chats.MAX_TEXT + 5)); assertEquals(Chats.MAX_TEXT, a.text(b.id).dropLast(1).last().body.length)
    }

    @Test fun aPlannedMessageChangedAfterItWentSaysSo() = runBlocking {
        val (a, b) = pair()
        val link = LinkCard("https://example.com/a", "A page")
        val g = a.e.chats.schedule(b.id, a.e.now() + 3_600_000, "@Guest look https://example.com/a", mentions = listOf(Mention(b.id, 0, 6)), link = link)
        a.e.chats.rewriteLater(g, "@Guest never mind the page")
        val x = json.decodeFromString(Extra.serializer(), a.e.dao.later(g)!!.extra)
        assertEquals("who it names stays named", listOf(Mention(b.id, 0, 6)), x.mentions)
        assertNull("the card goes with its link", x.link)
        a.e.chats.sendLaterNow(g)
        assertEquals("already_sent", said { a.e.chats.rewriteLater(g, "too late") })
        assertEquals("already_sent", said { a.e.chats.reschedule(g, a.e.now() + 60_000) })
    }

    @Test fun aLinkCardFromElsewhereIsOnlyAWebPageInTheWords() {
        val text = "see https://example.com/x"
        assertNull(LinkCard("javascript:alert(1)", "t").safeIn("see javascript:alert(1)"))
        assertNull(LinkCard("intent://scan/#Intent;scheme=x;end", "t").safeIn("intent://scan/#Intent;scheme=x;end"))
        assertNull("a card for another address than the words show", LinkCard("https://other.example/", "t").safeIn(text))
        val ok = LinkCard("https://example.com/x", "T".repeat(5000), "A".repeat(5000)).safeIn(text) ?: return fail("a real link stays")
        assertEquals(200, ok.title.length); assertEquals(400, ok.about.length)
    }

    @Test fun aViewOnceLookCountsTheMomentItIsShownAndTellsTheSender() = runBlocking {
        val (a, b) = pair()
        val bytes = randomBytes(5000)
        val once = a.e.media.prepare(FileKind.IMAGE, "image/jpeg", once = true) { it.write(bytes) }
        val h = a.e.chats.send(b.id, "", listOf(once))
        until("it arrives") { b.e.dao.files(h).size == 1 }
        val o = b.e.dao.files(h).single()
        assertEquals(FileState.READY, b.e.media.fetch(o.id))
        val ready = b.e.dao.file(o.id)!!
        val shown = b.e.media.lookOnce(ready)
        assertTrue("what is shown comes from memory", shown!!.contentEquals(bytes))
        // As if the app ended now, with the photo on screen: nothing gives a second look.
        val after = b.e.dao.file(o.id)!!
        assertTrue("seen already", after.opened)
        assertEquals(FileState.GONE, after.state)
        until("the file cannot be read again") { runCatching { b.e.media.open(ready).use { it.readBytes() } }.isFailure }
        assertNull("no second look", b.e.media.lookOnce(ready))
        until("the sender reads Opened") { a.e.dao.files(h).single().opened }
    }

    private val look = byteArrayOf(9, 8, 7)
    private fun Message?.said() = json.decodeFromString(Quote.serializer(), this!!.reply)
    private suspend fun aPhotoOnce(a: Phone, b: Phone): String {
        val h = a.e.chats.send(b.id, "", listOf(a.e.media.prepare(FileKind.IMAGE, "image/jpeg", width = 40, height = 30, thumb = look, once = true) { it.write(randomBytes(3000)) }))
        until("the photo to be seen once is there") { b.e.dao.files(h).size == 1 }
        return h
    }

    @Test fun aPhotoToBeSeenOnceLeavesNoSmallPictureAnywhere() = runBlocking {
        val (a, b) = pair(); val h = aPhotoOnce(a, b)
        assertNull("not on the way", b.e.dao.files(h).single().thumb); assertNull("not with the sender", a.e.dao.files(h).single().thumb)
        // An app before 1.2.0 made one and kept it: an answer never takes it along.
        for (x in listOf(a, b)) x.e.tx { files(h).forEach { update(it.copy(thumb = look)) } }
        val own = a.e.chats.send(b.id, "look soon", reply = a.e.dao.message(h)); val other = b.e.chats.send(a.id, "later", reply = b.e.dao.message(h))
        until("both answers are there") { b.e.dao.message(own) != null && a.e.dao.message(other) != null }
        for (x in listOf(a, b)) for (g in listOf(own, other)) { val q = x.e.dao.message(g).said(); assertEquals(h, q.id); assertEquals("what it was is said", FileKind.IMAGE, q.kind); assertEquals("without its picture", "", q.thumb) }
    }

    @Test fun whatAnOlderAppSendsAlongOfAPhotoToBeSeenOnceIsLeftOut() = runBlocking {
        val (a, b) = pair(); val h = aPhotoOnce(a, b)
        a.e.tx { with(a.e) { post(Text("look soon", reply = Quote(h, a.id, "", FileKind.IMAGE, look.b64())), listOf(b.id), chat = b.id) } }
        until("the answer is there") { b.text(a.id).any { it.body == "look soon" } }
        assertEquals("", b.text(a.id).single { it.body == "look soon" }.said().thumb)
        val f = FileRef(FileKind.IMAGE, "image/jpeg", 3000, "b", "k", "h", thumb = look.b64())
        assertNull(f.copy(once = true).row("m").thumb); assertTrue("any other keeps it", f.row("m").thumb.contentEquals(look))
    }

    @Test fun whatWasKeptOfPhotosToBeSeenOnceIsTakenAwayWithTheUpdate() = runBlocking {
        val (a, b) = pair(); val h = aPhotoOnce(a, b)
        val usual = a.e.chats.send(b.id, "", listOf(a.e.media.prepare(FileKind.IMAGE, "image/jpeg", width = 40, height = 30, thumb = look) { it.write(randomBytes(3000)) }))
        val one = a.e.chats.send(b.id, "about the one", reply = a.e.dao.message(h)); val two = a.e.chats.send(b.id, "about the other", reply = a.e.dao.message(usual))
        // As version 1.1.0 left it behind.
        a.e.tx { files(h).forEach { update(it.copy(thumb = look)) }; message(one)!!.let { update(it.copy(reply = json.encodeToString(Quote.serializer(), it.said().copy(thumb = look.b64())))) }; dropKv("onceLooks") }
        a.e.media.sweep()
        until("taken away") { a.e.dao.files(h).single().thumb == null && a.e.dao.message(one).said().thumb.isEmpty() }
        assertEquals("the words stay", "about the one", a.e.dao.message(one)!!.body); assertEquals(h, a.e.dao.message(one).said().id)
        assertTrue("other photos keep theirs", a.e.dao.message(two).said().thumb.unb64().contentEquals(look)); assertTrue(a.e.dao.files(usual).single().thumb.contentEquals(look))
    }

    @Test fun theVoiceThatFollowsIsFoundAlsoFarBackInALongChat() = runBlocking {
        val (a, b) = pair()
        fun voice() = runBlocking { b.e.media.prepare(FileKind.VOICE, "audio/ogg", millis = 3000) { it.write(ByteArray(500)) } }
        val first = b.e.chats.send(a.id, "", listOf(voice()))
        until("the first is here", 60) { a.e.dao.message(first) != null } // the order is that of arriving at the service: a voice message that still goes up is overtaken by lines
        val lines = (0 until 210).map { b.e.chats.send(a.id, "line $it") } // more than are looked at once
        until("the lines are here", 60) { lines.all { a.e.dao.message(it) != null } }
        val second = b.e.chats.send(a.id, "", listOf(voice()))
        until("the second is here", 60) { a.e.dao.message(second) != null }
        val at = a.e.dao.message(first)!!.at
        val after = a.e.tx { saidAfter(b.id, b.id, at, 200) }
        assertEquals("the first at $at, there ${b.e.dao.message(first)?.at}; the second here ${a.e.dao.message(second)?.at}, there ${b.e.dao.message(second)?.at}; found ${after.size}: ${after.take(3).map { "${it.message.at} ${it.message.body} ${it.files.size}" }}", second, after.firstOrNull { it.files.isNotEmpty() }?.message?.guid)
    }

    @Test fun aPlannedMessageWithoutAConnectionWaitsWhereTheTwelveHoursCount() = runBlocking {
        val (a, b) = pair()
        val g = a.e.chats.schedule(b.id, a.e.now() + 1_500, "Good morning")
        relay.down()
        until("no connection") { a.e.online.value != Online.ON }
        until("held for the connection") { a.e.dao.later(g)?.failed == Chats.OFFLINE }
        a.e.tx { put(later(g)!!.copy(at = a.e.now() - 13 * Engine.HOUR)) } // the connection stays away for thirteen hours
        relay.up()
        until("not sent half a day late: the person decides", 40) { a.e.dao.later(g)?.failed == "late" }
        assertTrue(b.text(a.id).none { it.body == "Good morning" })
    }

    @Test fun theServiceTimeIsKeptWhenTheAppIsEnded() = runBlocking {
        val (a, _) = pair()
        a.moved = 2 * Engine.HOUR // this phone's clock is two hours ahead
        a.down(); a.up(); a.online()
        until("the service's time is learnt") { kotlin.math.abs(a.e.now() - System.currentTimeMillis()) < 60_000 }
        until("and kept") { a.e.dao.kv(Engine.OFFSET)?.decodeToString()?.toLongOrNull()?.let { it < -Engine.HOUR } == true }
        relay.down()
        a.down(); a.up() // ended by Android, started again without a connection
        assertTrue("still the service's time", kotlin.math.abs(a.e.now() - System.currentTimeMillis()) < 60_000)
        relay.up()
    }

    @Test fun wordsOfAListItemChangedWhileSomebodyTicksItKeepTheTick() = runBlocking {
        val (a, b) = pair()
        val l = a.e.chats.createList(b.id, "Shopping")
        until("list") { b.e.dao.list(l) != null }
        a.e.chats.putItem(a.e.dao.list(l)!!, ListItem("item-000000000001", l, "Milk", false, 1.0, 0, a.id))
        until("item") { b.e.dao.itemsFlow(l).first().singleOrNull()?.text == "Milk" }
        val seen = a.e.dao.itemsFlow(l).first().single() // the change sheet opens with this
        b.e.chats.putItem(b.e.dao.list(l)!!, b.e.dao.itemsFlow(l).first().single()) { it.copy(done = true) }
        until("ticked here too") { a.e.dao.itemsFlow(l).first().single().done }
        a.e.chats.putItem(a.e.dao.list(l)!!, seen) { it.copy(text = "Oat milk") }
        until("the new words there") { b.e.dao.itemsFlow(l).first().single().text == "Oat milk" }
        assertTrue("the tick stays", b.e.dao.itemsFlow(l).first().single().done && a.e.dao.itemsFlow(l).first().single().done)
    }

    @Test fun aKindOfMessageOnlyANewerAppKnowsSaysSoInsteadOfNothing() = runBlocking {
        fun bytes(s: String): ByteArray { val raw = s.encodeToByteArray(); return raw.copyOf((raw.size / 160 + 1) * 160).also { it[raw.size] = 0x80.toByte() } }
        val seen = packetOf(bytes("""{"id":"x1","at":5,"body":{"t":"hologram","depth":3},"shows":true}"""))
        assertEquals(Newer, seen?.body)
        assertEquals("x1", seen?.id)
        assertNull("an unknown signal nobody sees stays unseen", packetOf(bytes("""{"id":"x2","at":5,"body":{"t":"hologramSync"}}""")))
        assertTrue("what this app sends to be seen is marked so", Packet("x3", 1, Text("hi"), shows = true).toBytes().decodeToString().contains("\"shows\":true"))
    }

    /** A poll with an end closes by itself, everywhere at the same moment; what was chosen in time counts, also when it comes later. */
    @Test fun aPollClosesByItself() = runBlocking {
        val (a, b) = pair(); val c = person("Player"); befriend(a, c)
        val g = a.e.chats.createGroup("Rope makers", listOf(b.id, c.id)); until("the group") { listOf(b, c).all { it.e.dao.chat(g) != null } }
        val end = a.e.now() + 6_000
        a.e.chats.sendPoll(g, Poll("Which boat?", listOf("Early", "Late"), until = end))
        fun poll(p: Phone) = p.e.dao.latest(g, 20).firstOrNull { it.message.kind == MessageKind.POLL }?.message
        fun votes(p: Phone) = p.e.db.openHelper.readableDatabase.query("SELECT picks FROM Ballot ORDER BY picks").use { x -> buildList { while (x.moveToNext()) add(x.getString(0)) } }
        until("it arrives") { listOf(b, c).all { poll(it) != null } }
        val m = poll(a)!!
        b.e.chats.pick(poll(b)!!, 0); until("counted") { votes(a) == listOf("0") }
        a.e.wanted.value = false; until("the one who asked is away") { a.e.online.value == Online.OFF }
        c.e.chats.pick(poll(c)!!, 1) // in time, but it comes only after the end
        until("the end", seconds = 20) { listOf(b, c).all { it.e.chats.closed(poll(it)!!) } }
        assertEquals("closed", said { b.e.chats.pick(poll(b)!!, 1) })
        b.e.tx { with(b.e) { post(Vote(m.guid, listOf(1)), listOf(a.id, c.id), chat = g) } } // an older app does not know the end
        a.e.wanted.value = true
        until("what was chosen in time counts") { votes(a) == listOf("0", "1") }
        kotlinx.coroutines.delay(1_500); assertEquals("and what came after it does not", listOf("0", "1"), votes(a)); assertEquals(listOf("0", "1"), votes(c))
        // Passed on, it is the question anew: nobody has chosen, and an end that is over does not go along.
        val d = person("Contact"); befriend(a, d); a.e.chats.forward(listOf(poll(a)!!), listOf(d.id), "What do you say?")
        until("the question and the words") { d.e.dao.latest(a.id, 20).count { it.message.kind == MessageKind.POLL || it.message.body == "What do you say?" } == 2 }
        val p = json.decodeFromString(Content.serializer(), d.e.dao.latest(a.id, 20).first { it.message.kind == MessageKind.POLL }.message.extra) as Poll
        assertEquals(Poll("Which boat?", listOf("Early", "Late")), p); assertEquals(emptyList<String>(), votes(d))
        assertEquals("as before for older apps when it has no end", """{"t":"poll","question":"Which boat?","options":["Early","Late"]}""", json.encodeToString(Content.serializer(), p))
    }

    /** Closed is closed: here, on the other phones, and for a vote that was on its way when it happened. */
    @Test fun aClosedPollTakesNoMoreVotes() = runBlocking {
        val (a, b) = pair()
        a.e.chats.sendPoll(b.id, Poll("Tea or coffee?", listOf("Tea", "Coffee")))
        until("the poll arrives") { b.e.dao.latest(a.id, 20).any { it.message.kind == MessageKind.POLL } }
        fun poll(p: Phone, chat: String) = p.e.dao.latest(chat, 20).first { it.message.kind == MessageKind.POLL }.message
        fun votes(p: Phone) = p.e.db.openHelper.readableDatabase.query("SELECT picks FROM Ballot ORDER BY picks").use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        val g = poll(a, b.id).guid
        b.e.chats.vote(poll(b, a.id), listOf(1))
        until("the vote counts") { votes(a) == listOf("1") }

        a.e.chats.closePoll(poll(a, b.id))
        // An older vote that comes only now, as from a phone that had no connection.
        b.e.tx { with(b.e) { post(Vote(g, listOf(0)), listOf(a.id), chat = a.id) } }
        until("closed on the other phone") { b.e.chats.closed(b.e.dao.message(g)!!) }
        assertEquals("closed", said { b.e.chats.vote(b.e.dao.message(g)!!, listOf(0)) })
        kotlinx.coroutines.delay(1_500)
        assertEquals("the answers stand as they were", listOf("1"), votes(a))
        assertEquals(listOf("1"), votes(b))
        a.e.chats.closePoll(a.e.dao.message(g)!!) // once more changes nothing
        b.e.chats.closePoll(b.e.dao.message(g)!!) // and whoever did not ask cannot
        assertTrue(a.e.chats.closed(a.e.dao.message(g)!!))
    }

    @Test fun pinningADeletedMessageDoesNothing() = runBlocking {
        val (a, b) = pair()
        val g = a.e.chats.send(b.id, "gone in a moment")
        until("it arrives") { b.e.dao.message(g) != null }
        val seen = b.e.dao.message(g)!!
        a.e.chats.pin(a.e.dao.message(g)!!, true)
        until("pinned on both") { b.e.dao.message(g)!!.pinned > 0 }
        a.e.chats.delete(listOf(a.e.dao.message(g)!!), everywhere = true)
        until("deleted on both") { b.e.dao.message(g)?.deleted != false }
        assertTrue("a deleted message is not pinned any more", (b.e.dao.message(g)?.pinned ?: 0) == 0L)
        val lines = b.e.dao.latest(a.id, 50).size
        b.e.chats.pin(seen, true); b.e.chats.pin(seen, false) // from a page that still showed it
        assertTrue((b.e.dao.message(g)?.pinned ?: 0) == 0L)
        assertEquals("and no line says it was pinned", lines, b.e.dao.latest(a.id, 50).size)
    }

    @Test fun theLongestTextArrivesWholeAndOneLetterMoreIsRefused() = runBlocking {
        val (a, b) = pair()
        val most = "\u0ba4\u0bae\u0bbf\u0bb4\u0bcd ".repeat(Chats.MAX_TEXT / 6 + 1).take(Chats.MAX_TEXT) // three bytes a letter
        assertEquals("too_long", said { a.e.chats.send(b.id, "$most.") })
        assertEquals("empty", said { a.e.chats.send(b.id, " \n\t ") })
        assertTrue("nothing was filed", a.text(b.id).isEmpty())
        a.e.chats.send(b.id, most)
        until("it arrives") { b.text(a.id).isNotEmpty() }
        assertEquals(most, b.text(a.id).single().body)
    }
}
