package app.relay.work

import app.relay.core.Shelf
import app.relay.core.ShelfTrouble
import app.relay.core.b64
import app.relay.core.json
import app.relay.core.newId
import app.relay.core.randomBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * What [Dav] and [Blomp] have in common: a folder at a place that neither says what the bytes are that lie there (SHA-256), nor takes the
 * rest of a file that broke off.
 *
 * So a file is laid down in pieces, and a break costs one of them at most. The name of a piece says which file it belongs to and how long
 * that is: `name~time~size~length of a piece~number`. Only when every piece is there, as long as it has to be, the file counts. Nothing is
 * ever written over; what has another name is not ours and is left alone.
 *
 * What this phone laid down or read there is remembered in [seen], together with the mark (ETag) the place gives to each state of a file:
 * with another mark the fingerprint counts as unknown until the file was read again.
 */
abstract class PieceShelf(private val seen: File, final override val place: String, private val piece: Long, private val clock: () -> Long) : Shelf {
    /** Whose place it is, as the person typed it. */
    abstract val user: String

    /** Something that lies in the folder. [mark]: another one for each state of it; one that begins with [TIME] is not to be relied on. */
    protected class Entry(val name: String, val size: Long, val mark: String?)
    /** The mark of a file is the MD5 of its bytes, in sixteens. */
    protected open val named: Boolean get() = false
    /** Everything in the folder. None when there is no folder yet. */
    protected abstract suspend fun all(): List<Entry>
    /** One of them, as it lies there at this moment; null: it is not there. */
    protected abstract suspend fun one(part: String): Entry?
    /** Lays one down, and makes the folder where it is missing. [md5]: of the bytes, where [named]. True: the place compared what arrived with it. */
    protected abstract suspend fun send(part: String, body: RequestBody, md5: String?): Boolean
    /** Its bytes, from [from] on. A place that cannot begin in the middle answers with all of them, and not with 206. */
    protected abstract suspend fun fetch(part: String, from: Long, read: (Response) -> Unit)
    /** Takes one away. */
    protected abstract suspend fun take(part: String)

    protected fun odd(what: String) = ShelfTrouble(ShelfTrouble.Why.ODD, what, place)

    /** A file, by what the names of its pieces say, and those of them that lie there whole, with their marks. */
    private class Whole(val name: String, val stamp: String, val size: Long, val piece: Long, val parts: Map<Int, String?> = emptyMap()) {
        val id = "$name~$stamp~$size~$piece"
        val n = maxOf(1, (size + piece - 1) / piece).toInt()
        fun from(k: Int) = (k - 1) * piece
        fun length(k: Int) = minOf(piece, size - from(k))
        fun part(k: Int) = "$id~$k"
        val there get() = parts.size == n
        fun item(print: String) = Shelf.Item(id, name, size, print)
    }
    private fun whole(id: String, parts: Map<Int, String?> = emptyMap()): Whole? {
        val x = id.split('~'); if (x.size != 4 || !x[0].matches(NAME) || x[1].length < 13 || x[1].take(13).toLongOrNull() == null) return null
        val size = x[2].toLongOrNull()?.takeIf { it in 0..MOST } ?: return null
        val p = x[3].toLongOrNull()?.takeIf { it in 1..MOST && size / it < 100_000 } ?: return null
        return Whole(x[0], x[1], size, p, parts)
    }

    // ---- what was read back

    @Serializable private data class Mark(val mark: String, val print: String)
    /** [parts]: by the name of a piece; [wholes]: the fingerprint of the whole file, which holds while all its pieces have the marks of then. */
    @Serializable private data class Seen(val parts: Map<String, Mark> = emptyMap(), val wholes: Map<String, String> = emptyMap())
    private var read: Seen? = null
    private fun known(): Seen = synchronized(this) { read ?: (runCatching { json.decodeFromString(Seen.serializer(), seen.readText()) }.getOrNull() ?: Seen()).also { read = it } }
    private fun keep(change: (Seen) -> Seen) = synchronized(this) {
        val was = known(); val new = change(was); if (new == was) return@synchronized
        read = new
        val aside = File(seen.path + ".new"); aside.writeText(json.encodeToString(Seen.serializer(), new)); if (!aside.renameTo(seen)) throw IOException("cannot be remembered")
    }
    private fun print(w: Whole): String = known().let { s -> if (w.there && (1..w.n).all { k -> w.parts[k].let { it != null && s.parts[w.part(k)]?.mark == it } }) s.wholes[w.id].orEmpty() else "" }

    // ---- the shelf

    /** All of ours, the newest first, also what is not complete. */
    private suspend fun look(): List<Whole> {
        val sets = HashMap<String, HashMap<Int, String?>>()
        for (f in all()) {
            val id = f.name.substringBeforeLast('~', ""); val k = f.name.substringAfterLast('~').toIntOrNull() ?: continue
            val w = whole(id)?.takeIf { k in 1..it.n } ?: continue
            sets.getOrPut(id) { HashMap() }.let { if (f.size == w.length(k)) it[k] = f.mark }
        }
        return sets.mapNotNull { (id, parts) -> whole(id, parts) }.sortedByDescending { it.stamp }
    }

    override suspend fun list(): List<Shelf.Item> = withContext(Dispatchers.IO) {
        val all = look()
        val ids = all.mapTo(HashSet()) { it.id }
        keep { s -> Seen(s.parts.filterKeys { it.substringBeforeLast('~') in ids }, s.wholes.filterKeys { it in ids }) }
        // What broke off long ago and was never finished only takes room. A list can be behind what lies there: a piece that is missing in it is asked for before anything goes.
        for (w in all) if (!w.there && w.stamp.take(13).toLong() < clock() - LEFT) try { if ((1..w.n).any { it !in w.parts && one(w.part(it))?.size != w.length(it) }) drop(w.id) } catch (_: IOException) { /* the next time */ }
        all.filter { it.there }.map { it.item(print(it)) }
    }

    override suspend fun put(name: String, file: File, going: (Long) -> Unit): Shelf.Item = withContext(Dispatchers.IO) {
        require(name.matches(NAME)) { "bad name" }
        val size = file.length()
        // Only a file of several pieces can have been begun: for the others nobody needs to look.
        val begun = if (size <= piece) emptyList() else look().filter { it.name == name && !it.there }
        val w = begun.firstOrNull { it.size == size && it.piece == piece } ?: Whole(name, clock().toString().padStart(13, '0') + newId().take(4), size, piece)
        val sum = sha()
        for (k in 1..w.n) {
            val from = w.from(k); val own = print(file, from, w.length(k), sum)
            if (k !in w.parts || !same(w, k, own)) lay(w, k, file, own) { going(from + it) }
            going(from + w.length(k))
        }
        val print = sum.digest().b64()
        keep { it.copy(wholes = it.wholes + (w.id to print)) }
        begun.filter { it.id != w.id }.forEach { drop(it.id) }
        w.item(print)
    }

    /** The piece that lies there is this one: by its mark, where that says it, or read. */
    private suspend fun same(w: Whole, k: Int, own: Own): Boolean {
        if (own.md5 == null || w.parts[k] != own.md5) return check(w, k) == own.print
        keep { it.copy(parts = it.parts + (w.part(k) to Mark(own.md5, own.print))) }; return true
    }

    /** One piece, sent, and read back where the place did not compare it itself; what arrived otherwise is sent again. */
    private suspend fun lay(w: Whole, k: Int, file: File, own: Own, going: (Long) -> Unit) {
        val part = w.part(k)
        repeat(TWICE) {
            keep { it.copy(parts = it.parts - part) }
            if (send(part, Part(file, w.from(k), w.length(k), going), own.md5) && own.md5 != null) { keep { it.copy(parts = it.parts + (part to Mark(own.md5, own.print))) }; return }
            if (check(w, k) == own.print) return
        }
        throw odd("it arrives otherwise than it was sent")
    }

    /** The fingerprint of a piece as it lies there at this moment, remembered or read. Null: it is not there whole, or it changed meanwhile. [also] gets every byte. */
    private suspend fun check(w: Whole, k: Int, also: MessageDigest? = null): String? {
        val part = w.part(k); val before = one(part)?.takeIf { it.size == w.length(k) } ?: return null
        if (also == null && sure(before.mark)) known().parts[part]?.let { if (it.mark == before.mark) return it.print }
        val sum = sha(); var n = 0L
        fetch(part, 0) { a ->
            val b = ByteArray(64 shl 10); val s = a.body.byteStream()
            while (true) { val x = s.read(b); if (x < 0) break; n += x; if (n > w.length(k)) break; sum.update(b, 0, x); also?.update(b, 0, x) }
        }
        val after = one(part)
        if (n != w.length(k) || after == null || after.size != before.size || after.mark != before.mark) return null
        val print = sum.digest().b64()
        if (before.mark != null) keep { it.copy(parts = it.parts + (part to Mark(before.mark, print))) }
        return print
    }

    override suspend fun get(item: Shelf.Item, to: File, coming: (Long) -> Unit) {
        val w = whole(item.id) ?: throw ShelfTrouble(ShelfTrouble.Why.GONE, "", place)
        var have = to.length().let { if (it > w.size) 0L else it }
        if (have == w.size && have > 0) return
        withContext(Dispatchers.IO) {
            FileOutputStream(to, have > 0).use { out ->
                for (k in 1..w.n) {
                    val end = w.from(k) + w.length(k); if (have >= end) continue
                    val skip = have - w.from(k)
                    fetch(w.part(k), skip) { a ->
                        val b = ByteArray(64 shl 10); val s = a.body.byteStream()
                        var over = if (a.code == 206) 0L else skip // a place that does not know how to begin in the middle
                        while (true) {
                            val x = s.read(b); if (x < 0) break
                            val pass = minOf(over, x.toLong()).toInt(); over -= pass
                            if (have + x - pass > end) throw IOException("longer than it says")
                            out.write(b, pass, x - pass); have += x - pass; coming(have)
                        }
                    }
                    if (have != end) throw IOException("$have of ${w.size}")
                }
            }
        }
    }

    override suspend fun drop(id: String) {
        val w = whole(id) ?: return
        for (k in 1..w.n) try { take(w.part(k)) } catch (x: ShelfTrouble) { if (x.why != ShelfTrouble.Why.GONE) throw x } // gone is what was wanted
        withContext(Dispatchers.IO) { keep { s -> Seen(s.parts.filterKeys { it.substringBeforeLast('~') != id }, s.wholes - id) } }
    }

    /** Each piece is asked for anew. Where its mark is another than when it was read, or there is none, the whole file is read again before anybody relies on it. */
    override suspend fun pin(id: String): Shelf.Item? = known(id, true)
    /** Once for each state of a file. A place that tells neither marks nor times would have to be read again and again: there it stays unknown. */
    override suspend fun read(item: Shelf.Item): Shelf.Item? = known(item.id, false)

    private fun sure(mark: String?) = mark != null && !mark.startsWith(TIME)
    private suspend fun known(id: String, strict: Boolean): Shelf.Item? = withContext(Dispatchers.IO) {
        val w = whole(id) ?: return@withContext null
        val now = whole(id, (1..w.n).associateWith { k -> (one(w.part(k))?.takeIf { it.size == w.length(k) } ?: return@withContext null).mark })!!
        if (!strict && null in now.parts.values) return@withContext now.item("")
        print(now).let { if (it.isNotEmpty() && (!strict || now.parts.values.all(::sure))) return@withContext now.item(it) }
        val sum = sha()
        for (k in 1..w.n) check(w, k, sum) ?: return@withContext w.item("")
        val print = sum.digest().b64()
        keep { it.copy(wholes = it.wholes + (id to print)) }
        w.item(print)
    }

    /**
     * Whether this place does what is needed: a small file goes there, comes back the same, and is taken away again. Returns how full the
     * place is, or null when it does not say. Throws what is wrong. [aside]: a folder for the small file.
     */
    open suspend fun trial(aside: File): Shelf.Room? = withContext(Dispatchers.IO) {
        look().filter { it.name == TRIAL }.forEach { drop(it.id) } // left from a time when the app was closed in the middle
        val small = File.createTempFile(TRIAL, ".tmp", aside); val back = File.createTempFile(TRIAL, ".tmp", aside)
        try {
            small.writeBytes(randomBytes(5_000))
            val i = put(TRIAL, small)
            try { get(i, back) } finally { drop(i.id) }
            if (!back.readBytes().contentEquals(small.readBytes())) throw odd("it does not keep what it is given")
            room()
        } finally { small.delete(); back.delete() }
    }

    private fun sha() = MessageDigest.getInstance("SHA-256")
    private class Own(val print: String, val md5: String?)
    private fun print(f: File, from: Long, n: Long, also: MessageDigest): Own = RandomAccessFile(f, "r").use { r ->
        r.seek(from); val sum = sha(); val mark = if (named) MessageDigest.getInstance("MD5") else null; val b = ByteArray(64 shl 10); var left = n
        while (left > 0) { val x = r.read(b, 0, minOf(b.size.toLong(), left).toInt()); if (x < 0) throw IOException("the file became shorter"); sum.update(b, 0, x); also.update(b, 0, x); mark?.update(b, 0, x); left -= x }
        Own(sum.digest().b64(), mark?.digest()?.joinToString("") { "%02x".format(it) })
    }

    companion object {
        private val NAME = Regex("[A-Za-z0-9_-]{1,100}")
        const val PIECE = 32L shl 20
        private const val MOST = 1L shl 45
        private const val TWICE = 2
        private const val TRIAL = "trial"
        const val TIME = "time "
        private const val LEFT = 14 * 86_400_000L
        /** How often what passes by itself is asked again, each time after a longer pause. */
        const val TRIES = 4
        /** Follows to no other address: what opens a place is for that one alone. */
        internal val client by lazy { OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).connectTimeout(20, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).writeTimeout(90, TimeUnit.SECONDS).build() }
    }
}
