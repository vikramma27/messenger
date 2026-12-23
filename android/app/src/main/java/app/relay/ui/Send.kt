package app.relay.ui

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.FileKind
import app.relay.core.Message
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class Line2(val color: Color, val points: MutableList<Offset>)

/** A photo and what the person changed on it. Positions are shares of the picture, so they fit every size. */
@Stable
private class Draft(val p: Attach.Picked) {
    var turns by mutableIntStateOf(0)
    var crop by mutableStateOf<Rect?>(null)
    val lines = mutableStateListOf<Line2>()
    var source by mutableStateOf<Bitmap?>(null)
    val shown: Bitmap? get() = turned?.let { b -> val r = crop ?: return@let b; Bitmap.createBitmap(b, (r.left * b.width).toInt(), (r.top * b.height).toInt(), (r.width * b.width).toInt().coerceAtLeast(1), (r.height * b.height).toInt().coerceAtLeast(1)) }
    val turned: Bitmap? get() = source?.let { if (turns % 4 == 0) it else Bitmap.createBitmap(it, 0, 0, it.width, it.height, Matrix().apply { postRotate(90f * turns) }, true) }

    fun edits(): Attach.Edits {
        val all = lines.map { it.color.toArgb() to it.points.toList() }
        return Attach.Edits(turns, crop, if (all.isEmpty()) null else { c, w, h ->
            val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = maxOf(w, h) * PEN; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
            all.forEach { (color, points) -> pen.color = color; val path = android.graphics.Path(); points.forEachIndexed { i, o -> if (i == 0) path.moveTo(o.x * w, o.y * h) else path.lineTo(o.x * w, o.y * h) }; if (points.size == 1) path.lineTo(points[0].x * w + 0.1f, points[0].y * h); c.drawPath(path, pen) }
        })
    }
}

private const val PEN = 0.012f
private val INKS = listOf(Color.White, Color(0xFF1B1A20), Color(0xFFE5484D), Color(0xFFF2B33D), Color(0xFF3DA35D), Color(0xFF3E63DD), Color(0xFFD6409F))
private enum class Tool { NONE, CROP, DRAW }

/** The last look before pictures, videos or documents leave: words, cutting, drawing, view once. */
@Composable
fun SendPage(chat: String, uris: List<Uri>, asDocs: Boolean, text: String, reply: Message? = null, onClose: () -> Unit, onSent: () -> Unit) {
    val a = LocalActs.current
    val c = LocalContext.current
    val s by a.engine.settings.collectAsStateWithLifecycle()
    val picked by produceState<List<Draft>?>(null, uris) { value = withContext(Dispatchers.IO) { uris.mapNotNull { u -> runCatching { Draft(Attach.look(c, u)) }.getOrNull() } } }
    var words by remember { mutableStateOf(text) }
    var once by remember { mutableStateOf(false) }
    var later by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf("") }
    var tool by remember { mutableStateOf(Tool.NONE) }
    var ink by remember { mutableStateOf(INKS[2]) }
    val all = picked
    BackHandler { if (tool != Tool.NONE) tool = Tool.NONE else if (busy.isEmpty()) onClose() }

    fun send(at: Long? = null, sticker: Boolean = false) {
        val list = all ?: return
        if (list.isEmpty()) return onClose()
        busy = if (list.any { it.p.kind == FileKind.VIDEO } && !asDocs) "Making the video smaller…" else "Preparing…"
        a.run({ onSent() }) {
            try {
                if (sticker) {
                    val b = Attach.flat(Attach.bitmap(c, list[0].p.uri, 1024), list[0].edits())
                    val f = Cut.sticker(engine, Cut.rounded(b)) ?: return@run
                    chats.keepSticker(engine.media.copy(f)); chats.send(chat, "", listOf(f), reply)
                } else {
                    val files = list.map { Attach.file(c, engine, it.p, asDocs, once, it.edits()) }
                    if (at == null) chats.send(chat, words.trim(), files, reply) else { chats.schedule(chat, due(at), words.trim(), files, reply); say("It goes out ${dayAndTimeIn(c, at)}.") }
                }
            } finally { busy = "" }
        }
    }

    val visual = !asDocs && all?.any { it.p.kind == FileKind.IMAGE || it.p.kind == FileKind.VIDEO } == true
    OnBlack(visual) { Column(Modifier.fillMaxSize().background(if (visual) Color.Black else Ui.c.bg).statusBarsPadding().navigationBarsPadding().imePadding().pointerInput(Unit) { detectDragGestures { _, _ -> } }) {
        val tint = if (visual) Color.White else Ui.c.text
        if (all == null) { Box(Modifier.fillMaxSize(), Alignment.Center) { Spinner() }; return@Column }
        val pager = rememberPagerState { all.size }
        val now = all.getOrNull(pager.currentPage)
        val photo = visual && now?.p?.kind == FileKind.IMAGE && now.p.mime != "image/gif" && now.source != null
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(if (tool == Tool.NONE) R.drawable.ic_close else R.drawable.ic_check, if (tool == Tool.NONE) "Close" else "Done", tint = tint, enabled = busy.isEmpty()) { if (tool == Tool.NONE) onClose() else tool = Tool.NONE }
            Say(if (all.size > 1 && visual) "${pager.currentPage + 1} of ${all.size}" else if (all.size > 1) "${all.size} files" else "", Type.label, Modifier.weight(1f), tint)
            if (photo && now != null && busy.isEmpty()) {
                if (tool == Tool.DRAW && now.lines.isNotEmpty()) IconBtn(R.drawable.ic_undo, "Take the last line back", tint = tint) { now.lines.removeAt(now.lines.lastIndex) }
                IconBtn(R.drawable.ic_rotate_right, "Turn", tint = tint) { now.turns = (now.turns + 1) % 4; now.crop = null; now.lines.clear() }
                IconBtn(R.drawable.ic_crop, "Cut", tint = if (tool == Tool.CROP) Ui.dye.solid else tint) { tool = if (tool == Tool.CROP) Tool.NONE else { now.lines.clear(); Tool.CROP } }
                IconBtn(R.drawable.ic_draw, "Draw", tint = if (tool == Tool.DRAW) Ui.dye.solid else tint) { tool = if (tool == Tool.DRAW) Tool.NONE else Tool.DRAW }
            }
        }
        if (visual) HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), userScrollEnabled = tool == Tool.NONE) { i -> Easel(all[i], if (i == pager.currentPage) tool else Tool.NONE, ink) }
        else LazyColumn(Modifier.weight(1f).fillMaxWidth()) { items(all) { d -> Item(d.p.name.ifEmpty { "File" }, if (d.p.size >= 0) size(c, d.p.size) else null, if (d.p.kind == FileKind.AUDIO) R.drawable.ic_music_note else R.drawable.ic_description) } }

        if (tool == Tool.DRAW) Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.SpaceEvenly) {
            INKS.forEachIndexed { i, x -> Box(Modifier.size(48.dp).clip(Shape.full).clickable { ink = x }.semantics { contentDescription = listOf("White", "Black", "Red", "Yellow", "Green", "Blue", "Pink")[i]; selected = ink == x }, Alignment.Center) { Box(Modifier.size(if (ink == x) 34.dp else 26.dp).clip(Shape.full).background(x).border(2.dp, Color.White, Shape.full)) } }
        } else if (tool == Tool.NONE) {
            if (visual && all.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), Arrangement.spacedBy(6.dp)) {
                val scope = rememberCoroutineScope()
                all.forEachIndexed { i, d -> Box(Modifier.size(48.dp).clip(Shape.s).background(Color(0xFF2A2930)).border(2.dp, if (i == pager.currentPage) Ui.c.ink else Color.Transparent, Shape.s).clickable(onClickLabel = "Show ${i + 1}") { scope.launch { pager.animateScrollToPage(i) } }, Alignment.Center) {
                    d.source?.let { Image(remember(it) { it.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    if (d.p.kind == FileKind.VIDEO) Glyph(R.drawable.ic_play_arrow, tint = Color.White, size = 20.dp)
                } }
            }
            if (visual) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp)) {
                if (all.size == 1) Chip("View once", once, R.drawable.ic_looks_one) { once = !once }
                if (all.size == 1 && photo && busy.isEmpty()) Chip("Send as sticker", false, R.drawable.ic_mood) { send(sticker = true) }
                Chip("Best quality", s.bestQuality, R.drawable.ic_hd) { val on = !s.bestQuality; a.run { engine.save { it.copy(bestQuality = on) } } }
            }
            if (later) TimeSheet("Send later", WAITS_HERE, "Send", { later = false }) { send(it) }
            if (once) Say("It disappears after they close it. They could still photograph their screen.", Type.caption, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), Color.White.copy(alpha = 0.8f))
            Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(10.dp), Alignment.Bottom) {
                Field(words, { words = it.take(4000) }, "", Modifier.weight(1f), hint = if (all.size > 1) "Words for all of them" else "Add words", single = false, lines = 4)
                if (busy.isEmpty() && !once) IconBtn(R.drawable.ic_schedule, "Send later", Modifier.padding(vertical = 4.dp), tint) { later = true }
                if (busy.isNotEmpty()) Box(Modifier.size(56.dp), Alignment.Center) { Spinner() }
                else Box(Modifier.size(56.dp).clip(Shape.full).background(Ui.c.ink).clickable(onClickLabel = "Send", onClick = { send() }).semantics { contentDescription = "Send" }, Alignment.Center) { Glyph(R.drawable.ic_arrow_upward, tint = Ui.c.onInk) }
            }
            if (busy.isNotEmpty()) Say(busy, Type.caption, Modifier.padding(start = 16.dp, bottom = 10.dp), tint)
        }
    } }
}

@Composable
private fun Easel(d: Draft, tool: Tool, ink: Color) {
    val c = LocalContext.current
    LaunchedEffect(d) {
        if (d.source == null) try {
            d.source = if (d.p.kind == FileKind.VIDEO) withContext(Dispatchers.IO) { MediaMetadataRetriever().use { it.setDataSource(c, d.p.uri); it.getFrameAtTime(0) } } else Attach.bitmap(c, d.p.uri, 1600)
        } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (_: Exception) { } // no picture of it; it can still be sent
    }
    Box(Modifier.fillMaxSize().padding(8.dp), Alignment.Center) {
        val b = remember(d.source, d.turns, d.crop, tool == Tool.CROP) { if (tool == Tool.CROP) d.turned else d.shown }
        if (b == null) { if (d.p.kind == FileKind.IMAGE || d.p.kind == FileKind.VIDEO) Column(horizontalAlignment = Alignment.CenterHorizontally) { Glyph(if (d.p.kind == FileKind.VIDEO) R.drawable.ic_videocam else R.drawable.ic_image, size = 48.dp, tint = Color.White); Say(d.p.name, Type.body, color = Color.White) } else Item(d.p.name, icon = R.drawable.ic_description); return@Box }
        BoxWithConstraints(contentAlignment = Alignment.Center) {
            val share = b.width.toFloat() / b.height
            val tall = share < maxWidth / maxHeight
            Box(Modifier.aspectRatio(share, tall)) {
                Image(remember(b) { b.asImageBitmap() }, if (d.p.kind == FileKind.VIDEO) "Video to send" else "Photo to send", Modifier.fillMaxSize())
                if (tool == Tool.CROP) Cutter(d.crop ?: Rect(0f, 0f, 1f, 1f)) { d.crop = if (it == Rect(0f, 0f, 1f, 1f)) null else it }
                else androidx.compose.foundation.Canvas(Modifier.fillMaxSize().then(if (tool != Tool.DRAW) Modifier else Modifier.pointerInput(ink) {
                    detectDragGestures(onDragStart = { o -> d.lines += Line2(ink, mutableStateListOf(Offset(o.x / size.width, o.y / size.height))) }) { x, _ -> x.consume(); d.lines.last().points += Offset((x.position.x / size.width).coerceIn(0f, 1f), (x.position.y / size.height).coerceIn(0f, 1f)) }
                })) {
                    d.lines.forEach { l -> val p = Path(); l.points.forEachIndexed { i, o -> if (i == 0) p.moveTo(o.x * size.width, o.y * size.height) else p.lineTo(o.x * size.width, o.y * size.height) }; drawPath(p, l.color, style = Stroke(maxOf(size.width, size.height) * PEN, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
                }
            }
        }
        if (d.p.kind == FileKind.VIDEO) Box(Modifier.size(64.dp).clip(Shape.full).background(Color.Black.copy(alpha = 0.5f)), Alignment.Center) { Glyph(R.drawable.ic_play_arrow, size = 36.dp, tint = Color.White) }
    }
}

/** The frame for cutting: drag a corner, or the middle to move it. */
@Composable
private fun Cutter(r: Rect, onChange: (Rect) -> Unit) {
    var now by remember { mutableStateOf(r) }
    var hold by remember { mutableIntStateOf(-1) }
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Drag the corners to cut the photo" }.pointerInput(Unit) {
        detectDragGestures(
            onDragStart = { o ->
                val p = Offset(o.x / size.width, o.y / size.height)
                val corners = listOf(now.topLeft, now.topRight, now.bottomLeft, now.bottomRight)
                val near = corners.withIndex().minBy { (_, q) -> Offset((q.x - p.x) * size.width, (q.y - p.y) * size.height).getDistance() }
                hold = if (Offset((near.value.x - p.x) * size.width, (near.value.y - p.y) * size.height).getDistance() < 48.dp.toPx()) near.index else if (now.contains(p)) 4 else -1
            },
            onDragEnd = { onChange(now) },
        ) { x, by ->
            x.consume()
            val dx = by.x / size.width; val dy = by.y / size.height; val least = 0.1f
            now = when (hold) {
                0 -> Rect((now.left + dx).coerceIn(0f, now.right - least), (now.top + dy).coerceIn(0f, now.bottom - least), now.right, now.bottom)
                1 -> Rect(now.left, (now.top + dy).coerceIn(0f, now.bottom - least), (now.right + dx).coerceIn(now.left + least, 1f), now.bottom)
                2 -> Rect((now.left + dx).coerceIn(0f, now.right - least), now.top, now.right, (now.bottom + dy).coerceIn(now.top + least, 1f))
                3 -> Rect(now.left, now.top, (now.right + dx).coerceIn(now.left + least, 1f), (now.bottom + dy).coerceIn(now.top + least, 1f))
                4 -> now.translate(dx.coerceIn(-now.left, 1f - now.right), dy.coerceIn(-now.top, 1f - now.bottom))
                else -> now
            }
        }
    }) {
        val f = Rect(now.left * size.width, now.top * size.height, now.right * size.width, now.bottom * size.height)
        val dim = Color.Black.copy(alpha = 0.6f)
        drawRect(dim, Offset.Zero, Size(size.width, f.top)); drawRect(dim, Offset(0f, f.bottom), Size(size.width, size.height - f.bottom))
        drawRect(dim, Offset(0f, f.top), Size(f.left, f.height)); drawRect(dim, Offset(f.right, f.top), Size(size.width - f.right, f.height))
        drawRect(Color.White, f.topLeft, f.size, style = Stroke(1.5.dp.toPx()))
        for (i in 1..2) { drawLine(Color.White.copy(alpha = 0.4f), Offset(f.left + f.width * i / 3, f.top), Offset(f.left + f.width * i / 3, f.bottom)); drawLine(Color.White.copy(alpha = 0.4f), Offset(f.left, f.top + f.height * i / 3), Offset(f.right, f.top + f.height * i / 3)) }
        listOf(f.topLeft, f.topRight, f.bottomLeft, f.bottomRight).forEach { drawCircle(Color.White, 8.dp.toPx(), it) }
    }
}
