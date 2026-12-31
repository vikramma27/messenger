package app.relay.core

import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A small sign between two people, see [Nears]. An older app leaves it out without a word. */
@Serializable @SerialName("near")
data class NearSign(val what: String, val at: Long, val on: Boolean = true, val target: String = "", val text: String = "", val kind: Int = 0, /** With a patch: how many there are now between the two. */ val n: Int = 0) : Content

/** What one of the two has turned on or said. Times of the one who said it; 0: not. [days]: in which half hours of which day they were here, a bit for each. */
@Serializable
data class NearSide(val greets: Boolean = false, val said: Long = 0, val support: Long = 0, val heard: Long = 0, val days: Map<Long, Long> = emptyMap(), /** The thank-yous of the two may be counted. */ val counts: Boolean = true)

/** A thank-you, sewn on: [kind] is its figure, see [Nears.PATCHES]. */
@Serializable data class Patch(val id: String, val mine: Boolean, val kind: Int, val text: String = "", val at: Long = 0)

/**
 * What stands between this person and one other. [morning] and [night]: when the greetings go out, in minutes of the day, and [sentMorning] and [sentNight] the
 * day of the last one. [promised]: messages to which somebody said "I answer later", by their name.
 */
@Serializable
data class NearBook(
    val mine: NearSide = NearSide(), val theirs: NearSide = NearSide(), val morning: Int = 7 * 60, val night: Int = 22 * 60, val sentMorning: Long = 0, val sentNight: Long = 0,
    val patches: List<Patch> = emptyList(), /** How many there were in all, also those that have left the list. */ val total: Int = 0, val promised: Map<String, Long> = emptyMap(),
    /** At sunrise and at sunset instead; [morning] and [night] count where there is none. */ val sunMorning: Boolean = false, val sunNight: Boolean = false,
    /** One's own words for the two greetings; empty: the usual ones. */ val wordsMorning: String = "", val wordsNight: String = "",
) {
    /** They need support, and since when. It goes by itself after a day. */
    fun needs(side: NearSide, now: Long) = side.support.takeIf { it > 0 && now - it in -Engine.HOUR..Engine.DAY } ?: 0L
    val greeting get() = mine.greets && theirs.greets
    /** Thank-yous of both together, never of one alone. */
    val sewn get() = maxOf(total, patches.size)
    val counting get() = mine.counts && theirs.counts
}

/**
 * The small signs between two people: greetings that go out by themselves when both want them, "I could use some support" without words, "I answer later",
 * thank-you patches, and when a call would suit both. Everything travels as ordinary encrypted messages; nothing of it is known to the service.
 */
class Nears internal constructor(private val e: Engine) {
    private fun ByteArray?.book() = this?.let { runCatching { json.decodeFromString(NearBook.serializer(), it.decodeToString()) }.getOrNull() } ?: NearBook()
    private fun Tx.book(chat: String) = kv(KEY + chat).book()
    private fun Tx.keep(chat: String, b: NearBook) = put(Kv(KEY + chat, json.encodeToString(NearBook.serializer(), b).encodeToByteArray()))
    fun flow(chat: String): Flow<NearBook> = e.dao.kvFlow(KEY + chat).map { it.book() }.distinctUntilChanged()
    /** What stands between this person and everybody, by chat. */
    fun allFlow(): Flow<Map<String, NearBook>> = e.dao.kvStartingFlow(KEY).map { all -> all.associate { it.k.removePrefix(KEY) to it.v.book() } }.distinctUntilChanged()
    suspend fun of(chat: String): NearBook = e.tx { book(chat) }

    private fun Tx.pair(chat: String): Chat {
        val c = chat(chat) ?: with(e.chats) { ensure(chat) }
        check(c.kind == ChatKind.DIRECT) { "two_people" }
        check(!c.left && contact(chat)?.bond == Bond.FRIEND) { "not_connected" }
        return c
    }
    private fun Tx.tell(c: Chat, s: NearSign) = with(e.chats) { say(c, s) }
    /** Always later than the word before, also when the clock was set back. */
    private fun later(b: NearSide) = maxOf(e.now(), b.said + 1)

    // ---- greetings

    /** Greetings go out only while both have this on. */
    suspend fun greet(chat: String, on: Boolean) = e.tx {
        val c = pair(chat); val b = book(chat); val t = later(b.mine)
        if (on) put(Kv(SENDS + chat, byteArrayOf(1))) else dropKv(SENDS + chat) // of two phones of one person only this one sends
        keep(chat, b.copy(mine = b.mine.copy(greets = on, said = t))); tell(c, NearSign(GREETS, t, on))
        after { e.emit(Event.Planned) }
    }
    suspend fun hours(chat: String, morning: Int, night: Int) = e.tx {
        require(morning in DAWN until NOON && night in DUSK until 1440) { "times" }
        keep(chat, book(chat).copy(morning = morning, night = night)); after { e.emit(Event.Planned) }
    }

    /** At sunrise, or at sunset, instead of at a time of the clock. It needs a [place]. */
    suspend fun sun(chat: String, morning: Boolean, on: Boolean) = e.tx {
        check(!on || kv(SUN).place() != null) { "place" }
        keep(chat, book(chat).let { if (morning) it.copy(sunMorning = on) else it.copy(sunNight = on) }); after { e.emit(Event.Planned) }
    }
    private fun ByteArray?.place() = this?.let { runCatching { json.decodeFromString(SunPlace.serializer(), it.decodeToString()) }.getOrNull() }?.takeIf { it.sound }
    fun placeFlow(): Flow<SunPlace?> = e.dao.kvFlow(SUN).map { it.place() }.distinctUntilChanged()
    suspend fun place(): SunPlace? = e.tx { kv(SUN).place() }
    /** For which place the sun counts, for all chats. A few kilometres more or less change nothing. */
    suspend fun place(p: SunPlace) = e.tx {
        require(p.sound) { "place" }; val x = p.coarse(); if (kv(SUN).place() == x) return@tx
        put(Kv(SUN, json.encodeToString(SunPlace.serializer(), x).encodeToByteArray())); after { e.emit(Event.Planned) }
    }

    suspend fun words(chat: String, morning: String, night: String) = e.tx { keep(chat, book(chat).copy(wordsMorning = morning.trim().take(TEXT), wordsNight = night.trim().take(TEXT))) }

    private fun Tx.books(): List<Pair<String, NearBook>> = kvStarting(KEY).map { it.k.removePrefix(KEY) to it.v.book() }.filter { (c, b) -> b.greeting && kv(SENDS + c) != null && contact(c)?.bond == Bond.FRIEND && chat(c)?.left == false }

    /** When the next greeting goes out, on the clock of this phone. Null: none does. */
    suspend fun next(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long? = e.tx {
        val p = kv(SUN).place(); books().flatMap { (_, b) -> listOf(true, false).map { m -> upcoming(b, m, now, zone, p) } }.minOrNull()
    }
    private fun upcoming(b: NearBook, morning: Boolean, now: Long, zone: ZoneId, p: SunPlace?): Long {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toEpochDay(); val sent = if (morning) b.sentMorning else b.sentNight
        val at = instant(today, minute(b, morning, today, zone, p), zone)
        return if (sent < today && now < at + LATE) at else instant(today + 1, minute(b, morning, today + 1, zone, p), zone)
    }
    private fun instant(day: Long, minute: Int, zone: ZoneId) = Nudges.instant(Nudges.slot(day, minute), zone)

    /** Sends what is due. Who has already written this morning or this evening has said it themselves; what is more than an hour late is left out. */
    suspend fun due(now: Long, zone: ZoneId = ZoneId.systemDefault(), words: (morning: Boolean) -> String) {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toEpochDay()
        val p = place()
        for ((chat, morning) in e.tx { books().flatMap { (c, b) -> listOf(true, false).filter { m -> val at = instant(today, minute(b, m, today, zone, p), zone); (if (m) b.sentMorning else b.sentNight) < today && now in at until at + LATE }.map { c to it } } }) {
            val since = instant(today, if (morning) DAWN else minOf(DUSK, maxOf(0, minute(of(chat), false, today, zone, p) - 120)), zone) // in winter the evening begins before six
            // First written down, then sent: a phone that goes out in between says it not at all instead of twice.
            val go = e.tx {
                val b = book(chat); keep(chat, if (morning) b.copy(sentMorning = today) else b.copy(sentNight = today))
                wroteSince(chat, since + e.now() - System.currentTimeMillis()) == 0
            }
            if (!go) continue
            val b = of(chat); val promised = b.promised
            runCatching { e.chats.send(chat, (if (morning) b.wordsMorning else b.wordsNight).ifEmpty { words(morning) }, memory = Memory(GREETING, if (morning) MORNING else NIGHT)) }.onSuccess { e.tx { keep(chat, book(chat).copy(promised = promised)) } } // a greeting is no answer
        }
    }

    // ---- support

    /** "I could use some support": one touch, no words. The other one sees it glow until it is taken back, or for a day. */
    suspend fun support(chat: String, on: Boolean) = e.tx {
        val c = pair(chat); val b = book(chat); val t = later(b.mine)
        keep(chat, b.copy(mine = b.mine.copy(support = if (on) t else 0, said = t), theirs = b.theirs.copy(heard = 0))); refresh(chat); tell(c, NearSign(SUPPORT, t, on))
    }
    /** "I am here": the answer to it. */
    suspend fun here(chat: String) = e.tx {
        val c = pair(chat); val b = book(chat); if (b.theirs.support == 0L) return@tx
        val t = later(b.mine); keep(chat, b.copy(mine = b.mine.copy(heard = b.theirs.support, said = t))); tell(c, NearSign(HERE, t, target = "${b.theirs.support}"))
    }

    // ---- "I answer later"

    suspend fun promise(m: Message, on: Boolean) = e.tx {
        val x = message(m.guid)?.takeIf { !it.mine && !it.deleted && it.kind != MessageKind.NOTICE } ?: return@tx
        val c = pair(x.chat); val b = book(x.chat); val t = later(b.mine)
        keep(x.chat, b.copy(mine = b.mine.copy(said = t), promised = if (on) (b.promised + (x.guid to t)).newest() else b.promised - x.guid)); tell(c, NearSign(LATER, t, on, x.guid))
    }
    private fun Map<String, Long>.newest() = if (size <= PROMISES) this else entries.sortedByDescending { it.value }.take(PROMISES).associate { it.toPair() }
    /** Somebody wrote: what they had put off is answered. [me]: this person did. */
    internal fun Tx.spoke(chat: String, me: Boolean) {
        val b = book(chat).takeIf { it.promised.isNotEmpty() } ?: return
        val left = b.promised.filterKeys { g -> message(g)?.mine == me } // they promise about messages that are not their own
        if (left.size != b.promised.size) keep(chat, b.copy(promised = left))
    }

    // ---- thank-you patches

    suspend fun thank(chat: String, kind: Int, text: String) = e.tx {
        require(kind in PATCHES) { "patch" }
        val c = pair(chat); val b = book(chat); check(b.patches.count { it.mine && e.now() - it.at < Engine.DAY } < A_DAY) { "patches_a_day" }
        val p = Patch(newId(), true, kind, text.trim().take(TEXT), later(b.mine))
        val n = (b.sewn + 1).coerceAtMost(MOST)
        keep(chat, b.copy(mine = b.mine.copy(said = p.at), patches = (b.patches + p).takeLast(MANY), total = n)); tell(c, NearSign(PATCH, p.at, target = p.id, text = p.text, kind = kind, n = n))
    }
    /** Whether the two see how many there are. One no is enough for both. */
    suspend fun count(chat: String, on: Boolean) = e.tx {
        val c = pair(chat); val b = book(chat); val t = later(b.mine); keep(chat, b.copy(mine = b.mine.copy(counts = on, said = t))); tell(c, NearSign(COUNT, t, on))
    }

    // ---- a time that suits both

    /** Both have the app open, or both were in a call: this half hour is one of theirs. Kept on this phone alone. */
    internal fun Tx.together(chat: String, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault(), both: Boolean = true) {
        val z = Instant.ofEpochMilli(now).atZone(zone); val day = z.toLocalDate().toEpochDay(); val bit = 1L shl (z.hour * 2 + z.minute / 30)
        val b = book(chat); fun NearSide.with() = if (days[day]?.and(bit) == bit) this else copy(days = (days + (day to ((days[day] ?: 0L) or bit))).filterKeys { it > day - WINDOW && it <= day })
        val x = b.copy(theirs = b.theirs.with(), mine = if (both) b.mine.with() else b.mine)
        if (x != b) keep(chat, x)
    }

    /** A call they had: every half hour it touched. Times of the service's clock. */
    internal fun Tx.talked(chat: String, from: Long, to: Long) {
        val off = e.now() - System.currentTimeMillis(); val end = to.coerceIn(from, from + Engine.DAY)
        var t = from; while (t < end) { together(chat, t - off); t += 1_800_000 }
        together(chat, end - off)
    }

    /** What the other one's phone says, or my own other phone ([mine]). */
    internal fun Tx.came(chat: String, mine: Boolean, s: NearSign) {
        val c = chat(chat) ?: return
        if (c.kind != ChatKind.DIRECT || contact(chat)?.bond != Bond.FRIEND) return
        val b = book(chat); val side = if (mine) b.mine else b.theirs; val at = s.at.coerceAtMost(e.now() + Engine.HOUR)
        fun with(x: NearSide) = if (mine) b.copy(mine = x) else b.copy(theirs = x)
        when (s.what) {
            GREETS -> if (at > side.said) { if (mine) dropKv(SENDS + chat); keep(chat, with(side.copy(greets = s.on, said = at))); after { e.emit(Event.Planned) } }
            COUNT -> if (at > side.said) keep(chat, with(side.copy(counts = s.on, said = at)))
            SUPPORT -> if (at > side.said) {
                val y = with(side.copy(support = if (s.on) at else 0, said = at)); keep(chat, if (mine) y.copy(theirs = y.theirs.copy(heard = 0)) else y.copy(mine = y.mine.copy(heard = 0))); refresh(chat)
                if (!mine) after { e.emit(Event.Support(chat, s.on)) }
            }
            HERE -> {
                val asked = (if (mine) b.theirs else b.mine).support
                if (asked > 0 && s.target == "$asked") { keep(chat, with(side.copy(heard = asked, said = maxOf(side.said, at)))); refresh(chat); if (!mine) after { e.emit(Event.Here(chat)) } }
            }
            LATER -> message(s.target)?.takeIf { it.chat == chat && it.mine != mine && !it.deleted }?.let { m ->
                val was = b.promised[m.guid] ?: 0
                if (at > was) keep(chat, b.copy(promised = if (s.on) (b.promised + (m.guid to at)).newest() else b.promised - m.guid))
            }
            PATCH -> if (s.kind in PATCHES && Inbox.OWN_FORM.matches(s.target) && b.patches.none { it.id == s.target } && b.patches.count { it.mine == mine && at - it.at in 0 until Engine.DAY } < A_DAY) {
                val p = Patch(s.target, mine, s.kind, s.text.take(TEXT), at); keep(chat, b.copy(patches = (b.patches + p).sortedBy { it.at }.takeLast(MANY), total = maxOf(b.sewn + 1, s.n).coerceAtMost(MOST))); refresh(chat) // whoever deleted the chat once takes over the number of the other one
                if (!mine) after { e.emit(Event.Patched(chat, p)) }
            }
        }
    }
    internal fun Tx.leave(chat: String) { dropKv(KEY + chat); dropKv(SENDS + chat) }

    companion object {
        /** For which place the sun is worked out. */
        const val SUN = "sunPlace"
        /** At which minute of [day] a greeting goes out: with the sun where that is chosen and it rises or sets there, else by the clock. */
        fun minute(b: NearBook, morning: Boolean, day: Long, zone: ZoneId, p: SunPlace?): Int = (if ((if (morning) b.sunMorning else b.sunNight) && p != null) Sun.minute(morning, day, zone, p) else null) ?: if (morning) b.morning else b.night
        const val KEY = "near/"; const val SENDS = "greets/"
        const val GREETS = "greets"; const val SUPPORT = "support"; const val HERE = "here"; const val LATER = "later"; const val PATCH = "patch"; const val COUNT = "count"
        const val GREETING = "greeting"; const val MORNING = "morning"; const val NIGHT = "night"
        const val DAWN = 4 * 60; const val NOON = 12 * 60; const val DUSK = 18 * 60
        const val TEXT = 80; const val A_DAY = 10; const val MANY = 200; const val MOST = 99_999; const val PROMISES = 40; const val WINDOW = 14L
        val PATCHES = 0..5
        private const val LATE = Engine.HOUR

        /** The half hour of the day (0 to 47) in which both were here most often, or null while that is not known well enough: on four days of the last fourteen at least. */
        fun suits(b: NearBook, today: Long): Int? {
            val days = (today - WINDOW + 1..today); val n = IntArray(48)
            for (d in days) { val x = (b.mine.days[d] ?: 0L) and (b.theirs.days[d] ?: 0L); for (h in 0 until 48) if (x shr h and 1L == 1L) n[h]++ }
            // Half an hour earlier or later counts a little: people are not clocks.
            return (0 until 48).filter { n[it] >= 4 }.maxByOrNull { n[it] * 4 + n[(it + 47) % 48] + n[(it + 1) % 48] }
        }

        /** How alike two questions are, from 0 to 1: the words they share, without the small ones that stand in every question. */
        fun alike(a: String, b: String): Float { val x = words(a); val y = words(b); return if (x.size < 2 || y.size < 2) 0f else x.intersect(y).size.toFloat() / x.union(y).size }
        internal fun words(t: String) = t.lowercase().split(Regex("[^\\p{L}\\p{M}\\p{N}]+")).filter { it.length > 1 && it !in SMALL }.toSet()
        fun asks(t: String) = t.trimEnd().endsWith('?') || t.trim().lowercase().substringBefore(' ') in ASKING
        private val ASKING = setOf("what", "when", "where", "who", "why", "how", "which", "did", "do", "does", "can", "could", "will", "would", "is", "are", "have", "enna", "eppo", "enga", "yaaru", "yen", "epdi", "என்ன", "எப்போ", "எப்போது", "எங்கே", "எங்க", "யார்", "ஏன்", "எப்படி")
        private val SMALL = setOf("the", "a", "an", "is", "are", "am", "was", "were", "be", "to", "of", "in", "on", "at", "for", "it", "this", "that", "you", "your", "me", "my", "we", "do", "did", "does", "can", "could", "will", "would", "have", "has", "had", "and", "or", "so", "please", "what", "when", "where", "who", "why", "how", "which")
    }

    /** Whether this person asked much the same in this chat before: their own newest question like it, and not one of the last minutes. */
    suspend fun asked(chat: String, text: String): Message? {
        if (text.length !in 8..300 || !asks(text)) return null
        val w = words(text).takeIf { it.size >= 2 } ?: return null
        return e.chats.searchAny(w, chat).map { it.message }.filter { it.mine && !it.deleted && it.kind == MessageKind.TEXT && asks(it.body) && e.now() - it.at > 10 * 60_000 && alike(it.body, text) >= 0.6f }.maxByOrNull { it.at }
    }
}
