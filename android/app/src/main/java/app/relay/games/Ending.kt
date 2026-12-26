package app.relay.games

import androidx.compose.runtime.compositionLocalOf
import app.relay.core.Room as Table
import kotlinx.serialization.json.JsonObject

// What a finished game is told with: how far everybody came, and a few facts about it. All of it is read from the table the service sent;
// what the table does not say is not said here either.

/** One player at the end; [found] is false for whoever never found the word: no number stands there. [value] is the number under which their ribbon stands, [share] how long the ribbon is: 1 for whoever won. */
class Lane(val seat: Int, val name: String, val value: Int, val words: String, val share: Float, val place: Int, val won: Boolean, val left: Boolean, val found: Boolean = true)

/** [knot]: two people whose score between them is known; their ribbons run into it. */
class Ending(val lanes: List<Lane>, val facts: List<String>, val knot: Boolean = false) {
    /** Nobody is ahead: everybody who shares the first place stands on one level. */
    val even: Boolean get() = lanes.size > 1 && lanes.none { it.won }
    val byPlace: List<Lane> get() = lanes.sortedBy { it.place }
}

/** What the page knows of the end of its game; null while it runs. */
val LocalEnding = compositionLocalOf<Ending?> { null }

/** The number of each player that the end counts up, in the words of its game; [Tale.less] where fewer is better. */
private class Tale(val less: Boolean, val value: (Int) -> Int, val words: (Int) -> String)

private fun one(n: Int, what: String, many: String = what + "s") = if (n == 1) "1 $what" else "$n $many"

private fun taleOf(t: Table, g: JsonObject, r: JsonObject): Tale? {
    val rows = g.objs("players"); val scores = r.ints("scores")
    fun of(i: Int, key: String) = rows.getOrNull(i)?.int(key, 0) ?: 0
    fun score(i: Int) = scores.getOrElse(i) { 0 }
    return when (t.kind) {
        "ludo" -> Tale(false, { of(it, "home") }) { "$it home" }
        "beads" -> { val cols = g.int("cols", 7); val cells = g.ints("cells"); Tale(false, { if (cells.size == cols * g.int("rows", 6)) longest(cells, cols, g.int("rows", 6), it) else 0 }) { "$it in a line" } }
        "carrom" -> Tale(false, ::score) { one(it, "point") }
        "boxes" -> Tale(false, ::score) { hemlinePoints(it) }
        "pairs" -> if (rows.size == 1) Tale(true, { of(it, "tries") }) { if (it == 1) "1 try" else "$it tries" } else Tale(false, ::score) { pairsWords(it) }
        "vannam" -> if (scores.isEmpty()) Tale(true, { of(it, "count") }) { one(it, "card") + " left" } else Tale(true, ::score) { one(it, "point") + " left" }
        "words" -> if (t.fourWords) Tale(false, ::score) { pointsOf(it) } else Tale(true, { of(it, "used") }) { if (it == 1) "1 guess" else "$it guesses" }
        else -> null
    }
}

fun endingOf(t: Table, names: List<String>): Ending? {
    val g = t.game ?: return null
    val r = g.obj("result")?.takeIf { t.status == "done" } ?: return null
    val tale = taleOf(t, g, r) ?: return null
    val rows = g.objs("players"); val n = rows.size.takeIf { it > 0 } ?: return null
    val won = if ("winners" in r) r.ints("winners") else listOf(r.int("winner")).filter { it >= 0 }
    val ranks = r.ints("ranks"); val places = r.ints("places")
    val hush = t.kind == "words" && !t.fourWords
    fun place(i: Int) = places.getOrNull(i) ?: (ranks.indexOf(i) + 1).takeIf { it > 0 } ?: n
    fun missed(i: Int) = hush && rows[i].flag("found").not()
    val values = (0 until n).map { tale.value(it).coerceAtLeast(0) }
    val first = if (won.isNotEmpty()) won else (0 until n).filter { place(it) == 1 }
    val best = first.maxOfOrNull { values[it] } ?: 0; val worst = values.max()
    val shares = (0 until n).map { i ->
        when {
            n == 1 -> if (won.isNotEmpty()) 1f else if (missed(i)) 0.4f else 0.8f
            i in first -> if (won.isEmpty() && first.all { missed(it) || !tale.less && values[it] == 0 }) 0.5f else 1f
            missed(i) -> 0.14f
            tale.less -> 1f - 0.12f - 0.72f * (values[i] - best).coerceAtLeast(0) / (worst - best).coerceAtLeast(1)
            // Whoever left can have had more than the winner; the ribbon of the winner is the longest all the same.
            else -> (values[i].toFloat() / best.coerceAtLeast(1)).coerceIn(0.07f, 0.96f)
        }
    }
    val lanes = (0 until n).map { i -> Lane(i, nameAt(names, i), values[i], if (missed(i)) "not found" else tale.words(values[i]), shares[i], place(i), i in won, rows[i].flag("out"), !missed(i)) }
    // Of two, this person stands on the left, as in the score between them.
    return Ending(if (n == 2 && t.you == 1) lanes.reversed() else lanes, factsOf(t, g, names), n == 2 && t.seats?.size == 2 && tableScores(t, names).singleOrNull()?.second?.let { it.games > 0 } == true)
}

/** So many shots for each person may bring no new coin (cloud/src/games/carrom.ts, QUIET). */
private const val QUIET = 20
/** Two or three honest things about the game that has just been played; what is mine and good comes first. */
internal fun factsOf(t: Table, g: JsonObject, names: List<String>): List<String> {
    val rows = g.objs("players"); val me = t.you.takeIf { it in rows.indices } ?: 0
    fun who(i: Int) = nameAt(names, i)
    fun of(i: Int, key: String) = rows.getOrNull(i)?.int(key, 0) ?: 0
    val out = ArrayList<String>()
    /** "You pocketed 6 coins, Contact 4.", for as many as one can read at a glance. */
    fun each(verb: String, count: (Int) -> Int, thing: (Int) -> String) {
        val others = rows.indices.filter { it != me && count(it) > 0 }.sortedByDescending(count).take(2)
        val all = (listOf(me).filter { count(it) > 0 } + others).ifEmpty { return }
        val sign = if (all.drop(1).any { who(it).lastOrNull()?.isDigit() == true }) ":" else "" // "Computer 4 7" would be a riddle
        out += "${who(all[0])} $verb ${thing(count(all[0]))}" + all.drop(1).joinToString("") { ", ${who(it)}$sign ${count(it)}" } + "."
    }
    when (t.kind) {
        "carrom" -> {
            val queen = rows.indexOfFirst { it.flag("queen") }
            each("pocketed", { rows[it].ints("coins").size }) { one(it, "coin") }
            if (queen >= 0) out += "The queen went to ${within(who(queen))}."
            val left = g.ints("lying").size / 3
            // Won is won with the queen covered and, of two, all nine of one's own; of more, with an empty board. Else the shots were used up, or somebody left.
            val won = queen >= 0 && (rows.size > 2 && left == 0 || rows.size == 2 && rows.any { it.ints("coins").size == 9 })
            if (left > 0 && !won && rows.none { it.flag("out") }) out += "${QUIET * rows.size} shots without a new coin: the points decided."
            else if (left > 0) out += if (left == 1) "One coin stayed on the board." else "$left coins stayed on the board."
        }
        "boxes" -> {
            val edges = g.ints("edges"); val boxes = g.ints("boxes"); val gold = g.ints("gold")
            each("sewed", { s -> edges.count { it == s } }) { one(it, "line") }
            each("closed", { s -> boxes.count { it == s } }) { if (it == 1) "1 patch" else "$it patches" }
            if (gold.isNotEmpty()) each("took", { s -> gold.count { boxes.getOrNull(it) == s } }) { "$it of the ${gold.size} gold patches" }
        }
        "pairs" -> {
            val tries = of(me, "tries"); val found = of(me, "pairs")
            if (found > 0 && tries > 0) out += "${who(me)} found ${pairsWords(found)} in ${if (tries == 1) "1 try" else "$tries tries"}."
            rows.indices.filter { it != me && of(it, "pairs") > 0 && of(it, "tries") > 0 }.maxByOrNull { of(it, "pairs").toFloat() / of(it, "tries") }?.let { out += "${who(it)} found ${pairsWords(of(it, "pairs"))} in ${if (of(it, "tries") == 1) "1 try" else "${of(it, "tries")} tries"}." }
        }
        "beads" -> {
            val cells = g.ints("cells"); val on = cells.count { it >= 0 }
            if (on > 0) out += "${one(on, "bead")} on the threads."
            val cols = g.int("cols", 7); val mine = if (cells.size == cols * g.int("rows", 6)) longest(cells, cols, g.int("rows", 6), me) else 0
            if (mine == 3) out += "${who(me)} had three in a line."
            if (g.flag("twist")) {
                val kept = rows.indices.filter { rows[it].flag("pull") }
                if (kept.size == 2) out += "Nobody pulled a bead."
                if (kept.size == 1) out += "${who(kept[0])} never pulled a bead."
            }
        }
        "ludo" -> {
            each("brought", { of(it, "home") }) { "$it home" }
            // How near the next one was: honest, and it stings a little in a good way.
            val last = 56; val near = rows.getOrNull(me)?.ints("tokens").orEmpty().filter { it in 0 until last }.maxOrNull()
            if (near != null && last - near <= 20) out += "${whose(who(me)).replaceFirstChar { it.uppercase() }} next piece was ${one(last - near, "step")} from home."
            rows.indices.filter { i -> i != me && rows[i].ints("tokens").count { it == last } == 3 }.firstOrNull()?.let { out += "${who(it)} needed one more." }
        }
        "vannam" -> {
            val held = rows.indices.filter { of(it, "count") > 0 }
            if (me in held) out += "${who(me)} had ${one(of(me, "count"), "card")} left."
            held.filter { it != me }.maxByOrNull { of(it, "count") }?.let { out += "${who(it)} had ${one(of(it, "count"), "card")} left." }
        }
        "words" -> if (t.fourWords) {
            each("found", { of(it, "words") }) { if (it == 1) "1 whole word" else "$it whole words" }
            val guesses = g.objs("cloths").flatMap { it.objs("rows") }.filter { it.str("word").isNotEmpty() && it.int("by") in rows.indices }
            guesses.maxByOrNull { it.int("points", 0) }?.takeIf { it.int("points", 0) > 0 }?.let { out += "Best guess: ${it.str("word").uppercase()} by ${within(who(it.int("by")))}, ${pointsOf(it.int("points"))}." }
            val lamps = g.objs("cloths").sumOf { c -> c.objs("rows").count { it.str("word").isEmpty() } }
            if (lamps > 0) out += if (lamps == 1) "The lamp burned once." else "The lamp burned $lamps times."
        } else {
            g.str("answer").takeIf { it.isNotEmpty() }?.let { out += "The word was ${it.uppercase()}." }
            // Whoever gave up reads that it was their own doing, and how far they had come: done, not found, and rows were left.
            val used = of(me, "used")
            if (rows.getOrNull(me)?.let { it.flag("done") && !it.flag("found") } == true && used < g.int("tries", 8)) out += "${who(me)} stopped here" + (if (used > 0) ", after ${one(used, "row")}." else ".")
            val first = rows.getOrNull(me)?.objs("rows").orEmpty().firstOrNull { it.str("word").isNotEmpty() }
            val hit = first?.str("marks").orEmpty().count { it == 'g' }
            if (first != null && hit in 1..4) out += "${whose(who(me)).replaceFirstChar { it.uppercase() }} first word had ${one(hit, "letter")} in place."
        }
    }
    return out.take(3)
}
