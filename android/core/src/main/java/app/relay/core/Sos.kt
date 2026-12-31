package app.relay.core

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

/** What this person has prepared for an emergency. [live]: for how many minutes the place goes on being sent, 0: once. [volume]: volume down, held, is a way in. */
@Serializable
data class SosSetup(val people: List<String> = emptyList(), val words: String = "", val place: Boolean = true, val live: Int = 60, val volume: Boolean = true)

/**
 * One SOS of this person, from the press to "I am safe". [at]: when it was pressed, [due]: when it goes out, both by the common clock. [sent] and [places]: the
 * message in each chat. [lost]: who could not get it any more. [elsewhere]: another phone of this person sent it.
 */
@Serializable
data class SosRun(
    val id: String, val test: Boolean, val at: Long, val due: Long, val people: List<String> = emptyList(), val words: String = "", val place: Boolean = false, val live: Int = 0,
    val step: Int = COUNTS, val sent: Map<String, String> = emptyMap(), val lost: List<String> = emptyList(), val places: Map<String, String> = emptyMap(), val accuracy: Float = 0f, val elsewhere: Boolean = false,
) {
    val counts get() = step == COUNTS
    val out get() = step == SENT
    companion object { const val COUNTS = 0; const val SENT = 1; const val OVER = 2 }
}

/** The newest SOS of somebody else. [at]: when they pressed, [came]: when the service had it, [safe]: when they said that they are safe. [looked]: its page or its chat was open. */
@Serializable
data class SosHeard(val id: String, val test: Boolean, val at: Long, val guid: String = "", val words: String = "", val came: Long = 0, val safe: Long = 0, val looked: Boolean = false)

/** What makes a message one of an SOS. It stands where a list would, see [Memory]: an older app shows the words alone. */
data class SosMark(val kind: String, val at: Long, val id: String) {
    fun memory() = Memory(Soses.LIST, "$kind-${at.toString(36)}-$id")
    companion object {
        const val HELP = "help"; const val TEST = "test"; const val SAFE = "safe"
        private val FORM = Regex("(help|test|safe)-([0-9a-z]{1,10})-([A-Za-z0-9_-]{22})")
        fun of(m: Memory?): SosMark? = m?.takeIf { it.list == Soses.LIST }?.let { FORM.matchEntire(it.item) }?.destructured?.let { (k, t, id) -> SosMark(k, t.toLongOrNull(36) ?: return null, id) }
    }
}
fun Memory.sos(): SosMark? = SosMark.of(this)

/**
 * A silent call for help to a few people chosen beforehand. It goes out as an ordinary message, so it waits for a network, is sent again and is copied to
 * this person's other phones like any other. What rings, and where the phone is, is the app's part.
 */
class Soses internal constructor(private val e: Engine) {
    private fun ByteArray?.setup() = this?.let { runCatching { json.decodeFromString(SosSetup.serializer(), it.decodeToString()) }.getOrNull() } ?: SosSetup()
    private fun ByteArray?.run() = this?.let { runCatching { json.decodeFromString(SosRun.serializer(), it.decodeToString()) }.getOrNull() }
    private fun ByteArray?.heard() = this?.let { runCatching { json.decodeFromString(SosHeard.serializer(), it.decodeToString()) }.getOrNull() }
    private fun Tx.keep(r: SosRun) = put(Kv(RUN, json.encodeToString(SosRun.serializer(), r).encodeToByteArray()))
    private fun Tx.keep(chat: String, h: SosHeard) = put(Kv(FROM + chat, json.encodeToString(SosHeard.serializer(), h).encodeToByteArray()))
    /** Whether this person can still write to them. */
    private fun Tx.reachable(who: String) = contact(who)?.bond == Bond.FRIEND && chat(who)?.left != true

    fun setupFlow(): Flow<SosSetup> = e.dao.kvFlow(SETUP).map { it.setup() }.distinctUntilChanged()
    fun runFlow(): Flow<SosRun?> = e.dao.kvFlow(RUN).map { it.run() }.distinctUntilChanged()
    fun heardFlow(chat: String): Flow<SosHeard?> = e.dao.kvFlow(FROM + chat).map { it.heard() }.distinctUntilChanged()
    fun mutedFlow(): Flow<Set<String>> = e.dao.kvStartingFlow(MUTED).map { all -> all.map { it.k.removePrefix(MUTED) }.toSet() }.distinctUntilChanged()
    suspend fun setup(): SosSetup = e.tx { kv(SETUP).setup() }
    suspend fun run(): SosRun? = e.tx { kv(RUN).run() }
    suspend fun heard(chat: String): SosHeard? = e.tx { kv(FROM + chat).heard() }
    suspend fun everyHeard(): Map<String, SosHeard> = e.tx { kvStarting(FROM).mapNotNull { x -> x.v.heard()?.let { x.k.removePrefix(FROM) to it } }.toMap() }
    suspend fun muted(chat: String): Boolean = e.tx { kv(MUTED + chat) != null }

    suspend fun prepare(change: (SosSetup) -> SosSetup) = e.tx {
        val n = change(kv(SETUP).setup())
        val x = n.copy(people = n.people.distinct().take(MOST), words = n.words.trim().take(TEXT), live = n.live.coerceIn(0, LONGEST))
        put(Kv(SETUP, json.encodeToString(SosSetup.serializer(), x).encodeToByteArray()))
    }

    /** An SOS of this person rings here no more; it stays a message like any other. */
    suspend fun mute(chat: String, on: Boolean) = e.tx { if (on) put(Kv(MUTED + chat, byteArrayOf(1))) else dropKv(MUTED + chat) }

    // ---- sending

    /**
     * Pressed. Pressed again while it counts, or shortly after it went out, nothing new begins: somebody in fear presses more than once. A real one takes the place
     * of a test at any moment, never the other way round. [low]: the battery is nearly empty. Says what runs now, and whether it began with this press.
     */
    suspend fun press(test: Boolean, low: Boolean = false): Pair<SosRun, Boolean> = e.tx {
        val t = e.now(); val was = kv(RUN).run()?.takeIf { it.step != SosRun.OVER }
        if (was != null && (was.test == test || !was.test)) {
            if (was.counts && t < was.due + Engine.DAY) return@tx was to false
            if (was.out && !was.elsewhere && (test && !was.test || !test && t - was.at < AGAIN)) return@tx was to false
        }
        val s = kv(SETUP).setup(); check(s.people.any { reachable(it) }) { "sos_nobody" }
        val r = SosRun(newId(), test, t, t + WAIT, s.people, s.words, s.place, if (test) 0 else if (low) minOf(s.live, LOW) else s.live)
        keep(r); r to true
    }

    /** Taken back before it went out. False: too late, it is on its way. */
    suspend fun takeBack(): Boolean = e.tx { val r = kv(RUN).run(); (r?.counts == true).also { if (it) dropKv(RUN) } }

    /**
     * Sends what is due, all in one step: a phone that goes out in the middle has either sent it to everybody or does it after its start. An SOS of more
     * than a day ago is not sent any more. Null: nothing was due.
     */
    suspend fun due(words: (SosRun) -> String): SosRun? = e.tx {
        val r = kv(RUN).run()?.takeIf { it.counts && e.now() >= it.due } ?: return@tx null
        if (e.now() > r.due + Engine.DAY) return@tx r.copy(step = SosRun.OVER).also { keep(it) }
        val (there, gone) = r.people.partition { reachable(it) }
        val memory = SosMark(if (r.test) SosMark.TEST else SosMark.HELP, r.at, r.id).memory(); val text = words(r)
        r.copy(step = SosRun.SENT, sent = there.associateWith { with(e.chats) { write(it, text, memory) } }, lost = gone).also { keep(it) }
    }

    /** The place, once it is known: into every chat that got the SOS. Null: not wanted, not now, or there already. */
    suspend fun place(p: Place): SosRun? = e.tx {
        val r = kv(RUN).run()?.takeIf { it.out && !it.elsewhere && it.place && it.places.isEmpty() } ?: return@tx null
        val to = r.sent.keys.filter { reachable(it) }.ifEmpty { return@tx null }
        r.copy(places = to.associateWith { with(e.chats) { place(it, p) } }, accuracy = p.accuracy).also { keep(it) }
    }

    /** The first position was a rough one, and now it is known much better. Only for a place that is sent once: a live one moves by itself. */
    suspend fun closer(lat: Double, lon: Double, accuracy: Float) {
        val r = e.tx { kv(RUN).run()?.takeIf { it.out && !it.elsewhere && it.live == 0 && it.places.isNotEmpty() && accuracy < it.accuracy / 2 }?.also { keep(it.copy(accuracy = accuracy)) } } ?: return
        r.places.values.forEach { g -> e.chats.movePlace(g, lat, lon, accuracy, 0) }
    }

    /** "I am safe": it ends for everybody. A test ends without a word. Null: nothing was running. */
    suspend fun safe(words: String): SosRun? = e.tx {
        val r = kv(RUN).run()?.takeIf { it.out } ?: return@tx null
        if (!r.test) { val m = SosMark(SosMark.SAFE, r.at, r.id).memory(); r.sent.keys.filter { reachable(it) }.forEach { with(e.chats) { write(it, words, m) } } }
        r.copy(step = SosRun.OVER).also { keep(it) }
    }

    // ---- receiving

    /** A message came in the chat of two [chat]; [mine]: this person wrote it on another phone. */
    internal fun Tx.came(chat: String, mine: Boolean, m: Memory?, guid: String, text: String, ts: Long) {
        val s = m?.sos() ?: return; val at = s.at.coerceIn(ts - 30 * Engine.DAY, ts); val help = s.kind != SosMark.SAFE
        if (mine) {
            val r = kv(RUN).run()
            if (!help) { if (r != null && r.id == s.id && r.out) keep(r.copy(step = SosRun.OVER)) }
            else if (s.kind == SosMark.HELP && e.now() - at < Engine.DAY) {
                if (r?.id == s.id) { if (r.elsewhere && r.out) keep(r.copy(sent = r.sent + (chat to guid))) }
                else if (r == null || r.step == SosRun.OVER || r.elsewhere && r.at < at) keep(SosRun(s.id, false, at, at, step = SosRun.SENT, sent = mapOf(chat to guid), elsewhere = true))
            }
            return
        }
        if (contact(chat)?.bond != Bond.FRIEND) return
        val was = kv(FROM + chat).heard()
        // The one that says "safe" can come first when the other had to be sent again.
        if (!help) { if (was?.id == s.id) keep(chat, was.copy(safe = ts)) else if (was == null || was.at <= at) keep(chat, SosHeard(s.id, false, at, safe = ts, looked = true)); return }
        if (was?.id == s.id) { if (was.guid.isEmpty()) keep(chat, was.copy(guid = guid, words = text.take(KEPT), came = ts)); return }
        val test = s.kind == SosMark.TEST
        if (was != null && (was.at > at || test && !was.test && was.safe == 0L && ts - was.at < Engine.DAY)) return // a test never covers a real one
        keep(chat, SosHeard(s.id, test, at, guid, text.take(KEPT), ts))
    }

    /** Its page or its chat was opened. */
    suspend fun look(chat: String) = e.tx { kv(FROM + chat).heard()?.takeIf { !it.looked }?.let { keep(chat, it.copy(looked = true)) } }
    /** Where they were last since they pressed, as they sent it: also what they share in the chat by hand. */
    fun placeFlow(chat: String, since: Long): Flow<Message?> = e.dao.placesFlow(chat).map { all -> all.firstOrNull { !it.mine && it.at >= since - 60_000 } }.distinctUntilChanged()

    internal fun Tx.leave(chat: String) = dropKv(FROM + chat)

    companion object {
        /** Stands in the place of a list's name in a [Memory]. */
        const val LIST = "sos"
        const val SETUP = "sos/setup"; const val RUN = "sos/run"; const val FROM = "sos/from/"; const val MUTED = "sos/mute/"
        const val MOST = 5; const val TEXT = 300; const val LONGEST = 8 * 60
        /** The time to take it back. */
        const val WAIT = 10_000L
        /** So long after a press another one says nothing new. */
        const val AGAIN = 2 * 60_000L
        /** With a nearly empty battery the place goes on being sent for so many minutes at most. */
        const val LOW = 15
        private const val KEPT = 1_000
    }
}
