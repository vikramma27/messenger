package app.relay.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.core.FileKind
import app.relay.core.MessageItem
import app.relay.core.MessageKind
import app.relay.core.NoteRow
import app.relay.core.Notes
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * Note to self: a place of one's own. A chat has two sides, so its messages hang left and right of a thread; here is only
 * one, so everything that is kept is woven into one long cloth. Every note is a row of it, in the colour and the weave of
 * its kind; the newest is at the edge where the bare threads wait for the next. The cloth runs along when the notes are
 * scrolled, and pulling the cloth runs through the notes. Below it every note is a patch, sewn on with small stitches,
 * and tied off with one touch when it is done.
 */

/** The kinds of notes: each has its colour and its own weave, so that nobody needs the colour alone. */
internal enum class Weft(val label: String, @DrawableRes val icon: Int, /** -1: the person's own. */ val dye: Int, /** What [Notes.page] shows for it. */ val what: Int) {
    WORDS("Words", R.drawable.ic_text_fields, -1, Notes.WORDS),
    LINK("Links", R.drawable.ic_link, 4, Notes.LINKS),
    LOOK("Pictures", R.drawable.ic_image, 6, Notes.LOOKS),
    SOUND("Sound", R.drawable.ic_mic, 7, Notes.SOUNDS),
    FILE("Files", R.drawable.ic_description, 2, Notes.FILES),
    CARD("Cards", R.drawable.ic_ballot, 1, Notes.CARDS);

    /** Whether the row lies over the thread [r] in its column [i]. */
    fun over(r: Int, i: Int): Boolean = when (this) {
        WORDS -> (r + i) and 1 == 0 // plain
        LINK -> (r + i) % 3 != 0 // slanting
        LOOK -> (r + i * 2) % 5 != 0 // nearly closed
        SOUND -> sin(r * 0.9f) > -0.35f // in waves
        FILE -> (r / 2 + i) and 1 == 0 // in blocks
        CARD -> r % 3 != 1 // in bands
    }

    companion object {
        fun of(kind: Int, file: Int, link: Boolean) = when {
            file == FileKind.IMAGE || file == FileKind.VIDEO || file == FileKind.STICKER -> LOOK
            file == FileKind.VOICE || file == FileKind.AUDIO -> SOUND
            file >= 0 -> FILE
            kind != MessageKind.TEXT -> CARD
            link -> LINK
            else -> WORDS
        }
    }
}
internal val NoteRow.weft get() = Weft.of(kind, file, link)
internal val MessageItem.weft get() = Weft.of(message.kind, files.minByOrNull { it.id }?.kind ?: -1, Notes.link(message.body))

@Composable
internal fun Weft.color(): Color {
    val own = Ui.dye.solid
    if (dye < 0) return own
    return Ui.c.dyes[dye].solid.let { if (it == own) Ui.c.dyes[3].solid else it } // two kinds never have one colour
}

/** What the patches need besides the chat around them. */
@Stable
class Patches(val onTag: (String) -> Unit, val onDone: (MessageItem, Boolean) -> Unit, private val bells: State<Map<String, Long>>) {
    fun rings(guid: String): Long? = bells.value[guid]
}

internal fun MessageItem.done(me: String) = reactions.any { it.who == me && it.emoji == Notes.DONE }

/** On paper the words are dark on light, also what is one's own: the parts of a message ask only for these colours. */
@Composable
internal fun Paper(content: @Composable () -> Unit) {
    val c = Ui.c
    val paper = remember(c) { c.paper() }
    CompositionLocalProvider(paperOf(paper)) { Tint(paper.text, content) }
}

// ---- the page

/** A choice in the row under the cloth; `#word` for a tag. */
internal class Sieve(val key: String, val label: String, val what: Int, @DrawableRes val icon: Int? = null, val count: Int = 0)

internal fun sieves(all: List<NoteRow>): List<Sieve> = buildList {
    if (all.isEmpty()) return@buildList
    val done = all.count { it.done }
    if (done > 0) { if (done < all.size) add(Sieve("open", "Not done", Notes.OPEN)); add(Sieve("done", "Done", Notes.DONE_ONLY, R.drawable.ic_check)) }
    if (all.any { it.pinned }) add(Sieve("pinned", "Pinned", Notes.PINNED, R.drawable.ic_push_pin))
    val kinds = Weft.entries.filter { w -> all.any { it.weft == w } }
    if (kinds.size > 1) kinds.forEach { w -> add(Sieve(w.name, w.label, w.what, w.icon)) }
    all.flatMap { it.tags.distinct() }.groupingBy { it }.eachCount().entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).take(12).forEach { (t, _) -> add(Sieve("#$t", "#$t", Notes.TAGGED)) }
}

/** The cloth and the choices under it. [at] is the place of the list among [rows]: the newest is 0. */
@Composable
internal fun NotesHead(all: List<NoteRow>, rows: List<NoteRow>, sieve: String, small: Boolean, at: () -> Float, seen: () -> IntRange, onSieve: (String) -> Unit, onSeek: (Int) -> Unit) {
    val ways = remember(all) { sieves(all) }
    LaunchedEffect(ways, sieve) { if (sieve.isNotEmpty() && all.isNotEmpty() && ways.none { it.key == sieve }) onSieve("") } // the last one of its kind has gone
    Column(Modifier.fillMaxWidth()) {
        NotesCloth(rows, small, at, seen, onSeek)
        if (ways.isNotEmpty() && !small) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            Chip("All", sieve.isEmpty()) { onSieve("") }
            ways.forEach { w -> Chip(w.label, sieve == w.key, w.icon) { onSieve(if (sieve == w.key) "" else w.key) } }
        }
    }
}

private val PASS = 9.dp // one note on the cloth
private val THREAD = 8.dp

@Composable
internal fun NotesCloth(rows: List<NoteRow>, small: Boolean, at: () -> Float, seen: () -> IntRange, onSeek: (Int) -> Unit) {
    val c = Ui.c
    val own = Ui.dye
    val still = Ui.still
    val tap = haptics()
    val context = LocalContext.current
    val colors = Weft.entries.map { it.color() }
    val meta = Type.meta.copy(color = c.text2)
    val measure = rememberTextMeasurer(24)
    val all by rememberUpdatedState(rows)
    val list by rememberUpdatedState(at)
    var place by remember { mutableFloatStateOf(at()) } // the note under the eye
    var held by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    // It is unrolled once when the page opens.
    val open = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(rows.isEmpty()) { if (rows.isNotEmpty() && open.value < 1f) open.animateTo(1f, tween(1_000, easing = Film.glide)) }
    // The list moves the cloth, and the cloth the list: whoever is touched leads.
    LaunchedEffect(Unit) { snapshotFlow { if (held) null else list() }.collectLatest { to -> if (to != null) { if (still || abs(to - place) < 0.02f) place = to else animate(place, to, animationSpec = Motion.soft(true)) { v, _ -> if (!held) place = v } } } }
    LaunchedEffect(Unit) { snapshotFlow { if (held) place.roundToInt().coerceIn(0, (all.size - 1).coerceAtLeast(0)) else -1 }.distinctUntilChanged().drop(1).collect { i -> if (i >= 0 && all.isNotEmpty()) { tap.play(Tap.PICK); onSeek(i) } } }
    // A new note is woven in: the shuttle crosses the threads and the cloth moves on by one row.
    val beat = remember { Animatable(1f) }
    var known by remember { mutableStateOf<Pair<String, Int>?>(null) }
    LaunchedEffect(rows.firstOrNull()?.guid, rows.size) {
        val was = known
        known = rows.firstOrNull()?.let { it.guid to rows.size }
        if (was == null || rows.size != was.second + 1 || rows.getOrNull(1)?.guid != was.first || still) return@LaunchedEffect
        if (!held) place += 1f
        beat.snapTo(0f); beat.animateTo(1f, tween(560, easing = Film.glide))
    }

    val top = 5.dp
    val high: Dp = if (small) 34.dp else 90.dp
    val n = rows.size
    val eyeShare = 0.72f
    fun words(i: Int) = rows.getOrNull(i)?.let { r -> "${day(r.at)}, ${clock(context, r.at)}" + r.start.replace('\n', ' ').trim().let { if (it.isEmpty()) "" else ": $it" } }.orEmpty()
    val pass = with(LocalDensity.current) { PASS.toPx() }
    val drag = rememberDraggableState { d -> place = (place + d / pass).coerceIn(0f, (all.size - 1).coerceAtLeast(0).toFloat()) }
    Box(Modifier.fillMaxWidth()) {
        Canvas(
            Modifier.fillMaxWidth().height(high + if (small) 0.dp else with(LocalDensity.current) { meta.lineHeight.toDp() } + 4.dp).clipToBounds().testTag("notes-cloth")
                .then(if (n < 2) Modifier.semantics { contentDescription = "The cloth of your notes" } else Modifier
                    .pointerInput(Unit) { detectTapGestures { p ->
                        val to = (place + (size.width * eyeShare - p.x) / PASS.toPx()).coerceIn(0f, (all.size - 1).toFloat())
                        scope.launch { held = true; try { if (still) place = to else animate(place, to, animationSpec = tween(320, easing = Film.glide)) { v, _ -> place = v } } finally { held = false } }
                    } }
                    .draggable(drag, Orientation.Horizontal, startDragImmediately = false, onDragStarted = { held = true }, onDragStopped = { v ->
                        // it runs on a little, as cloth on a roll does
                        val to = (place + v / pass / 5f).coerceIn(0f, (all.size - 1).coerceAtLeast(0).toFloat())
                        try { if (still) place = to else animate(place, to, v / pass, Motion.soft(true)) { x, _ -> place = x.coerceIn(0f, (all.size - 1).coerceAtLeast(0).toFloat()) } } finally { held = false }
                    })
                    .semantics {
                        contentDescription = "The cloth of your notes"
                        stateDescription = "Note ${place.roundToInt() + 1} of $n. ${words(place.roundToInt())}"
                        progressBarRangeInfo = ProgressBarRangeInfo(place.coerceIn(0f, n - 1f), 0f..(n - 1f), (n - 2).coerceAtLeast(0))
                        setProgress { v -> val to = v.roundToInt().coerceIn(0, n - 1); place = to.toFloat(); onSeek(to); true }
                    }),
        ) {
            val w = PASS.toPx(); val h = THREAD.toPx(); val y0 = top.toPx()
            val lines = ((high.toPx() - y0 * 2) / h).toInt().coerceAtLeast(3)
            val eye = size.width * eyeShare
            val b = beat.value; val p = place
            val edge = if (n == 0) 0f else eye + (p + 0.5f) * w // where the cloth ends and the bare threads begin: all of them are bare without a note
            val cols = (size.width / w).toInt() + 2
            val first = ((p - (size.width - eye) / w).toInt() - 1).coerceAtLeast(0)
            val last = (first + cols).coerceAtMost(n - 1)
            val far = ((edge) / w).toInt().coerceAtMost(n) // rows left of the edge that are to be seen
            val rolled = open.value * (far + 8)
            fun grown(i: Int): Float { val k = far - 1 - i; val a = if (open.value >= 1f) 1f else ((rolled - k) / 8f).coerceIn(0f, 1f); return if (i == 0) a * b else a }
            val window = seen()
            if (n > 0) drawRect(own.tint, Offset(0f, y0), Size(edge.coerceIn(0f, size.width), lines * h), alpha = if (c.dark) 0.6f else 0.8f)
            // what lies under the threads, the threads, what lies over them
            fun y(r: Int) = y0 + (r + 0.5f) * h
            for (under in listOf(true, false)) {
                for (i in first..last) {
                    val note = rows[i]; val kind = note.weft; val x = eye + (p - i) * w
                    if (x < -w || x > size.width + w) continue
                    val g = grown(i); if (g <= 0f) continue
                    val to = (g * lines).let { if (it >= lines) lines else it.toInt() }
                    val near = i in window || window.isEmpty()
                    val a = (if (note.done) 0.34f else 1f) * (if (near) 1f else 0.5f)
                    val down = (n - 1 - i) and 1 == 0 // to and fro, counted from the oldest: a new note changes nothing in the cloth
                    for (k in 0 until to) {
                        val r = if (down) k else lines - 1 - k
                        if (kind.over(r, n - 1 - i) == under) continue
                        val half = h * if (under) 0.32f else 0.42f
                        drawLine(colors[kind.ordinal], Offset(x, y(r) - half), Offset(x, y(r) + half), if (under) w * 0.42f else w * 0.68f, StrokeCap.Round, alpha = a * if (under) 0.4f else 1f)
                    }
                }
                if (under) for (r in 0 until lines) {
                    drawLine(c.lineStrong, Offset(0f, y(r)), Offset(edge.coerceIn(0f, size.width), y(r)), 1.dp.toPx(), alpha = 0.55f)
                    if (edge < size.width) drawLine(c.lineStrong, Offset(edge.coerceAtLeast(0f), y(r)), Offset(size.width, y(r)), 1.2.dp.toPx(), alpha = 0.8f)
                }
            }
            // the shuttle: it crosses with a new note, and waits at the edge between two
            val sx = eye + p * w
            if (n == 0) shuttle(Offset(size.width * 0.5f, y0 + lines * h / 2), own.solid, c.text, c.bg, 0f)
            else if (b < 1f && sx in -w..size.width + w) { val s = if ((n - 1) and 1 == 0) b else 1 - b; shuttle(Offset(sx, y0 + s * lines * h), colors[rows[0].weft.ordinal], c.text, c.bg, 0f) }
            else if (open.value >= 1f && edge + 26.dp.toPx() < size.width) {
                val home = Offset(edge + 24.dp.toPx(), y0 + lines * h * 0.5f)
                drawLine(colors[rows[0].weft.ordinal], Offset(sx, y0 + lines * h - h * 0.5f), Offset(home.x, home.y + 10.dp.toPx()), 1.6.dp.toPx(), StrokeCap.Round)
                shuttle(home, colors[rows[0].weft.ordinal], c.text, c.bg, 0f)
            }
            // which part of the cloth is in the list below
            if (!window.isEmpty() && n > window.last - window.first + 1) {
                val x1 = eye + (p - window.last - 0.5f) * w; val x2 = eye + (p - window.first + 0.5f) * w
                drawLine(own.solid, Offset(x1.coerceAtLeast(0f), y0 + lines * h + 2.dp.toPx()), Offset(x2.coerceAtMost(size.width), y0 + lines * h + 2.dp.toPx()), 2.5.dp.toPx(), StrokeCap.Round)
            }
            if (held) { val x = eye + (p - p.roundToInt()) * w; for (s in listOf(-1, 1)) drawLine(c.text, Offset(x + s * w * 0.62f, y0 - 3.dp.toPx()), Offset(x + s * w * 0.62f, y0 + lines * h + 3.dp.toPx()), 1.6.dp.toPx(), StrokeCap.Round) }
            // where a month begins
            if (!small && n > 0 && !held) {
                var free = 0f
                for (i in last downTo first) {
                    if (i + 1 < n && month(rows[i].at) == month(rows[i + 1].at)) continue
                    val x = (eye + (p - i - 0.5f) * w).coerceAtLeast(6.dp.toPx())
                    if (x < free || x > size.width - 30.dp.toPx() || grown(i) < 1f && open.value < 1f) continue
                    val t = measure.measure(monthName(rows[i].at), meta, softWrap = false, maxLines = 1)
                    if (x + t.size.width > size.width) continue
                    drawText(t, topLeft = Offset(x, high.toPx() + 1.dp.toPx()))
                    free = x + t.size.width + 10.dp.toPx()
                }
            }
        }
        if (held && !small) Row(Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp).clip(Shape.full).background(c.ink).padding(horizontal = 12.dp, vertical = 3.dp)) { Say(words(place.roundToInt()), Type.caption, Modifier.widthIn(max = 420.dp), c.onInk, 1) }
    }
}

private fun month(at: Long) = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).let { it.year * 12 + it.monthValue }
/** Whether both are of one month of one year. */
internal fun sameMonth(a: Long, b: Long) = month(a) == month(b)
internal fun monthName(at: Long) = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).let { d -> d.month.getDisplayName(TextStyle.SHORT_STANDALONE, Locale.getDefault()) + if (d.year == java.time.LocalDate.now().year) "" else " ${d.year}" }

/** The small boat that carries the thread. */
private fun DrawScope.shuttle(at: Offset, thread: Color, ink: Color, ground: Color, turn: Float) = rotate(turn, at) {
    val l = 15.dp.toPx(); val w = 5.dp.toPx()
    val p = Path().apply { moveTo(at.x, at.y - l); quadraticTo(at.x + w * 1.7f, at.y, at.x, at.y + l); quadraticTo(at.x - w * 1.7f, at.y, at.x, at.y - l); close() }
    drawPath(p, ground, style = Stroke(3.dp.toPx(), join = StrokeJoin.Round))
    drawPath(p, ink)
    drawLine(ground, Offset(at.x, at.y - l * 0.36f), Offset(at.x, at.y + l * 0.36f), w * 0.95f, StrokeCap.Round)
    for (k in -2..2) drawLine(thread, Offset(at.x - w * 0.3f, at.y + k * l * 0.14f), Offset(at.x + w * 0.3f, at.y + k * l * 0.14f - 0.8.dp.toPx()), 1.5.dp.toPx(), StrokeCap.Round)
}

/** The sign of this place: a small woven square. */
@Composable
internal fun ClothTile(size: Dp, modifier: Modifier = Modifier) {
    val own = Ui.dye; val c = Ui.c
    val kinds = listOf(Weft.WORDS, Weft.SOUND, Weft.WORDS, Weft.LINK, Weft.WORDS).map { it.color() }
    Canvas(modifier.size(size).clip(Shape.full).background(own.tint)) {
        val n = 5; val cell = this.size.width / (n + 1.4f); val off = cell * 1.2f
        for (r in 0 until n) drawLine(c.lineStrong, Offset(0f, off + r * cell), Offset(this.size.width, off + r * cell), cell * 0.24f)
        for (i in 0 until n) for (r in 0 until n) if ((r + i) and 1 == 0) drawLine(kinds[i], Offset(off + i * cell, off + r * cell - cell * 0.38f), Offset(off + i * cell, off + r * cell + cell * 0.38f), cell * 0.66f, StrokeCap.Round)
    }
}

/** Nothing kept yet. */
@Composable
internal fun NotesEmpty(sieved: Boolean, onAll: () -> Unit) = Column(Modifier.fillMaxSize().padding(horizontal = 32.dp), Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
    if (sieved) { Say("Nothing of this kind", Type.title); Button("Show all notes", kind = Btn.TONAL, small = true, onClick = onAll) }
    else {
        Say("A cloth only you can see", Type.headline)
        Say("Write, speak, take a photo or share something here from another app. Every note becomes a row of the cloth above, the same on all your devices.", Type.body, color = Ui.c.text2)
        Say("A word with # in front, like #ideas, puts notes together.", Type.body, color = Ui.c.text2)
    }
}

// ---- one note

/** The stitches a patch is sewn on with. A new one is sewn once round; a finished one keeps only a pale seam. */
@Composable
internal fun Modifier.sewn(color: Color, corner: Dp, fresh: Boolean, done: Boolean): Modifier {
    val still = Ui.still
    val run = remember { Animatable(if (fresh && !still) 0f else 1f) }
    LaunchedEffect(Unit) { if (run.value < 1f) run.animateTo(1f, tween(760, 60, Film.glide)) }
    val tone by animateFloatAsState(if (done) 0.35f else 1f, tween(if (still) 0 else 300), label = "seam")
    return drawWithCache {
        val inset = 4.dp.toPx(); val r = (corner.toPx() - inset).coerceAtLeast(2f)
        val edge = Path().apply { addRoundRect(RoundRect(Rect(inset, inset, size.width - inset, size.height - inset), CornerRadius(r))) }
        val m = PathMeasure().apply { setPath(edge, true) }
        val part = Path()
        val look = Stroke(1.7.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.5.dp.toPx())))
        onDrawWithContent {
            drawContent()
            val v = run.value
            if (v >= 1f) drawPath(edge, color, tone, look)
            else { part.reset(); m.getSegment(0f, m.length * v, part, true); drawPath(part, color, tone, look) }
        }
    }
}

/** The knot on the thread of the page: open while the note is, tied when it is done. */
@Composable
internal fun KnotTick(done: Boolean, color: Color, what: String, enabled: Boolean, modifier: Modifier, onChange: (Boolean) -> Unit) {
    val ground = Ui.dye.ground
    val tap = haptics()
    val k by animateFloatAsState(if (done) 1f else 0f, Motion.tie(Ui.still), label = "knot")
    val sign = remember { Path() }
    Canvas(
        modifier.size(48.dp).toggleable(done, enabled = enabled, role = Role.Checkbox) { tap.play(if (it) Tap.LOCK else Tap.PICK); onChange(it) }.semantics { contentDescription = "Done: $what" },
    ) {
        val r = 9.dp.toPx(); val p = center
        drawCircle(ground, r + 3.dp.toPx(), p)
        drawCircle(color, r, p, style = Stroke(2.4.dp.toPx()))
        val f = k.coerceAtLeast(0f)
        if (f > 0f) {
            drawCircle(color, r * f.coerceAtMost(1.15f), p)
            sign.reset(); sign.moveTo(p.x - r * 0.42f, p.y + r * 0.02f); sign.lineTo(p.x - r * 0.1f, p.y + r * 0.34f); sign.lineTo(p.x + r * 0.46f, p.y - r * 0.32f)
            drawPath(sign, ground, f.coerceIn(0f, 1f), Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
