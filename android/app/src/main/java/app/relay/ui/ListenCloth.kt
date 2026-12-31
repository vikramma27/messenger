package app.relay.ui

import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.relay.core.FileRow
import app.relay.core.FileState
import app.relay.core.ListenFlight
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// ---- the cloth of a song

private const val STEPS = 44

/**
 * The song as a cloth that two people weave: each row is a piece of it, as thick as it is loud there, in the colours of the two in turns. What was heard is
 * woven, the rest waits as thin threads. While it sounds the cloth breathes with it. What is needed for a picture is kept, nothing is made in a frame.
 */
internal class SongLoom {
    private val row = Path(); private val lace = Path()
    private var density = 0f; private var fine = Stroke(1f); private var warp = Stroke(1f)
    private var pulse = 0f; private var last = 0L
    private fun ready(s: DrawScope) { if (density != s.density) { density = s.density; fine = Stroke(1.2f * density, cap = StrokeCap.Round, join = StrokeJoin.Round); warp = Stroke(1f * density) } }

    /** [place]: how much of the song was heard, 0 to 1; [t]: the time of the picture in milliseconds, 0 when nothing moves. [mine], [theirs]: who is in the room; the thread of the other one hangs loose. */
    fun draw(s: DrawScope, loud: Loud, place: Float, t: Long, one: Color, two: Color, line: Color, mine: Boolean, theirs: Boolean) = with(s) {
        ready(this)
        val w = size.width; val h = size.height; val n = (h / 19.dp.toPx()).toInt().coerceIn(7, 26); val pitch = h / (n + 0.6f); val sec = (t % 3_600_000) / 1000f
        val past = if (last == 0L || t == 0L) 0.016f else ((t - last) / 1000f).coerceIn(0f, 0.1f); last = t
        val want = if (t == 0L) 0f else loud.at(place) * (0.8f + 0.2f * sin(sec * 11f)); pulse += (want - pulse) * (1f - exp(-past * 9f))
        val warps = (w / 15.dp.toPx()).toInt().coerceIn(10, 60)
        for (i in 0..warps) {
            val x = (i + 0.5f) * w / (warps + 1); val swing = if (t == 0L) 0f else sin(sec * 1.3f + i * 0.45f) * 2.dp.toPx() * (0.25f + pulse)
            lace.rewind(); lace.moveTo(x, 0f); lace.quadraticTo(x + swing, h / 2, x, h); drawPath(lace, line, 0.30f, warp)
        }
        val at = place * n
        for (i in 0 until n) {
            val whole = (at - i).coerceIn(0f, 1f); val y = (i + 0.8f) * pitch; val c = if (i % 2 == 0) one else two; val back = i % 2 == 1
            // What has not been heard yet: one fine thread, so that one sees where it will be loud.
            if (whole < 1f) { ribbon(loud, i, n, if (back) 0f else whole, if (back) 1f - whole else 1f, y, pitch * 0.16f, 0f, sec); drawPath(row, c, 0.34f, fine) }
            if (whole > 0f) {
                val near = 1f / (1f + (at - i - 1f).coerceAtLeast(0f) * 0.35f) // the newest rows move most
                val a = if (back) 1f - whole else 0f; val b = if (back) 1f else whole
                ribbon(loud, i, n, a, b, y + 1.6f * density, pitch * 0.40f, if (t == 0L) 0f else pulse * near, sec); drawPath(row, Color.Black, 0.16f)
                ribbon(loud, i, n, a, b, y, pitch * 0.40f, if (t == 0L) 0f else pulse * near, sec); drawPath(row, c)
                if (whole < 1f) { // the shuttle, with the threads of the two in it
                    val x = (if (back) a else b) * w; val r = pitch * (0.34f + 0.16f * pulse)
                    drawCircle(Color.Black, r * 1.08f, Offset(x + density, y + 2 * density), 0.18f); drawCircle(one, r, Offset(x, y)); if (theirs) drawCircle(two, r * 0.56f, Offset(x, y)) else drawCircle(line, r * 0.56f, Offset(x, y), 0.5f)
                    if (mine) { lace.rewind(); lace.moveTo(x, y); lace.cubicTo(x, y + (h - y) * 0.5f, w * 0.12f, y + (h - y) * 0.4f, w * 0.10f, h); drawPath(lace, one, 0.9f, fine) }
                    lace.rewind(); if (theirs) { lace.moveTo(x, y); lace.cubicTo(x, y + (h - y) * 0.5f, w * 0.88f, y + (h - y) * 0.4f, w * 0.90f, h) } else { lace.moveTo(w * 0.90f, h); lace.quadraticTo(w * 0.80f, h - pitch * 1.5f, w * 0.76f, h) }
                    drawPath(lace, two, if (theirs) 0.9f else 0.6f, fine)
                }
            }
        }
    }
    /** The thread of row [i] between the shares [a] and [b] of the width, as thick as the song is loud there. */
    private fun DrawScope.ribbon(loud: Loud, i: Int, n: Int, a: Float, b: Float, y: Float, most: Float, moves: Float, sec: Float) {
        row.rewind(); val w = size.width; val back = i % 2 == 1; val k = (STEPS * (b - a)).toInt().coerceIn(2, STEPS)
        fun thick(u: Float): Float { val s = (i + if (back) 1f - u else u) / n; return most * (0.16f + 0.84f * loud.at(s)) * (0.82f + 0.18f * sin(u * w / (3.6f * density))) }
        fun lift(u: Float) = if (moves == 0f) 0f else sin(u * 9f - sec * 5.2f + i * 0.8f) * most * 0.55f * moves
        for (j in 0..k) { val u = a + (b - a) * j / k; val yy = y + lift(u) - thick(u); if (j == 0) row.moveTo(u * w, yy) else row.lineTo(u * w, yy) }
        for (j in k downTo 0) { val u = a + (b - a) * j / k; row.lineTo(u * w, y + lift(u) + thick(u)) }
        row.close()
    }
}

/** The cloth of [f] at [at] milliseconds. The clock of the pictures runs only while something sounds here and the page is in sight. */
@Composable
internal fun SongCloth(f: FileRow?, long: Long, at: Long, plays: Boolean, one: Color, two: Color, line: Color, mine: Boolean, theirs: Boolean, modifier: Modifier = Modifier, sample: Loud? = null) {
    val wave = f?.wave.orEmpty(); val loud = sample ?: remember(wave) { Loud(Recorder.bars(wave).toFloatArray()) }
    val loom = remember { SongLoom() }; val glide = remember(f?.id) { Glide() }; val moves = plays && !Ui.still
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(moves) { if (moves) while (true) withFrameMillis { frame = it } }
    Canvas(modifier) {
        val t = if (moves) frame.coerceAtLeast(1) else 0L; if (!moves) glide.rest(at)
        val ms = if (moves) glide.go(t, at, 1f) else at.toFloat()
        loom.draw(this, loud, if (long > 0) (ms / long).coerceIn(0f, 1f) else 0f, t, one, two, line, mine, theirs)
    }
}

/** The picture that lies in the sound file itself, if there is one. */
@Composable
internal fun coverOf(f: FileRow?): ImageBitmap? {
    val e = LocalActs.current.engine
    val x by produceState<ImageBitmap?>(null, f?.id, f?.state) {
        value = null
        if (f != null && f.path != null && f.state == FileState.READY) value = withContext(Dispatchers.IO) {
            try {
                val r = MediaMetadataRetriever()
                val b = try { ChannelSource { e.media.seek(f) }.use { r.setDataSource(it); r.embeddedPicture } } finally { runCatching { r.release() } }
                if (b == null) null else decode({ b.inputStream() }, 512)?.asImageBitmap()
            } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
        }
    }
    return x
}

/** Sewn onto the cloth, a little crooked, as a patch. */
@Composable
internal fun BoxScope.Cover(x: ImageBitmap, thread: Color) = Box(Modifier.align(Alignment.Center).graphicsLayer { rotationZ = -2.5f }.clip(Shape.m).background(thread).padding(3.dp).clip(Shape.m)) {
    Image(x, "Cover of this music", Modifier.size(132.dp), contentScale = ContentScale.Crop)
}

// ---- signs that fly

private fun way(vararg p: Int) = List(p.size / 2) { p[2 * it] to p[2 * it + 1] }
/** Drawn in a square of 100, in one thread each time. */
internal val CRIES: List<Pair<String, List<List<Pair<Int, Int>>>>> = listOf(
    "Heart" to listOf(way(50, 90, 16, 58, 8, 30, 28, 10, 50, 32, 72, 10, 92, 30, 84, 58, 50, 90)),
    "Spark" to listOf(way(50, 6, 50, 94), way(8, 50, 92, 50), way(24, 24, 76, 76), way(76, 24, 24, 76)),
    "Dance" to listOf(way(6, 46, 20, 16, 36, 46, 50, 16, 66, 46, 80, 16, 94, 46), way(6, 84, 20, 54, 36, 84, 50, 54, 66, 84, 80, 54, 94, 84)),
    "Laugh" to listOf(way(14, 48, 22, 80, 50, 94, 78, 80, 86, 48, 50, 54, 14, 48), way(16, 30, 28, 12, 40, 30), way(60, 30, 72, 12, 84, 30)),
    "Tear" to listOf(way(50, 6, 26, 46, 20, 72, 50, 94, 80, 72, 74, 46, 50, 6), way(36, 70, 44, 80, 54, 80)),
    "Applause" to listOf(way(24, 94, 12, 60, 26, 36, 44, 58, 46, 92), way(76, 94, 88, 60, 74, 36, 56, 58, 54, 92), way(50, 6, 50, 26), way(22, 10, 30, 26), way(78, 10, 70, 26)),
)
private val PATHS by lazy { CRIES.map { (_, lines) -> lines.map { l -> Path().apply { l.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x.toFloat(), y.toFloat()) else { val (a, b) = l[i - 1]; quadraticTo(a.toFloat(), b.toFloat(), (a + x) / 2f, (b + y) / 2f) } }; l.last().let { (x, y) -> lineTo(x.toFloat(), y.toFloat()) } } } } }
private val THREAD = Stroke(9f, cap = StrokeCap.Round, join = StrokeJoin.Round)
private val UNDER = Stroke(13f, cap = StrokeCap.Round, join = StrokeJoin.Round)

private fun DrawScope.cry(kind: Int, at: Offset, side: Float, turn: Float, color: Color, seam: Color, alpha: Float) = withTransform({ translate(at.x - side / 2, at.y - side / 2); rotate(turn, Offset(side / 2, side / 2)); scale(side / 100f, side / 100f, Offset.Zero) }) {
    PATHS.getOrNull(kind - 1)?.let { all -> for (p in all) drawPath(p, seam, alpha * 0.9f, UNDER); for (p in all) drawPath(p, color, alpha, THREAD) }
}

internal const val FLIES = 2_800L
private class Flying(val f: ListenFlight) { var since = 0L }

/** What somebody sends flies up from their side of the picture, on a thread of their colour. With less movement it stands there for a moment. */
@Composable
internal fun FlyingSigns(chat: String, name: String, one: Color, two: Color, seam: Color, modifier: Modifier = Modifier) {
    val e = LocalActs.current.engine; val still = Ui.still; val all = remember(chat) { mutableStateListOf<Flying>() }; var frame by remember { mutableLongStateOf(0L) }; var told by remember { mutableStateOf("") }
    LaunchedEffect(chat) { e.listens.flights.collect { if (it.chat == chat) { all += Flying(it); while (all.size > 14) all.removeAt(0); if (!it.mine) told = "$name: " + it.cry.text.ifEmpty { CRIES.getOrNull(it.cry.kind - 1)?.first.orEmpty() } } } }
    LaunchedEffect(all.isNotEmpty(), still) {
        if (all.isEmpty()) return@LaunchedEffect
        if (still) while (all.isNotEmpty()) { delay(200); val now = System.nanoTime() / 1_000_000; all.forEach { if (it.since == 0L) it.since = now }; all.removeAll { now - it.since > FLIES } }
        else while (all.isNotEmpty()) withFrameMillis { t -> all.forEach { if (it.since == 0L) it.since = t }; frame = t; all.removeAll { t - it.since > FLIES } }
    }
    val high = remember { intArrayOf(0) }
    Box(modifier.clipToBounds().onSizeChanged { high[0] = it.height }.semantics { if (told.isNotEmpty()) { contentDescription = told; liveRegion = LiveRegionMode.Polite } }) {
        val trail = remember { Path() }; val fine = with(LocalDensity.current) { remember(density) { Stroke(2.4.dp.toPx(), cap = StrokeCap.Round) } }
        if (all.any { it.f.cry.kind > 0 }) Canvas(Modifier.fillMaxSize()) {
            val now = frame
            for (x in all) { val c = x.f.cry; if (c.kind == 0) continue
                val u = if (still) 0.45f else share(now, x.since); val a = fade(u); val p = spot(x, u, size.width, size.height); val color = if (x.f.mine) one else two; val side = 46.dp.toPx() * (0.6f + 0.4f * (u * 6f).coerceAtMost(1f))
                if (!still) { val foot = spot(x, (u - 0.22f).coerceAtLeast(0f), size.width, size.height); trail.rewind(); trail.moveTo(foot.x, foot.y); val m = spot(x, (u - 0.11f).coerceAtLeast(0f), size.width, size.height); trail.quadraticTo(2 * m.x - (foot.x + p.x) / 2, 2 * m.y - (foot.y + p.y) / 2, p.x, p.y + side * 0.4f); drawPath(trail, color, a * 0.8f, fine) }
                cry(c.kind, p, side, if (still) 0f else sin(u * 14f + x.f.id) * 9f, color, seam, a)
            }
        }
        for (x in all) if (x.f.cry.kind == 0) androidx.compose.runtime.key(x.f.id) { Box(Modifier.align(if (x.f.mine) Alignment.BottomStart else Alignment.BottomEnd).graphicsLayer { val u = if (still) 0.45f else share(frame, x.since); alpha = fade(u); translationY = -(0.1f + 0.65f * u) * high[0] }.padding(horizontal = 12.dp).widthIn(max = 240.dp).clip(Shape.m).background(if (x.f.mine) one else two).padding(horizontal = 14.dp, vertical = 9.dp).clearAndSetSemantics { }) {
            Say(x.f.cry.text, Type.titleSmall, color = seam, lines = 2)
        } }
    }
}
private fun share(now: Long, since: Long) = if (since == 0L) 0f else ((now - since).toFloat() / FLIES).coerceIn(0f, 1f)
private fun fade(u: Float) = minOf(1f, u * 9f, (1f - u) * 4f).coerceIn(0f, 1f)
/** Each on a way of its own, by its number. */
private fun spot(x: Flying, u: Float, w: Float, h: Float): Offset { val n = (x.f.id * 37 % 100) / 100f; val from = if (x.f.mine) 0.10f + 0.26f * n else 0.90f - 0.26f * n; return Offset(w * (from + (0.5f - from) * 0.3f * u + 0.035f * sin(u * 2 * PI.toFloat() * 1.3f + n * 6f)), h * (0.92f - 0.80f * u)) }

/** One sign to touch. */
@Composable
internal fun CryKey(kind: Int, color: Color, seam: Color, enabled: Boolean, onSend: () -> Unit) {
    val name = CRIES[kind - 1].first
    Canvas(Modifier.size(48.dp).clip(Shape.full).clickable(enabled = enabled, role = Role.Button, onClickLabel = "Send") { onSend() }.semantics { contentDescription = name }.padding(9.dp)) { cry(kind, Offset(size.width / 2, size.height / 2), size.minDimension, 0f, color, seam, if (enabled) 1f else 0.4f) }
}
