package app.relay.core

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
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** Rare moments of notes, reminders and files: a late alarm, a clock that jumps, words written over each other, names with signs in them. */
@RunWith(RobolectricTestRunner::class)
class SharedEdgesTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String) = relay.join(name, name.lowercase(), wired = true).also { phones += it }
    private suspend fun pair(): Pair<Phone, Phone> { val a = person("Host"); val b = person("Guest"); befriend(a, b); return a to b }

    @Test fun aReminderWhoseAlarmComesLateStillRings() = runBlocking {
        val a = person("Host"); val z = ZoneId.of("Asia/Kolkata")
        val day = LocalDate.of(2027, 1, 11).toEpochDay()
        val eight = Nudges.instant(Nudges.slot(day, 480), z)
        val r = a.e.together.remind(a.id, "Tablets", listOf(a.id), listOf(480), Repeat.DAILY, 0, day, 0)
        a.e.together.plan(eight - 3_600_000, z)
        assertEquals(eight, a.e.dao.nudge(r)!!.next)
        // Android holds the alarm back; meanwhile the app plans again, because a message came or the clock was set.
        a.e.together.plan(eight + 5_000, z); a.e.together.plan(eight + 60_000, z)
        val due = a.e.together.due(eight + 90_000, z)
        assertEquals("it is still due", listOf(r), due.map { it.nudge.id })
        a.e.together.rung(due.single(), true, eight + 90_000, z)
        assertTrue("once", a.e.together.due(eight + 95_000, z).isEmpty())
        assertEquals("tomorrow at eight", eight + 86_400_000, a.e.dao.nudge(r)!!.next)
    }

    @Test fun aReminderNobodySawIsToldOfLater() = runBlocking {
        val (a, b) = pair(); val z = ZoneId.of("Asia/Kolkata")
        val day = LocalDate.of(2027, 1, 11).toEpochDay()
        a.e.together.remind(b.id, "Water the plants", listOf(a.id), listOf(480), Repeat.ONCE, 0, day, 0)
        val eight = Nudges.instant(Nudges.slot(day, 480), z)
        a.e.together.plan(eight - 60_000, z)
        val d = a.e.together.due(eight + 7 * 3_600_000, z).single()
        a.e.together.rung(d, false, eight + 7 * 3_600_000, z)
        val m = a.e.dao.remindersFlow().first().single()
        assertEquals("Water the plants", m.text); assertEquals(Missed.UNTOLD, m.missed); assertEquals(b.id, m.chat); assertEquals("with the time it was for", eight, m.at)
        assertEquals("it was for once: nothing comes after it", 0L, a.e.dao.nudge(d.nudge.id)!!.next)
    }

    @Test fun bothTimesInsideTheSkippedHourRing() = runBlocking {
        val a = person("Host"); val z = ZoneId.of("Europe/Berlin")
        val day = LocalDate.of(2027, 3, 28).toEpochDay() // at two the clock goes to three
        val r = a.e.together.remind(a.id, "Feed the baby", listOf(a.id), listOf(130, 160), Repeat.DAILY, 0, day, 0) // 2:10 and 2:40
        a.e.together.plan(ZonedDateTime.of(2027, 3, 28, 1, 30, 0, 0, z).toInstant().toEpochMilli(), z)
        val first = ZonedDateTime.of(2027, 3, 28, 3, 10, 0, 0, z).toInstant().toEpochMilli()
        assertEquals("the first rings at ten past three", first, a.e.dao.nudge(r)!!.next)
        a.e.together.rung(a.e.together.due(first, z).single(), true, first + 1_000, z)
        val second = first + 30 * 60_000
        assertEquals("the second half an hour later, not tomorrow", second, a.e.dao.nudge(r)!!.next)
        a.e.together.plan(first + 60_000, z)
        assertEquals("also after it was planned again", second, a.e.dao.nudge(r)!!.next)
        a.e.together.rung(a.e.together.due(second, z).single(), true, second, z)
        assertEquals("then tomorrow at 2:10, which is there again", ZonedDateTime.of(2027, 3, 29, 2, 10, 0, 0, z).toInstant().toEpochMilli(), a.e.dao.nudge(r)!!.next)
    }

    @Test fun theHourThatComesTwiceRingsOnce() = runBlocking {
        val a = person("Host"); val z = ZoneId.of("Europe/Berlin")
        val day = LocalDate.of(2027, 10, 31).toEpochDay() // at three the clock goes back to two
        val r = a.e.together.remind(a.id, "Tablets", listOf(a.id), listOf(150), Repeat.DAILY, 0, day, 0) // 2:30
        val before = ZonedDateTime.of(2027, 10, 31, 1, 0, 0, 0, z).toInstant().toEpochMilli()
        a.e.together.plan(before, z)
        val first = before + 90 * 60_000
        assertEquals(first, a.e.dao.nudge(r)!!.next)
        a.e.together.rung(a.e.together.due(first, z).single(), true, first, z)
        a.e.together.plan(first + 50 * 60_000, z) // 2:20 for the second time
        assertEquals("not again an hour later", ZonedDateTime.of(2027, 11, 1, 2, 30, 0, 0, z).toInstant().toEpochMilli(), a.e.dao.nudge(r)!!.next)
    }

    @Test fun wordsThatArriveWhileOneIsTypingAreKeptBesideTheNote() = runBlocking {
        val (a, b) = pair()
        val n = a.e.together.create(b.id, Shared.NOTE, "Recipe", "Rice\nWater")
        until("there") { b.e.dao.list(n)?.body == "Rice\nWater" }
        b.e.together.write(n, "Rice\nWater\nSalt")
        until("the salt arrived") { a.e.dao.list(n)?.body == "Rice\nWater\nSalt" }
        // The Host began typing before the salt came, and writes down only now.
        a.e.together.write(n, "Rice\nWater\nPepper", grew = "Rice\nWater")
        val l = a.e.dao.list(n)!!
        assertEquals("Rice\nWater\nPepper", l.body); assertEquals("the other's line is not lost", "Salt", l.other); assertEquals(b.id, l.otherWho)
        until("the other phone has both too", why = { "there: ${b.e.dao.list(n)}" }) { b.e.dao.list(n)!!.let { it.body == "Rice\nWater\nPepper" && it.other == "Salt" } }
        // Written again without a change: nothing goes out, no new version.
        val at = a.e.dao.list(n)!!.bodyAt
        a.e.together.write(n, "Rice\nWater\nPepper")
        assertEquals(at, a.e.dao.list(n)!!.bodyAt)
        // "Take them in" ends it on both.
        a.e.together.write(n, "Rice\nWater\nPepper\nSalt", settle = true)
        until("settled") { b.e.dao.list(n)!!.let { it.body.endsWith("Salt") && it.other.isEmpty() } }
    }

    @Test fun signsInAFilesNameAreLookedForAsTheyAre() = runBlocking {
        val (a, b) = pair()
        suspend fun file(name: String, kind: Int = FileKind.FILE) = a.e.chats.send(b.id, "", listOf(a.e.media.prepare(kind, "application/pdf", name) { it.write(ByteArray(500)) }))
        val one = file("100%_sure.pdf"); file("1000 leisure.pdf"); file("Plan.pdf")
        suspend fun found(t: String) = a.e.tx { findFiles(t, 51) }.map { it.file.name }
        assertEquals(listOf("100%_sure.pdf"), found("%")); assertEquals(listOf("100%_sure.pdf"), found("_"))
        assertEquals(listOf("100%_sure.pdf"), found("100%_SURE")); assertEquals(listOf("Plan.pdf"), found("plan"))
        assertEquals("only as many as asked for", 2, a.e.tx { findFiles("e.pdf", 2) }.size)
        // Taken away for this person a moment ago, and still to be had back: not among what is found or looked through.
        val photo = a.e.chats.send(b.id, "", listOf(a.e.media.prepare(FileKind.IMAGE, "image/jpeg", "a.jpg") { it.write(ByteArray(500)) }))
        assertEquals(1, a.e.dao.looksFlow(b.id).first().size)
        a.e.tx { away(listOf(one, photo), a.e.now()) }
        assertTrue(found("%").isEmpty()); assertTrue(a.e.dao.looksFlow(b.id).first().isEmpty())
    }

    @Test fun freedSpaceCountsOnlyWhatReallyWent() = runBlocking {
        val (a, b) = pair()
        val g = a.e.chats.send(b.id, "", listOf(a.e.media.prepare(FileKind.FILE, "application/pdf", "sent.pdf") { it.write(ByteArray(3_000)) }))
        until("sent") { b.e.dao.message(g) != null && a.e.dao.message(g)!!.state in SendState.SENT..SendState.READ }
        a.offline()
        val w = a.e.chats.send(b.id, "", listOf(a.e.media.prepare(FileKind.FILE, "application/pdf", "waiting.pdf") { it.write(ByteArray(5_000)) }))
        val size = a.e.dao.files(g).single().size
        assertTrue("$size", size in 3_000L..3_200L) // as it lies on the phone, encrypted
        assertEquals("only the one that is with somebody else", size, a.e.media.free(a.e.dao.files(g) + a.e.dao.files(w)))
        assertTrue("the waiting one stays, or it would be lost", a.e.dao.files(w).single().path != null)
        assertNull(a.e.dao.files(g).single().path)
        assertEquals("nothing more to free", 0L, a.e.media.free(a.e.dao.files(g)))
    }
}
