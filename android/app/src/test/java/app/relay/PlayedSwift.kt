package app.relay

import app.relay.core.json
import app.relay.work.Blomp
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.concurrent.Executors

/** Blomp, played on this computer as the documents of OpenStack describe it: Keystone (v2.0 and v3) lets in, Swift keeps the files. One account in the tenant "storage". No real one is asked. */
class PlayedSwift {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { executor = Executors.newCachedThreadPool(); createContext("/") { x -> try { answer(x) } finally { x.close() } }; start() }
    /** Nobody who asks here is let in, and all that is said is written down: an address over an open line. */
    private val open = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { createContext("/") { x -> overheard += "${x.requestMethod} ${x.requestURI} ${x.requestHeaders.entries}"; x.sendResponseHeaders(200, -1); x.close() }; start() }
    val overheard: MutableList<String> = java.util.Collections.synchronizedList(ArrayList())
    fun close() { server.stop(0); open.stop(0) }

    val mail = "local.user+copy@example.test"
    @Volatile var opens = "the word of the account"
    fun base() = "http://127.0.0.1:${server.address.port}"
    fun openLine() = "http://127.0.0.1:${open.address.port}"
    fun doors() = Blomp.Doors(base(), base(), setOf(base()))

    // ---- how it behaves
    var older = true; var newer = true
    /** What Keystone says besides 401. */
    var refusal = "The request you have made requires authentication."
    /** What the door, and what the files, answer next. */
    val door = ArrayDeque<Int>(); val bad = ArrayDeque<Int>()
    /** The address of the files, as the catalog names it. Null: the one of this place. */
    var named: String? = null
    var swift = true
    /** So many more questions a token is good for. */
    var holds = Int.MAX_VALUE
    /** May this account use the storage? Is the container there, and may it be made? */
    var allowed = true; var container = true; var makes = true
    var quota = -1L; var tellsQuota = true
    var page = 10_000; var ranges = true
    /** From this PUT on the line breaks after [cut] bytes, and nothing lies there. */
    var cutFrom = Int.MAX_VALUE; val cut = 20_000
    var spoils = 0
    /** These are missing in the lists, though they lie there: a list of Swift can be behind. */
    val late = HashSet<String>()

    val files = java.util.TreeMap<String, ByteArray>()
    val asks = ArrayList<String>()
    /** How often somebody tried to get in, by the way they came. */
    val entered = ArrayList<String>()
    private val tokens = HashMap<String, Int>()
    private var n = 0
    fun count(what: String) = synchronized(this) { asks.count { it.startsWith(what) } }
    fun ours() = synchronized(this) { files.keys.filter { it.startsWith("Wagtongue/") } }
    fun endTokens() = synchronized(this) { tokens.clear() }

    private fun md5(b: ByteArray) = MessageDigest.getInstance("MD5").digest(b).joinToString("") { "%02x".format(it) }
    private fun HttpExchange.say(code: Int, text: ByteArray = ByteArray(0)) { requestBody.readBytes(); sendResponseHeaders(code, if (text.isEmpty()) -1 else text.size.toLong()); if (text.isNotEmpty()) responseBody.write(text) }
    private fun HttpExchange.say(code: Int, o: Any) = say(code, "$o".toByteArray())
    private fun JsonObject.at(vararg k: String): JsonObject = k.fold(this) { o, x -> o.getValue(x).jsonObject }
    private fun JsonObject.word(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull

    private fun answer(x: HttpExchange): Unit = synchronized(this) {
        val path = x.requestURI.path; val how = x.requestMethod
        when {
            path == "/v2.0/tokens" || path == "/v3/auth/tokens" -> enter(x, path.startsWith("/v2"))
            path == "/info" -> if (swift) x.say(200, """{"swift":{"max_file_size":5368709122},"slo":{}}""".toByteArray()) else x.say(404)
            path.startsWith("/v1/AUTH_storage") -> { asks += "$how ${path.removePrefix("/v1/AUTH_storage")}"; files(x, path.removePrefix("/v1/AUTH_storage").removePrefix("/"), how) }
            else -> x.say(404)
        }
    }

    private fun enter(x: HttpExchange, second: Boolean) {
        val o = json.parseToJsonElement(x.requestBody.readBytes().decodeToString()).jsonObject.at("auth")
        entered += if (second) "v2" else "v3"
        door.removeFirstOrNull()?.let { return x.say(it) }
        if (if (second) !older else !newer) return x.say(404)
        val u = if (second) o.at("passwordCredentials") else o.at("identity", "password", "user")
        val name = u.word("username") ?: u.word("name"); val tenant = if (second) o.word("tenantName") else o.at("scope", "project").word("name")
        if (!name.equals(mail, true) || u.word("password") != opens || tenant != "storage") return x.say(401, buildJsonObject { putJsonObject("error") { put("message", refusal); put("code", 401); put("title", "Unauthorized") } })
        val token = "gAAAA${++n}"; tokens[token] = holds
        val at = (named ?: base()) + "/v1/AUTH_storage"
        x.responseHeaders.add("X-Subject-Token", token)
        x.say(if (second) 200 else 201, if (second) buildJsonObject { putJsonObject("access") {
            putJsonObject("token") { put("id", token); put("issued_at", "2026-12-28T10:00:00.000000"); put("expires", "2026-12-28T11:00:00Z"); putJsonObject("tenant") { put("name", "storage") } }
            putJsonObject("user") { put("username", mail); put("name", mail) }
            put("serviceCatalog", buildJsonArray { add(service("identity", buildJsonObject { put("publicURL", "http://elsewhere.example.org/v2.0") })); add(service("object-store", buildJsonObject { put("publicURL", at); put("internalURL", "http://10.0.0.1:8080") })) })
        } } else buildJsonObject { putJsonObject("token") {
            put("issued_at", "2026-12-28T10:00:00.000000Z"); put("expires_at", "2026-12-28T11:00:00.000000Z"); putJsonObject("user") { put("name", mail) }
            putJsonArray("catalog") { add(service("object-store", buildJsonObject { put("interface", "internal"); put("url", "http://10.0.0.1:8080") }, buildJsonObject { put("interface", "public"); put("url", at) })) }
        } })
    }
    private fun service(type: String, vararg ends: JsonObject) = buildJsonObject { put("type", type); put("endpoints", JsonArray(ends.toList())) }

    private fun files(x: HttpExchange, path: String, how: String) {
        val token = x.requestHeaders.getFirst("X-Auth-Token"); val left = tokens[token] ?: return x.say(401)
        if (left <= 0) { tokens.remove(token); return x.say(401) }; tokens[token!!] = left - 1
        bad.removeFirstOrNull()?.let { return x.say(it) }
        if (!allowed) return x.say(403)
        val name = path.substringAfter('/', "")
        if (path.substringBefore('/') != mail) return x.say(403) // the container of somebody else, or the account above
        if (name.isEmpty() && how == "PUT") { if (!makes) return x.say(403); container = true; return x.say(201) }
        if (!container) return x.say(404)
        val used = files.values.sumOf { it.size.toLong() }
        val f = files[name]
        when (how) {
            "GET" -> if (name.isEmpty()) list(x) else if (f == null) x.say(404) else {
                x.responseHeaders.add("Etag", md5(f)); val from = x.requestHeaders.getFirst("Range")?.takeIf { ranges }?.removeSurrounding("bytes=", "-")?.toInt()
                if (from == null) x.say(200, f) else x.say(206, f.copyOfRange(from, f.size))
            }
            "HEAD" -> {
                if (name.isEmpty()) { x.responseHeaders.add("X-Container-Bytes-Used", "$used"); if (quota >= 0 && tellsQuota) x.responseHeaders.add("X-Container-Meta-Quota-Bytes", "$quota") }
                else { if (f == null) return x.say(404); x.responseHeaders.add("Etag", md5(f)); x.responseHeaders.add("Content-Length", "${f.size}") }
                x.sendResponseHeaders(if (name.isEmpty()) 204 else 200, -1)
            }
            "PUT" -> {
                if (asks.count { it.startsWith("PUT") } >= cutFrom) { x.requestBody.readNBytes(cut); return }
                val b = x.requestBody.readBytes()
                if (quota >= 0 && used + b.size > quota) return x.say(413)
                if (spoils > 0) { spoils--; b[b.size / 2] = (b[b.size / 2] + 1).toByte() }
                if (x.requestHeaders.getFirst("Etag")?.let { it != md5(b) } == true) return x.say(422)
                files[name] = b; x.responseHeaders.add("Etag", md5(b)); x.say(201)
            }
            "DELETE" -> x.say(if (files.remove(name) != null) 204 else 404)
            else -> x.say(405)
        }
    }

    private fun list(x: HttpExchange) {
        val q = x.requestURI.rawQuery.orEmpty().split('&').associate { java.net.URLDecoder.decode(it.substringBefore('='), "UTF-8") to java.net.URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        val prefix = q["prefix"].orEmpty(); val mark = q["marker"].orEmpty()
        val names = files.keys.filter { it.startsWith(prefix) && it !in late }.map { n -> n.indexOf('/', prefix.length).let { if (it >= 0 && q["delimiter"] == "/") n.take(it + 1) else n } }.distinct().filter { it > mark }.take(minOf(page, q["limit"]?.toInt() ?: page))
        x.say(200, buildJsonArray { for (n in names) add(buildJsonObject { val f = files[n]; if (f == null) put("subdir", n) else { put("name", n); put("bytes", f.size); put("hash", md5(f)); put("content_type", "application/octet-stream") } }) })
    }
}
