package app.relay.core

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files as JFiles
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** The security chip, in software. */
class SoftSecrets : Secrets {
    private val key = randomBytes(32)
    private var pair: KeyPair? = null
    override fun seal(plain: ByteArray) = com.google.crypto.tink.subtle.AesGcmJce(key).encrypt(plain, ByteArray(0))
    override fun open(sealed: ByteArray) = com.google.crypto.tink.subtle.AesGcmJce(key).decrypt(sealed, ByteArray(0))
    override fun mac(data: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)
    override fun authKey(): ByteArray { if (pair == null) newAuthKey(); return pair!!.public.encoded }
    override fun newAuthKey() { pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair() }
    override fun sign(data: ByteArray): ByteArray = Signature.getInstance("SHA256withECDSA").run { initSign(pair!!.private); update(data); sign() }
    override fun wipe() { pair = null }
}

/** The common opening of a game, shorter than for people: a test that looks at it says how long it is. */
val SHORT_OPENING = mapOf("OPENING_MS" to "1200", "OPENING_AGAIN_MS" to "800")

/** The real cloud service on a free port of this computer, with its own folder. [mb]: how large one file may be; [vars]: shorter times, see dev-server.mjs. */
class Relay(private val mb: Int = 25, private val vars: Map<String, String> = emptyMap()) : AutoCloseable {
    private val exe = System.getProperty("relay.server")!!
    val dir: File = JFiles.createTempDirectory("relay").toFile()
    private var port = 0
    val host get() = "127.0.0.1:$port"
    private var process: Process? = null
    private val pin: String

    init {
        check(File(exe).exists()) { "the service is missing: $exe" }
        // A port that was free a moment ago can be taken by a test running next to this one: only the own service can hand out an invitation.
        var key = ""
        var tries = 0
        while (key.isEmpty()) {
            move()
            try { up(); key = checkNotNull(invite().server.pin) } catch (x: IllegalStateException) { process?.destroyForcibly()?.waitFor(); if (++tries == 5) throw x }
        }
        pin = key
    }

    /** Takes a new address, for the next start. */
    fun move() {
        port = ServerSocket(0).use { it.localPort }
        File(dir, "config.json").writeText("""{"name":"Test relay","listen":"$host","publicHost":"$host","maxAttachmentMB":$mb,"attachmentDays":30,"vars":{${(SHORT_OPENING + vars).entries.joinToString(",") { "\"${it.key}\":\"${it.value}\"" }}}}""")
    }

    fun up() {
        process = ProcessBuilder("node", exe, "serve", "--data", dir.path).redirectErrorStream(true).redirectOutput(File(dir, "log.txt")).start()
        val end = System.currentTimeMillis() + 60_000
        while (true) {
            if (runCatching { java.net.Socket("127.0.0.1", port).close() }.isSuccess) return
            check(process!!.isAlive && System.currentTimeMillis() < end) { "server did not start: " + File(dir, "log.txt").readText() }
            Thread.sleep(50)
        }
    }

    fun down() { process?.destroy(); check(process?.waitFor(15, TimeUnit.SECONDS) != false); process = null }

    /** Where the app is told to go, as the built-in address does it on a phone. */
    fun door(): ServerRef = ServerRef(host, pin)

    fun invite(): Invite {
        val p = ProcessBuilder("node", exe, "invite", "--data", dir.path).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        return Invite.parse(Regex("""\w+://join\?\S+""").find(out)?.value ?: error(out), "relayapp") ?: error("bad link in $out")
    }

    /** What the operator can see: "blobs" it holds, messages "queued" and so on. */
    fun count(what: String): Int {
        val rt = File(dir, "runtime.json").readText()
        fun field(k: String) = Regex("\"$k\":\"?([^\",}]+)").find(rt)!!.groupValues[1]
        val c = java.net.URI("http://127.0.0.1:${field("innerPort")}/admin/stats").toURL().openConnection().apply { setRequestProperty("Authorization", "Bearer ${field("adminToken")}") }
        val stats = c.getInputStream().use { it.readBytes().decodeToString() }
        return Regex("\"$what\":(\\d+)").find(stats)!!.groupValues[1].toInt()
    }

    /** The addresses a stand-in for Google was asked to wake, in order (the service on this computer writes them down). */
    fun wakes(): List<String> = File(dir, "wakes.txt").takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() } ?: emptyList()

    override fun close() { down(); dir.deleteRecursively() }
}

/**
 * A wire between one phone and the service that can go dead without a word, as when Android freezes an app it has put away or cuts
 * its network while the phone sleeps: what is said over it is lost, and neither end hears that it closed. What connects afterwards gets through.
 */
class Wire(private val relay: Relay) : AutoCloseable {
    private val door = ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
    private val ends = java.util.concurrent.CopyOnWriteArrayList<java.net.Socket>()
    private val died = java.util.concurrent.atomic.AtomicInteger()
    /** Who connects now is let in and never hears a word, as behind a network that swallows everything. */
    @Volatile var deaf = false
    /** There is no network: what is connected ends, and nobody gets through until it is false again. */
    @Volatile var shut = false
        set(x) { field = x; if (x) drop() }
    /** What the service says does not arrive any more, on the connections there are: it hears the phone, the phone does not hear it. */
    @Volatile var mute = false
    /** So many milliseconds pass before each piece of what the service says arrives: a network that crawls. */
    @Volatile var lag = 0L
    /** How many bytes went through, both ways together. */
    val carried = java.util.concurrent.atomic.AtomicLong()
    private val left = java.util.concurrent.atomic.AtomicLong(-1)
    @Volatile private var silent = false

    /** After so many more bytes everything that is connected ends, or goes dead without a word when [silently]: in the middle of a file. Once. */
    fun breakAfter(bytes: Long, silently: Boolean = false) { silent = silently; left.set(bytes) }

    init {
        kotlin.concurrent.thread(isDaemon = true, name = "wire") {
            runCatching {
                while (true) {
                    val phone = door.accept()
                    if (shut) { phone.close(); continue }
                    if (deaf) { ends += phone; continue }
                    val service = java.net.Socket("127.0.0.1", relay.host.substringAfter(':').toInt())
                    ends += phone; ends += service
                    val born = died.get()
                    carry(phone, service, born); carry(service, phone, born, back = true)
                }
            }
        }
    }

    private fun carry(from: java.net.Socket, to: java.net.Socket, born: Int, back: Boolean = false) = kotlin.concurrent.thread(isDaemon = true, name = "wire") {
        runCatching {
            val part = ByteArray(8192)
            while (true) {
                val n = from.getInputStream().read(part)
                if (n < 0) break
                if (back && lag > 0) Thread.sleep(lag)
                if (died.get() == born && !(back && mute)) { to.getOutputStream().write(part, 0, n); carried.addAndGet(n.toLong()) }
                if (left.get() >= 0 && left.addAndGet(-n.toLong()) < 0) { if (silent) die() else { Thread.sleep(1_000); drop() } } // the service has read by then what was already on its way
            }
        }
        if (died.get() == born) { runCatching { from.close() }; runCatching { to.close() } }
    }

    /** Where the phone at this wire finds the service. */
    fun door(): ServerRef = ServerRef("127.0.0.1:${door.localPort}", relay.door().pin)

    /** Everything that is connected now goes dead. */
    fun die() { died.incrementAndGet() }

    /** Everything that is connected now ends, and both sides hear it. */
    fun drop() { ends.forEach { runCatching { it.close() } }; ends.clear() }

    override fun close() { door.close(); ends.forEach { runCatching { it.close() } } }
}

/** One phone: an engine with its own database and files. */
class Phone(val name: String, val root: File = JFiles.createTempDirectory("phone").toFile(), private val start: Boolean = true,
    private val context: android.content.Context = ApplicationProvider.getApplicationContext()) : AutoCloseable {
    private val dbFile = File(root, "db").path
    val secrets = SoftSecrets()
    lateinit var e: Engine
    /** How far somebody has moved this phone's clock. */
    @Volatile var moved = 0L
    /** The way to the service, when the test takes this phone's internet away: see [offline]. */
    var wire: Wire? = null

    init { up() }

    fun up() {
        val db = Room.databaseBuilder(context, Db::class.java, dbFile).addMigrations(*Db.MIGRATIONS).openHelperFactory(Store.keeping(androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory())).allowMainThreadQueries().build()
        e = Engine(db, Files(File(root, "files")), secrets, name, { System.currentTimeMillis() + moved }, { System.nanoTime() / 1_000_000 })
        e.onFault = { x -> println("FAULT on $name"); x.printStackTrace(System.out) }
        if (start) { runBlocking { e.start() }; e.wanted.value = true }
    }

    fun down() { e.stop(); Thread.sleep(200); e.db.close() }

    val id get() = e.me.value!!.id
    fun text(chat: String) = e.dao.latest(chat, 1000).map { it.message }.filter { it.kind == MessageKind.TEXT }.reversed()
    override fun close() { runCatching { down() }; wire?.close(); root.deleteRecursively() }
}

/** Waits for what other phones and the server do in their own time. [why]: what a failure adds, so that its cause can be read. */
suspend fun until(what: String, seconds: Int = 20, why: suspend () -> String = { "" }, ok: suspend () -> Boolean) = withContext(Dispatchers.IO) {
    val end = System.currentTimeMillis() + seconds * 1000
    while (!ok()) { if (System.currentTimeMillis() >= end) error("timed out: $what ${runCatching { why() }.getOrElse { it.toString() }}"); delay(30) }
}

suspend fun Phone.online() = withTimeout(20_000) { e.online.first { it == Online.ON } }

/** Without the internet, but on: unlike [Phone.down] the person goes on using the app. */
suspend fun Phone.offline() {
    checkNotNull(wire) { "$name has no wire to cut: let it join with wired = true" }.shut = true
    withTimeout(20_000) { e.online.first { it != Online.ON } }
}

suspend fun Phone.back() { wire!!.shut = false; e.kick(); online() }

suspend fun Relay.join(name: String, handle: String, wired: Boolean = false): Phone = Phone("$name phone").also {
    if (wired) it.wire = Wire(this)
    it.e.account.join(it.wire?.door() ?: door(), handle, name); it.online()
}

/** Connects two people with a friend code, as scanning it does. */
suspend fun befriend(a: Phone, b: Phone) {
    val code = a.e.account.friendCode(door = false)
    b.e.chats.ask(code.user!!, code.who, key = code.key, secret = code.secret, scanned = true)
    until("contact") { b.e.dao.contact(a.id)?.bond == Bond.FRIEND && a.e.dao.contact(b.id)?.bond == Bond.FRIEND }
}
