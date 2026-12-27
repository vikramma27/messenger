package app.relay.ui

import kotlinx.coroutines.flow.map
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.FileItem
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.FileState
import app.relay.work.ShareProvider
import java.io.InputStream
import java.nio.channels.SeekableByteChannel

internal const val DELETED = "This was deleted."

/** The file a page was opened on. When it goes meanwhile, deleted by its sender or run out, the page says so and closes ([mine]: whether it is in front). */
@Composable
internal fun rememberFile(id: Long, mine: (androidx.navigation3.runtime.NavKey?) -> Boolean): app.relay.core.FileRow? {
    val a = LocalActs.current
    val nav = LocalNav.current
    val now by remember(id) { a.dao.fileFlow(id).map { listOf(it) } }.collectAsStateWithLifecycle(null)
    val gone = now != null && now!!.single() == null
    LaunchedEffect(gone) { if (gone && mine(nav.stack.lastOrNull())) { a.say(DELETED); nav.back() } }
    return now?.single()
}

/** One photo or video, held to the light, with the others of the same chat on the thread below. View-once files stand alone. */
@Composable
fun Viewer(file: Long, chat: String?) {
    val a = LocalActs.current
    val nav = LocalNav.current
    if (chat == null) return Once(rememberFile(file) { (it as? Page.Viewer)?.file == file } ?: return Box(Modifier.fillMaxSize().background(Ui.c.bg)))
    val all by remember(chat) { a.dao.looksFlow(chat) }.collectAsStateWithLifecycle(null)
    val list = all ?: return Box(Modifier.fillMaxSize().background(Ui.c.bg))
    if (list.isEmpty()) { LaunchedEffect(Unit) { a.say(DELETED); nav.back() }; return }
    val start = remember { list.indexOfFirst { it.file.id == file }.coerceAtLeast(0) }
    val pager = rememberPagerState(start) { list.size }
    Lightbox(
        list.size, start, key = { list.getOrNull(it)?.file?.id ?: it.toLong() }, onClose = { nav.back() },
        film = { list.getOrNull(it)?.file?.kind == FileKind.VIDEO },
        glow = { i -> list.getOrNull(i)?.file?.thumb?.let(Glow::of) },
        head = { i -> list.getOrNull(i)?.let { Who(it) } },
        tools = { i -> list.getOrNull(i)?.let { Tools(it) } },
        foot = { i -> list.getOrNull(i)?.body?.takeIf { it.isNotBlank() }?.let { PictureWords(it) } },
        thumb = { i -> list.getOrNull(i)?.let { Picture(it.file, Modifier.fillMaxSize(), side = 160) } },
        what = "Photos and videos of this chat",
        day = { i -> list.getOrNull(i)?.let { day(it.at) } },
        from = { i -> list.getOrNull(i)?.file?.let { it.id to if (it.width > 0 && it.height > 0) it.width.toFloat() / it.height else 0f } }, // grows out of its bubble, and falls back into it
        pager = pager,
    ) { i, front ->
        val x = list.getOrNull(i)?.file ?: return@Lightbox
        LaunchedEffect(x.id, x.state, front) { if (front && x.state == FileState.REMOTE) a.run { engine.media.fetch(x.id) } }
        Look(x, front, this)
    }
}

@Composable
private fun ColumnScope.Who(now: FileItem) {
    val a = LocalActs.current
    val name by produceState("", now.sender) { value = if (now.sender == a.engine.me.value?.id) "You" else a.engine.tx { contact(now.sender) }?.shown ?: "Somebody" }
    Say(name, Type.titleSmall, color = LocalContentColor.current, lines = 1)
    Whole(dayAndTime(LocalContext.current, now.at), Type.caption, color = LocalContentColor.current.copy(alpha = 0.78f), least = 0.5f)
}

/** The words that came with a picture; long ones scroll in their own place, above the thread. */
@Composable
internal fun PictureWords(text: String) = Say(text, Type.body, Modifier.fillMaxWidth().heightIn(max = 140.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp), LocalContentColor.current)

@Composable
private fun Tools(now: FileItem) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val f = now.file
    val saver = rememberSaver()
    val ink = LocalContentColor.current
    /** Gets the file first if it is not on this phone; [Acts.load] says what is going on. */
    fun here(then: (FileRow) -> Unit) { a.run { if (f.state == FileState.READY) then(f) else if (load(f)) engine.tx { file(f.id) }?.let(then) } }
    Tint(ink) {
        IconBtn(R.drawable.ic_forward, "Forward", tint = ink) { nav.go(Page.Forward(listOf(f.message))) }
        val chat by remember(now.chat) { a.dao.chatFlow(now.chat) }.collectAsStateWithLifecycle(null)
        Menu(tint = ink, items = listOfNotNull(
            MenuItem("Reply", R.drawable.ic_reply) { nav.talk(now.chat, reply = f.message) }.takeIf { chat?.let(::writable) == true },
            MenuItem("Show in chat", R.drawable.ic_chat_bubble) { nav.talk(now.chat, f.message) },
            MenuItem("Save to this phone", R.drawable.ic_download) { here { saver.save(listOf(it)) } },
            MenuItem("Share outside the app", R.drawable.ic_share) { here { x -> ShareProvider.send(c, listOf(Triple(x.name.ifEmpty { "file" }, x.mime, { a.engine.media.open(x) }))) } },
        ))
    }
}

/**
 * Opened exactly once, and the page cannot be captured. It counts as seen the moment it is shown: before the first frame it is read
 * into memory and gone from storage, so ending the app, the lock, a call or a crash never gives a second look.
 */
@Composable
private fun Once(f: FileRow) {
    val a = LocalActs.current
    val nav = LocalNav.current
    Private()
    // Read once per showing, never again when the page is composed anew: the bytes live in this page's memory only.
    val held = remember(f.id) { arrayOfNulls<ByteArray>(1) }
    val shown by produceState<ByteArray?>(held[0], f.id) { if (value == null) value = (a.engine.media.lookOnce(f) ?: ByteArray(0)).also { held[0] = it } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { nav.back() }
    val bytes = shown
    if (bytes != null && bytes.isEmpty()) { LaunchedEffect(Unit) { a.say("This was opened already."); nav.back() }; return }
    // No place to go on from is kept, and no small window: nothing of it outlives this page.
    Lightbox(1, 0, key = { f.id }, onClose = { nav.back() }, film = { true }, head = {
        Say("Opened once", Type.titleSmall, color = LocalContentColor.current)
        Say("It is gone from this phone when you close it", Type.caption, color = LocalContentColor.current.copy(alpha = 0.78f))
    }) { _, front ->
        when {
            bytes == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { Spinner(48.dp, LocalContentColor.current) }
            f.kind == FileKind.VIDEO -> FilmPlayer(f.id, { InMemory(bytes) }, f.width, f.height, front, this, window = false)
            else -> Photo(f.id, { side -> decode({ bytes.inputStream() }, side, CLOSE) }, this)
        }
    }
}

/** A video held in memory only, for the player. */
private class InMemory(private val b: ByteArray) : SeekableByteChannel {
    private var at = 0L
    private var open = true
    override fun read(dst: java.nio.ByteBuffer): Int { if (at >= b.size) return -1; val n = minOf(dst.remaining().toLong(), b.size - at).toInt(); dst.put(b, at.toInt(), n); at += n; return n }
    override fun write(src: java.nio.ByteBuffer): Int = throw java.nio.channels.NonWritableChannelException()
    override fun position() = at
    override fun position(p: Long): SeekableByteChannel { at = p; return this }
    override fun size() = b.size.toLong()
    override fun truncate(size: Long): SeekableByteChannel = throw java.nio.channels.NonWritableChannelException()
    override fun isOpen() = open
    override fun close() { open = false }
}

/** A file of a chat in the light box: still on its way, a film, or a photo. */
@Composable
private fun Look(f: FileRow, front: Boolean, frame: Frame, window: Boolean = true) {
    val a = LocalActs.current
    val e = a.engine
    when {
        f.state != FileState.READY -> Box(Modifier.fillMaxSize(), Alignment.Center) {
            Picture(f, Modifier.fillMaxSize(), ContentScale.Fit, blank = Color.Transparent)
            val all by e.media.progress.collectAsStateWithLifecycle()
            val share = all[f.id]
            val ink = LocalContentColor.current
            when {
                share != null -> ProgressRing(share, 48.dp, ink)
                f.state == FileState.ASKED && e.straight.far(f.size) -> { val now by e.straight.now.collectAsStateWithLifecycle(); val online by e.online.collectAsStateWithLifecycle(); Trouble(farWords(f, now[f.id], net = online == app.relay.core.Online.ON), "Ask again", { Asking(48.dp, ink) }) { a.run { load(f) } } }
                f.state == FileState.ASKED -> Trouble(FILE_ASKED, "Ask again", { Asking(48.dp, ink) }) { a.run { load(f) } }
                f.state == FileState.GONE -> if (f.once) Trouble(FILE_GONE) else Trouble(FILE_GONE, "Try again") { a.run { load(f) } }
                f.state == FileState.FAILED -> { val why by remember(f.id) { e.media.why(f.id) }.collectAsStateWithLifecycle(null); val set by e.settings.collectAsStateWithLifecycle(); Trouble(notLoaded(why, set.atticPlace), "Try again") { a.run { load(f) } } }
                else -> Spinner(48.dp, ink)
            }
        }
        f.kind == FileKind.VIDEO -> FilmPlayer(f.id + f.state * 31L, { e.media.seek(f) }, f.width, f.height, front, frame, keep = "f${f.id}", window = window && !f.once, title = f.name.ifEmpty { "Video" })
        // One that moves does so here too, unless the person wants no movement.
        else -> Photo(f.id to f.path, { side -> decode({ e.media.open(f) }, side, CLOSE) }, frame, small = remember(f.id) { tiny(f.thumb) },
            live = if (android.os.Build.VERSION.SDK_INT >= 28 && !Ui.still && (f.mime == "image/gif" || f.mime == "image/webp")) { m -> Picture(f, m, ContentScale.Fit, blank = Color.Transparent) } else null)
    }
}

/** A film from an encrypted file: its own player for as long as it is on screen. */
@Composable
fun FilmPlayer(key: Any, open: () -> SeekableByteChannel, w: Int, h: Int, front: Boolean, frame: Frame?, chrome: Boolean = true, keep: String? = null, window: Boolean = true, title: String = "Video", sound: Boolean = false, art: androidx.compose.ui.graphics.ImageBitmap? = null, wave: String = "") {
    val voice = LocalActs.current.graph.voice
    val pb = remember(key) { DevicePlayback(open, w, h) }
    DisposableEffect(pb) { onDispose { pb.release() } }
    VideoStage(pb, front, frame, chrome, keep, window && !sound, title, onStart = { voice.pause() }, sound = sound, art = art, wave = wave)
}

/** A film as part of another page (a status): no controls of its own. */
@Composable
fun VideoPlayer(key: Any, open: () -> SeekableByteChannel, w: Int, h: Int, front: Boolean, bars: Boolean) = FilmPlayer(key, open, w, h, front, null, chrome = bars, window = false)

/** A picture that can be looked at closely, as part of another page. */
@Composable
fun ZoomPicture(key: Any?, open: () -> InputStream, frame: Frame?) = Photo(key ?: Unit, { side -> decode(open, side, CLOSE) }, frame)

@Composable
fun KeepScreenOn() { val v = androidx.compose.ui.platform.LocalView.current; DisposableEffect(Unit) { v.keepScreenOn = true; onDispose { v.keepScreenOn = false } } }
