package app.relay

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertTrue
import java.net.InetSocketAddress
import java.net.URI
import java.util.Base64
import java.util.concurrent.Executors

/** A place that speaks WebDAV, played on this computer, for one user with one password. */
open class PlayedPlace {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { executor = Executors.newCachedThreadPool(); createContext("/") { x -> try { answer(x) } finally { x.close() } }; start() }
    /** The password that opens it now. */
    var opens = "word for the app"
    fun close() = server.stop(0)

    inner class Lying(var bytes: ByteArray) { var mark = "\"m${++n}\"" }
    var n = 0
    /** By their path, as it is without signs in place of others. */
    val files = LinkedHashMap<String, Lying>()
    val folders = hashSetOf("/", "/my files/")
    val asks = ArrayList<String>()
    val bad = ArrayDeque<Int>()
    /** From this one on, of all files that go up, the line breaks each time after [cut] bytes; what came lies there. */
    var cutFrom = Int.MAX_VALUE; var cut = 40_000
    /** One byte of the next file arrives otherwise. */
    var spoils = 0
    var marks = true; var times = true; var ranges = true; var room = -1L; var limits = true
    /** How this place writes its answers. */
    var short = "D:"; var whole = false
    var elsewhere = 0

    fun base() = "http://127.0.0.1:${server.address.port}"
    var time = 1_790_000_000_000L
    fun ours() = files.keys.filter { it.startsWith("/my files/Wagtongue/") }
    fun count(what: String) = synchronized(this) { asks.count { it.startsWith(what) } }

    private fun HttpExchange.say(code: Int, text: ByteArray = ByteArray(0)) { sendResponseHeaders(code, if (text.isEmpty()) -1 else text.size.toLong()); if (text.isNotEmpty()) responseBody.write(text) }
    private fun one(path: String): String {
        val f = files[path]; val d = short; val at = (if (whole) base() else "") + URI(null, null, path, null).rawPath.replace("~", if (whole) "%7E" else "~")
        val free = if (room < 0) -3 else room - files.values.sumOf { it.bytes.size }
        val what = if (f == null) "<${d}resourcetype><${d}collection/></${d}resourcetype>" + if (limits) "<${d}quota-used-bytes>${files.values.sumOf { it.bytes.size }}</${d}quota-used-bytes><${d}quota-available-bytes>$free</${d}quota-available-bytes>" else ""
            else "<${d}resourcetype/><${d}getcontentlength>${f.bytes.size}</${d}getcontentlength>" + (if (marks) "<${d}getetag>${f.mark}</${d}getetag>" else "") + if (times) "<${d}getlastmodified>${f.mark.trim('"')}</${d}getlastmodified>" else ""
        return "<${d}response><${d}href>$at</${d}href><${d}propstat><${d}prop>$what</${d}prop><${d}status>HTTP/1.1 200 OK</${d}status></${d}propstat>" +
            "<${d}propstat><${d}prop><${d}getetag/><${d}getcontentlength/></${d}prop><${d}status>HTTP/1.1 404 Not Found</${d}status></${d}propstat></${d}response>"
    }

    private fun answer(x: HttpExchange): Unit = synchronized(this) {
        val path = x.requestURI.path; val how = x.requestMethod
        asks += "$how $path"
        if (path.startsWith("/elsewhere")) { elsewhere++; return x.say(200, "x".toByteArray()) }
        if (x.requestHeaders.getFirst("Authorization") != "Basic " + Base64.getEncoder().encodeToString("local_user:$opens".toByteArray())) { x.requestBody.readBytes(); return x.say(401) }
        bad.removeFirstOrNull()?.let { x.requestBody.readBytes(); if (it == 302) x.responseHeaders.add("Location", "${base()}/elsewhere"); return x.say(it) }
        val above = path.trimEnd('/').substringBeforeLast('/') + "/"
        when (how) {
            "PROPFIND" -> {
                assertTrue("DAV:" in x.requestBody.readBytes().decodeToString())
                val folder = path.trimEnd('/') + "/"
                val all = if (path in files) listOf(path) else if (folder !in folders) return x.say(404) else listOf(folder) + if (x.requestHeaders.getFirst("Depth") == "1") (files.keys + folders).filter { it != folder && it.trimEnd('/').substringBeforeLast('/') + "/" == folder } else emptyList()
                val name = if (short.isEmpty()) "xmlns" else "xmlns:${short.trimEnd(':')}"
                x.say(207, "<?xml version=\"1.0\"?><${short}multistatus $name=\"DAV:\">${all.joinToString("") { one(it) }}</${short}multistatus>".toByteArray())
            }
            "MKCOL" -> if (above !in folders) x.say(409) else if (folders.add(path.trimEnd('/') + "/")) x.say(201) else x.say(405)
            "PUT" -> {
                if (above !in folders) { x.requestBody.readBytes(); return x.say(409) }
                if (asks.count { it.startsWith("PUT") } >= cutFrom) { files[path] = Lying(x.requestBody.readNBytes(cut)); return }
                val b = x.requestBody.readBytes()
                if (room >= 0 && files.values.sumOf { it.bytes.size } + b.size > room) return x.say(507)
                if (spoils > 0) { spoils--; b[b.size / 2] = (b[b.size / 2] + 1).toByte() }
                files[path] = Lying(b); x.say(201)
            }
            "GET" -> {
                val f = files[path] ?: return x.say(404)
                val from = x.requestHeaders.getFirst("Range")?.takeIf { ranges }?.removeSurrounding("bytes=", "-")?.toInt()
                if (from == null) x.say(200, f.bytes) else x.say(206, f.bytes.copyOfRange(from, f.bytes.size))
            }
            "DELETE" -> x.say(if (files.remove(path) != null) 204 else 404)
            else -> x.say(405)
        }
    }
}
