package app.relay.core

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The service forgets a file once everybody has it. After that the phones of a chat help each other, however old it is. */
@RunWith(RobolectricTestRunner::class)
class OldFilesTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()
    private val bytes = ByteArray(300_000) { (it * 7).toByte() }

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it }
    private suspend fun Phone.video(once: Boolean = false) = e.media.prepare(FileKind.VIDEO, "video/mp4", "clip.mp4", once = once) { it.write(bytes) }
    private fun Phone.file(guid: String) = e.dao.files(guid).single()
    private suspend fun Phone.has(guid: String) = until("$name has the file") { e.dao.files(guid).singleOrNull()?.state == FileState.READY }
    private suspend fun Phone.loses(guid: String) { e.media.free(listOf(file(guid))); assertEquals(FileState.REMOTE, file(guid).state); assertNull(file(guid).path) }
    private fun Phone.content(guid: String) = e.media.open(file(guid)).use { it.readBytes() }
    private suspend fun Phone.offline() { e.wanted.value = false; until("$name is offline") { e.online.value == Online.OFF } }
    private suspend fun Phone.back() { e.wanted.value = true; online() }

    /** "Free up space" must not take the file of a message that has not gone yet: it would go without it, and nobody has it. */
    @Test fun aFileThatHasNotGoneYetStays() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        a.offline()
        val g = a.e.chats.send(b.id, "look", listOf(a.video()))
        a.e.media.free(listOf(a.file(g)))
        assertNotNull("kept while it waits", a.file(g).path)
        a.back()
        b.has(g)
        assertArrayEquals(bytes, b.content(g))
    }

    /** The storage page counts only what is whole on this phone: a download that failed half-way holds a place but no file. */
    @Test fun storageCountsOnlyWhatIsReallyHere() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val g = a.e.chats.send(b.id, "look", listOf(a.video()))
        b.has(g)
        assertTrue(b.e.dao.storageFlow().first() > 0)
        b.e.tx { update(b.file(g).copy(state = FileState.FAILED)) }
        assertEquals(0L, b.e.dao.storageFlow().first())
        assertTrue(b.e.dao.heavyFlow(null, 0, 0).first().isEmpty())
        assertTrue(b.e.dao.sizesFlow(true).first().isEmpty())
    }

    @Test fun theServiceForgetsWhatEverybodyHasAndTheOtherPhoneSendsItAgain() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val g = a.e.chats.send(b.id, "look", listOf(a.video()))
        b.has(g)
        until("the service has forgotten it") { relay.count("blobs") == 0 && b.e.dao.held().isEmpty() }
        assertEquals("", b.file(g).blob)

        // The one who got it lost it, then the one who sent it.
        for (p in listOf(b, a)) {
            p.loses(g)
            assertEquals(FileState.ASKED, p.e.media.fetch(p.file(g).id))
            p.has(g)
            assertArrayEquals(bytes, p.content(g))
            until("and forgotten again") { relay.count("blobs") == 0 }
        }
        assertTrue("nothing left over", listOf(a, b).all { it.e.dao.againRows().isEmpty() && it.e.dao.question(it.file(g).id) == null })
        assertEquals("nothing of this shows in the chat", listOf("look"), b.text(a.id).map { it.body })
    }

    @Test fun itComesAsSoonAsAPhoneThatHasItIsOnline() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val g = a.e.chats.send(b.id, "", listOf(a.video()))
        b.has(g)
        until("forgotten") { relay.count("blobs") == 0 }
        b.loses(g)
        a.offline()
        assertEquals(FileState.ASKED, b.e.media.fetch(b.file(g).id))
        val asked = b.e.dao.question(b.file(g).id)!!.at
        assertEquals("a second tap asks nobody again", FileState.ASKED, b.e.media.fetch(b.file(g).id))
        assertEquals(asked, b.e.dao.question(b.file(g).id)!!.at)
        // The question also survives a restart of the app that asked.
        b.down(); b.up(); b.online()
        assertEquals(FileState.ASKED, b.file(g).state)
        a.back()
        b.has(g)
        assertArrayEquals(bytes, b.content(g))
    }

    @Test fun inAGroupAnybodyCanHelpAndNobodyIsAnAnswerToo() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Player"); befriend(a, b); befriend(a, c)
        val id = a.e.chats.createGroup("Family group", listOf(b.id, c.id))
        until("group") { listOf(b, c).all { it.e.dao.chat(id) != null } }
        val g = a.e.chats.send(id, "", listOf(a.video()))
        b.has(g); c.has(g)
        until("forgotten") { relay.count("blobs") == 0 }
        // The sender is away and another member has it.
        a.offline(); b.loses(g)
        assertEquals(FileState.ASKED, b.e.media.fetch(b.file(g).id))
        b.has(g)
        assertArrayEquals(bytes, b.content(g))
        a.back()
        // Now all three lose it: everybody says no, and that is what the phone shows.
        listOf(a, b, c).forEach { it.loses(g) }
        b.e.media.fetch(b.file(g).id)
        until("nobody has it") { b.file(g).state == FileState.GONE }
        assertEquals(FileState.GONE, b.e.media.fetch(b.file(g).id))
        // Somebody who left the group gets nothing from it any more.
        val h = a.e.chats.send(id, "", listOf(a.video()))
        c.has(h)
        a.e.chats.removePerson(id, c.id)
        until("removed") { c.e.dao.chat(id)!!.left }
        c.loses(h)
        assertEquals(FileState.GONE, c.e.media.fetch(c.file(h).id))
    }

    /** Whoever deleted their account cannot say that it is not there: then nobody has it, and it is not looked for without end. */
    @Test fun whoseAccountIsGoneIsNotWaitedFor() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Player"); befriend(a, b); befriend(a, c)
        val id = a.e.chats.createGroup("Family group", listOf(b.id, c.id)); until("both are in") { listOf(b, c).all { it.e.dao.chat(id) != null } }
        val g = a.e.chats.send(id, "look", listOf(a.video())); b.has(g); c.has(g)
        until("the service has forgotten it") { relay.count("blobs") == 0 }
        c.e.account.deleteAccount(); b.loses(g); a.loses(g)
        assertEquals(FileState.ASKED, b.e.media.fetch(b.file(g).id))
        until("it says that nobody has it", 40, { b.e.tx { "${question(b.file(g).id)}" } }) { b.file(g).state == FileState.GONE }
        assertTrue("whoever is gone still stands in the group here", c.id in b.e.tx { members(id) })
    }

    /** The phone that promised to send it is gone with its account: the next one that has it is told to, or nobody has it. */
    @Test fun whoPromisedItAndIsGoneIsNotWaitedFor() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Player"); befriend(a, b); befriend(a, c)
        val id = a.e.chats.createGroup("Family group", listOf(b.id, c.id)); until("both are in") { listOf(b, c).all { it.e.dao.chat(id) != null } }
        val g = a.e.chats.send(id, "look", listOf(a.video())); b.has(g); c.has(g)
        until("the service has forgotten it") { relay.count("blobs") == 0 }
        b.offline(); b.loses(g); val f = b.file(g); val host = "${a.id}.${a.e.me.value!!.device}"; val gone = "${c.id}.${c.e.me.value!!.device}"
        fun promised(yes: String, no: String) = Ask(f.id, b.e.now(), "${a.id},${c.id}", yes, no, gone, b.e.now())
        b.e.tx { update(f.copy(state = FileState.ASKED)); put(promised("$gone $host", "")); with(b.e.finder) { gone(Want(g, f.hash, 1), listOf(c.id)) } }
        assertEquals("the other one is told to", host, b.e.tx { question(f.id) }!!.source); assertEquals(FileState.ASKED, b.file(g).state)
        b.e.tx { put(promised(gone, host)); with(b.e.finder) { gone(Want(g, f.hash, 1), listOf(c.id)) } }
        assertEquals("nobody is left who has it", FileState.GONE, b.file(g).state)
    }

    @Test fun onlyForThoseWhoGotItAndNeverWhatWasToBeSeenOnce() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Player"); befriend(a, b); befriend(a, c)
        val once = a.e.chats.send(b.id, "", listOf(a.video(once = true)))
        val g = a.e.chats.send(b.id, "", listOf(a.video()))
        b.has(g)
        until("only what waits to be opened once is there") { relay.count("blobs") == 1 }
        assertEquals(FileState.READY, b.e.media.fetch(b.file(once).id))
        until("and it goes when it was opened") { relay.count("blobs") == 0 }
        b.e.media.burn(b.file(once))
        assertEquals(FileState.GONE, b.e.media.fetch(b.file(once).id))
        // Somebody outside the chat asks for both with the right ids, and the other person for the photo that is over.
        val hash = a.file(g).hash; val secret = a.file(once).hash
        c.e.tx { with(c.e) { listOf(0, 1).forEach { d -> post(Want(g, hash, d), listOf(a.id)); post(Want(once, secret, d), listOf(a.id)) } } }
        b.e.tx { with(b.e) { listOf(0, 1).forEach { d -> post(Want(once, secret, d), listOf(a.id)) } } }
        c.e.chats.send(a.id, "asked"); b.e.chats.send(a.id, "asked")
        until("both questions were read") { a.text(b.id).any { it.body == "asked" } && a.text(c.id).any { it.body == "asked" } }
        delay(500)
        assertEquals(0, relay.count("blobs"))
        assertTrue(a.e.dao.againRows().isEmpty())
        // A message deleted for everybody takes its file along, also from the service.
        b.offline()
        val h = a.e.chats.send(b.id, "", listOf(a.video()))
        until("sent") { a.e.dao.message(h)!!.state == SendState.SENT && relay.count("blobs") == 1 }
        a.e.chats.delete(listOf(a.e.dao.message(h)!!), everywhere = true)
        until("gone from the service") { relay.count("blobs") == 0 }
    }

    /** Abroad on another company's network a voice message comes by itself, a photo waits for a touch or for the time at home. */
    @Test fun abroadOnlyVoiceMessagesLoadByThemselves() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        b.e.media.metered = { true }; b.e.media.roaming = { true }
        suspend fun sent(kind: Int, type: String): String = a.e.chats.send(b.id, "", listOf(a.e.media.prepare(kind, type, millis = if (kind == FileKind.VOICE) 3_000L else 0L) { it.write(ByteArray(5_000) { 7 }) }))
        val photo = sent(FileKind.IMAGE, "image/jpeg"); val touched = sent(FileKind.IMAGE, "image/jpeg"); val voice = sent(FileKind.VOICE, "audio/ogg")
        b.has(voice)
        assertEquals("the photo waits", FileState.REMOTE, b.file(photo).state)
        b.e.media.fetch(b.file(touched).id); b.has(touched)
        b.offline(); b.back()
        delay(1_500)
        assertEquals("a new line changes nothing abroad", FileState.REMOTE, b.file(photo).state)
        b.e.media.roaming = { false }
        b.offline(); b.back() // home again
        b.has(photo)
    }

    @Test fun bigFilesForOthersWaitForWifi() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val g = a.e.chats.send(b.id, "", listOf(a.video()))
        b.has(g)
        until("forgotten") { relay.count("blobs") == 0 }
        b.loses(g)
        a.e.media.metered = { true }
        b.e.media.fetch(b.file(g).id)
        until("promised") { a.e.dao.againRows().singleOrNull()?.let { it.nextAt > a.e.now() } == true }
        until("known where it comes from") { b.e.media.source(b.file(g).id) == a.id }
        assertEquals(FileState.ASKED, b.file(g).state)
        a.e.media.metered = { false }
        a.offline(); a.back() // the phone changes to another network
        b.has(g)
        // Somebody who was blocked between the question and the answer gets nothing.
        b.loses(g)
        a.e.media.metered = { true }
        b.e.media.fetch(b.file(g).id)
        until("promised again") { a.e.dao.againRows().singleOrNull()?.let { it.nextAt > a.e.now() } == true }
        a.e.chats.block(b.id, true)
        a.e.media.metered = { false }
        a.offline(); a.back()
        until("dropped") { a.e.dao.againRows().isEmpty() }
        assertEquals(0, relay.count("blobs"))
        assertEquals(FileState.ASKED, b.file(g).state)
    }

    @Test fun theSenderLoadingItAgainTakesItFromNobody() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        b.offline()
        val g = a.e.chats.send(b.id, "", listOf(a.video()))
        until("sent") { a.e.dao.message(g)!!.state == SendState.SENT }
        a.loses(g)
        assertEquals(FileState.READY, a.e.media.fetch(a.file(g).id))
        until("said so") { a.e.dao.held().isEmpty() }
        assertEquals("still there for the other one", 1, relay.count("blobs"))
        b.back()
        b.has(g)
        until("forgotten") { relay.count("blobs") == 0 }
    }

    @Test fun aFileWaitsForSomebodyWhoIsHeldBack() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Player"); befriend(a, b); befriend(a, c)
        val id = a.e.chats.createGroup("Family group", listOf(b.id, c.id))
        until("group") { listOf(b, c).all { it.e.dao.chat(id) != null } }
        a.e.tx { put(contact(c.id)!!.copy(changedAt = a.e.now())) } // another key, not looked at yet
        val g = a.e.chats.send(id, "", listOf(a.video(once = true)))
        until("the first has it") { b.e.dao.files(g).size == 1 }
        assertEquals(FileState.READY, b.e.media.fetch(b.file(g).id))
        until("said so") { b.e.dao.held().isEmpty() }
        assertEquals("not forgotten", 1, relay.count("blobs"))
        a.e.acceptIdentity(c.id, verified = false)
        until("the second gets the message") { c.e.dao.files(g).size == 1 }
        assertEquals(FileState.READY, c.e.media.fetch(c.file(g).id))
        assertArrayEquals(bytes, c.content(g))
    }

    @Test fun aSecondPhoneGetsOldFilesFromTheFirst() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val g = b.e.chats.send(a.id, "", listOf(b.video()))
        a.has(g)
        until("forgotten") { relay.count("blobs") == 0 }
        b.offline() // only the own first phone can help
        val code = a.e.account.openLink()
        val n = Phone("Tablet").also { phones += it }
        val joining = async { n.e.account.link(code) {} }
        a.e.account.admit(code, a.e.account.awaitNewcomer(code)!!, history = true)
        joining.await()
        n.online()
        n.has(g) // recent ones come by themselves
        assertArrayEquals(bytes, n.content(g))
        b.back()
        // A file for a person with two phones stays until both have it.
        n.offline()
        val h = b.e.chats.send(a.id, "", listOf(b.video()))
        a.has(h)
        until("the first phone has said so") { a.e.dao.held().isEmpty() }
        assertEquals(1, relay.count("blobs"))
        n.back()
        n.has(h)
        until("forgotten") { relay.count("blobs") == 0 }
    }

    @Test fun aWrongFileIsNotTakenAndAskedForAgain() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val g = a.e.chats.send(b.id, "", listOf(a.video()))
        b.has(g)
        until("forgotten") { relay.count("blobs") == 0 }
        b.loses(g)
        // The other phone answers with something else under the name of this file.
        val f = b.file(g)
        val other = a.e.files.store { it.write(ByteArray(1000)) }
        val blob = a.e.net().createBlob(a.e.files.file(other.path).length(), b.id, b.e.need().device).also { a.e.net().upload(it, a.e.files.file(other.path)) {} }
        a.offline()
        assertEquals(FileState.ASKED, b.e.media.fetch(f.id))
        b.e.tx { with(b.e.finder) { found(a.id, 1, Have(g, f.hash, b.e.need().device, true, blob)) } }
        until("refused") { b.file(g).state == FileState.FAILED }
        assertEquals("", b.file(g).blob)
        a.back()
        assertEquals(FileState.ASKED, b.e.media.fetch(f.id))
        b.has(g)
        assertArrayEquals(bytes, b.content(g))
        assertNotNull(b.file(g).path)
    }

    @Test fun picturesOfPeopleStayForThoseWhoComeLater() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        a.e.account.setProfile("Host", "", a.e.media.prepare(FileKind.IMAGE, "image/jpeg") { it.write(bytes, 0, 5000) })
        until("picture") { b.e.dao.contact(a.id)!!.avatar != null }
        val before = a.e.need().avatar!!.blob
        a.e.tx { dropKv("pictures") } // as if weeks had passed
        a.offline(); a.back()
        until("put there anew") { a.e.need().avatar!!.blob != before }
        val c = person("Player"); befriend(a, c)
        until("the newcomer sees it") { c.e.dao.contact(a.id)!!.avatar != null }
    }
}
