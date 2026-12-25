package app.relay.ui

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.Image
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.FileState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.nio.channels.SeekableByteChannel

// Documents and sounds in the same light box as pictures: a PDF is read page by page, a sound plays in its own room.

/** True for the files this app shows itself rather than handing them to another app. */
fun ownLook(kind: Int, mime: String) = kind == FileKind.AUDIO || isPdf(mime) && Pdf.possible
fun isPdf(mime: String) = mime.equals("application/pdf", true)

/**
 * A PDF opened from an encrypted file. Its bytes go into memory only (an anonymous memory file, Android 11 and later), never
 * into a readable file. Pages are drawn one at a time.
 */
class Pdf private constructor(private val fd: ParcelFileDescriptor) {
    private val r = PdfRenderer(fd)
    private val lock = Mutex()
    val count = r.pageCount
    private val shapes = FloatArray(count)

    /** Width by height of page [i]. */
    suspend fun aspect(i: Int): Float { if (shapes[i] == 0f) page(i, 64); return shapes[i].takeIf { it > 0f } ?: (1f / 1.414f) }

    suspend fun page(i: Int, side: Int): Bitmap? = lock.withLock {
        withContext(Dispatchers.IO) {
            runCatching {
                r.openPage(i).use { p ->
                    shapes[i] = p.width.toFloat() / p.height.coerceAtLeast(1)
                    val k = side.coerceIn(64, 3000).toFloat() / maxOf(p.width, p.height)
                    val b = Bitmap.createBitmap(maxOf(1, (p.width * k).toInt()), maxOf(1, (p.height * k).toInt()), Bitmap.Config.ARGB_8888)
                    b.eraseColor(android.graphics.Color.WHITE)
                    p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    b
                }
            }.getOrNull()
        }
    }

    fun close() { runCatching { r.close() }; runCatching { fd.close() } }

    companion object {
        val possible = Build.VERSION.SDK_INT >= 30

        /** Null when the file is not a PDF Android can read (damaged, or locked with a password). */
        suspend fun open(src: () -> InputStream): Pdf? = withContext(Dispatchers.IO) {
            if (!possible) return@withContext null
            runCatching {
                val m = android.system.Os.memfd_create("page", 0)
                try {
                    java.io.FileOutputStream(m).use { o -> src().use { it.copyTo(o, 1 shl 16) } }
                    android.system.Os.lseek(m, 0, android.system.OsConstants.SEEK_SET)
                    Pdf(ParcelFileDescriptor.dup(m))
                } finally { runCatching { android.system.Os.close(m) } }
            }.getOrNull()
        }
    }
}

/** A PDF in the light box, one page after another. The room keeps the colours of the day: these are papers, not pictures. */
@Composable
fun PdfBook(key: Any, title: String, src: () -> InputStream, onClose: () -> Unit, onOutside: (() -> Unit)? = null, tools: @Composable RowScope.() -> Unit = {}) {
    var doc by remember(key) { mutableStateOf<Pdf?>(null) }
    var bad by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key) { val d = Pdf.open(src); if (d == null) bad = true else doc = d }
    DisposableEffect(key) { onDispose { doc?.close() } }
    val d = doc
    val n = d?.count ?: 1
    Lightbox(
        n, 0, key = { "$key/$it" }, onClose = onClose,
        head = { i -> Say(title, Type.titleSmall, color = LocalContentColor.current, lines = 1); if (d != null) Say("Page ${i + 1} of $n", Type.caption, color = LocalContentColor.current.copy(alpha = 0.78f)) },
        tools = { tools() },
        thumb = if (d != null) { i -> Leaf(d, i, 120) } else null,
        what = "Pages",
    ) { i, _ ->
        when {
            bad -> Box(Modifier.fillMaxSize(), Alignment.Center) { Trouble(DOC_CANNOT, onOutside?.let { "Open with another app" }) { onOutside?.invoke() } }
            d == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { Spinner(40.dp, LocalContentColor.current) }
            else -> Box(Modifier.fillMaxSize().statusBarsPadding().padding(start = 12.dp, end = 12.dp, top = 60.dp, bottom = with(androidx.compose.ui.platform.LocalDensity.current) { below.toDp() })) {
                Photo("$key/$i", { side -> d.page(i, side) }, this@Lightbox, label = "Page ${i + 1} of $n", damaged = DOC_CANNOT)
            }
        }
    }
}

const val DOC_CANNOT = "This document cannot be shown here. It may be damaged or locked with a password."

/** A page as a small leaf for the thread. */
@Composable
private fun Leaf(d: Pdf, i: Int, side: Int) {
    val b by produceState<ImageBitmap?>(null, d, i) { value = d.page(i, side)?.asImageBitmap() }
    Box(Modifier.fillMaxSize().background(Color.White), Alignment.Center) { b?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
}

/** A sound in its own dark room: its cover if it has one, its thread of time, and the same controls as a film. */
@Composable
fun SoundRoom(key: Any, title: String, open: () -> SeekableByteChannel, onClose: () -> Unit, wave: String = "", tools: @Composable RowScope.() -> Unit = {}, head: @Composable ColumnScope.() -> Unit = { Say(title, Type.titleSmall, color = LocalContentColor.current, lines = 1) }) {
    val art by produceState<ImageBitmap?>(null, key) {
        value = withContext(Dispatchers.IO) { runCatching { android.media.MediaMetadataRetriever().use { m -> m.setDataSource(ChannelSource(open)); m.embeddedPicture?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) } } }.getOrNull() }?.also { b -> Glow.of(b)?.let { Glow.keep(key, it) } }?.asImageBitmap()
    }
    Lightbox(1, 0, key = { key }, onClose = onClose, film = { true }, head = { head() }, tools = { tools() }) { _, front ->
        FilmPlayer(key, open, 0, 0, front, this, keep = "s$key", window = false, title = title, sound = true, art = art, wave = wave)
    }
}

/** A file of a chat that this app shows itself: a PDF or a sound. */
@Composable
fun FileLook(file: Long) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val row by remember(file) { a.dao.fileFlow(file) }.collectAsStateWithLifecycle(null)
    val f = row ?: return Box(Modifier.fillMaxSize().background(Ui.c.bg))
    LaunchedEffect(f.id, f.state) { if (f.state == FileState.REMOTE) a.run { engine.media.fetch(f.id) } }
    LaunchedEffect(f.id, f.state) { if (f.state == FileState.READY) a.graph.voice.measure(a.engine, f) }
    if (f.state != FileState.READY) return Box(Modifier.fillMaxSize().background(Ui.c.bg), Alignment.Center) { Spinner(40.dp) }
    val name = f.name.ifEmpty { if (f.kind == FileKind.AUDIO) "Sound" else "Document" }
    val outside = { try { openOutside(c, f) } catch (_: android.content.ActivityNotFoundException) { a.say("No app on this phone opens this kind of file.") } }
    val tools: @Composable RowScope.() -> Unit = { Menu(tint = LocalContentColor.current, items = listOf(MenuItem("Open with another app", R.drawable.ic_open_in_new) { outside() }, MenuItem("Show in chat", R.drawable.ic_chat_bubble) { lookChat(a, nav, f) })) }
    if (f.kind == FileKind.AUDIO) SoundRoom(f.id, name, { a.engine.media.seek(f) }, { nav.back() }, f.wave, tools)
    else PdfBook(f.id, name, { a.engine.media.open(f) }, { nav.back() }, outside, tools)
}

private fun lookChat(a: Acts, nav: Nav, f: FileRow) = a.run { engine.tx { message(f.message) }?.let { nav.talk(it.chat, f.message) } }
