package app.relay.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.core.Room as Table
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Motion
import app.relay.ui.Shape
import app.relay.ui.Tap
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.Whole
import app.relay.ui.cord
import app.relay.ui.haptics
import app.relay.ui.knot
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put

// Beadfall: a loom frame at dusk. Seven cords hang from the beam between two wooden posts, and beads slide down them
// to the lowest free place. Four of one player in a line, across, up or slanting, are tied together by a thread,
// and the whole frame rings with it. A bead that would let the other finish four is held back once ("Second look");
// the pull takes one own bead off the bottom.
// Behind the cords hangs the linen it is woven on, with a loop for every place; a row that is full from post to post becomes cloth.
// What is drawn is the act the reel is playing, never a newer table: two quick moves are seen one after the other.

private val WOOD_DAY = Color(0xFF8A6446)
private val WOOD_NIGHT = Color(0xFF5A4232)

/** Where everything sits on the frame; [p] is the distance between two cords. */
/** How far somebody has come: the most beads of theirs among four places in a row that the other can no longer, or not yet, spoil. */
internal fun longest(cells: List<Int>, cols: Int, rows: Int, seat: Int): Int {
    var best = 0
    for (y in 0 until rows) for (x in 0 until cols) for ((dx, dy) in listOf(1 to 0, 0 to 1, 1 to 1, 1 to -1)) {
        if (x + 3 * dx >= cols || y + 3 * dy !in 0 until rows) continue
        val four = (0..3).map { cells[(y + it * dy) * cols + x + it * dx] }
        if (four.all { it == seat || it < 0 }) best = maxOf(best, four.count { it == seat })
    }
    return best
}

private class BeadGeo(size: Size, val cols: Int, val rows: Int) {
    val p = minOf(size.width / (cols + 1.8f), size.height / (rows * 0.92f + 2.7f))
    val q = p * 0.92f
    val r = q * 0.43f
    val left = (size.width - cols * p) / 2
    val right = left + cols * p
    val top = (size.height - p * (rows * 0.92f + 2.7f)) / 2
    val rail = top + 0.5f * p
    val hover = rail + 0.95f * p
    val floor = top + p * (rows * 0.92f + 2.7f) - 0.75f * p
    /** The posts of the frame, inside of each. */
    val postL = left - 0.62f * p
    val postR = right + 0.62f * p
    /** Where a waiting bead sits, strung on the beam between the posts and the outer cords: mine at my end, theirs at theirs. */
    val restL = left
    val restR = right
    fun x(col: Int) = left + (col + 0.5f) * p
    fun y(row: Int) = floor - 0.5f * q - row * q
    fun col(at: Float): Int = ((at - left) / p).toInt().takeIf { at >= left && it in 0 until cols } ?: -1
}

/** A glass bead of the player's shape: a soft shadow under it, the dye, a sheen and a spark of light. */
private fun DrawScope.bead(seat: Int, at: Offset, r: Float, color: Color, alpha: Float = 1f) {
    seatShape(seat, at + Offset(r * 0.08f, r * 0.18f), r, Color.Black.copy(alpha = 0.24f * alpha))
    seatShape(seat, at, r, color.copy(alpha = alpha))
    seatShape(seat, at + Offset(r * 0.1f, r * 0.14f), r * 0.78f, Color.Black.copy(alpha = 0.10f * alpha))
    seatShape(seat, at + Offset(-r * 0.22f, -r * 0.26f), r * 0.42f, Color.White.copy(alpha = 0.20f * alpha))
    drawCircle(Color.White.copy(alpha = 0.55f * alpha), r * 0.13f, at + Offset(-r * 0.34f, -r * 0.38f))
}

/** How many threads of weft go through one row. */
private const val PICKS = 10

/**
 * The cloth of [picks] threads that lie on each other from [foot] upwards, the lowest is number [first]. One dye lies over the other in a slant that turns
 * back with every row, as in herringbone.
 */
private fun DrawScope.weft(g: BeadGeo, foot: Float, first: Int, picks: Int, one: Color, two: Color, linen: Color, strength: Float) {
    val pick = g.q / PICKS; val wave = g.p / 3.6f; val under = lerp(two, linen, 0.5f); val over = lerp(one, linen, 0.4f); val gap = Color.Black.copy(alpha = 0.10f)
    for (j in 0 until picks) {
        val y = foot - (j + 0.5f) * pick; val turn = (first + j).mod(2 * PICKS); val step = if (turn < PICKS) turn else 2 * PICKS - 1 - turn
        val a = Offset(g.postL, y); val b = Offset(g.postR, y)
        drawLine(under, a, b, pick * 1.04f, alpha = strength)
        drawLine(over, a, b, pick * 1.04f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(wave / 2, wave / 2), (step * wave / 5).mod(wave)), alpha = strength)
        drawLine(gap, a + Offset(0f, pick / 2), b + Offset(0f, pick / 2), pick * 0.16f, alpha = strength)
    }
}

/**
 * A row that is full from post to post: the weft has gone through it. [share]: how much of it is through, [left]: it comes from the left post.
 * [strength] is less where something else is to be seen first.
 */
private fun DrawScope.woven(g: BeadGeo, row: Int, share: Float, left: Boolean, one: Color, two: Color, linen: Color, strength: Float) {
    if (share <= 0f) return
    val wide = (g.postR - g.postL) * share
    val from = if (left) g.postL else g.postR - wide
    val top = g.y(row) - g.q / 2
    clipRect(from, top, from + wide, top + g.q) { weft(g, top + g.q, row * PICKS, PICKS, one, two, linen, strength) }
    if (share < 1f) { // the shuttle that carries it
        val x = if (left) from + wide else from
        drawOval(one, Offset(x - 0.2f * g.p, top + g.q / 2 - 0.07f * g.p), Size(0.4f * g.p, 0.14f * g.p)); drawOval(linen, Offset(x - 0.1f * g.p, top + g.q / 2 - 0.025f * g.p), Size(0.2f * g.p, 0.05f * g.p))
    }
}

// ---- the timing of one act

private const val AIM = 520L
private const val BOUNCE = 280L
private const val TIE = 1100L

/** What one answer of the service shows and when, worked out once per act. */
private class BeadPlan(t: Table) {
    var length = 0L
    var dropSeat = -1; var dropTo = -1; var height = 0f
    var aimAt = -1L; var fallAt = -1L; var fallMs = 0L; var landAt = -1L
    var pullSeat = -1; var pullCol = -1; var slipAt = -1L; var sinkAt = -1L
    var fourAt = -1L; var fourSeat = -1
    val beats = ArrayList<Beat>()

    init {
        val g = t.game
        val cols = g?.int("cols", 7)?.coerceIn(1, 12) ?: 7
        val rows = g?.int("rows", 6)?.coerceIn(1, 12) ?: 6
        val me = t.you
        var x = 0L
        for (e in t.events.orEmpty()) when (e.type) {
            "drop" -> {
                dropSeat = e.seat; dropTo = e.d.int("to")
                if (dropTo < 0) continue
                height = (rows - 1 - dropTo / cols) + 1.05f
                if (e.seat != me) { aimAt = x + 120; beats += Beat(aimAt, R.raw.pluck, 1.8f, 0.25f); x = aimAt + AIM + 140 } // their bead travels along the beam and waits over its cord
                fallAt = x; fallMs = (170 + 95 * sqrt(height)).toLong(); landAt = fallAt + fallMs
                beats += Beat(landAt, R.raw.bead, 1.1f, 0.7f)
                x = landAt + BOUNCE
            }
            "pull" -> {
                pullSeat = e.seat; pullCol = e.d.int("col"); slipAt = x; sinkAt = x + 260
                beats += Beat(x, R.raw.pluck, 0.8f, 0.5f); beats += Beat(sinkAt + 230, R.raw.bead, 0.9f, 0.6f)
                x += 720
            }
            "four" -> {
                fourAt = x + 120; fourSeat = e.seat
                beats += Beat(fourAt, R.raw.pluck, 1.2f, 0.8f, if (e.seat == me) Tap.LOCK else Tap.THRESHOLD)
                beats += Beat(fourAt + 260, R.raw.pluck, 1.5f, 0.5f)
                x = fourAt + TIE
            }
            "full" -> x += 500
            "gameOver" -> { val w = g?.obj("result")?.int("winner") ?: -1; beats += Beat(x, if (w == me && w >= 0) R.raw.won else R.raw.ended, tap = if (w == me && w >= 0) Tap.LOCK else null); x += 200 }
        }
        length = x
    }

    /** How high the falling bead is over its place, in places, at [ms]: it falls ever faster, then bounces twice. */
    fun fall(ms: Long): Float {
        if (fallAt < 0 || ms == REST || ms >= landAt + BOUNCE) return 0f
        if (ms < fallAt) return height
        if (ms < landAt) { val u = (ms - fallAt).toFloat() / fallMs; return height * (1f - u * u) }
        val b = ms - landAt
        return if (b < 170) 0.22f * sin(PI.toFloat() * b / 170f) else 0.06f * sin(PI.toFloat() * (b - 170) / (BOUNCE - 170f))
    }
}

/** Beadfall through the reel: every bead is seen travelling and falling before the turn passes. */
fun beadfallScript(t: Table): Script = BeadPlan(t).let { Script(it.length, it.beats) }

@Composable
fun Beadfall(t: Table, names: List<String>, busy: Boolean, send: (JsonObject) -> Unit, header: @Composable () -> Unit, hints: Boolean = false) {
    val newest = t.game ?: return
    val reel = reelFor(t)
    val act = reel.act
    val game = act.game ?: newest
    fun risky(d: JsonObject) = hints && d.flag("risk")
    val cols = game.int("cols", 7).coerceIn(1, 12)
    val rows = game.int("rows", 6).coerceIn(1, 12)
    val cells = game.ints("cells").let { if (it.size == cols * rows) it else List(cols * rows) { -1 } }
    val me = t.you
    val live = reel.current && !reel.playing
    val turn = game.int("turn")
    val over = game.str("phase") == "over"
    val players = newest.objs("players")
    val legal = if (live) newest.objs("legal") else emptyList()
    val drops = legal.filter { it.str("type") == "drop" }.associateBy { it.int("col") }
    val pulls = legal.filter { it.str("type") == "pull" }.associateBy { it.int("col") }
    val line = game.ints("line")
    val last = game.int("last")
    val twist = newest.flag("twist")
    val other = players.map { it.int("seat") }.firstOrNull { it != me && it >= 0 } ?: if (me == 0) 1 else 0
    val them = nameAt(names, other)
    val events = act.events.orEmpty()
    val still = Ui.still
    val tap = haptics()
    val scope = rememberCoroutineScope()
    val c = Ui.c
    val dyes = listOf(seatColor(0), seatColor(1))
    fun dye(seat: Int) = dyes[seat.coerceIn(0, 1)]
    val plan = remember(act.id, act.rev) { BeadPlan(act) }

    var look by remember(t.rev) { mutableIntStateOf(-1) } // Second look: the cord whose bead was held back
    var aim by remember(t.rev) { mutableIntStateOf(-1) }
    var pulling by remember(t.rev) { mutableStateOf(false) }
    var pick by remember(t.rev) { mutableIntStateOf(-1) }
    var note by remember(t.rev) { mutableStateOf<String?>(null) }
    val lift = remember(t.rev) { Animatable(0f) }
    // My bead follows the finger from cord to cord; it sits strung on the beam at my end until I touch the board.
    val hand = remember { Animatable(-1f) }

    fun drop(col: Int) { if (!busy && drops.containsKey(col)) { look = -1; tap.play(Tap.SEND); send(action("drop") { put("col", col) }) } }
    fun pull(col: Int) { if (!busy && pulls.containsKey(col)) { pulling = false; pick = -1; send(action("pull") { put("col", col) }) } }
    fun choose(col: Int) {
        if (busy || col < 0) return
        if (pulling) {
            if (pulls.containsKey(col)) { pick = col; tap.play(Tap.PICK); note = null } else note = "Thread ${col + 1} has no bead of yours at the bottom."
            return
        }
        if (drops.isEmpty()) return
        val d = drops[col]
        if (d == null) { note = "Thread ${col + 1} is full."; tap.play(Tap.ERROR); return }
        if (risky(d) && look != col) {
            look = col; note = null; tap.play(Tap.THRESHOLD)
            scope.launch { if (still) lift.snapTo(1f) else { lift.snapTo(0f); lift.animateTo(1f, Motion.tie()) } }
            return
        }
        drop(col)
    }

    fun place(i: Int) = "place ${i / cols + 1} from the bottom"
    fun beadWords(seat: Int) = "${whose(nameAt(names, seat))} ${shapeNames[seat.coerceIn(0, 5)]}"
    val spoken = buildString {
        append("Beadfall: $cols threads of $rows places, filled from the bottom. ")
        for (k in 0 until cols) {
            val on = (0 until rows).map { cells[it * cols + k] }.takeWhile { it >= 0 }
            append("Thread ${k + 1}: ${if (on.isEmpty()) "empty" else on.joinToString(", ") { beadWords(it) }}. ")
        }
        if (last in cells.indices && cells[last] >= 0) append("Last bead: ${beadWords(cells[last])} on thread ${last % cols + 1}. ")
        if (line.isNotEmpty()) append("Tied in a line: " + line.joinToString(", ") { "thread ${it % cols + 1} ${place(it)}" } + ".")
    }
    val actions = if (busy) emptyList() else drops.values.map { d -> // while a move or the start is on its way nothing is offered that would not be done
        val k = d.int("col")
        CustomAccessibilityAction("Drop on thread ${k + 1}, ${place(d.int("to"))}" + if (risky(d)) ". This lets $them finish four" else "") { drop(k); true }
    } + pulls.values.map { d ->
        val k = d.int("col")
        CustomAccessibilityAction("Pull your bead off the bottom of thread ${k + 1}" + if (risky(d)) ". This lets $them finish four" else "") { pull(k); true }
    }

    val said = events.mapNotNull { e ->
        val who2 = nameAt(names, e.seat)
        when (e.type) {
            "drop" -> if (e.seat == me) null else "$who2 dropped a bead on thread ${e.d.int("col") + 1}."
            "pull" -> "$who2 pulled a bead off thread ${e.d.int("col") + 1}."
            "four" -> if (e.seat == me) "Four in a line." else "$who2 tied four."
            "forfeit" -> "$who2 left the game."
            else -> null
        }
    }.lastOrNull()
    val mineNow = drops.isNotEmpty()
    val beadGesture = rememberUpdatedState<suspend AwaitPointerEventScope.(PointerInputChange) -> Unit>(gesture@{ down -> // the newest table, read when the finger comes down
                            if (!live) { reel.skip(); return@gesture }
                            val g = BeadGeo(Size(size.width.toFloat(), size.height.toFloat()), cols, rows)
                            var col = g.col(down.position.x)
                            aim = col
                            if (col >= 0) { if (drops.containsKey(col) && !pulling) tap.play(Tap.PICK); scope.launch { if (hand.value < 0f || still) hand.snapTo(col.toFloat()) else hand.animateTo(col.toFloat(), Motion.snappy()) } }
                            while (true) {
                                val e = awaitPointerEvent()
                                val ch = e.changes.firstOrNull { it.id == down.id } ?: break
                                if (ch.isConsumed) { aim = -1; return@gesture }
                                if (!ch.pressed) break
                                val now = g.col(ch.position.x)
                                if (now != col && now >= 0) { col = now; aim = now; scope.launch { if (still) hand.snapTo(now.toFloat()) else hand.animateTo(now.toFloat(), Motion.snappy()) }; if (drops.containsKey(now) && !pulling) tap.play(Tap.PICK) }
                            }
                            aim = -1
                            choose(col)
                            scope.launch { hand.snapTo(-1f) }
    })
    val theirs = !over && turn >= 0 && turn != me && me >= 0
    // Live: my aim goes to the other at once; theirs swings their bead over the thread they are aiming at.
    TellOnChange("aim", aim, live && !over && turn == me)
    val theirAim = if (theirs && live) signOf(other, "aim")?.value?.takeIf { it in 0 until cols } ?: -1 else -1
    val swing = remember { Animatable(cols - 0.5f) } // in threads; cols - 0.5 is their end of the beam
    LaunchedEffect(theirAim) {
        val to = if (theirAim >= 0) theirAim.toFloat() else cols - 0.5f
        if (still) swing.snapTo(to) else swing.animateTo(to, spring(dampingRatio = 0.42f, stiffness = 260f))
    }
    val status = note ?: when {
        look >= 0 -> "That lets $them finish four. Tap again to drop it."
        pulling -> pulls[pick]?.let { d -> "Pull your bead off thread ${pick + 1}?" + if (risky(d)) " That lets $them finish four." else " The beads above fall by one." } ?: "Tap a thread with a ringed bead at its foot."
        said != null -> said
        over -> ""
        mineNow -> "Tap a thread, or slide along the frame and let go."
        else -> "Their bead is on its way."
    }
    val fresh = cells.all { it < 0 } && events.isEmpty() && !over
    val shownTurn = if (reel.playing) (events.firstOrNull { it.seat >= 0 }?.seat ?: turn) else turn
    val wood = if (c.dark) WOOD_NIGHT else WOOD_DAY
    val linen = if (c.dark) c.surface2 else c.surface
    val pathCache = remember { Array(cols) { Path() } }
    val tiePath = remember { Path() }
    val tieWhole = remember { Path() }
    val measure = remember { PathMeasure() }

    val fallen by remember(plan, reel) { derivedStateOf { plan.landAt < 0 || reel.ms >= plan.landAt } }

    GameStage(
        kind = "beads",
        stacked = true, // beside a column of keys the board had half of an upright tablet, and much empty room around it
        light = if (!over && shownTurn >= 0) dye(shownTurn) else c.text2,
        opening = if (fresh) t.id else null,
        cast = players.map { it.int("seat") to nameAt(names, it.int("seat")) },
        ending = if (over && t.status == "done") finishOf("beads", newest.obj("result"), names, me, if (line.isNotEmpty()) "Four in a line, held by one thread." else "The game is yours.") else null,
        ready = !reel.playing,
        givesWay = true,
        header = header,
        controlsHeight = 112.dp,
        seats = {
            SeatRow(players.map { pl ->
                val seat = pl.int("seat")
                val bits = listOf(if (twist) (if (pl.flag("pull")) "Pull left" else "Pull used") else "", t.presence(seat).ifEmpty { if (pl.flag("out")) "Left" else "" })
                val now = if (fallen) longest(cells, cols, rows, seat) else longest(if (plan.dropTo in cells.indices) cells.toMutableList().also { it[plan.dropTo] = -1 } else cells, cols, rows, seat)
                SeatChip(seat, nameAt(names, seat), bits.filter { it.isNotEmpty() }.joinToString(" · "), seat == shownTurn && !over,
                    Points(now, 4, Stuff.BEAD, near = !over && now == 3) { size -> BeadGeo(size, cols, rows).let { g -> if (last in cells.indices) Offset(g.x(last % cols), g.y(last / cols)) else Offset(size.width / 2, size.height / 2) } })
            }, t.seats.orEmpty().map { it.account }, reel)
        },
        status = { StatusLine(status, color = if (look >= 0) c.danger else c.text2) },
        board = { BoxWithConstraints(Modifier.fillMaxSize()) {
            val box = with(LocalDensity.current) { BeadGeo(Size(maxWidth.toPx(), maxHeight.toPx()), cols, rows).let { g -> Triple(g.left.toDp(), g.p.toDp(), g.top.toDp()) } }
            // The frame, the beam, the posts and the glow behind: drawn again only when the size or the theme changes.
            Spacer(Modifier.fillMaxSize().drawWithCache {
                val g = BeadGeo(size, cols, rows)
                val p = g.p
                val post = Size(0.24f * p, g.floor - g.rail + 0.9f * p)
                // The linen: a fine weave from post to post, and a loop for the bead on every place.
                val weft = Path(); val warp = Path(); val fine = p / 9; val foot = g.floor + 0.5f * p
                var at = g.rail + fine / 2; while (at < foot) { weft.moveTo(g.postL, at); weft.lineTo(g.postR, at); at += fine }
                at = g.postL + fine / 2; while (at < g.postR) { warp.moveTo(at, g.rail); warp.lineTo(at, foot); at += fine }
                val weave = c.text2.copy(alpha = if (c.dark) 0.07f else 0.08f); val loop = c.lineStrong.copy(alpha = if (c.dark) 0.75f else 0.62f)
                val grain = Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.16f), Color.Transparent, Color.Black.copy(alpha = 0.18f)))
                onDrawBehind {
                    drawRect(linen, Offset(g.postL, g.rail), Size(g.postR - g.postL, foot - g.rail))
                    drawPath(weft, weave, style = Stroke(fine * 0.5f)); drawPath(warp, weave, style = Stroke(fine * 0.4f))
                    for (k in 0 until cols) for (row in 0 until rows) drawCircle(loop, 0.17f * p, Offset(g.x(k), g.y(row)), style = Stroke(maxOf(0.035f * p, 1.2f.dp.toPx())))
                    // The posts, with their shadows on the wall.
                    for (x in listOf(g.postL - 0.24f * p, g.postR)) {
                        drawRoundRect(Color.Black.copy(alpha = 0.18f), Offset(x + 0.1f * p, g.rail - 0.25f * p + 0.15f * p), post, CornerRadius(0.08f * p))
                        drawRoundRect(wood, Offset(x, g.rail - 0.25f * p), post, CornerRadius(0.08f * p))
                        translate(x, 0f) { drawRect(grain, Offset(0f, g.rail - 0.25f * p), post) }
                    }
                    // The foot board.
                    drawRoundRect(wood, Offset(g.postL - 0.3f * p, g.floor + 0.42f * p), Size(g.postR - g.postL + 0.6f * p, 0.2f * p), CornerRadius(0.08f * p))
                    // The beam.
                    drawRoundRect(Color.Black.copy(alpha = 0.2f), Offset(g.postL - 0.4f * p, g.rail - 0.12f * p + 0.12f * p), Size(g.postR - g.postL + 0.8f * p, 0.3f * p), CornerRadius(0.12f * p))
                    drawRoundRect(wood, Offset(g.postL - 0.4f * p, g.rail - 0.15f * p), Size(g.postR - g.postL + 0.8f * p, 0.3f * p), CornerRadius(0.12f * p))
                    drawRoundRect(Color.White.copy(alpha = 0.18f), Offset(g.postL - 0.36f * p, g.rail - 0.13f * p), Size(g.postR - g.postL + 0.72f * p, 0.07f * p), CornerRadius(0.04f * p))
                }
            })
            Canvas(
                Modifier.fillMaxSize()
                    .semantics { contentDescription = spoken; customActions = actions }
                    .graphicsLayer {
                        // Four in a row: the camera leans in on the line while it is tied, then lets go.
                        val ms = reel.ms
                        val k = if (ms == REST || plan.fourAt < 0) 1f else span(ms, plan.fourAt, plan.fourAt + TIE)
                        val lean = if (k < 1f) sin(PI.toFloat() * k) * 0.06f else 0f
                        if (line.isNotEmpty()) transformOrigin = TransformOrigin((line.sumOf { it % cols } / line.size + 0.5f) / cols, 1f - (line.sumOf { it / cols } / line.size + 0.5f) / rows)
                        scaleX = 1f + lean; scaleY = 1f + lean
                    }
                    // Keyed on nothing: a room update never cancels a finger that is already on the frame; each touch reads the newest table.
                    .pointerInput(Unit) { awaitEachGesture { val down = awaitFirstDown(); beadGesture.value(this, down) } },
            ) {
                val g = BeadGeo(size, cols, rows)
                val p = g.p
                val mine = dye(me)
                val ms = reel.ms
                val fall = plan.fall(ms)

                // A strip of light behind the cord in hand.
                val lit = if (pulling) pick else if (look >= 0) look else aim
                if (lit >= 0) drawRoundRect(if (look >= 0 && !pulling) c.danger.copy(alpha = 0.12f) else Color.White.copy(alpha = if (c.dark) 0.08f else 0.35f), Offset(g.x(lit) - 0.46f * p, g.rail + 0.15f * p), Size(0.92f * p, g.floor - g.rail + 0.2f * p), CornerRadius(0.46f * p))

                // Rows that are full are cloth. The one that was closed just now gets its weft when the bead has landed, from the side of whoever closed it;
                // when a bead is pulled and a row opens, its weft slips out again.
                val sinking = plan.pullCol >= 0 && ms != REST && ms < plan.sinkAt + 400
                val glow = if (ms == REST || plan.fourAt < 0) (if (line.isNotEmpty()) 1f else 0f) else span(ms, plan.fourAt + 300, plan.fourAt + 900)
                val strength = 1f - 0.62f * glow
                fun full(row: Int, but: Int = -1) = (0 until cols).all { it == but || cells[row * cols + it] >= 0 }
                val closing = if (plan.dropTo in cells.indices) plan.dropTo / cols else -1
                val through = if (ms == REST || plan.landAt < 0) 1f else out3(span(ms, plan.landAt, plan.landAt + BOUNCE))
                // Every cloth begins with a few threads at the foot, from which the rows grow.
                clipRect(g.postL, g.floor, g.postR, g.floor + 0.42f * p) { weft(g, g.floor + 0.5f * g.q, -PICKS / 2, PICKS / 2, dyes[0], dyes[1], linen, strength) }
                for (row in 0 until rows) if (full(row)) woven(g, row, if (row == closing) through else 1f, plan.dropSeat == me, dyes[0], dyes[1], linen, strength)
                if (sinking && plan.pullCol < cols) {
                    val was = (0 until rows).count { cells[it * cols + plan.pullCol] >= 0 }
                    if (was < rows && full(was, plan.pullCol)) woven(g, was, 1f - inOut(span(ms, plan.sinkAt, plan.sinkAt + 300)), plan.pullSeat == me, dyes[0], dyes[1], linen, strength)
                }
                /** The cloth has reached this place: the bead sits in an eyelet, so that its shape stays plain. */
                fun inCloth(i: Int): Boolean {
                    val row = i / cols; if (!full(row)) return false
                    val share = if (row == closing) through else 1f; val x = (g.x(i % cols) - g.postL) / (g.postR - g.postL)
                    return if (plan.dropSeat == me) x < share else 1f - x < share
                }

                // The cords. They ring when a bead lands on them, and all of them, outwards from the line, when four are tied.
                val landCol = if (plan.dropTo >= 0) plan.dropTo % cols else -1
                val mid = if (line.isNotEmpty()) line.sumOf { it % cols } / line.size.toFloat() else 0f
                for (k in 0 until cols) {
                    var amp = 0f; var since = -1f
                    if (ms != REST) {
                        if (k == landCol && plan.landAt >= 0 && ms >= plan.landAt) { since = (ms - plan.landAt) / 1000f; amp = 3.dp.toPx() }
                        if (plan.fourAt >= 0) { val at = plan.fourAt + (abs(k - mid) * 70f).toLong(); if (ms >= at) { since = (ms - at) / 1000f; amp = 5.dp.toPx() } }
                    }
                    val a = Offset(g.x(k), g.rail + 0.15f * p); val b = Offset(g.x(k), g.floor + 0.12f * p)
                    if (amp > 0f && since in 0f..0.9f) {
                        val path = pathCache[k]; path.reset(); path.moveTo(a.x, a.y)
                        for (i in 1..32) {
                            val u = i / 32f
                            val off = amp * exp(-5f * since) * sin(PI.toFloat() * u) * sin(2 * PI.toFloat() * 6f * since + 0.6f)
                            path.lineTo(a.x + off, a.y + (b.y - a.y) * u)
                        }
                        drawPath(path, c.lineStrong, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                    } else drawLine(c.lineStrong, a, b, 2.dp.toPx(), StrokeCap.Round)
                    knot(Offset(g.x(k), g.floor + 0.16f * p), c.text, c.surface, 0.085f * p, ring = 0.04f * p)
                    drawCircle(c.text, 0.07f * p, Offset(g.x(k), g.rail + 0.1f * p))
                }

                // Beads.
                val sink = if (sinking) 1f - out3(span(ms, plan.sinkAt, plan.sinkAt + 300)) else 0f
                for (i in cells.indices) {
                    val seat = cells[i]
                    if (seat < 0) continue
                    val k = i % cols
                    var y = g.y(i / cols)
                    var x = g.x(k)
                    if (i == plan.dropTo) {
                        if (ms != REST && plan.aimAt >= 0 && ms < plan.fallAt) {
                            // Their bead travels along under the beam from their end, then waits over its cord.
                            val e = inOut(span(ms, plan.aimAt, plan.aimAt + AIM))
                            x = g.restR + (x - g.restR) * e
                            y = g.rail + (g.hover - g.rail) * e
                            if (e > 0.05f) drawLine(c.text.copy(alpha = 0.5f), Offset(x, g.rail + 0.15f * p), Offset(x, y - g.r), 1.2f.dp.toPx())
                        } else if (fall > 0f) y -= fall * g.q
                    }
                    if (k == plan.pullCol && sinking) y -= sink * g.q
                    val inLine = glow > 0f && i in line
                    if (inCloth(i)) seatShape(seat, Offset(x, y), g.r * 1.15f, linen)
                    if (inLine) drawCircle(dye(seat).copy(alpha = 0.35f * glow), g.r * (1.5f + 0.3f * glow), Offset(x, y))
                    bead(seat, Offset(x, y), g.r * (if (inLine) 1f + 0.08f * sin(PI.toFloat() * glow) else 1f), if (inLine) dye(seat) else lerp(dye(seat), linen, 0.5f * glow), if (pulling && k == pick && i / cols == 0) 0.45f else 1f)
                    if (i == last && fall == 0f && line.isEmpty()) knot(Offset(x, y), c.surface, dye(seat), 0.1f * p, ring = 0f)
                }
                // The pulled bead slips off the side of its cord.
                if (sinking && plan.pullSeat >= 0) {
                    val s = span(ms, plan.slipAt, plan.slipAt + 300)
                    if (s < 1f) bead(plan.pullSeat, Offset(g.x(plan.pullCol) + s * 0.8f * p, g.y(0) + s * 0.3f * p), g.r, dye(plan.pullSeat), 1f - s)
                }

                // Pull: rings on the beads that may be taken.
                if (pulling) for (k in pulls.keys) {
                    val at = Offset(g.x(k), g.y(0))
                    drawCircle(c.text, g.r + 0.12f * p, at, style = Stroke(if (k == pick) 2.5.dp.toPx() else 1.6.dp.toPx(), pathEffect = if (k == pick) null else PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))))
                }

                // The four, tied together by a thread that is drawn through them, a light running at its head.
                if (line.size >= 2 && fall == 0f) {
                    val tie = if (ms == REST || plan.fourAt < 0) 1f else out3(span(ms, plan.fourAt, plan.fourAt + 700))
                    for (run in runs(line, cols, rows)) {
                        val a = Offset(g.x(run.first() % cols), g.y(run.first() / cols)); val b = Offset(g.x(run.last() % cols), g.y(run.last() / cols))
                        tieWhole.reset(); tieWhole.moveTo(a.x, a.y); tieWhole.lineTo(b.x, b.y)
                        measure.setPath(tieWhole, false)
                        tiePath.reset(); measure.getSegment(0f, measure.length * tie, tiePath, true)
                        drawPath(tiePath, c.surface, style = Stroke(0.19f * p, cap = StrokeCap.Round, join = StrokeJoin.Round))
                        cord(tiePath, c.text, 0.11f * p)
                        knot(a, c.text, c.surface, 0.12f * p)
                        if (tie < 1f) { val head = a + (b - a) * tie; drawCircle(Color.White.copy(alpha = 0.5f), 0.4f * p, head); drawCircle(Color.White, 0.12f * p, head) }
                        else knot(b, c.text, c.surface, 0.12f * p)
                    }
                }

                // The beads in hand. Mine sits on the beam at my end, comes to the cord under the finger and shows where it lands,
                // or is held back for a second look. Theirs sits at their end while they choose.
                if (!over && live && drops.isNotEmpty() && !pulling) {
                    val k = if (look >= 0) look else if (aim >= 0) aim else -1
                    val hx = hand.value
                    if (k >= 0) {
                        val d = drops[k]
                        val bx = if (look < 0 && hx >= 0f) g.left + (hx + 0.5f) * p else g.x(k)
                        if (d != null) {
                            val to = d.int("to")
                            val land = Offset(g.x(k), g.y(to / cols))
                            drawLine(mine.copy(alpha = 0.4f), Offset(g.x(k), g.hover + g.r), Offset(g.x(k), land.y - g.r), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 5.dp.toPx())))
                            seatShape(me, land, g.r, if (look == k) c.danger else mine, Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))))
                            val y = if (look == k) land.y + (g.hover - land.y) * lift.value else g.hover
                            drawLine(c.text.copy(alpha = 0.5f), Offset(bx, g.rail + 0.15f * p), Offset(bx, y - g.r), 1.2f.dp.toPx())
                            bead(me, Offset(bx, y), g.r * 1.08f, mine)
                        } else bead(me, Offset(bx, g.hover), g.r, mine, 0.35f)
                    } else {
                        bead(me, Offset(g.restL, g.rail), g.r * 0.8f, mine)
                    }
                }
                if (theirs && (ms == REST || plan.dropTo < 0 || ms >= plan.landAt)) {
                    val v = swing.value
                    if (v >= cols - 0.51f) bead(other, Offset(g.restR, g.rail), g.r * 0.8f, dye(other), 0.9f)
                    else {
                        // Their hand holds the thread over the cord they aim at; the bead swings after it.
                        val ax = g.left + ((if (theirAim >= 0) theirAim.toFloat() else cols - 0.5f) + 0.5f) * p
                        val bx = g.left + (v + 0.5f) * p
                        val by = g.rail + (g.hover - g.rail) * (cols - 0.5f - v).coerceIn(0f, 1f)
                        drawLine(c.text.copy(alpha = 0.5f), Offset(ax, g.rail + 0.15f * p), Offset(bx, by - g.r * 0.9f), 1.2f.dp.toPx())
                        bead(other, Offset(bx, by), g.r * 0.9f, dye(other), 0.9f)
                    }
                }
            }
            // One tap surface per thread for screen readers and tests; touch goes to the board above.
            Row(Modifier.padding(start = box.first, top = box.third).fillMaxHeight()) {
                for (k in 0 until cols) Spacer(
                    Modifier.width(box.second).fillMaxHeight().semantics {
                        contentDescription = "Thread ${k + 1}"
                        stateDescription = (0 until rows).count { cells[it * cols + k] >= 0 }.let { n -> if (n == rows) "full" else "$n of $rows" }
                        onClick(if (pulling) "Pull from here" else "Drop here") { choose(k); true }
                    },
                )
            }
        } },
        slimHeight = slimControls("beads"),
        controls = { slim ->
            Column(Modifier.fillMaxSize(), Arrangement.spacedBy(6.dp)) {
                val turnRow: @Composable (Modifier) -> Unit = { m -> Row(m.clip(Shape.l).background(c.surface).border(1.dp, c.line, Shape.l).padding(horizontal = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    val who = if (shownTurn >= 0) shownTurn else me
                    val color = dye(who)
                    Canvas(Modifier.size(32.dp)) { bead(who.coerceIn(0, 1), center, size.minDimension * 0.36f, color) }
                    Whole(if (over) "The game is over" else if (mineNow) "Your turn" else if (shownTurn >= 0) turnWords(names, shownTurn) else "Waiting", Type.titleSmall, Modifier.weight(1f), c.text, 0.5f, 2)
                } }
                if (!slim) turnRow(Modifier.fillMaxWidth().height(48.dp))
                // The same row on every turn: what can be done now, resting when it cannot.
                Row(Modifier.fillMaxWidth().height(52.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    when {
                        look >= 0 -> { Button("Drop it", Modifier.weight(1f), Btn.OUTLINE, enabled = !busy) { drop(look) }; Button("Back", Modifier.weight(1f), Btn.TEXT) { look = -1 } }
                        pulling -> { Button("Pull it", Modifier.weight(1f), enabled = !busy && pulls[pick] != null) { pull(pick) }; Button("Cancel", Modifier.weight(1f), Btn.TEXT) { pulling = false; pick = -1; note = null } }
                        slim -> { turnRow(Modifier.weight(1f).fillMaxSize()); if (twist) Button("Pull a bead", Modifier.weight(1f), Btn.TONAL, enabled = !busy && pulls.isNotEmpty(), tight = true) { pulling = true; pick = -1; look = -1; note = null } }
                        twist -> Button("Pull a bead", Modifier.weight(1f), Btn.TONAL, enabled = !busy && pulls.isNotEmpty(), tight = true) { pulling = true; pick = -1; look = -1; note = null }
                        else -> Spacer(Modifier.weight(1f))
                    }
                }
            }
        },
    )
}

// ---- the emblem: three cords on a rail, beads of two players, one on its way down

/** Three strings with beads. In its scene ([p] from 0 to 1) the waiting bead falls and bounces, the answer falls beside it, and a new bead comes up. */
internal fun DrawScope.beadfallEmblem(color: Color, p: Float = 1f) {
    val w = size.minDimension
    val o = Offset((size.width - w) / 2, (size.height - w) / 2)
    fun at(x: Float, y: Float) = o + Offset(w * x, w * y)
    val r = w * 0.085f
    drawLine(color, at(0.1f, 0.16f), at(0.9f, 0.16f), w * 0.05f, StrokeCap.Round)
    listOf(0.28f, 0.5f, 0.72f).forEach { x ->
        drawLine(color, at(x, 0.16f), at(x, 0.88f), w * 0.022f, StrokeCap.Round)
        drawCircle(color, w * 0.03f, at(x, 0.9f))
    }
    seatShape(0, at(0.28f, 0.78f), r, color)
    seatShape(1, at(0.28f, 0.6f), r, color, Stroke(w * 0.03f))
    seatShape(0, at(0.5f, 0.78f), r, color)
    seatShape(1, at(0.72f, 0.78f), r, color, Stroke(w * 0.03f))
    fun fall(x: Float) = if (x < 0.62f) (x / 0.62f) * (x / 0.62f) else 1f - 0.16f * sin(PI.toFloat() * (x - 0.62f) / 0.38f)
    fun waits(k: Float) { val y = 0.38f - 0.12f * (1 - k); seatShape(0, at(0.5f, y), r, color.copy(alpha = k)); drawLine(color.copy(alpha = k), at(0.5f, y - 0.14f), at(0.5f, y - 0.11f), w * 0.03f, StrokeCap.Round) }
    if (p >= 1f) return waits(1f)
    val left = 1f - part(p, 0.8f, 0.9f)
    if (left > 0f) {
        seatShape(0, at(0.5f, 0.38f + 0.22f * fall(part(p, 0.05f, 0.36f))), r, color.copy(alpha = left))
        val y = part(p, 0.42f, 0.74f); if (y > 0f) seatShape(1, at(0.72f, 0.2f + 0.4f * fall(y)), r, color.copy(alpha = left), Stroke(w * 0.03f))
    }
    waits(part(p, 0.86f, 1f))
}

/** The straight lines of four or more among the winning places: one move can finish two at once, and each gets its own thread. */
internal fun runs(cells: List<Int>, cols: Int, rows: Int): List<List<Int>> {
    val all = cells.toSet()
    return listOf(1 to 0, 0 to 1, 1 to 1, 1 to -1).flatMap { (dx, dy) ->
        fun at(x: Int, y: Int) = (y * cols + x).takeIf { x in 0 until cols && y in 0 until rows && it in all }
        all.sorted().filter { at(it % cols - dx, it / cols - dy) == null }
            .map { first -> generateSequence(0) { it + 1 }.map { n -> at(first % cols + n * dx, first / cols + n * dy) }.takeWhile { it != null }.filterNotNull().toList() }
            .filter { it.size >= 4 }
    }
}
