package app.relay.games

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
fun Homeward(t: Table, names: List<String>, busy: Boolean, send: (JsonObject) -> Unit, header: @Composable () -> Unit) {
    val game = t.game ?: return
    val players = game.objs("players")
    val legal = game.objs("legal")
    val moves = legal.filter { it.str("type") == "move" }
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
            val box = Offset(center.x - 136f * u, center.y - 136f * u)
            for (i in 0 until 52) {
                val owner = if (i % 13 == 0) seatOfCorner(i / 13) else -1
                val fill = if (owner >= 0) colors[owner] else if (i % 13 == 8 || i % 13 == 0) c.surface3 else c.surface2
                drawArc(fill, angle(i) - SQUARE / 2 + 0.4f, SQUARE - 0.8f, false, box, Size(272f * u, 272f * u), style = Stroke(32f * u))
                if (i % 13 == 8) seatShape(3, at(polar(136f, angle(i))), 4f * u, c.text3, Stroke(1.2f * u))
            }
            for (p in players) {
                val seat = p.int("seat")
                for (step in 51..55) {
                    val o = at(spot(p.int("corner"), 0, step))
                    drawCircle(colors[seat % 4].copy(alpha = 0.3f), 8.5f * u, o)
                    drawCircle(colors[seat % 4], 8.5f * u, o, style = Stroke(1f * u))
                }
                for (i in 0..3) {
                    val o = spot(p.int("corner"), i, -1)
                    if (tokens.none { it.seat == seat && it.index == i && (it.at - o).getDistance() < 1f }) drawCircle(c.lineStrong, 10f * u, at(o), style = Stroke(1f * u))
                }
            }
            drawCircle(c.surface3, 22f * u)
            drawCircle(c.lineStrong, 22f * u, style = Stroke(1f * u))

            val dashes = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
            for (x in tokens) {
                seatShape(x.seat, at(x.at), 11f * u, c.surface)
                seatShape(x.seat, at(x.at), 8.8f * u, colors[x.seat % 4])
            }
            for (m in moves) {
                val i = m.int("token")
                val chosen = i == pick
                tokens.firstOrNull { it.seat == me && it.index == i }?.let {
                    drawCircle(c.primary, 13f * u, at(it.at), style = Stroke((if (chosen) 3 else 2).dp.toPx(), pathEffect = dashes))
                }
                val target = at(spot(corner(me), i, m.int("to")))
                drawCircle(c.primary, 6f * u, target, style = Stroke(2.dp.toPx()))
                if (chosen) drawCircle(c.primary, 3f * u, target)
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
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Die(dice, if (events.any { it.type == "roll" }) t.rev else null)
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
                if (moves.isNotEmpty()) Say("Tap a piece or its target.", Type.bodySmall, color = c.text2)
                else if (rolling) Say("Roll the die.", Type.bodySmall, color = c.text2)
                events.mapNotNull { e ->
                    val who = nameAt(names, e.seat)
                    when (e.type) {
                        "noMove" -> "$who rolled ${e.d.int("dice")}. No move."
                        "tripleSix" -> "Three sixes in a row for ${within(who)}. Turn passed."
                        "capture" -> "$who sent ${whose(within(nameAt(names, e.d.int("victim"))))} piece back to base."
                        "home" -> "$who brought a piece home."
                        "finish" -> "$who finished."
                        "forfeit" -> "$who left the game."
                        else -> null
                    }
                }.forEach { Say(it, Type.bodySmall, color = c.text2) }
            }
        }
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
