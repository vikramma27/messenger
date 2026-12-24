package app.relay.ui

import android.view.TextureView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.FileItem
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.FileState
import app.relay.work.ShareProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.nio.channels.SeekableByteChannel
import kotlin.math.abs

/** One photo or video, with its neighbours in the same chat a swipe away. View-once files stand alone. */
@Composable
fun Viewer(file: Long, chat: String?) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val row by remember(file) { a.dao.fileFlow(file) }.collectAsStateWithLifecycle(null)
    val f = row
    if (f == null) return Box(Modifier.fillMaxSize().background(Color.Black))
    if (chat == null) return Once(f)
    val all by remember(chat) { a.dao.looksFlow(chat) }.collectAsStateWithLifecycle(null)
    val list = all ?: return Box(Modifier.fillMaxSize().background(Color.Black))
    if (list.isEmpty()) { LaunchedEffect(Unit) { nav.back() }; return }
    val pager = rememberPagerState(list.indexOfFirst { it.file.id == file }.coerceAtLeast(0)) { list.size }
    var bars by remember { mutableStateOf(true) }
    val now = list.getOrNull(pager.currentPage) ?: return
    Stage(bars, { nav.back() }, {
        val name by produceState("", now.sender) { value = if (now.sender == a.engine.me.value?.id) "You" else a.engine.tx { contact(now.sender) }?.shown ?: "Somebody" }
        Column(Modifier.weight(1000f)) { Say(name, Type.titleSmall, color = Color.White, lines = 1); Say(dayAndTime(LocalContext.current, now.at), Type.caption, color = Color.White.copy(alpha = 0.8f)) }
        Tools(now)
    }, now.body) { shut ->
        HorizontalPager(pager, Modifier.fillMaxSize(), pageSpacing = 16.dp, beyondViewportPageCount = 1, key = { list[it].file.id }) { i ->
            val x = list[i].file
            LaunchedEffect(x.id, x.state) { if (i == pager.currentPage && x.state == FileState.REMOTE) a.run { engine.media.fetch(x.id) } }
            Box(Modifier.fillMaxSize().shared(Travel.file(x.id), bounds = true)) { Look(x, i == pager.currentPage, bars, shut) { bars = !bars } } // grows out of its bubble, and back into it
        }
    }
}

@Composable
private fun Tools(now: FileItem) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val f = now.file
    val saver = rememberSaver()
    /** Gets the file first if it is not on this phone; [Acts.load] says what is going on. */
    fun here(then: (FileRow) -> Unit) { a.run { if (f.state == FileState.READY) then(f) else if (load(f)) engine.tx { file(f.id) }?.let(then) } }
    Tint(Color.White) {
        IconBtn(R.drawable.ic_forward, "Forward", tint = Color.White) { nav.go(Page.Forward(listOf(f.message))) }
        Menu(tint = Color.White, items = listOf(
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
    Stage(true, { nav.back() }, { Column(Modifier.weight(1000f)) { Say("Opened once", Type.titleSmall, color = Color.White); Say("It is gone from this phone when you close it", Type.caption, color = Color.White.copy(alpha = 0.8f)) } }, "") { shut ->
        if (bytes == null) Box(Modifier.fillMaxSize(), Alignment.Center) { Spinner(48.dp, Color.White) }
        else if (f.kind == FileKind.VIDEO) VideoPlayer({ InMemory(bytes) }, f.width, f.height, true, true, { }, shut)
        else ZoomPicture(f.id, { bytes.inputStream() }, f.mime, shut) { }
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

/** Black, with bars over the picture; pulling down closes. */
@Composable
internal fun Stage(bars: Boolean, onClose: () -> Unit, top: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit, words: String, content: @Composable ((Float) -> Unit) -> Unit) {
    var pulled by remember { mutableFloatStateOf(0f) }
    LightBars()
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = (1 - pulled).coerceIn(0.2f, 1f)))) {
        content { pulled = it; if (it >= 1f) onClose() }
        AnimatedVisibility(bars && pulled == 0f, enter = fadeIn(Motion.fast()), exit = fadeOut(Motion.fast())) {
            Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.4f)).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(R.drawable.ic_arrow_back, "Back", tint = Color.White, onClick = onClose); top()
            }
        }
        if (words.isNotBlank()) AnimatedVisibility(bars && pulled == 0f, Modifier.align(Alignment.BottomCenter), enter = fadeIn(Motion.fast()), exit = fadeOut(Motion.fast())) {
            Say(words, Type.body, Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.4f)).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(16.dp).padding(bottom = 56.dp), Color.White, 6)
        }
    }
}

/** White system bar icons while a black page is shown. */
@Composable
internal fun LightBars() {
    val host = LocalHost.current ?: return
    val dark = Ui.c.dark
    DisposableEffect(dark) {
        val c = androidx.core.view.WindowCompat.getInsetsController(host.window, host.window.decorView)
        c.isAppearanceLightStatusBars = false; c.isAppearanceLightNavigationBars = false
        onDispose { c.isAppearanceLightStatusBars = !dark; c.isAppearanceLightNavigationBars = !dark }
    }
}

@Composable
private fun Look(f: FileRow, front: Boolean, bars: Boolean, pull: (Float) -> Unit, onTap: () -> Unit) {
    val e = LocalActs.current.engine
    when {
        f.state != FileState.READY -> Box(Modifier.fillMaxSize(), Alignment.Center) {
            Picture(f, Modifier.fillMaxSize(), ContentScale.Fit, blank = Color.Black)
            val all by e.media.progress.collectAsStateWithLifecycle()
            val a = LocalActs.current
            @Composable fun word(what: String, again: Boolean, above: @Composable () -> Unit = {}) = Column(Modifier.padding(24.dp).clip(Shape.m).background(Color.Black.copy(alpha = 0.6f)).then(if (again) Modifier.clickable(onClickLabel = "Try again") { a.run { load(f) } } else Modifier).padding(20.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                above(); Say(what, color = Color.White)
            }
            val share = all[f.id]
            when {
                share != null -> ProgressRing(share, 48.dp, Color.White)
                f.state == FileState.ASKED -> word(FILE_ASKED, true) { Asking(48.dp, Color.White) }
                f.state == FileState.GONE -> word(FILE_GONE, !f.once)
                f.state == FileState.FAILED -> { val why by remember(f.id) { a.engine.media.why(f.id) }.collectAsStateWithLifecycle(null); word(notLoaded(why), true) }
                else -> Spinner(48.dp, Color.White)
            }
        }
        f.kind == FileKind.VIDEO -> VideoPlayer({ e.media.seek(f) }, f.width, f.height, front, bars, onTap, pull)
        else -> ZoomPicture(f.path + f.state, { e.media.open(f) }, f.mime, pull, onTap)
    }
}

/** A picture that can be pinched, moved, doubled with two taps and pulled away. */
@Composable
fun ZoomPicture(key: Any?, open: () -> InputStream, mime: String, pull: (Float) -> Unit, onTap: () -> Unit) {
    val scope = rememberCoroutineScope()
    val zoom = remember { Animatable(1f) }
    var move by remember { mutableStateOf(Offset.Zero) }
    val down = remember { Animatable(0f) }
    val b by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, key) { value = withContext(Dispatchers.IO) { runCatching { decode(open, 3072)?.asImageBitmap() }.getOrNull() } }
    Box(
        Modifier.fillMaxSize().semantics { contentDescription = "Photo" }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { p -> scope.launch { if (zoom.value > 1.1f) { move = Offset.Zero; zoom.animateTo(1f, Motion.medium()) } else { move = (Offset(size.width / 2f, size.height / 2f) - p) * 1.5f; zoom.animateTo(2.5f, Motion.medium()) } } }, onTap = { onTap() })
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var falling = false
                    var sum = Offset.Zero
                    do {
                        val ev = awaitPointerEvent()
                        val z = ev.calculateZoom()
                        val p = ev.calculatePan()
                        if (ev.changes.count { it.pressed } > 1 || zoom.value > 1.01f) {
                            val next = (zoom.value * z).coerceIn(1f, 6f)
                            val c = ev.calculateCentroid(useCurrent = false).takeIf { it != Offset.Unspecified } ?: Offset(size.width / 2f, size.height / 2f)
                            val mid = Offset(size.width / 2f, size.height / 2f)
                            val by = next / zoom.value
                            val lim = Offset(size.width * (next - 1) / 2, size.height * (next - 1) / 2)
                            val m = (move - (c - mid)) * by + (c - mid) + p
                            val held = Offset(m.x.coerceIn(-lim.x, lim.x), m.y.coerceIn(-lim.y, lim.y))
                            val stuck = ev.changes.count { it.pressed } == 1 && abs(p.x) > abs(p.y) && held.x == move.x
                            move = held
                            scope.launch { zoom.snapTo(next) }
                            if (!stuck) ev.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else {
                            sum += p
                            if (!falling && sum.y > viewConfiguration.touchSlop && sum.y > abs(sum.x) * 1.5f) falling = true
                            if (falling) { scope.launch { down.snapTo((down.value + p.y).coerceAtLeast(0f)) }; pull((down.value / size.height).coerceIn(0f, 0.9f)); ev.changes.forEach { it.consume() } }
                        }
                    } while (ev.changes.any { it.pressed })
                    if (falling) { if (down.value > size.height * 0.14f) pull(1f) else { pull(0f); scope.launch { down.animateTo(0f, Motion.soft()) } } }
                }
            }, Alignment.Center,
    ) {
        b?.let { Image(it, null, Modifier.fillMaxSize().graphicsLayer { scaleX = zoom.value; scaleY = zoom.value; translationX = move.x; translationY = move.y + down.value }, contentScale = ContentScale.Fit) } ?: Spinner(40.dp, Color.White)
    }
}

/** Plays an encrypted video straight from its file; nothing readable is written anywhere. */
@Composable
fun VideoPlayer(open: () -> SeekableByteChannel, w: Int, h: Int, front: Boolean, bars: Boolean, onTap: () -> Unit, pull: (Float) -> Unit = {}) {
    val p = remember { android.media.MediaPlayer() }
    var ready by remember { mutableStateOf(false) }
    var on by remember { mutableStateOf(false) }
    var at by remember { mutableIntStateOf(0) }
    var length by remember { mutableIntStateOf(0) }
    var fast by remember { mutableFloatStateOf(1f) }
    var bad by remember { mutableStateOf(false) }
    var shape by remember { mutableStateOf(if (w > 0 && h > 0) w.toFloat() / h else 9f / 16) }
    val voice = LocalActs.current.graph.voice
    fun play(yes: Boolean) { if (!ready) return; if (yes) { voice.pause(); if (at >= length - 300) p.seekTo(0); p.start() } else p.pause(); on = yes }
    DisposableEffect(Unit) {
        val src = ChannelSource(open)
        p.setOnPreparedListener { ready = true; length = it.duration; if (front) play(true) }
        p.setOnVideoSizeChangedListener { _, x, y -> if (x > 0 && y > 0) shape = x.toFloat() / y }
        p.setOnCompletionListener { on = false; at = length }
        p.setOnErrorListener { _, _, _ -> bad = true; true }
        runCatching { p.setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE).build()); p.setDataSource(src); p.prepareAsync() }.onFailure { bad = true }
        onDispose { p.release(); runCatching { src.close() } }
    }
    LaunchedEffect(front) { if (!front && on) play(false) }
    LaunchedEffect(on) { while (on) { at = runCatching { p.currentPosition }.getOrDefault(at); delay(200) } }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { if (on) play(false) }
    if (on) KeepScreenOn()
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onTap() } }.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            var sum = Offset.Zero
            do { val ev = awaitPointerEvent(); sum += ev.calculatePan(); if (sum.y > viewConfiguration.touchSlop && sum.y > abs(sum.x) * 1.5f) { pull((sum.y / size.height).coerceIn(0f, 0.9f)); ev.changes.forEach { it.consume() } } } while (ev.changes.any { it.pressed })
            pull(if (sum.y > size.height * 0.14f && sum.y > abs(sum.x) * 1.5f) 1f else 0f)
        }
    }, Alignment.Center) {
        AndroidView({ c -> TextureView(c).apply { surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(s: android.graphics.SurfaceTexture, x: Int, y: Int) { runCatching { p.setSurface(android.view.Surface(s)) } }
            override fun onSurfaceTextureSizeChanged(s: android.graphics.SurfaceTexture, x: Int, y: Int) = Unit
            override fun onSurfaceTextureDestroyed(s: android.graphics.SurfaceTexture): Boolean { runCatching { p.setSurface(null) }; return true }
            override fun onSurfaceTextureUpdated(s: android.graphics.SurfaceTexture) = Unit
        } } }, Modifier.aspectRatio(shape))
        if (bad) Say("This video cannot be played on this phone.", color = Color.White)
        else if (!ready) Spinner(48.dp, Color.White)
        else if (bars || !on) {
            Box(Modifier.size(64.dp).clip(Shape.full).background(Color.Black.copy(alpha = 0.5f)).clickable(onClickLabel = if (on) "Pause" else "Play") { play(!on) }, Alignment.Center) { Glyph(if (on) R.drawable.ic_pause else R.drawable.ic_play_arrow, size = 32.dp, tint = Color.White, label = if (on) "Pause" else "Play") }
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.4f)).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Text(length(at.toLong()), color = Color.White, style = Type.meta)
                Slider(at.toFloat().coerceIn(0f, length.toFloat().coerceAtLeast(1f)), { at = it.toInt(); p.seekTo(it.toLong(), android.media.MediaPlayer.SEEK_CLOSEST) }, Modifier.weight(1f).semantics { contentDescription = "Position" }, valueRange = 0f..length.toFloat().coerceAtLeast(1f), colors = SliderDefaults.colors(Ui.c.ink, Ui.c.ink, inactiveTrackColor = Color.White.copy(alpha = 0.3f)))
                Text(length(length.toLong()), color = Color.White, style = Type.meta)
                Text(if (fast == 1f) "1×" else if (fast == 1.5f) "1.5×" else "2×", Modifier.clip(Shape.full).clickable(onClickLabel = "Speed") { fast = if (fast == 1f) 1.5f else if (fast == 1.5f) 2f else 1f; val was = on; runCatching { p.playbackParams = p.playbackParams.setSpeed(fast) }; if (!was) p.pause() }.padding(12.dp), color = Color.White, style = Type.captionBold)
            }
        }
    }
}

@Composable
fun KeepScreenOn() { val v = androidx.compose.ui.platform.LocalView.current; DisposableEffect(Unit) { v.keepScreenOn = true; onDispose { v.keepScreenOn = false } } }
