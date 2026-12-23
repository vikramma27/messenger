package app.relay.core

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files as JFiles

@RunWith(RobolectricTestRunner::class)
class PartsTest {
    private fun folder() = JFiles.createTempDirectory("parts").toFile()

    // ---- invitations

    @Test fun invitationsSurviveTheWayThroughALink() {
        val i = Invite(ServerRef("home-server.example:8443", "a".repeat(43), "Home"), "code-1234567890", "user-1234567890", "Contact & Co", "k".repeat(43), "secret-1234567890")
        assertEquals(i, Invite.parse(i.link("relayapp"), "relayapp"))
        assertNull("another app's link", Invite.parse(i.link("relayapp"), "other"))
        for (bad in listOf("", "relayapp://join", "relayapp://join?h=", "https://example.com/", "relayapp://join?h=a b&c=1", "\u0000")) assertNull(bad, Invite.parse(bad, "relayapp"))
    }

    // ---- message padding

    @Test fun paddingHidesTheLengthAndComesOff() {
        val sizes = (1..400 step 7).map { n ->
            val p = Packet(newId(), 1, Text("x".repeat(n)))
            val b = p.toBytes()
            assertEquals(p, packetOf(b))
            b.size
        }.toSet()
        assertTrue("few different lengths, not one per text: $sizes", sizes.size <= 5 && sizes.all { it % 160 == 0 || it % 160 == 159 })
    }

    @Test fun unknownContentFromANewerAppIsSkipped() = assertNull(packetOf("""{"id":"x","at":1,"body":{"t":"hologram","q":1}}""".encodeToByteArray() + 0x80.toByte()))

    // ---- files

    @Test fun filesAreEncryptedSeekableAndChecked() {
        val f = Files(folder())
        val bytes = randomBytes(300_000)
        val s = f.store { it.write(bytes) }
        assertArrayEquals(bytes, f.open(s.path, s.key).use { it.readBytes() })
        assertNotEquals(-1, s.size)
        f.seek(s.path, s.key).use { c ->
            c.position(250_000)
            val b = ByteBuffer.allocate(100)
            while (b.hasRemaining() && c.read(b) >= 0) Unit
            assertArrayEquals(bytes.copyOfRange(250_000, 250_100), b.array())
        }
        val file = f.file(s.path)
        val raw = file.readBytes()
        raw[raw.size / 2] = (raw[raw.size / 2] + 1).toByte()
        file.writeBytes(raw)
        assertTrue("a changed byte is noticed", runCatching { f.open(s.path, s.key).use { it.readBytes() } }.isFailure)
    }

    // ---- vault

    private class Box(val dir: File) {
        var time = 1_000_000L
        val secrets = SoftSecrets()
        val used = HashMap<String, ByteArray>()
        fun vault() = Vault(File(dir, "vault"), secrets, { name, key ->
            // The test database is not encrypted; the key is compared instead.
            used[name]?.let { check(it.contentEquals(key)) { "wrong key" } } ?: used.put(name, key.copyOf())
            Room.databaseBuilder(ApplicationProvider.getApplicationContext(), VaultDb::class.java, File(dir, name).path).allowMainThreadQueries().build()
        }, { name -> used.remove(name); listOf("", "-wal", "-shm", "-journal").forEach { File(dir, name + it).delete() } }, { time })
    }

    @Test fun theVaultOpensOnlyWithItsPin() = runBlocking {
        val box = Box(folder())
        val v = box.vault()
        assertEquals(Vault.State.NONE, v.state.value)
        v.create("2468")
        val id = v.addFile(VaultKind.DOCUMENT, "Passport", "application/pdf") { it.write("scan".encodeToByteArray()) }
        v.space!!.dao.add(VaultItem(kind = VaultKind.NOTE, title = "Note", body = "text", createdAt = 1, changedAt = 1))
        v.close()
        assertNull(v.space)

        val w = box.vault() // the app was closed meanwhile
        assertEquals(Vault.State.LOCKED, w.state.value)
        assertTrue(w.unlock("1111") is Vault.Answer.Wrong)
        assertEquals(Vault.Answer.Open, w.unlock("2468"))
        assertEquals("scan", w.open(w.space!!.dao.item(id)!!).use { it.readBytes().decodeToString() })
        assertEquals(2, w.space!!.dao.items(0, -1, "").first().size)
        assertEquals(1, w.space!!.dao.items(0, -1, "pass").first().size)

        assertFalse(w.changePin("0000", "1357"))
        assertTrue(w.changePin("2468", "1357"))
        w.close()
        assertTrue(w.unlock("2468") is Vault.Answer.Wrong)
        assertEquals(Vault.Answer.Open, w.unlock("1357"))
        w.delete(w.space!!.dao.item(id)!!)
        assertEquals(1, w.space!!.dao.items(0, -1, "").first().size)
        w.destroy()
        assertEquals(Vault.State.NONE, w.state.value)
        assertFalse(File(box.dir, "vault").exists())
    }

    @Test fun guessingGetsSlower() = runBlocking {
        val box = Box(folder())
        val v = box.vault()
        v.create("2468"); v.close()
        repeat(4) { assertEquals(0L, (v.unlock("000$it") as Vault.Answer.Wrong).waitMillis) }
        assertEquals(30_000L, (v.unlock("0005") as Vault.Answer.Wrong).waitMillis)
        assertTrue("even the right PIN has to wait", v.unlock("2468") is Vault.Answer.Wrong)
        assertTrue("closing the app does not help", box.vault().unlock("2468") is Vault.Answer.Wrong)
        box.time += 30_001
        assertEquals(60_000L, (v.unlock("0006") as Vault.Answer.Wrong).waitMillis)
        box.time += 60_001
        assertEquals(Vault.Answer.Open, v.unlock("2468"))
        v.close()
        assertEquals("starts again after success", 0L, (v.unlock("0007") as Vault.Answer.Wrong).waitMillis)
    }

    @Test fun theDecoyShowsAnotherVault() = runBlocking {
        val v = Box(folder()).vault()
        v.create("2468")
        v.space!!.dao.add(VaultItem(kind = VaultKind.NOTE, title = "Real", createdAt = 1, changedAt = 1))
        assertTrue("both must differ", runCatching { v.setDecoy("2468") }.isFailure)
        v.setDecoy("1111")
        v.close()
        v.unlock("1111")
        assertTrue(v.space!!.dao.items(0, -1, "").first().isEmpty())
        v.close()
        v.unlock("2468")
        assertEquals("Real", v.space!!.dao.items(0, -1, "").first().single().title)
    }
}
