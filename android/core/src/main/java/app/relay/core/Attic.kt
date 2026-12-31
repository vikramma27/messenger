package app.relay.core

import com.google.crypto.tink.subtle.AesGcmJce
import com.google.crypto.tink.subtle.Hkdf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** A place of the person's own in the cloud: files that nobody but this app sees there. Google Drive on a phone, a plain folder in the tests. */
interface Shelf {
    /** [print]: the fingerprint of the bytes that lie there, SHA-256 as in [FileRow.hash], worked out by the place itself or from what was read back from there. Empty: nobody knows it, and nobody relies on the file. */
    data class Item(val id: String, val name: String, val size: Long, val print: String = "")
    /** Bytes in use there, by everything the person keeps there, and how many there may be. Null: no limit is known. */
    data class Room(val used: Long, val all: Long?)
    /** All of them, the newest first. */
    suspend fun list(): List<Item>
    /** The file is there whole or not at all. [going] hears how many bytes have gone up. */
    suspend fun put(name: String, file: File, going: (Long) -> Unit = {}): Item
    /** Adds to [to] what is still missing there. [coming] hears how many bytes are here. */
    suspend fun get(item: Item, to: File, coming: (Long) -> Unit = {})
    suspend fun drop(id: String)
    /**
     * This phone is about to rely on the file: from now on no older app on another phone of the person clears it away. Gives it back as it
     * lies there at this moment, asked anew; null when it is gone or was thrown away.
     */
    suspend fun pin(id: String): Item?
    /** What lies there, when [list] could not say its fingerprint: that can mean to read all of it. Null: it is gone. A place that has nothing to add gives [item] back. */
    suspend fun read(item: Item): Item? = item
    /** How full the place is, or null when it does not say. */
    suspend fun room(): Room? = null
    /** What the person calls this place. Empty: their Google Drive. */
    val place: String get() = ""
}

/** Why the person's own cloud ([place], see [Shelf.place]) did not take or give something. No connection is an ordinary [IOException]. */
class ShelfTrouble(val why: Why, val detail: String = "", val place: String = "") : IOException("shelf ${why.name.lowercase()} $detail".trim()) {
    /** ASK: the person has to allow it again. FULL: no room there. BUSY: later. GONE: this file is not there. ODD: it answers, but not like such a place. */
    enum class Why { ASK, FULL, BUSY, GONE, ODD }
}

/**
 * The copy of everything in the person's own cloud, so that a lost phone or a new installation loses nothing.
 *
 * What lies there: `chats-<time>`, the same encrypted file as a backup without attachments, the last [KEPT] of them; `f-<name>`, each
 * photo, video, recording and file once, as it lies encrypted on the phone, each with its own key that stands only in the chats, under
 * a name from which nobody learns anything; and `key`, the recovery key, locked.
 *
 * What opens it is a code of six digits, which nobody could keep secret from a computer that may try them all. So the key is locked
 * with the code AND a random half that only the service holds. The service gives it out for the right code, and after ten wrong ones
 * never again. The cloud alone misses the half; the service alone misses the copy. The recovery key opens it without either.
 *
 * The chats and the card can lie at a second place as well ([saveBeside]), for a first one that may lose files or close its doors. The same
 * code opens both. Photos and files are at the first place; only when that is full they go on at the second ([OVER]), which holds the
 * chats with their keys already. Whatever lies at the second is known by its mark, and is looked for there.
 *
 * One phone writes. Another phone of the person can take it over; the first one notices and stops.
 *
 * Some files may lie only there, because [Space] took them off this phone. So nothing leaves the cloud unless this phone put it there and
 * its message is deleted, or the file is still here. What another phone of the person put there is used, and never taken away.
 */
class Attic(private val e: Engine) {
    /** Set by the app: the way to the person's cloud. Null: never chosen, or this phone has none. */
    @Volatile var shelf: suspend () -> Shelf? = { null }
    /** Set by the app: the way to the second place, whether the chats go there now or not. Null: there is none. */
    @Volatile var second: suspend () -> Shelf? = { null }

    /** How far a copy, or the way back, has come. [files]: photos and files; else the chats. */
    data class Now(val done: Long, val all: Long, val files: Boolean)
    val now = MutableStateFlow<Now?>(null)

    enum class Found { NOTHING, MINE, OTHER_PHONE, OTHER_ACCOUNT }

    /** Beside the copy. Everybody who can open the cloud can read this, and it opens nothing. */
    @Serializable internal data class Card(val v: Int = 1, val who: String, val device: Int, val half: String, val salt: String, val seal: String)
    /** On the phone, and in the copy itself. [lock]: from the code and the half; [names]: the key of the files' names. */
    @Serializable internal data class State(val names: String, val lock: String, val card: Card, val sealed: String, val files: Int = 0, val bytes: Long = 0, val tries: Int = TRIES, val last: Long = 0, val whole: Boolean = false,
        /** Name and fingerprint of the last copy of the chats: without it the keys of the files would be lost with the phone. */
        val chats: String = "", val print: String = "",
        /** [listed]: since this version it is written down what this phone put there, see [HAS]. [lost]: files that lay only there and are gone. */
        val listed: Boolean = false, val lost: Int = 0, val used: Long = 0, val room: Long = -1,
        /** The newest message that lies at the second place, too. */
        val beside: Long = 0,
        /** What lies at the second place because the first one was full; [full]: neither of the two has room. */
        val over: Int = 0, val overBytes: Long = 0, val full: Boolean = false)

    /** What lies in the cloud, found by its name or, when another phone of the person put it there, by its fingerprint. */
    internal class Lying(all: List<Shelf.Item>) {
        private val names = all.filter { it.name.startsWith(FILE) }.groupBy { it.name }
        private val prints = names.values.flatten().filter { it.print.isNotEmpty() }.associateBy { it.print }
        /** Never one that is known to be damaged. */
        fun of(name: String, hash: String): Shelf.Item? = names[name]?.firstOrNull { it.print == hash } ?: prints[hash] ?: names[name]?.firstOrNull { it.print.isEmpty() }
        fun named(name: String) = names[name].orEmpty()
    }

    /** For the page about room: what lies there, what is gone from there, and how full the place is. [all] null: no limit is known. [over]: photos and files at the second place; [full]: no room at either. */
    data class Cloud(val files: Int, val bytes: Long, val lost: Int, val used: Long, val all: Long?, val over: Int = 0, val overBytes: Long = 0, val full: Boolean = false)
    fun cloud(): kotlinx.coroutines.flow.Flow<Cloud?> = e.dao.kvFlow(KEY).map { v -> v?.let { read(it) }?.let { Cloud(it.files, it.bytes, it.lost, it.used, it.room.takeIf { r -> r >= 0 }, it.over, it.overBytes, it.full) } }

    private val one = Mutex()
    @Volatile private var there: Lying? = null
    /** The same for the second place. */
    @Volatile private var beyond: Lying? = null
    /** Files that arrived there otherwise than they should, most likely because they are damaged on this phone: not sent again and again. */
    private val odd = HashSet<String>()
    /** The way back is still on: who asks for a photo meanwhile waits until it is known where they lie. */
    @Volatile private var returning = false
    private var looked = 0L
    private var lookedBeyond = 0L

    /** Whether this phone has a copy there that it goes on with. */
    suspend fun known(): Boolean = state() != null
    internal suspend fun state(): State? = e.tx { kv(KEY) }?.let(::read)
    private fun read(b: ByteArray) = runCatching { json.decodeFromString(State.serializer(), b.decodeToString()) }.getOrNull()
    private suspend fun keep(s: State) = e.tx { put(Kv(KEY, json.encodeToString(State.serializer(), s).encodeToByteArray())) }

    /** How many photos and files lie there, and how many bytes. */
    suspend fun held(): Pair<Int, Long> = state()?.let { it.files to it.bytes } ?: (0 to 0L)
    /** Whether there is something to do: new messages, photos that are still missing there, or a day has passed. */
    suspend fun due(): Boolean {
        val st = state() ?: return false
        val s = e.settings.value
        return !st.whole || s.atticError.isNotEmpty() || e.tx { newest() } != st.last || System.currentTimeMillis() - s.atticLast > Engine.DAY
    }

    /** Wrong codes somebody typed since the right one, or [TRIES]: the code no longer opens the copy. */
    suspend fun wrong(): Int = TRIES - (state()?.tries ?: TRIES)

    /** What is there already, before the person decides. */
    suspend fun look(s: Shelf): Found = when (val c = card(s, s.list())) {
        null -> Found.NOTHING
        else -> { val me = e.me.value; if (me == null || c.who != who(me)) Found.OTHER_ACCOUNT else if (c.device != me.device && c.half != state()?.card?.half) Found.OTHER_PHONE else Found.MINE } // the same half: this phone came out of that very copy
    }

    /** Switches the copy on, or gives it a new code. What another phone or account kept there is replaced: the app has asked. */
    suspend fun begin(s: Shelf, code: String): Unit = one.withLock {
        val me = e.need()
        val key = e.account.recoveryKey() ?: e.account.newRecoveryKey().also { e.account.setRecoveryKey(it) }
        val salt = randomBytes(16); val half = randomBytes(32)
        val slow = slow(code, salt)
        val id = e.net().putHalf(part(slow, PROOF), half)
        val lock = lock(slow, half)
        val card = Card(who = who(me), device = me.device, half = id, salt = salt.b64(), seal = seal(lock, key, who(me)))
        val all = s.list()
        val before = card(s, all)
        write(s, card, all)
        val old = state()
        keep(State(old?.names ?: randomBytes(32).b64(), lock.b64(), card, mark(key), listed = old == null || old.listed))
        val beside = beside(e.settings.value)
        if (s.place != e.settings.value.atticPlace) e.tx { dropKvStarting(HAS) } // it says what lies at the place of before
        if (s.place.isEmpty()) e.tx { dropKvStarting(OVER) } // the second place has become the first
        // Another phone of the person kept the copy until now. Some of what lies there may be nowhere else any more: this phone takes none of it away.
        if (before == null || before.who == card.who && before.device != me.device) found(all)
        // The copy of somebody else could never be opened again with this code: it only takes room.
        if (before != null && before.who != card.who) all.filter { it.name.startsWith(CHATS) || it.name.startsWith(FILE) }.forEach { s.drop(it.id) }
        there = null
        e.save { it.copy(attic = true, atticError = "", atticPlace = s.place, atticBefore = "") }
        if (!beside) e.attempt { e.net().dropHalves(but = id) } // only now: before this moment the old code still had to open the old card. At the second place it does so until [saveBeside] has been there
    }

    /** The copy of this phone lies there already, and the code is known: it goes on there, after the person allowed it again or came back to a place of before. */
    suspend fun goOn(s: Shelf): Unit = one.withLock {
        check(known()) { "no copy" }
        val all = s.list(); val st = state()
        if (s.place != e.settings.value.atticPlace || e.tx { kvStarting(HAS) }.isEmpty()) { e.tx { dropKvStarting(HAS) }; found(all) }
        if (s.place.isEmpty()) e.tx { dropKvStarting(OVER) }
        // This phone came back from the other place, and the card here still names the old phone.
        if (st != null) card(s, all)?.let { if (it.half == st.card.half && it.device != st.card.device) write(s, st.card, all) }
        missed()
        e.save { it.copy(attic = true, atticError = "", atticPlace = s.place, atticBefore = "") }
    }

    /** This phone has no way to the place any more, and nothing lies only there: what it knew of it is forgotten. The names and the code stay, for whoever comes back. */
    suspend fun forget(): Unit = one.withLock { e.tx { dropKvStarting(HAS) }; missed() }

    /** There is no second place any more. */
    suspend fun forgetSecond(): Unit = one.withLock { e.tx { dropKvStarting(OVER) }; count(); missed() }

    /**
     * Brings the copy up to date: the chats first, they are small; then the photos and files that are not there yet, the newest first.
     * Goes on where it stopped. False: [more] said that it is enough for now.
     */
    suspend fun save(s: Shelf, more: () -> Boolean = { true }): Boolean = one.withLock {
        val set = e.settings.value
        if (!set.attic || e.signedOut.value > 0 || s.place != set.atticPlace) return true // the last: the person has just chosen another place
        try {
            val done = bring(s, set, more)
            val dead = state()?.tries == 0
            e.save { it.copy(atticError = if (dead) CODE else "") }
            done
        } catch (x: CancellationException) { throw x } catch (x: Exception) {
            val why = why(x)
            // Another phone keeps the copy now: this one stops for good and does not disturb it.
            e.save { it.copy(atticError = why, attic = it.attic && why != MOVED) }
            throw x
        } finally { now.value = null }
    }

    private fun why(x: Exception) = when {
        x is ShelfTrouble && x.why == ShelfTrouble.Why.ASK -> ASK
        x is ShelfTrouble && x.why == ShelfTrouble.Why.FULL -> FULL
        x is Elsewhere -> MOVED
        Trouble.of(x) == Trouble.FULL -> PHONE_FULL
        else -> OTHER
    }

    // ---- the chats at a second place

    private fun beside(s: Settings) = s.attic && s.atticBeside && s.atticPlace.isNotEmpty()

    /** Whether the second place has not got the newest of the chats. */
    suspend fun besideDue(): Boolean {
        val st = state() ?: return false
        val s = e.settings.value
        return beside(s) && (s.atticBesideError.isNotEmpty() || e.tx { newest() } != st.beside || System.currentTimeMillis() - s.atticBesideLast > Engine.DAY)
    }

    /**
     * The card and the chats, laid down at [s] as well; nothing else there is touched. It asks nothing of the first place, and what goes wrong
     * here is written down for itself. [take]: the person wants it although another phone or account of theirs keeps a copy there.
     */
    suspend fun saveBeside(s: Shelf, take: Boolean = false): Unit = one.withLock {
        val set = e.settings.value
        if (!beside(set) || e.signedOut.value > 0 || s.place == set.atticPlace) return
        try {
            val me = e.need()
            val key = e.account.recoveryKey() ?: throw IOException("no key")
            val was = state() ?: return
            val st = sealed(was, key); if (st != was) keep(st)
            val all = s.list(); val there = card(s, all)
            val ours = there == null || there.half == st.card.half || there.who == who(me) && there.device == me.device
            if (!ours && !take) throw Elsewhere()
            if (there != st.card) write(s, st.card, all)
            if (there != null && there.who != who(me)) all.filter { it.name.startsWith(CHATS) || it.name.startsWith(FILE) }.forEach { s.drop(it.id) } // of somebody else, whose card is gone: nothing opens it any more
            val last = lay(s, key, all).last
            if (there == null || there.who == who(me)) adopt(Lying(all))
            state()?.let { keep(it.copy(beside = last)) }; count()
            e.save { it.copy(atticBesideError = "", atticBesideLast = System.currentTimeMillis()) }
            if (there != null && there.half != st.card.half) e.attempt { e.net().dropHalves(but = st.card.half) } // see [begin]
        } catch (x: CancellationException) { throw x } catch (x: Exception) {
            val why = why(x)
            e.save { it.copy(atticBesideError = why, atticBeside = it.atticBeside && why != MOVED) }
            throw x as? IOException ?: IOException(x)
        }
    }

    /** Takes away what this account has at the second place, the chats first and the card last. [lost]: also photos and files that lie nowhere else, the person knows it. */
    suspend fun endBeside(s: Shelf, lost: Boolean = false): Unit = one.withLock {
        if (!lost) onlyThere(first = false).let { if (it.isNotEmpty()) throw OnlyThere(it.size, it.sumOf { f -> f.size }) }
        val all = s.list(); val there = card(s, all)
        if (there == null || there.who == who(e.need())) ours(all).forEach { s.drop(it.id) }
        val some = marks().isNotEmpty()
        e.tx { dropKvStarting(OVER) }; count(); missed()
        if (some) state()?.let { keep(it.copy(whole = false)) } // what lay there goes to the first place now, as far as it has room
    }

    // ---- photos and files at the second place, when the first is full

    /** The second place, open for photos and files. [free]: how much may still go there, null when it does not say. */
    internal class Beyond(val s: Shelf, val lying: Lying) { var asked = false; var free: Long? = null }

    /** Null: there is none, it cannot be reached now, or what lies there is not this very copy. Its chats hold the keys, so without them nothing goes there. */
    private suspend fun beyond(set: Settings, st: State): Beyond? {
        if (!beside(set)) return null
        return try {
            val s = second()?.takeIf { it.place != set.atticPlace } ?: return null
            val all = s.list(); val c = card(s, all)
            if (c == null || c.half != st.card.half || c.device != st.card.device || all.none { it.name.startsWith(CHATS) }) null else Beyond(s, Lying(all))
        } catch (_: IOException) { null }
    }

    private suspend fun marks() = e.tx { kvStarting(OVER) }.associate { it.k.removePrefix(OVER) to it.v.decodeToString() }

    /** What lies at the second place and neither here nor, as far as it is known, at the first: a new phone learns of it so, and so does one that moved. */
    private suspend fun adopt(lying: Lying) {
        val names = state()?.names?.unb64() ?: return
        val rows = e.tx { atticFiles() }.groupBy { it.hash }
        val news = withContext(Dispatchers.IO) { rows.filterValues { !here(it) }.keys.mapNotNull { h -> lying.of(name(names, h), h)?.let { h to it.name } } }
        e.tx { for ((h, n) in news) if (kv(OVER + h) == null && kv(HAS + h).let { it == null || it[0] == GOING.code.toByte() }) put(Kv(OVER + h, (FOUND + n).encodeToByteArray())) }
    }
    private fun here(same: List<AtticFile>) = same.any { it.path != null && it.state == FileState.READY && e.files.file(it.path).exists() }

    /** Writes down how much lies at the second place. */
    private suspend fun count() {
        val st = state() ?: return
        val has = marks().filterValues { !it.startsWith(GOING) }.keys
        val rows = if (has.isEmpty()) emptyList() else e.tx { atticFiles() }.filter { it.hash in has }.distinctBy { it.hash }
        val new = st.copy(over = rows.size, overBytes = rows.sumOf { it.size })
        if (new != st) keep(new)
    }

    /**
     * What this phone laid down at the second place, compared with what lies there: the hashes of what it has, and how many are gone from there.
     * What was deleted here leaves there, too. When the place cannot be asked, everything is taken to be there still: nothing is sent twice for that.
     */
    private suspend fun beyondNow(o: Beyond?, st: State, set: Settings): Pair<Set<String>, Int> {
        val marks = marks(); if (marks.isEmpty()) return emptySet<String>() to 0
        fun taken() = marks.filterValues { !it.startsWith(GOING) }.keys to 0
        if (o == null) return taken()
        val names = st.names.unb64(); val alone = alone()
        val rows = e.tx { atticFiles() }.groupBy { it.hash }
        val good = HashSet<String>(); var lost = 0
        try {
            for ((hash, v) in marks) {
                val same = rows[hash]; val may = alone || !v.startsWith(FOUND)
                if (same == null) {
                    val all = o.lying.named(v.trimStart(FOUND, GOING))
                    if (all.isNotEmpty() && !may) continue
                    all.forEach { o.s.drop(it.id) }; e.tx { dropKv(OVER + hash) }; continue
                }
                val n = name(names, hash); val i = o.lying.of(n, hash)
                val file = same.firstOrNull { here(listOf(it)) }
                if (i == null) { if (file != null) e.tx { dropKv(OVER + hash) } else if (!v.startsWith(GOING)) lost++; continue }
                val wanted = set.atticMedia && (set.atticKeep == Keep.ALL || same.any { it.mine })
                if (!wanted && may && file != null && withContext(Dispatchers.IO) { print(e.files.file(file.path!!)) } == hash) { o.s.drop(i.id); e.tx { dropKv(OVER + hash) }; continue }
                good += hash
                if (v.startsWith(GOING)) e.tx { put(Kv(OVER + hash, (if (i.name == n) n else FOUND + i.name).encodeToByteArray())) }
            }
        } catch (_: IOException) { return taken() }
        return good to lost
    }

    /** One file to the second place, unless it lies there already. False: it arrived otherwise than it should. Throws [ShelfTrouble.Why.FULL] before the place is quite full: the person's mail may live there. */
    private suspend fun beyondPut(o: Beyond, n: String, f: AtticFile, file: File, going: (Long) -> Unit): Boolean {
        o.lying.of(n, f.hash)?.takeIf { it.print == f.hash }?.let { i -> e.tx { put(Kv(OVER + f.hash, (if (kv(OVER + f.hash) != null && i.name == n) n else FOUND + i.name).encodeToByteArray())); dropKv(HAS + f.hash) }; return true }
        if (!o.asked) { o.free = o.s.room()?.let { r -> r.all?.let { it - r.used } }; o.asked = true }
        o.free?.let { if (it - f.size < SPARE) throw ShelfTrouble(ShelfTrouble.Why.FULL, "", o.s.place) }
        e.tx { put(Kv(OVER + f.hash, "$GOING$n".encodeToByteArray())) }
        val up = o.s.put(n, file, going); o.free = o.free?.minus(f.size)
        if (up.print.isNotEmpty() && up.print != f.hash) { odd += f.hash; o.s.drop(up.id); e.tx { dropKv(OVER + f.hash) }; return false }
        e.tx { put(Kv(OVER + f.hash, n.encodeToByteArray())); dropKv(HAS + f.hash) }
        o.lying.named(n).filter { it.id != up.id }.forEach { o.s.drop(it.id) }
        return true
    }

    /** What lies there already counts as put there by somebody else. */
    private suspend fun found(all: List<Shelf.Item>) {
        val names = state()?.names?.unb64() ?: return
        val lying = Lying(all)
        e.tx {
            kvStarting(HAS).forEach { val v = it.v.decodeToString(); if (v[0] != FOUND && v[0] != GOING) put(Kv(it.k, (FOUND + v).encodeToByteArray())) }
            kvStarting(OVER).forEach { val v = it.v.decodeToString(); if (v[0] != FOUND && v[0] != GOING) put(Kv(it.k, (FOUND + v).encodeToByteArray())) }
            for (f in atticFiles()) { val i = lying.of(name(names, f.hash), f.hash) ?: continue; put(Kv(HAS + f.hash, (FOUND + i.name).encodeToByteArray())) }
        }
    }

    private class Elsewhere : IOException("kept by another phone")

    private suspend fun bring(s: Shelf, set: Settings, more: () -> Boolean): Boolean {
        val me = e.need()
        var st = state() ?: throw IOException("no state")
        val all = s.list()
        val card = card(s, all)
        if (card != null && (card.who != who(me) || card.device != me.device)) throw Elsewhere()
        val key = e.account.recoveryKey() ?: throw IOException("no key")
        st = sealed(st, key)
        if (card != st.card) write(s, st.card, all)
        e.attempt { st = st.copy(tries = e.net().halfLeft(st.card.half) ?: 0) }
        keep(st)

        val two = beside(set)
        /** Asked once, and only when something lies there or has to go there. */
        var asked = false; var over: Beyond? = null
        suspend fun over(): Beyond? { if (!asked) { over = beyond(set, st); asked = true }; return over }
        val marked = marks().isNotEmpty()
        val (known, lostThere) = if (marked && set.atticPlace.isNotEmpty()) beyondNow(over(), st, set) else emptySet<String>() to 0
        val plan = plan(all, st, set, known)
        /** The first place has no room any more. */
        var full: ShelfTrouble? = null; var chatsBehind = false
        try {
            try { st = chats(s, st, key, all); clear(s, plan) } catch (x: ShelfTrouble) {
                // No room even for the chats. What the person does not want there any more makes some.
                if (x.why != ShelfTrouble.Why.FULL || plan.drop.isEmpty()) throw x
                clear(s, plan); st = chats(s, st, key, all)
            }
        } catch (x: ShelfTrouble) { if (x.why != ShelfTrouble.Why.FULL || !two) throw x; full = x; chatsBehind = true } // the chats lie at the second place, and photos can go on there

        val sum = plan.go.sumOf { it.second.size }; var gone = 0L
        var stopped = false; var both = false; var moved = false; var stuck: ShelfTrouble? = null
        val good = plan.good
        // Photos never take the last room at the first place: the chats of tomorrow need it. Without a second place it is filled as before.
        var free = if (!two || plan.go.isEmpty() || full != null) null else try { s.room()?.let { r -> r.all?.let { it - r.used - maxOf(LEAST, 3 * all.filter { i -> i.name.startsWith(CHATS) }.maxOfOrNull { i -> i.size }.let { m -> m ?: 0 }) } } } catch (_: IOException) { null }
        for ((n, f) in plan.go) {
            if (!more()) { stopped = true; break }
            val file = e.files.file(f.path!!)
            if (!file.exists() || f.hash in odd) continue // deleted a moment ago
            now.value = Now(gone, sum, true)
            if (full == null && (free == null || free >= f.size || over() == null)) try {
                e.tx { put(Kv(HAS + f.hash, "$GOING$n".encodeToByteArray())) } // before it goes: whatever breaks here, it is known whose it is
                val up = s.put(n, file) { now.value = Now(gone + it, sum, true) }
                gone += f.size; free = free?.minus(f.size)
                if (up.print.isNotEmpty() && up.print != f.hash) { odd += f.hash; s.drop(up.id); continue }
                good[f.hash] = up
                e.tx { put(Kv(HAS + f.hash, n.encodeToByteArray())) }
                plan.lying.named(n).filter { it.id != up.id }.forEach { s.drop(it.id) } // the damaged one it takes the place of
                continue
            } catch (x: ShelfTrouble) { if (x.why != ShelfTrouble.Why.FULL) throw x; full = x }
            val o = over()
            if (o == null) { stuck = full; break }
            try { if (beyondPut(o, n, f, file) { now.value = Now(gone + it, sum, true) }) moved = true; gone += f.size }
            catch (x: IOException) {
                both = x is ShelfTrouble && x.why == ShelfTrouble.Why.FULL
                stuck = full ?: ShelfTrouble(ShelfTrouble.Why.FULL, "", s.place)
                if (!both) { val why = why(x); e.save { it.copy(atticBesideError = why) } } // it is the second place that needs help
                break
            }
        }
        // What nobody knows the fingerprint of may be damaged there. It is read once; if it is not what it should be, it is laid down anew the next time.
        for ((hash, i) in good.filterValues { it.print.isEmpty() }) {
            if (!more()) { stopped = true; break }
            val now = s.read(i)
            if (now?.print == hash) good[hash] = now else if (now == null || now.print.isNotEmpty()) { good -= hash; stopped = true }
        }
        there = Lying(good.values.toList()); looked = e.now()
        if (moved) { beyond = null; lookedBeyond = 0 }
        // The first files at the second place: the chats say so from now on, for a new phone that begins at the first.
        if (moved && !marked && !chatsBehind) e.attempt { st = chats(s, st, key, s.list()) }
        val room = try { s.room() } catch (_: IOException) { null }
        // The chats did not find room at the first place: it stays behind, whatever became of the photos.
        val end = stuck ?: full.takeIf { chatsBehind }
        keep(st.copy(files = good.size, bytes = good.values.sumOf { it.size }, whole = !stopped && end == null, listed = true, lost = plan.lost + lostThere, used = room?.used ?: 0, room = room?.all ?: -1, full = both)); count()
        if (end != null) throw end
        return !stopped
    }

    /** The chats, checked when they have arrived. The last [KEPT] copies stay. */
    private suspend fun chats(s: Shelf, was: State, key: String, all: List<Shelf.Item>): State {
        now.value = Now(0, 0, false)
        val up = lay(s, key, all) { done, size -> now.value = Now(done, size, false) }
        val st = was.copy(last = up.last, whole = false, chats = up.name, print = up.print).also { keep(it) }
        e.save { it.copy(atticLast = System.currentTimeMillis()) }
        return st
    }

    /** The card with the present recovery key in it. */
    private fun sealed(st: State, key: String) = if (st.sealed == mark(key)) st else st.copy(sealed = mark(key), card = st.card.copy(seal = seal(st.lock.unb64(), key, st.card.who)))

    /** The chats as they lie there now. [last]: the number of the newest message in them. */
    private class Laid(val name: String, val print: String, val last: Long)

    private suspend fun lay(s: Shelf, key: String, all: List<Shelf.Item>, going: (Long, Long) -> Unit = { _, _ -> }): Laid {
        val last = e.tx { newest() }
        val aside = File.createTempFile(Archive.ASIDE, ".tmp", e.files.dir.parentFile)
        try {
            withContext(Dispatchers.IO) { aside.outputStream().use { Archive(e).write(it, key.encodeToByteArray(), media = false) } }
            val mark = withContext(Dispatchers.IO) { print(aside) }
            val up = s.put(CHATS + "%013d".format(e.now()), aside) { going(it, aside.length()) }
            if (up.size != aside.length() || up.print.isNotEmpty() && up.print != mark) { s.drop(up.id); throw IOException("the copy of the chats did not arrive whole") }
            all.filter { it.name.startsWith(CHATS) }.sortedByDescending { it.name }.drop(KEPT - 1).forEach { s.drop(it.id) }
            return Laid(up.name, mark, last)
        } finally { aside.delete() }
    }

    /** [good]: what lies there whole, by its hash. [go]: what is still missing there, the newest first. [drop]: what leaves; with its hash when nothing of it stays. */
    private class Plan(val lying: Lying, val good: HashMap<String, Shelf.Item>, val go: List<Pair<String, AtticFile>>, val drop: List<Pair<String?, Shelf.Item>>, val lost: Int)

    /** [beyond]: what lies at the second place, and does not have to go to the first. */
    private suspend fun plan(all: List<Shelf.Item>, st: State, set: Settings, beyond: Set<String>): Plan {
        val names = st.names.unb64()
        val lying = Lying(all)
        val rows = e.tx { atticFiles() }.groupBy { it.hash }
        val has = e.tx { kvStarting(HAS) }.associate { it.k.removePrefix(HAS) to it.v.decodeToString() }
        val alone = alone()
        /** Whether this phone may take away what it knows under [hash]: it put it there itself, or the person has no other phone that could need it. */
        fun may(hash: String) = has[hash]?.startsWith(FOUND) != true || alone
        val good = HashMap<String, Shelf.Item>(); val go = ArrayList<Pair<String, AtticFile>>(); val drop = ArrayList<Pair<String?, Shelf.Item>>()
        val news = HashMap<String, String>(); var lost = 0
        withContext(Dispatchers.IO) {
            for ((hash, same) in rows) {
                val n = name(names, hash)
                val here = same.firstOrNull { it.path != null && it.state == FileState.READY && e.files.file(it.path).exists() }
                val wanted = set.atticMedia && (set.atticKeep == Keep.ALL || same.any { it.mine })
                val item = lying.of(n, hash)
                if (item == null) {
                    if (hash in beyond) continue
                    if (here == null) { if (has[hash]?.startsWith(GOING) == false) lost++ } else if (wanted) go += n to here
                    continue
                }
                // What lies only there stays, whatever was chosen. What is here leaves only when it is here whole.
                if (!wanted && here != null && may(hash) && (hash in has || item.name == n) && print(e.files.file(here.path!!)) == hash) { drop += hash to item; continue }
                good[hash] = item
                if (has[hash]?.startsWith(GOING) != false) news[hash] = if (item.name == n) n else FOUND + item.name
                if (item.name == n && may(hash)) lying.named(n).filter { it.id != item.id }.forEach { drop += null to it } // one is enough
            }
        }
        // What was deleted here leaves the cloud, too.
        val over = has.filter { (hash, _) -> hash !in rows }
        val away = ArrayList<String>()
        for ((hash, v) in over) {
            val there = lying.named(v.trimStart(FOUND, GOING))
            if (there.isEmpty()) away += hash else if (may(hash)) there.forEach { drop += hash to it }
        }
        // The first time with this version it was not written down yet what this phone put there. The older one left nothing there but that.
        if (!st.listed && st.whole) { val known = rows.keys.mapTo(HashSet()) { name(names, it) }; val used = good.values.mapTo(HashSet()) { it.id }; all.filter { it.name.startsWith(FILE) && it.name !in known && it.id !in used }.forEach { drop += null to it } }
        e.tx { news.forEach { (hash, n) -> put(Kv(HAS + hash, n.encodeToByteArray())) }; away.forEach { dropKv(HAS + it) } }
        return Plan(lying, good, go.sortedByDescending { it.second.id }, drop, lost)
    }

    private suspend fun clear(s: Shelf, p: Plan) = p.drop.forEach { (hash, i) -> s.drop(i.id); if (hash != null) e.tx { dropKv(HAS + hash) } }

    /** No other phone belongs to this account, as far as this one knows. */
    private suspend fun alone() = e.me.value.let { me -> me == null || e.tx { devices(me.id) }.none { it.device != me.device } }

    /** Files that lie nowhere but in the cloud, as far as this phone knows. [first], [second]: at which of the two places. */
    suspend fun onlyThere(first: Boolean = true, second: Boolean = true): List<AtticFile> {
        val rows = e.tx {
            fun known(p: String) = kvStarting(p).filter { it.v[0] != GOING.code.toByte() }.mapTo(HashSet()) { it.k.removePrefix(p) }
            val one = known(HAS); val two = known(OVER)
            val has = if (first && second) one + two else if (first) one - two else two - one
            atticFiles().filter { it.hash in has }
        }.groupBy { it.hash }
        return withContext(Dispatchers.IO) { rows.values.filter { !here(it) }.map { it.first() } }
    }

    /** Files would be lost for this phone: they lie only there. */
    class OnlyThere(val files: Int, val bytes: Long) : IOException("only_there")

    /** Switches the copy off. [erase] takes everything away there as well, and then what the service holds for it; [lost]: also what lies only there, the person knows it. */
    suspend fun end(s: Shelf?, erase: Boolean, lost: Boolean = false): Unit = one.withLock {
        if (erase) {
            val to = s ?: throw ShelfTrouble(ShelfTrouble.Why.ASK)
            if (!lost) onlyThere().let { if (it.isNotEmpty()) throw OnlyThere(it.size, it.sumOf { f -> f.size }) }
            val all = to.list()
            ours(all).forEach { to.drop(it.id) }
            e.attempt { e.net().dropHalves() }
            e.tx { dropKv(KEY); dropKvStarting(HAS); dropKvStarting(OVER) }
            e.save { it.copy(atticMail = "") }
        }
        there = null; beyond = null
        e.save { it.copy(attic = false, atticError = "", atticLast = if (erase) 0 else it.atticLast) }
    }

    /** The chats go first and the card last: whatever breaks here, what is left can still be found and taken away. */
    private fun ours(all: List<Shelf.Item>) = all.sortedBy { if (it.name.startsWith(CHATS)) 0 else if (it.name.startsWith(FILE)) 1 else 2 }

    // ---- the way back

    /** The code was wrong; [left] more tries. 0: the code opens nothing any more, only the recovery key does. */
    class WrongCode(val left: Int) : IOException("wrong_code")

    /** On a phone without an account: opens the copy with the code. Throws "nothing" when there is none. */
    suspend fun open(s: Shelf, door: ServerRef, code: String): Me = one.withLock {
        val all = s.list()
        val c = card(s, all) ?: throw IllegalStateException("nothing")
        val slow = slow(code, c.salt.unb64())
        val half = try { e.account.openHalf(door, c.half, part(slow, PROOF)) } catch (x: Refused) {
            throw when { x.status == 403 -> WrongCode(runCatching { x.detail!!.jsonObject["left"]!!.jsonPrimitive.int }.getOrDefault(0)); x.status == 404 -> WrongCode(0); else -> x }
        }
        val key = runCatching { AesGcmJce(lock(slow, half)).decrypt(c.seal.unb64(), c.who.encodeToByteArray()).decodeToString() }.getOrNull() ?: throw IllegalArgumentException("wrong_file")
        back(s, all, c, key)
    }

    /** The same with the 30 letters, for whoever forgot the code. */
    suspend fun openWithKey(s: Shelf, typed: String): Me = one.withLock {
        val all = s.list()
        if (all.none { it.name.startsWith(CHATS) }) throw IllegalStateException("nothing")
        back(s, all, card(s, all), typed)
    }

    private suspend fun back(s: Shelf, all: List<Shelf.Item>, c: Card?, key: String): Me {
        check(e.me.value == null) { "already_joined" }
        val copies = all.filter { it.name.startsWith(CHATS) }.sortedByDescending { it.name }
        if (copies.isEmpty()) throw IllegalStateException("nothing")
        returning = true
        try {
            var why: Exception? = null
            for (i in copies) {
                val aside = File.createTempFile(Archive.ASIDE, ".tmp", e.files.dir.parentFile)
                try {
                    now.value = Now(0, i.size, false)
                    s.get(i, aside) { now.value = Now(it, i.size, false) }
                    val me = withContext(Dispatchers.IO) { aside.inputStream().use { e.account.restore(it, key) } }
                    val st = state()
                    // The account could be entered: this phone goes on with the copy where the old one stopped.
                    if (me.device > 0 && st != null) {
                        val card = (c ?: st.card).copy(who = who(me), device = me.device)
                        keep(st.copy(card = card, listed = true))
                        val other = e.settings.value.atticBefore.let { it.isNotEmpty() && it != s.place }
                        if (other) e.tx { dropKvStarting(HAS) } // it says what lies at the place of before, and that is not this one
                        if (other || s.place.isEmpty()) e.tx { dropKvStarting(OVER) } // the same for the second place: it is the first one now
                        found(all) // the old phone may still be in use, and rely on what lies there
                        e.save { it.copy(attic = true, atticPlace = s.place, atticBefore = if (other) it.atticBefore else "", atticMedia = it.atticMedia, atticLast = i.name.removePrefix(CHATS).toLongOrNull() ?: 0, atticError = "") }
                        e.attempt { write(s, card, all) }
                    }
                    return me
                } catch (x: IllegalArgumentException) { why = why ?: x } // damaged, or locked with an older key: the one before it may be whole
                finally { aside.delete() }
            }
            throw why!!
        } finally { now.value = null; returning = false }
    }

    // ---- photos and files from there

    /** Where a file lies: at the first place, or at the [second]. */
    internal class Spot(val item: Shelf.Item, val second: Boolean)

    /**
     * Where a file lies in the person's cloud, or null. Asks for the list once, and again only after a while. Also after the copy was
     * switched off here, for what this phone knows to lie there. Throws when it lies there and the cloud cannot be asked now.
     */
    internal suspend fun find(hash: String): Spot? {
        if (returning) one.withLock { }
        if (hash.isEmpty()) return null
        val over = e.tx { kv(OVER + hash) }?.let { it[0] != GOING.code.toByte() } == true
        var why: IOException? = null
        if (over) try { beyond(hash)?.let { return Spot(it, true) } } catch (x: IOException) { why = x }
        try { first(hash)?.let { return Spot(it, false) } } catch (x: IOException) { why = why ?: x }
        why?.let { throw it }
        return null
    }

    private suspend fun beyond(hash: String): Shelf.Item? {
        val n = name((state() ?: return null).names.unb64(), hash)
        beyond?.let { it.of(n, hash)?.let { i -> return i }; if (e.now() - lookedBeyond < AGAIN) return null }
        return Lying(atSecond { it.list() }).also { beyond = it; lookedBeyond = e.now() }.of(n, hash)
    }

    private suspend fun first(hash: String): Shelf.Item? {
        val known = e.tx { kv(HAS + hash) }?.let { it[0] != GOING.code.toByte() } == true
        if (!known && !e.settings.value.attic) return null
        val n = name((state() ?: return null).names.unb64(), hash)
        there?.let { it.of(n, hash)?.let { i -> return i }; if (e.now() - looked < AGAIN) return null }
        return try {
            val s = shelf() ?: if (known) throw ShelfTrouble(ShelfTrouble.Why.ASK) else return null
            Lying(s.list()).also { there = it; looked = e.now() }.of(n, hash)
        } catch (x: IOException) { if (known) throw x else null }
    }

    /** It was not there after all: the lists are read anew at the next question. */
    internal fun missed() { there = null; looked = 0; beyond = null; lookedBeyond = 0 }

    /** Why nothing can leave this phone now. */
    class NoCopy(val why: String) : IOException("no_copy $why")

    /**
     * For [Space]: the question whether a file lies in the cloud whole, so that this phone does not need it. Each is asked for anew, at the
     * moment it is about to go. Throws [NoCopy] when there is no copy of this phone that a new phone could be set up from.
     */
    internal suspend fun <T> relying(s: Shelf, work: suspend (Sure) -> T): T {
        if (!one.tryLock()) throw NoCopy(BUSY) // a copy is being made, which can take minutes
        return try { rely(s, work) } finally { one.unlock() }
    }

    private suspend fun <T> rely(s: Shelf, work: suspend (Sure) -> T): T {
        val me = e.need()
        val st = state()
        if (!e.settings.value.attic || st == null) throw NoCopy(OFF)
        if (s.place != e.settings.value.atticPlace) throw NoCopy(OLD)
        if (st.tries == 0) throw NoCopy(CODE)
        val all = s.list()
        val card = card(s, all) ?: throw NoCopy(OLD)
        if (card != st.card || card.who != who(me) || card.device != me.device) throw NoCopy(MOVED)
        // The keys of the files stand in the chats: without a whole copy of those, locked with the present key, a file there opens nothing.
        if (st.sealed != mark(e.account.recoveryKey() ?: throw NoCopy(OFF)) || st.print.isEmpty()) throw NoCopy(OLD)
        val chats = all.firstOrNull { it.name == st.chats && it.print == st.print } ?: throw NoCopy(OLD)
        // Google works out the fingerprint each time the list is asked for. Another place may only remember what was read there once: it is asked like for each file.
        if (s.place.isNotEmpty() && s.pin(chats.id)?.print != st.print) throw NoCopy(OLD)
        val set = e.settings.value
        return work(Sure(s, st, Lying(all), if (e.tx { kvStarting(OVER) }.isEmpty()) null else beyond(set, st)))
    }

    internal inner class Sure(private val s: Shelf, private val st: State, private val lying: Lying, private val over: Beyond?) {
        private val names = st.names.unb64()
        private fun whole(f: FileRow, l: Lying?) = l?.of(name(names, f.hash), f.hash)?.takeIf { it.print == f.hash && it.size > 0 && it.size == e.files.file(f.path!!).length() }
        /** By the list. [message]: its number, for the copy of the chats has to know it. */
        fun looks(f: FileRow, message: Long): Shelf.Item? = if (f.hash.isEmpty() || message > st.last || f.path == null) null else whole(f, lying) ?: whole(f, over?.lying)
        /** Asked at the place itself, for this one file. */
        suspend fun certain(f: FileRow, message: Long): Boolean {
            val i = looks(f, message) ?: return false
            val first = whole(f, lying) != null; val key = if (first) HAS else OVER
            val now = (if (first) s else over!!.s).pin(i.id) ?: return false
            if (now.print != f.hash || now.size != e.files.file(f.path!!).length()) return false
            e.tx { if (kv(key + f.hash) == null) put(Kv(key + f.hash, (if (i.name == name(names, f.hash)) i.name else FOUND + i.name).encodeToByteArray())) }
            return true
        }
    }

    internal suspend fun load(i: Spot, to: File, coming: (Long) -> Unit) =
        if (i.second) atSecond { it.get(i.item, to, coming) } else (shelf() ?: throw ShelfTrouble(ShelfTrouble.Why.ASK)).get(i.item, to, coming)

    /** Asks the second place. When the person has to allow it again, it is said that it is that one, see [BEYOND]. */
    private suspend fun <T> atSecond(ask: suspend (Shelf) -> T): T = try { ask(second() ?: throw ShelfTrouble(ShelfTrouble.Why.ASK)) } catch (x: ShelfTrouble) { throw if (x.why == ShelfTrouble.Why.ASK) ShelfTrouble(x.why, BEYOND, x.place) else x }

    // ---- the card

    private suspend fun card(s: Shelf, all: List<Shelf.Item>): Card? {
        for (i in all.filter { it.name == CARD && it.size < 10_000 }) {
            val f = File.createTempFile(Archive.ASIDE, ".tmp", e.files.dir.parentFile)
            try { s.get(i, f); json.decodeFromString(Card.serializer(), f.readText()).let { return it } } catch (_: IllegalArgumentException) { /* no card */ } finally { f.delete() }
        }
        return null
    }

    /** The new one first, then the old ones go: there is never none. */
    private suspend fun write(s: Shelf, c: Card, all: List<Shelf.Item>) {
        val f = File.createTempFile(Archive.ASIDE, ".tmp", e.files.dir.parentFile)
        try { f.writeText(json.encodeToString(Card.serializer(), c)); s.put(CARD, f) } finally { f.delete() }
        all.filter { it.name == CARD }.forEach { s.drop(it.id) }
    }

    private fun seal(lock: ByteArray, key: String, who: String) = AesGcmJce(lock).encrypt(key.encodeToByteArray(), who.encodeToByteArray()).b64()

    companion object {
        const val KEY = "attic"
        /** What stands in a [ShelfTrouble] of the second place. */
        internal const val BEYOND = "beyond"
        /** What lies there, by the hash of the file: the name it has there, with [FOUND] before it when another phone may rely on it. */
        internal const val HAS = "atticHas/"
        /** The same for the second place, where photos and files go on when the first is full. */
        internal const val OVER = "atticOver/"
        private const val FOUND = '='
        /** Before the name while the file is still on its way. */
        private const val GOING = '+'
        /** Wrong codes the service allows. */
        const val TRIES = 10
        const val DIGITS = 6
        const val ASK = "ask"; const val FULL = "full"; const val PHONE_FULL = "phone_full"; const val MOVED = "moved"; const val CODE = "code"; const val OTHER = "other"
        /** Reasons of [NoCopy] beside those: there is no copy; the last one is not whole or older than the recovery key; one is being made. */
        const val OFF = "off"; const val OLD = "old"; const val BUSY = "busy"
        internal const val CARD = "key"; internal const val CHATS = "chats-"; internal const val FILE = "f-"
        private const val KEPT = 2
        /** So much stays free at the second place, for whatever else the person keeps there; and so much at the first, for the chats. */
        const val SPARE = 1L shl 30
        private const val LEAST = 64L shl 20
        private const val AGAIN = 600_000L
        private val PROOF = "attic proof".encodeToByteArray()
        private val LOCK = "attic lock".encodeToByteArray()

        /** An account id says nothing by itself; still it is not written down in somebody else's house. */
        internal fun who(me: Me) = MessageDigest.getInstance("SHA-256").digest("attic|${me.id}".encodeToByteArray()).copyOf(16).b64()
        internal fun name(names: ByteArray, hash: String) = FILE + Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(names, "HmacSHA256")); doFinal(hash.encodeToByteArray()) }.copyOf(20).b64()
        /** The fingerprint of a file as it lies here: the same as [FileRow.hash] and [Shelf.Item.print]. */
        fun print(f: File) = MessageDigest.getInstance("SHA-256").also { sha -> f.inputStream().use { s -> val b = ByteArray(1 shl 16); while (true) { val n = s.read(b); if (n < 0) break; sha.update(b, 0, n) } } }.digest().b64()
        private fun mark(key: String) = MessageDigest.getInstance("SHA-256").digest("attic mark|$key".encodeToByteArray()).copyOf(8).b64()
        private fun part(slow: ByteArray, what: ByteArray) = Hkdf.computeHkdf("HmacSha256", slow, ByteArray(0), what, 32)
        private fun lock(slow: ByteArray, half: ByteArray) = Hkdf.computeHkdf("HmacSha256", slow + half, ByteArray(0), LOCK, 32)

        /** The digits of every script count, spaces do not. */
        fun digits(typed: String) = typed.mapNotNull { Character.digit(it, 10).takeIf { d -> d >= 0 } }.joinToString("")
        /** Codes that are tried first by whoever wants in. */
        fun plain(code: String) = code.toSet().size < 3 || code.zipWithNext().all { (a, b) -> b - a == 1 } || code.zipWithNext().all { (a, b) -> a - b == 1 }

        private suspend fun slow(code: String, salt: ByteArray): ByteArray = withContext(Dispatchers.Default) {
            val d = digits(code)
            require(d.length == DIGITS) { "code" }
            val spec = PBEKeySpec(d.toCharArray(), salt, 600_000, 256)
            try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
        }
    }
}
