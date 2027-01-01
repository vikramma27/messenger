package app.relay.core

import java.nio.ByteBuffer
import java.util.zip.InflaterInputStream
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * The finds of the atlas: many thousands of small lights from an open collection (Wikidata, CC0), made by scripts/atlas/finds.py. They lie in columns, in the
 * order of their years, because one object for each would cost more than all of them together. They are not checked by us, and the app says so.
 */
class AtlasFinds private constructor(val size: Int, private val years: ShortArray, private val kinds: ByteArray, private val sure: ByteArray, val lat: FloatArray, val lon: FloatArray, private val ends: ShortArray, private val known: ByteArray, private val ids: IntArray, private val words: String, private val starts: IntArray) {
    /** Where each stands on the wheel, and how far down on the map. */
    val at = FloatArray(size) { AtlasTime.place(years[it].toFloat()) }
    val y = FloatArray(size) { AtlasMap.y(lat[it]) }

    private fun line(i: Int) = words.substring(starts[i], if (i + 1 < size) starts[i + 1] - 1 else words.length)
    fun year(i: Int) = years[i].toInt()
    fun kind(i: Int) = kinds[i].toInt().toChar()
    /** In how many languages it has a page: how well it is known. */
    fun known(i: Int) = known[i].toInt() and 0xFF
    fun id(i: Int) = ids[i]
    fun title(i: Int) = line(i).substringBefore('\t')
    fun about(i: Int) = line(i).substringAfter('\t', "")
    /** With as much certainty as the collection has: a year, ten years or a hundred. */
    fun date(i: Int): String {
        val y = year(i); val said = when (sure[i].toInt()) { 0 -> AtlasTime.words(y); 1 -> "about ${AtlasTime.words(y)}"; else -> century(y) }
        return if (ends[i].toInt() != 0) "$said to ${AtlasTime.words(ends[i].toInt())}" else said
    }
    /** Its page to read on. What no other language knows has only its page in the collection. */
    fun page(i: Int) = if (known(i) >= 3) "https://www.wikidata.org/wiki/Special:GoToLinkedPage/enwiki/Q${ids[i]}" else "https://www.wikidata.org/wiki/Q${ids[i]}"

    /** The first one that is not before [place]. */
    fun from(place: Float): Int { var lo = 0; var hi = size; while (lo < hi) { val m = (lo + hi) ushr 1; if (at[m] < place) lo = m + 1 else hi = m }; return lo }
    fun byId(id: Int): Int = ids.indexOf(id)

    /** What lies within [km] of a place, the nearest first. */
    fun near(la: Float, lo: Float, km: Float, most: Int = 200): List<Int> {
        val long = cos(Math.toRadians(la.toDouble())).toFloat(); val far = km / 111.2f
        fun away(i: Int): Float { val a = lat[i] - la; var b = kotlin.math.abs(lon[i] - lo); if (b > 180) b = 360 - b; b *= long; return sqrt(a * a + b * b) }
        return (0 until size).filter { kotlin.math.abs(lat[it] - la) <= far && away(it) <= far }.sortedBy(::away).take(most)
    }
    /** Every word must be found in the name or in what is said of it; the best known come first. */
    fun search(said: String, most: Int = 40): List<Int> {
        val q = said.trim().lowercase().split(' ').filter { it.length > 1 }; if (q.isEmpty() || Atlas.yearIn(said) != null) return emptyList()
        val out = ArrayList<Int>(); for (i in 0 until size) { val l = line(i); if (q.all { l.contains(it, true) }) out += i }
        return out.sortedByDescending { i -> known(i) + if (q.all { title(i).contains(it, true) }) 1_000 else 0 }.take(most)
    }

    companion object {
        /** 1400 is the last year of the 14th century; 601 BC, written for a hundred years, stands for the 6th. */
        internal fun century(y: Int): String { val n = if (y > 0) (y + 99) / 100 else (-y - 1 + 99) / 100; val c = n.coerceAtLeast(1)
            val end = if (c % 100 in 11..13) "th" else when (c % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }; return "$c$end century" + if (y < 0) " BC" else "" }

        fun read(packed: ByteArray): AtlasFinds {
            val head = ByteBuffer.wrap(packed); require(head.int == 0x464E4431) { "atlas_finds" }; val long = head.int; require(long in 4..40_000_000) { "atlas_finds" }
            val body = ByteArray(long); InflaterInputStream(packed.inputStream(8, packed.size - 8)).use { s -> var n = 0; while (n < long) { val k = s.read(body, n, long - n); require(k > 0) { "atlas_finds" }; n += k } }
            val b = ByteBuffer.wrap(body); val n = b.int
            fun shorts() = ShortArray(n) { b.short }
            fun bytes() = ByteArray(n).also { b.get(it) }
            val years = shorts(); val kinds = bytes(); val sure = bytes(); val lat = FloatArray(n) { b.short / 300f }; val lon = FloatArray(n) { b.short / 180f }; val ends = shorts(); val known = bytes(); val ids = IntArray(n) { b.int }
            val words = String(body, b.position(), long - b.position(), Charsets.UTF_8); val starts = IntArray(n); var at = 0
            for (i in 1 until n) { at = words.indexOf('\n', at) + 1; require(at > 0) { "atlas_finds" }; starts[i] = at }
            return AtlasFinds(n, years, kinds, sure, lat, lon, ends, known, ids, words, starts)
        }
    }
}

/** What this person has opened in the atlas, and how far each journey went. It lies in [Kv], only on this phone. */
data class AtlasTrail(val cards: Set<String> = emptySet(), val finds: Set<Int> = emptySet(), val journeys: Map<String, Int> = emptyMap(), val home: String = "") {
    fun text() = listOf(cards.joinToString(","), finds.joinToString(","), journeys.entries.joinToString(",") { "${it.key}:${it.value}" }, home.replace('\n', ' ')).joinToString("\n")
    /** The town chosen for "Near you", or null. */
    val town: City? get() = home.split('|').takeIf { it.size == 3 }?.let { City(it[0], "", it[1].toDoubleOrNull() ?: return null, it[2].toDoubleOrNull() ?: return null, "") }

    companion object {
        const val KEY = "atlasTrail"
        fun of(s: String?): AtlasTrail { val p = s.orEmpty().split('\n'); fun part(i: Int) = p.getOrElse(i) { "" }.split(',').filter { it.isNotEmpty() }
            return AtlasTrail(part(0).toSet(), part(1).mapNotNull { it.toIntOrNull() }.toSet(), part(2).mapNotNull { x -> x.substringAfter(':', "").toIntOrNull()?.let { x.substringBefore(':') to it } }.toMap(), p.getOrElse(3) { "" }) }
        suspend fun read(e: Engine) = of(e.tx { kv(KEY)?.decodeToString() })
        suspend fun keep(e: Engine, t: AtlasTrail) = e.tx { put(Kv(KEY, t.text().encodeToByteArray())) }
    }
}
