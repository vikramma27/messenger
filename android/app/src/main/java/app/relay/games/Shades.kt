package app.relay.games

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Item
import app.relay.ui.Motion
import app.relay.ui.Dyed
import app.relay.ui.cloth
import app.relay.ui.Shape
import app.relay.ui.Say
import app.relay.ui.Sheet
import app.relay.ui.Type
import app.relay.ui.Ui
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put
import kotlin.math.cos

private val suitIds = listOf("neelam", "manjal", "pachai", "kaavi")
private val suitNames = listOf("Ink", "Marigold", "Leaf", "Rose")
private fun suitName(id: String) = suitNames.getOrNull(suitIds.indexOf(id)) ?: "Any"

private class PlayCard(val id: Int, val suit: String, val kind: String, val value: Int) {
    constructor(o: JsonObject) : this(o.int("id"), o.str("suit"), o.str("kind"), o.int("value", 0))

    val name: String get() = when (kind) {
        "num" -> "${suitName(suit)} $value"
        "pause" -> "${suitName(suit)} Skip"
        "turn" -> "${suitName(suit)} Turn-around"
        "take2" -> "${suitName(suit)} Draw two"
        "any4" -> "Any colour, draw four"
        else -> "Any colour"
    }
}

/** Ink is a ring; the other suits are a square, a triangle and a diamond. */
private fun DrawScope.suitShape(suit: Int, at: Offset, r: Float, color: Color) {
    if (suit == 0) drawCircle(color, r * 0.8f, at, style = Stroke(r * 0.45f)) else seatShape(suit, at, r, color)
}

@Composable
private fun SuitMark(suit: Int, side: Dp = 20.dp) {
    val color = Ui.c.players[suit.coerceIn(0, 3)]
    Canvas(Modifier.size(side)) { suitShape(suit, center, size.minDimension * 0.4f, color) }
}

@Composable
private fun CardFace(card: PlayCard, width: Dp, modifier: Modifier = Modifier) {
    val suit = suitIds.indexOf(card.suit)
    val suits = Ui.c.players
    val ink = if (suit >= 0) suits[suit] else Ui.c.text
    val shape = RoundedCornerShape(10.dp)
    val density = LocalDensity.current
    Box(modifier.size(width, width * 1.5f).clip(shape).background(Ui.c.surface).border(1.dp, Ui.c.lineStrong, shape), Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val line = Stroke(w * 0.06f)
            if (suit >= 0) {
                if (card.kind == "num") suitShape(suit, center, w * 0.36f, ink.copy(alpha = 0.14f))
                suitShape(suit, Offset(w * 0.17f, w * 0.17f), w * 0.09f, ink)
                suitShape(suit, Offset(w * 0.83f, h - w * 0.17f), w * 0.09f, ink)
            }
            when (card.kind) {
                "pause" -> {
                    drawCircle(ink, w * 0.25f, style = line)
                    drawLine(ink, center + Offset(-w * 0.18f, w * 0.18f), center + Offset(w * 0.18f, -w * 0.18f), w * 0.06f)
                }
                "turn" -> for (half in 0..1) {
                    val r = w * 0.24f
                    drawArc(ink, 200f + half * 180f, 130f, false, center - Offset(r, r), Size(r * 2, r * 2), style = line)
                    val tip = center + if (half == 0) Offset(r * 0.87f, -r * 0.5f) else Offset(-r * 0.87f, r * 0.5f)
                    val way = if (half == 0) 1f else -1f
                    drawLine(ink, tip, tip + Offset(0f, -w * 0.12f) * way, w * 0.06f)
                    drawLine(ink, tip, tip + Offset(-w * 0.12f, 0f) * way, w * 0.06f)
                }
                "take2" -> {
                    val small = Size(w * 0.26f, w * 0.36f)
                    drawRoundRect(ink, Offset(w * 0.26f, h * 0.26f), small, CornerRadius(w * 0.05f), line)
                    drawRoundRect(ink, Offset(w * 0.46f, h * 0.34f), small, CornerRadius(w * 0.05f), line)
                }
                "any", "any4" -> {
                    val r = w * 0.34f
                    drawCircle(ink, r, style = Stroke(w * 0.03f))
                    drawLine(ink, center - Offset(r, 0f), center + Offset(r, 0f), w * 0.02f)
                    drawLine(ink, center - Offset(0f, r), center + Offset(0f, r), w * 0.02f)
                    listOf(-1f to -1f, 1f to -1f, -1f to 1f, 1f to 1f).forEachIndexed { i, (x, y) ->
                        suitShape(i, center + Offset(x, y) * (r * 0.42f), r * 0.24f, suits[i])
                    }
                }
            }
        }
        val word = when (card.kind) { "num" -> "${card.value}"; "take2" -> "+2"; "any4" -> "+4"; else -> "" }
        if (word.isNotEmpty()) {
            val number = card.kind == "num"
            val size = with(density) { (width * if (number) 0.5f else 0.22f).toSp() }
            Text(word, Modifier.align(if (number) Alignment.Center else Alignment.BottomStart).padding(if (number) 0.dp else 6.dp), color = ink, style = Type.display.copy(fontSize = size, lineHeight = size * 1.2f))
        }
    }
}

@Composable
private fun CardBack(width: Dp, label: String, onClick: (() -> Unit)?) {
    val shape = RoundedCornerShape(10.dp)
    val on = Ui.c.onInk.copy(alpha = 0.15f)
    Canvas(
        Modifier.size(width, width * 1.5f).clip(shape).background(Ui.c.ink)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = "Draw a card", onClick = onClick) else Modifier)
            .semantics { contentDescription = label },
    ) { for (i in 1..4) drawCircle(on, size.width * 0.14f * i, style = Stroke(2.dp.toPx())) }
}

@Composable
fun Shades(t: app.relay.core.Room, names: List<String>, busy: Boolean, send: (JsonObject) -> Unit, header: @Composable () -> Unit) {
    val game = t.game ?: return
    val legal = game.objs("legal")
    val plays = legal.filter { it.str("type") == "play" }.associateBy { it.int("card") }
    val hand = game.objs("hand").map(::PlayCard)
    val top = game.obj("top")?.let(::PlayCard)
    val turn = game.int("turn")
    val drawn = game.int("drawn")
    val suit = suitIds.indexOf(game.str("suit"))
    val drawCount = game.int("drawCount", 0)
    val still = Ui.still
    fun can(type: String) = legal.any { it.str("type") == type }

    var armed by remember(hand.size) { mutableStateOf(false) }
    var choosing by remember(t.rev) { mutableStateOf<Int?>(null) }

    fun play(card: Int, colour: String?) {
        val entry = plays[card] ?: return
        send(action("play") {
            put("card", card)
            if (colour != null) put("suit", colour)
            put("last", armed && entry.flag("leavesOne"))
        })
    }

    var landed by remember(top?.id) { mutableStateOf(still || t.events.orEmpty().none { it.type == "play" }) }
    LaunchedEffect(top?.id) { landed = true }
    val size by androidx.compose.animation.core.animateFloatAsState(if (landed) 1f else 1.25f, Motion.medium(), label = "card")

    TableLayout(square = false, header = header, board = {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            SeatChips(game.objs("players").map { p ->
                val seat = p.int("seat")
                val count = p.int("count", 0)
                val note = listOf(
                    if (count == 1) "1 card" else "$count cards",
                    if (p.flag("catchable")) "Did not call it" else "",
                    t.presence(seat).ifEmpty { if (p.flag("out")) "Left" else "" },
                )
                SeatChip(seat, nameAt(names, seat), note.filter { it.isNotEmpty() }.joinToString(" · "), seat == turn)
            })
            Dyed(gameDye("vannam")) {
                Column(Modifier.fillMaxWidth().clip(Shape.l).cloth(Ui.dye.cloth).padding(vertical = 28.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
                    val on = Ui.dye.onCloth
                    Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CardBack(104.dp, "Draw pile, $drawCount cards", if (can("draw") && !busy) ({ send(action("draw")) }) else null)
                            Say("$drawCount left", Type.caption, Modifier.padding(top = 8.dp), on)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            if (top != null) CardFace(top, 104.dp, Modifier.scale(size).clearAndSetSemantics { contentDescription = "Top card: ${top.name}" })
                            Say("Top card", Type.caption, Modifier.padding(top = 8.dp), on)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (suit >= 0) Box(Modifier.clip(Shape.full).background(Ui.c.surface).padding(5.dp)) { SuitMark(suit) }
                        Say("Colour: ${suitName(game.str("suit"))}", Type.titleSmall, color = on)
                        Say(if (game.int("dir", 1) == 1) "Order: forward" else "Order: reversed", Type.bodySmall, color = on)
                    }
                }
            }
        }
    }) {
        Say(if (turn >= 0) turnWords(names, turn) else "Game over", Type.title)
        t.events.orEmpty().mapNotNull { e ->
            val who = nameAt(names, e.seat)
            when (e.type) {
                "play" -> e.d.obj("card")?.let { "$who played ${PlayCard(it).name}." + if (e.d.obj("card")?.str("suit") == "") " Colour is now ${suitName(e.d.str("suit"))}." else "" }
                "draw" -> if (e.seat == t.you && game.str("phase") == "drawn" && can("pass")) null else "$who drew a card." // said below
                "pass" -> "$who passed."
                "last" -> "$who called: last card."
                "reverse" -> "The order turned around."
                "penalty" -> "$who drew ${e.d.int("count")} cards and missed a turn."
                "catch" -> "$who caught ${within(nameAt(names, e.d.int("target")))}: ${e.d.int("count")} cards drawn."
                "reshuffle" -> "The pile was shuffled again."
                "forfeit" -> "$who left the game."
                else -> null
            }
        }.forEach { Say(it, Type.bodySmall, color = Ui.c.text2) }
        if (game.str("phase") == "drawn" && can("pass")) Say("You drew a card. Play it if it fits, or pass.", Type.bodySmall, color = Ui.c.text2)

        if (t.you >= 0 && hand.isNotEmpty()) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val full = maxWidth
                val card = 64.dp
                val step = if (hand.size > 1) ((full - card - 16.dp) / (hand.size - 1)).coerceIn(30.dp, 56.dp) else 0.dp
                val wide = card + step * (hand.size - 1)
                Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Alignment.TopCenter) {
                    Box(Modifier.width(maxOf(wide + 16.dp, full)).height(140.dp), Alignment.TopCenter) {
                        Box(Modifier.width(wide).height(140.dp)) {
                            hand.forEachIndexed { i, c ->
                                val entry = plays[c.id]
                                val away = (step * i + card / 2 - wide / 2).value
                                val bend = (away / 600f).coerceIn(-0.2f, 0.2f)
                                val lift = if (entry != null) 12f else 0f
                                fun use() {
                                    if (entry?.get("suits") != null) choosing = c.id else play(c.id, null)
                                }
                                val ready = entry != null && !busy
                                CardFace(
                                    c, card,
                                    Modifier.offset(x = step * i, y = (20f - lift + 600f * (1f - cos(bend))).dp)
                                        .rotate(bend * 57.3f)
                                        .then(if (turn == t.you && entry == null) Modifier.background(Ui.c.bg, RoundedCornerShape(10.dp)).alpha(0.6f) else Modifier)
                                        .then(if (ready) Modifier.clickable(role = Role.Button, onClickLabel = "Play") { use() } else Modifier)
                                        .clearAndSetSemantics {
                                            contentDescription = c.name + (if (c.id == drawn) ", just drawn" else "") + if (entry != null) ", can be played" else ""
                                            if (ready) onClick("Play") { use(); true }
                                        },
                                )
                            }
                        }
                    }
                }
            }
        }

        if (plays.values.any { it.flag("leavesOne") }) {
            Button("Last card!", kind = if (armed) Btn.PRIMARY else Btn.TONAL) { armed = !armed }
            Say(if (armed) "It is called with your next card." else "Press it before you play your second to last card.", Type.bodySmall, color = Ui.c.text2)
        }
        if (can("call")) Button("Last card!", kind = Btn.TONAL, enabled = !busy) { send(action("call")) }
        legal.filter { it.str("type") == "catch" }.forEach { e ->
            val seat = e.int("seat")
            Button("Catch ${within(nameAt(names, seat))}", kind = Btn.TONAL, enabled = !busy) { send(action("catch") { put("seat", seat) }) }
        }
        if (can("draw")) Button("Draw a card", kind = Btn.TONAL, enabled = !busy) { send(action("draw")) }
        if (can("pass")) Button("Pass", kind = Btn.TONAL, enabled = !busy) { send(action("pass")) }
    }

    val wild = choosing
    if (wild != null) Sheet({ choosing = null }) {
        Say("Choose a colour", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        val offered = (plays[wild]?.get("suits") as? kotlinx.serialization.json.JsonArray)?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }.orEmpty()
        offered.sortedBy { suitIds.indexOf(it) }.forEach { colour ->
            Item(suitName(colour), end = { SuitMark(suitIds.indexOf(colour), 28.dp) }) {
                choosing = null
                play(wild, colour)
            }
        }
    }
}
