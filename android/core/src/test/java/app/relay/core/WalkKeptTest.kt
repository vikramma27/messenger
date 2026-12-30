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

/** The walk in the database of the phone, in the person's own copy, and beside a picture on its way to somebody. */
@RunWith(RobolectricTestRunner::class)
class WalkKeptTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()
    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }
    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it }
    private fun phone(name: String) = Phone(name).also { phones += it }

    private suspend fun Phone.steps() = e.walks.days(0L..100_000L).first().values.sumOf { Walk.tally(it, DayPart.WHOLE.quarters, Body()).steps }
    private fun Phone.look(count: Long, minutes: Long) = StepLook(count, minutes * 60_000, 1_780_000_000_000 + minutes * 60_000, 1, "UTC")
    private suspend fun Phone.walked(n: Long) { e.walks.begin(look(100, 10)); e.walks.note(look(100 + n, 25)) }

    @Test fun nothingIsCountedBeforeItIsTurnedOn() = runBlocking {
        val a = person("Host"); a.e.walks.note(a.look(5_000, 10)); a.e.walks.note(a.look(6_000, 25)); assertEquals(0L, a.steps()); assertFalse(a.e.walks.plan().on)
        a.e.walks.begin(a.look(6_000, 26)); assertEquals("what was walked before is not known", 0L, a.steps()); assertTrue(a.e.walks.plan().since > 0)
        a.e.walks.note(a.look(6_900, 41)); a.e.walks.note(a.look(6_900, 41)); assertEquals("a look twice counts once", 900L, a.steps())
        a.down(); a.up(); a.e.walks.note(a.look(7_000, 56)); assertEquals("the app was away in between", 1_000L, a.steps())
    }
    @Test fun withoutAFirstLookItBeginsWithTheNextOne() = runBlocking { val a = person("Host"); a.e.walks.begin(null); a.e.walks.note(a.look(90_000, 10)); assertEquals(0L, a.steps()); a.e.walks.note(a.look(90_400, 25)); assertEquals(400L, a.steps()) }
    /** Some counters say nothing at all, or an old number, for one moment. Everything since the start of the phone was then counted a second time. */
    @Test fun aCounterThatStumblesCountsNothingTwice() = runBlocking {
        val a = person("Host"); a.e.walks.begin(a.look(1_200, 10)); a.e.walks.note(a.look(1_300, 25)); assertEquals(100L, a.steps())
        a.e.walks.note(a.look(0, 40)); assertEquals("nobody walked backwards", 100L, a.steps()); a.e.walks.note(a.look(1_350, 55)); assertEquals("a nothing in between", 150L, a.steps())
        a.e.walks.note(a.look(1_290, 70)); assertEquals("an old number", 150L, a.steps()); a.e.walks.note(a.look(1_290, 85)); a.e.walks.note(a.look(1_400, 100)); assertEquals("said twice", 200L, a.steps())
        a.e.walks.note(a.look(0, 115)); a.e.walks.note(a.look(40, 130)); assertEquals("it goes on from nothing: it has really begun anew", 240L, a.steps()); a.e.walks.note(a.look(90, 145)); assertEquals(290L, a.steps())
    }
    /** The chip hands over what it collected a moment after the app has asked: the first number is some minutes old, the right one comes a second later. */
    @Test fun whatComesAMomentLateIsNotThrownAway() = runBlocking {
        fun Phone.sec(count: Long, s: Long, last: Long = 0) = look(count, 0).copy(up = s * 1_000, at = 1_977_777 * Walk.QUARTER + s * 1_000, last = last * 1_000)
        val a = person("Host"); a.e.walks.begin(a.sec(500, 600)); a.e.walks.note(a.sec(500, 1_200)); a.e.walks.note(a.sec(1_500, 1_201)); assertEquals("the same number, then all at once", 1_000L, a.steps())
        // The old number had moved a little: when it was true, only the counter itself says.
        val b = person("Guest"); b.e.walks.begin(b.sec(500, 600, 590)); b.e.walks.note(b.sec(700, 1_200, 710)); b.e.walks.note(b.sec(1_500, 1_201, 1_199)); assertEquals("a part first, then the rest", 1_000L, b.steps())
        // What nobody can walk is still left out, however long the number stood before.
        val c = person("Player"); c.e.walks.begin(c.sec(500, 600)); c.e.walks.note(c.sec(500, 90_000)); c.e.walks.note(c.sec(20_000, 90_001)); assertEquals(0L, c.steps())
    }
    /** The recorder of the phone and the counter over a morning, look by look, as the app does it. */
    @Test fun theRecorderAndTheCounterAreNeverAddedUp() = runBlocking {
        val a = person("Host"); val q = 15L; val clock = 1_977_777 * Walk.QUARTER // a whole quarter of an hour
        fun Phone.seen(count: Long, m: Long) = look(count, m).copy(at = clock + m * 60_000)
        fun Phone.said(vararg x: Pair<Long, Int>) = x.map { (m, n) -> Paced(seen(0, m).at, seen(0, m + q).at, n) }
        fun at(n: Long) = n * q
        a.e.walks.begin(a.seen(0, at(1))); a.e.walks.note(a.seen(0, at(1)), emptyList())
        a.e.walks.note(a.seen(400, at(2) + 6), a.said(at(0) to 10, at(1) to 300)); a.e.walks.note(a.seen(800, at(3) + 6), a.said(at(0) to 10, at(1) to 300, at(2) to 310)); a.e.walks.note(a.seen(1_300, at(5) + 6), a.said(at(0) to 10, at(1) to 300, at(2) to 310, at(4) to 200))
        val sum = a.steps(); assertTrue("four quarters by the recorder, 810, and a little of the open one by the counter: $sum", sum in 810L..910L)
        a.e.walks.note(a.seen(1_300, at(5) + 7)); assertEquals("a look without an answer changes nothing", sum, a.steps())
        a.e.walks.note(a.seen(1_300, at(8))); a.e.walks.note(a.seen(1_300, at(8)).let { it.copy(at = it.at - 3_600_000) }); a.e.walks.note(a.seen(1_400, at(9)).let { it.copy(at = it.at - 3_600_000) }); assertEquals("the clock was set back, and still every step counts", sum + 100, a.steps())
        a.e.walks.clear(); a.e.walks.note(a.seen(1_400, at(10)), a.said(at(1) to 300, at(2) to 310)); assertEquals("what was deleted does not come back", 0L, a.steps())
    }
    /** Not every phone sets its counter to nothing when it starts. */
    @Test fun aCounterThatGoesOnOverARestartCountsNothingTwice() = runBlocking {
        val a = person("Host"); a.e.walks.begin(a.look(1_200, 600)); a.e.walks.note(a.look(1_300, 615)); val x = a.look(1_320, 630)
        a.e.walks.note(x.copy(up = 5 * 60_000, boot = 2)); assertEquals("twenty after the restart, not all of them again", 120L, a.steps())
    }
    @Test fun turnedOffItStaysOrGoes() = runBlocking {
        val a = person("Host"); a.walked(800); a.e.walks.change { it.copy(height = 181, goal = 6_000) }
        a.e.walks.end(forget = false); assertEquals(800L, a.steps()); a.e.walks.note(a.look(5_000, 60)); assertEquals("off is off", 800L, a.steps()); assertEquals(181, a.e.walks.plan().height)
        a.e.walks.begin(a.look(9_000, 90)); a.e.walks.note(a.look(9_100, 105)); assertEquals("what was walked while it was off is not known", 900L, a.steps())
        a.e.walks.clear(); assertEquals(0L, a.steps()); assertTrue(a.e.walks.plan().on); a.e.walks.note(a.look(9_300, 120)); assertEquals(200L, a.steps())
        a.e.walks.end(forget = true); assertEquals(0L, a.steps()); assertEquals("nothing of the person is left", WalkPlan(), a.e.walks.plan()); assertNull(a.e.tx { kv(Walks.MARK) })
    }
    @Test fun itGoesIntoTheOwnCopyAndNotToASecondPhone() = runBlocking {
        val a = person("Host"); a.walked(1_234); a.e.walks.change { it.copy(weight = 71) }
        val key = a.e.account.newRecoveryKey(); a.e.account.setRecoveryKey(key); val file = ByteArrayOutputStream().also { a.e.account.backup(it, media = true) }.toByteArray(); assertFalse(String(file, Charsets.ISO_8859_1).contains("weight"))
        a.close(); phones -= a
        val n = phone("New phone"); n.e.account.restore(file.inputStream(), key); assertEquals(1_234L, n.steps()); assertEquals(71, n.e.walks.plan().weight); assertNull("the counter of the old phone says nothing about this one", n.e.tx { kv(Walks.MARK) })
        n.e.walks.note(n.look(50_000, 200)); assertEquals("the first look only marks", 1_234L, n.steps())
        val out = ByteArrayOutputStream(); val k = ByteArray(32) { 3 }; Archive(n.e).write(out, k, media = false, linked = true)
        val m = phone("Second phone"); Archive(m.e).read(out.toByteArray().inputStream(), k, keepAccount = true); assertEquals("a second phone counts for itself", 0L, m.steps()); assertFalse(m.e.walks.plan().on)
    }

    @Test fun theChosenNumbersTravelBesideThePictureAndNothingElse() = runBlocking {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        suspend fun photo() = a.e.media.prepare(FileKind.IMAGE, "image/jpeg") { it.write(ByteArray(9_000) { 5 }) }
        fun Phone.card(g: String) = e.dao.message(g)!!.extra.let { if (it.isEmpty()) null else json.decodeFromString(Extra.serializer(), it).walk }
        val card = WalkCard(look = 1, part = 3, day = a.e.now() / 86_400_000, steps = 4_200, bars = listOf(20, 100, 40, 0)); a.walked(77_000 / 100)
        val g = a.e.chats.send(b.id, "Evening round", listOf(photo()), walk = card); until("there") { b.e.dao.message(g) != null }
        assertEquals(card, b.card(g)); assertEquals(card, a.card(g)); assertEquals(0L, b.steps())
        // changed words keep it, a picture that goes on to others leaves it behind
        a.e.chats.edit(a.e.dao.message(g)!!, "Evening round!"); until("changed") { b.e.dao.message(g)!!.body == "Evening round!" }; assertEquals(card, b.card(g))
        until("the picture") { b.e.dao.files(g).single().state == FileState.READY }; b.e.chats.forward(listOf(b.e.dao.message(g)!!), listOf(b.id)); val on = b.text(b.id).single(); assertNull("forwarded, it is a picture and no numbers", b.card(on.guid))
        // without a picture, with two, or with numbers nobody walks: no card
        val none = a.e.chats.send(b.id, "Only words", walk = card); val two = a.e.chats.send(b.id, "Two", listOf(photo(), photo()), walk = card); val much = a.e.chats.send(b.id, "Much", listOf(photo()), walk = card.copy(steps = 99_000_000))
        until("all there") { listOf(none, two, much).all { b.e.dao.message(it) != null } }; for (x in listOf(none, two, much)) assertNull(b.card(x)); assertNotNull(a.card(two))
    }

    /** Version 4 becomes 5, the one with [WalkDay]. By itself, so that its number can be changed when another step comes before it. */
    @Test fun theDatabaseBeforeTheWalkGetsIts() {
        File("schemas/app.relay.core.Db/$WALK.json").takeIf { it.exists() }?.copyTo(File("build/shots/schema-$WALK.json").also { it.parentFile!!.mkdirs() }, overwrite = true)
        val file = File(JFiles.createTempDirectory("old").toFile(), "db"); val schema = json.parseToJsonElement(File("schemas/app.relay.core.Db/${WALK - 1}.json").readText()).jsonObject.getValue("database").jsonObject
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            for (t in schema.getValue("entities").jsonArray.map { it.jsonObject }) {
                val name = t.getValue("tableName").jsonPrimitive.content; fun run(sql: String) = db.execSQL(sql.replace("\${TABLE_NAME}", name))
                assertFalse("the walk is new", name == "WalkDay"); run(t.getValue("createSql").jsonPrimitive.content); t["indices"]?.jsonArray?.forEach { run(it.jsonObject.getValue("createSql").jsonPrimitive.content) }; t["contentSyncTriggers"]?.jsonArray?.forEach { run(it.jsonPrimitive.content) }
            }
            schema.getValue("setupQueries").jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
            db.insertOrThrow("Kv", null, ContentValues().apply { put("k", "kept"); put("v", byteArrayOf(7)) }); db.version = WALK - 1
        }
        val db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), Db::class.java, file.path).addMigrations(*Db.MIGRATIONS).allowMainThreadQueries().build()
        try { val dao = db.dao(); assertEquals(7, dao.kv("kept")!!.single().toInt()); assertNull(dao.walkDay(3)); dao.put(WalkDay(3, Quarters().also { it.add(1, 5, 3, false) }.bytes())); assertEquals(5, Quarters.of(dao.walkDay(3)!!.quarters).steps(1)); assertTrue(db.openHelper.readableDatabase.version >= WALK) } finally { db.close() }
    }
    private companion object { const val WALK = 5 }
}
