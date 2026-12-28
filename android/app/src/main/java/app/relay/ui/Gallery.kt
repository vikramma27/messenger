package app.relay.ui

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as GeometrySize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.core.content.ContextCompat
import app.relay.R
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

// ---- choosing from the pictures of this phone, in the app itself

/** How much of the phone's pictures Android lets this app see. */
internal enum class PhotoSight { NONE, SOME, ALL }

/** The choice between the app's own windows and Android's, for photos and for the address book. Kept on this phone. */
internal object Ways {
    const val PHOTOS = "photos"
    const val PEOPLE = "people"
    private fun prefs(c: Context) = c.getSharedPreferences("windows", Context.MODE_PRIVATE)
    /** Somebody said no, to us or to Android: from then on Android's window opens at once, and nobody is asked again. */
    fun refused(c: Context, what: String) = prefs(c).getBoolean(what, false)
    fun refuse(c: Context, what: String, no: Boolean) = prefs(c).edit().putBoolean(what, no).apply()

    val photoRights: Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
    fun sight(c: Context): PhotoSight {
        fun has(p: String) = ContextCompat.checkSelfPermission(c, p) == android.content.pm.PackageManager.PERMISSION_GRANTED
        return when {
            Build.VERSION.SDK_INT < 33 -> if (has(Manifest.permission.READ_EXTERNAL_STORAGE)) PhotoSight.ALL else PhotoSight.NONE
            has(Manifest.permission.READ_MEDIA_IMAGES) || has(Manifest.permission.READ_MEDIA_VIDEO) -> PhotoSight.ALL
            Build.VERSION.SDK_INT >= 34 && has(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> PhotoSight.SOME
            else -> PhotoSight.NONE
        }
    }
}

/** One picture or film of the phone: only what the grid needs, so that a hundred thousand of them are a few megabytes. */
@Immutable
internal class Shot(val id: Long, val film: Boolean, val millis: Long, val at: Long, val album: Long) {
    val uri: Uri get() = ContentUris.withAppendedId(if (film) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
}
@Immutable internal class Album(val id: Long, val name: String, val count: Int, val cover: Shot)
/** Everything there is, the newest first. Not [whole]: only the first ones, while the rest is still being read. */
@Immutable
internal class Shots(val all: List<Shot>, private val names: Map<Long, String>, val whole: Boolean = true) {
    /** The folders of the phone, the one with the newest picture first. */
    val albums: List<Album> by lazy(LazyThreadSafetyMode.PUBLICATION) { all.groupBy { it.album }.map { (id, l) -> Album(id, names[id].orEmpty().ifEmpty { "Other" }, l.size, l.first()) } }
}

internal object PhonePictures {
    private val FILES: Uri get() = MediaStore.Files.getContentUri("external")
    private const val SOON = 4_000

    /** What is there now, and again each time something changes: a picture taken a moment ago appears by itself. [quick]: at the very first the newest ones come before the rest. */
    fun watch(c: Context, films: Boolean, quick: Boolean): Flow<Shots> { var soon = quick; return callbackFlow {
        val eye = object : ContentObserver(Handler(Looper.getMainLooper())) { override fun onChange(self: Boolean) { trySend(Unit) } }
        c.contentResolver.registerContentObserver(FILES, true, eye)
        c.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, eye)
        if (films) c.contentResolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, eye)
        awaitClose { c.contentResolver.unregisterContentObserver(eye) }
    }.onStart { emit(Unit) }.conflate().transform { read(c, films, soon) { emit(it) }; soon = false; delay(500) }.flowOn(Dispatchers.IO) } // a camera that takes ten in a second is one change

    /** [show] gets all of them; with [quick] and very many the first ones at once, and then all. */
    suspend fun read(c: Context, films: Boolean, quick: Boolean = true, show: suspend (Shots) -> Unit) {
        val names = HashMap<Long, String>(); val all = ArrayList<Shot>()
        val what = if (films) "media_type IN (1,3)" else "media_type = 1"
        try {
            c.contentResolver.query(FILES, arrayOf("_id", "media_type", "duration", "datetaken", "date_modified", "bucket_id", "bucket_display_name"), what, null, "date_modified DESC, _id DESC")?.use { q ->
                all.ensureCapacity(q.count)
                while (q.moveToNext()) {
                    val album = q.getLong(5); if (album !in names) names[album] = q.getString(6).orEmpty()
                    all += Shot(q.getLong(0), q.getInt(1) == 3, q.getLong(2), q.getLong(3).takeIf { it > 0 } ?: (q.getLong(4) * 1000), album)
                    if (quick && all.size == 300 && q.count > SOON) show(Shots(all.sortedByDescending { it.at }, HashMap(names), false))
                }
            }
        } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (_: Exception) { } // the right was taken away meanwhile, or the phone's list is being made anew: what is there is shown
        all.sortByDescending { it.at }; show(Shots(all, names))
    }
}

/** The small pictures of the grid. Made on threads of their own, at most four at once; what has left the screen is not made any more. */
internal class Thumbs(private val c: Context, side: Int) {
    private val side = side.coerceIn(192, 640)
    private val room = (Runtime.getRuntime().maxMemory() / 8).coerceIn(8L shl 20, 64L shl 20).toInt()
    private val kept = object : LruCache<Long, ImageBitmap>(room) { override fun sizeOf(key: Long, value: ImageBitmap) = value.width * value.height * 4 }
    private val hands = Executors.newFixedThreadPool(4) { r -> Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "thumb") }

    fun known(s: Shot): ImageBitmap? = kept.get(s.mark)
    suspend fun get(s: Shot): ImageBitmap? = known(s) ?: suspendCancellableCoroutine { k ->
        val stop = CancellationSignal()
        val job = try { hands.submit { if (!stop.isCanceled) k.resume(runCatching { make(s, stop) }.getOrNull()?.asImageBitmap()?.also { it.prepareToDraw(); kept.put(s.mark, it) }) } } catch (_: RejectedExecutionException) { k.resume(null); return@suspendCancellableCoroutine } // the grid has another size by now and makes them anew
        k.invokeOnCancellation { stop.cancel(); job.cancel(false) }
    }
    @Suppress("DEPRECATION")
    private fun make(s: Shot, stop: CancellationSignal): Bitmap? = if (Build.VERSION.SDK_INT >= 29) c.contentResolver.loadThumbnail(s.uri, Size(side, side), stop)
        else if (s.film) MediaStore.Video.Thumbnails.getThumbnail(c.contentResolver, s.id, MediaStore.Video.Thumbnails.MINI_KIND, null) else MediaStore.Images.Thumbnails.getThumbnail(c.contentResolver, s.id, MediaStore.Images.Thumbnails.MINI_KIND, null)
    fun close() { hands.shutdownNow(); kept.evictAll() }
}

/** Opens the way to the pictures. [front]: our own window for it is open; another sheet steps back so long. */
@Stable
class Gallery internal constructor(private val go: () -> Unit, private val there: () -> Boolean) { fun open() = go(); val front get() = there() }

/**
 * Choosing pictures, and [films] where they are wanted, up to [most] of them, in the order they were touched. The app's own gallery; whoever does not
 * let it see the photos gets Android's window. [onCamera]: a tile of its own that leads to the camera. [onNothing]: it was closed without a choice.
 */
@Composable
fun rememberGallery(most: Int = 1, films: Boolean = false, onCamera: (() -> Unit)? = null, onNothing: () -> Unit = {}, onPicked: (List<Uri>) -> Unit): Gallery {
    val c = LocalContext.current
    val lock = LocalActs.current.graph.lock
    val got by rememberUpdatedState(onPicked); val none by rememberUpdatedState(onNothing); val shoot by rememberUpdatedState(onCamera)
    var asks by rememberSaveable { mutableStateOf(false) }
    var shown by rememberSaveable { mutableStateOf(false) }
    // Gone to pick, as to the camera: a hidden chat stays open for it (see Conversation), the lock decides on the way back.
    val one = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> lock.returned(u != null); if (u != null) got(listOf(u)) else none() }
    val many = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(most.coerceAtLeast(2))) { lock.returned(it.isNotEmpty()); if (it.isNotEmpty()) got(it.take(most)) else none() }
    fun androids() {
        val r = PickVisualMediaRequest(if (films) ActivityResultContracts.PickVisualMedia.ImageAndVideo else ActivityResultContracts.PickVisualMedia.ImageOnly)
        lock.trip()
        try { if (most > 1) many.launch(r) else one.launch(r) } catch (_: android.content.ActivityNotFoundException) { lock.stayed(); none() }
    }
    val right = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        lock.returned(true) // the question belongs to this app, whatever the answer is
        if (Ways.sight(c) != PhotoSight.NONE) shown = true else { Ways.refuse(c, Ways.PHOTOS, true); androids() }
    }
    if (asks) AskSight(Bare.FRAMES, "Show your photos here?", "Then you choose in this app: with albums, in your order, and a large look when you hold one. Your photos stay on this phone; only what you send leaves it. Android asks you next.",
        "Show my photos", { asks = false; none() }, { asks = false; Ways.refuse(c, Ways.PHOTOS, true); androids() }) { asks = false; lock.trip(); right.launch(Ways.photoRights) }
    if (shown) { val hand = rememberSaveable(saver = Hand.Saver) { Hand() }; GallerySheet(hand, most, films, shoot?.let { s -> { shown = false; s() } }, { shown = false; none() }) { shown = false; got(it) } }
    return remember { Gallery({ if (Ways.refused(c, Ways.PHOTOS)) androids() else if (Ways.sight(c) == PhotoSight.NONE) asks = true else shown = true }, { asks || shown }) }
}

/**
 * What is chosen, the album, and how far down the pictures are. It is remembered with the page and not in the sheet: when Android starts the page anew,
 * a sheet opens again but has forgotten what was in it. [known]: all pictures were shown once, and from then on never only the first ones, or the place
 * and the choice far down would be gone.
 */
@Stable
internal class Hand(picked: List<Long> = emptyList(), album: Long? = null, known: Boolean = false, val grid: LazyGridState = LazyGridState()) {
    /** Pictures and films, by their [mark], in the order they were touched. */
    val picked = picked.toMutableStateList()
    var album by mutableStateOf(album)
    var known by mutableStateOf(known)

    companion object {
        val Saver = listSaver<Hand, Any>({ listOf(it.known, it.album != null, it.album ?: 0L, it.grid.firstVisibleItemIndex, it.grid.firstVisibleItemScrollOffset) + it.picked.toList() }) { l ->
            Hand(l.drop(5).map { it as Long }, (l[2] as Long).takeIf { l[1] as Boolean }, l[0] as Boolean, LazyGridState(l[3] as Int, l[4] as Int))
        }
    }
}

/** Our own words before Android's question: what for, what stays here, and the other way. */
@Composable
internal fun AskSight(sign: Bare, title: String, words: String, yes: String, onClose: () -> Unit, onOther: () -> Unit, onYes: () -> Unit) = Sheet(onClose) {
    BareSign(sign, Modifier.fillMaxWidth().height(120.dp))
    Column(Modifier.padding(horizontal = 24.dp), Arrangement.spacedBy(12.dp)) {
        Say(title, Type.headline, Modifier.semantics { heading() })
        Say(words, Type.body, color = Ui.c.text2)
        Button(yes, Modifier.padding(top = 6.dp), onClick = onYes)
        Button("Use Android's window", kind = Btn.OUTLINE, onClick = onOther)
    }
}

@Composable
private fun GallerySheet(hand: Hand, most: Int, films: Boolean, onCamera: (() -> Unit)?, onClose: () -> Unit, onPicked: (List<Uri>) -> Unit) = Sheet(onClose, own = true, flush = true) {
    GalleryOwn(hand, most, films, onCamera, onClose, onPicked)
}

@Composable
internal fun GalleryOwn(hand: Hand, most: Int, films: Boolean, onCamera: (() -> Unit)?, onClose: () -> Unit, onPicked: (List<Uri>) -> Unit) {
    val c = LocalContext.current
    val acts = LocalActs.current
    var again by remember { mutableStateOf(0) } // Android shows more, or less, than before
    val seen by produceState<Shots?>(null, films, again) { PhonePictures.watch(c, films, !hand.known).collect { value = it } }
    val some = remember(again) { Ways.sight(c) == PhotoSight.SOME }
    val more = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { acts.graph.lock.returned(true); if (Ways.sight(c) == PhotoSight.NONE) onClose() else again++ }
    val album = hand.album; val picked = hand.picked
    val moving = remember { booleanArrayOf(false) }; LaunchedEffect(Unit) { moving[0] = true } // what was chosen before a new start of the page hangs there at once
    var folders by rememberSaveable { mutableStateOf(false) }
    var look by rememberSaveable { mutableStateOf<Long?>(null) }
    val all = seen?.all.orEmpty()
    val list = remember(seen, album) { album?.let { a -> all.filter { it.album == a } } ?: all }
    LaunchedEffect(seen) { val s = seen?.takeIf { it.whole } ?: return@LaunchedEffect; hand.known = true; if (picked.isNotEmpty()) { val there = s.all.mapTo(HashSet()) { it.mark }; picked.retainAll { it in there } }; if (hand.album != null && s.albums.none { it.id == hand.album }) hand.album = null }
    val name = album?.let { a -> seen?.albums?.find { it.id == a }?.name } ?: if (films) "All photos and videos" else "All photos"
    fun give(marks: List<Long>) { val by = all.associateBy { it.mark }; marks.mapNotNull(by::get).map { it.uri }.takeIf { it.isNotEmpty() }?.let(onPicked) }
    fun touch(s: Shot) {
        if (most == 1) return give(listOf(s.mark))
        if (!picked.remove(s.mark)) { if (picked.size < most) picked += s.mark else acts.say("Up to $most at once.") }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val across = maxOf(3, (maxWidth / 132.dp).toInt())
        val side = with(LocalDensity.current) { (maxWidth / across).roundToPx() }
        val thumbs = remember(side) { Thumbs(c.applicationContext, side * 5 / 4) }
        DisposableEffect(thumbs) { onDispose { thumbs.close() } }
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(R.drawable.ic_close, "Close", onClick = onClose)
                Row(Modifier.weight(1f).heightIn(min = 48.dp).clip(Shape.s).clickable(enabled = (seen?.albums?.size ?: 0) > 0, onClickLabel = if (folders) "Show the pictures" else "Choose an album", role = Role.Button) { folders = !folders }.padding(horizontal = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    Whole(name, Type.title, Modifier.weight(1f, false).semantics { heading() })
                    val turn by animateFloatAsState(if (folders) 180f else 0f, if (Ui.still) androidx.compose.animation.core.snap() else Motion.soft(), label = "albums")
                    Glyph(R.drawable.ic_keyboard_arrow_down, Modifier.graphicsLayer { rotationZ = turn }, 22.dp, Ui.c.text2)
                }
            }
            if (some) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Say("You let the app see some photos only.", Type.bodySmall, Modifier.weight(1f), Ui.c.text2)
                Button("Choose more", kind = Btn.TONAL, small = true) { acts.graph.lock.trip(); more.launch(Ways.photoRights) }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (folders) Folders(seen?.albums.orEmpty(), all, if (films) "All photos and videos" else "All photos", thumbs) { hand.album = it; folders = false; hand.grid.requestScrollToItem(0) }
                else if (seen != null && list.isEmpty() && onCamera == null) Empty("Nothing here yet", if (some) "None of the photos you let the app see is still on this phone." else if (films) "The photos and videos of this phone appear here." else "The photos of this phone appear here.", scene = Bare.FRAMES)
                else if (seen == null && hand.known) Unit // opened again, by a new start of the page: a moment of nothing keeps the place
                else Woven(hand.grid, list, across, most, picked, thumbs, seen == null, onCamera, { look = it.mark }, { touch(it) })
            }
            if (most > 1 && picked.isNotEmpty() && !folders) {
                val beside = this@BoxWithConstraints.maxWidth >= 400.dp && (LocalLetters.current ?: LocalDensity.current.fontScale) < 1.3f
                val now = picked.toList()
                val shown = remember(seen, now) { val last = now.takeLast(HUNG).toHashSet(); all.filter { it.mark in last }.associateBy { it.mark } }
                @Composable fun count(m: Modifier) = Say("${now.size} of $most", Type.label, m, Ui.c.text2, 1)
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { ChosenThread(now, shown, thumbs, moving[0], !beside); if (!beside) count(Modifier.padding(top = 2.dp)) }
                    if (beside) count(Modifier)
                    Button("Next", small = true) { give(picked.toList()) }
                }
            }
        }
        BackHandler(folders) { folders = false }
    }
    look?.let { mark -> LargeLook(list, mark, most, picked, { look = null }, { s -> touch(s); if (most == 1) look = null }) }
}

/** Pictures and films are counted apart by the phone and may have the same number. */
internal val Shot.mark get() = if (film) -id else id

/** The pictures lie between threads: down the whole page they are drawn once, across they belong to their row and go over one thread and under the next. */
@Composable
private fun Woven(grid: LazyGridState, list: List<Shot>, across: Int, most: Int, picked: List<Long>, thumbs: Thumbs, loading: Boolean, onCamera: (() -> Unit)?, onHold: (Shot) -> Unit, onTap: (Shot) -> Unit) {
    val line = Ui.c.line; val gap = 6.dp; val first = if (onCamera != null) 1 else 0
    val top = list.firstOrNull()?.mark
    LaunchedEffect(top) { if (onCamera == null && grid.firstVisibleItemIndex <= 1 && !grid.isScrollInProgress) grid.requestScrollToItem(0) } // a new one is seen, not hidden above the edge
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(GridCells.Fixed(across), Modifier.fillMaxSize().drawBehind {
            val cell = (size.width - gap.toPx() * (across + 1)) / across
            // They end with the last picture: below it there is nothing to hold.
            val last = grid.layoutInfo.visibleItemsInfo.lastOrNull(); val end = if (last != null && last.index == grid.layoutInfo.totalItemsCount - 1) minOf(size.height, last.offset.y - grid.layoutInfo.viewportStartOffset + last.size.height + gap.toPx()) else size.height
            for (k in 1 until across) { val x = gap.toPx() * (k + 0.5f) + cell * k; drawLine(line, Offset(x, 0f), Offset(x, end), 1.6.dp.toPx()) }
        }, grid, PaddingValues(6.dp), horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(gap)) {
            if (onCamera != null) item("camera", contentType = "camera") { CameraTile(Modifier.weft(0, across, line, gap), onCamera) }
            if (loading && list.isEmpty()) items(across * 6, contentType = { "empty" }) { i -> Box(Modifier.weft(i + first, across, line, gap).aspectRatio(1f).background(Ui.c.surface2, Shape.xs)) }
            itemsIndexed(list, { _, s -> s.mark }, contentType = { _, _ -> "shot" }) { i, s -> Patch(s, i + first, across, most, picked, thumbs, line, gap, onHold, onTap) }
        }
        if (list.size > across * 24) Runner(grid, list, first)
    }
}

/** The thread below a picture, over or under the ones that run down. Only two lines, so nothing has to be kept for it. */
private fun Modifier.weft(i: Int, across: Int, line: Color, gap: androidx.compose.ui.unit.Dp) = drawBehind {
    val col = i % across; val row = i / across; val half = gap.toPx() / 2; val y = size.height + half; val clear = 3.dp.toPx()
    val from = if (col == 0) -half * 2 else if ((row + col) % 2 == 0) -half else -half + clear // at its left
    val to = if (col == across - 1) size.width + half * 2 else if ((row + col + 1) % 2 == 0) size.width + half else size.width + half - clear
    drawLine(line, Offset(from, y), Offset(to, y), 1.6.dp.toPx())
}

/** The middle of [b], filling the place, like a picture behind a mount. */
private fun DrawScope.mounted(b: ImageBitmap) {
    val n = minOf(b.width, b.height)
    drawImage(b, IntOffset((b.width - n) / 2, (b.height - n) / 2), IntSize(n, n), dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
}

@Composable
private fun Patch(s: Shot, i: Int, across: Int, most: Int, picked: List<Long>, thumbs: Thumbs, line: Color, gap: androidx.compose.ui.unit.Dp, onHold: (Shot) -> Unit, onTap: (Shot) -> Unit) {
    val pic = remember(s.mark) { mutableStateOf(thumbs.known(s)) }
    var bad by remember(s.mark) { mutableStateOf(false) }
    LaunchedEffect(s.mark, thumbs) { if (pic.value == null) { delay(40); pic.value = thumbs.get(s); bad = pic.value == null } } // what only flies past is never begun
    val n = picked.indexOf(s.mark) + 1
    val c = Ui.c; val dye = Ui.dye.solid; val haptic = haptics()
    val small = animateFloatAsState(if (n > 0) 0.84f else 1f, if (Ui.still) androidx.compose.animation.core.snap() else Motion.soft(), label = "picked")
    Box(Modifier.weft(i, across, line, gap).aspectRatio(1f)
        .combinedClickable(role = if (most > 1) Role.Checkbox else Role.Button, onLongClickLabel = "Look closer", onLongClick = { haptic.play(Tap.LONG); onHold(s) }, onClickLabel = if (n > 0) "Leave it out" else "Choose") { haptic.play(Tap.PICK); onTap(s) }
        .semantics(mergeDescendants = true) { contentDescription = (if (s.film) "Video, ${length(s.millis)}, " else "Photo, ") + day(s.at); if (most > 1) selected = n > 0; if (n > 0) stateDescription = "Number $n" }) {
        Box(Modifier.fillMaxSize().drawBehind { if (small.value < 1f) drawRoundRect(dye, cornerRadius = CornerRadius(6.dp.toPx()), style = Stroke(1.6.dp.toPx(), pathEffect = seam())) }
            .graphicsLayer { scaleX = small.value; scaleY = small.value }.clip(Shape.xs).drawBehind { val b = pic.value; if (b != null) mounted(b) else drawRect(c.surface2) })
        if (bad) Glyph(R.drawable.ic_image, Modifier.align(Alignment.Center), tint = c.text3)
        if (s.film) Say(length(s.millis), Type.meta, Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(Shape.full).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 6.dp, vertical = 1.dp), Color.White, 1)
        if (most > 1) Box(Modifier.align(Alignment.TopStart).padding(6.dp).size(26.dp * (LocalLetters.current ?: LocalDensity.current.fontScale).coerceIn(1f, 1.5f)).clip(Shape.full).background(if (n > 0) c.ink else Color.Black.copy(alpha = 0.22f)).border(2.dp, Color.White, Shape.full), Alignment.Center) { if (n > 0) Whole("$n", Type.label.copy(lineHeight = 1.1.em), Modifier.padding(horizontal = 4.dp), c.onInk, 0.4f) }
    }
}

@Composable
private fun CameraTile(modifier: Modifier, onCamera: () -> Unit) = Box(modifier.aspectRatio(1f).clip(Shape.xs).cloth(Ui.dye.cloth).clickable(role = Role.Button, onClickLabel = "Open the camera", onClick = onCamera).semantics { contentDescription = "Camera" }, Alignment.Center) {
    Glyph(R.drawable.ic_photo_camera, size = 32.dp, tint = Ui.dye.onCloth)
}

/** Ten thousand pictures are a long way: a knot at the edge is drawn along the whole of them and says the month it stands at. */
@Composable
private fun BoxScope.Runner(grid: LazyGridState, list: List<Shot>, first: Int) {
    val scope = rememberCoroutineScope(); val now by rememberUpdatedState(list)
    var held by remember { mutableStateOf(false) }; var near by remember { mutableStateOf(false) }
    LaunchedEffect(grid.isScrollInProgress, held) { if (grid.isScrollInProgress || held) near = true else { delay(1_400); near = false } }
    val share by remember(grid) { derivedStateOf { val seen = grid.layoutInfo.visibleItemsInfo.size; (grid.firstVisibleItemIndex.toFloat() / (grid.layoutInfo.totalItemsCount - seen).coerceAtLeast(1)).coerceIn(0f, 1f) } }
    val seen = animateFloatAsState(if (near) 1f else 0f, androidx.compose.animation.core.tween(if (Ui.still) 0 else 200), label = "runner")
    val there by remember { derivedStateOf { near || seen.value > 0f } } // until it has faded: gone at once, nobody saw it fade
    val c = Ui.c; val dye = Ui.dye.solid
    fun go(to: Float) { val n = grid.layoutInfo.totalItemsCount; if (n > 0) scope.launch { grid.scrollToItem((to.coerceIn(0f, 1f) * (n - 1)).roundToInt()) } }
    BoxWithConstraints(Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 12.dp)) {
        val way = constraints.maxHeight - with(LocalDensity.current) { 56.dp.toPx() }
        if (there) Row(Modifier.align(Alignment.TopEnd).offset { IntOffset(0, (share * way).roundToInt()) }.graphicsLayer { alpha = seen.value }, verticalAlignment = Alignment.CenterVertically) {
            if (held) { val at = now.getOrNull((grid.firstVisibleItemIndex - first).coerceAtLeast(0))?.at; if (at != null) Say(worded(at, "MMMMyyyy"), Type.label, Modifier.background(c.text, Shape.s).padding(horizontal = 12.dp, vertical = 8.dp), c.bg, 1) }
            Box(Modifier.size(44.dp, 56.dp).pointerInput(Unit) {
                var at = 0f
                detectVerticalDragGestures(onDragStart = { at = share * way; held = true }, onDragEnd = { held = false }, onDragCancel = { held = false }) { e, dy -> e.consume(); at += dy; go(at / way.coerceAtLeast(1f)) }
            }.semantics {
                contentDescription = "Through all pictures"; progressBarRangeInfo = ProgressBarRangeInfo(share, 0f..1f)
                setProgress("Go to") { v -> go(v); true }
            }.drawBehind { val x = size.width - 16.dp.toPx(); thread(Offset(x, 0f), Offset(x, size.height), c.lineStrong, 2.dp.toPx()); knot(Offset(x, size.height / 2), dye, c.bg, 9.dp.toPx()) })
        }
    }
}

/** The albums of the phone lie there like folded cloth: the newest picture on top, below it more folds the more there are, and a tag with the name tied to the pile. */
@Composable
private fun Folders(all: List<Album>, whole: List<Shot>, name: String, thumbs: Thumbs, onAlbum: (Long?) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val large = (LocalLetters.current ?: LocalDensity.current.fontScale) > 1.3f // the name needs the whole width beside the pile
    val across = if (large) 1 else maxOf(2, ((maxWidth - 20.dp) / 172.dp).toInt())
    LazyVerticalGrid(GridCells.Fixed(across), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (whole.isNotEmpty()) item("all", { GridItemSpan(maxLineSpan) }) { Folder(name, whole.size, whole.take(if (large) 1 else across * 2), if (large) 1 else across * 2, large, thumbs) { onAlbum(null) } }
        items(all, { it.id }) { x -> Folder(x.name, x.count, listOf(x.cover), 1, large, thumbs) { onAlbum(x.id) } }
    }
}

/** So much of each fold looks out below the one above. */
private val EDGE = 8.dp

@Composable
private fun Folder(name: String, count: Int, covers: List<Shot>, cells: Int, beside: Boolean, thumbs: Thumbs, onClick: () -> Unit) {
    val folds = if (count <= 10) 1 else if (count <= 100) 2 else 3
    val touch = Modifier.fillMaxWidth().clip(Shape.m).clickable(role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) { }
    if (beside) Row(touch.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) { Pile(covers, cells, folds, thumbs, Modifier.width(92.dp)); NameTag(name, count, Modifier.weight(1f).padding(start = 22.dp, end = 2.dp), null) }
    else Column(touch) { Pile(covers, cells, folds, thumbs, Modifier.fillMaxWidth()); NameTag(name, count, Modifier.padding(start = 2.dp, top = 10.dp, end = 2.dp, bottom = 6.dp), 10.dp + EDGE * (3 - folds)) } // the round corners of what is touched must not cut the tag
}

@Composable
private fun Pile(covers: List<Shot>, cells: Int, folds: Int, thumbs: Thumbs, modifier: Modifier) {
    val c = Ui.c
    val pics = covers.map { s -> key(s.mark) { produceState(thumbs.known(s), s.mark, thumbs) { if (value == null) value = thumbs.get(s) } } }
    Box(modifier.padding(bottom = EDGE * 3).aspectRatio(cells.toFloat()).drawBehind {
        // The lowest first: each one a little narrower, round where the cloth is folded.
        for (k in folds downTo 1) {
            val i = 5.dp.toPx() * k; val from = size.height - 20.dp.toPx(); val r = CornerRadius(9.dp.toPx()); val high = 20.dp.toPx() + EDGE.toPx() * k; val w = 1.2.dp.toPx()
            drawRoundRect(if (k % 2 == 1) c.surface2 else c.surface3, Offset(i, from), GeometrySize(size.width - 2 * i, high), r)
            drawRoundRect(c.lineStrong, Offset(i + w / 2, from), GeometrySize(size.width - 2 * i - w, high - w / 2), r, Stroke(w))
        }
    }.clip(Shape.s).drawBehind {
        drawRect(c.surface2)
        val gap = 2.dp.toPx(); val cell = (size.width - gap * (cells - 1)) / cells
        pics.forEachIndexed { i, p -> val x = (cell + gap) * i; p.value?.let { b -> inset(x, 0f, size.width - x - cell, 0f) { mounted(b) } } }
    })
}

/** A tag of paper with a hole, on a short thread from what it names: from [up] above it, or from the left. */
@Composable
private fun NameTag(name: String, count: Int, modifier: Modifier, up: androidx.compose.ui.unit.Dp?) {
    val c = Ui.c; val dye = Ui.dye.solid
    Column(modifier.drawBehind {
        val cut = 9.dp.toPx(); val r = 8.dp.toPx(); val w = size.width; val h = size.height
        val hole = Offset(14.dp.toPx(), if (up == null) h / 2 else 17.dp.toPx())
        val p = Path().apply { moveTo(cut, 0f); lineTo(w - r, 0f); quadraticTo(w, 0f, w, r); lineTo(w, h - r); quadraticTo(w, h, w - r, h); lineTo(cut, h); lineTo(0f, h - cut); lineTo(0f, cut); close() }
        drawPath(p, c.surface); drawPath(p, if (c.dark) c.lineStrong else c.line, style = Stroke(1.2.dp.toPx()))
        drawCircle(c.bg, 4.5.dp.toPx(), hole); drawCircle(c.lineStrong, 4.5.dp.toPx(), hole, style = Stroke(1.2.dp.toPx()))
        val cord = Path().apply { if (up == null) { moveTo(-24.dp.toPx(), hole.y); quadraticTo(-6.dp.toPx(), hole.y + 7.dp.toPx(), hole.x, hole.y) } else { moveTo(30.dp.toPx(), -up.toPx() - 1.dp.toPx()); cubicTo(31.dp.toPx(), 2.dp.toPx(), 20.dp.toPx(), 1.dp.toPx(), hole.x, hole.y) } }
        drawPath(cord, dye, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round))
    }.widthIn(min = 96.dp).padding(start = 27.dp, end = 12.dp, top = 6.dp, bottom = 7.dp)) {
        Whole(name, Type.titleSmall, color = c.text, least = 0.7f, lines = 3); Say("%,d".format(count), Type.bodySmall, color = c.text2)
    }
}

// ---- what is chosen, on its thread

/** More than this fit on no phone and no tablet. */
private const val HUNG = 24
private val PITCH = 41.dp

/**
 * What is chosen, in the order it goes: small patches on one thread that leads to "Next". A new one comes from there, one that is taken back slips off.
 * The newest, as many as there is room for: what was just touched is seen. The first place then says how many hang before them. [moving]: not while the page is just being built. [on]: the thread runs on into the button beside it.
 */
@Composable
private fun ChosenThread(picked: List<Long>, shots: Map<Long, Shot>, thumbs: Thumbs, moving: Boolean, on: Boolean) {
    val c = Ui.c; val dye = Ui.dye.solid; val still = Ui.still || !moving
    val known = remember { HashMap<Long, Shot>() }; known.putAll(shots) // the picture of one that slips off is still needed
    BoxWithConstraints(Modifier.fillMaxWidth().height(50.dp).clearAndSetSemantics { contentDescription = "The chosen ones, in the order they go" }.drawBehind {
        val y = 6.dp.toPx(); val w = size.width; val low = (52.dp.toPx() + Type.label.lineHeight.toPx()) / 2 // the middle of the button
        drawPath(Path().apply { moveTo(-16.dp.toPx(), y); if (on) { lineTo(w - 12.dp.toPx(), y); cubicTo(w + 3.dp.toPx(), y, w - 3.dp.toPx(), low, w + 13.dp.toPx(), low) } else lineTo(w + 6.dp.toPx(), y) }, dye, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round))
    }) {
        val room = ((maxWidth + 5.dp) / PITCH).toInt().coerceIn(1, HUNG)
        val first = if (picked.size > room) 1 else 0; val shown = if (first > 0) picked.takeLast(room - 1) else picked // the place of the number
        val wide = with(LocalDensity.current) { maxWidth.toPx() }; val step = with(LocalDensity.current) { PITCH.toPx() }
        // What was taken back stays for the moment in which it slips off.
        val before = remember { arrayOf(shown to first) }; val leaving = remember { mutableStateMapOf<Long, Int>() }
        if (before[0] != shown to first) { if (!still) before[0].let { (was, at) -> was.forEachIndexed { i, m -> if (m !in picked) leaving[m] = i + at } }; shown.forEach { leaving.remove(it) }; before[0] = shown to first }
        for ((mark, i) in leaving.toMap()) key("off", mark) { OnThreadPatch(known[mark], thumbs, i * step, i * step, false) { leaving.remove(mark) } }
        shown.forEachIndexed { i, mark -> val at = (i + first) * step; key(mark) { OnThreadPatch(shots[mark], thumbs, at, if (still) at else if (i == shown.lastIndex) wide else 0f, true) {} } } // a new one comes from "Next", one that was only counted comes back from the left
        if (first > 0) Box(Modifier.offset(0.dp, 12.dp).size(38.dp, 36.dp), Alignment.Center) { Whole("+${picked.size - shown.size}", Type.label, color = c.text, least = 0.5f) }
    }
}

/** One of them, tied to the thread by a small knot. It goes to [at], from [from] when it is new; not [here]: it slips off. */
@Composable
private fun OnThreadPatch(s: Shot?, thumbs: Thumbs, at: Float, from: Float, here: Boolean, onGone: () -> Unit) {
    val c = Ui.c; val dye = Ui.dye.solid; val still = Ui.still
    val x = remember { Animatable(from) }; val off = remember { Animatable(0f) }
    LaunchedEffect(at) { if (still) x.snapTo(at) else if (x.value != at) x.animateTo(at, tween(300, easing = Film.glide)) }
    if (!here) LaunchedEffect(Unit) { off.animateTo(1f, tween(Film.UNPICK, easing = Film.leave)); onGone() }
    var last by remember { mutableStateOf(s) }; if (s != null && last !== s) last = s
    val pic by produceState(last?.let { thumbs.known(it) }, last?.mark, thumbs) { val shot = last; if (value == null && shot != null) value = thumbs.get(shot) }
    Box(Modifier.offset { IntOffset(x.value.roundToInt(), 12.dp.roundToPx()) }.size(36.dp).graphicsLayer { val o = off.value; alpha = 1f - o; translationY = o * 26.dp.toPx(); rotationZ = 14f * o }
        .drawBehind { val k = Offset(size.width / 2, -6.dp.toPx()); drawLine(dye, k, Offset(k.x, 3.dp.toPx()), 2.2.dp.toPx()); knot(k, dye, c.bg, 3.6.dp.toPx(), ring = 1.4.dp.toPx()) }
        .clip(Shape.xs).drawBehind { val b = pic; if (b != null) mounted(b) else drawRect(c.surface3) }.border(1.dp, c.lineStrong, Shape.xs), Alignment.BottomEnd) {
        if (last?.film == true) Glyph(R.drawable.ic_play_arrow, Modifier.padding(2.dp).clip(Shape.full).background(Color.Black.copy(alpha = 0.55f)), 14.dp, Color.White)
    }
}

/** The large look: held in the grid, it opens over it, and the next ones are a swipe away. */
@Composable
private fun LargeLook(list: List<Shot>, mark: Long, most: Int, picked: List<Long>, onClose: () -> Unit, onTouch: (Shot) -> Unit) {
    val c = LocalContext.current
    val start = remember { list.indexOfFirst { it.mark == mark } }
    if (start < 0 || list.isEmpty()) return LaunchedEffect(Unit) { onClose() }
    Over(onClose) {
        Lightbox(list.size, start, key = { list.getOrNull(it)?.mark ?: Long.MIN_VALUE + it }, onClose = onClose, film = { list.getOrNull(it)?.film == true },
            head = { i -> list.getOrNull(i)?.let { Say(dayAndTime(c, it.at), Type.titleSmall, lines = 1) } },
            foot = { i -> list.getOrNull(i)?.let { s -> val n = picked.indexOf(s.mark) + 1
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Say(if (n > 0) "Number $n" else "", Type.label, Modifier.weight(1f)); Button(if (n > 0) "Leave it out" else "Choose this one", small = true) { onTouch(s) }
                }
            } },
        ) { i, front ->
            val s = list.getOrNull(i) ?: return@Lightbox
            if (s.film) FilmPlayer(s.mark, { android.os.ParcelFileDescriptor.AutoCloseInputStream(c.contentResolver.openFileDescriptor(s.uri, "r") ?: throw java.io.FileNotFoundException("no file")).channel }, 0, 0, front, this, window = false)
            else Photo(s.mark, { side -> Attach.bitmap(c, s.uri, side.coerceAtMost(4096), minOf(side, 1440)) }, this) // a very long page keeps the width that lets one read it
        }
    }
}
