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

/** Old profile pictures: one's own stay, those of a contact only while they allow it, and all of it within its limits. */
@RunWith(RobolectricTestRunner::class)
class FacesTest {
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
    private suspend fun pair(): Pair<Phone, Phone> { val a = person("Host"); val b = person("Guest"); befriend(a, b); return a to b }
    private suspend fun Phone.wear(n: Int, size: Int = 5_000) = e.account.setProfile(name.substringBefore(' '), "", e.media.prepare(FileKind.IMAGE, "image/jpeg") { it.write(ByteArray(size) { n.toByte() }) })
    private suspend fun Phone.shows(who: Phone, n: Int) = until("$name has picture $n of ${who.name}", 40) { seen(e.dao.contact(who.id)?.avatar) == n }
    private fun Phone.seen(ref: String?) = ref?.let { runCatching { e.media.open(it).use { s -> s.read() } }.getOrNull() }
    private suspend fun Phone.old(who: String?) = e.faces.flow(who).first().old
    private suspend fun Phone.olds(who: String?) = old(who).map { seen(it.ref) }
    private suspend fun Phone.may(who: Phone) = e.faces.flow(who.id).first().may
    /** One picture after the other, each seen by [b] before the next. */
    private suspend fun Phone.change(b: Phone, vararg all: Int) { for (n in all) { wear(n); b.shows(this, n) } }

    @Test fun onesOwnStayAndOthersKeepNothingUnlessTheyMay() = runBlocking {
        val (a, b) = pair(); a.change(b, 1, 2)
        assertEquals(listOf(1), a.olds(null)); assertTrue("off as delivered", b.old(a.id).isEmpty())
        a.e.faces.allow(b.id, true); until("told") { b.may(a) }; assertTrue("nothing from before", b.old(a.id).isEmpty())
        a.change(b, 3); assertEquals("from now on", listOf(2), b.olds(a.id)); assertEquals(listOf(1, 2), a.olds(null))
        a.e.account.setProfile("Host", "", dropPicture = true); until("taken away") { b.e.dao.contact(a.id)!!.avatar == null }; assertEquals(listOf(2, 3), b.olds(a.id)); assertEquals(listOf(1, 2, 3), a.olds(null))
    }

    @Test fun switchedOffTheyAreDeletedThere() = runBlocking {
        val (a, b) = pair(); a.e.faces.allow(null, true); until("told") { b.may(a) }; a.change(b, 1, 2)
        val x = b.old(a.id).single(); assertTrue(b.e.files.file(x.path).exists())
        a.e.faces.allow(null, false); until("gone") { !b.may(a) && b.old(a.id).isEmpty() }; assertFalse("the file, too", b.e.files.file(x.path).exists())
        assertEquals("mine stay", listOf(1), a.olds(null)); a.change(b, 3); assertTrue(b.old(a.id).isEmpty())
    }

    @Test fun oneContactIsAnExceptionUntilItIsSetForAll() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Player"); befriend(a, b); befriend(a, c)
        a.e.faces.allow(null, true); until("both") { b.may(a) && c.may(a) }
        a.e.faces.allow(b.id, false); until("not this one") { !b.may(a) }; assertTrue(c.may(a))
        a.e.faces.allow(null, true); until("for all again") { b.may(a) }
        val d = person("Contact"); befriend(a, d); until("a new contact hears it by itself") { d.may(a) }
    }

    @Test fun aChangeOfNameKeepsNoPictureTwice() = runBlocking {
        val (a, b) = pair(); a.e.faces.allow(b.id, true); until("told") { b.may(a) }; a.change(b, 1)
        a.e.account.setProfile("Host at home", ""); until("the name") { b.e.dao.contact(a.id)!!.name == "Host at home" }; a.change(b, 2)
        assertEquals(listOf(1), b.olds(a.id)); assertEquals(listOf(1), a.olds(null))
    }

    @Test fun aDeletedOneGoesThereAndDoesNotComeBack() = runBlocking {
        val (a, b) = pair(); a.e.faces.allow(b.id, true); until("told") { b.may(a) }; a.change(b, 1, 2, 3); assertEquals(listOf(1, 2), b.olds(a.id))
        a.e.faces.drop(null, a.old(null).first().hash); assertEquals(listOf(2), a.olds(null)); until("there as well") { b.olds(a.id) == listOf(2) }
        b.e.faces.drop(a.id, b.old(a.id).single().hash); assertTrue(b.old(a.id).isEmpty()); a.e.chats.send(b.id, "still"); until("arrives") { b.text(a.id).isNotEmpty() }; assertEquals("what I delete of others stays with them", listOf(2), a.olds(null))
    }

    @Test fun blockedOrRemovedNothingStays() = runBlocking {
        val (a, b) = pair(); a.e.faces.allow(b.id, true); b.e.faces.allow(a.id, true); until("both") { a.may(b) && b.may(a) }; a.change(b, 1, 2); b.change(a, 4, 5); assertEquals(listOf(4), a.olds(b.id))
        a.e.chats.block(b.id, true); assertTrue("mine of them", a.old(b.id).isEmpty()); until("theirs of me") { b.old(a.id).isEmpty() && !b.may(a) }
        a.e.chats.block(b.id, false); until("a contact again: what was chosen holds") { b.may(a) }
        a.e.chats.remove(b.id); until("removed") { b.e.dao.contact(a.id)!!.bond == Bond.STRANGER }; assertFalse(b.may(a)); assertFalse(a.e.faces.ruleFlow().first().allows(b.id))
    }

    @Test fun aStrangerCannotAllowOrDeleteAnything() = runBlocking {
        val (a, b) = pair(); val x = person("Player"); x.e.meet(a.id, emptyList())
        x.e.tx { with(x.e) { post(OldFaces(x.e.now(), true), listOf(a.id)) } }; b.e.chats.send(a.id, "hello"); until("arrives") { a.text(b.id).isNotEmpty() }
        assertNull("no book", a.e.tx { kv(Faces.KEY + x.id) }); assertTrue(a.e.dao.chat(x.id) == null)
    }

    @Test fun thereIsALimit() = runBlocking {
        val a = person("Host"); for (n in 1..Faces.MINE + 3) a.wear(n)
        assertEquals("the newest stay", (3..Faces.MINE + 2).toList(), a.olds(null)); assertEquals(Faces.MINE, a.e.faces.roomFlow().first().first)
        assertEquals("what is counted is what lies there", a.old(null).sumOf { a.e.files.file(it.path).length() }, a.e.faces.roomFlow().first().second)
        for (n in 1..5) a.wear(50 + n, 6 shl 20); assertTrue("no more than so many bytes", a.e.faces.roomFlow().first().second <= Faces.MOST); assertEquals("the oldest went", listOf(52, 53, 54), a.olds(null))
    }

    @Test fun theSweepLeavesThem() = runBlocking {
        val a = person("Host"); a.wear(1); a.wear(2); val f = a.e.files.file(a.old(null).single().path); assertTrue(f.setLastModified(System.currentTimeMillis() - 5 * 86_400_000L))
        a.e.media.sweep(); assertEquals(listOf(1), a.olds(null))
    }

    @Test fun theSecondPhoneHasThemAndFollows() = runBlocking {
        val (a, b) = pair(); a.e.faces.allow(b.id, true); b.e.faces.allow(a.id, true); until("both") { a.may(b) && b.may(a) }; a.change(b, 1, 2); b.change(a, 4, 5)
        val n = link(a); until("they came along", 40) { n.olds(null) == listOf(1) && n.olds(b.id) == listOf(4) }; assertTrue(n.e.faces.ruleFlow().first().allows(b.id))
        a.wear(3); until("one more on both", 40) { n.olds(null) == listOf(1, 2) }
        n.e.faces.drop(null, n.old(null).first().hash); until("deleted everywhere") { a.olds(null) == listOf(2) && b.olds(a.id).none { it == 1 } }
        n.e.faces.drop(b.id, n.old(b.id).single().hash); until("theirs, too") { a.old(b.id).isEmpty() }
        n.e.faces.allow(null, false); until("switched off from there") { !a.e.faces.ruleFlow().first().let { it.all || it.allows(b.id) } && b.old(a.id).isEmpty() }
    }

    @Test fun aBackupBringsThemWithPhotosAndLeavesNoHolesWithout() = runBlocking {
        val (a, b) = pair(); a.e.faces.allow(b.id, true); until("told") { b.may(a) }; a.change(b, 1, 2); until("sent") { a.e.dao.outboxFlow().first() == 0 }
        val (file, key) = a.saved(true); a.e.faces.allow(b.id, false); until("off after the backup") { !b.may(a) }; a.close(); phones -= a
        val r = Phone("New phone").also { phones += it }; r.e.account.restore(file.inputStream(), key); r.e.wanted.value = true; r.online()
        assertEquals(listOf(1), r.olds(null)); until("what this phone says is what they know") { b.may(a) == r.e.faces.ruleFlow().first().allows(b.id) }
    }

    @Test fun theChoiceMovesToTheNewAccountOfAContact() = runBlocking {
        val (a, b) = pair(); b.e.faces.allow(a.id, true); a.e.faces.allow(b.id, true); until("both") { b.may(a) && a.may(b) }; a.change(b, 1, 2); val old = a.id
        a.e.net().deleteAccount(); until("signed out", 40) { a.e.signedOut.value > 0 }; val m = a.e.account.reopen()
        until("the contact follows", 40) { b.e.dao.chat(m.id) != null && b.e.dao.chat(old) == null }
        assertEquals(listOf(1), b.olds(m.id)); assertTrue(b.e.faces.ruleFlow().first().let { it.allows(m.id) && old !in it.each }); assertEquals("mine are still mine", listOf(1), a.olds(null))
    }

    @Test fun halfABookIsAnEmptyOne() = runBlocking {
        val a = person("Host"); a.wear(1); a.wear(2); a.e.files.file(a.old(null).single().path).delete(); assertTrue("a file that is not there is not shown", a.old(null).isEmpty())
        a.e.tx { put(Kv(Faces.KEY + Faces.OWN, "{broken".encodeToByteArray())) }; assertTrue(a.old(null).isEmpty()); a.wear(3); assertEquals(listOf(2), a.olds(null)); assertNotNull(a.e.me.value)
    }
}
