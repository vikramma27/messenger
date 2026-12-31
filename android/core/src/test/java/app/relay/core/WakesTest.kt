package app.relay.core

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files as JFiles
import java.time.LocalDate
import java.time.ZoneId

/** One person wakes another: agreement, rounds, naps, clocks, and what the other one hears. Real phones, the real service; the time of the morning is given. */
@RunWith(RobolectricTestRunner::class)
class WakesTest {
    private val phones = ArrayList<Phone>()
    private lateinit var relay: Relay
    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }
    private val zone = ZoneId.of("Asia/Kolkata")
    private val day = LocalDate.of(2031, 3, 5).toEpochDay()
    private fun at(h: Int, m: Int, d: Long = day, s: Int = 0) = LocalDate.ofEpochDay(d).atTime(h, m, s).atZone(zone).toInstant().toEpochMilli()
    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it }
    private suspend fun pair(): Pair<Phone, Phone> { val a = person("Host"); val b = person("Guest"); befriend(a, b); return a to b }
    private fun Phone.wake(id: String) = e.dao.wake(id)
    private suspend fun Phone.plans(now: Long) = e.wakes.plan(now, zone)
    private suspend fun Phone.due(now: Long) = e.wakes.due(now, zone).map { it.id }
    /** [a] asks, [b] agrees, and both know it. */
    private suspend fun agreed(a: Phone, b: Phone, minute: Int = 360, repeat: Int = Repeat.ONCE, days: Int = 0, start: Long = day): String {
        val id = a.e.wakes.ask(b.id, minute, repeat, days, start, text = "The train"); until("asked") { b.wake(id) != null }
        b.e.wakes.agree(id, true); until("agreed") { a.wake(id)?.yes == Yes.YES }; return id
    }

    @Test fun nothingRingsBeforeAYes() = runBlocking {
        val (a, b) = pair(); val id = a.e.wakes.ask(b.id, 360, Repeat.ONCE, 0, day, text = "The train"); until("asked") { b.wake(id) != null }
        b.plans(at(5, 0)); assertEquals("not agreed", 0L, b.wake(id)!!.next); assertTrue(b.due(at(6, 0)).isEmpty())
        val m = b.e.dao.message(id)!!; assertEquals(MessageKind.WAKE, m.kind); assertFalse("it is news", m.read); assertEquals("The train", m.body)
        b.e.wakes.agree(id, true); until("agreed") { a.wake(id)?.yes == Yes.YES }; b.plans(at(5, 0)); a.plans(at(5, 0))
        assertEquals(at(6, 0), b.wake(id)!!.next); assertEquals("the phone of the one who asks does not ring", 0L, a.wake(id)!!.next); assertEquals(listOf(id), b.due(at(6, 0)))
        b.e.wakes.agree(id, false); until("taken back") { a.wake(id)?.yes == Yes.NO }; b.plans(at(5, 30)); assertTrue(b.due(at(6, 0)).isEmpty())
    }
    /** A changed app names a plan like another message, to put its words there. */
    @Test fun aPlanNamedLikeAMessageLeavesItAlone() = runBlocking {
        val (a, b) = pair(); val said = b.e.chats.send(a.id, "My own words"); until("arrived") { a.e.dao.message(said) != null }
        a.e.tx { with(a.e.chats) { say(chat(b.id)!!, WakeState(said, 360, Repeat.ONCE, 0, day, text = "Others", at = 5)); say(chat(b.id)!!, WakeState(said, 370, Repeat.ONCE, 0, day, text = "Others again", at = 6)) } }
        a.e.kick(); until("heard") { b.wake(said)?.minute == 370 }; assertEquals("My own words", b.e.dao.message(said)!!.body)
    }
    /** Six o'clock, nobody answers: three rounds, then it is quiet and the other one hears it. */
    @Test fun threeRoundsAndThenTheOtherOneHearsIt() = runBlocking {
        val (a, b) = pair(); val id = agreed(a, b); b.plans(at(5, 0)); var now = at(6, 0)
        for (round in 1..Wakes.ROUNDS) {
            assertEquals("round $round", listOf(id), b.due(now)); assertEquals(round, b.e.wakes.ringing(id, now)!!.round); assertTrue("it rings once a round", b.due(now).isEmpty()); assertNull(b.e.wakes.ringing(id, now))
            now = b.wake(id)!!.next; assertEquals(at(6, 3 * round), now)
        }
        assertTrue("no fourth one", b.due(now).isEmpty()); assertEquals(Woken.MISSED, b.wake(id)!!.state); assertEquals("a single one is over", 0L, b.wake(id)!!.next); assertTrue(Wakes.over(b.wake(id)!!))
        until("the other one hears it") { a.wake(id)?.state == Woken.MISSED }; b.plans(now); assertTrue(b.due(now + 86_400_000).isEmpty())
    }
    private suspend fun calling(a: Phone, b: Phone, repeat: Int = Repeat.ONCE): String {
        val id = a.e.wakes.ask(b.id, 360, repeat, 0, day, text = "The train", call = true); until("asked") { b.wake(id) != null }; assertTrue(b.e.wakes.more(id).call); b.e.wakes.agree(id, true); until("agreed") { a.wake(id)?.yes == Yes.YES }
        a.e.tx { put(a.wake(id)!!.copy(zone = "Asia/Kolkata")) }; return id
    }
    /** The phone was off or without a network: nothing is heard of it, and that is said once, a quarter of an hour later. */
    @Test fun noWordIsAlsoAnAnswer() = runBlocking {
        val (a, b) = pair(); val id = calling(a, b, Repeat.DAILY); assertEquals(at(6, 15), a.e.wakes.nextUnheard()); assertTrue(a.e.wakes.silent(at(6, 14)).isEmpty())
        assertEquals(listOf(id), a.e.wakes.silent(at(6, 15)).map { it.id }); assertTrue("once", a.e.wakes.silent(at(6, 20)).isEmpty()); assertEquals("and again the next day", at(6, 15, day + 1), a.e.wakes.nextUnheard())
        assertTrue("my own phone was off for days: nobody is rung for what is long over", a.e.wakes.silent(at(9, 0, day + 3)).isEmpty()); assertEquals(at(6, 15, day + 4), a.e.wakes.nextUnheard())
        a.e.tx { put(a.wake(id)!!.copy(state = Woken.LATER, stateAt = at(6, 1, day + 4), until = at(6, 31, day + 4))) }; assertEquals("sleeps on, and was heard", at(6, 46, day + 4), a.e.wakes.nextUnheard())
        a.e.tx { put(a.wake(id)!!.copy(state = Woken.AWAKE, stateAt = at(6, 32, day + 4))) }; assertTrue(a.e.wakes.silent(at(6, 50, day + 4)).isEmpty()); assertEquals(at(6, 15, day + 5), a.e.wakes.nextUnheard())
        a.e.wakes.stop(id); assertNull(a.e.wakes.nextUnheard())
    }
    @Test fun theOneWhoAskedMayCallOnceNobodyAnswers() = runBlocking {
        val (a, b) = pair(); val id = calling(a, b); val over = at(6, 9)
        assertFalse("nothing has happened", a.e.wakes.callNow(id, over)); assertFalse(b.e.wakes.mayRing(a.id, over))
        a.e.tx { put(a.wake(id)!!.copy(state = Woken.MISSED, stateAt = over)) }; b.e.tx { put(b.wake(id)!!.copy(state = Woken.MISSED, stateAt = over)) }
        assertTrue(a.e.wakes.callNow(id, over)); assertFalse("once a morning", a.e.wakes.callNow(id, over)); assertTrue("and it is not said again as silence", a.e.wakes.silent(at(6, 20)).isEmpty())
        assertTrue(b.e.wakes.mayRing(a.id, over + 60_000)); assertFalse("half an hour", b.e.wakes.mayRing(a.id, over + 31 * 60_000)); assertFalse("only this person", b.e.wakes.mayRing("somebody", over + 60_000))
        b.e.wakes.agree(id, false); assertFalse("taken back", b.e.wakes.mayRing(a.id, over + 60_000))
        val c = agreed(a, b, minute = 400); b.e.tx { put(b.wake(c)!!.copy(state = Woken.MISSED, stateAt = over)) }; assertFalse("agreed without a call", b.e.wakes.mayRing(a.id, over + 60_000))
        a.e.wakes.ask(b.id, 400, Repeat.ONCE, 0, day, text = "The train", id = c, call = true); until("a call is something new to agree to") { b.wake(c)?.yes == Yes.OPEN && a.wake(c)?.yes == Yes.OPEN }
    }
    @Test fun againInAWhileButNotForEver() = runBlocking {
        val (a, b) = pair(); val id = agreed(a, b); b.plans(at(5, 0)); var now = at(6, 0); b.due(now); b.e.wakes.ringing(id, now); b.e.wakes.accepted(id, now)
        assertFalse("nobody sleeps on for two hours", b.e.wakes.nap(id, 120, now)); assertFalse(b.e.wakes.nap(id, 0, now)); assertTrue(b.e.wakes.nap(id, 5, now)); assertEquals(at(6, 5), b.wake(id)!!.next); until("told") { a.wake(id)?.state == Woken.LATER }
        assertTrue("until when", a.wake(id)!!.until > 0); b.plans(now); assertEquals("a new plan leaves the morning alone", at(6, 5), b.wake(id)!!.next)
        repeat(Wakes.NAPS - 1) { now = b.wake(id)!!.next; assertEquals(listOf(id), b.due(now)); assertEquals("the rounds begin anew", 1, b.e.wakes.ringing(id, now)!!.round); assertTrue(b.e.wakes.nap(id, 5, now)) }
        now = b.wake(id)!!.next; b.due(now); b.e.wakes.ringing(id, now); assertFalse("five times are enough", b.e.wakes.nap(id, 5, now)); assertEquals("and it goes on ringing", Step.RINGS, b.wake(id)!!.step)
        b.e.wakes.awake(id, now, zone); until("awake") { a.wake(id)?.state == Woken.AWAKE }; assertEquals(0, b.wake(id)!!.naps); assertTrue(b.due(now + 600_000).isEmpty())
    }
    @Test fun whoFallsAsleepOverTheQuestionIsRungAgain() = runBlocking {
        val (a, b) = pair(); val id = agreed(a, b); b.plans(at(5, 0)); b.due(at(6, 0)); b.e.wakes.ringing(id, at(6, 0)); b.e.wakes.accepted(id, at(6, 0), 20_000)
        assertTrue(b.due(at(6, 3)).isEmpty()); assertEquals(listOf(id), b.due(at(6, 3, s = 20))); assertEquals("the rounds go on counting, or it would never end", 2, b.e.wakes.ringing(id, at(6, 3, s = 20))!!.round)
    }
    /** The app is ended while it rings, the phone starts anew: the next round comes all the same. */
    @Test fun endedInTheMiddleItComesBack() = runBlocking {
        val (a, b) = pair(); val id = agreed(a, b); b.plans(at(5, 0)); b.due(at(6, 0)); b.e.wakes.ringing(id, at(6, 0)); b.down(); b.up(); b.plans(at(6, 1)); assertEquals(at(6, 3), b.wake(id)!!.next); assertEquals(listOf(id), b.due(at(6, 4)))
        // off for an hour in the middle: nobody is woken then, and it is said
        b.down(); b.up(); b.plans(at(7, 10)); assertTrue(b.due(at(7, 10)).isEmpty()); until("missed") { a.wake(id)?.state == Woken.MISSED }
    }
    @Test fun aPhoneThatWasOffSaysSo() = runBlocking {
        val (a, b) = pair(); val id = agreed(a, b, repeat = Repeat.DAILY); b.plans(at(5, 0)); b.plans(at(6, 20)); assertEquals("twenty minutes late is still worth it", listOf(id), b.due(at(6, 20)))
        b.plans(at(8, 0)); assertTrue(b.due(at(8, 0)).isEmpty()); until("told") { a.wake(id)?.state == Woken.OFF }; assertEquals("and tomorrow again", at(6, 0, day + 1), b.wake(id)!!.next)
    }
    @Test fun withoutTheInternetItRingsAndTellsLater() = runBlocking {
        val a = person("Host"); val b = relay.join("Guest", "guest", wired = true).also { phones += it }; befriend(a, b); val id = agreed(a, b); b.offline()
        b.plans(at(5, 0)); assertEquals(listOf(id), b.due(at(6, 0))); b.e.wakes.ringing(id, at(6, 0)); b.e.wakes.awake(id, at(6, 1), zone); assertEquals(Woken.NONE, a.wake(id)!!.state)
        b.back(); until("told afterwards") { a.wake(id)?.state == Woken.AWAKE }
    }
    /** The clock of the phone was ahead and is set right in the middle of the morning: what is said after that still counts as newer. */
    @Test fun aClockThatIsSetBackSwallowsNothing() = runBlocking {
        val (a, b) = pair(); val id = agreed(a, b); val ahead = b.e.now() + 3_600_000; b.e.tx { put(wake(id)!!.copy(said = ahead)) }
        b.plans(at(5, 0)); b.due(at(6, 0)); b.e.wakes.ringing(id, at(6, 0)); until("it rings") { a.wake(id)?.state == Woken.RINGS }; assertTrue(a.wake(id)!!.said > ahead)
        b.e.wakes.awake(id, at(6, 1), zone); until("awake") { a.wake(id)?.state == Woken.AWAKE }
    }
    /** Monday to Friday, over a weekend. */
    @Test fun onWeekdays() = runBlocking {
        val (a, b) = pair(); val friday = LocalDate.of(2031, 3, 7).toEpochDay(); val id = agreed(a, b, repeat = Repeat.WEEKDAYS, days = 0x1f, start = friday); b.plans(at(5, 0, friday)); b.due(at(6, 0, friday)); b.e.wakes.ringing(id, at(6, 0, friday)); b.e.wakes.awake(id, at(6, 1, friday), zone)
        assertEquals("Monday", at(6, 0, friday + 3), b.wake(id)!!.next); assertFalse(Wakes.over(b.wake(id)!!))
    }
    @Test fun anotherPlaceAndSummerTime() = runBlocking {
        val (a, b) = pair(); val id = agreed(a, b); b.plans(at(5, 0)); val london = ZoneId.of("Europe/London"); b.e.wakes.plan(at(5, 0), london)
        assertEquals("six o'clock where the sleeper is", LocalDate.ofEpochDay(day).atTime(6, 0).atZone(london).toInstant().toEpochMilli(), b.wake(id)!!.next)
        // The clock goes from one to two that night: half past one does not exist and rings an hour later; when it goes back, it rings once.
        val spring = LocalDate.of(2031, 3, 30).toEpochDay(); val x = agreed(a, b, minute = 90, start = spring); b.e.wakes.plan(at(1, 0, spring), london); assertEquals(LocalDate.ofEpochDay(spring).atTime(2, 30).atZone(london).toInstant().toEpochMilli(), b.wake(x)!!.next)
        val autumn = LocalDate.of(2031, 10, 26).toEpochDay(); val y = agreed(a, b, minute = 90, start = autumn); b.e.wakes.plan(at(1, 0, autumn), london); val first = b.wake(y)!!.next
        b.e.wakes.due(first, london); b.e.wakes.ringing(y, first); b.e.wakes.awake(y, first + 1, london); b.e.wakes.plan(first + 2, london); assertEquals("not a second time an hour later", 0L, b.wake(y)!!.next)
    }
    @Test fun theClockSetBackRingsNothingTwice() = runBlocking {
        val (a, b) = pair(); val id = agreed(a, b, repeat = Repeat.DAILY); b.plans(at(5, 0)); b.due(at(6, 0)); b.e.wakes.ringing(id, at(6, 0)); b.e.wakes.awake(id, at(6, 1), zone); b.plans(at(5, 30)); assertEquals(at(6, 0, day + 1), b.wake(id)!!.next)
        // and in the middle of a morning it does not wait for a day
        b.due(at(6, 0, day + 1)); b.e.wakes.ringing(id, at(6, 0, day + 1)); b.plans(at(6, 0, day)); assertTrue(b.wake(id)!!.next <= at(6, 1, day))
    }
    /** A yes to six o'clock is none to four, unless this person may always. */
    @Test fun anotherTimeIsAskedAnew() = runBlocking {
        val (a, b) = pair(); val id = agreed(a, b); a.e.wakes.ask(b.id, 240, Repeat.ONCE, 0, day, text = "The train", id = id); until("changed") { b.wake(id)!!.minute == 240 }; assertEquals(Yes.OPEN, b.wake(id)!!.yes); b.plans(at(3, 0)); assertEquals(0L, b.wake(id)!!.next); until("the other one knows") { a.wake(id)!!.yes == Yes.OPEN }
        b.e.wakes.agree(id, true, always = true); a.e.wakes.ask(b.id, 300, Repeat.ONCE, 0, day, text = "Other words", id = id); until("changed again") { b.wake(id)!!.minute == 300 }; assertEquals("may always", Yes.YES, b.wake(id)!!.yes)
        val more = a.e.wakes.ask(b.id, 400, Repeat.ONCE, 0, day); until("agreed by itself") { a.wake(more)?.yes == Yes.YES }; b.e.wakes.always(b.e.tx { wake(id)!!.chat }, false); until("both end") { a.wake(id)?.yes == Yes.NO && a.wake(more)?.yes == Yes.NO }; b.plans(at(3, 0)); assertTrue(b.due(at(5, 0)).isEmpty())
        // only other words: the yes stays
        val c = agreed(a, b, minute = 500); a.e.wakes.ask(b.id, 500, Repeat.ONCE, 0, day, text = "Bring the tickets", id = c); until("new words") { b.wake(c)!!.text == "Bring the tickets" }; assertEquals(Yes.YES, b.wake(c)!!.yes)
    }
    @Test fun takenBackBlockedOrDeletedNothingRings() = runBlocking {
        val (a, b) = pair(); val id = agreed(a, b); b.plans(at(5, 0)); b.due(at(6, 0)); b.e.wakes.ringing(id, at(6, 0)); a.e.wakes.stop(id); until("also while it rings") { b.wake(id)!!.gone }; assertEquals(0L, b.wake(id)!!.next); assertTrue(b.due(at(6, 3)).isEmpty())
        val x = agreed(a, b, minute = 420); b.plans(at(5, 0)); b.e.chats.block(a.id, true); assertTrue("blocked", b.due(at(7, 0)).isEmpty()); b.plans(at(5, 0)); assertEquals(0L, b.wake(x)!!.next); b.e.chats.block(a.id, false)
        val y = agreed(a, b, minute = 430); b.e.chats.clear(a.id, whole = true); until("told") { a.wake(y)?.yes == Yes.NO }; assertNull(b.wake(y))
    }
    @Test fun onlyWhoAskedChangesIt() = runBlocking {
        val (a, b) = pair(); val id = agreed(a, b); assertTrue(runCatching { b.e.wakes.ask(a.id, 100, Repeat.ONCE, 0, day, id = id) }.isFailure); assertTrue(runCatching { a.e.wakes.agree(id, true) }.isFailure)
        for (bad in listOf(1440, -1)) assertTrue(runCatching { a.e.wakes.ask(b.id, bad, Repeat.ONCE, 0, day) }.isFailure); assertTrue(runCatching { a.e.wakes.ask(b.id, 1, Repeat.WEEKDAYS, 0, day) }.isFailure); assertTrue(runCatching { a.e.wakes.ask(b.id, 1, Repeat.ONCE, 0, Long.MAX_VALUE) }.isFailure)
        repeat(Wakes.MOST - 1) { a.e.wakes.ask(b.id, 100 + it, Repeat.ONCE, 0, day) }; assertTrue("not a hundred", runCatching { a.e.wakes.ask(b.id, 99, Repeat.ONCE, 0, day) }.isFailure)
    }
    @Test fun oneCanWakeOneself() = runBlocking {
        val a = person("Host"); val id = a.e.wakes.ask(a.id, 360, Repeat.ONCE, 0, day); a.plans(at(5, 0)); assertEquals(listOf(id), a.due(at(6, 0))); a.e.wakes.ringing(id, at(6, 0)); a.e.wakes.skip(id, at(6, 0), zone); assertEquals(Woken.SKIPPED, a.wake(id)!!.state)
    }
    /** The morning list is shown to the other one only while the sleeper wants it. */
    @Test fun theMorningListIsShownOnlyIfWished() = runBlocking {
        val (a, b) = pair(); val id = agreed(a, b); b.e.wakes.tick(id, 0, true); b.e.wakes.able(Unable.BATTERY); until("a word came") { a.wake(id)!!.flags == Unable.BATTERY }; assertEquals("not shared", 0, a.wake(id)!!.steps); b.e.wakes.share(id, true); until("shared") { a.wake(id)!!.steps == 1 }
        b.e.wakes.tick(id, 2, true); until("goes on") { a.wake(id)!!.steps == 5 }; b.e.wakes.share(id, false); until("and is gone") { a.wake(id)!!.steps == 0 && !a.wake(id)!!.shares }; assertEquals(5, b.wake(id)!!.steps)
    }

    /** Version 7 becomes 8, the one with [WakeUp]. By itself, so that its number can be changed when another step comes before it. */
    @Test fun theDatabaseBeforeTheWakeUpsGetsIts() {
        File("schemas/app.relay.core.Db/$WAKE.json").takeIf { it.exists() }?.copyTo(File("build/shots/schema-$WAKE.json").also { it.parentFile!!.mkdirs() }, overwrite = true)
        val file = File(JFiles.createTempDirectory("old").toFile(), "db"); val schema = json.parseToJsonElement(File("schemas/app.relay.core.Db/${WAKE - 1}.json").readText()).jsonObject.getValue("database").jsonObject
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            for (t in schema.getValue("entities").jsonArray.map { it.jsonObject }) {
                val name = t.getValue("tableName").jsonPrimitive.content; fun run(sql: String) = db.execSQL(sql.replace("\${TABLE_NAME}", name))
                assertFalse("the wake-ups are new", name == "WakeUp"); run(t.getValue("createSql").jsonPrimitive.content); t["indices"]?.jsonArray?.forEach { run(it.jsonObject.getValue("createSql").jsonPrimitive.content) }; t["contentSyncTriggers"]?.jsonArray?.forEach { run(it.jsonPrimitive.content) }
            }
            schema.getValue("setupQueries").jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
            db.insertOrThrow("Kv", null, ContentValues().apply { put("k", "kept"); put("v", byteArrayOf(7)) }); db.version = WAKE - 1
        }
        val db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), Db::class.java, file.path).addMigrations(*Db.MIGRATIONS).allowMainThreadQueries().build()
        try { val dao = db.dao(); assertEquals(7, dao.kv("kept")!!.single().toInt()); assertTrue(dao.liveWakes().isEmpty()); dao.put(WakeUp("x", "c", "m", "s")); assertEquals("m", dao.wake("x")!!.maker) } finally { db.close() }
    }
    private companion object { const val WAKE = 8 }
}
