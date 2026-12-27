package app.relay.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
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
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.ui.Dyed
import app.relay.ui.Motion
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Tap
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.Whole
import app.relay.ui.cloth
import app.relay.ui.haptics
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import app.relay.core.Room as Table

// Shades: the dyer's table at night. A woad cloth lies under one lamp; the others sit round its far edge with
// their hands face down in real fans, the two piles lie in the middle inside a thread that shows the way of the
// turn, and my hand is fanned at my edge. The lamp follows the turn. At a turning point (a draw four, an X-ray,
// a gift, a trade, a catch, the last card) the camera leans in, the rest of the room darkens and a string sounds.
// The opening brings the lamp up and deals; the finale gathers the cards to the winner under the light.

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
        "xray" -> "${suitName(suit)} X-ray"
        "gift" -> "${suitName(suit)} Gift"
        "trade" -> "${suitName(suit)} Trade"
        "any4" -> "Any colour, draw four"
        else -> "Any colour"
    }
}

private fun cardsOf(o: JsonObject?, key: String): List<PlayCard> = o?.objs(key).orEmpty().map(::PlayCard)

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
private val SMALL_CARD = RoundedCornerShape(4.dp)
private val PAPER = Color(0xFFF4F0E8)
private val BACK_DAY = Color(0xFF26254A)
private val BACK_NIGHT = Color(0xFF2E2D44)
private val MADDER = Color(0xFFE1715A)

/** An almond eye with its pupil: the X-ray, and the mark on my cards that somebody knows. */
private fun DrawScope.eye(at: Offset, r: Float, color: Color, hole: Color, line: Float) {
    val p = Path().apply {
        moveTo(at.x - r, at.y)
        quadraticTo(at.x, at.y - r * 0.95f, at.x + r, at.y)
        quadraticTo(at.x, at.y + r * 0.95f, at.x - r, at.y)
        close()
    }
    drawPath(p, color, style = Stroke(line))
    drawCircle(color, r * 0.36f, at)
    drawCircle(hole, r * 0.12f, at + Offset(-r * 0.12f, -r * 0.12f))
}

/** A card of paper with a dyed band round its face: big number, small corner signs, the suit shape woven into the middle. [glass]: 0..1, the X-ray light on it. */
@Composable
private fun CardFace(card: PlayCard, width: Dp, modifier: Modifier = Modifier, glass: () -> Float = { 0f }) {
    val suit = suitIds.indexOf(card.suit)
    val suits = Ui.c.players
    val ink = if (suit >= 0) suits[suit] else Ui.c.text
    val paper = if (Ui.c.dark) PAPER else Ui.c.surface
    val density = LocalDensity.current
    val small = width < 44.dp
    val shape = if (small) SMALL_CARD else CARD
    Box(modifier.size(width, width * 1.5f).clip(shape).background(paper).border(1.dp, Color.Black.copy(alpha = 0.16f), shape), Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val line = Stroke(w * 0.06f)
            val band = w * 0.075f
            drawRoundRect(if (suit >= 0) ink else Color(0xFF2B2A28), Offset(band * 0.5f, band * 0.5f), Size(w - band, h - band), CornerRadius(w * 0.1f), style = Stroke(band))
            if (!small) drawRoundRect(Color.White.copy(alpha = 0.6f), Offset(band * 0.5f, band * 0.5f), Size(w - band, h - band), CornerRadius(w * 0.1f), style = Stroke(w * 0.012f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(w * 0.05f, w * 0.035f))))
            if (suit >= 0) {
                if (card.kind == "num") suitShape(suit, center, w * 0.36f, ink.copy(alpha = 0.13f))
                if (!small) {
                    suitShape(suit, Offset(w * 0.22f, w * 0.24f), w * 0.075f, ink)
                    suitShape(suit, Offset(w * 0.78f, h - w * 0.24f), w * 0.075f, ink)
                }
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
                    val sm = Size(w * 0.26f, w * 0.36f)
                    drawRoundRect(ink, Offset(w * 0.26f, h * 0.26f), sm, CornerRadius(w * 0.05f), line)
                    drawRoundRect(ink, Offset(w * 0.46f, h * 0.34f), sm, CornerRadius(w * 0.05f), line)
                }
                "xray" -> {
                    // A ray falls from the corner on an open eye.
                    val beam = Path().apply { moveTo(w * 0.12f, h * 0.08f); lineTo(w * 0.34f, h * 0.08f); lineTo(w * 0.86f, h * 0.56f); lineTo(w * 0.62f, h * 0.62f); close() }
                    drawPath(beam, ink.copy(alpha = 0.16f))
                    eye(center, w * 0.3f, ink, paper, w * 0.06f)
                }
                "gift" -> {
                    // A bundle of cloth tied with a bow.
                    val bw = w * 0.5f; val bh = w * 0.38f
                    val tl = Offset(center.x - bw / 2, center.y - bh / 2 + w * 0.06f)
                    drawRoundRect(ink.copy(alpha = 0.18f), tl, Size(bw, bh), CornerRadius(w * 0.05f))
                    drawRoundRect(ink, tl, Size(bw, bh), CornerRadius(w * 0.05f), style = line)
                    drawLine(ink, Offset(center.x, tl.y), Offset(center.x, tl.y + bh), w * 0.05f)
                    drawLine(ink, Offset(tl.x, tl.y + bh * 0.45f), Offset(tl.x + bw, tl.y + bh * 0.45f), w * 0.05f)
                    drawOval(ink, Offset(center.x - w * 0.17f, tl.y - w * 0.12f), Size(w * 0.16f, w * 0.12f), style = Stroke(w * 0.045f))
                    drawOval(ink, Offset(center.x + w * 0.01f, tl.y - w * 0.12f), Size(w * 0.16f, w * 0.12f), style = Stroke(w * 0.045f))
                }
                "trade" -> for (k in 0..1) {
                    // Two arrows passing each other: a whole hand goes and another comes.
                    val y = center.y + (if (k == 0) -1f else 1f) * w * 0.12f
                    val a = center.x - w * 0.24f; val b = center.x + w * 0.24f
                    drawLine(ink, Offset(a, y), Offset(b, y), w * 0.06f, StrokeCap.Round)
                    val tip = if (k == 0) Offset(b, y) else Offset(a, y)
                    val back = if (k == 0) -1f else 1f
                    drawLine(ink, tip, tip + Offset(back * w * 0.11f, -w * 0.09f), w * 0.06f, StrokeCap.Round)
                    drawLine(ink, tip, tip + Offset(back * w * 0.11f, w * 0.09f), w * 0.06f, StrokeCap.Round)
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
            // The X-ray light: the card turns to glass, with a sheen across it.
            val g = glass()
            if (g > 0f) {
                drawRect(Color.White.copy(alpha = 0.35f * g))
                val sheen = Path().apply { moveTo(w * (-0.2f + g), 0f); lineTo(w * (0.15f + g), 0f); lineTo(w * (-0.25f + g), h); lineTo(w * (-0.6f + g), h); close() }
                drawPath(sheen, Color.White.copy(alpha = 0.55f * g))
            }
        }
        val word = when (card.kind) { "num" -> "${card.value}"; "take2" -> "+2"; "any4" -> "+4"; "xray" -> "X-ray"; "gift" -> "Gift"; "trade" -> "Trade"; else -> "" }
        if (word.isNotEmpty()) {
            val number = card.kind == "num"
            val sz = with(density) { (width * if (number) 0.5f else if (word.length > 2) 0.17f else 0.22f).toSp() }
            if (number || !small) Text(word, Modifier.align(if (number) Alignment.Center else Alignment.BottomStart).padding(if (number) 0.dp else (width * 0.11f)), color = ink, style = Type.display.copy(fontSize = sz, lineHeight = sz * 1.2f), maxLines = 1)
        }
    }
}

/** The back: ink cloth with a lattice of threads and the knot of the app in the middle. [tied]: a gift, with a band across. */
@Composable
private fun CardBack(width: Dp, modifier: Modifier = Modifier, tied: Boolean = false) {
    val ink = if (Ui.c.dark) BACK_NIGHT else BACK_DAY
    val shape = if (width < 44.dp) SMALL_CARD else CARD
    Box(modifier.size(width, width * 1.5f).clip(shape).background(ink).border(1.dp, Color.White.copy(alpha = 0.18f), shape).drawWithCache {
        val w = size.width; val h = size.height
        val lattice = Path().apply {
            var x = -h
            while (x < w + h) { moveTo(x, 0f); lineTo(x + h, h); moveTo(x + h, 0f); lineTo(x, h); x += w * 0.18f }
        }
        onDrawBehind {
            drawPath(lattice, Color.White.copy(alpha = 0.09f), style = Stroke(w * 0.025f))
            drawRoundRect(Color.White.copy(alpha = 0.35f), Offset(w * 0.08f, w * 0.08f), Size(w * 0.84f, h - w * 0.16f), CornerRadius(w * 0.08f), style = Stroke(w * 0.018f))
            drawCircle(ink, w * 0.2f, center)
            drawCircle(MADDER, w * 0.13f, center, style = Stroke(w * 0.05f))
            drawCircle(MADDER, w * 0.035f, center)
            if (tied) {
                drawLine(MADDER, Offset(w / 2, 0f), Offset(w / 2, h), w * 0.09f)
                drawLine(MADDER, Offset(0f, h * 0.45f), Offset(w, h * 0.45f), w * 0.09f)
            }
        }
    })
}

// ---- the timing of one act

private enum class Fly { PLAY, DRAW, PENALTY, CATCH, GATHER, DEAL, SHUFFLE, GIFT, TRADE, FLIP }
private val ARRIVE = setOf(Fly.DEAL, Fly.DRAW, Fly.PENALTY, Fly.CATCH, Fly.GIFT, Fly.TRADE)
private val LEAVE = setOf(Fly.PLAY, Fly.GIFT, Fly.TRADE)

/** One card in the air: from a seat (-2 the draw pile, -3 the played pile) to another, between two moments. [arc]: how high it flies, dp. */
private class Flight(val kind: Fly, val from: Int, val to: Int, val at: Long, val ms: Long, val card: PlayCard?, val turn: Float, val arc: Float = 36f)

/** A word or sign over a seat. [tone]: 0 danger, 1 ink, 2 success, 3 warn. */
private class StampAt(val at: Long, val seat: Int, val word: String?, val tone: Int, val long: Boolean = false)

/** The X-ray: a ray from [from] sweeps the hand of [to]. */
private class Ray(val from: Int, val to: Int, val at: Long)

/** The camera leans towards a seat (-3: the middle) and the room darkens round it. */
private class Focus(val seat: Int, val at: Long, val ms: Long, val push: Float)

private const val SWEEP = 700L
/** The deal waits while the opening cloth of the stage lifts away. */
private const val OPENING_HOLD = 1300L
private const val GLASS = 200L
private const val TURN_OVER = 300L

private class ShadesPlan(t: Table) {
    val flights = ArrayList<Flight>()
    val beats = ArrayList<Beat>()
    val stamps = ArrayList<StampAt>()
    val rays = ArrayList<Ray>()
    val focus = ArrayList<Focus>()
    var length = 0L
    var reverseAt = -1L; var floodAt = -1L; var flood = -1
    var lassoAt = -1L; var catcher = -1; var target = -1
    var winAt = -1L; var winner = -1
    var lampUp = -1L
    var actor = -1

    init {
        val g = t.game
        val me = t.you
        val players = g?.objs("players").orEmpty()
        val order = players.filter { !it.flag("out") }.map { it.int("seat") }
        var dir = g?.int("dir", 1) ?: 1
        var x = 0L
        val events = t.events.orEmpty()
        if (events.any { it.type == "reverse" }) dir = -dir // the order before the act
        fun after(seat: Int, d: Int): Int { val i = order.indexOf(seat); return if (i < 0 || order.isEmpty()) -1 else order[(i + d + order.size * 4) % order.size] }
        fun count(seat: Int) = players.firstOrNull { it.int("seat") == seat }?.int("count", 0) ?: 0
        for (e in events) {
            val mine = e.seat == me
            if (e.seat >= 0 && actor < 0) actor = e.seat
            when (e.type) {
                "play" -> {
                    val card = e.d.obj("card")?.let(::PlayCard)
                    val lift = if (mine) 0L else 140L // their card rises from the fan before it flies
                    val fly = if (mine) 480L else 560L
                    flights += Flight(Fly.PLAY, e.seat, -3, x + lift, fly, card, ((card?.id ?: 0) % 7 - 3) * 4f, if (mine) 60f else 40f)
                    val land = x + lift + fly
                    beats += Beat(land - 30, R.raw.bead, 1.7f, 0.55f)
                    if (card?.kind == "pause") { stamps += StampAt(land, after(e.seat, dir), null, 0); beats += Beat(land + 40, R.raw.pluck, 0.6f, 0.6f) }
                    if (card != null && card.suit.isEmpty()) { floodAt = land; flood = suitIds.indexOf(e.d.str("suit")); beats += Beat(land + 40, R.raw.pluck, 1.12f, 0.5f) }
                    x = land + if (card?.kind == "pause") 320L else 60L
                }
                "draw" -> {
                    val n = e.d.int("count", 1).coerceIn(1, 8)
                    for (k in 0 until n) flights += Flight(Fly.DRAW, -2, e.seat, x + k * 120, 420, null, 0f)
                    beats += Beat(x + 380, R.raw.pluck, 2f, 0.25f)
                    x += 420 + 120L * (n - 1) + if (mine) 60 else 260
                }
                "penalty" -> {
                    val n = e.d.int("count", 2).coerceIn(1, 8)
                    stamps += StampAt(x, e.seat, "+$n", 0)
                    if (n >= 4) focus += Focus(e.seat, x, 600L + 110 * n, 0.035f)
                    for (k in 0 until n) { flights += Flight(Fly.PENALTY, -2, e.seat, x + 160 + k * 110, 400, null, 0f); beats += Beat(x + 520 + k * 110, R.raw.bead, 1.4f + 0.1f * k, 0.35f) }
                    beats += Beat(x + 60, R.raw.pluck, if (n >= 4) 0.5f else 0.62f, 0.6f, if (mine) Tap.ERROR else null)
                    x += 620 + 110L * (n - 1)
                }
                "reverse" -> { reverseAt = x; beats += Beat(x, R.raw.pluck, 1f, 0.5f); beats += Beat(x + 260, R.raw.pluck, 0.75f, 0.5f); x += 700 }
                "last" -> { stamps += StampAt(x, e.seat, "Last card!", 1); focus += Focus(e.seat, x, 700, 0.02f); beats += Beat(x, R.raw.pluck, 1.5f, 0.6f, if (mine) Tap.LOCK else null); x += 700 }
                "catch" -> {
                    lassoAt = x; catcher = e.seat; target = e.d.int("target")
                    val n = e.d.int("count", 2).coerceIn(1, 8)
                    focus += Focus(target, x, 800L + 90 * n, 0.03f)
                    beats += Beat(x, R.raw.pluck, 0.56f, 0.7f, if (target == me) Tap.THRESHOLD else null)
                    for (k in 0 until n) flights += Flight(Fly.CATCH, -2, target, x + 380 + k * 90, 380, null, 0f)
                    x += 820 + 90L * (n - 1)
                }
                "reshuffle" -> { flights += Flight(Fly.SHUFFLE, -3, -2, x, 560, null, 0f); beats += Beat(x, R.raw.dice, 1.4f, 0.5f); x += 620 }
                "pass" -> { stamps += StampAt(x, e.seat, "Pass", 1); beats += Beat(x, R.raw.pluck, 0.84f, 0.3f); x += 560 }
                "forfeit" -> { stamps += StampAt(x, e.seat, "Left", 3); x += 620 }
                "xray" -> {
                    val to = e.d.int("target")
                    rays += Ray(e.seat, to, x)
                    focus += Focus(to, x, SWEEP + GLASS + TURN_OVER + 200, 0.04f)
                    beats += Beat(x, R.raw.pluck, 2f, 0.45f, if (mine || to == me) Tap.LOCK else null)
                    beats += Beat(x + SWEEP + GLASS, R.raw.pluck, 1.5f, 0.55f)
                    x += SWEEP + GLASS + TURN_OVER + 200
                }
                "gift" -> {
                    val to = e.d.int("target")
                    flights += Flight(Fly.GIFT, e.seat, to, x + 120, 760, null, 8f, 70f)
                    focus += Focus(to, x, 1000, 0.03f)
                    beats += Beat(x + 120, R.raw.pluck, 1.33f, 0.45f)
                    beats += Beat(x + 880, R.raw.bead, 1.2f, 0.5f, if (to == me) Tap.LOCK else null)
                    x += 1000
                }
                "trade" -> {
                    val to = e.d.int("target")
                    // After the trade each hand is where the other was: what lies at [to] came from the player, and the other way.
                    val there = count(to).coerceIn(0, 10); val back = count(e.seat).coerceIn(0, 10)
                    for (k in 0 until there) flights += Flight(Fly.TRADE, e.seat, to, x + k * 45, 760, null, 6f, 60f)
                    for (k in 0 until back) flights += Flight(Fly.TRADE, to, e.seat, x + k * 45, 760, null, -6f, -40f)
                    val run = 760 + 45L * maxOf(there, back, 1)
                    focus += Focus(-3, x, run + 200, 0.03f)
                    beats += Beat(x, R.raw.pluck, 1.2f, 0.5f, if (mine || to == me) Tap.LOCK else null)
                    beats += Beat(x + 200, R.raw.pluck, 0.9f, 0.5f)
                    beats += Beat(x + run - 40, R.raw.bead, 1.1f, 0.5f)
                    x += run + 200
                }
                "gameOver" -> {
                    winAt = x; winner = g?.obj("result")?.int("winner") ?: e.seat
                    focus += Focus(winner, x, 1600, 0.05f)
                    // The cards gather to the winner; my own place is inside the table's edge, above my (empty) hand.
                    for (k in 0 until 5) flights += Flight(Fly.GATHER, -3, if (winner == me) -4 else winner, x + 260 + k * 80, 560, null, 0f, 24f)
                    stamps += StampAt(x + 200, winner, "Out of cards", 2, long = true)
                    beats += Beat(x + 200, if (winner == me) R.raw.won else R.raw.ended, tap = if (winner == me) Tap.LOCK else null)
                    x += 1600
                }
            }
        }
        // The opening: the lamp comes up, the deck lands, seven to everybody round the table, the first card turns over.
        if (events.isEmpty() && g != null && g.int("discardCount", 0) <= 1 && g.str("phase") != "over" && order.isNotEmpty()) {
            // The stage's opening cloth lifts first (about 1.5 s); then the lamp comes up over the table.
            lampUp = OPENING_HOLD
            val cards = 7 * order.size
            val gap = (1100L / cards).coerceIn(26L, 70L)
            val start = OPENING_HOLD + 620L
            for (k in 0 until cards) flights += Flight(Fly.DEAL, -2, order[k % order.size], start + k * gap, 320, null, 0f, 24f)
            for (k in 0 until cards step 3) beats += Beat(start + k * gap + 280, R.raw.pluck, 2.2f, 0.18f)
            beats += Beat(OPENING_HOLD + 240, R.raw.bead, 0.8f, 0.45f)
            val end = start + cards * gap + 320
            flights += Flight(Fly.FLIP, -2, -3, end, 460, g.obj("top")?.let(::PlayCard), 3f, 30f)
            beats += Beat(end + 440, R.raw.bead, 1.5f, 0.6f, Tap.START)
            x = end + 560
        }
        length = x
    }
    val dealing get() = lampUp >= 0

    /** How many cards a seat holds at this moment of the act: those still in the air are not there yet. */
    fun held(seat: Int, after: Int, ms: Long): Int {
        if (ms == REST) return after
        var n = after
        for (f in flights) {
            if (f.kind in ARRIVE && f.to == seat && ms < f.at + f.ms) n--
            if (f.kind in LEAVE && f.from == seat && ms < f.at) n++
        }
        return n.coerceAtLeast(0)
    }
}

fun shadesScript(t: Table): Script = ShadesPlan(t).let { Script(it.length, it.beats) }

/** The lobby switch and the rules, shown by the page. */
val shadesTwist = "New cards" to "X-ray, Gift and Trade join the deck: look into a hand, give a card away, swap hands."

fun shadesRules(twist: Boolean): List<String> = listOfNotNull(
    "Play a card that matches the colour, the number or the sign of the top card.",
    "Skip passes over the next player, Turn-around reverses the order, and Draw two makes the next player take two and miss a turn.",
    "Any colour lets you choose the colour. The draw four kind can be played only when you hold nothing in the colour in play.",
    "X-ray: play it on its colour or on another X-ray and choose a person. One of their cards, picked at random, lies open for you until it leaves their hand. Nobody else sees which one. An eye on one of your own cards means somebody knows it.".takeIf { twist },
    "Gift: give one card of your choice to a person of your choice. Trade: swap your whole hand with a person of your choice.".takeIf { twist },
    "If you cannot or do not want to play, draw one card. Play it if it fits, or pass.",
    "When you are about to hold one card, press Last card! before you play. If you forget, another player can catch you and you draw two.",
    "The first to empty their hand wins. Cards left in other hands count as points against them.",
)

/** Waiting for a person (and for a gift, then a card) after a card that needs one. */
private class Aim(val card: Int, val kind: String, val targets: List<Int>, val gives: List<Int>, val target: Int = -1)

private fun JsonObject.intList(key: String): List<Int> = (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }.orEmpty()

@Composable
fun Shades(t: Table, names: List<String>, busy: Boolean, send: (JsonObject) -> Unit, header: @Composable () -> Unit) {
    val game = t.game ?: return
    val reel = reelFor(t)
    val act = reel.act
    val shown = act.game ?: game
    val plan = remember(act.id, act.rev) { ShadesPlan(act) }
    val legal = game.objs("legal")
    val plays = legal.filter { it.str("type") == "play" }.associateBy { it.int("card") }
    val hand = cardsOf(game, "hand")
    val top = shown.obj("top")?.let(::PlayCard)
    val turn = game.int("turn")
    val drawn = game.int("drawn")
    val suit = suitIds.indexOf(shown.str("suit"))
    val drawCount = shown.int("drawCount", 0)
    val still = Ui.still
    val tap = haptics()
    val c = Ui.c
    val me = t.you
    // Live signs are read here, at the top: reads deep inside the table's nested layouts did not follow a change.
    val holdBy = IntArray(6) { -1 }
    for (k in 0 until 6) key(k) { if (k != me) holdBy[k] = signOf(k, "hold")?.value ?: -1 }
    val hereTop = LocalHere.current
    val accounts = t.seats.orEmpty().map { it.account }
    fun can(type: String) = legal.any { it.str("type") == type }
    val mineNow = turn == me && me >= 0

    var armed by remember(hand.size) { mutableStateOf(false) }
    var choosing by remember(t.rev) { mutableStateOf<Int?>(null) }
    var aim by remember(t.rev) { mutableStateOf<Aim?>(null) }
    var sent by remember(t.rev) { mutableIntStateOf(-1) }
    val launch = remember { mutableStateOf(Offset.Unspecified) }

    fun play(card: Int, colour: String? = null, target: Int = -1, give: Int = -1) {
        val entry = plays[card] ?: return
        reel.skip()
        tap.play(Tap.SEND)
        sent = card; aim = null; choosing = null
        send(action("play") {
            put("card", card)
            if (colour != null) put("suit", colour)
            put("last", armed && entry.flag("leavesOne"))
            if (target >= 0) put("target", target)
            if (give >= 0) put("give", give)
        })
    }
    fun use(card: PlayCard) {
        val a = aim
        if (a != null && a.target >= 0) { // a gift: the card to give
            if (card.id in a.gives) play(a.card, target = a.target, give = card.id) else tap.play(Tap.ERROR)
            return
        }
        val e = plays[card.id] ?: return
        val targets = e.intList("targets")
        when {
            e["suits"] != null -> { choosing = card.id; aim = null; tap.play(Tap.PICK) }
            targets.isNotEmpty() -> {
                val gives = e.intList("gives")
                val one = targets.singleOrNull()
                if (card.kind == "gift" && gives.isNotEmpty()) { aim = Aim(card.id, card.kind, targets, gives, one ?: -1); tap.play(Tap.PICK) }
                else if (one != null) play(card.id, target = one)
                else { aim = Aim(card.id, card.kind, targets, gives); tap.play(Tap.PICK) }
            }
            else -> play(card.id)
        }
    }
    fun chooseSeat(seat: Int) {
        val a = aim ?: return
        if (seat !in a.targets) return
        if (a.kind == "gift" && a.gives.isNotEmpty()) { aim = Aim(a.card, a.kind, a.targets, a.gives, seat); tap.play(Tap.PICK) }
        else play(a.card, target = seat)
    }
    fun back() {
        val a = aim
        if (a != null && a.target >= 0 && a.targets.size > 1) aim = Aim(a.card, a.kind, a.targets, a.gives) else aim = null
        choosing = null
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
        if (me < 0) order else (1 until order.size).map { order[(i + it) % order.size] }
    }
    val before = reel.before?.takeIf { it.id == act.id }?.game
    // Cards I came to know in this act (an X-ray), which turn over only when the ray has passed.
    val opened = remember(act.rev) {
        val was = before?.objs("players").orEmpty().associate { it.int("seat") to cardsOf(it, "open").map { c -> c.id }.toSet() }
        players.associate { p -> p.int("seat") to cardsOf(p, "open").filter { it.id !in (was[p.int("seat")] ?: emptySet()) }.map { it.id }.toSet() }
    }
    val seenBy = game.obj("seenBy")
    fun knownBy(id: Int): List<Int> = (seenBy?.get(id.toString()) as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }.orEmpty()

    val catchable = legal.firstOrNull { it.str("type") == "catch" }?.int("seat") ?: -1
    val a = aim
    val status = when {
        choosing != null -> "Choose a colour"
        a != null && a.target >= 0 -> "Which card do you give ${within(nameAt(names, a.target))}? Tap it in your hand."
        a != null -> when (a.kind) { "xray" -> "Whose hand do you look into? Tap their seat."; "gift" -> "Who gets your gift? Tap their seat."; else -> "Whose hand do you take? Tap their seat." }
        turn < 0 -> "Game over"
        else -> listOfNotNull(told(act, names, me, game, can("pass")), if (mineNow && game.str("phase") == "drawn" && can("pass")) "Play the new card if it fits, or pass." else turnWords(names, turn) + ".").joinToString(" ")
    }

    val over = game.str("phase") == "over"
    GameStage(
        kind = "vannam",
        opening = if (plan.dealing && reel.playing) t.id else null,
        cast = players.map { it.int("seat") to nameAt(names, it.int("seat")) },
        ending = if (over && t.status == "done") finishOf("vannam", game.obj("result"), names, me, "Out of cards.") else null,
        ready = !reel.playing,
        header = header,
        seats = { CallFaces(accounts, players.map { it.int("seat") }, if (over) -1 else turn, me, names) }, square = false, controlsHeight = 56.dp, status = { StatusLine(status) }, controls = {
        Row(Modifier.fillMaxSize(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            val goBack = choosing != null || aim != null
            when {
                goBack -> RailKey("Back", true, false, Modifier.weight(1f)) { back() }
                can("pass") -> RailKey("Pass", !busy, true, Modifier.weight(1f)) { send(action("pass")) }
                else -> RailKey("Draw a card", can("draw") && !busy, false, Modifier.weight(1f)) { reel.skip(); send(action("draw")) }
            }
            when {
                can("call") -> RailKey("Last card!", !busy, true, Modifier.weight(1f)) { send(action("call")) }
                else -> RailKey("Last card!", plays.values.any { it.flag("leavesOne") } && !busy, armed, Modifier.weight(1f)) { armed = !armed; tap.play(if (armed) Tap.LOCK else Tap.PICK) }
            }
            RailKey(if (catchable >= 0) "Catch ${within(nameAt(names, catchable))}" else "Catch", catchable >= 0 && !busy, catchable >= 0, Modifier.weight(1f)) { send(action("catch") { put("seat", catchable) }) }
        }
    }, board = {
        Dyed(gameDye("vannam")) {
            BoxWithConstraints(Modifier.fillMaxSize().clip(Shape.l)) {
                val fs = LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
                val W = maxWidth.value; val H = maxHeight.value
                val cwH = minOf(W * 0.2f, H * 0.2f).coerceIn(52f, 90f) // my own cards: big enough to read and touch on a small phone
                val handH = cwH * 1.5f + 24f
                val tH = H - handH
                val n = others.size.coerceAtLeast(1)
                val wordHigh = lineHigh(Type.meta).value
                // A low table has no room for the fans: there the number says how many cards somebody holds. Where it is wide as well, on a phone that lies, the others sit
                // round it in the order of play, half of them at each side and one in the middle above. Nobody covers the seam, nor the signs in its corners.
                val low = tH < 300f
                val around = tH < 220f && W >= 400f
                val fanH = if (low) 24f else (tH * 0.16f).coerceIn(44f, 92f)
                val nameH = (if (low) 20f else 22f) * fs; val lineH = maxOf(28f, nameH)
                val seatH = fanH + nameH + if (low) 2f else 4f
                val atSide = n / 2; val inMiddle = around && n % 2 == 1
                val aside = if (n <= 3) 10f else if (low) 14f else 24f // room for the seam round the table, and for the signs in its corners
                val curve = if (low || n < 3) 0f else minOf(28f, tH * 0.06f)
                val top = if (!low) 12f else if (n > 3 || tH >= 230f) 30f else 12f // past the signs in the corners
                val seatsBottom = if (around) (if (inMiddle) 12f + lineH else 12f) else top + seatH + curve
                val free = (tH - 12f - seatsBottom) / 2f
                val cardW = (if (low) minOf(W * 0.23f, free / 1.05f, (free - wordHigh - 2.5f) / 0.78f, if (around) (W / 2 - 130f) / 1.8f else 112f) else minOf(W * 0.23f, (tH - seatsBottom - 28f) / 1.725f)).coerceIn(38f, 112f)
                val cx = W / 2; val cy = if (low) seatsBottom + free else seatsBottom + (tH - seatsBottom) / 2f
                val reachX = cardW * if (around) 1.8f else 1.95f; val reachY = if (low) minOf(cardW * 1.25f, free - 6f) else cardW * 1.25f // its arrows touch nobody
                val seatW = if (around) (cx - reachX - 38f).coerceIn(60f, 132f) else ((W - 2 * aside) / n).coerceAtMost(maxOf(132f, fanH * 2.4f))
                // Every name is whole, and all of them are of one size. More than three of them have the room below their fan for themselves: then the sign stands beside the number.
                val signed = n <= 3 || around // the sign stands beside the name
                val nameW = if (signed) seatW - 28f else seatW - 4f
                val named = Type.labelSmall.let { it.copy(fontSize = it.fontSize * (nameW / (0.6f * with(LocalDensity.current) { it.fontSize.toDp().value } * (others.maxOfOrNull { s -> nameAt(names, s).length } ?: 1).coerceAtLeast(1))).coerceIn(0.4f, 1f)) }
                val seatAt = others.mapIndexed { i, s ->
                    val x = aside + (W - 2 * aside) * (i + 0.5f) / n
                    val edge = abs(x - W / 2) / (W / 2)
                    s to if (!around) Offset(x, top + seatH / 2 + curve * edge * edge)
                    else if (inMiddle && i == atSide) Offset(cx, 12f + lineH / 2)
                    else { // up along the left side, down along the right one
                        val left = i < atSide; val down = if (left) atSide - 1 - i else i - (n - atSide)
                        Offset(if (left) 34f + seatW / 2 else W - 34f - seatW / 2, 12f + (tH - 24f) * (down + 0.5f) / atSide)
                    }
                }.toMap()
                fun inLine(seat: Int) = inMiddle && others.getOrNull(atSide) == seat
                val drawAt = Offset(cx - cardW * 0.8f, cy)
                val playedAt = Offset(cx + cardW * 0.8f, cy)
                val handAt = Offset(W / 2, tH + handH * 0.5f)
                fun fanAt(seat: Int) = seatAt[seat]?.let { if (inLine(seat)) it else Offset(it.x, it.y - seatH / 2 + fanH * 0.55f) }
                fun place(seat: Int): Offset = when (seat) {
                    -2 -> drawAt; -3 -> playedAt; -4 -> Offset(W / 2, tH - cardW * 0.95f)
                    me -> handAt
                    else -> fanAt(seat) ?: Offset(W / 2, -40f)
                }
                fun spotOf(seat: Int): Offset = when (seat) { -3, -2 -> Offset(cx, cy); me -> Offset(W / 2, tH - 8f); else -> seatAt[seat] ?: Offset(cx, cy) }
                val dir = shown.int("dir", 1)
                val restTurn = if (shown.str("phase") == "over") (shown.obj("result")?.int("winner") ?: -1) else shown.int("turn")
                val wasSuit = reel.before?.game?.let { suitIds.indexOf(it.str("suit")) } ?: suit
                val inForce = if (suit >= 0) c.players[suit] else Ui.dye.onCloth
                val on = Ui.dye.onCloth
                val cloth = Ui.dye.cloth

                /** Where the lamp stands at this moment, and how far the camera leans (0..1) and towards where. */
                fun light(ms: Long): Triple<Offset, Float, Offset> {
                    if (ms == REST) return Triple(spotOf(restTurn), 0f, Offset(cx, cy))
                    val f = plan.focus.firstOrNull { ms >= it.at && ms < it.at + it.ms }
                    if (f != null) {
                        val x = span(ms, f.at, f.at + f.ms)
                        val bell = sin(PI.toFloat() * x).let { it * it }
                        return Triple(spotOf(f.seat), bell * f.push / 0.05f, spotOf(f.seat))
                    }
                    val p = reel.pace
                    if (p.handAt >= 0 && ms >= p.handAt) {
                        val k = inOut(span(ms, p.handAt, p.handAt + HANDOVER))
                        val from = spotOf(plan.actor.takeIf { it >= 0 } ?: restTurn); val to = spotOf(p.handTo)
                        return Triple(from + (to - from) * k, 0f, Offset(cx, cy))
                    }
                    return Triple(spotOf(plan.actor.takeIf { it >= 0 } ?: restTurn), 0f, Offset(cx, cy))
                }

                // The parts of the table that are many or large are functions of their own. In one piece with the rest they needed more than 256 registers, and there the tool that packs
                // the app (R8 of AGP 9.5.3) writes a wrong instruction: Android then refuses the whole page, and the app was gone as soon as Shades was opened. scripts/packed.py counts them.
                val seat: @Composable (Int) -> Unit = seat@{ s ->
                    val p = players.firstOrNull { it.int("seat") == s } ?: return@seat
                    val at = seatAt[s] ?: return@seat
                    val count = p.int("count", 0)
                    val open = cardsOf(p, "open")
                    val target = a != null && a.target < 0 && s in a.targets
                    val catchMe = s == catchable
                    val away = hereTop != null && s !in hereTop
                    val hold = if (s == restTurn) holdBy.getOrElse(s) { -1 } else -1
                    val words = (if (hold >= 0) "holding a card up, " else "") + "${nameAt(names, s)}, ${shapeNames[s % 6]}, ${if (count == 1) "1 card" else "$count cards"}" +
                        (if (open.isNotEmpty()) ", you know " + open.joinToString(" and ") { it.name } else "") +
                        (if (p.flag("last")) ", called last card" else "") + (if (catchMe) ", did not call last card" else "") +
                        (if (s == restTurn) ", playing now" else "") + t.presence(s).let { if (it.isEmpty()) "" else ", $it" }
                    val line = inLine(s); val wide = if (line) 2 * reachX else seatW; val high = if (line) lineH else seatH
                    // The cards I know lie open: beside the number where the seat is wide; with many at the table below the name; on a low table in place of the name, whose sign stands in the number.
                    val beside = signed && !low
                    val chip = when { catchMe -> "Did not call"; p.flag("last") && (open.isEmpty() || beside) -> "Last card"; else -> null }
                    val laid = if (chip != null && !beside) emptyList() else open.takeLast(3)
                    val mini = when { beside -> minOf(fanH * 0.42f, 32f); low -> if (signed) 14f else 12.5f; else -> ((cy - cardW * 0.75f - seatsBottom - 6f) / 1.875f).coerceIn(14f, 22f) }
                    val step = if (beside || signed) mini * 0.55f else minOf(mini * 0.875f, (seatW - mini * 1.25f) / 2f)
                    val under = when { low -> 0f; chip != null -> 3f + wordHigh; laid.isNotEmpty() && !beside -> 3f + mini * 1.875f; else -> 0f } // on the free cloth below the name
                    val stands = Modifier.offset((at.x - wide / 2).dp, (at.y - high / 2).dp).size(wide.dp, (high + under).dp).graphicsLayer { alpha = if (away) 0.5f else 1f }
                            .then(
                                if (target) Modifier.clip(Shape.m).background(on.copy(alpha = 0.16f)).border(2.dp, on, Shape.m).clickable(role = Role.Button, onClickLabel = "Choose") { chooseSeat(s) }
                                else if (catchMe && !busy) Modifier.clickable(role = Role.Button, onClickLabel = "Catch") { send(action("catch") { put("seat", s) }) }
                                else Modifier,
                            )
                            .clearAndSetSemantics {
                                contentDescription = if (target) "Choose ${nameAt(names, s)}. $words" else words
                                if (target) { role = Role.Button; onClick { chooseSeat(s); true } }
                                else if (catchMe && !busy) { role = Role.Button; onClick { send(action("catch") { put("seat", s) }); true } }
                            }
                    val known: @Composable BoxScope.(Float, Float) -> Unit = { right, up ->
                            // Glassy while the ray passes.
                            laid.forEachIndexed { k, card ->
                                val fresh = card.id in (opened[s] ?: emptySet())
                                val ray = plan.rays.lastOrNull { it.to == s }
                                CardFace(card, mini.dp, Modifier.align(Alignment.BottomEnd).offset((-right - k * step).dp, (-up).dp).graphicsLayer {
                                    val ms = reel.ms
                                    rotationZ = 8f - k * 5f
                                    if (fresh && ray != null && ms != REST && !still) {
                                        val turnOver = span(ms, ray.at + SWEEP + GLASS, ray.at + SWEEP + GLASS + TURN_OVER)
                                        alpha = if (ms < ray.at + SWEEP + GLASS) 0f else 1f
                                        scaleX = abs(cos(PI.toFloat() * (1f - turnOver) / 2f)).coerceAtLeast(0.05f) * 1.25f
                                        scaleY = 1.25f
                                    } else { scaleX = 1.25f; scaleY = 1.25f }
                                    shadowElevation = 3.dp.toPx(); shape = SMALL_CARD; clip = false
                                }, glass = {
                                    val ms = reel.ms
                                    if (fresh && ray != null && ms != REST) 1f - span(ms, ray.at + SWEEP + GLASS + TURN_OVER, ray.at + SWEEP + GLASS + TURN_OVER + 500) else 0f
                                })
                            }
                    }
                    val lift by animateFloatAsState(if (low && hold >= 0) 1f else 0f, if (still) snap() else tween(160), label = "held up") // without a fan the number rises when they hold a card up
                    // Ten cards and more: both digits have to find room beside the sign, so both are a little smaller where the seats are narrow. A digit takes 1.08 of its height.
                    val figures = if (count > 9) 2 else 1; val pad = if (signed) 9f else if (figures == 2) 4f else 5f; val mark = if (figures == 2) 13f else 16f; val gap = if (figures == 2) 2f else 3f
                    val digit = (fanH * 0.36f).coerceIn(15f, 26f).let { if (signed) it else minOf(it, (seatW - 5f - mark - gap - 2 * pad) / (figures * 1.08f)) }
                    val number: @Composable (Modifier) -> Unit = { m ->
                            // How many are left, large over the fan: the fewer the better, and one step before the end it stands in gold.
                            val left = Points(count, 0, Stuff.CARD, near = count == 1, less = true)
                            val tally = tallyOf(s, left, on)
                            val lastOne by remember(tally) { derivedStateOf { tally.value.value == 1f } } // the gold comes with the number
                            val flights = LocalFlights.current; val ink = if (lastOne) Color.Black else c.text
                            Box(m.onGloballyPositioned { flights?.posts?.put(s, it) }.graphicsLayer { translationY = -4.dp.toPx() * lift }.clip(Shape.full).background(if (lastOne) glowNow else c.surface).padding(horizontal = pad.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(gap.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (!signed) SeatFace(accounts.getOrElse(s) { "" }, Modifier.size(mark.dp).then(if (s == restTurn) Modifier.border(1.5.dp, c.text, Shape.full) else Modifier), s)
                                    ScoreNumber(left, tally, ink, digit.dp, lit = ink)
                                }
                            }
                    }
                    val badge: @Composable (Modifier, Float) -> Unit = { m, most -> if (chip != null) Whole(chip, Type.meta, m.widthIn(max = most.dp).clip(Shape.full).background(if (catchMe) c.warn else c.surface).padding(horizontal = 5.dp), if (catchMe) c.onInk else c.text) }
                    // In the line above the piles the name gives way, never the number.
                    val nameMost = if (!line) nameW else minOf(nameW, wide - 50f - figures * digit * 1.08f - (if (chip != null) 58f else 0f) - if (laid.isEmpty()) 0f else 26f + (laid.size - 1) * step).coerceAtLeast(40f)
                    val who: @Composable () -> Unit = {
                            if (signed) SeatFace(accounts.getOrElse(s) { "" }, Modifier.size(20.dp).then(if (s == restTurn) Modifier.border(2.dp, on, Shape.full) else Modifier), s)
                            Whole(nameAt(names, s) + t.presence(s).let { if (it.isEmpty()) "" else " · $it" }, named, Modifier.widthIn(max = nameMost.dp), on)
                    }
                    if (line) Row(stands, Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                        who(); number(Modifier); badge(Modifier, 72f)
                        if (laid.isNotEmpty()) Box(Modifier.size((20f + (laid.size - 1) * step).dp, fanH.dp)) { known(4f, 2f) }
                    } else Column(stands, horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().height(fanH.dp)) {
                            if (!low) Fan(s, count, fanH, reel, plan, still, hold)
                            if (beside) known(maxOf(mini * 0.125f + 2f, seatW / 2 - 20f - mini * 1.125f - (laid.size - 1) * step), mini * 0.1875f + 1f) else if (low && signed) known(4f, 2f)
                            if (low) Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { number(Modifier); if (signed) badge(Modifier, seatW - 42f) }
                            else number(Modifier.align(Alignment.Center))
                        }
                        val unseen by remember(plan, s, still) { derivedStateOf { !still && reel.ms != REST && plan.rays.any { it.to == s && reel.ms < it.at + SWEEP + GLASS } } } // until the ray has passed the name stays
                        val row: @Composable () -> Unit = { Box(Modifier.requiredSize((mini * 1.25f + (laid.size - 1) * step).dp, (mini * 1.875f).dp)) { known(mini * 0.125f, mini * 0.1875f) } }
                        Row(Modifier.height(nameH.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { if (!low || signed) who() else if (chip != null) badge(Modifier, seatW) else if (laid.isNotEmpty() && !unseen) row() else who() }
                        if (under > 0f) Box(Modifier.padding(top = 3.dp)) { if (chip != null) badge(Modifier, seatW) else row() }
                    }
                }
                val density = LocalDensity.current
                val flying: @Composable (Flight) -> Unit = { f ->
                    val from = if (f.from == me && f.kind == Fly.PLAY && launch.value.isSpecified) launch.value else place(f.from)
                    val to = place(f.to)
                    val faceUp = f.card != null
                    val mine = f.to == me && f.kind != Fly.GATHER
                    val small = 0.32f
                    val handScale = cwH / cardW
                    Box(Modifier.offset { IntOffset(with(density) { (from.x - cardW / 2).dp.roundToPx() }, with(density) { (from.y - cardW * 0.75f).dp.roundToPx() }) }.clearAndSetSemantics { }.graphicsLayer {
                        val ms = reel.ms
                        val x = if (ms == REST) 1f else span(ms, f.at, f.at + f.ms)
                        alpha = if (ms == REST || x <= 0f || x >= 1f) 0f else 1f
                        val e = inOut(x)
                        translationX = ((to.x - from.x) * e).dp.toPx()
                        translationY = ((to.y - from.y) * e - sin(PI.toFloat() * x) * f.arc).dp.toPx()
                        rotationZ = f.turn * e + (if (f.kind == Fly.GATHER || f.kind == Fly.SHUFFLE) 0f else (1 - e) * 10f)
                        val s0 = if (f.from >= 0 && f.from != me) small else if (f.from == me) handScale else 1f
                        val s1 = if (f.to >= 0 && f.to != me) small else if (f.to == me) handScale else 1f
                        val lift = 1f + 0.12f * sin(PI.toFloat() * x) // nearer the lamp half way: bigger
                        val sc = (s0 + (s1 - s0) * e) * lift
                        scaleX = sc * (if (faceUp || mine) abs(cos(PI.toFloat() * minOf(1f, x * 1.3f))).coerceAtLeast(0.02f) else 1f); scaleY = sc
                        shadowElevation = (4f + 10f * sin(PI.toFloat() * x)).dp.toPx(); shape = CARD; clip = false
                    }) {
                        val face = f.card
                        val turnAt = 0.5f / 1.3f
                        CardBack(cardW.dp, Modifier.graphicsLayer { val ms = reel.ms; val x = if (ms == REST) 1f else span(ms, f.at, f.at + f.ms); alpha = if ((face != null || mine) && x > turnAt) 0f else 1f }, tied = f.kind == Fly.GIFT)
                        if (face != null) CardFace(face, cardW.dp, Modifier.graphicsLayer { val ms = reel.ms; val x = if (ms == REST) 1f else span(ms, f.at, f.at + f.ms); alpha = if (x > turnAt) 1f else 0f })
                        else if (mine) Box(Modifier.size(cardW.dp, (cardW * 1.5f).dp).clip(CARD).background(PAPER).graphicsLayer { val ms = reel.ms; val x = if (ms == REST) 1f else span(ms, f.at, f.at + f.ms); alpha = if (x > turnAt) 1f else 0f })
                    }
                }
                val colours: @Composable (Int) -> Unit = { wild ->
                    val offered = (plays[wild]?.get("suits") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty().sortedBy { suitIds.indexOf(it) }
                    val bloom = remember(wild) { Animatable(if (still) 1f else 0f) }
                    LaunchedEffect(wild) { bloom.animateTo(1f, Motion.tie(still)) }
                    Box(Modifier.size(W.dp, tH.dp).background(Color.Black.copy(alpha = 0.35f)).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { choosing = null }.clearAndSetSemantics { })
                    val pw = (cardW * 1.25f).coerceIn(84f, 130f); val ph = 52f * fs
                    offered.forEachIndexed { k, colour ->
                        val sk = suitIds.indexOf(colour).coerceIn(0, 3)
                        val dx = if (k % 2 == 0) -1f else 1f; val dy = if (k < 2) -1f else 1f
                        val px = (cx + dx * (pw / 2 + 6f)).coerceIn(pw / 2 + 4f, W - pw / 2 - 4f); val py = (cy + dy * (ph / 2 + 6f)).coerceIn(ph / 2 + 4f, tH - ph / 2 - 4f)
                        Row(
                            Modifier.offset((px - pw / 2).dp, (py - ph / 2).dp).size(pw.dp, ph.dp).graphicsLayer {
                                val o = ((bloom.value - k * 0.08f) / 0.76f).coerceIn(0f, 1.2f)
                                scaleX = 0.5f + 0.5f * o; scaleY = scaleX; alpha = o.coerceIn(0f, 1f)
                                translationX = -dx * (1f - o.coerceIn(0f, 1f)) * (pw / 2).dp.toPx(); translationY = -dy * (1f - o.coerceIn(0f, 1f)) * (ph / 2).dp.toPx()
                                shadowElevation = 8.dp.toPx(); shape = Shape.m; clip = false
                            }.clip(Shape.m).background(c.players[sk]).clickable(role = Role.Button) { play(wild, colour) }.padding(horizontal = 12.dp),
                            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
                        ) {
                            Box(Modifier.clip(Shape.full).background(Color.White).padding(3.dp)) { SuitMark(sk, 16.dp) }
                            Whole(suitName(colour), Type.label, color = Color.White, least = 0.5f)
                        }
                    }
                }

                // The camera: the table (not my hand, not my controls) leans towards a turning point.
                Box(Modifier.fillMaxSize().graphicsLayer {
                    val ms = reel.ms
                    val (_, lean, to) = light(ms)
                    val f = plan.focus.firstOrNull { ms != REST && ms >= it.at && ms < it.at + it.ms }
                    val push = if (f == null || still) 0f else lean * 0.05f
                    scaleX = 1f + push; scaleY = 1f + push
                    transformOrigin = TransformOrigin((to.x / W).coerceIn(0f, 1f), (to.y / H).coerceIn(0f, 1f))
                }) {
                    // The cloth, the lamp's pool of light and the dark of the room round it.
                    Box(Modifier.size(W.dp, tH.dp).clip(RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)).cloth(cloth).testTag("table"))
                    Box(Modifier.size(W.dp, tH.dp).drawBehind {
                        val ms = reel.ms
                        val (spot, lean, _) = light(ms)
                        val sp = Offset(spot.x.dp.toPx(), spot.y.dp.toPx())
                        val up = if (plan.dealing && ms != REST) out3(span(ms, plan.lampUp, plan.lampUp + 700)) else 1f
                        val r = size.minDimension * 0.7f
                        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.26f * up), inForce.copy(alpha = 0.10f * up), Color.Transparent), sp, r), r, sp)
                    })

                    // The thread round the piles: arrows the way the turn goes, turning over when the order reverses.
                    Box(Modifier.size(W.dp, tH.dp).drawWithCache {
                        val pcx = cx.dp.toPx(); val pcy = cy.dp.toPx()
                        val rx = reachX.dp.toPx(); val ry = reachY.dp.toPx()
                        val thread = Stroke(1.6f.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
                        val halo = Stroke(3.dp.toPx())
                        // The seam round the table: its thread is the colour that counts now, its stitches point the way the turn goes, and the sign of the colour stands in the corners.
                        val inset = 6.dp.toPx(); val tape = Stroke(9.dp.toPx())
                        val hem = Path().apply { addRoundRect(RoundRect(inset, inset, size.width - inset, size.height - inset, CornerRadius(20.dp.toPx()))) }
                        val along = PathMeasure().apply { setPath(hem, false) }
                        val count = (along.length / 12.5f.dp.toPx()).toInt().coerceAtLeast(8)
                        val spots = List(count) { along.getPosition(along.length * it / count) }
                        val ways = List(count) { i -> val w = along.getTangent(along.length * i / count); val o = spots[i] - Offset(size.width / 2, size.height / 2); if (o.x * w.y - o.y * w.x >= 0f) w else -w } // clockwise, however the outline is drawn
                        fun stitches(p: Path, lean: Float, some: (Offset) -> Boolean = { true }) = p.apply {
                            reset()
                            for (i in spots.indices) {
                                if (!some(spots[i])) continue
                                val f = ways[i] * (2.6f.dp.toPx() * lean); val side = Offset(-ways[i].y, ways[i].x) * 3.1f.dp.toPx(); val tip = spots[i] + f; val a = spots[i] - f - side; val b = spots[i] - f + side
                                moveTo(a.x, a.y); lineTo(tip.x, tip.y); lineTo(b.x, b.y)
                            }
                        }
                        val sewn = stitches(Path(), dir.toFloat()); val scratch = Path(); val yarn = Stroke(2.1f.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        val far = 18.dp.toPx(); val corners = listOf(Offset(far, far), Offset(size.width - far, far), Offset(far, size.height - far), Offset(size.width - far, size.height - far))
                        val heap = Offset(playedAt.x.dp.toPx(), playedAt.y.dp.toPx())
                        val reach = maxOf((heap - Offset.Zero).getDistance(), (heap - Offset(size.width, 0f)).getDistance(), (heap - Offset(0f, size.height)).getDistance(), (heap - Offset(size.width, size.height)).getDistance())
                        val lands = plan.flights.lastOrNull { it.kind == Fly.PLAY || it.kind == Fly.FLIP }?.let { it.at + it.ms } ?: -1L
                        fun DrawScope.seam(ms: Long) {
                            drawPath(hem, c.surface, style = tape)
                            // The new colour runs out from the played card, the stitches turn over where they are: once, and no longer than the answer to a touch.
                            val dyed = if (ms == REST || lands < 0 || wasSuit == suit) 1f else span(ms, lands, lands + 350)
                            val turned = if (ms == REST || plan.reverseAt < 0) 1f else inOut(span(ms, plan.reverseAt, plan.reverseAt + 350))
                            val old = if (wasSuit >= 0) c.players[wasSuit] else c.text3; val now = if (suit >= 0) c.players[suit] else c.text3
                            if (dyed >= 1f && turned >= 1f) drawPath(sewn, now, style = yarn) else {
                                val lean = dir * (2f * turned - 1f)
                                fun new(at: Offset) = (at - heap).getDistance() <= reach * dyed
                                if (dyed < 1f) drawPath(stitches(scratch, lean) { !new(it) }, old, style = yarn)
                                drawPath(stitches(scratch, lean) { dyed >= 1f || new(it) }, now, style = yarn)
                            }
                            for (at in corners) {
                                val s = if (dyed >= 1f || (at - heap).getDistance() <= reach * dyed) suit else wasSuit
                                if (s < 0) continue
                                drawCircle(c.surface, 11.dp.toPx(), at); suitShape(s, at, 6.4f.dp.toPx(), c.players[s])
                            }
                        }
                        onDrawBehind {
                            val ms = reel.ms
                            seam(ms)
                            drawOval(on.copy(alpha = 0.32f), Offset(pcx - rx, pcy - ry), Size(2 * rx, 2 * ry), style = thread)
                            val flip = if (ms != REST && plan.reverseAt >= 0) span(ms, plan.reverseAt, plan.reverseAt + 620) else 1f
                            val way = if (flip < 0.5f) -dir else dir
                            val grow = abs(cos(PI.toFloat() * flip))
                            val spin = if (ms != REST && plan.reverseAt >= 0 && !still) out3(flip) * PI.toFloat() else 0f
                            for (k in 0 until 3) {
                                val an = k * 2 * PI.toFloat() / 3 + 0.5f + spin * way
                                val p = Offset(pcx + rx * cos(an), pcy + ry * sin(an))
                                val tng = Offset(-rx * sin(an), ry * cos(an)).let { it / it.getDistance() } * way.toFloat()
                                val nn = Offset(-tng.y, tng.x)
                                val s = 6.dp.toPx() * grow
                                drawLine(on.copy(alpha = 0.8f), p, p - tng * s + nn * s * 0.8f, 2.dp.toPx(), StrokeCap.Round)
                                drawLine(on.copy(alpha = 0.8f), p, p - tng * s - nn * s * 0.8f, 2.dp.toPx(), StrokeCap.Round)
                            }
                            val pc = Offset(playedAt.x.dp.toPx(), playedAt.y.dp.toPx())
                            drawCircle(inForce.copy(alpha = 0.9f), cardW.dp.toPx() * 1.02f, pc, style = halo)
                            if (ms != REST && plan.floodAt >= 0 && plan.flood >= 0) {
                                val f = span(ms, plan.floodAt, plan.floodAt + 700)
                                if (f > 0f && f < 1f) drawCircle(c.players[plan.flood].copy(alpha = 0.45f * (1 - f)), size.maxDimension * out3(f), pc)
                            }
                            if (ms != REST && plan.lassoAt >= 0) {
                                val f = span(ms, plan.lassoAt, plan.lassoAt + 380)
                                val pa = place(plan.catcher).let { Offset(it.x.dp.toPx(), it.y.dp.toPx()) }; val pb = place(plan.target).let { Offset(it.x.dp.toPx(), it.y.dp.toPx()) }
                                if (f > 0f) drawLine(c.warn, pa, pa + (pb - pa) * out3(f), 3.dp.toPx(), StrokeCap.Round)
                            }
                        }
                    })

                    // The draw pile: a few backs with their shadow; touching it draws.
                    val pileTL = Offset(drawAt.x - cardW / 2, drawAt.y - cardW * 0.75f)
                    Box(Modifier.offset(pileTL.x.dp, pileTL.y.dp).graphicsLayer {
                        val ms = reel.ms
                        val k = if (plan.dealing && ms != REST && !still) out3(span(ms, 200, 600)) else 1f
                        alpha = k; scaleX = 1.25f - 0.25f * k; scaleY = scaleX
                    }) {
                        val layers = minOf(3, drawCount)
                        for (k in layers - 1 downTo 0) CardBack(cardW.dp, Modifier.offset((k * 1.5f).dp, (k * -1.5f).dp).graphicsLayer { shadowElevation = if (k == layers - 1) 6.dp.toPx() else 0f; shape = CARD; clip = false })
                        val label = "Draw pile, $drawCount cards"
                        if (can("draw") && !busy) Box(Modifier.size(cardW.dp, (cardW * 1.5f).dp).clickable(role = Role.Button, onClickLabel = "Draw a card") { reel.skip(); send(action("draw")) }.semantics { contentDescription = label })
                        else Box(Modifier.size(cardW.dp, (cardW * 1.5f).dp).semantics { contentDescription = label })
                    }
                    // The words under the piles only where the cloth has room for them: on a low table they would stand half behind my own cards.
                    val told = maxOf(drawAt.y, playedAt.y) + cardW * 0.78f + wordHigh + 2f <= tH - 12f
                    // Where the piles are small the number begins at the edge of its pile: in the middle of it, it would touch the words beside it.
                    val letters = LocalDensity.current.fontScale
                    if (told && (!around || 34f * letters <= cardW * 2.1f - minOf(90f, 15f + 50f * letters) - 3f)) Say("$drawCount left", Type.meta, Modifier.offset((drawAt.x - if (around) cardW / 2 else 40f).dp, (drawAt.y + cardW * 0.78f).dp).width(80.dp).clearAndSetSemantics { }, on.copy(alpha = 0.85f), lines = 1, align = if (around) TextAlign.Start else TextAlign.Center)
                    // The played pile: the last cards at their own small angles, the top one on top.
                    Box(Modifier.offset((playedAt.x - cardW / 2).dp, (playedAt.y - cardW * 0.75f).dp)) {
                        val landing = plan.flights.lastOrNull { it.kind == Fly.PLAY || it.kind == Fly.FLIP }
                        pile.forEachIndexed { i, card ->
                            val isTop = i == pile.lastIndex
                            val angle = ((card.id * 37) % 17 - 8).toFloat()
                            CardFace(card, cardW.dp, Modifier.graphicsLayer {
                                rotationZ = angle
                                if (isTop) { shadowElevation = 8.dp.toPx(); shape = CARD; clip = false }
                                alpha = if (isTop && landing != null && reel.ms != REST && reel.ms < landing.at + landing.ms) 0f else 1f
                            }.then(if (isTop) Modifier.clearAndSetSemantics { contentDescription = "Top card: ${card.name}" } else Modifier.clearAndSetSemantics { }))
                        }
                    }
                    // On a patch of the cloth that hangs on the ring of the colour: the ring ends at it on both sides and does not run through the words.
                    val patchY = minOf(playedAt.y + cardW * 1.02f - (wordHigh + 2f) / 2f, tH - 12f - wordHigh - 2f).coerceAtLeast(playedAt.y + cardW * 0.78f - 1f)
                    if (told) Box(Modifier.offset((playedAt.x - 90f).dp, patchY.dp).width(180.dp), Alignment.Center) {
                        Row(Modifier.clip(Shape.full).background(cloth).padding(start = 2.dp, end = 10.dp, top = 1.dp, bottom = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (suit >= 0) Box(Modifier.clip(Shape.full).background(c.surface).padding(3.dp)) { SuitMark(suit, 12.dp) }
                            Whole("  ${suitName(shown.str("suit"))} · ${if (dir == 1) "clockwise" else "turned"}", Type.meta, color = on)
                        }
                    }

                    // The others: a face, a name and the real fan of their hand.
                    for (s in others) seat(s)

                    // The ray of the X-ray, from the one who played it across the hand it looks into.
                    if (plan.rays.isNotEmpty()) Box(Modifier.size(W.dp, H.dp).drawBehind {
                        val ms = reel.ms
                        if (ms == REST) return@drawBehind
                        for (r in plan.rays) {
                            if (ms < r.at || ms > r.at + SWEEP + GLASS) continue
                            val k = span(ms, r.at, r.at + SWEEP)
                            val fade = 1f - span(ms, r.at + SWEEP, r.at + SWEEP + GLASS)
                            val src = place(r.from).let { Offset(it.x.dp.toPx(), it.y.dp.toPx()) }
                            val dst = place(r.to)
                            val half = (if (r.to == me) W * 0.4f else seatW * 0.42f).dp.toPx()
                            val tip = Offset(dst.x.dp.toPx() - half + 2 * half * inOut(k), dst.y.dp.toPx())
                            val wedge = Path().apply { moveTo(src.x - 6.dp.toPx(), src.y); lineTo(src.x + 6.dp.toPx(), src.y); lineTo(tip.x + 14.dp.toPx(), tip.y); lineTo(tip.x - 14.dp.toPx(), tip.y); close() }
                            drawPath(wedge, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.05f * fade), Color.White.copy(alpha = 0.42f * fade)), src, tip))
                            drawCircle(Color.White.copy(alpha = 0.55f * fade), 16.dp.toPx(), tip)
                            drawCircle(Color.White.copy(alpha = 0.9f * fade), 5.dp.toPx(), tip)
                        }
                    })

                    // The room darkens round the light; at the opening it is dark until the lamp comes up.
                    Box(Modifier.size(W.dp, tH.dp).drawBehind {
                        val ms = reel.ms
                        val (spot, lean, _) = light(ms)
                        val sp = Offset(spot.x.dp.toPx(), spot.y.dp.toPx())
                        val opening = if (plan.dealing && ms != REST) 1f - out3(span(ms, plan.lampUp, plan.lampUp + 700)) else 0f
                        val dark = (0.26f + 0.3f * lean + 0.6f * opening).coerceAtMost(0.9f)
                        val r = size.maxDimension * 0.75f
                        drawRect(Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = dark * 0.5f), Color.Black.copy(alpha = dark)), sp, r))
                    })

                    // Words and signs over the seats.
                    for (st in plan.stamps) {
                        val where = if (st.seat == me) Offset(W / 2, tH - 30f) else place(st.seat).takeIf { st.seat >= 0 } ?: continue
                        Stamp(reel, st, where, when (st.tone) { 0 -> c.danger; 2 -> c.success; 3 -> c.warn; else -> c.ink })
                    }
                }

                // My hand, fanned at my edge.
                if (me >= 0) Hand(
                    hand, if (mineNow && !busy) plays.keys else emptySet(), aim?.takeIf { it.target >= 0 }?.gives?.toSet(), drawn, mineNow, sent, ::knownBy, names,
                    reel, plan, me, W, tH, handH, cwH, launch, still,
                ) { use(it) }

                // Everything that flies in this act, over the table and my hand.
                for (f in plan.flights) flying(f)

                // A wild card: the four colours open round the played pile, and the chosen one is played.
                val wild = choosing
                if (wild != null) colours(wild)
            }
        }
    })
}

/** What the act on screen did, in one sentence. Only what the view shows is said. */
private fun told(act: Table, names: List<String>, me: Int, game: JsonObject, drawnHere: Boolean): String? {
    val list = act.events.orEmpty().mapNotNull { e ->
        val who = nameAt(names, e.seat)
        val them = within(nameAt(names, e.d.int("target")))
        when (e.type) {
            "play" -> e.d.obj("card")?.let { "$who played ${PlayCard(it).name}." + if (it.str("suit") == "") " Colour: ${suitName(e.d.str("suit"))}." else "" }
            "draw" -> if (e.seat == me && drawnHere) null else "$who drew a card."
            "pass" -> "$who passed."
            "last" -> "$who called: last card."
            "reverse" -> "The order turned around."
            "penalty" -> "$who drew ${e.d.int("count")} and missed a turn."
            "catch" -> "$who caught $them: ${e.d.int("count")} cards."
            "reshuffle" -> "The pile was shuffled again."
            "forfeit" -> "$who left the game."
            "xray" -> when { e.seat == me -> "You see one card in ${nameAt(names, e.d.int("target"))}'s hand."; e.d.int("target") == me -> "$who saw one of your cards."; else -> "$who saw one card of $them." }
            "gift" -> if (e.seat == me) "You gave $them a card." else "$who gave $them a card."
            "trade" -> if (e.seat == me) "You traded hands with $them." else "$who traded hands with $them."
            else -> null
        }
    }
    return list.takeLast(2).joinToString(" ").ifEmpty { null }
}

/** One of the three places of my controls: always there, dimmed when it cannot be used. */
@Composable
private fun RailKey(label: String, enabled: Boolean, lit: Boolean, modifier: Modifier, press: () -> Unit) {
    val c = Ui.c
    val bg = if (lit && enabled) c.ink else c.surface2
    val fg = if (lit && enabled) c.onInk else c.text
    Box(
        modifier.fillMaxHeight().clip(Shape.s).background(bg).border(1.dp, if (enabled) c.lineStrong else c.line, Shape.s)
            .clickable(enabled = enabled, role = Role.Button, onClick = press).graphicsLayer { alpha = if (enabled) 1f else 0.45f }.padding(horizontal = 8.dp),
        Alignment.Center,
    ) { Whole(label, Type.label.copy(textAlign = TextAlign.Center), color = fg, lines = 2) }
}

/** Somebody's hand, face down: one back for every card, fanned tighter the more there are; past a dozen the number says it. It is never wider than its seat: the number of the next one stays whole. */
@Composable
private fun Fan(seat: Int, count: Int, fanH: Float, reel: Reel, plan: ShadesPlan, still: Boolean, hold: Int = -1) {
    val back = if (Ui.c.dark) BACK_NIGHT else BACK_DAY
    Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
        val ms = reel.ms
        val held = plan.held(seat, count, ms)
        val n = held.coerceAtMost(12)
        // The whole fan stands above the name: its lowest corner, that of the card turned furthest, ends where the name begins. In a narrow seat the cards are smaller.
        val room = fanH.dp.toPx() * 0.7f; val ch = minOf(room, size.width * 0.72f); val cw = ch / 1.5f
        val o = Offset(size.width / 2, size.height - ch * 0.18f - 2.dp.toPx() - (room - ch) * 0.55f)
        // How far the outermost card may turn until its upper corner stands at the edge of the seat.
        val most = (asin(((size.width / 2 - 2.5f.dp.toPx()) / hypot(cw / 2, ch * 1.05f)).coerceIn(0f, 1f)) - atan2(cw / 2, ch * 1.05f)).coerceAtLeast(0f) * 360f / PI.toFloat()
        val spread = minOf(80f, 8f + held * 7f, most) // degrees the whole fan opens
        val step = if (n <= 1) 0f else spread / (n - 1)
        // The card that is about to leave rises out of the fan first.
        val leaving = if (ms == REST) null else plan.flights.firstOrNull { it.kind in LEAVE && it.from == seat && ms < it.at && ms >= it.at - 140 }
        val rise = if (leaving == null || still) 0f else span(ms, leaving.at - 140, leaving.at)
        for (i in 0 until n) {
            val a = if (n == 1) 0f else -spread / 2 + step * i
            // Live: the card they hold under their finger stands up out of the fan (which card, nobody sees).
            val up = if (i == n - 1) rise * ch * 0.25f else if (hold >= 0 && i == (n - 1 - hold * (n - 1) / maxOf(1, held - 1)).coerceIn(0, n - 1)) ch * 0.22f else 0f
            rotate(a, o) {
                val tl = Offset(o.x - cw / 2, o.y - ch * 1.05f - up)
                drawRoundRect(Color.Black.copy(alpha = 0.22f), tl + Offset(1.dp.toPx(), 1.5f.dp.toPx()), Size(cw, ch), CornerRadius(2.5f.dp.toPx()))
                drawRoundRect(back, tl, Size(cw, ch), CornerRadius(2.5f.dp.toPx()))
                drawRoundRect(Color.White.copy(alpha = 0.4f), tl, Size(cw, ch), CornerRadius(2.5f.dp.toPx()), style = Stroke(0.8f.dp.toPx()))
                drawCircle(MADDER.copy(alpha = 0.8f), cw * 0.16f, tl + Offset(cw / 2, ch / 2), style = Stroke(cw * 0.07f))
            }
        }
    }
}

/** A word or a sign that lands over a place with a little overshoot and fades. */
@Composable
private fun Stamp(reel: Reel, st: StampAt, where: Offset, color: Color) {
    val span = if (st.long) 1300L else 700L
    Box(Modifier.offset((where.x - 70f).dp, (where.y - 26f).dp).size(140.dp, 52.dp).clearAndSetSemantics { }.graphicsLayer {
        val ms = reel.ms
        val x = if (ms == REST) 1f else span(ms, st.at, st.at + span)
        alpha = if (x <= 0f || x >= 1f) 0f else (1f - ((x - 0.75f) / 0.25f).coerceIn(0f, 1f))
        val s = settle((x / 0.35f).coerceIn(0f, 1f))
        scaleX = 0.4f + 0.6f * s; scaleY = 0.4f + 0.6f * s
        rotationZ = -8f * (1 - s)
        transformOrigin = TransformOrigin.Center
    }, Alignment.Center) {
        if (st.word == null) Canvas(Modifier.size(44.dp)) {
            drawCircle(Color.White, size.minDimension / 2)
            drawCircle(color, size.minDimension * 0.36f, style = Stroke(4.dp.toPx()))
            drawLine(color, center + Offset(-size.width * 0.25f, size.height * 0.25f), center + Offset(size.width * 0.25f, -size.height * 0.25f), 4.dp.toPx(), StrokeCap.Round)
        } else Say(st.word, Type.titleSmall, Modifier.clip(Shape.full).background(color).padding(horizontal = 12.dp, vertical = 4.dp), Color.White, lines = 1)
    }
}

/**
 * My hand: one row fanned at my edge that never scrolls. Cards that may be played stand up; the one under the finger
 * rises and follows it; letting go plays it. New cards turn over when their flight lands. An eye: somebody knows that card.
 */
@Composable
private fun Hand(
    hand: List<PlayCard>, ready: Set<Int>, gives: Set<Int>?, drawn: Int, mine: Boolean, sent: Int, knownBy: (Int) -> List<Int>, names: List<String>,
    reel: Reel, plan: ShadesPlan, me: Int, W: Float, top: Float, handH: Float, cw: Float, launch: androidx.compose.runtime.MutableState<Offset>, still: Boolean,
    use: (PlayCard) -> Unit,
) {
    val c = Ui.c
    val tap = haptics()
    val known = remember { HashSet<Int>() }
    val fresh = hand.filter { it.id !in known }.map { it.id }.let { if (known.isEmpty()) emptyList() else it }
    LaunchedEffect(hand.map { it.id }) { known.clear(); hand.forEach { known += it.id } }
    val n = hand.size
    val pad = 10f
    val step = if (n > 1) ((W - cw - 2 * pad) / (n - 1)).coerceIn(10f, cw * 0.9f) else 0f
    val wide = cw + step * (n - 1)
    val left0 = (W - wide) / 2
    val tappable = gives ?: ready
    var pressed by remember { mutableIntStateOf(-1) }
    TellOnChange("hold", pressed, true) // the others see a card of mine rise in my fan, never which
    val now by rememberUpdatedState(hand)
    val can by rememberUpdatedState(tappable)
    // The gesture is keyed on nothing, so a new hand or a room update never drops a card on its way: it reads the newest of these.
    val geo by rememberUpdatedState(floatArrayOf(left0, step, cw))
    val useNow by rememberUpdatedState(use)
    fun pick(x: Float): Int { var k = -1; for (i in now.indices) { val l = geo[0] + geo[1] * i; if (x >= l && x <= l + geo[2]) k = i }; return k }
    val arrivals = plan.flights.filter { it.to == me && it.kind in ARRIVE }.sortedBy { it.at + it.ms }
    val handColor = Ui.dye.onCloth
    Box(
        Modifier.offset(0.dp, top.dp).size(W.dp, handH.dp).testTag("hand")
            .drawBehind {
                // My edge of the table: a ledge of shadow, and a thread lit when it is my turn.
                drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.28f), Color.Transparent), 0f, 18.dp.toPx()))
                if (mine) drawLine(handColor.copy(alpha = 0.9f), Offset(size.width * 0.2f, 3.dp.toPx()), Offset(size.width * 0.8f, 3.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
            }
            .pointerInput(Unit) {
                val density = this
                awaitEachGesture {
                    val down = awaitFirstDown()
                    fun at(px: Float) = pick(with(density) { px.toDp().value }).takeIf { it >= 0 && now[it].id in can } ?: -1
                    var k = at(down.position.x)
                    pressed = k
                    if (k >= 0) tap.play(Tap.PICK)
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        val nk = at(ch.position.x)
                        if (nk != k && nk >= 0) tap.play(Tap.PICK)
                        k = nk; pressed = k
                    }
                    pressed = -1
                    if (k >= 0 && k < now.size) { launch.value = Offset(geo[0] + geo[1] * k + geo[2] / 2, top + handH * 0.5f); useNow(now[k]) }
                }
            },
    ) {
        hand.forEachIndexed { i, card ->
            val canUse = card.id in tappable
            val mid = (n - 1) / 2f
            val bend = if (n <= 1) 0f else (i - mid) / maxOf(mid, 1f)
            val stand = remember(card.id) { Animatable(0f) }
            val goal = when { card.id == sent -> 2.4f; i == pressed -> 2f; canUse -> 1f; else -> 0f }
            LaunchedEffect(goal) { stand.animateTo(goal, Motion.snappy(still)) }
            val k = fresh.indexOf(card.id)
            val come = remember(card.id) { Animatable(if (k >= 0 && !still) 0f else 1f) }
            LaunchedEffect(card.id) {
                if (come.value >= 1f) return@LaunchedEffect
                val land = arrivals.getOrNull(arrivals.size - fresh.size + k)?.let { it.at + it.ms }
                if (land != null) snapshotFlow { reel.ms }.first { it == REST || it >= land }
                come.animateTo(1f, tween(380))
            }
            val dimmed = (mine || gives != null) && !canUse
            val seen = knownBy(card.id)
            val desc = card.name + (if (card.id == drawn) ", just drawn" else "") + (if (seen.isNotEmpty()) ", known to " + seen.joinToString(" and ") { within(nameAt(names, it)) } else "") +
                if (gives != null && canUse) ", can be given" else if (canUse) ", can be played" else ""
            Box(
                Modifier.offset((left0 + step * i).dp, 14.dp)
                    .graphicsLayer {
                        val ms = reel.ms
                        val dealt = if (ms != REST && plan.dealing) plan.flights.count { it.to == me && it.kind == Fly.DEAL && ms >= it.at + it.ms } else Int.MAX_VALUE
                        alpha = (if (i < dealt) 1f else 0f) * (if (k >= 0 && come.value <= 0f) 0f else 1f)
                        translationY = -stand.value * 9.dp.toPx() + bend * bend * 8.dp.toPx() + (1 - come.value) * 30.dp.toPx()
                        rotationZ = bend * 7f
                        rotationY = (1 - come.value) * 180f
                        scaleX = 1f + 0.05f * (stand.value - 1f).coerceIn(0f, 1f); scaleY = scaleX
                        cameraDistance = 12f * density
                        shadowElevation = (2f + 3f * stand.value).dp.toPx(); shape = CARD; clip = false
                    }
                    .clearAndSetSemantics {
                        contentDescription = desc
                        if (canUse) onClick(if (gives != null) "Give" else "Play") { launch.value = Offset(left0 + step * i + cw / 2, top + handH * 0.5f); use(card); true }
                    },
            ) {
                CardFace(card, cw.dp)
                if (dimmed) Box(Modifier.size(cw.dp, (cw * 1.5f).dp).clip(CARD).background(Color.Black.copy(alpha = if (c.dark) 0.45f else 0.28f)))
                if (seen.isNotEmpty()) Canvas(Modifier.align(Alignment.TopEnd).offset((-3).dp, 3.dp).size(16.dp)) {
                    drawCircle(Color.White, size.minDimension / 2)
                    eye(center, size.minDimension * 0.36f, c.ink, Color.White, 1.4f.dp.toPx())
                }
                if (card.id == drawn) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp).size(18.dp, 3.dp).clip(Shape.full).background(c.ink))
            }
        }
    }
}
