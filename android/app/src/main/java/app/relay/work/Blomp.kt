package app.relay.work

import app.relay.core.Shelf
import app.relay.core.ShelfTrouble
import app.relay.core.json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * The person's own room at Blomp, which is OpenStack: Keystone lets in, with the e-mail address and the password of the account, and Swift
 * keeps the files, in a container that is called like the address. Everything that goes in is encrypted before (see [app.relay.core.Attic]).
 *
 * The password goes to [Doors.enter] and nowhere else. What comes back for it is a token: it stays in memory, and when it is not taken any
 * more a new one is fetched, once. Neither ever goes over an open line, and neither follows to another address.
 *
 * In the container this app sees and touches only what begins with [folder]; the rest is the person's. The account above the container is
 * never asked for anything: many people may share it.
 *
 * Swift compares the MD5 of what arrives with the one that was sent along and says it in every list: so nothing has to be read back that this phone laid down itself.
 */
class Blomp(
    seen: File, override val user: String, private val word: String, private val folder: String,
    private val doors: Doors = Doors(), private val http: OkHttpClient = PieceShelf.client, private val nap: Long = 1_000, piece: Long = PieceShelf.PIECE, private val clock: () -> Long = System::currentTimeMillis,
) : PieceShelf(seen, Way.BLOMP, piece, clock) {
    /** [enter]: where the password goes. [front]: Blomp's own address for files, for when the one it names cannot be reached safely. [plain]: only in the tests, addresses that may be asked over an open line. */
    class Doors(val enter: String = ENTER, val front: String = "https://storage.blomp.com", val plain: Set<String> = emptySet()) {
        internal fun safe(u: HttpUrl) = u.isHttps || "${u.scheme}://${u.host}:${u.port}" in plain
    }

    override val named: Boolean get() = true

    // ---- the way in

    /** [into]: the container. [life]: for how many seconds the token holds, when that was said. */
    private class Pass(val token: String, val into: HttpUrl, val life: Long?)
    private val gate = Mutex()
    @Volatile private var pass: Pass? = null
    /** The door said no: what it said, when, and how often in a row. A password that is not taken is not tried again and again, or the account would be locked. */
    private class No(val detail: String, val at: Long, val times: Int)
    @Volatile private var no: No? = null

    /** For the live check: how long a token holds, in seconds, and the computer the files lie at. */
    internal val life: Long? get() = pass?.life
    internal val host: String? get() = pass?.into?.host

    /** The pass of now, or a new one when [old] is not taken any more. */
    private suspend fun pass(old: Pass?): Pass = gate.withLock {
        pass?.takeIf { it !== old }?.let { return@withLock it }
        pass = null
        no?.let { n -> if (clock() - n.at in 0 until (REST shl (n.times - 1).coerceAtMost(5))) throw ShelfTrouble(ShelfTrouble.Why.ASK, n.detail, place) }
        try { enter().also { pass = it; no = null } } catch (x: ShelfTrouble) {
            if (x.why == ShelfTrouble.Why.ASK) no = No(x.detail, clock(), (no?.times ?: 0) + 1)
            throw x
        }
    }

    private suspend fun enter(): Pass {
        val door = doors.enter.toHttpUrl().also { check(doors.safe(it)) }
        var newer = false; var tries = 0
        while (true) {
            val ask = Request.Builder().url(door.newBuilder().addPathSegments(if (newer) "v3/auth/tokens" else "v2.0/tokens").build()).post((if (newer) third() else second()).toString().toRequestBody(JSON))
            val r = http.newCall(ask.build()).answer()
            val said = withContext(Dispatchers.IO) { r.use { it.text() } }
            when {
                r.isSuccessful -> return read(said.tree(), r.header("X-Subject-Token"))
                r.code == 401 -> throw ShelfTrouble(ShelfTrouble.Why.ASK, why(said), place)
                busy(r.code) && r.code != 501 -> { if (++tries > TRIES) throw ShelfTrouble(ShelfTrouble.Why.BUSY, "${r.code}", place); delay((nap shl tries) + (0..nap).random()) }
                !newer -> { newer = true; tries = 0 } // this way in was taken down
                r.code == 403 -> throw ShelfTrouble(ShelfTrouble.Why.ASK, CLOSED, place)
                else -> throw odd("door ${r.code}")
            }
        }
    }

    private fun second() = buildJsonObject { putJsonObject("auth") { put("tenantName", TENANT); putJsonObject("passwordCredentials") { put("username", user); put("password", word) } } }
    private fun third() = buildJsonObject { putJsonObject("auth") {
        putJsonObject("identity") { put("methods", buildJsonArray { add(JsonPrimitive("password")) }); putJsonObject("password") { putJsonObject("user") { put("name", user); put("password", word); putJsonObject("domain") { put("id", "default") } } } }
        putJsonObject("scope") { putJsonObject("project") { put("name", TENANT); putJsonObject("domain") { put("id", "default") } } }
    } }

    /** Both ways in answer the same, in other words. */
    private suspend fun read(said: JsonObject, head: String?): Pass {
        val old = said.sub("access"); val new = said.sub("token")
        val about = old?.sub("token") ?: new ?: throw odd("no token")
        val token = if (old != null) about.word("id") else head
        if (token.isNullOrEmpty() || token.any { it <= ' ' || it > '~' }) throw odd("no token")
        val all = ((old?.get("serviceCatalog") ?: new?.get("catalog")) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.filter { it.word("type") == "object-store" }.flatMap { (it["endpoints"] as? JsonArray).orEmpty() }.mapNotNull { it as? JsonObject }
        val at = all.firstNotNullOfOrNull { if (old != null) it.word("publicURL") else it.word("url").takeIf { _ -> it.word("interface") == "public" } } ?: throw odd("no place for files")
        // The container is called as the account is written there, whatever the person did with small and capital letters.
        val name = (old?.sub("user") ?: new?.sub("user"))?.let { it.word("name") ?: it.word("username") }?.takeIf { it.equals(user, true) } ?: user
        val from = time(about.word("issued_at")); val to = time(about.word("expires") ?: about.word("expires_at"))
        return Pass(token, store(at).newBuilder().addPathSegment(name).build(), if (from != null && to != null) to - from else null)
    }

    /** The address for files, only over a line that nobody else can read, and only when Swift answers there. Nothing is sent along with this question. */
    private suspend fun store(said: String): HttpUrl {
        val named = said.toHttpUrlOrNull()?.takeIf { it.username.isEmpty() && it.password.isEmpty() && it.query == null } ?: throw odd("no address")
        val front = doors.front.toHttpUrl().also { check(doors.safe(it)) }
        val all = listOf(if (doors.safe(named)) named else named.newBuilder().scheme("https").build(), named.newBuilder().scheme(front.scheme).host(front.host).port(front.port).build()).distinct()
        var lost: IOException? = null
        for (u in all) try {
            val r = http.newCall(Request.Builder().url(u.newBuilder().encodedPath("/info").build()).build()).answer()
            if (withContext(Dispatchers.IO) { r.use { it.isSuccessful && it.text().tree().sub("swift") != null } }) return u
            lost = null
        } catch (_: ShelfTrouble) { lost = null } catch (x: IOException) { lost = x }
        throw lost ?: odd("no safe way to the files") // not even Blomp's own address was reached: that is the network
    }

    // ---- the folder

    private fun at(p: Pass, part: String) = p.into.newBuilder().addPathSegment(folder).addPathSegment(part).build()

    override suspend fun all(): List<Entry> {
        val all = ArrayList<Entry>(); var last = ""
        while (true) {
            val some = try {
                ask({ p -> url(p.into.newBuilder().addQueryParameter("prefix", "$folder/").addQueryParameter("delimiter", "/").addQueryParameter("format", "json").addQueryParameter("limit", "$PAGE").apply { if (last.isNotEmpty()) addQueryParameter("marker", last) }.build()) }) { it.text().ifBlank { "[]" }.let(::parse) as? JsonArray ?: throw odd("no list") }
            } catch (x: ShelfTrouble) { if (x.why != ShelfTrouble.Why.GONE) throw x; return all }
            if (some.isEmpty()) return all // how many come at once is up to the place: only an empty page is the end
            var next = last
            for (o in some) {
                val f = o as? JsonObject ?: throw odd("no list")
                val name = f.word("name") ?: f.word("subdir") ?: throw odd("no list")
                if (name > next) next = name
                if (f["name"] != null && name.startsWith("$folder/")) all += Entry(name.substring(folder.length + 1), (f["bytes"] as? JsonPrimitive)?.longOrNull ?: -1, f.word("hash"))
            }
            if (next == last) throw odd("the list goes round in circles")
            last = next
        }
    }

    override suspend fun one(part: String): Entry? = try {
        ask({ url(at(it, part)).header("Accept-Encoding", "identity").head() }) { Entry(part, it.header("Content-Length")?.toLongOrNull() ?: -1, it.mark()) }
    } catch (x: ShelfTrouble) { if (x.why != ShelfTrouble.Why.GONE) throw x; null }

    override suspend fun send(part: String, body: RequestBody, md5: String?): Boolean {
        val send = suspend { ask({ url(at(it, part)).header("ETag", md5.orEmpty()).put(body) }, fine = { it == OTHERWISE }) { it.isSuccessful && it.mark() == md5 } }
        return try { send() } catch (x: ShelfTrouble) {
            if (x.why != ShelfTrouble.Why.GONE) throw x
            ask({ url(it.into).put(ByteArray(0).toRequestBody()) }) { } // the container is made with the account, or now
            send()
        }
    }
    override suspend fun fetch(part: String, from: Long, read: (Response) -> Unit) = ask({ url(at(it, part)).header("Accept-Encoding", "identity").apply { if (from > 0) header("Range", "bytes=$from-") } }, read = read)
    override suspend fun take(part: String) = ask({ url(at(it, part)).delete() }) { }

    /** What the container says. How much is free is only known when it carries a limit of its own. */
    override suspend fun room(): Shelf.Room? = try {
        ask({ url(it.into).head() }) { r -> r.header("X-Container-Bytes-Used")?.toLongOrNull()?.let { Shelf.Room(it, r.header("X-Container-Meta-Quota-Bytes")?.toLongOrNull()?.takeIf { q -> q > 0 }) } }
    } catch (x: ShelfTrouble) { if (x.why != ShelfTrouble.Why.GONE) throw x; null }

    /** The person asks for it now, so the door is tried whatever it said before. */
    override suspend fun trial(aside: File): Shelf.Room? { gate.withLock { no = null; pass = null }; return super.trial(aside) }

    // ---- the questions

    /** One question about the files. A token that is not taken any more is exchanged once; what passes by itself is asked again after a growing pause. */
    private suspend fun <T> ask(make: Request.Builder.(Pass) -> Request.Builder, fine: (Int) -> Boolean = { false }, read: (Response) -> T): T {
        var p = pass(null); var renewed = false; var tries = 0
        while (true) {
            val r = http.newCall(Request.Builder().header("X-Auth-Token", p.token).make(p).build()).answer()
            val said = withContext(Dispatchers.IO) { r.use { if (it.isSuccessful || fine(it.code)) Result.success(read(it)) else Result.failure<T>(trouble(it.code)) } }
            val x = said.exceptionOrNull() ?: return said.getOrThrow()
            if (r.code == 401) {
                if (renewed) throw odd("a new token is not taken")
                renewed = true; p = pass(p); continue
            }
            if ((x as? ShelfTrouble)?.why != ShelfTrouble.Why.BUSY || ++tries > TRIES) throw x
            delay((nap shl tries) + (0..nap).random())
        }
    }

    private fun busy(code: Int) = code == 408 || code == 425 || code == 429 || code == 498 || code in 500..599 // 498: Swift, when somebody asks too often
    private fun trouble(code: Int): IOException = when {
        code == 403 -> ShelfTrouble(ShelfTrouble.Why.ASK, SHUT, place)
        code == 404 || code == 410 -> ShelfTrouble(ShelfTrouble.Why.GONE, "", place)
        code == 413 || code == 507 -> ShelfTrouble(ShelfTrouble.Why.FULL, "", place) // 413: more than the account may hold; a piece is never too large for the place
        busy(code) -> ShelfTrouble(ShelfTrouble.Why.BUSY, "$code", place)
        else -> odd("$code")
    }

    /** Keystone says 401 for all of these; now and then it says in words which one it is. */
    private fun why(said: String): String = runCatching { (parse(said) as? JsonObject)?.sub("error")?.word("message") }.getOrNull().orEmpty().lowercase().let {
        when { "locked" in it -> LOCKED; "disabled" in it -> CLOSED; "password" in it && "expired" in it -> OLD; else -> "" }
    }

    private fun Response.mark() = header("Etag")?.trim('"')?.lowercase()
    private fun Response.text(): String = body.source().let { s -> s.request(MOST); if (s.buffer.size > MOST) throw odd("says too much"); s.buffer.readUtf8() }
    private fun parse(s: String): JsonElement = try { json.parseToJsonElement(s) } catch (_: IllegalArgumentException) { throw odd("not understood") }
    private fun String.tree(): JsonObject = parse(this) as? JsonObject ?: throw odd("not understood")
    private fun JsonObject.sub(k: String) = this[k] as? JsonObject
    private fun JsonObject.word(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull

    companion object {
        const val ENTER = "https://authenticate.blomp.com"
        /** Where the person opens an account, and where they sign in. */
        const val NEW = "https://dashboard.blomp.com/register"
        const val OWN = "https://dashboard.blomp.com/"
        /** Where Blomp sends its letter once more, and where it makes a new password. */
        const val LETTER = "https://dashboard.blomp.com/resend_verify"
        const val FORGOT = "https://dashboard.blomp.com/password/reset"
        /** What [ShelfTrouble.detail] says when [ShelfTrouble.Why.ASK] has a reason of its own: too many wrong passwords; no account any more; the password has to be changed; the storage does not open. */
        const val LOCKED = "locked"; const val CLOSED = "closed"; const val OLD = "expired"; const val SHUT = "shut"
        private const val TENANT = "storage"
        private const val OTHERWISE = 422
        private const val PAGE = 10_000
        /** 10,000 names with all that is said about them. */
        private const val MOST = 16L shl 20
        private const val REST = 1_800_000L
        private val JSON = "application/json".toMediaType()

        /** The older way in says 2026-12-28T16:31:49Z, sometimes without the Z. */
        private fun time(s: String?): Long? = s?.let { runCatching { OffsetDateTime.parse(if (it.last().isDigit() && '+' !in it) it + "Z" else it, DateTimeFormatter.ISO_OFFSET_DATE_TIME).withOffsetSameInstant(ZoneOffset.UTC).toEpochSecond() }.getOrNull() }
    }
}
