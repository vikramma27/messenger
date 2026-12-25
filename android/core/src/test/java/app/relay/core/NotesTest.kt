package app.relay.core

import androidx.paging.PagingSource
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Notes to oneself: what is chosen for the cloth and for the list is the same, and every own device knows what is done. */
@RunWith(RobolectricTestRunner::class)
class NotesTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun Phone.page(what: Int) = (e.dao.notesPage(id, what).load(PagingSource.LoadParams.Refresh(null, 200, false)) as PagingSource.LoadResult.Page).data.map { it.message.guid }
    private suspend fun Phone.notes() = e.dao.notesFlow(id).first()

    @Test fun tagsAreWordsOfEveryScript() {
        assertEquals(listOf("ideas"), Notes.tags("Paint the door #ideas."))
        assertEquals(listOf("ideas", "home"), Notes.tags("#Ideas, and (#home)"))
        assertEquals("Tamil with its vowel signs", listOf("யோசனை"), Notes.tags("கதவு #யோசனை"))
        assertEquals(listOf("2027plan"), Notes.tags("#2027plan"))
        for (none in listOf("Nr. #12", "C# is a language", "https://example.org/a#part", "a#b", "##", "# word", "&#39;", "")) assertEquals(none, emptyList<String>(), Notes.tags(none))
        assertEquals("a very long word ends somewhere", 40, Notes.tags("#" + "a".repeat(90)).single().length)
    }

    @Test fun theClothAndTheListChooseTheSame() = runBlocking {
        val a = relay.join("Host", "host").also { phones += it }
        val me = a.id
        val said = listOf("Lamp oil", "http://example.org/a", "Look at HTTPS://EXAMPLE.ORG", "http without the rest", "#ideas and more", "Two\nlines", "").filter { it.isNotEmpty() }.map { a.e.chats.send(me, it) }
        val kinds = listOf(FileKind.IMAGE, FileKind.VIDEO, FileKind.VOICE, FileKind.AUDIO, FileKind.FILE, FileKind.STICKER)
        a.e.tx {
            kinds.forEachIndexed { i, k -> val g = "file$i"; add(Message(guid = g, chat = me, sender = me, mine = true, at = a.e.now() + i, body = if (i % 2 == 0) "" else "http://example.org with a file")); add(FileRow(message = g, kind = k, mime = "x/y", size = 1, key = "")) }
            add(Message(guid = "place", chat = me, sender = me, mine = true, at = a.e.now() + 20, kind = MessageKind.PLACE))
            add(Message(guid = "told", chat = me, sender = me, mine = true, at = a.e.now() + 21, kind = MessageKind.NOTICE))
            add(Message(guid = "gone", chat = me, sender = me, mine = true, at = a.e.now() + 22, deleted = true))
            add(Message(guid = "away", chat = me, sender = me, mine = true, at = a.e.now() + 23, away = 5))
        }
        a.e.chats.react(a.e.dao.message(said[0])!!, Notes.DONE); a.e.chats.react(a.e.dao.message(said[1])!!, "\u2764\uFE0F")
        a.e.chats.pin(a.e.dao.message(said[2])!!, true)
        // The service's clock takes the place of the phone's when a note is accepted; until then the order may still change.
        until("every note is accepted") { said.all { a.e.dao.message(it)!!.state == SendState.SENT } }
        val all = a.notes()
        assertEquals("no notices, nothing deleted", said.size + kinds.size + 1, all.size)
        for (what in listOf(Notes.ALL, Notes.OPEN, Notes.DONE_ONLY, Notes.PINNED, Notes.WORDS, Notes.LINKS, Notes.LOOKS, Notes.SOUNDS, Notes.FILES, Notes.CARDS))
            assertEquals("choice $what", all.filter { it.fits(what, "") }.map { it.guid }, a.page(what))
        assertEquals(listOf(said[0]), a.page(Notes.DONE_ONLY)); assertEquals(listOf(said[2]), a.page(Notes.PINNED)); assertEquals(listOf("place"), a.page(Notes.CARDS))
        assertEquals(setOf(said[1], said[2]), a.page(Notes.LINKS).toSet())
        assertEquals(3, a.page(Notes.LOOKS).size); assertEquals(2, a.page(Notes.SOUNDS).size); assertEquals(1, a.page(Notes.FILES).size)
        assertEquals("every note is of one kind", all.size, listOf(Notes.WORDS, Notes.LINKS, Notes.LOOKS, Notes.SOUNDS, Notes.FILES, Notes.CARDS).sumOf { a.page(it).size })
        assertEquals(listOf(said[4]), all.filter { it.fits(Notes.TAGGED, "ideas") }.map { it.guid })
        assertEquals(listOf(said[4]), (a.e.dao.notesNamed(me, listOf(said[4])).load(PagingSource.LoadParams.Refresh(null, 200, false)) as PagingSource.LoadResult.Page).data.map { it.message.guid })
    }

    @Test fun aNoteIsChangedAlwaysAndAMessageForADay() = runBlocking {
        val a = relay.join("Host", "host").also { phones += it }; val b = relay.join("Guest", "guest").also { phones += it }; befriend(a, b)
        val note = a.e.chats.send(a.id, "Lamp oil"); val word = a.e.chats.send(b.id, "Lamp oil")
        a.e.tx { for (g in listOf(note, word)) update(message(g)!!.copy(at = a.e.now() - 40 * 24 * 3_600_000L)) }
        assertTrue(a.e.chats.mayEdit(a.e.dao.message(note)!!)); assertFalse(a.e.chats.mayEdit(a.e.dao.message(word)!!))
        a.e.chats.edit(a.e.dao.message(note)!!, "Lamp oil and wicks")
        assertEquals("Lamp oil and wicks", a.e.dao.message(note)!!.body)
        assertTrue("too late for others", runCatching { a.e.chats.edit(a.e.dao.message(word)!!, "Wicks") }.exceptionOrNull()?.message == "too_late")
    }

    @Test fun notesDoNotVanishBecauseNewChatsDo() = runBlocking {
        val a = relay.join("Host", "host").also { phones += it }
        a.e.save { it.copy(timer = 60) }
        val g = a.e.chats.send(a.id, "Lamp oil")
        assertEquals(0, a.e.dao.chat(a.id)!!.timer); assertEquals(0, a.e.dao.message(g)!!.timer)
    }

    @Test fun everyOwnDeviceKnowsWhatIsKeptAndDone() = runBlocking {
        val a = relay.join("Host", "host").also { phones += it }
        val g = a.e.chats.send(a.id, "Lamp oil #home")
        val n = Phone("Tablet").also { phones += it }
        val code = a.e.account.openLink()
        val joining = async { n.e.account.link(code) {} }
        val who = a.e.account.awaitNewcomer(code)!!
        a.e.account.admit(code, who, history = true)
        joining.await(); n.online()
        until("the note is on the tablet") { n.e.dao.message(g) != null }
        n.over(relay)
        a.e.chats.react(a.e.dao.message(g)!!, Notes.DONE)
        until("done there too", why = { "${n.notes()}" }) { n.notes().single().done }
        n.e.chats.react(n.e.dao.message(g)!!, null)
        until("and open again here") { !a.notes().single().done }
        val h = n.e.chats.send(n.id, "Written on the tablet")
        until("comes to the phone") { a.notes().map { it.guid } == listOf(h, g) }
        n.e.tx { update(message(g)!!.copy(at = message(g)!!.at - 0)) }
        n.e.chats.edit(n.e.dao.message(g)!!, "Lamp oil and wicks #home")
        until("changed on both") { a.e.dao.message(g)?.body == "Lamp oil and wicks #home" }
    }
}
