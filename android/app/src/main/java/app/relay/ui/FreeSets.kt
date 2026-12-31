package app.relay.ui

import android.content.Context
import android.util.LruCache
import app.relay.BuildConfig
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** One of the free pictures of others. [set]: "fluent" and "noto" lie in the app, any other is a [FreePack] from our website. [millis]: how long it moves, 0 for a still one. */
class Free(val set: String, val file: String, val means: String, val face: String, val find: List<String>, val millis: Int = 0, /** At which moment it rests, from 0 to 1. */ val rest: Float = 0f) {
    /** As it is called on the way; its letters keep it apart from one of our own with the same name. */
    val id = (if (set == "fluent") "fl-" else "no-") + file
}

/** A pack that is loaded by hand: how many bytes it has and what they add up to are written down in the app. [find]: words that find all of it. */
class FreePack(val id: String, val name: String, val find: List<String>, val size: Long, val sum: String, val all: List<Free>) {
    /** Its name on the website and on this phone. */
    val file = "$id-${sum.take(12)}.zip"
}

/** The pack did not arrive as it was made. */
class NotWhole : IOException("sum")
/** The website answers, and has no such pack at the moment. */
class NotThere : IOException("away")

/**
 * Fluent Emoji by Microsoft (MIT) and the moving Noto Emoji by Google (CC BY 4.0), made ready by scripts/stickers/free.py and moving.py. About a hundred of the
 * moving ones lie in the app, the others in packs on our own website. Whatever else than the pack that was made comes from there is thrown away unread.
 */
class FreeSets(private val c: Context, private val site: String = BuildConfig.PAGES, private val table: (String) -> String = { set -> c.assets.open("stickers/$set.txt").use { it.readBytes().decodeToString() } }) {
    private val http by lazy { OkHttpClient.Builder().readTimeout(20, TimeUnit.SECONDS).build() }
    private val dir = File(c.noBackupFilesDir, "stickers")
    private val one = Mutex()

    private fun rows(set: String) = table(set).lines().filter { it.isNotEmpty() }.map { it.split('\t') }
    val fluent: List<Free> by lazy { rows("fluent").filter { it[0] == "F" }.map { Free("fluent", it[1], it[2], it[3], it[4].split(' ')) } }
    private val told by lazy { rows("noto") }
    private val moving by lazy { told.filter { it[0] == "F" }.map { Free(it[1], it[2], it[3], it[4], it[5].split(' '), it[6].toInt(), it[7].toInt() / 1000f) }.groupBy { it.set } }
    /** The moving ones that lie in the app. */
    val noto: List<Free> by lazy { moving[NOTO].orEmpty() }
    val packs: List<FreePack> by lazy { told.filter { it[0] == "P" }.map { FreePack(it[1], it[2], it[3].split(' '), it[4].toLong(), it[5], moving[it[1]].orEmpty()) } }
    private fun pack(id: String) = packs.first { it.id == id }
    private fun home(p: FreePack) = File(dir, p.file)

    private val parts = MutableStateFlow<Map<String, Float>>(emptyMap())
    /** The packs that are being fetched, or wait for it, and how much of each is here, from 0 to 1. */
    val going: StateFlow<Map<String, Float>> get() = parts
    /** The packs that lie on this phone. */
    val here = MutableStateFlow<Set<String>>(emptySet())
    private val jobs = java.util.concurrent.ConcurrentHashMap<String, Job>()

    /** Once in the life of the app: what an earlier version loaded in another form, and what was half here when the app was ended, goes. */
    private val tidy by lazy { val names = packs.mapTo(HashSet()) { it.file }; dir.listFiles().orEmpty().forEach { if (it.name !in names) it.deleteRecursively() } }

    suspend fun look() = withContext(Dispatchers.IO) { fluent; noto; tidy; here.value = packs.filter { home(it).isFile }.mapTo(LinkedHashSet()) { it.id } }

    /** The strip with six of a pack, which lies in the app. */
    fun label(p: FreePack): InputStream = c.assets.open("stickers/noto/looks/${p.id}.webp")
    fun still(f: Free): ByteArray = c.assets.open("stickers/fluent/${f.file}.webp").use { it.readBytes() }

    private val read = LruCache<String, Moving>(16)
    /** One of the moving ones, ready to be painted. */
    suspend fun moving(f: Free): Moving = read.get(f.id) ?: withContext(Dispatchers.Default) {
        (if (f.set == NOTO) Moving.read(c.assets.open("stickers/noto/${f.file}.json"), f.rest) else ZipFile(home(pack(f.set))).use { z -> Moving.read(z.getInputStream(z.getEntry("${f.file}.json") ?: throw NotWhole()), f.rest) }).also { read.put(f.id, it) }
    }

    /** Fetches a pack. It is there whole or not at all; a second touch while it comes does nothing. */
    suspend fun fetch(id: String) {
        val p = pack(id); val job = currentCoroutineContext().job
        if (jobs.putIfAbsent(id, job) != null) return
        parts.update { it + (id to 0f) }
        try { withContext(Dispatchers.IO) { tidy; one.withLock { load(p) } } } finally { jobs.remove(id); parts.update { it - id } }
    }
    /** Ends the loading of a pack; nothing of it stays. */
    fun stop(id: String) { val j = jobs[id] ?: return; j.cancel(); if ((parts.value[id] ?: 0f) > 0f) call?.cancel() } // the line too: it may be waiting for bytes that do not come
    @Volatile private var call: okhttp3.Call? = null

    private suspend fun load(p: FreePack) {
        val home = home(p)
        if (home.isFile) { here.update { it + p.id }; return }
        dir.mkdirs(); val part = File(dir, p.file + ".part")
        try {
            val sha = MessageDigest.getInstance("SHA-256"); var n = 0L
            http.newCall(Request.Builder().url("${site}stickers/${p.file}").build()).also { call = it }.execute().use { r ->
                if (!r.isSuccessful) throw NotThere()
                part.outputStream().use { o -> r.body.byteStream().use { i ->
                    val b = ByteArray(32 shl 10); val on = currentCoroutineContext()
                    while (true) { on.ensureActive(); val k = i.read(b); if (k < 0) break; n += k; if (n > p.size) throw NotWhole(); o.write(b, 0, k); sha.update(b, 0, k); parts.update { it + (p.id to n / p.size.toFloat()) } }
                } }
            }
            if (n != p.size || sha.digest().joinToString("") { "%02x".format(it) } != p.sum) throw NotWhole()
            // It stays closed as it came: smaller, and no name in it is ever used as a place on this phone.
            if (ZipFile(part).use { z -> p.all.any { z.getEntry("${it.file}.json") == null } } || !part.renameTo(home)) throw NotWhole()
            here.update { it + p.id }
        } catch (x: IOException) { currentCoroutineContext().ensureActive(); throw x } finally { call = null; part.delete() }
    }

    /** Takes a fetched pack away again. */
    suspend fun drop(id: String) = withContext(Dispatchers.IO) { val p = pack(id); here.update { it - id }; home(p).delete(); p.all.forEach { read.remove(it.id) } }

    companion object { const val NOTO = "noto" }
}
