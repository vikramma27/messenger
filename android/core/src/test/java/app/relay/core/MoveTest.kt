package app.relay.core

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream

/** Backup, a new phone, and a second phone. */
@RunWith(RobolectricTestRunner::class)
class MoveTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it }
    private fun phone(name: String) = Phone(name).also { phones += it }

    @Test fun aBackupBringsEverythingBack() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val photo = a.e.media.prepare(FileKind.IMAGE, "image/jpeg") { it.write(ByteArray(200_000) { 5 }) }
        val g = a.e.chats.send(b.id, "remember", listOf(photo))
        a.e.chats.createGroup("Family group", listOf(b.id))
        a.e.save { it.copy(theme = Theme.DARK, introDone = true, backupFolder = "content://the/old/phone", backupLast = 5) }
        until("sent") { a.e.dao.message(g)!!.state == SendState.DELIVERED && a.e.dao.outboxFlow().first() == 0 }
        val digits = a.e.tx { a.e.crypto.safety(a.id, b.id)!!.digits }
        val key = a.e.account.newRecoveryKey()
        a.e.account.setRecoveryKey(key)
        val file = ByteArrayOutputStream().also { a.e.account.backup(it, media = true) }.toByteArray()
        assertFalse("nothing readable in the file", String(file, Charsets.ISO_8859_1).contains("remember"))
        val lost = a.id
        a.close(); phones -= a

        val n = phone("New phone")
        fun nothingLeft() = runBlocking { n.e.tx { kv(Engine.ME) == null && chats().isEmpty() && friends().isEmpty() } }
        assertTrue(runCatching { n.e.account.restore(file.inputStream(), n.e.account.newRecoveryKey()) }.isFailure)
        assertTrue(nothingLeft())
        for (damaged in listOf(file.copyOf(file.size - 1), file.clone().also { it[file.size / 2] = (it[file.size / 2] + 1).toByte() })) {
            assertTrue(runCatching { n.e.account.restore(damaged.inputStream(), key) }.isFailure)
            assertTrue(nothingLeft())
        }
        n.e.account.restore(file.inputStream(), key.lowercase().chunked(5).joinToString("-"))
        n.online()
        assertEquals(lost, n.id)
        assertEquals("remember", n.text(b.id).single().body)
        assertEquals(Theme.DARK, n.e.settings.value.theme)
        n.e.settings.value.let { assertFalse("the new phone asks for its own permissions", it.introDone); assertEquals("", it.backupFolder); assertEquals(0, it.backupLast) }
        assertEquals(1, n.e.chats.search("remember").size)
        assertArrayEquals(ByteArray(200_000) { 5 }, n.e.media.open(n.e.dao.files(g).single()).use { it.readBytes() })
        assertEquals("same safety number: friends see no change", digits, n.e.tx { n.e.crypto.safety(n.id, b.id)!!.digits })

        b.e.chats.send(n.id, "welcome back")
        until("reaches the new phone") { n.text(b.id).any { it.body == "welcome back" } }
        n.e.chats.send(b.id, "thanks")
        until("and back") { b.text(n.id).any { it.body == "thanks" } }
        assertTrue("no warning", b.e.dao.latest(n.id, 50).none { it.message.extra.contains("\"key\"") })
    }

    @Test fun withoutMediaTheFilesComeFromTheOtherPhones() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val f = b.e.media.prepare(FileKind.FILE, "text/plain", "note.txt") { it.write("text".encodeToByteArray()) }
        val g = b.e.chats.send(a.id, "", listOf(f))
        until("here") { a.e.dao.files(g).singleOrNull()?.state == FileState.READY }
        a.e.account.setRecoveryKey(a.e.account.newRecoveryKey())
        val file = ByteArrayOutputStream().also { a.e.account.backup(it, media = false) }.toByteArray()
        val key = a.e.account.recoveryKey()!!
        val n = phone("New phone")
        n.e.account.restore(file.inputStream(), key)
        n.online()
        val r = n.e.dao.files(g).single()
        // The service has forgotten the file; the other person's phone still has it and sends it again by itself.
        until("here again") { n.e.dao.file(r.id)!!.state == FileState.READY }
        assertEquals("text", n.e.media.open(n.e.dao.file(r.id)!!).use { it.readBytes().decodeToString() })
        until("the old phone is told") { a.e.online.value == Online.OFF && !a.e.wanted.value }
    }

    @Test fun aSecondPhoneJoinsWithACode() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        a.e.chats.send(b.id, "before")
        until("before") { b.text(a.id).size == 1 }

        val code = a.e.account.openLink()
        val scanned = Accounts.LinkCode.parse(code.text("relayapp"), "relayapp")!!
        assertEquals("the name of the server is not part of the code", code.copy(server = code.server.copy(name = "")), scanned)
        val n = phone("Tablet")
        var shown = ""
        val joining = async { n.e.account.link(scanned) { shown = it } }
        val who = a.e.account.awaitNewcomer(code)!!
        until("code shown") { shown.isNotEmpty() }
        assertEquals("both show the same", who.check, shown)
        assertEquals("Tablet", who.name)
        a.e.account.admit(code, who, history = true)
        joining.await()
        n.online()
        assertEquals(a.id, n.id)
        assertEquals("before", n.text(b.id).single().body)

        b.e.chats.send(a.id, "to both")
        until("both get it") { a.text(b.id).any { it.body == "to both" } && n.text(b.id).any { it.body == "to both" } }
        n.e.chats.send(b.id, "from the tablet")
        until("the other phone files a copy") { a.text(b.id).any { it.body == "from the tablet" && it.mine } && b.text(a.id).any { it.body == "from the tablet" } }
        a.e.chats.read(b.id)
        until("read everywhere") { n.e.dao.chat(b.id)!!.unread == 0 }

        assertEquals(2, a.e.account.devices().devices.size)
        a.e.account.removeDevice(n.e.me.value!!.device)
        until("the tablet knows") { !n.e.wanted.value }
        b.e.chats.send(a.id, "only one now")
        until("still works") { a.text(b.id).any { it.body == "only one now" } }
        assertTrue(n.text(b.id).none { it.body == "only one now" })
    }

    private suspend fun link(a: Phone, n: Phone) = kotlinx.coroutines.coroutineScope {
        val code = a.e.account.openLink()
        val joining = async { n.e.account.link(code) {} }
        val who = a.e.account.awaitNewcomer(code)!!
        a.e.account.admit(code, who, history = true)
        joining.await()
    }

    @Test fun aRemovedPhoneStopsKeepsItsChatsAndCanBeLinkedAgain() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val n = phone("Tablet")
        link(a, n)
        n.online()
        b.e.chats.send(a.id, "before")
        until("on both") { n.text(b.id).any { it.body == "before" } }

        a.e.account.removeDevice(n.e.me.value!!.device)
        until("signed out") { n.e.signedOut.value > 0 && n.e.online.value == Online.OFF }
        n.e.wanted.value = true; n.e.kick() // the app comes to the front again
        delay(2_000)
        assertEquals("no further attempts to connect", Online.OFF, n.e.online.value)
        n.down(); n.up() // killed and started again
        assertTrue("still signed out", n.e.signedOut.value > 0)
        delay(1_500)
        assertEquals(Online.OFF, n.e.online.value)
        assertEquals("the chats stay readable", "before", n.text(b.id).single().body)

        n.e.account.forgetHere()
        until("asks to be linked") { n.e.me.value == null && n.e.signedOut.value == 0L }
        link(a, n)
        n.online()
        b.e.chats.send(a.id, "after")
        until("it gets messages again") { n.text(b.id).any { it.body == "after" } }
        assertEquals(1, n.text(b.id).count { it.body == "before" })
        assertEquals(2, a.e.account.devices().devices.size)
    }

    @Test fun aBackupOpensWithoutTheService() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val g = a.e.chats.send(b.id, "kept")
        until("sent") { a.e.dao.message(g)!!.state == SendState.DELIVERED }
        val key = a.e.account.newRecoveryKey()
        a.e.account.setRecoveryKey(key)
        val file = ByteArrayOutputStream().also { a.e.account.backup(it, media = false) }.toByteArray()
        a.close(); phones -= a
        relay.down() // the service cannot be reached, or does not know the account

        val n = phone("New phone")
        n.e.account.restore(file.inputStream(), key)
        assertEquals("the chats can be read", "kept", n.text(b.id).single().body)
        assertTrue(n.e.signedOut.value > 0)
        assertEquals(0, n.e.me.value!!.device)

        relay.up()
        b.e.kick()
        n.e.account.enterAgain()
        n.online()
        assertEquals(0L, n.e.signedOut.value)
        b.e.chats.send(n.id, "welcome back")
        until("arrives") { n.text(b.id).any { it.body == "welcome back" } }
    }

    @Test fun aStrangerCannotUseALinkCode() = runBlocking {
        val a = person("Host")
        val code = a.e.account.openLink()
        val n = phone("Stranger")
        val joining = async { runCatching { n.e.account.link(code.copy(key = randomBytes(32).b64())) {} } }
        assertNull("the note cannot be opened", a.e.account.awaitNewcomer(code))
        joining.cancel()
        delay(100)
        assertNull(n.e.me.value)
    }
}
