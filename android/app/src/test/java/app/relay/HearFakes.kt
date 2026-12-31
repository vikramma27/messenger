package app.relay

import android.media.MediaDataSource
import app.relay.ai.BOTH
import app.relay.ai.Scribe
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow

/** A pretended recogniser: it has the languages a test gives it, and hears what the test says. */
class FakeScribe : Scribe {
    @Volatile override var can = false
    val here: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    override val coming = MutableStateFlow<Pair<String, Float>?>(null)
    override val turn = MutableStateFlow(0)
    @Volatile var halted = 0
    /** Every recording and every listening: in which language. */
    val asked = java.util.concurrent.CopyOnWriteArrayList<String>()
    @Volatile var open = 0
    @Volatile var fails: String? = null
    /** The words so far; null ends it. */
    val says = Channel<String?>(Channel.UNLIMITED)
    override fun has(code: String) = can && if (code == BOTH) here.containsAll(listOf("ta", "en", "which")) else code in here
    override fun lacks(code: String) = (if (code == BOTH) listOf("ta", "en", "which") else listOf(code)).filter { it !in here }.sumOf { mapOf("ta" to 38_700_000L, "en" to 33_400_000L).getOrDefault(it, 3_900_000L) }
    override fun fetch(code: String, onFault: (Exception) -> Unit) { coming.value = code to 0.4f }
    fun arrive() { val c = coming.value!!.first; here += if (c == BOTH) listOf("ta", "en", "which") else listOf(c); coming.value = null; turn.value++ }
    override fun halt() { halted++; coming.value = null }
    override fun drop(code: String) { here -= code; turn.value++ }
    private suspend fun hears(code: String, heard: suspend (String) -> Unit): String {
        asked += code; fails?.let { throw IllegalStateException(it) }; open++; var last = ""
        try { while (true) { last = says.receive() ?: return last; heard(last) } } finally { open-- }
    }
    override suspend fun write(voice: MediaDataSource, code: String, heard: suspend (String) -> Unit) = hears(code, heard)
    override suspend fun listen(code: String, stops: () -> Boolean, heard: suspend (String) -> Unit): Boolean {
        asked += code; if (fails != null) return false; open++
        try { while (!stops()) { val x = says.tryReceive(); if (x.isSuccess) heard(x.getOrNull() ?: break) else kotlinx.coroutines.delay(20) } } finally { open-- }
        return true
    }
}
