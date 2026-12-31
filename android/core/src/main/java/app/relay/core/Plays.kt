package app.relay.core

import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// ---- what travels

/** Beside a text: it is more than its words. An older app leaves this out and shows the words, see [plain]. */
@Serializable data class Play(val ask: GuessAsk? = null, val chain: ChainStart? = null) {
    companion object { /** So it stands in what a message carries. Inside a text the quotes would be written differently. */ const val MARK = "\"play\":{" }

    /** What stands in the list of chats, in a notification and in a quote. */
    val words get() = ask?.let { "Guess what I am doing: ${it.choices.dropLast(1).joinToString(", ")} or ${it.choices.last()}?" } ?: "A word chain, beginning with “${chain?.word}”"
    /** What somebody reads whose app cannot do this yet. */
    val plain get() = ask?.let { a -> "Guess what I am doing:\n" + a.choices.withIndex().joinToString("\n") { "${it.index + 1}. ${it.value}" } + "\n\nTo guess here and see the answer, the newest version of the app is needed." }
        ?: "Shall we make a word chain? Each word begins with the last letter of the one before. I begin with “${chain?.word}”.\n\nTo play along, the newest version of the app is needed."

    /** As another phone sent it: only what this app could have sent. */
    fun safe(): Play? {
        val a = ask?.takeIf { x -> x.choices.size == Plays.CHOICES && x.choices.all { it.isNotBlank() && it.length <= Plays.CHOICE } && x.choices.distinct().size == Plays.CHOICES && x.seal.length in 20..64 }
            ?.let { x -> x.copy(photo = x.photo?.takeIf { it.kind == FileKind.IMAGE && !it.once && it.size in 1..Straight.MOST_BY_SERVICE }?.copy(key = "", thumb = "", name = "")) }
        val c = chain?.takeIf { it.fits(it.word) }
        return if (a != null) Play(ask = a) else if (c != null) Play(chain = c) else null
    }
}

/** Three choices. Which one is right is only sealed in ([seal]); the photo lies at the service, and its key comes with the answer. */
@Serializable data class GuessAsk(val choices: List<String>, val seal: String, val photo: FileRef? = null)

/** [free]: any word the two agree on. Otherwise English words of the app's own list. */
@Serializable data class ChainStart(val word: String, val free: Boolean = false) {
    fun fits(w: String) = Letters.word(w) == w && (free || Letters.english(w))
}

/** [what]: "pick", the one guess; "open", the answer to it with what the seal was made of. */
@Serializable @SerialName("guess")
data class GuessMove(val target: String, val what: String, val pick: Int = -1, val at: Long = 0, val right: Int = -1, val salt: String = "", val key: String = "", val thumb: String = "") : Content
/** Only for the own other phones of the one who asks: each of them can answer the guess. */
@Serializable @SerialName("guessKey") data class GuessKey(val target: String, val chat: String, val right: Int, val salt: String, val key: String = "", val thumb: String = "") : Content

/** One word, or a step towards the end: [on] is the word, or the proposal, that it answers. [mine]: of the one who tells it. */
@Serializable data class ChainItem(val id: String, val what: Int, val on: String, val text: String = "", val at: Long = 0, val mine: Boolean = true) {
    companion object { const val WORD = 0; const val STOP = 1; const val NO = 2; const val YES = 3 }
}
/** [what]: "add", "ask" (this phone misses something), "all" (the answer), "gone" (the thread was taken away there). [first]: who tells it has begun the chain. */
@Serializable @SerialName("chain")
data class ChainMove(val chain: String, val what: String, val items: List<ChainItem> = emptyList(), val start: ChainStart? = null, val first: Boolean = false) : Content

// ---- what happens, for the notifications

/** Somebody guessed; [right]: well. */
data class Guessed(val chat: String, val guid: String, val right: Boolean) : Event
/** The answer came later than at once, because the phone that had it was away. */
data class GuessOpened(val chat: String, val guid: String, val right: Boolean) : Event
/** The other one added a word ([what] is [ChainItem.WORD]), would like to end, or agreed to it. */
data class Chained(val chat: String, val id: String, val what: Int, val text: String) : Event

// ---- what is kept

/**
 * A question on this phone. On the asker's phone [right], [salt] and [key] stand from the beginning, on the other one only once the answer came.
 * [pick]: the guess, [too]: another one made at the same moment on the own second phone, [said]: the one the asker's phone counted.
 */
@Serializable
data class GuessBook(val right: Int = -1, val salt: String = "", val key: String = "", val thumb: String = "", val pick: Int = -1, val at: Long = 0, val too: Int = -1, val said: Int = -1,
    /** When the answer went or came. */ val opened: Long = 0, /** The answer does not fit the seal. */ val bad: Boolean = false, /** When the guess was last sent. */ val sent: Long = 0) {
    val guess get() = if (said >= 0 && (said == pick || said == too)) said else pick
    val open get() = pick >= 0 && right >= 0 && opened > 0
}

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
 * What two people play in their chat, a word or a guess at a time: "Guess what I am doing" and the word chain. Everything travels as encrypted messages; the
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

    // ---- guess what I am doing

    private fun Tx.guess(guid: String) = kv(GUESS + guid).read<GuessBook>() ?: GuessBook()
    private fun Tx.keep(guid: String, b: GuessBook) = put(Kv(GUESS + guid, json.encodeToString(GuessBook.serializer(), b).encodeToByteArray()))
    fun guessFlow(guid: String): Flow<GuessBook> = e.dao.kvFlow(GUESS + guid).map { it.read<GuessBook>() ?: GuessBook() }.distinctUntilChanged()
    suspend fun guessOf(guid: String): GuessBook = e.tx { guess(guid) }

    /** Asks. [photo] is shown to the other one only with the answer. */
    suspend fun ask(chat: String, choices: List<String>, right: Int, photo: FileRow? = null): String = e.tx {
        val all = choices.map { it.trim() }
        require(all.size == CHOICES && all.all { it.isNotEmpty() && it.length <= CHOICE } && all.map { it.lowercase() }.distinct().size == CHOICES && right in 0 until CHOICES) { "guess_three" }
        require(photo == null || photo.kind == FileKind.IMAGE && !photo.once) { "guess_photo" }
        val c = pair(chat); val guid = newId(); val salt = randomBytes(32).b64(); val thumb = photo?.thumb?.b64().orEmpty()
        val play = Play(ask = GuessAsk(all, seal(all, right, salt, photo?.hash.orEmpty(), photo?.key.orEmpty())))
        val files = listOfNotNull(photo?.copy(id = 0, message = guid, name = "", state = FileState.READY)).onEach { add(it) }
        keep(guid, GuessBook(right, salt, photo?.key.orEmpty(), thumb))
        with(e.chats) { deliver(c, guid, play.words, files, null, Extra(play = play)); sync(GuessKey(guid, chat, right, salt, photo?.key.orEmpty(), thumb)) }
        guid
    }

    /** The one guess. It cannot be changed. */
    suspend fun pick(guid: String, i: Int) = e.tx {
        val m = message(guid)?.takeIf { !it.mine && !it.deleted } ?: error("gone")
        val a = m.play()?.ask ?: error("gone"); require(i in a.choices.indices) { "guess_three" }
        val c = pair(m.chat); val b = guess(guid); if (b.pick >= 0) return@tx
        val t = e.now(); keep(guid, b.copy(pick = i, at = t, sent = t)); tell(c, GuessMove(guid, PICK, i, t)); reveal(m)
    }

    /** The answer has not come for long: the guess may have been lost, for instance while one of the two was blocked. Said once more, at most once a day. */
    suspend fun guessAgain(guid: String) = e.tx {
        val m = message(guid)?.takeIf { !it.mine && !it.deleted } ?: return@tx; val b = guess(guid); val c = friend(m.chat) ?: return@tx
        if (b.pick < 0 || b.opened > 0 || e.now() - b.sent < Engine.DAY) return@tx
        keep(guid, b.copy(sent = e.now())); tell(c, GuessMove(guid, PICK, b.pick, b.at))
    }

    /** From an own other phone: the answer to a question asked there. */
    internal fun Tx.key(b: GuessKey) {
        if (!Inbox.OWN_FORM.matches(b.target) || b.right !in 0 until CHOICES || isGone(b.target)) return
        val was = guess(b.target); keep(b.target, was.copy(right = b.right, salt = b.salt, key = b.key, thumb = b.thumb))
        val m = message(b.target)?.takeIf { it.mine && !it.deleted } ?: return
        photo(m); if (was.pick >= 0 && was.opened == 0L) friend(m.chat)?.let { answer(it, m) }
    }

    /** The question itself was filed just now. What belongs to it may have come before it. */
    private fun Tx.asked(m: Message) { if (m.mine) photo(m) else reveal(m) }

    /** The asker's phone opens the answer. */
    private fun Tx.answer(c: Chat, m: Message) {
        val b = guess(m.guid); if (b.right < 0 || b.salt.isEmpty() || b.pick < 0) return // the own other phone knows it
        val t = e.now(); keep(m.guid, b.copy(opened = if (b.opened > 0) b.opened else t, sent = t))
        tell(c, GuessMove(m.guid, OPEN, b.pick, b.at, b.right, b.salt, b.key, b.thumb))
    }

    private fun Tx.photo(m: Message) {
        val p = m.play()?.ask?.photo ?: return; val b = guess(m.guid)
        if (b.key.isEmpty() || files(m.guid).isNotEmpty()) return
        val id = add(p.copy(key = b.key, thumb = b.thumb).row(m.guid)); after { e.media.offer(id) }
    }

    /** On the guesser's phone: both the guess and the answer are there, so it is shown. An answer that does not fit the seal is never taken for one. */
    private fun Tx.reveal(m: Message) {
        val a = m.play()?.ask ?: return; val b = guess(m.guid)
        if (b.pick < 0 || b.right < 0) return
        if (b.right !in a.choices.indices || seal(a.choices, b.right, b.salt, a.photo?.hash.orEmpty(), b.key) != a.seal) { keep(m.guid, b.copy(right = -1, salt = "", key = "", thumb = "", said = -1, bad = true)); return }
        if (b.opened == 0L || b.bad) {
            val t = e.now(); keep(m.guid, b.copy(opened = t, bad = false))
            if (t - b.at > 60_000) after { e.emit(GuessOpened(m.chat, m.guid, b.guess == b.right)) }
        }
        photo(m)
    }

    internal fun Tx.came(chat: String, mine: Boolean, b: GuessMove) {
        val c = friend(chat) ?: return
        if (!Inbox.OWN_FORM.matches(b.target) || isGone(b.target)) return
        val m = message(b.target); if (m != null && (m.chat != chat || m.deleted || m.play()?.ask == null)) return
        val was = guess(b.target)
        when (b.what) {
            PICK -> {
                if (b.pick !in 0 until CHOICES || m != null && m.mine == mine) return // nobody guesses their own question
                if (m == null) { if (mine && was.pick < 0) keep(b.target, was.copy(pick = b.pick, at = b.at)); return }
                if (mine) { // guessed on the own other phone
                    if (was.pick < 0) { keep(b.target, was.copy(pick = b.pick, at = b.at, sent = e.now())); reveal(m) } else if (was.pick != b.pick) keep(b.target, was.copy(too = b.pick))
                    return
                }
                if (was.pick < 0) { keep(b.target, was.copy(pick = b.pick, at = b.at, said = b.pick)); answer(c, m); if (was.right >= 0) after { e.emit(Guessed(chat, m.guid, b.pick == was.right)) } }
                else if (e.now() - was.sent > 60_000) answer(c, m) // asked once more: the first guess counts, the answer may have been lost
            }
            OPEN -> {
                if (b.right !in 0 until CHOICES || m != null && m.mine != mine) return
                if (mine) { if (m != null) keep(b.target, was.copy(right = b.right, salt = b.salt, key = b.key, thumb = b.thumb, pick = if (was.pick < 0) b.pick else was.pick, at = if (was.pick < 0) b.at else was.at, opened = if (was.opened > 0) was.opened else e.now())).also { photo(m) }; return }
                if (was.right >= 0 || m == null && was.pick < 0 && kvStarting(GUESS).size > MANY) return // it is open already, and nobody can change it
                keep(b.target, was.copy(right = b.right, salt = b.salt.take(64), key = b.key.take(64), thumb = b.thumb.takeIf { it.length <= 12_000 }.orEmpty(), said = b.pick))
                if (m != null) reveal(m)
            }
        }
    }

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
        if (p.ask != null) message(guid)?.let { asked(it) }
        if (p.chain != null && !isGone(guid)) { val b = chain(chat, guid) ?: ChainBook(guid, chat); keep(b.copy(start = p.chain, mine = mine, at = at)); planned() }
    }
    private fun Tx.isGone(guid: String) = kv(GONE_AT + guid) != null || message(guid)?.deleted == true
    /** The message goes, and with it what belongs to it. A late word finds nothing to hang on. */
    internal fun Tx.drop(m: Message?) {
        val p = m?.play() ?: return
        dropKv(GUESS + m.guid); dropKv(key(m.chat, m.guid)); put(Kv(GONE_AT + m.guid, ByteArray(0))); if (p.chain != null) planned()
    }
    internal fun Tx.leave(chat: String) = dropKvStarting("$CHAIN$chat/")

    companion object {
        const val GUESS = "guess/"; const val CHAIN = "chain/"; internal const val GONE_AT = "playGone/"; private const val TOLD = "chainTold"
        const val PICK = "pick"; const val OPEN = "open"
        const val ADD = "add"; const val ASK = "ask"; const val ALL = "all"; const val GONE = "gone"
        const val CHOICES = 3; const val CHOICE = 80
        /** So long a thread becomes, then it is finished. */ const val WORDS = 300
        /** Chains running at once in one chat. */ const val CHAINS = 5
        /** After so long a hint is offered. */ const val HINT = 6 * Engine.HOUR
        private const val PATIENCE = 20 * Engine.HOUR; private const val TIMES = 3
        private const val PART = 60; private const val SAME = 4; private const val STOPS = 60; private const val ITEMS = 700; private const val MANY = 20

        /** What binds the asker: nobody finds the answer in it, and no other answer fits it. The words, the photo and its key are bound as well. */
        fun seal(choices: List<String>, right: Int, salt: String, hash: String, key: String): String {
            val d = MessageDigest.getInstance("SHA-256")
            (listOf("guess", "$right", salt, hash, key) + choices).forEach { val b = it.encodeToByteArray(); d.update("${b.size}:".encodeToByteArray()); d.update(b) }
            return d.digest().b64()
        }
    }
}

/** What a message is beside its words, if it is a game of these. */
fun Message.play(): Play? = if (kind != MessageKind.TEXT || Play.MARK !in extra) null else runCatching { json.decodeFromString(Extra.serializer(), extra).play }.getOrNull()
/** It stays where messages disappear: the journal of a list, and the thread of a chain. */
internal val Extra.stays get() = memory?.greets() == false || play?.chain != null
