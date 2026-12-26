package app.relay.record

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Where a sealed file lies. Written and read at a place, as a file is; on Android the place comes from another app's hands (see [Shelf]), in tests from a plain file. */
interface Disk : java.io.Closeable {
    val isOpen: Boolean
    fun read(b: ByteBuffer, at: Long): Int
    fun write(b: ByteBuffer, at: Long): Int
    fun size(): Long
    fun truncate(n: Long)
    /** Everything written is on the memory when this returns, not only on its way. */
    fun sync()
}

/** Who and when, sealed inside the file. After a new installation the list of the recordings is built again from it. */
@Serializable
data class Meta(
    val call: String, val chat: String, val title: String, val group: Boolean = false, val mine: Boolean = false, val startedAt: Long, val video: Boolean = false,
    val people: List<Who> = emptyList(),
    /** Where the recording rested because the call was on hold, in milliseconds of the recording. */
    val rests: List<Long> = emptyList(),
    val millis: Long = 0, val name: String = "", val note: String = "", val star: Boolean = false,
    /** It was not closed by the app itself: the phone or the app had ended before. */
    val torn: Boolean = false,
)
@Serializable data class Who(val id: String, val name: String)

/** What a player must know about a track before its first sample. */
@Serializable data class Track(val kind: Int, val mime: String, val setup: List<String>, val width: Int = 0, val height: Int = 0) {
    companion object { const val SOUND = 0; const val PICTURE = 1 }
}

/** One piece of about a second. [sounds] and [looks] are the sizes of its samples, [from] the number of its first sound sample. */
class Piece(val at: Long, val seq: Int, val head: ByteArray, val body: Int) {
    var from = 0; var sounds = IntArray(0); var looks = IntArray(0); var times = LongArray(0); var keys = BooleanArray(0)
    /** How loud each person was, a quarter of a second each, from slot [slot]. */
    var slot = 0; var loud: List<Pair<Int, ByteArray>> = emptyList()
    val soundBytes get() = sounds.sum()

    init {
        val r = Reader(head)
        from = r.int(); sounds = IntArray(r.int()) { r.int() }
        val n = r.int(); looks = IntArray(n); times = LongArray(n); keys = BooleanArray(n)
        var t = 0L
        for (i in 0 until n) { val x = r.long(); t += x shr 1; keys[i] = x and 1L == 1L; times[i] = t; looks[i] = r.int() }
        slot = r.int(); loud = List(r.int()) { r.int() to r.bytes(r.int()) }
        if (soundBytes + looks.sum() != body) throw IOException("piece")
    }
}

internal class Reader(private val b: ByteArray, var at: Int = 0) {
    fun long(): Long { var x = 0L; var s = 0; while (true) { if (at >= b.size || s > 63) throw IOException("short"); val c = b[at++].toInt(); x = x or ((c and 127).toLong() shl s); if (c >= 0) return x; s += 7 } }
    fun int(): Int = long().let { if (it < 0 || it > Int.MAX_VALUE) throw IOException("number"); it.toInt() }
    fun bytes(n: Int): ByteArray { if (n < 0 || n > b.size - at) throw IOException("short"); return b.copyOfRange(at, at + n).also { at += n } }
}
internal fun ByteArrayOutputStream.num(x: Long) { var v = x; while (v and 127L.inv() != 0L) { write((v and 127 or 128).toInt()); v = v ushr 7 }; write(v.toInt()) }
internal fun ByteArrayOutputStream.num(x: Int) = num(x.toLong())

/**
 * The sealed file of a recording.
 *
 * head: "reel", version, the file's random name (16 bytes), the key of the file sealed under the recovery key (60 bytes, chance when there is none).
 * then records: kind, number, length; a random nonce, the contents under AES-256-GCM, its mark. File, kind, number and length are
 * signed along, so a record cannot be changed, moved or taken out without being noticed. The last record says where the index is.
 */
class Reel private constructor(private val ch: Disk, private val key: ByteArray, val id: ByteArray) : java.io.Closeable {
    var meta: Meta? = null; private set
    var pieces: List<Piece> = emptyList(); private set
    var tracks: List<Track> = emptyList(); private set
    /** Pieces that could not be read because the file was changed or the memory is damaged. */
    @Volatile var damaged = 0; private set
    val bytes get() = ch.size()

    /** The samples of a piece, first those of the sound; nothing but zeros when the piece is damaged. */
    fun body(p: Piece): ByteArray = try { val x = record(ch, key, id, p.at, p.seq, DATA); val r = Reader(x); val h = r.int(); x.copyOfRange(r.at + h, x.size).also { if (it.size != p.body) throw IOException("piece") } }
        catch (_: GeneralSecurityException) { damaged++; ByteArray(p.body) } catch (_: IOException) { if (!ch.isOpen) throw IOException("closed"); damaged++; ByteArray(p.body) }

    override fun close() = ch.close()

    /** Adds what changed at the end: a name, a note, a star, or a new recovery key. */
    fun add(m: Meta? = null, recovery: String? = null) {
        val e = end(ch, key, id) ?: throw IOException("not closed")
        val out = Pen(ch, key, id, e.seq + 1, ch.size())
        val at = if (m != null) out.at to out.seq else e.meta
        if (m != null) out.put(META, json.encodeToString(Meta.serializer(), m).encodeToByteArray())
        if (recovery != null) out.wrap(recovery)
        out.end(e.index, at)
        ch.sync()
        if (m != null) meta = m
    }

    internal class End(val seq: Int, val index: Pair<Long, Int>, val meta: Pair<Long, Int>)

    /** Writes records one after the other. */
    internal class Pen(private val ch: Disk, private val key: ByteArray, private val id: ByteArray, var seq: Int, var at: Long) {
        fun put(kind: Int, plain: ByteArray, under: ByteArray = key) {
            val b = ByteBuffer.allocate(HEAD + 28 + plain.size)
            b.put(kind.toByte()).putInt(seq).putInt(28 + plain.size)
            val nonce = ByteArray(12).also(random::nextBytes); b.put(nonce)
            val c = cipher(Cipher.ENCRYPT_MODE, under, nonce); c.updateAAD(id); c.updateAAD(b.array(), 0, HEAD)
            c.doFinal(plain, 0, plain.size, b.array(), HEAD + 12)
            b.clear()
            var p = at; while (b.hasRemaining()) p += ch.write(b, p)
            at = p; seq++
        }
        fun wrap(recovery: String) = put(KEY, key, under(recovery, id))
        fun end(index: Pair<Long, Int>, meta: Pair<Long, Int>) = put(END, ByteBuffer.allocate(24).putLong(index.first).putInt(index.second).putLong(meta.first).putInt(meta.second).array())
    }

    companion object {
        internal const val DATA = 'D'.code; internal const val META = 'M'.code; internal const val INDEX = 'I'.code; internal const val TRACK = 'T'.code; internal const val KEY = 'K'.code; internal const val END = 'E'.code
        internal const val HEAD = 9
        const val FRONT = 81L
        private const val LAST = HEAD + 28 + 24
        private const val MOST = 64 shl 20
        private val KINDS = setOf(DATA, META, INDEX, TRACK, KEY, END)
        private val random = SecureRandom()
        internal val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

        fun newId() = ByteArray(16).also(random::nextBytes)
        fun newKey() = ByteArray(32).also(random::nextBytes)
        internal fun cipher(mode: Int, key: ByteArray, nonce: ByteArray): Cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce)) }

        /** The key that comes from the recovery key, another one for every file (HKDF with SHA-256). The recovery key has 150 bits of chance, so it needs no slowing down. */
        private fun under(recovery: String, id: ByteArray): ByteArray {
            fun mac(k: ByteArray, d: ByteArray) = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(k, "HmacSHA256")); doFinal(d) }
            return mac(mac(id, recovery.encodeToByteArray()), "recording".encodeToByteArray() + 1.toByte())
        }

        internal fun front(ch: Disk, key: ByteArray, recovery: String?, id: ByteArray) {
            val b = ByteBuffer.allocate(FRONT.toInt()); b.put("reel".encodeToByteArray()).put(1).put(id)
            val slot = ByteArray(60).also(random::nextBytes)
            if (recovery != null) { val c = cipher(Cipher.ENCRYPT_MODE, under(recovery, id), slot.copyOf(12)); c.updateAAD(id); c.doFinal(key, 0, 32, slot, 12) }
            b.put(slot); b.clear()
            var p = 0L; while (b.hasRemaining()) p += ch.write(b, p)
        }

        private fun read(ch: Disk, at: Long, n: Int): ByteArray? {
            if (at < 0 || n < 0 || at + n > ch.size()) return null
            val b = ByteBuffer.allocate(n); var p = at
            while (b.hasRemaining()) { val r = ch.read(b, p); if (r <= 0) return null; p += r }
            return b.array()
        }
        internal fun nameOf(ch: Disk): ByteArray? = read(ch, 0, 21)?.takeIf { it[0] == 'r'.code.toByte() && it[1] == 'e'.code.toByte() && it[2] == 'e'.code.toByte() && it[3] == 'l'.code.toByte() && it[4] == 1.toByte() }?.copyOfRange(5, 21)

        /** Is this one of our files at all? */
        fun ours(ch: Disk) = nameOf(ch) != null

        private fun record(ch: Disk, key: ByteArray, id: ByteArray, at: Long, seq: Int, kind: Int): ByteArray {
            val h = read(ch, at, HEAD) ?: throw IOException("short")
            val b = ByteBuffer.wrap(h); val k = b.get().toInt(); val s = b.getInt(); val n = b.getInt()
            if (k != kind || s != seq || n < 28 || n > MOST) throw IOException("record")
            val x = read(ch, at + HEAD, n) ?: throw IOException("short")
            val c = cipher(Cipher.DECRYPT_MODE, key, x.copyOf(12)); c.updateAAD(id); c.updateAAD(h)
            return c.doFinal(x, 12, n - 12)
        }

        private fun end(ch: Disk, key: ByteArray, id: ByteArray): End? {
            val at = ch.size() - LAST; if (at < FRONT) return null
            val h = read(ch, at, HEAD) ?: return null
            val seq = ByteBuffer.wrap(h).getInt(1)
            val b = ByteBuffer.wrap(try { record(ch, key, id, at, seq, END) } catch (_: Exception) { return null })
            return End(seq, b.getLong() to b.getInt(), b.getLong() to b.getInt())
        }

        /** The key of the file, for whoever has the recovery key. The newest one counts, so look at the head and then through the records. */
        fun keyOf(ch: Disk, recovery: String): ByteArray? {
            val id = nameOf(ch) ?: return null; val k = under(recovery, id)
            val slot = read(ch, 21, 60) ?: return null
            runCatching { val c = cipher(Cipher.DECRYPT_MODE, k, slot.copyOf(12)); c.updateAAD(id); return c.doFinal(slot, 12, 48) }
            var at = FRONT
            while (true) {
                val b = ByteBuffer.wrap(read(ch, at, HEAD) ?: return null); val kind = b.get().toInt(); val seq = b.getInt(); val n = b.getInt()
                if (kind !in KINDS || n < 28 || n > MOST) return null
                if (kind == KEY) runCatching { return record(ch, k, id, at, seq, KEY) }
                at += HEAD + n
            }
        }

        private fun index(x: ByteArray): Pair<List<Track>, List<Piece>> {
            val r = Reader(x)
            val tracks = List(r.int()) { json.decodeFromString(Track.serializer(), r.bytes(r.int()).decodeToString()) }
            var at = 0L; var seq = 0
            return tracks to List(r.int()) { at += r.long(); seq += r.int(); val body = r.int(); Piece(at, seq, r.bytes(r.int()), body) }
        }
        internal fun indexed(tracks: List<Track>, pieces: List<Piece>): ByteArray = ByteArrayOutputStream().run {
            num(tracks.size); tracks.forEach { val t = json.encodeToString(Track.serializer(), it).encodeToByteArray(); num(t.size); write(t) }
            num(pieces.size); var at = 0L; var seq = 0
            pieces.forEach { num(it.at - at); num(it.seq - seq); at = it.at; seq = it.seq; num(it.body); num(it.head.size); write(it.head) }
            toByteArray()
        }

        /** Opens a closed file. Null: this key does not open it, or it was never closed and needs [mend]. */
        fun open(ch: Disk, key: ByteArray): Reel? {
            val id = nameOf(ch) ?: return null
            val e = end(ch, key, id) ?: return null
            return try {
                val (t, p) = index(record(ch, key, id, e.index.first, e.index.second, INDEX))
                Reel(ch, key, id).apply { tracks = t; pieces = p; meta = json.decodeFromString(Meta.serializer(), record(ch, key, id, e.meta.first, e.meta.second, META).decodeToString()) }
            } catch (_: Exception) { null }
        }

        /**
         * Closes a file that nobody closed: the app was ended, the battery was empty, the last lines never arrived on the memory.
         * Walks through all records, leaves out what is damaged, cuts off a torn end and writes the index anew.
         * Null: nothing in it can be played (or the key is not the right one), the file is as it was.
         */
        fun mend(ch: Disk, key: ByteArray): Reel? {
            open(ch, key)?.let { return it }
            val id = nameOf(ch) ?: return null
            var at = FRONT; var seq = 0; var good = at; var next = 0
            var meta: Meta? = null; val tracks = LinkedHashMap<Int, Track>(); val pieces = ArrayList<Piece>(); var lost = 0; var closed = false
            while (true) {
                val h = read(ch, at, HEAD) ?: break
                val b = ByteBuffer.wrap(h); val kind = b.get().toInt(); val s = b.getInt(); val n = b.getInt()
                val x = if (kind !in KINDS || s != seq || n < 28 || n > MOST || at + HEAD + n > ch.size()) null
                    else if (kind == KEY) KEYED else runCatching { record(ch, key, id, at, s, kind) }.getOrNull()
                if (x == null) { // damaged: is there anything whole after it?
                    val on = resume(ch, key, id, at + 1, seq) ?: break // nothing: only the end is torn, as after every kill
                    lost++
                    at = on.first; seq = on.second; continue
                }
                try {
                    when (kind) {
                        META -> meta = json.decodeFromString(Meta.serializer(), x.decodeToString())
                        TRACK -> json.decodeFromString(Track.serializer(), x.decodeToString()).let { tracks[it.kind] = it }
                        DATA -> { val r = Reader(x); val hn = r.int(); pieces += Piece(at, s, r.bytes(hn), x.size - r.at) }
                        INDEX, END -> closed = true
                    }
                } catch (_: Exception) { lost++ }
                at += HEAD + n; seq++; good = at; next = seq
            }
            val m = meta ?: return null
            if (pieces.isEmpty() || tracks.isEmpty()) return null
            if (good < ch.size()) ch.truncate(good)
            val pen = Pen(ch, key, id, next, good)
            val whole = m.copy(millis = if (closed && m.millis > 0) m.millis else length(pieces), torn = m.torn || !closed)
            val i = pen.at to pen.seq; pen.put(INDEX, indexed(tracks.values.toList(), pieces))
            val w = pen.at to pen.seq; pen.put(META, json.encodeToString(Meta.serializer(), whole).encodeToByteArray())
            pen.end(i, w); ch.sync()
            return Reel(ch, key, id).apply { this.tracks = tracks.values.toList(); this.pieces = pieces; this.meta = whole; damaged = lost }
        }
        private val KEYED = ByteArray(0)

        /** The next record that can be read after a damaged one: found by its number, proven by its seal. */
        private fun resume(ch: Disk, key: ByteArray, id: ByteArray, from: Long, seq: Int): Pair<Long, Int>? {
            var at = from; val size = ch.size()
            while (at + HEAD < size) {
                val b = read(ch, at, minOf(1L shl 20, size - at).toInt()) ?: return null
                for (i in 0..b.size - HEAD) {
                    val h = ByteBuffer.wrap(b, i, HEAD); val kind = h.get().toInt(); val s = h.getInt(); val n = h.getInt()
                    if (kind !in KINDS || s <= seq || s > seq + 8 || n < 28 || n > MOST || at + i + HEAD + n > size) continue
                    if (kind == KEY || runCatching { record(ch, key, id, at + i, s, kind) }.isSuccess) return at + i to s
                }
                at += b.size - HEAD + 1
            }
            return null
        }

        /** How long the pieces are, in milliseconds. */
        internal fun length(p: List<Piece>): Long {
            val sound = p.maxOfOrNull { (it.from + it.sounds.size) * 1024L * 1000 / 48_000 } ?: 0
            return maxOf(sound, p.maxOfOrNull { x -> x.times.maxOrNull() ?: 0 } ?: 0)
        }
    }
}

/**
 * Writes a recording while it runs. [sound], [look] and [loud] may be called by any thread and only put something down;
 * [piece] seals what has come together and writes it, by one thread of the recording's own.
 */
class ReelWriter(private val ch: Disk, private val key: ByteArray, recovery: String?, private var meta: Meta, val id: ByteArray = Reel.newId()) {
    init { Reel.front(ch, key, recovery, id) }
    private val pen = Reel.Pen(ch, key, id, 0, Reel.FRONT)
    private val pieces = ArrayList<Piece>()
    private val tracks = LinkedHashMap<Int, Track>()
    private var written: Pair<Long, Int> = 0L to 0
    private var newTracks = ArrayList<Track>()
    private var newMeta = false
    private var from = 0; private var count = 0
    private var sounds = ArrayList<ByteArray>(); private var looks = ArrayList<Triple<Long, Boolean, ByteArray>>()
    private var slot = 0; private var slots = ArrayList<Map<Int, Byte>>()
    private var closed = false
    val size get() = pen.at

    init { note() }
    private fun note() { written = pen.at to pen.seq; pen.put(Reel.META, Reel.json.encodeToString(Meta.serializer(), meta).encodeToByteArray()) }

    @Synchronized fun track(t: Track) { if (tracks[t.kind] == null) { tracks[t.kind] = t; newTracks += t } }
    @Synchronized fun sound(x: ByteArray) { if (!closed) { sounds.add(x); count++ } }
    @Synchronized fun look(ms: Long, key: Boolean, x: ByteArray) { if (!closed) looks.add(Triple(ms, key, x)) }
    /** How loud everybody was in the next quarter of a second. */
    @Synchronized fun loud(x: Map<Int, Byte>) { if (!closed) slots.add(x) }
    @Synchronized fun about(change: (Meta) -> Meta) { val m = change(meta); if (m != meta) { meta = m; newMeta = true } }
    val about: Meta @Synchronized get() = meta

    private val disk = Any()

    fun piece(sync: Boolean = false) = synchronized(disk) { write(); if (sync) ch.sync() }

    private fun write() {
        val s: List<ByteArray>; val l: List<Triple<Long, Boolean, ByteArray>>; val q: List<Map<Int, Byte>>; val first: Int; val at: Int; val t: List<Track>; val m: Boolean
        synchronized(this) {
            s = sounds; l = looks; q = slots; first = from; at = slot; t = newTracks; m = newMeta
            sounds = ArrayList(); looks = ArrayList(); slots = ArrayList(); newTracks = ArrayList(); newMeta = false
            from = count; slot += q.size
        }
        if (m) note()
        t.forEach { pen.put(Reel.TRACK, Reel.json.encodeToString(Track.serializer(), it).encodeToByteArray()) }
        if (s.isEmpty() && l.isEmpty() && q.isEmpty()) return
        val head = ByteArrayOutputStream().run {
            num(first); num(s.size); s.forEach { num(it.size) }
            num(l.size); var before = 0L
            l.forEach { (ms, k, x) -> num((ms - before).coerceAtLeast(0) shl 1 or (if (k) 1 else 0)); before = maxOf(ms, before); num(x.size) }
            num(at); val who = q.flatMap { it.keys }.distinct().sorted(); num(who.size)
            who.forEach { w -> num(w); num(q.size); q.forEach { write((it[w] ?: 0).toInt()) } }
            toByteArray()
        }
        val body = s.sumOf { it.size } + l.sumOf { it.third.size }
        val all = ByteArrayOutputStream(head.size + body + 5).run { num(head.size); write(head); s.forEach { write(it) }; l.forEach { write(it.third) }; toByteArray() }
        val p = Piece(pen.at, pen.seq, head, body)
        pen.put(Reel.DATA, all)
        pieces += p
    }

    /** The last piece, the index and the end. After this the file is as [Reel.open] wants it. False: nothing was recorded, the file is worth nothing. */
    fun end(): Boolean = synchronized(disk) {
        if (synchronized(this) { closed.also { closed = true } }) return pieces.isNotEmpty()
        write()
        if (pieces.isEmpty() || tracks.isEmpty()) return false
        meta = meta.copy(millis = Reel.length(pieces))
        val i = pen.at to pen.seq; pen.put(Reel.INDEX, Reel.indexed(tracks.values.toList(), pieces))
        note(); pen.end(i, written); ch.sync()
        true
    }
}
