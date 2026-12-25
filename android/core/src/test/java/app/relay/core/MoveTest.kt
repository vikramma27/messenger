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

    /** Whatever is wrong with a backup, this phone stays as it was, nothing of the file is left on it, and the reason is the true one: a damaged file is not called "no connection". */
    @Test fun aBackupThatCannotBeOpenedLeavesNothingAndSaysWhy() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val photo = a.e.media.prepare(FileKind.IMAGE, "image/jpeg") { it.write(randomBytes(3_000_000)) }
        a.e.chats.send(b.id, "remember", listOf(photo))
        until("sent") { a.e.dao.outboxFlow().first() == 0 }
        val key = a.e.account.newRecoveryKey(); a.e.account.setRecoveryKey(key)
        suspend fun made() = ByteArrayOutputStream().also { a.e.account.backup(it, media = true) }.toByteArray()
        val file = made()
        val inner = a.e.db.openHelper.writableDatabase; val now = inner.version
        inner.version = now + 1
        val newer = try { made() } finally { inner.version = now }

        val n = phone("New phone")
        suspend fun refused(what: String, why: String, typed: String = key, file: java.io.InputStream) {
            val x = runCatching { n.e.account.restore(file, typed) }.exceptionOrNull()
            assertEquals("$what: $x", why, x?.message)
            assertTrue("$what: nothing is left", n.e.tx { kv(Engine.ME) == null && chats().isEmpty() && friends().isEmpty() } && n.e.me.value == null)
            assertEquals("$what: no file is left", emptyList<String>(), n.e.files.dir.list().orEmpty().toList())
        }
        refused("another key", "wrong_key", a.e.account.newRecoveryKey(), file.inputStream())
        refused("half a key", "wrong_key", key.take(20), file.inputStream())
        refused("made by a newer app", "newer_app", file = newer.inputStream())
        refused("one byte changed near the end", "wrong_file", file = file.clone().also { it[it.size - 50_000] = (it[it.size - 50_000] + 1).toByte() }.inputStream())
        refused("cut in the middle", "wrong_file", file = file.copyOf(file.size - 1_200_000).inputStream())
        refused("the last byte is missing", "wrong_file", file = file.copyOf(file.size - 1).inputStream())
        refused("something hangs on at the end", "wrong_file", file = (file + ByteArray(100)).inputStream())
        refused("cut in the first line", "wrong_file", file = file.copyOf(20).inputStream())
        refused("empty", "wrong_file", file = ByteArray(0).inputStream())
        refused("some other file", "wrong_file", file = ByteArray(5_000) { 'a'.code.toByte() }.inputStream())
        // The place the file lies in stops giving half-way, such as a cloud folder without a connection: that is what is said.
        for (after in listOf(0, 30, 2_000_000)) refused("the place breaks after $after", "connection reset", file = object : java.io.InputStream() {
            var at = 0
            override fun read(): Int { if (at >= after) throw java.io.IOException("connection reset"); return file[at++].toInt() and 255 }
        })
        n.e.account.restore(file.inputStream(), key)
        assertEquals("after all that the whole file still opens", "remember", n.text(b.id).single().body)
    }

    /** A message that had not gone when the backup was made does not wait for ever on the new phone: it can be sent again. */
    @Test fun aRestoredMessageThatHadNotGoneCanBeSentAgain() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        a.e.wanted.value = false; until("offline") { a.e.online.value == Online.OFF }
        val g = a.e.chats.send(b.id, "not yet")
        a.e.account.setRecoveryKey(a.e.account.newRecoveryKey())
        val file = ByteArrayOutputStream().also { a.e.account.backup(it, media = true) }.toByteArray()
        val n = phone("New phone")
        n.e.account.restore(file.inputStream(), a.e.account.recoveryKey()!!)
        assertEquals(SendState.FAILED, n.e.dao.message(g)!!.state)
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

    /** Between the copy of the chats and the new phone's first connection both go on writing: it gets all of that, as it was and when it was, once. */
    @Test fun whatHappensWhileAPhoneIsLetInIsThereToo() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val old = b.e.chats.send(a.id, "old words"); val mine = a.e.chats.send(b.id, "from the host")
        until("both are there") { a.e.dao.message(old) != null && b.e.dao.message(mine) != null }
        val n = phone("Tablet"); val go = java.util.concurrent.CountDownLatch(1)
        val code = a.e.account.openLink()
        val joining = async(kotlinx.coroutines.Dispatchers.IO) { n.e.account.link(code) { go.await() } } // a slow phone: it signs in only afterwards
        a.e.account.admit(code, a.e.account.awaitNewcomer(code)!!, history = true)
        val late = b.e.chats.send(a.id, "came meanwhile")
        b.e.chats.edit(b.e.dao.message(old)!!, "new words")
        val own = a.e.chats.send(b.id, "written meanwhile")
        until("all of it is on the first phone") { a.e.dao.message(late) != null && a.e.dao.message(old)!!.body == "new words" && a.e.dao.message(own)!!.state >= SendState.DELIVERED }
        go.countDown(); joining.await(); n.online()
        until("the new phone has it", why = { "there: ${n.text(b.id).map { it.body }}" }) { listOf(late, own).all { n.e.dao.message(it) != null } && n.e.dao.message(old)?.body == "new words" }
        delay(8_000) // what was on its way in the last moment is passed on as well: nothing comes twice
        assertEquals(a.text(b.id).map { it.body }, n.text(b.id).map { it.body })
        for (g in listOf(old, mine, late, own)) assertEquals("the time of ${a.e.dao.message(g)!!.body}", a.e.dao.message(g)!!.at, n.e.dao.message(g)!!.at)
        assertEquals("the message says that it arrived", a.e.dao.message(own)!!.state, n.e.dao.message(own)!!.state)
        val changes = "SELECT COUNT(*) FROM OldText"
        assertEquals("changed once", 1, n.e.db.openHelper.readableDatabase.query(changes).use { it.moveToFirst(); it.getInt(0) })
    }

    /** Copying a long history takes a while, and somebody writes meanwhile: the new phone does not know anybody yet, so the service keeps it until the chats are there. */
    @Test fun aNewPhoneListensOnlyOnceItsChatsAreThere() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        b.e.chats.send(a.id, "before")
        until("arrives") { a.text(b.id).any { it.body == "before" } }
        val n = phone("Tablet"); val copied = kotlinx.coroutines.CompletableDeferred<Unit>()
        n.e.account.beforeHandOver = { copied.await() }
        val code = a.e.account.openLink()
        val joining = async { n.e.account.link(code) {} }
        a.e.account.admit(code, a.e.account.awaitNewcomer(code)!!, history = true)
        until("it belongs to the account") { a.e.account.devices().devices.size == 2 }
        val g = b.e.chats.send(a.id, "while it is copied")
        until("the first phone has it") { a.e.dao.message(g) != null }
        delay(1_500)
        assertTrue("the new one does not listen yet", n.e.online.value != Online.ON && n.e.dao.message(g) == null)
        copied.complete(Unit); joining.await(); n.online()
        until("then it gets it", why = { "there: ${n.text(b.id).map { it.body }}" }) { n.text(b.id).map { it.body } == listOf("before", "while it is copied") }
    }

    /** A phone that was removed keeps its chats. Linked again, it has them together with the copy: nothing is lost and no file is there twice. */
    @Test fun aPhoneLinkedAgainKeepsWhatOnlyItHadAndDoublesNothing() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val n = phone("Tablet"); link(a, n); n.online()
        val f = b.e.media.prepare(FileKind.FILE, "text/plain", "plan.txt") { it.write("the plan".encodeToByteArray()) }
        val sent = listOf(b.e.chats.send(a.id, "one"), b.e.chats.send(a.id, "two", listOf(f)))
        until("on both") { listOf(a, n).all { p -> sent.all { p.e.dao.message(it) != null } && p.e.dao.files(sent[1]).singleOrNull()?.state == FileState.READY } }
        a.e.account.removeDevice(n.e.need().device)
        until("signed out") { n.e.signedOut.value > 0 }
        a.e.chats.delete(listOf(a.e.dao.message(sent[0])!!), everywhere = false) // only the other phone still has it
        until("gone for good") { a.e.dao.message(sent[0]) == null }
        repeat(4) { b.e.chats.send(a.id, "later $it") }
        until("they are on the first phone") { a.text(b.id).count { it.body.startsWith("later") } == 4 }
        n.e.account.forgetHere()
        until("asks to be linked") { n.e.me.value == null && n.e.signedOut.value == 0L }
        n.e.wanted.value = true // the app switches it on for every new account, see App.kt
        link(a, n); n.online()
        until("all of it, together") { n.text(b.id).count { it.body.startsWith("later") } == 4 }
        assertEquals(listOf("one", "two", "later 0", "later 1", "later 2", "later 3"), n.text(b.id).map { it.body })
        assertEquals("the file, once, and still there", FileState.READY, n.e.dao.files(sent[1]).single().state)
    }

    @Test fun fivePhonesAreLinkedAndTheSixthIsToldWhy() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val more = (2..5).map { i -> phone("Phone $i").also { link(a, it); it.online() } }
        assertEquals(5, a.e.account.devices().devices.size)
        b.e.chats.send(a.id, "to all five")
        until("all five have it") { (more + a).all { p -> p.text(b.id).any { it.body == "to all five" } } }

        val n = phone("Phone 6")
        val code = a.e.account.openLink()
        val joining = async { runCatching { n.e.account.link(code) {} } }
        a.e.account.admit(code, a.e.account.awaitNewcomer(code)!!, history = false)
        assertEquals("too_many_devices", (joining.await().exceptionOrNull() as? Refused)?.code)
        assertNull("no account half made", n.e.me.value)
        n.down(); n.up() // ended and started again
        assertNull("and none after a new start", n.e.me.value)
        assertEquals(5, a.e.account.devices().devices.size)

        a.e.account.removeDevice(more.last().e.me.value!!.device) // one goes, and there is room again
        link(a, n); n.online()
        assertEquals(a.id, n.id)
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
        n.e.wanted.value = false // as after the service's "this phone does not belong here": "Try again" must connect by itself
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

    @Test fun aLinkedPhoneGetsThePhotosAndFilesInTheBackground() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val sent = (1..3).map { i ->
            val f = b.e.media.prepare(FileKind.FILE, "text/plain", "note$i.txt") { it.write("text $i".encodeToByteArray()) }
            b.e.chats.send(a.id, "", listOf(f))
        }
        until("on the old phone") { sent.all { a.e.dao.files(it).singleOrNull()?.state == FileState.READY } }
        val n = phone("Tablet")
        val count = async { n.e.account.copying.first { it != null }!! }
        val seen = async { a.e.account.others.first { it.isNotEmpty() } }
        link(a, n)
        n.online()
        assertEquals("the old phone knows that it is needed, and for how many", listOf(n.e.need().device to 3), seen.await().map { it.key to it.value.all })
        assertEquals("a count of what is to come", 3, count.await().all)
        until("all here", 60) { sent.all { n.e.dao.files(it).singleOrNull()?.state == FileState.READY } && n.e.account.copying.value == null }
        sent.forEachIndexed { i, g -> assertEquals("text ${i + 1}", n.e.media.open(n.e.dao.files(g).single()).use { it.readBytes().decodeToString() }) }
        assertNull("nothing left to resume", n.e.tx { kv(Accounts.COPY) })
        until("the old phone is not needed any more") { a.e.account.others.first().isEmpty() }
    }

    /** Linked, then no connection, as in a train: the new phone does not know the first one yet. What the person changes there meanwhile must still arrive. */
    @Test fun whatIsChangedOnANewPhoneBeforeItKnowsTheOtherIsNotLost() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val g = b.e.chats.send(a.id, "worth keeping"); val h = b.e.chats.send(a.id, "worth forgetting")
        until("both are there") { a.e.dao.message(g) != null && a.e.dao.message(h) != null }
        val n = phone("Tablet"); n.e.wanted.value = false
        link(a, n)
        until("the chats are on it") { n.e.dao.message(g) != null && n.e.dao.message(h) != null }
        assertEquals("it was never connected", Online.OFF, n.e.online.value)
        n.e.chats.star(listOf(n.e.dao.message(g)!!), true)
        n.e.chats.delete(listOf(n.e.dao.message(h)!!), everywhere = false)
        until("deleted there") { n.e.dao.message(h) == null }
        assertFalse(a.e.dao.message(g)!!.starred)
        n.e.wanted.value = true; n.online()
        until("the first phone hears of the star") { a.e.dao.message(g)!!.starred }
        until("and of what was deleted") { a.e.dao.message(h) == null }
    }

    /** What the old phone shows of the new one: the latest word counts, also after a restart; not for ever; not after the phone was removed. */
    @Test fun howFarTheNewPhoneIsStaysTrueOnTheOldOne() = runBlocking {
        val a = person("Host"); val n = phone("Tablet")
        link(a, n); n.online()
        val id = n.e.need().device
        assertTrue("it has nothing to get, so nothing is shown", a.e.account.others.first().isEmpty())
        val t = a.e.now()
        suspend fun says(done: Int, all: Int, at: Long) = n.e.tx { with(n.e.chats) { sync(SyncLooks(copied = Copied(done, all, at))) } }
        suspend fun shown() = a.e.account.others.first()[id]
        says(3, 12, t + 10); until("three of twelve") { shown() == Accounts.Copying(3, 12) }
        says(1, 12, t + 5); says(5, 12, t + 20); until("five: the older word that came later is left aside") { shown() == Accounts.Copying(5, 12) }
        a.down(); a.up(); a.online()
        assertEquals("after the app was ended", Accounts.Copying(5, 12), shown())
        a.e.tx { with(a.e.account) { heard(9, Copied(1, 2, t - 4 * Engine.DAY)); heard(8, Copied(-1, 2, t)) } }
        assertEquals("nothing from days ago and no nonsense", setOf(id), a.e.account.others.first().keys)
        a.e.account.removeDevice(id)
        assertTrue("a removed phone needs nothing", a.e.account.others.first().isEmpty())
    }

    @Test fun copyingGoesOnAfterABreak() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val sent = (1..2).map { i ->
            val f = b.e.media.prepare(FileKind.FILE, "text/plain", "note$i.txt") { it.write("text $i".encodeToByteArray()) }
            b.e.chats.send(a.id, "", listOf(f))
        }
        until("on the old phone") { sent.all { a.e.dao.files(it).singleOrNull()?.state == FileState.READY } }
        val n = phone("Tablet")
        link(a, n)
        n.online()
        until("here once") { sent.all { n.e.dao.files(it).singleOrNull()?.state == FileState.READY } && n.e.account.copying.value == null }
        // As if the tablet had been switched off half way: the files are not here yet, and it knows that two are owed.
        n.e.tx {
            sent.forEach { g -> files(g).forEach { update(it.copy(state = FileState.REMOTE, path = null)) } }
            put(Kv(Accounts.COPY, sent.flatMap { g -> files(g).map { it.id } }.joinToString(",").encodeToByteArray()))
        }
        n.down(); n.up()
        n.online()
        until("all here after the break", 60) { sent.all { n.e.dao.files(it).singleOrNull()?.state == FileState.READY } && n.e.account.copying.value == null }
        assertNull(n.e.tx { kv(Accounts.COPY) })
    }

    @Test fun starsMutesFoldersHiddenChatsAndNamesAreTheSameOnBothPhones() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val g = b.e.chats.send(a.id, "keep this")
        until("arrives") { a.e.dao.message(g) != null }
        val n = phone("Tablet")
        link(a, n)
        n.online()
        until("copied") { n.e.dao.message(g) != null }

        a.e.chats.star(listOf(a.e.dao.message(g)!!), true) // at once, before the phone knows the tablet
        a.e.chats.change(b.id) { it.copy(pinned = 7, mutedUntil = Long.MAX_VALUE, locked = true) }
        a.e.chats.folder("Work", listOf(b.id))
        a.e.chats.changeContact(b.id) { it.copy(alias = "Contact", labels = "team", note = "met at work", favourite = true) }
        until("the same on the tablet") {
            val c = n.e.dao.chat(b.id)!!; val p = n.e.tx { contact(b.id) }!!
            val f = n.e.tx { folders() }
            n.e.dao.message(g)!!.starred && c.pinned == 7L && c.mutedUntil == Long.MAX_VALUE && c.locked &&
                f.singleOrNull()?.name == "Work" && c.folder == f.single().id && p.alias == "Contact" && p.labels == "team" && p.note == "met at work" && p.favourite
        }

        // And back: a change on the tablet reaches the phone.
        n.e.chats.change(b.id) { it.copy(locked = false, mutedUntil = 0) }
        n.e.chats.star(listOf(n.e.dao.message(g)!!), false)
        n.e.chats.dropFolder(n.e.tx { folders() }.single().id)
        until("the same on the phone") {
            val c = a.e.dao.chat(b.id)!!
            !c.locked && c.mutedUntil == 0L && c.folder == 0L && a.e.tx { folders() }.isEmpty() && !a.e.dao.message(g)!!.starred
        }
        assertEquals("what did not change stays", 7L, a.e.dao.chat(b.id)!!.pinned)
    }
}
