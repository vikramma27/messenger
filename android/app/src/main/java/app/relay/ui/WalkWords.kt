package app.relay.ui

import android.content.Context
import app.relay.core.DayPart
import app.relay.core.Span
import app.relay.core.Stroll
import app.relay.core.Tally
import app.relay.core.WalkCard
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

// How the walk is said: numbers, times and the small jokes on a card. Everything that is worked out here is "about", and none of it judges.

internal fun many(n: Long): String = "%,d".format(Locale.getDefault(), n)
/** "850 m", "4.2 km", "312 km". */
internal fun wayWords(meters: Long): String = if (meters < 1_000) "${meters / 10 * 10} m" else if (meters < 100_000) "%.1f km".format(Locale.getDefault(), meters / 1000.0) else "${many(meters / 1000)} km"
/** "45 min", "1 h 20 min", "31 h". */
internal fun timeWords(minutes: Long): String = if (minutes < 60) "$minutes min" else if (minutes >= 6_000 || minutes % 60 == 0L) "${many(minutes / 60)} h" else "${minutes / 60} h ${minutes % 60} min"
internal fun steps(n: Long) = if (n == 1L) "1 step" else "${many(n)} steps"

internal val DayPart.word get() = when (this) { DayPart.WHOLE -> "Whole day"; DayPart.MORNING -> "Morning"; DayPart.AFTERNOON -> "Afternoon"; DayPart.EVENING -> "Evening"; DayPart.NIGHT -> "Night" }
internal val Span.word get() = when (this) { Span.DAY -> "Day"; Span.WEEK -> "Week"; Span.MONTH -> "Month"; Span.YEAR -> "Year" }

private fun hour(c: Context, h: Int) = clock(c, LocalDate.of(2024, 6, 12).atTime(LocalTime.of(h % 24, 0)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
/** The hours of a part, by the clock of the phone. */
internal fun hoursWords(c: Context, p: DayPart) = "${hour(c, p.begins)} to ${hour(c, p.ends)}"
/** The hour [i] of a day as it is shown, "17:00 to 18:00". */
internal fun hourWords(c: Context, p: DayPart, i: Int) = "${hour(c, p.begins + i)} to ${hour(c, p.begins + i + 1)}"

/** What a view is called: "Today", "Yesterday", "Sunday, 27 December", "This week", "14 to 20 December", "December 2026", "2026". */
internal fun spanWords(s: Span, begin: LocalDate, today: LocalDate): String = when (s) {
    Span.DAY -> when (begin) { today -> "Today"; today.minusDays(1) -> "Yesterday"; else -> named(if (begin.year == today.year) "EEEEdMMMM" else "EEEEdMMMMyyyy", begin) }
    Span.WEEK -> { val end = begin.plusDays(6); if (today in begin..end) "This week" else if (today.minusDays(7) in begin..end) "Last week" else "${named("dMMM", begin)} to ${named(if (end.year == today.year) "dMMM" else "dMMMyyyy", end)}" }
    Span.MONTH -> named("MMMMyyyy", begin)
    Span.YEAR -> begin.year.toString()
}
/** The same on a card, which is read on another day by somebody else: never "today". */
internal fun cardWords(s: Span, p: DayPart, begin: LocalDate): String {
    val time = when (s) { Span.DAY -> named("EEEEdMMMM", begin); Span.WEEK -> "${named("dMMM", begin)} to ${named("dMMM", begin.plusDays(6))}"; Span.MONTH -> named("MMMMyyyy", begin); Span.YEAR -> begin.year.toString() }
    return if (p == DayPart.WHOLE) time else if (s == Span.DAY) "$time, ${p.word.lowercase()}" else "${p.word}s, $time"
}
/** One bar of a view: which time it stands for. */
internal fun barWords(c: Context, x: Stroll, i: Int): String = when (x.span) { Span.DAY -> hourWords(c, x.part, i); Span.YEAR -> named("MMMM", x.begin.withMonth(i + 1)); else -> named("EEEEdMMMM", x.begin.plusDays(i.toLong())) }

/** What a tally comes to in one sentence, for the ear and for a tapped bar. */
internal fun tallyWords(t: Tally?): String = when {
    t == null || t.known == 0 -> "Nothing is known of this time"
    t.steps == 0L -> "No steps"
    else -> "${steps(t.steps)}, about ${wayWords(t.meters.toLong())}, ${many(t.kcal.toLong())} kcal and ${timeWords(t.minutes)} of walking"
}

/** Compared with the time before: more is said as a number, less only as what was usual. Nobody is blamed for a quiet day. */
internal fun beforeWords(x: Stroll): String? {
    val b = x.before ?: return null
    if (x.span == Span.DAY) {
        val more = x.sum.steps - b
        return when {
            x.empty -> null
            b > 0 && kotlin.math.abs(more) * 20 <= b -> "About as many as usual" + if (x.today) " by now" else ""
            more > 0 -> "${many(more)} more than usual" + if (x.today) " by now" else ""
            else -> "Usually about ${many(b)}" + if (x.today) " by now" else ""
        }
    }
    val a = x.average ?: return null; val word = when (x.span) { Span.WEEK -> "week"; Span.MONTH -> "month"; else -> "year" }
    return when { b > 0 && kotlin.math.abs(a - b) * 20 <= b -> "About as many a day as the $word before"; a > b -> "${many(a - b)} more a day than the $word before"; else -> "The $word before: about ${many(b)} a day" }
}
/** The person's own goal. Whoever has not reached it hears how far it is, never that something was missed. */
internal fun goalWords(x: Stroll, goal: Int): String? = when {
    goal <= 0 || x.part != DayPart.WHOLE || x.empty -> null
    x.span != Span.DAY -> if (x.reached == 0) null else "Your goal on ${plural(x.reached, "day")}"
    x.sum.steps >= goal -> "Your goal is reached"
    x.today -> "${many(goal - x.sum.steps)} to your goal"
    else -> null
}

// ---- what goes on a card

/** The five things that can be chosen, each on its own. */
internal enum class Put(val word: String) { STEPS("Steps"), WAY("Distance"), ENERGY("Calories"), TIME("Time walked"), HOURS("The hours") }

/** The hours of a day; the days of a week or a month; the months of a year. */
internal fun Put.word(s: Span) = if (this != Put.HOURS) word else when (s) { Span.DAY -> "The hours"; Span.YEAR -> "The months"; else -> "The days" }

/** What the other person gets beside the picture: what was chosen, and nothing else. */
internal fun cardOf(look: Int, x: Stroll, put: Set<Put>) = WalkCard(
    look, x.span.ordinal, x.part.ordinal, x.begin.toEpochDay(), x.sum.steps.takeIf { Put.STEPS in put }, x.sum.meters.toLong().takeIf { Put.WAY in put }, x.sum.kcal.toLong().takeIf { Put.ENERGY in put },
    x.sum.minutes.takeIf { Put.TIME in put }, if (Put.HOURS in put) WalkCard.bars(x) else emptyList(),
)

/** The chosen numbers in the order in which they stand on a card: the first one large. */
internal fun numbersOf(w: WalkCard): List<Pair<String, String>> = listOfNotNull(
    w.steps?.let { many(it) to if (it == 1L) "step" else "steps" }, w.meters?.let { wayWords(it).let { s -> s.substringBeforeLast(' ') to s.substringAfterLast(' ') } },
    w.minutes?.let { timeWords(it) to "on foot" }, w.kcal?.let { many(it) to "kcal" },
)
internal fun titleOf(w: WalkCard) = cardWords(Span.entries[w.span], DayPart.entries[w.part], LocalDate.ofEpochDay(w.day))
/** For whoever hears the card instead of seeing it. */
internal fun heardOf(w: WalkCard) = "A walk: ${titleOf(w)}" + numbersOf(w).joinToString("") { (n, u) -> ", $n $u" }

/** [n] of something, as people say it: "40", "2.5", "a third of a". */
private fun of(n: Double, one: String, more: String): String? = when {
    n < 0.2 -> null
    n < 0.95 -> "${(n * 100).toInt() / 5 * 5} % of ${article(one)} $one"
    n < 1.1 -> "${article(one)} $one"
    n < 10 -> "%.1f".format(Locale.getDefault(), n) + " $more"
    else -> "${many(n.toLong())} $more"
}
private fun article(w: String) = if (w[0] in "aeiou") "an" else "a"

/**
 * Something to smile about, worked out from the number that is on the card: a number that was not chosen gives nothing away here either. [turn] goes to
 * the next one. Every measure is a real one: a football pitch of 105 m, a blue whale of 25 m, a snail of 1 mm a second, the moon at 384,400 km.
 */
internal fun jokes(w: WalkCard): List<String> = buildList {
    val m = w.meters?.toDouble()
    if (m != null && m >= 50) {
        of(m / 105, "football pitch", "football pitches")?.let { add("That is $it, end to end") }
        if (m < 2_000_000) of(m / 25, "blue whale", "blue whales")?.let { add("As long as $it in a queue") }
        val days = m / 86.4; add(if (days < 1.5) "A snail would need a day for it" else if (days < 700) "A snail would need ${many(days.toLong())} days for it" else "A snail would need ${many((days / 365).toLong())} years for it")
        add("Only ${many(384_400 - (m / 1000).toLong().coerceAtMost(384_399))} km left to the moon")
        of(m / 500, "spool of thread", "spools of thread")?.let { add("Enough to unwind $it") }
        if (m < 100_000) of(m / 5, "giraffe", "giraffes")?.let { add("$it lying down, nose to tail".replaceFirstChar(Char::uppercase)) }
    }
    val s = w.steps?.toDouble()
    if (s != null && s >= 50) {
        of(s / 12_000, "knitted scarf", "knitted scarves")?.let { add("If every step were a stitch: $it") }
        of(s / 20, "flight of stairs", "flights of stairs")?.let { add("As many as on $it") }
        add("${many((s / 2).toLong())} for the left foot, ${many((s - (s / 2).toLong()).toLong())} for the right")
    }
    val t = w.minutes
    if (t != null && t >= 5) {
        of(t / 3.5, "song", "songs")?.let { add("As long as $it, all sung along") }
        of(t / 4.0, "boiled egg", "boiled eggs, one after the other")?.let { add("Time for $it") }
    }
    if (isEmpty()) add(listOf("The shoes were there. They can confirm it.", "Feet: tired. Head: wide open.", "No bus was harmed for this walk.")[Math.floorMod(w.day, 3L).toInt()])
}

/** An honour nobody applied for: by the part of the day and by what is on the card. */
internal fun awards(w: WalkCard): List<Pair<String, String>> = buildList {
    when (DayPart.entries[w.part]) {
        DayPart.MORNING -> add("Order of the Early Shoe" to "for being out before the coffee was cold")
        DayPart.AFTERNOON -> add("Medal of the Long Way Round" to "for services to the afternoon")
        DayPart.EVENING -> add("Order of the Evening Shoe" to "for keeping the street lamps company")
        DayPart.NIGHT -> add("Silver Slipper of the Night" to "for the way to the kitchen, and back")
        DayPart.WHOLE -> add("Grand Cross of the Left Foot" to "the right foot came second, by one step")
    }
    val s = w.steps
    if (s != null) add(when { s < 1_500 -> "Golden Sofa, with Honours" to "for shoes that look like new"; s < 6_000 -> "The Honest Heel" to "for steps that nobody had to count twice"; s < 15_000 -> "Knight of the Worn Sole" to "for bravery against the lift"; else -> "Freedom of the Pavement" to "the town is running out of town" })
    if (w.meters != null) add("Cartographer of the Neighbourhood" to "for finding out where that path goes")
    if (w.minutes != null) add("Keeper of the Fresh Air" to "for leaving it as it was found")
}
