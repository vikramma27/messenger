package app.relay.work

import android.net.Uri
import android.util.Xml
import app.relay.core.Shelf
import app.relay.core.ShelfTrouble
import app.relay.core.b64
import app.relay.core.json
import app.relay.core.newId
import app.relay.core.randomBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * A folder at a place that speaks WebDAV, as a second home for the copy beside [Drive]. Everything that goes in is encrypted before
 * (see [app.relay.core.Attic]). [user] and [word]: the name and the password for apps that the person typed; they go to this address
 * and nowhere else, and never over an open line. [place]: what the person calls it.
 *
 * Such a place does not say what the bytes are that lie there. So this app reads back what it laid down and works the fingerprint out
 * from that. What was read once is remembered in [seen], together with the mark (ETag) the place gives to each state of a file: with
 * another mark the fingerprint counts as unknown until the file was read again. Where there are no marks, the time of the last change
 * stands in for them in the list; but whoever wants to rely on a file ([pin]) has it read anew each time there.
 *
 * Nor does it take the rest of a file that broke off. So a file is laid down in pieces, and a break costs one of them at most. The name
 * of a piece says which file it belongs to and how long that is: `name~time~size~length of a piece~number`. Only when every piece is
 * there, as long as it has to be, the file counts. Nothing is ever written over; what has another name is not ours and is left alone.
 */
class Dav(
    private val seen: File, address: String, val user: String, word: String, folder: String, override val place: String = "cloud",
    private val http: OkHttpClient = client, private val nap: Long = 1_000, private val piece: Long = PIECE, private val clock: () -> Long = System::currentTimeMillis, plain: Boolean = false,
) : Shelf {
    private val home: HttpUrl = address.trim().toHttpUrlOrNull()?.takeIf { (it.isHttps || plain) && it.username.isEmpty() && it.password.isEmpty() && it.query == null } ?: throw IllegalArgumentException("not a safe address")
    private val into = home.newBuilder().addPathSegment(folder).addPathSegment("").build()
    private val pass = Credentials.basic(user, word, Charsets.UTF_8)
    private fun at(part: String) = into.newBuilder().addPathSegment(part).build()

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
        val all = try { find(into, 1) } catch (x: ShelfTrouble) { if (x.why != ShelfTrouble.Why.GONE) throw x; return emptyList() }
        val sets = HashMap<String, HashMap<Int, String?>>()
        for (f in all) {
            val id = f.name.substringBeforeLast('~', ""); val k = f.name.substringAfterLast('~').toIntOrNull() ?: continue
            val w = whole(id)?.takeIf { !f.folder && k in 1..it.n } ?: continue
            sets.getOrPut(id) { HashMap() }.let { if (f.size == w.length(k)) it[k] = f.mark }
        }
        return sets.mapNotNull { (id, parts) -> whole(id, parts) }.sortedByDescending { it.stamp }
    }

    override suspend fun list(): List<Shelf.Item> = withContext(Dispatchers.IO) {
        val all = look()
        val ids = all.mapTo(HashSet()) { it.id }
        keep { s -> Seen(s.parts.filterKeys { it.substringBeforeLast('~') in ids }, s.wholes.filterKeys { it in ids }) }
        // What broke off long ago and was never finished only takes room.
        all.filter { !it.there && it.stamp.take(13).toLong() < clock() - LEFT }.forEach { try { drop(it.id) } catch (_: IOException) { /* the next time */ } }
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
            if (k !in w.parts || check(w, k) != own) lay(w, k, file, own) { going(from + it) }
            going(from + w.length(k))
        }
        val print = sum.digest().b64()
        keep { it.copy(wholes = it.wholes + (w.id to print)) }
        begun.filter { it.id != w.id }.forEach { drop(it.id) }
        w.item(print)
    }

    /** One piece, sent and read back; what arrived otherwise is sent again. */
    private suspend fun lay(w: Whole, k: Int, file: File, own: String, going: (Long) -> Unit) {
        val part = w.part(k)
        repeat(TWICE) {
            keep { it.copy(parts = it.parts - part) }
            val send = suspend { ask({ r -> r.url(at(part)).put(Part(file, w.from(k), w.length(k), going)) }) { } }
            try { send() } catch (x: ShelfTrouble) { if (x.why != ShelfTrouble.Why.GONE) throw x; make(); send() } // the person may have taken the folder away
            if (check(w, k) == own) return
        }
        throw odd("it arrives otherwise than it was sent")
    }

    /** The fingerprint of a piece as it lies there at this moment, remembered or read. Null: it is not there whole, or it changed meanwhile. [also] gets every byte. */
    private suspend fun check(w: Whole, k: Int, also: MessageDigest? = null): String? {
        val part = w.part(k); val before = one(part)?.takeIf { it.size == w.length(k) } ?: return null
        if (also == null && sure(before.mark)) known().parts[part]?.let { if (it.mark == before.mark) return it.print }
        val sum = sha(); var n = 0L
        ask({ it.url(at(part)).header("Accept-Encoding", "identity") }) { a ->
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
                    ask({ r -> r.url(at(w.part(k))).header("Accept-Encoding", "identity").apply { if (skip > 0) header("Range", "bytes=$skip-") } }) { a ->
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
        for (k in 1..w.n) try { ask({ it.url(at(w.part(k))).delete() }) { } } catch (x: ShelfTrouble) { if (x.why != ShelfTrouble.Why.GONE) throw x } // gone is what was wanted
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

    override suspend fun room(): Shelf.Room? {
        val f = (try { find(into, 0) } catch (x: ShelfTrouble) { if (x.why != ShelfTrouble.Why.GONE) throw x; find(home, 0) }).firstOrNull()
        val used = f?.used?.takeIf { it >= 0 } ?: return null
        return Shelf.Room(used, f.free?.takeIf { it >= 0 }?.plus(used)) // less than nothing: no limit, or not known
    }

    /**
     * Whether this place does what is needed: a small file goes there, comes back the same, and is taken away again. Returns how full the
     * place is, or null when it does not say. Throws what is wrong. [aside]: a folder for the small file.
     */
    suspend fun trial(aside: File): Shelf.Room? = withContext(Dispatchers.IO) {
        look().filter { it.name == TRIAL }.forEach { drop(it.id) } // left from a time when the app was closed in the middle
        val small = File.createTempFile(TRIAL, ".tmp", aside); val back = File.createTempFile(TRIAL, ".tmp", aside)
        try {
            small.writeBytes(randomBytes(5_000))
            val i = put(TRIAL, small)
            try { get(i, back) } finally { drop(i.id) }
            if (!back.readBytes().contentEquals(small.readBytes()) || pin(i.id) != null) throw odd("it does not keep what it is given")
            room()
        } finally { small.delete(); back.delete() }
    }

    // ---- the questions

    private suspend fun make() = ask({ it.url(into).method("MKCOL", null) }, fine = { it == 405 }) { } // 405: it is there already
    private suspend fun one(part: String): Entry? = try { find(at(part), 0).firstOrNull() } catch (x: ShelfTrouble) { if (x.why != ShelfTrouble.Why.GONE) throw x; null }
    private suspend fun find(where: HttpUrl, deep: Int): List<Entry> = ask({ it.url(where).header("Depth", "$deep").method("PROPFIND", WHAT.toRequestBody(XML)) }) { entries(it.body.byteStream()) }

    private class Entry(val name: String, val folder: Boolean, val size: Long, val mark: String?, val used: Long?, val free: Long?)
    private fun entries(from: InputStream): List<Entry> {
        val all = ArrayList<Entry>(); val got = HashMap<String, String>(); var folder = false
        try {
            val x = Xml.newPullParser().apply { setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false); setInput(from, null) }
            while (true) when (x.next()) {
                XmlPullParser.END_DOCUMENT -> return all
                XmlPullParser.START_TAG -> if (x.namespace == "DAV:") when (val tag = x.name) {
                    "response" -> { got.clear(); folder = false }
                    "collection" -> folder = true
                    "href", "getcontentlength", "getetag", "getlastmodified", "quota-used-bytes", "quota-available-bytes" -> x.nextText().trim().let { if (it.isNotEmpty() && tag !in got) got[tag] = it }
                }
                XmlPullParser.END_TAG -> if (x.namespace == "DAV:" && x.name == "response") all += Entry(
                    Uri.decode(got["href"].orEmpty().trimEnd('/').substringAfterLast('/')), folder, got["getcontentlength"]?.toLongOrNull() ?: -1,
                    got["getetag"] ?: got["getlastmodified"]?.let { TIME + it }, got["quota-used-bytes"]?.toLongOrNull(), got["quota-available-bytes"]?.toLongOrNull())
            }
        } catch (x: XmlPullParserException) { throw odd("not understood") }
    }

    /** One question to the place. What passes by itself is asked again after a growing pause. It never follows to another address: the password is for this one alone. */
    private suspend fun <T> ask(make: (Request.Builder) -> Request.Builder, fine: (Int) -> Boolean = { false }, read: (Response) -> T): T {
        var tries = 0
        while (true) {
            val r = http.newCall(make(Request.Builder().header("Authorization", pass)).build()).answer()
            val said = withContext(Dispatchers.IO) { r.use { if (it.isSuccessful || fine(it.code)) Result.success(read(it)) else Result.failure<T>(trouble(it.code)) } }
            val x = said.exceptionOrNull() ?: return said.getOrThrow()
            if ((x as? ShelfTrouble)?.why != ShelfTrouble.Why.BUSY || ++tries > TRIES) throw x
            delay((nap shl tries) + (0..nap).random())
        }
    }

    private fun trouble(code: Int): IOException = when (code) {
        401, 403 -> ShelfTrouble(ShelfTrouble.Why.ASK, "$code", place)
        404, 409, 410 -> ShelfTrouble(ShelfTrouble.Why.GONE, "", place) // 409: the folder above it is missing
        507 -> ShelfTrouble(ShelfTrouble.Why.FULL, "", place)
        408, 423, 425, 429, in 500..599 -> ShelfTrouble(ShelfTrouble.Why.BUSY, "$code", place)
        else -> odd("$code")
    }
    private fun odd(what: String) = ShelfTrouble(ShelfTrouble.Why.ODD, what, place)

    private fun sha() = MessageDigest.getInstance("SHA-256")
    private fun print(f: File, from: Long, n: Long, also: MessageDigest): String = RandomAccessFile(f, "r").use { r ->
        r.seek(from); val sum = sha(); val b = ByteArray(64 shl 10); var left = n
        while (left > 0) { val x = r.read(b, 0, minOf(b.size.toLong(), left).toInt()); if (x < 0) throw IOException("the file became shorter"); sum.update(b, 0, x); also.update(b, 0, x); left -= x }
        sum.digest().b64()
    }

    companion object {
        private val NAME = Regex("[A-Za-z0-9_-]{1,100}")
        private const val PIECE = 32L shl 20
        private const val MOST = 1L shl 45
        private const val TRIES = 4
        private const val TWICE = 2
        private const val TRIAL = "trial"
        private const val TIME = "time "
        private const val LEFT = 14 * 86_400_000L
        private val XML = "application/xml; charset=utf-8".toMediaType()
        private const val WHAT = "<?xml version=\"1.0\" encoding=\"utf-8\"?><d:propfind xmlns:d=\"DAV:\"><d:prop><d:resourcetype/><d:getcontentlength/><d:getetag/><d:getlastmodified/><d:quota-used-bytes/><d:quota-available-bytes/></d:prop></d:propfind>"
        private val client by lazy {
            OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).connectTimeout(20, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).writeTimeout(90, TimeUnit.SECONDS).build()
        }
    }
}
