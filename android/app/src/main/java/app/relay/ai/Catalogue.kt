package app.relay.ai

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.ceil

/**
 * The language models on Hugging Face that are made for phones and can run in this app. The list comes from the site itself,
 * so new models appear without a new version of the app. It is asked for only on the assistant's page, at most once a day.
 */
class Catalogue(private val c: Context, private val site: String = "https://huggingface.co", private val now: () -> Long = System::currentTimeMillis) {
    private val http by lazy { OkHttpClient.Builder().readTimeout(20, TimeUnit.SECONDS).followRedirects(false).build() }
    private val kept = File(c.noBackupFilesDir, "models/list.json")

    /** What was found last, or the two that are always known. */
    fun known(): List<Model> = join(runCatching { json.decodeFromString<List<Model>>(kept.readText()) }.getOrDefault(emptyList()))

    /** Asks the site when the list is older than a day. Throws when it cannot be reached and nothing is known yet. */
    suspend fun look(again: Boolean = false): List<Model> = withContext(Dispatchers.IO) {
        if (!again && kept.exists() && now() - kept.lastModified() < DAY) return@withContext known()
        try {
            val all = text("$site/api/models?author=$HOUSE&sort=downloads&direction=-1&limit=100&expand[]=siblings&expand[]=gated&expand[]=downloads&expand[]=pipeline_tag&expand[]=tags")
            val before = known().associateBy { it.id }
            val whole = AtomicBoolean(true)
            // A model whose question failed stays as it was known, and the site is asked again soon: one lost answer must not take it away for a day.
            val found = coroutineScope { choose(all).map { p -> async { try { sure(p) } catch (_: IOException) { whole.set(false); before[p.repo] } } }.awaitAll().filterNotNull() }
            if (found.isEmpty()) throw IOException("nothing")
            kept.parentFile!!.mkdirs(); kept.writeText(json.encodeToString(found))
            kept.setLastModified(if (whole.get()) now() else now() - DAY + SOON)
            join(found)
        } catch (x: IOException) { if (kept.exists()) known() else throw x }
    }

    private fun text(url: String) = http.newCall(Request.Builder().url(url).build()).execute().use { r -> if (!r.isSuccessful) throw IOException("http ${r.code}"); r.body.string() }

    /** Asks up to three times. */
    private suspend fun sure(p: Pick): Model? {
        repeat(2) { n -> try { return measure(p) } catch (_: IOException) { delay(400L * (n + 1)) } }
        return measure(p)
    }

    /** The site tells the size and the checksum of a file without sending it. Throws when it does not answer as it should; null when it has none. */
    private fun measure(p: Pick): Model? = http.newCall(Request.Builder().url(p.url(site)).head().build()).execute().use { r ->
        if (r.code >= 500 || r.code == 408 || r.code == 429) throw IOException("http ${r.code}")
        val size = r.header("X-Linked-Size")?.toLongOrNull() ?: return null
        val sum = r.header("X-Linked-ETag")?.trim('"')?.takeIf { it.matches(Regex("[0-9a-f]{64}")) } ?: return null
        Model(p.repo, title(p.repo), about(p.repo), p.url(site), size, sum, memory(size), if (size > 1_500_000_000) 10_000 else 5_000, p.licence)
    }

    private fun join(found: List<Model>) = MODELS + found.filter { f -> MODELS.none { "/${f.id}/" in it.url } }

    class Pick(val repo: String, val file: String, val licence: String) { fun url(site: String) = "$site/$HOUSE/$repo/resolve/main/$file" }

    @Serializable private class Repo(val id: String, val gated: kotlinx.serialization.json.JsonElement? = null, val pipeline_tag: String? = null, val tags: List<String> = emptyList(), val siblings: List<Sibling> = emptyList())
    @Serializable private class Sibling(val rfilename: String)

    companion object {
        private const val HOUSE = "litert-community"
        private const val DAY = 86_400_000L
        private const val SOON = 600_000L // so long after an answer that was not whole
        private val json = Json { ignoreUnknownKeys = true }
        // Files for one maker's chip, for computers or for the web; and repositories that hear, see, count or think aloud instead of writing.
        private val CHIP = Regex("tensor|qualcomm|mediatek|[._](mt|sm|qcs)\\d|intel|npu|coreai|gpu|web|mac_|f16|f32|composite|fix|vis\\b|ctx|v0\\d\\d", RegexOption.IGNORE_CASE)
        private val OTHER = Regex("embed|tts|asr|whisper|parakeet|audio|vision|\\bvl\\b|-vl-|ocr|coder|code|math|function|thinking|deepseek-r1|-jp|med|guard|translate", RegexOption.IGNORE_CASE)

        /** Out of the site's list: everything that writes, runs on any phone, and needs no account. */
        fun choose(list: String): List<Pick> = json.decodeFromString<List<Repo>>(list).mapNotNull { r ->
            val name = r.id.substringAfter('/')
            val writes = r.pipeline_tag == "text-generation" || "text-generation" in r.tags || name.matches(Regex("gemma-\\d.*-it.*", RegexOption.IGNORE_CASE))
            if (!writes || OTHER.containsMatchIn(name) || r.gated?.toString()?.trim('"') !in listOf(null, "false", "null") || !name.matches(Regex("[A-Za-z0-9._-]+"))) return@mapNotNull null
            val files = r.siblings.map { it.rfilename }.filter { it.endsWith(".litertlm") && !CHIP.containsMatchIn(it) }
            val file = files.firstOrNull { Regex("int4|wi4", RegexOption.IGNORE_CASE).containsMatchIn(it) } ?: files.minByOrNull { it.length } ?: return@mapNotNull null
            Pick(name, file, r.tags.firstOrNull { it.startsWith("license:") }?.substringAfter(':').orEmpty())
        }.take(20)

        fun title(repo: String) = repo.replace(Regex("-(litert-lm|litertlm|litert|it|instruct|chat)\\b", RegexOption.IGNORE_CASE), "").replace('-', ' ').replaceFirstChar(Char::uppercase)
        fun about(repo: String) = when (tongues(title(repo))) { "en ta tl" -> GEMMA_LARGE; "en ta" -> GEMMA_SMALL; else -> "English only: it does not answer in Tamil or Tanglish." }
        /** Memory in GB with which a model runs without pushing everything else out. */
        fun memory(size: Long) = ceil(size * 1.5 / 1e9 + 3).toInt()

        /** The one to take when nobody wants to choose: the largest that fits well and writes Tamil, or else the largest that was measured to be good. None is better than one that is often wrong. */
        fun best(all: List<Model>, memory: Int): Model? = all.filter { it.memory <= memory && it.writes("ta") }.maxByOrNull { it.size } ?: all.filter { it.memory <= memory && tongues(it.name).isNotEmpty() }.maxByOrNull { it.size }
    }
}
