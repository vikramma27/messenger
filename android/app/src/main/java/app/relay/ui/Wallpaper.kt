package app.relay.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Secrets
import app.relay.core.Theme
import app.relay.graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** The cloths a chat can lie on, drawn here from threads; or the person's own photo. [tile]: one repeat, in dp. */
enum class Wallcloth(val title: String, val tile: Float) {
    NONE("None", 0f), PLAIN("Plain weave", 8f), TWILL("Twill", 12f), BASKET("Basket", 16f), STITCH("Running stitch", 20f), KNOTS("Knots", 96f), PHOTO("Your photo", 0f)
}

/** The wallpaper of one chat, or of all chats ([key] ""). [version] changes with every new photo. */
data class Wall(val weave: Wallcloth, val version: Int = 0)

/** The words on a wallpaper and the contrast each must keep: 4.5:1, for every word that has it on the plain ground. */
internal fun inks(c: Palette, ground: Color): List<Color> = (listOf(c.text, c.text2) + c.dyes.map { it.solid }).filter { contrast(it, ground) >= 4.5f }

private val LINEAR = FloatArray(256) { i -> val v = i / 255f; if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f) }
private fun lum(r: Int, g: Int, b: Int) = 0.2126f * LINEAR[r] + 0.7152f * LINEAR[g] + 0.0722f * LINEAR[b]
private fun lum(c: Color) = c.toArgb().let { lum(it shr 16 and 255, it shr 8 and 255, it and 255) }
private fun ratio(a: Float, b: Float) = (max(a, b) + 0.05f) / (min(a, b) + 0.05f)

/** WCAG contrast of two opaque colours. */
fun contrast(a: Color, b: Color) = ratio(lum(a), lum(b))

/** [top] at [alpha] over [under], as the screen mixes them. */
internal fun over(top: Color, alpha: Float, under: Color) = Color(top.red * alpha + under.red * (1 - alpha), top.green * alpha + under.green * (1 - alpha), top.blue * alpha + under.blue * (1 - alpha))

/** How strong [pattern] may lie on [ground], at most [most], so that every ink keeps 4.5:1. */
internal fun strength(ground: Color, pattern: Color, inks: List<Color>, most: Float): Float {
    // A little to spare: the screen rounds every colour to whole steps.
    fun ok(a: Float) = over(pattern, a, ground).let { p -> inks.all { contrast(it, p) >= 4.6f } }
    if (ok(most)) return most
    var lo = 0f; var hi = most
    repeat(18) { val m = (lo + hi) / 2; if (ok(m)) lo = m else hi = m }
    return lo
}

/**
 * One repeat of a cloth on [ground]: the threads in the chat's [dye], as strong as the words allow, each with a light edge
 * (on a light page) or a shadow (on a dark one) that only moves away from the words. Drawn once; the screen repeats it.
 */
internal fun clothTile(w: Wallcloth, ground: Color, dye: Color, inks: List<Color>, density: Float): ImageBitmap {
    val px = (w.tile * density).roundToInt().coerceAtLeast(2)
    val light = lum(ground) > 0.4f
    val edge = if (light) Color.White else Color.Black
    val a = strength(ground, dye, inks, if (light) 0.16f else 0.22f)
    val b = strength(ground, edge, inks, if (light) 0.7f else 0.5f)
    val out = ImageBitmap(px, px)
    val d = Density(density)
    CanvasDrawScope().draw(d, LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(out), Size(px.toFloat(), px.toFloat())) {
        drawRect(ground)
        val shift = 0.7.dp.toPx()
        layer(b) { motif(w, edge, Offset(shift, shift)) }
        layer(a) { motif(w, dye, Offset.Zero) }
    }
    Walls.built++
    return out
}

/** Everything in [block] blends as one, at [alpha]: where two threads cross, they are not twice as strong. */
private fun DrawScope.layer(alpha: Float, block: DrawScope.() -> Unit) {
    drawIntoCanvas { it.saveLayer(Rect(Offset.Zero, size), Paint().apply { this.alpha = alpha }) }
    block()
    drawIntoCanvas { it.restore() }
}

/** The threads of one repeat, drawn also across its edges so that the repeats meet without a seam. */
private fun DrawScope.motif(w: Wallcloth, color: Color, shift: Offset) {
    val t = size.width
    val u = t / w.tile // one dp of the tile
    for (dx in -1..1) for (dy in -1..1) translate(dx * t + shift.x, dy * t + shift.y) {
        val round = Stroke(1.3f * u, cap = StrokeCap.Round)
        fun line(x0: Float, y0: Float, x1: Float, y1: Float, width: Float = 1.3f) = drawLine(color, Offset(x0 * u, y0 * u), Offset(x1 * u, y1 * u), width * u, StrokeCap.Round)
        when (w) {
            // Warp over weft, weft over warp: a short float in each of four cells.
            Wallcloth.PLAIN -> { line(0.9f, 2f, 3.1f, 2f); line(4.9f, 6f, 7.1f, 6f); line(6f, 0.9f, 6f, 3.1f); line(2f, 4.9f, 2f, 7.1f) }
            // Floats that step one thread each row: diagonal ribs.
            Wallcloth.TWILL -> for (c in 0..6) { val k = c * 4f; for (i in 0..2) { val y0 = i * 4f + 0.8f; val y1 = i * 4f + 3.2f; line(k - y0, y0, k - y1, y1, 1.2f) } }
            // Pairs of threads that turn every square.
            Wallcloth.BASKET -> { for (y in listOf(2.5f, 5.5f)) line(1.2f, y, 6.8f, y); for (x in listOf(10.5f, 13.5f)) line(x, 1.2f, x, 6.8f); for (x in listOf(2.5f, 5.5f)) line(x, 9.2f, x, 14.8f); for (y in listOf(10.5f, 13.5f)) line(9.2f, y, 14.8f, y) }
            // A hand's stitches, row against row.
            Wallcloth.STITCH -> { line(2f, 5f, 8f, 5f, 1.6f); line(12f, 5f, 18f, 5f, 1.6f); line(7f, 15f, 13f, 15f, 1.6f); line(17f, 15f, 23f, 15f, 1.6f); line(-3f, 15f, 3f, 15f, 1.6f) }
            // The knot of the mark, tied here and there on a loose thread.
            Wallcloth.KNOTS -> {
                for ((cx, cy) in listOf(26f to 30f, 74f to 78f)) Knot.running(cx * u, cy * u, 2.6f * u, 1.3f * u, (cx - 16f) * u, (cx + 16f) * u).whole.forEach { drawPath(it, color, style = round) }
                val p = Path().apply { moveTo(0f, 54f * u); for (i in 1..24) { val x = i * 4f; lineTo(x * u, (54f + 3f * sin(x / 96f * 2 * PI.toFloat())) * u) } }
                drawPath(p, color.copy(alpha = 0.5f), style = Stroke(1f * u, cap = StrokeCap.Round, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(2f * u, 4f * u))))
            }
            Wallcloth.NONE, Wallcloth.PHOTO -> Unit
        }
    }
}

/**
 * The person's photo, cut to the page and softened under the ground until every pixel keeps 4.5:1 with every ink;
 * at night it is darkened first. [w] x [h] pixels.
 */
internal fun veiled(src: Bitmap, w: Int, h: Int, ground: Color, inks: List<Color>, night: Boolean): Bitmap {
    val out = Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val scale = max(out.width / src.width.toFloat(), out.height / src.height.toFloat())
    val sw = out.width / scale; val sh = out.height / scale
    val from = android.graphics.Rect(((src.width - sw) / 2).roundToInt(), ((src.height - sh) / 2).roundToInt(), ((src.width + sw) / 2).roundToInt(), ((src.height + sh) / 2).roundToInt())
    android.graphics.Canvas(out).drawBitmap(src, from, android.graphics.Rect(0, 0, out.width, out.height), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
    val px = IntArray(out.width * out.height)
    out.getPixels(px, 0, out.width, 0, 0, out.width, out.height)
    val g = ground.toArgb(); val gr = g shr 16 and 255; val gg = g shr 8 and 255; val gb = g and 255
    val dim = if (night) 0.6f else 1f
    val targets = inks.map(::lum)
    fun mix(p: Int, v: Float): Int {
        fun ch(x: Int, y: Int) = ((x * dim) * (1 - v) + y * v).roundToInt().coerceIn(0, 255)
        return (255 shl 24) or (ch(p shr 16 and 255, gr) shl 16) or (ch(p shr 8 and 255, gg) shl 8) or ch(p and 255, gb)
    }
    fun ok(p: Int) = lum(p shr 16 and 255, p shr 8 and 255, p and 255).let { l -> targets.all { ratio(it, l) >= 4.5f } }
    // The darkest and the lightest pixels decide; the search looks at a sample, the end checks every pixel.
    val sample = px.filterIndexed { i, _ -> i % 7 == 0 }
    var lo = 0.3f; var hi = 1f
    if (sample.all { ok(mix(it, lo)) }) hi = lo else repeat(16) { val m = (lo + hi) / 2; if (sample.all { ok(mix(it, m)) }) hi = m else lo = m }
    var v = hi
    while (v < 1f && px.any { !ok(mix(it, v)) }) v = (v + 0.02f).coerceAtMost(1f)
    for (i in px.indices) px[i] = mix(px[i], v)
    out.setPixels(px, 0, out.width, 0, 0, out.width, out.height)
    return out
}

/** Which wallpaper each chat has on this phone, and the photos, sealed with this phone's key. */
class Walls(private val c: Context, private val secrets: Secrets) {
    private val prefs = c.getSharedPreferences("wallpaper", Context.MODE_PRIVATE)
    private val dir = File(c.filesDir, "wallpaper")
    /** By chat id; "" is for all chats. */
    val choice = MutableStateFlow(read())

    private fun read(): Map<String, Wall> = prefs.all.mapNotNull { (k, v) -> (v as? String)?.let { s -> runCatching { Wall(Wallcloth.valueOf(s.substringBefore(':')), s.substringAfter(':', "0").toInt()) }.getOrNull()?.let { k to it } } }.toMap()

    /** What [chat] shows: its own, or the one for all chats. The second value says whose photo it is. */
    fun of(chat: String): Pair<Wall, String>? = choice.value[chat]?.let { it to chat } ?: choice.value[""]?.let { it to "" }

    private fun file(key: String) = File(dir, java.security.MessageDigest.getInstance("SHA-256").digest("wall:$key".toByteArray()).take(12).joinToString("") { "%02x".format(it) })

    suspend fun set(key: String, weave: Wallcloth, photo: Bitmap?) = withContext(Dispatchers.IO) {
        var version = choice.value[key]?.version ?: 0
        if (weave == Wallcloth.PHOTO && photo != null) {
            dir.mkdirs()
            val o = ByteArrayOutputStream(); photo.compress(Bitmap.CompressFormat.JPEG, 86, o)
            // Written aside first: a full phone leaves the old wallpaper whole, and the person is told.
            val f = file(key); val next = File(dir, f.name + ".new")
            try { next.writeBytes(secrets.seal(o.toByteArray())); if (!next.renameTo(f)) { f.delete(); check(next.renameTo(f)) { "full" } } } catch (x: Exception) { next.delete(); throw x }
            version++
        } else if (weave != Wallcloth.PHOTO) file(key).delete()
        prefs.edit().putString(key, "${weave.name}:$version").apply()
        choice.value += key to Wall(weave, version)
    }

    suspend fun clear(key: String) = withContext(Dispatchers.IO) { file(key).delete(); prefs.edit().remove(key).apply(); choice.value -= key }

    suspend fun photo(key: String): Bitmap? = withContext(Dispatchers.IO) { runCatching { decode(secrets.open(file(key).readBytes()), DOTS) }.getOrNull() }

    /** A photo the person chose, made small enough for a page. */
    suspend fun take(u: Uri): Bitmap? = withContext(Dispatchers.IO) { runCatching { decode({ c.contentResolver.openInputStream(u) ?: throw java.io.IOException() }, 1600) }.getOrNull() }

    companion object {
        @Volatile private var one: Walls? = null
        /** How often a cloth was drawn: once per look and size, never while a chat scrolls. */
        @Volatile var built = 0
        fun of(c: Context): Walls { val x = c.applicationContext; return one?.takeIf { it.c === x } ?: synchronized(this) { one?.takeIf { it.c === x } ?: Walls(x, x.graph.secrets).also { one = it } } }
    }
}

@Composable
fun rememberWalls(): Walls { val c = LocalContext.current; return remember { Walls.of(c) } }

/** The background of a conversation, fixed while the messages move over it. */
@Composable
fun ChatWallpaper(chat: String, modifier: Modifier) {
    val walls = rememberWalls()
    val all by walls.choice.collectAsStateWithLifecycle()
    val (wall, key) = remember(all, chat) { walls.of(chat) } ?: return
    val photo by produceState<Bitmap?>(null, wall, key) { value = if (wall.weave == Wallcloth.PHOTO) walls.photo(key) else null }
    Cloth(wall.weave, photo, modifier)
}

/** A wallpaper on the ground of the dye in front: a woven tile repeated, or a softened photo. Its own layer, so scrolling never draws it again. */
@Composable
fun Cloth(w: Wallcloth, photo: Bitmap?, modifier: Modifier) {
    val c = Ui.c
    val ground = Ui.dye.ground
    val dye = Ui.dye.solid
    val density = LocalDensity.current.density
    val inks = remember(c, ground) { inks(c, ground) }
    when (w) {
        Wallcloth.NONE -> Unit
        Wallcloth.PHOTO -> if (photo != null) BoxWithConstraints(modifier.clearAndSetSemantics { }) {
            val wide = constraints.maxWidth; val high = constraints.maxHeight
            val soft by produceState<ImageBitmap?>(null, photo, wide, high, ground, c.dark) { value = withContext(Dispatchers.Default) { veiled(photo, wide / 2, high / 2, ground, inks, c.dark).asImageBitmap() } }
            soft?.let { Image(it, null, Modifier.fillMaxSize().graphicsLayer { }, contentScale = ContentScale.FillBounds) }
        }
        else -> {
            val brush: Brush = remember(w, ground, dye, density, inks) { ShaderBrush(ImageShader(clothTile(w, ground, dye, inks, density), TileMode.Repeated, TileMode.Repeated)) }
            Box(modifier.clearAndSetSemantics { }.graphicsLayer { }.drawBehind { drawRect(brush) })
        }
    }
}

/** The row on a chat's page ([chat]) and in Settings > Look (null) that opens the choice. */
@Composable
fun WallpaperItem(chat: String?) {
    val walls = rememberWalls()
    val all by walls.choice.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    val now = all[chat ?: ""]
    Item("Wallpaper", now?.weave?.title ?: if (chat != null) "As for all chats" else Wallcloth.NONE.title, R.drawable.ic_image) { open = true }
    if (open) WallpaperSheet(chat) { open = false }
}

/** Choose and see before setting: the cloth or photo under a few messages, by day and by night. */
@Composable
fun WallpaperSheet(chat: String?, onClose: () -> Unit) {
    val a = LocalActs.current
    val walls = rememberWalls()
    val scope = rememberCoroutineScope()
    val key = chat ?: ""
    val all by walls.choice.collectAsStateWithLifecycle()
    val start = remember { walls.choice.value[key] ?: chat?.let { walls.choice.value[""] } }
    var pick by remember { mutableStateOf(start?.weave ?: Wallcloth.NONE) }
    var fresh by remember { mutableStateOf<Bitmap?>(null) } // chosen now, not set yet
    val dark = Ui.c.dark
    var night by remember { mutableStateOf(dark) }
    val kept by produceState<Bitmap?>(null) { value = walls.choice.value[key]?.takeIf { it.weave == Wallcloth.PHOTO }?.let { walls.photo(key) } ?: if (chat != null && walls.choice.value[key] == null) walls.choice.value[""]?.takeIf { it.weave == Wallcloth.PHOTO }?.let { walls.photo("") } else null }
    val photo = fresh ?: kept
    val gallery = rememberGallery { u -> scope.launch { walls.take(u.first())?.let { fresh = it; pick = Wallcloth.PHOTO } ?: a.say("This picture cannot be opened.") } }
    val dye = if (chat != null) dyeOf(chat) else Ui.dye
    if (gallery.front) return // it lies in a window of its own; this one is there again after it
    // On a low phone the example is smaller, so that the buttons are in sight below it, or at least the wallpapers with their whole names. Where even that is not
    // enough, with large letters, it keeps its size and the sheet is pushed.
    val large = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val left = emptyHigh(5_000.dp) + 208.dp - 416.dp - 160.dp * (large - 1f)
    fun fits(room: Dp) = room.takeIf { it >= 122.dp * large }?.coerceAtMost(268.dp)
    val high = fits(left - if (chat != null && all[key] != null) 25.dp else 0.dp) ?: fits(left + 60.dp) ?: 268.dp // the second button takes 52 dp, and the line above is one shorter there
    Sheet(onClose) {
        Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
            Say("Wallpaper", Type.headline)
            Say(if (chat != null) "For this chat, on this phone." else "For all chats, on this phone. A chat can have its own.", Type.bodySmall, color = Ui.c.text2)
            Segment(listOf("Day", "Night"), if (night) 1 else 0) { night = it == 1 }
            AppTheme(if (night) Theme.DARK else Theme.LIGHT) {
                val d = Ui.c.dyes[Ui.c.dyes.indexOfFirst { it.name == dye.name }.coerceAtLeast(0)]
                Dyed(d) { Preview(pick, if (pick == Wallcloth.PHOTO) photo else null, high) }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 12.dp), Arrangement.spacedBy(6.dp)) {
            Wallcloth.entries.forEach { w -> Swatch(w, w == pick) { if (w == Wallcloth.PHOTO) gallery.open() else pick = w } }
        }
        Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(4.dp)) {
            Button(if (chat != null) "Set for this chat" else "Set for all chats", Modifier.fillMaxWidth(), enabled = pick != Wallcloth.PHOTO || photo != null) {
                val w = pick; val p = fresh ?: photo.takeIf { all[key]?.weave != Wallcloth.PHOTO } // the photo of all chats, now this chat's own
                scope.launch { try { walls.set(key, w, p) } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (_: Exception) { a.say("The wallpaper could not be saved. The phone may be full.") }; onClose() }
            }
            if (chat != null && all[key] != null) Button("Use the one for all chats", Modifier.fillMaxWidth(), kind = Btn.TEXT) { scope.launch { walls.clear(key); onClose() } }
        }
    }
}

/** A few messages on the wallpaper, so the choice is seen as it will be read. */
@Composable
private fun Preview(w: Wallcloth, photo: Bitmap?, high: Dp) {
    val c = Ui.c
    val dye = Ui.dye
    val room = high / LocalDensity.current.fontScale.coerceAtLeast(1f)
    Box(Modifier.fillMaxWidth().height(high).clip(Shape.l).background(dye.ground).border(1.dp, c.line, Shape.l).semantics(mergeDescendants = true) { contentDescription = "How it looks: ${w.title}" }) {
        Cloth(w, photo, Modifier.matchParentSize())
        Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
            if (room >= 204.dp) Say("TODAY", Type.labelSmall, Modifier.align(Alignment.CenterHorizontally).background(dye.ground).padding(horizontal = 10.dp), c.text2)
            if (room >= 156.dp) Say("Contact", Type.captionBold, color = dye.solid)
            Box(Modifier.widthIn(max = 230.dp).clip(Shape.l).background(dye.tint).padding(horizontal = 14.dp, vertical = 10.dp)) { Say("Are we still on for Sunday?", Type.body, color = c.text) }
            Box(Modifier.align(Alignment.End).widthIn(max = 230.dp).clip(Shape.l).background(c.bubbleOut).padding(horizontal = 14.dp, vertical = 10.dp)) { Say("Yes. Leaving at noon.", Type.body, color = c.onBubbleOut) }
            if (room >= 180.dp) Say("Contact is typing…", Type.caption, color = c.text2)
        }
    }
}

@Composable
private fun Swatch(w: Wallcloth, on: Boolean, onClick: () -> Unit) {
    val c = Ui.c
    Column(Modifier.clip(Shape.m).selectable(on, role = Role.RadioButton, onClick = onClick).padding(6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp).clip(Shape.full).background(Ui.dye.ground).border(if (on) 2.5.dp else 1.dp, if (on) c.ink else c.line, Shape.full), Alignment.Center) {
            when (w) {
                Wallcloth.PHOTO -> Glyph(R.drawable.ic_image, tint = c.text2)
                Wallcloth.NONE -> Unit
                else -> Cloth(w, null, Modifier.matchParentSize())
            }
        }
        Say(w.title, Type.caption, Modifier.widthIn(max = 72.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)), if (on) c.text else c.text2, 2, androidx.compose.ui.text.style.TextAlign.Center)
    }
}
