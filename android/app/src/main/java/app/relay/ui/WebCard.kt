package app.relay.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import app.relay.core.FileRef
import app.relay.core.LinkCard
import app.relay.core.Media
import app.relay.core.json
import app.relay.core.unb64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * Reads a page's title and picture for a link preview. The sender's phone does it once; receivers never contact the site.
 * The picture travels like an attachment: made small, encrypted, through the service.
 */
object WebCard {
    /** At most this much of a page's picture is read. */
    const val MAX_PICTURE = 1L shl 20

    /** Only for tests on one computer: phones never ask an address inside a home or office network. */
    @Volatile internal var local = false
    /** Only for tests: answers instead of the web. */
    @Volatile internal var stand: ((String) -> LinkCard?)? = null
    /** Only for tests: the way of a page's picture to the service. */
    @Volatile internal var pictures: (suspend (String) -> String?)? = null

    private fun inside(a: InetAddress) = !local && (a.isAnyLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isMulticastAddress ||
        a.address.let { it.size == 16 && (it[0].toInt() and 0xfe) == 0xfc || it.size == 4 && it[0].toInt() == 100 && (it[1].toInt() and 0xc0) == 64 })

    /** Addresses inside a home or office network are never asked, by name, by number, or after a redirect. */
    private val outside = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> = Dns.SYSTEM.lookup(hostname).filterNot(::inside).ifEmpty { throw IOException("not public") }
    }
    private val client by lazy {
        OkHttpClient.Builder().dns(outside).callTimeout(8, TimeUnit.SECONDS).followSslRedirects(false)
            .addNetworkInterceptor { chain -> chain.connection()?.route()?.socketAddress?.address?.let { if (inside(it)) throw IOException("not public") }; chain.proceed(chain.request()) }
            .build()
    }

    /** False for a written-out address inside a network, which no name lookup would catch. */
    private fun allowed(url: String): Boolean {
        val u = url.toHttpUrlOrNull() ?: return false
        val literal = u.host.all { it.isDigit() || it == '.' } || ':' in u.host
        return !literal || runCatching { !inside(InetAddress.getByName(u.host)) }.getOrDefault(false)
    }

    /** With [media] the page's picture is fetched too and put on the service; without it the card has words only. */
    suspend fun read(url: String, media: Media? = null): LinkCard? {
        val (card, picture) = look(url) ?: return null
        return if (media == null) card else finish(card, picture, media)
    }

    /** The card while writing: its picture is only named here, and fetched and sealed when the message goes ([finish]). */
    suspend fun look(url: String): Pair<LinkCard, String?>? = withContext(Dispatchers.IO) {
        runCatching {
            if (!allowed(url)) return@runCatching null
            val page = client.newCall(Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (link preview)").header("Accept", "text/html").build()).execute().use { r ->
                if (!r.isSuccessful || r.body.contentType()?.subtype?.contains("html") != true) return@use null
                val s = r.body.source()
                s.request(256L shl 10)
                s.buffer.snapshot(minOf(s.buffer.size, 256L shl 10).toInt()).string(r.body.contentType()?.charset() ?: Charsets.UTF_8)
            } ?: return@runCatching null
            val card = parse(url, page) ?: return@runCatching null
            card to picture(url, page)
        }.getOrNull()
    }

    /** The picture of the card goes with the message; without it, or when it takes too long, the card goes alone: words never wait for a slow page. */
    suspend fun finish(card: LinkCard, picture: String?, media: Media): LinkCard = if (picture == null) card else withContext(Dispatchers.IO) {
        val way = aside.async { runCatching { pictures?.let { it(picture) } ?: upload(picture, media) }.getOrNull() }
        withTimeoutOrNull(patience) { way.await() }.also { way.cancel() }?.let { card.copy(image = it) } ?: card
    }
    private val aside = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** How long the words wait for the picture of their link. Tests make it longer. */
    @Volatile internal var patience = 4_000L

    internal fun parse(url: String, html: String): LinkCard? {
        val title = named(html, "og:title", "twitter:title") ?: Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(html)?.groupValues?.get(1)?.takeIf(String::isNotBlank) ?: return null
        fun plain(x: String) = android.text.Html.fromHtml(x, android.text.Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ").trim()
        return LinkCard(url, plain(title).take(140), plain(named(html, "og:description", "description").orEmpty()).take(200))
    }

    /** The page's own picture for previews, as a full address; only http and https. */
    internal fun picture(url: String, html: String): String? {
        val raw = named(html, "og:image:secure_url", "og:image", "og:image:url", "twitter:image", "twitter:image:src") ?: return null
        val at = url.toHttpUrlOrNull()?.resolve(android.text.Html.fromHtml(raw, android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim()) ?: return null
        return at.toString().takeIf { at.scheme == "https" || at.scheme == "http" }
    }

    private fun named(html: String, vararg names: String): String? {
        val meta = Regex("<meta\\s[^>]*>", RegexOption.IGNORE_CASE).findAll(html).map { it.value }.toList()
        fun attr(tag: String, name: String) = Regex("\\b$name\\s*=\\s*(\"([^\"]*)\"|'([^']*)')", RegexOption.IGNORE_CASE).find(tag)?.let { it.groupValues[2].ifEmpty { it.groupValues[3] } }
        return names.firstNotNullOfOrNull { n -> meta.find { attr(it, "property").equals(n, true) || attr(it, "name").equals(n, true) }?.let { attr(it, "content") }?.takeIf(String::isNotBlank) }
    }

    /** At most [MAX_PICTURE] bytes are read; the picture is decoded small and never at full size. */
    internal fun fetch(url: String): Bitmap? {
        if (!allowed(url)) return null
        return client.newCall(Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (link preview)").header("Accept", "image/*").build()).execute().use { r ->
            if (!r.isSuccessful || r.body.contentType()?.type != "image" || r.body.contentLength() > MAX_PICTURE) return@use null
            val s = r.body.source()
            if (s.request(MAX_PICTURE + 1)) return@use null // larger than allowed
            val bytes = s.buffer.readByteArray()
            val b = decode({ bytes.inputStream() }, SIDE, longer = true) ?: return@use null
            val k = minOf(1f, SIDE.toFloat() / maxOf(b.width, b.height))
            if (k < 1f) Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true) else b
        }
    }
    private const val SIDE = 480

    private suspend fun upload(url: String, media: Media): String? {
        val b = Attach.paper(fetch(url) ?: return null)
        val r = media.linkPicture(b.width, b.height, Attach.thumb(b, 48)) { b.compress(Bitmap.CompressFormat.JPEG, 80, it) }
        return json.encodeToString(FileRef.serializer(), r)
    }
}

/** A small square picture is the sign of a page, not a picture of what it tells. */
internal fun isSign(l: LinkCard): Boolean = l.image.isNotEmpty() && runCatching { json.decodeFromString(FileRef.serializer(), l.image) }.getOrNull()
    ?.let { it.width in 1..400 && it.height > 0 && it.width.toFloat() / it.height in 0.8f..1.25f } == true

/** The picture of a link preview in a message: the tiny copy at once, the real one when it is here. */
@Composable
fun LinkPicture(l: LinkCard, modifier: Modifier = Modifier) {
    if (l.image.isEmpty()) return
    val e = LocalActs.current.engine
    val r = remember(l.image) { runCatching { json.decodeFromString(FileRef.serializer(), l.image) }.getOrNull() } ?: return
    val small = remember(r.hash) { runCatching { tiny(r.thumb.unb64()) }.getOrNull() }
    val big by produceState<ImageBitmap?>(null, r.hash) {
        value = withContext(Dispatchers.IO) { e.media.linkPicture(r)?.let { p -> runCatching { decode({ e.media.open(p) }, 960) }.getOrNull()?.asImageBitmap() } }
    }
    val b = big ?: small ?: return
    val shape = if (r.width > 0 && r.height > 0) (r.width.toFloat() / r.height).coerceIn(1f, 2f) else 1.9f
    Image(b, null, modifier.fillMaxWidth().aspectRatio(shape).clip(Shape.xs), contentScale = ContentScale.Crop)
}
