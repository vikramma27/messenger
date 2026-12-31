package app.relay

import app.relay.ai.Habits
import app.relay.ai.Habits.Line
import app.relay.ai.Rounds
import app.relay.ai.Rounds.Moment
import app.relay.ai.Rounds.Seen
import app.relay.ai.Rounds.Where
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

/** What somebody writes by themselves again and again: when it has become a habit, when it fits, when it has ended, and how often that is right over sixty invented days. */
class RoundsTest {
    private val india = ZoneId.of("Asia/Kolkata")
    private val first = LocalDate.of(2026, 10, 5) // a Monday
    private fun at(day: Int, hour: Int, minute: Int = 0, zone: ZoneId = india) = first.plusDays(day.toLong()).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private var n = 0L
    private fun me(at: Long, text: String) = Line(++n, "g$n", "", true, at, text)
    private fun they(at: Long, text: String) = Line(++n, "g$n", "host", false, at, text)
    private fun rounds(zone: (Long) -> ZoneId = { india }) = Rounds(Habits(zone))
    private fun ask(lines: List<Line>, now: Long, here: Where? = null, where: Map<String, Where> = emptyMap(), r: Rounds = rounds(), refused: Set<String> = emptySet(), bettered: Set<String> = emptySet()) =
        r.suggest(Moment("host", lines.filter { it.at < now }.sortedBy { it.at }, now, here, where, where.mapNotNull { (g, w) -> lines.find { it.guid == g }?.let { Seen(it.at, w.place) } }, refused = refused, bettered = bettered)).map { it.text }
    private fun work(days: IntRange) = days.filter { it % 7 < 5 }

    // ---- when it is a habit

    @Test fun threeDaysMakeAHabitAndTwoDoNot() {
        val l = (0..2).map { me(at(it, 9, 30 + it * 4), "Any updates?") }
        assertEquals(emptyList<String>(), ask(l, at(2, 9, 30))); assertEquals(listOf("Any updates?"), ask(l, at(3, 9, 35)))
    }

    @Test fun whatIsWrittenOnFewOfTheDaysIsNoHabit() {
        val l = (0 until 21).flatMap { d -> listOf(me(at(d, 20), "$d nice evening walk".drop(2))).take(if (d % 5 == 0) 1 else 0) + they(at(d, 12), "ok") + me(at(d, 12, 5), listOf("the blue one", "ask him later", "near the gate")[d % 3] + " " + "xyzuvw"[d % 6]) }
        assertEquals(emptyList<String>(), ask(l, at(21, 20)))
    }

    @Test fun anAnswerIsNoHabit() {
        val l = (0 until 10).flatMap { listOf(they(at(it, 13), "enga iruka?"), me(at(it, 13, 1), "office la iruken da")) }
        assertEquals(emptyList<String>(), ask(l, at(10, 13)))
    }

    // ---- time and days

    @Test fun onlyAroundItsTimeAndNotTwiceADay() {
        val l = (0..4).map { me(at(it, 13, 2 * it), "lunch ku poren") }
        assertEquals(listOf("lunch ku poren"), ask(l, at(7, 13, 5)))
        for (h in listOf(8, 11, 15, 20)) assertEquals("at $h", emptyList<String>(), ask(l, at(7, h)))
        val said = l + me(at(7, 12, 55), "lunch ku poren da"); assertEquals("said today", emptyList<String>(), ask(said, at(7, 13, 20)))
    }

    /** Whoever is never on time is offered it over a longer while than whoever always is. */
    @Test fun theTimeIsAsWideAsThePersonScatters() {
        val exact = (0..8).map { me(at(it, 18, it % 3), "starting now") }; val loose = (0..8).map { me(at(it, 17, 10).plus(listOf(0, 95, 40, 110, 20, 70, 100, 15, 60)[it] * 60_000L), "starting now") }
        assertEquals(emptyList<String>(), ask(exact, at(9, 19, 0))); assertEquals(listOf("starting now"), ask(loose, at(9, 19, 0)))
    }

    @Test fun workDaysAndSundays() {
        val l = work(0..20).map { me(at(it, 10), "Any updates?") } + listOf(6, 13, 20).map { me(at(it, 7, 30), "kovil ku poren") }
        assertEquals(listOf("Any updates?"), ask(l, at(21, 10))); assertEquals("Saturday", emptyList<String>(), ask(l + work(21..25).map { me(at(it, 10), "Any updates?") }, at(26, 10)))
        assertEquals("Sunday", listOf("kovil ku poren"), ask(l, at(27, 7, 30))); assertEquals("Monday", emptyList<String>(), ask(l, at(21, 7, 30)))
    }

    @Test fun overMidnight() {
        val l = (0..5).map { me(at(it, 23, 40).plus(listOf(0, 25, 45, 10, 35, 5)[it] * 60_000L), "shift start aagiduchu") }
        assertEquals(listOf("shift start aagiduchu"), ask(l, at(6, 23, 50))); assertEquals(listOf("shift start aagiduchu"), ask(l, at(7, 0, 15)))
        assertEquals("said before midnight", emptyList<String>(), ask(l + me(at(6, 23, 45), "shift start aagiduchu"), at(7, 0, 20)))
    }

    /** In another time zone lunch is at one by the clock there. */
    @Test fun aTravellersHabitsFollowTheLocalTime() {
        val dubai = ZoneId.of("Asia/Dubai"); val york = ZoneId.of("America/New_York")
        val l = (0..6).map { me(at(it, 13, it), "going for lunch") }
        for (there in listOf(dubai, york)) { val r = rounds { if (it < at(8, 0)) india else there }
            assertEquals("$there", listOf("going for lunch"), ask(l, at(8, 13, 5, there), r = r)); assertEquals("$there", emptyList<String>(), ask(l, at(9, 13, 5), r = r)) }
    }

    // ---- what follows what

    private fun chain(days: Iterable<Int>) = days.flatMap { d -> listOf(me(at(d, 8, 50 + d % 5), "leaving home"), me(at(d, 9, 35 + d % 4), "reached"), me(at(d, 13, d % 7), "going for lunch"), me(at(d, 13, 40 + d % 5), "back at office")) }

    @Test fun afterLeavingHomeComesReached() {
        val l = chain(work(0..11)); assertEquals("leaving home", ask(l, at(14, 8, 52)).first())
        val left = l + me(at(14, 8, 52), "leaving home")
        assertTrue(ask(left, at(14, 9, 36)).let { it.first() == "reached" && "leaving home" !in it })
        assertEquals("just gone", emptyList<String>(), ask(left, at(14, 8, 58)))
    }

    /** Everything an hour and a half late: what follows keeps its distance to what went before, not to the clock. */
    @Test fun theOrderHoldsOnALateDay() {
        val l = chain(work(0..11)) + me(at(14, 10, 20), "leaving home")
        assertEquals("reached", ask(l, at(14, 11, 5)).firstOrNull())
    }

    /** Last evening was yesterday: what is written every evening says nothing against what is written every morning. */
    @Test fun anEveningHabitDoesNotSilenceTheMorning() {
        val l = (chain(work(0..14)) + work(0..14).map { me(at(it, 18, 30), "Kelambiten") }).sortedBy { it.at }
        assertEquals("leaving home", ask(l, at(15, 8, 50)).firstOrNull())
        assertEquals("reached", ask(l + me(at(15, 8, 50), "leaving home"), at(15, 9, 35)).firstOrNull())
    }

    // ---- places

    @Test fun whatIsWrittenOnArrivingIsOfferedOnArriving() {
        val l = chain(work(0..11)); val where = l.associate { it.guid to when (it.text) { "leaving home" -> Where(1, false); "reached" -> Where(2, true); else -> Where(2, false) } }
        val late = l + me(at(14, 8, 50), "leaving home")
        assertTrue("reached" in ask(late, at(14, 12, 0), Where(2, true), where)); assertTrue("not there yet", "reached" !in ask(late, at(14, 12, 0), Where(1, false), where))
    }

    // ---- when its occasion is over

    private val hotel = "I have reached the hotel and I am about to collect my order"
    /** Every evening about seven, two streets from home, on arriving. */
    private val evenings = (0..9).map { me(at(it, 19, it % 4), "Reached the hotel") }
    private val there = evenings.associate { it.guid to Where(5, true) }
    private fun evening(now: Long, vararg since: Line, here: Where? = Where(5, false, at(10, 19)), talks: List<Rounds.Talk> = emptyList(), been: Map<Int, Long> = emptyMap(), offered: List<Long> = emptyList(), lines: List<Line> = evenings): List<String> {
        val h = Habits(india); val key = h.mark("host", "Reached the hotel")
        return Rounds(h).suggest(Moment("host", lines + since.filter { it.at <= now }, now, here, there, talks = talks, been = been, offered = mapOf(key to offered))).map { it.text }
    }

    /** The owner's evening: there at seven, on the phone with the same person just then, nothing written. It stood there until midnight. */
    @Test fun theEveningAtTheHotel() {
        val talk = listOf(Rounds.Talk(at(10, 19, 1), at(10, 19, 12)))
        assertEquals("just there, and not yet told", listOf("Reached the hotel"), evening(at(10, 19, 1), here = Where(5, true, at(10, 19))))
        for ((h, m) in listOf(19 to 13, 20 to 0, 21 to 30, 23 to 0, 23 to 59)) assertEquals("told in the call, $h:$m", emptyList<String>(), evening(at(10, h, m), talks = talk))
        for (h in 21..23) assertEquals("without any call, $h o'clock", emptyList<String>(), evening(at(10, h)))
        // The place is only looked at when a chat is opened: forty minutes after coming, and long after the call.
        val seen = Where(5, true, at(10, 19, 40), at(10, 16)); assertEquals("opened late", emptyList<String>(), evening(at(10, 19, 40), here = seen, talks = talk)); assertEquals("and again", emptyList<String>(), evening(at(10, 19, 50), here = seen, talks = talk))
        assertEquals("opened very late", emptyList<String>(), evening(at(10, 22, 30), here = Where(5, true, at(10, 22, 30), at(10, 16))))
        assertEquals("truly late today", listOf("Reached the hotel"), evening(at(10, 20, 31), here = Where(5, true, at(10, 20, 30), at(10, 20, 5)), talks = talk))
        assertEquals("home again", emptyList<String>(), evening(at(10, 19, 25), here = Where(1, true, at(10, 19, 24)), been = mapOf(5 to at(10, 19, 10))))
        assertEquals("the next evening it is there again", listOf("Reached the hotel"), evening(at(11, 19, 2), here = Where(5, true, at(11, 19)), talks = talk))
    }

    /** Not any message and not any call: only what means that it is told or past. */
    @Test fun whatWasWrittenIsUnderstood() {
        val now = at(10, 19, 8); val here = Where(5, true, at(10, 19))
        for (t in listOf("Haha that was funny", "The blue one is better", "Have you locked the door?", "Not reached yet", "Will reach in 10 minutes", "Got your mail", "ok", "Reached office late today"))
            assertEquals("says nothing of it: $t", listOf("Reached the hotel"), evening(now, me(at(10, 19, 4), t), here = here))
        for (t in listOf("I'm at the counter now", "Got the parcel", "Waiting for the parcel", "Leaving now", "On my way back home", "parcel vaangiten", "kelambiten da", "பார்சல் வாங்கிட்டேன்", "$hotel, it will take some twenty minutes more as there is a crowd"))
            assertEquals("tells it: $t", emptyList<String>(), evening(now, me(at(10, 19, 4), t), here = here))
        assertEquals("asked, and agreed", emptyList<String>(), evening(now, they(at(10, 19, 3), "Did you reach the hotel?"), me(at(10, 19, 4), "Yes"), here = here))
        assertEquals("they know it", emptyList<String>(), evening(now, they(at(10, 19, 4), "Is the parcel ready?"), here = here))
        assertEquals("they only wait for it", listOf("Reached the hotel"), evening(now, they(at(10, 19, 4), "Waiting for dinner"), here = here))
    }

    @Test fun onlyACallAtThatMomentCounts() {
        val now = at(10, 19, 14); val here = Where(5, true, at(10, 19))
        fun with(from: Long, minutes: Double) = evening(now, here = here, talks = listOf(Rounds.Talk(from, from + (minutes * 60_000).toLong())))
        assertEquals("an hour before", listOf("Reached the hotel"), with(at(10, 18), 20.0)); assertEquals("twenty seconds", listOf("Reached the hotel"), with(at(10, 19, 3), 0.33)); assertEquals(emptyList<String>(), with(at(10, 19, 3), 6.0))
    }

    /** Whoever writes it although they have just spoken is offered it after a call, too; and evenings told in a call do not wear the habit out. */
    @Test fun whatACallMeansIsLearned() {
        val here = Where(5, true, at(10, 19)); val calls = (4..9).map { Rounds.Talk(at(it, 18, 58), at(it, 19, 0)) }; val today = Rounds.Talk(at(10, 19), at(10, 19, 3))
        assertEquals(listOf("Reached the hotel"), evening(at(10, 19, 5), here = here, talks = calls + today))
        val spoke = (6..9).map { Rounds.Talk(at(it, 19), at(it, 19, 8)) }; val rest = (0..9).map { me(at(it, 12), "the ${"abcdefghij"[it]}zu one") }
        assertEquals("told in calls for four evenings", listOf("Reached the hotel"), evening(at(10, 19, 1), here = here, talks = spoke, lines = (evenings.take(6) + rest).sortedBy { it.at }))
    }

    @Test fun leftLyingItGoes() {
        val here = Where(5, false, at(10, 19)); assertEquals(listOf("Reached the hotel"), evening(at(10, 19, 20), here = here, offered = listOf(at(10, 19, 1))))
        assertEquals(emptyList<String>(), evening(at(10, 19, 50), here = here, offered = listOf(at(10, 19, 1))))
    }

    @Test fun whatIsAskedForWasJustTold() {
        val l = (0..9).map { me(at(it, 10), "Any updates?") }
        assertEquals(listOf("Any updates?"), ask(l + they(at(10, 9, 50), "Good to see you"), at(10, 10))); assertEquals(emptyList<String>(), ask(l + they(at(10, 9, 50), "The update went out this morning"), at(10, 10)))
    }

    // ---- life changes

    @Test fun aHabitThatStoppedIsGoneWithinTwoWeeks() {
        val l = (0..27).map { me(at(it, 6, 30), "gym ku poren") } + (28..45).map { me(at(it, 12), listOf("the blue one", "ask him later", "near the gate")[it % 3]) }
        assertEquals(1, ask(l, at(28, 6, 30)).size); assertEquals(emptyList<String>(), ask(l, at(35, 6, 30))); for (d in 36..45) assertEquals(emptyList<String>(), ask(l, at(d, 6, 30)))
    }

    @Test fun aLunchThatMovesByAnHourIsFollowedWithinAWeek() {
        val l = (0..27).map { me(at(it, 13, it % 6), "going for lunch") } + (28..42).map { me(at(it, 14, it % 6), "going for lunch") }
        assertEquals(1, ask(l, at(35, 14, 2)).size); assertEquals("the old time is gone", emptyList<String>(), ask(l, at(42, 12, 55)))
    }

    @Test fun aNewSpellingWins() {
        val l = (0..14).map { me(at(it, 13), "saapda poren") } + (15..18).map { me(at(it, 13), "sapda poren") }
        assertEquals(listOf("sapda poren"), ask(l, at(19, 13)))
        val once = l.take(16); assertEquals("put right by hand: at once", listOf("sapda poren"), ask(once, at(16, 13), bettered = setOf(once.last().guid)))
    }

    @Test fun whatWasRefusedNeverComesBack() {
        val h = Habits(india); val l = (0..14).map { me(at(it, 13), "going for lunch") }
        assertEquals(emptyList<String>(), ask(l, at(15, 13), r = Rounds(h), refused = setOf(h.mark("host", "Going for lunch"))))
    }

    @Test fun neverMoreThanThreeNorWhatIsNobodysBusiness() {
        val all = listOf("leaving home", "milk vaangiten", "door is locked", "gate is open", "cat is fed"); val bad = listOf("otp 4411 sollu", "send 500 rupees", "i love you", "ok", "😂", "call 98400 11223")
        val l = (0..9).flatMap { d -> (all + bad).mapIndexed { i, t -> me(at(d, 9, i * 2), t) } }
        val r = ask(l, at(10, 8, 58)); assertEquals("$r", 3, r.size); assertTrue("$r", r.all { it in all })
        val known = rounds().known(Moment("host", l, at(10, 8))).map { it.text }; assertTrue("$known", known.isNotEmpty() && known.none { it in bad })
    }

    @Test fun thePageTellsTheUsualTime() {
        val k = rounds().known(Moment("host", (0..9).map { me(at(it, 9, 10 + it % 3), "Any updates?") }, at(10, 12))).single()
        assertEquals("Any updates?", k.text); assertEquals(10, k.days); assertTrue("${k.minute}", k.minute in 550..553)
    }

    // ---- sixty days

    /** Something that is written on [on] at [time], give or take [loose] minutes, or so long after [after]; [place] and whether one has just come there. */
    private class Way(val id: String, val texts: List<String>, val time: Int, val loose: Int, val often: Double = 0.9, val after: String? = null, val place: Int = 0, val fresh: Boolean = false, val on: (Int) -> Boolean = { true })
    private class Person(val id: String, val ways: List<Way>, val zone: (Int) -> ZoneId = { ZoneId.of("Asia/Kolkata") })

    private val week: (Int) -> Boolean = { it % 7 < 5 }
    private val people = listOf(
        Person("client", listOf(Way("updates", listOf("Any updates?", "Any update?", "any updates today?"), 9 * 60 + 40, 15, on = week), Way("friday", listOf("Please share the weekly report"), 16 * 60, 20, on = { it % 7 == 4 }))),
        Person("home", listOf(
            Way("leave", listOf("Leaving home", "leaving home now"), 8 * 60 + 50, 10, place = 1, on = week), Way("reach", listOf("Reached", "reached"), 45, 8, after = "leave", place = 2, fresh = true, on = week),
            Way("lunch", listOf("Lunch ku poren", "lunch poren"), 13 * 60 + 5, 12, place = 2, on = week), Way("back", listOf("Back to office", "back in office"), 35, 6, after = "lunch", place = 2, on = week),
            Way("start", listOf("Kelambiten", "kilambiten"), 18 * 60 + 30, 25, place = 2, on = week), Way("temple", listOf("kovil ku poren"), 7 * 60 + 30, 10, place = 1, on = { it % 7 == 6 }))),
        Person("loose", listOf(Way("came", listOf("Vandhuten", "vandhuten da"), 10 * 60 + 45, 85, place = 2, fresh = true, on = week), Way("left", listOf("veetuku kelambiten"), 19 * 60, 60, place = 2, on = week))),
        Person("stops", listOf(Way("gym", listOf("gym ku poren", "gym poren da"), 6 * 60 + 30, 10, on = { it < 30 }), Way("tea", listOf("tea kudika vaa", "tea ku vaa da"), 16 * 60 + 30, 15, 0.85))),
        Person("moves", listOf(Way("early", listOf("சாப்பிட போறேன்"), 13 * 60, 10, on = { it < 30 }), Way("later", listOf("சாப்பிட போறேன்"), 14 * 60, 10, on = { it >= 30 }), Way("sleep", listOf("தூங்க போறேன்"), 22 * 60 + 40, 25))),
        Person("night", listOf(Way("shift", listOf("shift start aagiduchu", "shift aarambichiduchu"), 23 * 60 + 55, 18, on = week), Way("done", listOf("shift mudinjuduchu"), 8 * 60 + 5, 12, on = { it % 7 in 1..5 }))),
        Person("travels", listOf(Way("up", listOf("Just woke up", "just woke up!"), 7 * 60 + 15, 15), Way("eat", listOf("Heading out for lunch", "heading for lunch"), 12 * 60 + 45, 15)), { d -> ZoneId.of(if (d < 25) "Asia/Kolkata" else if (d < 42) "Asia/Dubai" else "America/New_York") }),
    )
    private val chat = listOf("the blue one is better", "avan innum varala", "nethu romba mazhai", "அந்த படம் நல்லா இருந்துச்சு", "ask at the counter", "power cut again", "bus romba late", "that shop closed early", "அப்புறம் பேசலாம்", "new neighbours moved in", "charger ah kaanom", "he fixed the tap")

    private class Day { var offered = 0; var right = 0; var written = 0; var met = 0 }
    private fun live(places: Boolean, seed: Int, by: MutableMap<String, Day> = HashMap(), wrong: MutableList<String>? = null): Array<Day> {
        val r = Random(seed); val days = Array(60) { Day() }
        for (p in people) {
            val lines = ArrayList<Line>(); val where = HashMap<String, Where>(); val seen = ArrayList<Seen>(); val offered = HashMap<String, MutableList<Long>>(); val sum = by.getOrPut(p.id) { Day() }
            val rounds = rounds { at -> p.zone((0..60).first { d -> d == 60 || at < at(d + 1, 3, 0, p.zone(d)) }) }
            for (d in 0 until 60) {
                val zone = p.zone(d); val told = HashMap<String, Long>(); class Do(val at: Long, val way: Way?, val text: String?, val place: Int, val fresh: Boolean); val plan = ArrayList<Do>()
                for (w in p.ways) { if (!w.on(d) || r.nextDouble() > w.often) continue
                    val from = if (w.after == null) at(d, 0, 0, zone) else told[w.after] ?: continue
                    val at = from + (w.time + ((r.nextDouble() + r.nextDouble() - 1) * 1.6 * w.loose).toInt()) * 60_000L; told[w.id] = at; plan += Do(at, w, w.texts[if (r.nextInt(4) == 0) r.nextInt(w.texts.size) else 0], w.place, w.fresh) }
                // The chat is also opened to read, to write what is never written twice, and to answer.
                repeat(5) { i -> val h = 7 * 60 + r.nextInt(15 * 60); plan += Do(at(d, 0, 0, zone) + h * 60_000L, null, if (i < 2) chat.random(r) + " " + listOf("", "innaiku", "today", "nu sonnan").random(r) else null, if (d % 7 < 5 && h in 580..1110) 2 else 1, false) }
                plan.sortBy { it.at }; val offers = HashMap<String, String>()
                for (x in plan) {
                    val opened = x.at - (if (x.way != null) r.nextInt(4) * 60_000L else 0)
                    if (x.way == null && r.nextInt(3) == 0) lines += they(opened - 25 * 60_000L, chat.random(r))
                    val picks = rounds.suggest(Moment(p.id, lines.filter { it.at < opened }.sortedBy { it.at }, opened, if (places && x.place > 0) Where(x.place, x.fresh) else null, where, seen, offered))
                    val ids = picks.map { o -> p.ways.firstOrNull { w -> o.text in w.texts && w.on(d) }?.id ?: p.ways.firstOrNull { w -> o.text in w.texts }?.id ?: "other" }
                    ids.zip(picks).forEach { (id, o) -> if (id !in offers) { offers[id] = o.text; offered.getOrPut(o.key) { ArrayList() } += opened; days[d].offered++; sum.offered++
                        // Right when it is written on this day from now on.
                        if (plan.any { it.way?.id == id && it.at >= x.at }) { days[d].right++; sum.right++ } else wrong?.add("day ${d + 1} ${p.id}: ${o.text} at ${java.time.Instant.ofEpochMilli(opened).atZone(zone).toLocalTime()}") } }
                    if (x.way != null) { days[d].written++; sum.written++; val one = by.getOrPut(p.id + "/" + x.way.id) { Day() }; one.written++; if (x.way.id in ids) { days[d].met++; sum.met++; one.met++ } }
                    if (x.text != null) { val l = me(x.at, x.text); lines += l; if (places && x.place > 0) { where[l.guid] = Where(x.place, x.fresh); seen += Seen(x.at, x.place) } }
                }
            }
        }
        return days
    }

    @Test fun sixtyDaysOfHabits() {
        val out = StringBuilder(); val wrong = ArrayList<String>()
        fun Array<Day>.span(a: Int, b: Int): Day { val s = Day(); for (d in a..b) this[d - 1].let { s.offered += it.offered; s.right += it.right; s.written += it.written; s.met += it.met }; return s }
        fun Day.says() = "offered %4d, of these written that day %3d %%; written %4d, of these offered at that moment %3d %%".format(offered, if (offered == 0) 0 else 100 * right / offered, written, if (written == 0) 0 else 100 * met / written)
        val spans = listOf(1 to 1, 4 to 7, 11 to 14, 24 to 30, 54 to 60); var last = Day(); val curve = ArrayList<Int>()
        for (places in listOf(false, true)) {
            val by = LinkedHashMap<String, Day>(); val runs = (1..5).map { live(places, it, by, if (places) null else wrong) }
            out.append(if (places) "With places\n" else "Time, person and order only\n")
            for ((a, b) in spans + (31 to 40) + (1 to 60)) { val s = Day(); runs.forEach { r -> r.span(a, b).let { s.offered += it.offered; s.right += it.right; s.written += it.written; s.met += it.met } }
                out.append("  days %2d to %2d: %s\n".format(a, b, s.says())); if (!places && a to b in spans) curve += 100 * s.met / maxOf(1, s.written); if (a == 1 && b == 60) { last = s
                    File("build/measurements").mkdirs(); assertTrue("$out", s.right * 10 >= s.offered * 7) } }
            by.forEach { (k, v) -> out.append("    %-15s %s\n".format(k, if ('/' in k) "written %4d, of these offered at that moment %3d %%".format(v.written, 100 * v.met / maxOf(1, v.written)) else v.says())) }
        }
        File("build/measurements/habits.txt").writeText(out.toString() + "\nOffered and not written:\n" + wrong.take(400).joinToString("\n")); println(out)
        assertEquals("nothing is known on the first day", 0, curve[0]); assertTrue("$curve", curve[1] > curve[0] && curve[2] > curve[1] && curve[4] >= 65 && curve[4] >= curve[2]); assertTrue(last.offered > 0)
    }
}
