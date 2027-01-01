package app.relay.core

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Five questions from the atlas, each worth up to a hundred points. The same number gives the same five, so that two can play them. */
class AtlasFive(val all: List<Ask>) {
    enum class Kind { /** In which year, on the wheel. */ YEAR, /** Where, on the map. */ PLACE, /** Which of two was first. */ FIRST, /** Which of three was at about the same time. */ TOGETHER }
    /** [card]: what is asked about. [choices]: what one chooses from; [right]: the right one of them. */
    class Ask(val kind: Kind, val card: AtlasCard, val choices: List<AtlasCard> = emptyList(), val right: Int = -1)

    companion object {
        private val ORDER = listOf(Kind.FIRST, Kind.PLACE, Kind.YEAR, Kind.TOGETHER, Kind.PLACE)
        /** So far two must lie apart, so that the question is fair. */ private const val FAIR = 24f

        fun of(atlas: Atlas, number: Long): AtlasFive {
            val dice = Random(number); val had = HashSet<String>(); val sure = atlas.cards.filter { it.sure < 2 }; val out = ArrayList<Ask>()
            fun take(from: List<AtlasCard>, fits: (AtlasCard) -> Boolean): AtlasCard? = from.filter { it.id !in had && fits(it) }.randomOrNull(dice)?.also { had += it.id }
            for (k in ORDER) when (k) {
                Kind.YEAR -> atlas.toGuess(had, dice)?.let { had += it.id; out += Ask(k, it) }
                Kind.PLACE -> take(atlas.cards) { it.place.isNotEmpty() && !named(it) }?.let { out += Ask(k, it) }
                Kind.FIRST -> take(sure) { true }?.let { a -> take(sure) { abs(it.at - a.at) in FAIR..110f }?.let { b -> out += Ask(k, a, listOf(a, b), if (a.year < b.year) 0 else 1) } }
                Kind.TOGETHER -> take(sure) { c -> atlas.meanwhile(c).any { it.sure < 2 && it.id !in had && abs(it.at - c.at) < 14f } }?.let { c ->
                    val r = atlas.meanwhile(c).first { it.sure < 2 && it.id !in had && abs(it.at - c.at) < 14f }.also { had += it.id }
                    val no = List(2) { take(sure) { abs(it.at - c.at) > 50f && it.region != c.region } }.filterNotNull(); if (no.size == 2) { val mixed = (no + r).shuffled(dice); out += Ask(k, c, mixed, mixed.indexOf(r)) } }
            }
            return AtlasFive(out)
        }
        /** The title must not give the place away. */
        private fun named(c: AtlasCard): Boolean { val t = AtlasCard.plain(c.title); return AtlasCard.plain(c.place).split(' ').any { it.length > 3 && it in t } }

        fun forYear(c: AtlasCard, year: Int): Int { val off = abs(AtlasTime.place(year.toFloat()) - c.at) - if (c.sure > 0) 2f else 0f; return (100 - off.coerceAtLeast(0f) * 1.25f).roundToInt().coerceIn(0, 100) }
        fun forPlace(c: AtlasCard, lat: Float, lon: Float): Int { val km = km(c.lat, c.lon, lat, lon); return if (km < 150) 100 else (100 - (km - 150) / 28f).roundToInt().coerceIn(0, 100) }
        fun km(a: Float, b: Float, c: Float, d: Float): Float { val r = Math.PI / 180; return (6371 * acos((sin(a * r) * sin(c * r) + cos(a * r) * cos(c * r) * cos((b - d) * r)).coerceIn(-1.0, 1.0))).toFloat() }
        fun praise(points: Int) = when { points >= 430 -> "You have been there yourself."; points >= 330 -> "A well-travelled head."; points >= 220 -> "You know your way through time."; points >= 120 -> "The thread is in your hand."; else -> "Every journey begins somewhere." }
    }
}
