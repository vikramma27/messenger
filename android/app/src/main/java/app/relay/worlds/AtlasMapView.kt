package app.relay.worlds

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import app.relay.core.Atlas
import app.relay.core.AtlasCard
import app.relay.core.AtlasMap
import app.relay.core.AtlasTime
import app.relay.ui.Palette
import app.relay.ui.Type
import app.relay.ui.Ui
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where one looks at the map from, and which time it is. Everything the page moves is moved here. */
@Stable
internal class AtlasDesk(val kept: AtlasKept, private val scope: CoroutineScope, private val still: Boolean, place: Float, x: Float, y: Float, zoom: Float) {
    val atlas: Atlas get() = kept.atlas
    /** The time, in steps of the wheel, see [AtlasTime]. */
    var place by mutableFloatStateOf(place); private set
    val end = AtlasTime.place(AtlasTime.last().toFloat())
    val year by derivedStateOf { AtlasTime.whole(AtlasTime.year(this.place)) }
    var x by mutableFloatStateOf(x); private set
    var y by mutableFloatStateOf(y); private set
    /** So many degrees are seen from left to right; the same after turning the phone. */
    var span by mutableFloatStateOf(zoom); private set
    var wide by mutableFloatStateOf(0f); private set
    var high by mutableFloatStateOf(0f); private set
    /** What lies over the lower part of the map, in pixels: what is looked at stands above it. */
    var covered by mutableFloatStateOf(0f)
    /** What lies over the right side of the map, in pixels: what is looked at stands to the left of it. */
    var aside by mutableFloatStateOf(0f)
    private val card = mutableStateOf<AtlasCard?>(null)
    /** The card that is open. Opening one closes a find. */
    var chosen: AtlasCard? get() = card.value; set(c) { card.value = c; if (c != null) { find = -1; onRead(c, -1) } }
    /** The many small lights; null until they are read. */
    var finds by mutableStateOf<app.relay.core.AtlasFinds?>(null)
    /** The find that is open, or -1. */
    var find by mutableStateOf(-1)
    /** A place is asked for: a touch sets the [pin] there, in degrees of the map. */
    var asking by mutableStateOf(false)
    var pin by mutableStateOf<Offset?>(null)
    var trail by mutableStateOf(app.relay.core.AtlasTrail())
    /** Something was opened: it goes into the cloth of the travels. */
    var onRead: (AtlasCard?, Int) -> Unit = { _, _ -> }
    var journey by mutableStateOf<app.relay.core.AtlasJourney?>(null); var halt by mutableStateOf(0)
    private var flight: Job? = null; private var running: Job? = null
    /** So fast time runs by itself: 0 not at all, else 1 to 3. */
    var pace by mutableStateOf(0); private set

    /** The years go by, until somebody turns the wheel, opens a card or today is reached. From today it begins again. */
    fun run(at: Int) {
        running?.cancel(); pace = at.coerceIn(0, PACES.size); if (pace == 0) return
        chosen = null; find = -1; val speed = PACES[pace - 1]; if (place >= end - 1f) turn(0f)
        running = scope.launch {
            var last = withFrameNanos { it }
            while (place < end) if (still) { kotlinx.coroutines.delay(900); turn(place + speed) } else withFrameNanos { t -> turn(place + speed * ((t - last) / 1e9f).coerceIn(0f, 0.1f)); last = t }
            pace = 0
        }
    }
    fun rest() { running?.cancel(); running = null; pace = 0 }

    val scale get() = if (wide > 0f) wide / span else 1f
    fun sx(at: Float) = (at - x) * scale + wide / 2
    fun sy(at: Float) = (at - y) * scale + high / 2
    /** Degrees over the narrower side: what decides whether the cloth lies flat or is a ball. */
    private val degrees get() = if (wide > high && high > 0f) span * high / wide else span
    val round get() = AtlasBall.of(degrees)
    private val sight = AtlasBall()
    /** The way from the map to the screen, as it is now. Ask it only while drawing or for a touch. */
    fun ball(): AtlasBall = sight.also { it.look(round, x, y, scale, wide, high) }

    fun sized(w: Float, h: Float) { wide = w; high = h; keep() }
    private fun keep() {
        if (wide <= 0f) return
        val lying = max(1f, wide / max(high, 1f)); span = span.coerceIn(LEAST * lying, AtlasBall.FAR * lying)
        val g = round
        if (g >= 1f) { while (x > 180f) x -= 360f; while (x < -180f) x += 360f; y = y.coerceIn(TOP, LOW); return } // a ball has no edge to the east or west
        val halfX = span / 2 * (1 - g); val halfY = high / scale / 2
        x = if (halfX >= 180f) 0f else x.coerceIn(-180f + halfX, 180f - halfX + aside / scale)
        val n = AtlasMap.NORTH; val s = AtlasMap.SOUTH + covered / scale; val flat = if (2 * halfY >= s - n) (n + s) / 2 else y.coerceIn(n + halfY, s - halfY)
        y = flat + (y.coerceIn(TOP, LOW) - flat) * g
    }
    fun hold() { flight?.cancel(); flight = null }
    /** On the ball a degree of longitude is narrower towards the poles, so the same way of the finger turns it further. */
    fun drag(by: Offset) { val wider = 1f + round * (1f / kotlin.math.cos(Math.toRadians(AtlasMap.lat(y).toDouble())).toFloat().coerceAtLeast(0.4f) - 1f); x -= by.x / scale * wider; y -= by.y / scale; keep() }
    fun pinch(at: Offset, by: Float) {
        if (by <= 0f || wide <= 0f) return
        if (round > 0f) { span /= by; keep(); return } // a ball grows from its middle
        val mx = x + (at.x - wide / 2) / scale; val my = y + (at.y - high / 2) / scale
        span /= by; keep()
        x = mx - (at.x - wide / 2) / scale; y = my - (at.y - high / 2) / scale; keep()
    }
    fun fling(v: Offset) {
        if (still) return
        flight = scope.launch { var last = 0f; val far = v.getDistance(); if (far < 60f) return@launch
            AnimationState(0f, far).animateDecay(exponentialDecay(1.6f)) { val d = value - last; last = value; drag(Offset(v.x / far * d, v.y / far * d)) } }
    }
    fun closer(by: Float) { hold(); flight = scope.launch { val from = span; val to = from / by; if (still) { span = to; keep() } else animate(0f, 1f, animationSpec = tween(260)) { t, _ -> span = from + (to - from) * t; keep() } } }

    fun turn(to: Float) { place = to.coerceIn(0f, end) }

    /** Time and place change in one flight; far ways rise, so that one sees over what one flies. */
    fun fly(year: Int, lon: Float, my: Float, near: Float = min(span, 46f)) {
        hold(); rest(); while (x - lon > 180f) x -= 360f; while (lon - x > 180f) x += 360f; val toPlace = AtlasTime.place(year.toFloat()).coerceIn(0f, end)
        val p0 = place; val x0 = x; val y0 = y; val s0 = span
        fun there(t: Float) {
            val up = sin(t * Math.PI.toFloat()); val far = min(1f, (abs(lon - x0) + abs(my - y0)) / 90f)
            place = p0 + (toPlace - p0) * t; span = (s0 + (near - s0) * t) * (1f + 1.1f * far * up)
            x = x0 + (lon + aside / 2 / scale - x0) * t; y = y0 + (my + covered / 2 / scale - y0) * t; keep()
        }
        if (still || wide <= 0f) { there(1f); return }
        flight = scope.launch { animate(0f, 1f, animationSpec = tween(1150, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { t, _ -> there(t) } }
    }
    /** So far away that the whole earth is a ball. */
    fun globe() { hold(); val to = AtlasBall.FAR * 0.9f * max(1f, wide / max(high, 1f)); flight = scope.launch { val from = span; if (still) { span = to; keep() } else animate(0f, 1f, animationSpec = tween(1400, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { t, _ -> span = from + (to - from) * t; keep() } } }
    /** The ball turns by itself, slowly, as long as nobody touches it. */
    suspend fun drift() { var last = withFrameNanos { it }; while (round >= 1f) withFrameNanos { t -> if (flight?.isActive != true && chosen == null) { x += 2.2f * ((t - last) / 1e9f).coerceIn(0f, 0.1f); keep() }; last = t } }
    fun show(c: AtlasCard) { chosen = c; fly(c.year, c.x, c.y) }
    fun show(i: Int) { val f = finds ?: return; chosen = null; find = i; onRead(null, i); fly(f.year(i), f.lon[i], f.y[i], min(span, 30f)) }
    /** The next halt: near enough to see where it is, far enough to see where one came from. */
    fun visit(j: app.relay.core.AtlasJourney, at: Int) { val c = j.stops[at].card; val from = j.stops.getOrNull(at - 1)?.card; chosen = null; find = -1; halt = at; fly(c.year, c.x, c.y, if (from == null) 40f else (1.5f * max(away(from.x, c.x), abs(from.y - c.y))).coerceIn(16f, 74f)) }

    companion object { /** The closest look, in degrees over the narrower side. */ const val LEAST = 7f
        private val TOP = AtlasMap.y(68f); private val LOW = AtlasMap.y(-58f)
        /** Steps of the wheel in a second. */ private val PACES = floatArrayOf(22f, 55f, 130f) }
}

/** Of a shape from [from] to [to]: how strong it is at [place], coming and going softly. */
internal fun strength(place: Float, from: Int, to: Int): Float {
    val a = AtlasTime.place(from.toFloat()); val b = AtlasTime.place(to.toFloat()); val soft = min(9f, max(1.5f, (b - a) / 3))
    return min((place - a) / soft + 0.5f, (b - place) / soft + 0.5f).coerceIn(0f, 1f)
}

/** The knots that are in sight now. Filled anew while drawing, without making anything. */
internal class AtlasSeen {
    val card = arrayOfNulls<AtlasCard>(MOST); val x = FloatArray(MOST); val y = FloatArray(MOST); val near = FloatArray(MOST); val more = IntArray(MOST); var n = 0
    private val order = IntArray(TAKEN); private val away = FloatArray(TAKEN)

    fun look(d: AtlasDesk, dp: Float, hidden: Boolean) {
        n = 0; if (hidden) return; val b = d.ball()
        val all = d.atlas.cards; val now = d.place; var lo = 0; var hi = all.size
        while (lo < hi) { val m = (lo + hi) ushr 1; if (all[m].at < now - REACH) lo = m + 1 else hi = m }
        var many = 0; var i = lo
        while (i < all.size && all[i].at <= now + REACH) { // the nearest in time first
            val a = if (all[i] === d.chosen) -1f else abs(all[i].at - now); var k = min(many, TAKEN - 1); if (many < TAKEN || a < away[TAKEN - 1]) { while (k > 0 && away[k - 1] > a) { away[k] = away[k - 1]; order[k] = order[k - 1]; k-- }; away[k] = a; order[k] = i; if (many < TAKEN) many++ }; i++
        }
        for (q in 0 until many) {
            val c = all[order[q]]; if (!b.seen(c.x, c.y) || b.front < 0.3f) continue; val px = b.x; val py = b.y; if (px < -20 * dp || py < -20 * dp || px > d.wide + 20 * dp || py > d.high + 20 * dp) continue
            var by = -1; for (j in 0 until n) if (abs(x[j] - px) < 30 * dp && abs(y[j] - py) < 30 * dp) { by = j; break }
            if (by >= 0) { more[by]++; continue }
            if (n == MOST) return
            card[n] = c; x[n] = px; y[n] = py; near[n] = 1f - (max(0f, away[q]) / REACH).let { it * it }; more[n] = 0; n++
        }
    }
    fun hit(p: Offset, dp: Float): Int { var best = -1; var far = 30 * dp; for (i in 0 until n) { val d = (Offset(x[i], y[i]) - p).getDistance(); if (d < far) { far = d; best = i } }; return best }
    /** What hangs at one knot: everything of this time that lies so close to it. */
    fun at(i: Int, d: AtlasDesk, dp: Float): List<AtlasCard> { val px = x[i]; val py = y[i]; val b = d.ball(); return d.atlas.cards.filter { abs(it.at - d.place) <= REACH && b.seen(it.x, it.y) && abs(b.x - px) < 30 * dp && abs(b.y - py) < 30 * dp } }
    companion object { const val MOST = 60; private const val TAKEN = 160; /** So near in time a knot is seen, in steps of the wheel. */ const val REACH = 46f }
}

/** Letters on the map are measured once and drawn often. */
private class AtlasLetters(private val ruler: TextMeasurer, private val most: Int) {
    private val realms = HashMap<String, TextLayoutResult>(); private val cards = HashMap<String, TextLayoutResult>()
    fun realm(name: String) = realms.getOrPut(name) { ruler.measure(name, Type.labelSmall, maxLines = 1, softWrap = false) }
    fun card(c: AtlasCard) = cards.getOrPut(c.id) { ruler.measure(c.title, Type.caption, maxLines = 2, overflow = TextOverflow.Ellipsis, constraints = Constraints(maxWidth = most)) }
}

/** Where letters stand already, so that no two lie over each other. Filled anew while drawing, without making anything. */
private class AtlasRoom {
    private val box = FloatArray(4 * MOST); var n = 0; private set
    fun clear() { n = 0 }
    fun take(x: Float, y: Float, w: Float, h: Float) { if (n == MOST) return; box[4 * n] = x; box[4 * n + 1] = y; box[4 * n + 2] = x + w; box[4 * n + 3] = y + h; n++ }
    /** [own]: the knot these letters belong to, or -1. */
    fun free(x: Float, y: Float, w: Int, h: Int, seen: AtlasSeen, own: Int, dp: Float): Boolean {
        if (n == MOST) return false
        for (j in 0 until n) if (x < box[4 * j + 2] && x + w > box[4 * j] && y < box[4 * j + 3] && y + h > box[4 * j + 1]) return false
        for (j in 0 until seen.n) if (j != own && seen.near[j] > 0.3f && seen.x[j] + 11 * dp > x && seen.x[j] - 11 * dp < x + w && seen.y[j] + 11 * dp > y && seen.y[j] - 11 * dp < y + h) return false
        return true
    }
    private companion object { const val MOST = 40 }
}

/** The threads of the map's cloth, one tile of them. */
private fun weave(px: Int, c: Color): ImageBitmap {
    val n = px.coerceAtLeast(2) * 2; val a = c.copy(alpha = 0.055f).toArgb(); val b = c.copy(alpha = 0.02f).toArgb()
    return android.graphics.Bitmap.createBitmap(IntArray(n * n) { i -> val x = i % n; val y = i / n; val over = (x < n / 2) == (y < n / 2); if (over && y % (n / 2) == 0 || !over && x % (n / 2) == 0) a else if (over) b else 0 }, n, n, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** [hidden]: no knots, as while a year is guessed; [mark]: only this one place then. */
@Composable
internal fun AtlasMapView(d: AtlasDesk, modifier: Modifier = Modifier, hidden: Boolean = false, mark: AtlasCard? = null, onMany: (List<AtlasCard>) -> Unit, onEmpty: () -> Unit) {
    val c = Ui.c; val dp = LocalDensity.current.density; val context = LocalContext.current; val seen = remember { AtlasSeen() }; val glow = remember { AtlasGlow() }
    val world by produceState<AtlasSea?>(null, c.dark) { value = AtlasStore.world(context, c) }
    var sharp by remember(c.dark) { mutableStateOf<AtlasSea?>(null) }
    LaunchedEffect(d, c.dark) {
        snapshotFlow { floatArrayOf(d.x, d.y, d.scale, d.wide, d.high) }.distinctUntilChanged { a, b -> a.contentEquals(b) }.collectLatest { v ->
            if (v[3] <= 0f || d.round > 0f) return@collectLatest // the ball has pieces of its own
            val s = sharp; val w = v[3] / v[2]; val h = v[4] / v[2]; val fits = s != null && s.left <= v[0] - w / 2 && s.top <= v[1] - h / 2 && s.left + s.wide >= v[0] + w / 2 && s.top + s.high >= v[1] + h / 2
            val same = s != null && abs(s.fine / (v[2] * share(v[3], v[4])) - 1f) < 0.04f
            if (fits && same) return@collectLatest
            if (fits && s!!.fine > v[2] * share(v[3], v[4]) * 0.55f) kotlinx.coroutines.delay(140) // it still looks well: first let the finger come to rest
            val f = v[2] * share(v[3], v[4])
            sharp = withContext(kotlinx.coroutines.Dispatchers.Default) { AtlasSea.draw(d.kept.lines, v[0] - w * 0.7f, v[1] - h * 0.7f, w * 1.4f, h * 1.4f, f, dp * share(v[3], v[4]), c) }
        }
    }
    val many = rememberUpdatedState(onMany); val empty = rememberUpdatedState(onEmpty)
    val told by remember(d, hidden) { derivedStateOf { if (hidden) "The map of ${AtlasTime.words(d.year)}" else "The map of ${AtlasTime.words(d.year)}." + d.atlas.realms.filter { d.year in it.from until it.to }.map { it.name }.distinct().take(12).let { if (it.isEmpty()) "" else " Realms: ${it.joinToString()}." } + d.atlas.cards.filter { abs(it.at - d.place) < AtlasSeen.REACH / 2 }.take(6).let { if (it.isEmpty()) "" else " Near in time: ${it.joinToString { k -> k.title }}." } } }
    Box(modifier.clipToBounds().onSizeChanged { d.sized(it.width.toFloat(), it.height.toFloat()) }
        .semantics { contentDescription = told; customActions = listOf(CustomAccessibilityAction("Closer") { d.closer(1.8f); true }, CustomAccessibilityAction("Further away") { d.closer(1 / 1.8f); true }) }
        .pointerInput(d, hidden) { hands(d, seen, glow, dp, hidden, { many.value(it) }, { empty.value() }) }) {
        val globe by remember(d) { derivedStateOf { d.round >= 1f } }; val still = Ui.still; LaunchedEffect(d, globe, still) { if (globe && !still) { kotlinx.coroutines.delay(1_500); d.drift() } }
        AtlasCloth(d, { sharp }, { world }, c, dp)
        AtlasWays(d, c, dp)
        d.pin?.let { p -> Canvas(Modifier.fillMaxSize()) { val b = d.ball(); if (b.seen(p.x, p.y)) { val at = Offset(b.x, b.y); drawCircle(c.scrim, 15 * dp, at, alpha = 0.16f); drawLine(c.text, at, at - Offset(0f, 26 * dp), 2.4f * dp, StrokeCap.Round); knot(at - Offset(0f, 28 * dp), 9 * dp, c.dyes[0].solid, c, 1f, Stroke(2f * dp, cap = StrokeCap.Round), dp) } } }
        if (d.journey == null) { AtlasLights(d, glow, c, dp, hidden); AtlasKnots(d, seen, c, dp, hidden, mark) } else AtlasThread(d, c, dp)
    }
}

/** A picture larger than about four million points would cost too much; it is drawn a little coarser then. */
private fun share(w: Float, h: Float) = min(1f, kotlin.math.sqrt(4_000_000f / (w * h * 1.96f)))

/** One finger moves the map and lets it glide, two change its size, a tap touches a knot, two quick taps come closer. */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.hands(d: AtlasDesk, seen: AtlasSeen, glow: AtlasGlow, dp: Float, hidden: Boolean, onMany: (List<AtlasCard>) -> Unit, onEmpty: () -> Unit) {
    var lastTap = 0L; var lastAt = Offset.Zero
    awaitEachGesture {
        val down = awaitFirstDown(); d.hold(); val speed = VelocityTracker(); var moved = false; var two = false; var way = Offset.Zero; var end = down.uptimeMillis
        do {
            val e = awaitPointerEvent(); val pan = e.calculatePan(); val zoom = e.calculateZoom(); way += pan
            if (e.changes.count { it.pressed } > 1) two = true
            if (!moved && (two || way.getDistance() > viewConfiguration.touchSlop)) moved = true
            if (moved) { if (zoom != 1f) d.pinch(e.calculateCentroid(), zoom); if (pan != Offset.Zero) d.drag(pan); e.changes.forEach { if (it.positionChanged()) it.consume() } }
            e.changes.firstOrNull { it.id == down.id }?.let { speed.addPosition(it.uptimeMillis, it.position); end = it.uptimeMillis }
        } while (e.changes.any { it.pressed })
        if (moved) { if (!two) { val v = speed.calculateVelocity(); d.fling(Offset(v.x, v.y)) } } else if (d.asking) d.ball().back(down.position.x, down.position.y)?.let { d.pin = it } else {
            val i = if (hidden || d.journey != null) -1 else seen.hit(down.position, dp); val g = if (hidden || i >= 0 || d.journey != null) -1 else glow.hit(down.position, dp)
            if (i >= 0) { val all = seen.at(i, d, dp); if (all.size > 1) onMany(all) else seen.card[i]?.let { d.show(it) } }
            else if (g >= 0) d.show(g)
            else if (end - lastTap < 320 && (lastAt - down.position).getDistance() < 40 * dp) { d.pinch(down.position, 1.9f); lastTap = 0 } else { lastTap = end; lastAt = down.position; onEmpty() }
        }
    }
}

@Composable
private fun AtlasCloth(d: AtlasDesk, sharp: () -> AtlasSea?, world: () -> AtlasSea?, c: Palette, dp: Float) {
    val context = LocalContext.current
    val filters = remember(c) { c.dyes.map { ColorFilter.tint(it.solid) } }; val threads = remember(c, dp) { ShaderBrush(ImageShader(weave((1.6f * dp).roundToInt(), c.text), TileMode.Repeated, TileMode.Repeated)) }
    val tile = 2 * (1.6f * dp).roundToInt().coerceAtLeast(2).toFloat()
    val bend = remember(c) { AtlasBend(c) }; val pieces by produceState<AtlasPieces?>(null, c.dark) { value = AtlasStore.pieces(context, c) }
    Canvas(Modifier.fillMaxSize()) {
        if (d.round > 0f) { val b = d.ball(); night(b, d.x, dp); ball(d, b, pieces, bend, c, if (c.dark) 0.62f else 0.5f); dusk(b, c); return@Canvas }
        drawRect(c.surface)
        realms(d, filters, if (c.dark) 0.62f else 0.5f)
        val s = sharp(); val w = world()
        val whole = s != null && d.sx(s.left) <= 1f && d.sy(s.top) <= 1f && d.sx(s.left + s.wide) >= size.width - 1f && d.sy(s.top + s.high) >= size.height - 1f
        if (s != null) { if (!whole && w != null) clipRect(d.sx(s.left), d.sy(s.top), d.sx(s.left + s.wide), d.sy(s.top + s.high), ClipOp.Difference) { sea(d, w) }; sea(d, s) } else if (w != null) sea(d, w) else drawRect(c.dyes[4].tint)
        // Beyond the poles there is only cloth.
        val top = d.sy(AtlasMap.NORTH); val low = d.sy(AtlasMap.SOUTH); if (top > 0) drawRect(c.dyes[4].tint, Offset.Zero, androidx.compose.ui.geometry.Size(size.width, top)); if (low < size.height) drawRect(c.dyes[4].tint, Offset(0f, low), androidx.compose.ui.geometry.Size(size.width, size.height - low))
        val ox = d.sx(0f) % tile; val oy = d.sy(0f) % tile
        translate(ox, oy) { drawRect(threads, Offset(-tile, -tile), androidx.compose.ui.geometry.Size(size.width + 2 * tile, size.height + 2 * tile)) }
    }
}

private fun DrawScope.realms(d: AtlasDesk, filters: List<ColorFilter>, most: Float) {
    val all = d.kept.realms
    for (i in all.indices) { val r = all[i]; val a = strength(d.place, r.shape.from, r.shape.to); if (a <= 0f) continue
        val x = d.sx(r.left); val y = d.sy(r.top); val w = r.wide * d.scale; val h = r.high * d.scale; if (x > size.width || y > size.height || x + w < 0 || y + h < 0) continue
        drawImage(r.image, dstOffset = IntOffset(x.roundToInt(), y.roundToInt()), dstSize = IntSize(w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1)), alpha = a * most, colorFilter = filters[r.shape.dye]) }
}

private fun DrawScope.sea(d: AtlasDesk, s: AtlasSea) {
    val x = d.sx(s.left).roundToInt(); val y = d.sy(s.top).roundToInt()
    drawImage(s.image, dstOffset = IntOffset(x, y), dstSize = IntSize((s.image.width / s.fine * d.scale).roundToInt().coerceAtLeast(1), (s.image.height / s.fine * d.scale).roundToInt().coerceAtLeast(1)))
}

/** The ways of trade: a thread, and stitches that run along it. They run only while one is in sight and movement is wanted. */
@Composable
private fun AtlasWays(d: AtlasDesk, c: Palette, dp: Float) {
    var run by remember { mutableFloatStateOf(0f) }; val still = Ui.still
    val any by remember(d) { derivedStateOf { d.kept.ways.any { strength(d.place, it.shape.from, it.shape.to) > 0f } } }
    LaunchedEffect(any, still) { if (any && !still) { var last = withFrameNanos { it }; while (true) withFrameNanos { t -> run = (run + ((t - last) / 1e9f).coerceIn(0f, 0.1f) * 0.9f) % 1f; last = t } } }
    val path = remember { Path() }; val thread = c.dyes[1].solid; val light = c.surface
    val thick = remember(dp) { Stroke(2.6f * dp, cap = StrokeCap.Round) }; val under = remember(dp) { Stroke(5f * dp, cap = StrokeCap.Round) }
    Canvas(Modifier.fillMaxSize()) {
        val b = d.ball()
        for (i in d.kept.ways.indices) { val w = d.kept.ways[i]; val a = strength(d.place, w.shape.from, w.shape.to); if (a <= 0f) continue
            path.rewind(); var on = false; for (k in 0 until w.at.size / 2) { if (b.seen(w.at[2 * k], w.at[2 * k + 1])) { if (on) path.lineTo(b.x, b.y) else path.moveTo(b.x, b.y); on = true } else on = false }
            drawPath(path, light, alpha = a * 0.5f, style = under); drawPath(path, thread, alpha = a, style = thick)
            val long = w.sum.last() * d.scale; val gap = max(16f * dp, long / 90f); var k = 1; var s = run * gap
            while (s < long) { val at = s / d.scale; while (k < w.sum.size - 1 && w.sum[k] < at) k++
                val part = w.sum[k] - w.sum[k - 1]; val t = if (part > 0) (at - w.sum[k - 1]) / part else 0f; val there = b.seen(w.at[2 * k - 2] + (w.at[2 * k] - w.at[2 * k - 2]) * t, w.at[2 * k - 1] + (w.at[2 * k + 1] - w.at[2 * k - 1]) * t); val x = b.x; val y = b.y
                val dx = w.at[2 * k] - w.at[2 * k - 2]; val dy = w.at[2 * k + 1] - w.at[2 * k - 1]; val l = max(1e-6f, kotlin.math.sqrt(dx * dx + dy * dy)); val f = 2.4f * dp / l
                if (there && x > -9 && y > -9 && x < size.width + 9 && y < size.height + 9) drawLine(light, Offset(x - dx * f, y - dy * f), Offset(x + dx * f, y + dy * f), 1.5f * dp, StrokeCap.Round, alpha = a); s += gap }
        }
    }
}

internal fun dyeFor(kind: Char) = when (kind) { 'P' -> 7; 'I' -> 2; 'B' -> 1; 'W' -> 5; 'R' -> 0; 'T' -> 3; else -> 4 }

@Composable
private fun AtlasKnots(d: AtlasDesk, seen: AtlasSeen, c: Palette, dp: Float, hidden: Boolean, mark: AtlasCard?) {
    val here = LocalDensity.current; val ruler = rememberTextMeasurer(0); val letters = remember(here.fontScale, here.density) { AtlasLetters(ruler, (150 * dp).roundToInt()) }
    val glow = remember(c) { Shadow(c.surface, Offset.Zero, 8f) }; val dark = remember { Shadow(app.relay.ui.Night.bg, Offset.Zero, 10f) }; val room = remember { AtlasRoom() }; val loop = remember(dp) { Stroke(2.1f * dp, cap = StrokeCap.Round) }
    Canvas(Modifier.fillMaxSize()) {
        seen.look(d, dp, hidden); val b = d.ball(); var tx = 0f; var ty = 0f; if (hidden && mark != null) { b.put(mark.x, mark.y); tx = b.x; ty = b.y }
        val night = b.round > 0.5f; val ink = if (night) app.relay.ui.Night.text else c.text; val halo = if (night) dark else glow
        // Over the lit land of the ball light letters need something dark behind them.
        fun behind(x: Float, y: Float, w: Int, h: Int, a: Float) { if (night) drawRoundRect(app.relay.ui.Night.bg, Offset(x - 5 * dp, y - 1 * dp), androidx.compose.ui.geometry.Size(w + 10 * dp, h + 2 * dp), androidx.compose.ui.geometry.CornerRadius(7 * dp), alpha = 0.66f * a) }
        for (i in seen.n - 1 downTo 0) { val k = seen.card[i]!!; val on = k === d.chosen; val at = Offset(seen.x[i], seen.y[i]); val r = dp * (if (on) 13f else 6.5f + 4f * seen.near[i])
            if (on && d.aside > 0f) drawLine(c.dyes[dyeFor(k.kind)].solid, at, Offset(size.width - d.aside, at.y), 2 * dp, StrokeCap.Round)
            if (on && d.covered > 0f) drawLine(c.dyes[dyeFor(k.kind)].solid, at, Offset(size.width / 2, size.height - d.covered), 2 * dp, StrokeCap.Round) // the card hangs from its knot
            if (seen.more[i] > 0) knot(at + Offset(5 * dp, -4 * dp), r, c.lineStrong, c, 0.7f * seen.near[i], loop, dp)
            knot(at, r, c.dyes[dyeFor(k.kind)].solid, c, if (on) 1f else 0.25f + 0.75f * seen.near[i], loop, dp) }
        if (hidden && mark != null) knot(Offset(tx, ty), 13 * dp, c.dyes[0].solid, c, 1f, loop, dp)
        room.clear(); if (hidden && mark != null) room.take(tx - 14 * dp, ty - 14 * dp, 28 * dp, 28 * dp)
        for (i in 0 until seen.n) { if (room.n == 8) break; val k = seen.card[i]!!; if (seen.near[i] < 0.35f || k === d.chosen && (d.covered > 0f || d.aside > 0f)) continue
            val t = letters.card(k); val w = t.size.width; val h = t.size.height; var x = seen.x[i] + 14 * dp; if (x + w > size.width - d.aside - 4 * dp) x = seen.x[i] - 14 * dp - w; val y = seen.y[i] - h / 2; if (x < 0 || y < 0 || y + h > size.height - d.covered) continue
            if (!room.free(x, y, w, h, seen, i, dp)) continue
            room.take(x, y, w.toFloat(), h.toFloat()); behind(x, y, if (night) (0 until t.lineCount).maxOf { t.getLineRight(it) }.roundToInt() else w, h, seen.near[i]); drawText(t, ink, Offset(x, y), alpha = seen.near[i], shadow = halo) }
        // The names of the realms take what room is left: in the middle, or a line above or below it.
        for (i in d.kept.realms.indices) { val q = d.kept.realms[i]; val a = strength(d.place, q.shape.from, q.shape.to); if (a < 0.3f) continue
            b.put(q.midX, q.midY); val front = b.front; if (front < 0.5f) continue; val mx = b.x; val my = b.y; if (mx < 0 || my < 0 || mx > size.width - d.aside || my > size.height - d.covered) continue
            val t = letters.realm(q.shape.name); val w = t.size.width; val h = t.size.height; if (q.room * d.scale < w * 0.72f) continue
            for (k in 0..4) { val x = mx - w / 2; val y = my - h / 2 + h * 1.15f * (if (k % 2 == 1) -(k + 1) / 2 else k / 2); if (kotlin.math.abs(y + h / 2 - my) > q.high * d.scale * 0.5f || !room.free(x, y, w, h, seen, -1, dp)) continue
                room.take(x, y, w.toFloat(), h.toFloat()); behind(x, y, w, h, 0.82f * a * front); drawText(t, ink, Offset(x, y), alpha = 0.82f * a * front, shadow = halo); break } }
    }
}

/** Two loops drawn into each other, as a thread is tied. */
internal fun DrawScope.knot(at: Offset, r: Float, dye: Color, c: Palette, alpha: Float, loop: Stroke, dp: Float) {
    drawCircle(c.scrim, r + 1.5f * dp, at + Offset(0f, 1.5f * dp), alpha = 0.2f * alpha)
    drawCircle(c.surface, r + 1.5f * dp, at, alpha = alpha); drawCircle(dye, r, at, alpha = alpha)
    val s = androidx.compose.ui.geometry.Size(r * 1.05f, r * 0.8f)
    drawArc(c.surface, 40f, 280f, false, Offset(at.x - r * 0.72f, at.y - r * 0.4f), s, alpha = alpha * 0.9f, style = loop)
    drawArc(c.surface, 220f, 280f, false, Offset(at.x - r * 0.33f, at.y - r * 0.4f), s, alpha = alpha * 0.9f, style = loop)
}
