package app.relay.work

import android.net.Uri
import android.util.Xml
import app.relay.core.Shelf
import app.relay.core.ShelfTrouble
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * A folder at a place that speaks WebDAV, as a second home for the copy beside [Drive]. Everything that goes in is encrypted before
 * (see [app.relay.core.Attic]). [user] and [word]: the name and the password for apps that the person typed; they go to this address
 * and nowhere else, and never over an open line. [place]: what the person calls it.
 *
 * Such a place does not say what the bytes are that lie there. So this app reads back what it laid down and works the fingerprint out
 * from that, see [PieceShelf]. Where there are no marks, the time of the last change stands in for them in the list; but whoever wants to
 * rely on a file ([pin]) has it read anew each time there.
 */
class Dav(
    seen: File, address: String, override val user: String, word: String, folder: String, place: String = "cloud",
    private val http: OkHttpClient = PieceShelf.client, private val nap: Long = 1_000, piece: Long = PieceShelf.PIECE, clock: () -> Long = System::currentTimeMillis, plain: Boolean = false,
) : PieceShelf(seen, place, piece, clock) {
    private val home: HttpUrl = address.trim().toHttpUrlOrNull()?.takeIf { (it.isHttps || plain) && it.username.isEmpty() && it.password.isEmpty() && it.query == null } ?: throw IllegalArgumentException("not a safe address")
    private val into = home.newBuilder().addPathSegment(folder).addPathSegment("").build()
    private val pass = Credentials.basic(user, word, Charsets.UTF_8)
    private fun at(part: String) = into.newBuilder().addPathSegment(part).build()

    override suspend fun all(): List<Entry> = try { find(into, 1).filter { !it.folder }.map(::entry) } catch (x: ShelfTrouble) { if (x.why != ShelfTrouble.Why.GONE) throw x; emptyList() }
    override suspend fun one(part: String): Entry? = try { find(at(part), 0).firstOrNull()?.let(::entry) } catch (x: ShelfTrouble) { if (x.why != ShelfTrouble.Why.GONE) throw x; null }
    private fun entry(f: Found) = Entry(f.name, f.size, f.mark)
    override suspend fun send(part: String, body: RequestBody, md5: String?): Boolean {
        val send = suspend { ask({ r -> r.url(at(part)).put(body) }) { } }
        try { send() } catch (x: ShelfTrouble) { if (x.why != ShelfTrouble.Why.GONE) throw x; make(); send() } // the person may have taken the folder away
        return false
    }
    override suspend fun fetch(part: String, from: Long, read: (Response) -> Unit) = ask({ r -> r.url(at(part)).header("Accept-Encoding", "identity").apply { if (from > 0) header("Range", "bytes=$from-") } }, read = read)
    override suspend fun take(part: String) = ask({ it.url(at(part)).delete() }) { }

    override suspend fun room(): Shelf.Room? {
        val f = (try { find(into, 0) } catch (x: ShelfTrouble) { if (x.why != ShelfTrouble.Why.GONE) throw x; find(home, 0) }).firstOrNull()
        val used = f?.used?.takeIf { it >= 0 } ?: return null
        return Shelf.Room(used, f.free?.takeIf { it >= 0 }?.plus(used)) // less than nothing: no limit, or not known
    }

    // ---- the questions

    private suspend fun make() = ask({ it.url(into).method("MKCOL", null) }, fine = { it == 405 }) { } // 405: it is there already
    private suspend fun find(where: HttpUrl, deep: Int): List<Found> = ask({ it.url(where).header("Depth", "$deep").method("PROPFIND", WHAT.toRequestBody(XML)) }) { entries(it.body.byteStream()) }

    private class Found(val name: String, val folder: Boolean, val size: Long, val mark: String?, val used: Long?, val free: Long?)
    private fun entries(from: InputStream): List<Found> {
        val all = ArrayList<Found>(); val got = HashMap<String, String>(); var folder = false
        try {
            val x = Xml.newPullParser().apply { setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false); setInput(from, null) }
            while (true) when (x.next()) {
                XmlPullParser.END_DOCUMENT -> return all
                XmlPullParser.START_TAG -> if (x.namespace == "DAV:") when (val tag = x.name) {
                    "response" -> { got.clear(); folder = false }
                    "collection" -> folder = true
                    "href", "getcontentlength", "getetag", "getlastmodified", "quota-used-bytes", "quota-available-bytes" -> x.nextText().trim().let { if (it.isNotEmpty() && tag !in got) got[tag] = it }
                }
                XmlPullParser.END_TAG -> if (x.namespace == "DAV:" && x.name == "response") all += Found(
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

    companion object {
        private val XML = "application/xml; charset=utf-8".toMediaType()
        private const val WHAT = "<?xml version=\"1.0\" encoding=\"utf-8\"?><d:propfind xmlns:d=\"DAV:\"><d:prop><d:resourcetype/><d:getcontentlength/><d:getetag/><d:getlastmodified/><d:quota-used-bytes/><d:quota-available-bytes/></d:prop></d:propfind>"
    }
}
