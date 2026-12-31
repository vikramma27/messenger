package app.relay.ai

import app.relay.ai.Habits.Line
import app.relay.ai.Sayings.Said
import java.time.Instant
import kotlin.math.abs
import kotlin.math.pow

/**
 * What this person writes by themselves again and again: "any updates?" on work mornings, "reached" after "leaving home". Which sentences these are,
 * their hour, their days, what they follow and where they are written is all counted from the messages; no sentence is known beforehand. Something is
 * offered only when it was written on three days at least, on most of the days on which it could have been, and when it fits now.
 * Each has its occasion, and that ends: with its time, on leaving its place, when it was told in other words or is past by what was written since
 * (see [Course]), or when it was left lying. A call counts when it covered that very moment, and only until this person shows that they write it all the same. Plain Kotlin.
 */
class Rounds(private val habits: Habits) {
    /** Where something was written: a place without a name, and whether this person had just come there. */
    class Where(val place: Int, val fresh: Boolean, /** When they were first seen there, which is when a chat was opened; 0: not known. */ val since: Long = 0, /** When they were last seen elsewhere: they came at some time between the two. */ val after: Long = 0) {
        /** Just come, and not perhaps hours ago without opening a chat. */
        val sure get() = fresh && (since == 0L || after == 0L || since - after <= 60 * 60_000L)
    }
    /** Something was written somewhere, in whatever chat: this person was at [place] then. */
    class Seen(val at: Long, val place: Int)
    /** The two spoke with each other. What was said is not known. */
    class Talk(val from: Long, val until: Long)

    /**
     * A chat that was opened. [lines]: oldest first. [where]: by the guid of the message. [offered]: when a sentence was offered, by its mark.
     * [refused]: what is never offered again. [bettered]: messages that began as an offer and were changed: the new words count more.
     * [talks]: answered calls with this chat. [been]: when this person was last in each place. [taken]: how often a sentence was taken from the row, by its mark.
     */
    class Moment(val chat: String, val lines: List<Line>, val now: Long, val here: Where? = null, val where: Map<String, Where> = emptyMap(), val seen: List<Seen> = emptyList(),
        val offered: Map<String, List<Long>> = emptyMap(), val refused: Set<String> = emptySet(), val bettered: Set<String> = emptySet(), val others: Set<String> = emptySet(),
        val talks: List<Talk> = emptyList(), val been: Map<Int, Long> = emptyMap(), val taken: Map<String, Int> = emptyMap())

    /** A sentence and when it is usually written. [minute] of the day, or -1 when at any time. [days]: on how many days it was written. */
    class Known(val text: String, val key: String, val minute: Int, val days: Int)
    /** [placed]: without the place it would not stand there. */
    class Offer(val text: String, val key: String, internal val meaning: Set<String>, val sure: Double, val placed: Boolean = false)

    /** [wall]: minutes since 1970 on the clock of the place where it was written. */
    private class Told(val guid: String, val at: Long, val wall: Long, val text: String, val said: Said, val answer: Boolean)
    private class Theme(val meaning: Set<String>) { val all = ArrayList<Told>() }
    /** The writings of one sentence around one time of the day. */
    private class Slot(val theme: Theme, val mean: Double, val all: List<Told>) {
        fun day(wall: Long) = Math.floorDiv(wall - mean.toLong() + DAY / 2, DAY.toLong())
        fun off(wall: Long) = wall - mean.toLong() - day(wall) * DAY
        val last by lazy { all.groupBy { day(it.wall) }.toSortedMap() }
    }

    private fun wall(at: Long) = Math.floorDiv(at + habits.clock(at).rules.getOffset(Instant.ofEpochMilli(at)).totalSeconds * 1000L, 60_000L)
    private fun rest(day: Long) = Math.floorMod(day + 3, 7L) >= 5

    /** One's own short lines, and whether each was an answer to something just asked. */
    private fun told(x: Moment): List<Told> {
        val out = ArrayList<Told>(); var heard: Line? = null; var answered = 0L; var last: Line? = null
        for (l in x.lines) {
            if (!l.mine) { heard = l; continue }
            val h = heard
            val answer = l.quote.isNotEmpty() || h != null && l.at - h.at < TALK && h.text.isNotEmpty() && habits.said(h.text).let { it.question || it.kind !in OPEN } || last != null && l.at - last.at < 3 * 60_000L && l.at - answered < 3 * 60_000L
            if (answer) answered = l.at
            heard = null; last = l
            if (l.text.isEmpty() || l.text.length > Habits.LONGEST) continue
            val s = habits.said(l.text)
            if (s.kind in NEVER || s.meaning.isEmpty() || !habits.safe(s, x.others)) continue
            out += Told(l.guid, l.at, wall(l.at), l.text.trim(), s, answer)
        }
        return out
    }

    private fun same(a: Set<String>, b: Set<String>) = a == b || minOf(a.size, b.size) >= 2 && abs(a.size - b.size) <= 1 && (a.containsAll(b) || b.containsAll(a))
    private fun themes(all: List<Told>): List<Theme> {
        val exact = HashMap<Set<String>, Theme>(); val out = ArrayList<Theme>()
        for (t in all) { val m = t.said.meaning
            val th = exact.getOrPut(m) { out.firstOrNull { same(it.meaning, m) } ?: Theme(m).also { out += it } }
            th.all += t }
        return out
    }

    /** One sentence may have two times: "reached" in the morning and in the evening. A pause of two hours in the day without it parts them. */
    private fun slots(t: Theme, now: Long): List<Slot> {
        val late = t.all.filter { now - it.wall < KEPT * DAY }; if (late.isEmpty()) return emptyList()
        val sorted = late.sortedBy { Math.floorMod(it.wall, DAY.toLong()) }; val tod = sorted.map { Math.floorMod(it.wall, DAY.toLong()).toInt() }
        val cuts = tod.indices.filter { i -> (if (i == 0) tod[0] + DAY - tod.last() else tod[i] - tod[i - 1]) > APART }
        val groups = if (cuts.isEmpty()) listOf(sorted) else cuts.mapIndexed { n, from -> val to = cuts.getOrNull(n + 1) ?: (cuts[0] + sorted.size); (from until to).map { sorted[it % sorted.size] } }
        return groups.map { g ->
            // The mean runs on past midnight: 23:50 and 0:10 are twenty minutes apart.
            val first = Math.floorMod(g[0].wall, DAY.toLong()).toInt(); val newest = g.maxOf { it.wall }
            var sum = 0.0; var w = 0.0; g.forEach { e -> val v = 0.5.pow((newest - e.wall) / DAY / 7.0); sum += v * Math.floorMod(Math.floorMod(e.wall, DAY.toLong()).toInt() - first, DAY); w += v }
            Slot(t, (first + sum / w) % DAY, g.sortedBy { it.wall })
        }
    }

    /** What fits now, the surest first; empty when nothing has become a habit or when it is not its time. */
    fun suggest(x: Moment): List<Offer> {
        val now = wall(x.now); val all = told(x); if (all.size < DAYS) return emptyList()
        val themes = themes(all); val alive = x.lines.filter { it.mine }.mapTo(HashSet()) { Math.floorDiv(wall(it.at), DAY.toLong()) }
        val slots = themes.flatMap { slots(it, now) }
        // What was said today and is a habit itself: only that says something about what comes next. A remark at its own hour says nothing.
        val steady = slots.filter { s -> s.last.size >= DAYS && s.last.keys.count { it > s.day(now) - 15 } >= 4 }.groupBy { it.theme }
        val today = themes.associateWith { t -> t.all.lastOrNull { e -> now - e.wall in 0..(16 * 60) && steady[t]?.any { abs(it.off(e.wall)) <= 120 } == true } }
        val spots = x.seen.map { wall(it.at) to it.place }
        val talks = x.talks.filter { it.until - it.from >= SPOKE && it.from <= x.now }.map { Triple(wall(it.from), wall(minOf(it.until, x.now)), it.until - it.from) }
        val offers = ArrayList<Offer>()
        for (s in slots) {
            if (s.last.size < DAYS || s.all.count { it.answer } * 2 > s.all.size) continue
            val key = habits.mark(x.chat, s.theme.meaning); if (key in x.refused) continue
            val day = s.day(now); val off = s.off(now)
            // Said today, or just now: not again.
            if (s.theme.all.any { now - it.wall in 0..60 || s.day(it.wall) == day && abs(s.off(it.wall)) <= 180 }) continue
            val hits = s.last.keys; val first = hits.first(); if (first >= day) continue

            // The days on which they spoke with each other just when it was due, and whether it was written all the same.
            val due = s.last.values.map { s.off(it.first().wall) }.sorted().let { it[it.size / 2] }
            val called = HashMap<Long, Boolean>()
            for ((from, until, _) in talks) { val on = s.day(from); if (on < day && on >= first && s.off(from) <= due + 30 && s.off(from) + (until - from) >= due - 5) called[on] = called[on] == true || s.last[on]?.any { it.wall >= from } == true }

            // On how many of the days it was written; days like this one, and the late ones more. A day on which it was said in a call says nothing against it.
            var hit = 0.0; var could = 0.0; var hitSame = 0.0; var couldSame = 0.0; var n = 0; var k = 0; var timesSame = 0
            var d = day - 1
            while (d >= first) {
                if (called[d] == false && d !in hits) { d--; continue }
                val silent = d !in hits && d !in alive; val part = if (silent) 0.4 else 1.0
                if (rest(d) == rest(day)) { val w = 0.5.pow(n / HALF) * part; could += w; if (d in hits) hit += w; n++ }
                if (Math.floorMod(d - day, 7L) == 0L) { val w = 0.5.pow(k / 3.0) * part; couldSame += w; if (d in hits) { hitSame += w; timesSame++ }; k++ }
                d--
            }
            fun share(a: Double, b: Double) = (a + 0.3) / (b + 1)
            var rate = share(hit, could)
            if (k >= 3) { val r = share(hitSame, couldSame); rate = if (timesSame >= 3 && r > 0.7) maxOf(rate, 0.95 * r) else 0.5 * rate + 0.5 * r }

            // The time: near enough to when it was written lately, as wide as this person scatters.
            val lately = s.last.entries.reversed().mapIndexed { i, (_, v) -> s.off(v.first().wall) to 0.5.pow(i / HALF) }
            val sum = lately.sumOf { it.second }; val mid = lately.sumOf { it.first * it.second } / sum
            val width = (1.5 * lately.sumOf { abs(it.first - mid) * it.second } / sum).coerceIn(25.0, 80.0)
            var fits = lately.sumOf { (o, w) -> if (off - o >= -width && off - o <= width * 1.4) w else 0.0 } / sum

            // What was already said on this day, as this habit counts its days (last evening belongs to yesterday): what comes behind it, and what does not come any more.
            val before = themes.filter { t -> t !== s.theme && today[t]?.let { s.day(it.wall) == day } == true }.sortedByDescending { today.getValue(it)!!.wall }
            var lead: Long? = null; var next: Long? = null; var ends: Long? = null // from when on today it may come after what it follows, when it is due then, and when that is over
            for (t in before.take(4)) {
                val told = today.getValue(t)!!
                var then = 0.0; var both = 0.0; var i = 0; val lags = ArrayList<Long>()
                for ((dd, v) in t.all.groupBy { s.day(it.wall) }.toSortedMap(reverseOrder())) { if (dd >= day || dd < first || rest(dd) != rest(day)) continue
                    val from = v.minBy { abs(s.off(it.wall) - s.off(told.wall)) }; if (abs(s.off(from.wall) - s.off(told.wall)) > 150) continue
                    val w = 0.5.pow(i++ / HALF); both += w
                    s.last[dd]?.firstOrNull { it.wall >= from.wall }?.let { then += w; lags += it.wall - from.wall } }
                if (i < DAYS) continue
                val follows = share(then, both)
                if (follows < 0.3) { rate = 0.0; break }
                if (t === before.first()) {
                    rate = 0.4 * rate + 0.6 * follows
                    val lag = lags.sorted().let { it[it.size / 2] }; val even = lags.count { abs(it - lag) <= maxOf(20L, lag / 2) } * 3 >= lags.size * 2
                    if (even && lag <= 6 * 60) { val since = now - told.wall; val longest = lags.sortedDescending().let { it[if (it.size >= 5) 1 else 0] }
                        lead = told.wall + lag * 6 / 10; next = told.wall + lag; ends = told.wall + maxOf(lag, longest) * 13 / 10 + 20
                        fits = if (since >= lag * 0.4 && now <= ends) maxOf(fits, 0.8) else if (since < lag * 0.4) 0.0 else fits }
                }
            }
            // What it always follows has not been said today.
            if (rate > 0 && before.isEmpty()) {
                val led = themes.filter { it !== s.theme }.any { t -> val days = t.all.groupBy { s.day(it.wall) }; hits.count { h -> days[h]?.any { val lag = s.last.getValue(h).first().wall - it.wall; lag in 0..150 } == true } * 5 >= hits.size * 4 && (day - 1 downTo maxOf(first, day - 20)).count { it !in days && it in hits } == 0 }
                if (led) rate *= 0.75
            }

            // The place, where it is known.
            val alone = rate >= SURE && fits >= 0.3
            val here = x.here; val at = s.all.mapNotNull { x.where[it.guid] }.takeLast(15)
            if (here != null && at.size >= DAYS) {
                val same = at.count { it.place == here.place }.toDouble() / at.size; val came = at.count { it.fresh }.toDouble() / at.size
                if (came >= 0.6) { // written on arriving
                    if (same < 0.1) { if (at.size >= 5 || !here.fresh) rate *= 0.6 } else if (here.sure && abs(off) <= 240) { fits = maxOf(fits, 0.9); rate = 0.7 * rate + 0.3 } else rate *= 0.85
                } else if (same >= 0.5 && abs(off) <= maxOf(75.0, 1.8 * width)) fits = maxOf(fits, 0.6)
                else if (same < 0.1) {
                    // Has this person been here at this time, and not written it?
                    val been = spots.filter { (w, p) -> p == here.place && abs(s.off(w)) <= 90 }.map { s.day(it.first) }.filter { it < day }.toSet()
                    if (been.count { it !in hits } >= 2 && been.none { it in hits }) rate *= 0.4
                }
            }
            // Its occasion is over: later than it was ever due, and neither just arrived nor late with all of it today.
            val arrives = here != null && at.size >= DAYS && at.count { it.fresh } * 5 >= at.size * 3 && at.any { it.place == here.place }
            val came = if (arrives && here!!.since > 0) wall(here.since) else null
            val new = here?.sure == true && arrives
            val latest = lately.map { it.first }.sortedDescending().let { it[if (it.size >= 5) 1 else 0] }
            if (!new && off > latest + maxOf(30.0, 0.6 * width) && (ends == null || now > ends)) continue
            if (came != null && !new && now - came > 60) continue
            // It belongs to a place where this person has been since, and has left.
            val usual = now - off + mid.toLong()
            if (here != null && at.size >= DAYS) at.groupingBy { it.place }.eachCount().maxBy { it.value }.let { (p, n) -> if (p != here.place && n * 5 >= at.size * 3 && x.been[p]?.let { wall(it) in (usual - 60)..now } == true) rate = 0.0 }
            // Told in other words, or past: the messages since then are understood, not counted.
            // They may have come long before a chat was opened: then the usual time says more, as long as they were not seen elsewhere after it.
            val away = here?.let { h -> if (h.after > 0 && h.after <= h.since) wall(h.after) else null } ?: Long.MIN_VALUE
            val there = came?.let { maxOf(away, minOf(it, usual)) }
            val begun = there ?: lead ?: (usual - maxOf(45, width.toInt()))
            val moment = there ?: next ?: usual
            if (rate > 0 && past(x, s.theme, words(s.all, x), begun, moment)) continue
            // They spoke with each other at that very moment. Whether it is written all the same is learned.
            talks.filter { (from, until, _) -> until >= moment - 5 && from <= maxOf(moment, came ?: moment) + 30 }.maxOfOrNull { it.third }?.let { long ->
                val still = (called.values.count { it } + 0.8) / (called.size + 2); rate *= if (long < 60_000L) maxOf(still, 0.8) else still }
            // Shown, and left lying until its time had passed.
            val shown = x.offered[key].orEmpty().map(::wall).filter { s.day(it) == day && it <= now && it >= begun - 60 }.minOrNull()
            if (shown != null && now - shown > maxOf(45.0, width) && now - moment > 15 && !(new && came != null && came >= shown)) continue
            rate = minOf(0.98, rate * (1 + 0.04 * minOf(x.taken[key] ?: 0, 4)))
            // Offered since it was last written, and left lying.
            val passed = x.offered[key].orEmpty().map { s.day(wall(it)) }.distinct().count { it > hits.last() && it < day }
            rate *= 0.9.pow(minOf(passed, 10))
            if (rate >= SURE && fits >= 0.3) offers += Offer(words(s.all, x), key, s.theme.meaning, rate * (0.5 + 0.5 * fits), !alone)
        }
        val picks = ArrayList<Offer>()
        for (o in offers.sortedByDescending { it.sure }) if (picks.size < 3 && picks.none { same(it.meaning, o.meaning) }) picks += o
        return picks
    }

    /** Whether what was written since [begun] shows that [text] is told already or past. */
    private fun past(x: Moment, theme: Theme, text: String, begun: Long, moment: Long): Boolean {
        // "Done" or "leaving" without a subject speaks of this only from its own moment on; before that it was about something else.
        fun tells(s: Course.State, m: Course.State, at: Long) = Course.tells(s, m) && (at >= moment - 10 || m.about.any { it in s.about })
        val s = Course.read(text); val asks = habits.said(text); var heard: Line? = null
        for (l in x.lines.takeLast(200)) {
            if (l.at > x.now || l.text.isEmpty()) continue
            if (wall(l.at) < begun) { heard = if (l.mine) null else l; continue }
            val m = Course.read(l.text)
            if (l.mine) {
                if (theme.all.none { it.guid == l.guid } && tells(s, m, wall(l.at))) return true
                val q = heard; if (m.yes && q != null && l.at - q.at < TALK) { val of = Course.read(q.text); if (of.question && tells(s, Course.agreed(of), wall(l.at))) return true }
                heard = null
            } else {
                heard = l
                if (Course.knows(s, m)) return true
                // What would be asked for was just told: "Any updates?" after "The update is ready".
                if (asks.question && !m.question) { val of = habits.said(l.text).marks.keys; if (asks.marks.keys.any { it[0] == '~' && it in of }) return true }
            }
        }
        return false
    }

    /** The words themselves: as they were written lately. A new spelling has won after its third time, one put right by hand after its first. */
    private fun words(all: List<Told>, x: Moment): String {
        val m = LinkedHashMap<String, Double>()
        all.sortedByDescending { it.at }.forEachIndexed { i, t -> m.merge(t.text, 0.75.pow(i) * (if (t.guid in x.bettered) 4 else 1), Double::plus) }
        return m.maxByOrNull { it.value }!!.key
    }

    /**
     * The sentence with which to show what knowing the place would be good for: something of at least three days that says this person arrived or
     * set out, or that follows another sentence of theirs. The second value: whether it speaks of arriving. Null while there is none.
     */
    fun example(x: Moment, but: String? = null /* the mark of the one shown before */): Pair<String, Boolean>? {
        val now = wall(x.now); val all = themes(told(x))
        val some = all.flatMap { t -> slots(t, now).filter { it.last.size >= DAYS && it.all.count { e -> e.answer } * 2 <= it.all.size } }.filter { habits.mark(x.chat, it.theme.meaning) !in x.refused }.sortedByDescending { it.last.size }
        fun words(s: Slot) = words(s.all, x)
        val said = some.map { it to words(it) }.let { l -> l.filter { habits.mark(x.chat, it.first.theme.meaning) != but }.ifEmpty { l } }
        said.firstOrNull { "come.did" in it.first.theme.meaning }?.let { return it.second to true }
        said.firstOrNull { "start.did" in it.first.theme.meaning }?.let { return it.second to false }
        return said.firstOrNull { (s, _) -> all.any { t -> t !== s.theme && t.all.map { s.day(it.wall) to it.wall }.let { o -> s.last.count { (d, v) -> o.any { (dd, w) -> dd == d && v.first().wall - w in 10..150 } } } >= DAYS } }?.let { it.second to false }
    }

    /** What has been learned in a chat, for the page that shows it: own sentences of at least three days, answers too, the most frequent first. */
    fun known(x: Moment, most: Int = 12): List<Known> {
        val now = wall(x.now)
        return themes(told(x)).flatMap { t -> slots(t, now).filter { it.last.size >= DAYS }.map { s ->
            val scatter = s.all.map { abs(s.off(it.wall)) }.average()
            Known(words(s.all, x), habits.mark(x.chat, t.meaning), if (scatter > 100) -1 else s.mean.toInt(), s.last.size)
        } }.filter { it.key !in x.refused }.sortedByDescending { it.days }.distinctBy { it.text to it.minute / 60 }.take(most)
    }

    companion object {
        private const val DAY = 1440
        /** On so many different days something must have been written before it is a habit. */
        const val DAYS = 3
        /** So sure must it be: the share of days, the late ones counting more. */
        private const val SURE = 0.62
        /** After so many days a day counts half. */
        private const val HALF = 5.0
        private const val APART = 120
        /** A shorter call told nothing. */
        private const val SPOKE = 30_000L
        /** Older than so many days it says nothing about today. */
        const val KEPT = 70
        /** Within this time after a question one's words are the answer to it. */
        private const val TALK = 20 * 60_000L
        private val OPEN = setOf(Kind.NONE, Kind.OPEN, Kind.OK, Kind.LAUGH, Kind.COMING)
        /** Said to what just happened, and no habit of its own however often it is said. */
        private val NEVER = setOf(Kind.OK, Kind.LAUGH, Kind.THANKS, Kind.SORRY, Kind.SAD, Kind.GRAVE, Kind.PRIVATE, Kind.FESTIVAL, Kind.BIRTHDAY, Kind.CONGRATS)
    }
}
