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
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** What a backup and a linked phone bring along, and what they must not. */
@RunWith(RobolectricTestRunner::class)
class CopyEdgesTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it }
    private fun phone(name: String) = Phone(name).also { phones += it }
    private suspend fun link(a: Phone, n: Phone) = kotlinx.coroutines.coroutineScope {
        val code = a.e.account.openLink()
        val joining = async { n.e.account.link(code) {} }
        a.e.account.admit(code, a.e.account.awaitNewcomer(code)!!, history = true)
        joining.await(); n.online()
    }
    /** Signed out by [a], and linked to it again. */
    private suspend fun again(a: Phone, n: Phone, meanwhile: suspend () -> Unit) {
        a.e.account.removeDevice(n.e.need().device)
        until("signed out") { n.e.signedOut.value > 0 }
        meanwhile()
        n.e.account.forgetHere()
        until("asks to be linked") { n.e.me.value == null && n.e.signedOut.value == 0L }
        n.e.wanted.value = true
        link(a, n)
    }
    private suspend fun moved(a: Phone, n: Phone) {
        val key = a.e.account.newRecoveryKey(); a.e.account.setRecoveryKey(key)
        val file = ByteArrayOutputStream().also { a.e.account.backup(it, media = false) }.toByteArray()
        a.close(); phones -= a
        n.e.account.restore(file.inputStream(), key)
    }
    private fun Phone.count(sql: String) = e.db.openHelper.readableDatabase.query(sql).use { it.moveToFirst(); it.getInt(0) }
    private suspend fun Phone.kept(key: String) = e.tx { kv(key) }?.decodeToString()

    /** Planned on one phone, taken back there: the linked phone had the plan in its copy, knew nothing of the change and sent the message all the same. */
    @Test fun aPlannedMessageStaysWithThePhoneThatPlannedIt() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val f = a.e.media.prepare(FileKind.FILE, "text/plain", "plan.txt") { it.write("the plan".encodeToByteArray()) }
        val g = a.e.chats.schedule(b.id, a.e.now() + 3_600_000, "not after all", listOf(f))
        val n = phone("Tablet"); link(a, n)
        a.e.chats.cancelLater(g)
        n.moved = 3_700_000; n.e.upkeep()
        delay(3_000)
        assertEquals("the plan is not on the linked phone", 0, n.count("SELECT COUNT(*) FROM Later"))
        assertEquals("nor its file", 0, n.count("SELECT COUNT(*) FROM FileRow WHERE message='$g'"))
        assertTrue("and nobody got it", b.text(a.id).isEmpty())
    }

    /** Who switched read receipts off on one phone does not send them from the next one, without being asked. */
    @Test fun aLinkedPhoneStartsWithThePrivacyChoicesOfTheOther() = runBlocking {
        val a = person("Host")
        a.e.save { it.copy(readReceipts = false, typing = false, presence = false, relayCalls = true, hideScreen = true, introDone = true, messageTone = "content://a/sound/of/that/phone", backupFolder = "content://the/other/phone") }
        val n = phone("Tablet"); link(a, n)
        n.e.settings.value.let {
            assertTrue("$it", !it.readReceipts && !it.typing && !it.presence && it.relayCalls && it.hideScreen)
            assertFalse("the new phone asks for its own permissions", it.introDone)
            assertEquals("", it.backupFolder)
            assertEquals("a sound that is only on the other phone", Settings().messageTone, it.messageTone)
        }
        n.down(); n.up(); n.online()
        assertFalse("also after a new start", n.e.settings.value.readReceipts)
    }

    @Test fun foldersComeAlongToALinkedPhoneAndWithABackup() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Player"); befriend(a, b); befriend(a, c)
        a.e.chats.folder("Family", listOf(b.id)); a.e.chats.folder("Work", listOf(b.id, c.id))
        suspend fun Phone.shelves(): Map<String, Set<String>> = e.tx { folders().associate { it.name to inFolder(it.id).toSet() } }
        val all = mapOf("Family" to setOf(b.id), "Work" to setOf(b.id, c.id))
        val n = phone("Tablet"); link(a, n)
        assertEquals(all, n.shelves())
        again(a, n) { a.e.chats.folder("Work", listOf(c.id), a.e.tx { folders().first { it.name == "Work" }.id }) }
        val now = mapOf("Family" to setOf(b.id), "Work" to setOf(c.id))
        assertEquals("linked again: as they are now, and none twice", now, n.shelves())
        val m = phone("New phone"); moved(a, m)
        assertEquals(now, m.shelves())
    }

    /** Blocked on one phone and let back in on the other: a contact as before, on both. */
    @Test fun whoIsUnblockedOnAnotherPhoneIsAContactAgain() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val n = phone("Tablet"); link(a, n)
        until("they know each other") { a.e.tx { devices(a.id).isNotEmpty() } && n.e.tx { devices(n.id).isNotEmpty() } }
        a.e.chats.block(b.id, true)
        until("blocked there too") { n.e.dao.contact(b.id)?.bond == Bond.BLOCKED }
        n.e.chats.block(b.id, false)
        assertEquals("a contact again", Bond.FRIEND, n.e.dao.contact(b.id)?.bond)
        until("on the first phone as well") { a.e.dao.contact(b.id)?.bond == Bond.FRIEND }
        a.e.chats.block(b.id, true)
        until("blocked there too") { n.e.dao.contact(b.id)?.bond == Bond.BLOCKED }
        val m = phone("New phone"); moved(a, m)
        m.e.chats.block(b.id, false)
        assertEquals("also out of a backup", Bond.FRIEND, m.e.dao.contact(b.id)?.bond)
    }

    /** A folder of a cloud service or a memory card that takes its time: the chats go on meanwhile. */
    @Test fun aSlowPlaceForTheBackupKeepsNobodyWaiting() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        a.e.tx { repeat(400) { add(Message(guid = newId(), chat = b.id, sender = b.id, mine = false, at = it + 1L, body = newId() + "word ".repeat(200))) } }
        a.e.account.setRecoveryKey(a.e.account.newRecoveryKey())
        val reached = CountDownLatch(1); val go = CountDownLatch(1)
        val file = ByteArrayOutputStream()
        val slow = object : OutputStream() {
            override fun write(x: Int) = write(byteArrayOf(x.toByte()), 0, 1)
            override fun write(x: ByteArray, off: Int, len: Int) {
                if (file.size() + len > 4_000) { reached.countDown(); go.await(25, TimeUnit.SECONDS) }
                file.write(x, off, len)
            }
        }
        val writing = async(kotlinx.coroutines.Dispatchers.IO) { a.e.account.backup(slow, media = true) }
        assertTrue(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { reached.await(20, TimeUnit.SECONDS) })
        val t = System.currentTimeMillis()
        val out = a.e.chats.send(b.id, "goes out")
        val back = b.e.chats.send(a.id, "comes in")
        until("both arrive", 40) { b.e.dao.message(out) != null && a.e.dao.message(back) != null }
        val took = System.currentTimeMillis() - t
        assertTrue("while the backup was still being written: $took ms", took < 15_000 && !writing.isCompleted)
        go.countDown(); writing.await()
        assertTrue("nothing of it is left beside it", a.root.listFiles().orEmpty().none { it.name.startsWith("backup") })
        val key = a.e.account.recoveryKey()!!
        a.close(); phones -= a
        val n = phone("New phone"); n.e.account.restore(file.toByteArray().inputStream(), key)
        assertEquals("and the file is whole", 400, n.count("SELECT COUNT(*) FROM Message WHERE body LIKE '%word word%'"))
    }

    /** Deleted for everybody while this phone was signed out: linked again, it must not keep the photo in its storage. */
    @Test fun aPhotoDeletedForEverybodyGoesFromAPhoneThatIsLinkedAgain() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val n = phone("Tablet"); link(a, n)
        until("they know each other") { a.e.tx { devices(a.id).isNotEmpty() } }
        val f = a.e.media.prepare(FileKind.IMAGE, "image/jpeg") { it.write(ByteArray(100_000) { 7 }) }
        val g = a.e.chats.send(b.id, "look", listOf(f)); val stays = a.e.chats.send(b.id, "and this", listOf(a.e.media.prepare(FileKind.FILE, "text/plain", "plan.txt") { it.write(ByteArray(5_000) { 9 }) }))
        until("on all") { listOf(b, n).all { p -> listOf(g, stays).all { p.e.dao.files(it).singleOrNull()?.state == FileState.READY } } }
        val lies = n.e.files.file(n.e.dao.files(g).single().path!!)
        assertTrue(lies.exists())
        again(a, n) { a.e.chats.delete(listOf(a.e.dao.message(g)!!), everywhere = true); until("gone there") { b.e.dao.message(g)!!.deleted } }
        assertTrue("it says so here", n.e.dao.message(g)!!.deleted)
        assertTrue("no trace of the file", n.e.dao.files(g).isEmpty())
        until("nor of its bytes") { !lies.exists() }
        n.e.dao.files(stays).single().let { x -> assertEquals("the other one stays", FileState.READY, x.state); assertArrayEquals(ByteArray(5_000) { 9 }, n.e.media.open(x).use { it.readBytes() }) }
    }

    /** A file that had not come yet when the phone was signed out is among those it gets from the other one afterwards. */
    @Test fun aFileStillMissingIsFetchedAfterLinkingAgain() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val n = phone("Tablet"); link(a, n)
        n.e.save { it.copy(autoWifi = emptySet(), autoMobile = emptySet()) }
        val g = b.e.chats.send(a.id, "look", listOf(b.e.media.prepare(FileKind.IMAGE, "image/jpeg") { it.write(ByteArray(100_000) { 7 }) }))
        until("here, but not its file") { a.e.dao.files(g).singleOrNull()?.state == FileState.READY && n.e.dao.files(g).singleOrNull()?.state == FileState.REMOTE }
        again(a, n) {}
        until("fetched in the background", 40) { n.e.dao.files(g).single().state == FileState.READY }
    }

    /** What is kept beside the tables: a group's link, who asks to come in, refused reminders, since when only admins write. */
    @Test fun whatIsKeptBesideTheTablesComesAlong() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val g = a.e.chats.createGroup("Family group", listOf(b.id))
        val all = listOf("glink/$g", "gask/$g/${newId()}", "gwait/$g", "nudgesOff/$g", "quietAt/$g")
        a.e.tx { all.forEach { put(Kv(it, "7".encodeToByteArray())) } }
        val n = phone("Tablet"); link(a, n)
        assertEquals("on a linked phone", all, all.filter { n.kept(it) == "7" })
        again(a, n) { a.e.tx { dropKv(all[0]); put(Kv(all[4], "8".encodeToByteArray())) } }
        assertNull("switched off meanwhile", n.kept(all[0])); assertEquals("changed meanwhile", "8", n.kept(all[4]))
        a.e.tx { put(Kv(all[0], "7".encodeToByteArray())) }
        val m = phone("New phone"); moved(a, m)
        assertEquals("out of a backup", all.dropLast(1), all.filter { m.kept(it) == "7" })
    }
}
