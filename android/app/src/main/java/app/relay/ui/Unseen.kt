package app.relay.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.relay.R
import app.relay.core.Event
import app.relay.core.Unseen
import kotlin.math.cos
import kotlin.math.exp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// ---- a reaction nobody saw is not lost
//
// What was reacted to one's messages while the phone was locked, the app closed or another chat open waits (core Chats.unseen) until its message is
// before somebody's eyes. Then it has its moment as if it came now, one after the other, once and never again. A page that was opened with nothing
// unread goes to those messages by itself and comes back; from what is still to be read, or being written, nobody is taken away: a small sign tells
// of it, and the reaction waits until its message comes into sight.

/** So many are shown one by one; what is left after them comes together, in one movement. */
internal const val ONE_BY_ONE = 5
private const val SETTLE = 420L

@Stable
internal class Echoes(private val list: LazyListState, private val least: Float) {
    /** What waits, in the order in which it came. */
    var waiting by mutableStateOf<List<Unseen>>(emptyList()); private set
    /** Messages that are lit in place of a movement, where none is wanted. */
    var lit by mutableStateOf(emptySet<String>()); private set
    /** The page goes to the messages by itself just now. */
    var tour by mutableStateOf(false)
    private var known by mutableStateOf(false); private var begun by mutableStateOf(false)
    private val done = HashSet<Triple<String, String, Long>>()
    private fun key(x: Unseen) = Triple(x.guid, x.who, x.at)

    fun load(all: List<Unseen>) { waiting = all.filter { key(it) !in done }; known = true }

    /** Those whose message can be seen, at least a good part of it. */
    fun inSight(): List<Unseen> {
        if (waiting.isEmpty()) return emptyList()
        val l = list.layoutInfo
        val rows = l.visibleItemsInfo.filter { minOf(it.offset + it.size, l.viewportEndOffset) - maxOf(it.offset, l.viewportStartOffset) >= minOf(it.size * 0.5f, least) }.mapTo(HashSet()) { it.key }
        return waiting.filter { it.guid in rows }
    }
    /** Those the small sign tells of: out of sight, and the page does not go there by itself. */
    val hidden by derivedStateOf { if (tour || !begun || waiting.isEmpty()) emptyList() else waiting - inSight().toSet() }

    private suspend fun sighted(): List<Unseen> { while (true) { snapshotFlow { inSight() }.first { it.isNotEmpty() }; delay(200); inSight().let { if (it.isNotEmpty()) return it } } }

    /** From now on they are seen; the answer is what there really is to show. */
    private suspend fun take(all: List<Unseen>, seen: suspend (List<Unseen>) -> List<Unseen>): List<Unseen> {
        done += all.map(::key); waiting = waiting - all.toSet()
        return seen(all).also { if (it.isNotEmpty()) looksOn?.invoke(it) }
    }

    /** Somebody who touches the list stops the page's own way; that must not end what is shown here. */
    private suspend fun moved(go: suspend () -> Boolean): Boolean = try { go() } catch (x: CancellationException) { currentCoroutineContext().ensureActive(); false }

    /** Runs as long as the page is looked at. [first]: it was opened just now, and [free] says whether it may move by itself. */
    suspend fun play(stage: Theatre?, first: Boolean, free: () -> Boolean, seen: suspend (List<Unseen>) -> List<Unseen>, go: suspend (String) -> Boolean, back: suspend () -> Unit) {
        snapshotFlow { known }.first { it }
        tour = first && stage != null && waiting.isNotEmpty() && free()
        begun = true
        var alone = 0; var went = false
        try {
            if (waiting.isNotEmpty()) delay(SETTLE) // the list has to stand first
            while (true) {
                if (tour && (waiting.isEmpty() || !free())) { if (went && waiting.isEmpty() && free()) moved { back(); true }; tour = false; went = false }
                val batch = if (tour) waiting else sighted()
                if (stage == null) {
                    val real = take(batch, seen)
                    if (real.isNotEmpty()) { lit = real.mapTo(HashSet()) { it.guid }; delay(1_700); lit = emptySet() }
                } else if (alone >= ONE_BY_ONE && batch.size > 1) {
                    val real = take(batch, seen)
                    if (real.isNotEmpty()) shown(stage, Garland(real.map { it.emoji to stage.cloths[it.guid]?.takeIf { f -> f.alive } }).also { stage.play(it) })
                } else {
                    val one = batch.first()
                    if (tour && one !in inSight()) {
                        went = true
                        if (!moved { go(one.guid) } || one !in inSight()) { tour = false; continue }
                        delay(SETTLE / 2)
                        if (!tour) continue
                    }
                    val x = take(listOf(one), seen).firstOrNull() ?: continue
                    val f = withTimeoutOrNull(500) { while (stage.cloths[x.guid]?.alive != true) delay(16); stage.cloths[x.guid] }
                    if (f != null) shown(stage, stage.feel(x.emoji, f, true)) else { lit = setOf(x.guid); delay(1_200); lit = emptySet() }
                    alone++
                }
                if (waiting.isEmpty()) alone = 0
            }
        } finally { tour = false; lit = emptySet() }
    }
    private suspend fun shown(stage: Theatre, a: Act) { withTimeoutOrNull(4_000) { snapshotFlow { a in stage.playing() }.first { !it } }; delay(120) }

    companion object { /** A test looks on: what is shown just now. */ @Volatile internal var looksOn: ((List<Unseen>) -> Unit)? = null }
}

/** The unseen reactions of [chat] on its page. [go] brings a message into sight, [back] leads to the newest again. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun rememberEchoes(chat: String, list: LazyListState, stage: Theatre?, ready: Boolean, free: () -> Boolean, go: suspend (String) -> Boolean, back: suspend () -> Unit): Echoes {
    val a = LocalActs.current; val life = LocalLifecycleOwner.current.lifecycle
    val least = with(LocalDensity.current) { 48.dp.toPx() }
    val x = remember(chat, list) { Echoes(list, least) }
    val may by rememberUpdatedState(free); val writes by rememberUpdatedState(WindowInsets.isImeVisible)
    val goes by rememberUpdatedState(go); val returns by rememberUpdatedState(back)
    var opened by rememberSaveable(chat) { mutableStateOf(false) } // not on the way back from another page
    LaunchedEffect(x, stage, ready) {
        if (ready) life.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            launch { a.chats.unseen(chat).collect { x.load(it) } }
            launch { list.interactionSource.interactions.collect { if (it is DragInteraction.Start) x.tour = false } }
            val first = !opened; opened = true
            x.play(stage, first, { may() && !writes }, { a.chats.seen(it) }, { goes(it) }, { returns() })
        }
    }
    return x
}

/** Tells of reactions whose messages are out of sight. A touch leads to the one that came first. */
@Composable
internal fun EchoSign(x: Echoes, modifier: Modifier = Modifier, /** Whether that message is older than what is in sight. */ up: (Unseen) -> Boolean, onGo: (String) -> Unit) {
    val all = x.hidden
    val older by remember(x) { derivedStateOf { x.hidden.firstOrNull()?.let(up) != false } }
    if (all.isEmpty()) return
    val c = Ui.c; val said = (if (all.size == 1) "A reaction you have not seen" else "${all.size} reactions you have not seen")
    Row(modifier.padding(12.dp).clip(Shape.full).background(c.surface).border(1.dp, c.line, Shape.full).clickable { onGo(all.first().guid) }
        .clearAndSetSemantics { contentDescription = said; liveRegion = LiveRegionMode.Polite; onClick("Go to the message") { onGo(all.first().guid); true } }.heightIn(min = 44.dp).padding(start = 14.dp, end = 10.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Say(all.map { it.emoji }.distinct().takeLast(3).joinToString(" "), Type.body, lines = 1)
        if (all.size > 1) Say("${all.size}", Type.label, color = c.text)
        Glyph(R.drawable.ic_keyboard_arrow_down, Modifier.graphicsLayer { rotationZ = if (older) 180f else 0f }, tint = c.text)
    }
}

/** Many reactions together: each comes up from its message and is hung on a thread across the page, a garland; then all of it fades. */
internal class Garland(all: List<Pair<String, Fabric?>>) : Act(2_300f) {
    override val room get() = Span.PAGE
    private val beads = if (all.size <= MOST) all else all.distinctBy { it.first }.let { d -> (d + all.filter { x -> d.none { it === x } }).take(MOST) }
    private val home = arrayOfNulls<Offset>(beads.size); private var hit = false
    private val lines = Path(); private var laid = Size.Zero
    override fun step(s: Theatre, t: Float) { if (!hit) { hit = true; s.kick(2.4f) } }

    override fun DrawScope.draw(s: Theatre, t: Float) {
        val p = s.paints ?: return
        val a = minOf(1f, (long - t) / 300f).coerceIn(0f, 1f); val on = gentle(t / 260f)
        drawRect(p.c.bg, alpha = 0.55f * a * on)
        val per = if (size.width < 360.dp.toPx()) 5 else 6; val rows = (beads.size + per - 1) / per; val gap = 92.dp.toPx(); val sag = 26.dp.toPx()
        fun high(r: Int) = size.height * 0.42f + (r - (rows - 1) / 2f) * gap - sag
        if (laid != size) { laid = size; lines.rewind(); for (r in 0 until rows) { lines.moveTo(-10f, high(r)); lines.quadraticTo(size.width / 2, high(r) + 2 * sag, size.width + 10f, high(r)) } }
        drawPath(lines, p.dye.solid, a * on, Stroke(3.dp.toPx(), cap = StrokeCap.Round))
        // All of them are drawn once, in the first frame; from then on they are only moved.
        val signs = beads.map { (e, _) -> s.once(listOf("bead", e)) { val m = p.measure.measure(e, TextStyle(fontSize = with(p.density) { 34.dp.toSp() })); flat(Rect(-m.size.width / 2f, -m.size.height / 2f, m.size.width / 2f, m.size.height / 2f)) { drawText(m, topLeft = Offset(-m.size.width / 2f, -m.size.height / 2f)) } } }
        beads.forEachIndexed { i, (_, f) ->
            val start = home[i] ?: ((s.at(f?.place)?.let { Offset(it.left + 26.dp.toPx(), it.bottom) }) ?: Offset(size.width * (0.1f + 0.8f * lot(i)), -40.dp.toPx())).also { home[i] = it }
            val r = i / per; val n = minOf(per, beads.size - r * per); val u = (i % per + 1f) / (n + 1f)
            val knot = Offset(size.width * u, high(r) + 4 * sag * u * (1 - u))
            val since = t - 90f - i * 45f; if (since <= 0f) return@forEachIndexed
            val k = springy(since / 640f); val end = Offset(knot.x, knot.y + 34.dp.toPx()); val at = mid(start, end, k)
            if (k > 0.6f) drawLine(p.dye.solid, knot, Offset(at.x, at.y - 16.dp.toPx()), 2.dp.toPx(), StrokeCap.Round, alpha = a * ((k - 0.6f) / 0.4f).coerceIn(0f, 1f))
            rotate(14f * exp(-since / 520f) * cos(since / 110f + i), knot) { put(signs[i], at, a * gentle(since / 120f)) }
        }
    }
    private companion object { const val MOST = 18 }
}

// ---- in the list of chats

/** A reaction that comes while the list of chats is before somebody's eyes; each one is another. */
class Visit internal constructor(val emoji: String)

@Composable
internal fun rememberVisits(): SnapshotStateMap<String, Visit> {
    val e = LocalActs.current.engine; val life = LocalLifecycleOwner.current.lifecycle
    val all = remember { mutableStateMapOf<String, Visit>() }
    LaunchedEffect(e) { life.repeatOnLifecycle(Lifecycle.State.RESUMED) {
        try { e.events.collect { x ->
            val chat = (x as? Event.Reacted)?.message?.chat
            if (chat != null && !e.shows(chat)) { val v = Visit(x.emoji); all[chat] = v; launch { delay(VISIT + 100L); if (all[chat] === v) all.remove(chat) } }
        } } finally { all.clear() }
    } }
    return all
}

/** It is let down on a thread beside the face, hangs there for a moment and is drawn up again. Without movement it is only there. */
@Composable
internal fun VisitSign(v: Visit, thread: Color, modifier: Modifier = Modifier) {
    val c = Ui.c; val still = Ui.still
    val t = remember(v) { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(v) { if (!still) { t.animateTo(1f, Motion.tie()); delay(VISIT - 900L); t.animateTo(0f, tween(220)) } }
    val size = with(LocalDensity.current) { 15.dp.toSp() }
    Box(modifier.size(26.dp).graphicsLayer { translationY = -36.dp.toPx() * (1f - t.value); alpha = (t.value * 2.5f).coerceIn(0f, 1f) }.clearAndSetSemantics { contentDescription = "New reaction ${v.emoji}" }, Alignment.Center) {
        Canvas(Modifier.size(26.dp)) { if (!still) drawLine(thread, Offset(center.x, -(36.dp.toPx()) * t.value), center, 2.dp.toPx(), StrokeCap.Round); drawCircle(c.surface); drawCircle(thread, this.size.minDimension / 2, style = Stroke(1.5.dp.toPx())) }
        Say(v.emoji, Type.label.copy(fontSize = size, lineHeight = size), lines = 1)
    }
}
private const val VISIT = 2_600L
