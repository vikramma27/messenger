package app.relay.core

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The small garden: how it lives, what is kept of it, and what comes from another phone. */
@RunWith(RobolectricTestRunner::class)
class GardenTest {
    private fun grown(start: Int, number: Int, days: Int) = Garden(start, number).also { it.run(days) }
    private fun again(g: Garden, waits: Boolean = false, gift: GardenGift? = null) = GardenShelf.unpack("x", GardenShelf.pack(GardenJar("x", "Meadow", g, waits, gift), 5_000))!!

    // ---- how it lives

    @Test fun theSameNumberMakesTheSameGarden() {
        for (s in 0 until Garden.STARTS) { val a = grown(s, 4821, 60); val b = grown(s, 4821, 60); assertEquals(a.marks.toMap(), b.marks.toMap()); assertEquals(a.mark(), b.mark()); assertNotEquals(a.mark(), grown(s, 4822, 60).mark()) }
    }
    /** So it was in the first version that had gardens. Another number here means that two phones with different versions no longer see the same. */
    @Test fun aNewVersionGoesTheSameWay() = assertEquals(PINNED, (0 until Garden.STARTS).map { grown(it, 12345, 50).mark() })

    /** Over many numbers: usually all three kinds live on for long, nothing freezes, nothing grows without end. */
    private fun many(start: Int, seeds: Int, least: Int) {
        var whole = 0; val out = ArrayList<Int>()
        for (n in 1..seeds) {
            val g = Garden(start, n * 7919); var low = 999; var high = 0
            g.run(200) { d ->
                assertTrue(g.plants in 0..Garden.PLANTS && g.grazers in 0..Garden.MOST_GRAZERS && g.hunters in 0..Garden.MOST_HUNTERS)
                assertEquals(g.pk.count { it != 0 }, g.plants); assertEquals(g.kind.count { it == Garden.GRAZER }, g.grazers); assertEquals(g.kind.count { it == Garden.HUNTER }, g.hunters)
                for (i in 0 until Garden.BEINGS) if (g.kind[i] != 0) assertTrue("${g.x[i]} ${g.y[i]}", g.land(g.x[i], g.y[i]) && g.size[i] in Garden.LEAST..Garden.LARGEST && !g.food[i].isNaN())
                low = minOf(low, g.grazers); high = maxOf(high, g.grazers); true
            }
            if (g.whole == 200) whole++ else out += n
            assertTrue("number $n stands still: $low to $high", high - low > 15); assertTrue("generations", g.oldestLine > 10 || g.grazers == 0); assertTrue("${g.kin.size}", g.kin.size < 1500); assertTrue(g.diary.size in 5..261)
        }
        println("GARDEN $start: $whole of $seeds whole after 200 days; not: $out"); assertTrue("only $whole of $seeds stay whole; not $out", whole >= least)
    }
    @Test fun theMeadowStaysAliveForLong() = many(Garden.MEADOW, 40, 36)
    @Test fun theDesertMostlyStaysAlive() = many(Garden.DESERT, 24, 16)
    @Test fun theIslandStaysAliveForLong() = many(Garden.ISLAND, 24, 21)
    @Test fun thePondStaysAliveForLong() = many(Garden.POND, 24, 21)

    @Test fun whatTheyAreBornWithIsHandedOnAndChanges() {
        val g = grown(Garden.MEADOW, 7919, 120); val sizes = HashSet<Float>()
        for (k in g.kin.values) { sizes += k.size; val m = g.kin[k.mum] ?: continue; val d = g.kin[k.dad] ?: m
            for ((c, a, b) in listOf(Triple(k.size, m.size, d.size), Triple(k.speed, m.speed, d.speed), Triple(k.sight, m.sight, d.sight))) assertTrue("$c of $a and $b", c > minOf(a, b) - .11f && c < maxOf(a, b) + .11f)
            assertEquals(maxOf(m.gen, d.gen) + 1, k.gen); assertEquals(m.kind, k.kind) }
        assertTrue("${sizes.size}", sizes.size > 50)
    }
    @Test fun aFamilyIsRememberedBackwards() {
        val g = grown(Garden.POND, 7919, 200)
        for (i in 0 until Garden.BEINGS) if (g.kind[i] != 0) { val l = g.line(g.id[i]); assertTrue("${l.size} of ${g.gen[i]}", l.size > 5 || l.last().mum == 0); for (n in 1 until l.size) { assertEquals(l[n - 1].mum, l[n].id); assertTrue(l[n - 1] in g.children(l[n].id)) } }
        assertTrue(g.line(0).isEmpty() && g.children(0).isEmpty() && g.line(99_999_999).isEmpty())
    }
    @Test fun dayAndNightSummerAndWinter() {
        val g = Garden(0, 5); assertEquals(0f, g.light, 0f); repeat(Garden.DAY / 2) { g.step() }; assertEquals(1f, g.light, .01f)
        g.run(15); val summer = g.warmth; assertEquals(1, g.season); g.run(20); assertEquals(3, g.season); assertTrue("$summer ${g.warmth}", summer > g.warmth + .5f)
        for (n in listOf("Summer came", "Autumn came", "Winter came")) assertTrue(n, g.diary.any { n in it.words })
    }

    // ---- the hand

    @Test fun rainWarmthWindAndSeedsDoSomething() {
        val g = grown(Garden.DESERT, 5, 12); val same = grown(Garden.DESERT, 5, 12); val c = g.cell(850f, 150f); val dry = g.water[c]
        repeat(10) { g.rainAt(850f, 150f) }; assertTrue("$dry ${g.water[c]}", g.water[c] > dry + .2f); assertEquals("elsewhere it stays", same.water[90], g.water[90], 0f)
        repeat(10) { g.warmAt(850f, 850f) }; assertTrue(g.heat[g.cell(850f, 850f)] > .3f); g.blow(200f, 0f); assertTrue(g.windX > .5f); repeat(50) { g.blow(900f, 900f) }; assertTrue(g.windX <= 2f && g.windY <= 2f)
        val n = g.plants; assertTrue(g.sow(900f, 500f)); assertEquals(n + 1, g.plants); assertFalse("not twice at one place", g.sow(901f, 500f)); assertFalse("not on the water", g.sow(420f, 560f)); assertFalse("not outside", g.sow(-50f, 2000f))
        assertTrue(g.touched > 0); assertEquals("one line a day for each", 1, g.diary.count { it.what == GardenNote.RAINED }); g.run(10); same.run(10); assertNotEquals(same.mark(), g.mark())
    }
    @Test fun animalsLeaveHotGround() {
        val g = grown(Garden.MEADOW, 11, 2); val i = (0 until Garden.BEINGS).first { g.kind[it] == Garden.GRAZER }; val who = g.id[i]; val x = g.x[i]; val y = g.y[i]
        repeat(200) { if (it % 4 == 0) g.warmAt(x, y); g.step() }; val at = g.find(who); if (at >= 0) assertTrue("it stayed", kotlin.math.hypot(g.x[at] - x, g.y[at] - y) > 60)
    }
    @Test fun newOnesAreLetInUntilItIsFull() {
        val g = Garden(Garden.ISLAND, 3); assertFalse("in the sea", g.letIn(Garden.HUNTER, 30f, 30f)); assertFalse("no such kind", g.letIn(7, 500f, 500f)); for (v in listOf(Float.NaN, Float.POSITIVE_INFINITY, -1f)) { assertFalse(g.letIn(Garden.GRAZER, v, 500f)); assertFalse(g.sow(500f, v)); g.rainAt(v, v); g.warmAt(v, v); g.blow(v, v) }; val n = g.hunters
        assertTrue(g.letIn(Garden.HUNTER, 500f, 500f)); assertEquals(n + 2, g.hunters); repeat(60) { g.letIn(Garden.HUNTER, 500f, 500f); g.letIn(Garden.GRAZER, 500f, 500f) }
        assertEquals(Garden.MOST_HUNTERS, g.hunters); assertEquals(Garden.MOST_GRAZERS, g.grazers); assertFalse(g.letIn(Garden.GRAZER, 500f, 500f)); assertEquals("it can be kept", g.mark(), again(g).garden.mark()); g.run(3)
    }
    @Test fun aKindThatIsGoneIsToldAndCanComeBack() {
        var g: Garden? = null; for (n in 1..200) { val x = Garden(Garden.DESERT, n * 7919); x.run(250) { x.hunters > 0 }; if (x.hunters == 0) { g = x; break } }
        val x = g!!; val told = x.diary.single { it.what == GardenNote.NO_HUNTERS }; assertEquals("The hunters died out on day ${told.day}.", told.words); x.run(3); assertEquals(0, x.whole)
        assertTrue(x.letIn(Garden.HUNTER, 700f, 300f)); x.run(2); assertTrue(x.hunters > 0 && x.whole > 0)
    }
    @Test fun aNameIsKeptAndItsEndIsTold() {
        val g = grown(Garden.MEADOW, 9, 3); val bare = grown(Garden.MEADOW, 9, 3); val who = g.id[(0 until Garden.BEINGS).first { g.kind[it] == Garden.GRAZER }]
        g.name(who, "  Flo\u202Ewer\n girl  "); assertEquals("Flower girl", g.names[who]); g.name(who, "x".repeat(300)); assertEquals(GardenNote.NAME, g.names[who]!!.length); g.name(who, "மலர்"); g.name(5_000_000, "Nobody"); assertEquals(1, g.names.size)
        g.run(60); bare.run(60); assertEquals("a name is no touch", bare.mark(), g.mark()); assertTrue(g.find(who) < 0); assertTrue(g.diary.any { it.what == GardenNote.LOST && "மலர்" in it.words }); assertNotNull("still remembered", g.kin[who]); g.name(who, " "); assertTrue(g.names.isEmpty())
    }

    // ---- things to try: each can be reached

    private fun reached(t: GardenTask, days: Int, starts: List<Int> = listOf(maxOf(t.start, 0)), help: (Garden) -> Unit = {}) {
        for (s in starts) for (n in 1..12) { val g = Garden(s, n * 7919); help(g); g.run(days) { help(g); g.done and t.bit == 0 }; if (g.done and t.bit != 0) { assertTrue(g.diary.any { t.title in it.words }); println("TASK $t: number ${n * 7919}, day ${g.day}"); return } }
        throw AssertionError("$t is never reached")
    }
    @Test fun threeKindsForAHundredDays() = reached(GardenTask.WHOLE, 110)
    @Test fun grazersComeThroughAWinter() = reached(GardenTask.WINTER, 170, listOf(0, 3))
    @Test fun aNamedOneGrowsOld() = reached(GardenTask.FRIEND, 120) { g -> for (i in 0 until Garden.BEINGS) if (g.kind[i] == Garden.HUNTER && g.names.size < 20 && g.id[i] !in g.names) g.name(g.id[i], "Friend ${g.id[i]}") }
    @Test fun aLineGrowsLong() = reached(GardenTask.LINE, 250)
    @Test fun grazersBecomeQuick() = reached(GardenTask.SWIFT, 300)
    @Test fun theDesertTurnsGreen() = reached(GardenTask.OASIS, 200)
    @Test fun twoWintersOnTheIsland() = reached(GardenTask.ISLAND, 90)
    @Test fun twentyHuntersAtThePond() = reached(GardenTask.SHORE, 200)
    @Test fun aTaskOfAnotherBeginningIsNotDone() { val g = grown(Garden.MEADOW, 7919, 100); assertEquals(0, g.done and (GardenTask.OASIS.bit or GardenTask.ISLAND.bit or GardenTask.SHORE.bit)) }

    // ---- what is kept

    @Test fun aKeptGardenGoesOnExactly() {
        for (s in 0 until Garden.STARTS) {
            val g = grown(s, 77, 45); repeat(100) { g.step() }; g.name(g.id[(0 until Garden.BEINGS).first { g.kind[it] != 0 }], "Friend"); g.rainAt(300f, 300f); g.blow(90f, 30f); val b = again(g, true).garden
            assertEquals(g.mark(), b.mark()); assertEquals(g.names.toMap(), b.names.toMap()); assertEquals(g.diary.map { it.words }, b.diary.map { it.words }); assertEquals(g.rows, b.rows); assertEquals(g.kin.keys.toList(), b.kin.keys.toList())
            g.run(40); b.run(40); assertEquals("start $s", g.mark(), b.mark()); assertEquals(g.marks.toMap(), b.marks.toMap()); assertEquals(g.diary.map { it.words }, b.diary.map { it.words }); assertEquals(g.done to g.whole, b.done to b.whole)
        }
    }
    @Test fun itStaysSmallAlsoAfterYears() {
        val g = grown(Garden.MEADOW, 7919, 1100); assertTrue("${g.stride}", g.stride >= 4 && g.rows < 480); val v = GardenShelf.pack(GardenJar("x", "Old", g), 1); println("GARDEN packed ${v.size}"); assertTrue("${v.size}", v.size < 70_000); assertEquals(g.mark(), GardenShelf.unpack("x", v)!!.garden.mark())
    }
    @Test fun aDamagedOneIsLeftOut() {
        val v = GardenShelf.pack(GardenJar("x", "Meadow", grown(0, 7, 20)), 1); assertNull(GardenShelf.unpack("x", ByteArray(0))); assertNull(GardenShelf.tag("x", ByteArray(3))); val r = java.util.Random(4)
        for (n in listOf(5, 30, 60, v.size / 2, v.size - 9)) assertNull("cut at $n", GardenShelf.unpack("x", v.copyOf(n)))
        repeat(200) { val w = v.clone(); repeat(3) { w[r.nextInt(w.size)] = r.nextInt().toByte() }; GardenShelf.unpack("x", w)?.garden?.let { g -> repeat(5) { g.step() } } }
    }
    @Test fun missedTimeHasALimitAndNoClockGoesBackwards() {
        val ten = GardenShelf.AWAY; assertEquals(0, GardenShelf.missed(0, 1_000_000)); assertEquals(0, GardenShelf.missed(5 * ten, 2 * ten)); assertEquals(0, GardenShelf.missed(ten, 2 * ten - 1)); assertEquals(3, GardenShelf.missed(ten, 4 * ten)); assertEquals(GardenShelf.CATCH_UP, GardenShelf.missed(ten, Long.MAX_VALUE))
    }
    @Test fun severalGardensOnOneShelf() = runBlocking {
        val p = Phone("Local User"); try {
            val s = GardenShelf(p.e); val a = GardenJar("a", "First", Garden(0, 5)); s.add(a); s.add(GardenJar("b", "Second", Garden(1, 6), waits = true)); val t = s.tags.first(); assertEquals(setOf("First", "Second"), t.map { it.name }.toSet()); assertTrue(t.first { it.id == "b" }.waits); assertEquals(6, t.first { it.id == "b" }.number)
            a.garden.run(4); s.keep("a", GardenShelf.pack(a, p.e.now())); assertEquals(4, s.open("a")!!.garden.day); s.drop("a"); s.keep("a", GardenShelf.pack(a, p.e.now())); assertNull("given away is given away", s.open("a"))
            for (n in 1 until GardenShelf.MOST) s.add(GardenJar("n$n", "More", Garden(2, n))); assertEquals("garden_many", runCatching { s.add(GardenJar("z", "Too many", Garden(0, 1))) }.exceptionOrNull()?.message)
        } finally { p.close() }
    }

    // ---- into a chat

    @Test fun aGiftBeginsTheSameAndIsCompared() {
        val g = grown(Garden.POND, 321, 57); val gift = GardenGift.read(GardenGift.of(g).text())!!; assertEquals(50, gift.day); assertEquals(321, gift.number); assertFalse(gift.touched); assertTrue(gift.text().length < 400); assertTrue(WorldCard(WorldCard.GARDEN, "Pond", gift.text()).safe() != null)
        val mine = Garden(gift.start, gift.number); assertTrue("not there yet", "day 50" in GardenShelf.compared(mine, gift)); mine.run(50); assertTrue(GardenShelf.compared(mine, gift), "the same" in GardenShelf.compared(mine, gift)); assertEquals("kept with it", gift.text(), again(mine, gift = gift).gift!!.text())
        val other = Garden(gift.start, gift.number); other.run(5); other.sow(100f, 100f); other.letIn(Garden.GRAZER, 100f, 100f); other.run(45); assertTrue(GardenShelf.compared(other, gift), "your hand" in GardenShelf.compared(other, gift))
        val young = GardenGift.read(GardenGift.of(Garden(0, 1)).text())!!; assertEquals(0, young.day); assertEquals(3, young.past.size); assertEquals(180, GardenGift.of(grown(0, 7919, 700)).past.size)
    }
    @Test fun nonsenseFromAnotherPhoneIsLeftOut() {
        val good = GardenGift.of(grown(0, 9, 20)).text(); assertNotNull(GardenGift.read(good)); val p = good.split(";")
        fun with(i: Int, v: String) = p.toMutableList().also { it[i] = v }.joinToString(";")
        for (t in listOf("", ";", ";;;;;;", good + ";", good + "\n", with(0, "g2"), with(1, "4"), with(1, "-1"), with(2, "0"), with(2, "1000000000"), with(2, "+9"), with(2, "٩"), with(2, "09"), with(3, "7"), with(3, "-10"), with(3, "99999999999"), with(4, "x"), with(5, "2"), with(6, "!!"), with(6, "____"), with(6, "AA"), with(6, "A".repeat(400)), "g1;".repeat(3000))) assertNull(t.take(60), GardenGift.read(t))
        assertTrue(GardenGift.newer("g2;whatever")); assertFalse(GardenGift.newer(good)); assertFalse(GardenGift.newer("hello"))
    }
    @Test fun aGardenTravelsInAMessage() = runBlocking {
        val r = Relay(); val a = r.join("Host", "host"); val b = r.join("Guest", "guest")
        try { befriend(a, b); val seed = GardenGift.of(Garden(1, 55)).text(); val g = a.e.chats.send(b.id, "A small garden", world = WorldCard(WorldCard.GARDEN, "Desert 55", seed)); until("it came") { b.e.dao.message(g) != null }; val m = b.e.dao.message(g)!!; assertEquals("what an older app shows", "A small garden", m.body); assertEquals(55, GardenGift.read(m.world()!!.seed)!!.number) }
        finally { a.close(); b.close(); r.close() }
    }
    @Test fun aPersonsGardensComeAlongInTheBackup() = runBlocking {
        val p = Phone("Local User"); val n = Phone("Contact"); try {
            GardenShelf(p.e).add(GardenJar("a", "Meadow", grown(0, 5, 12))); val key = ByteArray(32) { 7 }; val out = java.io.ByteArrayOutputStream(); Archive(p.e).write(out, key, false); GardenShelf(n.e).add(GardenJar("own", "Mine", Garden(1, 2)))
            Archive(n.e).read(out.toByteArray().inputStream(), key, keepAccount = true); assertEquals("nothing of its own is lost", setOf("a", "own"), GardenShelf(n.e).tags.first().map { it.id }.toSet()); assertEquals(12, GardenShelf(n.e).open("a")!!.garden.day)
        } finally { p.close(); n.close() }
    }

    private companion object { val PINNED = listOf(-1700105870, -561470481, 482466099, -702556745) }
}
