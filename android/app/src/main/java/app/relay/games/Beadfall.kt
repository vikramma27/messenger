package app.relay.games

import kotlin.math.PI
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Box
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Knot
import app.relay.ui.Motion
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Tap
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.cloth
import app.relay.ui.cord
import app.relay.ui.haptics
import app.relay.ui.knot
import app.relay.ui.rememberPluck
import app.relay.ui.thread
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put
import kotlin.math.sqrt
import app.relay.core.Room as Table

// Beadfall: seven cords hang from a rail, and beads slide down them to the lowest free place.
// Four of one player in a line, across, up or slanting, are tied together by a thread.
// A bead that would let the other finish four is held back once ("Second look"); the pull takes one own bead off the bottom.

private val Gravity = CubicBezierEasing(0.5f, 0f, 1f, 0.6f)
private val Rebound = CubicBezierEasing(0f, 0.5f, 0.4f, 1f)

/** Where everything sits on the board; [p] is the distance between two cords. */
private class BeadGeo(size: Size, val cols: Int, val rows: Int) {
    val p = minOf(size.width / (cols + 0.5f), size.height / (rows * 0.92f + 2.35f))
    val q = p * 0.92f
    val r = q * 0.43f
    val left = (size.width - cols * p) / 2
    val top = (size.height - p * (rows * 0.92f + 2.35f)) / 2
    val rail = top + 0.42f * p
    val hover = rail + 0.95f * p
    val floor = top + p * (rows * 0.92f + 2.35f) - 0.5f * p
    fun x(col: Int) = left + (col + 0.5f) * p
    fun y(row: Int) = floor - 0.5f * q - row * q
    fun col(at: Float): Int = ((at - left) / p).toInt().takeIf { at >= left && it in 0 until cols } ?: -1
}

/** A bead of the player's shape: a soft shadow under it, a little light on it. */
private fun DrawScope.bead(seat: Int, at: Offset, r: Float, color: Color, alpha: Float = 1f) {
    seatShape(seat, at + Offset(r * 0.06f, r * 0.14f), r, Color.Black.copy(alpha = 0.2f * alpha))
    seatShape(seat, at, r, color.copy(alpha = alpha))
    seatShape(seat, at + Offset(-r * 0.24f, -r * 0.28f), r * 0.4f, Color.White.copy(alpha = 0.17f * alpha))
}

@Composable
fun Beadfall(t: Table, names: List<String>, busy: Boolean, send: (JsonObject) -> Unit, header: @Composable () -> Unit, hints: Boolean = false) {
    val game = t.game ?: return
    fun risky(d: JsonObject) = hints && d.flag("risk")
    val cols = game.int("cols", 7).coerceIn(1, 12)
    val rows = game.int("rows", 6).coerceIn(1, 12)
    val cells = game.ints("cells").let { if (it.size == cols * rows) it else List(cols * rows) { -1 } }
    val me = t.you
    val turn = game.int("turn")
    val over = game.str("phase") == "over"
    val players = game.objs("players")
    val legal = game.objs("legal")
    val drops = legal.filter { it.str("type") == "drop" }.associateBy { it.int("col") }
    val pulls = legal.filter { it.str("type") == "pull" }.associateBy { it.int("col") }
    val line = game.ints("line")
    val last = game.int("last")
    val twist = game.flag("twist")
    val other = players.map { it.int("seat") }.firstOrNull { it != me && it >= 0 } ?: if (me == 0) 1 else 0
    val them = nameAt(names, other)
    val events = t.events.orEmpty()
    val still = Ui.still
    val tap = haptics()
    val scope = rememberCoroutineScope()
    val c = Ui.c
    val dyes = listOf(seatColor(0), seatColor(1))
    fun dye(seat: Int) = dyes[seat.coerceIn(0, 1)]

    var look by remember(t.rev) { mutableIntStateOf(-1) } // Second look: the cord whose bead was held back
    var aim by remember(t.rev) { mutableIntStateOf(-1) }
    var pulling by remember(t.rev) { mutableStateOf(false) }
    var pick by remember(t.rev) { mutableIntStateOf(-1) }
    var note by remember(t.rev) { mutableStateOf<String?>(null) }
    val lift = remember(t.rev) { Animatable(0f) }

    // What just happened, played once per new table.
    val dropped = events.lastOrNull { it.type == "drop" }
    val pulled = events.lastOrNull { it.type == "pull" }
    val fallTo = if (dropped != null && !still) dropped.d.int("to") else -1
    val height = if (fallTo >= 0) (rows - 1 - fallTo / cols) + 1.35f else 0f
    val fall = remember(t.rev) { Animatable(height) }
    // Their bead is seen first: it comes in from their side above the rail, aims at its thread, then falls.
    val theirDrop = dropped != null && dropped.seat != me && fallTo >= 0
    val aimIn = remember(t.rev) { Animatable(if (theirDrop) 0f else 1f) }
    // My bead follows the finger from thread to thread; it is not there until I touch the board.
    val hand = remember { Animatable(-1f) }
    val sinkCol = if (pulled != null && !still && fallTo < 0) pulled.d.int("col") else -1
    val slip = remember(t.rev) { Animatable(if (sinkCol >= 0) 0f else 1f) }
    val sink = remember(t.rev) { Animatable(if (sinkCol >= 0) 1f else 0f) }
    val tie = remember(t.rev) { Animatable(if (still || line.isEmpty() || events.none { it.type == "four" }) 1f else 0f) }
    val pluck = rememberPluck()
    var plucked by remember { mutableIntStateOf(-1) }
    // A new round: the cords unroll from the rail. The other's turn: their bead slides in under the rail and waits there.
    val empty = cells.all { it < 0 }
    val unroll = remember(t.id, empty) { Animatable(if (empty && events.isEmpty() && !still) 0f else 1f) }
    LaunchedEffect(unroll) { if (unroll.value < 1f) unroll.animateTo(1f, tween(760, easing = FastOutSlowInEasing)) }
    val theirs = !over && turn >= 0 && turn != me && me >= 0
    val slide = remember(t.rev) { Animatable(if (theirs && !still) 0f else 1f) }
    LaunchedEffect(t.rev) { if (slide.value < 1f) { delay(if (fallTo >= 0) 520 else 120); slide.animateTo(1f, Motion.soft()) } }

    LaunchedEffect(t.rev) {
        suspend fun land(col: Int) { tap.play(Tap.PICK); plucked = col; pluck.go() }
        if (aimIn.value < 1f) { delay(120); aimIn.animateTo(1f, tween(420, easing = FastOutSlowInEasing)); delay(90) }
        if (fallTo >= 0) {
            val ms = (150 + 85 * sqrt(height)).toInt()
            launch { delay(ms.toLong()); land(fallTo % cols) }
            fall.animateTo(0f, keyframes {
                durationMillis = ms + 260
                height at 0 using Gravity
                0f at ms using Rebound
                0.2f at ms + 95 using Gravity
                0f at ms + 175 using Rebound
                0.05f at ms + 220 using Gravity
            })
        }
        if (sinkCol >= 0) {
            slip.animateTo(1f, tween(280, easing = FastOutSlowInEasing))
            launch { delay(230); land(sinkCol) }
            sink.animateTo(0f, keyframes { durationMillis = 420; 1f at 0 using Gravity; 0f at 230 using Rebound; 0.14f at 300 using Gravity; 0f at 380 })
        }
        if (tie.value < 1f) { tie.animateTo(1f, tween(900, easing = FastOutSlowInEasing)); tap.play(Tap.LOCK) }
    }

    fun drop(col: Int) { if (!busy && drops.containsKey(col)) { look = -1; send(action("drop") { put("col", col) }) } }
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
    fun bead(seat: Int) = "${whose(nameAt(names, seat))} ${shapeNames[seat.coerceIn(0, 5)]}"
    val spoken = buildString {
        append("Beadfall: $cols threads of $rows places, filled from the bottom. ")
        for (k in 0 until cols) {
            val on = (0 until rows).map { cells[it * cols + k] }.takeWhile { it >= 0 }
            append("Thread ${k + 1}: ${if (on.isEmpty()) "empty" else on.joinToString(", ") { bead(it) }}. ")
        }
        if (last in cells.indices && cells[last] >= 0) append("Last bead: ${bead(cells[last])} on thread ${last % cols + 1}. ")
        if (line.isNotEmpty()) append("Tied in a line: " + line.joinToString(", ") { "thread ${it % cols + 1} ${place(it)}" } + ".")
    }
    val actions = drops.values.map { d ->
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
            "forfeit" -> "$who2 left the game."
            else -> null
        }
    }.lastOrNull()
    val mineNow = drops.isNotEmpty()
    val status = note ?: when {
        look >= 0 -> "A bead on thread ${look + 1} lets $them finish four next turn. Tap it again to drop it anyway."
        pulling -> pulls[pick]?.let { d -> "Pull your bead off thread ${pick + 1}? The beads above fall by one." + if (risky(d)) " This lets $them finish four." else "" } ?: "Tap a thread with a ringed bead at its foot."
        said != null -> said
        over -> ""
        mineNow -> "Tap a thread, or hold the board, slide to a thread and let go."
        else -> "Their bead is on its way."
    }
    GameStage(light = if (!over && turn >= 0) dye(turn) else c.text2, over = {
        Box(Modifier.fillMaxSize().padding(8.dp), Alignment.BottomCenter) {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                header()
                if (over) Ending(line.isNotEmpty(), last.takeIf { it in cells.indices }?.let { cells[it] } ?: -1, game.obj("result")?.int("winner") ?: -1, names, cols * rows) { tie.value }
            }
        }
    }, controlsHeight = 112.dp, seats = {
        SeatRow(players.map { pl ->
            val seat = pl.int("seat")
            val bits = listOf(if (twist) (if (pl.flag("pull")) "Pull left" else "Pull used") else "", t.presence(seat).ifEmpty { if (pl.flag("out")) "Left" else "" })
            SeatChip(seat, nameAt(names, seat), bits.filter { it.isNotEmpty() }.joinToString(" · "), seat == turn && !over)
        }, t.seats.orEmpty().map { it.account })
    }, status = { StatusLine(status, color = if (look >= 0) c.danger else c.text2) }, board = { BoxWithConstraints(Modifier.fillMaxSize()) {
        val box = with(LocalDensity.current) { BeadGeo(Size(maxWidth.toPx(), maxHeight.toPx()), cols, rows).let { g -> Triple(g.left.toDp(), g.p.toDp(), g.top.toDp()) } }
        Canvas(
            Modifier.fillMaxSize()
                .semantics { contentDescription = spoken; customActions = actions }
                .graphicsLayer {
                    // Four in a row: the camera leans in on the line while it is tied, then lets go.
                    val k = tie.value
                    val lean = if (k < 1f) kotlin.math.sin(PI.toFloat() * k) * 0.06f else 0f
                    val mid = line.takeIf { it.isNotEmpty() }?.let { l -> androidx.compose.ui.graphics.TransformOrigin((l.sumOf { it % cols } / l.size + 0.5f) / cols, 1f - (l.sumOf { it / cols } / l.size + 0.5f) / rows) }
                    if (mid != null) transformOrigin = mid
                    scaleX = 1f + lean; scaleY = 1f + lean
                }
                .pointerInput(t.rev, busy, pulling, look) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val g = BeadGeo(Size(size.width.toFloat(), size.height.toFloat()), cols, rows)
                        var col = g.col(down.position.x)
                        aim = col
                        if (col >= 0) scope.launch { if (hand.value < 0f || still) hand.snapTo(col.toFloat()) else hand.animateTo(col.toFloat(), Motion.snappy()) }
                        while (true) {
                            val e = awaitPointerEvent()
                            val ch = e.changes.firstOrNull { it.id == down.id } ?: break
                            if (ch.isConsumed) { aim = -1; return@awaitEachGesture } // the page scrolled instead
                            if (!ch.pressed) break
                            val now = g.col(ch.position.x)
                            if (now != col && now >= 0) { col = now; aim = now; scope.launch { if (still) hand.snapTo(now.toFloat()) else hand.animateTo(now.toFloat(), Motion.snappy()) }; if (drops.containsKey(now) && !pulling) tap.play(Tap.PICK) }
                        }
                        aim = -1
                        choose(col)
                        scope.launch { hand.snapTo(-1f) }
                    }
                },
        ) {
            val g = BeadGeo(size, cols, rows)
            val p = g.p
            val mine = dye(me)

            // The frame: a paper ground, a strip of light behind the cord in hand.
            drawRoundRect(c.surface, Offset(g.left - 0.25f * p, g.top), Size(cols * p + 0.5f * p, g.floor - g.top + 0.5f * p), CornerRadius(24.dp.toPx()))
            drawRoundRect(c.line, Offset(g.left - 0.25f * p, g.top), Size(cols * p + 0.5f * p, g.floor - g.top + 0.5f * p), CornerRadius(24.dp.toPx()), style = Stroke(1.dp.toPx()))
            val lit = if (pulling) pick else if (look >= 0) look else aim
            if (lit >= 0) drawRoundRect(if (look >= 0 && !pulling) c.danger.copy(alpha = 0.10f) else c.surface2, Offset(g.x(lit) - 0.46f * p, g.rail), Size(0.92f * p, g.floor - g.rail + 0.3f * p), CornerRadius(0.46f * p))

            // Cords, each with a stop knot at its foot.
            val un = unroll.value
            for (k in 0 until cols) {
                val f = (un * 1.45f - k * 0.065f).coerceIn(0f, 1f)
                val reach = g.rail + (g.floor + 0.12f * p - g.rail) * (1f - (1f - f) * (1f - f))
                thread(Offset(g.x(k), g.rail), Offset(g.x(k), reach), c.lineStrong, 2.dp.toPx(), if (k == plucked) pluck else null, 3.dp.toPx(), 1f)
                if (f >= 1f) knot(Offset(g.x(k), g.floor + 0.16f * p), c.text, c.surface, 0.085f * p, ring = 0.04f * p)
                else drawCircle(c.text, 0.07f * p, Offset(g.x(k), reach))
            }
            // The rail.
            cord(Path().apply { moveTo(g.left - 0.05f * p, g.rail); lineTo(g.left + cols * p + 0.05f * p, g.rail) }, c.text, 0.12f * p)
            for (k in 0 until cols) { drawCircle(c.text, 0.085f * p, Offset(g.x(k), g.rail)); drawCircle(c.surface, 0.035f * p, Offset(g.x(k), g.rail)) }
            knot(Offset(g.left - 0.05f * p, g.rail), c.text, c.surface, 0.13f * p)
            knot(Offset(g.left + cols * p + 0.05f * p, g.rail), c.text, c.surface, 0.13f * p)

            // Beads.
            for (i in cells.indices) {
                val seat = cells[i]
                if (seat < 0) continue
                val k = i % cols
                var y = g.y(i / cols)
                var x = g.x(k)
                if (i == fallTo) {
                    y -= fall.value * g.q
                    if (aimIn.value < 1f) { val from = g.left + cols * p + 0.6f * p; x = from + (x - from) * aimIn.value }
                }
                if (k == sinkCol) y -= sink.value * g.q
                val leaving = pulling && k == pick && i / cols == 0
                bead(seat, Offset(x, y), g.r, dye(seat), if (leaving) 0.45f else 1f)
                if (i == last && fall.value == 0f) knot(Offset(x, y), c.surface, dye(seat), 0.1f * p, ring = 0f)
            }
            // The pulled bead slips off the side of its cord.
            if (sinkCol >= 0 && slip.value < 1f && pulled != null) bead(pulled.seat, Offset(g.x(sinkCol) + slip.value * 0.8f * p, g.y(0)), g.r, dye(pulled.seat), 1f - slip.value)

            // Pull: rings on the beads that may be taken.
            if (pulling) for (k in pulls.keys) {
                val at = Offset(g.x(k), g.y(0))
                drawCircle(c.text, g.r + 0.12f * p, at, style = Stroke(if (k == pick) 2.5.dp.toPx() else 1.6.dp.toPx(), pathEffect = if (k == pick) null else PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))))
            }

            // The four, tied together by a thread.
            if (line.size >= 2 && fall.value == 0f) {
                for (run in runs(line, cols, rows)) {
                    val pts = run.map { Offset(g.x(it % cols), g.y(it / cols)) }
                    val whole = Path().apply { moveTo(pts[0].x, pts[0].y); lineTo(pts.last().x, pts.last().y) }
                    val m = PathMeasure().apply { setPath(whole, false) }
                    val part = Path().also { m.getSegment(0f, m.length * tie.value, it, true) }
                    for (o in pts) drawCircle(c.text, g.r + 0.1f * p, o, style = Stroke(1.5.dp.toPx()))
                    drawPath(part, c.surface, style = Stroke(0.19f * p, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    cord(part, c.text, 0.11f * p)
                    knot(pts.first(), c.text, c.surface, 0.12f * p)
                    if (tie.value >= 1f) knot(pts.last(), c.text, c.surface, 0.12f * p)
                }
            }

            // The bead in hand: it waits under the rail, shows where it would land, or is held back for a second look.
            if (!over && drops.isNotEmpty() && !pulling) {
                val k = if (look >= 0) look else if (aim >= 0) aim else -1
                val hx = hand.value
                if (k >= 0) {
                    val d = drops[k]
                    val bx = if (look < 0 && hx >= 0f) g.left + (hx + 0.5f) * p else g.x(k)
                    if (d != null) {
                        val to = d.int("to")
                        val land = Offset(g.x(k), g.y(to / cols))
                        // The landing place, and a faint fall line down to it.
                        drawLine(mine.copy(alpha = 0.35f), Offset(g.x(k), g.hover + g.r), Offset(g.x(k), land.y - g.r), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 5.dp.toPx())))
                        seatShape(me, land, g.r, if (look == k) c.danger else mine, Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))))
                        val y = if (look == k) land.y + (g.hover - land.y) * lift.value else g.hover
                        bead(me, Offset(bx, y), g.r * 1.08f, mine)
                    } else bead(me, Offset(bx, g.hover), g.r, mine, 0.35f)
                } else {
                    // Waiting in my hand at my end of the rail, small: touch the board to take it.
                    bead(me, Offset(g.left - 0.05f * p, g.hover), g.r * 0.7f, mine, 0.85f)
                }
            }
            if (theirs) {
                val sl = slide.value
                val home = g.left + cols * p + 0.05f * p // their end of the rail
                bead(other, Offset(home + (1f - sl) * p, g.hover), g.r * 0.7f, dye(other), 0.85f * sl.coerceIn(0f, 1f))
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
    } }, controls = {
        Column(Modifier.fillMaxSize(), Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth().height(48.dp).clip(Shape.l).background(c.surface).border(1.dp, c.line, Shape.l).padding(horizontal = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                val who = if (turn >= 0) turn else me
                val color = dye(who)
                Canvas(Modifier.size(32.dp)) { bead(who.coerceIn(0, 1), center, size.minDimension * 0.36f, color) }
                Say(if (over) "The game is over" else if (mineNow) "Your turn" else if (turn >= 0) turnWords(names, turn) else "Waiting", Type.titleSmall, Modifier.weight(1f), lines = 1)
            }
            // The same row on every turn: what can be done now, resting when it cannot.
            Row(Modifier.fillMaxWidth().height(52.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                when {
                    look >= 0 -> { Button("Drop it anyway", Modifier.weight(1f), Btn.OUTLINE, enabled = !busy) { drop(look) }; Button("Choose again", Modifier.weight(1f), Btn.TEXT) { look = -1 } }
                    pulling -> { Button("Pull it", Modifier.weight(1f), enabled = !busy && pulls[pick] != null) { pull(pick) }; Button("Cancel", Modifier.weight(1f), Btn.TEXT) { pulling = false; pick = -1; note = null } }
                    twist -> Button("Pull a bead", Modifier.weight(1f), Btn.TONAL, enabled = !busy && pulls.isNotEmpty()) { pulling = true; pick = -1; look = -1; note = null }
                    else -> Spacer(Modifier.weight(1f))
                }
            }
        }
    })
}

@Composable
private fun Card(edge: Color, content: @Composable () -> Unit) = Column(
    Modifier.fillMaxWidth().clip(Shape.l).background(Ui.c.surface).border(2.dp, edge, Shape.l).padding(16.dp).semantics(mergeDescendants = false) { liveRegion = LiveRegionMode.Polite },
    Arrangement.spacedBy(8.dp),
) { content() }

@Composable
private fun Ending(tied: Boolean, lastSeat: Int, winner: Int, names: List<String>, places: Int, tie: () -> Float) {
    val c = Ui.c
    val seat = if (winner >= 0) winner else lastSeat
    if (tied && seat >= 0) {
        val dye = c.dyes[1] // the game's own colour
        val on = dye.onCloth
        Column(
            Modifier.fillMaxWidth().clip(Shape.l).cloth(dye.cloth).padding(vertical = 18.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
        ) {
            Canvas(Modifier.fillMaxWidth().height(56.dp)) {
                val s = size.height / 7.6f
                Knot.running(size.width / 2, size.height / 2 - s * 0.4f, s, 5.dp.toPx(), 0f, size.width).upTo(tie()).forEach { cord(it, on, 5.dp.toPx()) }
            }
            val name = nameAt(names, seat)
            Say(if (name == "You") "You tied four" else "$name tied four", Type.headline, color = on)
            Say("Four beads in a line, held by one thread.", Type.bodySmall, color = on, align = TextAlign.Center)
        }
    } else Column(
        Modifier.fillMaxWidth().clip(Shape.l).background(c.surface).border(1.dp, c.line, Shape.l).padding(18.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
    ) {
        val ink = c.text
        Canvas(Modifier.size(36.dp)) { knot(center, ink, Color.Transparent, size.minDimension * 0.28f, open = true, ring = 3.dp.toPx()) }
        Say(if (winner < 0) "A draw" else "${nameAt(names, winner)} won", Type.title)
        Say(if (winner < 0) "All $places places are full, and nobody tied four." else "The game is over.", Type.bodySmall, color = c.text2, align = TextAlign.Center)
    }
}

/** A cord with a bead taken off its foot. */
private fun DrawScope.pullGlyph(color: Color) {
    val w = size.minDimension
    drawLine(color, Offset(w * 0.4f, w * 0.04f), Offset(w * 0.4f, w * 0.9f), w * 0.07f, StrokeCap.Round)
    drawCircle(color, w * 0.13f, Offset(w * 0.4f, w * 0.28f))
    drawCircle(color, w * 0.13f, Offset(w * 0.4f, w * 0.56f))
    drawCircle(color, w * 0.13f, Offset(w * 0.8f, w * 0.82f), style = Stroke(w * 0.07f))
    drawLine(color, Offset(w * 0.52f, w * 0.82f), Offset(w * 0.62f, w * 0.82f), w * 0.06f, StrokeCap.Round)
}

// ---- the emblem: three cords on a rail, beads of two players, one on its way down

internal fun DrawScope.beadfallEmblem(color: Color) {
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
    seatShape(0, at(0.5f, 0.38f), r, color)
    drawLine(color, at(0.5f, 0.24f), at(0.5f, 0.27f), w * 0.03f, StrokeCap.Round)
    seatShape(1, at(0.72f, 0.78f), r, color, Stroke(w * 0.03f))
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

/** Beadfall through the reel: a bead of somebody else's is seen falling before the turn passes. */
fun beadfallScript(t: app.relay.core.Room): Script {
    val e = t.events.orEmpty()
    val fell = e.any { it.type == "drop" || it.type == "pull" }
    val four = e.any { it.type == "four" }
    return Script(if (four) 1400 else if (fell) 700 else 0)
}
