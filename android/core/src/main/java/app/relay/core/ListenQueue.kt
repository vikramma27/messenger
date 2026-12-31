package app.relay.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One song of a listening room, with two things that can change: whether it is in the queue ([on], said by [by] at [at]), and its place in the order
 * ([pos], said by [mover] at [moved]). Of each the later word counts, and in the same millisecond the name decides. So both phones come to the same queue,
 * in whatever order, how often and how late the changes arrive. A song that was taken out stays here as such: otherwise an old message would bring it back.
 */
@Serializable
data class ListenEntry(
    @SerialName("g") val guid: String, @SerialName("n") val n: Int = 0, @SerialName("m") val millis: Long = 0,
    @SerialName("b") val by: String = "", @SerialName("a") val at: Long = 0, @SerialName("o") val on: Boolean = true,
    @SerialName("p") val pos: Long = 0, @SerialName("t") val moved: Long = 0, @SerialName("w") val mover: String = "",
) {
    val key get() = "$guid#$n"
    /** The account that added it, or took it out. */
    val who get() = by.substringBefore('/')
    val track get() = ListenTrack(guid, n, millis, at)
    fun with(x: ListenEntry): ListenEntry {
        val there = if (x.at > at || x.at == at && (x.by > by || x.by == by && !x.on)) x else this
        val place = if (x.moved > moved || x.moved == moved && (x.mover > mover || x.mover == mover && x.pos > pos)) x else this
        return copy(millis = if (millis == 0L) x.millis else if (x.millis == 0L) millis else minOf(millis, x.millis), by = there.by, at = there.at, on = there.on, pos = place.pos, moved = place.moved, mover = place.mover)
    }
}

/** The queue as calculations: the same input gives the same on every phone. */
object ListenQueue {
    /** So many songs wait at most, and so many are known with those that were taken out. */
    const val MANY = 50
    const val ALL = 200
    private const val GAP = 1L shl 32
    internal const val FAR = 1L shl 60
    private val ORDER = compareBy<ListenEntry>({ it.pos }, { it.key })

    fun merged(a: List<ListenEntry>, b: List<ListenEntry>): List<ListenEntry> {
        val all = LinkedHashMap<String, ListenEntry>(); a.forEach { all[it.key] = it }
        for (x in b) { val was = all[x.key]; if (was != null) all[x.key] = was.with(x) else if (all.size < ALL) all[x.key] = x }
        return all.values.sortedWith(ORDER)
    }
    fun live(all: List<ListenEntry>) = all.filter { it.on }.sortedWith(ORDER)
    /** Behind everything, or behind [key]. */
    fun place(all: List<ListenEntry>, after: String? = null): Long? {
        val live = live(all); val i = if (after == null) live.size - 1 else all.find { it.key == after }?.let { x -> live.indexOfLast { ORDER.compare(it, x) <= 0 } } ?: (live.size - 1)
        val low = all.find { it.key == after }?.pos ?: live.getOrNull(i)?.pos ?: 0L; val high = live.getOrNull(i + 1)?.pos ?: return low + GAP
        return if (high - low < 2) null else low + (high - low) / 2
    }
    /** The songs whose place has to change so that [order] is the order. */
    fun ordered(all: List<ListenEntry>, order: List<String>, at: Long, by: String): List<ListenEntry> {
        val of = all.associateBy { it.key }; return order.mapIndexedNotNull { i, k -> of[k]?.let { val p = (i + 1) * GAP; if (it.pos == p) null else it.copy(pos = p, moved = at, mover = by) } }
    }
    /** Puts the song to place [to] of the queue; mostly only that one changes. */
    fun moved(all: List<ListenEntry>, key: String, to: Int, at: Long, by: String): List<ListenEntry> {
        val live = live(all); val x = live.find { it.key == key } ?: return emptyList(); val rest = live - x; val i = to.coerceIn(0, rest.size)
        if (live.indexOf(x) == i) return emptyList()
        val low = rest.getOrNull(i - 1)?.pos; val high = rest.getOrNull(i)?.pos
        val p = when { low == null && high == null -> return emptyList(); low == null -> high!! - GAP; high == null -> low + GAP; high - low >= 2 -> low + (high - low) / 2; else -> null }
        return if (p != null && p > -FAR && p < FAR) listOf(x.copy(pos = p, moved = at, mover = by)) else ordered(all, rest.map { it.key }.toMutableList().apply { add(i, key) }, at, by)
    }
    /** What comes after a song, also after one that was taken out while it played. [round]: after the last one comes the first. */
    fun after(all: List<ListenEntry>, key: String, round: Boolean = false): ListenEntry? {
        val live = live(all); val x = all.find { it.key == key } ?: return null
        return live.firstOrNull { ORDER.compare(it, x) > 0 } ?: if (round) live.firstOrNull() else null
    }
    fun before(all: List<ListenEntry>, key: String): ListenEntry? { val x = all.find { it.key == key } ?: return null; return live(all).lastOrNull { ORDER.compare(it, x) < 0 } }

    /** Where the music has gone by [now] without anybody pressing: from song to song, round again if it is to repeat, and at the end it rests. Then [ListenState.since] is when it ended. */
    fun settled(s: ListenState, all: List<ListenEntry>, now: Long): ListenState {
        var x = s
        while (x.playing) {
            val long = all.find { it.key == x.track }?.millis?.takeIf { it > 0 } ?: return x
            val end = x.since + (long - x.place).coerceAtLeast(0); if (now < end) return x
            val next = if (x.loop == ListenLoop.ONE) x.track else after(all, x.track, x.loop == ListenLoop.ALL)?.key
            x = if (next == null) x.copy(playing = false, place = long, since = end) else x.copy(track = next, place = 0, since = end + Listens.BREATH)
        }
        return x
    }

    /** A short mark of the queue and of the last press: two phones with the same one have the same. */
    fun mark(all: List<ListenEntry>, s: ListenState): String {
        var h = -3750763034362895579L
        fun add(x: String) { for (c in x) { h = (h xor c.code.toLong()) * 1099511628211L }; h = (h xor 31L) * 1099511628211L }
        for (x in all.sortedBy { it.key }) { add(x.key); add("${x.millis}/${x.at}/${x.on}/${x.pos}/${x.moved}"); add(x.by); add(x.mover) }
        add("${s.track}/${s.at}/${s.step}"); add(s.by); return h.toULong().toString(36)
    }
}

object ListenLoop { const val NONE = 0; const val ALL = 1; const val ONE = 2 }

/** The queue of the room before this one, to go on with: the songs, and where it was. */
@Serializable data class ListenPast(val all: List<ListenEntry> = emptyList(), val track: String = "", val place: Long = 0, val loop: Int = ListenLoop.NONE, val at: Long = 0)

/** A sign ([kind] is one of [KINDS]) or a few words at one moment of a song. It flies over the picture on both phones and is kept nowhere. */
@Serializable data class ListenCry(val kind: Int = 0, val text: String = "", val track: String = "", val place: Long = 0) {
    /** As another phone sent it: only what this app could have sent. */
    fun safe(): ListenCry? { val t = tidy(text); return if (track.length > 80 || place !in 0..Engine.DAY || t.length > LONG || t.isEmpty() && kind !in 1..KINDS) null else copy(kind = if (t.isEmpty()) kind else 0, text = t) }
    companion object {
        /** Heart, spark, wave, laugh, tear, applause. */ const val KINDS = 6
        const val LONG = 40
        private val GAPS = Regex("[\\s\\p{Cc}\\u202A-\\u202E\\u2066-\\u2069\\u200E\\u200F]+")
        fun tidy(x: String) = x.take(400).replace(GAPS, " ").trim()
    }
}
/** What flies now. [mine]: it was sent from here. [id]: one more with every sign. */
class ListenFlight(val id: Long, val chat: String, val mine: Boolean, val cry: ListenCry)

/** Lets [many] through within [millis], and no more. */
class Dam(private val many: Int, private val millis: Long) {
    private val last = ArrayDeque<Long>()
    @Synchronized fun lets(now: Long): Boolean {
        while (last.isNotEmpty() && (now - last.first() >= millis || now < last.first())) last.removeFirst()
        return (last.size < many).also { if (it) last.addLast(now) }
    }
}
