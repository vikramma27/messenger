package app.relay.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException

/** A picture or video shows in the chat at once and is made in the background; it can be stopped, and a failure leaves nothing behind. */
@RunWith(RobolectricTestRunner::class)
class MakingTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()
    private val bytes = ByteArray(200_000) { (it * 13).toByte() }
    private val part = Media.Part(FileKind.IMAGE, "image/jpeg", width = 40, height = 30, thumb = byteArrayOf(1, 2, 3))

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it }
    private fun Phone.stored() = File(root, "files").walkTopDown().count { it.isFile }

    @Test fun itShowsAtOnceWithItsShareAndGoesWhenItIsMade() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val gate = CompletableDeferred<Unit>()
        val g = a.e.media.sendMaking(b.id, "look", listOf(part)) { _, share -> share(0.4f); gate.await(); a.e.media.prepare(FileKind.IMAGE, "image/jpeg", width = 40, height = 30) { it.write(bytes) } }
        val shown = a.e.dao.files(g).single()
        assertTrue("a stand-in shows in the chat at once", a.e.media.making(shown))
        assertEquals(listOf("look"), a.text(b.id).map { it.body })
        until("its share is on the picture") { a.e.media.progress.value[shown.id] == 0.4f }
        assertTrue(a.e.media.cancellable(g))
        delay(1500)
        assertTrue("nothing leaves before it is made", b.text(a.id).isEmpty())
        gate.complete(Unit)
        until("the other phone has it") { b.e.dao.files(b.text(a.id).firstOrNull()?.guid.orEmpty()).singleOrNull()?.state == FileState.READY }
        val got = b.e.dao.files(b.text(a.id).single().guid).single()
        assertArrayEquals(bytes, b.e.media.open(got).use { it.readBytes() })
        assertFalse("the real file took the stand-in's place", a.e.media.making(a.e.dao.files(g).single()))
        assertEquals("one row, the same one", shown.id, a.e.dao.files(g).single().id)
        assertFalse("gone out: no taking back any more", a.e.media.cancel(g))
    }

    /** The phone's clock lags two seconds behind the service's: what is still being made does not jump above what was sent before it. */
    @Test fun whatIsStillBeingMadeStaysBelowWhatWentBeforeIt() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        a.e.wanted.value = false
        until("offline") { a.e.online.value == Online.OFF }
        a.e.setServerTime(a.e.now() - 2_000)
        val one = a.e.chats.send(b.id, "one")
        val gate = CompletableDeferred<Unit>()
        val two = a.e.media.sendMaking(b.id, "two", listOf(part)) { _, _ -> gate.await(); a.e.media.prepare(FileKind.IMAGE, "image/jpeg", width = 40, height = 30) { it.write(bytes) } }
        val three = a.e.chats.send(b.id, "three")
        val before = a.e.dao.message(two)!!.at
        a.e.wanted.value = true
        until("the first went") { a.e.dao.message(one)!!.state in SendState.SENT..SendState.READ }
        assertTrue("the case this is about: the service's time is later than the one the second was written with", a.e.dao.message(one)!!.at > before)
        assertEquals(listOf("one", "two", "three"), a.text(b.id).map { it.body })
        gate.complete(Unit)
        until("all went") { listOf(two, three).all { a.e.dao.message(it)!!.state in SendState.SENT..SendState.READ } }
        until("all there") { b.text(a.id).size == 3 }
        assertEquals("both phones show the same order", b.text(a.id).map { it.body }, a.text(b.id).map { it.body })
    }

    @Test fun stoppingInTheMiddleLeavesNoFileAndNoMessage() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val before = a.stored()
        val started = CompletableDeferred<Unit>()
        var failed: Throwable? = null
        val g = a.e.media.sendMaking(b.id, "", listOf(part, part), onFail = { failed = it }) { i, share ->
            if (i == 1) { share(0.5f); started.complete(Unit); delay(60_000) }
            a.e.media.prepare(FileKind.IMAGE, "image/jpeg") { it.write(bytes) }
        }
        started.await()
        assertTrue(a.e.media.cancel(g))
        assertNull("no message", a.e.dao.message(g))
        assertTrue("no rows", a.e.dao.files(g).isEmpty())
        assertNull("nothing waits to go", a.e.dao.outboxOf(g))
        assertEquals("the first one, already made, is gone too", before, a.stored())
        assertTrue(a.e.media.progress.value.isEmpty())
        assertNull("stopping is not a failure", failed)
        delay(1500)
        assertTrue("the other phone got nothing", b.text(a.id).isEmpty())
    }

    @Test fun aFailureTakesItBackAndSaysWhy() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val why = CompletableDeferred<Throwable>()
        val g = a.e.media.sendMaking(b.id, "clip", listOf(part), onFail = { why.complete(it) }) { _, _ -> throw IOException("write failed: ENOSPC (No space left on device)") }
        assertTrue(why.await().message!!.contains("ENOSPC"))
        until("taken back") { a.e.dao.message(g) == null }
        assertTrue(a.e.dao.files(g).isEmpty())
    }

    @Test fun aStandInLeftByAnEndedAppIsNotSent() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val stand = FileRow(message = "", kind = FileKind.VIDEO, mime = "video/mp4", size = 0, key = "", hash = "making:left-over")
        val g = a.e.chats.send(b.id, "", listOf(stand))
        until("marked as not sent") { a.e.dao.message(g)?.state == SendState.FAILED }
        assertTrue(a.e.dao.outboxOf(g)!!.nextAt == Outbox.NEVER)
    }

    @Test fun aRefusedProfilePictureSaysWhyAndIsTriedAgain() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val big = ByteArray(26 shl 20) { it.toByte() } // the test service takes up to 25 MB
        val f = a.e.media.prepare(FileKind.IMAGE, "image/jpeg", width = 512, height = 512) { it.write(big) }
        a.e.account.setProfile("Host", "", f)
        until("refused, with the reason") { a.e.media.refused.value["profile"]?.why?.status == 413 }
        val row = a.e.media.refused.value.getValue("profile").row
        val next = a.e.dao.outboxRow(row)!!.nextAt
        assertTrue("tried again after some minutes, not never", next != Outbox.NEVER && next > a.e.now())
        a.e.media.retry("profile")
        assertNull(a.e.media.refused.value["profile"])
        until("asked again at once, refused again") { a.e.media.refused.value["profile"] != null }
    }

    @Test fun aLinkPictureTravelsEncryptedAndIsKept() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val small = ByteArray(30_000) { (it * 3).toByte() }
        val r = a.e.media.linkPicture(48, 32, null) { it.write(small) }
        assertTrue(r.blob.isNotEmpty())
        assertNotNull("the sender keeps its own copy", a.e.media.linkPicture(r))
        val p = b.e.media.linkPicture(r)!!
        assertArrayEquals(small, b.e.media.open(p).use { it.readBytes() })
        assertEquals("asked once, then kept", p, b.e.media.linkPicture(r))
    }

    /** Making a video takes minutes. Whoever becomes a contact meanwhile was not there when the people were chosen, so they do not get it. */
    @Test fun whoBecomesAContactWhileAStatusIsMadeDoesNotGetIt() = runBlocking {
        val a = person("Host"); val b = person("Guest"); val c = person("Player"); befriend(a, b)
        val gate = CompletableDeferred<Unit>()
        a.e.media.postMaking(listOf(Media.Piece("for those who were there") { gate.await(); a.e.media.prepare(FileKind.IMAGE, "image/jpeg", width = 40, height = 30) { it.write(bytes) } }), 24, emptySet(), among = setOf(b.id))
        befriend(a, c)
        gate.complete(Unit)
        until("the one who was there has it") { b.e.dao.storiesFlow(a.id, 0).first().isNotEmpty() }
        a.e.chats.send(c.id, "after it"); until("what comes after it has arrived") { c.text(a.id).any { it.body == "after it" } }
        assertTrue("the new contact does not", c.e.dao.storiesFlow(a.id, 0).first().isEmpty())
    }

    @Test fun anAnswerToAStatusShowsItsPicture() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val pic = a.e.media.prepare(FileKind.IMAGE, "image/jpeg", width = 40, height = 30, thumb = byteArrayOf(9, 8, 7)) { it.write(bytes) }
        a.e.chats.postStory("sunrise", 0, pic, 24, emptySet())
        until("the status is there") { b.e.dao.storiesFlow(a.id, 0).first().isNotEmpty() }
        val s = b.e.dao.storiesFlow(a.id, 0).first().single()
        // As the status page quotes it: the part of the status as the message answered.
        b.e.chats.send(a.id, "lovely", reply = Message(guid = s.guid, chat = s.who, sender = s.who, mine = false, at = s.at, body = "Status · sunrise"))
        until("the answer is there") { a.text(b.id).any { it.body == "lovely" } }
        val q = json.decodeFromString(Quote.serializer(), a.text(b.id).first { it.body == "lovely" }.reply)
        assertEquals(s.guid, q.id)
        assertEquals(FileKind.IMAGE, q.kind)
        assertArrayEquals("its picture travels with the answer", byteArrayOf(9, 8, 7), q.thumb.unb64())
    }

    @Test fun aReactionToAStatusIsInBothChatsAndEndsWithIt() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        val pic = a.e.media.prepare(FileKind.IMAGE, "image/jpeg", width = 40, height = 30, thumb = byteArrayOf(4, 5, 6)) { it.write(bytes) }
        a.e.chats.postStory("", 0, pic, 24, emptySet())
        until("the status is there") { b.e.dao.storiesFlow(a.id, 0).first().isNotEmpty() }
        val s = b.e.dao.storiesFlow(a.id, 0).first().single()
        b.e.chats.send(a.id, "❤️", reply = Message(guid = s.guid, chat = s.who, sender = s.who, mine = false, at = s.at, body = "Status"))
        until("the owner has it in the chat") { a.text(b.id).any { it.body == "❤️" } }
        for (m in listOf(a.text(b.id).single { it.body == "❤️" }, b.text(a.id).single { it.body == "❤️" })) {
            val q = json.decodeFromString(Quote.serializer(), m.reply)
            assertTrue("it is marked as a status", q.status)
            assertEquals(s.guid, q.id)
            assertArrayEquals("with its small picture", byteArrayOf(4, 5, 6), q.thumb.unb64())
        }
        // taking it back removes it on both sides
        b.e.chats.delete(listOf(b.text(a.id).single { it.body == "❤️" }), everywhere = true)
        until("gone on both sides") { a.text(b.id).none { it.body == "❤️" && !it.deleted } && b.text(a.id).none { it.body == "❤️" && !it.deleted } }
        // a day later the status has ended; an answer to it keeps its picture
        b.e.chats.send(a.id, "lovely", reply = Message(guid = s.guid, chat = s.who, sender = s.who, mine = false, at = s.at, body = "Status"))
        until("the answer is there") { a.text(b.id).any { it.body == "lovely" } }
        val later = b.e.now() + 25 * Engine.HOUR
        assertTrue("seen as ended after 24 hours", b.e.dao.storiesFlow(a.id, later).first().isEmpty())
        assertTrue(b.e.dao.story(s.guid)!!.expiresAt in (b.e.now() + 23 * Engine.HOUR)..later)
        assertTrue(json.decodeFromString(Quote.serializer(), a.text(b.id).single { it.body == "lovely" }.reply).thumb.isNotEmpty())
    }

    @Test fun statusPartsArePostedInOrderAndGoOnAfterAFailure() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        var fail = true
        var again: (() -> Unit)? = null
        val failed = CompletableDeferred<Throwable>()
        val pieces = (1..3).map { n ->
            Media.Piece(if (n == 1) "first" else "") { share ->
                share(0.5f)
                if (n == 2 && fail) { fail = false; throw IOException("write failed: ENOSPC (No space left on device)") }
                a.e.media.prepare(FileKind.VIDEO, "video/mp4", millis = 90_000) { it.write(byteArrayOf(n.toByte())) }
            }
        }
        a.e.media.postMaking(pieces, 24, emptySet()) { x, go -> again = go; failed.complete(x) }
        assertTrue(failed.await().message!!.contains("ENOSPC"))
        until("the first is posted, the rest waits") { a.e.dao.storiesFlow(a.id, 0).first().size == 1 && a.e.media.posting.value.isEmpty() }
        again!!()
        until("all three, in order") { b.e.dao.storiesFlow(a.id, 0).first().size == 3 }
        val got = b.e.dao.storiesFlow(a.id, 0).first()
        assertEquals("first", got.first().text)
        assertTrue(got.zipWithNext().all { (x, y) -> x.at <= y.at })
    }
}
