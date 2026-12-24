package app.relay.games

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import app.relay.ui.Shape
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Path
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Say
import app.relay.ui.Type
import app.relay.ui.Ui
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import app.relay.core.Room as Table

// A round board: 52 squares on a ring, a lane of five from each corner to the centre. Lengths are 328ths of the board.

private const val SQUARE = 360f / 52
private fun angle(i: Int) = 225f + i * SQUARE
private fun polar(r: Float, degrees: Float) = (degrees * PI.toFloat() / 180f).let { Offset(r * cos(it), r * sin(it)) }

/** Where a token stands, measured from the centre. */
private fun spot(corner: Int, token: Int, p: Int): Offset = when {
    p < 0 -> polar(198f, angle(corner * 13)) + Offset(if (token % 2 == 0) -11f else 11f, if (token < 2) -11f else 11f)
    p <= 50 -> polar(136f, angle((corner * 13 + p) % 52))
    p <= 55 -> polar(108f - (p - 51) * 19f, angle(corner * 13 + 51))
    else -> polar(11f, angle(corner * 13))
}

private fun placeWords(corner: Int, p: Int) = when {
    p < 0 -> "in base"
    p <= 50 -> "square ${(corner * 13 + p) % 52 + 1}"
    p <= 55 -> "home lane ${p - 50}"
    else -> "home"
}

private class Token(val seat: Int, val index: Int, val at: Offset)

@Composable
fun Homeward(t: Table, names: List<String>, busy: Boolean, send: (JsonObject) -> Unit, header: @Composable () -> Unit, hints: Boolean = false) {
    val game = t.game ?: return
    val players = game.objs("players")
    val legal = game.objs("legal")
    val moves = legal.filter { it.str("type") == "move" }
    val choices = legal.filter { it.str("type") == "choose" }.map { it.int("dice") }
    val me = t.you
    val turn = game.int("turn")
    val events = t.events.orEmpty()
    val still = Ui.still

    val moved = events.lastOrNull { it.type == "move" }
    var hop by remember(t.rev) { mutableStateOf(if (moved == null || still) null else moved.d.int("from").coerceAtLeast(0)) }
    LaunchedEffect(t.rev) {
        val to = moved?.d?.int("to") ?: return@LaunchedEffect
        while (true) {
            val h = hop ?: break
            if (h >= to) break
            delay(110)
            hop = h + 1
        }
        hop = null
    }
    var pick by remember(t.rev) { mutableIntStateOf(moves.firstOrNull()?.int("token") ?: -1) }

    fun corner(seat: Int) = players.getOrNull(seat)?.int("corner") ?: 0
    fun steps(seat: Int, token: Int) = players.getOrNull(seat)?.ints("tokens")?.getOrNull(token) ?: -1

    // Tokens that share a spot fan out.
    val placed = players.filter { !it.flag("out") }.flatMap { p ->
        val seat = p.int("seat")
        p.ints("tokens").mapIndexed { i, steps ->
            val h = hop
            val shown = if (h != null && moved != null && moved.seat == seat && moved.d.int("token") == i) h else steps
            Token(seat, i, spot(p.int("corner"), i, shown))
        }
    }
    val tokens = placed.groupBy { it.at.x.roundToInt() to it.at.y.roundToInt() }.values.flatMap { stack ->
        stack.mapIndexed { i, x -> Token(x.seat, x.index, x.at + Offset(1f, -1f) * ((i - (stack.size - 1) / 2f) * 5f)) }
    }

    fun move(token: Int) { if (!busy) send(action("move") { put("token", token) }) }

    val colors = (0..3).map { seatColor(it) }
    val c = Ui.c

    TableLayout(header = header, board = {
        val spoken = "Game board. " + tokens.joinToString(". ") { "${whose(nameAt(names, it.seat))} ${shapeNames[it.seat]} piece ${it.index + 1}, ${placeWords(corner(it.seat), steps(it.seat, it.index))}" }
        Canvas(
            Modifier.fillMaxSize()
                .semantics {
                    contentDescription = spoken
                    customActions = moves.map { m ->
                        val i = m.int("token")
                        CustomAccessibilityAction("Move your ${shapeNames[me.coerceIn(0, 5)]} piece ${i + 1} from ${placeWords(corner(me), steps(me, i))} to ${placeWords(corner(me), m.int("to"))}") { move(i); true }
                    }
                }
                .pointerInput(t.rev, busy) {
                    detectTapGestures { tapped ->
                        val unit = size.width / 328f
                        val middle = Offset(size.width / 2f, size.height / 2f)
                        val near = moves.flatMap { m ->
                            val i = m.int("token")
                            val own = tokens.firstOrNull { it.seat == me && it.index == i }?.at
                            listOfNotNull(own, spot(corner(me), i, m.int("to"))).map { i to (middle + it * unit - tapped).getDistance() }
                        }.minByOrNull { it.second }
                        if (near != null && near.second <= 24.dp.toPx()) move(near.first)
                    }
                },
        ) {
            val u = size.width / 328f
            fun at(o: Offset) = center + o * u
            fun seatOfCorner(k: Int) = players.indexOfFirst { it.int("corner") == k }
            val round = 136f * u
            drawCircle(c.surface, 158f * u)
            drawCircle(c.line, 158f * u, style = Stroke(1.dp.toPx()))
            for (p in players) { // each home lane, and the string its base hangs on
                val k = p.int("corner"); val dye = colors[p.int("seat") % 4]
                drawLine(dye.copy(alpha = 0.55f), at(polar(136f, angle(k * 13 + 51))), at(polar(24f, angle(k * 13 + 51))), 1.6f * u, StrokeCap.Round)
                drawLine(dye, at(polar(136f, angle(k * 13))), at(polar(182f, angle(k * 13))), 2.4f * u, StrokeCap.Round)
            }
            drawCircle(c.text, round, style = Stroke(2f * u))
            for (i in 0 until 52) {
                val o = at(polar(136f, angle(i)))
                val owner = if (i % 13 == 0) seatOfCorner(i / 13) else -1
                when {
                    owner >= 0 -> { drawCircle(c.surface, 10.5f * u, o); drawCircle(colors[owner], 9f * u, o) }
                    i % 13 == 8 -> { seatShape(3, o, 7.6f * u, c.surface); seatShape(3, o, 6f * u, c.text) }
                    else -> { drawCircle(c.surface, 5f * u, o); drawCircle(c.text, 3.6f * u, o) }
                }
            }
            for (p in players) {
                val seat = p.int("seat"); val dye = colors[seat % 4]
                for (step in 51..55) { val o = at(spot(p.int("corner"), 0, step)); drawCircle(c.surface, 7.5f * u, o); drawCircle(dye.copy(alpha = 0.35f), 6f * u, o); drawCircle(dye, 6f * u, o, style = Stroke(1.2f * u)) }
                for (i in 0..3) {
                    val o = spot(p.int("corner"), i, -1)
                    if (tokens.none { it.seat == seat && it.index == i && (it.at - o).getDistance() < 1f }) drawCircle(dye.copy(alpha = 0.5f), 9f * u, at(o), style = Stroke(1.2f * u))
                }
            }
            drawCircle(c.ink, 20f * u); drawCircle(c.surface, 8f * u)

            // The way of the chosen piece, along the thread.
            moves.firstOrNull { it.int("token") == pick }?.let { m ->
                val from = steps(me, pick); val way = Path(); val dye = colors[me.coerceIn(0, 3)]
                for (p in from..m.int("to")) { val o = at(spot(corner(me), pick, p)); if (p == from) way.moveTo(o.x, o.y) else way.lineTo(o.x, o.y) }
                drawPath(way, dye, style = Stroke(5f * u, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            }
            val dashes = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
            for (x in tokens) {
                seatShape(x.seat, at(x.at), 11f * u, c.surface)
                seatShape(x.seat, at(x.at), 8.8f * u, colors[x.seat % 4])
            }
            for (m in moves) {
                val i = m.int("token")
                val chosen = i == pick
                tokens.firstOrNull { it.seat == me && it.index == i }?.let { drawCircle(if (chosen) c.ink else colors[me.coerceIn(0, 3)], 14f * u, at(it.at), style = Stroke((if (chosen) 2.5f else 1.8f).dp.toPx())) }
                val target = at(spot(corner(me), i, m.int("to")))
                if (chosen) { drawCircle(c.surface, 12f * u, target); drawCircle(if (hints && m.ints("danger").isNotEmpty()) c.warn else c.ink, 12f * u, target, style = Stroke(2.dp.toPx(), pathEffect = dashes)) } else drawCircle(c.ink, 6f * u, target, style = Stroke(1.5.dp.toPx()))
            }
        }
    }) {
        SeatChips(players.map { p ->
            val seat = p.int("seat")
            val rank = p.int("rank", 0)
            val note = listOf(if (rank > 0) "Finished $rank" else "${p.int("home", 0)} home", t.presence(seat).ifEmpty { if (p.flag("out")) "Left" else "" })
            SeatChip(seat, nameAt(names, seat), note.filter { it.isNotEmpty() }.joinToString(" · "), seat == turn)
        })
        val dice = game.int("dice", 0)
        Row(Modifier.fillMaxWidth().clip(Shape.l).background(c.surface).border(1.dp, c.line, Shape.l).padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Die(dice, if (events.any { it.type == "roll" }) t.rev else null, 60.dp)
            Column {
                val rolling = legal.any { it.str("type") == "roll" }
                Say(
                    when {
                        moves.isNotEmpty() -> "You rolled $dice"
                        rolling -> "Your turn"
                        turn >= 0 -> turnWords(names, turn)
                        else -> "Game over"
                    },
                    Type.title,
                )
                if (moves.isNotEmpty()) Say("Move a ${shapeNames[me.coerceIn(0, 5)]} $dice ${if (dice == 1) "step" else "steps"} to the dashed ring.", Type.bodySmall, color = c.text2)
                else if (rolling) Say(if (choices.isEmpty()) "Roll the die." else "Roll the die, or choose your number.", Type.bodySmall, color = c.text2)
                moves.firstOrNull { hints && it.int("token") == pick && "danger" in it }?.let { m -> Say(outlook(m, names), Type.bodySmall, color = if (m.ints("danger").isEmpty()) c.text2 else c.warn) }
                events.mapNotNull { e ->
                    val who = nameAt(names, e.seat)
                    when (e.type) {
                        "choose" -> "$who chose the ${e.d.int("dice")} for three stitches."
                        "stitch" -> if (e.seat == me) "You earned a stitch: ${e.d.int("count")} of 3." else null
                        "noMove" -> "$who rolled ${e.d.int("dice")}. No move."
                        "tripleSix" -> "Three sixes in a row for ${within(who)}. Turn passed."
                        "capture" -> "$who sent ${whose(within(nameAt(names, e.d.int("victim"))))} piece back to base."
                        "home" -> "$who brought a piece home."
                        "finish" -> if (e.d.int("rank") == 1) "$who brought all four home and won." else "$who finished."
                        "forfeit" -> "$who left the game."
                        else -> null
                    }
                }.forEach { Say(it, Type.bodySmall, color = c.text2) }
            }
        }
        if (game.flag("twist") && me in players.indices) Stitches(players[me].int("stitches", 0), choices, busy) { n -> send(action("choose") { put("dice", n) }) }
        if (legal.any { it.str("type") == "roll" }) Button("Roll", enabled = !busy) { send(action("roll")) }
        if (moves.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (moves.size > 1) Button("Other piece", Modifier.weight(1f), Btn.TONAL) {
                val i = moves.indexOfFirst { it.int("token") == pick }
                pick = moves[(i + 1) % moves.size].int("token")
            }
            Button("Move here", Modifier.weight(1f), enabled = !busy) { move(pick) }
        }
    }
}

/** What waits for a piece on its new square. */
private fun outlook(m: JsonObject, names: List<String>): String {
    val caught = m.int("catches")
    val dice = m.ints("danger")
    val first = if (caught >= 0) "Sends ${whose(within(nameAt(names, caught)))} piece back. " else ""
    return first + when (dice.size) {
        0 -> "It is safe there for now."
        1 -> "A ${dice[0]} could catch it there."
        else -> "A ${dice.dropLast(1).joinToString(", ")} or ${dice.last()} could catch it there."
    }
}

/** Patience: three stitches that fill up, and then the number of one's own choice. */
@Composable
private fun Stitches(count: Int, choices: List<Int>, busy: Boolean, choose: (Int) -> Unit) {
    val c = Ui.c
    val solid = Ui.dye.solid
    Column(Modifier.fillMaxWidth().clip(Shape.l).background(c.surface).border(1.dp, if (choices.isEmpty()) c.line else c.ink, Shape.l).padding(16.dp), Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "Patience: $count of 3 stitches" }, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Canvas(Modifier.size(84.dp, 28.dp)) {
                val w = size.width / 3; val y = size.height / 2
                drawLine(c.line, Offset(0f, y), Offset(size.width, y), 1.5f.dp.toPx())
                for (i in 0 until 3) { // a stitch is a small cross over the thread
                    val x = w * (i + 0.5f); val r = 7.dp.toPx(); val on = i < count
                    val ink = if (on) solid else c.lineStrong; val wide = (if (on) 3f else 1.5f).dp.toPx()
                    drawLine(ink, Offset(x - r, y - r), Offset(x + r, y + r), wide, StrokeCap.Round)
                    drawLine(ink, Offset(x + r, y - r), Offset(x - r, y + r), wide, StrokeCap.Round)
                }
            }
            Say(if (count < 3) "A roll that moves nothing earns a stitch. Three buy a number of your choice." else if (choices.isEmpty()) "Three stitches: on your next turn you may choose your number." else "Three stitches: choose your number, or keep them and roll.", Type.bodySmall, color = c.text2)
        }
        if (choices.isNotEmpty()) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            (1..6).forEach { n ->
                val can = n in choices && !busy
                Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(Shape.s).background(if (can) c.ink else c.surface2).clickable(can, "Take the $n", Role.Button) { choose(n) }.semantics { contentDescription = "Choose $n" }, Alignment.Center) {
                    Say("$n", Type.title, Modifier.clearAndSetSemantics { }, if (can) c.onInk else c.text2)
                }
            }
        }
    }
}
