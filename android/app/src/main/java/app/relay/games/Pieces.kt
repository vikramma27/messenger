package app.relay.games

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin
import app.relay.core.GameEvent
import app.relay.ui.LocalActs
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Type
import app.relay.ui.Ui
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlin.random.Random
import app.relay.core.Room as Table

// ---- reading what the server sends

fun JsonObject.int(key: String, none: Int = -1): Int = (this[key] as? JsonPrimitive)?.intOrNull ?: none
fun JsonObject.str(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull ?: ""
fun JsonObject.flag(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull == true
fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
fun JsonObject.objs(key: String): List<JsonObject> = (this[key] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
fun JsonObject.ints(key: String): List<Int> = (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }.orEmpty()
val GameEvent.d: JsonObject get() = data as? JsonObject ?: JsonObject(emptyMap())

fun action(type: String, more: JsonObjectBuilder.() -> Unit = {}): JsonObject = buildJsonObject { put("type", type); more() }

fun Table.myTurn(): Boolean = status == "playing" && you >= 0 && game?.int("turn") == you && (!takeTurns || game?.str("phase") != "between") // between two words of Hushword nobody guesses
/** Hushword as it is played today with two or more: one guesses after the other. */
val Table.takeTurns: Boolean get() = fourWords && game?.containsKey("nth") == true
/** Everybody guesses at the same time: at a table with one word, at one with an older app, and alone. */
val Table.atOnce: Boolean get() = kind == "words" && !takeTurns

// ---- who sits where

/** "You", the contact's name, or the role. */
@Composable
fun seatNames(t: Table): List<String> {
    val engine = LocalActs.current.engine
    val graph = LocalActs.current.graph
    val seats = t.seats.orEmpty()
    fun heard(i: Int) = graph.tables.named[seats[i].account] ?: graph.calls.now.value?.seats?.find { it.who == seats[i].account }?.name // known from another page, or from the call
    fun plain(i: Int) = when { i == t.you -> "You"; seats[i].bot -> "Computer ${i + 1}"; else -> heard(i) ?: "Player ${i + 1}" }
    val known by produceState(emptyList<String>(), seats.map { it.account }, t.you) {
        value = engine.tx {
            seats.indices.map { i -> contact(seats[i].account)?.shown?.takeIf { i != t.you && !seats[i].bot && it != "Unknown contact" }?.also { graph.tables.named[seats[i].account] = it } ?: plain(i) }
        }
    }
    return seats.indices.map { known.getOrNull(it) ?: plain(it) }
}

fun nameAt(names: List<String>, seat: Int) = names.getOrNull(seat) ?: "Player ${seat + 1}"
/** The name inside a sentence. */
fun within(name: String) = if (name == "You") "you" else name
fun whose(name: String) = if (name == "You") "your" else "$name's"
fun turnWords(names: List<String>, seat: Int) = if (nameAt(names, seat) == "You") "Your turn" else "${nameAt(names, seat)}'s turn"

fun Table.presence(seat: Int): String {
    val s = seats?.getOrNull(seat) ?: return ""
    return if (s.left) "Left" else if (!s.bot && !s.online) "Away" else ""
}

val shapeNames = listOf("circle", "square", "triangle", "diamond", "cross", "hexagon")

@Composable
fun seatColor(seat: Int): Color = when (seat) { 4 -> Ui.c.danger; 5 -> Ui.c.text2; else -> Ui.c.players[seat.coerceIn(0, 3)] }

private fun polygon(at: Offset, r: Float, vararg xy: Float) = Path().apply {
    moveTo(at.x + xy[0] * r, at.y + xy[1] * r)
    for (i in 2 until xy.size step 2) lineTo(at.x + xy[i] * r, at.y + xy[i + 1] * r)
    close()
}

/** A player is always a shape as well as a colour. */
fun DrawScope.seatShape(seat: Int, at: Offset, r: Float, color: Color, style: DrawStyle = Fill) {
    when (seat) {
        0 -> drawCircle(color, r, at, style = style)
        1 -> drawRect(color, Offset(at.x - r * 0.88f, at.y - r * 0.88f), Size(r * 1.76f, r * 1.76f), style = style)
        2 -> drawPath(polygon(at, r, 0f, -1.15f, 1.1f, 0.8f, -1.1f, 0.8f), color, style = style)
        3 -> drawPath(polygon(at, r, 0f, -1.2f, 1.2f, 0f, 0f, 1.2f, -1.2f, 0f), color, style = style)
        4 -> drawPath(polygon(at, r, -0.35f, -1f, 0.35f, -1f, 0.35f, -0.35f, 1f, -0.35f, 1f, 0.35f, 0.35f, 0.35f, 0.35f, 1f, -0.35f, 1f, -0.35f, 0.35f, -1f, 0.35f, -1f, -0.35f, -0.35f, -0.35f), color, style = style)
        else -> drawPath(polygon(at, r, -0.55f, -0.95f, 0.55f, -0.95f, 1.1f, 0f, 0.55f, 0.95f, -0.55f, 0.95f, -1.1f, 0f), color, style = style)
    }
}

@Composable
fun Mark(seat: Int, side: Dp = 16.dp) {
    val color = seatColor(seat)
    Canvas(Modifier.size(side)) { seatShape(seat, center, size.minDimension * 0.4f, color) }
}

/** One seat as its game tells it. [points]: the living score, for a game that counts something. */
class SeatChip(val seat: Int, val name: String, val note: String, val active: Boolean, val points: Points? = null) {
    /** What the note says beside the score: that somebody left, or owes one. */
    val rest: String get() = if (points == null) note else note.removePrefix(points.words).removePrefix(" \u00b7 ").removePrefix(", ")
}

@Composable
fun SeatChips(list: List<SeatChip>) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    list.chunked(2).forEach { pair ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pair.forEach { p ->
                Row(
                    Modifier.weight(1f).heightIn(min = 40.dp).clip(Shape.s).background(Ui.c.surface)
                        .border(if (p.active) 2.dp else 1.dp, if (p.active) Ui.c.ink else Ui.c.line, Shape.s).padding(horizontal = 10.dp, vertical = 4.dp)
                        .semantics(mergeDescendants = true) { contentDescription = "${p.name}, ${shapeNames[p.seat % 6]}, ${p.note}" + if (p.active) ", playing now" else "" },
                    Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
                ) {
                    Mark(p.seat)
                    Column {
                        Say(p.name, Type.labelSmall, lines = 1)
                        if (p.note.isNotEmpty()) Say(p.note, Type.caption, color = Ui.c.text2, lines = 2)
                    }
                }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

/** How a game ended, in a few words. More than one can win a word, and nobody wins a draw. */
fun outcome(kind: String, result: JsonObject, names: List<String>): String {
    val won = if ("winners" in result) result.ints("winners") else listOf(result.int("winner")).filter { it >= 0 }
    val who = won.map { nameAt(names, it) }.sortedByDescending { it == "You" }
    return when {
        kind == "pairs" && names.size == 1 -> "All pairs found"
        kind == FOUR && names.size == 1 -> "${pointsOf(result.ints("scores").firstOrNull() ?: 0)} with four words"
        who.isEmpty() -> when (kind) { "words" -> "Nobody found it"; FOUR -> "Nobody found anything"; else -> "A draw" }
        who.size == 1 -> "${who[0]} won"
        else -> "${who.dropLast(1).joinToString(", ")} and ${within(who.last())} won"
    }
}

// ---- the die: three changes of face, then the server's number

@Composable
fun Die(value: Int, roll: Long?, side: Dp = 52.dp) {
    val still = Ui.still
    var face by remember { mutableIntStateOf(value) }
    LaunchedEffect(roll, value) {
        if (!still && roll != null) repeat(3) { face = Random.nextInt(1, 7); delay(150) }
        face = value
    }
    val body = Ui.c.ink
    val ink = Ui.c.onInk
    Canvas(Modifier.size(side).semantics { contentDescription = if (value in 1..6) "Die shows $value" else "Die not rolled yet" }) {
        val w = size.minDimension
        drawRoundRect(body, cornerRadius = CornerRadius(w * 0.26f))
        val pips = when (face) {
            1 -> listOf(1 to 1)
            2 -> listOf(0 to 0, 2 to 2)
            3 -> listOf(0 to 0, 1 to 1, 2 to 2)
            4 -> listOf(0 to 0, 2 to 0, 0 to 2, 2 to 2)
            5 -> listOf(0 to 0, 2 to 0, 1 to 1, 0 to 2, 2 to 2)
            6 -> listOf(0 to 0, 2 to 0, 0 to 1, 2 to 1, 0 to 2, 2 to 2)
            else -> emptyList()
        }
        pips.forEach { (x, y) -> drawCircle(ink, w * 0.08f, Offset(w * (0.26f + 0.24f * x), w * (0.26f + 0.24f * y))) }
    }
}

// ---- the table: board beside the rest when there is room, above it otherwise

@Composable
/** The old stage, kept for games not yet on [GameStage]: it no longer scrolls. */
fun TableLayout(square: Boolean = true, header: @Composable () -> Unit, board: @Composable () -> Unit, rest: @Composable ColumnScope.() -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    if (maxWidth >= 720.dp) Row(Modifier.fillMaxSize()) {
        if (square) BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().padding(8.dp), Alignment.Center) {
            Box(Modifier.size(minOf(maxWidth, maxHeight, 640.dp))) { board() }
        } else Box(Modifier.weight(1f).fillMaxHeight().padding(8.dp), Alignment.TopCenter) { board() }
        Column(Modifier.width(360.dp).fillMaxHeight().navigationBarsPadding().padding(12.dp), Arrangement.spacedBy(12.dp)) { header(); Spacer(Modifier.weight(1f)); rest() }
    } else Column(Modifier.fillMaxSize().navigationBarsPadding().padding(if (square) 8.dp else 16.dp, 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        header()
        Spacer(Modifier.weight(1f)) // spare height goes around the board, so that the controls stay near the thumb
        Box(Modifier.widthIn(max = 640.dp).fillMaxWidth().then(if (square) Modifier.aspectRatio(1f) else Modifier), Alignment.Center) { board() }
        Spacer(Modifier.weight(1f))
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = if (square) 8.dp else 0.dp), Arrangement.spacedBy(12.dp)) { rest() }
    }
}

/** Each game's own small drawing. [play] runs from 0 to 1 through a short scene of the game; at 1 it stands as always. [ground] is the colour behind it. */
@Composable
fun Emblem(kind: String, side: Dp, color: Color, ground: Color = Color.Transparent, play: () -> Float = { 1f }) = Canvas(Modifier.size(side)) {
    val p = play()
    val w = size.minDimension
    val line = Stroke(w * 0.06f)
    when (kind) {
        "ludo" -> {
            // The board from above: a yard in each corner, and between them four lanes of knots that meet at home.
            val from = w * 0.11f
            val cell = (w - 2 * from) / 15f
            val yard = cell * 6
            val pen = w * 0.04f
            for (k in 0 until 4) {
                val at = Offset(from + if (k == 1 || k == 2) cell * 9 else 0f, from + if (k < 2) cell * 9 else 0f)
                drawRoundRect(color.copy(alpha = 0.18f), at, Size(yard, yard), CornerRadius(w * 0.06f))
                drawRoundRect(color, at + Offset(pen / 2, pen / 2), Size(yard - pen, yard - pen), CornerRadius(w * 0.05f), style = Stroke(pen))
                // In its scene one piece leaves its yard and comes back to it at the end.
                if (k > 0 || p >= 1f || p <= 0.04f) seatShape(k, at + Offset(yard / 2, yard / 2), w * 0.055f, color) else if (p > 0.9f) seatShape(k, at + Offset(yard / 2, yard / 2), w * 0.055f, color.copy(alpha = part(p, 0.9f, 1f)))
                rotate(k * 90f) { for (n in 0 until 5) drawCircle(color, w * 0.02f, center + Offset(0f, cell * (2.6f + n * 1.1f))) }
            }
            rotate(45f) { drawRoundRect(color, center - Offset(cell * 1.15f, cell * 1.15f), Size(cell * 2.3f, cell * 2.3f), CornerRadius(w * 0.02f)) }
            if (p in 0.04f..0.96f) {
                // It hops from knot to knot along its lane, and home rings.
                val way = listOf(Offset(from + yard / 2, from + cell * 9 + yard / 2)) + (4 downTo 0).map { center + Offset(0f, cell * (2.6f + it * 1.1f)) } + center
                val s = part(p, 0.04f, 0.74f) * (way.size - 1); val i = s.toInt().coerceAtMost(way.size - 2); val f = s - i
                val on = way[i] + (way[i + 1] - way[i]) * inOut(f.coerceIn(0f, 1f)) - Offset(0f, sin(PI.toFloat() * f.coerceIn(0f, 1f)) * w * 0.075f)
                val home = part(p, 0.74f, 0.96f)
                if (home < 1f) { drawCircle(ground, w * 0.1f * (1 - home), on); seatShape(0, on, w * 0.07f * (1 - home), color) }
                if (home > 0f) for (n in 0..1) drawCircle(color.copy(alpha = (1 - home) * 0.8f), w * (0.12f + 0.12f * n + 0.22f * out3(home)), center, style = Stroke(w * 0.02f))
            }
        }
        "words" -> hushwordEmblem(color, p)
        "beads" -> beadfallEmblem(color, p)
        "carrom" -> rosewoodEmblem(color, ground, p)
        "pairs" -> twofoldEmblem(color, ground, p)
        "boxes" -> hemlineEmblem(color, p)
        // Three cards of a hand, the middle one in front. What lies behind a card is not seen through it, and each shows its sign where it is free.
        "vannam" -> drawIntoCanvas { on ->
            on.saveLayer(Rect(-w * 0.2f, -w * 0.2f, w * 1.2f, w * 1.2f), Paint())
            for (i in listOf(0, 2, 1)) {
                // The hand closes, opens again, and the middle card is held up.
                val open = if (p >= 1f) 1f else if (p < 0.24f) 1f - inOut(part(p, 0f, 0.24f)) else settle(part(p, 0.3f, 0.56f))
                val held = if (i == 1) sin(PI.toFloat() * part(p, 0.62f, 0.98f)) * w * 0.13f else 0f
                rotate((i - 1) * 22f * open, Offset(w / 2, w)) {
                    val at = Offset(w * 0.32f, w * 0.18f - held)
                    val card = Size(w * 0.36f, w * 0.54f)
                    val air = w * 0.05f // half the line, and a little room beside it
                    drawRoundRect(Color.Black, at - Offset(air, air), Size(card.width + 2 * air, card.height + 2 * air), CornerRadius(w * 0.06f + air), blendMode = BlendMode.Clear)
                    drawRoundRect(color.copy(alpha = 0.18f), at, card, CornerRadius(w * 0.06f))
                    drawRoundRect(color, at, card, CornerRadius(w * 0.06f), line)
                    if (i == 1) seatShape(2, Offset(w * 0.5f, w * 0.42f - held), w * 0.08f, color)
                    else seatShape(if (i == 0) 1 else 0, Offset(w * (0.5f + (i - 1) * 0.065f), w * 0.33f), w * 0.052f, color) // a square and a round: turned, a diamond would look like the square
                }
            }
            on.restore()
        }
        else -> drawCircle(color, w * 0.3f, style = line)
    }
}
