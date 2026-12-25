package app.relay.core

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Groups where only admins write; requests to join that every admin can answer; invitations and linking across phones. */
@RunWith(RobolectricTestRunner::class)
class GroupEdgesTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String) = relay.join(name, name.lowercase(), wired = true).also { phones += it }
    private fun count(p: Phone, sql: String, vararg args: Any) = p.e.db.openHelper.readableDatabase.query(sql, args).use { it.moveToFirst(); it.getInt(0) }
    private fun shared(i: Invite) = requireNotNull(Invite.parse(i.web(), "wagtongue"))

    @Test fun onlyAdminsWriteAndEveryPhoneKeepsToIt() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact")
        befriend(a, b); befriend(a, c)
        val g = a.e.chats.createGroup("News", listOf(b.id, c.id))
        until("all are in") { b.e.dao.chat(g) != null && c.e.dao.chat(g) != null }
        a.e.chats.setQuiet(g, true)
        until("everybody knows") { listOf(b, c).all { p -> p.e.dao.chat(g)?.let { Everyone.quiet(it.everyone) } == true } }
        assertEquals("admins_write", runCatching { b.e.chats.send(g, "may I?") }.exceptionOrNull()?.message)

        // A phone that does not keep to it, such as an older app: the others leave its message aside.
        b.e.tx { with(b.e) { post(Text("sneaked in"), listOf(a.id, c.id), group = g, chat = g) } }
        a.e.chats.send(g, "From the admin")
        until("the admin's message arrives") { c.text(g).any { it.body == "From the admin" } && b.text(g).any { it.body == "From the admin" } }
        delay(1_500)
        assertTrue("nobody shows what a member wrote", c.text(g).none { it.body == "sneaked in" } && a.text(g).none { it.body == "sneaked in" })

        // Reacting and voting stay possible.
        val news = b.text(g).first { it.body == "From the admin" }
        b.e.chats.react(news, "\uD83D\uDC4D")
        until("the reaction counts") { count(a, "SELECT COUNT(*) FROM Reaction") == 1 }
        a.e.chats.sendPoll(g, Poll("Saturday or Sunday?", listOf("Saturday", "Sunday")))
        until("the poll arrives") { b.e.dao.latest(g, 20).any { it.message.kind == MessageKind.POLL } }
        b.e.chats.vote(b.e.dao.latest(g, 20).first { it.message.kind == MessageKind.POLL }.message, listOf(1))
        until("the vote counts") { count(a, "SELECT COUNT(*) FROM Ballot WHERE who=?", b.id) == 1 }

        a.e.chats.setQuiet(g, false)
        until("everybody may write again") { b.e.dao.chat(g)?.let { !Everyone.quiet(it.everyone) } == true }
        b.e.chats.send(g, "Thank you")
        until("arrives") { c.text(g).any { it.body == "Thank you" } }
    }

    /** A temporary group is over at its hour on every phone, and nothing of it is left; a phone that was away all the time never shows it. */
    @Test fun aTemporaryGroupEndsOnEveryPhone() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact")
        befriend(a, b); befriend(a, c)
        c.offline()
        val hour = 3_600_000L
        val end = a.e.now() + hour
        val g = a.e.chats.createGroup("This evening", listOf(b.id, c.id), until = end)
        until("the group is there, with its end") { b.e.dao.chat(g)?.until == end }
        val f = a.e.media.prepare(FileKind.FILE, "text/plain", "plan.txt") { it.write("the plan".encodeToByteArray()) }
        a.e.chats.send(g, "Where do we meet?", listOf(f))
        until("the message with its file") { b.e.dao.latest(g, 10).flatMap { it.files }.singleOrNull()?.state == FileState.READY }
        val there = listOf(a, b).associateWith { p -> java.io.File(p.root, "files").walk().count { it.isFile } }
        listOf(a, b, c).forEach { it.moved = 2 * hour } // two hours later
        listOf(a, b).forEach { it.e.upkeep() }
        until("over on both") { listOf(a, b).all { it.e.dao.chat(g) == null } }
        for (p in listOf(a, b)) for (t in listOf("Message", "Member")) assertEquals("$t of ${p.name}", 0, count(p, "SELECT COUNT(*) FROM $t WHERE chat=?", g))
        for (p in listOf(a, b)) until("the file is erased too, on ${p.name}", why = { "${there[p]} before" }) { java.io.File(p.root, "files").walk().count { it.isFile } < there[p]!! }
        assertTrue("nothing can be written there", runCatching { b.e.chats.send(g, "still there?") }.isFailure)
        c.back()
        a.e.chats.send(c.id, "after it")
        until("the phone that was away has heard everything") { c.text(a.id).any { it.body == "after it" } }
        assertNull("and does not open what is over", c.e.dao.chat(g))
    }

    /** The admin switches it on without a connection. What the others write until the service has the news is a message like any other, also on the admin's phone. */
    @Test fun whatIsWrittenBeforeTheNewsIsOutIsShownEverywhere() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact")
        befriend(a, b); befriend(a, c)
        val g = a.e.chats.createGroup("News", listOf(b.id, c.id))
        until("all are in") { b.e.dao.chat(g) != null && c.e.dao.chat(g) != null }
        a.offline()
        a.e.chats.setQuiet(g, true)
        delay(100)
        b.e.chats.send(g, "written meanwhile")
        until("it arrives") { c.text(g).any { it.body == "written meanwhile" } }
        a.back()
        until("everybody knows") { listOf(b, c).all { p -> p.e.dao.chat(g)?.let { Everyone.quiet(it.everyone) } == true } }
        until("the admin has it, too", why = { "there: ${a.text(g).map { it.body }}" }) { a.text(g).any { it.body == "written meanwhile" } }
        assertEquals("and it stays sent", true, b.text(g).single { it.body == "written meanwhile" }.state in SendState.SENT..SendState.READ)
        // From now on it holds, on the admin's phone as well.
        b.e.tx { with(b.e) { post(Text("sneaked in"), listOf(a.id, c.id), group = g, chat = g) } }
        a.e.chats.send(g, "From the admin")
        until("the admin's message arrives") { c.text(g).any { it.body == "From the admin" } }
        delay(1_500)
        assertTrue(listOf(a, c).none { p -> p.text(g).any { it.body == "sneaked in" } })
    }

    /** A message that crosses the news on its way: nobody shows it, so the writer's phone does not call it sent. */
    @Test fun aMessageThatCrossesTheNewsIsNotCalledSent() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact")
        befriend(a, b); befriend(a, c)
        val g = a.e.chats.createGroup("News", listOf(b.id, c.id))
        until("all are in") { b.e.dao.chat(g) != null && c.e.dao.chat(g) != null }
        b.offline()
        val x = b.e.chats.send(g, "too late")
        a.e.chats.setQuiet(g, true)
        until("the others know") { c.e.dao.chat(g)?.let { Everyone.quiet(it.everyone) } == true }
        b.back()
        until("the writer is told", why = { "state ${b.e.dao.message(x)?.state}" }) { b.e.dao.message(x)!!.state == SendState.FAILED && b.e.chats.why(x).first() == Engine.WHY_ADMINS }
        delay(1_000)
        assertTrue("nobody shows it", listOf(a, c).none { p -> p.text(g).any { it.body == "too late" } })
        assertEquals("trying again says why", "admins_write", runCatching { b.e.chats.retry(x) }.exceptionOrNull()?.message)
        // Once everybody writes again it goes with one touch.
        a.e.chats.setQuiet(g, false)
        until("everybody may write again") { b.e.dao.chat(g)?.let { !Everyone.quiet(it.everyone) } == true }
        b.e.chats.retry(x)
        until("it arrives") { listOf(a, c).all { p -> p.text(g).count { it.body == "too late" } == 1 } }
        until("sent") { b.e.dao.message(x)!!.state in SendState.SENT..SendState.READ }
    }

    /** The service had taken it already, a moment after the news: put aside everywhere, also on the writer's other phone. Sent again within the hour it is no repeat: everybody gets it, once. */
    @Test fun whatWasPutAsideArrivesWhenItIsSentAgain() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact")
        befriend(a, b); befriend(a, c)
        val g = a.e.chats.createGroup("News", listOf(b.id, c.id))
        until("all are in") { b.e.dao.chat(g) != null && c.e.dao.chat(g) != null }
        val n = Phone("Tablet").also { phones += it }
        val code = b.e.account.openLink()
        val joining = async { n.e.account.link(code) {} }
        b.e.account.admit(code, b.e.account.awaitNewcomer(code)!!, history = true)
        joining.await(); n.online()
        until("the tablet knows the group") { n.e.dao.chat(g) != null }
        n.over(relay)
        a.e.chats.setQuiet(g, true)
        until("everybody knows") { listOf(b, c, n).all { p -> p.e.dao.chat(g)?.let { Everyone.quiet(it.everyone) } == true } }
        // As if the news had come to the writer's phone only now: the message went out with the service's time after it.
        val x = b.e.tx {
            val q = chat(g)!!; put(q.copy(everyone = q.everyone and Everyone.QUIET.inv()))
            newId().also { id -> with(b.e.chats) { say(q, Text("a moment late"), id, shows = true) }; add(Message(guid = id, chat = g, sender = b.id, mine = true, at = b.e.now(), kind = MessageKind.TEXT, body = "a moment late")) }
        }
        until("the service has it") { b.e.tx { sent(x) } != null }
        until("the writer's tablet has it, not as sent", why = { "${n.e.dao.message(x)?.state}" }) { n.e.dao.message(x)?.state == SendState.FAILED && n.e.chats.why(x).first() == Engine.WHY_ADMINS }
        delay(500)
        assertTrue("nobody else shows it", listOf(a, c).none { it.e.dao.message(x) != null })
        b.e.tx { update(message(x)!!.copy(state = SendState.FAILED)) } // what the news does on the writer's phone (see the test above)
        a.e.chats.setQuiet(g, false)
        until("everybody may write again") { listOf(a, b, c, n).all { p -> p.e.dao.chat(g)?.let { !Everyone.quiet(it.everyone) } == true } }
        b.e.chats.retry(x)
        until("it arrives everywhere", why = { "host ${a.e.dao.message(x)?.state} contact ${c.e.dao.message(x)?.state} tablet ${n.e.dao.message(x)?.state}" }) { listOf(a, c).all { it.e.dao.message(x) != null } }
        until("sent, on both phones of the writer") { listOf(b, n).all { it.e.dao.message(x)!!.state in SendState.SENT..SendState.READ } && n.e.chats.why(x).first() == null }
        for (p in listOf(a, b, c, n)) assertEquals("once on ${p.name}", 1, p.text(g).count { it.body == "a moment late" })
    }

    /** An admin's older app sends the group's news without the settings it does not know: they stay as they were. */
    @Test fun anOlderAppOfAnAdminChangesNoSettingItDoesNotKnow() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact")
        befriend(a, b); befriend(a, c)
        val g = a.e.chats.createGroup("News", listOf(b.id, c.id), dye = 3)
        until("all are in") { c.e.dao.chat(g) != null && b.e.dao.chat(g) != null }
        a.e.chats.setQuiet(g, true); a.e.chats.setEveryone(g, Everyone.ADMINS)
        until("set everywhere") { c.e.dao.chat(g)?.let { Everyone.quiet(it.everyone) && Everyone.naming(it.everyone) == Everyone.ADMINS } == true }
        // What an older app writes: the fields it knows, the new title among them.
        a.e.tx {
            val people = members(g).map { Person(it, contact(it)?.name.orEmpty(), contact(it)?.handle.orEmpty(), "", member(g, it)?.admin == true) }
            with(a.e) { post(GroupState(a.e.now() + 60_000, "News again", people, creator = a.id), members(g).filter { it != a.id }, group = g) }
        }
        until("the news arrives") { c.e.dao.chat(g)?.title == "News again" }
        val x = c.e.dao.chat(g)!!
        assertTrue("only admins write, still", Everyone.quiet(x.everyone))
        assertEquals("only admins name everybody, still", Everyone.ADMINS, Everyone.naming(x.everyone))
        assertEquals("the colour stays", 3, x.hue)
    }

    /** A contact's older phone sends the profile without the mark it does not know: the mark stays. */
    @Test fun anOlderPhoneOfAContactKeepsTheirMark() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        b.e.account.setProfile("Guest", "", mark = "2|10,10 20,20")
        until("the mark arrives") { a.e.dao.contact(b.id)?.mark == "2|10,10 20,20" }
        b.e.tx { with(b.e) { post(ProfileCard("Guest", "guest", "On holiday"), listOf(a.id)) } }
        until("the profile arrives") { a.e.dao.contact(b.id)?.about == "On holiday" }
        assertEquals("2|10,10 20,20", a.e.dao.contact(b.id)?.mark)
    }

    @Test fun anotherAdminAnswersWhileTheOneWhoSharedTheLinkIsAway() = runBlocking {
        val a = person("Host"); val c = person("Contact"); befriend(a, c)
        val g = a.e.chats.createGroup("Club", listOf(c.id))
        until("in") { c.e.dao.chat(g) != null }
        a.e.chats.setAdmin(g, c.id, true)
        until("an admin") { c.e.tx { member(g, c.id)?.admin } == true }
        val i = shared(a.e.joins.make(g))
        assertEquals("the link names the other admin", listOf(c.id), i.admins)
        until("the other admin knows the link") { c.e.joins.link(g).first() != null }
        a.down() // away
        val guest = person("Guest")
        guest.e.joins.ask(i, "From the school")
        until("the other admin sees who asks") { c.e.joins.asking(g).first().singleOrNull()?.who == guest.id }
        c.e.joins.approve(g, guest.id)
        until("in the group") { guest.e.dao.chat(g)?.left == false }
        a.up()
        until("the first admin no longer sees the request") { a.e.tx { member(g, guest.id) } != null && a.e.joins.asking(g).first().isEmpty() }
    }

    @Test fun anAdminWhoCameLaterAndAnAdminWhoLeftAreNoObstacle() = runBlocking {
        val a = person("Host"); val c = person("Contact"); val d = person("Third"); befriend(a, c); befriend(a, d)
        val g = a.e.chats.createGroup("Club", listOf(c.id, d.id))
        until("in") { c.e.dao.chat(g) != null && d.e.dao.chat(g) != null }
        a.e.chats.setAdmin(g, c.id, true)
        val i = shared(a.e.joins.make(g)) // names Contact, not Third
        val guest = person("Guest")
        guest.e.joins.ask(i)
        until("asked") { c.e.joins.asking(g).first().isNotEmpty() }
        a.e.chats.setAdmin(g, d.id, true) // Third becomes admin later and hears of the request
        until("the new admin sees it") { d.e.joins.asking(g).first().singleOrNull()?.who == guest.id }
        a.e.chats.leave(g)
        c.e.chats.leave(g) // both admins that the guest asked are gone
        d.e.joins.approve(g, guest.id)
        until("the guest is in, let in by an admin the link did not name") { guest.e.dao.chat(g)?.left == false }
        assertTrue(guest.e.tx { members(g) }.contains(d.id))
    }

    @Test fun twoAdminsAnsweringAtOnceGiveOneResult() = runBlocking {
        val a = person("Host"); val c = person("Contact"); befriend(a, c)
        val g = a.e.chats.createGroup("Club", listOf(c.id))
        a.e.chats.setAdmin(g, c.id, true)
        until("an admin") { c.e.tx { member(g, c.id)?.admin } == true }
        val i = shared(a.e.joins.make(g))
        val guest = person("Guest")
        guest.e.joins.ask(i)
        until("both see it") { a.e.joins.asking(g).first().isNotEmpty() && c.e.joins.asking(g).first().isNotEmpty() }
        listOf(async { a.e.joins.approve(g, guest.id) }, async { c.e.joins.decline(g, guest.id) }).awaitAll()
        until("in: letting in wins") { guest.e.dao.chat(g)?.left == false && c.e.tx { member(g, guest.id) } != null }
        until("nobody still sees the request") { a.e.joins.asking(g).first().isEmpty() && c.e.joins.asking(g).first().isEmpty() }
    }

    @Test fun theSecondPhoneAnswersAnInvitationWhileTheFirstIsOff() = runBlocking {
        val a = person("Host"); val b = person("Guest")
        val tablet = Phone("Tablet").also { phones += it }
        val code = a.e.account.openLink()
        val joining = async { tablet.e.account.link(code) {} }
        a.e.account.admit(code, a.e.account.awaitNewcomer(code)!!, history = true)
        joining.await(); tablet.online()
        until("the first phone knows the tablet") { a.e.tx { devices(a.id) }.isNotEmpty() }
        val invite = a.e.account.friendCode(door = false)
        until("the tablet knows the code") { tablet.e.tx { kv(Accounts.CODES) }?.decodeToString()?.contains(invite.secret!!) == true }
        a.down()
        b.e.chats.ask(invite.user!!, invite.who, key = invite.key, secret = invite.secret)
        until("connected by the tablet") { b.e.dao.contact(a.id)?.bond == Bond.FRIEND && tablet.e.dao.contact(b.id)?.bond == Bond.FRIEND }
        a.up()
        until("the first phone agrees, without a request") { a.e.dao.contact(b.id)?.bond == Bond.FRIEND }
    }

    @Test fun stopOnTheOldPhoneIsHeardAtOnce() = runBlocking {
        val a = person("Host")
        val n = Phone("Tablet").also { phones += it }
        val code = a.e.account.openLink()
        val joining = async { runCatching { n.e.account.link(code) {} } }
        assertTrue(a.e.account.awaitNewcomer(code) != null)
        val t = System.currentTimeMillis()
        a.e.account.refuse(code)
        assertEquals("link_stopped", joining.await().exceptionOrNull()?.message)
        assertTrue("not after five minutes", System.currentTimeMillis() - t < 20_000)
        assertNull(n.e.me.value)
    }
}
