package app.relay.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.core.Kv
import app.relay.core.mono
import app.relay.ui.LocalActs
import app.relay.ui.Say
import app.relay.ui.Tap
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.cord
import app.relay.ui.haptics
import app.relay.ui.knot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import app.relay.core.Room as Table

// Twofold: a tray of folded cloths under a warm lamp. Turning one is unfolding it: it is lifted, its two flaps rise and are
// turned under, and a pattern sewn on linen lies there. Two that belong together rise, lean on each other, are tied with a
// thread and fly to the pile of their finder; two that differ fold back with a sigh. What lies under a folded cloth is not
// known here: the service does not send it. The lock while two that differ lie open stands at the service; here it is only the
// empty list of what may be done.

// ---- the tray

/** Where everything lies on a tray of [width] by [height] pixels: always the same grid or that grid turned, whichever gives the larger cloths. */
internal class TrayGeo(val width: Float, val height: Float, val n: Int, density: Float, rotation: Int = 0) {
    private val short = (sqrt(n.toFloat()).toInt() downTo 1).first { n % it == 0 }.let { if (it * it < n / 2) ceil(sqrt(n.toFloat())).toInt() else it }
    private val long = (n + short - 1) / short
    val rim = (minOf(width, height) * 0.022f).coerceIn(4 * density, 12 * density)
    private fun side(cols: Int, rows: Int) = minOf((width - 2 * rim) / cols, (height - 2 * rim) / rows)
    /** Lying: the longer side of the grid goes across. */
    val lying = side(long, short) > side(short, long)
    private val turned = if (lying) rotation else 0
    val cols = if (lying) long else short
    val rows = if (lying) short else long
    private val most = 150 * density
    private val w0 = ((width - 2 * rim) / cols).coerceIn(1f, most)
    private val h0 = ((height - 2 * rim) / rows).coerceIn(1f, most)
    val cellW = minOf(w0, h0 * 1.24f)
    val cellH = minOf(h0, w0 * 1.24f)
    private val gap = (minOf(cellW, cellH) * 0.10f).coerceIn(2.5f * density, 9 * density)
    val cardW = (cellW - gap).toInt().coerceAtLeast(2)
    val cardH = (cellH - gap).toInt().coerceAtLeast(2)
    val left = (width - cols * cellW) / 2
    val top = (height - rows * cellH) / 2
    val area = Rect(left, top, left + cols * cellW, top + rows * cellH)

    /** A phone that is turned keeps every cloth at its place on the glass; a grid that only changes its shape swaps rows and columns. */
    fun col(i: Int) = if (!lying) i % short else if (turned == 3) long - 1 - i / short else i / short
    fun row(i: Int) = if (!lying) i / short else if (turned == 1) short - 1 - i % short else i % short
    fun middle(i: Int) = Offset(left + (col(i) + 0.5f) * cellW, top + (row(i) + 0.5f) * cellH)
    fun at(p: Offset): Int {
        val c = ((p.x - left) / cellW).let { if (it < 0f) -1 else it.toInt() }
        val r = ((p.y - top) / cellH).let { if (it < 0f) -1 else it.toInt() }
        return (0 until n).firstOrNull { col(it) == c && row(it) == r } ?: -1
    }
    /** No cloth lies quite straight; how much depends on its place alone, never on what is under it. */
    fun tilt(i: Int) = ((i * 7 + 3) % 5 - 2) * 0.55f

    /** From the middle outwards, round and round. */
    val spiral: List<Int> by lazy(LazyThreadSafetyMode.NONE) {
        val at = (0 until n).associateBy { row(it) to col(it) }
        val out = ArrayList<Int>()
        var t = 0; var b = rows - 1; var l = 0; var r = cols - 1
        while (t <= b && l <= r) {
            for (c in l..r) at[t to c]?.let(out::add); t++
            for (y in t..b) at[y to r]?.let(out::add); r--
            if (t <= b) { for (c in r downTo l) at[b to c]?.let(out::add); b-- }
            if (l <= r) { for (y in b downTo t) at[y to l]?.let(out::add); l++ }
        }
        out.reversed()
    }

    companion object {
        /** The shorter side of a place, in the unit of [width] and [height]. */
        fun cell(width: Dp, height: Dp, n: Int): Dp = TrayGeo(width.value.coerceAtLeast(1f), height.value.coerceAtLeast(1f), n, 1f).let { minOf(it.cellW, it.cellH).dp }
    }
}

/** The tray as it is on the screen now: its places, its pictures, and where it stands on the stage. */
private class Tray(val geo: TrayGeo, val cloths: Cloths)

/** The shelf under the tray, one part of it for each person: where the cloths of a pile lie. */
private class ShelfGeo(size: Size, private val people: Int, density: Float) {
    /** Alone, the tries stand beside the pile. */
    private val part = if (people <= 1) size.width - minOf(140 * density, size.width * 0.42f) else size.width / people
    val plank = 5 * density
    val side = minOf(size.height - plank - 7 * density, 52 * density, part - 8 * density).coerceAtLeast(8 * density)
    val foot = size.height - plank - density
    private val first = 5 * density
    /** The top left corner of cloth [k] of [count] in the pile of the person at place [who]. */
    fun spot(who: Int, k: Int, count: Int): Offset {
        val room = part - 2 * first - side
        val step = if (count <= 1) 0f else minOf(side * 0.66f, room / (count - 1))
        return Offset(who * part + first + k * step, foot - side)
    }
    fun from(who: Int) = who * part
    fun wide() = part
}

// ---- the timing of one act

private const val LIFT = 130L // somebody else's hand takes hold of it first
private const val OPEN = 440L
private const val READ = 900L // two that differ: at least so long both can be looked at
private const val CLOSE = 420L
private const val WIND = 1050L

/** What one answer of the service shows and when, worked out once per act. */
private class TwoPlan(t: Table) {
    var length = 0L
    var cell = -1; var mine = false; var openFrom = -1L; var openEnd = -1L
    var pair = emptyList<Int>(); var pairSeat = -1; var pairCard = -1; var riseAt = -1L; var tieAt = -1L; var knotAt = -1L; var flyAt = -1L; var landAt = -1L
    var missAt = -1L; var missed = emptyList<Int>()
    var folds = emptyList<Int>(); var foldAt = -1L
    var windA = -1; var windB = -1; var windAt = -1L
    /** From here on a hand may take the next cloth, although the act still plays. */
    var free = 0L
    /** From here on the line below may say what came of it. */
    var tellAt = 0L
    val beats = ArrayList<Beat>()
    /** The places whose cloths this act moves: they are drawn above everything, the others lie still. */
    val moves: Set<Int>

    init {
        val me = t.you
        var x = 0L
        for (e in t.events.orEmpty()) when (e.type) {
            "turn" -> {
                cell = e.d.int("cell"); mine = e.seat == me
                openFrom = x + if (mine) 0 else LIFT; openEnd = openFrom + OPEN
                beats += Beat(openFrom + 30, R.raw.fold, 0.94f + 0.03f * (cell % 5), 0.75f)
                tellAt = openEnd - 90; x = openEnd + 60
            }
            "pair" -> {
                pair = e.d.ints("cells"); pairSeat = e.seat; pairCard = e.d.int("card")
                riseAt = x; tieAt = x + 280; knotAt = tieAt + 300; flyAt = knotAt + 200; landAt = flyAt + 420
                val touch = if (e.seat == me) Tap.THRESHOLD else null
                beats += Beat(knotAt - 60, R.raw.pluck, 1.2f, 0.6f, touch); beats += Beat(knotAt + 80, R.raw.pluck, 1.5f, 0.6f, touch)
                beats += Beat(landAt, R.raw.bead, 1.35f, 0.3f)
                free = tieAt; x = landAt + 180
            }
            "miss" -> { missAt = x; missed = e.d.ints("cells"); beats += Beat(x + 40, R.raw.pluck, 0.62f, 0.32f); x += READ }
            "fold" -> { folds = e.d.ints("cells"); foldAt = x; beats += Beat(x, R.raw.sigh, 1f, 0.7f); tellAt = x; x += CLOSE; free = x; x += 60 }
            "draught" -> {
                val two = e.d.ints("cells")
                if (two.size == 2) { windA = two[0]; windB = two[1]; windAt = x; beats += Beat(x, R.raw.sigh, 0.62f, 1f); beats += Beat(x + WIND - 160, R.raw.fold, 0.8f, 0.5f); x += WIND; free = x; x += 60 }
            }
            "gameOver" -> { val r = t.game?.obj("result"); val won = r != null && me >= 0 && me in r.ints("winners"); beats += Beat(x, if (won) R.raw.won else R.raw.ended, tap = if (won) Tap.LOCK else null); x += 200 }
        }
        length = x
        moves = (listOf(cell) + pair + missed + folds + listOf(windA, windB)).filter { it >= 0 }.toSet()
    }
}

/** Twofold through the reel: every cloth is seen unfolding before what comes of it. */
fun twofoldScript(t: Table): Script = TwoPlan(t).let { Script(it.length, it.beats) }

internal fun pairsWords(n: Int) = if (n == 1) "1 pair" else "$n pairs"
internal fun triesWords(n: Int) = if (n == 1) "1 try" else "$n tries"

/** What stands under the title when somebody has played alone: [best] is the fewest tries on this phone so far, 0 while it is not known. */
internal fun bestWords(tries: Int, best: Int) = when { best <= 0 -> "${triesWords(tries)}."; tries <= best -> "${triesWords(tries)}. Your best so far."; else -> "${triesWords(tries)}. Your best: ${triesWords(best)}." }

/**
 * The fewest tries this person has needed alone, on this phone; 0 before the first game that was played to its end. A finished game is
 * counted when it is seen, and seeing it again changes nothing.
 */
@Composable
fun ownBest(t: Table): Int {
    val engine = LocalActs.current.engine
    val g = t.game
    val key = "games/best/pairs/${g?.int("size", 20) ?: 20}" + if (t.twist != false) "/draught" else ""
    val done = if (t.status == "done" && g?.obj("result")?.int("winner") == t.you) g.objs("players").getOrNull(t.you)?.int("tries", 0) ?: 0 else 0
    var best by remember(t.id, key) { mutableIntStateOf(0) }
    LaunchedEffect(key, done) {
        best = engine.tx {
            val was = kv(key)?.decodeToString()?.toIntOrNull()?.takeIf { it > 0 } ?: 0
            if (done > 0 && (was == 0 || done < was)) { put(Kv(key, done.toString().encodeToByteArray())); done } else was
        }
    }
    return best
}

/**
 * [again] asks the service for the table once more: two that differ fold back at their time also when no word of it comes.
 * [best]: the own best alone ([ownBest]).
 */
@Composable
fun Twofold(t: Table, names: List<String>, busy: Boolean, send: (JsonObject) -> Unit, header: @Composable () -> Unit, hints: Boolean = false, best: Int = 0, again: suspend () -> Unit = {}) {
    val newest = t.game ?: return
    val reel = reelFor(t)
    val act = reel.act
    val game = act.game ?: newest
    val n = game.ints("cards").size.takeIf { it in 2..60 } ?: return
    val me = t.you
    val found = remember(game) { game.ints("found").let { if (it.size == n) it else List(n) { -1 } } }
    val turned = remember(game) { game.ints("open") }
    val seen = remember(game, hints) { if (hints) game.ints("seen").toSet() else emptySet() }
    val turn = game.int("turn")
    val over = game.str("phase") == "over"
    val players = game.objs("players")
    val alone = players.size == 1
    val c = Ui.c
    val still = Ui.still
    val tap = haptics()
    val scope = rememberCoroutineScope()
    val plan = remember(act.id, act.rev) { TwoPlan(act) }
    val dyes = List(6) { seatColor(it) }.let { remember(it) { it } }
    fun dye(seat: Int) = dyes[seat.coerceIn(0, 5)]
    val density = LocalDensity.current
    val fs = density.fontScale.coerceIn(1f, 1.5f)

    // ---- two that differ fold back at their time, whatever happens to the connection, the screen or the app

    val look = newest.str("phase") == "look"
    var aired by remember(t.id) { mutableLongStateOf(-1L) } // the revision whose two were folded back here, without a word from the service
    val airing = remember { Animatable(1f) }
    LaunchedEffect(t.rev, look) {
        if (!look) return@LaunchedEffect
        val left = if (t.got > 0) t.got + t.settlesIn - mono() else 0L // kept from before the app was ended: their time is long over
        if (left > 0) delay(left + 900)
        airing.snapTo(if (still) 1f else 0f); aired = t.rev
        launch { airing.animateTo(1f, tween(CLOSE.toInt())) }
        repeat(4) { again(); delay(2500L * (it + 1)) } // the next connection asks by itself
    }
    fun folded(x: Table) = x.rev == aired
    val shut = folded(act)
    val open = if (shut) emptyList() else turned
    val cards = remember(game) { game.ints("cards") }
    val before = reel.before?.takeIf { !folded(it) }?.game?.ints("cards")?.takeIf { it.size == n }

    // ---- the deal: once, while nothing has been touched yet

    val fresh = !LocalCameBack.current && act.rev == t.rev && !over && act.events.isNullOrEmpty() && found.all { it < 0 } && turned.isEmpty() && game.ints("seen").isEmpty() && players.all { it.int("tries", 0) == 0 }
    val deal = remember(t.id) { Animatable(if (fresh && !still) 0f else 1f) }
    var dealt by remember(t.id) { mutableStateOf(deal.value >= 1f) }
    val clock = LocalTurnClock.current
    val begins by rememberUpdatedState(clock?.let { if (it.opens > 0) it.at + it.opens else 0L } ?: 0L)
    LaunchedEffect(t.id) {
        if (dealt) return@LaunchedEffect
        // The opening cloth hangs before the table for a second. Where everybody begins together, the cloths lie there soon after it has parted.
        val long = DEAL_EACH * n + DEAL_WAY
        val count = begins - mono()
        if (count > 0) delay((count - long + 350).coerceIn(0L, 10_000L))
        else Animatable(0f).animateTo(1f, tween(1120, easing = LinearEasing))
        deal.animateTo(1f, tween(long.toInt(), easing = LinearEasing))
        dealt = true
    }
    LaunchedEffect(fresh) { if (!fresh) dealt = true }

    // ---- my hand

    val legal = newest.objs("legal").filter { it.str("type") == "turn" }.map { it.int("cell") }
    var aim by remember { mutableIntStateOf(-1) }
    var sent by remember(t.id) { mutableIntStateOf(-1) }
    var sentRev by remember(t.id) { mutableLongStateOf(-1L) }
    var wish by remember(t.id) { mutableIntStateOf(-1) } // the second cloth, touched while the first is still on its way
    val grip = remember { Animatable(1f) }
    val away = sent >= 0 && sentRev == t.rev
    /** The table already shows my first cloth open, only the answer to the touch itself is not in: the second one is kept until then. */
    val between = busy && !away && sent >= 0 && newest.str("phase") == "two"
    /** A hand may take a cloth: it is my turn by the newest word, that word is on the screen, and nothing that hides the tray is moving. */
    fun mayTouch() = legal.isNotEmpty() && dealt && reel.current && (!reel.playing || reel.ms == REST || reel.ms >= plan.free)
    val past by remember(plan) { derivedStateOf { reel.ms == REST || reel.ms >= plan.free } }
    /** What a screen reader is offered: only what would be done at once. */
    val offered = legal.isNotEmpty() && dealt && reel.current && (!reel.playing || past) && !busy && !away
    fun can(i: Int) = i in legal && mayTouch() && (!busy && !away || between && wish < 0 || away && i != sent && wish < 0 && newest.str("phase") == "one")
    fun hand(i: Int) { sent = i; sentRev = t.rev; send(action("turn") { put("cell", i) }) }
    fun choose(i: Int): Boolean {
        if (!can(i)) return false
        tap.play(Tap.PICK)
        if (reel.playing && (plan.landAt >= 0 || plan.foldAt >= 0)) reel.skip() // what is behind me is over
        if (away || between) wish = i else hand(i)
        return true
    }
    LaunchedEffect(t.rev, busy, sent, sentRev) {
        if (busy) return@LaunchedEffect
        if (away) { delay(500); sent = -1; wish = -1; return@LaunchedEffect } // no answer came of it: the cloth lies down again
        val w = wish
        wish = -1
        if (w >= 0 && w in legal && newest.str("phase") == "two") hand(w)
    }
    LaunchedEffect(wish, between) { if (wish >= 0 && between) { delay(1500); wish = -1 } } // no answer, no connection: nobody waits for that cloth any more
    var tray by remember { mutableStateOf<Tray?>(null) }
    // A finger may lie on the glass while the table goes on: what it may do is asked again when it is lifted.
    val canNow by rememberUpdatedState<(Int) -> Boolean>({ can(it) })
    val chooseNow by rememberUpdatedState<(Int) -> Boolean>({ choose(it) })
    val finger = rememberUpdatedState<suspend AwaitPointerEventScope.(PointerInputChange) -> Unit>(finger@{ down -> // the newest table, read when the finger comes down
        val geo = tray?.geo ?: return@finger
        if (!dealt) { scope.launch { deal.snapTo(1f) }; dealt = true; return@finger }
        if (!reel.current) { reel.skip(); return@finger } // the table is behind: show what is now
        var on = geo.at(down.position)
        fun take(i: Int) { aim = if (canNow(i)) i else -1; if (aim >= 0) { tap.play(Tap.PICK); scope.launch { if (still) grip.snapTo(1f) else { grip.snapTo(0f); grip.animateTo(1f, tween(110)) } } } }
        take(on)
        while (true) {
            val e = awaitPointerEvent()
            val ch = e.changes.firstOrNull { it.id == down.id } ?: break
            if (ch.isConsumed) { aim = -1; return@finger }
            if (!ch.pressed) break
            val now = geo.at(ch.position)
            if (now != on) { on = now; take(now) }
        }
        val held = aim
        aim = -1
        if (held >= 0 && held == on) chooseNow(held)
    })
    val lifted = listOf(aim, if (sentRev >= act.rev) sent else -1, wish).filter { it >= 0 }.toSet()
    TellOnChange("hold", aim, reel.current && !over && turn == me)
    val theirs = if (!over && turn >= 0 && turn != me) signOf(turn, "hold")?.value?.takeIf { it in 0 until n && found[it] < 0 && it !in turned } ?: -1 else -1

    // ---- what is said

    val geoNow = tray?.geo
    fun place(i: Int) = geoNow?.let { "row ${it.row(i) + 1}, card ${it.col(i) + 1}" } ?: "card ${i + 1}"
    fun who(seat: Int) = nameAt(names, seat)
    val events = act.events.orEmpty()
    // Where it lies everybody sees, except who listens to the screen; with large letters the line has no room for what is seen anyway.
    val places = fs < 1.2f || (LocalContext.current.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE) as android.view.accessibility.AccessibilityManager).isTouchExplorationEnabled
    val told by remember(plan) { derivedStateOf { reel.ms >= plan.tellAt } }
    val coming by remember(plan) { derivedStateOf { if (reel.ms < plan.landAt) plan.pairSeat else -1 } } // whose pair is still on its way: it counts when it lies on the pile
    val yours = !over && turn == me && me >= 0
    val status = run {
        val unfolded = events.lastOrNull { it.type == "turn" }
        val left = events.lastOrNull { it.type == "forfeit" }
        val misses = game.int("misses", 0)
        val near = if (misses != 2) "" else if (places) " One more miss brings a draught." else " A draught is near."
        val next = if (over || alone && !yours) "" else if (yours) (if (!alone) " Your turn." else if (places) " Turn another one." else " Go on.") else if (turn >= 0 && places) " ${turnWords(names, turn)}." else "" // whose turn it is stands on the seats as well
        when {
            shut -> "Both are folded back."
            unfolded != null -> {
                val p = unfolded.d.int("card"); val by = unfolded.seat
                val what = "${who(by)} turned ${oneOf(p)}" + if (places) ": ${place(unfolded.d.int("cell"))}." else "."
                when {
                    !told -> what
                    plan.landAt >= 0 -> "${who(by)} found the ${manyOf(p)}." + if (over) "" else if (by == me) " Go on." else if (alone || !places) "" else " Another turn for ${within(who(by))}."
                    plan.missAt >= 0 -> if (places) "$what Not the same." else "Not the same."
                    by == me -> if (places) "$what Now find the other one." else "Now find the other one."
                    else -> what
                }
            }
            plan.foldAt >= 0 && plan.windAt >= 0 -> (if (places) "A draught: ${place(plan.windA)} and ${place(plan.windB)} change places." else "A draught moves two.") + next
            plan.foldAt >= 0 || left != null -> (left?.let { "${who(it.seat)} left the game." } ?: if (places) "Both are folded back." else if (near.isEmpty()) "Folded back." else "") + (if (places || left == null) near else "") + next
            over -> ""
            yours && turned.size == 1 -> "Now find the other one."
            yours -> if (places) "Touch a cloth to unfold it, or slide and let go." else "Touch a cloth to unfold it."
            turn >= 0 -> "${turnWords(names, turn)}."
            else -> ""
        }.trim()
    }
    val shownTurn = if (reel.playing) events.firstOrNull { it.seat >= 0 }?.seat ?: turn else turn
    val seats = players.map { it.int("seat") }
    val piles = players.map { it.ints("pile") }
    val winners = game.obj("result")?.ints("winners").orEmpty()
    val tries = players.getOrNull(me)?.int("tries", 0) ?: 0
    val bandOf = if (!over) emptyList() else piles.getOrNull(if (me in winners || winners.isEmpty() && me >= 0) me else winners.firstOrNull() ?: 0).orEmpty()

    // ---- the band: the winner's pile unrolls over the empty tray

    val ended = over && t.status == "done" && !reel.playing && reel.current
    val rests = over && !reel.playing // nothing lies above the banner of the finale
    val unroll = remember(t.id) { Animatable(if (ended || still) 1f else 0f) }
    LaunchedEffect(ended) { if (ended && unroll.value < 1f) { delay(500); unroll.animateTo(1f, tween(1500, easing = LinearEasing)) } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val root = remember { arrayOfNulls<LayoutCoordinates>(1) }
        var boardAt by remember { mutableStateOf(Rect.Zero) }
        var shelfAt by remember { mutableStateOf(Rect.Zero) }
        var seatsAt by remember { mutableStateOf(Rect.Zero) }
        var resultHigh by remember { mutableIntStateOf(0) }
        fun Modifier.placed(set: (Rect) -> Unit) = onGloballyPositioned { x -> root[0]?.takeIf { it.isAttached && x.isAttached }?.let { set(it.localBoundingBoxOf(x, false)) } }
        val inCall = LocalCallRoom.current != null
        val beside = maxWidth > maxHeight * 1.3f // the finale hangs its banner on the left and lets the result rise on the right
        val stageHigh = maxHeight - WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val stageWide = maxWidth
        val low = lowStage(maxWidth, maxHeight) // there the banner of the end is lower
        val shelf = shelfHeight(maxWidth, maxHeight, n, if (inCall) 0 else players.size, fs, density.fontScale, seatHigh, statusHigh, inCall)

        Box(Modifier.fillMaxSize().onGloballyPositioned { root[0] = it }) {
            GameStage(
                kind = "pairs",
                square = false,
                light = if (!over && shownTurn >= 0) dye(shownTurn) else c.text2,
                opening = if (fresh) t.id else null,
                cast = seats.map { it to nameAt(names, it) },
                ending = if (over && t.status == "done") finishOf("pairs", newest.obj("result"), names, me, if (alone) bestWords(tries, best) else if (bandOf.isEmpty()) "${players.filter { it.flag("out") }.singleOrNull()?.let { who(it.int("seat")) } ?: "The others"} left the game." else pairsWords(bandOf.size) + if (inCall && !beside) "." else " on one long band.") else null,
                ready = !reel.playing,
                header = { Box(Modifier.onSizeChanged { if (over) resultHigh = it.height }) { header() } },
                controlsHeight = shelf, slimHeight = shelf,
                seats = {
                    Box(Modifier.placed { seatsAt = it }) {
                        SeatRow(players.map { pl ->
                            val seat = pl.int("seat")
                            val note = listOf(pairsWords((pl.int("pairs", 0) - if (seat == coming) 1 else 0).coerceAtLeast(0)), if (alone) triesWords(pl.int("tries", 0)) else "", t.presence(seat).ifEmpty { if (pl.flag("out")) "Left" else "" })
                            val now = (pl.int("pairs", 0) - if (seat == coming) 1 else 0).coerceAtLeast(0); val goal = if (players.size == 2) n / 4 + 1 else if (alone) n / 2 else 0
                            SeatChip(seat, nameAt(names, seat), note.filter { it.isNotEmpty() }.joinToString(" · "), seat == shownTurn && !over, Points(now, goal, Stuff.PAIR, note[0], near = !over && !alone && now == goal - 1))
                        }, t.seats.orEmpty().map { it.account }, reel, high = tallSeats(stageWide, stageHigh, density.fontScale))
                    }
                },
                status = { StatusLine(status) },
                board = {
                    BoxWithConstraints(Modifier.fillMaxSize().placed { boardAt = it }) {
                        val w = with(density) { maxWidth.toPx() }; val h = with(density) { maxHeight.toPx() }
                        val rotation = LocalView.current.display?.rotation ?: 0
                        val plum = gameDye("pairs")
                        val geo = remember(w, h, n, rotation) { TrayGeo(w, h, n, density.density, rotation) }
                        val cloths = remember(geo.cardW, geo.cardH, c.dark, plum) { Cloths(geo.cardW, geo.cardH, density.density, plum.cloth, plum.onCloth, c.dark) }
                        val here = remember(geo, cloths) { Tray(geo, cloths) }; val flights = LocalFlights.current
                        // The tray keeps to the middle of its place: the picture of it at the end shows the tray with its shadow and no empty page around it.
                        SideEffect { if (tray !== here) tray = here; flights?.framed = geo.area.inflate(geo.rim * 2f) }
                        Wood(geo, found, dyes)
                        LaunchedEffect(cloths, dealt) { if (dealt) withContext(Dispatchers.Default) { cloths.all() } }
                        // The cloths that lie still: drawn again only when the table changes or a hand takes one.
                        if (dealt) Spacer(Modifier.fillMaxSize().graphicsLayer().drawBehind {
                            with(cloths) {
                                for (i in 0 until n) if (found[i] < 0 && (rests || i !in plan.moves) && i !in lifted && i != theirs) {
                                    if (i in open) cloth(geo.middle(i), 1f, LAID, cards[i], geo.tilt(i)) else if (shut && cards[i] >= 0) continue else cloth(geo.middle(i), 0f, 0f, -1, geo.tilt(i), crease = i in seen)
                                }
                            }
                        }) else Deal(here) { deal.value }
                        // One place for each cloth, for screen readers and tests; a finger speaks to the whole tray.
                        Box(Modifier.fillMaxSize().testTag("tray").semantics { contentDescription = "Tray with ${geo.rows} rows of ${geo.cols} cloths" }.pointerInput(Unit) { awaitEachGesture { val down = awaitFirstDown(); finger.value(this, down) } }) {
                            for (i in 0 until n) {
                                val what = when {
                                    found[i] >= 0 -> "empty, the ${manyOf(cards[i])} are with ${within(who(found[i]))}"
                                    i in open && cards[i] >= 0 -> "${oneOf(cards[i])}, turned"
                                    else -> "hidden"
                                }
                                val name = "Row ${geo.row(i) + 1}, card ${geo.col(i) + 1}, $what"
                                val m = geo.middle(i)
                                Spacer(
                                    Modifier.offset { IntOffset((m.x - geo.cellW / 2).toInt(), (m.y - geo.cellH / 2).toInt()) }
                                        .size(with(density) { geo.cellW.toDp() }, with(density) { geo.cellH.toDp() })
                                        .testTag("cloth $i").semantics { contentDescription = name; if (offered && i in legal && what == "hidden") onClick("Turn over") { choose(i) } },
                                )
                            }
                        }
                    }
                },
                controls = {
                    if (shelf > 0.dp) Shelf(seats, piles, names, tray, plan, reel, if (over) -1 else shownTurn, dyes, if (alone) triesWords(tries) else null, if (alone && best > 0) "Your best: ${triesWords(best)}" else "", Modifier.placed { shelfAt = it })
                },
            )
            // The band hangs in front of the dimmed tray, between the banner and the result; in a call, where those two fill the stage, there is none.
            // Where the end has a stage of its own the tray lies there as a photograph, and nothing hangs over it.
            if (over && LocalEnding.current == null && bandOf.isNotEmpty() && tray != null && (beside || resultHigh > 0)) {
                val top = with(density) { (bannerHigh(fs, low) + 12.dp).toPx() }
                val foot = with(density) { (stageHigh - if (beside) 14.dp else 20.dp).toPx() } - if (beside) 0 else resultHigh
                val high = foot - top
                if (high >= with(density) { 56.dp.toPx() }) Band(
                    tray!!, bandOf, dye(if (me in winners || winners.isEmpty() && me >= 0) me else winners.firstOrNull() ?: 0), "Found: " + bandOf.joinToString(", ") { manyOf(it) },
                    if (beside) Modifier.offset(12.dp, with(density) { top.toDp() }).size(stageWide / 2 - 20.dp, with(density) { high.toDp() }) // as wide as the banner
                    else Modifier.offset { IntOffset(boardAt.left.toInt(), top.toInt()) }.size(with(density) { boardAt.width.toDp() }, with(density) { high.toDp() }),
                ) { unroll.value }
            }
            // What moves lies over everything: a pair flies from the tray to its shelf, or to the seat of its finder.
            val on = tray
            val measure = remember { PathMeasure() }
            val way = remember { Path() }
            val part = remember { Path() }
            if (on != null && dealt) Canvas(Modifier.fillMaxSize().graphicsLayer()) {
                val geo = on.geo
                val ms = reel.ms
                val o = boardAt.topLeft
                fun known(i: Int) = cards[i].takeIf { it >= 0 } ?: before?.get(i) ?: -1
                with(on.cloths) {
                    fun rest(i: Int, up: Float) { if (found[i] < 0) { if (i in open) cloth(o + geo.middle(i), 1f, maxOf(LAID, up), cards[i], geo.tilt(i)) else cloth(o + geo.middle(i), 0f, up, -1, geo.tilt(i), crease = i in seen) } }
                    if (shut) { val x = 1f - inOut(airing.value); for (i in turned) cloth(o + geo.middle(i), x, LAID * x + sin(PI.toFloat() * x) * 0.4f, cards[i], geo.tilt(i)) }
                    else if (ms == REST) { if (!rests) for (i in plan.moves) if (i !in lifted) rest(i, 0f) }
                    else {
                        val wind = plan.windAt >= 0 && ms >= plan.windAt
                        if (wind) draught(geo, o, span(ms, plan.windAt, plan.windAt + WIND), c.dark, way)
                        for (i in plan.moves) {
                            if (i in lifted) continue
                            val at = o + geo.middle(i)
                            val tilt = geo.tilt(i)
                            when {
                                i in plan.pair -> Unit
                                wind && (i == plan.windA || i == plan.windB) -> {
                                    // Lifted by the air, they pass each other on two sides and come down in each other's place.
                                    val j = if (i == plan.windA) plan.windB else plan.windA
                                    val u = inOut(span(ms, plan.windAt + 140, plan.windAt + WIND - 120)); val up = sin(PI.toFloat() * span(ms, plan.windAt, plan.windAt + WIND))
                                    val b = o + geo.middle(j); val d = b - at
                                    val side = Offset(-d.y, d.x) * (0.22f * sin(PI.toFloat() * u))
                                    cloth(at + d * u + side, 0f, up, -1, mix(tilt, geo.tilt(j), u) + 13f * sin(2 * PI.toFloat() * span(ms, plan.windAt, plan.windAt + WIND)) * (if (i < j) 1 else -1), crease = j in seen)
                                }
                                i in plan.folds && ms < plan.foldAt + CLOSE + 160 -> {
                                    val x = 1f - inOut(span(ms, plan.foldAt, plan.foldAt + CLOSE))
                                    // The sigh: it sinks a little into itself when the flaps have closed.
                                    val s = sin(PI.toFloat() * span(ms, plan.foldAt + CLOSE - 70, plan.foldAt + CLOSE + 160))
                                    cloth(at + Offset(0f, s * geo.cardH * 0.015f), x, LAID * x + sin(PI.toFloat() * x) * 0.45f, known(i), tilt, 1f - 0.035f * s, crease = x <= 0f && i in seen)
                                }
                                i == plan.cell || i in plan.missed -> {
                                    val x = if (i == plan.cell) span(ms, plan.openFrom, plan.openEnd) else 1f
                                    val up = if (i != plan.cell) 0f else (if (plan.mine) 1f else out3(span(ms, plan.openFrom - LIFT, plan.openFrom))) * (1f - out3(span(ms, plan.openEnd - 150, plan.openEnd + 60)))
                                    // Not the same: both shake their heads.
                                    val no = if (plan.missAt < 0) 0f else span(ms, plan.missAt, plan.missAt + 420).let { if (it <= 0f || it >= 1f) 0f else sin(it * 4 * PI.toFloat()) * (1 - it) * 4.5f }
                                    cloth(at, x, maxOf(up, LAID * x), cards[i], tilt + no)
                                }
                                else -> rest(i, 0f)
                            }
                        }
                    }
                    if (theirs >= 0 && theirs !in plan.moves && theirs !in open) {
                        rest(theirs, 0.55f)
                        drawRoundRect(dye(turn), o + geo.middle(theirs) - Offset(geo.cardW * 0.55f, geo.cardH * 0.55f), Size(geo.cardW * 1.1f, geo.cardH * 1.1f), CornerRadius(geo.cardW * 0.12f), style = Stroke(2.5.dp.toPx()))
                    }
                    for (i in lifted) rest(i, if (i == aim) grip.value else 1f)
                    // The pair: both rise, lean on each other, a thread ties them, and they fly to the finder.
                    if (plan.pair.size == 2 && ms != REST && ms < plan.landAt) {
                        val (a, b) = plan.pair.sortedBy { geo.middle(it).x * 1000 + geo.middle(it).y }
                        val m = geo.middle(a) + (geo.middle(b) - geo.middle(a)) * 0.5f
                        val half = geo.cardW * 1.05f
                        val meet = o + Offset(m.x.coerceIn(minOf(half, geo.width / 2), maxOf(geo.width - half, geo.width / 2)), m.y.coerceIn(geo.cardH * 0.7f, maxOf(geo.height - geo.cardH * 0.7f, geo.cardH * 0.7f)))
                        val u = inOut(span(ms, plan.riseAt, plan.riseAt + 320))
                        val v = span(ms, plan.flyAt, plan.landAt).let { it * it * (3 - 2 * it) }
                        val who = seats.indexOf(plan.pairSeat)
                        val count = piles.getOrNull(who)?.size ?: 1
                        val small = minOf(geo.cardW, geo.cardH).toFloat()
                        val goal: Offset; val side: Float
                        if (shelfAt.width > 0f && who >= 0) { val s = ShelfGeo(shelfAt.size, seats.size, density.density); side = s.side; goal = shelfAt.topLeft + s.spot(who, count - 1, count) + Offset(side / 2, side / 2) }
                        else { val across = if (seats.size > 4) (if (tallSeats(stageWide, stageHigh, density.fontScale)) 2 else 3) else if (seatsAt.height > 72 * density.density * density.fontScale && seats.size > 2) 2 else seats.size.coerceAtLeast(1); side = small * 0.4f
                            goal = if (seatsAt.height > 1f && who >= 0) Offset(seatsAt.left + seatsAt.width * ((who % across) + 0.5f) / across, seatsAt.top + seatsAt.height * ((who / across) + 0.5f) / ((seats.size + across - 1) / across)) else Offset(size.width / 2, -side) }
                        fun along(k: Float): Offset { val q = 1 - k; val bend = Offset(mix(meet.x, goal.x, 0.35f), minOf(meet.y, goal.y) - geo.cardH * 0.5f); return meet * (q * q) + bend * (2 * q * k) + goal * (k * k) }
                        val color = dye(plan.pairSeat)
                        // A tail of thread behind them.
                        if (v > 0f) for (k in 7 downTo 1) { val z = (v - k * 0.035f).coerceAtLeast(0f); drawCircle(color.copy(alpha = 0.5f * (1 - k / 8f)), small * 0.07f * (1 - k / 9f), along(z)) }
                        val far = 0.42f * geo.cardW * (1f - 0.75f * v)
                        translate(along(v).x, along(v).y) { scale(mix(1f, side / small, v), mix(1f, side / small, v), Offset.Zero) {
                            for ((i, to) in listOf(a to -1, b to 1)) {
                                val own = o + geo.middle(i) - meet
                                val x = if (i == plan.cell) span(ms, plan.openFrom, plan.openEnd) else 1f
                                val first = if (i == plan.cell) (if (plan.mine) 1f else out3(span(ms, plan.openFrom - LIFT, plan.openFrom))) * (1f - out3(span(ms, plan.openEnd - 150, plan.openEnd + 60))) else 0f
                                cloth(own + (Offset(to * far, 0f) - own) * u, x, maxOf(first, LAID * x, u), plan.pairCard, mix(geo.tilt(i), -to * 8f * (1 - v), u))
                            }
                            val tie = span(ms, plan.tieAt, plan.knotAt)
                            if (tie > 0f) {
                                val y = geo.cardH * 0.24f
                                way.reset(); way.moveTo(-far - geo.cardW * 0.56f, y * 0.7f); way.quadraticTo(-far * 0.5f, y * 1.5f, 0f, y); way.quadraticTo(far * 0.5f, y * 0.6f, far + geo.cardW * 0.56f, y * 1.2f)
                                measure.setPath(way, false); part.reset(); measure.getSegment(0f, measure.length * inOut(tie), part, true)
                                cord(part, color, small * 0.055f)
                                val k = settle(span(ms, plan.knotAt - 90, plan.knotAt + 160))
                                if (k > 0f) { drawCircle(color, small * 0.10f * k, Offset(0f, y)); bow(Offset(0f, y), small * 0.17f * k, 1f) }
                                val ring = span(ms, plan.knotAt, plan.knotAt + 340); if (ring > 0f && ring < 1f) drawCircle(color.copy(alpha = 0.7f * (1 - ring)), small * (0.15f + 0.75f * out3(ring)), Offset(0f, y), style = Stroke(small * 0.03f))
                            }
                        } }
                    }
                }
            }
        }
    }
}

/** An open cloth lies a little higher than a folded one. */
private const val LAID = 0.12f
private const val DEAL_EACH = 30L
private const val DEAL_WAY = 460L

/** Beside the tray there is height for three lines of seats, and so for whole names; not above it, and not with large letters. */
internal fun tallSeats(w: Dp, h: Dp, scale: Float) = (w >= 720.dp || w > h) && scale <= 1.15f

/**
 * How high the shelf with the piles may be on a stage of [w] by [h]: as high as looks well, less where the cloths need the room, and gone
 * where they would get smaller than a finger wants them. [chips]: how many seats stand in the row above the tray. [seat], [line]: what one of
 * them and the line of news need for their letters: the largest letters need more than their share.
 */
internal fun shelfHeight(w: Dp, h: Dp, n: Int, chips: Int, fs: Float, scale: Float, seat: Dp = 0.dp, line: Dp = 0.dp, call: Boolean = false): Dp {
    val large = scale.coerceIn(1f, 1.6f)
    val wide = w >= 720.dp || w > h
    val across = if (wide) sideColumn(w) else w - 16.dp
    val two = chips >= 3 && (across - 6.dp * (chips - 1)) / chips < 118.dp * large
    val cols = if (chips > 4 && !tallSeats(w, h, scale)) 3 else 2
    val lines = if (chips == 0) 0 else if (two) (chips + cols - 1) / cols else 1
    val seats = maxOf((if (two) 40.dp else 48.dp) * large, seat) * lines + 6.dp * lines
    val news = maxOf(46.dp * large, line)
    if (wide) { val left = h - 32.dp - seats - news; return listOf(76.dp, 60.dp, 48.dp).firstOrNull { it * fs <= left } ?: 0.dp }
    fun cell(shelf: Dp) = TrayGeo.cell(w - 16.dp, h - 8.dp - seats - news - 12.dp - shelf * fs, n)
    val most = cell(0.dp)
    // In a call the faces have what is over: the shelf stays slim, else it would take the height from the cloths again.
    return (if (call) listOf(54.dp) else listOf(76.dp, 64.dp, 54.dp)).firstOrNull { cell(it).let { x -> x >= 62.dp || x >= most - 0.5.dp } } ?: listOf(54.dp, 46.dp).firstOrNull { cell(it) >= 48.dp } ?: 0.dp
}

/** The tray itself: a frame of dark wood, honey-coloured boards inside, and the light of the lamp on them. Where a pair lay, its stitches stay. */
@Composable
private fun Wood(geo: TrayGeo, found: List<Int>, dyes: List<Color>) {
    val dark = Ui.c.dark
    Spacer(Modifier.fillMaxSize().graphicsLayer().drawWithCache {
        val a = geo.area
        val rim = geo.rim
        val round = CornerRadius(rim * 1.9f)
        val wood = if (dark) Color(0xFF6A4830) else Color(0xFFCB9D66)
        val frame = if (dark) Color(0xFF3F2A1C) else Color(0xFF8B5E3A)
        val out = Rect(a.left - rim, a.top - rim, a.right + rim, a.bottom + rim)
        val lamp = Brush.radialGradient(listOf(Color(0xFFFFE9BE).copy(alpha = if (dark) 0.20f else 0.55f), Color.Transparent), Offset(a.center.x, a.top + a.height * 0.30f), maxOf(a.width, a.height) * 0.75f)
        val edge = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.30f), Color.Transparent, Color.Black.copy(alpha = 0.25f)), out.top, out.bottom)
        val inside = Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.34f), Color.Transparent), a.top - rim * 0.2f, a.top + rim * 1.6f)
        val sideways = Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.26f), Color.Transparent), a.left - rim * 0.2f, a.left + rim * 1.3f)
        val boards = 5
        val dash = PathEffect.dashPathEffect(floatArrayOf(geo.cardW * 0.055f, geo.cardW * 0.05f))
        onDrawBehind {
            for (k in 0 until 6) { val g = rim * (0.2f + 0.32f * k); drawRoundRect(Color.Black.copy(alpha = if (dark) 0.075f else 0.045f), Offset(out.left - g * 0.5f, out.top + g * 0.7f), Size(out.width + g, out.height + g * 0.6f), CornerRadius(round.x + g)) }
            drawRoundRect(frame, out.topLeft, out.size, round)
            drawRoundRect(edge, out.topLeft, out.size, round, style = Stroke(rim * 0.24f))
            val p = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(a.left, a.top, a.right, a.bottom, CornerRadius(rim * 1.1f))) }
            clipPath(p) {
                drawRect(wood, a.topLeft, a.size)
                // The boards, each with its own grain.
                val h = a.height / boards
                for (b in 0 until boards) {
                    val y = a.top + b * h
                    drawRect((if (b % 2 == 0) Color.Black else Color.White).copy(alpha = if (dark) 0.05f else 0.06f), Offset(a.left, y), Size(a.width, h))
                    for (g in 0 until 5) {
                        val yy = y + h * (0.12f + 0.19f * g)
                        val line = Path().apply { moveTo(a.left, yy); for (s in 1..6) { val x = a.left + a.width * s / 6; quadraticTo(x - a.width / 12, yy + h * 0.07f * sin((b * 5 + g * 3 + s) * 1.7f), x, yy + h * 0.03f * sin((b * 3 + g * 7 + s) * 1.3f)) } }
                        drawPath(line, Color(0xFF3A2010).copy(alpha = if (dark) 0.20f else 0.13f), style = Stroke((1f + (g + b) % 3 * 0.6f) * density * 0.6f, cap = StrokeCap.Round))
                    }
                    if (b > 0) { drawLine(Color.Black.copy(alpha = 0.28f), Offset(a.left, y), Offset(a.right, y), density); drawLine(Color.White.copy(alpha = 0.14f), Offset(a.left, y + density), Offset(a.right, y + density), density * 0.7f) }
                }
                drawRect(lamp, a.topLeft, a.size)
                drawRect(inside, a.topLeft, a.size); drawRect(sideways, a.topLeft, a.size)
                // Where a pair lay: the stitches that held it, in the colour of who has it now.
                for (i in found.indices) if (found[i] >= 0) {
                    val m = geo.middle(i)
                    val s = Size(geo.cardW * 0.86f, geo.cardH * 0.86f)
                    rotate(geo.tilt(i), m) {
                        drawRoundRect(Color.Black.copy(alpha = 0.10f), m - Offset(s.width / 2, s.height / 2), s, CornerRadius(geo.cardW * 0.08f))
                        drawRoundRect(lerp(dyes[found[i].coerceIn(0, 5)], if (dark) Color.White else Color(0xFF2A1810), 0.18f).copy(alpha = 0.75f), m - Offset(s.width / 2, s.height / 2), s, CornerRadius(geo.cardW * 0.08f), style = Stroke(1.6f * density, cap = StrokeCap.Round, pathEffect = dash))
                    }
                }
            }
        }
    })
}

/** The air that passes over the tray. */
private fun DrawScope.draught(geo: TrayGeo, o: Offset, x: Float, dark: Boolean, p: Path) {
    val a = geo.area
    val color = if (dark) Color(0xFFE9DFFF) else Color.White
    for (k in 0 until 6) {
        val u = (x * 1.5f - k * 0.08f)
        if (u <= 0f || u >= 1f) continue
        val y = o.y + a.top + a.height * (0.10f + 0.16f * k)
        val from = o.x + a.left + a.width * (1.5f * u - 0.45f)
        val long = a.width * (0.34f + 0.05f * (k % 3))
        p.reset(); p.moveTo(from, y)
        for (s in 1..4) { val xx = from + long * s / 4; p.quadraticTo(xx - long / 8, y + a.height * 0.035f * (if (s % 2 == 0) 1 else -1), xx, y) }
        drawPath(p, color.copy(alpha = 0.75f * sin(PI.toFloat() * u)), style = Stroke((2.6f - 0.25f * k).coerceAtLeast(1f) * density, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** The opening: a thread runs in a spiral from the middle of the tray through all places, and the pile in the middle goes with it, cloth by cloth. */
@Composable
private fun Deal(tray: Tray, at: () -> Float) {
    val geo = tray.geo
    val ink = gameDye("pairs").cloth
    val way = remember(geo) {
        Path().apply { val s = geo.spiral.map { geo.middle(it) }; if (s.isEmpty()) return@apply; moveTo(s[0].x, s[0].y); for (k in 1 until s.size) { val m = (s[k - 1] + s[k]) / 2f; quadraticTo(s[k - 1].x, s[k - 1].y, m.x, m.y) }; lineTo(s.last().x, s.last().y) }
    }
    val measure = remember(geo) { PathMeasure().apply { setPath(way, false) } }
    val part = remember { Path() }
    Canvas(Modifier.fillMaxSize().graphicsLayer().testTag("deal")) {
        val n = geo.n
        val t = (at() * (DEAL_EACH * n + DEAL_WAY)).toLong()
        val head = span(t, 0, DEAL_EACH * n)
        val c = geo.area.center
        val gone = 1f - span(t, DEAL_EACH * n + 80, DEAL_EACH * n + DEAL_WAY)
        if (head > 0f && gone > 0f) { part.reset(); measure.getSegment(measure.length * (1f - gone), measure.length * head, part, true); cord(part, ink, 3.dp.toPx()) }
        with(tray.cloths) {
            for (j in n - 1 downTo 0) {
                val i = geo.spiral[j]
                val u = out3(span(t, j * DEAL_EACH, j * DEAL_EACH + DEAL_WAY - 60))
                val v = geo.middle(i) - c
                val turn = -(1f - u) * 1.5f
                val to = Offset(v.x * cos(turn) - v.y * sin(turn), v.x * sin(turn) + v.y * cos(turn)) * u
                val lie = Offset(((j * 5) % 7 - 3) * 0.8f, -j * 0.35f) * density * (1 - u)
                cloth(c + to + lie, 0f, sin(PI.toFloat() * u) * 0.8f, -1, geo.tilt(i) + (1 - u) * ((j * 3) % 9 - 4) * 1.6f - 40f * sin(PI.toFloat() * u) * (1 - u))
            }
        }
        // The hand: a needle at the end of the thread.
        if (head > 0f && head < 1f) { val p = measure.getPosition(measure.length * head); val d = measure.getTangent(measure.length * head); drawLine(Color.White, p, p + d * 20.dp.toPx(), 3.dp.toPx(), StrokeCap.Round); drawCircle(Color.White, 4.dp.toPx(), p, style = Stroke(1.8.dp.toPx())) }
    }
}

/** What everybody has found, on a shelf under the tray: the newest cloth lies on top of its pile. Alone, the tries stand beside it. */
@Composable
private fun Shelf(seats: List<Int>, piles: List<List<Int>>, names: List<String>, tray: Tray?, plan: TwoPlan, reel: Reel, turn: Int, dyes: List<Color>, tries: String?, best: String, modifier: Modifier) {
    val c = Ui.c
    val words = seats.indices.joinToString(" ") { k -> "${nameAt(names, seats[k]).let { if (it == "You") "Your" else "$it's" }} pile: ${piles[k].takeIf { it.isNotEmpty() }?.joinToString(", ") { manyOf(it) } ?: "empty"}." }
    Box(modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize().graphicsLayer().testTag("shelf").semantics { contentDescription = words }) {
            val s = ShelfGeo(size, if (tries != null) 1 else seats.size, density)
            val ms = reel.ms
            val wood = if (c.dark) Color(0xFF5A3E29) else Color(0xFFA9764A)
            drawRoundRect(Color.Black.copy(alpha = 0.16f), Offset(0f, s.foot + 2.dp.toPx()), Size(size.width, s.plank), CornerRadius(s.plank / 2))
            drawRoundRect(wood, Offset(0f, s.foot), Size(size.width, s.plank), CornerRadius(s.plank / 2))
            drawLine(Color.White.copy(alpha = 0.35f), Offset(s.plank, s.foot + density), Offset(size.width - s.plank, s.foot + density), density)
            seats.forEachIndexed { k, seat ->
                val color = dyes[seat.coerceIn(0, 5)]
                val pile = piles[k]
                val x = s.from(k)
                if (seats.size > 1) drawRoundRect(color.copy(alpha = if (seat == turn) 1f else 0.45f), Offset(x + 5 * density, s.foot), Size(s.wide() - 10 * density, s.plank * 0.72f), CornerRadius(s.plank / 2))
                val coming = plan.landAt >= 0 && plan.pairSeat == seat && ms != REST && ms < plan.landAt
                val lying = pile.size - if (coming) 1 else 0
                if (lying <= 0) {
                    val o = s.spot(k, 0, 1)
                    drawRoundRect(color.copy(alpha = 0.5f), o + Offset(s.side * 0.06f, s.side * 0.06f), Size(s.side * 0.88f, s.side * 0.88f), CornerRadius(s.side * 0.12f), style = Stroke(1.4f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * density, 3.4f * density))))
                    seatShape(seat, o + Offset(s.side / 2, s.side / 2), s.side * 0.17f, color.copy(alpha = 0.65f))
                }
                if (tray != null) with(tray.cloths) {
                    for (j in 0 until lying) {
                        val o = s.spot(k, j, pile.size)
                        val pop = if (j == pile.size - 1 && plan.landAt >= 0 && plan.pairSeat == seat && ms != REST) sin(PI.toFloat() * span(ms, plan.landAt, plan.landAt + 180)) else 0f
                        val side = s.side * (1f + 0.10f * pop)
                        val at = o - Offset((side - s.side) / 2, side - s.side)
                        drawRoundRect(Color.Black.copy(alpha = 0.20f), at + Offset(-1.6f * density, 1.4f * density), Size(side, side), CornerRadius(side * 0.1f))
                        patch(pile[j], at, side)
                    }
                }
            }
        }
        if (tries != null) Column(Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end = 6.dp, bottom = 8.dp), Arrangement.Center, Alignment.End) {
            Say(tries, Type.titleSmall, lines = 1, align = TextAlign.End)
            if (best.isNotEmpty()) Say(best, Type.meta, color = c.text2, lines = 1, align = TextAlign.End)
        }
    }
}

/**
 * The finale of this game: the winner's pile unrolls into one long band that turns back at the edge of the tray, with every pattern
 * on it in the order in which it was found. It lies between the banner above and the result below.
 */
@Composable
private fun Band(tray: Tray, pile: List<Int>, dye: Color, words: String, modifier: Modifier, at: () -> Float) {
    Canvas(modifier.graphicsLayer().testTag("band").semantics { contentDescription = words }) {
        val x = at()
        val room = size.height
        val pad = 14.dp.toPx()
        // The largest cloths with which the whole band finds room.
        var s = minOf((if (size.width > 480.dp.toPx()) 104.dp else 74.dp).toPx(), room * 0.9f)
        while (s > 14.dp.toPx() && ceil(pile.size / ((size.width - 2 * pad) / s).toInt().coerceAtLeast(1).toFloat()) * s * 1.16f > room) s -= 1.dp.toPx()
        val per = ((size.width - 2 * pad) / s).toInt().coerceAtLeast(1).coerceAtMost(pile.size)
        val rows = (pile.size + per - 1) / per
        val high = s * 1.16f
        val left = (size.width - per * s) / 2
        val top = (room - rows * high) / 2
        val head = x * pile.size
        val hem = s * 0.075f
        for (r in 0 until rows) {
            val first = r * per
            if (head <= first) break
            val back = r % 2 == 1
            val many = minOf(per, pile.size - first)
            val shown = (head - first).coerceAtMost(many.toFloat()) * s
            val y = top + r * high
            val x0 = if (back) left + per * s - shown else left
            // The turn at the end of a row: the band is folded over and comes back one row lower.
            if (r > 0) { val ex = if (back) left + per * s - s * 0.16f else left - s * 0.02f; drawRoundRect(lerp(dye, Color.Black, 0.35f), Offset(ex, y - high + hem), Size(s * 0.18f, high + s - 2 * hem), CornerRadius(s * 0.09f)) }
            drawRoundRect(Color.Black.copy(alpha = 0.26f), Offset(x0 - 1.dp.toPx(), y + 3.dp.toPx()), Size(shown + 2.dp.toPx(), s + 2.dp.toPx()), CornerRadius(s * 0.05f))
            clipRect(x0, y, x0 + shown, y + s) {
                drawRect(tray.cloths.linen, Offset(x0, y), Size(shown, s))
                for (k in 0 until many) {
                    val px = if (back) left + (per - 1 - k) * s else left + k * s
                    motif(pile[first + k], Offset(px + s * 0.16f, y + s * 0.16f), s * 0.68f, tray.cloths.linen, stitched = s > 40.dp.toPx())
                    if (k > 0) { val lx = if (back) px + s else px; drawLine(dye.copy(alpha = 0.35f), Offset(lx, y + hem * 1.8f), Offset(lx, y + s - hem * 1.8f), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))) }
                }
                drawRect(dye, Offset(x0, y), Size(shown, hem)); drawRect(dye, Offset(x0, y + s - hem), Size(shown, hem))
                drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.20f), Color.Transparent, Color.Black.copy(alpha = 0.16f)), y, y + s), Offset(x0, y), Size(shown, s))
            }
            // The roll that still waits to be unrolled, thinner the less is left.
            if (head < first + many || head >= first + many && x < 1f && r == ((head - 0.001f) / per).toInt()) {
                val thick = s * (0.10f + 0.26f * (1 - x))
                val hx = if (back) x0 else x0 + shown
                drawRoundRect(Color.Black.copy(alpha = 0.30f), Offset(hx - thick * 0.5f, y - s * 0.02f + 4.dp.toPx()), Size(thick, s * 1.04f), CornerRadius(thick / 2))
                drawRoundRect(Brush.horizontalGradient(listOf(lerp(dye, Color.Black, 0.35f), lerp(dye, Color.White, 0.25f), lerp(dye, Color.Black, 0.30f)), hx - thick / 2, hx + thick / 2), Offset(hx - thick / 2, y - s * 0.02f), Size(thick, s * 1.04f), CornerRadius(thick / 2))
            }
        }
        if (x >= 1f) { val r = rows - 1; val back = r % 2 == 1; val many = pile.size - r * per; val ex = if (back) left + (per - many) * s else left + many * s; knot(Offset(ex, top + r * high + s / 2), dye, tray.cloths.linen, s * 0.07f) }
    }
}

// ---- the emblem: two cloths that belong together, leaning on each other, tied with one thread

/** In its scene ([p] from 0 to 1) the thread comes loose, the right cloth folds, opens again on the same leaf, and both are tied. */
internal fun DrawScope.twofoldEmblem(color: Color, ground: Color, p: Float = 1f) {
    val w = size.minDimension
    val o = Offset((size.width - w) / 2, (size.height - w) / 2)
    val s = w * 0.43f
    val leaf = Path().apply { moveTo(-s * 0.24f, s * 0.26f); cubicTo(-s * 0.36f, -s * 0.06f, -s * 0.04f, -s * 0.32f, s * 0.28f, -s * 0.28f); cubicTo(s * 0.32f, s * 0.06f, s * 0.06f, s * 0.34f, -s * 0.24f, s * 0.26f); close() }
    val shut = if (p >= 1f) 0f else inOut(part(p, 0.10f, 0.30f)) - inOut(part(p, 0.40f, 0.62f))
    val tied = if (p >= 1f) 1f else if (p < 0.12f) 1f - part(p, 0f, 0.12f) else out3(part(p, 0.68f, 0.92f))
    val lean = if (p >= 1f) 1f else 1f - inOut(part(p, 0.04f, 0.16f)) + settle(part(p, 0.62f, 0.80f)) * (if (p > 0.6f) 1f else 0f)
    for (side in intArrayOf(-1, 1)) translate(o.x + w * (0.5f + side * 0.235f), o.y + w * 0.47f) { rotate(-side * 9f * lean, Offset(0f, s / 2)) {
        val box = Size(s, s * 1.12f); val at = Offset(-s / 2, -s * 0.56f); val r = CornerRadius(s * 0.10f)
        if (ground.alpha > 0f) drawRoundRect(ground, at, box, r)
        drawRoundRect(color.copy(alpha = 0.18f), at, box, r)
        drawRoundRect(color, at, box, r, style = Stroke(w * 0.036f))
        drawPath(leaf, color)
        drawLine(if (ground.alpha > 0f) ground else color.copy(alpha = 0f), Offset(-s * 0.18f, s * 0.20f), Offset(s * 0.16f, -s * 0.16f), w * 0.02f, StrokeCap.Round)
        val k = if (side > 0) shut else 0f
        if (k > 0.01f) {
            // Its two flaps come over the leaf and meet in the middle.
            val half = s / 2 * k
            for (f in intArrayOf(-1, 1)) { val x = if (f < 0) -s / 2 else s / 2 - half; if (ground.alpha > 0f) drawRect(ground, Offset(x, at.y), Size(half, box.height)); drawRect(color.copy(alpha = 0.45f), Offset(x, at.y), Size(half, box.height)); val e = if (f < 0) x + half else x; drawLine(color, Offset(e, at.y), Offset(e, at.y + box.height), w * 0.026f) }
            drawRoundRect(color, at, box, r, style = Stroke(w * 0.036f))
        }
    } }
    if (tied > 0f) {
        val y = o.y + w * 0.80f
        val reach = w * 0.44f * tied
        val p1 = Path().apply { moveTo(o.x + w / 2 - reach, y - w * 0.05f * tied); quadraticTo(o.x + w * 0.35f, y + w * 0.03f, o.x + w / 2, y); quadraticTo(o.x + w * 0.65f, y - w * 0.03f, o.x + w / 2 + reach, y + w * 0.03f * tied) }
        if (ground.alpha > 0f) drawPath(p1, ground, style = Stroke(w * 0.085f, cap = StrokeCap.Round))
        drawPath(p1, color, style = Stroke(w * 0.04f, cap = StrokeCap.Round))
        if (ground.alpha > 0f) drawCircle(ground, w * 0.075f * tied, Offset(o.x + w / 2, y))
        drawCircle(color, w * 0.052f * tied, Offset(o.x + w / 2, y))
    }
}
