package app.relay.ui

import app.relay.core.LinkCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/** Reads a page's title for a link preview. The sender's phone does it once; receivers never contact the site. */
object WebCard {
    /** Addresses inside a home or office network are never asked. */
    private val outside = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> = Dns.SYSTEM.lookup(hostname).filter { a ->
            !(a.isAnyLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isMulticastAddress || a.address.let { it.size == 16 && (it[0].toInt() and 0xfe) == 0xfc || it.size == 4 && it[0].toInt() == 100 && (it[1].toInt() and 0xc0) == 64 })
        }.ifEmpty { throw IOException("not public") }
    }
    private val client by lazy { OkHttpClient.Builder().dns(outside).callTimeout(8, TimeUnit.SECONDS).followSslRedirects(false).build() }

    suspend fun read(url: String): LinkCard? = withContext(Dispatchers.IO) {
        runCatching {
            client.newCall(Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (link preview)").header("Accept", "text/html").build()).execute().use { r ->
                if (!r.isSuccessful || r.body.contentType()?.subtype?.contains("html") != true) return@use null
                val s = r.body.source()
                s.request(256L shl 10)
                parse(url, s.buffer.snapshot(minOf(s.buffer.size, 256L shl 10).toInt()).string(r.body.contentType()?.charset() ?: Charsets.UTF_8))
            }
        }.getOrNull()
    }

    internal fun parse(url: String, html: String): LinkCard? {
        val meta = Regex("<meta\\s[^>]*>", RegexOption.IGNORE_CASE).findAll(html).map { it.value }.toList()
        fun attr(tag: String, name: String) = Regex("\\b$name\\s*=\\s*(\"([^\"]*)\"|'([^']*)')", RegexOption.IGNORE_CASE).find(tag)?.let { it.groupValues[2].ifEmpty { it.groupValues[3] } }
        fun named(vararg names: String) = names.firstNotNullOfOrNull { n -> meta.find { attr(it, "property").equals(n, true) || attr(it, "name").equals(n, true) }?.let { attr(it, "content") }?.takeIf(String::isNotBlank) }
        val title = named("og:title", "twitter:title") ?: Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(html)?.groupValues?.get(1)?.takeIf(String::isNotBlank) ?: return null
        fun plain(x: String) = android.text.Html.fromHtml(x, android.text.Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ").trim()
        return LinkCard(url, plain(title).take(140), plain(named("og:description", "description").orEmpty()).take(200))
    }
}
