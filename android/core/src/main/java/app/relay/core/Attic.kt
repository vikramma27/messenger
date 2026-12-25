package app.relay.core

import com.google.crypto.tink.subtle.AesGcmJce
import com.google.crypto.tink.subtle.Hkdf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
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
    data class Item(val id: String, val name: String, val size: Long)
    /** All of them, the newest first. */
    suspend fun list(): List<Item>
    /** The file is there whole or not at all. [going] hears how many bytes have gone up. */
    suspend fun put(name: String, file: File, going: (Long) -> Unit = {}): Item
    /** Adds to [to] what is still missing there. [coming] hears how many bytes are here. */
    suspend fun get(item: Item, to: File, coming: (Long) -> Unit = {})
    suspend fun drop(id: String)
}

/** Why the person's own cloud did not take or give something. No connection is an ordinary [IOException]. */
class ShelfTrouble(val why: Why, detail: String = "") : IOException("shelf ${why.name.lowercase()} $detail".trim()) {
    /** ASK: the person has to allow it again. FULL: no room there. BUSY: later. GONE: this file is not there. */
    enum class Why { ASK, FULL, BUSY, GONE }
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
 * One phone writes. Another phone of the person can take it over; the first one notices and stops.
 */
class Attic(private val e: Engine) {
    /** Set by the app: the way to the person's cloud. Null: never chosen, or this phone has none. */
    @Volatile var shelf: suspend () -> Shelf? = { null }

    /** How far a copy, or the way back, has come. [files]: photos and files; else the chats. */
    data class Now(val done: Long, val all: Long, val files: Boolean)
    val now = MutableStateFlow<Now?>(null)

    enum class Found { NOTHING, MINE, OTHER_PHONE, OTHER_ACCOUNT }

    /** Beside the copy. Everybody who can open the cloud can read this, and it opens nothing. */
    @Serializable internal data class Card(val v: Int = 1, val who: String, val device: Int, val half: String, val salt: String, val seal: String)
    /** On the phone, and in the copy itself. [lock]: from the code and the half; [names]: the key of the files' names. */
    @Serializable internal data class State(val names: String, val lock: String, val card: Card, val sealed: String, val files: Int = 0, val bytes: Long = 0, val tries: Int = TRIES, val last: Long = 0, val whole: Boolean = false)

    private val one = Mutex()
    @Volatile private var there: Map<String, Shelf.Item>? = null
    /** The way back is still on: who asks for a photo meanwhile waits until it is known where they lie. */
    @Volatile private var returning = false
    private var looked = 0L

    /** Whether this phone has a copy there that it goes on with. */
    suspend fun known(): Boolean = state() != null
    internal suspend fun state(): State? = e.tx { kv(KEY) }?.let { runCatching { json.decodeFromString(State.serializer(), it.decodeToString()) }.getOrNull() }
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
        else -> { val me = e.me.value; if (me == null || c.who != who(me)) Found.OTHER_ACCOUNT else if (c.device != me.device) Found.OTHER_PHONE else Found.MINE }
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
        keep(State(state()?.names ?: randomBytes(32).b64(), lock.b64(), card, mark(key)))
        // The copy of somebody else could never be opened again with this code: it only takes room.
        if (before != null && before.who != card.who) all.filter { it.name.startsWith(CHATS) || it.name.startsWith(FILE) }.forEach { s.drop(it.id) }
        there = null
        e.save { it.copy(attic = true, atticError = "") }
        e.attempt { e.net().dropHalves(but = id) } // only now: before this moment the old code still had to open the old card
    }

    /**
     * Brings the copy up to date: the chats first, they are small; then the photos and files that are not there yet, the newest first.
     * Goes on where it stopped. False: [more] said that it is enough for now.
     */
    suspend fun save(s: Shelf, more: () -> Boolean = { true }): Boolean = one.withLock {
        val set = e.settings.value
        if (!set.attic || e.signedOut.value > 0) return true
        try {
            val done = bring(s, set.atticMedia, more)
            val dead = state()?.tries == 0
            e.save { it.copy(atticError = if (dead) CODE else "") }
            done
        } catch (x: CancellationException) { throw x } catch (x: Exception) {
            val why = when {
                x is ShelfTrouble && x.why == ShelfTrouble.Why.ASK -> ASK
                x is ShelfTrouble && x.why == ShelfTrouble.Why.FULL -> FULL
                x is Elsewhere -> MOVED
                Trouble.of(x) == Trouble.FULL -> PHONE_FULL
                else -> OTHER
            }
            // Another phone keeps the copy now: this one stops for good and does not disturb it.
            e.save { it.copy(atticError = why, attic = it.attic && why != MOVED) }
            throw x
        } finally { now.value = null }
    }

    private class Elsewhere : IOException("kept by another phone")

    private suspend fun bring(s: Shelf, media: Boolean, more: () -> Boolean): Boolean {
        val me = e.need()
        var st = state() ?: throw IOException("no state")
        val all = s.list()
        val card = card(s, all)
        if (card != null && (card.who != who(me) || card.device != me.device)) throw Elsewhere()
        val key = e.account.recoveryKey() ?: throw IOException("no key")
        // A new recovery key was made, or somebody removed the card at Google.
        if (st.sealed != mark(key)) st = st.copy(sealed = mark(key), card = st.card.copy(seal = seal(st.lock.unb64(), key, st.card.who)))
        if (card != st.card) write(s, st.card, all)
        e.attempt { st = st.copy(tries = e.net().halfLeft(st.card.half) ?: 0) }
        keep(st)

        now.value = Now(0, 0, false)
        val last = e.tx { newest() }
        val aside = File.createTempFile(Archive.ASIDE, ".tmp", e.files.dir.parentFile)
        try {
            withContext(Dispatchers.IO) { aside.outputStream().use { Archive(e).write(it, key.encodeToByteArray(), media = false) } }
            s.put(CHATS + "%013d".format(e.now()), aside) { now.value = Now(it, aside.length(), false) }
        } finally { aside.delete() }
        val at = System.currentTimeMillis()
        st = st.copy(last = last, whole = false).also { keep(it) }
        e.save { it.copy(atticLast = at) }
        all.filter { it.name.startsWith(CHATS) }.sortedByDescending { it.name }.drop(KEPT - 1).forEach { s.drop(it.id) }

        val names = st.names.unb64()
        val wanted = if (media) e.tx { atticFiles() } else emptyList()
        val map = HashMap<String, Shelf.Item>()
        for (i in all) if (i.name.startsWith(FILE)) { if (map.putIfAbsent(i.name, i) != null) s.drop(i.id) }
        val named = wanted.sortedBy { it.path != null && it.state == FileState.READY }.associateBy { name(names, it.hash) } // of two with the same content the one that is here
        val go = named.filter { (n, f) -> n !in map && f.path != null && f.state == FileState.READY }.toList().sortedByDescending { it.second.id }
        val sum = go.sumOf { it.second.size }; var gone = 0L
        var stopped = false
        for ((n, f) in go) {
            if (!more()) { stopped = true; break }
            val file = e.files.file(f.path!!)
            if (!file.exists()) continue // deleted a moment ago
            now.value = Now(gone, sum, true)
            map[n] = s.put(n, file) { now.value = Now(gone + it, sum, true) }
            gone += f.size
        }
        // What was deleted here leaves the cloud, too.
        for ((n, i) in map.entries.toList()) if (n !in named) { s.drop(i.id); map.remove(n) }
        there = map; looked = e.now()
        keep(st.copy(files = map.size, bytes = map.values.sumOf { it.size }, whole = !stopped))
        return !stopped
    }

    /** Switches the copy off. [erase] takes everything away there as well, and then what the service holds for it. */
    suspend fun end(s: Shelf?, erase: Boolean): Unit = one.withLock {
        if (erase) {
            val to = s ?: throw ShelfTrouble(ShelfTrouble.Why.ASK)
            val all = to.list()
            // The chats go first and the card last: whatever breaks here, what is left can still be found and taken away.
            all.sortedBy { if (it.name.startsWith(CHATS)) 0 else if (it.name.startsWith(FILE)) 1 else 2 }.forEach { to.drop(it.id) }
            e.attempt { e.net().dropHalves() }
            e.tx { dropKv(KEY) }
            e.save { it.copy(atticMail = "") }
        }
        there = null
        e.save { it.copy(attic = false, atticError = "", atticLast = if (erase) 0 else it.atticLast) }
    }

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
                        keep(st.copy(card = card))
                        e.save { it.copy(attic = true, atticMedia = it.atticMedia, atticLast = i.name.removePrefix(CHATS).toLongOrNull() ?: 0, atticError = "") }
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

    /** Where a file lies in the person's cloud, or null. Asks for the list once, and again only after a while. */
    internal suspend fun find(hash: String): Shelf.Item? {
        if (returning) one.withLock { }
        if (hash.isEmpty() || !e.settings.value.attic) return null
        val n = name((state() ?: return null).names.unb64(), hash)
        there?.let { it[n]?.let { i -> return i }; if (e.now() - looked < AGAIN) return null }
        return try {
            val s = shelf() ?: return null
            s.list().filter { it.name.startsWith(FILE) }.associateBy { it.name }.also { there = it; looked = e.now() }[n]
        } catch (x: IOException) { null }
    }

    /** Those of [hashes] that lie there for certain. Asks nobody: what is not known at this moment is not certain. */
    internal suspend fun sure(hashes: List<String>): Set<String> {
        val t = there.takeIf { e.settings.value.attic } ?: return emptySet()
        val names = (state() ?: return emptySet()).names.unb64()
        return hashes.filter { it.isNotEmpty() && name(names, it) in t }.toSet()
    }

    internal suspend fun load(i: Shelf.Item, to: File, coming: (Long) -> Unit) = (shelf() ?: throw ShelfTrouble(ShelfTrouble.Why.ASK)).get(i, to, coming)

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
        /** Wrong codes the service allows. */
        const val TRIES = 10
        const val DIGITS = 6
        const val ASK = "ask"; const val FULL = "full"; const val PHONE_FULL = "phone_full"; const val MOVED = "moved"; const val CODE = "code"; const val OTHER = "other"
        internal const val CARD = "key"; internal const val CHATS = "chats-"; internal const val FILE = "f-"
        private const val KEPT = 2
        private const val AGAIN = 600_000L
        private val PROOF = "attic proof".encodeToByteArray()
        private val LOCK = "attic lock".encodeToByteArray()

        /** An account id says nothing by itself; still it is not written down in somebody else's house. */
        internal fun who(me: Me) = MessageDigest.getInstance("SHA-256").digest("attic|${me.id}".encodeToByteArray()).copyOf(16).b64()
        internal fun name(names: ByteArray, hash: String) = FILE + Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(names, "HmacSHA256")); doFinal(hash.encodeToByteArray()) }.copyOf(20).b64()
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
