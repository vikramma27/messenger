package app.relay.core

import com.google.crypto.tink.subtle.AesGcmJce
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

// ---- what travels. An older app leaves all of these out and shows the words of the message, see [threadPlain].

/** A countdown: its days and its rules. Only who made it sends this; later only [stopped] can change. [times]: when each knot opens, the same moment for everybody. */
@Serializable @SerialName("thread")
data class ThreadState(val thread: String, val title: String, val look: Int, val times: List<Long>, val sealed: Boolean, val fill: Boolean = false, val open: Boolean = false, val made: Long, val at: Long, val stopped: Long = 0) : Content

/**
 * What hangs in knot [n], sealed. The name of its packet is the name of this version of it. [key]: given at once, or empty until its day. [since]: when the
 * knot was first filled, [at]: this version. [file]: a photo or a voice as it lies at the service, without what it is and without its key.
 */
@Serializable @SerialName("threadPart")
data class ThreadPart(val thread: String, val n: Int, val at: Long, val since: Long, val sealed: String = "", val key: String = "", val lock: Boolean = false, val file: FileRef? = null, val gone: Boolean = false) : Content

@Serializable data class KnotKey(val n: Int, val part: String, val key: String)
/** The day has come: from the phones of whoever filled the knot. */
@Serializable @SerialName("threadKey") data class ThreadKey(val thread: String, val keys: List<KnotKey>) : Content
/** Somebody opened a knot: for their other phones, and for who filled it where read receipts are on. */
@Serializable @SerialName("threadMark") data class ThreadMark(val thread: String, val n: Int, val part: String, val at: Long) : Content
/** The answer to a question, or the choice in a poll. */
@Serializable @SerialName("threadAnswer") data class ThreadAnswer(val thread: String, val n: Int, val part: String, val text: String = "", val picks: List<Int> = emptyList(), val at: Long) : Content
/** Something is missing here: [all] of it, the content of [parts], or keys that are due. */
@Serializable @SerialName("threadAsk") data class ThreadAsk(val thread: String, val all: Boolean = false, val parts: List<Int> = emptyList(), /** Between the phones of one person. */ val chat: String = "") : Content
/** For the other phones of whoever filled a knot: all of it, so that each of them can open it on its day for the others. */
@Serializable @SerialName("threadOwn") data class ThreadOwn(val chat: String, val thread: String, val n: Int, val knot: Knot, val row: KnotRow) : Content

/** What is in a knot. */
@Serializable data class KnotInside(val kind: Int, val text: String = "", val file: FileRef? = null, val options: List<String> = emptyList(), val many: Boolean = false) {
    /** As this app could have made it, or null. */
    fun safe(): KnotInside? {
        val t = text.trim().take(Threads.TEXT); val f = file?.takeIf { it.kind == (if (kind == PICTURE) FileKind.IMAGE else FileKind.VOICE) && !it.once && it.size in 1..Threads.FILE && NAME.matches(it.key) && NAME.matches(it.hash) }
        val o = options.map { it.trim().take(120) }.filter { it.isNotEmpty() }.distinct().take(Threads.OPTIONS)
        return when (kind) {
            WORDS, CLUE, QUESTION -> if (t.isEmpty()) null else KnotInside(kind, t)
            PICTURE, VOICE -> if (f == null) null else KnotInside(kind, t, f)
            POLL -> if (t.isEmpty() || o.size < 2) null else KnotInside(kind, t, null, o, many)
            else -> null
        }
    }
    val asks get() = kind == QUESTION || kind == POLL
    companion object { const val WORDS = 0; const val PICTURE = 1; const val VOICE = 2; const val QUESTION = 3; const val CLUE = 4; const val POLL = 5; internal val NAME = Regex("[A-Za-z0-9_-]{43}") }
}

// ---- what happens, for the notifications

/** [what]: a knot can be opened now, or one was opened ([DUE]), or [who] answered in knot [n]. */
data class Knotted(val chat: String, val id: String, val what: Int, val n: Int = 0, val who: String = "") : Event { companion object { const val DUE = 0; const val ANSWER = 1 } }

// ---- what is kept

/** A filled knot. [key]: empty until its day where the countdown is sealed. [sent]: when this phone gave its key away. [said]: this person has answered. */
@Serializable data class Knot(val part: String, val by: String, val at: Long, val since: Long, val key: String = "", val lock: Boolean = false, val file: Boolean = false, val sent: Long = 0, val opened: Long = 0, val said: Boolean = false)
/** What lies in a knot, apart from the book because it can be long. [inside]: readable on the phones of who filled it, and once it is open. */
@Serializable data class KnotRow(val part: String, val sealed: String = "", val inside: KnotInside? = null)
/** What somebody did with a knot. */
@Serializable data class Said(val who: String, val text: String = "", val picks: List<Int> = emptyList(), val at: Long = 0, val opened: Long = 0)
@Serializable internal data class EarlyPart(val from: String, val id: String, val part: ThreadPart)

enum class KnotIs { /** Nobody tied anything in. */ EMPTY, SHUT, /** Its day has come, the key has not. */ WAITS, /** Its key can come no more: who filled it is gone. */ NEVER, /** The question before it waits for an answer. */ LOCKED, READY, OPEN }

/** Why nothing can come from somebody any more: they are not in the group, this person has left it, the two are not connected, or blocked, or the account is deleted. */
enum class Away { OUT, LEFT, PARTED, BLOCKED, DELETED }

/** A countdown on this phone. [away]: from whom nothing comes any more, as it is when the book is read, and never kept: people come back. [cut]: nothing goes from here to anybody. [told]: who has got what this person sent of it. [rung]: up to this knot it was told that one can be opened. */
@Serializable
data class ThreadBook(val id: String, val chat: String, val maker: String, val title: String, val look: Int, val times: List<Long>, val sealed: Boolean, val fill: Boolean = false, val open: Boolean = false, val made: Long, val at: Long,
    val stopped: Long = 0, val draft: Boolean = false, val knots: Map<Int, Knot> = emptyMap(), val told: List<String> = emptyList(), val rung: Int = -1, val asked: Long = 0,
    @Transient val away: Map<String, Away> = emptyMap(), @Transient val cut: Boolean = false) {
    /** Nothing comes of knot [n] any more: its key cannot come, or cannot go, or nobody is there to fill it. */
    fun dead(n: Int): Boolean { val k = knots[n] ?: return cut || maker in away && !fill; return k.opened == 0L && if (k.by in away) k.key.isEmpty() else cut && sealed && k.sent == 0L }
    /** [me]: this person. What one tied in oneself needs no answer from oneself, except in the notes to oneself. */
    fun state(n: Int, now: Long, me: String): KnotIs {
        val k = knots[n] ?: return KnotIs.EMPTY
        val before = (n - 1 downTo 0).firstOrNull { it in knots }?.takeIf { !dead(it) }?.let { knots[it] } // a question that never comes holds nothing back
        return when {
            k.opened > 0 -> KnotIs.OPEN
            draft || stopped in 1..times[n] -> KnotIs.SHUT
            dead(n) -> KnotIs.NEVER
            now < times[n] -> KnotIs.SHUT
            k.key.isEmpty() -> KnotIs.WAITS
            before != null && before.lock && !before.said && (before.by != me || chat == me) -> KnotIs.LOCKED
            else -> KnotIs.READY
        }
    }
    /** The knots that this person can pull open now. Their own surprises are none to them. */
    fun ready(now: Long, me: String): List<Int> = if (draft) emptyList() else knots.keys.filter { (knots.getValue(it).by != me || chat == me) && state(it, now, me) == KnotIs.READY }.sorted()
    /** The next knot whose day is still to come: one with something in it, if there is any. */
    fun next(now: Long): Int? = if (draft || stopped > 0) null else times.indices.filter { times[it] > now && !dead(it) }.let { all -> all.firstOrNull { it in knots } ?: all.firstOrNull() }
    /** Something of it is still to come, or to open. */
    fun runs(now: Long, me: String) = !draft && (stopped == 0L && now < times.last() + Engine.DAY && (now >= times.last() || next(now) != null) || now < times.last() + 14 * Engine.DAY && ready(now, me).isNotEmpty())
    /** Nothing more comes. */
    fun over(now: Long) = !draft && (stopped > 0 || now >= times.last() || next(now) == null)
}

/** The countdown that [Message] shows, if it does. */
fun Message.thread(): String? = world()?.takeIf { it.kind == WorldCard.THREAD }?.seed
/** What stands in the list of chats, in a notification and in a quote. */
val WorldCard.threadWords get() = "A countdown: “$title”"
/** What somebody reads whose app cannot do this yet. */
val WorldCard.threadPlain get() = "$threadWords\n\nTo open its knots, the newest version of the app is needed."

/**
 * Countdowns: a cord with a knot for each day, and something in each knot. Everything travels as encrypted messages. What is in a knot is sent ahead, sealed
 * once more with a key of its own; where the maker wants it so, that key leaves their phones only on the day. Kept in [Kv] under the name of the message that
 * shows it, and gone with that message.
 */
class Threads internal constructor(private val e: Engine) {
    private inline fun <reified T> ByteArray?.read(): T? = this?.let { runCatching { json.decodeFromString(kotlinx.serialization.serializer<T>(), it.decodeToString()) }.getOrNull() }
    private inline fun <reified T> T.bytes() = json.encodeToString(kotlinx.serialization.serializer<T>(), this).encodeToByteArray()
    private fun spot(chat: String, id: String, n: Int) = "$chat/$id/${n.toString().padStart(2, '0')}"

    private fun Tx.book(chat: String, id: String) = kv("$KEY$chat/$id").read<ThreadBook>()?.let { seen(it) }
    /** With who is there still. A key that has not come from the others can come no more. */
    private fun Tx.seen(b: ThreadBook): ThreadBook {
        val c = chat(b.chat); if (b.draft || c == null || c.kind == ChatKind.SELF) return b; val me = e.me.value?.id
        fun why(who: String) = when { c.kind == ChatKind.GROUP && c.left -> Away.LEFT; kv(LOST + who) != null -> Away.DELETED; contact(who)?.bond == Bond.BLOCKED -> Away.BLOCKED
            c.kind == ChatKind.GROUP -> if (member(b.chat, who) == null) Away.OUT else null; else -> if (contact(b.chat)?.bond != Bond.FRIEND) Away.PARTED else null }
        return b.copy(away = (b.knots.values.map { it.by } + b.maker).distinct().filter { it != me }.mapNotNull { w -> why(w)?.let { w to it } }.toMap(), cut = reach(b.chat) == null)
    }
    /** The books, and once more whenever somebody goes or comes back. */
    private fun <T> Flow<T>.people() = kotlinx.coroutines.flow.combine(this, e.dao.circlesFlow()) { x, _ -> x }
    /** The service has this account no longer. */
    internal fun Tx.lost(who: String) { if (kv(LOST + who) == null) { put(Kv(LOST + who, ByteArray(0))); planned() } }
    private fun Tx.keep(b: ThreadBook) = put(Kv("$KEY${b.chat}/${b.id}", b.bytes()))
    private fun Tx.row(b: ThreadBook, n: Int) = kv(KNOT + spot(b.chat, b.id, n)).read<KnotRow>()
    private fun Tx.keep(b: ThreadBook, n: Int, r: KnotRow) = put(Kv(KNOT + spot(b.chat, b.id, n), r.bytes()))
    private fun Tx.said(b: ThreadBook, n: Int, who: String) = kv(SAID + spot(b.chat, b.id, n) + "/" + who).read<Said>()
    private fun Tx.keep(b: ThreadBook, n: Int, s: Said) = put(Kv(SAID + spot(b.chat, b.id, n) + "/" + s.who, s.bytes()))
    private fun Tx.books() = kvStarting(KEY).mapNotNull { it.v.read<ThreadBook>()?.let { b -> seen(b) } }
    private fun Tx.planned() = after { e.upkeep(); e.emit(Event.Planned) }
    private fun Tx.due(chat: String, id: String) = after { e.emit(Knotted(chat, id, Knotted.DUE)) }
    /** The chat, while something can still go from here to its people. */
    private fun Tx.reach(chat: String): Chat? = chat(chat)?.takeIf { !it.left && (it.kind != ChatKind.DIRECT || contact(chat)?.bond == Bond.FRIEND) }
    private fun Chat.group() = id.takeIf { kind == ChatKind.GROUP }

    fun bookFlow(chat: String, id: String): Flow<ThreadBook?> = e.dao.kvFlow("$KEY$chat/$id").people().map { it.read<ThreadBook>()?.let { b -> e.tx { seen(b) } } }.distinctUntilChanged()
    fun rowsFlow(chat: String, id: String): Flow<Map<Int, KnotRow>> = e.dao.kvStartingFlow("$KNOT$chat/$id/").map { l -> l.mapNotNull { x -> x.k.substringAfterLast('/').toIntOrNull()?.let { n -> x.v.read<KnotRow>()?.let { n to it } } }.toMap() }.distinctUntilChanged()
    fun saidFlow(chat: String, id: String): Flow<Map<Int, List<Said>>> = e.dao.kvStartingFlow("$SAID$chat/$id/").map { l -> l.mapNotNull { x -> x.k.substringBeforeLast('/').substringAfterLast('/').toIntOrNull()?.let { n -> x.v.read<Said>()?.let { n to it } } }.groupBy({ it.first }, { it.second }) }.distinctUntilChanged()
    /** The countdowns of a chat, or all, the newest first. */
    fun booksFlow(chat: String? = null): Flow<List<ThreadBook>> = e.dao.kvStartingFlow(if (chat == null) KEY else "$KEY$chat/").people().map { l -> l.mapNotNull { it.v.read<ThreadBook>() }.let { all -> if (all.isEmpty()) all else e.tx { all.map { seen(it) } } }.sortedByDescending { it.made } }.distinctUntilChanged()
    suspend fun of(chat: String, id: String): ThreadBook? = e.tx { book(chat, id) }
    /** Parts whose photo or voice has not left this phone yet. */
    fun leavingFlow(chat: String, id: String): Flow<Set<Int>> = kotlinx.coroutines.flow.combine(e.dao.outboxFlow(), bookFlow(chat, id)) { _, b -> b }.map { b -> e.tx { b?.knots.orEmpty().filter { it.value.by == e.need().id && !b!!.draft && unsent(it.value.part) > 0 }.keys } }.distinctUntilChanged()

    // ---- making one

    /** A countdown that nobody has got yet; [id]: one that is being made is changed. Knots that have no day any more go. */
    suspend fun plan(chat: String, title: String, look: Int, times: List<Long>, sealed: Boolean, fill: Boolean, open: Boolean, id: String? = null): String = e.tx {
        val t = title.trim().take(WorldCard.TITLE); require(t.isNotEmpty()) { "thread_title" }; require(fits(times)) { "thread_days" }
        val c = with(e.chats) { speakable(chat) }; val now = e.now(); check(times.first() > now) { "thread_past" }; val old = id?.let { book(chat, it)?.takeIf { b -> b.draft } ?: error("gone") }
        val b = (old ?: ThreadBook(newId(), chat, e.need().id, t, look, times, sealed, made = now, at = now, draft = true)).copy(title = t, look = look.coerceIn(0, LOOKS - 1), times = times, sealed = sealed, fill = fill && c.kind == ChatKind.GROUP, open = open && c.kind == ChatKind.GROUP)
        b.knots.filterKeys { it !in times.indices }.forEach { (n, k) -> dropPart(k); dropKv(KNOT + spot(chat, b.id, n)) }
        keep(b.copy(knots = b.knots.filterKeys { it in times.indices })); b.id
    }

    /** It goes to the chat, and from now on it runs. */
    suspend fun start(chat: String, id: String) = e.tx {
        val b = book(chat, id)?.takeIf { it.draft } ?: error("gone"); val c = with(e.chats) { speakable(chat) }; val now = e.now(); val me = e.need().id
        check(b.times.first() > now) { "thread_past" }; check(b.knots.isNotEmpty() || b.fill) { "thread_bare" }
        check(books().count { it.chat == chat && it.runs(now, me) && it.stopped == 0L } < MOST) { "thread_many" }
        val n = b.copy(draft = false, made = now, at = now, told = if (c.kind == ChatKind.GROUP) members(chat) else emptyList(), knots = b.knots.mapValues { it.value.copy(at = now, since = now) })
        keep(n); with(e.chats) { say(c, state(n)) }
        // First what has no file: then the message, which wakes the other phones; the files follow as fast as they can.
        val (light, heavy) = n.knots.keys.sorted().partition { !n.knots.getValue(it).file }
        light.forEach { give(c, n, it) }
        val card = WorldCard(WorldCard.THREAD, n.title, n.id); with(e.chats) { deliver(c, n.id, card.threadWords, emptyList(), null, Extra(world = card)) }
        heavy.forEach { give(c, n, it) }
        planned()
    }

    /** Takes away what was being made and never sent. */
    suspend fun discard(chat: String, id: String) = e.tx { book(chat, id)?.takeIf { it.draft }?.let { wipe(it, true) } }

    /**
     * Ties something into knot [n], or something else instead, as long as its day has not come. [file]: a new photo or voice; without one the
     * one that is there stays.
     */
    suspend fun fill(chat: String, id: String, n: Int, inside: KnotInside, lock: Boolean = false, file: FileRow? = null) = e.tx {
        val b = book(chat, id) ?: error("gone"); val me = e.need().id; val now = e.now(); val old = b.knots[n]; require(n in b.times.indices) { "gone" }
        check(b.maker == me || b.fill) { "thread_not_yours" }; check(old == null || old.by == me) { "thread_taken" }; check(b.draft || b.stopped == 0L && now < b.times[n]) { "thread_late" }
        val c = with(e.chats) { speakable(chat) }; val part = newId(); val needs = inside.kind == KnotInside.PICTURE || inside.kind == KnotInside.VOICE
        val was = if (needs && file == null && old != null) files(old.part).firstOrNull() else null; val f = file ?: was
        if (needs) check(f == null || f.path != null && e.files.file(f.path).exists()) { "files_gone" }
        val x = inside.copy(file = if (needs) f?.copy(blob = "")?.ref() else null).safe() ?: throw IllegalArgumentException("thread_empty")
        if (needs) { if (file != null) add(file.copy(id = 0, message = part, blob = "", state = FileState.READY)) else { dropFile(was!!.id); add(was.copy(id = 0, message = part, blob = "")) } } // a new row: the old one may be on its way up just now
        old?.let { dropPart(it) }
        val key = randomBytes(32); val k = Knot(part, me, now, old?.since ?: now, key.b64(), lock && x.asks, needs)
        val next = b.copy(knots = b.knots + (n to k), told = if (c.kind == ChatKind.GROUP && b.knots.values.none { it.by == me } && b.maker != me) members(chat) else b.told)
        keep(next); keep(next, n, KnotRow(part, seal(x, key, aad(id, n, part)), x))
        if (!b.draft) { give(c, next, n); planned() }
    }

    /** Knot [n] is empty again: for who filled it, and for the maker. */
    suspend fun empty(chat: String, id: String, n: Int) = e.tx {
        val b = book(chat, id) ?: return@tx; val k = b.knots[n] ?: return@tx; val me = e.need().id; val now = e.now()
        check(k.by == me || b.maker == me) { "thread_not_yours" }; check(b.draft || b.stopped == 0L && now < b.times[n]) { "thread_late" }
        if (!b.draft) with(e.chats) { say(writable(chat), ThreadPart(id, n, now, k.since, gone = true)) }
        loosen(b, n); planned()
    }

    /** It ends here. What is still shut goes, on every phone; what was opened stays. */
    suspend fun stop(chat: String, id: String) = e.tx {
        val b = book(chat, id) ?: return@tx; if (b.draft || b.stopped > 0) return@tx; check(b.maker == e.need().id) { "thread_not_yours" }
        val c = with(e.chats) { writable(chat) }; val n = b.copy(stopped = e.now(), at = maxOf(e.now(), b.at + 1)); with(e.chats) { say(c, state(n)) }; prune(n); planned()
    }

    /** Off this phone, for who has no message that shows it: they came into the group later. */
    suspend fun forget(chat: String, id: String) = e.tx { book(chat, id)?.let { over(it); wipe(it); put(Kv(GONE + id, ByteArray(0))); planned() } }

    private fun state(b: ThreadBook) = ThreadState(b.id, b.title, b.look, b.times, b.sealed, b.fill, b.open, b.made, b.at, b.stopped)

    /** Knot [n] of this person goes out: to everybody, or once more to [to] alone. False: not now. */
    private fun Tx.give(c: Chat, b: ThreadBook, n: Int, to: List<String>? = null): Boolean {
        val k = b.knots.getValue(n); val r = row(b, n) ?: return false; val f = if (k.file) files(k.part).firstOrNull() else null
        if (k.file && (f?.path == null || !e.files.file(f.path).exists())) return false
        val body = ThreadPart(b.id, n, k.at, k.since, r.sealed, if (!b.sealed || b.times[n] <= e.now()) k.key else "", k.lock, f?.let { FileRef(FileKind.FILE, "", it.size, "", "", it.hash) })
        if (to == null) {
            with(e.chats) { sync(ThreadOwn(b.chat, b.id, n, k, r)) }
            val alone = c.kind == ChatKind.SELF && devices(e.need().id).isEmpty() // a file for nobody else goes nowhere
            with(e.chats) { say(c, body, k.part, ready = f == null || alone) }
        } else {
            if (unsent(k.part) > 0) return false
            if (f != null) update(f.copy(blob = "")) // what the service had is for those who have it already
            val own = to.singleOrNull() == e.need().id // the other phones of this person find it by its chat
            with(e) { post(body, if (own) emptyList() else to, k.part, c.group(), if (own) b.chat else null, ready = f == null, wire = newId()) }
        }
        if (f != null) after { e.media.resume() }
        return true
    }

    // ---- the days

    /**
     * What this phone owes the others: the keys of the days that have come, and everything for who is new in the group. Called when a timer rings, when the
     * app opens and when the line does. True when something goes out now, or went out a moment ago.
     */
    internal fun Tx.tick(now: Long): Boolean {
        var went = false; val me = e.me.value?.id ?: return false
        for (b in books()) {
            if (b.draft || b.stopped > 0) continue
            // A key that does not come although its day has: asked for once a day. The phone may only be off; if the account is deleted, the service says so.
            if (now - b.asked > Engine.DAY && b.knots.any { (n, k) -> k.by != me && k.key.isEmpty() && b.times[n] < now - 60_000 && !b.dead(n) }) after { e.scope.launch { e.attempt { heal(b.chat, b.id) } } }
            val own = b.knots.filterValues { it.by == me }; if (own.isEmpty() && b.maker != me) continue
            val c = reach(b.chat) ?: continue; var x = b
            if (own.values.any { now - it.sent in 0..120_000 }) went = true
            val due = own.filter { (n, k) -> k.sent == 0L && b.times[n] <= now && unsent(k.part) == 0 }
            if (due.isNotEmpty()) {
                x = x.copy(knots = x.knots + due.mapValues { it.value.copy(sent = now) })
                if (c.kind != ChatKind.SELF) { with(e.chats) { say(c, ThreadKey(b.id, due.map { (n, k) -> KnotKey(n, k.part, k.key) })) }; went = true }
            }
            if (c.kind == ChatKind.GROUP && now < b.times.last()) {
                val all = members(b.chat); val new = all.filter { it != me && it !in b.told }
                if (new.isNotEmpty()) {
                    // While a photo is still on its way they wait for the next turn, which comes when it has gone.
                    if (own.values.none { unsent(it.part) > 0 }) {
                        if (b.maker == me) with(e) { post(state(b), new, group = b.chat) }
                        own.keys.sorted().forEach { give(c, x, it, new) }; x = x.copy(told = all); went = true
                    }
                } else if (b.told.size != all.size) x = x.copy(told = all) // who left and comes again is new again
            }
            if (x != b) keep(x)
        }
        return went
    }

    /** When something is to be done next, on the common clock. */
    internal fun Tx.nextAt(now: Long): Long? = books().filter { !it.draft && it.stopped == 0L }.flatMap { b -> b.knots.keys.filter { !b.dead(it) }.map { b.times[it] } }.filter { it > now }.minOrNull()
    /** The same on the clock of this phone, for its alarm. */
    suspend fun next(): Long? = e.tx { nextAt(e.now())?.minus(e.now() - System.currentTimeMillis()) }
    /** The timer rang: the keys go. True when the line has to be opened, for them or because a key should come from somebody else about now. */
    suspend fun release(): Boolean = e.tx {
        val now = e.now(); val me = e.me.value?.id ?: return@tx false
        val went = tick(now); if (went) after { e.upkeep() }
        went || books().any { b -> b.stopped == 0L && b.knots.any { (n, k) -> b.state(n, now, me) == KnotIs.WAITS && now - b.times[n] < 120_000 && k.by != me } }
    }

    /** What there is to tell of now: one for each countdown, and each knot once. */
    suspend fun bells(show: suspend (ThreadBook, Int) -> Boolean) {
        val now = e.now(); val me = e.me.value?.id ?: return
        for (b in e.tx { books() }) {
            val n = b.ready(now, me).lastOrNull() ?: continue
            if (n <= b.rung) continue
            if (now - b.times[n] < 2 * Engine.DAY && !show(b, n)) continue
            e.tx { book(b.chat, b.id)?.let { keep(it.copy(rung = maxOf(it.rung, n))) } }
        }
    }

    // ---- opening and answering

    /** Pulls knot [n] open. */
    suspend fun open(chat: String, id: String, n: Int) = e.tx {
        val b = book(chat, id) ?: error("gone"); val me = e.need().id; val now = e.now(); val s = b.state(n, now, me); if (s == KnotIs.OPEN) return@tx; check(s == KnotIs.READY) { "thread_shut" }
        val k = unseal(b, n, b.knots.getValue(n)).copy(opened = now); keep(b.copy(knots = b.knots + (n to k), rung = maxOf(b.rung, n))); due(chat, id)
        val c = reach(chat) ?: return@tx
        // Whoever keeps read receipts off tells it only to their own phones.
        with(e) { post(ThreadMark(id, n, k.part, now), if (k.by != me && settings.value.readReceipts) listOf(k.by) else emptyList(), group = c.group(), chat = chat) }
        planned()
    }

    /** What was sealed is readable from now on. One that cannot be read says so, and holds nothing back. */
    private fun Tx.unseal(b: ThreadBook, n: Int, k: Knot): Knot {
        val r = row(b, n) ?: return k.copy(lock = false); if (k.key.isEmpty()) return k
        val x = r.inside ?: unseal(r.sealed, k.key, aad(b.id, n, k.part)) ?: return k.copy(lock = false)
        keep(b, n, r.copy(inside = x))
        x.file?.let { f -> files(k.part).firstOrNull { it.hash == f.hash }?.let { have -> if (have.key.isEmpty()) update(f.row(k.part).copy(id = have.id, blob = have.blob, path = have.path, state = have.state)) } }
        return k.copy(lock = k.lock && x.asks)
    }

    /** Opened on another phone of this person before its key came here. */
    private fun Tx.keyed(b: ThreadBook, n: Int, k: Knot) = if (k.opened > 0) unseal(b, n, k) else k

    /** An answer to the question in knot [n], or a choice in its poll; the last one counts. */
    suspend fun answer(chat: String, id: String, n: Int, text: String = "", picks: List<Int> = emptyList()) = e.tx {
        val b = book(chat, id) ?: error("gone"); val k = b.knots[n]?.takeIf { it.opened > 0 } ?: error("gone"); val x = row(b, n)?.inside?.takeIf { it.asks } ?: error("gone"); val me = e.need().id
        val t = text.trim().take(ANSWER); val p = picked(x, picks); require(if (x.kind == KnotInside.POLL) p.isNotEmpty() else t.isNotEmpty()) { "thread_answer" }
        val c = with(e.chats) { writable(chat) }; val now = maxOf(e.now(), (said(b, n, me)?.at ?: 0) + 1); val s = (said(b, n, me) ?: Said(me)).let { if (x.kind == KnotInside.POLL) it.copy(picks = p, at = now) else it.copy(text = t, at = now) }
        keep(b, n, s); keep(b.copy(knots = b.knots + (n to k.copy(said = true))))
        val a = ThreadAnswer(id, n, k.part, s.text, s.picks, now)
        if (b.open || x.kind == KnotInside.POLL || c.kind != ChatKind.GROUP) with(e.chats) { say(c, a) }
        else with(e) { post(a, listOf(b.maker, k.by).distinct().filter { it != me && member(chat, it) != null }, group = chat, chat = chat) }
        planned()
    }

    // ---- what comes from others

    internal fun Tx.came(chat: String, from: String, name: String, b: Content, ts: Long) {
        val me = e.need().id; val mine = from == me; val now = e.now(); val c = if (chat == from) null else chat(chat)
        if (!mine && c != null && c.kind != ChatKind.GROUP) return
        when (b) {
            is ThreadState -> {
                if (!ID.matches(b.thread) || kv(GONE + b.thread) != null) return
                val old = book(chat, b.thread)
                if (old != null) { if (old.maker == from && !old.draft && b.at > old.at && b.stopped > 0 && old.stopped == 0L) { prune(old.copy(stopped = b.stopped.coerceIn(1, now), at = b.at)); if (message(b.thread) == null) book(chat, b.thread)?.takeIf { it.knots.isEmpty() }?.let { wipe(it) } // it was taken back before its message came
                    planned() }; return }
                if (!fits(b.times) || b.title.isBlank() || b.made !in now - 70 * Engine.DAY..now + Engine.DAY || b.times.first() < b.made - Engine.DAY || b.times.last() > b.made + (DAYS + 3) * Engine.DAY) return
                if (c != null && !mine && with(e.chats) { silenced(c, from, ts) } || books().count { it.chat == chat && it.maker == from && it.runs(now, me) } >= 2 * MOST) return
                keep(ThreadBook(b.thread, chat, from, b.title.trim().take(WorldCard.TITLE), b.look.coerceIn(0, LOOKS - 1), b.times, b.sealed, b.fill && c != null, b.open && c != null, b.made, b.at, b.stopped.coerceIn(0, now), told = if (mine && c?.kind == ChatKind.GROUP) members(chat) else emptyList()))
                val early = "$EARLY$chat/${b.thread}/"; kvStarting(early).mapNotNull { it.v.read<EarlyPart>() }.forEach { part(chat, it.from, it.id, it.part, it.from == me) }; dropKvStarting(early)
                planned()
            }
            is ThreadPart -> if (c == null || mine || !with(e.chats) { silenced(c, from, ts) }) part(chat, from, name, b, mine)
            is ThreadKey -> {
                val x = book(chat, b.thread) ?: return; val new = b.keys.take(DAYS.toInt()).filter { k -> x.knots[k.n]?.let { it.by == from && it.part == k.part && KnotInside.NAME.matches(k.key) && (it.key.isEmpty() || mine && it.sent == 0L) } == true }
                if (new.isEmpty()) return
                keep(x.copy(knots = x.knots + new.associate { k -> x.knots.getValue(k.n).let { o -> k.n to keyed(x, k.n, o.copy(key = o.key.ifEmpty { k.key }, sent = if (mine) now else 0)) } })); planned(); due(chat, b.thread)
            }
            is ThreadMark -> {
                val x = book(chat, b.thread) ?: return; val k = x.knots[b.n]?.takeIf { it.part == b.part } ?: return
                if (!mine) { if (k.by == me && said(x, b.n, from)?.opened.let { it == null || it == 0L }) keep(x, b.n, (said(x, b.n, from) ?: Said(from)).copy(opened = ts)); return }
                if (k.opened > 0) return
                keep(x.copy(knots = x.knots + (b.n to unseal(x, b.n, k).copy(opened = b.at.coerceIn(1, now))), rung = maxOf(x.rung, b.n))); planned(); due(chat, x.id)
            }
            is ThreadAnswer -> {
                val x = book(chat, b.thread) ?: return; val k = x.knots[b.n]?.takeIf { it.part == b.part } ?: return; val was = said(x, b.n, from)
                if (b.at > now + Engine.DAY || was != null && was.at >= b.at || x.times[b.n] > now + Engine.HOUR) return
                val r = row(x, b.n)?.inside; val p = if (r != null) picked(r, b.picks) else b.picks.distinct().filter { it in 0 until OPTIONS }.take(OPTIONS)
                val t = b.text.trim().take(ANSWER); if (t.isEmpty() && p.isEmpty()) return
                keep(x, b.n, (was ?: Said(from)).copy(text = t, picks = p, at = b.at))
                if (mine) keep(x.copy(knots = x.knots + (b.n to k.copy(said = true)))) else if (x.maker == me || k.by == me) after { e.emit(Knotted(chat, x.id, Knotted.ANSWER, b.n, from)) }
            }
            is ThreadAsk -> asked(chat, from, b)
            else -> Unit
        }
    }

    private fun Tx.part(chat: String, from: String, name: String, b: ThreadPart, mine: Boolean) {
        val now = e.now(); if (!ID.matches(b.thread) || !ID.matches(name) || kv(GONE + b.thread) != null) return
        val x = book(chat, b.thread)
        if (x == null) { // it came before the countdown itself, as in a group one has just come into
            val all = kvStarting("$EARLY$chat/"); val key = "$EARLY$chat/${b.thread}/$from/${b.n}"
            if (b.n in 0 until DAYS && b.sealed.length <= SEALED && (all.size < 2 * DAYS || all.any { it.k == key })) put(Kv(key, EarlyPart(from, name, b).bytes()))
            return
        }
        if (x.draft || x.stopped > 0 || b.n !in x.times.indices) return
        val old = x.knots[b.n]; val at = x.times[b.n]
        if (b.gone) { if (old != null && old.opened == 0L && (from == old.by || from == x.maker) && b.at >= old.at && b.at < at) { loosen(x, b.n); planned() }; return }
        val f = b.file?.takeIf { it.size in 1..FILE && Api.BLOB.matches(it.blob) && KnotInside.NAME.matches(it.hash) }
        if (b.sealed.isEmpty() || b.sealed.length > SEALED || b.file != null && f == null) return
        if (old?.part == name) { // the same once more: only what is missing
            if (old.by != from) return
            if (f != null) files(name).firstOrNull().let { have -> if (have == null) file(name, f, row(x, b.n)?.inside) else if (have.hash == f.hash && have.state != FileState.READY) { update(have.copy(blob = f.blob, state = FileState.REMOTE)); bring(have.id, f.size) } }
            if (old.key.isEmpty() && KnotInside.NAME.matches(b.key)) { keep(x.copy(knots = x.knots + (b.n to keyed(x, b.n, old.copy(key = b.key))))); planned(); due(chat, x.id) }
            return
        }
        if (mine) return // the whole of it came before, see [ThreadOwn]; this is one that was replaced since
        if (from != x.maker && !x.fill || b.at >= at || b.since > b.at || b.since < x.made - Engine.HOUR || old != null && old.opened > 0) return
        // Two tied something into the same empty knot: the maker's stays, else what was there first.
        if (old != null && (if (old.by == from) b.at <= old.at else old.by == x.maker || from != x.maker && (b.since > old.since || b.since == old.since && from > old.by))) return
        old?.let { dropPart(it) }; dropKvStarting(SAID + spot(chat, x.id, b.n) + "/")
        val k = Knot(name, from, b.at, b.since, b.key.takeIf { KnotInside.NAME.matches(it) }.orEmpty(), b.lock, f != null)
        val n = x.copy(knots = x.knots + (b.n to k)); keep(n); keep(n, b.n, KnotRow(name, b.sealed)); if (f != null) file(name, f, null)
        planned(); if (k.key.isNotEmpty() && at <= now) due(chat, x.id)
    }

    /** From another phone of this person: what they tied in there. */
    internal fun Tx.own(b: ThreadOwn) {
        val x = book(b.chat, b.thread)?.takeIf { !it.draft && it.stopped == 0L && b.n in it.times.indices } ?: return; val k = b.knot; val old = x.knots[b.n]; val me = e.need().id
        if (k.by != me || !ID.matches(k.part) || old != null && old.by == me && old.at >= k.at || old != null && old.opened > 0) return
        old?.let { dropPart(it) }; val n = x.copy(knots = x.knots + (b.n to k), told = if (chat(b.chat)?.kind == ChatKind.GROUP) members(b.chat) else x.told)
        keep(n); keep(n, b.n, b.row); planned()
    }

    private fun Tx.file(part: String, f: FileRef, inside: KnotInside?) {
        val x = inside?.file?.takeIf { it.hash == f.hash }
        bring(add((x ?: FileRef(FileKind.FILE, "", f.size, "", "", f.hash)).row(part).copy(blob = f.blob)), f.size)
    }
    /** Fetched ahead, so that it is there when its knot opens, whatever it is. Something large does not cost mobile data. */
    private fun Tx.bring(id: Long, size: Long) = after { e.scope.launch { if (size <= SMALL || !e.media.metered() && !e.media.roaming()) e.media.fetch(id) } }
    /** The line is open: what did not come before is tried again. */
    internal suspend fun catchUp() = e.tx { books().filter { !it.draft }.forEach { b -> b.knots.values.filter { it.file }.forEach { k -> files(k.part).firstOrNull()?.takeIf { it.state == FileState.REMOTE || it.state == FileState.FAILED }?.let { if (it.blob.isNotEmpty()) bring(it.id, it.size) } } } }

    /** The page is open: what is missing is asked for, at most every ten minutes. [from]: who sent the message, where nothing else is known. */
    suspend fun heal(chat: String, id: String, from: String? = null) = e.tx {
        val now = e.now(); val me = e.need().id; val c = reach(chat) ?: return@tx; val b = book(chat, id); if (b?.draft == true) return@tx
        fun ask(who: String, a: ThreadAsk) = with(e) { post(a, listOf(who), group = c.group().takeIf { who != me }, chat = null) }
        if (b == null) { if (from != null && kv(GONE + id) == null && now - (kv(ASKED + id)?.decodeToString()?.toLongOrNull() ?: 0) > AGAIN) { put(Kv(ASKED + id, now.toString().encodeToByteArray())); if (from != me) ask(from, ThreadAsk(id, all = true)) }; return@tx }
        if (now - b.asked < AGAIN) return@tx
        val parts = b.knots.filterValues { k -> k.file && files(k.part).firstOrNull().let { it == null || it.state == FileState.GONE || it.state == FileState.ASKED || it.state == FileState.REMOTE && it.blob.isEmpty() || it.path == null && it.state == FileState.READY } }
        val keys = b.knots.filter { (n, k) -> k.key.isEmpty() && b.times[n] < now - 60_000 }
        val who = (parts.values + keys.values).map { it.by }.distinct().filter { it !in b.away }; if (who.isEmpty()) return@tx
        keep(b.copy(asked = now)); who.forEach { w -> ask(w, ThreadAsk(id, parts = parts.filterValues { it.by == w }.keys.toList(), chat = if (w == me) chat else "")) }
    }
    private val answered = HashMap<String, Long>()
    internal fun Tx.asked(chat: String, from: String, b: ThreadAsk) {
        val x = book(chat, b.thread)?.takeIf { !it.draft } ?: return; val c = reach(chat) ?: return; val me = e.need().id; val now = e.now(); val t = mono(); val last = answered["${b.thread}/$from"]
        if (last != null && t - last < AGAIN / 2) return
        answered["${b.thread}/$from"] = t; if (answered.size > 500) answered.clear()
        if (b.all && x.maker == me && from != me) with(e) { post(state(x), listOf(from), group = c.group()) }
        val own = x.knots.filterValues { it.by == me }
        (if (b.all) own.keys else b.parts.take(DAYS.toInt()).filter { it in own }).sorted().forEach { give(c, x, it, listOf(from)) }
        val due = own.filter { x.times[it.key] <= now }; if (due.isNotEmpty() && from != me) with(e) { post(ThreadKey(x.id, due.map { (n, k) -> KnotKey(n, k.part, k.key) }), listOf(from), group = c.group()) }
    }

    // ---- with the message that shows it

    /** [all]: nobody needs its file any more, not only this phone. */
    private fun Tx.dropPart(k: Knot, all: Boolean = true) {
        val part = k.part; val mine = all && k.by == e.me.value?.id
        files(part).forEach { f -> after { e.files.drop(f.path) }; if (f.blob.isNotEmpty()) with(e.media) { letGo(f.blob, mine) } }
        dropFiles(part); dropOutboxOf(part); dropSent(part)
    }
    private fun Tx.loosen(b: ThreadBook, n: Int) { b.knots[n]?.let { dropPart(it) }; dropKv(KNOT + spot(b.chat, b.id, n)); dropKvStarting(SAID + spot(b.chat, b.id, n) + "/"); keep(b.copy(knots = b.knots - n)) }
    /** It was stopped: what is still shut goes. */
    private fun Tx.prune(b: ThreadBook) { var x = b; b.knots.keys.filter { b.times[it] >= b.stopped }.forEach { loosen(x, it); x = x.copy(knots = x.knots - it) }; keep(x) }
    private fun Tx.wipe(b: ThreadBook, all: Boolean = false) { b.knots.values.forEach { dropPart(it, all) }; dropKv("$KEY${b.chat}/${b.id}"); for (k in listOf(KNOT, SAID, EARLY)) dropKvStarting("$k${b.chat}/${b.id}/") }
    /** Somebody takes it off their own phone: the days to come could never open for the others. So they hear that it ends, or that the knots of this person are empty again. */
    private fun Tx.over(b: ThreadBook) {
        val now = e.now(); val me = e.me.value?.id ?: return; if (b.draft || b.stopped > 0 || now >= b.times.last()) return; val c = reach(b.chat)?.takeIf { it.kind != ChatKind.SELF } ?: return
        if (b.maker == me) with(e.chats) { say(c, state(b.copy(stopped = now, at = maxOf(now, b.at + 1)))) }
        else b.knots.filter { (n, k) -> k.by == me && now < b.times[n] }.forEach { (n, k) -> with(e.chats) { say(c, ThreadPart(b.id, n, maxOf(now, k.at), k.since, gone = true)) } }
    }

    /** The message goes, and with it what belongs to it. [all]: for everybody, who hear it in another way. */
    internal fun Tx.drop(m: Message?, all: Boolean) {
        val id = m?.thread() ?: return
        book(m.chat, id)?.let { if (!all) over(it); wipe(it, all) }; dropKv(ASKED + id); put(Kv(GONE + id, ByteArray(0))); planned()
    }
    /** Somebody deleted the message for everybody, and it never was on this phone. */
    internal fun Tx.deleted(chat: String, from: String, id: String) { val b = book(chat, id) ?: return; if (b.maker == from || member(chat, from)?.admin == true) { wipe(b, true); put(Kv(GONE + id, ByteArray(0))); planned() } }
    internal fun Tx.leave(chat: String) { kvStarting("$KEY$chat/").mapNotNull { it.v.read<ThreadBook>() }.forEach { over(it); wipe(it) }; for (k in listOf(KEY, KNOT, SAID, EARLY)) dropKvStarting("$k$chat/") }

    /** Somebody goes on with a new account. */
    internal fun Tx.moved(old: String, new: String) { dropKv(LOST + old); for (p in listOf(KEY, KNOT, SAID, EARLY)) kvStarting(p).forEach { x -> val v = x.v.decodeToString(); if (old in x.k || old in v) { dropKv(x.k); put(Kv(x.k.replace(old, new), v.replace(old, new).encodeToByteArray())) } } }

    companion object {
        const val KEY = "thread/"; const val KNOT = "threadKnot/"; const val SAID = "threadSaid/"; const val GONE = "threadGone/"; internal const val EARLY = "threadEarly/"; private const val ASKED = "threadAsked/"; private const val LOST = "threadLost/"
        /** The most days, and so the most knots. */ const val DAYS = 60L
        /** Countdowns running at once in a chat. */ const val MOST = 5
        const val LOOKS = 6; const val TEXT = 2_000; const val ANSWER = 500; const val OPTIONS = 10; const val FILE = 25L shl 20
        private const val SEALED = 60_000; private const val SMALL = 3L shl 20; private const val AGAIN = 10 * 60_000L; private const val BLOCK = 256
        private val ID get() = Inbox.OWN_FORM

        /** The days of the knots: spread evenly from the first day to the last, which always has one, each at [minute] of the day on the clock of [zone]. */
        fun times(first: LocalDate, last: LocalDate, knots: Int, minute: Int, zone: ZoneId = ZoneId.systemDefault()): List<Long> {
            val days = (last.toEpochDay() - first.toEpochDay() + 1).toInt().coerceIn(1, DAYS.toInt()); val n = knots.coerceIn(1, days)
            return (0 until n).map { i -> last.minusDays(if (n == 1) 0L else ((n - 1L - i) * (days - 1) / (n - 1))).atTime(minute / 60, minute % 60).atZone(zone).toInstant().toEpochMilli() }
        }
        internal fun fits(t: List<Long>) = t.size in 1..DAYS.toInt() && t.first() > 0 && t.zipWithNext().all { (a, b) -> b > a } && t.last() - t.first() <= (DAYS + 1) * Engine.DAY

        /** Only what the poll has, and one alone where it asks for one. */
        fun picked(x: KnotInside, picks: List<Int>) = picks.distinct().filter { it in x.options.indices }.take(if (x.many) OPTIONS else 1)

        /** A key opens only the very knot it was made for. */
        internal fun aad(id: String, n: Int, part: String) = "$id/$n/$part".encodeToByteArray()
        internal fun seal(x: KnotInside, key: ByteArray, aad: ByteArray): String {
            val raw = json.encodeToString(KnotInside.serializer(), x).encodeToByteArray()
            return AesGcmJce(key).encrypt(raw.copyOf((raw.size / BLOCK + 1) * BLOCK).also { it[raw.size] = 0x80.toByte() }, aad).b64()
        }
        internal fun unseal(sealed: String, key: String, aad: ByteArray): KnotInside? = runCatching {
            val b = AesGcmJce(key.unb64()).decrypt(sealed.unb64(), aad); val end = b.indexOfLast { it != 0.toByte() }; require(b[end] == 0x80.toByte())
            json.decodeFromString(KnotInside.serializer(), b.decodeToString(0, end)).safe()
        }.getOrNull()
    }
}
