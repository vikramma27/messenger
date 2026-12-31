package app.relay.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.random.Random

/** The arithmetic of the walk, and its time: without a phone and without a database. */
class WalkTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private val minute = 60_000L
    private fun at(s: String, zone: ZoneId = berlin) = LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()
    private fun day(s: String) = LocalDate.parse(s).toEpochDay()

    private class Book {
        val days = HashMap<Long, Quarters>()
        fun note(old: StepLook, new: StepLook) = Walk.between(old, new).forEach { s -> Walk.spread(s) { d -> days.getOrPut(d) { Quarters() } } }
        fun sum(day: Long, part: DayPart = DayPart.WHOLE) = Walk.tally(days[day], part.quarters, Body())
    }
    private fun looks(count0: Long, count1: Long, from: String, to: String, zone: ZoneId = berlin, last: Long = 0): Pair<StepLook, StepLook> {
        val a = at(from, zone); val b = at(to, zone)
        return StepLook(count0, 1_000_000, a, 1, zone.id) to StepLook(count1, 1_000_000 + b - a, b, 1, zone.id, last)
    }

    // ---- one look after the other

    @Test fun stepsGoIntoTheQuarterHoursTheyWereMadeIn() {
        val b = Book(); val (x, y) = looks(500, 2_000, "2026-03-02T08:10", "2026-03-02T08:25"); b.note(x, y)
        val d = b.days.getValue(day("2026-03-02")); val eight = (8 - Walk.DAWN) * 4
        assertEquals("five of the fifteen minutes lie in the first quarter", 500, d.steps(eight)); assertEquals(1_000, d.steps(eight + 1))
        assertTrue(d.known(eight)); assertFalse("before the first look nothing is known", d.known(eight - 1)); assertFalse(d.known(eight + 2))
        assertEquals("a hundred steps a minute: all of the time", 900, d.seconds(eight) + d.seconds(eight + 1)); assertFalse(d.rough(eight))
    }
    @Test fun aLongTimeWithoutALookIsSpreadEvenlyAndSaysSo() {
        val b = Book(); val (x, y) = looks(0, 7_003, "2026-03-02T09:00", "2026-03-02T17:00"); b.note(x, y)
        val d = b.days.getValue(day("2026-03-02")); val all = (16 until 48).map { d.steps(it) }
        assertEquals("not a step is lost", 7_003, all.sum()); assertTrue("never on one moment", all.max() - all.min() <= 1); assertTrue((16 until 48).all { d.rough(it) }); assertTrue(b.sum(day("2026-03-02")).rough)
        val none = Book(); val (p, q) = looks(9, 9, "2026-03-02T09:00", "2026-03-02T17:00"); none.note(p, q)
        assertFalse("nobody walked: that is known for certain", none.sum(day("2026-03-02")).rough); assertEquals(32, none.sum(day("2026-03-02")).known)
    }
    @Test fun afterTheLastStepNobodyWalked() {
        val a = at("2026-03-02T09:00"); val b = Book() // looked at after an hour; the last step was half an hour ago
        b.note(StepLook(0, 1_000_000, a, 1, berlin.id), StepLook(3_000, 1_000_000 + 60 * minute, a + 60 * minute, 1, berlin.id, last = 1_000_000 + 30 * minute))
        val d = b.days.getValue(day("2026-03-02")); assertEquals(3_000, d.steps(16) + d.steps(17)); assertEquals(0, d.steps(18) + d.steps(19)); assertTrue(d.known(19))
        for (odd in listOf(5L, 999_999_999L)) { val c = Book(); c.note(StepLook(0, 1_000_000, a, 1, berlin.id), StepLook(3_000, 1_000_000 + 60 * minute, a + 60 * minute, 1, berlin.id, last = odd)); assertEquals("a time that cannot be is not believed", 750, c.days.values.single().steps(19)) }
    }
    @Test fun aRestartBeginsAtNothingAndTheTimeBeforeItIsAGap() {
        val b = Book(); val old = StepLook(80_000, 500 * minute, at("2026-03-02T12:00"), 4, berlin.id); val new = StepLook(300, 20 * minute, at("2026-03-02T15:00"), 5, berlin.id); b.note(old, new)
        val d = b.days.getValue(day("2026-03-02")); assertEquals("only what was walked since the start", 300L, b.sum(day("2026-03-02")).steps)
        assertFalse("off from noon on: nothing is known, which is not the same as nobody walked", d.known((13 - 5) * 4)); assertTrue(d.known((14 - 5) * 4 + 3)); assertEquals(2, b.sum(day("2026-03-02")).known)
        // the same start of the phone, but the counter is smaller: only the counter began anew
        val c = Book(); val (x, y) = looks(5_000, 200, "2026-03-02T08:00", "2026-03-02T08:15"); c.note(x, y); assertEquals(200L, c.sum(day("2026-03-02")).steps)
    }
    /** Two looks within the same thousandth of a second: the steps between them are as real as any. */
    @Test fun twoLooksAtOnceLoseNothing() {
        val (a, _) = looks(1_000, 1_000, "2026-12-31T00:18", "2026-12-31T00:18"); val b = a.copy(count = 1_040)
        assertEquals(40L, Walk.after(a, b).second.sumOf { it.steps }); val all = HashMap<Long, Quarters>(); Walk.after(a, b).second.forEach { x -> Walk.spread(x) { all.getOrPut(it) { Quarters() } } }
        assertEquals(40, all.values.sumOf { q -> (0 until Quarters.MANY).sumOf { q.steps(it) } }); assertTrue("and nobody walks a thousand at once", Walk.after(a, a.copy(count = 2_000)).second.isEmpty())
    }

    @Test fun numbersNobodyCanWalkAreLeftOut() {
        val b = Book(); val (x, y) = looks(0, 60_000, "2026-03-02T08:00", "2026-03-02T08:15"); b.note(x, y); assertTrue(b.days.isEmpty())
        val c = Book(); val (p, q) = looks(0, 2_700, "2026-03-02T08:00", "2026-03-02T08:15"); c.note(p, q); assertEquals("a runner is possible", 2_700L, c.sum(day("2026-03-02")).steps)
        assertTrue("no time passed and no step", Walk.between(p, p).isEmpty())
        assertTrue("the counter of another phone", Walk.between(StepLook(0, 5, 5, 1, "UTC"), StepLook(-4, 9, 9, 1, "UTC")).isEmpty())
        assertTrue("half a year between two looks says nothing about any day", Walk.between(StepLook(0, 0, 0, 1, "UTC"), StepLook(9, 180 * 86_400_000L, 180 * 86_400_000L, 1, "UTC")).isEmpty())
    }
    @Test fun aNightBelongsToTheEveningItBeganWith() {
        val b = Book(); val (x, y) = looks(0, 1_200, "2026-03-02T23:30", "2026-03-03T00:30"); b.note(x, y)
        assertEquals("all of it lies in one day", setOf(day("2026-03-02")), b.days.keys); assertEquals(1_200L, b.sum(day("2026-03-02"), DayPart.NIGHT).steps)
        val c = Book(); val (p, q) = looks(0, 1_000, "2026-03-03T04:50", "2026-03-03T05:10"); c.note(p, q)
        assertEquals(500L, c.sum(day("2026-03-02"), DayPart.NIGHT).steps); assertEquals("at five the next one begins", 500L, c.sum(day("2026-03-03"), DayPart.MORNING).steps)
        assertEquals("the parts add up to the day", (0 until 96).toList(), listOf(DayPart.MORNING, DayPart.AFTERNOON, DayPart.EVENING, DayPart.NIGHT).flatMap { it.quarters })
        assertEquals(listOf(5 to 12, 12 to 17, 17 to 21, 21 to 5), DayPart.entries.drop(1).map { it.begins to it.ends })
    }
    @Test fun summerTimeLosesNothingAndMakesNoGap() {
        // 29 March 2026: from two o'clock it is three. The hour between was never there.
        val b = Book(); val (x, y) = looks(0, 1_200, "2026-03-29T01:00", "2026-03-29T04:00"); assertEquals(120 * minute, y.at - x.at); b.note(x, y)
        val d = b.days.getValue(day("2026-03-28")); assertEquals(1_200L, b.sum(day("2026-03-28")).steps); assertEquals(0, d.steps((2 + 19) * 4)); assertTrue("no gap in the night", d.known((2 + 19) * 4 + 1))
        // 25 October 2026: the hour from two to three is there twice.
        val c = Book(); val (p, q) = looks(0, 2_400, "2026-10-25T01:00", "2026-10-25T04:00"); assertEquals(240 * minute, q.at - p.at); c.note(p, q)
        val e = c.days.getValue(day("2026-10-24")); assertEquals(2_400L, c.sum(day("2026-10-24")).steps); assertEquals("both of them", 300, e.steps((2 + 19) * 4))
    }
    @Test fun anotherTimeZoneCountsByTheClockOfThePlace() {
        val tokyo = ZoneId.of("Asia/Tokyo"); val b = Book(); val t = at("2026-05-10T20:00")
        val x = StepLook(0, 1_000_000, t, 1, berlin.id); val y = StepLook(600, 1_000_000 + 15 * minute, t + 15 * minute, 1, tokyo.id); val z = StepLook(1_600, 1_000_000 + 30 * minute, t + 30 * minute, 1, tokyo.id)
        b.note(x, y); b.note(y, z)
        assertEquals("until the phone knew of it, the old clock", 600L, b.sum(day("2026-05-10"), DayPart.EVENING).steps); assertEquals("three in the morning over there", 1_000L, b.sum(day("2026-05-10"), DayPart.NIGHT).steps)
        assertEquals("UTC", Walk.zone("Nowhere/Land").id)
    }
    @Test fun aClockThatIsSetMovesNoSteps() {
        val a = at("2026-03-02T09:00"); val b = Book() // the clock was an hour slow and is set right between two looks
        b.note(StepLook(0, 1_000_000, a - 60 * minute, 1, berlin.id), StepLook(900, 1_000_000 + 15 * minute, a + 15 * minute, 1, berlin.id)); assertEquals(900, b.days.values.single().steps(16))
    }
    @Test fun aDayIsKeptAsItIs() {
        val d = Quarters(); d.add(3, 1_500, 700, false); d.add(3, 200, 60, false); d.add(95, 40_000, 40_000, true); d.add(95, 40_000, 40_000, false); d.add(7, 0, 0, true)
        val x = Quarters.of(d.bytes()); assertEquals(1_700, x.steps(3)); assertEquals(760, x.seconds(3)); assertEquals(65_535, x.steps(95)); assertTrue(x.rough(95)); assertTrue(x.known(7)); assertFalse(x.rough(7)); assertFalse(x.known(4)); assertArrayEquals(d.bytes(), x.bytes())
        for (broken in listOf(ByteArray(0), ByteArray(5), ByteArray(480) { 9 })) assertTrue((0 until 96).none { Quarters.of(broken).known(it) })
    }

    // ---- what it comes to

    @Test fun distanceAndEnergyFollowTheFormulas() {
        val b = Body(170, 70)
        assertEquals("0.414 of the height", 0.7038, b.step(100.0), 0.0001); assertEquals(7_038.0, b.meters(10_000, 6_000), 0.5)
        // 70.38 m a minute: 3.5 + 7.038 ml of oxygen, times 70 kg, five kcal a litre, for 100 minutes
        assertEquals((3.5 + 7.038) * 70 / 1000 * 5 * 100, b.kcal(10_000, 6_000), 0.01)
        assertEquals("faster steps are longer", 0.7038 * 1.2, b.step(120.0), 0.0001); assertEquals("but not without end", 0.7038 * 1.5, b.step(400.0), 0.0001)
        assertEquals("their own step, whatever the pace", 750.0, Body(170, 70, 75).meters(1_000, 300), 0.001)
        assertTrue("running takes more than walking the same way", b.kcal(1_600, 600) > b.kcal(1_600, 960)); assertEquals(0.0, b.kcal(0, 0), 0.0); assertEquals(0.0, b.meters(0, 60), 0.0)
        assertTrue("a heavier person, more", Body(170, 100).kcal(1_000, 600) > b.kcal(1_000, 600)); assertTrue(Body(150, 70).meters(1_000, 600) < b.meters(1_000, 600))
    }
    @Test fun whatIsNotSaidOrCannotBeIsAnOrdinaryPerson() {
        assertEquals(Body(), WalkPlan().body); assertEquals(Body(), WalkPlan(height = 9, weight = 9_000, stride = 4).body); assertEquals(Body(182, 80, 78), WalkPlan(height = 182, weight = 80, stride = 78).body)
    }
    @Test fun whoStandsStillForAPartOfItHasWalkedForLess() { val b = Book(); val (x, y) = looks(0, 300, "2026-03-02T08:00", "2026-03-02T08:15"); b.note(x, y); assertEquals(180L, b.sum(day("2026-03-02")).seconds) }

    // ---- the views

    private fun full(steps: Int) = Quarters().also { for (q in 0 until 96) it.add(q, if (q in 12 until 22) steps / 10 else 0, 60, false) }
    @Test fun theViewsAndWhatTheyAreComparedWith() {
        val today = LocalDate.parse("2026-03-18") // a Wednesday
        val days = HashMap<Long, Quarters>(); for (i in 0..40) days[today.toEpochDay() - i] = full(if (i < 9) 6_000 else 5_000)
        days[today.toEpochDay() - 1] = full(9_000); days[today.toEpochDay()] = Quarters().also { for (q in 0..16) it.add(q, if (q == 12) 700 else 0, 60, false) }
        val slot = today.toEpochDay() * 96 + 16
        fun see(s: Span, back: Long = 0, part: DayPart = DayPart.WHOLE) = Walk.stroll(s, part, s.next(s.begin(today, DayOfWeek.MONDAY), -back), slot, days, Body(), 5_500)
        val d = see(Span.DAY); assertTrue(d.today); assertEquals(24, d.bars.size); assertEquals(700L, d.sum.steps); assertNull("the hours to come are empty, not zero", d.bars[10]); assertNull(d.best)
        assertEquals("the usual number up to this quarter, not of whole days", 2_893L /* 81,000 in 14 days, and half of a day's steps lie before this quarter */, d.before!!.toLong())
        val w = see(Span.WEEK); assertEquals(LocalDate.parse("2026-03-16"), w.begin); assertEquals(listOf(6_000L, 9_000L, 700L), w.bars.filterNotNull().map { it.steps }); assertEquals(LocalDate.parse("2026-03-17") to 9_000L, w.best)
        assertEquals("today is not over and does not count", 7_500L, w.average); assertEquals("six days of 6,000 and one of 5,000", 5_857L, w.before); assertEquals(2, w.reached)
        val m = see(Span.MONTH); assertEquals(31, m.bars.size); assertEquals(18, m.bars.count { it != null }); val y = see(Span.YEAR); assertEquals(12, y.bars.size); assertEquals(m.sum.steps, y.bars[2]!!.steps); assertEquals("a usual day of the month, so that a short month is no worse", m.average, y.heights[2]); assertNull(y.bars[3])
        val p = see(Span.WEEK, part = DayPart.NIGHT); assertEquals(0L, p.sum.steps); assertNull(p.best); assertFalse(p.empty); assertEquals("the goal is one for the whole day", 0, p.reached)
        assertTrue(see(Span.YEAR, 1).empty); assertNull(see(Span.YEAR, 1).average); assertEquals(LocalDate.parse("2026-02-01"), see(Span.MONTH, 1).begin)
        assertEquals("a week that begins on Sunday", LocalDate.parse("2026-03-15"), Span.WEEK.begin(today, DayOfWeek.SUNDAY)); assertEquals(today, Span.WEEK.begin(today, DayOfWeek.WEDNESDAY))
    }
    @Test fun aDayThatIsHalfUnknownDoesNotPullTheAverageDown() {
        val today = LocalDate.parse("2026-03-18"); val days = HashMap<Long, Quarters>(); for (i in 1..2) days[today.toEpochDay() - i] = full(8_000)
        days[today.toEpochDay() - 2] = Quarters().also { it.add(70, 50, 60, false) }
        assertEquals(8_000L, Walk.stroll(Span.MONTH, DayPart.WHOLE, today.withDayOfMonth(1), today.toEpochDay() * 96 + 40, days, Body()).average)
    }
    @Test fun aYearHasAllItsDaysAlsoALongOne() {
        val days = (LocalDate.parse("2028-01-01").toEpochDay()..LocalDate.parse("2028-12-31").toEpochDay()).associateWith { full(1_000) }
        val y = Walk.stroll(Span.YEAR, DayPart.WHOLE, LocalDate.parse("2028-01-01"), day("2029-01-05") * 96, days, Body()); assertEquals(366_000L, y.sum.steps); assertEquals(29_000L, y.bars[1]!!.steps); assertEquals(1_000L, y.average)
        assertEquals(day("2026-12-31") until day("2029-01-01"), Walk.needs(Span.YEAR, LocalDate.parse("2028-01-01")))
    }

    // ---- the day by the calendar, and the recorder

    @Test fun theWholeDayGoesFromMidnightToMidnight() {
        val b = Book(); val (x, y) = looks(0, 1_200, "2026-03-02T23:30", "2026-03-03T00:30"); b.note(x, y)
        fun whole(d: String, now: String) = Walk.stroll(Span.DAY, DayPart.WHOLE, LocalDate.parse(d), Walk.slot(at(now), berlin), b.days, Body())
        assertEquals(600L, whole("2026-03-02", "2026-03-03T00:40").sum.steps); val today = whole("2026-03-03", "2026-03-03T00:40"); assertEquals("as in every other app", 600L, today.sum.steps); assertTrue(today.today); assertEquals("the first hour of the day", 600L, today.bars[0]!!.steps); assertNull(today.bars[1])
        val night = Walk.stroll(Span.DAY, DayPart.NIGHT, LocalDate.parse("2026-03-02"), Walk.slot(at("2026-03-03T00:40"), berlin), b.days, Body()); assertEquals("a night stays in one piece", 1_200L, night.sum.steps)
        assertEquals(LocalDate.parse("2026-03-03").toEpochDay(), Walk.dayOf(Walk.slot(at("2026-03-03T00:00"), berlin))); assertEquals(LocalDate.parse("2026-03-02").toEpochDay(), Walk.dayOf(Walk.slot(at("2026-03-02T23:59"), berlin))); assertEquals(0 to 0, DayPart.WHOLE.begins to DayPart.WHOLE.ends)
    }
    /** Nine to eleven o'clock: the counter also counts a bumpy ride from ten to half past ten. */
    private fun ride(b: Book) { val (x, y) = looks(0, 1_000, "2026-03-02T09:00", "2026-03-02T09:15"); b.note(x, y); val (p, q) = looks(1_000, 1_000, "2026-03-02T09:15", "2026-03-02T10:00"); b.note(p, q); val (r, s) = looks(1_000, 1_600, "2026-03-02T10:00", "2026-03-02T10:30"); b.note(r, s); val (t, u) = looks(1_600, 2_100, "2026-03-02T10:30", "2026-03-02T11:00"); b.note(t, u) }
    private fun Book.settle(x: Checked, now: String, vararg r: Paced) = Walk.settle(x, r.toList(), at(now), berlin) { d -> days.getOrPut(d) { Quarters() } }
    private fun wrote(from: String, to: String, n: Int) = Paced(at("2026-03-02T$from"), at("2026-03-02T$to"), n)
    @Test fun whatNobodyWalkedIsTakenOut() {
        val b = Book(); ride(b); assertEquals(2_100L, b.sum(day("2026-03-02")).steps); val all = arrayOf(wrote("08:50", "08:55", 40), wrote("09:00", "09:15", 980), wrote("10:45", "11:00", 480))
        val c = b.settle(Checked(at("2026-03-02T08:00"), at("2026-03-02T08:45"), at("2026-03-02T08:52")), "2026-03-02T11:06", *all); val d = b.days.getValue(day("2026-03-02"))
        assertEquals("the ride is gone, and the two are not added up", 1_500L, b.sum(day("2026-03-02")).steps); assertEquals(0, d.steps(20) + d.steps(21)); assertTrue("known, not a gap", d.known(20)); assertEquals(980, d.steps(16)); assertEquals(at("2026-03-02T11:00"), c.through); assertEquals(mapOf(day("2026-03-02") to 600), c.off)
        assertEquals("said twice it changes nothing", c, b.settle(c, "2026-03-02T11:06", *all)); assertEquals(1_500L, b.sum(day("2026-03-02")).steps)
        val e = b.settle(c, "2026-03-02T11:07", *all.copyOf(2).requireNoNulls(), wrote("10:45", "11:00", 500)); assertEquals("some comes late", 1_520L, b.sum(day("2026-03-02")).steps); assertEquals(580, e.off.values.single())
    }
    @Test fun whereTheRecorderKnowsNothingTheCounterStays() {
        val since = Checked(at("2026-03-02T08:00")); val a = Book(); ride(a); assertEquals(since, a.settle(since, "2026-03-02T11:06")); assertEquals(2_100L, a.sum(day("2026-03-02")).steps)
        val b = Book(); ride(b); val c = b.settle(since, "2026-03-02T11:06", wrote("10:32", "10:40", 300), wrote("10:46", "10:58", 250)); val d = b.days.getValue(day("2026-03-02"))
        assertEquals("its first quarter is not a whole one, nor is its last", 2_100L, b.sum(day("2026-03-02")).steps); assertEquals("nothing is taken over yet", since, c)
        val e = b.settle(c, "2026-03-02T11:20", wrote("10:32", "10:40", 300), wrote("10:46", "10:58", 200), wrote("11:01", "11:14", 90)); assertEquals("now it is whole", 200, d.steps(23)); assertEquals("before that the counter stays", 1_000, d.steps(16)); assertEquals(at("2026-03-02T11:00"), e.through)
        // Begun anew after it was gone: from the first thing it knows on, not from where it was left.
        val f = Book(); ride(f); f.settle(Checked(at("2026-03-02T08:00"), at("2026-03-02T09:00"), at("2026-03-02T09:03")), "2026-03-02T11:06", wrote("10:32", "10:44", 260), wrote("10:46", "11:00", 240)); assertEquals("nothing is wiped out that it has not seen", 1_000, f.days.getValue(day("2026-03-02")).steps(16)); assertEquals(300, f.days.getValue(day("2026-03-02")).steps(20))
    }
    @Test fun aSettledQuarterGetsNothingFromTheCounter() {
        val b = Book(); val a = at("2026-03-02T09:00"); val x = Stretch(a, a + 60 * minute, 1_200, berlin.id)
        Walk.spread(x, a until a + 30 * minute) { d -> b.days.getOrPut(d) { Quarters() } }; assertEquals("only the half hour that is still open", 600L, b.sum(day("2026-03-02")).steps)
    }

    // ---- a year of four people

    /** Somebody's year, minute by minute, and a phone that looks at its counter now and then. */
    private class Life(val zone: (Int) -> ZoneId = { ZoneId.of("Europe/Berlin") }, val off: (LocalDateTime) -> Boolean = { false }, val sleepy: Boolean = true, seed: Int = 7, val pace: (LocalDateTime, Random) -> Int) {
        val truth = HashMap<Long, Long>(); val seen = HashMap<Long, Long>(); val book = Book(); var lost = 0L
        init {
            val r = Random(seed); val start = LocalDate.parse("2026-01-01").atTime(5, 0).atZone(zone(0)).toInstant().toEpochMilli()
            var count = 0L; var up = 60_000L; var boot = 1; var next = 0; var on = true; var old = StepLook(0, up, start, 1, zone(0).id); var since = 0L
            for (i in 1..365 * 1440) {
                val now = start + i * 60_000L; val z = zone(i / 1440); val local = java.time.Instant.ofEpochMilli(now - 60_000).atZone(z).toLocalDateTime()
                val n = pace(local, r); val d = local.minusHours(5).toLocalDate().toEpochDay()
                truth.merge(d, n.toLong(), Long::plus)
                if (off(local)) { if (on) { on = false; lost += since; since = 0 }; lost += n; continue }
                if (!on) { on = true; boot++; count = 0; up = 0; next = i + 1 }
                count += n; up += 60_000; since += n
                if (i < next) continue
                val look = StepLook(count, up, now, boot, z.id); book.note(old, look); old = look; since = 0
                next = i + if (sleepy && local.hour in 0..4) r.nextInt(60, 180) else r.nextInt(14, 19)
            }
            truth[old.at] = 0 // nothing: keeps the last look apart from the days
            truth.remove(old.at); lost += since
        }
        val total get() = book.days.keys.sumOf { book.sum(it).steps }
        fun wrong() = truth.keys.filter { abs(truth.getValue(it) - book.sum(it).steps) > 400 }
    }
    private fun day(l: LocalDateTime, r: Random): Int = when (l.hour) { 7, 17 -> if (l.minute in 10..34) r.nextInt(95, 118) else 0; 12 -> if (l.minute < 20) 100 else 5; in 8..21 -> if (r.nextInt(12) == 0) 30 else 0; else -> 0 }
    @Test fun aYearOfAWalker() {
        val x = Life { l, r -> day(l, r) + if (l.dayOfWeek == DayOfWeek.SUNDAY && l.hour in 9..11) 105 else 0 }
        assertEquals("not a step is lost or invented in a year", x.truth.values.sum(), x.total + x.lost); assertTrue(x.lost < 200); assertEquals(emptyList<Long>(), x.wrong())
        val y = Walk.stroll(Span.YEAR, DayPart.WHOLE, LocalDate.parse("2026-01-01"), LocalDate.parse("2027-01-02").toEpochDay() * 96, x.book.days, Body()); assertEquals(DayOfWeek.SUNDAY, y.best!!.first.dayOfWeek); assertEquals(12, y.bars.count { it != null })
        val evening = Walk.stroll(Span.YEAR, DayPart.EVENING, LocalDate.parse("2026-01-01"), LocalDate.parse("2027-01-02").toEpochDay() * 96, x.book.days, Body()); assertTrue(evening.sum.steps in y.sum.steps / 5..y.sum.steps / 2)
    }
    @Test fun aYearOfSomebodyWhoWorksAtNight() {
        val x = Life(sleepy = false) { l, r -> if (l.hour >= 22 || l.hour < 5) r.nextInt(0, 60) else 0 }
        assertEquals(x.truth.values.sum(), x.total + x.lost); assertEquals(emptyList<Long>(), x.wrong())
        val d = LocalDate.parse("2026-06-10"); val n = x.book.sum(d.toEpochDay(), DayPart.NIGHT); assertEquals("one shift is one night, not two days", x.truth.getValue(d.toEpochDay()).toDouble(), n.steps.toDouble(), 250.0 /* a look every quarter of an hour shares its steps out evenly: up to about 110 at each end of the night */); assertEquals("the end of the night before is all there is besides", n.steps.toDouble(), x.book.sum(d.toEpochDay()).steps.toDouble(), 250.0)
    }
    @Test fun aYearOfATraveller() {
        val places = listOf("Europe/Berlin", "Asia/Kolkata", "America/Los_Angeles", "Pacific/Auckland", "Asia/Kathmandu").map { ZoneId.of(it) }
        val x = Life(zone = { places[it / 20 % places.size] }) { l, r -> day(l, r) }
        assertEquals("over all borders of time not a step is lost", x.truth.values.sum(), x.total + x.lost); assertTrue("only the days of a flight are a little off", x.wrong().size <= 18)
    }
    @Test fun aYearOfSomebodyWhoSwitchesThePhoneOffAtNight() {
        val x = Life(off = { it.hour >= 22 || it.hour < 6 }) { l, r -> day(l, r) + if (l.hour == 23) 20 else 0 }
        assertEquals("what was walked without the phone is missing, nothing else", x.truth.values.sum(), x.total + x.lost)
        val d = LocalDate.parse("2026-06-10").toEpochDay(); val q = x.book.days.getValue(d); assertFalse("a gap, no zero", q.known((23 - 5) * 4)); assertTrue(q.known((21 - 5) * 4))
        val m = Walk.stroll(Span.MONTH, DayPart.WHOLE, LocalDate.parse("2026-06-01"), (d + 60) * 96, x.book.days, Body()); assertNotNull("the days still count", m.average)
        assertNull("of the nights too little is known", Walk.stroll(Span.MONTH, DayPart.NIGHT, LocalDate.parse("2026-06-01"), (d + 60) * 96, x.book.days, Body()).average)
    }

    // ---- what comes with a picture from outside

    @Test fun aCardFromOutsideIsBelievedOnlyWhenSomebodyCanHaveWalkedIt() {
        val now = at("2026-12-28T12:00"); val d = day("2026-12-27"); val good = WalkCard(look = 2, span = 0, part = 3, day = d, steps = 4_200, meters = 3_100, bars = listOf(10, 100, -1, 0))
        assertEquals(good, good.safe(now))
        for (bad in listOf(good.copy(steps = -1), good.copy(steps = 9_000_000), good.copy(meters = Long.MAX_VALUE), good.copy(kcal = -5), good.copy(minutes = 1_441), good.copy(span = 9), good.copy(part = -1), good.copy(day = 4_000_000_000), good.copy(day = 0), good.copy(look = -3),
            good.copy(bars = listOf(1, 2)), good.copy(bars = listOf(1, 2, 3, 101)), good.copy(bars = List(100_000) { 1 }), WalkCard(day = d))) assertNull("$bad", bad.safe(now))
        assertNotNull(WalkCard(span = 3, day = d, steps = 5_000_000, bars = List(12) { 5 }).safe(now)); assertNotNull(WalkCard(span = 2, day = d, minutes = 2_000, bars = List(30) { 5 }).safe(now)); assertNotNull(WalkCard(span = 0, day = d, bars = List(24) { 5 }).safe(now))
    }
    @Test fun onlyWhatWasChosenIsWritten() {
        val x = json.encodeToString(Content.serializer(), Text("Hi", walk = WalkCard(part = 3, day = 20_000, steps = 4_200)))
        for (no in listOf("meters", "kcal", "minutes", "bars")) assertFalse("$no was not chosen", x.contains(no)); assertTrue(x.contains("4200"))
        assertFalse("an ordinary message says nothing of a walk", json.encodeToString(Content.serializer(), Text("Hi")).contains("walk"))
        val s = Walk.stroll(Span.DAY, DayPart.EVENING, LocalDate.parse("2026-03-02"), day("2026-03-05") * 96, mapOf(day("2026-03-02") to Quarters().also { it.add(48, 400, 240, false); it.add(56, 100, 60, false) }), Body())
        assertEquals("shares, no numbers", listOf(100, -1, 25, -1), WalkCard.bars(s))
    }

    // ---- the keeper of offers

    @Test fun anOfferComesOnceAndOnceMoreAndNeverTwoADay() {
        val d = 86_400_000L; val t = at("2026-03-02T12:00"); val new = Offers.Kept(since = t); fun may(k: Offers.Kept, at: Long, n: String = "walk") = k.may(n, at, berlin)
        assertFalse("not in the first minutes", may(new, t + 5 * minute)); assertTrue(may(new, t + d)); assertFalse("nobody has looked yet", may(Offers.Kept(), t))
        val once = new.copy(asked = mapOf("walk" to listOf(t + d))); assertFalse(may(once, t + 20 * d)); assertTrue("once more after three weeks", may(once, t + 22 * d)); assertFalse("another one not on the same day", may(once, t + d + 60 * minute, "other")); assertTrue(may(once, t + 2 * d, "other"))
        val twice = new.copy(asked = mapOf("walk" to listOf(t + d, t + 22 * d))); assertFalse("then never", may(twice, t + 900 * d)); assertFalse(may(new.copy(done = setOf("walk")), t + 5 * d))
        // Asked at the start or at the first opening after an update, it waits for nothing; the others wait for another day.
        fun once(k: Offers.Kept, at: Long, w: Offers.When) = k.may("walk", at, berlin, w)
        assertTrue(once(Offers.Kept(), t, Offers.When.AT_ONCE)); assertTrue(once(new.copy(asked = mapOf("other" to listOf(t))), t, Offers.When.AT_ONCE)); val now = new.copy(asked = mapOf("walk" to listOf(t)))
        assertFalse(once(now, t + 3 * d, Offers.When.AT_ONCE)); assertTrue(once(now, t + 21 * d, Offers.When.AT_ONCE)); assertFalse(may(new.copy(since = t - 5 * d, asked = now.asked), t + 60 * minute, "other"))
        assertTrue("a new phone of the same person has its own start", once(now, t + d, Offers.When.START)); assertFalse(once(twice, t + 900 * d, Offers.When.START)); assertFalse(once(new.copy(done = setOf("walk")), t, Offers.When.START))
    }
}
