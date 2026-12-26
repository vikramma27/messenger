package app.relay.core

import kotlinx.coroutines.async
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
import java.time.LocalDate
import java.time.ZoneId

/** Lists, to-dos, bucket lists, notes and reminders that the people of a chat keep together: real phones, the real service. */
@RunWith(RobolectricTestRunner::class)
class SharedTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it }
    private suspend fun pair(): Pair<Phone, Phone> { val a = person("Host"); val b = person("Guest"); befriend(a, b); return a to b }
    private suspend fun Phone.items(l: String) = e.dao.itemsFlow(l).first()
    private suspend fun Phone.row(l: String) = e.dao.list(l)
    private suspend fun Phone.nudge(id: String) = e.dao.nudge(id)
    private suspend fun Phone.seen(id: String, who: String) = e.tx { seenOf(id).find { it.who == who } }
    private val today get() = LocalDate.now().toEpochDay()

    @Test fun everyKindIsTheSameThingOnBothPhones() = runBlocking {
        val (a, b) = pair()
        val todo = a.e.together.create(b.id, Shared.TODO, "Before the trip")
        val wish = a.e.together.create(b.id, Shared.BUCKET, "One day")
        val shop = a.e.together.create(b.id, Shared.LIST, "Shopping")
        until("arrived with their kinds") { b.row(todo)?.kind == Shared.TODO && b.row(wish)?.kind == Shared.BUCKET && b.row(shop)?.kind == Shared.LIST }
        b.e.chats.putItem(b.row(todo)!!, ListItem("item-tickets00001", todo, "Tickets", false, 1.0, 0, b.id))
        b.e.chats.putItem(b.row(todo)!!, ListItem("item-passport0001", todo, "Passport", false, 2.0, 0, b.id))
        until("added") { a.items(todo).size == 2 }
        assertEquals("who added it", b.id, a.items(todo).first().who)
        a.e.chats.putItem(a.row(todo)!!, a.items(todo).first { it.text == "Passport" }.copy(position = 0.5)) // moved up
        a.e.chats.putItem(a.row(todo)!!, a.items(todo).first { it.text == "Tickets" }.copy(done = true))
        until("moved and ticked") { b.items(todo).let { l -> l.first().text == "Passport" && l.single { it.text == "Tickets" }.done } }
        assertEquals("who ticked it", a.id, b.items(todo).single { it.text == "Tickets" }.who)
        b.e.chats.putItem(b.row(todo)!!, b.items(todo).first { it.text == "Passport" }.copy(gone = true))
        until("taken out") { a.items(todo).map { it.text } == listOf("Tickets") }
        a.e.chats.changeList(a.row(shop)!!.copy(title = "Groceries"))
        until("renamed, still a list") { b.row(shop)?.title == "Groceries" && b.row(shop)?.kind == Shared.LIST }
        assertEquals("the kind does not change with a new name", Shared.BUCKET, b.row(wish)!!.kind)
    }

    @Test fun bothChangingTheSameThingOfflineEndTheSameEverywhere() = runBlocking {
        val (a, b) = pair()
        val l = a.e.together.create(b.id, Shared.TODO, "Plans")
        a.e.chats.putItem(a.row(l)!!, ListItem("item-picnic00001", l, "Picnic", false, 1.0, 0, a.id))
        until("there") { b.items(l).size == 1 }
        relay.down() // neither phone reaches the service
        a.e.chats.putItem(a.row(l)!!, a.items(l).single().copy(text = "Picnic by the lake"))
        Thread.sleep(5)
        b.e.chats.putItem(b.row(l)!!, b.items(l).single().copy(text = "Picnic on Sunday", done = true))
        relay.up()
        until("the same on both") { a.items(l).single().text == b.items(l).single().text && a.items(l).single().done == b.items(l).single().done }
        assertEquals("the newer change wins", "Picnic on Sunday", a.items(l).single().text)
    }

    @Test fun notesWrittenAtTheSameTimeLoseNoWords() = runBlocking {
        val (a, b) = pair()
        val n = a.e.together.create(b.id, Shared.NOTE, "Recipe", "Rice\nWater")
        until("note") { b.row(n)?.body == "Rice\nWater" && b.row(n)?.kind == Shared.NOTE }
        relay.down()
        a.e.together.write(n, "Rice\nWater\nSalt")
        Thread.sleep(5)
        b.e.together.write(n, "Rice\nWater\nGinger")
        relay.up()
        until("both kept on both") { a.row(n)!!.bodyAt == b.row(n)!!.bodyAt && a.row(n)!!.other.isNotEmpty() }
        for (p in listOf(a, b)) {
            val r = p.row(n)!!
            assertEquals("the newer is the note", "Rice\nWater\nGinger", r.body)
            assertEquals("what only the other said is kept and said whose", "Salt", r.other)
            assertEquals(a.id, r.otherWho)
        }
        // Taken in: it settles on both, and further changes simply follow.
        a.e.together.write(n, a.row(n)!!.body + "\nSalt", settle = true)
        until("settled") { b.row(n)!!.body.endsWith("Salt") && b.row(n)!!.other.isEmpty() }
        b.e.together.write(n, "Rice\nWater\nGinger\nSalt\nLime")
        until("follows") { a.row(n)!!.body.endsWith("Lime") && a.row(n)!!.other.isEmpty() }
    }

    @Test fun theSameNoteSentTwiceOrLateChangesNothing() = runBlocking {
        val (a, b) = pair()
        val n = a.e.together.create(b.id, Shared.NOTE, "Gifts", "Book")
        until("note") { b.row(n)?.body == "Book" }
        a.e.together.write(n, "Book\nScarf")
        until("second") { b.row(n)?.body == "Book\nScarf" }
        val r = a.row(n)!!
        val twice = NoteState(n, r.body, r.bodyAt, 0)
        val old = NoteState(n, "Book", b.row(n)!!.versions.split(',').first().toLong(), 0)
        a.e.tx { with(a.e) { post(twice, listOf(b.id)); post(old, listOf(b.id)) } }
        a.e.chats.send(b.id, "after") // in order: once this is there, so are the two before it
        until("after") { b.text(a.id).any { it.body == "after" } }
        assertEquals("Book\nScarf", b.row(n)!!.body)
        assertEquals("nothing was kept aside", "", b.row(n)!!.other)
    }

    @Test fun threePhonesInAGroupAgreeOnANoteWrittenByTwoAtOnce() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact")
        befriend(a, b); befriend(a, c)
        val g = a.e.chats.createGroup("Trip", listOf(b.id, c.id))
        until("in") { b.e.dao.chat(g) != null && c.e.dao.chat(g) != null }
        val n = a.e.together.create(g, Shared.NOTE, "Packing", "Tent")
        until("everybody has it") { b.row(n)?.body == "Tent" && c.row(n)?.body == "Tent" }
        relay.down()
        b.e.together.write(n, "Tent\nTorch")
        Thread.sleep(5)
        c.e.together.write(n, "Tent\nStove")
        relay.up()
        until("the same on all three") { listOf(a, b, c).map { it.row(n)!!.let { r -> r.body to r.other } }.distinct().size == 1 && a.row(n)!!.other.isNotEmpty() }
        assertEquals("Tent\nStove", a.row(n)!!.body)
        assertEquals("Torch", a.row(n)!!.other)
    }

    @Test fun aReminderReachesTheOtherPhoneAndTheSenderSeesTheTruth() = runBlocking {
        val (a, b) = pair()
        b.down() // their phone is off
        val r = a.e.together.remind(b.id, "Take the tablets", listOf(b.id), listOf(18 * 60), Repeat.DAILY, 0, today, 0)
        Thread.sleep(800)
        assertNull("not on their phone yet", a.seen(r, b.id))
        b.up()
        until("on their phone") { a.seen(r, b.id)?.seen == a.nudge(r)!!.at }
        val there = b.nudge(r)!!
        assertEquals("Take the tablets", there.text)
        assertTrue("for them", there.forMe(b.id) && !there.forMe(a.id))
        assertNotNull("one quiet line in each chat", a.e.dao.message(Together.LINE + r))
        assertNotNull(b.e.dao.message(Together.LINE + r))
        // It rings there and is answered.
        b.e.together.plan(System.currentTimeMillis())
        val slot = b.nudge(r)!!.slot
        assertTrue("rings at 18:00 on their clock", Nudges.minute(slot) == 18 * 60)
        b.e.together.answer(r, slot, Answer.DONE)
        until("done, as the sender sees") { a.seen(r, b.id)?.let { it.state == Answer.DONE && it.slot == slot && it.stateAt > 0 } == true }
        // Changed by the one it is for, stopped by the one who set it: both reach the other phone.
        b.e.together.remind(a.id, "Take the tablets after food", listOf(b.id), listOf(8 * 60, 20 * 60), Repeat.DAILY, 0, today, 0, id = r)
        until("changed") { a.nudge(r)?.text == "Take the tablets after food" && a.nudge(r)?.clock == listOf(480, 1200) }
        a.e.together.stop(r)
        until("stopped") { b.nudge(r)?.gone == true }
        b.e.together.plan(System.currentTimeMillis())
        assertEquals("a stopped one never rings", 0L, b.nudge(r)!!.next)
    }

    @Test fun aReminderRingsOnTheReceiversOwnClockWhileTheSenderIsAway() = runBlocking {
        val (a, b) = pair()
        val zone = ZoneId.systemDefault()
        val soon = java.time.ZonedDateTime.now(zone).plusMinutes(2)
        val r = a.e.together.remind(b.id, "Call the doctor", listOf(b.id), listOf(soon.hour * 60 + soon.minute), Repeat.ONCE, 0, soon.toLocalDate().toEpochDay(), 0)
        until("there") { b.nudge(r) != null }
        a.down() // the sender's phone is off from here on
        b.e.together.plan(System.currentTimeMillis(), zone)
        val at = b.nudge(r)!!.next
        assertTrue("an alarm of its own, at that minute", at > System.currentTimeMillis() && at <= soon.toInstant().toEpochMilli())
        b.down(); b.up() // the receiver's phone restarted, offline
        b.e.together.plan(System.currentTimeMillis(), zone)
        assertEquals("the same time after a restart", at, b.nudge(r)!!.next)
        assertTrue("nothing rings before", b.e.together.due(at - 1, zone).isEmpty())
        val due = b.e.together.due(at, zone).single()
        b.e.together.rung(due, true, at, zone)
        assertEquals("once is once", 0L, b.nudge(r)!!.next)
        assertTrue(b.e.together.due(at + 60_000, zone).isEmpty())
        b.e.together.answer(r, due.slot, Answer.LATER, at + 600_000)
        assertEquals("in ten minutes it rings again", due.slot, b.e.together.due(at + 600_000, zone).single().slot)
        a.up()
        until("the sender hears it later") { a.seen(r, b.id)?.state == Answer.LATER }
    }

    @Test fun theReceiverCanTurnRemindersOffAndBlockedPeopleRingNever() = runBlocking {
        val (a, b) = pair()
        val r1 = a.e.together.remind(b.id, "Water the plants", listOf(b.id), listOf(9 * 60), Repeat.DAILY, 0, today, 0)
        val r2 = a.e.together.remind(b.id, "Stretch", emptyList(), listOf(10 * 60), Repeat.DAILY, 0, today, 0)
        until("both there") { b.nudge(r1) != null && b.nudge(r2) != null }
        b.e.together.turnOff(r1, true)
        until("the sender sees it is off") { a.seen(r1, b.id)?.let { it.flags and Answer.OFF != 0 } == true }
        b.e.together.plan(System.currentTimeMillis())
        assertEquals(0L, b.nudge(r1)!!.next)
        assertTrue("the other still rings", b.nudge(r2)!!.next > 0)
        b.e.together.refuse(a.id, true)
        until("none from this chat, as the sender sees") { a.seen(r2, b.id)?.let { it.flags and Answer.REFUSED != 0 } == true }
        b.e.together.plan(System.currentTimeMillis())
        assertEquals(0L, b.nudge(r2)!!.next)
        b.e.together.refuse(a.id, false)
        b.e.together.plan(System.currentTimeMillis())
        assertTrue(b.nudge(r2)!!.next > 0)
        b.e.chats.block(a.id, true)
        b.e.together.plan(System.currentTimeMillis())
        assertEquals("blocked: nothing rings", 0L, b.nudge(r2)!!.next)
        val r3 = a.e.together.runCatching { remind(b.id, "More", listOf(b.id), listOf(600), Repeat.DAILY, 0, today, 0) }.getOrNull()
        a.e.chats.send(b.id, "after")
        Thread.sleep(1_500)
        assertTrue("a blocked person's new reminder never arrives", r3 == null || b.nudge(r3) == null)
    }

    @Test fun onlyPeopleOfTheChatAndOnlyUpToALimit() = runBlocking {
        val (a, b) = pair()
        val stranger = person("Player")
        // A reminder for a chat of two names only its two people; another id is dropped.
        val r = a.e.together.remind(b.id, "Read", listOf(b.id, stranger.id), listOf(600), Repeat.DAILY, 0, today, 0)
        until("there") { b.nudge(r) != null }
        assertEquals(listOf(b.id), b.nudge(r)!!.folk)
        repeat(Together.MOST_NUDGES - 1) { a.e.together.remind(b.id, "Number $it", listOf(b.id), listOf(600), Repeat.DAILY, 0, today, 0) }
        val tooMany = runCatching { a.e.together.remind(b.id, "One more", listOf(b.id), listOf(600), Repeat.DAILY, 0, today, 0) }
        assertEquals("too_many_nudges", tooMany.exceptionOrNull()?.message)
        // Another app could send more: the receiver keeps to the limit too.
        a.e.tx { with(a.e) { post(NudgeState(newId(), "Sneaked in", listOf(b.id), listOf(600), Repeat.DAILY, 0, today, 0, now(), a.id), listOf(b.id)) } }
        a.e.chats.send(b.id, "after")
        until("after") { b.text(a.id).any { it.body == "after" } }
        assertTrue(b.e.tx { nudgesOf(a.id) }.none { it.text == "Sneaked in" })
        assertEquals("times a day: at most six", "times", runCatching { a.e.together.remind(b.id, "x", emptyList(), (1..7).map { it * 60 }, Repeat.DAILY, 0, today, 0) }.exceptionOrNull()?.message)
    }

    @Test fun inAGroupForChosenPeopleAndANewcomerGetsEverything() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact")
        befriend(a, b); befriend(a, c)
        val g = a.e.chats.createGroup("Home", listOf(b.id))
        until("in") { b.e.dao.chat(g) != null }
        val l = a.e.together.create(g, Shared.LIST, "Shopping")
        a.e.chats.putItem(a.row(l)!!, ListItem("item-bread000001", l, "Bread", false, 1.0, 0, a.id))
        val n = a.e.together.create(g, Shared.NOTE, "Wifi", "Ask the host")
        val all = a.e.together.remind(g, "Bins out", emptyList(), listOf(20 * 60), Repeat.WEEKDAYS, Nudges.weekday(java.time.DayOfWeek.MONDAY), today, 0)
        val one = a.e.together.remind(g, "Feed the cat", listOf(b.id), listOf(7 * 60), Repeat.DAILY, 0, today, 0)
        until("b has them") { b.nudge(one) != null && b.items(l).size == 1 && b.row(n)?.body == "Ask the host" }
        a.e.chats.addPeople(g, listOf(c.id))
        until("the newcomer has everything") { c.items(l).singleOrNull()?.text == "Bread" && c.row(n)?.body == "Ask the host" && c.nudge(all) != null && c.nudge(one) != null }
        c.e.together.plan(System.currentTimeMillis())
        assertTrue("for everybody: also for who came later", c.nudge(all)!!.next > 0)
        assertEquals("for somebody else: it does not ring here", 0L, c.nudge(one)!!.next)
        // Removed: nothing rings any more, and nothing new can be added there.
        a.e.chats.removePerson(g, b.id)
        until("removed") { b.e.dao.chat(g)?.left == true }
        b.e.together.plan(System.currentTimeMillis())
        assertEquals(0L, b.nudge(one)!!.next)
        assertEquals("left", runCatching { b.e.together.create(g, Shared.LIST, "Mine") }.exceptionOrNull()?.message)
    }

    @Test fun aPhoneWhoseAppWasTooOldGetsItAllBack() = runBlocking {
        val (a, b) = pair()
        val l = a.e.together.create(b.id, Shared.TODO, "Garden")
        a.e.chats.putItem(a.row(l)!!, ListItem("item-seeds000001", l, "Seeds", true, 1.0, 0, a.id))
        val n = a.e.together.create(b.id, Shared.NOTE, "Door code", "1 2 3")
        val r = a.e.together.remind(b.id, "Pills", listOf(b.id), listOf(480, 1200), Repeat.DAILY, 0, today, 0)
        until("there") { b.nudge(r) != null && b.items(l).size == 1 && b.row(n)?.body == "1 2 3" }
        // As an older app kept it: a plain list without kind, no note words, no reminder.
        b.e.tx { put(list(l)!!.copy(kind = Shared.LIST)); put(list(n)!!.copy(kind = Shared.LIST, body = "", bodyAt = 0, versions = "")); dropNudgesOf(a.id); dropKv("sharedAsked") }
        b.e.tx { with(b.e.together) { askOnce() } }
        until("all back") { b.row(l)?.kind == Shared.TODO && b.row(n)?.body == "1 2 3" && b.nudge(r) != null }
        assertTrue(b.items(l).single().done)
        b.e.tx { with(b.e.together) { askOnce() } } // asks only once
    }

    @Test fun anOlderAppsListStaysAndItsChangesKeepTheKind() = runBlocking {
        val (a, b) = pair()
        val l = a.e.together.create(b.id, Shared.BUCKET, "Places")
        until("there") { b.row(l)?.kind == Shared.BUCKET }
        // An older app renames it: it sends no kind.
        b.e.tx { with(b.e) { post(ListState(l, "Places to see", now(), kind = null), listOf(a.id)) } }
        until("renamed") { a.row(l)?.title == "Places to see" }
        assertEquals(Shared.BUCKET, a.row(l)!!.kind)
        // Content of a newer app is left aside without harm.
        assertNull(packetOf("""{"id":"x","at":1,"body":{"t":"nudgeV9","q":1}}""".encodeToByteArray() + 0x80.toByte()))
    }

    @Test fun disappearingMessagesAndADeletedChat() = runBlocking {
        val (a, b) = pair()
        val n = a.e.together.create(b.id, Shared.NOTE, "Keep", "These words")
        val r = a.e.together.remind(b.id, "Pills", listOf(b.id), listOf(480), Repeat.DAILY, 0, today, 0)
        until("there") { b.row(n)?.body == "These words" && b.nudge(r) != null }
        // The card in the chat disappears with its timer; the note does not.
        val card = b.e.dao.latest(a.id, 50).map { it.message }.first { it.kind == MessageKind.LIST }
        b.e.tx { with(b.e.chats) { erase(card.guid) } }
        assertEquals("These words", b.row(n)!!.body)
        b.e.tx { with(b.e.chats) { eraseChat(a.id, true) } }
        assertNull("a deleted chat takes its things along", b.row(n))
        assertNull(b.nudge(r))
    }

    @Test fun aLinkedSecondPhoneHasThemAndAnswersForTheSamePerson() = runBlocking {
        val (a, b) = pair()
        val r = a.e.together.remind(b.id, "Walk", listOf(b.id), listOf(600), Repeat.DAILY, 0, today, 0)
        val n = a.e.together.create(b.id, Shared.NOTE, "Shared", "Words")
        until("there") { b.nudge(r) != null && b.row(n) != null }
        val t = Phone("Tablet").also { phones += it }
        kotlinx.coroutines.coroutineScope {
            val code = b.e.account.openLink()
            val joining = async { t.e.account.link(code) {} }
            val who = b.e.account.awaitNewcomer(code)!!
            b.e.account.admit(code, who, history = true)
            joining.await()
        }
        t.online()
        until("on the second phone") { t.nudge(r) != null && t.row(n)?.body == "Words" }
        t.e.together.plan(System.currentTimeMillis())
        assertTrue("rings there too", t.nudge(r)!!.next > 0)
        t.e.together.answer(r, t.nudge(r)!!.slot, Answer.DONE)
        until("the first phone knows it was answered") { b.seen(r, b.id)?.state == Answer.DONE }
        until("and the sender") { a.seen(r, b.id)?.state == Answer.DONE }
    }

    @Test fun whenItRings() {
        val mon = LocalDate.of(2027, 1, 4).toEpochDay() // a Monday
        fun at(day: Long, h: Int, m: Int = 0) = Nudges.slot(day, h * 60 + m)
        // Medicine twice a day.
        assertEquals(at(mon, 8), Nudges.next(Repeat.DAILY, 0, mon, 0, listOf(480, 1200), at(mon, 7)))
        assertEquals(at(mon, 20), Nudges.next(Repeat.DAILY, 0, mon, 0, listOf(480, 1200), at(mon, 8)))
        assertEquals(at(mon + 1, 8), Nudges.next(Repeat.DAILY, 0, mon, 0, listOf(480, 1200), at(mon, 20)))
        // With an end.
        assertNull(Nudges.next(Repeat.DAILY, 0, mon, mon + 1, listOf(480), at(mon + 1, 9)))
        // Once.
        assertEquals(at(mon + 2, 18), Nudges.next(Repeat.ONCE, 0, mon + 2, 0, listOf(1080), at(mon, 0)))
        assertNull(Nudges.next(Repeat.ONCE, 0, mon, 0, listOf(1080), at(mon, 19)))
        // Chosen weekdays: Monday and Thursday.
        val days = Nudges.weekday(java.time.DayOfWeek.MONDAY) or Nudges.weekday(java.time.DayOfWeek.THURSDAY)
        assertEquals(at(mon + 3, 9), Nudges.next(Repeat.WEEKDAYS, days, mon, 0, listOf(540), at(mon, 10)))
        // Every week, on the weekday it began.
        assertEquals(at(mon + 7, 9), Nudges.next(Repeat.WEEKLY, 0, mon, 0, listOf(540), at(mon, 10)))
        // Every month on the 31st: in a short month, on its last day.
        val jan31 = LocalDate.of(2027, 1, 31).toEpochDay()
        assertEquals(at(LocalDate.of(2027, 2, 28).toEpochDay(), 9), Nudges.next(Repeat.MONTHLY, 0, jan31, 0, listOf(540), at(jan31, 10)))
        // The wall clock of the zone: 18:00 is 18:00 wherever the phone is, and a skipped hour rings just after it.
        val kolkata = ZoneId.of("Asia/Kolkata")
        assertEquals(java.time.ZonedDateTime.of(2027, 1, 4, 18, 0, 0, 0, kolkata).toInstant().toEpochMilli(), Nudges.instant(at(mon, 18), kolkata))
        val berlin = ZoneId.of("Europe/Berlin")
        val spring = LocalDate.of(2027, 3, 28).toEpochDay()
        assertEquals(java.time.ZonedDateTime.of(2027, 3, 28, 3, 30, 0, 0, berlin).toInstant().toEpochMilli(), Nudges.instant(at(spring, 2, 30), berlin))
    }

    @Test fun theZoneOfTheReceiverCounts() = runBlocking {
        val (a, b) = pair()
        val r = a.e.together.remind(b.id, "Wake up", listOf(b.id), listOf(7 * 60), Repeat.DAILY, 0, today, 0)
        until("there") { b.nudge(r) != null }
        val now = System.currentTimeMillis()
        b.e.together.plan(now, ZoneId.of("Asia/Kolkata"))
        val india = b.nudge(r)!!.next
        b.e.together.plan(now, ZoneId.of("America/New_York")) // flown to another zone
        val there = b.nudge(r)!!.next
        assertEquals("seven on their clock", 7, java.time.Instant.ofEpochMilli(there).atZone(ZoneId.of("America/New_York")).hour)
        assertFalse(india == there)
        until("the sender knows the zone") { a.seen(r, b.id)?.zone?.isNotEmpty() == true }
    }
}
