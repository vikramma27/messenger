package app.relay

import app.relay.core.Shelf
import app.relay.core.ShelfTrouble
import app.relay.work.Drive
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.Executors

/** Google Drive as its own documents describe it, on this computer: what goes up arrives whole, whatever happens on the way. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DriveTest {
    private class Lying(val id: String, val name: String, val bytes: ByteArray)
    private class Coming(val name: String, val size: Int) { var bytes = ByteArray(0) }
    private lateinit var server: HttpServer
    private lateinit var dir: File
    private val files = ArrayList<Lying>()
    private val open = HashMap<String, Coming>()
    private var n = 0
    /** What the next questions get instead of an answer: a status and Google's reason. */
    private val bad = ArrayDeque<Pair<Int, String>>()
    /** After so many bytes of an upload the line breaks. */
    private var cut = -1
    private var passes = setOf("pass-1"); private var asked = 0; private val asks = ArrayList<String>()

    @Before fun up() {
        dir = Files.createTempDirectory("drive").toFile()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { executor = Executors.newCachedThreadPool(); createContext("/") { x -> try { answer(x) } finally { x.close() } }; start() }
    }
    @After fun down() { server.stop(0); dir.deleteRecursively() }

    private fun base() = "http://127.0.0.1:${server.address.port}"
    private fun drive() = Drive(File(dir, "half"), base(), nap = 1) { old -> asks += old.toString(); if (old != null) asked++; "pass-${asked + 1}" }
    private fun file(size: Int, seed: Int = 1) = File(dir, "f$size-$seed").apply { writeBytes(ByteArray(size) { (it * seed + it / 251).toByte() }) }

    private fun HttpExchange.say(code: Int, text: String = "", vararg head: Pair<String, String>) { head.forEach { (k, v) -> responseHeaders.add(k, v) }; val b = text.toByteArray(); sendResponseHeaders(code, if (b.isEmpty()) -1 else b.size.toLong()); if (b.isNotEmpty()) responseBody.write(b) }
    private fun one(f: Lying) = """{"id":"${f.id}","name":"${f.name}","size":"${f.bytes.size}"}"""

    private fun answer(x: HttpExchange): Unit = synchronized(this) {
        val q = (x.requestURI.rawQuery ?: "").split("&").associate { it.substringBefore('=') to java.net.URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }
        val path = x.requestURI.path
        if (x.requestHeaders.getFirst("Authorization")?.removePrefix("Bearer ") !in passes) { x.requestBody.readBytes(); return x.say(401, """{"error":{"code":401,"errors":[{"reason":"authError"}]}}""") }
        bad.removeFirstOrNull()?.let { (code, why) -> x.requestBody.readBytes(); return x.say(code, """{"error":{"code":$code,"errors":[{"domain":"usageLimits","reason":"$why"}]}}""") }
        when {
            path == "/drive/v3/about" -> x.say(200, """{"user":{"emailAddress":"person@example.org"},"storageQuota":{"limit":"1000","usage":"400"}}""")
            path == "/drive/v3/files" && x.requestMethod == "GET" -> {
                assertEquals("appDataFolder", q["spaces"]); val from = q["pageToken"]?.toInt() ?: 0; val all = files.reversed()
                val part = all.drop(from).take(3); val next = if (from + 3 < all.size) "\"nextPageToken\":\"${from + 3}\"," else ""
                x.say(200, """{$next"files":[${part.joinToString(",") { one(it) }}]}""")
            }
            path == "/upload/drive/v3/files" && q["uploadType"] == "multipart" -> {
                val edge = x.requestHeaders.getFirst("Content-Type").substringAfter("boundary=").trim('"'); val all = x.requestBody.readBytes().toString(Charsets.ISO_8859_1)
                val parts = all.split("--$edge").drop(1).dropLast(1).map { it.substringAfter("\r\n\r\n").removeSuffix("\r\n") }
                assertTrue(parts[0], "\"parents\":[\"appDataFolder\"]" in parts[0])
                val f = Lying("id${++n}", Regex("\"name\":\"([^\"]+)\"").find(parts[0])!!.groupValues[1], parts[1].toByteArray(Charsets.ISO_8859_1)); files += f; x.say(200, one(f))
            }
            path == "/upload/drive/v3/files" && x.requestMethod == "POST" -> {
                val about = x.requestBody.readBytes().decodeToString(); assertTrue(about, "appDataFolder" in about)
                val id = "up${++n}"; open[id] = Coming(Regex("\"name\":\"([^\"]+)\"").find(about)!!.groupValues[1], x.requestHeaders.getFirst("X-Upload-Content-Length").toInt()); x.say(200, "", "Location" to "${base()}/upload/drive/v3/files?uploadType=resumable&upload_id=$id")
            }
            path == "/upload/drive/v3/files" && x.requestMethod == "PUT" -> {
                val c = open[q["upload_id"]] ?: run { x.requestBody.readBytes(); return x.say(404) }
                val range = x.requestHeaders.getFirst("Content-Range")
                if (!range.startsWith("bytes */")) {
                    val from = range.substringAfter(' ').substringBefore('-').toInt(); assertEquals("goes on where it stopped", c.bytes.size, from)
                    if (cut >= 0) { val some = x.requestBody.readNBytes(cut); cut = -1; c.bytes += some.copyOf(some.size / 262_144 * 262_144); x.close(); return }
                    c.bytes += x.requestBody.readBytes()
                }
                if (c.bytes.size == c.size) { val f = Lying("id${++n}", c.name, c.bytes); files += f; open.remove(q["upload_id"]); x.say(201, one(f)) }
                else if (c.bytes.isEmpty()) x.say(308) else x.say(308, "", "Range" to "bytes=0-${c.bytes.size - 1}")
            }
            path.startsWith("/drive/v3/files/") -> {
                val f = files.find { it.id == path.substringAfterLast('/') } ?: return x.say(404, """{"error":{"code":404,"errors":[{"reason":"notFound"}]}}""")
                if (x.requestMethod == "DELETE") { files -= f; return x.say(204) }
                val from = x.requestHeaders.getFirst("Range")?.substringAfter("bytes=")?.substringBefore('-')?.toInt() ?: 0
                val b = f.bytes.copyOfRange(from, f.bytes.size)
                if (cut >= 0) { x.sendResponseHeaders(if (from > 0) 206 else 200, b.size.toLong()); x.responseBody.write(b, 0, cut); x.responseBody.flush(); cut = -1; x.close(); return }
                x.sendResponseHeaders(if (from > 0) 206 else 200, if (b.isEmpty()) -1 else b.size.toLong()); if (b.isNotEmpty()) x.responseBody.write(b)
            }
            else -> x.say(400)
        }
    }

    private suspend fun why(block: suspend () -> Unit) = (runCatching { block() }.exceptionOrNull() as? ShelfTrouble)?.why

    @Test fun whatGoesUpComesDownTheSame() = runBlocking {
        val d = drive(); val small = file(70_000); val large = file(20_000_000, 3); var gone = 0L; var back = true
        val a = d.put("f-small", small) { gone = it }; assertEquals(70_000L, gone)
        val steps = ArrayList<Long>(); val b = d.put("f-large", large) { steps += it }
        assertEquals("it only goes forward", steps.sorted(), steps); assertEquals(20_000_000L, steps.last()); assertEquals(Shelf.Item(b.id, "f-large", 20_000_000), b)
        repeat(5) { d.put("n$it", file(10 + it)) }
        assertEquals("every page of the list, the newest first", listOf("n4", "n3", "n2", "n1", "n0", "f-large", "f-small"), d.list().map { it.name })
        for ((i, f) in listOf(a to small, b to large)) { val to = File(dir, "back-${i.name}"); d.get(i, to) { if (it > i.size) back = false }; assertArrayEquals(f.readBytes(), to.readBytes()) }
        assertTrue(back)
        d.drop(a.id); d.drop(a.id); assertEquals("twice is fine", 6, d.list().size)
        assertEquals(Drive.Owner("person@example.org", 400, 600), d.owner())
        assertEquals(ShelfTrouble.Why.GONE, why { d.get(a, File(dir, "x")) })
        assertFalse("nothing is remembered of what is done", File(dir, "half").exists())
    }

    @Test fun aLargeFileGoesOnWhereItBrokeOff() = runBlocking {
        val large = file(20_000_000, 5); cut = 3_000_000
        val i = drive().put("f-large", large); assertArrayEquals(large.readBytes(), files.single().bytes); assertEquals("one upload", 2, n); assertEquals(i.id, files.single().id)
        // The app is ended in the middle: the next one goes on with the same upload.
        files.clear(); n = 0; val other = file(12_000_000, 7)
        repeat(9) { bad += 500 to "backendError" }
        assertEquals(ShelfTrouble.Why.BUSY, why { drive().put("f-other", other) }); bad.clear()
        cut = 5_000_000
        val job = launch(Dispatchers.IO) { Drive(File(dir, "half"), base(), nap = 60_000) { "pass-1" }.put("f-other", other) } // it waits a minute before it goes on
        while (cut >= 0) delay(10)
        delay(300); job.cancelAndJoin(); assertTrue(File(dir, "half").exists()); val begun = open.size; assertEquals(1, begun)
        drive().put("f-other", other); assertArrayEquals(other.readBytes(), files.single().bytes); assertEquals("not a new one", begun - 1, open.size)
        // Google forgot the upload: it begins again by itself.
        files.clear(); File(dir, "half").writeText("f-third 9000000\n${base()}/upload/drive/v3/files?upload_id=long-ago")
        val third = file(9_000_000, 9); drive().put("f-third", third); assertArrayEquals(third.readBytes(), files.single().bytes)
        // What is remembered of another file, or leads somewhere else, is not used.
        File(dir, "half").writeText("f-fourth 9000000\nhttps://elsewhere.example/upload"); drive().put("f-fourth", third); assertEquals(2, files.size)
    }

    @Test fun aDownloadThatBreaksGoesOn() = runBlocking {
        val f = file(3_000_000); val d = drive(); val i = d.put("chats-1", f); val to = File(dir, "back")
        cut = 1_000_000
        assertTrue(runCatching { d.get(i, to) }.exceptionOrNull() is IOException); val have = to.length(); assertTrue("$have", have in 1..2_999_999)
        d.get(i, to); assertArrayEquals(f.readBytes(), to.readBytes())
        d.get(i, to); assertEquals("already here", 3_000_000L, to.length())
        to.appendBytes(ByteArray(10)); d.get(i, to); assertArrayEquals("too long: from the beginning", f.readBytes(), to.readBytes())
    }

    @Test fun everyRefusalHasItsName() = runBlocking {
        val d = drive()
        bad += 429 to "rateLimitExceeded"; bad += 403 to "userRateLimitExceeded"; bad += 503 to "backendError"
        assertEquals("what passes by itself is tried again", 0, d.list().size)
        repeat(9) { bad += 500 to "backendError" }; assertEquals(ShelfTrouble.Why.BUSY, why { d.list() }); bad.clear()
        bad += 403 to "storageQuotaExceeded"; assertEquals(ShelfTrouble.Why.FULL, why { d.put("f-a", file(100)) })
        bad += 403 to "storageQuotaExceeded"; assertEquals(ShelfTrouble.Why.FULL, why { d.put("f-b", file(5_000_000)) })
        bad += 403 to "insufficientPermissions"; assertEquals(ShelfTrouble.Why.ASK, why { d.list() })
        bad += 400 to "badRequest"; assertTrue(runCatching { d.list() }.exceptionOrNull().let { it is IOException && it !is ShelfTrouble })
        // An old pass is exchanged once; a person who took the permission back is asked.
        asks.clear(); passes = setOf("pass-2"); assertEquals(0, d.list().size); assertEquals(listOf("null", "pass-1"), asks)
        passes = emptySet(); assertEquals(ShelfTrouble.Why.ASK, why { d.list() })
        server.stop(0); assertNull("no network is no refusal", why { d.list() })
    }
}
