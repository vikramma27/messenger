package app.relay.core

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer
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
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.file.Files as JFiles
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
class PartsTest {
    private fun folder() = JFiles.createTempDirectory("parts").toFile()

    // ---- invitations

    @Test fun invitationsSurviveTheWayThroughALink() {
        val i = Invite(ServerRef("home-server.example:8443", "a".repeat(43), "Home"), "code-1234567890", "user-1234567890", "Contact & Co", "k".repeat(43), "secret-1234567890")
        assertEquals(i, Invite.parse(i.link("relayapp"), "relayapp"))
        assertNull("another app's link", Invite.parse(i.link("relayapp"), "other"))
        for (bad in listOf("", "relayapp://join", "relayapp://join?h=", "https://example.com/", "relayapp://join?h=a b&c=1", "\u0000")) assertNull(bad, Invite.parse(bad, "relayapp"))
        // The link that is shared: https, so that every app makes it tappable; everything secret after "#", which never reaches the service.
        val web = i.web()
        assertTrue(web, web.startsWith("https://home-server.example:8443/#"))
        assertEquals("", java.net.URI(web).rawQuery.orEmpty())
        assertEquals(i, Invite.parse(web, "relayapp"))
        assertEquals("the same link arrives inside the sentence that is shared", i, Invite.parse(i.message("Wagtongue").substringAfter(": "), "relayapp"))
        assertTrue(i.message("Wagtongue").startsWith("I would like to talk to you on Wagtongue. Open this on your phone: https://"))
        // Found in the whole sentence too, and between other addresses.
        assertEquals(web, Invite.find("See https://example.com/ first. " + i.message("Wagtongue") + ".", "relayapp"))
        assertEquals(i.link("relayapp"), Invite.find("(" + i.link("relayapp") + ")", "relayapp"))
        for (none in listOf("", "milk and bread", "https://example.com/#h=", "x://" + "y".repeat(9000))) assertNull(none.take(40), Invite.find(none, "relayapp"))
    }

    // ---- the line

    /** An answer that comes when nobody waits any more is let go of, but never by the thread that asked: that can be the one that draws, and Android ends an app that writes to the line there. */
    @Test fun anAnswerNobodyWaitsForIsNotLetGoByTheThreadThatAsked() = runBlocking {
        val page = Executors.newSingleThreadExecutor { Thread(it, "page") }
        val asked = CompletableDeferred<Callback>(); val shut = CompletableDeferred<Thread>()
        val call = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Call::class.java)) { _, m, a -> if (m.name == "enqueue") asked.complete(a[0] as Callback); null } as Call
        val body = object : Source {
            override fun read(sink: Buffer, byteCount: Long) = -1L
            override fun timeout() = Timeout.NONE
            override fun close() { shut.complete(Thread.currentThread()) }
        }.buffer().asResponseBody(null, -1L)
        val answer = Response.Builder().request(Request.Builder().url("https://localhost/").build()).protocol(Protocol.HTTP_2).code(200).message("ok").body(body).build()
        try {
            val waits = launch(page.asCoroutineDispatcher()) { with(Api) { call.await() } }
            val told = withTimeout(10_000) { asked.await() }
            val busy = CountDownLatch(1)
            page.execute { busy.await() } // the page is drawing: it takes the answer a moment later
            told.onResponse(call, answer)
            waits.cancel() // and in that moment it is left
            busy.countDown()
            val by = withTimeout(10_000) { shut.await() }
            assertFalse("closed by the page itself", by.name.startsWith("page"))
        } finally { page.shutdownNow() }
    }

    // ---- message padding

    /** The words the service accepts: checked here the way the service does it, with a plain hash of the whole text. */
    @Test fun theSignUpRiddleIsSolvedForThisHandleOnly() {
        val word = Pow.solve("nonce_1", "guest_one", 12)
        fun bits(handle: String) = Pow.zeros(java.security.MessageDigest.getInstance("SHA-256").digest("relay-signup-v1|nonce_1|$handle|$word".toByteArray()))
        assertTrue(bits("guest_one") >= 12)
        assertTrue("another handle needs its own work", bits("guest_two") < 12)
        assertTrue(Regex("[A-Za-z0-9_-]{1,32}").matches(word))
        assertEquals(0, Pow.zeros(byteArrayOf(-128))); assertEquals(7, Pow.zeros(byteArrayOf(1))); assertEquals(17, Pow.zeros(byteArrayOf(0, 0, 64)))
        var beats = 0
        runCatching { Pow.solve("n", "h", 200) { if (++beats == 3) error("given up") } } // a person who goes back ends the work
        assertEquals(3, beats)
    }

    @Test fun drawnMarksFromOthersAreChecked() {
        val drawn = Mark.of(3, listOf(listOf(10 to 20, 30 to 40), listOf(1 to 2)))
        assertEquals("3|10,20 30,40;1,2", drawn)
        assertEquals(3, Mark.dye(drawn)); assertEquals(listOf(listOf(10 to 20, 30 to 40), listOf(1 to 2)), Mark.lines(drawn))
        assertEquals("5", Mark.checked("5"))
        for (bad in listOf("", "9", "3|", "3|1", "3|a,b", "3|1,2;", "3|1000,2", "3|1,2 ", "3|" + "1,2 ".repeat(400).trim(), "3|1,2;1,2;1,2;1,2;1,2;1,2;1,2")) assertEquals(bad, "", Mark.checked(bad))
    }

    /** Somebody with a sign of their own was shown with another one, in another colour, until both were connected. */
    @Test fun anInvitationShowsTheInvitersOwnSign() {
        val round = (0..44).map { i -> 50 + (40 * Math.sin(i / 7.0)).toInt() to 50 + (40 * Math.cos(i / 7.0)).toInt() }
        val some = round.take(33) // the largest one: six lines with the 190 points that the page for drawing keeps at most
        for (lines in listOf(emptyList(), listOf(listOf(0 to 0, 100 to 100)), listOf(round), listOf(round, listOf(7 to 93), round.reversed(), some, some, some))) {
            val short = Mark.brief(Mark.of(5, lines)); val back = Mark.lines(Mark.unbrief(short))
            assertTrue("the square code stays easy to scan: ${short.length}", short.length <= 80)
            assertTrue(short, Regex("[A-Za-z0-9._-]+").matches(short))
            assertEquals(5, Mark.dye(Mark.unbrief(short))); assertEquals(lines.size, back.size)
            lines.zip(back).forEach { (a, b) -> assertTrue("both ends stay", listOf(a.first() to b.first(), a.last() to b.last()).all { (p, q) -> Math.abs(p.first - q.first) <= 1 && Math.abs(p.second - q.second) <= 1 }) }
            val i = Invite(ServerRef("home.example"), null, "user-1234567890", "Contact", "k".repeat(43), "secret-1234567890", mark = Mark.of(5, lines))
            assertEquals(i.copy(mark = Mark.unbrief(short)), Invite.parse(i.web(), "relayapp"))
        }
        for (bad in listOf("", "9", "x", "3.", "3.A", "3.A*", "3.AB..", "3.AB.C", "3." + "AB".repeat(60))) assertEquals(bad, "", Mark.unbrief(bad))
        assertEquals("", Mark.brief("")); assertEquals("", Mark.brief("nothing"))
        assertEquals("an older app's link", "", Invite.parse("https://home.example/#h=home.example&u=user-1234567890", "relayapp")!!.mark)
    }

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

    /** The list of what is in the vault was lost, by whatever: the files are all that is left of it, and are not tidied away as leftovers. */
    @Test fun aVaultWhoseListIsLostKeepsItsFiles() = runBlocking {
        val box = Box(folder()); val v = box.vault(); v.create("2468")
        v.addFile(VaultKind.DOCUMENT, "Passport", "application/pdf") { it.write("scan".encodeToByteArray()) }
        val slot = v.space!!.slot; v.close()
        listOf("", "-wal", "-shm", "-journal").forEach { File(box.dir, "vault$slot$it").delete() }
        val all = File(box.dir, "vault/files$slot").listFiles()!!
        assertEquals(1, all.size); all.forEach { it.setLastModified(System.currentTimeMillis() - 3_600_000) }
        repeat(2) { val w = box.vault(); assertEquals(Vault.Answer.Open, w.unlock("2468")); w.close() }
        assertTrue("the file is still there", all.single().exists())
    }

    /** Erasing the chats, after a damage or after this phone was signed out, is not erasing the vault: it is in no backup. */
    @Test fun erasingTheChatsLeavesTheVault() = runBlocking {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>(); val secrets = SoftSecrets(); val made = secrets.authKey()
        fun lay() = listOf(File(c.filesDir, "vault/files0/one"), File(c.filesDir, "files/a-photo"), File(c.cacheDir, "seen/b"), File(c.noBackupFilesDir, "key"), c.getDatabasePath("app.db"), c.getDatabasePath("vault0.db"), c.getDatabasePath("vault1.db"))
            .onEach { it.parentFile!!.mkdirs(); it.writeText("x") }
        val all = lay()
        Store.wipe(c, secrets, keepVault = true)
        assertEquals(listOf("one", "vault0.db", "vault1.db"), all.filter { it.exists() }.map { it.name })
        assertTrue("the chip keeps the key the PIN needs", made.contentEquals(secrets.authKey()))
        lay(); Store.wipe(c, secrets)
        assertEquals("the person leaves for good", emptyList<File>(), all.filter { it.exists() })
        assertFalse(made.contentEquals(secrets.authKey()))
    }

    @Test fun theAppsOwnCode() = runBlocking {
        val dir = folder(); val secrets = SoftSecrets(); var time = 1_000L
        fun code() = AppCode(File(dir, "app.code"), secrets) { time }
        val c = code()
        assertFalse(c.on.value)
        assertTrue("too short", runCatching { c.set("123") }.isFailure)
        c.set("258025")
        assertTrue(c.on.value)
        assertFalse("the code is nowhere to be read", File(dir, "app.code").readText().contains("258025"))
        val d = code() // the app was closed meanwhile
        assertTrue(d.on.value)
        repeat(4) { assertEquals(Vault.Answer.Wrong(0), d.check("000000")) }
        assertEquals("the fifth wrong one costs half a minute", Vault.Answer.Wrong(30_000), d.check("000000"))
        assertEquals("also after a restart, and even for the right one", Vault.Answer.Wrong(30_000), code().check("258025"))
        time = 500 // switching the phone off and on: this clock starts at zero
        assertEquals("a restart does not shorten the wait", Vault.Answer.Wrong(29_500), code().check("258025"))
        time = 31_000
        assertEquals(Vault.Answer.Open, code().check("258025"))
        assertEquals("the count starts again", Vault.Answer.Wrong(0), d.check("1"))
        assertTrue("worthless on another phone", AppCode(File(dir, "app.code"), SoftSecrets()) { time }.check("258025") is Vault.Answer.Wrong)
        d.set("1470"); assertEquals(Vault.Answer.Open, d.check("1470")); assertTrue(d.check("258025") is Vault.Answer.Wrong)
        d.off()
        assertFalse(d.on.value || code().on.value)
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

    @Test fun openingRemovesWhatAHalfDoneImportLeft() = runBlocking {
        val v = Box(folder()).vault()
        v.create("2468")
        val id = v.addFile(VaultKind.DOCUMENT, "Kept", "text/plain") { it.write("kept".encodeToByteArray()) }
        val dir = v.space!!.files.dir
        val kept = File(dir, v.space!!.dao.item(id)!!.path!!)
        val stray = File(dir, "stray-old").apply { writeText("x") }
        val half = File(dir, "stray.part").apply { writeText("x") }
        val fresh = File(dir, "stray-new").apply { writeText("x") }
        val old = System.currentTimeMillis() - 3_600_000L
        listOf(kept, stray, half).forEach { assertTrue(it.setLastModified(old)) }
        v.close()
        assertEquals(Vault.Answer.Open, v.unlock("2468"))
        assertFalse(stray.exists() || half.exists())
        assertTrue(fresh.exists() && kept.exists())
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
