package app.relay.core

import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// ---- what travels

/** Beside a text: it is more than its words. An older app leaves this out and shows the words, see [plain]. */
@Serializable data class Play(val chain: ChainStart? = null) {
    companion object {
        /** So it stands in what a message carries. Inside a text the quotes would be written differently. */ const val MARK = "\"play\":{"
        /** Versions 1.9.0 to 1.9.2 could send a question to guess. It is words now, and this end of them would no longer be true. */ const val OVER = "\n\nTo guess here and see the answer, the newest version of the app is needed."
    }

    /** What stands in the list of chats, in a notification and in a quote. */
    val words get() = "A word chain, beginning with “${chain?.word}”"
    /** What somebody reads whose app cannot do this yet. */
    val plain get() = "Shall we make a word chain? Each word begins with the last letter of the one before. I begin with “${chain?.word}”.\n\nTo play along, the newest version of the app is needed."

    /** As another phone sent it: only what this app could have sent. */
    fun safe(): Play? = chain?.takeIf { it.fits(it.word) }?.let { Play(it) }
}

/** [free]: any word the two agree on. Otherwise English words of the app's own list. */
@Serializable data class ChainStart(val word: String, val free: Boolean = false) {
    fun fits(w: String) = Letters.word(w) == w && (free || Letters.english(w))
}

/** One word, or a step towards the end: [on] is the word, or the proposal, that it answers. [mine]: of the one who tells it. */
@Serializable data class ChainItem(val id: String, val what: Int, val on: String, val text: String = "", val at: Long = 0, val mine: Boolean = true) {
    companion object { const val WORD = 0; const val STOP = 1; const val NO = 2; const val YES = 3 }
}
/** [what]: "add", "ask" (this phone misses something), "all" (the answer), "gone" (the thread was taken away there). [first]: who tells it has begun the chain. */
@Serializable @SerialName("chain")
data class ChainMove(val chain: String, val what: String, val items: List<ChainItem> = emptyList(), val start: ChainStart? = null, val first: Boolean = false) : Content

// ---- what happens, for the notifications

/** The other one added a word ([what] is [ChainItem.WORD]), would like to end, or agreed to it. */
data class Chained(val chat: String, val id: String, val what: Int, val text: String) : Event

// ---- what is kept

/** A chain on this phone: everything that was said of it, in no order. What it looks like comes out of [read], the same on both phones. */
@Serializable
data class ChainBook(val id: String, val chat: String, val start: ChainStart? = null, val mine: Boolean = true, val at: Long = 0, val items: List<ChainItem> = emptyList(),
    /** The other one took the thread away. */ val gone: Boolean = false, /** No reminders for this one. */ val quiet: Boolean = false, /** Reminders since the last word of one's own. */ val times: Int = 0,
    val asked: Long = 0, val told: Long = 0, val sent: Long = 0) {
    fun read(): Chain {
        val s = start ?: return Chain(emptyList(), null, 0, gone)
        val stops = items.filter { it.what == ChainItem.STOP }
        val end = items.filter { y -> y.what == ChainItem.YES && stops.any { it.id == y.on && it.mine != y.mine } }.minWithOrNull(ORDER)
        val off = items.filter { it.what == ChainItem.NO }.mapTo(HashSet()) { it.on }
        val next = items.filter { it.what == ChainItem.WORD && (end == null || it.at <= end.at) && s.fits(it.text) }.groupBy { it.on }
        val high = HashMap<String, Int>()
        /** How many words hang on this one. Two words at once from two phones of one person: the one that was answered stays. */
        fun height(x: ChainItem, deep: Int): Int = high[x.id] ?: (if (deep > Plays.WORDS) 0 else 1 + (next[x.id].orEmpty().filter { it.mine != x.mine }.maxOfOrNull { height(it, deep + 1) } ?: 0)).also { high[x.id] = it }
        val words = arrayListOf(ChainItem(id, ChainItem.WORD, "", s.word, at, mine)); val had = hashSetOf(Letters.bare(s.word))
        while (words.size < Plays.WORDS) {
            val tip = words.last()
            val x = next[tip.id].orEmpty().filter { it.mine != tip.mine && Letters.follows(tip.text, it.text) && Letters.bare(it.text) !in had }.minWithOrNull(compareByDescending<ChainItem> { height(it, 0) }.then(ORDER)) ?: break
            words += x; had += Letters.bare(x.text)
        }
        return Chain(words, if (end != null) null else stops.filter { it.id !in off }.let { open -> open.lastOrNull { !it.mine } ?: open.lastOrNull() }, end?.at ?: 0, gone)
    }
    /** A word whose word before it has not come. */
    val lacks: Boolean get() { val all = items.mapTo(HashSet()) { it.id } + id; return start == null || items.any { it.what == ChainItem.WORD && it.on !in all } }
    companion object { internal val ORDER = compareBy<ChainItem>({ it.at }, { it.id }) }
}

/** [stop]: the proposal to end that nobody has answered. */
class Chain(val words: List<ChainItem>, val stop: ChainItem?, val ended: Long, val gone: Boolean) {
    val full get() = words.size >= Plays.WORDS
    val over get() = ended > 0 || gone || full
    val turn get() = !over && words.isNotEmpty() && !words.last().mine
}

/**
 * What two people play in their chat, a word at a time: the word chain. Everything travels as encrypted messages; the
 * service knows nothing of it. What is kept lies in [Kv], under the name of the message that shows it, and goes with that message.
 */
class Plays internal constructor(private val e: Engine) {
    private inline fun <reified T> ByteArray?.read(): T? = this?.let { runCatching { json.decodeFromString(kotlinx.serialization.serializer<T>(), it.decodeToString()) }.getOrNull() }
    private fun Tx.pair(chat: String): Chat {
        val c = chat(chat) ?: with(e.chats) { ensure(chat) }
        check(c.kind == ChatKind.DIRECT) { "two_people" }
        check(!c.left && contact(chat)?.bond == Bond.FRIEND) { "not_connected" }
        return c
    }
    private fun Tx.friend(chat: String) = chat(chat)?.takeIf { it.kind == ChatKind.DIRECT && !it.left && contact(chat)?.bond == Bond.FRIEND }
    private fun Tx.tell(c: Chat, b: Content) = with(e.chats) { say(c, b) }

    // ---- word chain

    private fun key(chat: String, id: String) = "$CHAIN$chat/$id"
    private fun Tx.chain(chat: String, id: String) = kv(key(chat, id)).read<ChainBook>()
    private fun Tx.keep(b: ChainBook) = put(Kv(key(b.chat, b.id), json.encodeToString(ChainBook.serializer(), b).encodeToByteArray()))
    private fun Tx.planned() = after { e.emit(Event.Planned) }
    fun chainFlow(chat: String, id: String): Flow<ChainBook?> = e.dao.kvFlow(key(chat, id)).map { it.read<ChainBook>() }.distinctUntilChanged()
    /** The chains of a chat, the newest first. */
    fun chainsFlow(chat: String): Flow<List<ChainBook>> = e.dao.kvStartingFlow("$CHAIN$chat/").map { all -> all.mapNotNull { it.v.read<ChainBook>() }.filter { it.start != null }.sortedByDescending { it.at } }.distinctUntilChanged()
    suspend fun chainOf(chat: String, id: String): ChainBook? = e.tx { chain(chat, id) }

    private fun Tx.running(chat: String) = kvStarting("$CHAIN$chat/").mapNotNull { it.v.read<ChainBook>() }

    suspend fun begin(chat: String, first: String, free: Boolean): String = e.tx {
        val w = Letters.word(first); val s = ChainStart(w.orEmpty(), free); require(w != null && s.fits(w)) { "chain_word" }
        val c = pair(chat); check(running(chat).count { it.start != null && !it.read().over } < CHAINS) { "chain_many" }
        val guid = newId(); val play = Play(chain = s)
        with(e.chats) { deliver(c, guid, play.words, emptyList(), null, Extra(play = play)) }
        keep(ChainBook(guid, chat, s, true, e.now())); planned()
        guid
    }

    private fun Tx.say(b: ChainBook, c: Chat, x: ChainItem): ChainBook = b.copy(items = b.items + x).also { keep(it); tell(c, ChainMove(b.id, ADD, listOf(x), b.start.takeIf { _ -> b.mine }, b.mine)); planned() }
    /** Always later than all that is known, also when the clock was set back. */
    private fun next(b: ChainBook) = maxOf(e.now(), (b.items.maxOfOrNull { it.at } ?: 0) + 1)

    /** A word of one's own. */
    suspend fun add(chat: String, id: String, word: String) = e.tx {
        val c = pair(chat); val b = chain(chat, id) ?: error("gone"); val t = b.read(); val s = b.start ?: error("gone")
        check(!t.over) { "chain_over" }; check(t.turn) { "chain_turn" }
        val w = Letters.word(word)?.takeIf { s.fits(it) } ?: throw IllegalArgumentException("chain_word")
        require(Letters.follows(t.words.last().text, w)) { "chain_letter" }; require(t.words.none { Letters.same(it.text, w) }) { "chain_twice" }
        say(b.copy(times = 0), c, ChainItem(newId(), ChainItem.WORD, t.words.last().id, w, next(b)))
    }

    /** "Shall we end it?" Taken by the other one, or when both ask, it is over. */
    suspend fun stop(chat: String, id: String) = e.tx {
        val c = pair(chat); val b = chain(chat, id) ?: error("gone"); val t = b.read(); if (t.over) return@tx
        val x = t.stop
        if (x == null) say(b, c, ChainItem(newId(), ChainItem.STOP, "", at = next(b))) else if (!x.mine) say(b, c, ChainItem(newId(), ChainItem.YES, x.id, at = next(b)))
    }
    /** Taken back by the one who asked, or refused by the other one. */
    suspend fun goOn(chat: String, id: String) = e.tx { val c = pair(chat); val b = chain(chat, id) ?: error("gone"); b.read().stop?.let { say(b, c, ChainItem(newId(), ChainItem.NO, it.id, at = next(b))) } }

    suspend fun remind(chat: String, id: String, on: Boolean) = e.tx { chain(chat, id)?.let { keep(it.copy(quiet = !on)); planned() } }

    /** The other one has been silent for long: what this phone said last is said once more, at most once a day. It may have been lost while one of the two was blocked. */
    suspend fun chainAgain(chat: String, id: String) = e.tx {
        val b = chain(chat, id) ?: return@tx; val c = friend(chat) ?: return@tx; val t = b.read(); val now = e.now(); val mine = b.items.filter { it.mine }.takeLast(3)
        if (t.gone || t.turn && t.stop?.mine != true || now - b.sent < Engine.DAY || now - (mine.lastOrNull()?.at ?: b.at) < Engine.DAY) return@tx
        keep(b.copy(sent = now)); tell(c, ChainMove(id, ALL, mine, b.start.takeIf { b.mine }, b.mine))
    }

    internal fun Tx.came(chat: String, mine: Boolean, b: ChainMove) {
        if (!Inbox.OWN_FORM.matches(b.chain) || contact(chat)?.bond != Bond.FRIEND) return
        if (isGone(b.chain)) { if (!mine && (b.what == ADD || b.what == ASK)) with(e) { post(ChainMove(b.chain, GONE), listOf(chat), chat = chat) }; return } // also where the chat itself is gone
        val c = friend(chat) ?: return; val now = e.now()
        val was = chain(chat, b.chain)
        when (b.what) {
            ASK -> { if (was?.start == null || now - was.told < 60_000) return
                keep(was.copy(told = now)); was.items.chunked(PART).ifEmpty { listOf(emptyList()) }.forEach { tell(c, ChainMove(b.chain, ALL, it, was.start, was.mine)) }; return }
            GONE -> { if (!mine && was != null && !was.gone) { keep(was.copy(gone = true)); planned() }; return }
            ADD, ALL -> Unit
            else -> return
        }
        if (was == null && running(chat).count { it.start == null } >= MANY) return
        var n = was ?: ChainBook(b.chain, chat, at = now)
        if (n.start == null) b.start?.takeIf { it.fits(it.word) }?.let { n = n.copy(start = it, mine = b.first == mine) }
        val fresh = ArrayList<ChainItem>()
        for (raw in b.items.take(PART)) {
            val x = raw.copy(mine = raw.mine == mine)
            if (!Inbox.OWN_FORM.matches(x.id) || x.id == b.chain || x.what !in ChainItem.WORD..ChainItem.YES || x.at !in 1..now + Engine.DAY || n.items.any { it.id == x.id }) continue
            if (x.what == ChainItem.WORD && Letters.word(x.text) != x.text || x.what != ChainItem.WORD && x.text.isNotEmpty() || x.on.length > 22) continue
            // Nobody puts a word into somebody's mouth: what the other one says that I said counts only where this phone asked for it and has nothing there.
            if (x.mine && !mine && (now - n.asked > Engine.DAY || n.items.any { it.mine && it.on == x.on && it.what == x.what })) continue
            if (n.items.count { it.on == x.on && it.what == x.what && it.mine == x.mine } >= (if (x.what == ChainItem.STOP) STOPS else SAME) || n.items.size >= ITEMS) continue
            n = n.copy(items = n.items + x); fresh += x
        }
        if (n == was) return
        val t = n.read()
        if (n.lacks && now - n.asked > Engine.HOUR) { n = n.copy(asked = now); tell(c, ChainMove(b.chain, ASK)) }
        keep(n); planned()
        // Both would like to end it: nobody has to say yes as well.
        var both = false
        if (!mine && !t.over && fresh.any { it.what == ChainItem.STOP }) {
            val open = n.items.filter { s -> s.what == ChainItem.STOP && n.items.none { it.what == ChainItem.NO && it.on == s.id } }
            if (open.any { it.mine }) open.lastOrNull { !it.mine }?.let { both = true; say(n, c, ChainItem(newId(), ChainItem.YES, it.id, at = next(n))) }
        }
        if (mine) return
        val news = fresh.lastOrNull { x -> !x.mine && when (x.what) { ChainItem.WORD -> t.words.last().id == x.id; ChainItem.STOP -> t.stop?.id == x.id; ChainItem.YES -> t.ended > 0; else -> false } }
        if (news != null) after { e.emit(Chained(chat, b.chain, if (both) ChainItem.YES else news.what, news.text)) }
    }

    // ---- the reminder

    private fun Tx.waiting(now: Long, zone: ZoneId): List<Pair<Long, ChainBook>> {
        val off = e.now() - System.currentTimeMillis(); val last = kv(TOLD)?.decodeToString()?.toLongOrNull() ?: 0
        return kvStarting(CHAIN).mapNotNull { it.v.read<ChainBook>() }.filter { !it.quiet && it.times < TIMES && friend(it.chat) != null }.mapNotNull { b ->
            val t = b.read(); if (!t.turn) return@mapNotNull null
            val at = maxOf(t.words.last().at - off + PATIENCE, if (last > now) 0 else last + Engine.DAY)
            byDay(maxOf(at, now), zone) to b // long due, because the phone was off: now, but not at night
        }.sortedBy { it.first }
    }
    /** Nobody is reminded at night: before ten it waits until then, after eight in the evening until tomorrow. */
    private fun byDay(at: Long, zone: ZoneId): Long {
        val z = Instant.ofEpochMilli(at).atZone(zone)
        return if (z.hour < 10) z.toLocalDate().atTime(10, 0).atZone(zone).toInstant().toEpochMilli() else if (z.hour >= 20) z.toLocalDate().plusDays(1).atTime(10, 0).atZone(zone).toInstant().toEpochMilli() else at
    }
    /** When the next reminder comes, on the clock of this phone. */
    suspend fun next(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long? = e.tx { waiting(now, zone).firstOrNull()?.first }
    /** The chain to be reminded of now: at most one a day, whatever is waiting, and at most three times for one word. */
    suspend fun due(now: Long, zone: ZoneId = ZoneId.systemDefault()): ChainBook? = e.tx {
        val b = waiting(now, zone).firstOrNull { it.first <= now }?.second ?: return@tx null
        put(Kv(TOLD, now.toString().encodeToByteArray())); keep(b.copy(times = b.times + 1)); b
    }

    // ---- with the message that shows it

    /** A message with a play was filed. */
    internal fun Tx.filed(chat: String, guid: String, mine: Boolean, p: Play, at: Long) {
        if (p.chain != null && !isGone(guid)) { val b = chain(chat, guid) ?: ChainBook(guid, chat); keep(b.copy(start = p.chain, mine = mine, at = at)); planned() }
    }
    private fun Tx.isGone(guid: String) = kv(GONE_AT + guid) != null || message(guid)?.deleted == true
    /** The message goes, and with it what belongs to it. A late word finds nothing to hang on. */
    internal fun Tx.drop(m: Message?) {
        val p = m?.play() ?: return
        dropKv(key(m.chat, m.guid)); put(Kv(GONE_AT + m.guid, ByteArray(0))); if (p.chain != null) planned()
    }
    internal fun Tx.leave(chat: String) = dropKvStarting("$CHAIN$chat/")

    companion object {
        /** Here lay the questions to guess of 1.9.0 to 1.9.2 with their answers. They are taken away. */ internal const val GUESS = "guess/"; const val CHAIN = "chain/"; internal const val GONE_AT = "playGone/"; private const val TOLD = "chainTold"
        const val ADD = "add"; const val ASK = "ask"; const val ALL = "all"; const val GONE = "gone"
        /** So long a thread becomes, then it is finished. */ const val WORDS = 300
        /** Chains running at once in one chat. */ const val CHAINS = 5
        /** After so long a hint is offered. */ const val HINT = 6 * Engine.HOUR
        private const val PATIENCE = 20 * Engine.HOUR; private const val TIMES = 3
        private const val PART = 60; private const val SAME = 4; private const val STOPS = 60; private const val ITEMS = 700; private const val MANY = 20

    }
}

/** What a message is beside its words, if it is a game of these. */
fun Message.play(): Play? = if (kind != MessageKind.TEXT || Play.MARK !in extra) null else runCatching { json.decodeFromString(Extra.serializer(), extra).play?.takeIf { it.chain != null } }.getOrNull()
/** It stays where messages disappear: the journal of a list, and the thread of a chain. */
internal val Extra.stays get() = memory?.greets() == false || play?.chain != null || world?.kind == WorldCard.THREAD
