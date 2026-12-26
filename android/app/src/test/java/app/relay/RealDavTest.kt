package app.relay

import app.relay.core.Attic
import app.relay.core.FileKind
import app.relay.core.FileState
import app.relay.core.Phone
import app.relay.core.Relay
import app.relay.core.ShelfTrouble
import app.relay.core.join
import app.relay.core.online
import app.relay.core.until
import app.relay.work.Dav
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * The same place as in [DavTest], but not played: Apache with its own WebDAV, as it stands on GitHub's machines, started for this test on this
 * computer alone. What it answers was written by others. Where there is no Apache these tests are left out, and say so.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RealDavTest {
    private val apache = File("/usr/sbin/apache2")
    private lateinit var dir: File
    private lateinit var www: File
    private var port = 0
    private var runs: Process? = null

    @Before fun up() {
        if (!apache.exists()) println("NO APACHE HERE: nothing is said about a real server")
        assumeTrue("no Apache on this computer", apache.exists())
        dir = Files.createTempDirectory("real").toFile(); www = File(dir, "www").apply { mkdirs() }
        port = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
        val sum = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest("word for the app".toByteArray()))
        File(dir, "users").writeText("local_user:{SHA}$sum\n")
        val modules = listOf("mpm_event", "authn_core", "authn_file", "auth_basic", "authz_core", "authz_user", "dav", "dav_fs")
        File(dir, "conf").writeText(modules.joinToString("") { "LoadModule ${it}_module /usr/lib/apache2/modules/mod_$it.so\n" } + """
            ServerRoot "$dir"
            ServerName 127.0.0.1
            Listen 127.0.0.1:$port
            DefaultRuntimeDir "$dir"
            PidFile "$dir/pid"
            ErrorLog "$dir/errors"
            Mutex sem
            DocumentRoot "$www"
            DavLockDB "$dir/locks"
            <Directory "$www">
              Dav On
              AuthType Basic
              AuthName "files"
              AuthUserFile "$dir/users"
              Require valid-user
            </Directory>
        """.trimIndent() + "\n")
        start()
    }
    @After fun down() { if (apache.exists()) { stop(); dir.deleteRecursively() } }

    private fun start() {
        val p = ProcessBuilder(apache.path, "-f", "$dir/conf", "-D", "FOREGROUND").redirectErrorStream(true).redirectOutput(File(dir, "said")).start(); runs = p
        for (i in 0..100) { if (runCatching { Socket("127.0.0.1", port).close() }.isSuccess) return; if (!p.isAlive) break; Thread.sleep(100) }
        error("Apache did not start: ${File(dir, "said").readText()} ${File(dir, "errors").takeIf { it.exists() }?.readText()}")
    }
    private fun stop() { runs?.destroy(); if (runs?.waitFor(10, TimeUnit.SECONDS) == false) runs?.destroyForcibly()?.waitFor(); runs = null }

    private fun dav(word: String = "word for the app", at: String = "", seen: String = "seen") = Dav(File(dir, seen), "http://127.0.0.1:$port/$at", "local_user", word, "Wagtongue", nap = 10, plain = true)
    private fun file(size: Int, name: String = "f$size") = File(dir, name).apply { outputStream().buffered().use { o -> for (i in 0 until size) o.write((i * 7 + i / 251 + i / 65_521).toByte().toInt()) } }
    private fun lying() = File(www, "Wagtongue").listFiles().orEmpty().map { it.name }.filter { !it.startsWith(".") }.sorted() // Apache keeps what is still arriving under a name with a point
    private fun why(block: suspend () -> Unit): ShelfTrouble.Why = runBlocking { (runCatching { block() }.exceptionOrNull() as? ShelfTrouble)?.why ?: error("not said") }

    @Test fun aRealServerIsTriedAndUsed() = runBlocking {
        val d = dav(); assertNull("Apache does not say how much is free", d.trial(dir)); assertEquals("nothing is left of the trial", emptyList<String>(), lying())
        assertEquals(ShelfTrouble.Why.ASK, why { dav("not this one").trial(dir) }); assertEquals(ShelfTrouble.Why.GONE, why { dav(at = "nowhere").trial(dir) })
        // More than two pieces of the size used on phones.
        val f = file(70_000_000); val i = d.put("f-film", f); assertEquals(Attic.print(f), i.print); assertEquals(3, lying().size)
        assertEquals("the bytes lie there as they were sent", Attic.print(f), Attic.print(File(dir, "joined").apply { outputStream().use { o -> lying().map { File(www, "Wagtongue/$it") }.sortedBy { it.name.substringAfterLast('~').toInt() }.forEach { p -> p.inputStream().use { it.copyTo(o) } } } }))
        assertEquals(listOf(i), d.list()); assertEquals("known without reading again", i, d.pin(i.id)); assertEquals("a phone that never read it reads it", i, dav(seen = "other").pin(i.id))
        val to = f.copyTo(File(dir, "back")); java.io.RandomAccessFile(to, "rw").use { it.setLength(40_000_000) }; d.get(i, to); assertEquals("goes on in the middle", Attic.print(f), Attic.print(to))
        // Somebody changes one byte there, and the length stays.
        val part = File(www, "Wagtongue/${i.id}~2"); Thread.sleep(20); java.io.RandomAccessFile(part, "rw").use { it.seek(9); it.write(200) }
        assertNotEquals("noticed", i.print, d.pin(i.id)?.print); assertNotEquals(i.print, d.list().single().print)
        part.delete(); assertNull(d.pin(i.id)); assertEquals(0, d.list().size)
        d.drop(i.id); assertEquals(emptyList<String>(), lying())
    }

    @Test fun aServerThatStopsInTheMiddle() = runBlocking {
        val f = file(100_000_000); val d = dav(); d.put("f-first", file(10, "small"))
        val broke = runCatching { d.put("f-film", f) { if (it > 40_000_000 && runs != null) stop() } }.exceptionOrNull(); assertTrue("$broke", broke is java.io.IOException)
        start(); assertEquals("half a file is none", listOf("f-first"), d.list().map { it.name })
        var least = Long.MAX_VALUE; val i = dav().put("f-film", f) { least = minOf(least, it) }
        assertEquals(Attic.print(f), i.print); assertTrue("the piece that was there did not go up again: $least", least >= 33_554_432L); assertEquals(5, lying().size)
    }

    /** A disk of 40 MB. */
    @Test fun aRealServerThatIsFull() = runBlocking {
        fun sudo(vararg c: String) = ProcessBuilder("sudo", "-n", *c).start().waitFor() == 0
        assumeTrue("may not make a small disk here", sudo("mount", "-t", "tmpfs", "-o", "size=40m,mode=777", "tmpfs", www.path))
        try {
            val d = dav(); d.put("f-small", file(5_000_000)); assertEquals(ShelfTrouble.Why.FULL, why { d.put("f-large", file(60_000_000)) })
            assertEquals("what was there is still there", listOf("f-small"), d.list().map { it.name })
        } finally { stop(); sudo("umount", www.path) }
    }

    @Test fun aLostPhoneComesBackFromThere() = runBlocking {
        val relay = Relay(); val phones = ArrayList<Phone>()
        try {
            val a = relay.join("Host", "host").also { phones += it }; val d = dav(); a.e.attic.shelf = { d }
            val g = a.e.chats.send(a.id, "Lamp oil", listOf(a.e.media.prepare(FileKind.VIDEO, "video/mp4", "holiday.mp4") { it.write(ByteArray(300_000) { i -> (i * 3 + i / 251).toByte() }) })); until("sent") { a.e.dao.outboxFlow().first() == 0 }
            a.e.attic.begin(d, "482915"); assertTrue(a.e.attic.save(d)); assertEquals(Attic.Found.MINE, a.e.attic.look(d))
            assertTrue("nothing there can be read", File(www, "Wagtongue").listFiles().orEmpty().none { "Lamp oil" in String(it.readBytes(), Charsets.ISO_8859_1) })
            val id = a.id; a.close(); phones -= a
            val n = Phone("New phone").also { phones += it }; val again = dav(seen = "new"); n.e.attic.shelf = { again }
            n.e.attic.open(again, relay.door(), "482915"); n.online(); assertEquals(id, n.id); assertEquals("cloud", n.e.settings.value.atticPlace)
            until("the video came back") { n.e.dao.files(g).singleOrNull()?.state == FileState.READY }
        } finally { phones.forEach { it.close() }; relay.close() }
    }
}
