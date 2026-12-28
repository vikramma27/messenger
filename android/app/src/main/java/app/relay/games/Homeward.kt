package app.relay.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.core.Room as Table
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Dye
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Tap
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.Whole
import app.relay.ui.haptics
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put

// Homeward is the Ludo everybody knows: a cross of 15 by 15 squares, a yard in each corner, three-wide arms,
// a coloured column from each arm to the middle and four triangles that meet there. The squares stay where
// everybody expects them; what is our own is the material (dyed patches, running stitches) and the movement.
// Lengths are in squares; the board is turned so that the reader's own yard is at the bottom left.

/** A point on the board in squares, turned [q] quarters clockwise round the middle. */
private fun turn(x: Float, y: Float, q: Int): Offset {
    var a = x; var b = y
    repeat(q and 3) { val n = 15f - b; b = a; a = n }
    return Offset(a, b)
}

/** The 52 squares of the round, clockwise; square 0 is the start of corner 0. */
private fun ringAt(i: Int, view: Int): Offset {
    val j = ((i % 52) + 52) % 52
    val q = j / 13; val k = j % 13
    return when {
        k <= 4 -> turn(1.5f + k, 6.5f, q + view)
        k <= 10 -> turn(6.5f, 10.5f - k, q + view)
        k == 11 -> turn(7.5f, 0.5f, q + view)
        else -> turn(8.5f, 0.5f, q + view)
    }
}

private val HOME_SPOTS = floatArrayOf(6.42f, 6.98f, 6.42f, 8.02f, 6.92f, 7.5f, 6.4f, 7.5f)

/** Where a piece of [corner] stands [p] steps from its start (-1 the yard, 51-55 its column, 56 home). */
private fun spotOf(corner: Int, token: Int, p: Int, view: Int): Offset = when {
    p < 0 -> turn(if (token % 2 == 0) 2f else 4f, if (token < 2) 2f else 4f, corner + view)
    p <= 50 -> ringAt(corner * 13 + p, view)
    p <= 55 -> turn(0.5f + (p - 50), 7.5f, corner + view)
    else -> turn(HOME_SPOTS[(token and 3) * 2], HOME_SPOTS[(token and 3) * 2 + 1], corner + view)
}

/** The way a piece of [corner] has gone, one point for every step. Each piece of a player has its own track beside the others, so that four seams on one way are four seams. */
private fun track(corner: Int, token: Int, until: Int, view: Int): List<Offset> {
    val way = (0..until).map { spotOf(corner, token, it, view) }
    val aside = ((token and 3) - 1.5f) * 0.15f
    return way.indices.map { i ->
        val a = way[(i - 1).coerceAtLeast(0)]; val b = way[(i + 1).coerceAtMost(way.lastIndex)]; val d = b - a; val long = d.getDistance()
        if (long < 0.01f) way[i] else way[i] + Offset(-d.y / long, d.x / long) * aside
    }
}

private fun placeWords(corner: Int, p: Int) = when {
    p < 0 -> "in the yard"
    p <= 50 -> "square ${(corner * 13 + p) % 52 + 1}"
    p <= 55 -> "home column ${p - 50}"
    else -> "home"
}

/** The dye of a seat: the same four colours as everywhere else in the games. */
@Composable
fun seatDye(seat: Int): Dye = Ui.c.dyes[intArrayOf(5, 1, 2, 7)[seat.coerceIn(0, 3)]]

// ---- what one answer of the service shows, and when

private const val TUMBLE = 480L

/** The timing of one act, worked out once from its events. */
private class Plan(t: Table) {
    var length = 0L
    var roller = -1; var dice = 0; var rollAt = -1L
    var chooseAt = -1L; var noMoveAt = -1L; var stitchAt = -1L; var tripleAt = -1L
    var mover = -1; var token = -1; var from = -1; var to = -1; var hopAt = -1L; var step = 0L; var landAt = -1L
    val victims = ArrayList<Pair<Int, Int>>(); var flyAt = -1L; var flyEnd = -1L
    var homeAt = -1L; var finishAt = -1L; var rank = 0; var finisher = -1
    var forfeitAt = -1L; var leaver = -1
    val beats = ArrayList<Beat>()

    init {
        var x = 0L
        val me = t.you
        for (e in t.events.orEmpty()) when (e.type) {
            "choose" -> { chooseAt = x; roller = e.seat; beats += Beat(x, R.raw.pluck, 1.5f, 0.6f); x += 260 }
            "roll" -> {
                rollAt = x; roller = e.seat; dice = e.d.int("dice")
                beats += Beat(x, R.raw.dice); beats += Beat(x + TUMBLE - 70, R.raw.bead, 1.5f, 0.35f, if (e.seat == me) Tap.PICK else null)
                x += TUMBLE
            }
            "tripleSix" -> { tripleAt = x; beats += Beat(x + 80, R.raw.pluck, 0.5f, 0.6f, if (e.seat == me) Tap.ERROR else null); x += 1400 }
            "noMove" -> { noMoveAt = x; beats += Beat(x + 120, R.raw.bead, 0.7f, 0.4f); x += 1400 } // the reason stays in words long enough to read
            "stitch" -> { stitchAt = x; beats += Beat(x + 240, R.raw.pluck, 2f, 0.45f); x += 340 }
            "move" -> {
                mover = e.seat; token = e.d.int("token"); from = e.d.int("from"); to = e.d.int("to")
                val n = if (from < 0) 1 else (to - from).coerceAtLeast(1)
                step = if (from < 0) 340L else (900L / n).coerceIn(70L, 150L) // long ways go quicker
                hopAt = x; landAt = x + n * step
                for (k in 1..n) beats += Beat(x + k * step, R.raw.bead, 1.05f + 0.03f * k, if (k == n) 0.55f else 0.28f)
                x = landAt
            }
            "capture" -> {
                victims += e.d.int("victim") to e.d.int("token")
                if (flyAt < 0) {
                    flyAt = x + 60; flyEnd = flyAt + 640
                    val felt = e.seat == me || e.d.int("victim") == me
                    beats += Beat(x, R.raw.bead, 0.6f, 0.9f, if (felt) Tap.THRESHOLD else null); beats += Beat(flyEnd, R.raw.bead, 0.8f, 0.5f)
                    x = flyEnd
                }
            }
            "home" -> { homeAt = x; beats += Beat(x, R.raw.pluck, 1.5f, 0.8f, if (e.seat == me) Tap.LOCK else null); x += 440 }
            "finish" -> {
                finishAt = x; rank = e.d.int("rank"); finisher = e.seat
                if (rank == 1) { beats += Beat(x, if (e.seat == me) R.raw.won else R.raw.ended, tap = if (e.seat == me) Tap.LOCK else null); x += 1400 }
                else { beats += Beat(x, R.raw.pluck, 1.5f, 0.8f); x += 520 }
            }
            "forfeit" -> { forfeitAt = x; leaver = e.seat; x += 360 }
        }
        length = x
    }
}

fun homewardScript(t: Table): Script = Plan(t).let { Script(it.length, it.beats) }

/** One piece as it is drawn: in squares, already spread out when it shares its square. */
private class Piece(val seat: Int, val token: Int, val at: Offset, val size: Float)

/** Pieces on one square share it: two side by side, three or four in a little square. */
private fun spread(list: List<Triple<Int, Int, Offset>>): List<Piece> =
    list.groupBy { (it.third.x * 4).toInt() to (it.third.y * 4).toInt() }.values.flatMap { here ->
        val sorted = here.sortedWith(compareBy({ it.first }, { it.second }))
        when (sorted.size) {
            1 -> listOf(Piece(sorted[0].first, sorted[0].second, sorted[0].third, 1f))
            2 -> sorted.mapIndexed { i, x -> Piece(x.first, x.second, x.third + Offset(if (i == 0) -0.2f else 0.2f, if (i == 0) -0.2f else 0.2f), 0.72f) }
            else -> sorted.take(4).mapIndexed { i, x -> Piece(x.first, x.second, x.third + Offset(if (i % 2 == 0) -0.23f else 0.23f, if (i < 2) -0.23f else 0.23f), 0.6f) }
        }
    }

/** The outline of each player's piece, made once and drawn at any place and size. */
private class Shapes {
    val unit = (0..3).map { s ->
        Path().apply {
            when (s) {
                2 -> { moveTo(0f, -1.15f); lineTo(1.1f, 0.8f); lineTo(-1.1f, 0.8f); close() }
                3 -> { moveTo(0f, -1.2f); lineTo(1.2f, 0f); lineTo(0f, 1.2f); lineTo(-1.2f, 0f); close() }
                else -> {}
            }
        }
    }
    val hop = Path()
    val seam = Path()
}

private fun DrawScope.shape(sh: Shapes, seat: Int, at: Offset, r: Float, color: Color, style: Stroke? = null) {
    when (seat) {
        0 -> if (style == null) drawCircle(color, r, at) else drawCircle(color, r, at, style = style)
        1 -> if (style == null) drawRoundRect(color, Offset(at.x - r * 0.88f, at.y - r * 0.88f), Size(r * 1.76f, r * 1.76f), CornerRadius(r * 0.22f))
            else drawRoundRect(color, Offset(at.x - r * 0.88f, at.y - r * 0.88f), Size(r * 1.76f, r * 1.76f), CornerRadius(r * 0.22f), style = style)
        else -> translate(at.x, at.y) { scale(r, r, Offset.Zero) { if (style == null) drawPath(sh.unit[seat and 3], color) else drawPath(sh.unit[seat and 3], color, style = Stroke(style.width / r, join = StrokeJoin.Round)) } }
    }
}

/** A piece seen from above: its shadow on the cloth, a pale rim, the dye, and a ring of light on top. */
private fun DrawScope.pawn(sh: Shapes, seat: Int, at: Offset, r: Float, dye: Color, rim: Color, lift: Float = 0f, sx: Float = 1f, sy: Float = 1f, spin: Float = 0f) {
    val s = seat and 3
    val drop = r * 0.16f + lift * 0.35f
    shape(sh, s, at + Offset(drop * 0.4f, drop), r * (1.02f + lift / (r * 12f)), Color.Black.copy(alpha = (0.24f - lift / (r * 30f)).coerceIn(0.06f, 0.24f)))
    val top = Offset(at.x, at.y - lift)
    rotate(spin, top) {
        scale(sx, sy, Offset(top.x, top.y + r)) {
            shape(sh, s, top, r * 1.2f, rim)
            shape(sh, s, top, r, dye)
            shape(sh, s, top + Offset(0f, -r * 0.1f), r * 0.56f, Color.White.copy(alpha = 0.16f))
            drawCircle(Color.White.copy(alpha = 0.28f), r * 0.17f, top + Offset(-r * 0.3f, -r * 0.36f))
        }
    }
}

@Composable
fun Homeward(t: Table, names: List<String>, busy: Boolean, send: (JsonObject) -> Unit, header: @Composable () -> Unit, hints: Boolean = false) {
    val game = t.game ?: return
    val reel = reelFor(t)
    val act = reel.act
    val shownGame = act.game ?: game
    val players = game.objs("players")
    val me = t.you
    val turn = game.int("turn")
    val still = Ui.still
    val tap = haptics()
    val c = Ui.c

    val live = reel.current && !reel.playing // the board shows the newest table and stands still
    val legal = if (live) game.objs("legal") else emptyList()
    val moves = legal.filter { it.str("type") == "move" }
    val allLegal = game.objs("legal")
    val choices = allLegal.filter { it.str("type") == "choose" }.map { it.int("dice") }
    val events = t.events.orEmpty()

    fun corner(seat: Int) = players.getOrNull(seat)?.int("corner") ?: 0
    fun steps(seat: Int, token: Int) = players.getOrNull(seat)?.ints("tokens")?.getOrNull(token) ?: -1
    val view = (3 - corner(me.coerceAtLeast(0))).mod(4) // the reader's yard at the bottom left

    // Everything that does not change while a piece moves: worked out once per act.
    val plan = remember(act.id, act.rev) { Plan(act) }
    val shownPlayers = shownGame.objs("players")
    val cornerSeat = remember(players) { IntArray(4) { k -> players.indexOfFirst { it.int("corner") == k } } }
    val dyes = (0..3).map { seatDye(it) }
    val finalSpots = shownPlayers.filter { !it.flag("out") }.flatMap { p ->
        val s = p.int("seat"); val k = p.int("corner")
        p.ints("tokens").mapIndexed { i, step -> Triple(s, i, spotOf(k, i, step, view)) }
    }
    val final = remember(act.id, act.rev, view) { spread(finalSpots) }
    val caught = plan.victims.toSet()
    val after = remember(final, plan) { final.filter { (it.seat to it.token) !in caught } }
    val before = remember(act.id, act.rev, view) {
        if (plan.mover < 0) final else {
            val ring = (corner(plan.mover) * 13 + plan.to) % 52
            spread(finalSpots.filter { !(it.first == plan.mover && it.second == plan.token) }.map { x ->
                if ((x.first to x.second) in caught) Triple(x.first, x.second, spotOf(corner(x.first), x.second, (ring - corner(x.first) * 13).mod(52), view)) else x
            })
        }
    }
    // The way the moving piece hops, square by square, ending where it will stand.
    val hop = remember(act.id, act.rev, view) {
        if (plan.mover < 0) emptyList() else {
            val k = corner(plan.mover)
            val end = final.firstOrNull { it.seat == plan.mover && it.token == plan.token }?.at ?: spotOf(k, plan.token, plan.to, view)
            val way = if (plan.from < 0) listOf(-1, 0) else (plan.from..plan.to).toList()
            way.mapIndexed { i, p -> if (i == way.lastIndex) end else spotOf(k, plan.token, p, view) }
        }
    }
    val flights = remember(act.id, act.rev, view) {
        plan.victims.map { v -> (before.firstOrNull { it.seat == v.first && it.token == v.second }?.at ?: Offset(7.5f, 7.5f)) to (final.firstOrNull { it.seat == v.first && it.token == v.second }?.at ?: spotOf(corner(v.first), v.second, -1, view)) }
    }

    // Choosing a piece: the first one that can move; one tap moves it when it is the only one.
    var pick by remember(t.rev) { mutableIntStateOf(moves.firstOrNull()?.int("token") ?: -1) }
    if (moves.none { it.int("token") == pick } && moves.isNotEmpty()) pick = moves.first().int("token")
    // The opening: a fresh table tilts up into view and the pieces are set down in their yards one after the other.
    val fresh = !LocalCameBack.current && events.isEmpty() && players.all { p -> p.ints("tokens").all { it < 0 } }
    val opening = remember(t.id) { Animatable(if (fresh && !still) 0f else 1f) }
    LaunchedEffect(opening) { if (opening.value < 1f) kotlinx.coroutines.delay((t.starts - app.relay.core.mono() - 600).coerceIn(0L, 10_000L)); if (opening.value < 1f) opening.animateTo(1f, tween(1500, easing = LinearEasing)) }
    val breathe = remember(t.rev) { Animatable(0f) }
    val trace = remember(t.rev) { Animatable(1f) }
    LaunchedEffect(t.rev, live) { if (live && moves.isNotEmpty() && !still) breathe.animateTo(1f, tween(760)) else breathe.snapTo(1f) }
    LaunchedEffect(pick, live) { if (live && moves.isNotEmpty() && !still) { trace.snapTo(0f); trace.animateTo(1f, tween(300)) } else trace.snapTo(1f) }

    // What the drawing needs about your choices, worked out here and not in every frame.
    class Choice(val token: Int, val target: Offset, val danger: Boolean, val own: Piece?)
    val marks = remember(t.rev, live, view, hints, final) {
        moves.map { m -> val i = m.int("token"); Choice(i, spotOf(corner(me), i, m.int("to"), view), hints && m.ints("danger").isNotEmpty(), final.firstOrNull { it.seat == me && it.token == i }) }
    }
    val way = remember(t.rev, live, pick, view) {
        moves.firstOrNull { it.int("token") == pick }?.let { m -> val from = steps(me, pick); (if (from < 0) listOf(-1, 0) else (from..m.int("to")).toList()).map { spotOf(corner(me), pick, it, view) } }.orEmpty()
    }
    val moverEnd = remember(final, plan) { final.firstOrNull { it.seat == plan.mover && it.token == plan.token } }

    // Whose turn: their yard is lit. It moves on when the act that passed the turn has been played.
    val shownTurn = if (reel.playing) (act.events?.firstOrNull()?.seat ?: shownGame.int("turn")) else shownGame.int("turn")
    val glow = remember { List(4) { Animatable(0f) } }
    LaunchedEffect(shownTurn, view) {
        for (k in 0..3) { val on = if (cornerSeat[k] >= 0 && cornerSeat[k] == shownTurn) 1f else 0f; if (still) glow[k].snapTo(on) else launch { glow[k].animateTo(on, tween(320)) } }
    }

    fun move(token: Int) { if (!busy) { tap.play(Tap.PICK); send(action("move") { put("token", token) }) } }
    val sh = remember { Shapes() }

    val twist = game.flag("twist") && me in players.indices
    val rollOk = allLegal.any { it.str("type") == "roll" }
    // What happened, in words: the newest event of the act on screen, kept for reading.
    val said = events.mapNotNull { e ->
        val who = nameAt(names, e.seat)
        when (e.type) {
            "choose" -> "$who chose the ${e.d.int("dice")} for three stitches."
            "noMove" -> if (e.d.int("dice") != 6 && players.getOrNull(e.seat)?.ints("tokens")?.all { it < 0 } == true) "${if (e.seat == me) "No six for you" else "No six for ${within(who)}"}, so no piece can leave the yard." else "$who rolled ${e.d.int("dice")}. No piece can move that far."
            "tripleSix" -> "Three sixes in a row for ${within(who)}. The turn passes."
            "capture" -> "$who sent ${whose(nameAt(names, e.d.int("victim")))} piece back to the yard."
            "home" -> "$who brought a piece home."
            "finish" -> if (e.d.int("rank") == 1) "$who brought all four home and won." else "$who finished."
            "forfeit" -> "$who left the game."
            "stitch" -> if (e.seat == me) "You earned a stitch: ${e.d.int("count")} of 3." else null
            "roll" -> "$who rolled ${e.d.int("dice")}."
            else -> null
        }
    }.lastOrNull().orEmpty()
    // My move waits: what waits for the chosen piece on its new square, in the status line (the turn card stays short).
    val ludoTap = rememberUpdatedState<PointerInputScope.(Offset) -> Unit>(tap@{ tapped ->
                            if (reel.playing || !reel.current) { reel.skip(); return@tap }
                            val u = size.width / 15f
                            // A finger is wider than a square on a small phone: the nearest choice within 24 dp counts.
                            var best = -1; var target = false; var far = Float.MAX_VALUE
                            for (m in marks) {
                                m.own?.let { val d = (it.at * u - tapped).getDistance(); if (d < far) { far = d; best = m.token; target = false } }
                                val d = (m.target * u - tapped).getDistance(); if (d < far) { far = d; best = m.token; target = true }
                            }
                            if (best < 0 || far > maxOf(24.dp.toPx(), 0.75f * u)) return@tap
                            if (target || best == pick || marks.size == 1) move(best) else { pick = best; tap.play(Tap.PICK) }
    })
    val outlookNow = moves.firstOrNull { hints && it.int("token") == pick && "danger" in it }?.let { outlook(it, names) }
    val toss = remember { Throw() }
    val over = game.str("phase") == "over"
    val arriving by remember(plan, reel) { derivedStateOf { plan.homeAt >= 0 && reel.ms < plan.homeAt } } // counted when it is seen to come home
    // A low phone with the largest letters: the board gets every line that is not needed. What has just happened is then said on the card of the die.
    val tight = LocalDensity.current.fontScale >= 1.5f && LocalCallRoom.current == null && LocalConfiguration.current.let { it.screenHeightDp < 700 && it.screenHeightDp > it.screenWidthDp }
    val timed = LocalTurnSeconds.current > 0 || LocalTurnClock.current.let { it != null && it.total > 0 }
    GameStage(
        kind = "ludo",
        tight = tight,
        stacked = true, // beside a column of keys the board had half of an upright tablet, and much empty room around it
        light = if (shownTurn in players.indices) dyes[shownTurn and 3].solid else c.text2,
        opening = if (fresh) t.id else null,
        cast = players.map { it.int("seat") to nameAt(names, it.int("seat")) },
        ending = if (over && t.status == "done") finishOf("ludo", game.obj("result"), names, me, "All four home.") else null,
        ready = !reel.playing,
        givesWay = true,
        header = header,
        // The slim controls are the keys and a card of two lines: as high as those need, which is less than large letters would take all around.
        controlsHeight = if (twist) 216.dp else 160.dp, slimHeight = if (tight) 117.dp / LocalDensity.current.fontScale.coerceIn(1f, 1.5f) else minOf(slimControls("ludo"), (52.dp + 6.dp + maxOf(56.dp, lineHigh(Type.titleSmall) + lineHigh(Type.bodySmall) + 8.dp)) / LocalDensity.current.fontScale.coerceIn(1f, 1.5f)), seats = {
        SeatRow(players.map { p ->
            val seat = p.int("seat")
            val rank = p.int("rank", 0)
            val note = listOf(if (rank > 0) "Finished $rank" else "${p.int("home", 0)} home", t.presence(seat).ifEmpty { if (p.flag("out")) "Left" else "" })
            val home = p.int("home", 0) - if (arriving && plan.mover == seat) 1 else 0
            SeatChip(seat, nameAt(names, seat), note.filter { it.isNotEmpty() }.joinToString(" · "), seat == turn, Points(home.coerceAtLeast(0), 4, Stuff.TOKEN, note[0], near = home == 3 && !p.flag("out")))
        }, t.seats.orEmpty().map { it.account }, reel)
    }, status = if (tight) { if (timed) { { StatusLine("", Modifier.height(30.dp)) } } else null } else { { StatusLine(if (live && moves.isNotEmpty()) outlookNow ?: said else said, color = if (live && outlookNow != null && moves.firstOrNull { it.int("token") == pick }?.ints("danger")?.isNotEmpty() == true) c.warn else c.text2) } }, board = {
        val spoken = "Game board, your yard at the bottom left. " + finalSpots.joinToString(". ") { (s, i, _) -> "${whose(nameAt(names, s))} ${shapeNames[s]} piece ${i + 1}, ${placeWords(corner(s), steps(s, i))}" }
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                // A capture is felt: the board gives a little.
                val ms = reel.ms
                val j = if (ms == REST || plan.flyAt < 0) 0f else span(ms, plan.landAt, plan.landAt + 220).let { if (it <= 0f || it >= 1f) 0f else sin(it * PI.toFloat() * 3) * (1 - it) }
                translationX = j * 3.dp.toPx(); translationY = -abs(j) * 2.dp.toPx()
                // The camera: the opening tilts the board up from the table; a capture leans in; a win draws back and settles.
                val o = out3(span((opening.value * 1500).toLong(), 0, 700))
                val lean = if (ms == REST || plan.flyAt < 0) 0f else sin(PI.toFloat() * span(ms, plan.landAt, plan.flyEnd)) * 0.035f
                val won = if (ms == REST || plan.finishAt < 0 || plan.rank != 1) 0f else sin(PI.toFloat() * span(ms, plan.finishAt, plan.finishAt + 1300)) * 0.04f
                cameraDistance = 18f * density
                rotationX = (1f - o) * 28f
                scaleX = 0.9f + 0.1f * o + lean - won; scaleY = scaleX
                alpha = 0.2f + 0.8f * o
            },
        ) {
            // The cloth and its squares: drawn again only when the table changes.
            Spacer(Modifier.fillMaxSize().drawWithCache {
                val u = size.width / 15f
                val board = boardPaths(u, view)
                onDrawBehind { drawBoard(board, u, view, cornerSeat, dyes, c.surface, c.surface2, c.surface3, c.line, c.lineStrong, c.text2, c.ink, c.dark) }
            })
            Spacer(
                Modifier.fillMaxSize()
                    .semantics {
                        contentDescription = spoken
                        customActions = if (busy) emptyList() else moves.map { m ->
                            val i = m.int("token")
                            CustomAccessibilityAction("Move your ${shapeNames[me.coerceIn(0, 5)]} piece ${i + 1} from ${placeWords(corner(me), steps(me, i))} to ${placeWords(corner(me), m.int("to"))}") { move(i); true }
                        }
                    }
                    // Keyed on nothing: a room update never drops a tap on its way; each tap reads the newest table.
                    .pointerInput(Unit) { detectTapGestures { ludoTap.value(this, it) } }
                    .drawWithCache {
                        val u = size.width / 15f
                        val r = 0.36f * u
                        val ringThin = Stroke(1.6f.dp.toPx()); val ringBold = Stroke(2.4f.dp.toPx()); val ringLit = Stroke(2.5f.dp.toPx()); val ringWide = Stroke(3.dp.toPx()); val ringFlash = Stroke(4.dp.toPx())
                        val dashed = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.16f * u, 0.1f * u)))
                        val trail = Stroke(0.09f * u, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.18f * u, 0.16f * u)))
                        val under = Stroke(0.3f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        val stitch = Stroke(0.14f * u, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.22f * u, 0.14f * u)))
                        val yardSize = Size(6 * u - 3.dp.toPx(), 6 * u - 3.dp.toPx())
                        val yardRound = CornerRadius(0.5f * u)
                        val trailPath = Path().apply {
                            if (plan.mover >= 0 && plan.mover != me && hop.size >= 2) hop.forEachIndexed { i, o -> if (i == 0) moveTo(o.x * u, o.y * u) else lineTo(o.x * u, o.y * u) }
                        }
                        fun yardAt(k: Int): Offset { val a = turn(0f, 0f, k + view); val b = turn(6f, 6f, k + view); return Offset(minOf(a.x, b.x) * u, minOf(a.y, b.y) * u) }
                        val yards = Array(4) { yardAt(it) }
                        // The way gone so far is sewn: a seam from the start to every piece of the player whose turn it is.
                        val sewn = Stroke(0.075f * u, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.2f * u, 0.15f * u)))
                        val sewnOn = Stroke(0.15f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        fun gone(seat: Int, token: Int) = shownPlayers.getOrNull(seat)?.takeIf { !it.flag("out") }?.ints("tokens")?.getOrNull(token) ?: -1
                        val tracks = List(4) { k -> val seat = cornerSeat[k]; List(4) { i -> val p = if (seat < 0) -1 else gone(seat, i); if (p < 0) emptyList() else track(k, i, p, view) } }
                        // Whoever is sent back had come this far.
                        val lost = plan.victims.map { v -> val k = corner(v.first); track(k, v.second, (corner(plan.mover) * 13 + plan.to - k * 13).mod(52), view) }
                        fun DrawScope.seam(points: List<Offset>, upTo: Float, dye: Color, alpha: Float) {
                            if (points.size < 2 || upTo <= 0.5f || alpha <= 0.01f) return
                            val p = sh.seam; p.reset()
                            // It begins at the edge of the start, whose arrow stays readable.
                            fun at(s: Float): Offset { val i = s.toInt().coerceIn(0, points.lastIndex); val a = points[i]; return (a + (points[(i + 1).coerceAtMost(points.lastIndex)] - a) * (s - i).coerceIn(0f, 1f)) * u }
                            at(0.5f).let { p.moveTo(it.x, it.y) }
                            var i = 1; while (i < upTo && i <= points.lastIndex) { p.lineTo(points[i].x * u, points[i].y * u); i++ }
                            at(upTo).let { p.lineTo(it.x, it.y) }
                            drawPath(p, c.surface.copy(alpha = 0.6f * alpha), style = sewnOn); drawPath(p, dye.copy(alpha = alpha), style = sewn)
                        }
                        onDrawBehind {
                            val ms = reel.ms
                            val resting = ms == REST
                            fun px(o: Offset) = Offset(o.x * u, o.y * u)

                            // Whose turn: a frame of light round their yard.
                            for (k in 0..3) {
                                val g = glow[k].value
                                if (g > 0.01f) drawRoundRect(c.ink.copy(alpha = g), yards[k] + Offset(1.5f.dp.toPx(), 1.5f.dp.toPx()), yardSize, yardRound, style = ringLit)
                            }
                            // Three sixes: the yard of the one who rolled them flashes twice.
                            if (!resting && plan.tripleAt >= 0 && plan.roller >= 0) {
                                val x = span(ms, plan.tripleAt, plan.tripleAt + 520)
                                if (x > 0.001f && x < 0.999f) drawRoundRect(c.danger.copy(alpha = abs(sin(x * PI.toFloat() * 2))), yards[corner(plan.roller)], Size(6 * u, 6 * u), yardRound, style = ringFlash)
                            }
                            // Ahead or behind, in one look: how far each piece has come. The seam of the moving one grows with every hop.
                            for (k in 0..3) {
                                val lit = glow[k].value; val seat = cornerSeat[k]
                                if (lit <= 0.01f || seat < 0) continue
                                for (i in 0..3) {
                                    val moved = !resting && seat == plan.mover && i == plan.token
                                    val s = if (moved && ms < plan.landAt) maxOf(plan.from, 0) + (if (plan.from < 0) 0f else ((ms - plan.hopAt).coerceAtLeast(0L)).toFloat() / plan.step) else tracks[k][i].lastIndex.toFloat()
                                    // A piece that is home has its thread taken in.
                                    val there = if (gone(seat, i) < 56) 1f else if (moved) 1f - (if (plan.homeAt < 0) 1f else span(ms, plan.homeAt, plan.homeAt + 400)) else 0f
                                    seam(tracks[k][i], s, dyes[seat and 3].solid, 0.9f * lit * there)
                                }
                            }
                            // Sent back: the seam is pulled out along the whole way while the piece flies.
                            if (!resting && plan.flyAt >= 0 && ms < plan.flyEnd) for (i in plan.victims.indices)
                                seam(lost[i], lost[i].lastIndex * (1f - inOut(span(ms, plan.flyAt, plan.flyEnd))), dyes[plan.victims[i].first and 3].solid, 0.9f * span(ms, plan.landAt - 160, plan.landAt))
                            // The last move of somebody else stays as a faint stitched trail, so that it can be read afterwards.
                            if (resting && plan.mover >= 0 && plan.mover != me) drawPath(trailPath, dyes[plan.mover and 3].solid.copy(alpha = 0.5f), style = trail)

                            // Your choice: the way of the chosen piece as a running stitch, drawn out from the piece.
                            if (live && way.size >= 2) {
                                val p = sh.hop; p.reset()
                                val n = (way.size - 1) * trace.value
                                for (i in way.indices) {
                                    if (i > n + 1) break
                                    val a = px(way[i])
                                    val q = if (i > n && i > 0) { val b = px(way[i - 1]); b + (a - b) * (n - (i - 1)) } else a
                                    if (i == 0) p.moveTo(q.x, q.y) else p.lineTo(q.x, q.y)
                                }
                                drawPath(p, c.surface, style = under)
                                drawPath(p, dyes[me.coerceIn(0, 3)].solid, style = stitch)
                            }
                            // Each possible landing square breathes once when the turn comes, then waits.
                            val b = breathe.value
                            val swell = if (b < 1f) sin(b * PI.toFloat()) else 0f
                            if (live) for (i in marks.indices) {
                                val m = marks[i]
                                val at = px(m.target)
                                val ring = if (m.danger) c.warn else c.ink
                                if (m.token == pick) { drawCircle(c.surface.copy(alpha = 0.85f), 0.42f * u + swell * 0.16f * u, at); drawCircle(ring, 0.42f * u + swell * 0.16f * u, at, style = dashed) }
                                else drawCircle(ring.copy(alpha = 0.75f), 0.2f * u + swell * 0.1f * u, at, style = ringThin)
                            }

                            // The pieces: before the moving one lands, as they stood; after, as they stand.
                            val landed = resting || plan.mover < 0 || ms >= plan.landAt
                            val flying = !resting && plan.flyAt >= 0 && ms < plan.flyEnd
                            val list = if (!landed) before else if (flying) after else final
                            val leaving = !resting && plan.forfeitAt >= 0
                            val squashing = !resting && plan.mover >= 0 && ms >= plan.landAt && ms < plan.landAt + 140
                            for (i in list.indices) {
                                val x = list[i]
                                if (squashing && x === moverEnd) continue
                                var fade = if (leaving && x.seat == plan.leaver) 1f - span(ms, plan.forfeitAt, plan.forfeitAt + 340) else 1f
                                val op = opening.value
                                val set = if (op >= 1f) 1f else ((op * 1500 - 600 - i * 45) / 360f).coerceIn(0f, 1f)
                                if (set <= 0f) continue
                                fade *= set.coerceAtMost(1f)
                                pawn(sh, x.seat, px(x.at), r * x.size, dyes[x.seat and 3].solid.copy(alpha = fade), c.surface.copy(alpha = fade), (1f - settle(set)) * u * 2.4f)
                            }
                            // A ring round each piece of yours that can move.
                            if (live) for (i in marks.indices) {
                                val m = marks[i]; val x = m.own ?: continue
                                drawCircle(if (m.token == pick) c.ink else c.ink.copy(alpha = 0.55f), r * x.size * 1.32f + 0.08f * u + swell * 0.1f * u, px(x.at), style = if (m.token == pick) ringBold else ringThin)
                            }
                            if (resting) return@onDrawBehind

                            // The moving piece hops square by square: a small arc, a stretch on the way up, a squash when it lands.
                            if (plan.mover >= 0 && hop.size >= 2 && ms < plan.landAt) {
                                val t0 = (ms - plan.hopAt).coerceAtLeast(0L)
                                val k = (t0 / plan.step).toInt().coerceIn(0, hop.size - 2)
                                val f = ((t0 - k * plan.step).toFloat() / plan.step).coerceIn(0f, 1f)
                                val a = px(hop[k]); val e = if (plan.from < 0) inOut(f) else f
                                val at = a + (px(hop[k + 1]) - a) * e
                                val height = sin(PI.toFloat() * f) * u * (if (plan.from < 0) 1.1f else 0.42f)
                                val squash = if (f < 0.2f && k > 0) (1f - f / 0.2f) * 0.2f else 0f
                                val stretch = if (f > 0.2f && f < 0.6f) 0.08f else 0f
                                pawn(sh, plan.mover, at, r, dyes[plan.mover and 3].solid, c.surface, height, 1f + squash - stretch * 0.5f, 1f - squash + stretch)
                            } else if (squashing && moverEnd != null) {
                                val q = (1 - span(ms, plan.landAt, plan.landAt + 140)) * 0.2f
                                pawn(sh, moverEnd.seat, px(moverEnd.at), r * moverEnd.size, dyes[moverEnd.seat and 3].solid, c.surface, 0f, 1f + q, 1f - q)
                            }
                            // Out of the yard: a ring opens on the start square.
                            if (plan.from < 0 && plan.mover >= 0 && hop.isNotEmpty() && ms >= plan.landAt) {
                                val f = span(ms, plan.landAt, plan.landAt + 420)
                                if (f < 1f) drawCircle(dyes[plan.mover and 3].solid.copy(alpha = 1f - f), u * (0.45f + 0.6f * out3(f)), px(hop[hop.size - 1]), style = ringWide)
                            }
                            // A capture: a ripple where it happened, and the caught piece flies back over the board to its yard, turning.
                            if (flying) for (i in plan.victims.indices) {
                                val v = plan.victims[i]
                                val fl = flights.getOrNull(i) ?: continue
                                val a = px(fl.first); val bb = px(fl.second)
                                val rip = span(ms, plan.landAt, plan.landAt + 460)
                                if (rip < 1f) drawCircle(dyes[v.first and 3].solid.copy(alpha = 0.8f * (1 - rip)), u * (0.4f + 1.1f * out3(rip)), a, style = ringWide)
                                val f = span(ms, plan.flyAt, plan.flyEnd)
                                val e = inOut(f)
                                pawn(sh, v.first, a + (bb - a) * e, r * (1f + 0.55f * sin(PI.toFloat() * f)), dyes[v.first and 3].solid, c.surface, sin(PI.toFloat() * f) * u * 3.2f, spin = 360f * e)
                            }
                            // Home: stitches spring out of the triangle.
                            val homeAt = if (plan.homeAt >= 0) plan.homeAt else if (plan.finishAt >= 0 && plan.rank > 1) plan.finishAt else -1L
                            if (homeAt >= 0 && plan.mover >= 0) {
                                val f = span(ms, homeAt, homeAt + 440)
                                if (f > 0.001f && f < 0.999f) {
                                    val o = px(turn(6.75f, 7.5f, corner(plan.mover) + view))
                                    for (k in 0 until 8) {
                                        val ang = k * PI.toFloat() / 4
                                        val d = Offset(kotlin.math.cos(ang), sin(ang))
                                        drawLine(dyes[plan.mover and 3].solid.copy(alpha = 1 - f), o + d * (u * (0.3f + 0.9f * f)), o + d * (u * (0.55f + 1.25f * f)), 2.dp.toPx(), StrokeCap.Round)
                                    }
                                }
                            }
                            // Winning: the board joins in. A wave of the winner's dye runs out from the middle over every square.
                            if (plan.finishAt >= 0 && plan.rank == 1 && plan.finisher >= 0) {
                                val w = (ms - plan.finishAt).coerceAtLeast(0L).toFloat()
                                val dye = dyes[plan.finisher and 3].solid
                                for (i in 0 until 52) {
                                    val o = ringAt(i, view)
                                    val x = (w - hypot(o.x - 7.5f, o.y - 7.5f) * 70f) / 420f
                                    if (x <= 0f || x >= 1f) continue
                                    drawRoundRect(dye.copy(alpha = 0.55f * sin(x * PI.toFloat())), Offset((o.x - 0.47f) * u, (o.y - 0.47f) * u), Size(0.94f * u, 0.94f * u), CornerRadius(0.14f * u))
                                }
                                val f = span(ms, plan.finishAt, plan.finishAt + 1400)
                                if (f < 1f) drawCircle(dye.copy(alpha = 0.7f * (1 - f)), u * (1f + 6.5f * out3(f)), Offset(7.5f * u, 7.5f * u), style = ringWide)
                            }
                        }
                    },
            )
        }
    }, controls = { slim ->
        Column(Modifier.fillMaxSize(), Arrangement.spacedBy(6.dp)) {
            val patience: @Composable (Boolean) -> Unit = { alone -> Stitches(players[me].int("stitches", 0), choices, busy, reel, plan, act.events.orEmpty().any { it.seat == me }, alone) { n -> reel.skip(); send(action("choose") { put("dice", n) }) } }
            val tail: (@Composable () -> Unit)? = if (slim && twist) { { patience(true) } } else null
            // Slim: the die, its words and the stitches share one card, and the card gives way while a number can be chosen.
            Box(Modifier.fillMaxWidth().weight(1f)) { if (slim && twist && choices.isNotEmpty()) patience(false) else TurnCard(t, act, plan, reel, names, moves, choices, hints, pick, busy, toss, send, slim, tail, if (tight) (if (live && moves.isNotEmpty()) outlookNow.orEmpty() else said) else null) }
            if (twist && !slim) Box(Modifier.fillMaxWidth().height(50.dp)) { patience(false) }
            // Always the same row: Roll rests while it is not mine; with moves, it gives way to the two move buttons.
            Row(Modifier.fillMaxWidth().height(52.dp), Arrangement.spacedBy(8.dp)) {
                if (moves.isNotEmpty()) {
                    if (moves.size > 1) Button("Other piece", Modifier.weight(1f), Btn.TONAL, small = LocalDensity.current.fontScale >= 1.3f, tight = true) {
                        val i = moves.indexOfFirst { it.int("token") == pick }
                        pick = moves[(i + 1) % moves.size].int("token")
                    }
                    Button("Move here", Modifier.weight(1f), enabled = !busy, tight = true) { move(pick) }
                } else {
                    val who = if (turn >= 0) turn else me.coerceAtLeast(0)
                    val shaking = turn >= 0 && turn != me && !reel.playing && signOf(turn, "shake")?.value == 1
                    ThrowPad(!busy && rollOk, (act.game ?: game).int("dice", 0), seatDye(who).solid, seatDye(who).onSolid,
                        if (turn < 0) "Game over" else if (turn == me) "Roll" else "Wait for your turn",
                        if (!busy && rollOk) "Hold, then let go" else if (shaking) "${nameAt(names, turn)} shakes the die" else "", toss, Modifier.weight(1f), shaking) { reel.skip(); send(action("roll")) }
                }
            }
        }
    })
}

/** The die and what it means: the roll of whoever rolled, in their colour. */
@Composable
private fun TurnCard(t: Table, act: Table, plan: Plan, reel: Reel, names: List<String>, moves: List<JsonObject>, choices: List<Int>, hints: Boolean, pick: Int, busy: Boolean, toss: Throw, send: (JsonObject) -> Unit, slim: Boolean = false, end: (@Composable () -> Unit)? = null, news: String? = null) {
    val c = Ui.c
    val game = t.game ?: return
    val me = t.you
    val turn = game.int("turn")
    val dice = (act.game ?: game).int("dice", 0)
    val rolling = game.objs("legal").any { it.str("type") == "roll" }
    var roller by remember(t.id) { mutableIntStateOf(plan.roller.takeIf { it >= 0 } ?: turn.coerceAtLeast(0)) }
    if (plan.roller >= 0 && plan.roller != roller) roller = plan.roller
    val body = seatDye(roller).solid
    val pip = seatDye(roller).onSolid
    val cube = remember { Cube() }
    Row(Modifier.fillMaxSize().clip(Shape.l).background(c.surface).border(1.dp, c.line, Shape.l).padding(horizontal = if (slim) 10.dp else 16.dp, vertical = if (slim) 2.dp else 8.dp), Arrangement.spacedBy(if (slim) 10.dp else 16.dp), Alignment.CenterVertically) {
        Canvas(
            Modifier.size(if (slim) 50.dp else 68.dp)
                .clearAndSetSemantics { contentDescription = if (dice in 1..6) "Die shows $dice" else "Die not rolled yet" }
                .then(if (rolling && !busy) Modifier.clickable(role = Role.Button, onClickLabel = "Roll") { reel.skip(); send(action("roll")) } else Modifier),
        ) {
            val ms = reel.ms
            val h = size.minDimension * 0.27f
            val at = Offset(size.width / 2, size.height * 0.47f)
            var spin = 0f; var lift = 0f; var wob = 0f; var grow = 1f
            if (ms != REST && plan.rollAt >= 0) {
                val x = span(ms, plan.rollAt, plan.rollAt + TUMBLE)
                spin = tumbleSpin(x, plan.dice, toss.power); lift = tumbleLift(x) * h * 1.4f
            }
            if (ms != REST && plan.chooseAt >= 0) grow = 1f + 0.3f * (1 - settle(span(ms, plan.chooseAt, plan.chooseAt + 260)))
            if (ms != REST && plan.noMoveAt >= 0) { val x = span(ms, plan.noMoveAt, plan.noMoveAt + 220); wob = sin(x * PI.toFloat() * 3) * 9f * (1 - x) }
            if (ms != REST && plan.tripleAt >= 0) { val x = span(ms, plan.tripleAt, plan.tripleAt + 520); wob = sin(x * PI.toFloat() * 4) * 12f * (1 - x) }
            if (dice !in 1..6) {
                drawRoundRect(c.surface2, Offset(at.x - h, at.y - h), Size(2 * h, 2 * h), CornerRadius(h * 0.4f))
                drawRoundRect(c.lineStrong, Offset(at.x - h, at.y - h), Size(2 * h, 2 * h), CornerRadius(h * 0.4f), style = Stroke(1.5f.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))))
            } else scale(grow, at) { drawDie(cube, dice, at, h, body, pip, spin, lift, wob) }
            // Three sixes: a stitch strikes the die through.
            if (ms != REST && plan.tripleAt >= 0) {
                val x = span(ms, plan.tripleAt + 200, plan.tripleAt + 520)
                if (x > 0f) drawLine(c.danger, Offset(at.x - h * 1.3f, at.y + h * 1.1f), Offset(at.x - h * 1.3f + h * 2.6f * x, at.y + h * 1.1f - h * 2.2f * x), 3.dp.toPx(), StrokeCap.Round)
            } else if (ms == REST && act.events.orEmpty().any { it.type == "tripleSix" }) drawLine(c.danger, Offset(at.x - h * 1.3f, at.y + h * 1.1f), Offset(at.x + h * 1.3f, at.y - h * 1.1f), 3.dp.toPx(), StrokeCap.Round)
        }
        // On the lowest card both lines are whole: there the largest letters give way.
        val here = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides if (news != null) androidx.compose.ui.unit.Density(here.density, minOf(here.fontScale, 1.2f)) else here, app.relay.ui.LocalLetters provides if (news != null) minOf(here.fontScale, 1.2f) else app.relay.ui.LocalLetters.current) { Column(Modifier.weight(1f)) {
            Whole(
                when {
                    moves.isNotEmpty() -> "You rolled $dice"
                    rolling -> "Your turn"
                    turn >= 0 -> turnWords(names, turn)
                    else -> "Game over"
                },
                if (slim) Type.titleSmall else Type.title,
            )
            val shape = shapeNames[me.coerceIn(0, 5)]
            // Never more than two short lines under the title, and smaller ones where they would not fit, so that the card holds them at any text size.
            val line: @Composable (String) -> Unit = { Whole(it, Type.bodySmall, color = c.text2, least = 0.5f, lines = 2) }
            if (!news.isNullOrEmpty()) Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { line(news) }
            else if (moves.isNotEmpty()) line(if (moves.size == 1) "Tap the ring to move $dice." else if (slim) "Tap one, then its ring." else "Tap a $shape, then its ring.")
            else if (rolling) line(if (choices.isNotEmpty()) "Throw, or choose your number." else if (slim) "Tap it or throw below." else "Throw the die below, or tap it.")
            else if (turn >= 0 && turn != me && dice in 1..6 && roller != me) line("${nameAt(names, roller)} rolled $dice.")
        } }
        end?.invoke()
    }
}

/** The cross, the yards, the columns and the middle. Drawn once per table and size. */
/** The parts of the board that are paths: made once per size. */
private class BoardPaths(val triangles: List<Path>, val stars: List<Path>, val stitch: PathEffect)

private fun boardPaths(u: Float, view: Int): BoardPaths {
    val triangles = (0..3).map { k ->
        val a = turn(6f, 6f, k + view); val b = turn(6f, 9f, k + view)
        Path().apply { moveTo(a.x * u, a.y * u); lineTo(b.x * u, b.y * u); lineTo(7.5f * u, 7.5f * u); close() }
    }
    val stars = (0..3).map { k ->
        val o = ringAt(k * 13 + 8, view); val r = 0.32f * u
        Path().apply {
            for (i in 0 until 10) {
                val a = -PI.toFloat() / 2 + i * PI.toFloat() / 5
                val rr = if (i % 2 == 0) r else r * 0.45f
                val x = o.x * u + rr * kotlin.math.cos(a); val y = o.y * u + rr * sin(a)
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
    }
    return BoardPaths(triangles, stars, PathEffect.dashPathEffect(floatArrayOf(0.22f * u, 0.14f * u)))
}

private fun DrawScope.drawBoard(board: BoardPaths, u: Float, view: Int, cornerSeat: IntArray, dyes: List<Dye>, surface: Color, surface2: Color, surface3: Color, line: Color, lineStrong: Color, text2: Color, ink: Color, dark: Boolean) {
    val w = 15 * u
    // The ground: a sheet of cloth with a soft shadow below.
    drawRoundRect(Color.Black.copy(alpha = if (dark) 0.35f else 0.08f), Offset(0.06f * u, 0.14f * u), Size(w - 0.12f * u, w - 0.1f * u), CornerRadius(0.7f * u))
    drawRoundRect(surface2, Offset.Zero, Size(w, w - 0.08f * u), CornerRadius(0.7f * u))
    fun box(o: Offset) = Offset((o.x - 0.5f) * u, (o.y - 0.5f) * u)
    // The square board everybody knows: all four homes in colour, also when only two play.
    // A seated corner wears its player's colour; an empty one takes a colour nobody wears, a little paler.
    val unused = (0..3).filter { c -> cornerSeat.none { it >= 0 && (it and 3) == c } }.toMutableList()
    val cornerDye = Array(4) { k -> cornerSeat[k].takeIf { it >= 0 }?.let { dyes[it and 3] } ?: dyes[unused.removeFirstOrNull() ?: k] }
    val empty = BooleanArray(4) { cornerSeat[it] < 0 }
    fun dyeOf(k: Int): Dye? = cornerDye[k]
    val gap = 0.05f * u
    val cell = Size(u - 2 * gap, u - 2 * gap)
    val round = CornerRadius(0.12f * u)

    // The yards: a dyed patch, a paper square inside, four places to rest, all edged with running stitches.
    for (k in 0..3) {
        val d = dyeOf(k)
        val a = turn(0f, 0f, k + view); val b = turn(6f, 6f, k + view)
        val o = Offset(minOf(a.x, b.x) * u, minOf(a.y, b.y) * u)
        val patch = d?.solid?.let { if (empty[k]) it.copy(alpha = 0.55f) else it } ?: surface3
        drawRoundRect(patch, o + Offset(gap, gap), Size(6 * u - 2 * gap, 6 * u - 2 * gap), CornerRadius(0.55f * u))
        // The weave of the patch: fine threads, lighter one way and darker the other.
        val step = 0.24f * u
        var x = o.x + step
        while (x < o.x + 6 * u - step) { drawLine(Color.White.copy(alpha = if (d == null) 0.12f else 0.07f), Offset(x, o.y + 0.3f * u), Offset(x, o.y + 5.7f * u), 0.06f * u); x += step }
        var y = o.y + step
        while (y < o.y + 6 * u - step) { drawLine(Color.Black.copy(alpha = 0.05f), Offset(o.x + 0.3f * u, y), Offset(o.x + 5.7f * u, y), 0.06f * u); y += step }
        val stitch = board.stitch
        drawRoundRect((d?.onSolid ?: lineStrong).copy(alpha = 0.55f), o + Offset(0.28f * u, 0.28f * u), Size(5.44f * u, 5.44f * u), CornerRadius(0.4f * u), style = Stroke(0.06f * u, pathEffect = stitch))
        drawRoundRect(surface, o + Offset(u, u), Size(4 * u, 4 * u), CornerRadius(0.6f * u))
        for (i in 0..3) {
            val s = turn(if (i % 2 == 0) 2f else 4f, if (i < 2) 2f else 4f, k + view)
            val at = Offset(s.x * u, s.y * u)
            drawCircle(d?.tint ?: surface2, 0.62f * u, at)
            drawCircle(d?.solid ?: lineStrong, 0.62f * u, at, style = Stroke(0.07f * u, pathEffect = stitch))
        }
    }
    // The arms: every square a patch of its own.
    for (i in 0 until 52) {
        val o = ringAt(i, view)
        val owner = if (i % 13 == 0) dyeOf(i / 13) else null
        drawRoundRect(owner?.solid ?: surface, box(o) + Offset(gap, gap), cell, round)
        if (owner == null && i % 13 != 0) drawRoundRect(line, box(o) + Offset(gap, gap), cell, round, style = Stroke(0.03f * u))
        if (i % 13 == 0) { // the start: an arrow in the way of travel, in a pale ring
            val next = ringAt(i + 1, view); val dir = (next - o) / ((next - o).getDistance().coerceAtLeast(0.01f))
            arrow(Offset(o.x * u, o.y * u), dir, 0.28f * u, owner?.onSolid ?: text2, 0.08f * u)
        }
        if (i % 13 == 8) board.stars[i / 13].let { drawPath(it, lineStrong.copy(alpha = 0.35f)); drawPath(it, text2, style = Stroke(0.04f * u, join = StrokeJoin.Round)) } // the safe squares
    }
    // The home columns, and an arrow from the round into each.
    for (k in 0..3) {
        val d = dyeOf(k)
        for (s in 1..5) {
            val o = turn(0.5f + s, 7.5f, k + view)
            drawRoundRect(d?.tint ?: surface, box(o) + Offset(gap, gap), cell, round)
            drawRoundRect(d?.solid ?: line, box(o) + Offset(gap, gap), cell, round, style = Stroke(0.06f * u))
        }
        val tip = turn(0.5f, 7.5f, k + view); val into = turn(1.5f, 7.5f, k + view)
        arrow(Offset(tip.x * u, tip.y * u), (into - tip), 0.26f * u, d?.solid ?: lineStrong, 0.07f * u)
    }
    // The middle: four triangles, each pointing into the home it belongs to, and a knot where they meet.
    for (k in 0..3) {
        val d = dyeOf(k)
        val p = board.triangles[k]
        drawPath(p, d?.solid ?: surface3)
        drawPath(p, surface, style = Stroke(0.08f * u, join = StrokeJoin.Round))
    }
    drawCircle(surface, 0.34f * u, Offset(7.5f * u, 7.5f * u))
    drawCircle(ink, 0.2f * u, Offset(7.5f * u, 7.5f * u))
}

private fun DrawScope.arrow(at: Offset, dir: Offset, s: Float, color: Color, w: Float) {
    val n = Offset(-dir.y, dir.x)
    val tip = at + dir * s; val back = at - dir * s
    drawLine(color, back, tip, w, StrokeCap.Round)
    drawLine(color, tip, tip - dir * (s * 0.7f) + n * (s * 0.6f), w, StrokeCap.Round)
    drawLine(color, tip, tip - dir * (s * 0.7f) - n * (s * 0.6f), w, StrokeCap.Round)
}

/** What waits for a piece on its new square. */
private fun outlook(m: JsonObject, names: List<String>): String {
    val caught = m.int("catches")
    val dice = m.ints("danger")
    val first = if (caught >= 0) "Catches ${within(nameAt(names, caught))}. " else ""
    return first + when (dice.size) {
        0 -> "Safe there for now."
        1 -> "A ${dice[0]} could catch it there."
        else -> "A ${dice.dropLast(1).joinToString(", ")} or ${dice.last()} could catch it."
    }
}

/** Patience: three stitches that fill up, and then the number of one's own choice. A new stitch is sewn before the eyes. */
@Composable
private fun Stitches(count: Int, choices: List<Int>, busy: Boolean, reel: Reel, plan: Plan, ownAct: Boolean, alone: Boolean = false, choose: (Int) -> Unit) {
    val c = Ui.c
    val solid = Ui.dye.solid
    // One row of fixed height: the three stitches, then the six numbers when they can be bought.
    Row(if (alone) Modifier else Modifier.fillMaxSize().clip(Shape.l).background(c.surface).border(1.dp, if (choices.isEmpty()) c.line else c.ink, Shape.l).padding(horizontal = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Row(Modifier.clearAndSetSemantics { contentDescription = "Patience: $count of 3 stitches" }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Canvas(if (alone) Modifier.size(60.dp, 28.dp) else Modifier.size(72.dp, 28.dp)) {
                val ms = reel.ms
                val w = size.width / 3; val y = size.height / 2
                // Sewing: the newest stitch is drawn in, one arm after the other. Choosing: all three are pulled out.
                val sew = if (ms != REST && ownAct && plan.stitchAt >= 0) span(ms, plan.stitchAt, plan.stitchAt + 320) else 1f
                val unpick = if (ms != REST && ownAct && plan.chooseAt >= 0) span(ms, plan.chooseAt, plan.chooseAt + 260) else 1f
                drawLine(c.line, Offset(0f, y), Offset(size.width, y), 1.5f.dp.toPx())
                for (i in 0 until 3) {
                    val x = w * (i + 0.5f); val r = 7.dp.toPx()
                    val on = i < count
                    val newest = on && i == count - 1 && sew < 1f
                    val gone = unpick < 1f && i < 3 && count == 0
                    val ink = if (on || gone) solid.copy(alpha = if (gone) 1f - unpick else 1f) else c.lineStrong
                    val wide = (if (on || gone) 3f else 1.5f).dp.toPx()
                    if (newest) {
                        drawLine(c.lineStrong, Offset(x - r, y - r), Offset(x + r, y + r), 1.5f.dp.toPx(), StrokeCap.Round)
                        drawLine(c.lineStrong, Offset(x + r, y - r), Offset(x - r, y + r), 1.5f.dp.toPx(), StrokeCap.Round)
                        val a = (sew * 2).coerceAtMost(1f); val b = (sew * 2 - 1).coerceAtLeast(0f)
                        drawLine(solid, Offset(x - r, y - r), Offset(x - r + 2 * r * a, y - r + 2 * r * a), wide, StrokeCap.Round)
                        if (b > 0f) drawLine(solid, Offset(x + r, y - r), Offset(x + r - 2 * r * b, y - r + 2 * r * b), wide, StrokeCap.Round)
                    } else {
                        val lift = if (gone) -unpick * 10.dp.toPx() else 0f
                        drawLine(ink, Offset(x - r, y - r + lift), Offset(x + r, y + r + lift), wide, StrokeCap.Round)
                        drawLine(ink, Offset(x + r, y - r + lift), Offset(x - r, y + r + lift), wide, StrokeCap.Round)
                    }
                }
            }
        }
        if (alone) Unit
        else if (choices.isEmpty()) Say(if (count < 3) "A roll that moves nothing earns a stitch. Three buy a number." else "Three stitches: next turn you choose your number.", Type.caption, Modifier.weight(1f), c.text2, lines = 2)
        else Row(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            (1..6).forEach { n ->
                val can = n in choices && !busy
                Box(Modifier.weight(1f).heightIn(min = 44.dp).clip(Shape.s).background(if (can) c.ink else c.surface2).clickable(can, "Take the $n", Role.Button) { choose(n) }.semantics { contentDescription = "Choose $n" }, Alignment.Center) {
                    Say("$n", Type.title, Modifier.clearAndSetSemantics { }, if (can) c.onInk else c.text2)
                }
            }
        }
    }
}
