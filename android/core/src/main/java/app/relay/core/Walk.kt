package app.relay.core

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import java.nio.ByteBuffer
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** One day of the walk: [quarters] is [Quarters] as bytes. [day] counts days from 1970, by the clock of the place where the person was. */
@Entity
class WalkDay(@PrimaryKey val day: Long, val quarters: ByteArray)

/** What the person has said about their walk. Goes into their own copy, never to anybody else. [height] and [stride] in centimetres, [weight] in kilograms, 0: not said. */
@Serializable
data class WalkPlan(val on: Boolean = false, val since: Long = 0, val height: Int = 0, val weight: Int = 0, val stride: Int = 0, val goal: Int = 0, val asked: Boolean = false) {
    val body get() = Body(height.takeIf { it in HEIGHTS } ?: Body.HEIGHT, weight.takeIf { it in WEIGHTS } ?: Body.WEIGHT, stride.takeIf { it in STRIDES } ?: 0)
    companion object { val HEIGHTS = 80..230; val WEIGHTS = 20..250; val STRIDES = 20..160; val GOALS = 500..50_000 }
}

/**
 * One look at the step counter of the phone. [count] begins at nothing with every start of the phone; [boot] numbers those, [up] is the time since
 * then. [last]: when the last step was, on the clock of [up]; 0 when the sensor does not say. [at] is the time of day, [zone] the place.
 */
@Serializable
data class StepLook(val count: Long, val up: Long, val at: Long, val boot: Int, val zone: String, val last: Long = 0)

/** [steps] made some time between [from] and [to]. */
data class Stretch(val from: Long, val to: Long, val steps: Long, val zone: String)

/** The part of a day somebody looks at. The day of the walk begins at five in the morning: so a night belongs to the evening it began with, and the parts add up to the day. */
enum class DayPart(val from: Int, val to: Int) {
    WHOLE(0, Quarters.MANY), MORNING(0, 28), AFTERNOON(28, 48), EVENING(48, 64), NIGHT(64, Quarters.MANY);
    val quarters get() = from until to
    /** The hours of the clock it goes from and to. */
    val begins get() = (from / 4 + Walk.DAWN) % 24
    val ends get() = (to / 4 + Walk.DAWN) % 24
}

/** The stretch of time a view shows. */
enum class Span {
    DAY, WEEK, MONTH, YEAR;
    fun begin(d: LocalDate, week: DayOfWeek): LocalDate = when (this) { DAY -> d; WEEK -> d.minusDays(((d.dayOfWeek.value - week.value + 7) % 7).toLong()); MONTH -> d.withDayOfMonth(1); YEAR -> d.withDayOfYear(1) }
    fun next(begin: LocalDate, n: Long = 1): LocalDate = when (this) { DAY -> begin.plusDays(n); WEEK -> begin.plusWeeks(n); MONTH -> begin.plusMonths(n); YEAR -> begin.plusYears(n) }
}

/** The quarter hours of one day: how many steps, how many seconds of walking, and whether anything is known. A gap is a gap and no zero. */
class Quarters(private val steps: IntArray = IntArray(MANY), private val seconds: IntArray = IntArray(MANY), private val how: ByteArray = ByteArray(MANY)) {
    fun steps(q: Int) = steps[q]
    fun seconds(q: Int) = seconds[q]
    fun known(q: Int) = how[q] != GAP
    /** The phone was not looked at for long: the steps of that time are spread evenly. */
    fun rough(q: Int) = how[q] == ROUGH

    fun add(q: Int, n: Int, time: Int, rough: Boolean) {
        steps[q] = (steps[q] + n).coerceIn(0, MOST); seconds[q] = (seconds[q] + time).coerceIn(0, MOST)
        if (rough && n > 0) how[q] = ROUGH else if (how[q] == GAP) how[q] = KNOWN
    }

    fun bytes(): ByteArray = ByteBuffer.allocate(SIZE).also { b -> for (q in 0 until MANY) { b.putShort(steps[q].toShort()); b.putShort(seconds[q].toShort()); b.put(how[q]) } }.array()

    companion object {
        const val MANY = 96
        private const val MOST = 0xFFFF
        private const val SIZE = MANY * 5
        private const val GAP: Byte = 0; private const val KNOWN: Byte = 1; private const val ROUGH: Byte = 2
        /** Anything that is not a day as this app writes it is a day of which nothing is known. */
        fun of(x: ByteArray): Quarters = Quarters().also { d -> if (x.size == SIZE) ByteBuffer.wrap(x).let { b -> for (q in 0 until MANY) { d.steps[q] = b.short.toInt() and MOST; d.seconds[q] = b.short.toInt() and MOST; d.how[q] = b.get().takeIf { it in KNOWN..ROUGH } ?: GAP } } }
    }
}

/**
 * Turns steps into a way and into energy. Always "about". Where the numbers come from:
 * the length of a step is 0.414 of the height at an easy pace, and grows with the pace as the walk ratio says (Sekiya and Nagasaki, 1998);
 * a hundred steps a minute is an easy pace (Tudor-Locke and others, 2018);
 * the energy follows the walking and running equations of the American College of Sports Medicine.
 */
data class Body(val height: Int = HEIGHT, val weight: Int = WEIGHT, val stride: Int = 0) {
    /** Metres of one step at [pace] steps a minute. The person's own length is taken as it is. */
    fun step(pace: Double): Double = if (stride > 0) stride / 100.0 else height / 100.0 * 0.414 * (pace / Walk.EASY).coerceIn(0.8, 1.5)
    fun meters(steps: Int, seconds: Int): Double = if (steps <= 0) 0.0 else steps * step(pace(steps, seconds))
    fun kcal(steps: Int, seconds: Int): Double {
        if (steps <= 0 || seconds <= 0) return 0.0
        val speed = meters(steps, seconds) / (seconds / 60.0)
        val oxygen = 3.5 + speed * if (speed > RUNS) 0.2 else 0.1
        return oxygen * weight / 1000 * 5 * seconds / 60
    }
    private fun pace(steps: Int, seconds: Int) = if (seconds <= 0) Walk.EASY else steps * 60.0 / seconds
    companion object { const val HEIGHT = 170; const val WEIGHT = 70; private const val RUNS = 134.0 }
}

/** What some quarter hours come to. [known]: of how many of them anything is known; [rough]: part of it is spread evenly over a long time. */
data class Tally(val steps: Long = 0, val meters: Double = 0.0, val kcal: Double = 0.0, val seconds: Long = 0, val known: Int = 0, val rough: Boolean = false) {
    operator fun plus(x: Tally) = Tally(steps + x.steps, meters + x.meters, kcal + x.kcal, seconds + x.seconds, known + x.known, rough || x.rough)
    val minutes get() = (seconds / 60.0).roundToLong()
}

/** One view of the walk. [bars]: the hours of a day, the days of a week or month, the months of a year, each with what it comes to; null: nothing is known, or it is still to come. */
class Stroll(
    val span: Span, val part: DayPart, val begin: LocalDate, val bars: List<Tally?>, val sum: Tally,
    /** For the months of a year: how much of a usual day in it. For everything else the steps themselves. */
    val heights: List<Long>,
    /** The day with the most steps, in a week or longer. */
    val best: Pair<LocalDate, Long>?,
    /** Of the days that are over and known well enough; null: there is none. */
    val average: Long?,
    /** What to compare with: for a day the usual number up to this time of day, otherwise the average day of the time before. */
    val before: Long?,
    /** On how many days the person's own goal was reached; only for the whole day. */
    val reached: Int,
    /** The day shown is today. */
    val today: Boolean,
) {
    val empty get() = sum.known == 0
    val end: LocalDate get() = span.next(begin)
}

object Walk {
    /** The hour at which a day of the walk begins. */
    const val DAWN = 5
    const val QUARTER = 900_000L
    /** Steps a minute at an easy pace. Who made fewer in a quarter of an hour stood still for a part of it. */
    const val EASY = 100.0
    private const val ROUGH = 50 * 60_000L
    private const val FAR = 60 * 86_400_000L
    private const val HOUR = 3600.0

    /** More than anybody walks in so many seconds: five steps a second for an hour, three in the long run. */
    fun most(seconds: Double) = 5 * (minOf(seconds, HOUR) + 10) + 3 * (seconds - HOUR).coerceAtLeast(0.0)

    fun zone(id: String): ZoneId = runCatching { ZoneId.of(id) }.getOrDefault(ZoneId.of("UTC"))

    /** The quarter hour [at] lies in, counted from the first day on: day * 96 + quarter. */
    fun slot(at: Long, zone: ZoneId): Long {
        val t = Instant.ofEpochMilli(at).atZone(zone).toLocalDateTime().minusHours(DAWN.toLong())
        return t.toLocalDate().toEpochDay() * Quarters.MANY + t.hour * 4 + t.minute / 15
    }
    /** The day of the walk at this moment. */
    fun today(at: Long, zone: ZoneId): LocalDate = LocalDate.ofEpochDay(Math.floorDiv(slot(at, zone), Quarters.MANY.toLong()))

    /**
     * What is known after the look [new], when the one before was [old]. What the counter cannot know is left out: the time between the last look and
     * a restart, and numbers nobody can walk. The zone of the look before holds until this one: when it changed on the way, no phone says.
     */
    fun between(old: StepLook, new: StepLook): List<Stretch> {
        val same = old.boot == new.boot && new.up >= old.up
        // The counter began anew without a start of the phone: all it has was made since the last look.
        val steps = if (same && new.count >= old.count) new.count - old.count else new.count
        val span = if (same) new.up - old.up else new.up
        val zone = if (same) old.zone else new.zone
        if (span !in 1..FAR || steps < 0 || steps > most(span / 1000.0)) return emptyList()
        // Since the last step nobody has walked.
        val rest = if (steps > 0 && new.last > new.up - span && new.last <= new.up) new.up - new.last else 0L
        val still = if (rest >= 60_000 && steps <= most((span - rest) / 1000.0)) rest else 0L
        return listOfNotNull(Stretch(new.at - span, new.at - still, steps, zone), if (still > 0) Stretch(new.at - still, new.at, 0, zone) else null)
    }

    /** Spreads a stretch over its quarter hours, evenly and without losing a step. [day] gives the quarters of a day, to be written into. */
    fun spread(x: Stretch, day: (Long) -> Quarters) {
        val zone = zone(x.zone); val span = x.to - x.from
        if (span <= 0) return
        val pace = maxOf(EASY, x.steps * 60_000.0 / span); val rough = span > ROUGH
        var at = x.from; var given = 0L; var timed = 0L; var before = Long.MIN_VALUE
        while (at < x.to) {
            val end = minOf(x.to, (Math.floorDiv(at, QUARTER) + 1) * QUARTER)
            val steps = x.steps * (end - x.from) / span; val time = (steps * 60 / pace).roundToLong()
            val slot = slot(at, zone)
            // The hour that summer time leaves out was never there: nobody walked in it.
            if (before != Long.MIN_VALUE) for (gone in before + 1 until minOf(slot, before + 13)) put(gone, 0, 0, false, day)
            put(slot, (steps - given).toInt(), (time - timed).toInt(), rough, day)
            given = steps; timed = time; before = slot; at = end
        }
    }
    private fun put(slot: Long, n: Int, time: Int, rough: Boolean, day: (Long) -> Quarters) = day(Math.floorDiv(slot, Quarters.MANY.toLong())).add(Math.floorMod(slot, Quarters.MANY.toLong()).toInt(), n, time, rough)

    fun tally(x: Quarters?, quarters: IntRange, body: Body): Tally {
        if (x == null) return Tally()
        var steps = 0L; var meters = 0.0; var kcal = 0.0; var time = 0L; var known = 0; var rough = false
        for (q in quarters) if (x.known(q)) {
            val n = x.steps(q); val s = x.seconds(q)
            steps += n; time += s; meters += body.meters(n, s); kcal += body.kcal(n, s); known++; rough = rough || x.rough(q)
        }
        return Tally(steps, meters, kcal, time, known, rough)
    }

    /** The days a view needs: its own and those it is compared with. */
    fun needs(span: Span, begin: LocalDate): LongRange = (if (span == Span.DAY) begin.minusDays(USUAL) else span.next(begin, -1)).toEpochDay() until span.next(begin).toEpochDay()
    private const val USUAL = 14L

    /** [slot]: the quarter hour of this moment, see [Walk.slot]. */
    fun stroll(span: Span, part: DayPart, begin: LocalDate, slot: Long, days: Map<Long, Quarters>, body: Body, goal: Int = 0): Stroll {
        val now = Math.floorDiv(slot, Quarters.MANY.toLong()); val quarter = Math.floorMod(slot, Quarters.MANY.toLong()).toInt()
        fun of(day: Long, quarters: IntRange = part.quarters) = if (day > now) Tally() else tally(days[day], quarters, body)
        // An average from days of which half is missing would be too small: they do not count.
        fun usual(all: Iterable<Long>, quarters: IntRange = part.quarters): Long? = all.filter { it < now }.map { of(it, quarters) }.filter { quarters.count() > 0 && it.known * 2 >= quarters.count() }.let { l -> if (l.isEmpty()) null else (l.sumOf { it.steps }.toDouble() / l.size).roundToLong() }
        val first = begin.toEpochDay(); val end = span.next(begin).toEpochDay()
        val own = (first until end).map { of(it) }
        val today = span == Span.DAY && first == now
        val bars: List<Tally> = when (span) {
            Span.DAY -> part.quarters.step(4).map { of(first, it until it + 4) }
            Span.YEAR -> (1..12).map { m -> val a = begin.withMonth(m); (0 until a.lengthOfMonth()).map { own[a.dayOfYear - 1 + it] }.fold(Tally(), Tally::plus) }
            else -> own
        }
        val heights = if (span == Span.YEAR) (1..12).map { m -> val a = begin.withMonth(m); val d = a.toEpochDay(); usual(d until d + a.lengthOfMonth()) ?: (0 until a.lengthOfMonth()).map { own[a.dayOfYear - 1 + it] }.filter { it.known > 0 }.let { l -> if (l.isEmpty()) 0 else l.sumOf { it.steps } / l.size } } else bars.map { it.steps }
        val best = if (span == Span.DAY) null else own.withIndex().filter { it.value.steps > 0 }.maxWithOrNull(compareBy<IndexedValue<Tally>> { it.value.steps }.thenByDescending { it.index })?.let { begin.plusDays(it.index.toLong()) to it.value.steps }
        val before = if (span == Span.DAY) usual(first - USUAL until first, part.from until if (today) (quarter + 1).coerceIn(part.from, part.to) else part.to) else usual(span.next(begin, -1).toEpochDay() until first)
        return Stroll(span, part, begin, bars.map { b -> b.takeIf { it.known > 0 } }, own.fold(Tally(), Tally::plus), heights, best, if (span == Span.DAY) null else usual(first until end), before,
            if (goal > 0 && part == DayPart.WHOLE) own.count { it.steps >= goal } else 0, today)
    }
}

/**
 * The few numbers somebody has chosen to send with the picture of their walk, so that a newer app can let it move and open it large. What is null
 * was not chosen and is not sent; [bars] are shares of the highest one, 0 to 100, and say no number. An older app shows the picture alone.
 */
@Serializable
data class WalkCard(
    val look: Int = 0, val span: Int = 0, val part: Int = 0, val day: Long = 0,
    val steps: Long? = null, val meters: Long? = null, val kcal: Long? = null, val minutes: Long? = null, val bars: List<Int> = emptyList(),
) {
    /** As it may be kept, or null when it is nothing a person can have walked. It comes from outside: nothing in it is believed. */
    internal fun safe(now: Long): WalkCard? {
        val s = Span.entries.getOrNull(span) ?: return null; val p = DayPart.entries.getOrNull(part) ?: return null
        if (look !in 0..99 || day !in 10_957..(now / 86_400_000 + 2)) return null
        val days = when (s) { Span.DAY -> 1L; Span.WEEK -> 7L; Span.MONTH -> 31L; Span.YEAR -> 366L }
        fun Long?.fits(most: Long) = this == null || this in 0..most * days
        if (!steps.fits(200_000) || !meters.fits(300_000) || !kcal.fits(30_000) || !minutes.fits(1_440)) return null
        val many = when (s) { Span.DAY -> p.quarters.count() / 4..p.quarters.count() / 4; Span.WEEK -> 7..7; Span.MONTH -> 28..31; Span.YEAR -> 12..12 }
        if (bars.isNotEmpty() && (bars.size !in many || bars.any { it !in -1..100 })) return null
        if (steps == null && meters == null && kcal == null && minutes == null && bars.isEmpty()) return null
        return this
    }

    companion object {
        /** The bars of a view as shares of its highest one; -1: nothing is known. */
        fun bars(x: Stroll): List<Int> { val top = x.heights.max().coerceAtLeast(1); return x.bars.mapIndexed { i, b -> if (b == null) -1 else (x.heights[i] * 100.0 / top).roundToInt() } }
    }
}

/** The person's own walk on this phone: what they said, what was counted. Nothing of it goes anywhere unless they send it. */
class Walks internal constructor(private val e: Engine) {
    val plan: Flow<WalkPlan> = e.dao.kvFlow(PLAN).distinctUntilChanged { a, b -> a.contentEquals(b) }.map { it.plan() }
    suspend fun plan(): WalkPlan = e.tx { kv(PLAN).plan() }
    private fun ByteArray?.plan() = this?.let { runCatching { json.decodeFromString(WalkPlan.serializer(), it.decodeToString()) }.getOrNull() } ?: WalkPlan()
    suspend fun change(how: (WalkPlan) -> WalkPlan) = e.tx { put(Kv(PLAN, json.encodeToString(WalkPlan.serializer(), how(kv(PLAN).plan())).encodeToByteArray())) }

    /** Counting begins now: nothing that was walked before is known. */
    suspend fun begin(look: StepLook?) { e.tx { mark(look) }; change { it.copy(on = true, since = if (it.since == 0L) e.now() else it.since) } }
    /** Counting ends. [forget]: what was counted goes, too, and what the person said about themselves. */
    suspend fun end(forget: Boolean) {
        e.tx { dropKv(MARK); if (forget) { dropWalk(); dropKv(PLAN) } }
        if (!forget) change { it.copy(on = false) }
    }
    /** What was counted is deleted; counting goes on. */
    suspend fun clear() { e.tx { dropWalk() }; change { if (it.on) it.copy(since = e.now()) else it.copy(since = 0) } }

    /** Writes down what a look at the counter says. Both in one step: a phone that goes out in between counts nothing twice. */
    suspend fun note(look: StepLook) = e.tx {
        if (!kv(PLAN).plan().on) return@tx
        val old = kv(MARK)?.let { runCatching { json.decodeFromString(StepLook.serializer(), it.decodeToString()) }.getOrNull() }
        if (old != null) {
            val days = HashMap<Long, Quarters>()
            Walk.between(old, look).forEach { s -> Walk.spread(s) { d -> days.getOrPut(d) { walkDay(d)?.let { Quarters.of(it.quarters) } ?: Quarters() } } }
            days.forEach { (d, q) -> put(WalkDay(d, q.bytes())) }
        }
        mark(look)
    }
    private fun Tx.mark(look: StepLook?) = if (look == null) dropKv(MARK) else put(Kv(MARK, json.encodeToString(StepLook.serializer(), look).encodeToByteArray()))

    /** The first day anything is known of. */
    val first: Flow<Long?> = e.dao.walkFirstFlow().distinctUntilChanged()
    fun days(all: LongRange): Flow<Map<Long, Quarters>> = e.dao.walkFlow(all.first, all.last).map { l -> l.associate { it.day to Quarters.of(it.quarters) } }

    internal companion object { const val PLAN = "walk"; const val MARK = "walk/mark" }
}
