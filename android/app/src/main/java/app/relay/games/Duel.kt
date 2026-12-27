package app.relay.games

import androidx.compose.ui.platform.testTag
import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Contact
import app.relay.core.Duel
import app.relay.core.Engine
import app.relay.ui.Avatar
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Card
import app.relay.ui.Dye
import app.relay.ui.Glyph
import app.relay.ui.Item
import app.relay.ui.Knot
import app.relay.ui.Line
import app.relay.ui.LocalActs
import app.relay.ui.LocalNav
import app.relay.ui.Page
import app.relay.ui.Pluck
import app.relay.ui.Say
import app.relay.ui.Section
import app.relay.ui.Shape
import app.relay.ui.TopBar
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.Whole
import app.relay.ui.cloth
import app.relay.ui.cord
import app.relay.ui.dyeOf
import app.relay.ui.future
import app.relay.ui.gameName
import app.relay.ui.knot
import app.relay.ui.rememberPluck
import app.relay.ui.safeBottom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import app.relay.core.Room as Table

// "The rope": every score between two people is a rope pulled between them. You hold the left end (a bead),
// they hold the right (an open ring). The app's knot is tied into the rope and sits on the side of the one who
// leads, further out the more they lead. Under it hang the last games, newest on the right, the same marks again:
// a bead you won, a ring they won, a short tie a draw. Games won in a row are bound together by a cord.

// ---- the numbers

/** Two people's results in one game, from this phone's side. [past]: the last results, newest last. */
@Immutable
class Score(val won: Int, val lost: Int, val drawn: Int, val past: String) {
    val games get() = won + lost + drawn

    /** Where the knot sits: -1 at their end, 1 at yours. Held back a little while there are only a few games. */
    fun lean(): Float = if (games == 0) 0f else ((won - lost) / (games + 2f)).coerceIn(-1f, 1f)

    /** The newest result and how many times it came in a row. */
    val run: Pair<Char, Int> get() { val c = past.lastOrNull() ?: return ' ' to 0; return c to past.takeLastWhile { it == c }.length }

    /** The score before the newest game: its letter taken away. */
    fun before(): Score? = when (past.lastOrNull()) {
        'w' -> Score(won - 1, lost, drawn, past.dropLast(1))
        'l' -> Score(won, lost - 1, drawn, past.dropLast(1))
        'd' -> Score(won, lost, drawn - 1, past.dropLast(1))
        else -> null
    }?.takeIf { it.won >= 0 && it.lost >= 0 && it.drawn >= 0 }

    operator fun plus(o: Score) = Score(won + o.won, lost + o.lost, drawn + o.drawn, "")

    companion object { val NONE = Score(0, 0, 0, "") }
}

fun Duel.score() = Score(won, lost, drawn, past.filter { it == 'w' || it == 'l' || it == 'd' })

private fun count(n: Int, one: String, many: String = one + "s") = if (n == 1) "1 $one" else "$n $many"

/** Who leads and by how many games: said with the word, for it stands under the points of the game that just ended. */
fun lead(s: Score, them: String) = when {
    s.games == 0 -> "No games yet"
    s.won > s.lost -> "You lead by ${count(s.won - s.lost, "game")}"
    s.lost > s.won -> "$them leads by ${count(s.lost - s.won, "game")}"
    else -> "Level"
}

/** Two or more of the same at the end. [inside]: for the middle of a sentence. */
fun streak(s: Score, them: String, inside: Boolean = false): String? {
    val (c, n) = s.run
    if (n < 2) return null
    return when (c) { 'w' -> if (inside) "you have won the last $n" else "You have won the last $n"; 'l' -> "$them has won the last $n"; else -> if (inside) "the last $n were draws" else "The last $n were draws" }
}

private fun standing(s: Score, them: String) = when {
    s.games == 0 -> "no games yet"
    s.won > s.lost -> "you lead ${s.won} to ${s.lost}"
    s.lost > s.won -> "$them leads ${s.lost} to ${s.won}"
    else -> "level at ${s.won} each"
} + if (s.drawn > 0) " with ${count(s.drawn, "draw")}" else ""

/** The one sentence a screen reader says for a score. */
fun spoken(kind: String, them: String, s: Score): String =
    "${gameName(kind)} with $them: ${standing(s, them)}" + (streak(s, them, true)?.let { ", and $it" } ?: "") + "."

/** All games together, for the person's row and page. */
fun overall(s: Score, them: String) = when {
    s.games == 0 -> "No games yet"
    s.won > s.lost -> "You lead ${s.won} to ${s.lost}"
    s.lost > s.won -> "$them leads ${s.lost} to ${s.won}"
    else -> "Level at ${s.won} each"
}

private fun under(kind: String, s: Score, them: String) = streak(s, them)
    ?: if (s.games == 0) "The rope is not tied yet" else if (s.games == 1) "Your first ${gameName(kind)} together" else count(s.games, "game") + " played" + if (s.drawn > 0) ", ${count(s.drawn, "draw")}" else ""

// ---- every score this phone knows, shared by the Play tab, the person's page and their info page

object Tally {
    private val all = MutableStateFlow<List<Duel>?>(null)

    suspend fun refresh(engine: Engine) {
        try { all.value = engine.net().duels().also { Tables.keepScores(engine, it) } } catch (x: CancellationException) { throw x }
        catch (_: Exception) { if (all.value == null) all.value = Tables.lastScores(engine) /* offline: what the phone last knew */ }
    }

    /** A table that just ended brings the new score with it. */
    fun merge(list: List<Duel>) {
        val now = all.value ?: return
        all.value = now.filterNot { d -> list.any { it.with == d.with && it.kind == d.kind } } + list
    }

    @Composable
    fun scores(key: Any? = Unit): List<Duel>? {
        val engine = LocalActs.current.engine
        LaunchedEffect(key) { refresh(engine) }
        return all.collectAsStateWithLifecycle().value
    }
}

/** Every person's scores, by game, only for people with at least one game. */
private fun byPerson(list: List<Duel>): Map<String, Map<String, Score>> =
    list.groupBy { it.with }.mapValues { (_, d) -> d.associate { it.kind to it.score() } }.filterValues { m -> m.values.any { it.games > 0 } }

private fun Map<String, Score>.total() = values.fold(Score.NONE) { a, b -> a + b }

/** A finished table plays its moment only the first time it is seen on this phone. */
private object Seen {
    private const val KEEP = 64
    fun take(context: Context, key: String): Boolean {
        val p = context.getSharedPreferences("head_to_head", Context.MODE_PRIVATE)
        val old = p.getString("seen", "").orEmpty().split('\n').filter { it.isNotEmpty() }
        if (key in old) return false
        p.edit().putString("seen", (old + key).takeLast(KEEP).joinToString("\n")).apply()
        return true
    }
}

// ---- drawing: the rope, and the games hanging under it

/** The rope between two people. [lean] is read while drawing, so a moving knot redraws without recomposing. */
@Composable
private fun Rope(lean: () -> Float, color: Color, modifier: Modifier, pluck: () -> Pluck? = { null }, empty: Boolean = false, tie: () -> Float = { 1f }) = Spacer(
    modifier.drawWithCache {
        val y = size.height * 0.68f
        val s = ((y - 2.dp.toPx()) / 5.1f).coerceAtLeast(1f)
        val w = (s * 0.55f).coerceIn(2.dp.toPx(), 5.dp.toPx())
        val end = (w * 1.3f).coerceAtLeast(4.dp.toPx())
        val left = end + 1.dp.toPx(); val right = size.width - end - 1.dp.toPx()
        val reach = ((right - left) / 2 - 2.7f * s - end).coerceAtLeast(0f)
        val tied = if (empty) null else Knot.running(0f, y - 3 * s, s, w, -0.4f * s, 0.4f * s)
        val swing = 5.dp.toPx()
        onDrawBehind {
            val mid = size.width / 2
            if (tied == null) {
                drawLine(color.copy(alpha = 0.7f), Offset(left, y), Offset(right, y), 2.dp.toPx(), StrokeCap.Round, future())
                knot(Offset(mid, y), color, Color.Transparent, 6.dp.toPx(), open = true, ring = 2.dp.toPx())
                return@onDrawBehind
            }
            val p = pluck()
            fun dy(x: Float) = if (p == null || p.still) 0f else swing * p.at(((x - left) / (right - left)).coerceIn(0f, 1f))
            val x = mid - lean().coerceIn(-1.2f, 1.2f) * reach
            drawLine(color.copy(alpha = 0.6f), Offset(mid, y - 8.dp.toPx()), Offset(mid, y + 8.dp.toPx()), 1.5.dp.toPx(), StrokeCap.Round) // the middle
            fun part(a: Float, b: Float) = Path().apply { for (i in 0..48) { val px = a + (b - a) * i / 48f; if (i == 0) moveTo(px, y + dy(px)) else lineTo(px, y + dy(px)) } }
            val k = tie().coerceIn(0f, 1f)
            if (k >= 1f) cord(part(left, right - end), color, w)
            else { // the first game: both ends are pulled in while the knot is tied
                drawLine(color.copy(alpha = 0.7f * (1f - k)), Offset(left, y), Offset(right, y), 2.dp.toPx(), StrokeCap.Round, future())
                if (k > 0f) { cord(part(left, left + (x - left) * k), color, w); cord(part(right - end - (right - end - x) * k, right - end), color, w) }
            }
            if (k > 0f) translate(x, dy(x)) { (if (k >= 1f) tied.whole else tied.upTo(k)).forEach { cord(it, color, w) } }
            drawCircle(color, end, Offset(left, y)) // yours: a bead
            drawCircle(color, end - 1.dp.toPx(), Offset(right, y), style = Stroke(2.dp.toPx())) // theirs: an open ring
        }
    },
)

/** A thin rope with a bead for a knot, for rows. */
private fun DrawScope.smallRope(s: Score?, color: Color, faint: Color) {
    val y = size.height / 2; val r = (size.height * 0.26f).coerceAtMost(4.dp.toPx())
    val left = r; val right = size.width - r; val mid = size.width / 2
    if (s == null || s.games == 0) { drawLine(faint, Offset(left, y), Offset(right, y), 1.5.dp.toPx(), StrokeCap.Round, future()); return }
    drawLine(color.copy(alpha = 0.55f), Offset(mid, y - r * 1.4f), Offset(mid, y + r * 1.4f), 1.dp.toPx())
    drawLine(color, Offset(left, y), Offset(right, y), 2.dp.toPx(), StrokeCap.Round)
    drawCircle(color, r, Offset(mid - s.lean() * (mid - left - r), y))
}

/**
 * The last games on a thread, newest on the right: a bead for a win, a ring for a loss, a tie for a draw.
 * [drop] (0 to 1) brings the newest one down and moves the others one place to the left; [bind] ties the streak.
 */
@Composable
private fun Games(past: String, cap: Int, color: Color, modifier: Modifier, drop: () -> Float = { 1f }, bind: () -> Float = { 1f }) = Spacer(
    modifier.drawBehind {
        if (past.isEmpty()) return@drawBehind
        val shown = past.takeLast(cap)
        val off = if (past.length > cap) past[past.length - cap - 1] else null
        val r = minOf(size.height * 0.24f, 4.5.dp.toPx())
        val step = minOf(size.width / cap, r * 3.4f)
        val right = size.width / 2 + step * (cap - 1) / 2f
        val left = size.width / 2 - step * (cap - 1) / 2f
        val y = size.height * 0.62f
        val p = drop().coerceIn(0f, 1f)
        fun x(back: Int) = if (back == 0) right else right - (back - 1 + p) * step
        // the thread: dashed where games are still to come, whole under the ones played
        val first = x(shown.lastIndex)
        if (first > left) drawLine(color.copy(alpha = 0.32f), Offset(left - r, y), Offset(first - r, y), 1.dp.toPx(), StrokeCap.Round, future())
        drawLine(color.copy(alpha = 0.55f), Offset(first, y), Offset(right + r, y), 1.5.dp.toPx(), StrokeCap.Round)
        // the streak, bound by a cord
        val (c, n) = Score(0, 0, 0, past).run
        val b = bind().coerceIn(0f, 1f)
        if (n >= 2 && c != 'd' && b > 0f && p >= 1f) { // wrapped together, from the newest back
            val pad = r * 1.75f; val to = x(minOf(n, shown.length) - 1) - pad; val from = right + pad
            val left2 = from - (from - to) * b; val h = pad * 2
            drawRoundRect(color, Offset(left2, y - h / 2), androidx.compose.ui.geometry.Size(from - left2, h), androidx.compose.ui.geometry.CornerRadius(h / 2), style = Stroke(1.6.dp.toPx()))
        }
        fun mark(ch: Char, at: Offset, alpha: Float) = when (ch) {
            'w' -> drawCircle(color, r, at, alpha)
            'l' -> drawCircle(color, r - 0.8.dp.toPx(), at, alpha, Stroke(1.6.dp.toPx()))
            else -> drawLine(color, at - Offset(0f, r), at + Offset(0f, r), 2.dp.toPx(), StrokeCap.Round, alpha = alpha)
        }
        if (off != null && p < 1f) mark(off, Offset(right - (cap - 1 + p) * step, y), 1f - p)
        shown.forEachIndexed { i, ch ->
            val back = shown.lastIndex - i
            if (back == 0) mark(ch, Offset(right, y - (1f - p) * (y + r)), (p * 3f).coerceAtMost(1f)) else mark(ch, Offset(x(back), y), 1f)
        }
    },
)

/** A number that rolls from [old] to [now] while [roll] goes from 0 to 1. */
@Composable
private fun Count(old: Int, now: Int, roll: () -> Float, style: TextStyle, color: Color) {
    if (old == now) return Say("$now", style, color = color, lines = 1)
    Box(Modifier.clipToBounds(), Alignment.Center) {
        Say("$now", style, Modifier.graphicsLayer { val p = roll(); translationY = (1f - p) * size.height; alpha = p }, color, 1)
        Say("$old", style, Modifier.graphicsLayer { val p = roll(); translationY = -p * size.height * 0.8f; alpha = 1f - p }, color, 1)
    }
}

// ---- the score of one game between two people

/**
 * The score of one game between this person and [them]. [fresh]: the newest game has just ended here, so the card
 * starts from the score before it, pulls the knot, rolls the number and hangs the new game on the thread (about 1.5 s;
 * a tap ends it). [onCloth]: woven in the game's colour, for the end of a game; otherwise a quiet card.
 * [low]: the small form for a small phone, without the thread of the last games; [note] then stands in the last line.
 */
@Composable
fun ScoreCard(kind: String, them: String, now: Score, modifier: Modifier = Modifier, fresh: Boolean = false, onCloth: Boolean = true, low: Boolean = false, note: String = "", feet: (@Composable (Color) -> Unit)? = null) {
    val c = Ui.c
    val dye: Dye = gameDye(kind)
    val ink = if (onCloth) dye.onCloth else dye.solid
    val text = if (onCloth) dye.onCloth else c.text
    val soft = if (onCloth) dye.onCloth else c.text2
    val old = if (fresh) now.before() else null
    val play = old != null && !Ui.still
    val sig = "${now.won}.${now.lost}.${now.drawn}.${now.past}.$play"
    val lean = remember(sig) { Animatable(if (play) old!!.lean() else now.lean()) }
    val roll = remember(sig) { Animatable(if (play) 0f else 1f) }
    val drop = remember(sig) { Animatable(if (play) 0f else 1f) }
    val bind = remember(sig) { Animatable(if (play) 0f else 1f) }
    val tie = remember(sig) { Animatable(if (play && old!!.games == 0) 0f else 1f) }
    val wave = remember(sig) { Animatable(1f) }
    val pluck = rememberPluck()
    var moving by remember(sig) { mutableStateOf(play) }
    var job by remember(sig) { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val held = LocalEndHeld.current
    LaunchedEffect(sig, held) {
        if (!play || held) return@LaunchedEffect
        job = launch {
            delay(450) // the old score first, long enough to be seen
            launch { lean.animateTo(now.lean(), spring(0.5f, 220f)) } // the tug
            launch { tie.animateTo(1f, tween(700, easing = FastOutSlowInEasing)) }
            launch { pluck.go() }
            if (onCloth) launch { wave.snapTo(0f); wave.animateTo(1f, tween(1100, easing = LinearEasing)) } // the cloth shivers once
            delay(120)
            launch { roll.animateTo(1f, tween(420, easing = FastOutSlowInEasing)) }
            drop.animateTo(1f, tween(560, easing = LinearOutSlowInEasing))
            bind.animateTo(1f, tween(380))
        }
        job?.join()
        moving = false
    }
    fun skip() = scope.launch { job?.cancel(); moving = false; lean.snapTo(now.lean()); roll.snapTo(1f); drop.snapTo(1f); bind.snapTo(1f); tie.snapTo(1f); wave.snapTo(1f) }
    val after by remember(sig) { derivedStateOf { roll.value >= 0.5f } }
    val shown = if (after || old == null) now else old

    val shiver = if (wave.value < 1f) 2f * (1f - wave.value) else 0f
    val ground = if (onCloth) Modifier.clip(Shape.l).cloth(dye.cloth, shiver, phase = { wave.value * 14f }) else Modifier.clip(Shape.l).background(c.surface).border(1.dp, c.line, Shape.l)
    Whether(
        modifier.fillMaxWidth().then(ground)
            .pointerInput(play) { if (play) detectTapGestures { if (moving) skip() } }
            .clearAndSetSemantics { contentDescription = spoken(kind, them, now) + if (note.isEmpty()) "" else " $note"; if (onCloth) liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = 18.dp, vertical = if (low) 10.dp else 16.dp),
    ) {
        // At the end the ribbons of both run into the card: their signs and names stand under them.
        if (feet != null) Box(Modifier.fillMaxWidth().layoutId(BRIEF)) { feet(text) } else Row(Modifier.fillMaxWidth().layoutId(BRIEF)) {
            Say("You", Type.label, Modifier.weight(1f), soft, 1)
            Say(them, Type.label, Modifier.weight(1f), soft, 1, TextAlign.End)
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.Bottom) {
            Count(old?.won ?: now.won, now.won, { roll.value }, Type.number, text)
            Rope({ lean.value }, ink, Modifier.weight(1f).height(if (low) 48.dp else 72.dp), { if (moving) pluck else null }, tie = { tie.value })
            Count(old?.lost ?: now.lost, now.lost, { roll.value }, Type.number, text)
        }
        if (now.past.isNotEmpty() && !low) Games(now.past, 10, ink, Modifier.fillMaxWidth().height(26.dp).padding(top = 2.dp), { drop.value }, { bind.value })
        Say(lead(shown, them), Type.title, Modifier.fillMaxWidth().layoutId(BRIEF).padding(top = if (low) 0.dp else 6.dp), text, align = TextAlign.Center)
        Say(note.ifEmpty { under(kind, shown, them) }, Type.bodySmall, Modifier.fillMaxWidth(), soft, align = TextAlign.Center)
    }
}

/** One below the other, and all of it, or, where the room is not high enough for that, only what is marked [BRIEF]: nothing in it is ever cut. */
@Composable
private fun Whether(modifier: Modifier, content: @Composable () -> Unit) = Layout(content, modifier) { all, room ->
    val gap = 2.dp.roundToPx(); val each = all.map { it to it.measure(Constraints(minWidth = room.minWidth, maxWidth = room.maxWidth)) }
    fun high(l: List<Pair<Measurable, Placeable>>) = l.sumOf { it.second.height } + gap * (l.size - 1).coerceAtLeast(0)
    val shown = if (high(each) <= room.maxHeight) each else each.filter { it.first.layoutId == BRIEF }
    layout(room.maxWidth, high(shown).coerceIn(room.minHeight, room.maxHeight)) { var y = 0; shown.forEach { (_, p) -> p.place(0, y); y += p.height + gap } }
}
private const val BRIEF = "brief"

/** Before the first game between two people: the rope is not tied yet. */
@Composable
fun FirstMeeting(kind: String, them: String, modifier: Modifier = Modifier) {
    val c = Ui.c
    val dye = gameDye(kind)
    Column(
        modifier.fillMaxWidth().clip(Shape.l).background(c.surface).border(1.dp, c.line, Shape.l)
            .clearAndSetSemantics { contentDescription = "Your first ${gameName(kind)} with $them. Whoever wins ties the first knot." }.padding(18.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
    ) {
        Rope({ 0f }, dye.solid, Modifier.fillMaxWidth().height(36.dp), empty = true)
        Say("Your first ${gameName(kind)} with $them", Type.titleSmall, align = TextAlign.Center)
        Say("Whoever wins ties the first knot.", Type.bodySmall, color = c.text2, align = TextAlign.Center)
    }
}

/** One calm row: for tables of three or more. */
@Composable
fun ScoreLine(kind: String, them: String, s: Score, inset: Dp = 16.dp) {
    val c = Ui.c
    val dye = gameDye(kind)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clearAndSetSemantics { contentDescription = spoken(kind, them, s) }.padding(horizontal = inset, vertical = 6.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Say(them, Type.label, lines = 1)
            Say(if (s.games == 0) "First game together" else lead(s, them), Type.caption, color = c.text2, lines = 2)
        }
        val faint = c.lineStrong
        Canvas(Modifier.width(72.dp).height(16.dp)) { smallRope(s, dye.solid, faint) }
        Say(if (s.games == 0) "new" else "${s.won}\u2013${s.lost}", Type.label, Modifier.widthIn(min = 40.dp), lines = 1, align = TextAlign.End)
    }
}

// ---- where the scores appear on the game page

/** The score with each other person at the table, as the service counts it, with their seat's name. */
fun tableScores(t: Table, names: List<String>): List<Pair<String, Score>> {
    val duels = t.duels ?: return emptyList()
    return t.seats.orEmpty().withIndex().filter { (i, s) -> i != t.you && !s.bot && s.account.isNotEmpty() }.map { (i, s) ->
        nameAt(names, i) to (duels.firstOrNull { it.with == s.account && (it.kind == t.kind || it.kind.isEmpty()) }?.score() ?: Score.NONE)
    }
}

/** Three or more at the table: whoever of them this person had played with before this game, with the score as it stands now. The service counts a game between two of them when one of them won it, or nobody did. */
internal fun metBefore(t: Table, names: List<String>): List<Pair<String, Score>> {
    val duels = t.duels ?: return emptyList(); val r = t.game?.obj("result") ?: return emptyList()
    val won = if ("winners" in r) r.ints("winners") else listOf(r.int("winner")).filter { it >= 0 }
    return t.seats.orEmpty().withIndex().filter { (i, s) -> i != t.you && !s.bot && s.account.isNotEmpty() }.mapNotNull { (i, s) ->
        val now = duels.firstOrNull { it.with == s.account && (it.kind == t.kind || it.kind.isEmpty()) }?.score() ?: return@mapNotNull null
        (nameAt(names, i) to now).takeIf { now.games > if (won.isEmpty() || t.you in won || i in won) 1 else 0 }
    }
}

/** One short line for each of them, and nothing at all where there is nobody. */
@Composable
internal fun MetBefore(all: List<Pair<String, Score>>) {
    if (all.isEmpty()) return
    val c = Ui.c
    Column(Modifier.fillMaxWidth().testTag("met-before"), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
        Say("Over all your games", Type.meta, color = c.text2)
        all.forEach { (them, s) -> app.relay.ui.Whole(between(s, them), Type.body.copy(textAlign = TextAlign.Center), Modifier.fillMaxWidth(), c.text, 0.7f, 2) }
    }
}
internal fun between(s: Score, them: String) = when {
    s.won > s.lost -> "You lead ${within(them)} ${s.won} to ${s.lost}"
    s.lost > s.won -> "$them leads you ${s.lost} to ${s.won}"
    else -> "You and ${within(them)} are level at ${s.won}"
}

/** The big moment at the end of a game between two people; it plays once per finished game on this phone. */
@Composable
fun EndScore(t: Table, them: String, s: Score, modifier: Modifier = Modifier, note: String = "") {
    val context = LocalContext.current
    val key = "${t.id}:${t.duels.orEmpty().joinToString(",") { "${it.with}.${it.won}.${it.lost}.${it.drawn}" }}"
    val fresh = remember(key) { Seen.take(context, key) }
    LaunchedEffect(key) { t.duels?.let(Tally::merge) }
    ScoreCard(t.kind, them, s, modifier.testTag("end-score"), fresh = fresh, onCloth = true, low = LocalLow.current, note = note, feet = LocalEndFeet.current)
}

/** Before the round: the standing score with whoever is seated. */
@Composable
fun LobbyScore(t: Table, names: List<String>) {
    val list = tableScores(t, names)
    if (list.isEmpty()) return
    Section("Head to head")
    if (list.size == 1) {
        val (them, s) = list[0]
        if (s.games == 0) FirstMeeting(t.kind, them, Modifier.padding(horizontal = 16.dp))
        else ScoreCard(t.kind, them, s, Modifier.padding(horizontal = 16.dp), onCloth = false)
    } else Card { list.forEach { (them, s) -> ScoreLine(t.kind, them, s) } }
}

// ---- the Play tab: one row for each person

/** "Head to head" on the Play tab. Says nothing until there is a score. */
@Composable
fun HeadToHeadSection(key: Any?) {
    val nav = LocalNav.current
    val people = byPerson(Tally.scores(key).orEmpty())
    if (people.isEmpty()) return
    val engine = LocalActs.current.engine
    val ids = people.keys.toList()
    val contacts by produceState(emptyMap<String, Contact?>(), ids) { value = engine.tx { ids.associateWith { contact(it) } } }
    Section("Head to head")
    Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
        people.entries.sortedByDescending { it.value.total().games }.forEach { (id, scores) ->
            val p = contacts[id]
            PersonScores(id, personName(p), p?.avatar, scores) { nav.go(Page.HeadToHead(id)) }
        }
    }
}

private fun personName(p: Contact?) = p?.shown?.takeIf { it != "Unknown contact" } ?: "Contact"

/** One person and all games at a glance. */
@Composable
fun PersonScores(id: String, name: String, avatar: String?, scores: Map<String, Score>, onClick: () -> Unit) {
    val c = Ui.c
    val all = scores.total()
    val said = "$name: ${standing(all, name)} over all games. " +
        gameKinds.joinToString("; ") { k -> scores[k]?.takeIf { it.games > 0 }?.let { s -> "${gameName(k)} ${s.won} to ${s.lost}" + if (s.drawn > 0) ", ${count(s.drawn, "draw")}" else "" } ?: "${gameName(k)} not played" } + "."
    Column(
        Modifier.fillMaxWidth().clip(Shape.l).background(c.surface).border(1.dp, c.line, Shape.l)
            .clickable(role = Role.Button, onClickLabel = "Open the scores with $name", onClick = onClick)
            .clearAndSetSemantics { contentDescription = said }.padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(id, name, avatar, 40.dp)
            Column(Modifier.weight(1f)) {
                Say(name, Type.titleSmall, lines = 1)
                Say(overall(all, name), Type.bodySmall, color = c.text2, lines = 2)
            }
            Glyph(R.drawable.ic_chevron_right, tint = c.text3)
        }
        GameStrip(scores)
    }
}

/** How many of the games stand side by side in a strip this [wide]: all of them, or on a very narrow phone half, in two lines. A score needs its room. */
internal fun stripWide(games: Int, wide: Dp) = if (wide / games >= 40.dp) games else (games + 1) / 2

/** The games side by side, each in its own colour with its own drawing, its rope and its score. */
@Composable
private fun GameStrip(scores: Map<String, Score>) {
    val c = Ui.c
    val large = LocalDensity.current.fontScale >= 1.3f
    @Composable fun cell(kind: String, modifier: Modifier) {
        val s = scores[kind]?.takeIf { it.games > 0 }
        val dye = gameDye(kind)
        val color = if (s == null) c.text3 else dye.solid
        val faint = c.lineStrong
        if (large) Row(modifier, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Emblem(kind, 28.dp, color)
            Say(gameName(kind), Type.label, Modifier.weight(1f), lines = 1)
            Canvas(Modifier.width(48.dp).height(14.dp)) { smallRope(s, dye.solid, faint) }
            Say(s?.let { "${it.won}\u2013${it.lost}" } ?: "\u2013", Type.label, Modifier.widthIn(min = 52.dp), color = if (s == null) c.text3 else c.text, lines = 1, align = TextAlign.End)
        } else Column(modifier, Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
            Emblem(kind, 26.dp, color)
            Canvas(Modifier.fillMaxWidth().padding(horizontal = 6.dp).height(12.dp)) { smallRope(s, dye.solid, faint) }
            Whole(s?.let { "${it.won}\u2013${it.lost}" } ?: "\u2013", Type.meta, color = if (s == null) c.text3 else c.text)
        }
    }
    if (large) Column(Modifier.fillMaxWidth().padding(end = 6.dp), Arrangement.spacedBy(8.dp)) { gameKinds.forEach { cell(it, Modifier.fillMaxWidth()) } }
    else androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().padding(end = 6.dp)) {
        val many = stripWide(gameKinds.size, maxWidth)
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
            gameKinds.chunked(many).forEach { line -> Row(Modifier.fillMaxWidth()) { 
                val half = (many - line.size) / 2f // a shorter line stands in the middle under the longer one, like bricks: no hole at its end
                if (half > 0f) Spacer(Modifier.weight(half))
                line.forEach { cell(it, Modifier.weight(1f)) }
                if (half > 0f) Spacer(Modifier.weight(half))
            } }
        }
    }
}

// ---- the page for one person

@Composable
fun HeadToHeadPage(with: String) {
    val nav = LocalNav.current
    val engine = LocalActs.current.engine
    val p by produceState<Contact?>(null, with) { value = engine.tx { contact(with) } }
    val name = personName(p)
    val scores = byPerson(Tally.scores(with).orEmpty())[with].orEmpty()
    Column(Modifier.fillMaxSize()) {
        TopBar(name, { nav.back() }, note = "Head to head", soft = false)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).safeBottom(), horizontalAlignment = Alignment.CenterHorizontally) {
            HeadToHeadBody(with, name, scores, Modifier.widthIn(max = 640.dp)) { kind -> nav.go(Page.NewGame(kind, with)) }
        }
    }
}

/** All games with one person; [onPlay] starts a new one. */
@Composable
fun HeadToHeadBody(id: String, name: String, scores: Map<String, Score>, modifier: Modifier = Modifier, onPlay: (String) -> Unit) = Column(modifier.fillMaxWidth().padding(bottom = 24.dp), Arrangement.spacedBy(10.dp)) {
    val all = scores.total()
    val dye = dyeOf(id)
    val played = gameKinds.count { (scores[it]?.games ?: 0) > 0 }
    // over all games: woven in the person's own colour
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(Shape.l).cloth(dye.cloth)
            .clearAndSetSemantics { contentDescription = "All games with $name: ${standing(all, name)}, over $played of ${gameKinds.size} games." }.padding(horizontal = 18.dp, vertical = 16.dp),
        Arrangement.spacedBy(2.dp),
    ) {
        val on = dye.onCloth
        Row(Modifier.fillMaxWidth()) { Say("You", Type.label, Modifier.weight(1f), on, 1); Say(name, Type.label, Modifier.weight(1f), on, 1, TextAlign.End) }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.Bottom) {
            Say("${all.won}", Type.number, color = on, lines = 1)
            Rope({ all.lean() }, on, Modifier.weight(1f).height(64.dp))
            Say("${all.lost}", Type.number, color = on, lines = 1)
        }
        Say(if (all.games == 0) "No games yet" else lead(all, name) + " overall", Type.title, Modifier.fillMaxWidth().padding(top = 6.dp), on, align = TextAlign.Center)
        Say(count(all.games, "round") + " played, in $played of the ${gameKinds.size} games" + if (all.drawn > 0) ", ${count(all.drawn, "draw")}" else "", Type.bodySmall, Modifier.fillMaxWidth(), on, align = TextAlign.Center)
    }
    val (known, new) = gameKinds.partition { (scores[it]?.games ?: 0) > 0 }
    known.forEach { kind -> GameScore(kind, name, scores.getValue(kind)) { onPlay(kind) } }
    // What was never played together is one list of invitations, as in a call: a whole card for each "not yet" buried the scores.
    if (new.isNotEmpty()) Column {
        Section(if (known.isEmpty()) "Play together" else "Not played yet")
        Card { new.forEachIndexed { i, kind -> if (i > 0) Line(); Item(gameName(kind), about(kind), end = { Emblem(kind, 36.dp, gameDye(kind).solid) }) { onPlay(kind) } } }
    }
}

/** One game with one person: its own colour, its rope, the last twenty games and the streak. */
@Composable
private fun GameScore(kind: String, them: String, s: Score, onPlay: () -> Unit) {
    val c = Ui.c
    val dye = gameDye(kind)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(Shape.l).background(dye.tint).padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp), Arrangement.spacedBy(6.dp)) { // the button below brings air of its own
        Row(Modifier.clearAndSetSemantics { contentDescription = spoken(kind, them, s) }, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Emblem(kind, 40.dp, dye.solid)
            Column(Modifier.weight(1f)) {
                Say(gameName(kind), Type.titleSmall)
                Say(lead(s, them), Type.bodySmall, color = c.text2)
            }
            Say("${s.won}\u2013${s.lost}", Type.day, lines = 1)
        }
        Rope({ s.lean() }, dye.solid, Modifier.fillMaxWidth().height(44.dp).clearAndSetSemantics { })
        if (s.past.isNotEmpty()) Games(s.past, 20, dye.solid, Modifier.fillMaxWidth().height(22.dp).clearAndSetSemantics { })
        listOfNotNull(streak(s, them), if (s.drawn > 0) count(s.drawn, "draw") else null).takeIf { it.isNotEmpty() }?.let { Say(it.joinToString(" \u00b7 "), Type.caption, color = c.text2) }
        Button("Play again", Modifier.offset(x = (-14).dp), Btn.TEXT, small = true, onClick = onPlay) // its word, not its unseen edge, stands in line with the words above
    }
}

// ---- the contact's info page

/** One row on a contact's info page, only if there is a score. */
@Composable
fun HeadToHeadItem(with: String, name: String) {
    val nav = LocalNav.current
    val scores = byPerson(Tally.scores(with).orEmpty())[with] ?: return
    Section("Games")
    Card { Item("Head to head", overall(scores.total(), name), R.drawable.ic_casino, end = { Glyph(R.drawable.ic_chevron_right, tint = Ui.c.text3) }) { nav.go(Page.HeadToHead(with)) } }
}

