package app.relay.work

import app.relay.core.Engine
import app.relay.core.Kv
import java.time.Instant
import java.time.ZoneId

/**
 * When the app may tell somebody by itself what else it can do. One thing on one day, whatever it is; each thing a second time after three weeks and
 * then never again; nothing in the first half hour with the app. Who offers something asks [mayAsk], and says [asked] when it stands on the screen.
 */
class Offers(private val e: Engine) {
    private fun day(at: Long) = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()

    suspend fun mayAsk(name: String): Boolean = e.tx {
        val now = e.now()
        val begun = kv(BEGUN)?.decodeToString()?.toLongOrNull() ?: now.also { put(Kv(BEGUN, "$it".encodeToByteArray())) }
        if (now - begun < SETTLE) return@tx false
        val all = kvStarting(OFFER).associate { it.k.removePrefix(OFFER) to it.v.decodeToString().split(' ').mapNotNull(String::toLongOrNull) }
        if (all.values.any { o -> o.size == 2 && day(o[1]) == day(now) }) return@tx false
        val o = all[name]?.takeIf { it.size == 2 } ?: return@tx true
        o[0] == 1L && now - o[1] >= AGAIN
    }
    suspend fun asked(name: String) = e.tx { val n = kv(OFFER + name)?.decodeToString()?.substringBefore(' ')?.toLongOrNull() ?: 0; put(Kv(OFFER + name, "${n + 1} ${e.now()}".encodeToByteArray())) }
    /** It was answered for good, with a yes or with Android's no: it is not offered again. */
    suspend fun settled(name: String) = e.tx { val at = kv(OFFER + name)?.decodeToString()?.substringAfter(' ') ?: "0"; put(Kv(OFFER + name, "9 $at".encodeToByteArray())) }
    /** For how long this person has the app, as far as is known here. */
    suspend fun since(): Long = e.tx { kv(BEGUN)?.decodeToString()?.toLongOrNull() ?: e.now() }

    companion object {
        private const val OFFER = "offer/"
        private const val BEGUN = "offers"
        const val SETTLE = 30 * 60_000L
        const val AGAIN = 21 * 86_400_000L
    }
}
