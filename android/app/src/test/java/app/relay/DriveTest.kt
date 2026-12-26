package app.relay

import app.relay.core.Attic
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
    private class Lying(val id: String, val name: String, val bytes: ByteArray, var into: String, val ours: Boolean = true) {
        /** Thrown away by the person; relied on by a phone; and what Google says the fingerprint is, when it is not that of the bytes. */
        var binned = false; var only = false; var sum: String? = null
    }
    private class Coming(val name: String, val size: Int, val into: String) { var bytes = ByteArray(0) }
    private class Folder(val id: String, val name: String, var binned: Boolean = false)
    /** The folders of the person's Drive that this app made, the oldest first. */
    private val folders = ArrayList<Folder>()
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
    private fun drive() = Drive(File(dir, "half"), "Wagtongue", base(), nap = 1) { old -> asks += old.toString(); if (old != null) asked++; "pass-${asked + 1}" }
    private fun file(size: Int, seed: Int = 1) = File(dir, "f$size-$seed").apply { writeBytes(ByteArray(size) { (it * seed + it / 251).toByte() }) }

    private fun HttpExchange.say(code: Int, text: String = "", vararg head: Pair<String, String>) { head.forEach { (k, v) -> responseHeaders.add(k, v) }; val b = text.toByteArray(); sendResponseHeaders(code, if (b.isEmpty()) -1 else b.size.toLong()); if (b.isNotEmpty()) responseBody.write(b) }
    /** The folder a new file names. It has to be there, and the file has to carry the mark by which it is found again wherever the person puts it. */
    private fun into(about: String): String? {
        assertTrue(about, "\"appProperties\":{\"kept\":\"copy\"}" in about); assertFalse("nothing goes into the hidden folder any more", "appDataFolder" in about)
        return Regex("\"parents\":\\[\"([^\"]+)\"]").find(about)!!.groupValues[1].takeIf { id -> folders.any { it.id == id } }
    }
    private val gone = """{"error":{"code":404,"errors":[{"reason":"notFound"}]}}"""
    private fun one(f: Lying) = """{"id":"${f.id}","name":"${f.name}","size":"${f.bytes.size}","sha256Checksum":"${f.sum ?: java.security.MessageDigest.getInstance("SHA-256").digest(f.bytes).joinToString("") { "%02x".format(it) }}","trashed":${f.binned}}"""

    private fun answer(x: HttpExchange): Unit = synchronized(this) {
        val q = (x.requestURI.rawQuery ?: "").split("&").associate { it.substringBefore('=') to java.net.URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }
        val path = x.requestURI.path
        if (x.requestHeaders.getFirst("Authorization")?.removePrefix("Bearer ") !in passes) { x.requestBody.readBytes(); return x.say(401, """{"error":{"code":401,"errors":[{"reason":"authError"}]}}""") }
        bad.removeFirstOrNull()?.let { (code, why) -> x.requestBody.readBytes(); return x.say(code, """{"error":{"code":$code,"errors":[{"domain":"usageLimits","reason":"$why"}]}}""") }
        when {
            path == "/drive/v3/about" -> x.say(200, """{"user":{"emailAddress":"person@example.org"},"storageQuota":{"limit":"1000","usage":"400"}}""")
            path == "/drive/v3/files" && x.requestMethod == "GET" -> {
                assertNull("the hidden folder is not asked any more", q["spaces"]); val what = q["q"].orEmpty(); assertTrue(what, "trashed = false" in what)
                if ("value='folder'" in what) { assertTrue(what, "mimeType = 'application/vnd.google-apps.folder'" in what); assertEquals("createdTime", q["orderBy"]); return x.say(200, """{"files":[${folders.filter { !it.binned }.joinToString(",") { """{"id":"${it.id}"}""" }}]}""") }
                assertTrue(what, "(appProperties has { key='kept' and value='copy' } or appProperties has { key='kept' and value='only' }) and" in what)
                assertTrue(q["fields"].orEmpty(), "sha256Checksum" in q["fields"].orEmpty())
                val from = q["pageToken"]?.toInt() ?: 0; val all = files.reversed().filter { f -> f.ours && !f.binned && folders.none { it.id == f.into && it.binned } }
                val part = all.drop(from).take(3); val next = if (from + 3 < all.size) "\"nextPageToken\":\"${from + 3}\"," else ""
                x.say(200, """{$next"files":[${part.joinToString(",") { one(it) }}]}""")
            }
            path == "/drive/v3/files" -> {
                val about = x.requestBody.readBytes().decodeToString(); assertTrue(about, "application/vnd.google-apps.folder" in about && "\"kept\":\"folder\"" in about)
                assertFalse("it lies openly in My Drive", "parents" in about); assertTrue("it says what it is", "\"description\":\"" in about)
                val f = Folder("folder${folders.size + 1}", Regex("\"name\":\"([^\"]+)\"").find(about)!!.groupValues[1]); folders += f; x.say(200, """{"id":"${f.id}"}""")
            }
            path == "/upload/drive/v3/files" && q["uploadType"] == "multipart" -> {
                val edge = x.requestHeaders.getFirst("Content-Type").substringAfter("boundary=").trim('"'); val all = x.requestBody.readBytes().toString(Charsets.ISO_8859_1)
                val parts = all.split("--$edge").drop(1).dropLast(1).map { it.substringAfter("\r\n\r\n").removeSuffix("\r\n") }
                val into = into(parts[0]) ?: return x.say(404, gone)
                val f = Lying("id${++n}", Regex("\"name\":\"([^\"]+)\"").find(parts[0])!!.groupValues[1], parts[1].toByteArray(Charsets.ISO_8859_1), into); files += f; x.say(200, one(f))
            }
            path == "/upload/drive/v3/files" && x.requestMethod == "POST" -> {
                val about = x.requestBody.readBytes().decodeToString(); val into = into(about) ?: return x.say(404, gone)
                val id = "up${++n}"; open[id] = Coming(Regex("\"name\":\"([^\"]+)\"").find(about)!!.groupValues[1], x.requestHeaders.getFirst("X-Upload-Content-Length").toInt(), into); x.say(200, "", "Location" to "${base()}/upload/drive/v3/files?uploadType=resumable&upload_id=$id")
            }
            path == "/upload/drive/v3/files" && x.requestMethod == "PUT" -> {
                val c = open[q["upload_id"]] ?: run { x.requestBody.readBytes(); return x.say(404) }
                val range = x.requestHeaders.getFirst("Content-Range")
                if (!range.startsWith("bytes */")) {
                    val from = range.substringAfter(' ').substringBefore('-').toInt(); assertEquals("goes on where it stopped", c.bytes.size, from)
                    if (cut >= 0) { val some = x.requestBody.readNBytes(cut); cut = -1; c.bytes += some.copyOf(some.size / 262_144 * 262_144); x.close(); return }
                    c.bytes += x.requestBody.readBytes()
                }
                if (c.bytes.size == c.size) { val f = Lying("id${++n}", c.name, c.bytes, c.into); files += f; open.remove(q["upload_id"]); x.say(201, one(f)) }
                else if (c.bytes.isEmpty()) x.say(308) else x.say(308, "", "Range" to "bytes=0-${c.bytes.size - 1}")
            }
            path.startsWith("/drive/v3/files/") -> {
                val f = files.find { it.id == path.substringAfterLast('/') } ?: return x.say(404, """{"error":{"code":404,"errors":[{"reason":"notFound"}]}}""")
                if (x.requestMethod == "DELETE") { files -= f; return x.say(204) }
                if (x.requestMethod == "PATCH") { val b = x.requestBody.readBytes().decodeToString(); assertEquals("""{"appProperties":{"kept":"only"}}""", b); f.only = true; return x.say(200, one(f)) }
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
        assertEquals("it only goes forward", steps.sorted(), steps); assertEquals(20_000_000L, steps.last()); assertEquals(Shelf.Item(b.id, "f-large", 20_000_000, Attic.print(large)), b)
        repeat(5) { d.put("n$it", file(10 + it)) }
        assertEquals("every page of the list, the newest first", listOf("n4", "n3", "n2", "n1", "n0", "f-large", "f-small"), d.list().map { it.name })
        for ((i, f) in listOf(a to small, b to large)) { val to = File(dir, "back-${i.name}"); d.get(i, to) { if (it > i.size) back = false }; assertArrayEquals(f.readBytes(), to.readBytes()) }
        assertTrue(back)
        d.drop(a.id); d.drop(a.id); assertEquals("twice is fine", 6, d.list().size)
        assertEquals(Drive.Owner("person@example.org", 400, 600), d.owner())
        assertEquals(ShelfTrouble.Why.GONE, why { d.get(a, File(dir, "x")) })
        assertFalse("nothing is remembered of what is done", File(dir, "half").exists())
    }

    @Test fun everythingLiesInOneFolderThatThePersonSees() = runBlocking {
        val d = drive(); assertEquals(0, d.list().size); assertEquals("looking makes nothing", 0, folders.size)
        d.put("chats-1", file(100)); d.put("f-large", file(9_000_000, 2)); assertEquals(listOf("Wagtongue"), folders.map { it.name }); assertEquals(setOf("folder1"), files.map { it.into }.toSet())
        // A new installation, or the next start: the same folder, and all that is in it.
        val next = drive(); assertEquals(2, next.list().size); next.put("chats-2", file(101)); assertEquals(1, folders.size)
        // Two phones made one each in the same moment: the older one is used from then on.
        folders += Folder("folder2", "Wagtongue"); drive().put("chats-3", file(102)); assertEquals("folder1", files.last().into)
    }

    @Test fun thePersonMayTidyUpInTheirDrive() = runBlocking {
        val d = drive(); val a = d.put("f-a", file(100)); d.put("f-b", file(200)); d.put("f-c", file(300))
        // Something of their own that they put into the folder is not ours: never listed, so never taken away.
        files += Lying("theirs", "Holiday.pdf", ByteArray(5), "folder1", ours = false); assertEquals(3, d.list().size)
        // One is moved to another place: it still counts, and is not copied a second time.
        files.first { it.name == "f-b" }.into = "elsewhere"; assertEquals(setOf("f-a", "f-b", "f-c"), d.list().map { it.name }.toSet())
        // One is deleted: it is missing in the list, so the copy brings it again.
        files.removeAll { it.id == a.id }; assertEquals(setOf("f-b", "f-c"), d.list().map { it.name }.toSet())
        // The folder is thrown into the bin: what lay in it is missing, and a new one is made.
        folders[0].binned = true; assertEquals(listOf("f-b"), d.list().map { it.name }); d.put("f-c", file(300)); assertEquals("folder2", files.last().into)
        // It is deleted for good while a copy is running: small and large files find their way all the same.
        folders.removeAll { it.id == "folder2" }; d.put("f-d", file(400)); assertEquals(2, folders.size); assertEquals("folder2", files.last().into)
        folders.removeAll { it.id == "folder2" }; val large = file(9_000_000, 4); d.put("f-e", large); assertArrayEquals(large.readBytes(), files.last().bytes); assertEquals("folder2", files.last().into)
    }

    /** Before a file leaves the phone, Google is asked for that one file: there, not in the bin, and with the fingerprint of the bytes. */
    @Test fun googleSaysWhatReallyLiesThere() = runBlocking {
        val d = drive(); val f = file(100_000, 3); val i = d.put("f-a", f); assertEquals(Attic.print(f), i.print)
        assertEquals("the list says it, too", listOf(i), d.list()); assertEquals(i, d.pin(i.id))
        assertTrue("an older app on another phone does not see it any more", files.single().only); assertEquals("this one does", listOf(i), d.list())
        files.single().sum = "0".repeat(64); assertFalse(d.pin(i.id)!!.print == Attic.print(f))
        files.single().sum = "none"; assertEquals("what is no fingerprint counts as none", "", d.pin(i.id)!!.print)
        files.single().binned = true; assertNull("in the bin is gone", d.pin(i.id)); files.clear(); assertNull(d.pin(i.id))
        assertEquals(Shelf.Room(400, 1000), d.room())
        passes = emptySet(); assertEquals("not allowed is not the same as gone", ShelfTrouble.Why.ASK, why { d.pin(i.id) })
    }

    @Test fun aLargeFileGoesOnWhereItBrokeOff() = runBlocking {
        val large = file(20_000_000, 5); cut = 3_000_000
        val i = drive().put("f-large", large); assertArrayEquals(large.readBytes(), files.single().bytes); assertEquals("one upload", 2, n); assertEquals(i.id, files.single().id)
        // The app is ended in the middle: the next one goes on with the same upload.
        files.clear(); n = 0; val other = file(12_000_000, 7)
        repeat(9) { bad += 500 to "backendError" }
        assertEquals(ShelfTrouble.Why.BUSY, why { drive().put("f-other", other) }); bad.clear()
        cut = 5_000_000
        val job = launch(Dispatchers.IO) { Drive(File(dir, "half"), "Wagtongue", base(), nap = 60_000) { "pass-1" }.put("f-other", other) } // it waits a minute before it goes on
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
