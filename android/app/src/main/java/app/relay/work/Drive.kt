package app.relay.work

import app.relay.core.Shelf
import app.relay.core.ShelfTrouble
import app.relay.core.b64
import app.relay.core.json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * A folder in the person's own Drive that they see there like any other. This app sees only what it put into the Drive itself, nothing
 * else. Everything that goes in is encrypted before (see [app.relay.core.Attic]).
 *
 * The person may rename the folder, move it, or move files out of it: folder and files are found by a mark, not by their name or place.
 * What lies in the bin counts as gone. [name]: what the folder is called when it is made. The app never deletes the folder: something
 * of the person's own could lie in it.
 *
 * [token] gives the pass that Google wrote for this phone; with an old one that Google no longer takes, a new one. It throws
 * [ShelfTrouble.Why.ASK] when the person has to say yes again. [half]: where a large file that broke off is remembered, so that it
 * goes on where it stopped, even after the app was ended.
 */
class Drive(private val half: File, private val name: String, private val base: String = "https://www.googleapis.com", private val http: OkHttpClient = client, private val nap: Long = 1_000, private val token: suspend (old: String?) -> String) : Shelf {
    /** Whose Drive it is, and how much room is left there. Null room: Google sets no limit. */
    data class Owner(val mail: String, val used: Long, val room: Long?)

    suspend fun owner(): Owner {
        val o = ask({ it.url(at("drive/v3/about") { addQueryParameter("fields", "user(emailAddress),storageQuota(limit,usage)") }) }) { it.tree() }
        val q = o["storageQuota"]?.jsonObject
        val used = q.number("usage") ?: 0
        return Owner(o["user"]?.jsonObject.word("emailAddress").orEmpty(), used, q.number("limit")?.let { (it - used).coerceAtLeast(0) })
    }

    override suspend fun list(): List<Shelf.Item> {
        folder = null // looked for anew: since the last copy it may have gone into the bin
        val all = ArrayList<Shelf.Item>()
        var next: String? = null
        do {
            val o = ask({ r -> r.url(at("drive/v3/files") {
                addQueryParameter("q", "(${marked("copy")} or ${marked("only")}) and trashed = false"); addQueryParameter("pageSize", "1000"); addQueryParameter("orderBy", "modifiedTime desc")
                addQueryParameter("fields", "nextPageToken,files($FIELDS)"); next?.let { addQueryParameter("pageToken", it) }
            }) }) { it.tree() }
            (o["files"] as? JsonArray)?.forEach { all += item(it) }
            next = o.word("nextPageToken")
        } while (next != null)
        return all
    }

    override suspend fun put(name: String, file: File, going: (Long) -> Unit): Shelf.Item = if (file.length() <= SMALL) small(name, file, going) else large(name, file, going)

    private suspend fun small(name: String, file: File, going: (Long) -> Unit): Shelf.Item {
        val i = inFolder { into ->
            val body = MultipartBody.Builder().setType("multipart/related".toMediaType()).addPart(about(name, into)).addPart(Part(file, 0, file.length()) {}).build()
            ask({ r -> r.url(at("upload/drive/v3/files") { addQueryParameter("uploadType", "multipart"); addQueryParameter("fields", FIELDS) }).post(body) }) { item(it.tree()) }
        }
        going(file.length())
        return i
    }

    /** In parts, each of which Google confirms: what broke off goes on after the last one, for up to a week. */
    private suspend fun large(name: String, file: File, going: (Long) -> Unit): Shelf.Item {
        val size = file.length()
        val mark = "$name $size"
        var way = withContext(Dispatchers.IO) { runCatching { half.readLines() }.getOrNull() }?.takeIf { it.size == 2 && it[0] == mark && it[1].startsWith("$base/") }?.get(1)
        var from = -1L // not known yet
        var again = 0
        while (true) {
            if (way == null) {
                way = inFolder { into -> ask({ r -> r.url(at("upload/drive/v3/files") { addQueryParameter("uploadType", "resumable"); addQueryParameter("fields", FIELDS) })
                    .header("X-Upload-Content-Type", BYTES.toString()).header("X-Upload-Content-Length", size.toString()).post(about(name, into)) }) { it.header("Location") } }?.takeIf { it.startsWith("$base/") } ?: throw IOException("no way up")
                withContext(Dispatchers.IO) { half.writeText("$mark\n$way") }
                from = 0
            }
            val to = way; val start = from; val n = if (start < 0) 0 else minOf(PART, size - start)
            val r = try {
                ask({ q -> q.url(to).header("Content-Range", if (start < 0) "bytes */$size" else "bytes $start-${start + n - 1}/$size")
                    .put(if (start < 0) ByteArray(0).toRequestBody() else Part(file, start, n) { going(start + it) }) }, patient = false) { a ->
                    if (a.code == 308) Step(a.header("Range")?.substringAfter('-')?.toLongOrNull()?.plus(1) ?: 0, null) else Step(size, item(a.tree()))
                }
            } catch (x: IOException) {
                val why = (x as? ShelfTrouble)?.why
                if (why == ShelfTrouble.Why.ASK || why == ShelfTrouble.Why.FULL || ++again > TRIES) throw x
                if (why == ShelfTrouble.Why.GONE) { way = null; continue } // Google forgot this upload: from the beginning
                delay(nap shl again); from = -1; continue // how much has arrived is asked first
            }
            if (r.done != null) { withContext(Dispatchers.IO) { half.delete() }; going(size); return r.done }
            if (r.to > maxOf(start, 0)) again = 0
            from = r.to.coerceAtMost(size); going(from)
        }
    }
    private class Step(val to: Long, val done: Shelf.Item?)

    override suspend fun get(item: Shelf.Item, to: File, coming: (Long) -> Unit) {
        val have = to.length()
        if (have == item.size && have > 0) return
        val from = if (have > item.size) 0 else have
        ask({ r -> r.url(at("drive/v3/files/${item.id}") { addQueryParameter("alt", "media") }).apply { if (from > 0) header("Range", "bytes=$from-") } }) { a ->
            var n = if (a.code == 206) from else 0
            FileOutputStream(to, n > 0).use { out ->
                val part = ByteArray(64 shl 10); val source = a.body.byteStream()
                while (true) { val k = source.read(part); if (k < 0) break; out.write(part, 0, k); n += k; coming(n) }
            }
            if (n != item.size) throw IOException("$n of ${item.size}")
        }
    }

    override suspend fun drop(id: String) {
        try { ask({ it.url(at("drive/v3/files/$id")).delete() }) { } } catch (x: ShelfTrouble) { if (x.why != ShelfTrouble.Why.GONE) throw x } // gone is what was wanted
    }

    /** The mark changes with the first question: an older version of this app, on another phone, looks for "copy" alone and leaves this file in peace. */
    override suspend fun pin(id: String): Shelf.Item? = try {
        ask({ r -> r.url(at("drive/v3/files/$id") { addQueryParameter("fields", "$FIELDS,trashed") }).patch(buildJsonObject { put("appProperties", mark("only")) }.toString().toRequestBody(JSON)) }) { a -> a.tree().let { o -> if (o.word("trashed") == "false") item(o) else null } }
    } catch (x: ShelfTrouble) { if (x.why != ShelfTrouble.Why.GONE) throw x; null }

    override suspend fun room(): Shelf.Room = owner().let { Shelf.Room(it.used, it.room?.plus(it.used)) }

    // ----

    private fun at(path: String, more: okhttp3.HttpUrl.Builder.() -> Unit = {}) = "$base/$path".toHttpUrl().newBuilder().apply(more).build()
    private fun about(name: String, into: String) = buildJsonObject { put("name", name); put("parents", buildJsonArray { add(JsonPrimitive(into)) }); put("appProperties", mark("copy")) }.toString().toRequestBody(JSON)
    private fun mark(what: String) = buildJsonObject { put(MARK, what) }
    private fun marked(what: String) = "appProperties has { key='$MARK' and value='$what' }"

    @Volatile private var folder: String? = null
    /** The folder: the oldest one that is there, or a new one. */
    private suspend fun folder(): String = folder ?: (find() ?: make()).also { folder = it }
    private suspend fun find(): String? = ask({ r -> r.url(at("drive/v3/files") {
        addQueryParameter("q", "mimeType = '$FOLDER' and ${marked("folder")} and trashed = false"); addQueryParameter("orderBy", "createdTime"); addQueryParameter("pageSize", "1"); addQueryParameter("fields", "files(id)")
    }) }) { (it.tree()["files"] as? JsonArray)?.firstOrNull()?.jsonObject.word("id") }
    private suspend fun make(): String {
        val about = buildJsonObject { put("name", name); put("mimeType", FOLDER); put("description", "The encrypted copy of your chats, photos and files. Only $name opens it, with your code or recovery key. If you delete something here, it is missing when you come back on a new phone."); put("appProperties", mark("folder")) }
        return ask({ r -> r.url(at("drive/v3/files") { addQueryParameter("fields", "id") }).post(about.toString().toRequestBody(JSON)) }) { it.tree().word("id") } ?: throw IOException("no folder")
    }
    /** The person may delete the folder at any moment: then it is made again, once. */
    private suspend fun <T> inFolder(put: suspend (String) -> T): T = try { put(folder()) } catch (x: ShelfTrouble) {
        if (x.why != ShelfTrouble.Why.GONE) throw x
        folder = null; put(folder())
    }
    private fun item(o: JsonElement) = o.jsonObject.let { Shelf.Item(it.word("id") ?: throw IOException("no id"), it.word("name").orEmpty(), it.number("size") ?: 0, it.word("sha256Checksum")?.let(::print).orEmpty()) }
    /** Google writes the fingerprint in sixteens, this app in sixty-fours. */
    private fun print(hex: String) = if (hex.length == 64 && hex.all { it.isDigit() || it in 'a'..'f' }) hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray().b64() else ""
    private fun JsonObject?.word(k: String) = (this?.get(k) as? JsonPrimitive)?.contentOrNull
    private fun JsonObject?.number(k: String) = (this?.get(k) as? JsonPrimitive)?.longOrNull
    private fun Response.tree(): JsonObject = try { json.parseToJsonElement(body.string()).jsonObject } catch (x: IllegalArgumentException) { throw IOException("not understood", x) }

    /** One question to Google. What passes by itself is asked again after a growing pause; [patient] false: who asks takes care of that. */
    private suspend fun <T> ask(make: (Request.Builder) -> Request.Builder, patient: Boolean = true, read: (Response) -> T): T {
        var pass = token(null)
        var renewed = false; var tries = 0
        while (true) {
            val r = http.newCall(make(Request.Builder().header("Authorization", "Bearer $pass")).build()).answer()
            val why = withContext(Dispatchers.IO) { r.use { if (it.isSuccessful || it.code == 308) return@withContext Result.success(read(it)); Result.failure<T>(trouble(it)) } }
            val x = why.exceptionOrNull() ?: return why.getOrThrow()
            if (r.code == 401) {
                if (renewed) throw ShelfTrouble(ShelfTrouble.Why.ASK)
                renewed = true; pass = token(pass); continue
            }
            if (!patient || (x as? ShelfTrouble)?.why != ShelfTrouble.Why.BUSY || ++tries > TRIES) throw x
            delay((nap shl tries) + (0..nap).random())
        }
    }

    private fun trouble(r: Response): IOException {
        val said = runCatching { r.body.string() }.getOrDefault("")
        val reason = runCatching { ((json.parseToJsonElement(said).jsonObject["error"]?.jsonObject?.get("errors") as? JsonArray)?.firstOrNull() as? JsonObject).word("reason") }.getOrNull().orEmpty()
        return when {
            r.code == 404 || r.code == 410 -> ShelfTrouble(ShelfTrouble.Why.GONE)
            reason == "storageQuotaExceeded" -> ShelfTrouble(ShelfTrouble.Why.FULL)
            r.code == 429 || r.code >= 500 || r.code == 403 && "LimitExceeded" in reason -> ShelfTrouble(ShelfTrouble.Why.BUSY, reason)
            r.code == 403 && reason in NOT_ALLOWED -> ShelfTrouble(ShelfTrouble.Why.ASK, reason)
            else -> IOException("Drive said ${r.code} $reason")
        }
    }

    companion object {
        private const val SMALL = 4L shl 20
        /** Google wants a multiple of 256 KB. */
        private const val PART = 8L shl 20
        private const val TRIES = 4
        private const val FIELDS = "id,name,size,sha256Checksum"
        private const val FOLDER = "application/vnd.google-apps.folder"
        /** What is ours carries this, for this app alone to read. */
        private const val MARK = "kept"
        private val JSON = "application/json; charset=UTF-8".toMediaType()
        private val BYTES get() = OCTETS
        private val NOT_ALLOWED = setOf("insufficientPermissions", "insufficientFilePermissions", "appNotAuthorizedToFile", "authError", "forbidden")
        private val client by lazy { OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).writeTimeout(90, TimeUnit.SECONDS).build() }
    }
}

/** Sends it, and waits without holding a thread. */
internal suspend fun Call.answer(): Response = suspendCancellableCoroutine { c ->
    c.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = c.resumeWithException(e)
        override fun onResponse(call: Call, response: Response) = c.resume(response) { _, r, _ -> r.close() }
    })
}

/** A piece of a file, and how much of it has gone out. */
internal class Part(private val file: File, private val from: Long, private val n: Long, private val going: (Long) -> Unit) : RequestBody() {
    override fun contentType() = OCTETS
    override fun contentLength() = n
    override fun writeTo(sink: BufferedSink) = RandomAccessFile(file, "r").use { f ->
        f.seek(from); val part = ByteArray(64 shl 10); var gone = 0L
        while (gone < n) { val k = f.read(part, 0, minOf(part.size.toLong(), n - gone).toInt()); if (k < 0) throw IOException("the file became shorter"); sink.write(part, 0, k); gone += k; going(gone) }
    }
}

private val OCTETS = "application/octet-stream".toMediaType()
