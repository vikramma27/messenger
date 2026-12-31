package app.relay.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** People at the edges: blocking, removing, invitations, a linked phone that loses its connection half way. */
@RunWith(RobolectricTestRunner::class)
class PeopleEdgesTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it }

    @Test fun aBlockedAdminStillChangesWhoIsInTheGroup() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact")
        befriend(a, b); befriend(a, c)
        val g = a.e.chats.createGroup("Club", listOf(b.id, c.id))
        until("the group is there") { c.e.dao.chat(g) != null && c.e.tx { members(g) }.size == 3 }
        c.e.chats.block(a.id, true)
        a.e.chats.removePerson(g, b.id)
        until("who was removed is out, also for who blocked the admin") { b.id !in c.e.tx { members(g) } }
    }

    /** The service opens the account and its answer never comes. Trying again, also after the app was ended or with another name, goes on with that account. */
    @Test fun aSignUpWhoseAnswerIsLostGoesOnWithTheSameAccount() = runBlocking {
        Wire(relay).use { wire ->
            var n = relay.count("accounts")
            for ((name, second) in listOf("guest_one" to "guest_one", "guest_two" to "guest_three")) {
                val p = Phone("$name phone").also { phones += it }
                p.e.account.beforeOpen = { wire.mute = true }
                val first = async(Dispatchers.IO) { runCatching { p.e.account.join(wire.door(), name, "Guest") } }
                until("the account is there") { relay.count("accounts") == n + 1 }
                wire.shut = true
                assertTrue("said: no connection", withTimeout(60_000) { first.await() }.exceptionOrNull() is java.io.IOException)
                assertNull(p.e.me.value)
                wire.mute = false; wire.shut = false
                p.down(); p.up() // the app was ended meanwhile
                p.e.account.join(wire.door(), second, "Guest"); p.online()
                n++
                assertEquals("still one account", n, relay.count("accounts"))
                assertEquals(second, p.e.me.value!!.handle)
                assertEquals("the service knows the new name", second, p.e.net().me().handle)
            }
            // The name that was given up is free for somebody else.
            assertEquals("guest_two", person("guest_two").e.me.value!!.handle)
        }
    }

    /** A sign-up the service refused is over: the next one has nothing of it. */
    @Test fun aNameThatIsTakenIsRefusedAndTheNextOneIsTaken() = runBlocking {
        person("Host")
        val p = Phone("Guest phone").also { phones += it }
        repeat(2) { assertEquals("handle_taken", (runCatching { p.e.account.join(relay.door(), "host", "Guest") }.exceptionOrNull() as Refused).code) }
        p.e.account.join(relay.door(), "guest", "Guest")
        assertEquals("guest", p.e.me.value!!.handle); assertEquals(2, relay.count("accounts"))
    }

    @Test fun aRemovedContactsChatStaysReadable() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        b.e.chats.send(a.id, "hello")
        until("arrives") { a.text(b.id).any { it.body == "hello" } }
        a.e.chats.remove(b.id)
        assertNotNull("the chat stays, as the question promised", a.e.dao.chat(b.id))
        assertTrue(a.text(b.id).any { it.body == "hello" })
        assertEquals(Bond.STRANGER, a.e.dao.contact(b.id)!!.bond)
    }

    @Test fun unblockingAContactKeepsTheFriendship() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        b.e.chats.block(a.id, true)
        assertEquals(Bond.BLOCKED, b.e.dao.contact(a.id)!!.bond)
        b.e.chats.block(a.id, false)
        assertEquals(Bond.FRIEND, b.e.dao.contact(a.id)!!.bond)
        a.e.chats.send(b.id, "after")
        until("they can write again") { b.text(a.id).any { it.body == "after" } }
    }

    /** The proof that costs nothing: the invitation went to a number as a text message, and who opens it holds the number. */
    @Test fun whoOpensTheInvitationSentToANumberHasThatNumber() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact")
        val code = a.e.account.friendCode(door = false, number = "+15550100123")
        b.e.chats.ask(code.user!!, code.who, key = code.key, secret = code.secret)
        until("confirmed") { a.e.account.numberFlow(b.id).first() == "+15550100123" }
        c.e.chats.ask(code.user!!, code.who, key = code.key, secret = code.secret)
        until("the second one is a request") { a.e.dao.contact(c.id)?.bond == Bond.ASKING }
        assertNull("a used link confirms nobody else", a.e.account.numberFlow(c.id).first())
        val plain = a.e.account.friendCode(door = false); c.e.chats.ask(plain.user!!, plain.who, key = plain.key, secret = plain.secret)
        until("connected") { a.e.dao.contact(c.id)?.bond == Bond.FRIEND }; assertNull("a link passed on otherwise confirms nothing", a.e.account.numberFlow(c.id).first())
        // Connected already: the text message confirms the number later as well.
        val later = a.e.account.friendCode(door = false, number = "+15550100124"); c.e.chats.ask(later.user!!, later.who, key = later.key, secret = later.secret)
        until("confirmed later") { a.e.account.numberFlow(c.id).first() == "+15550100124" }
    }

    @Test fun anInvitationConnectsOnePersonOnly() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact")
        val code = a.e.account.friendCode(door = false)
        b.e.chats.ask(code.user!!, code.who, key = code.key, secret = code.secret)
        until("the first one is connected") { a.e.dao.contact(b.id)?.bond == Bond.FRIEND }
        c.e.chats.ask(code.user!!, code.who, key = code.key, secret = code.secret)
        until("the second one is a request") { a.e.dao.contact(c.id)?.bond == Bond.ASKING }
    }

    /** Until the other phone answered, the chat list showed another sign in another colour. */
    @Test fun whoInvitedIsShownWithTheirSignBeforeTheyAnswer() = runBlocking {
        val a = person("Host"); val b = person("Guest")
        a.e.account.setProfile("Host", "", mark = "2|10,10 20,20")
        val code = Invite.parse(a.e.account.friendCode(door = false).web(), "relayapp")!!
        a.down() // away
        b.e.chats.ask(code.user!!, code.who, key = code.key, secret = code.secret, mark = code.mark)
        val met = b.e.dao.contact(a.id)!!
        assertEquals(Bond.ASKED, met.bond); assertEquals(2, Mark.dye(met.mark)); assertEquals(2, Mark.lines(met.mark).single().size)
        a.up()
        until("their own word counts in the end") { b.e.dao.contact(a.id)?.run { bond == Bond.FRIEND && mark == "2|10,10 20,20" } == true }
    }

    @Test fun aLinkedPhoneGetsItsChatsAfterABreak() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        b.e.chats.send(a.id, "before")
        until("arrives") { a.text(b.id).any { it.body == "before" } }
        val n = Phone("Tablet").also { phones += it }
        n.e.account.beforeHandOver = { throw java.io.IOException("the connection broke") }
        val code = a.e.account.openLink()
        val joining = async { n.e.account.link(code) {} }
        val who = a.e.account.awaitNewcomer(code)!!
        a.e.account.admit(code, who, history = true)
        joining.await()
        assertTrue("nothing came yet", n.text(b.id).isEmpty())
        n.down(); n.up() // the app was closed and opened again
        until("the chats come with the next connection") { n.text(b.id).any { it.body == "before" } }
        assertEquals(null, n.e.tx { kv(Accounts.HANDING) })
    }

    // ---- the start

    @Test fun aSignUpWithoutAConnectionLeavesNothingHalfMade() = runBlocking {
        val door = relay.door()
        relay.down()
        val p = Phone("New phone").also { phones += it }
        val why = runCatching { p.e.account.join(door, "guest", "Guest") }.exceptionOrNull()
        assertEquals("told as what it is", Trouble.NETWORK, why?.let(Trouble::of))
        assertNull("no account on the phone", p.e.me.value)
        relay.up()
        p.e.account.join(door, "guest", "Guest"); p.online()
        assertEquals("guest", p.e.me.value!!.handle)
    }

    @Test fun aHandleThatIsTakenIsRefusedAndAnotherOneIsFree() = runBlocking {
        person("Host")
        val p = Phone("New phone").also { phones += it }
        assertEquals("handle_taken", (runCatching { p.e.account.join(relay.door(), "host", "Another Host") }.exceptionOrNull() as? Refused)?.code)
        assertNull(p.e.me.value)
        p.e.account.join(relay.door(), "host_two", "Another Host"); p.online()
        assertEquals("host_two", p.e.me.value!!.handle)
    }

    @Test fun deletingTheAccountWithoutAConnectionDeletesNothing() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        a.e.chats.send(b.id, "hello"); until("arrives") { b.text(a.id).size == 1 }
        val id = a.id
        relay.down()
        assertEquals(Trouble.NETWORK, runCatching { a.e.account.deleteAccount() }.exceptionOrNull()?.let(Trouble::of))
        assertEquals("still this account", id, a.e.me.value?.id)
        assertEquals("and its chats", 1, a.text(b.id).size)
        relay.up()
        b.e.chats.send(a.id, "still there?")
        until("and it goes on as before", 90) { a.text(b.id).any { it.body == "still there?" } }
    }

    // ---- finding and asking

    @Test fun aHandleIsFoundOnlyWhileItsOwnerAllowsIt() = runBlocking {
        val a = person("Host"); val b = person("Guest")
        suspend fun refused(h: String) = (runCatching { a.e.chats.find(h) }.exceptionOrNull() as? Refused)?.code
        assertEquals("nobody is found who did not ask for it", "not_found", refused("guest"))
        b.e.account.setHandle("guest", true)
        for (typed in listOf("guest", " @Guest ", "GUEST")) assertEquals(typed, b.id, a.e.chats.find(typed).accountId)
        assertEquals("a handle nobody has", "not_found", refused("nobody_here"))
        b.e.account.setHandle("guest", false)
        assertEquals("and no longer when it is switched off", "not_found", refused("guest"))
    }

    @Test fun bothAskAtTheSameMomentAndAreConnected() = runBlocking {
        val a = person("Host"); val b = person("Guest")
        listOf(async { a.e.chats.ask(b.id, "Guest") }, async { b.e.chats.ask(a.id, "Host") }).forEach { it.await() }
        until("connected without anybody answering") { a.e.dao.contact(b.id)?.bond == Bond.FRIEND && b.e.dao.contact(a.id)?.bond == Bond.FRIEND }
        a.e.chats.send(b.id, "hello"); b.e.chats.send(a.id, "hello too")
        until("and can write") { b.text(a.id).any { it.body == "hello" } && a.text(b.id).any { it.body == "hello too" } }
    }

    @Test fun askingAgainChangesNothing() = runBlocking {
        val a = person("Host"); val b = person("Guest")
        repeat(3) { a.e.chats.ask(b.id, "Guest") }
        until("the request arrives") { b.e.dao.contact(a.id)?.bond == Bond.ASKING }
        b.e.chats.answer(a.id, true)
        until("connected") { a.e.dao.contact(b.id)?.bond == Bond.FRIEND }
        a.e.chats.ask(b.id, "Guest") // a friend's invitation opened once more
        a.e.chats.send(b.id, "hello"); until("arrives") { b.text(a.id).any { it.body == "hello" } }
        assertEquals("still friends", Bond.FRIEND, a.e.dao.contact(b.id)!!.bond)
        for (p in listOf(a, b)) assertEquals("said once on ${p.name}", 1, p.e.dao.latest(if (p === a) b.id else a.id, 50).count { it.message.kind == MessageKind.NOTICE })
    }

    @Test fun nothingOfABlockedPersonComesThrough() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        b.e.chats.block(a.id, true)
        a.e.chats.send(b.id, "can you hear me")
        a.e.chats.postStory("My day", 0, null, 24, emptySet())
        a.e.chats.ask(b.id, "Guest")
        until("everything was handed over") { relay.count("queued") == 0 && a.e.dao.latest(b.id, 20).none { it.message.state == SendState.WAITING } }
        kotlinx.coroutines.delay(1_000)
        assertTrue("no message", b.text(a.id).none { it.body == "can you hear me" })
        assertTrue("no status", b.e.dao.storiesFlow(a.id, b.e.now()).first().isEmpty())
        assertEquals("still blocked", Bond.BLOCKED, b.e.dao.contact(a.id)!!.bond)
        b.e.chats.block(a.id, false)
        a.e.chats.send(b.id, "and now")
        until("after that it is as before") { b.text(a.id).any { it.body == "and now" } }
    }

    // ---- groups

    @Test fun whenTheLastAdminLeavesEveryPhoneNamesTheSameNewOne() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact")
        befriend(a, b); befriend(a, c)
        val g = a.e.chats.createGroup("Club", listOf(b.id, c.id))
        until("all are in") { b.e.dao.chat(g) != null && c.e.dao.chat(g) != null }
        a.e.chats.leave(g)
        suspend fun admins(p: Phone) = p.e.tx { members(g).filter { member(g, it)!!.admin } }
        until("both know who left") { listOf(b, c).all { p -> a.id !in p.e.tx { members(g) } } }
        assertEquals("exactly one", 1, admins(b).size)
        assertEquals("the same on both phones", admins(b), admins(c))
        val (boss, other) = if (admins(b).single() == b.id) b to c else c to b
        boss.e.chats.editGroup(g, "Club again", "")
        until("who may change the group") { other.e.dao.chat(g)?.title == "Club again" }
    }

    @Test fun whoWasRemovedWhileWritingReachesNobody() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Contact")
        befriend(a, b); befriend(a, c)
        val g = a.e.chats.createGroup("Club", listOf(b.id, c.id))
        until("all are in") { b.e.dao.chat(g) != null && c.e.dao.chat(g) != null }
        b.e.wanted.value = false; until("the writer has no connection") { b.e.online.value == Online.OFF }
        a.e.chats.removePerson(g, b.id)
        until("the others know") { b.id !in c.e.tx { members(g) } }
        b.e.chats.send(g, "written without knowing")
        b.e.wanted.value = true
        until("the writer learns it") { b.e.dao.chat(g)?.left == true }
        assertEquals("left", runCatching { b.e.chats.send(g, "again") }.exceptionOrNull()?.message)
        a.e.chats.send(g, "without the guest"); until("the group goes on") { c.text(g).any { it.body == "without the guest" } }
        kotlinx.coroutines.delay(1_500)
        assertTrue("nobody in the group sees it", (a.text(g) + c.text(g)).none { it.body == "written without knowing" })
        assertTrue("and nothing of the group reaches who is out", b.text(g).none { it.body == "without the guest" })
    }

    @Test fun aGroupHoldsAHundredPeopleAndNotOneMore() = runBlocking {
        val a = person("Host")
        val many = List(Engine.MAX_GROUP) { "account-$it".padEnd(26, 'x') }
        a.e.tx { many.forEach { put(Contact(it, "Guest", it.take(12), bond = Bond.FRIEND)) } }
        val chats = a.e.dao.chatListFlow().first().size
        assertEquals("too_many", runCatching { a.e.chats.createGroup("Everybody", many) }.exceptionOrNull()?.message)
        assertEquals("nothing half made", chats, a.e.dao.chatListFlow().first().size)
        val g = a.e.chats.createGroup("Nearly everybody", many.dropLast(1))
        assertEquals(Engine.MAX_GROUP, a.e.tx { members(g) }.size)
        assertEquals("too_many", runCatching { a.e.chats.addPeople(g, many.takeLast(1)) }.exceptionOrNull()?.message)
        assertEquals("the group is as it was", Engine.MAX_GROUP, a.e.tx { members(g) }.size)
    }
}
