package app.relay.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Engine
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.Message
import java.io.ByteArrayOutputStream
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.produceState

object Cut {
    private const val SIDE = 512
    private const val RIM = 9f

    /** Takes away the empty border, sets the rest on 512 points and draws a white rim around it, like a real sticker. */
    suspend fun sticker(e: Engine, b: Bitmap): FileRow? = withContext(Dispatchers.Default) {
        val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        var l = b.width; var t = b.height; var r = -1; var d = -1
        for (y in 0 until b.height) for (x in 0 until b.width) if (px[y * b.width + x] ushr 24 > 8) { if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > d) d = y }
        if (r < 0) return@withContext null
        val w = r - l + 1; val h = d - t + 1
        val k = (SIDE - 2 * RIM - 4) / maxOf(w, h)
        val out = createBitmap((w * k + 2 * RIM + 4).toInt().coerceAtLeast(1), (h * k + 2 * RIM + 4).toInt().coerceAtLeast(1))
        val canvas = android.graphics.Canvas(out)
        val from = android.graphics.Rect(l, t, r + 1, d + 1)
        val at = RectF(RIM + 2, RIM + 2, RIM + 2 + w * k, RIM + 2 + h * k)
        val rim = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { colorFilter = PorterDuffColorFilter(android.graphics.Color.WHITE, PorterDuff.Mode.SRC_IN) }
        for (i in 0 until 24) { val q = i * Math.PI / 12; canvas.drawBitmap(b, from, RectF(at).apply { offset((RIM * cos(q)).toFloat(), (RIM * sin(q)).toFloat()) }, rim) }
        canvas.drawBitmap(b, from, at, Paint(Paint.FILTER_BITMAP_FLAG))
        val o = ByteArrayOutputStream()
        out.compress(Bitmap.CompressFormat.PNG, 100, o)
        e.media.prepare(FileKind.STICKER, "image/png", width = out.width, height = out.height) { it.write(o.toByteArray()) }
    }

    /** A photo as a sticker keeps its shape and gets round corners. */
    fun rounded(b: Bitmap): Bitmap {
        val out = createBitmap(b.width, b.height)
        val r = minOf(b.width, b.height) * 0.16f
        android.graphics.Canvas(out).drawRoundRect(0f, 0f, b.width.toFloat(), b.height.toFloat(), r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = android.graphics.BitmapShader(b, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP) })
        return out
    }
}

private class Stroke2(val color: Color, val wide: Float, val points: MutableList<Offset>)

/** Smooth through the middle of every two points, so a quick hand still gives a round line. */
private fun List<Offset>.path(k: Float): Path = Path().also { p ->
    if (isEmpty()) return@also
    p.moveTo(this[0].x * k, this[0].y * k)
    if (size == 1) p.lineTo(this[0].x * k + 0.1f, this[0].y * k)
    for (i in 1 until size) { val a = this[i - 1]; val b = this[i]; p.quadraticTo(a.x * k, a.y * k, (a.x + b.x) / 2 * k, (a.y + b.y) / 2 * k) }
    if (size > 1) p.lineTo(last().x * k, last().y * k)
}

private val INKS = listOf("Black" to Color(0xFF17150F), "White" to Color.White) + listOf("Madder", "Marigold", "Moss", "Spruce", "Woad", "Indigo", "Plum", "Rose").mapIndexed { i, n -> n to Day.dyes[i].solid }
private val PENS = listOf("Thin" to 0.012f, "Medium" to 0.03f, "Thick" to 0.07f)

/** A sheet to draw on. What comes out is a picture, or a sticker cut out around the lines. */
@Composable
fun SketchPage(chat: String) {
    val a = LocalActs.current
    val nav = LocalNav.current
    // The drawing waits through the lock, turning the phone and Android ending the app.
    val kept = rememberKept("sketch/$chat", SketchDraft.serializer()) { SketchDraft() }
    val lines = remember { mutableStateListOf<Stroke2>().also { l -> l += kept.value.lines.map { Stroke2(Color(it.color), it.wide, mutableStateListOf<Offset>().apply { addAll(it.points.chunked(2).filter { p -> p.size == 2 }.map { p -> Offset(p[0], p[1]) }) }) } } }
    var ink by remember { mutableIntStateOf(kept.value.ink) }
    var pen by remember { mutableIntStateOf(kept.value.pen) }
    androidx.compose.runtime.LaunchedEffect(Unit) { androidx.compose.runtime.snapshotFlow { SketchDraft(lines.map { l -> SketchLine(l.color.toArgb(), l.wide, l.points.flatMap { listOf(it.x, it.y) }) }, ink, pen) }.collect { kept.value = it } }
    // The other side sees a line being drawn by the thread while this page is open (only that, never the drawing).
    androidx.compose.runtime.LaunchedEffect(chat) { try { while (true) { a.chats.making(chat, app.relay.core.Writes.DRAW); kotlinx.coroutines.delay(app.relay.core.Rhythm.GAP + 100) } } finally { a.chats.typing(chat, false) } }
    var leave by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    fun out(paper: Boolean): Bitmap {
        val b = createBitmap(1080, 1080)
        val c = android.graphics.Canvas(b)
        if (paper) c.drawColor(android.graphics.Color.WHITE)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        lines.forEach { l -> p.color = l.color.toArgb(); p.strokeWidth = l.wide * 1080; c.drawPath(l.points.path(1080f).let { (it as androidx.compose.ui.graphics.AndroidPath).internalPath }, p) }
        return b
    }
    fun send(sticker: Boolean) {
        if (lines.isEmpty() || busy) return
        busy = true
        a.run({ kept.done(); nav.done(Page.Sketch(chat)) }) {
            try {
                if (sticker) { val f = Cut.sticker(engine, out(false)) ?: return@run; chats.keepSticker(engine.media.copy(f)); chats.send(chat, "", listOf(f)) }
                else chats.send(chat, "", listOf(Attach.image(engine, out(true), engine.settings.value.bestQuality, exact = true)))
            } finally { busy = false }
        }
    }
    BackHandler(lines.isNotEmpty()) { leave = true }
    val lying = low(); val night = Ui.c.dark
    var sheet by remember { mutableStateOf<Rect?>(null) } // where the paper lies, for the thread that runs to it
    @Composable fun paper(m: Modifier) = Box(m.padding(horizontal = 14.dp, vertical = 8.dp), Alignment.Center) {
        // The paper lies in a frame of linen, sewn round.
        Box(Modifier.aspectRatio(1f).clip(Shape.m).cloth(linen()).drawBehind { val i = 5.dp.toPx(); drawRoundRect(if (night) Color.Black else Color.White, Offset(i, i), Size(size.width - 2 * i, size.height - 2 * i), CornerRadius(12.dp.toPx()), Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, pathEffect = seam()), alpha = if (night) 0.45f else 0.9f) }.padding(10.dp).onGloballyPositioned { sheet = it.boundsInRoot() }, Alignment.Center) {
            Canvas(
                Modifier.fillMaxSize().clip(Shape.xs).background(Color.White).semantics { contentDescription = "Drawing sheet" }.pointerInput(ink, pen) {
                    awaitEachGesture {
                        val d = awaitFirstDown(); d.consume()
                        val l = Stroke2(INKS[ink].second, PENS[pen].second, mutableStateListOf(d.position / size.width.toFloat())); lines += l
                        while (true) {
                            val x = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break
                            if (!x.pressed) break
                            val q = x.position / size.width.toFloat()
                            if ((q - l.points.last()).getDistance() > 0.004f) l.points += Offset(q.x.coerceIn(0f, 1f), q.y.coerceIn(0f, 1f))
                            x.consume()
                        }
                    }
                },
            ) {
                lines.forEach { l -> drawPath(l.points.path(size.width), l.color, style = Stroke(l.wide * size.width, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
                if (night) drawRect(LAMP, blendMode = BlendMode.Multiply) // the paper in the light of a lamp; what is sent stays white
            }
            if (lines.isEmpty()) Say("Draw with a finger", Type.body, color = Color(0xFF6B6A72))
        }
    }
    @Composable fun tools(rows: Int) {
        val wide = (sheet?.width ?: 0f) * PENS[pen].second
        Spools(ink, wide, { sheet }, lying, rows) { ink = it }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { PENS.forEachIndexed { i, (n, w) -> Strand(n, INKS[ink].second, (sheet?.width ?: 0f) * w, pen == i, Modifier.weight(1f)) { pen = i } } }
        @Composable fun sticker(m: Modifier) = Button("Send as sticker", m, enabled = lines.isNotEmpty(), busy = busy, tight = true) { send(true) }
        @Composable fun picture(m: Modifier) = Button("Send as picture", m, Btn.TONAL, enabled = lines.isNotEmpty() && !busy, tight = true) { send(false) }
        val foot = Modifier.padding(horizontal = 16.dp, vertical = if (lying) 8.dp else 12.dp).safeBottom()
        if (LocalDensity.current.fontScale > 1.3f && !lying) Column(foot, Arrangement.spacedBy(8.dp)) { sticker(Modifier); picture(Modifier) }
        else Row(foot, Arrangement.spacedBy(10.dp)) { sticker(Modifier.weight(1f)); picture(Modifier.weight(1f)) }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar("Draw", { if (lines.isEmpty()) nav.back() else leave = true }, soft = false) {
            IconBtn(R.drawable.ic_undo, "Take the last line back", enabled = lines.isNotEmpty()) { lines.removeAt(lines.lastIndex) }
            IconBtn(R.drawable.ic_delete, "Start again", enabled = lines.isNotEmpty()) { lines.clear() }
        }
        if (lying) Row(Modifier.weight(1f).fillMaxWidth()) { paper(Modifier.weight(1f).fillMaxHeight()); Column(Modifier.width(340.dp).fillMaxHeight(), Arrangement.Center) { tools(2) } }
        else BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) { val rows = if (maxWidth < 360.dp) 2 else 1; Column(Modifier.fillMaxSize()) { paper(Modifier.weight(1f).fillMaxWidth()); tools(rows) } }
    }
    if (leave) Ask("Leave the drawing?", "It is not kept.", "Leave", no = "Keep drawing", onNo = { leave = false }) { leave = false; nav.back() }
}

/** Paper by night, as under a lamp: white would blind there. */
private val LAMP = Color(0xFFF1ECE1)

/** Unbleached linen: a little darker than the page by day, a little lighter at night. */
@Composable
private fun linen(): Color { val c = Ui.c; return if (c.dark) lerp(c.surface3, c.text, 0.16f) else lerp(c.surface3, c.surface2, 0.4f) }

/**
 * The colours are spools on one thread. From the one that is chosen its own thread runs to the paper, as thick as the pen draws ([wide]). [sheet]: where
 * the paper lies on the screen; [beside]: to the left of here, not above. Two [rows]: the thread turns round at the end of the first.
 */
@Composable
private fun Spools(ink: Int, wide: Float, sheet: () -> Rect?, beside: Boolean, rows: Int, onPick: (Int) -> Unit) {
    val c = Ui.c; val still = Ui.still; val each = INKS.size / rows
    var at by remember { mutableStateOf(Offset.Zero) }
    val run = remember { Animatable(1f) }; val was = remember { intArrayOf(ink) }
    LaunchedEffect(ink) { if (was[0] != ink) { was[0] = ink; if (!still) { run.snapTo(0f); run.animateTo(1f, tween(220, easing = Film.glide)) } } }
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp).onGloballyPositioned { at = it.positionInRoot() }.drawBehind {
        val cell = size.width / each; val high = size.height / rows
        fun spot(i: Int) = Offset(cell * (i % each + 0.5f), high * (i / each + 0.5f))
        val line = Path().apply { moveTo(-8.dp.toPx(), high / 2); lineTo(size.width - if (rows > 1) high / 2 else -8.dp.toPx(), high / 2); if (rows > 1) { val e = size.width - high / 2; cubicTo(e + high * 0.66f, high / 2, e + high * 0.66f, high * 1.5f, e, high * 1.5f); lineTo(-8.dp.toPx(), high * 1.5f) } }
        drawPath(line, c.lineStrong, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val m = spot(ink); val p = sheet()?.translate(-at)
        if (p != null) {
            val to = if (beside) Offset(p.right, m.y.coerceIn(p.top + wide, maxOf(p.top + wide, p.bottom - wide))) else Offset(m.x.coerceIn(p.left + wide, p.right - wide), p.bottom)
            val way = Path().apply { moveTo(m.x, m.y); if (beside) cubicTo(m.x + (to.x - m.x) * 0.5f, m.y, m.x + (to.x - m.x) * 0.5f, to.y, to.x, to.y) else { val d = to.y - m.y; val b = 10.dp.toPx(); cubicTo(m.x - b, m.y + d * 0.4f, to.x + b, m.y + d * 0.7f, to.x, to.y) } }
            val part = if (run.value >= 1f) way else Path().also { o -> PathMeasure().apply { setPath(way, false) }.let { it.getSegment(0f, it.length * run.value, o, true) } }
            strand(part, INKS[ink].second, wide, c.lineStrong)
        }
        INKS.forEachIndexed { i, (_, x) -> spool(spot(i), x, if (i == ink) 1.3f else 1f, if (i == ink) c.text else c.surface3, if (i == ink) c.text else c.lineStrong, c.lineStrong) }
    }) {
        repeat(rows) { r -> Row(Modifier.fillMaxWidth()) { for (i in r * each until (r + 1) * each) Box(Modifier.weight(1f).height(52.dp).clip(Shape.s).clickable(role = Role.RadioButton) { onPick(i) }.semantics { contentDescription = INKS[i].first; selected = ink == i }) } }
    }
}

/** A piece of thread in this colour, with an edge, so that white is seen on paper and black at night. */
private fun DrawScope.strand(p: Path, color: Color, w: Float, edge: Color) {
    drawPath(p, edge, style = Stroke(w + 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)); cord(p, color, w, shadow = false)
}

/** One spool seen from the side: thread between two discs. */
private fun DrawScope.spool(m: Offset, color: Color, k: Float, disc: Color, rim: Color, edge: Color) {
    val u = k * 1.dp.toPx(); val r = CornerRadius(3 * u); val body = Offset(m.x - 8 * u, m.y - 9 * u); val turns = Size(16 * u, 18 * u)
    drawRoundRect(color, body, turns, r); drawRoundRect(edge, body, turns, r, Stroke(1.dp.toPx()))
    val ply = if (color.luminance() > 0.35f) Color.Black.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.26f)
    for (y in listOf(-4f, 0f, 4f)) drawLine(ply, Offset(m.x - 7 * u, m.y + (y + 0.8f) * u), Offset(m.x + 7 * u, m.y + (y - 0.8f) * u), 1.2f * u)
    for (y in listOf(-13f, 8.5f)) { val a = Offset(m.x - 11 * u, m.y + y * u); val s = Size(22 * u, 4.5f * u); drawRoundRect(disc, a, s, CornerRadius(2 * u)); drawRoundRect(rim, a, s, CornerRadius(2 * u), Stroke(1.dp.toPx())) }
}

/** A pen: a piece of thread as thick as it draws. The chosen one lies in a sewn frame. */
@Composable
private fun Strand(name: String, color: Color, wide: Float, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = Ui.c
    Box(modifier.height(48.dp).clip(Shape.s).background(if (on) c.surface else Color.Transparent).then(if (on) Modifier.dashed(c.text, 12.dp) else Modifier).clickable(role = Role.RadioButton, onClick = onClick).semantics { contentDescription = name; selected = on }.drawBehind {
        val y = size.height / 2; val b = 5.dp.toPx(); val x = size.width * 0.24f; val e = size.width - x
        strand(Path().apply { moveTo(x, y + b / 2); cubicTo(x + (e - x) * 0.35f, y - b, x + (e - x) * 0.65f, y + b, e, y - b / 2) }, color, wide, c.lineStrong)
    })
}

/** Stickers a person drew, cut from photos or kept from others. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StickerShelf(chat: String, reply: () -> Message?, modifier: Modifier, onSent: () -> Unit) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val all by remember { a.dao.shelfFlow() }.collectAsStateWithLifecycle(emptyList())
    var drop by remember { mutableStateOf<FileRow?>(null) }
    val c = Ui.c; val dye = dyeOf(chat).solid
    // They lie on a cloth of linen, each held by one stitch.
    LazyVerticalGrid(GridCells.Adaptive(84.dp), modifier.cloth(linen()), contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Column(Modifier.aspectRatio(1f).padding(3.dp).clip(Shape.m).dashed(if (c.dark) c.text else c.text2, 16.dp).clickable { nav.go(Page.Sketch(chat)) }, Arrangement.Center, Alignment.CenterHorizontally) { Glyph(R.drawable.ic_draw, tint = c.text); Whole("Draw one", Type.caption, Modifier.padding(horizontal = 4.dp), c.text, 0.5f) } }
        items(all, { it.id }) { f ->
            val edge by produceState<Float?>(null, f.path) { value = withContext(Dispatchers.IO) { runCatching { upper(decode({ a.engine.media.open(f) }, 96)!!) }.getOrNull() } }
            Box(Modifier.aspectRatio(1f).clip(Shape.m).combinedClickable(onClickLabel = "Send", onLongClickLabel = "Remove", onLongClick = { drop = f }) { val r = reply(); a.run { chats.sendSticker(chat, f, r) }; onSent() }.semantics { contentDescription = "Sticker" }.drawWithContent {
                drawContent()
                val e = edge ?: return@drawWithContent
                val room = 5.dp.toPx(); val r = 7.dp.toPx(); val lean = 2.dp.toPx(); val x = size.width / 2; val y = maxOf(room + e * (size.height - 2 * room) + 3.dp.toPx(), r + 1.dp.toPx())
                drawLine(Color.Black.copy(alpha = 0.28f), Offset(x - lean + 1.dp.toPx(), y - r + 1.5.dp.toPx()), Offset(x + lean + 1.dp.toPx(), y + r + 1.5.dp.toPx()), 3.2.dp.toPx(), StrokeCap.Round)
                drawLine(dye, Offset(x - lean, y - r), Offset(x + lean, y + r), 3.2.dp.toPx(), StrokeCap.Round)
            }.padding(5.dp), Alignment.Center) { Picture(f, Modifier.fillMaxSize(), ContentScale.Fit, blank = Color.Transparent) }
        }
        if (all.isEmpty()) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxOf(1, maxLineSpan - 1)) }) { Say("Your stickers stay here. Draw one, make one from a photo, or hold a sticker in a chat and keep it.", Type.bodySmall, Modifier.padding(8.dp), c.text) }
    }
    drop?.let { f -> Ask("Remove this sticker?", "It stays in chats where you sent it.", "Remove", onNo = { drop = null }) { drop = null; a.run { chats.dropSticker(f) } } }
}

/** Where a sticker begins in its middle when it is fitted into a square, from its upper side: 0 to 1. A heart is lower there than to the left and the right. */
internal fun upper(b: Bitmap): Float {
    val long = maxOf(b.width, b.height).toFloat(); val row = (0 until b.height).firstOrNull { b.getPixel(b.width / 2, it) ushr 24 > 127 } ?: 0
    return ((long - b.height) / 2 + row) / long
}

@kotlinx.serialization.Serializable internal data class SketchLine(val color: Int, val wide: Float, val points: List<Float>)
@kotlinx.serialization.Serializable internal data class SketchDraft(val lines: List<SketchLine> = emptyList(), val ink: Int = 2, val pen: Int = 1)
