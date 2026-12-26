package app.relay.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.relay.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.channels.SeekableByteChannel
import kotlin.math.abs
import kotlin.math.roundToInt

// The film in the light box. The time runs along a woven thread: what has played is dyed cord, what is still to come is the
// dashed thread of the future, the present is the knot. Dragging the knot shows small pictures of the scene above it.

/** What plays a film: the phone's own player, or a pretend one in the tests. Its state is read by the screen as it changes. */
@Stable
abstract class Playback {
    var ready by mutableStateOf(false); protected set
    var playing by mutableStateOf(false); protected set
    var ended by mutableStateOf(false); protected set
    var failed by mutableStateOf(false); protected set
    /** Where it is, in milliseconds; updated about ten times a second while it plays. */
    var at by mutableLongStateOf(0L); protected set
    var length by mutableLongStateOf(0L); protected set
    var aspect by mutableFloatStateOf(16f / 9); protected set
    var speed by mutableFloatStateOf(1f); protected set
    var loop by mutableStateOf(false); protected set
    var muted by mutableStateOf(false); protected set

    /** Something else has the sound for a moment, such as a short call: it goes on after it, unless the page was left or somebody paused it. */
    var hushed = false

    abstract fun play()
    abstract fun pause()
    abstract fun seek(to: Long)
    abstract fun speed(x: Float)
    abstract fun loop(on: Boolean)
    abstract fun mute(on: Boolean)
    abstract fun surface(s: Surface?)
    /** A small picture of the scene near [at], for the thread while it is dragged; taken when asked, kept a while. */
    open suspend fun frame(at: Long, side: Int): Bitmap? = null
    abstract fun release()

    fun toggle() { hushed = false; if (playing) pause() else play() }
    fun skip(by: Long) = seek((at + by).coerceIn(0L, length.coerceAtLeast(0L)))
}

/** Whether a film begins anew when it is started: it was seen to its end. Not when nobody knows where that is: Android calls a jump there an error. */
internal fun windsBack(ended: Boolean, at: Long, length: Long) = ended || length > 0 && at >= length - 200

/** Plays an encrypted film straight from its file; nothing readable is written anywhere. */
class DevicePlayback(private val open: () -> SeekableByteChannel, w: Int = 0, h: Int = 0, /** Given: it goes on with the screen off. */ awake: Context? = null) : Playback() {
    private val p = MediaPlayer()
    private val src = ChannelSource(open)
    private val main = Handler(Looper.getMainLooper())
    private var wanted = false
    /** A place was asked for before the player was ready: it goes there as soon as it is. That also brings the picture of that place, before anything plays. */
    private var sought = false
    private var gone = false
    private val tick = object : Runnable { override fun run() { if (playing && !gone) { at = runCatching { p.currentPosition.toLong() }.getOrDefault(at); main.postDelayed(this, 100) } } }
    private val frames = Mutex()
    private var reader: MediaMetadataRetriever? = null
    private val shelf = object : android.util.LruCache<Long, Bitmap>(6 shl 20) { override fun sizeOf(k: Long, v: Bitmap) = v.byteCount }

    init {
        if (w > 0 && h > 0) aspect = w.toFloat() / h
        p.setOnPreparedListener { ready = true; length = it.duration.toLong().coerceAtLeast(0); if (sought) seek(at); if (wanted) play() }
        p.setOnVideoSizeChangedListener { _, x, y -> if (x > 0 && y > 0) aspect = x.toFloat() / y }
        p.setOnCompletionListener { if (!loop) { playing = false; ended = true; at = length } }
        p.setOnErrorListener { _, what, more -> android.util.Log.w("play", "error $what $more"); failed = true; playing = false; true }
        runCatching {
            p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
            if (awake != null) p.setWakeMode(awake, android.os.PowerManager.PARTIAL_WAKE_LOCK)
            p.setDataSource(src); p.prepareAsync()
        }.onFailure { android.util.Log.w("play", "not opened: ${it.javaClass.simpleName}"); failed = true }
    }

    override fun play() {
        if (gone || failed) return
        if (!ready) { wanted = true; return }
        wanted = false
        if (windsBack(ended, at, length)) { p.seekTo(0); at = 0 }
        ended = false
        runCatching { p.start(); if (speed != 1f) p.playbackParams = p.playbackParams.setSpeed(speed) }.onFailure { failed = true; return }
        playing = true
        main.removeCallbacks(tick); main.post(tick)
    }
    override fun pause() {
        wanted = false
        if (!ready || gone) return
        runCatching { if (p.isPlaying) p.pause(); at = p.currentPosition.toLong() }
        playing = false
    }
    override fun seek(to: Long) {
        if (!ready) { at = to.coerceAtLeast(0L); sought = true; return } // how long it is, is not known yet
        val t = to.coerceIn(0L, length.coerceAtLeast(0L))
        at = t
        if (t < length) ended = false
        if (ready && !gone) runCatching { p.seekTo(t, MediaPlayer.SEEK_CLOSEST) }
    }
    override fun speed(x: Float) { speed = x; if (playing) runCatching { p.playbackParams = p.playbackParams.setSpeed(x) } }
    override fun loop(on: Boolean) { loop = on; runCatching { p.isLooping = on } }
    override fun mute(on: Boolean) { muted = on; runCatching { if (on) p.setVolume(0f, 0f) else p.setVolume(1f, 1f) } }
    override fun surface(s: Surface?) { if (!gone) runCatching { p.setSurface(s) } }

    override suspend fun frame(at: Long, side: Int): Bitmap? {
        val step = (length / 90).coerceAtLeast(1000L)
        val k = at / step
        shelf.get(k)?.let { return it }
        return frames.withLock {
            withContext(Dispatchers.IO) {
                runCatching {
                    val r = reader ?: MediaMetadataRetriever().also { it.setDataSource(ChannelSource(open)); reader = it }
                    val us = k * step * 1000
                    (if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, side, side) else r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { b -> val s = side.toFloat() / maxOf(b.width, b.height); Bitmap.createScaledBitmap(b, maxOf(1, (b.width * s).toInt()), maxOf(1, (b.height * s).toInt()), true) })
                }.getOrNull()?.also { shelf.put(k, it) }
            }
        }
    }

    override fun release() {
        gone = true; playing = false
        main.removeCallbacks(tick)
        runCatching { p.release() }
        runCatching { src.close() }
        shelf.evictAll()
        reader?.let { r -> Thread { runCatching { r.release() } }.start() }; reader = null
    }
}

/** Where each film was left, so that it goes on from there. Forgotten once it has been seen to the end. */
object Resume {
    private fun prefs(c: Context) = c.getSharedPreferences("films", Context.MODE_PRIVATE)
    fun at(c: Context, key: String): Long = prefs(c).getLong(key, 0L)
    fun keep(c: Context, key: String, at: Long, length: Long) {
        val e = prefs(c).edit()
        if (at < 3_000 || length in 1..at + 3_000) e.remove(key) else e.putLong(key, at)
        // Only the newest ones: a small list, not a history.
        val all = prefs(c).all
        val times = c.getSharedPreferences("films.at", Context.MODE_PRIVATE)
        val t = times.edit().putLong(key, System.currentTimeMillis())
        if (all.size > 200) all.keys.filter { it != key }.sortedBy { times.getLong(it, 0) }.take(all.size - 200).forEach { e.remove(it); t.remove(it) }
        t.apply()
        e.apply()
    }
}

val SPEEDS_FILM = listOf(0.5f, 1f, 1.25f, 1.5f, 2f)
fun speedWord(x: Float) = when (x) { 0.5f -> "0.5×"; 1.25f -> "1.25×"; 1.5f -> "1.5×"; 2f -> "2×"; else -> "1×" }

/** True while a screen reader explores the screen by touch: then nothing goes away by itself. */
@Composable
fun rememberReader(): Boolean {
    val c = LocalContext.current
    val m = remember { c.getSystemService(AccessibilityManager::class.java) }
    var on by remember { mutableStateOf(m?.isTouchExplorationEnabled == true) }
    DisposableEffect(m) {
        val l = AccessibilityManager.TouchExplorationStateChangeListener { on = it }
        m?.addTouchExplorationStateChangeListener(l)
        onDispose { m?.removeTouchExplorationStateChangeListener(l) }
    }
    return on
}

/**
 * The film. [front]: it is the one being looked at (only then it plays, holds the sound and answers the keys of headphones).
 * [chrome]: our own controls; without them it just plays, as in a status. [keep]: the name under which the place is
 * remembered, so it goes on where it was left. [window]: may go on in a small window when the person leaves the app.
 */
@Composable
fun VideoStage(
    pb: Playback, front: Boolean, frame: Frame? = null, chrome: Boolean = true, keep: String? = null, window: Boolean = true,
    title: String = "Video", onStart: () -> Unit = {}, autoplay: Boolean = true, sound: Boolean = false, art: ImageBitmap? = null, wave: String = "",
) {
    val c = LocalContext.current
    val still = Ui.still
    val scope = rememberCoroutineScope()
    val reader = rememberReader()
    var shown by remember { mutableStateOf(true) }
    var touched by remember { mutableLongStateOf(0L) }
    var full by rememberSaveable { mutableStateOf(false) }
    var hold by remember { mutableStateOf(false) }
    var heldSpeed by remember { mutableFloatStateOf(1f) }
    var hint by remember { mutableStateOf<Hint?>(null) }
    var resumed by remember { mutableStateOf<Long?>(null) }
    var started by remember { mutableStateOf(false) }
    var level by remember { mutableStateOf<Level?>(null) }
    var speeds by remember { mutableStateOf(false) }
    val pip = rememberPip(pb, window && front)
    val start by rememberUpdatedState(onStart)

    // Plays only when it is in front; goes on where it was left.
    LaunchedEffect(front, pb.ready) {
        if (!front) { if (pb.playing) pb.pause(); return@LaunchedEffect }
        if (!pb.ready || started) return@LaunchedEffect
        started = true
        val from = keep?.let { Resume.at(c, it) } ?: 0L
        if (from > 3_000 && from < pb.length - 3_000) { pb.seek(from); resumed = from }
        if (autoplay) pb.play()
    }
    LaunchedEffect(pb.playing) { if (pb.playing) start() }
    fun note() { if (keep != null && pb.ready) Resume.keep(c, keep, if (pb.ended) pb.length else pb.at, pb.length) }
    LaunchedEffect(pb.playing, pb.ended) { if (!pb.playing) note() }
    DisposableEffect(Unit) { onDispose { note() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { pb.hushed = false; if (pb.playing) pb.pause() } // not on pause: the small window keeps playing
    if (pb.playing) KeepScreenOn()
    MediaHooks(pb, front && pb.ready, title)
    FullScreen(full && front, pb.aspect)
    BackHandler(full) { full = false }
    LaunchedEffect(full, pip) { frame?.immersed = full || pip }

    // The controls go away by themselves while it plays, never while a screen reader is on.
    val bare = !shown && pb.playing && !reader
    LaunchedEffect(shown, pb.playing, touched, reader, speeds) {
        if (!shown || !pb.playing || reader || speeds) return@LaunchedEffect
        val t0 = withFrameMillis { it }
        while (withFrameMillis { it } - t0 < 2_800) Unit
        shown = false
    }
    LaunchedEffect(resumed) { if (resumed != null) { val t0 = withFrameMillis { it }; while (withFrameMillis { it } - t0 < 5_000) Unit; resumed = null } }
    LaunchedEffect(hint) { val h = hint ?: return@LaunchedEffect; val t0 = withFrameMillis { it }; while (withFrameMillis { it } - t0 < 800) Unit; if (hint === h) hint = null }
    LaunchedEffect(level) { val l = level ?: return@LaunchedEffect; if (l.held) return@LaunchedEffect; val t0 = withFrameMillis { it }; while (withFrameMillis { it } - t0 < 700) Unit; if (level === l) level = null }
    LaunchedEffect(frame?.bars) { if (frame != null && chrome) shown = frame.bars }
    fun poke() { touched++; shown = true; frame?.bars = true }
    fun jump(by: Int) {
        val h = hint
        val n = if (h != null && h.way == by) h.seconds + 10 else 10
        pb.skip(by * 10_000L)
        hint = Hint(by, n)
    }
    val keys: (KeyEvent) -> Boolean = keys@{ e ->
        if (e.type != KeyEventType.KeyDown) return@keys false
        when (e.key) {
            Key.Spacebar, Key.K, Key.MediaPlayPause -> { pb.toggle(); poke(); true }
            Key.MediaPlay -> { pb.play(); true }
            Key.MediaPause -> { pb.pause(); true }
            Key.DirectionLeft, Key.J, Key.MediaRewind -> { jump(-1); true }
            Key.DirectionRight, Key.L, Key.MediaFastForward -> { jump(1); true }
            Key.M -> { pb.mute(!pb.muted); poke(); true }
            Key.F -> { full = !full; true }
            else -> false
        }
    }
    DisposableEffect(frame, front) { if (front) frame?.keys = keys; onDispose { frame?.let { if (it.keys === keys) it.keys = null } } }

    BoxWithConstraints(
        Modifier.fillMaxSize()
            .pointerInput(chrome) {
                detectTapGestures(
                    onTap = { if (chrome) { if (shown) shown = false else poke() } else frame?.tap() },
                    onDoubleTap = { o -> if (!chrome) return@detectTapGestures; val w = size.width; when { o.x < w / 3f -> jump(-1); o.x > w * 2 / 3f -> jump(1); else -> { pb.toggle(); poke() } } },
                    onLongPress = { if (chrome && pb.playing) { heldSpeed = pb.speed; pb.speed(2f); hold = true } },
                    onPress = { tryAwaitRelease(); if (hold) { pb.speed(heldSpeed); hold = false } },
                )
            }
            .pointerInput(chrome, full) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val w = size.width.toFloat(); val h = size.height.toFloat()
                    val side = if (!chrome) 0 else if (down.position.x < w * 0.24f) -1 else if (down.position.x > w * 0.76f) 1 else 0
                    val speed = VelocityTracker()
                    var mode = 0; var slop = Offset.Zero
                    var from = 0f
                    do {
                        val ev = awaitPointerEvent()
                        val d = ev.calculatePan()
                        ev.changes.firstOrNull { it.pressed }?.let { speed.addPosition(it.uptimeMillis, it.position) }
                        if (mode == 0) {
                            slop += d
                            if (slop.getDistance() > viewConfiguration.touchSlop) mode = when {
                                abs(slop.y) <= abs(slop.x) -> 3
                                side < 0 || side == 0 && full && down.position.x < w / 2 -> { from = Sides.brightness(c); 1 }
                                side > 0 || full -> { from = Sides.volume(c); 2 }
                                frame != null -> 4
                                else -> 3
                            }
                        }
                        when (mode) {
                            1, 2 -> {
                                from = (from - d.y / (h * 0.7f)).coerceIn(0f, 1f)
                                if (mode == 1) Sides.brightness(c, from) else Sides.volume(c, from)
                                level = Level(mode == 1, from, true)
                                ev.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                            4 -> { frame?.drag(d); ev.changes.forEach { if (it.positionChanged()) it.consume() } }
                        }
                    } while (ev.changes.any { it.pressed })
                    when (mode) {
                        1, 2 -> level = level?.copy(held = false)
                        4 -> { val v = runCatching { speed.calculateVelocity() }.getOrDefault(androidx.compose.ui.unit.Velocity.Zero); frame?.let { f -> scope.launch { f.letGo(v, still) } } }
                    }
                }
            }
            .semantics {
                contentDescription = title
                stateDescription = if (pb.failed) CANNOT_PLAY else if (pb.playing) "Playing" else if (pb.ended) "Ended" else "Paused"
                if (chrome) customActions = listOf(
                    CustomAccessibilityAction(if (pb.playing) "Pause" else "Play") { pb.toggle(); true },
                    CustomAccessibilityAction("Back 10 seconds") { jump(-1); true },
                    CustomAccessibilityAction("Forward 10 seconds") { jump(1); true },
                )
            },
        Alignment.Center,
    ) {
        val wide = maxWidth > maxHeight
        if (sound) Record(art, title, pb, wave, minOf(248.dp, maxHeight * (if (wide) 0.36f else 0.38f)), wide, Modifier.align(Alignment.TopCenter).padding(top = if (wide) 64.dp else 112.dp).clearAndSetSemantics { }) else AndroidView({ x -> TextureView(x).apply { surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(s: android.graphics.SurfaceTexture, x: Int, y: Int) { pb.surface(Surface(s)) }
            override fun onSurfaceTextureSizeChanged(s: android.graphics.SurfaceTexture, x: Int, y: Int) = Unit
            override fun onSurfaceTextureDestroyed(s: android.graphics.SurfaceTexture): Boolean { pb.surface(null); return true }
            override fun onSurfaceTextureUpdated(s: android.graphics.SurfaceTexture) = Unit
        } } }, Modifier.aspectRatio(pb.aspect.coerceIn(0.2f, 5f), matchHeightConstraintsFirst = wide && pb.aspect < maxWidth / maxHeight).clearAndSetSemantics { })

        when {
            pb.failed -> Trouble(CANNOT_PLAY)
            !pb.ready -> Spinner(44.dp, Color.White)
        }
        if (!chrome || pip) return@BoxWithConstraints

        // The few things that come and go.
        hint?.let { h -> SkipHint(h, Modifier.align(if (h.way < 0) Alignment.CenterStart else Alignment.CenterEnd)) }
        level?.let { l -> LevelThread(l, Modifier.align(if (l.light) Alignment.CenterStart else Alignment.CenterEnd)) }
        if (hold) Say("2× while you hold", Type.captionBold, Modifier.align(Alignment.TopCenter).padding(top = 96.dp).clip(Shape.full).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 14.dp, vertical = 6.dp), Color.White)

        val visible = (shown || !pb.playing || reader || sound) && pb.ready && !pb.failed && !hold // a sound has nothing else to look at
        AnimatedVisibility(visible, Modifier.fillMaxSize(), enter = fadeIn(tween(if (still) 0 else 160)), exit = fadeOut(tween(if (still) 0 else 220))) {
            Box(Modifier.fillMaxSize()) {
                if (!sound) Knob(pb, Modifier.align(Alignment.Center)) { pb.toggle(); poke() }
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f))))
                        .padding(start = 12.dp, end = 12.dp, top = 28.dp, bottom = if (full || frame == null) 24.dp else with(androidx.compose.ui.platform.LocalDensity.current) { frame.below.toDp() } + 4.dp), // above what the light box shows below the picture
                ) {
                    resumed?.let { r ->
                        Row(Modifier.padding(start = 4.dp, bottom = 6.dp).clip(Shape.full).background(Color.Black.copy(alpha = 0.5f)).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Say("Going on from ${length(r)}", Type.caption, color = Color.White)
                            Say("Start over", Type.captionBold, Modifier.clip(Shape.full).clickable(role = Role.Button) { pb.seek(0); resumed = null; poke() }.padding(horizontal = 14.dp, vertical = 10.dp), Color.White)
                        }
                    }
                    Weft(pb, Ui.dye.solid) { poke() }
                    if (speeds) Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                        SPEEDS_FILM.forEach { x -> Pick(speedWord(x), pb.speed == x) { pb.speed(x); speeds = false; poke() } }
                    } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Pick(speedWord(pb.speed), false, "Speed") { speeds = true; poke() }
                        Box(Modifier.weight(1f))
                        if (sound) { Knob(pb, Modifier, 64.dp) { pb.toggle(); poke() }; Box(Modifier.weight(1f)) }
                        PlayGlyph(Drawn.LOOP, if (pb.loop) "Play once" else "Play again and again", pb.loop) { pb.loop(!pb.loop); poke() }
                        IconBtn(if (pb.muted) R.drawable.ic_volume_off else R.drawable.ic_volume_up, if (pb.muted) "Sound on" else "Sound off", tint = Color.White) { pb.mute(!pb.muted); poke() }
                        if (frame != null && !sound) PlayGlyph(if (full) Drawn.SMALL else Drawn.FULL, if (full) "Leave full screen" else "Full screen", false) { full = !full; poke() }
                    }
                }
            }
        }
        if (bare) Box(Modifier.fillMaxSize().clearAndSetSemantics { })
    }
}

const val CANNOT_PLAY = "This cannot be played on this phone."

/**
 * A sound has no picture of its own: a spool of thread that turns while it plays, with its cover in the middle if it has one, and round it the
 * whole sound as a ring of yarn. The eye of the needle goes round it once, from the top.
 */
@Composable
private fun Record(art: ImageBitmap?, title: String, pb: Playback, wave: String, side: androidx.compose.ui.unit.Dp, wide: Boolean, modifier: Modifier) {
    val still = Ui.still
    val moves = pb.playing && !still
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(moves) { if (moves) while (true) withFrameMillis { frame = it } }
    val turn = remember { object { var at = 0f; var last = 0L } }
    val loud = remember(wave) { Loud(Recorder.bars(wave).toFloatArray()) }
    val run = remember { Glide() }
    val paths = remember { Strands() }
    val dye = Ui.dye.solid
    Column(modifier.padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (wide) 10.dp else 20.dp)) {
        Box(Modifier.size(side), Alignment.Center) {
            if (art != null) Image(art, null, Modifier.size(side - 72.dp).clip(Shape.full), contentScale = ContentScale.Crop)
            Canvas(Modifier.fillMaxSize()) {
                val t = if (moves) frame else 0L
                if (moves) { turn.at = (turn.at + (t - turn.last).coerceIn(0, 100) * 0.012f * pb.speed) % 360f; turn.last = t }
                val c = center; val ring = size.minDimension / 2 - 13.dp.toPx(); val r = ring - 17.dp.toPx()
                if (art == null) {
                    // The spool: rings of thread wound round, turning slowly.
                    for (k in 0 until 12) {
                        val rr = r * (0.38f + 0.054f * k)
                        drawArc(androidx.compose.ui.graphics.lerp(dye, Color.White, 0.08f + 0.04f * (k % 3)), turn.at + k * 23f, 300f, false, Offset(c.x - rr, c.y - rr), androidx.compose.ui.geometry.Size(rr * 2, rr * 2), style = Stroke(minOf(3.dp.toPx(), r * 0.042f), cap = StrokeCap.Round))
                    }
                    drawCircle(Color.Black.copy(alpha = 0.5f), r * 0.28f, c)
                    knot(c, Color.White, dye, 7.dp.toPx(), ring = 2.dp.toPx())
                }
                val at = if (moves) run.go(t, pb.at, pb.speed) else { run.rest(pb.at); pb.at.toFloat() }
                yarnRing(paths, loud, ring, if (pb.length > 0) (at / pb.length).coerceIn(0f, 1f) else 0f, moves, t, androidx.compose.ui.graphics.lerp(dye, Color.White, 0.45f), Color(0xFF101010))
            }
        }
        Say(title, if (wide) Type.titleSmall else Type.title, color = Color.White, lines = if (wide) 1 else 2, align = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

private class Hint(val way: Int, val seconds: Int)
private data class Level(val light: Boolean, val share: Float, val held: Boolean)

/** Play and pause: a ring of thread around the sign, quiet on the picture. */
@Composable
private fun Knob(pb: Playback, modifier: Modifier, side: androidx.compose.ui.unit.Dp = 76.dp, onClick: () -> Unit) {
    val label = if (pb.playing) "Pause" else if (pb.ended) "Play again" else "Play"
    Box(modifier.size(side).clip(Shape.full).background(Color.Black.copy(alpha = 0.42f)).border(1.5.dp, Color.White.copy(alpha = 0.5f), Shape.full).clickable(onClickLabel = label, role = Role.Button, onClick = onClick), Alignment.Center) {
        Glyph(if (pb.playing) R.drawable.ic_pause else if (pb.ended) R.drawable.ic_replay else R.drawable.ic_play_arrow, size = 36.dp, tint = Color.White, label = label)
    }
}

@Composable
private fun Pick(text: String, on: Boolean, label: String? = null, onClick: () -> Unit) =
    Text(text, Modifier.clip(Shape.full).background(if (on) Color.White else Color.Transparent).clickable(onClickLabel = label ?: "Speed $text", role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 13.dp), color = if (on) Color.Black else Color.White, style = Type.captionBold)

/** "10 s" on the side that was tapped twice, on a small arc of thread; more taps add up. */
@Composable
private fun SkipHint(h: Hint, modifier: Modifier) = Column(modifier.padding(horizontal = 36.dp).semantics { liveRegion = LiveRegionMode.Polite }, horizontalAlignment = Alignment.CenterHorizontally) {
    Canvas(Modifier.size(56.dp, 20.dp)) {
        val p = Path().apply { moveTo(0f, size.height); quadraticTo(size.width / 2, -size.height * 0.6f, size.width, size.height) }
        drawPath(p, Color.White, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        knot(if (h.way < 0) Offset(0f, size.height) else Offset(size.width, size.height), Color.White, Color.Transparent, 3.5.dp.toPx(), ring = 0f)
    }
    Say((if (h.way < 0) "Back " else "Forward ") + "${h.seconds} s", Type.captionBold, color = Color.White)
}

/** Brightness or sound, while a finger slides along the side: a thread filling from below. */
@Composable
private fun LevelThread(l: Level, modifier: Modifier) = Column(modifier.padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Canvas(Modifier.size(14.dp, 140.dp)) {
        val x = size.width / 2; val top = 0f; val low = size.height; val y = low - (low - top) * l.share
        drawLine(Color.White.copy(alpha = 0.35f), Offset(x, top), Offset(x, low), 2.dp.toPx(), StrokeCap.Round, future())
        cord(Path().apply { moveTo(x, low); lineTo(x, y) }, Color.White, 4.dp.toPx(), shadow = false)
        knot(Offset(x, y), Color.White, Color.Transparent, 5.dp.toPx(), ring = 0f)
    }
    Say((if (l.light) "Light " else "Sound ") + "${(l.share * 100).roundToInt()} %", Type.captionBold, color = Color.White)
}

/** The time of the film on a woven thread; dragging the knot shows the scene there. */
@Composable
private fun Weft(pb: Playback, dye: Color, onTouch: () -> Unit) {
    val scope = rememberCoroutineScope()
    var drag by remember { mutableStateOf<Float?>(null) }
    var still by remember { mutableStateOf<ImageBitmap?>(null) }
    val share = { drag ?: if (pb.length > 0) (pb.at.toFloat() / pb.length).coerceIn(0f, 1f) else 0f }
    val second by remember { derivedStateOf { pb.at / 1000 } }
    val cut by remember { derivedStateOf { drag?.let { (it * 90).toInt() } } }
    LaunchedEffect(cut) { val d = drag ?: return@LaunchedEffect; still = pb.frame((d * pb.length).toLong(), 200)?.asImageBitmap() }
    val touch by rememberUpdatedState(onTouch)
    Column {
        BoxWithConstraints(Modifier.fillMaxWidth().height(if (drag != null) 150.dp else 0.dp)) {
            val d = drag
            if (d != null) {
                val w = 120.dp
                Column(Modifier.offset { IntOffset(((maxWidth - w).toPx() * d).roundToInt(), 0) }.width(w), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(w, 120.dp).clip(Shape.s).background(Color.Black.copy(alpha = 0.6f)).border(1.5.dp, Color.White.copy(alpha = 0.7f), Shape.s), Alignment.Center) {
                        still?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    }
                    Say(length((d * pb.length).toLong()), Type.captionBold, Modifier.padding(top = 4.dp), Color.White)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Say(length(second * 1000), Type.meta, color = Color.White)
            Canvas(
                Modifier.weight(1f).height(44.dp)
                    .pointerInput(Unit) { detectTapGestures { o -> pb.seek(((o.x / size.width).coerceIn(0f, 1f) * pb.length).toLong()); touch() } }
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragStart = { o -> drag = (o.x / size.width).coerceIn(0f, 1f); touch() },
                            onDragEnd = { drag?.let { pb.seek((it * pb.length).toLong()) }; drag = null; still = null; touch() },
                            onDragCancel = { drag = null; still = null },
                        ) { ch, _ -> ch.consume(); drag = (ch.position.x / size.width).coerceIn(0f, 1f); touch() }
                    }
                    .semantics {
                        contentDescription = "Position"
                        stateDescription = "${length(pb.at)} of ${length(pb.length)}"
                        progressBarRangeInfo = ProgressBarRangeInfo(share(), 0f..1f)
                        setProgress("Move the play position") { v -> pb.seek((v.coerceIn(0f, 1f) * pb.length).toLong()); true }
                    },
            ) { weave(share(), dye, drag != null) }
            Say(length(pb.length), Type.meta, color = Color.White)
        }
    }
}

/** The thread of a film: played part a dyed cord, the rest the dashed future, the present a knot. */
internal fun DrawScope.weave(share: Float, dye: Color, held: Boolean) {
    val y = size.height / 2; val x = size.width * share
    drawLine(Color.White.copy(alpha = 0.45f), Offset(x, y), Offset(size.width, y), 1.6.dp.toPx(), StrokeCap.Round, future())
    if (x > 1f) cord(Path().apply { moveTo(0f, y); lineTo(x, y) }, lerpWhite(dye), 4.dp.toPx(), shadow = false)
    knot(Offset(x, y), Color.White, dye, (if (held) 8 else 6).dp.toPx(), ring = 2.dp.toPx())
}

/** Dyes drawn on a film must stand out from dark scenes: a little lighter than the day dye. */
private fun lerpWhite(c: Color) = androidx.compose.ui.graphics.lerp(c, Color.White, 0.18f)

enum class Drawn { LOOP, FULL, SMALL }

/** The few signs the icon set lacks, drawn as thread: a loop, the corners of the screen going out and coming in. */
@Composable
fun PlayGlyph(kind: Drawn, label: String, on: Boolean, tint: Color = Color.White, onClick: () -> Unit) =
    Box(Modifier.size(48.dp).clip(Shape.full).background(if (on) tint.copy(alpha = 0.2f) else Color.Transparent).clickable(onClickLabel = label, role = Role.Button, onClick = onClick).semantics { contentDescription = label; if (kind == Drawn.LOOP) stateDescription = if (on) "On" else "Off" }, Alignment.Center) {
        Canvas(Modifier.size(22.dp)) {
            val w = 2.dp.toPx(); val s = size.width; val k = s * 0.3f
            when (kind) {
                Drawn.LOOP -> {
                    // A thread that goes round and comes back through itself: a figure of eight.
                    val p = Path(); val n = 48
                    for (i in 0..n) { val t = 2 * Math.PI * i / n; val d = 1 + Math.sin(t) * Math.sin(t); val x = s / 2 + (s * 0.46f * Math.cos(t) / d).toFloat(); val y = s / 2 + (s * 0.46f * Math.sin(t) * Math.cos(t) / d).toFloat(); if (i == 0) p.moveTo(x, y) else p.lineTo(x, y) }
                    drawPath(p, tint, style = Stroke(w, cap = StrokeCap.Round))
                    knot(Offset(s / 2, s / 2), tint, Color.Transparent, w * 1.2f, ring = 0f)
                }
                Drawn.FULL, Drawn.SMALL -> {
                    val out = kind == Drawn.FULL
                    for ((cx, cy) in listOf(0f to 0f, s to 0f, 0f to s, s to s)) {
                        val dx = if (cx == 0f) 1f else -1f; val dy = if (cy == 0f) 1f else -1f
                        val a = if (out) Offset(cx, cy) else Offset(cx + dx * k, cy + dy * k)
                        drawLine(tint, a, Offset(a.x + (if (out) dx else -dx) * k, a.y), w, StrokeCap.Round)
                        drawLine(tint, a, Offset(a.x, a.y + (if (out) dy else -dy) * k), w, StrokeCap.Round)
                    }
                }
            }
        }
    }

/** Brightness of this window and the phone's media sound, as shares. */
object Sides {
    fun brightness(c: Context): Float {
        val w = (c.host())?.window ?: return 0.5f
        val v = w.attributes.screenBrightness
        return if (v >= 0f) v else runCatching { android.provider.Settings.System.getInt(c.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f }.getOrDefault(0.5f)
    }
    fun brightness(c: Context, share: Float) { val w = c.host()?.window ?: return; w.attributes = w.attributes.apply { screenBrightness = share.coerceIn(0.02f, 1f) } }
    fun volume(c: Context): Float { val m = c.getSystemService(AudioManager::class.java) ?: return 0.5f; return m.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / m.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    fun volume(c: Context, share: Float) { val m = c.getSystemService(AudioManager::class.java) ?: return; runCatching { m.setStreamVolume(AudioManager.STREAM_MUSIC, (share * m.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).roundToInt(), 0) } }
    /** Back to the phone's own brightness when the film is left. */
    fun reset(c: Context) { val w = c.host()?.window ?: return; w.attributes = w.attributes.apply { screenBrightness = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE } }
}

private fun Context.host(): android.app.Activity? { var x: Context? = this; while (x is android.content.ContextWrapper) { if (x is android.app.Activity) return x; x = x.baseContext }; return null }

/** The whole screen for the film, turned the way the film is, and back when it is left. */
@Composable
internal fun FullScreen(on: Boolean, aspect: Float) {
    val c = LocalContext.current
    DisposableEffect(on, aspect > 1f) {
        val a = c.host()
        if (!on || a == null) return@DisposableEffect onDispose { }
        val bars = androidx.core.view.WindowCompat.getInsetsController(a.window, a.window.decorView)
        bars.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        val was = a.requestedOrientation
        a.requestedOrientation = if (aspect > 1f) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        onDispose { bars.show(androidx.core.view.WindowInsetsCompat.Type.systemBars()); a.requestedOrientation = was }
    }
    DisposableEffect(Unit) { onDispose { Sides.reset(c) } }
}

/**
 * The film holds the sound while it plays and gives it back when it stops; a call or another player pauses it. Headphone
 * buttons, a car and the media keys reach it; unplugged headphones pause it.
 */
@Composable
private fun MediaHooks(pb: Playback, on: Boolean, title: String) {
    val c = LocalContext.current
    val hooks = remember(on) { if (on) Hooks(c, pb, title) else null }
    DisposableEffect(hooks) { onDispose { hooks?.close() } }
    LaunchedEffect(hooks, pb.playing, pb.at / 1000, pb.speed) { hooks?.state() }
}

private class Hooks(private val c: Context, private val pb: Playback, title: String) {
    private val sound = c.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
        .setWillPauseWhenDucked(false)
        .setOnAudioFocusChangeListener { when (it) {
            AudioManager.AUDIOFOCUS_LOSS -> { pb.hushed = false; pb.pause() }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> { pb.hushed = pb.playing; pb.pause() }
            AudioManager.AUDIOFOCUS_GAIN -> { if (pb.hushed) pb.play(); pb.hushed = false }
        } }.build()
    private var holding = false
    private val session = runCatching { MediaSession(c, "film").apply {
        setCallback(object : MediaSession.Callback() {
            override fun onPlay() = pb.play()
            override fun onPause() { pb.hushed = false; pb.pause() }
            override fun onStop() { pb.hushed = false; pb.pause() }
            override fun onSeekTo(pos: Long) = pb.seek(pos)
            override fun onFastForward() = pb.skip(10_000)
            override fun onRewind() = pb.skip(-10_000)
            override fun onSkipToNext() = pb.skip(10_000)
            override fun onSkipToPrevious() = pb.skip(-10_000)
        })
        setMetadata(android.media.MediaMetadata.Builder().putString(android.media.MediaMetadata.METADATA_KEY_TITLE, title).build())
        isActive = true
    } }.getOrNull()
    private val noisy = object : BroadcastReceiver() { override fun onReceive(x: Context, i: Intent) { if (i.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) { pb.hushed = false; pb.pause() } } }
    init { runCatching { androidx.core.content.ContextCompat.registerReceiver(c, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED) } }

    fun state() {
        if (pb.playing && !holding) { holding = sound?.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED }
        if (!pb.playing && holding && !pb.hushed) { sound?.abandonAudioFocusRequest(focus); holding = false }
        session?.setPlaybackState(PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND or PlaybackState.ACTION_STOP)
            .setState(if (pb.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, pb.at, if (pb.playing) pb.speed else 0f).build())
    }

    fun close() {
        runCatching { c.unregisterReceiver(noisy) }
        session?.let { runCatching { it.isActive = false; it.release() } }
        if (holding) sound?.abandonAudioFocusRequest(focus)
        holding = false
    }
}

/**
 * Leaving the app while a film plays takes it along in a small window (Android 8 and later; by itself from Android 12).
 * Returns true while it is in that window: then nothing but the film is drawn.
 */
@Composable
internal fun rememberPip(pb: Playback, allowed: Boolean): Boolean {
    val host = LocalHost.current ?: return false
    var small by remember { mutableStateOf(host.isInPictureInPictureMode) }
    DisposableEffect(host) {
        val l = androidx.core.util.Consumer<androidx.core.app.PictureInPictureModeChangedInfo> { small = it.isInPictureInPictureMode }
        host.addOnPictureInPictureModeChangedListener(l)
        onDispose { host.removeOnPictureInPictureModeChangedListener(l) }
    }
    val can = remember { host.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE) }
    fun params(auto: Boolean): android.app.PictureInPictureParams {
        val r = (pb.aspect.coerceIn(1f / 2.39f, 2.39f) * 1000).roundToInt()
        val b = android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(r, 1000))
        if (Build.VERSION.SDK_INT >= 31) b.setAutoEnterEnabled(auto).setSeamlessResizeEnabled(true)
        return b.build()
    }
    val on = can && allowed && pb.playing
    LaunchedEffect(on, pb.aspect) { if (can) runCatching { host.setPictureInPictureParams(params(on)) } }
    DisposableEffect(on) {
        if (on && Build.VERSION.SDK_INT < 31) host.taken = { runCatching { host.enterPictureInPictureMode(params(false)) } }
        onDispose { if (on) { host.taken = null; if (Build.VERSION.SDK_INT >= 31) runCatching { host.setPictureInPictureParams(params(false)) } } }
    }
    return small
}
