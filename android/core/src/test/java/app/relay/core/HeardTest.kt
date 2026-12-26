package app.relay.core

import kotlinx.coroutines.async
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
import java.io.ByteArrayOutputStream

/** Who sent a voice message sees when it was listened to: as with reading, only where both want it so. */
@RunWith(RobolectricTestRunner::class)
class HeardTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it }
    private suspend fun Phone.has(g: String) = until("$name has it") { e.dao.message(g) != null }
    private suspend fun Phone.speak(chat: String): String = e.chats.send(chat, "", listOf(e.media.prepare(FileKind.VOICE, "audio/ogg", millis = 4_000, wave = "adg") { it.write(ByteArray(900)) }))
    private suspend fun Phone.heard(g: String) = e.chats.heardFlow(g).first()
    private fun Phone.kept() = e.dao.kvStarting(Chats.HEARD).size

    @Test fun theSenderHearsWhoListenedAndWhenOnce() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val g = a.speak(b.id); b.has(g)
        assertEquals("nobody yet", emptyMap<String, Long>(), a.heard(g))
        val from = b.e.now()
        b.e.chats.heard(g)
        assertEquals("the listener's phone knows it at once", setOf(b.id), b.heard(g).keys)
        until("the sender hears it") { b.id in a.heard(g) }
        val at = a.heard(g).getValue(b.id)
        assertTrue("at that time: $at from $from", at in from - 5_000..from + 20_000)
        until("whoever listened has read it") { a.e.dao.message(g)!!.state == SendState.READ }
        b.e.chats.heard(g)
        val h = b.e.chats.send(a.id, "and once more"); a.has(h)
        assertEquals("the first time counts", at, a.heard(g).getValue(b.id))
        a.e.chats.heard(g)
        assertEquals("one's own ear does not count", setOf(b.id), a.heard(g).keys)
    }

    @Test fun onlyVoiceMessagesOfOthersCount() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val t = a.e.chats.send(b.id, "only words"); b.has(t)
        b.e.chats.heard(t); b.e.chats.heard("nothing-with-this-name-22")
        assertEquals(0, b.kept())
        // Another app could name anything: words, somebody else's message, a message of another chat.
        val own = b.speak(a.id); a.has(own)
        b.e.tx { with(b.e) { post(Heard(listOf(t, own)), listOf(a.id)) } }
        val h = b.e.chats.send(a.id, "afterwards"); a.has(h)
        assertEquals("nothing is kept for them", 0, a.kept())
    }

    @Test fun withoutReadReceiptsNobodyHearsIt() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        b.e.save { it.copy(readReceipts = false) }
        val g = a.speak(b.id); b.has(g)
        b.e.chats.heard(g)
        assertEquals("the own phone knows", setOf(b.id), b.heard(g).keys)
        val h = b.e.chats.send(a.id, "a word"); a.has(h)
        assertEquals("the sender does not", 0, a.kept())
        assertEquals(SendState.DELIVERED, a.e.dao.message(g)!!.state)
        // The other way round: who sends none sees none.
        val k = b.speak(a.id); a.has(k); a.e.chats.heard(k)
        val m = a.e.chats.send(b.id, "a word back"); b.has(m)
        assertEquals("nor does who switched it off see the others'", emptyMap<String, Long>(), b.heard(k))
    }

    @Test fun inAGroupByEachOfThem() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Player"); befriend(a, b); befriend(a, c)
        val id = a.e.chats.createGroup("Rope makers", listOf(b.id, c.id))
        until("the group is there") { listOf(b, c).all { it.e.dao.chat(id) != null } }
        val g = a.speak(id); b.has(g); c.has(g)
        b.e.chats.heard(g)
        until("one listened") { a.heard(g).keys == setOf(b.id) }
        assertEquals("the third does not hear of it", emptyMap<String, Long>(), c.heard(g))
        c.e.chats.heard(g)
        until("both") { a.heard(g).keys == setOf(b.id, c.id) }
    }

    /** Deleted for everybody, or here only: what is known about it goes with it. */
    @Test fun itGoesWithTheMessage() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val g = a.speak(b.id); val h = a.speak(b.id); b.has(g); b.has(h)
        b.e.chats.heard(g); b.e.chats.heard(h)
        until("both heard") { a.kept() == 2 }
        a.e.chats.delete(listOf(a.e.dao.message(g)!!), true)
        until("gone on both") { a.kept() == 1 && b.kept() == 1 }
        a.e.chats.clear(b.id, false); b.e.chats.clear(a.id, false)
        assertEquals(0, a.kept()); assertEquals(0, b.kept())
    }

    /** The own tablet does not call new what the phone has played: also when the sender is told nothing. */
    @Test fun theOwnOtherPhoneKnows() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val old = b.speak(a.id); a.has(old); a.e.chats.heard(old)
        val n = Phone("Tablet").also { phones += it }
        val code = a.e.account.openLink()
        val joining = async { n.e.account.link(code) {} }
        val who = a.e.account.awaitNewcomer(code)!!
        a.e.account.admit(code, who, history = true)
        joining.await(); n.online(); n.has(old)
        assertEquals("it came along with the message", setOf(a.id), n.heard(old).keys)
        val g = b.speak(a.id); a.has(g); n.has(g)
        a.e.chats.heard(g)
        until("the tablet hears it") { n.heard(g).keys == setOf(a.id) }
        until("and the sender") { b.heard(g).keys == setOf(a.id) }
        a.e.save { it.copy(readReceipts = false) }
        val h = b.speak(a.id); a.has(h); n.has(h)
        n.e.save { it.copy(readReceipts = false) }; n.e.chats.heard(h)
        until("the phone hears it") { a.heard(h).keys == setOf(a.id) }
        val w = a.e.chats.send(b.id, "a word"); b.has(w)
        assertEquals("the sender is told nothing", emptyMap<String, Long>(), b.heard(h))
        // The other way: what the Host sent is heard by the Guest, and both of the Host's phones know.
        a.e.save { it.copy(readReceipts = true) }; n.e.save { it.copy(readReceipts = true) }
        val s = a.speak(b.id); b.has(s); n.has(s); b.e.chats.heard(s)
        until("both of the sender's phones") { listOf(a, n).all { it.heard(s).keys == setOf(b.id) } }
    }

    @Test fun aBackupKeepsIt() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val g = a.speak(b.id); b.has(g); b.e.chats.heard(g); until("heard") { b.id in a.heard(g) }
        a.e.account.setRecoveryKey(a.e.account.newRecoveryKey()); val key = a.e.account.recoveryKey()!!
        val file = ByteArrayOutputStream().also { a.e.account.backup(it, media = false) }.toByteArray()
        val c = Phone("New phone").also { phones += it }
        c.e.account.restore(file.inputStream(), key)
        assertEquals(a.heard(g), c.heard(g))
    }

    /** On the wire an app that does not know the word leaves it out: nothing in it says that it shows. */
    @Test fun anOlderAppLeavesItOut() {
        val text = json.encodeToString(Content.serializer(), Heard(listOf("a")))
        assertEquals("""{"t":"heard","ids":["a"]}""", text)
        assertNull(packetOf("""{"id":"x","at":1,"body":${text.replace("heard", "heardOfANewerApp")}}""".encodeToByteArray() + 0x80.toByte()))
        assertEquals("nobody is woken by it", Wake.NEVER, Wake.of(Heard(listOf("a"))))
    }
}
