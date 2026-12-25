package app.relay.core

import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What two phones of one person set at the same time, each without knowing of the other; and what follows a person to a new account. */
@RunWith(RobolectricTestRunner::class)
class LinkedEdgesTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it }

    /** The Host with a phone and a tablet, and the Guest. */
    private suspend fun three(): Triple<Phone, Phone, Phone> = kotlinx.coroutines.coroutineScope {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val g = b.e.chats.send(a.id, "hello")
        until("arrives") { a.e.dao.message(g) != null }
        val n = Phone("Tablet").also { phones += it }
        val code = a.e.account.openLink()
        val joining = async { n.e.account.link(code) {} }
        val who = a.e.account.awaitNewcomer(code)!!
        a.e.account.admit(code, who, history = true)
        joining.await(); n.online()
        until("copied") { n.e.dao.message(g) != null }
        n.over(relay)
        // One change each way: from here on both know of each other.
        a.e.chats.change(b.id) { it.copy(dye = 3) }
        until("the phone reaches the tablet") { n.e.dao.chat(b.id)?.dye == 3 }
        n.e.chats.change(b.id) { it.copy(dye = 4) }
        until("the tablet reaches the phone") { a.e.dao.chat(b.id)?.dye == 4 }
        Triple(a, b, n)
    }

    /** "On all your devices" is what the sheet says: emptied is emptied and deleted is deleted, on both. */
    @Test fun aChatDeletedOnOnePhoneIsDeletedOnTheOther() = runBlocking {
        val (a, b, n) = three()
        a.e.together.create(b.id, Shared.NOTE, "Recipe", "Rice")
        until("the note is on both") { n.e.tx { listsOf(b.id) }.size == 1 }
        a.e.chats.clear(b.id, false)
        until("emptied on both") { listOf(a, n).all { it.text(b.id).isEmpty() } }
        assertNotNull("the chat stays in both lists", n.e.dao.chat(b.id)); assertEquals("and its note", 1, n.e.tx { listsOf(b.id) }.size)
        val g = b.e.chats.send(a.id, "once more"); until("arrives on both") { listOf(a, n).all { it.e.dao.message(g) != null } }
        n.e.chats.clear(b.id, true)
        until("gone from both lists", why = { "the phone still has ${a.e.dao.chat(b.id)}" }) { listOf(a, n).all { it.e.dao.chat(b.id) == null } }
        assertEquals("with what they kept together", 0, a.e.tx { listsOf(b.id) }.size)
        assertNotNull("the contact stays", a.e.dao.contact(b.id))
    }

    /** A group is only taken off the list once this person has left it. */
    @Test fun aGroupIsNeverTakenOffTheOtherPhoneWhileOneIsInIt() = runBlocking {
        val (a, b, n) = three()
        val g = a.e.chats.createGroup("Trip", listOf(b.id))
        until("the group is on both") { n.e.dao.chat(g) != null }
        a.e.chats.clear(g, true) // no screen does this; another version of the app could
        val m = a.e.chats.send(b.id, "after it"); until("the tablet has taken it in") { n.e.dao.message(m) != null }
        assertNotNull("still in the list of the tablet", n.e.dao.chat(g))
    }

    /** It counts like a message, so it has to be read like one: once, for both phones, also when one of them was off. */
    @Test fun beingAddedToAGroupIsReadOnBothPhonesAtOnce() = runBlocking {
        val (a, b, n) = three()
        n.offline()
        val g = b.e.chats.createGroup("Trip", listOf(a.id))
        until("counted on the phone") { a.e.dao.chat(g)?.unread == 1 }
        Thread.sleep(50)
        a.e.chats.read(g)
        n.back()
        val m = a.e.chats.send(b.id, "after it"); until("the tablet has taken all in") { n.e.dao.message(m) != null }
        assertEquals("read on the tablet as well", 0, n.e.dao.chat(g)!!.unread)
    }

    @Test fun aChatHiddenOnOnePhoneIsNotBroughtBackByMutingItOnTheOther() = runBlocking {
        val (a, b, n) = three()
        n.offline()
        a.e.chats.change(b.id) { it.copy(locked = true, pinned = 5) } // hidden here, while the tablet is off
        Thread.sleep(20)
        n.e.chats.change(b.id) { it.copy(mutedUntil = Long.MAX_VALUE) } // and muted there, later
        n.back()
        fun Chat?.all() = this?.let { "hidden=$locked pinned=$pinned muted=${mutedUntil > 0}" }
        until("both phones have all three", why = { "phone ${a.e.dao.chat(b.id).all()}, tablet ${n.e.dao.chat(b.id).all()}" }) {
            listOf(a, n).all { p -> p.e.dao.chat(b.id)!!.let { it.locked && it.pinned == 5L && it.mutedUntil == Long.MAX_VALUE } }
        }
    }

    @Test fun theLaterOfTwoChangesOfTheSameThingWins() = runBlocking {
        val (a, b, n) = three()
        n.offline()
        a.e.chats.change(b.id) { it.copy(archived = true) }
        Thread.sleep(20)
        n.e.chats.change(b.id) { it.copy(archived = true) }; Thread.sleep(20); n.e.chats.change(b.id) { it.copy(archived = false, pinned = 9) }
        n.back()
        until("not archived, pinned, on both") { listOf(a, n).all { p -> p.e.dao.chat(b.id)!!.let { !it.archived && it.pinned == 9L } } }
    }

    @Test fun everyFolderOfAChatIsOnBothPhones() = runBlocking {
        val (a, b, n) = three()
        val work = a.e.chats.folder("Work", listOf(b.id)); val near = a.e.chats.folder("Near", emptyList())
        a.e.chats.folders(b.id, setOf(work, near))
        suspend fun Phone.names() = e.tx { foldersOf(b.id).let { ids -> folders().filter { it.id in ids }.map { it.name }.sorted() } }
        until("both folders hold it on the tablet", why = { "there: ${n.names()}" }) { n.names() == listOf("Near", "Work") }
        // Taken out of one on the tablet: the other stays, on both.
        n.e.chats.folders(b.id, setOf(n.e.tx { folders() }.first { it.name == "Near" }.id))
        until("only the one on the phone", why = { "there: ${a.names()}" }) { a.names() == listOf("Near") }
        assertEquals(listOf("Near"), n.names())
    }

    @Test fun anOlderAppThatKnowsOneFolderTakesNoneAway() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val work = a.e.chats.folder("Work", listOf(b.id)); val near = a.e.chats.folder("Near", emptyList())
        a.e.chats.folders(b.id, setOf(work, near))
        val later = a.e.now() + 1_000
        a.take(ChatLook(b.id, later, pinned = 3, folder = "Work"))
        val c = a.e.dao.chat(b.id)!!
        assertEquals("what it changed is taken over", 3L, c.pinned)
        assertEquals("both folders stay", setOf(work, near), a.e.tx { foldersOf(b.id) }.toSet())
        a.take(ChatLook(b.id, later + 1, pinned = 3, folder = ""))
        assertTrue("taken out there: taken out here", a.e.tx { foldersOf(b.id) }.isEmpty())
        // A look from before all this changes nothing.
        a.take(ChatLook(b.id, 1, pinned = 8, folder = "Work"))
        assertEquals(3L, a.e.dao.chat(b.id)!!.pinned)
    }
    private suspend fun Phone.take(l: ChatLook) = e.tx { with(e.mirror) { take(SyncLooks(chats = listOf(l))) } }

    @Test fun aStarTakenAwayLaterStaysAwayWhateverComesFirst() = runBlocking {
        val (a, b, n) = three()
        val g = b.e.chats.send(a.id, "keep this")
        until("on both") { a.e.dao.message(g) != null && n.e.dao.message(g) != null }
        n.offline()
        a.e.chats.star(listOf(a.e.dao.message(g)!!), true) // waits for the tablet
        Thread.sleep(20)
        n.e.chats.star(listOf(n.e.dao.message(g)!!), true); Thread.sleep(5)
        n.e.chats.star(listOf(n.e.dao.message(g)!!), false) // later, and without the internet
        n.back()
        val end = b.e.chats.send(a.id, "after it")
        until("everything has arrived") { a.e.dao.message(end) != null && n.e.dao.message(end) != null }
        until("no star on either", why = { "phone ${a.e.dao.message(g)!!.starred}, tablet ${n.e.dao.message(g)!!.starred}" }) { listOf(a, n).none { it.e.dao.message(g)!!.starred } }
        Thread.sleep(1_500)
        assertFalse(a.e.dao.message(g)!!.starred || n.e.dao.message(g)!!.starred)
    }

    @Test fun foldersAndRemindersFollowSomebodyToTheirNewAccount() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val f = a.e.chats.folder("Work", listOf(b.id))
        val r = a.e.together.remind(b.id, "Call", listOf(b.id), listOf(600), Repeat.DAILY, 0, java.time.LocalDate.now().toEpochDay(), 0)
        val new = "zzzzzzzznewaccount"
        a.e.tx { with(Moves) { rename(b.id, new, a.e) } }
        assertEquals("the folder holds the chat under its new address", listOf(new), a.e.tx { inFolder(f) })
        assertEquals("the reminder is for the same person", listOf(new), a.e.dao.nudge(r)!!.folk)
        assertEquals(new, a.e.dao.nudge(r)!!.chat)
        assertTrue(a.e.dao.chat(new) != null && a.e.dao.chat(b.id) == null)
    }
}
