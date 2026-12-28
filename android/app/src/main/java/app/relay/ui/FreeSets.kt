package app.relay.ui

import android.content.Context
import app.relay.BuildConfig
import app.relay.core.Webp
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** One of the two free sets of others: [set] "fluent" lies in the app, "noto" is fetched from our website once somebody opens it. */
class Free(val set: String, val file: String, val means: String, val face: String, val find: List<String>) {
    /** As it is called on the way; its letters keep it apart from one of our own with the same name. */
    val id = (if (set == "fluent") "fl-" else "no-") + file
}

/** The moving pack did not arrive as it was made. */
class NotWhole : IOException("sum")

/**
 * Fluent Emoji by Microsoft (MIT) and the moving Noto Emoji by Google (CC BY 4.0), made small by scripts/stickers/free.py. The second set is a zip on our own
 * website. Its size and fingerprint are written down in the app: whatever else comes from there is thrown away unread.
 */
class FreeSets(private val c: Context, private val site: String = BuildConfig.PAGES) {
    private val http by lazy { OkHttpClient.Builder().readTimeout(20, TimeUnit.SECONDS).build() }
    private val dir = File(c.noBackupFilesDir, "stickers")
    private val one = Mutex()

    private fun rows(set: String) = c.assets.open("stickers/$set.txt").use { it.readBytes().decodeToString() }.lines().filter { it.isNotEmpty() }.map { it.split('\t') }
    private fun read(set: String) = rows(set).filter { it[0] == "F" }.map { Free(set, it[1], it[2], it[3], it[4].split(' ')) }
    val fluent: List<Free> by lazy { read("fluent") }
    val noto: List<Free> by lazy { read("noto") }
    private val told by lazy { rows("noto").first { it[0] == "Z" } }
    /** How many bytes the moving set has. */
    val size: Long by lazy { told[1].toLong() }
    private val sum: String by lazy { told[2] }
    private val home by lazy { File(dir, "noto-${sum.take(12)}") }

    /** Null: nothing is being fetched. Else how much of it is here, from 0 to 1. */
    val going: StateFlow<Float?> get() = part
    private val part = MutableStateFlow<Float?>(null)
    val here = MutableStateFlow(false)

    suspend fun look() = withContext(Dispatchers.IO) { fluent; noto; here.value = home.isDirectory }

    fun bytes(f: Free): ByteArray = if (f.set == "fluent") c.assets.open("stickers/fluent/${f.file}.webp").use { it.readBytes() } else File(home, "${f.file}.webp").readBytes()

    /** Fetches the moving set. It is there whole or not at all. */
    suspend fun fetch() = withContext(Dispatchers.IO) { one.withLock {
        if (home.isDirectory) { here.value = true; return@withLock }
        dir.mkdirs(); val zip = File(dir, "noto.part"); val open = File(dir, "noto.open")
        try {
            part.value = 0f; val sha = MessageDigest.getInstance("SHA-256"); var n = 0L
            http.newCall(Request.Builder().url("${site}stickers/noto.zip").build()).execute().use { r ->
                if (!r.isSuccessful) throw IOException("http ${r.code}")
                zip.outputStream().use { o -> r.body.byteStream().use { i ->
                    val b = ByteArray(32 shl 10)
                    while (true) { ensureActive(); val k = i.read(b); if (k < 0) break; n += k; if (n > size) throw NotWhole(); o.write(b, 0, k); sha.update(b, 0, k); part.value = n / size.toFloat() }
                } }
            }
            if (n != size || sha.digest().joinToString("") { "%02x".format(it) } != sum) throw NotWhole()
            open.deleteRecursively(); open.mkdirs(); val names = noto.mapTo(HashSet()) { "${it.file}.webp" }
            ZipInputStream(zip.inputStream().buffered()).use { z -> while (true) { val e = z.nextEntry ?: break; if (e.name in names) File(open, e.name).outputStream().use { o -> z.copyTo(o) } } }
            if (names.any { !File(open, it).isFile } || !open.renameTo(home)) throw NotWhole()
            here.value = true
        } catch (x: CancellationException) { throw x } finally { zip.delete(); open.deleteRecursively(); part.value = null }
    } }

    /** Takes the fetched set away again. */
    suspend fun drop() = withContext(Dispatchers.IO) { one.withLock { home.deleteRecursively(); here.value = false } }

    companion object { fun fine(b: ByteArray) = runCatching { Webp.look(b) }.isSuccess }
}
