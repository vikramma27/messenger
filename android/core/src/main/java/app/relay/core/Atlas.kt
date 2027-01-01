package app.relay.core

import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.tan
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

// ---- time

/**
 * The years of the atlas, and how they lie on the wheel. A year before our era is a number below zero (-1 is 1 BC); there is no year 0.
 * The nearer to today, the more room a year has. [place] and [year] count in steps of the wheel (one dp of its rim).
 */
object AtlasTime {
    const val FIRST = -3000
    /** No card, and nothing that comes from another phone, may lie beyond it. */ const val END = 2100
    private val YEARS = intArrayOf(FIRST, -1000, 0, 1000, 1500, 1800, END)
    private val ROOM = floatArrayOf(0.22f, 0.45f, 0.7f, 1.4f, 2.5f, 5f)

    fun last(today: LocalDate = LocalDate.now()) = today.year.coerceIn(2026, END)

    fun place(year: Float): Float {
        var at = 0f; val y = year.coerceIn(FIRST.toFloat(), END.toFloat())
        for (i in ROOM.indices) { val a = YEARS[i]; val b = YEARS[i + 1]; if (y <= b) return at + (y - a) * ROOM[i]; at += (b - a) * ROOM[i] }
        return at
    }
    fun year(place: Float): Float {
        var left = place.coerceAtLeast(0f)
        for (i in ROOM.indices) { val long = (YEARS[i + 1] - YEARS[i]) * ROOM[i]; if (left <= long) return YEARS[i] + left / ROOM[i]; left -= long }
        return END.toFloat()
    }
    /** A whole year, never 0. */
    fun whole(year: Float): Int { val y = if (year < 0) -(-year + 0.5f).toInt() else (year + 0.5f).toInt(); return if (y == 0) 1 else y.coerceIn(FIRST, END) }
    /** How many years lie between two: from 1 BC to AD 1 is one. */
    fun apart(a: Int, b: Int): Int = abs(line(a) - line(b))
    private fun line(year: Int) = if (year < 0) year + 1 else year
    fun words(year: Int) = if (year < 0) "${-year} BC" else if (year < 1000) "AD $year" else "$year"
    /** The marks on the rim: so many years between two of them, at this place. */
    fun step(year: Float) = if (year < -1000) 100 else if (year < 1000) 50 else if (year < 1500) 20 else if (year < 1800) 10 else 5
}

// ---- the map

/** The map as it is drawn: x is the longitude, y grows to the south and is stretched towards the poles, less than on a sea chart. */
object AtlasMap {
    private const val R = PI.toFloat() / 180
    const val WEST = -180f; const val EAST = 180f
    val NORTH = y(83.5f); val SOUTH = y(-58f)
    fun y(lat: Float): Float = -(1.25f * ln(tan(PI.toFloat() / 4 + 0.4f * lat.coerceIn(-89f, 89f) * R))) / R
    fun lat(y: Float): Float = 2.5f * (atan(exp(-0.8f * y * R)) - PI.toFloat() / 4) / R
}

// ---- cards

class AtlasSource(val name: String, val url: String)

/** One moment of history. [sure]: 0 the year is known, 1 about, 2 debated. [kind], [region]: a letter of [Atlas.KINDS], a key of [Atlas.REGIONS]. */
class AtlasCard(val id: String, val year: Int, val sure: Int, val kind: Char, val region: String, val place: String, val lat: Float, val lon: Float, val title: String, val text: String, val sources: List<AtlasSource>) {
    val x get() = lon
    val y = AtlasMap.y(lat)
    val at = AtlasTime.place(year.toFloat())
    /** The date with as much certainty as there is. */
    val date get() = when (sure) { 0 -> AtlasTime.words(year); 1 -> "about ${AtlasTime.words(year)}"; else -> "perhaps about ${AtlasTime.words(year)}" }
    /** Nobody can be asked for a year that is debated, or that stands in the title. */
    val asks get() = sure < 2 && title.none { it.isDigit() }
    internal val words = plain("$title $place ${Atlas.REGIONS[region]} $text")
    companion object { internal fun plain(s: String) = java.text.Normalizer.normalize(s.lowercase(java.util.Locale.ROOT), java.text.Normalizer.Form.NFD).filter { it.isLetterOrDigit() || it == ' ' } }
}

/** Where a realm lay from [from] to [to], or a way ran. [points]: longitude and [AtlasMap.y] in turns. */
class AtlasShape(val card: String, val name: String, val from: Int, val to: Int, val dye: Int, val points: FloatArray)

/** One halt of a journey: the card that lies there, and what is told at it. */
class AtlasStop(val card: AtlasCard, val told: String)
/** A told way through history, from halt to halt. */
class AtlasJourney(val id: String, val title: String, val about: String, val dye: Int, val stops: List<AtlasStop>)

/** [lives]: the first and the last year of those persons for whom both are known, by the card. */
class Atlas(val cards: List<AtlasCard>, val realms: List<AtlasShape>, val routes: List<AtlasShape>, val journeys: List<AtlasJourney> = emptyList(), val lives: Map<String, IntArray> = emptyMap()) {
    val byId = cards.associateBy { it.id }

    /** What happened elsewhere at about the same time: the nearest of each other region, in the order of the years. */
    fun meanwhile(c: AtlasCard, most: Int = 4): List<AtlasCard> = cards.filter { it.region != c.region && abs(it.at - c.at) <= NEAR }.groupBy { it.region }.map { (_, all) -> all.minBy { abs(it.at - c.at) } }.sortedBy { abs(it.at - c.at) }.take(most).sortedBy { it.year }

    /** Who lived at the same time as this person, those first who shared the most years. */
    fun aliveWith(id: String, most: Int = 6): List<AtlasCard> { val me = lives[id] ?: return emptyList()
        return lives.entries.filter { it.key != id }.mapNotNull { (k, v) -> val both = minOf(me[1], v[1]) - maxOf(me[0], v[0]); byId[k]?.takeIf { both >= 5 }?.let { it to both } }.sortedByDescending { it.second }.take(most).map { it.first } }
    private val asking = cards.filter { it.asks }

    /** The card of this day: every card has its turn before one comes again, and each year of days goes through them in another order. */
    fun ofDay(day: LocalDate): AtlasCard? {
        if (cards.isEmpty()) return null
        val n = day.toEpochDay(); val round = Math.floorDiv(n, cards.size.toLong())
        return cards.shuffled(kotlin.random.Random(round))[Math.floorMod(n, cards.size.toLong()).toInt()]
    }
    /** A card to guess the year of, not one of [had] while there are others. */
    fun toGuess(had: Collection<String>, dice: kotlin.random.Random = kotlin.random.Random): AtlasCard? = (asking.filter { it.id !in had }.ifEmpty { asking }).randomOrNull(dice)

    /** The nearest one before or after [year]; those of the same year follow each other in the order of the list. */
    fun beside(year: Int, now: AtlasCard?, later: Boolean, regions: Set<String> = emptySet()): AtlasCard? {
        val all = if (regions.isEmpty()) cards else cards.filter { it.region in regions }
        val i = if (now != null) all.indexOf(now) else -1
        if (i >= 0 && now!!.year == year) return all.getOrNull(if (later) i + 1 else i - 1)
        return if (later) all.firstOrNull { it.year > year } else all.lastOrNull { it.year < year }
    }

    /** Every word must be found, in the title, the place or the text. What stands in the title or the place comes first. A year finds what is near it. */
    fun search(said: String): List<AtlasCard> {
        val q = said.trim().take(60); if (q.isEmpty()) return emptyList()
        yearIn(q)?.let { y -> return cards.sortedBy { AtlasTime.apart(it.year, y) }.take(12) }
        val words = AtlasCard.plain(q).split(' ').filter { it.isNotEmpty() }; if (words.isEmpty()) return emptyList()
        return cards.mapNotNull { c ->
            if (!words.all { it in c.words }) return@mapNotNull null
            val head = AtlasCard.plain(c.title + " " + c.place); c to words.count { it in head }
        }.sortedByDescending { it.second }.map { it.first }.take(60)
    }

    companion object {
        /** So far apart, in steps of the wheel, two moments still belong to one time. */ private const val NEAR = 30f
        /** E event, P person, I invention, B building, W writing, R realm, T trade and travel. */
        val KINDS = mapOf('E' to "Event", 'P' to "Person", 'I' to "Invention or discovery", 'B' to "Building", 'W' to "Writing and ideas", 'R' to "Realm", 'T' to "Trade and travel")
        /** The places that can be laid side by side. */
        val REGIONS = linkedMapOf("ta" to "Tamil Nadu and the south", "in" to "India and its neighbours", "cn" to "China, Japan, Korea", "se" to "South-East Asia", "me" to "Middle East and Central Asia", "af" to "Africa", "eu" to "Europe", "am" to "The Americas", "oc" to "Pacific and Australia")
        val SHORT = mapOf("ta" to "Tamil Nadu", "in" to "India", "cn" to "East Asia", "se" to "SE Asia", "me" to "Middle East", "af" to "Africa", "eu" to "Europe", "am" to "Americas", "oc" to "Pacific")

        fun yearIn(q: String): Int? {
            val m = Regex("^(ad|ce)?\\s*(\\d{1,4})\\s*(bc|bce|ad|ce)?$", RegexOption.IGNORE_CASE).find(q.trim()) ?: return null
            val n = m.groupValues[2].toInt(); val old = m.groupValues[3].lowercase().startsWith("b")
            return (if (old) -n else n).takeIf { n > 0 && it in AtlasTime.FIRST..AtlasTime.END }
        }

        private val TAMIL = mapOf("7" to "7th-social-science-english-medium-term-1-2025", "7b" to "7th-social-science-english-medium-term-2-2024", "8" to "8th-social-science-english-medium-2025", "9" to "9th-social-science-english-medium-2025",
            "10" to "10th-social-science-english-medium-2025", "11" to "11th-history-english-medium-2025", "12" to "12th-history-english-medium-2025")

        /** A work and where to read it, from the short form in the file: a sign for the work and the page in it, or "name~address". */
        fun source(s: String): AtlasSource {
            val page = s.substringAfter(':')
            return when (s.substringBefore(':')) {
                "wp" -> AtlasSource("Wikipedia", "https://en.wikipedia.org/wiki/" + java.net.URLEncoder.encode(page, "UTF-8"))
                "ow1", "ow2" -> AtlasSource("OpenStax, World History", "https://openstax.org/books/world-history-volume-${s[2]}/pages/$page")
                "ou" -> AtlasSource("OpenStax, U.S. History", "https://openstax.org/books/us-history/pages/$page")
                "tn" -> page.split('.').let { (book, leaf) -> AtlasSource("Tamil Nadu schoolbook, class ${book.trimEnd('b')}", "https://tntextbooks.in/pdf/${TAMIL[book]}.pdf#page=$leaf") }
                "nc" -> page.split('.').let { (part, leaf) -> AtlasSource("NCERT schoolbook", "https://ncert.nic.in/textbook/pdf/$part.pdf#page=$leaf") }
                "ug" -> AtlasSource("World History, University of North Georgia", "https://web.ung.edu/media/university-press/World%20History%20Textbook-082817.pdf#page=$page")
                "br" -> AtlasSource("C. Brooks, Western Civilization, page $page", "https://pressbooks.nscc.ca/worldhistory/")
                "mt" -> AtlasSource("MacTutor, University of St Andrews", "https://mathshistory.st-andrews.ac.uk/Biographies/$page/")
                "nb" -> AtlasSource("The Nobel Prize", "https://www.nobelprize.org/prizes/$page/")
                else -> AtlasSource(s.substringBefore('~'), s.substringAfter('~'))
            }
        }

        /** Halts of a journey, in the order they are told. A halt whose card is not here is left out, and a journey of fewer than three is none. */
        private fun journeys(text: String, byId: Map<String, AtlasCard>): List<AtlasJourney> {
            val out = ArrayList<AtlasJourney>(); var head: List<String>? = null; val stops = ArrayList<AtlasStop>()
            fun close() { head?.takeIf { stops.size >= 3 }?.let { out += AtlasJourney(it[0].drop(1), it[1], it[2], it[3].toInt().coerceIn(0, 7), stops.toList()) }; stops.clear() }
            for (l in text.lineSequence()) { if (l.isEmpty() || l[0] == '#') continue; val p = l.split('|'); if (l[0] == '@') { close(); head = p } else byId[p[0]]?.let { stops += AtlasStop(it, p[1]) } }
            close(); return out
        }

        fun read(cards: String, realms: String, routes: String, journeys: String = "", lives: String = ""): Atlas {
            fun rows(s: String) = s.lineSequence().filter { it.isNotEmpty() && it[0] != '#' }.map { it.split('|') }
            fun points(s: String): FloatArray { val p = s.split(' ', ','); return FloatArray(p.size) { val v = p[it].toFloat(); if (it % 2 == 0) v else AtlasMap.y(v) } }
            val all = rows(cards).map { AtlasCard(it[0], it[1].toInt(), it[2].toInt(), it[3][0], it[4], it[5], it[6].toFloat() + 0f, it[7].toFloat() + 0f, it[8], it[9], listOf(source(it[10]), source(it[11]))) }.sortedBy { it.year }.toList()
            return Atlas(all,
                rows(realms).map { AtlasShape(it[0], it[1], it[2].toInt(), it[3].toInt(), it[4].toInt(), points(it[5])) }.toList(),
                rows(routes).map { AtlasShape(it[0], it[1], it[2].toInt(), it[3].toInt(), 0, points(it[4])) }.toList(),
                journeys(journeys, all.associateBy { it.id }), rows(lives).associate { it[0] to intArrayOf(it[1].toInt(), it[2].toInt()) },
            )
        }
    }
}

// ---- what is sent

/** What stands in the seed of a [WorldCard] of the atlas. As it came from another phone everything is checked, see [of]. */
sealed interface AtlasSeed {
    /** A year, a place, and a card if there is one. */
    data class Moment(val year: Int, val lat: Float, val lon: Float, val card: String?) : AtlasSeed
    /** "In which year?" with the guess of the one who asks, which the other sees only after a guess of their own. */
    data class Question(val card: String, val key: String, val first: Int) : AtlasSeed
    data class Answer(val card: String, val key: String, val first: Int, val second: Int) : AtlasSeed

    fun text(): String = when (this) {
        is Moment -> "m1;$year;${(lat * 10).roundToInt()};${(lon * 10).roundToInt()};${card ?: "-"}"
        is Question -> "q1;$card;$key;$first"
        is Answer -> "a1;$card;$key;$first;$second"
    }

    companion object {
        private val ID = Regex("[a-z0-9-]{1,32}"); private val KEY = Regex("[a-z0-9]{8,16}")
        private fun year(s: String) = s.takeIf { it.length <= 5 }?.toIntOrNull()?.takeIf { it != 0 && it in AtlasTime.FIRST..AtlasTime.END }
        private fun tenth(s: String, most: Int) = s.takeIf { it.length <= 5 }?.toIntOrNull()?.takeIf { it in -most..most }?.let { it / 10f }
        /** Null: nothing that this app could have sent. */
        fun of(s: String): AtlasSeed? {
            if (s.length > 120) return null
            val p = s.split(';')
            return when {
                p[0] == "m1" && p.size == 5 -> Moment(year(p[1]) ?: return null, tenth(p[2], 900) ?: return null, tenth(p[3], 1800) ?: return null, if (p[4] == "-") null else p[4].takeIf(ID::matches) ?: return null)
                p[0] == "q1" && p.size == 4 && ID.matches(p[1]) && KEY.matches(p[2]) -> Question(p[1], p[2], year(p[3]) ?: return null)
                p[0] == "a1" && p.size == 5 && ID.matches(p[1]) && KEY.matches(p[2]) -> Answer(p[1], p[2], year(p[3]) ?: return null, year(p[4]) ?: return null)
                else -> null
            }
        }
        fun key(): String = java.util.UUID.randomUUID().toString().filter { it != '-' }.take(12)
    }
}

/** What this person guessed when somebody asked. It lies in [Kv] under the chat, and goes with it. */
object AtlasGuesses {
    const val KEY = "atlasGuess/"
    private fun name(chat: String, key: String) = "$KEY$chat/$key"
    fun flow(e: Engine, chat: String, key: String): Flow<Int?> = e.dao.kvFlow(name(chat, key)).map { it?.decodeToString()?.toIntOrNull() }.distinctUntilChanged()
    /** The first guess counts. Returns the one that counts. */
    suspend fun keep(e: Engine, chat: String, key: String, year: Int): Int = e.tx { kv(name(chat, key))?.decodeToString()?.toIntOrNull() ?: year.also { put(Kv(name(chat, key), "$year".encodeToByteArray())) } }
    internal fun Tx.leaveAtlas(chat: String) = dropKvStarting("$KEY$chat/")
    internal fun Tx.dropAtlas(m: Message?) { val s = m?.world()?.takeIf { it.kind == WorldCard.ATLAS } ?: return; (AtlasSeed.of(s.seed) as? AtlasSeed.Question)?.let { dropKv(name(m.chat, it.key)) } }
}
