package app.relay

import app.relay.core.Attic
import app.relay.core.ShelfTrouble
import app.relay.core.json
import app.relay.work.Blomp
import app.relay.work.PieceShelf
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.SecureRandom

/**
 * Everything the app does at Blomp, once, in a folder of its own with a random name that is gone at the end. [say] hears one line for each
 * step, made of fixed words, numbers and the name of a computer: never the address or the password, never what was asked or answered.
 */
class BlompCheck(private val mail: String, private val word: String, private val doors: Blomp.Doors, private val dir: File, private val nap: Long = 1_000, private val say: (String) -> Unit) {
    private val folder = "Wagtongue check " + ByteArray(8).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    // What the last answers were, without a word of what stood in them.
    @Volatile private var last = 0; @Volatile private var puts = 0; @Volatile private var made = false; @Volatile private var part = false; @Volatile private var way = "none"
    @Volatile private var key = ""; @Volatile private var above: HttpUrl? = null
    private val probes = LinkedHashSet<String>(); private val named = LinkedHashSet<String>()
    private val http = PieceShelf.client.newBuilder().addInterceptor { c ->
        val q = c.request(); val parts = q.url.pathSegments
        last = 0
        val r = c.proceed(q); last = r.code
        when {
            parts.last() == "tokens" -> { way = if (parts.first() == "v2.0") "v2.0" else "v3"; if (r.isSuccessful) runCatching { catalog(r.peekBody(4L shl 20).string()) } }
            parts.last() == "info" -> probes += "${q.url.scheme} ${q.url.host} answers ${r.code}"
            else -> { q.header("X-Auth-Token")?.let { key = it }; if (q.method == "PUT") { if (parts.size > 3) puts++ else made = true }; if (r.code == 206) part = true; above = q.url.newBuilder().query(null).apply { while (build().pathSegments.size > 2) removePathSegment(2) }.build() }
        }
        r
    }.build()

    private fun catalog(said: String) {
        val o = json.parseToJsonElement(said) as JsonObject
        val all = ((o["access"] as? JsonObject)?.get("serviceCatalog") ?: (o["token"] as? JsonObject)?.get("catalog")) as? JsonArray ?: return
        for (s in all.filterIsInstance<JsonObject>()) if ((s["type"] as? JsonPrimitive)?.contentOrNull == "object-store") for (e in (s["endpoints"] as JsonArray).filterIsInstance<JsonObject>())
            ((e["publicURL"] ?: e["url"]) as? JsonPrimitive)?.contentOrNull?.toHttpUrlOrNull()?.let { named += "${it.scheme} ${it.host} port ${it.port}" }
    }

    private fun blomp(seen: String = "seen", clock: () -> Long = System::currentTimeMillis) = Blomp(File(dir, seen), mail, word, folder, doors, http, nap, piece = 1L shl 20, clock = clock)
    private fun file(name: String, n: Int) = File(dir, name).apply { writeBytes(ByteArray(n).also { SecureRandom().nextBytes(it) }) }

    private var good = true
    private suspend fun step(name: String, work: suspend () -> String?): Boolean {
        try { val more = work(); say("$name: passed" + if (more.isNullOrEmpty()) "" else ", $more"); return true }
        catch (x: Throwable) {
            val kind = when (x) { is ShelfTrouble -> x.why.name.lowercase() + if (x.detail in setOf(Blomp.LOCKED, Blomp.CLOSED, Blomp.OLD, Blomp.SHUT)) " ${x.detail}" else ""; is Wrong -> x.what; else -> x.javaClass.simpleName }
            good = false; say("$name: FAILED, status $last, $kind"); return false
        }
    }
    private class Wrong(val what: String) : Exception(what)
    private fun sure(ok: Boolean, what: String) { if (!ok) throw Wrong(what) }
    /** A list of Swift can be some seconds behind. */
    private suspend fun waits(what: String, ok: suspend () -> Boolean): Int { for (i in 0..20) { if (ok()) return i; delay(nap) }; throw Wrong(what) }

    /** True: every step passed. */
    suspend fun run(): Boolean {
        val b = blomp()
        if (!step("sign in") { b.list(); "way in $way, a token holds ${b.life?.let { "$it seconds" } ?: "for an unknown time"}" }) {
            if (named.isNotEmpty()) say("the catalog names: ${named.joinToString()}"); probes.forEach { say("files: $it") }; return false
        }
        say("the catalog names: ${named.joinToString()}"); probes.forEach { say("files: $it") }; say("files are kept at: ${b.host}")
        try {
            val f = file("one", 300_000); var i: app.relay.core.Shelf.Item? = null
            if (step("lay down") { i = b.put("f-one", f); sure(i!!.print == Attic.print(f), "other bytes"); if (made) "the container had to be made" else "the container was there" }) {
                step("list") { val n = waits("not in the list") { b.list().any { it == i } }; "seen at look ${n + 1}" }
                step("ask for one") { sure(b.pin(i!!.id) == i, "not the same"); null }
                step("read all of it on another phone") { val to = File(dir, "all"); blomp("other").get(i!!, to); sure(to.readBytes().contentEquals(f.readBytes()), "other bytes"); null }
                step("read a part") { val to = File(dir, "part").apply { writeBytes(f.readBytes().copyOf(200_000)) }; part = false; b.get(i!!, to); sure(to.readBytes().contentEquals(f.readBytes()), "other bytes"); if (part) "from the middle" else "only from the beginning" }
            }
            step("go on after a break") {
                val g = file("three", 2_500_000)
                val broke = runCatching { b.put("f-three", g) { if (it > 1_300_000) throw IOException("cut on purpose") } }.exceptionOrNull(); sure(broke is IOException && broke !is ShelfTrouble, "the break did not come")
                delay(nap * 5); puts = 0; val again = blomp().put("f-three", g); sure(again.print == Attic.print(g), "other bytes")
                val sent = puts; val to = File(dir, "back"); b.get(again, to); sure(to.readBytes().contentEquals(g.readBytes()), "other bytes"); "$sent of 3 pieces sent again"
            }
            step("room") { val r = b.room(); "used ${if (r == null) "not told" else "told"}, limit of the container ${if (r?.all == null) "not told" else "told"}" }
            step("room of the account above") {
                val r = http.newCall(Request.Builder().url(above!!).header("X-Auth-Token", key).head().build()).execute(); r.use {
                    fun told(h: String) = if (it.header(h) == null) "not told" else "told"
                    "status ${it.code}, used ${told("X-Account-Bytes-Used")}, limit ${told("X-Account-Meta-Quota-Bytes")}, ${it.header("X-Account-Container-Count")?.toLongOrNull()?.let { n -> if (n > 1) "more than one container" else "one container" } ?: "containers not told"}"
                }
            }
        } finally { step("delete the folder") { clear() } }
        say(if (good) "everything passed" else "not everything passed"); return good
    }

    /** What is whole and what broke off: for a clock forty days ahead that is old enough to go. Twice in a row nothing: then nothing is left. */
    private suspend fun clear(): String {
        val b = blomp("last") { System.currentTimeMillis() + 40 * 86_400_000L }
        var clean = 0; var tries = 0
        while (clean < 3) {
            if (++tries > 30) throw Wrong("something is left")
            val all = try { b.list() } catch (x: IOException) { delay(nap * 3); continue }
            if (all.isEmpty()) clean++ else { clean = 0; for (i in all) try { b.drop(i.id) } catch (_: IOException) { } }
            delay(nap)
        }
        return "nothing is left"
    }
}
