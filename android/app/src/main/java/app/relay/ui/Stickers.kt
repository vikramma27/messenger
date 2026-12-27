package app.relay.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.cos
import kotlin.math.sin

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
    Column(Modifier.fillMaxSize()) {
        TopBar("Draw", { if (lines.isEmpty()) nav.back() else leave = true }, soft = false) {
            IconBtn(R.drawable.ic_undo, "Take the last line back", enabled = lines.isNotEmpty()) { lines.removeAt(lines.lastIndex) }
            IconBtn(R.drawable.ic_delete, "Start again", enabled = lines.isNotEmpty()) { lines.clear() }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp), Alignment.Center) {
            Canvas(
                Modifier.aspectRatio(1f).clip(Shape.l).background(Color.White).border(1.dp, Ui.c.line, Shape.l).semantics { contentDescription = "Drawing sheet" }.pointerInput(ink, pen) {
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
            ) { lines.forEach { l -> drawPath(l.points.path(size.width), l.color, style = Stroke(l.wide * size.width, cap = StrokeCap.Round, join = StrokeJoin.Round)) } }
            if (lines.isEmpty()) Say("Draw with a finger", Type.body, color = Color(0xFF6B6A72))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), Arrangement.SpaceEvenly) {
            INKS.forEachIndexed { i, (n, x) -> Box(Modifier.weight(1f).aspectRatio(1f).clip(Shape.full).clickable { ink = i }.semantics { contentDescription = n; selected = ink == i }, Alignment.Center) { Box(Modifier.size(if (ink == i) 32.dp else 24.dp).clip(Shape.full).background(x).border(if (ink == i) 2.dp else 1.dp, if (ink == i) Ui.c.text else Ui.c.lineStrong, Shape.full)) } }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp)) { PENS.forEachIndexed { i, (n, _) -> Chip(n, pen == i) { pen = i } } }
        Row(Modifier.fillMaxWidth().padding(16.dp).safeBottom(), Arrangement.spacedBy(10.dp)) {
            Button("Send as sticker", Modifier.weight(1f), enabled = lines.isNotEmpty(), busy = busy) { send(true) }
            Button("Send as picture", Modifier.weight(1f), Btn.TONAL, enabled = lines.isNotEmpty() && !busy) { send(false) }
        }
    }
    if (leave) Ask("Leave the drawing?", "It is not kept.", "Leave", no = "Keep drawing", onNo = { leave = false }) { leave = false; nav.back() }
}

/** Stickers a person drew, cut from photos or kept from others. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StickerShelf(chat: String, reply: () -> Message?, modifier: Modifier, onSent: () -> Unit) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val all by remember { a.dao.shelfFlow() }.collectAsStateWithLifecycle(emptyList())
    var drop by remember { mutableStateOf<FileRow?>(null) }
    LazyVerticalGrid(GridCells.Adaptive(84.dp), modifier, contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Column(Modifier.aspectRatio(1f).clip(Shape.m).background(Ui.c.surface2).clickable { nav.go(Page.Sketch(chat)) }, Arrangement.Center, Alignment.CenterHorizontally) { Glyph(R.drawable.ic_draw, tint = Ui.c.text2); Say("Draw one", Type.caption, color = Ui.c.text2) } }
        items(all, { it.id }) { f ->
            Box(Modifier.aspectRatio(1f).clip(Shape.m).combinedClickable(onClickLabel = "Send", onLongClickLabel = "Remove", onLongClick = { drop = f }) { val r = reply(); a.run { chats.sendSticker(chat, f, r) }; onSent() }.semantics { contentDescription = "Sticker" }, Alignment.Center) { Picture(f, Modifier.fillMaxSize(), ContentScale.Fit) }
        }
        if (all.isEmpty()) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxOf(1, maxLineSpan - 1)) }) { Say("Your stickers stay here. Draw one, make one from a photo, or hold a sticker in a chat and keep it.", Type.bodySmall, Modifier.padding(8.dp), Ui.c.text2) }
    }
    drop?.let { f -> Ask("Remove this sticker?", "It stays in chats where you sent it.", "Remove", onNo = { drop = null }) { drop = null; a.run { chats.dropSticker(f) } } }
}

@kotlinx.serialization.Serializable internal data class SketchLine(val color: Int, val wide: Float, val points: List<Float>)
@kotlinx.serialization.Serializable internal data class SketchDraft(val lines: List<SketchLine> = emptyList(), val ink: Int = 2, val pen: Int = 1)
