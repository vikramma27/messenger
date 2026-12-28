package app.relay.games

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.relay.ui.CardDye
import app.relay.ui.Type
import app.relay.ui.Ui
import kotlinx.serialization.json.JsonObject

// The cards of Shades. A whole face in its colour, as everybody knows such cards: red, yellow, green, blue, and black for the two that choose
// a colour. The figure stands large in the middle and small in two corners, so that the strip one sees of a card in a full hand is enough.
// What is ours: the cloth the face is woven of, the seam round it, the light from the left, the letters, and the small shape under the corner
// figure, which says the colour once more to whoever sees colours weakly.

/** The colours by the names the service has always used for them (older apps at the same table know no others). */
internal val suitIds = listOf("neelam", "manjal", "pachai", "kaavi")
internal val suitNames = listOf("Blue", "Yellow", "Green", "Red")
internal fun suitName(id: String) = suitNames.getOrNull(suitIds.indexOf(id)) ?: "Any"

/** The colour of a suit, in the order of [suitIds]; -1: the black of the cards that choose one. */
internal fun CardDye.suit(i: Int): Color = when (i) { 0 -> blue; 1 -> yellow; 2 -> green; 3 -> red; else -> black }
/** The colour of the figures on it. */
internal fun CardDye.figure(i: Int): Color = if (i == 1) onYellow else on

internal class PlayCard(val id: Int, val suit: String, val kind: String, val value: Int) {
    constructor(o: JsonObject) : this(o.int("id"), o.str("suit"), o.str("kind"), o.int("value", 0))

    val name: String get() = when (kind) {
        "num" -> "${suitName(suit)} $value"
        "pause" -> "${suitName(suit)} Skip"
        "turn" -> "${suitName(suit)} Reverse"
        "take2" -> "${suitName(suit)} Draw two"
        "xray" -> "${suitName(suit)} X-ray"
        "gift" -> "${suitName(suit)} Gift"
        "trade" -> "${suitName(suit)} Trade"
        "any4" -> "Wild draw four"
        else -> "Wild"
    }
}

internal fun cardsOf(o: JsonObject?, key: String): List<PlayCard> = o?.objs(key).orEmpty().map(::PlayCard)

/** Blue is a ring; yellow a square, green a triangle, red a diamond. */
internal fun DrawScope.suitShape(suit: Int, at: Offset, r: Float, color: Color) {
    if (suit == 0) drawCircle(color, r * 0.8f, at, style = Stroke(r * 0.45f)) else seatShape(suit, at, r, color)
}

/** A round patch in the colour, with its shape. */
@Composable
internal fun SuitMark(suit: Int, side: Dp = 20.dp) {
    val dye = Ui.c.cards
    Canvas(Modifier.size(side)) { drawCircle(dye.suit(suit)); suitShape(suit, center, size.minDimension * 0.27f, dye.figure(suit)) }
}

internal val CARD_EDGE = RoundedCornerShape(10.dp)
internal val SMALL_CARD = RoundedCornerShape(4.dp)
internal val MADDER = Color(0xFFE1715A)

/** An almond eye with its pupil: the X-ray, and the mark on my cards that somebody knows. */
internal fun DrawScope.eye(at: Offset, r: Float, color: Color, hole: Color, line: Float) {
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

/** Threads over and under each other, only light and shade: one small tile for every size, laid over any colour. */
private val weaves = HashMap<Int, ShaderBrush>()
private fun weave(thread: Int): ShaderBrush = synchronized(weaves) {
    weaves.getOrPut(thread) {
        val n = 2 * thread
        val b = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888)
        for (y in 0 until n) for (x in 0 until n) {
            val over = (x / thread + y / thread) % 2 == 0
            val along = if (over) y % thread else x % thread // across the thread that lies on top here
            val shade = if (thread < 2) (if (over) Color.White.copy(alpha = 0.05f) else Color.Black.copy(alpha = 0.05f))
            else if (along == thread - 1) Color.Black.copy(alpha = 0.13f) else if (along == 0) Color.White.copy(alpha = 0.10f) else if (over) Color.White.copy(alpha = 0.03f) else Color.Transparent
            b.setPixel(x, y, shade.toArgb())
        }
        ShaderBrush(ImageShader(b.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
    }
}

/** The signs that everybody knows, as large as [s] is wide: the barred circle, two arrows, and those of the new cards. */
private fun DrawScope.sign(kind: String, at: Offset, s: Float, ink: Color, ground: Color, dye: CardDye) {
    val line = s * 0.15f
    val pen = Stroke(line, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (kind) {
        "pause" -> {
            val r = (s - line) / 2; val d = r * 0.707f
            drawCircle(ink, r, at, style = pen)
            drawLine(ink, at + Offset(-d, d), at + Offset(d, -d), line)
        }
        "turn" -> for (k in 0..1) { // one goes up, the other comes down
            val way = if (k == 0) -1f else 1f
            val x = at.x + way * s * 0.24f; val tip = Offset(x, at.y + way * s * 0.46f)
            drawPath(Path().apply { moveTo(x, at.y - way * s * 0.46f); lineTo(tip.x, tip.y); moveTo(tip.x - s * 0.19f, tip.y - way * s * 0.22f); lineTo(tip.x, tip.y); lineTo(tip.x + s * 0.19f, tip.y - way * s * 0.22f) }, ink, style = pen)
        }
        "any" -> { // the four colours, each with its shape
            val r = s / 2
            for (i in 0..3) {
                val x = if (i % 2 == 0) -1f else 1f; val y = if (i < 2) -1f else 1f
                drawArc(dye.suit(i), when (i) { 0 -> 180f; 1 -> 270f; 2 -> 90f; else -> 0f }, 90f, true, at - Offset(r, r), Size(s, s))
                if (s > 14.dp.toPx()) suitShape(i, at + Offset(x, y) * (r * 0.44f), r * 0.17f, dye.figure(i))
            }
            drawLine(ground, at - Offset(r, 0f), at + Offset(r, 0f), s * 0.035f); drawLine(ground, at - Offset(0f, r), at + Offset(0f, r), s * 0.035f)
        }
        "any4" -> { // a band of the four colours round the number
            val wide = s * 0.13f; val r = (s - wide) / 2
            for (i in 0..3) drawArc(dye.suit(i), when (i) { 0 -> 184f; 1 -> 274f; 2 -> 94f; else -> 4f }, 82f, false, at - Offset(r, r), Size(2 * r, 2 * r), style = Stroke(wide))
        }
        "xray" -> eye(at, s / 2, ink, ground, line * 0.7f)
        "gift" -> { // a bundle of cloth tied with a bow
            val bw = s * 0.84f; val bh = s * 0.62f; val tl = Offset(at.x - bw / 2, at.y - bh / 2 + s * 0.12f); val thin = Stroke(line * 0.7f)
            drawRoundRect(ink, tl, Size(bw, bh), CornerRadius(s * 0.08f), style = thin)
            drawLine(ink, Offset(at.x, tl.y), Offset(at.x, tl.y + bh), line * 0.7f)
            drawLine(ink, Offset(tl.x, tl.y + bh * 0.45f), Offset(tl.x + bw, tl.y + bh * 0.45f), line * 0.7f)
            for (x in listOf(-0.29f, 0.01f)) drawOval(ink, Offset(at.x + s * x, tl.y - s * 0.22f), Size(s * 0.28f, s * 0.21f), style = thin)
        }
        "trade" -> for (k in 0..1) { // two arrows passing each other: a whole hand goes and another comes
            val way = if (k == 0) 1f else -1f
            val y = at.y - way * s * 0.21f; val tip = Offset(at.x + way * s * 0.46f, y)
            drawPath(Path().apply { moveTo(at.x - way * s * 0.46f, y); lineTo(tip.x, tip.y); moveTo(tip.x - way * s * 0.17f, y - s * 0.15f); lineTo(tip.x, tip.y); lineTo(tip.x - way * s * 0.17f, y + s * 0.15f) }, ink, style = Stroke(line * 0.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** What is written on a card of this kind; nothing where a sign says it. */
private fun wordOn(card: PlayCard) = when (card.kind) { "num" -> "${card.value}"; "take2" -> "+2"; "any4" -> "+4"; else -> "" }

/** Everything on one face, measured once for its size. */
private class Face(val card: PlayCard, val dye: CardDye, scope: CacheDrawScope, measure: TextMeasurer, type: TextStyle) {
    val w = scope.size.width
    val h = scope.size.height
    val suit = suitIds.indexOf(card.suit)
    val ground = dye.suit(suit)
    val ink = dye.figure(suit)
    val small = with(scope) { w < 44.dp.toPx() }
    val word = wordOn(card)
    val number = card.kind == "num"
    val large = w * when { card.kind == "any4" -> if (small) 0.50f else 0.38f; number -> if (small) 1.08f else 0.82f; else -> if (small) 0.70f else 0.60f }
    val little = w * if (number) 0.31f else 0.185f
    private val texts: Pair<TextLayoutResult, TextLayoutResult>? = if (word.isEmpty()) null else with(scope) {
        fun of(em: Float) = measure.measure(word, type.copy(fontSize = em.toSp(), lineHeight = (em * 1.2f).toSp(), letterSpacing = 0.sp), softWrap = false, maxLines = 1, density = this)
        of(large) to of(little)
    }
    val woven = if (small) null else weave(with(scope) { (w / 62f).toInt().coerceIn(1, 6) })
    val light = Brush.linearGradient(listOf(Color.White.copy(alpha = 0.13f), Color.Transparent, Color.Black.copy(alpha = 0.10f)), Offset.Zero, Offset(w, h))
    val seam = Stroke(w * 0.013f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(w * 0.05f, w * 0.034f)), cap = StrokeCap.Round)

    /** The figures of our letters are 0.64 of their size high and stand on the line. */
    private fun DrawScope.write(t: TextLayoutResult, em: Float, at: Offset) = drawText(t, ink, Offset(at.x - t.size.width / 2f, at.y + em * 0.32f - t.firstBaseline))

    private fun DrawScope.corner() {
        val at = Offset(w * if (texts != null && !number) 0.205f else 0.175f, w * 0.2f)
        if (texts != null) write(texts.second, little, at) else sign(card.kind, at, w * 0.2f, ink, ground, dye)
        if (number && (card.value == 6 || card.value == 9)) drawLine(ink, at + Offset(-w * 0.055f, w * 0.135f), at + Offset(w * 0.055f, w * 0.135f), w * 0.02f, StrokeCap.Round)
        if (suit >= 0) suitShape(suit, Offset(at.x, w * 0.415f), w * 0.052f, ink)
    }

    fun draw(on: DrawScope) = with(on) {
        drawRect(ground)
        if (woven != null) drawRect(woven)
        drawRect(light)
        val mid = Offset(w / 2, h / 2)
        val edge = w * if (small) 0.05f else 0.028f
        drawRoundRect(dye.edge, Offset(edge / 2, edge / 2), Size(w - edge, h - edge), CornerRadius(if (small) 3.5f.dp.toPx() else 9.dp.toPx()), style = Stroke(edge))
        if (!small) {
            val i = w * 0.06f
            drawRoundRect(ink.copy(alpha = 0.55f), Offset(i, i), Size(w - 2 * i, h - 2 * i), CornerRadius(w * 0.09f), style = seam)
        }
        if (texts != null) write(texts.first, large, mid)
        if (texts == null || card.kind == "any4") sign(card.kind, mid, w * if (card.kind.startsWith("any")) 0.8f else 0.62f, ink, ground, dye)
        // A six upside down is a nine: a thread under them says which side is down.
        if (number && (card.value == 6 || card.value == 9)) { val y = mid.y + large * 0.32f + w * 0.09f; drawLine(ink, Offset(mid.x - w * 0.16f, y), Offset(mid.x + w * 0.16f, y), w * 0.04f, StrokeCap.Round) }
        if (small) { if (suit >= 0 && w > 18.dp.toPx()) suitShape(suit, Offset(mid.x, h - w * 0.2f), w * 0.09f, ink) } else { corner(); rotate(180f, mid) { corner() } }
    }
}

/** The face of a card. [glass]: 0..1, the X-ray light on it. */
@Composable
internal fun CardFace(card: PlayCard, width: Dp, modifier: Modifier = Modifier, glass: (() -> Float)? = null) {
    val dye = Ui.c.cards
    val measure = rememberTextMeasurer(2)
    val type = Type.display
    Box(modifier.size(width, width * 1.5f).clip(if (width < 44.dp) SMALL_CARD else CARD_EDGE).drawWithCache {
        val face = Face(card, dye, this, measure, type)
        onDrawBehind {
            face.draw(this)
            val g = glass?.invoke() ?: 0f
            if (g > 0f) { // the card turns to glass, with a sheen across it
                val w = size.width; val h = size.height
                drawRect(Color.White.copy(alpha = 0.35f * g))
                drawPath(Path().apply { moveTo(w * (-0.2f + g), 0f); lineTo(w * (0.15f + g), 0f); lineTo(w * (-0.25f + g), h); lineTo(w * (-0.6f + g), h); close() }, Color.White.copy(alpha = 0.55f * g))
            }
        }
    })
}

/** The back: ink cloth with a lattice of threads and the knot of the app in the middle. [tied]: a gift, with a band across. */
@Composable
internal fun CardBack(width: Dp, modifier: Modifier = Modifier, tied: Boolean = false) {
    val dye = Ui.c.cards
    val shape = if (width < 44.dp) SMALL_CARD else CARD_EDGE
    Box(modifier.size(width, width * 1.5f).clip(shape).background(dye.back).border(1.dp, dye.edge.copy(alpha = 0.45f), shape).drawWithCache {
        val w = size.width; val h = size.height
        val lattice = Path().apply {
            var x = -h
            while (x < w + h) { moveTo(x, 0f); lineTo(x + h, h); moveTo(x + h, 0f); lineTo(x, h); x += w * 0.18f }
        }
        onDrawBehind {
            drawPath(lattice, Color.White.copy(alpha = 0.09f), style = Stroke(w * 0.025f))
            drawRoundRect(Color.White.copy(alpha = 0.35f), Offset(w * 0.08f, w * 0.08f), Size(w * 0.84f, h - w * 0.16f), CornerRadius(w * 0.08f), style = Stroke(w * 0.018f))
            drawCircle(dye.back, w * 0.2f, center)
            drawCircle(MADDER, w * 0.13f, center, style = Stroke(w * 0.05f))
            drawCircle(MADDER, w * 0.035f, center)
            if (tied) {
                drawLine(MADDER, Offset(w / 2, 0f), Offset(w / 2, h), w * 0.09f)
                drawLine(MADDER, Offset(0f, h * 0.45f), Offset(w, h * 0.45f), w * 0.09f)
            }
        }
    })
}
