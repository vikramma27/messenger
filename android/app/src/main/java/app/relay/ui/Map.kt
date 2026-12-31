package app.relay.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.BuildConfig
import app.relay.R
import app.relay.core.Content
import app.relay.core.MessageKind
import app.relay.core.Place
import app.relay.core.b64
import app.relay.core.json
import app.relay.core.unb64
import app.relay.work.PlaceService
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.Request
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.Dp

/**
 * Map pictures and place names from OpenStreetMap, whose servers see the area on the screen and this
 * phone's address, but neither the person nor the chat. A shared place carries its own small picture,
 * so the receiver asks nobody.
 */
object Atlas {
    const val SIDE = 256
    /** Where the squares of the map come from; a test puts its own in place. */
    internal var home = "https://tile.openstreetmap.org"
    private const val AGENT = BuildConfig.APPLICATION_ID + "/" + BuildConfig.VERSION_NAME
    private var http: OkHttpClient? = null
    private val two = Semaphore(2) // their rule for apps: two at a time, and keep what was loaded

    private fun http(c: Context) = synchronized(this) {
        http ?: OkHttpClient.Builder().cache(Cache(File(c.cacheDir, "map"), 40L shl 20)).callTimeout(15, TimeUnit.SECONDS).build().also { http = it }
    }

    private suspend fun load(c: Context, url: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching { http(c).newCall(Request.Builder().url(url).header("User-Agent", AGENT).build()).execute().use { r -> if (r.isSuccessful) r.body.bytes() else null } }.getOrNull()
    }

    suspend fun tile(c: Context, z: Int, x: Int, y: Int): Bitmap? = two.withPermit { load(c, "$home/$z/$x/$y.png") }?.let { decode(it) }

    class Found(val name: String, val more: String, val lat: Double, val lon: Double)

    /** Asked only when the person presses search, never while typing. */
    suspend fun find(c: Context, words: String): List<Found>? {
        val b = load(c, "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=8&q=${Uri.encode(words)}") ?: return null
        return runCatching {
            json.parseToJsonElement(b.decodeToString()).jsonArray.map { it as JsonObject }.map { o ->
                val full = o["display_name"]?.jsonPrimitive?.content.orEmpty()
                val name = o["name"]?.jsonPrimitive?.content.orEmpty().ifEmpty { full.substringBefore(',') }
                Found(name.take(80), full.removePrefix(name).trimStart(',', ' ').take(140), o["lat"]!!.jsonPrimitive.content.toDouble(), o["lon"]!!.jsonPrimitive.content.toDouble())
            }
        }.getOrNull()
    }

    fun x(lon: Double) = (lon + 180) / 360
    fun y(lat: Double) = (1 - asinh(tan(lat.coerceIn(-85.05, 85.05) * PI / 180)) / PI) / 2
    fun lon(x: Double) = x * 360 - 180
    fun lat(y: Double) = atan(sinh(PI * (1 - 2 * y))) * 180 / PI

    const val SHOT_W = 480
    const val SHOT_H = 240
    const val SHOT_Z = 16

    /** Where [p] lies on the small picture around ([lat], [lon]), in shares of its width and height. */
    fun onShot(p: Place): Offset {
        val world = SIDE * 2.0.pow(SHOT_Z)
        return Offset((0.5 + (x(p.lon) - x(p.mapLon)) * world / SHOT_W).toFloat(), (0.5 + (y(p.lat) - y(p.mapLat)) * world / SHOT_H).toFloat())
    }

    /** The small picture that travels inside the encrypted message. Without network there is none. */
    suspend fun shot(c: Context, lat: Double, lon: Double): String = coroutineScope {
        val world = SIDE * 2.0.pow(SHOT_Z)
        val left = x(lon) * world - SHOT_W / 2; val top = y(lat) * world - SHOT_H / 2
        val n = 1 shl SHOT_Z
        val all = (floor(left / SIDE).toInt()..floor((left + SHOT_W) / SIDE).toInt()).flatMap { i -> (floor(top / SIDE).toInt()..floor((top + SHOT_H) / SIDE).toInt()).map { i to it } }.filter { it.second in 0 until n }
        val got = all.map { (i, j) -> async { Triple(i, j, tile(c, SHOT_Z, Math.floorMod(i, n), j)) } }.awaitAll()
        if (got.isEmpty() || got.any { it.third == null }) return@coroutineScope ""
        withContext(Dispatchers.Default) {
            val b = Bitmap.createBitmap(SHOT_W, SHOT_H, Bitmap.Config.ARGB_8888)
            val k = android.graphics.Canvas(b)
            got.forEach { (i, j, t) -> k.drawBitmap(t!!, (i * SIDE - left).toFloat(), (j * SIDE - top).toFloat(), null) }
            for (q in listOf(70, 50, 35)) { val o = ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.JPEG, q, o); val s = o.toByteArray().b64(); if (s.length < 48_000) return@withContext s }
            ""
        }
    }

    suspend fun with(c: Context, p: Place, on: Boolean) = if (!on) p else shot(c, p.lat, p.lon).let { if (it.isEmpty()) p else p.copy(map = it, mapLat = p.lat, mapLon = p.lon) }
}

/** The map in the app's own colours: calmer by day, turned to night in the dark. */
@Composable
private fun mapInk(): ColorFilter {
    val dark = Ui.c.dark
    return remember(dark) {
        val calm = ColorMatrix().apply { setToSaturation(if (dark) 0.35f else 0.45f) }
        if (dark) calm.timesAssign(ColorMatrix(floatArrayOf(-0.78f, 0f, 0f, 0f, 218f, 0f, -0.78f, 0f, 0f, 216f, 0f, 0f, -0.76f, 0f, 212f, 0f, 0f, 0f, 1f, 0f)))
        ColorFilter.colorMatrix(calm)
    }
}

@Stable
class Sight(lat: Double, lon: Double, zoom: Float) {
    var x by mutableDoubleStateOf(Atlas.x(lon)); var y by mutableDoubleStateOf(Atlas.y(lat)); var zoom by mutableFloatStateOf(zoom)
    var moved by mutableStateOf(false)
    internal companion object {
        /** Where the map stood, through the lock and turning. */
        val saver = androidx.compose.runtime.saveable.listSaver<Sight, Any>({ listOf(it.lat, it.lon, it.zoom, it.moved) }, { Sight(it[0] as Double, it[1] as Double, it[2] as Float).apply { moved = it[3] as Boolean } })
    }
    val lat get() = Atlas.lat(y)
    val lon get() = Atlas.lon(x)
    fun look(lat: Double, lon: Double, z: Float = maxOf(zoom, 15.5f)) { x = Atlas.x(lon); y = Atlas.y(lat); zoom = z }
    /** Keeps the point under the fingers where it is. */
    internal fun shift(pan: Offset, by: Float, at: Offset, size: IntSize, unit: Float) {
        val before = unit * 2.0.pow(zoom.toDouble())
        zoom = (zoom + log2(by)).coerceIn(2f, 19f)
        val after = unit * 2.0.pow(zoom.toDouble())
        val dx = at.x - size.width / 2f; val dy = at.y - size.height / 2f
        x = (x + dx / before - dx / after - pan.x / after).let { it - floor(it) }
        y = (y + dy / before - dy / after - pan.y / after).coerceIn(0.0, 1.0)
        moved = true
    }
}

class Pin(val lat: Double, val lon: Double, val name: String, val color: Color, val live: Boolean = false, val reach: Float = 0f)

/**
 * What a map lets go of: a square takes a quarter of a megabyte, and who travels far over a map would fill the memory. Of more than
 * [most] the [keep] that lie nearest to the middle of the view stay; finer ones than [z] are never drawn and go first.
 */
internal fun passed(all: Collection<Triple<Int, Int, Int>>, z: Int, x: Double, y: Double, most: Int = 120, keep: Int = 80): List<Triple<Int, Int, Int>> {
    if (all.size <= most) return emptyList()
    val n = (1 shl z).toDouble()
    fun away(k: Triple<Int, Int, Int>): Double {
        val own = 1.0 / (1 shl k.first)
        val dx = kotlin.math.abs((k.second + 0.5) * own - x).let { minOf(it, 1 - it) }; val dy = kotlin.math.abs((k.third + 0.5) * own - y)
        return maxOf(dx, dy) * n - own * n / 2 + if (k.first > z) 1e9 else 0.0 // how many squares of today lie between its edge and the middle
    }
    return all.sortedBy(::away).drop(keep)
}

@Composable
fun MapView(s: Sight, pins: List<Pin>, modifier: Modifier = Modifier) {
    val c = LocalContext.current
    val unit = with(LocalDensity.current) { 256.dp.toPx() } // one tile's side on the screen at a whole zoom
    var size by remember { mutableStateOf(IntSize.Zero) }
    val tiles = remember { mutableStateMapOf<Triple<Int, Int, Int>, ImageBitmap>() }
    val ink = mapInk()
    val paper = Ui.c.surface2
    val z = (s.zoom + 0.4f).roundToInt().coerceIn(2, 19)
    val n = 1 shl z
    val world = unit * 2.0.pow(s.zoom.toDouble()) // the whole earth in pixels
    val side = (world / n).toFloat()
    val left = s.x * world - size.width / 2.0; val top = s.y * world - size.height / 2.0
    val cols = floor(left / side).toInt()..floor((left + size.width) / side).toInt()
    val rows = floor(top / side).toInt().coerceAtLeast(0)..floor((top + size.height) / side).toInt().coerceAtMost(n - 1)
    var bare by remember { mutableStateOf(false) } // nothing of what is in sight could be fetched
    LaunchedEffect(z, cols, rows, size) {
        if (size == IntSize.Zero) return@LaunchedEffect
        kotlinx.coroutines.delay(120) // not for every step of a movement
        val mid = Offset((cols.first + cols.last) / 2f, (rows.first + rows.last) / 2f)
        cols.flatMap { i -> rows.map { i to it } }.sortedBy { (i, j) -> (Offset(i.toFloat(), j.toFloat()) - mid).getDistance() }.map { (i, j) -> Triple(z, Math.floorMod(i, n), j) }.distinct().let { all ->
            var wait = 10_000L
            while (true) {
                kotlinx.coroutines.coroutineScope { all.filter { it !in tiles }.forEach { k -> launch { Atlas.tile(c, k.first, k.second, k.third)?.let { tiles[k] = it.asImageBitmap() } } } }
                passed(tiles.keys.toList(), z, s.x, s.y).forEach { tiles.remove(it) }
                bare = all.none { it in tiles }
                if (all.all { it in tiles }) break
                kotlinx.coroutines.delay(wait); wait = (wait * 2).coerceAtMost(300_000) // the connection may be back; ever more seldom, as the service belongs to everybody
            }
        }
    }
    Box(modifier) {
    Canvas(
        Modifier.matchParentSize().clipToBounds().background(paper).onSizeChanged { size = it }.semantics { contentDescription = "Map" }
            .pointerInput(unit) { detectTransformGestures { at, pan, by, _ -> s.shift(pan, by, at, size, unit) } }
            .pointerInput(unit) { detectTapGestures(onDoubleTap = { s.shift(Offset.Zero, 2f, it, size, unit) }) },
    ) {
        fun put(im: ImageBitmap, x: Float, y: Float, w: Float) { val a = IntOffset(floor(x).toInt(), floor(y).toInt()); drawImage(im, dstOffset = a, dstSize = IntSize((x + w).roundToInt() - a.x + 1, (y + w).roundToInt() - a.y + 1), colorFilter = ink, filterQuality = FilterQuality.Medium) }
        // Coarser pictures stay below until the sharp ones are there.
        tiles.keys.filter { it.first in z - 4 until z }.sortedBy { it.first }.forEach { k ->
            val w = (world / (1 shl k.first)).toFloat()
            put(tiles[k] ?: return@forEach, (k.second * w.toDouble() - left).toFloat(), (k.third * w.toDouble() - top).toFloat(), w)
        }
        for (i in cols) for (j in rows) tiles[Triple(z, Math.floorMod(i, n), j)]?.let { put(it, (i * side.toDouble() - left).toFloat(), (j * side.toDouble() - top).toFloat(), side) }
        pins.forEach { p ->
            val at = Offset((Atlas.x(p.lon) * world - left).toFloat(), (Atlas.y(p.lat) * world - top).toFloat())
            if (p.reach > 0) { val r = (p.reach / (40_075_017 * kotlin.math.cos(p.lat * PI / 180)) * world).toFloat(); if (r > 14.dp.toPx()) drawCircle(p.color.copy(alpha = 0.16f), r, at) }
            if (p.live) { drawCircle(Color.White, 11.dp.toPx(), at); drawCircle(p.color, 8.dp.toPx(), at) } else pin(at, p.color)
        }
    }
    if (bare) Say("The map cannot be reached at the moment. It comes by itself once there is a connection.", Type.bodySmall, Modifier.align(Alignment.TopCenter).padding(12.dp).clip(Shape.m).background(Ui.c.surface).padding(horizontal = 14.dp, vertical = 10.dp), Ui.c.text2, align = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** A drop that stands on its point. */
fun DrawScope.pin(at: Offset, color: Color, lift: Float = 0f) {
    val r = 13.dp.toPx(); val h = 34.dp.toPx(); val y = at.y - lift
    drawOval(Color.Black.copy(alpha = 0.25f), Offset(at.x - 6.dp.toPx(), at.y - 2.dp.toPx()), androidx.compose.ui.geometry.Size(12.dp.toPx(), 5.dp.toPx()))
    val p = Path().apply { moveTo(at.x, y); cubicTo(at.x - r * 0.4f, y - h * 0.35f, at.x - r, y - h * 0.4f, at.x - r, y - h + r); arcTo(androidx.compose.ui.geometry.Rect(Offset(at.x, y - h + r), r), 180f, 180f, false); cubicTo(at.x + r, y - h * 0.4f, at.x + r * 0.4f, y - h * 0.35f, at.x, y); close() }
    drawPath(p, color); drawCircle(Color.White, 5.dp.toPx(), Offset(at.x, y - h + r))
}

/** The picture inside a message. A shared position glides over it while it moves. */
@Composable
internal fun MapPicture(p: Place, modifier: Modifier, live: Boolean = false, onClick: () -> Unit) {
    val im = remember(p.map) { runCatching { tiny(p.map.unb64()) }.getOrNull() } ?: return
    val at = Atlas.onShot(p)
    val x by animateFloatAsState(at.x, Motion.slow(), label = "x"); val y by animateFloatAsState(at.y, Motion.slow(), label = "y")
    val ink = mapInk(); val color = Ui.c.ink
    Canvas(modifier.clickable(onClickLabel = "Open the map", onClick = onClick).semantics { contentDescription = "Map of this place" }) {
        val k = maxOf(size.width / im.width, size.height / im.height)
        val w = im.width * k; val h = im.height * k; val l = (size.width - w) / 2; val t = (size.height - h) / 2
        drawImage(im, dstOffset = IntOffset(l.roundToInt(), t.roundToInt()), dstSize = IntSize(w.roundToInt(), h.roundToInt()), colorFilter = ink)
        val o = Offset((l + x * w).coerceIn(10.dp.toPx(), size.width - 10.dp.toPx()), (t + y * h).coerceIn(10.dp.toPx(), size.height - 6.dp.toPx()))
        if (live) { drawCircle(Color.White, 11.dp.toPx(), o); drawCircle(color, 8.dp.toPx(), o) } else pin(o, color)
    }
}

@Composable
internal fun Credit(modifier: Modifier, most: Dp? = null) {
    val m = (if (most == null) modifier else modifier.widthIn(max = most)).clip(Shape.xs).background(Ui.c.surface.copy(alpha = 0.85f)).padding(horizontal = 6.dp, vertical = 2.dp); val words = "\u00a9 OpenStreetMap contributors"
    if (most == null) Say(words, Type.caption, m, Ui.c.text2) else Whole(words, Type.caption, m, Ui.c.text2, 0.35f) // on a low map it stays one line
}

@Composable
private fun Steps(s: Sight, modifier: Modifier, gap: Dp = 8.dp, few: Boolean = false, onHere: (() -> Unit)?) = Column(modifier, Arrangement.spacedBy(gap)) {
    @Composable fun b(icon: Int, label: String, go: () -> Unit) = Box(Modifier.clip(Shape.full).background(Ui.c.surface).border(1.dp, if (Ui.c.dark) Ui.c.lineStrong else Ui.c.line, Shape.full)) { IconBtn(icon, label, onClick = go) } // on the dark map they need an edge
    if (onHere != null) b(R.drawable.ic_navigation, "Where I am", onHere)
    if (few) return@Column // over the keyboard there is room for one
    b(R.drawable.ic_add, "Closer") { s.zoom = (s.zoom + 1).coerceAtMost(19f) }
    b(R.drawable.ic_remove, "Farther") { s.zoom = (s.zoom - 1).coerceAtLeast(2f) }
}

/** Choose a point: move the map under the pin, search for a name, or take the phone's own place. */
@Composable
fun PlacePicker(title: String, start: Place?, onClose: () -> Unit, use: String = "Send this point", more: (@Composable (go: ((android.location.Location) -> Unit) -> Unit, busy: Boolean) -> Unit)? = null, onPick: (Place) -> Unit) {
    val a = LocalActs.current
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val on = a.engine.settings.collectAsStateWithLifecycle().value.maps
    val sight = rememberSaveable(saver = Sight.saver) { Sight(start?.lat ?: 20.0, start?.lon ?: 40.0, if (start == null) 2f else 16f) }
    var words by rememberSaveable { mutableStateOf("") }
    var label by rememberSaveable { mutableStateOf(start?.label.orEmpty()) }
    var found by remember { mutableStateOf<List<Atlas.Found>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var refused by remember { mutableStateOf(false) }
    var here by remember { mutableStateOf<Pin?>(null) }
    var then by remember { mutableStateOf<((android.location.Location) -> Unit)?>(null) }
    var finding by remember { mutableStateOf<Job?>(null) }
    var naming by remember { mutableStateOf(false) }
    var waiting by remember { mutableStateOf(false) } // a tapped button needs the phone's place; the first look at it blocks nothing
    val color = Ui.c.ink
    fun locate(asked: Boolean, go: (android.location.Location) -> Unit) {
        finding?.cancel()
        waiting = asked
        finding = scope.launch {
            val l = PlaceService.once(c)
            waiting = false
            if (l == null) { if (asked) a.say("This phone cannot tell where it is. Turn on location and try again.") }
            else { here = Pin(l.latitude, l.longitude, "", color, true, l.accuracy); go(l) }
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> if (r.values.any { it }) then?.let { locate(true, it) } else refused = true; then = null }
    fun go(what: (android.location.Location) -> Unit) { if (PlaceService.allowed(c)) locate(true, what) else { then = what; ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) } }
    LaunchedEffect(Unit) { if (start == null && on && PlaceService.allowed(c)) locate(false) { if (!sight.moved) sight.look(it.latitude, it.longitude, 16f) } }
    fun seek() { if (words.isBlank()) return; scope.launch { busy = true; val r = Atlas.find(c, words.trim()); busy = false; found = r; if (r == null) a.say("The place search did not answer. Try again.") else if (r.isEmpty()) a.say("Nothing found. Try the name of the town as well.") } }
    BackHandler { if (found != null) found = null else onClose() }
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(title, onClose, soft = false)
        val small = clothFall() == 0.dp; val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0 && (small || LocalDensity.current.fontScale > 1.3f) // where the keyboard, or the letters, leave little: the map comes first
        if (on) {
            if (!typing || !naming) Field(words, { words = it.take(120) }, "", Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp), hint = "Search for a place", keyboard = KeyboardOptions(imeAction = ImeAction.Search), actions = KeyboardActions(onSearch = { seek() }), end = { if (busy) Box(Modifier.size(48.dp), Alignment.Center) { Spinner(20.dp) } else IconBtn(R.drawable.ic_search, "Search") { seek() } })
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                val high = maxHeight; val flat = high < 60.dp + 180.dp * LocalDensity.current.fontScale // a low map, or large letters: whose it is stands above the pin, for the tag needs the place below it
                MapView(sight, listOfNotNull(here), Modifier.fillMaxSize())
                Pinned(sight, label.trim(), color)
                Steps(sight, Modifier.align(Alignment.BottomEnd).padding(if (high < 188.dp) 4.dp else 12.dp), if (high < 188.dp) 2.dp else 8.dp, high < 160.dp) { go { sight.look(it.latitude, it.longitude, 16f) } }
                Credit(Modifier.align(if (flat) Alignment.TopStart else Alignment.BottomStart).padding(if (flat) 6.dp else 8.dp), if (!flat) null else if (high < 140.dp) maxWidth / 2 - 24.dp else maxWidth - 76.dp)
                found?.takeIf { it.isNotEmpty() }?.let { all -> Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(Shape.m).background(Ui.c.surface)) { all.take(5).forEach { f -> Item(f.name, f.more, R.drawable.ic_location_on) { sight.look(f.lat, f.lon, 16f); sight.moved = true; label = f.name; found = null } } } }
            }
        } else Box(Modifier.weight(1f)) { Empty("Maps are off", "Turn them on in Settings, under Privacy, to choose a point on a map. You can still send where you are.", action = "Turn maps on", scene = Bare.PIN) { a.run { engine.save { it.copy(maps = true) } } } }
        val most = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } * 0.58f // the map keeps its room, also under the largest letters: what does not fit scrolls
        Column(Modifier.fillMaxWidth().background(Ui.c.bg).safeBottom().heightIn(max = most).verticalScroll(rememberScrollState()).padding(horizontal = if (small) 12.dp else 16.dp, vertical = if (small) 10.dp else 16.dp), Arrangement.spacedBy(if (small) 8.dp else 10.dp)) {
            if (refused) { Say("Android does not allow the app to know where you are. You can change that in the app\u2019s settings.", Type.bodySmall, color = Ui.c.text2); Button("Open settings", kind = Btn.TEXT, small = true) { Access(c).openDetails() } }
            Field(label, { label = it.take(60) }, "", Modifier.onFocusChanged { naming = it.hasFocus }, hint = "Name it, like \u201cat the gate\u201d")
            if (on) Button(use, Modifier.fillMaxWidth(), enabled = !waiting && (sight.moved || start != null || here != null)) { onPick(Place(sight.lat, sight.lon, label = label.trim())) }
            if (waiting) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { Spinner(16.dp); Say("Finding where you are\u2026", Type.bodySmall, color = Ui.c.text2) }
            if (!typing) more?.invoke({ f -> go(f) }, waiting)
        }
    }
}

/**
 * The pin stands still in the middle while the map moves below it. So long it is lifted, and it is set down where the map comes to rest. The name that is
 * typed hangs from it on a tag.
 */
@Composable
private fun Pinned(s: Sight, name: String, color: Color) {
    val c = Ui.c
    var up by remember { mutableStateOf(false) }
    LaunchedEffect(s) { var at = Triple(s.x, s.y, s.zoom); snapshotFlow { Triple(s.x, s.y, s.zoom) }.collectLatest { if (it != at) { at = it; up = true; kotlinx.coroutines.delay(180); up = false } } }
    val lift by animateFloatAsState(if (up && !Ui.still) 1f else 0f, Motion.tie(), label = "lift")
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val flat = maxHeight < 190.dp; val letters = LocalDensity.current.fontScale
        Canvas(Modifier.fillMaxSize()) {
            val m = Offset(size.width / 2, size.height / 2)
            if (name.isNotEmpty()) drawLine(color, Offset(m.x, m.y - 14.dp.toPx() * lift), Offset(m.x, m.y + 22.dp.toPx() - 14.dp.toPx() * lift), 2.2.dp.toPx(), StrokeCap.Round)
            pin(m, color, 14.dp.toPx() * lift)
        }
        val tag = Modifier.layout { m, k ->
            val x = m.measure(k.copy(minWidth = 0, minHeight = 0, maxWidth = minOf(k.maxWidth - 2 * 66.dp.roundToPx(), 300.dp.roundToPx()).coerceAtLeast(1))) // beside it stand the keys of the map
            layout(k.maxWidth, k.maxHeight) { x.place((k.maxWidth - x.width) / 2, minOf(k.maxHeight / 2 + 14.dp.roundToPx(), k.maxHeight - x.height - 4.dp.roundToPx())) }
        }.graphicsLayer { translationY = -14.dp.toPx() * lift }.clearAndSetSemantics { }.drawBehind { // the field below says the same
            val cut = 10.dp.toPx(); val r = 9.dp.toPx(); val w = size.width; val h = size.height
            val p = Path().apply { moveTo(cut, 0f); lineTo(w - cut, 0f); lineTo(w, cut); lineTo(w, h - r); quadraticTo(w, h, w - r, h); lineTo(r, h); quadraticTo(0f, h, 0f, h - r); lineTo(0f, cut); close() }
            shade(p, 5.dp.toPx()); drawPath(p, c.surface); drawPath(p, c.lineStrong, style = Stroke(1.2.dp.toPx()))
            val hole = Offset(w / 2, 9.dp.toPx()); drawCircle(c.bg, 4.dp.toPx(), hole); drawCircle(color, 4.dp.toPx(), hole, style = Stroke(1.4.dp.toPx())); drawLine(color, Offset(w / 2, 0f), hole, 2.2.dp.toPx(), StrokeCap.Round)
        }.padding(start = 14.dp, end = 14.dp, top = 17.dp, bottom = 7.dp)
        if (name.isEmpty()) return@BoxWithConstraints
        if (flat) Whole(name, Type.titleSmall, tag, c.text, (0.8f / letters).coerceIn(0.4f, 0.8f)) else Say(name, Type.titleSmall, tag, c.text, 2, androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** How long one's own place can be shared: words, the sentence for a screen reader, minutes. */
private val SPANS = listOf(Triple("15 min", "15 minutes", 15L), Triple("1 h", "1 hour", 60L), Triple("8 h", "8 hours", 480L))

/** Sharing live is a cord into the time to come: each knot on it lies farther along. Touched, the cord is whole up to there. With large letters each has a row of its own. */
@Composable
private fun LiveCord(dye: Color, enabled: Boolean, modifier: Modifier, onPick: (Long) -> Unit) {
    val c = Ui.c; val still = Ui.still
    val touch = remember { List(SPANS.size) { MutableInteractionSource() } }; val down = touch.map { it.collectIsPressedAsState().value }
    var taken by remember { mutableIntStateOf(-1) }
    val on = down.indexOf(true).let { if (it >= 0) it else if (!enabled) taken else -1 }
    val large = LocalDensity.current.fontScale > 1.3f
    @Composable fun Modifier.touched(i: Int) = clip(Shape.s).clickable(touch[i], LocalIndication.current, enabled, role = Role.Button) { taken = i; onPick(SPANS[i].third) }.semantics { contentDescription = "Share live for ${SPANS[i].second}" }
    Column(modifier) {
        Say("Share live", Type.caption, color = c.text2)
        if (large) SPANS.forEachIndexed { i, x ->
            val far by animateFloatAsState(if (on >= i) 1f else 0f, if (still) snap() else tween(160), label = "live")
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).touched(i), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Canvas(Modifier.width((34 + 38 * i).dp).height(20.dp)) { val y = size.height / 2; val end = size.width - 9.dp.toPx(); live(0f, end, end * far, y, dye, c.lineStrong); knot(Offset(end, y), dye, c.bg, 8.dp.toPx(), on != i) }
                Say(x.first, Type.titleSmall, Modifier.clearAndSetSemantics { }, c.text, 1)
            }
        } else BoxWithConstraints(Modifier.fillMaxWidth()) {
            val shares = if (maxWidth >= 190.dp) listOf(1f, 1.3f, 1.7f) else listOf(1f, 1f, 1f); val all = shares.sum()
            val places = shares.indices.map { i -> (shares.take(i).sum() + shares[i] / 2) / all }
            val far by animateFloatAsState(if (on < 0) 0f else places[on], if (still) snap() else tween(160), label = "live")
            Row(Modifier.fillMaxWidth().drawBehind {
                val y = 11.dp.toPx(); live(0f, size.width * places.last(), size.width * far, y, dye, c.lineStrong)
                places.forEachIndexed { i, x -> val at = Offset(size.width * x, y); drawLine(dye, at, Offset(at.x, y + 14.dp.toPx()), 2.dp.toPx()); knot(at, dye, c.bg, 7.dp.toPx(), on < i) }
            }) {
                SPANS.forEachIndexed { i, x -> Box(Modifier.weight(shares[i]).heightIn(min = 50.dp).touched(i).padding(top = 22.dp), Alignment.TopCenter) {
                    Say(x.first, Type.label, Modifier.clearAndSetSemantics { }.clip(Shape.xs).background(c.surface).border(1.2.dp, c.line, Shape.xs).padding(horizontal = 5.dp, vertical = 3.dp), if (enabled) c.text else c.text3, 1)
                } }
            }
        }
    }
}

private fun DrawScope.live(from: Float, to: Float, whole: Float, y: Float, dye: Color, soft: Color) {
    if (whole < to) thread(Offset(from + whole, y), Offset(to, y), soft, 2.dp.toPx(), effect = future())
    if (whole > 0f) cord(Path().apply { moveTo(from, y); lineTo(from + whole, y) }, dye, 4.dp.toPx(), shadow = false)
}

@Composable
fun PickPlacePage(chat: String) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val on = a.engine.settings.collectAsStateWithLifecycle().value.maps
    var sending by remember { mutableStateOf(false) }
    fun send(p: Place, share: Long = 0) {
        if (sending) return
        sending = true
        a.run({ nav.done(Page.PickPlace(chat)) }) {
            try {
                val until = if (share > 0) engine.now() + share else 0
                val guid = chats.sendPlace(chat, Atlas.with(c, p.copy(until = until), on))
                if (share > 0 && !PlaceService.start(c, guid, until)) say("Android did not let the app go on sharing your location.")
            } catch (x: Throwable) { sending = false; throw x } // sent: the key stays shut while the page goes
        }
    }
    val weak = remember { PlaceService.weak(c) }
    PlacePicker("Location", null, { nav.back() }, more = { go, busy ->
        if (weak != null) Say(weak, Type.caption, color = Ui.c.text2)
        val free = !busy && !sending; val large = LocalDensity.current.fontScale > 1.3f
        @Composable fun here(m: Modifier) = Button("Where I am", m, kind = Btn.TONAL, small = true, enabled = free, icon = R.drawable.ic_navigation) { go { send(Place(it.latitude, it.longitude, it.accuracy)) } }
        @Composable fun live(m: Modifier) = LiveCord(dyeOf(chat).solid, free, m) { min -> go { send(Place(it.latitude, it.longitude, it.accuracy), min * 60_000) } }
        if (large) { here(Modifier); live(Modifier.fillMaxWidth()) } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { here(Modifier); live(Modifier.weight(1f)) }
    }) { send(it) }
}

/** One place, and with it everybody who shares theirs live in the same chat. */
@Composable
fun SeePlacePage(guid: String) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val on = a.engine.settings.collectAsStateWithLifecycle().value.maps
    val got = remember(guid) { a.dao.messageFlow(guid).map { listOf(it?.message) } }.collectAsStateWithLifecycle(null).value
    val x = got?.single()
    val p = remember(x?.extra) { x?.takeIf { !it.deleted }?.let { runCatching { json.decodeFromString(Content.serializer(), it.extra) }.getOrNull() }?.let { it as? Place ?: (it as? app.relay.core.Meet)?.place } }
    if (x == null || p == null) {
        // Deleted while the page is open, or before: it says so, instead of an empty page.
        if (got != null) LaunchedEffect(Unit) { a.say("This place is not there any more."); nav.back() }
        return Column(Modifier.fillMaxSize()) { TopBar("Location", { nav.back() }) }
    }
    val now = rememberNow(10_000)
    val people by remember { a.dao.everyoneFlow() }.collectAsStateWithLifecycle(emptyList())
    val others by remember(x.chat) { a.dao.placesFlow(x.chat) }.collectAsStateWithLifecycle(emptyList())
    val me = a.engine.me.collectAsStateWithLifecycle().value?.id
    fun name(id: String) = if (id == me) "You" else people.find { it.id == id }?.shown ?: "Somebody"
    val live = others.mapNotNull { o -> (runCatching { json.decodeFromString(Content.serializer(), o.extra) }.getOrNull() as? Place)?.takeIf { it.until > now }?.let { o to it } }.filter { it.first.guid != guid }
    val sight = remember { Sight(p.lat, p.lon, 16f) }
    LaunchedEffect(p.lat, p.lon) { if (!sight.moved) sight.look(p.lat, p.lon) }
    val main = p.until > now
    val pins = listOf(Pin(p.lat, p.lon, name(x.sender), if (main) senderColor(x.sender) else Ui.c.ink, main, p.accuracy)) + live.map { (o, q) -> Pin(q.lat, q.lon, name(o.sender), senderColor(o.sender), true) }
    Column(Modifier.fillMaxSize()) {
        TopBar(p.label.ifEmpty { if (x.kind == MessageKind.MEET) x.body else if (p.until > 0) "Live location" else "Location" }, { nav.back() }, soft = false, note = if (main) listOfNotNull(name(x.sender), placeAge(now, maxOf(x.edited, x.at)), "until ${clock(c, p.until)}").joinToString(", ") else name(x.sender))
        if (on) Box(Modifier.weight(1f).fillMaxWidth()) { MapView(sight, pins, Modifier.fillMaxSize()); Steps(sight, Modifier.align(Alignment.BottomEnd).padding(12.dp), onHere = null); Credit(Modifier.align(Alignment.BottomStart).padding(8.dp)) }
        else Box(Modifier.weight(1f)) { Empty("Maps are off", "%.5f, %.5f".format(java.util.Locale.ROOT, p.lat, p.lon), action = "Turn maps on", scene = Bare.PIN) { a.run { engine.save { it.copy(maps = true) } } } }
        Column(Modifier.fillMaxWidth().safeBottom().padding(vertical = 8.dp)) {
            if (main && x.mine && p.until > now) remember { PlaceService.weak(c) }?.let { Say(it, Type.caption, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), Ui.c.text2) }
            pins.filter { it.live }.forEach { q -> Item(q.name, "Live now", end = { Box(Modifier.size(14.dp).clip(Shape.full).background(q.color)) }) { sight.look(q.lat, q.lon) } }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                Button("Get directions", Modifier.weight(1f), icon = R.drawable.ic_open_in_new) { if (runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${p.lat},${p.lon}?q=${p.lat},${p.lon}"))) }.isFailure) { copy(c, "${p.lat}, ${p.lon}"); a.say("There is no map app. The position was copied.") } }
                Button("Copy", Modifier.weight(0.6f), Btn.TONAL) { copy(c, "${p.lat}, ${p.lon}"); a.say("Position copied.") }
            }
        }
    }
}
