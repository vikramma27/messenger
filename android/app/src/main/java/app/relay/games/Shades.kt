package app.relay.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Dyed
import app.relay.ui.Motion
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Tap
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.cloth
import app.relay.ui.haptics
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import app.relay.core.Room as Table

// Shades: a card table of woad cloth. The others sit along the far edge with their hands face down, the draw pile
// and the played pile lie in the middle inside a thread that shows which way the turn goes, your hand is fanned
// at your edge. Every card that moves flies: dealt, played, drawn, given as a penalty, gathered at the end.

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

private val CARD = RoundedCornerShape(10.dp)

/** A card of paper with a dyed band round its face: big number, small corner signs, the suit shape woven into the middle. */
@Composable
private fun CardFace(card: PlayCard, width: Dp, modifier: Modifier = Modifier) {
    val suit = suitIds.indexOf(card.suit)
    val suits = Ui.c.players
    val ink = if (suit >= 0) suits[suit] else Ui.c.text
    val paper = if (Ui.c.dark) Color(0xFFF4F0E8) else Ui.c.surface
    val density = LocalDensity.current
    Box(modifier.size(width, width * 1.5f).clip(CARD).background(paper).border(1.dp, Color.Black.copy(alpha = 0.16f), CARD), Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val line = Stroke(w * 0.06f)
            // The band: a frame of the suit's dye, and a fine running stitch inside it.
            val band = w * 0.075f
            drawRoundRect(if (suit >= 0) ink else Color(0xFF2B2A28), Offset(band * 0.5f, band * 0.5f), Size(w - band, h - band), CornerRadius(w * 0.1f), style = Stroke(band))
            drawRoundRect(Color.White.copy(alpha = 0.6f), Offset(band * 0.5f, band * 0.5f), Size(w - band, h - band), CornerRadius(w * 0.1f), style = Stroke(w * 0.012f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(w * 0.05f, w * 0.035f))))
            if (suit >= 0) {
                if (card.kind == "num") suitShape(suit, center, w * 0.36f, ink.copy(alpha = 0.13f))
                suitShape(suit, Offset(w * 0.22f, w * 0.24f), w * 0.075f, ink)
                suitShape(suit, Offset(w * 0.78f, h - w * 0.24f), w * 0.075f, ink)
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
                    val r = w * 0.3f
                    listOf(-1f to -1f, 1f to -1f, -1f to 1f, 1f to 1f).forEachIndexed { i, (x, y) ->
                        drawArc(suits[i], when (i) { 0 -> 180f; 1 -> 270f; 2 -> 90f; else -> 0f }, 90f, true, center - Offset(r, r), Size(r * 2, r * 2))
                        suitShape(i, center + Offset(x, y) * (r * 0.45f), r * 0.17f, Color.White)
                    }
                    drawCircle(paper, r * 0.28f, center)
                }
            }
        }
        val word = when (card.kind) { "num" -> "${card.value}"; "take2" -> "+2"; "any4" -> "+4"; else -> "" }
        if (word.isNotEmpty()) {
            val number = card.kind == "num"
            val size = with(density) { (width * if (number) 0.5f else 0.22f).toSp() }
            Text(word, Modifier.align(if (number) Alignment.Center else Alignment.BottomStart).padding(if (number) 0.dp else 8.dp), color = ink, style = Type.display.copy(fontSize = size, lineHeight = size * 1.2f))
        }
    }
}

/** The back: ink cloth with a lattice of threads and the knot of the app in the middle. */
@Composable
private fun CardBack(width: Dp, modifier: Modifier = Modifier) {
    val ink = if (Ui.c.dark) Color(0xFF2E2D44) else Color(0xFF26254A)
    Box(modifier.size(width, width * 1.5f).clip(CARD).background(ink).border(1.dp, Color.White.copy(alpha = 0.18f), CARD)) {
        Spacer2(Modifier.fillMaxSize().drawWithCache {
            val w = size.width; val h = size.height
            val lattice = Path().apply {
                var x = -h
                while (x < w + h) { moveTo(x, 0f); lineTo(x + h, h); moveTo(x + h, 0f); lineTo(x, h); x += w * 0.18f }
            }
            onDrawBehind {
                drawPath(lattice, Color.White.copy(alpha = 0.09f), style = Stroke(w * 0.025f))
                drawRoundRect(Color.White.copy(alpha = 0.35f), Offset(w * 0.08f, w * 0.08f), Size(w * 0.84f, h - w * 0.16f), CornerRadius(w * 0.08f), style = Stroke(w * 0.018f))
                drawCircle(ink, w * 0.2f, center)
                drawCircle(Color(0xFFE1715A), w * 0.13f, center, style = Stroke(w * 0.05f))
                drawCircle(Color(0xFFE1715A), w * 0.035f, center)
            }
        })
    }
}

@Composable private fun Spacer2(modifier: Modifier) = Box(modifier)

// ---- the timing of one act

private enum class Fly { PLAY, DRAW, PENALTY, CATCH, GATHER, DEAL, SHUFFLE }

/** One card in the air: from a seat (-2 the draw pile, -3 the played pile) to another, between two moments. */
private class Flight(val kind: Fly, val from: Int, val to: Int, val at: Long, val ms: Long, val card: PlayCard?, val turn: Float)

private class ShadesPlan(t: Table) {
    val flights = ArrayList<Flight>()
    val beats = ArrayList<Beat>()
    var length = 0L
    var reverseAt = -1L; var skipAt = -1L; var skipped = -1; var floodAt = -1L; var flood = -1
    var lastAt = -1L; var lastSeat = -1; var lassoAt = -1L; var catcher = -1; var target = -1
    var stampAt = -1L; var stamped = -1; var stamp = ""
    var winAt = -1L; var winner = -1

    init {
        val g = t.game
        val me = t.you
        val order = g?.objs("players").orEmpty().filter { !it.flag("out") }.map { it.int("seat") }
        var dir = g?.int("dir", 1) ?: 1
        var x = 0L
        val events = t.events.orEmpty()
        if (events.any { it.type == "reverse" }) dir = -dir // the order before the act
        fun after(seat: Int, d: Int): Int { val i = order.indexOf(seat); return if (i < 0 || order.isEmpty()) -1 else order[(i + d + order.size * 4) % order.size] }
        for (e in events) when (e.type) {
            "play" -> {
                val card = e.d.obj("card")?.let(::PlayCard)
                flights += Flight(Fly.PLAY, e.seat, -3, x, 420, card, ((card?.id ?: 0) % 7 - 3) * 4f)
                beats += Beat(x + 380, R.raw.bead, 1.7f, 0.5f)
                if (card?.kind == "pause") { skipAt = x + 360; skipped = after(e.seat, dir); beats += Beat(x + 420, R.raw.pluck, 0.6f, 0.6f) }
                if (card != null && card.suit.isEmpty()) { floodAt = x + 380; flood = suitIds.indexOf(e.d.str("suit")); beats += Beat(x + 420, R.raw.pluck, 1.12f, 0.5f) }
                x += 420
            }
            "draw" -> {
                val n = e.d.int("count", 1).coerceIn(1, 8)
                for (k in 0 until n) flights += Flight(Fly.DRAW, -2, e.seat, x + k * 90, 380, null, 0f)
                beats += Beat(x + 340, R.raw.pluck, 2f, 0.25f)
                x += 380 + 90L * (n - 1)
            }
            "penalty" -> {
                val n = e.d.int("count", 2).coerceIn(1, 8)
                stampAt = x; stamped = e.seat; stamp = "+$n"
                for (k in 0 until n) { flights += Flight(Fly.PENALTY, -2, e.seat, x + 120 + k * 80, 340, null, 0f); beats += Beat(x + 440 + k * 80, R.raw.bead, 1.4f + 0.1f * k, 0.35f) }
                if (e.seat == me) beats += Beat(x + 120, R.raw.pluck, 0.56f, 0.6f, Tap.ERROR)
                x += 460 + 80L * (n - 1)
            }
            "reverse" -> { reverseAt = x; beats += Beat(x, R.raw.pluck, 1f, 0.5f); beats += Beat(x + 220, R.raw.pluck, 0.75f, 0.5f); x += 520 }
            "last" -> { lastAt = x; lastSeat = e.seat; beats += Beat(x, R.raw.pluck, 1.5f, 0.6f, if (e.seat == me) Tap.LOCK else null); x += 320 }
            "catch" -> {
                lassoAt = x; catcher = e.seat; target = e.d.int("target")
                val n = e.d.int("count", 2).coerceIn(1, 8)
                beats += Beat(x, R.raw.pluck, 0.56f, 0.7f, if (target == me) Tap.THRESHOLD else null)
                for (k in 0 until n) flights += Flight(Fly.CATCH, -2, target, x + 300 + k * 80, 340, null, 0f)
                x += 640 + 80L * (n - 1)
            }
            "reshuffle" -> { flights += Flight(Fly.SHUFFLE, -3, -2, x, 520, null, 0f); beats += Beat(x, R.raw.dice, 1.4f, 0.5f); x += 520 }
            "pass" -> x += 160
            "forfeit" -> x += 300
            "gameOver" -> {
                winAt = x; winner = t.game?.obj("result")?.int("winner") ?: e.seat
                for (k in 0 until 4) flights += Flight(Fly.GATHER, -3, winner, x + 200 + k * 70, 520, null, 0f)
                beats += Beat(x + 200, if (winner == me) R.raw.won else R.raw.ended, tap = if (winner == me) Tap.LOCK else null)
                x += 1100
            }
        }
        // The deal: a new table, no card played yet. Seven to everybody, round the table.
        if (events.isEmpty() && g != null && g.int("discardCount", 0) <= 1 && g.str("phase") != "over" && order.isNotEmpty()) {
            val cards = 7 * order.size
            val gap = (1000L / cards).coerceIn(22L, 60L)
            for (k in 0 until cards) flights += Flight(Fly.DEAL, -2, order[k % order.size], k * gap, 300, null, 0f)
            for (k in 0 until cards step 3) beats += Beat(k * gap + 260, R.raw.pluck, 2.2f, 0.18f)
            x = cards * gap + 320
        }
        length = x
    }
    val dealing get() = flights.isNotEmpty() && flights[0].kind == Fly.DEAL
}

fun shadesScript(t: Table): Script = ShadesPlan(t).let { Script(it.length, it.beats) }

@Composable
fun Shades(t: Table, names: List<String>, busy: Boolean, send: (JsonObject) -> Unit, header: @Composable () -> Unit) {
    val game = t.game ?: return
    val reel = reelFor(t)
    val act = reel.act
    val shown = act.game ?: game
    val plan = remember(act.id, act.rev) { ShadesPlan(act) }
    val legal = game.objs("legal")
    val plays = legal.filter { it.str("type") == "play" }.associateBy { it.int("card") }
    val hand = game.objs("hand").map(::PlayCard)
    val top = shown.obj("top")?.let(::PlayCard)
    val turn = game.int("turn")
    val drawn = game.int("drawn")
    val suit = suitIds.indexOf(shown.str("suit"))
    val drawCount = shown.int("drawCount", 0)
    val still = Ui.still
    val tap = haptics()
    val c = Ui.c
    val me = t.you
    fun can(type: String) = legal.any { it.str("type") == type }

    var armed by remember(hand.size) { mutableStateOf(false) }
    var choosing by remember(t.rev) { mutableStateOf<Int?>(null) }

    fun play(card: Int, colour: String?) {
        val entry = plays[card] ?: return
        reel.skip()
        tap.play(Tap.SEND)
        send(action("play") {
            put("card", card)
            if (colour != null) put("suit", colour)
            put("last", armed && entry.flag("leavesOne"))
        })
    }

    // The last few cards played, so that the pile looks like a pile and not like one card.
    val pile = remember(t.id) { ArrayList<PlayCard>() }
    remember(act.rev) {
        act.events.orEmpty().filter { it.type == "play" }.mapNotNull { it.d.obj("card")?.let(::PlayCard) }.forEach { if (pile.none { p -> p.id == it.id }) pile += it }
        if (act.events.orEmpty().any { it.type == "reshuffle" }) pile.retainAll { it.id == top?.id }
        if (top != null && pile.none { it.id == top.id }) pile += top
        while (pile.size > 4) pile.removeAt(0)
        0
    }
    val players = shown.objs("players")
    val others = run {
        val order = players.map { it.int("seat") }
        val i = order.indexOf(me).coerceAtLeast(0)
        (1 until order.size).map { order[(i + it) % order.size] }.let { if (me < 0) order else it }
    }
    val shownTurn = if (reel.playing) (act.events?.firstOrNull { it.seat >= 0 }?.seat ?: shown.int("turn")) else shown.int("turn")

    TableLayout(square = false, header = header, board = {
        Dyed(gameDye("vannam")) {
            BoxWithConstraints(Modifier.fillMaxWidth().widthIn(max = 640.dp).height(if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 360) 280.dp else 320.dp).clip(Shape.l).cloth(Ui.dye.cloth)) {
                val w = maxWidth; val h = maxHeight
                val on = Ui.dye.onCloth
                val cardW = if (w < 360.dp) 64.dp else 76.dp
                val density = LocalDensity.current
                // Where everything sits, in dp from the top left.
                val seatAt = remember(others, w, h) { others.mapIndexed { i, s -> s to Offset(((i + 0.5f) / others.size) * w.value, 46f + 14f * (1 - sin(PI.toFloat() * (i + 0.5f) / others.size))) }.toMap() }
                val drawPileAt = Offset(w.value * 0.5f - cardW.value * 0.78f, h.value * 0.6f)
                val playedAt = Offset(w.value * 0.5f + cardW.value * 0.78f, h.value * 0.6f)
                fun place(seat: Int): Offset = when (seat) { -2 -> drawPileAt; -3 -> playedAt; me -> Offset(w.value * 0.5f, h.value + 70f); else -> seatAt[seat] ?: Offset(w.value * 0.5f, -40f) }

                // The thread round the piles: arrows the way the turn goes, turning over when the order reverses.
                val dir = shown.int("dir", 1)
                Box(Modifier.fillMaxSize().drawWithCache {
                    val cx = playedAt.x.dp.toPx() * 0.5f + drawPileAt.x.dp.toPx() * 0.5f; val cy = drawPileAt.y.dp.toPx()
                    val rx = cardW.toPx() * 1.95f; val ry = cardW.toPx() * 1.25f
                    val thread = Stroke(1.6f.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
                    val halo = Stroke(3.dp.toPx())
                    onDrawBehind {
                        val ms = reel.ms
                        drawOval(on.copy(alpha = 0.32f), Offset(cx - rx, cy - ry), Size(2 * rx, 2 * ry), style = thread)
                        val flip = if (ms != REST && plan.reverseAt >= 0) span(ms, plan.reverseAt, plan.reverseAt + 520) else 1f
                        val way = if (flip < 0.5f) -dir else dir
                        val grow = abs(cos(PI.toFloat() * flip))
                        val spin = (if (ms != REST && plan.reverseAt >= 0) out3(flip) * PI.toFloat() else 0f)
                        for (k in 0 until 3) {
                            val a = k * 2 * PI.toFloat() / 3 + 0.5f + spin * way
                            val p = Offset(cx + rx * cos(a), cy + ry * sin(a))
                            val tng = Offset(-rx * sin(a), ry * cos(a)).let { it / it.getDistance() } * way.toFloat()
                            val n = Offset(-tng.y, tng.x)
                            val s = 6.dp.toPx() * grow
                            drawLine(on.copy(alpha = 0.8f), p, p - tng * s + n * s * 0.8f, 2.dp.toPx(), StrokeCap.Round)
                            drawLine(on.copy(alpha = 0.8f), p, p - tng * s - n * s * 0.8f, 2.dp.toPx(), StrokeCap.Round)
                        }
                        // The colour in force: a ring of light round the played pile; a wild card floods the cloth with it.
                        val inForce = if (suit >= 0) c.players[suit] else on
                        val pc = Offset(playedAt.x.dp.toPx(), playedAt.y.dp.toPx())
                        drawCircle(inForce.copy(alpha = 0.9f), cardW.toPx() * 1.02f, pc, style = halo)
                        if (ms != REST && plan.floodAt >= 0 && plan.flood >= 0) {
                            val f = span(ms, plan.floodAt, plan.floodAt + 620)
                            if (f > 0f && f < 1f) drawCircle(c.players[plan.flood].copy(alpha = 0.45f * (1 - f)), size.maxDimension * out3(f), pc)
                        }
                        // Turn: a thread from the middle to whoever plays now.
                        if (shownTurn >= 0) {
                            val to = place(shownTurn).let { Offset(it.x.dp.toPx(), (if (shownTurn == me) size.height else it.y.dp.toPx() + 30.dp.toPx())) }
                            drawLine(on.copy(alpha = 0.55f), Offset(cx, cy - ry), to, 2.dp.toPx(), StrokeCap.Round)
                            drawCircle(on, 3.5f.dp.toPx(), to)
                        }
                        // Caught: a thread thrown from the catcher to the one who forgot to call.
                        if (ms != REST && plan.lassoAt >= 0) {
                            val f = span(ms, plan.lassoAt, plan.lassoAt + 300)
                            val a = place(plan.catcher).let { Offset(it.x.dp.toPx(), it.y.dp.toPx()) }; val b = place(plan.target).let { Offset(it.x.dp.toPx(), it.y.dp.toPx()) }
                            if (f > 0f) drawLine(c.warn, a, a + (b - a) * out3(f), 3.dp.toPx(), StrokeCap.Round)
                        }
                    }
                })

                // The others: their hands face down, a mark and a name, how many cards.
                for (s in others) {
                    val p = players.firstOrNull { it.int("seat") == s } ?: continue
                    val at = seatAt[s] ?: continue
                    val count = p.int("count", 0)
                    val bw = (w.value / others.size).coerceAtMost(120f)
                    Column(
                        Modifier.offset((at.x - bw / 2).dp, (at.y - 40f).dp).width(bw.dp)
                            .semantics(mergeDescendants = true) { contentDescription = "${nameAt(names, s)}, ${shapeNames[s % 6]}, ${if (count == 1) "1 card" else "$count cards"}" + (if (p.flag("last")) ", called last card" else "") + (if (s == shownTurn) ", playing now" else "") + t.presence(s).let { if (it.isEmpty()) "" else ", $it" } },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Fan(count, s == shownTurn, on, reel, plan, s)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(Modifier.clip(Shape.full).background(c.surface).padding(3.dp)) { Mark(s, 12.dp) }
                            Say(nameAt(names, s), Type.labelSmall, color = on, lines = 1)
                        }
                        Say((if (count == 1) "1 card" else "$count cards") + t.presence(s).let { if (it.isEmpty()) "" else " · $it" }, Type.caption, color = on.copy(alpha = 0.8f), lines = 1)
                        if (p.flag("last") || p.flag("catchable")) Say(if (p.flag("catchable")) "Did not call it" else "Last card", Type.captionBold, Modifier.clip(Shape.full).background(if (p.flag("catchable")) c.warn else c.surface).padding(horizontal = 6.dp), if (p.flag("catchable")) c.onInk else c.text, lines = 1)
                    }
                }

                // The draw pile: a few backs, the top one slightly off.
                Box(Modifier.offset((drawPileAt.x - cardW.value / 2).dp, (drawPileAt.y - cardW.value * 0.75f).dp)) {
                    for (k in 2 downTo 0) if (drawCount > k) CardBack(cardW, Modifier.offset((k * 1.5f).dp, (k * -1.5f).dp))
                    if (can("draw") && !busy) Box(Modifier.size(cardW, cardW * 1.5f).clickable(role = Role.Button, onClickLabel = "Draw a card") { reel.skip(); send(action("draw")) }.semantics { contentDescription = "Draw pile, $drawCount cards" })
                    else Box(Modifier.size(cardW, cardW * 1.5f).semantics { contentDescription = "Draw pile, $drawCount cards" })
                }
                Say("$drawCount left", Type.caption, Modifier.offset((drawPileAt.x - 30f).dp, (drawPileAt.y + cardW.value * 0.8f).dp).width(60.dp), on, lines = 1, align = androidx.compose.ui.text.style.TextAlign.Center)
                // The played pile: the last cards at their own small angles, the top one on top.
                Box(Modifier.offset((playedAt.x - cardW.value / 2).dp, (playedAt.y - cardW.value * 0.75f).dp)) {
                    val landing = plan.flights.lastOrNull { it.kind == Fly.PLAY }
                    pile.forEachIndexed { i, card ->
                        val isTop = i == pile.lastIndex
                        val angle = ((card.id * 37) % 17 - 8).toFloat()
                        CardFace(card, cardW, Modifier.graphicsLayer {
                            rotationZ = angle
                            // The card that flies in is drawn by its flight until it lands.
                            alpha = if (isTop && landing != null && reel.ms != REST && reel.ms < landing.at + landing.ms) 0f else 1f
                        }.then(if (isTop) Modifier.clearAndSetSemantics { contentDescription = "Top card: ${card.name}" } else Modifier.clearAndSetSemantics { }))
                    }
                }
                Row(Modifier.offset(0.dp, (playedAt.y + cardW.value * 0.8f).dp).fillMaxWidth().padding(horizontal = 12.dp), Arrangement.Center, Alignment.CenterVertically) {
                    if (suit >= 0) Box(Modifier.clip(Shape.full).background(c.surface).padding(4.dp)) { SuitMark(suit, 16.dp) }
                    Say("  ${suitName(shown.str("suit"))} · ${if (dir == 1) "clockwise" else "turned around"}", Type.labelSmall, color = on, lines = 1)
                }

                // Everything that flies in this act.
                for (f in plan.flights) {
                    val a = place(f.from); val b = place(f.to)
                    val faceUp = f.card != null
                    val mine = f.to == me && (f.kind == Fly.DRAW || f.kind == Fly.PENALTY || f.kind == Fly.CATCH)
                    Box(Modifier.offset { IntOffset(with(density) { (a.x - cardW.value / 2).dp.roundToPx() }, with(density) { (a.y - cardW.value * 0.75f).dp.roundToPx() }) }.graphicsLayer {
                        val ms = reel.ms
                        val x = if (ms == REST) 1f else span(ms, f.at, f.at + f.ms)
                        alpha = if (ms == REST || x <= 0f || x >= 1f) 0f else 1f
                        val e = inOut(x)
                        translationX = ((b.x - a.x) * e).dp.toPx()
                        translationY = ((b.y - a.y) * e - sin(PI.toFloat() * x) * 36f).dp.toPx()
                        rotationZ = f.turn * e + (if (f.kind == Fly.GATHER || f.kind == Fly.SHUFFLE) 0f else (1 - e) * 10f)
                        val small = if (f.to >= 0 && f.to != me) 0.55f else 1f
                        val sc = if (f.from >= 0 && f.from != me) 0.55f + (1 - 0.55f) * e else 1f - (1 - small) * e
                        scaleX = sc * (if (faceUp || mine) abs(cos(PI.toFloat() * minOf(1f, x * 1.3f))).coerceAtLeast(0.02f) else 1f); scaleY = sc
                    }) {
                        // A face-up card shows its back for the first half of the flip; your own drawn card turns face up as it comes.
                        val face = f.card
                        CardBack(cardW, Modifier.graphicsLayer { val ms = reel.ms; val x = if (ms == REST) 1f else span(ms, f.at, f.at + f.ms); alpha = if ((face != null || mine) && x * 1.3f > 0.5f) 0f else 1f })
                        if (face != null) CardFace(face, cardW, Modifier.graphicsLayer { val ms = reel.ms; val x = if (ms == REST) 1f else span(ms, f.at, f.at + f.ms); alpha = if (x * 1.3f > 0.5f) 1f else 0f })
                        else if (mine) Box(Modifier.size(cardW, cardW * 1.5f).clip(CARD).background(Color(0xFFF4F0E8)).graphicsLayer { val ms = reel.ms; val x = if (ms == REST) 1f else span(ms, f.at, f.at + f.ms); alpha = if (x * 1.3f > 0.5f) 1f else 0f })
                    }
                }
                // Skip: a ring with a stroke through it stamps the one who misses a turn. Penalties: "+2" over the one who draws.
                Stamp(reel, plan.skipAt, plan.skipped.let { if (it < 0) null else place(it) }, null, c.danger)
                Stamp(reel, plan.stampAt, plan.stamped.let { if (it < 0) null else place(it).let { p -> if (plan.stamped == me) Offset(p.x, h.value - 40f) else p } }, plan.stamp, c.danger)
                Stamp(reel, plan.lastAt, plan.lastSeat.let { if (it < 0) null else place(it).let { p -> if (plan.lastSeat == me) Offset(p.x, h.value - 40f) else p } }, "Last card!", c.ink)
                if (plan.winAt >= 0) Stamp(reel, plan.winAt + 200, place(plan.winner).let { p -> if (plan.winner == me) Offset(p.x, h.value - 50f) else p }, "Out of cards", c.success, long = true)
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
        }.forEach { Say(it, Type.bodySmall, color = c.text2) }
        if (game.str("phase") == "drawn" && can("pass")) Say("You drew a card. Play it if it fits, or pass.", Type.bodySmall, color = c.text2)

        if (me >= 0 && hand.isNotEmpty()) Hand(hand, plays, drawn, turn == me, busy, reel, plan, me) { card -> if (plays[card.id]?.get("suits") != null) { choosing = card.id; tap.play(Tap.PICK) } else play(card.id, null) }

        if (plays.values.any { it.flag("leavesOne") }) {
            Button("Last card!", kind = if (armed) Btn.PRIMARY else Btn.TONAL) { armed = !armed; tap.play(if (armed) Tap.LOCK else Tap.PICK) }
            Say(if (armed) "It is called with your next card." else "Press it before you play your second to last card.", Type.bodySmall, color = c.text2)
        }
        if (can("call")) Button("Last card!", kind = Btn.TONAL, enabled = !busy) { send(action("call")) }
        legal.filter { it.str("type") == "catch" }.forEach { e ->
            val seat = e.int("seat")
            Button("Catch ${within(nameAt(names, seat))}", kind = Btn.TONAL, enabled = !busy) { send(action("catch") { put("seat", seat) }) }
        }
        if (can("draw")) Button("Draw a card", kind = Btn.TONAL, enabled = !busy) { reel.skip(); send(action("draw")) }
        if (can("pass")) Button("Pass", kind = Btn.TONAL, enabled = !busy) { send(action("pass")) }

        // A wild card: the four colours open round it, and the chosen one is played.
        val wild = choosing
        if (wild != null) {
            val offered = (plays[wild]?.get("suits") as? kotlinx.serialization.json.JsonArray)?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }.orEmpty().sortedBy { suitIds.indexOf(it) }
            val open = remember(wild) { Animatable(if (still) 1f else 0f) }
            LaunchedEffect(wild) { open.animateTo(1f, Motion.tie(still)) }
            Column(Modifier.fillMaxWidth().clip(Shape.l).background(c.surface).border(1.dp, c.ink, Shape.l).padding(12.dp), Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Say("Choose a colour", Type.titleSmall, Modifier.weight(1f))
                    Button("Not now", kind = Btn.TEXT, small = true) { choosing = null }
                }
                offered.chunked(2).forEachIndexed { row, pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEachIndexed { col, colour ->
                            val k = suitIds.indexOf(colour)
                            val n = row * 2 + col
                            Row(
                                Modifier.weight(1f).heightIn(min = 56.dp).graphicsLayer { val o = ((open.value - n * 0.08f) / 0.76f).coerceIn(0f, 1.2f); scaleX = 0.6f + 0.4f * o; scaleY = 0.6f + 0.4f * o; alpha = o.coerceIn(0f, 1f) }
                                    .clip(Shape.m).background(c.players[k.coerceIn(0, 3)]).clickable(role = Role.Button) { choosing = null; play(wild, colour) }.padding(horizontal = 14.dp),
                                Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
                            ) {
                                Box(Modifier.clip(Shape.full).background(Color.White).padding(4.dp)) { SuitMark(k, 18.dp) }
                                Say(suitName(colour), Type.label, color = Color.White)
                            }
                        }
                        if (pair.size == 1) Box(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** Somebody's hand, face down, fanned a little more the more cards there are; it lifts while they play. */
@Composable
private fun Fan(count: Int, active: Boolean, on: Color, reel: Reel, plan: ShadesPlan, seat: Int) {
    val lift = remember { Animatable(0f) }
    LaunchedEffect(active) { lift.animateTo(if (active) 1f else 0f, Motion.soft()) }
    val back = if (Ui.c.dark) Color(0xFF2E2D44) else Color(0xFF26254A)
    Canvas(Modifier.size(64.dp, 34.dp)) {
        val ms = reel.ms
        val shown = if (ms != REST && plan.dealing) plan.flights.count { it.to == seat && ms >= it.at + it.ms } else count
        val n = shown.coerceIn(0, 9)
        val cw = 14.dp.toPx(); val ch = 21.dp.toPx()
        val up = lift.value * 5.dp.toPx()
        for (i in 0 until n) {
            val a = if (n == 1) 0f else (i - (n - 1) / 2f) * (60f / n.coerceAtLeast(3))
            val o = Offset(size.width / 2, size.height - up + 4.dp.toPx())
            rotate(a, o) {
                drawRoundRect(back, Offset(o.x - cw / 2, o.y - ch), Size(cw, ch), CornerRadius(2.5f.dp.toPx()))
                drawRoundRect(Color.White.copy(alpha = 0.4f), Offset(o.x - cw / 2, o.y - ch), Size(cw, ch), CornerRadius(2.5f.dp.toPx()), style = Stroke(1.dp.toPx()))
            }
        }
        if (lift.value > 0.01f) drawLine(on.copy(alpha = lift.value), Offset(size.width * 0.2f, size.height - 1.dp.toPx()), Offset(size.width * 0.8f, size.height - 1.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
    }
}

/** A word or a sign that lands over a place with a little overshoot and fades. */
@Composable
private fun Stamp(reel: Reel, at: Long, where: Offset?, word: String?, color: Color, long: Boolean = false) {
    if (at < 0 || where == null) return
    val span = if (long) 1100L else 620L
    Box(Modifier.offset((where.x - 60f).dp, (where.y - 26f).dp).size(120.dp, 52.dp).graphicsLayer {
        val ms = reel.ms
        val x = if (ms == REST) 1f else span(ms, at, at + span)
        alpha = if (x <= 0f || x >= 1f) 0f else (1f - ((x - 0.7f) / 0.3f).coerceIn(0f, 1f))
        val s = settle((x / 0.4f).coerceIn(0f, 1f))
        scaleX = 0.4f + 0.6f * s; scaleY = 0.4f + 0.6f * s
        rotationZ = -8f * (1 - s)
        transformOrigin = TransformOrigin.Center
    }, Alignment.Center) {
        if (word == null) Canvas(Modifier.size(44.dp)) {
            drawCircle(Color.White, size.minDimension / 2)
            drawCircle(color, size.minDimension * 0.36f, style = Stroke(4.dp.toPx()))
            drawLine(color, center + Offset(-size.width * 0.25f, size.height * 0.25f), center + Offset(size.width * 0.25f, -size.height * 0.25f), 4.dp.toPx(), StrokeCap.Round)
        } else Say(word, Type.titleSmall, Modifier.clip(Shape.full).background(color).padding(horizontal = 12.dp, vertical = 4.dp), Color.White, lines = 1)
    }
}

/** Your hand: fanned at your edge. Cards that may be played stand up; the one under your finger rises; new ones come in turning over. */
@Composable
private fun Hand(hand: List<PlayCard>, plays: Map<Int, JsonObject>, drawn: Int, mine: Boolean, busy: Boolean, reel: Reel, plan: ShadesPlan, me: Int, use: (PlayCard) -> Unit) {
    val c = Ui.c
    val still = Ui.still
    val known = remember { HashSet<Int>() }
    val fresh = hand.filter { it.id !in known }.map { it.id }.toSet().let { if (known.isEmpty()) emptySet() else it }
    LaunchedEffect(hand.map { it.id }) { known.clear(); hand.forEach { known += it.id } }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val full = maxWidth
        val cw = if (full < 360.dp) 58.dp else 64.dp
        val step = if (hand.size > 1) ((full - cw - 16.dp) / (hand.size - 1)).coerceIn(26.dp, 56.dp) else 0.dp
        val wide = cw + step * (hand.size - 1)
        Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Alignment.TopCenter) {
            Box(Modifier.width(maxOf(wide + 16.dp, full)).height(150.dp), Alignment.TopCenter) {
                if (mine) Canvas(Modifier.fillMaxWidth().height(4.dp)) { drawLine(c.ink, Offset(size.width * 0.2f, 2.dp.toPx()), Offset(size.width * 0.8f, 2.dp.toPx()), 2.dp.toPx(), StrokeCap.Round) }
                Box(Modifier.width(wide).height(150.dp)) {
                    hand.forEachIndexed { i, card ->
                        val entry = plays[card.id]
                        val center = (step * i + cw / 2 - wide / 2).value
                        val bend = (center / 600f).coerceIn(-0.2f, 0.2f)
                        val ready = entry != null && !busy
                        val press = remember { MutableInteractionSource() }
                        val pressed by press.collectIsPressedAsState()
                        val stand = remember { Animatable(0f) }
                        LaunchedEffect(entry != null, pressed) { stand.animateTo(if (pressed && ready) 2f else if (entry != null) 1f else 0f, Motion.snappy(still)) }
                        val come = remember(card.id) { Animatable(if (card.id in fresh && !still) 0f else 1f) }
                        LaunchedEffect(card.id) { if (come.value < 1f) come.animateTo(1f, tween(420)) }
                        val dimmed = mine && entry == null
                        CardFace(
                            card, cw,
                            Modifier.offset(x = step * i, y = (24f + 600f * (1f - cos(bend))).dp)
                                .graphicsLayer {
                                    val ms = reel.ms
                                    // The deal: the hand comes in one card after the other and then fans out.
                                    val dealt = if (ms != REST && plan.dealing) plan.flights.count { it.to == me && ms >= it.at + it.ms } else Int.MAX_VALUE
                                    val spread = if (ms != REST && plan.dealing) span(ms, plan.length - 320, plan.length).let(::settle) else 1f
                                    alpha = (if (i < dealt) 1f else 0f) * (if (dimmed) 0.55f else 1f)
                                    translationX = (1 - spread) * ((wide / 2 - cw / 2) - step * i).toPx()
                                    translationY = -stand.value * 10.dp.toPx() + (1 - come.value) * 90.dp.toPx()
                                    rotationZ = bend * 57.3f * spread
                                    rotationY = (1 - come.value) * 180f
                                    cameraDistance = 12f * density
                                }
                                .then(if (ready) Modifier.clickable(press, null, role = Role.Button, onClickLabel = "Play") { use(card) } else Modifier)
                                .clearAndSetSemantics {
                                    contentDescription = card.name + (if (card.id == drawn) ", just drawn" else "") + if (entry != null) ", can be played" else ""
                                    if (ready) onClick("Play") { use(card); true }
                                },
                        )
                    }
                }
            }
        }
    }
}

