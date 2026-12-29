package app.relay.core

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId

/**
 * What the app invites to by itself, so that something new is noticed: each invitation once, and once more three weeks after "Not now", then never.
 * Two of them never come on the same day, and none on the first day with the app; only what has to be asked [When.AT_ONCE] is not held back by that.
 */
class Offers internal constructor(private val e: Engine, private val zone: () -> ZoneId = ZoneId::systemDefault) {
    /** [since]: when the app was first looked at with offers in it. [asked]: when each was shown; [done]: those that need no asking any more. */
    @Serializable data class Kept(val since: Long = 0, val asked: Map<String, List<Long>> = emptyMap(), val done: Set<String> = emptySet()) {
        fun may(name: String, now: Long, zone: ZoneId, whence: When = When.USUAL): Boolean {
            fun day(t: Long) = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
            val mine = asked[name].orEmpty()
            if (name in done || mine.size >= TIMES) return false
            if (whence == When.START || whence == When.AT_ONCE && mine.isEmpty()) return true
            if (since == 0L || now - since < FIRST || asked.values.any { l -> l.any { day(it) == day(now) } }) return false
            return mine.isEmpty() || now - mine.max() >= AGAIN
        }
    }

    /** [USUAL]: one a day, none on the first. [AT_ONCE]: the first time does not wait for that. [START]: a page of the start, also when a phone before this one has asked. */
    enum class When { USUAL, AT_ONCE, START }

    suspend fun mayAsk(name: String, whence: When = When.USUAL): Boolean = e.tx {
        val k = kept()
        if (k.since == 0L) keep(k.copy(since = e.now()))
        k.may(name, e.now(), zone(), whence)
    }
    /** It was shown just now. */
    suspend fun asked(name: String) = e.tx { val k = kept(); keep(k.copy(asked = k.asked + (name to k.asked[name].orEmpty() + e.now()))) }
    /** The person has it already, or said yes: nobody asks again. */
    suspend fun done(name: String) = e.tx { val k = kept(); if (name !in k.done) keep(k.copy(done = k.done + name)) }

    /** When the app was first looked at with offers in it; now, when nobody has asked yet. */
    suspend fun since(): Long = e.tx { kept().since.takeIf { it > 0 } ?: e.now() }

    private fun Tx.kept() = kv(KEY)?.let { runCatching { json.decodeFromString(Kept.serializer(), it.decodeToString()) }.getOrNull() } ?: Kept()
    private fun Tx.keep(k: Kept) = put(Kv(KEY, json.encodeToString(Kept.serializer(), k).encodeToByteArray()))

    companion object {
        const val WALK = "walk"
        const val PLACES = "places"
        const val CALLS = "calls"
        internal const val KEY = "offers"
        const val FIRST = 86_400_000L
        const val AGAIN = 21 * 86_400_000L
        private const val TIMES = 2
    }
}
