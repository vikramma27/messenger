package app.relay.core

import java.io.ByteArrayOutputStream
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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

/** A status for one person: they get it and know it is for them, nobody else learns that it exists. */
@RunWith(RobolectricTestRunner::class)
class OnePersonTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()
    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }
    private suspend fun person(name: String, wired: Boolean = false) = relay.join(name, name.lowercase(), wired).also { phones += it }
    private suspend fun link(a: Phone): Phone = coroutineScope {
        val n = Phone("Tablet").also { phones += it }
        val code = a.e.account.openLink(); val joining = async { n.e.account.link(code) {} }
        a.e.account.admit(code, a.e.account.awaitNewcomer(code)!!, history = true); joining.await(); n.online(); n
    }
    private suspend fun Phone.saved(media: Boolean): Pair<ByteArray, String> {
        val key = e.account.newRecoveryKey(); e.account.setRecoveryKey(key)
        return ByteArrayOutputStream().also { e.account.backup(it, media) }.toByteArray() to key
    }
    private suspend fun three(): Triple<Phone, Phone, Phone> { val a = person("Host"); val b = person("Guest"); val c = person("Player"); befriend(a, b); befriend(a, c); return Triple(a, b, c) }
    private suspend fun Phone.put(text: String, only: String?) = e.chats.postStory(text, 0, null, 24, emptySet(), only = only)
    private suspend fun Phone.of(who: String) = e.dao.storiesFlow(who, e.now()).first()
    private suspend fun Phone.mark(guid: String) = e.tx { onlyFor(guid) }
    /** What [who] was sent before has come: then also what was sent before that. */
    private suspend fun after(a: Phone, who: Phone, word: String) { a.e.chats.send(who.id, word); until("$word arrives at ${who.name}") { who.text(a.id).any { it.body == word } } }

    @Test fun onlyThatPersonGetsItAndIsTold() = runBlocking {
        val (a, b, c) = three(); a.put("For you", b.id)
        until("there") { b.of(a.id).size == 1 }; val g = b.of(a.id).single().guid
        assertEquals("they see that it is for them", b.id, b.mark(g)); assertEquals("so do I", b.id, a.mark(g))
        after(a, c, "hello"); assertTrue("nothing at the other one", c.of(a.id).isEmpty()); assertNull(c.mark(g)); assertTrue(c.e.dao.storyGroupsAllFlow(c.e.now()).first().none { it.contact.id == a.id })
        a.put("For all", null); until("the next one is for all again") { c.of(a.id).size == 1 && b.of(a.id).size == 2 }; assertNull("without a mark", b.mark(c.of(a.id).single().guid))
        assertEquals("gone after 24 hours", 24 * 3_600_000L, b.e.dao.story(g)!!.let { it.expiresAt - it.at })
    }

    @Test fun theOthersAreNotToldWhenItIsDeleted() = runBlocking {
        val a = person("Host", wired = true); val b = person("Guest"); val c = person("Player"); befriend(a, b); befriend(a, c)
        a.put("For you", b.id); until("there") { b.of(a.id).size == 1 }; val g = b.of(a.id).single().guid
        a.offline(); a.e.chats.deleteStory(a.e.dao.story(g)!!) // without internet what goes out can be read before it goes
        assertEquals("only to that person", listOf(b.id), a.e.db.openHelper.readableDatabase.query("SELECT targets FROM Outbox WHERE packet LIKE '%$g%'").use { x -> buildList { while (x.moveToNext()) add(x.getString(0)) } })
        a.back(); until("gone there") { b.e.dao.story(g) == null }; assertNull("and its mark", b.mark(g)); assertNull(a.mark(g))
    }

    @Test fun whoSawItCountsOnlyWhenItWasForThem() = runBlocking {
        val (a, b, c) = three(); a.put("For you", b.id); until("there") { b.of(a.id).size == 1 }; val s = b.of(a.id).single()
        c.e.tx { with(c.e) { post(StorySeen(s.guid), listOf(a.id)) } }; after(c, a, "guessed"); assertTrue("somebody who guessed its name is no viewer", a.e.dao.viewersFlow(s.guid).first().isEmpty())
        b.e.chats.seenStory(s); until("seen by the one") { a.e.dao.viewersFlow(s.guid).first().singleOrNull()?.contact?.id == b.id }
        b.e.chats.send(a.id, "Thank you"); until("the answer comes into their chat") { a.text(b.id).any { it.body == "Thank you" } }
    }

    @Test fun whatNamesSomebodyElseIsNotShown() = runBlocking {
        val (a, b, c) = three(); a.e.tx { with(a.e) { post(StoryPost("Not yours", only = b.id), listOf(c.id)) } }
        after(a, c, "later"); assertTrue(c.of(a.id).isEmpty())
    }

    @Test fun blockedMeanwhileItIsTakenBack() = runBlocking {
        val (a, b, c) = three(); a.put("For you", b.id); a.put("For all", null); until("there") { b.of(a.id).size == 2 && c.of(a.id).size == 1 }
        a.e.chats.block(b.id, true); assertEquals("here only the one for all is left", listOf("For all"), a.of(a.id).map { it.text })
        until("gone at that person") { b.of(a.id).map { it.text } == listOf("For all") }
        assertTrue("a blocked person cannot be chosen", runCatching { a.put("Again", b.id) }.exceptionOrNull()?.message == "not_connected"); assertEquals("and then nobody gets it", 1, a.of(a.id).size)
    }

    @Test fun removedMeanwhileItIsTakenBack() = runBlocking {
        val (a, b, _) = three(); a.put("For you", b.id); until("there") { b.of(a.id).size == 1 }
        a.e.chats.remove(b.id); assertTrue(a.of(a.id).isEmpty()); until("gone there, too") { b.of(a.id).isEmpty() && b.e.dao.contact(a.id)?.bond == Bond.STRANGER }
    }

    @Test fun writtenWithoutInternetItGoesLaterAndDeletedBeforeThatNever() = runBlocking {
        val a = person("Host", wired = true); val b = person("Guest"); befriend(a, b); a.offline()
        a.put("First", b.id); a.put("Second", b.id); a.e.chats.deleteStory(a.of(a.id).single { it.text == "First" })
        a.back(); until("the second arrives") { b.of(a.id).isNotEmpty() }; after(a, b, "both"); assertEquals(listOf("Second"), b.of(a.id).map { it.text }); assertEquals(b.id, b.mark(b.of(a.id).single().guid))
    }

    @Test fun theSecondPhoneAndABackupKnowForWhomItIs() = runBlocking {
        val (a, b, _) = three(); a.put("Before", b.id); val n = link(a)
        until("came along") { n.of(a.id).size == 1 }; assertEquals(b.id, n.mark(n.of(a.id).single().guid))
        a.put("After", b.id); until("the new one, too") { n.of(a.id).size == 2 }; assertTrue(n.of(a.id).all { runBlocking { n.mark(it.guid) } == b.id })
        until("both there") { b.of(a.id).size == 2 }; n.e.chats.deleteStory(n.of(a.id).first { it.text == "After" }); until("deleted from there, everywhere") { b.of(a.id).size == 1 && a.of(a.id).size == 1 }
        val (file, key) = a.saved(false); val g = a.of(a.id).single().guid; a.close(); phones -= a
        val r = Phone("New phone").also { phones += it }; r.e.account.restore(file.inputStream(), key); assertEquals("in the backup", b.id, r.mark(g))
    }
}
