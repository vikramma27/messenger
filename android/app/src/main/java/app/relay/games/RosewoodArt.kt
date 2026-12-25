package app.relay.games

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

// The things of Rosewood, all drawn here: the board of four matched sheets of wood, its woven inlay, the pockets with their
// nets, the coins (turned buttons), the queen, the striker. Everything is measured in the board's own units, hundredths of a
// millimetre from its middle; whoever draws scales them to the screen. The lamp hangs over the middle: shadows fall outwards.

/** Half of the board with its frame. */
internal const val WHOLE = 37_000f + RAIL
private const val EDGE = 37_000f
private const val R = 1590f
private const val S = 2065f
private const val P = 2225f
private const val H = EDGE - P

private val CREAM = Color(0xFFF3E3C6)
private val ROSE = Color(0xFFB93A58)
private val BRASS = Color(0xFFCFA257)

internal fun noise(n: Float): Float { val x = sin(n * 12.9898f) * 43758.547f; return x - kotlin.math.floor(x) }

/** The colours and lights of the board, made once for a theme. */
internal class RoseInk(val dark: Boolean, val dyes: List<Color>, val rose: Color) {
    val cream = if (dark) Color(0xFFE6D3B1) else CREAM
    val brass = if (dark) Color(0xFFB08844) else BRASS
    val fieldA = if (dark) Color(0xFFA0623F) else Color(0xFFCB8C61)
    val fieldB = if (dark) Color(0xFF71402A) else Color(0xFFA5643F)
    val grain = if (dark) Color(0xFF3B170F) else Color(0xFF6A2E1C)
    val frameA = if (dark) Color(0xFF4A1F19) else Color(0xFF6B2E25)
    val frameB = if (dark) Color(0xFF260E0B) else Color(0xFF3E1713)

    private fun turned(light: Color, body: Color, edge: Color, r: Float) = Brush.radialGradient(0f to light, 0.45f to body, 0.9f to body, 1f to edge, center = Offset(-0.3f * r, -0.36f * r), radius = 1.45f * r)
    val pale = turned(Color(0xFFFFF8E8), Color(0xFFF0DDB8), Color(0xFFC29B66), R)
    val brown = turned(Color(0xFF7A5141), Color(0xFF3B211B), Color(0xFF1C0D0B), R)
    val queen = turned(Color(0xFFF7A9BB), lerp(rose, Color(0xFFD2486A), 0.5f), Color(0xFF7D1C35), R)
    val discs = dyes.map { d -> turned(lerp(d, Color.White, 0.62f), d, lerp(d, Color.Black, 0.45f), S) }
    val shadow = Brush.radialGradient(0f to Color.Black.copy(alpha = 0.5f), 0.68f to Color.Black.copy(alpha = 0.4f), 1f to Color.Transparent, center = Offset.Zero, radius = 1.22f)
    val lamp = Brush.radialGradient(0f to Color(0xFFFFE3AE).copy(alpha = 0.55f), 0.4f to Color(0xFFFFD592).copy(alpha = 0.24f), 1f to Color.Transparent, center = Offset.Zero, radius = 26_000f)
}

/** The grain of one sheet; the four of the board are the same sheet, mirrored, as an inlayer matches them. Made once. */
private val sheet: List<Triple<Path, Float, Float>> by lazy {
    (0 until 44).map { j ->
        val d = j / 43f
        val at = EDGE * (d * 1.3f - 0.12f)
        val path = Path()
        for (s in 0..28) {
            val u = s / 28f
            // Near the middle the lines arch as wood does round its heart, and run out calmly to the edge.
            val y = at + 9500f * exp(-4.5f * u * u) * (1f - 0.75f * d) + 700f * sin(4.2f * u + 7f * d) + 260f * sin(11f * u + 17f * d)
            if (s == 0) path.moveTo(0f, y) else path.lineTo(EDGE * u, y)
        }
        Triple(path, 90f + 420f * noise(j + 0.7f) * noise(j + 3.1f), 0.10f + 0.24f * noise(j + 9.3f))
    }
}

/** Lines that run along the frame. */
private val rail: List<Triple<Path, Float, Float>> by lazy {
    (0 until 7).map { j ->
        val path = Path()
        for (s in 0..40) { val x = -WHOLE + 2 * WHOLE * s / 40f; val y = EDGE + RAIL * (j + 0.5f) / 7 + 170f * sin(s * 0.55f + j * 1.7f); if (s == 0) path.moveTo(x, y) else path.lineTo(x, y) }
        Triple(path, 90f + 130f * noise(j + 5.5f), 0.12f + 0.16f * noise(j + 2.2f))
    }
}

/** A line of the inlay: two threads laid round each other in a groove. */
private fun DrawScope.woven(path: Path, w: Float, ink: RoseInk) {
    drawPath(path, ink.frameB.copy(alpha = 0.55f), style = Stroke(w * 1.35f, cap = StrokeCap.Round))
    drawPath(path, ink.cream, style = Stroke(w, cap = StrokeCap.Butt))
    drawPath(path, ROSE.copy(alpha = 0.9f), style = Stroke(w * 0.94f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(w * 0.85f, w * 1.15f)), cap = StrokeCap.Butt))
    drawPath(path, ink.frameB.copy(alpha = 0.5f), style = Stroke(w * 0.94f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(w * 0.14f, w * 0.86f), w * 0.07f), cap = StrokeCap.Butt))
}

/** What the board throws on the table: soft, and more of it below than above. Drawn under the board, because the board's own picture ends at its edge. */
internal fun DrawScope.boardShadow(ink: RoseInk) {
    for (n in 0..15) {
        val o = n * n * 13f + n * 30f // closer together near the board, so no single step is seen
        drawRoundRect(Color.Black.copy(alpha = if (ink.dark) 0.05f else 0.024f), Offset(-WHOLE + 500f - o, -WHOLE + 1100f - o), Size(2 * WHOLE - 1000f + 2 * o, 2 * WHOLE - 600f + 2 * o), CornerRadius(3400f + o))
    }
}

/** The board as it hangs under the lamp, without anything that moves. [sides]: the seat at each side as it is seen (0 at the bottom, then clockwise), or -1. */
internal fun DrawScope.roseBoard(ink: RoseInk, sides: List<Int>, seats: Int) {
    val all = Size(2 * WHOLE, 2 * WHOLE)
    val corner = CornerRadius(3600f)
    drawRoundRect(Brush.linearGradient(listOf(ink.frameA, ink.frameB), Offset(-WHOLE, -WHOLE), Offset(WHOLE, WHOLE)), Offset(-WHOLE, -WHOLE), all, corner)
    val around = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(-WHOLE, -WHOLE, WHOLE, WHOLE, corner)) }
    withTransform({ clipPath(around) }) {
        for (side in 0..3) rotate(side * 90f, Offset.Zero) {
            // Each bar of the frame is its own piece of wood, cut at the corners to 45 degrees.
            withTransform({ clipPath(Path().apply { moveTo(-WHOLE, WHOLE); lineTo(WHOLE, WHOLE); lineTo(EDGE - 200f, EDGE - 200f); lineTo(-EDGE + 200f, EDGE - 200f); close() }) }) {
                for ((p, w, a) in rail) drawPath(p, Color.Black.copy(alpha = a), style = Stroke(w))
            }
            drawLine(Color.Black.copy(alpha = 0.4f), Offset(EDGE, EDGE), Offset(WHOLE, WHOLE), 110f)
        }
    }
    drawRoundRect(Color.White.copy(alpha = 0.16f), Offset(-WHOLE + 160f, -WHOLE + 160f), Size(all.width - 320f, all.height - 320f), CornerRadius(3500f), style = Stroke(150f))

    // The nets along the frame, for those who sit there: a groove with crossed thread.
    for (side in 0..3) {
        val seat = sides[side]
        rotate(side * 90f, Offset.Zero) {
            val y = EDGE + RAIL / 2
            if (seat < 0) {
                drawLine(ink.brass.copy(alpha = 0.5f), Offset(-EDGE + 6000f, y), Offset(EDGE - 6000f, y), 130f, StrokeCap.Round)
            } else {
                val from = if (seats == 2) -18_700f else -32_700f
                val to = if (seats == 2) 18_700f else 32_700f
                val h = 3560f
                drawRoundRect(Color.Black.copy(alpha = 0.36f), Offset(from, y - h / 2), Size(to - from, h), CornerRadius(h / 2))
                withTransform({ clipPath(Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(from, y - h / 2, to, y + h / 2, CornerRadius(h / 2))) }) }) {
                    var x = from - h
                    while (x < to) {
                        drawLine(ink.cream.copy(alpha = 0.16f), Offset(x, y - h / 2), Offset(x + h, y + h / 2), 90f)
                        drawLine(ink.cream.copy(alpha = 0.16f), Offset(x + h, y - h / 2), Offset(x, y + h / 2), 90f)
                        x += 890f
                    }
                }
                drawRoundRect(dyeAt(ink, seat).copy(alpha = 0.95f), Offset(from, y - h / 2), Size(to - from, h), CornerRadius(h / 2), style = Stroke(190f))
                if (seats == 2) for (n in 0..9) drawCircle(if (n == 9) ROSE else ink.cream.copy(alpha = 0.7f), if (n == 9) 420f else 300f, Offset(slotAt(2, n.toFloat()), y))
                if (seats == 2) seatShape(seat, Offset(from - 1900f, y), 1050f, dyeAt(ink, seat))
            }
        }
    }

    // The field: four matched sheets, darker towards the edge.
    drawRect(ink.fieldA, Offset(-EDGE, -EDGE), Size(2 * EDGE, 2 * EDGE))
    for (q in 0..3) withTransform({ scale(if (q % 2 == 0) 1f else -1f, if (q < 2) 1f else -1f, Offset.Zero) }) {
        clipRect(0f, 0f, EDGE, EDGE) { for ((p, w, a) in sheet) drawPath(p, ink.grain.copy(alpha = a), style = Stroke(w, cap = StrokeCap.Round)) }
    }
    drawLine(ink.grain.copy(alpha = 0.35f), Offset(0f, -EDGE), Offset(0f, EDGE), 70f)
    drawLine(ink.grain.copy(alpha = 0.35f), Offset(-EDGE, 0f), Offset(EDGE, 0f), 70f)
    drawRect(Brush.radialGradient(0f to Color.Transparent, 0.55f to ink.fieldB.copy(alpha = 0.25f), 1f to ink.fieldB.copy(alpha = 0.9f), center = Offset.Zero, radius = EDGE * 1.38f), Offset(-EDGE, -EDGE), Size(2 * EDGE, 2 * EDGE))

    // The rose of the middle: eight petals in two woods, round them the woven circle.
    for (n in 0 until 8) rotate(n * 45f, Offset.Zero) {
        val petal = Path().apply { moveTo(0f, -1750f); cubicTo(1050f, -3250f, 2250f, -4900f, 0f, -7300f); cubicTo(-2250f, -4900f, -1050f, -3250f, 0f, -1750f); close() }
        drawPath(petal, if (n % 2 == 0) ROSE.copy(alpha = 0.34f) else ink.cream.copy(alpha = 0.22f))
        drawPath(petal, ink.cream.copy(alpha = 0.55f), style = Stroke(110f, join = StrokeJoin.Round))
    }
    drawCircle(ROSE.copy(alpha = 0.85f), R, Offset.Zero)
    drawCircle(ink.cream, R, Offset.Zero, style = Stroke(150f))
    woven(Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset.Zero, 8500f)) }, 640f, ink)

    for (side in 0..3) rotate(side * 90f, Offset.Zero) {
        // The base line: one woven line, one thin one, and a round at each end.
        val y = BASE.toFloat()
        woven(Path().apply { moveTo(-LINE_REACH.toFloat(), y + R); lineTo(LINE_REACH.toFloat(), y + R) }, 480f, ink)
        drawLine(ink.cream.copy(alpha = 0.9f), Offset(-LINE_REACH.toFloat(), y - R), Offset(LINE_REACH.toFloat(), y - R), 150f)
        for (x in listOf(-LINE_REACH.toFloat(), LINE_REACH.toFloat())) {
            drawCircle(ink.fieldA, R + 240f, Offset(x, y))
            drawCircle(ROSE.copy(alpha = 0.9f), R - 330f, Offset(x, y))
            drawCircle(ink.cream, R, Offset(x, y), style = Stroke(200f))
            drawCircle(ink.cream, 330f, Offset(x, y))
        }
        // The arrow to the corner: a thin line that ends in a loop, as a thread does.
        rotate(45f, Offset.Zero) {
            drawLine(ink.cream.copy(alpha = 0.8f), Offset(0f, 27_500f), Offset(0f, 43_500f), 140f, StrokeCap.Round)
            drawPath(Path().apply { moveTo(-900f, 42_300f); lineTo(0f, 43_800f); lineTo(900f, 42_300f) }, ink.cream.copy(alpha = 0.8f), style = Stroke(140f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawArc(ink.cream.copy(alpha = 0.8f), -30f, 240f, false, Offset(-1700f, 24_300f), Size(3400f, 3400f), style = Stroke(140f, cap = StrokeCap.Round))
            drawCircle(ROSE, 420f, Offset(0f, 26_000f))
        }
    }

    // The cushions: the frame stands a little higher than the field and throws a shadow into it.
    drawRect(Color.Black.copy(alpha = 0.20f), Offset(-EDGE + 350f, -EDGE + 350f), Size(2 * EDGE - 700f, 2 * EDGE - 700f), style = Stroke(700f))
    drawRect(Color.Black.copy(alpha = 0.30f), Offset(-EDGE + 130f, -EDGE + 130f), Size(2 * EDGE - 260f, 2 * EDGE - 260f), style = Stroke(260f))
    drawRect(Color.White.copy(alpha = 0.22f), Offset(-EDGE - 60f, -EDGE - 60f), Size(2 * EDGE + 120f, 2 * EDGE + 120f), style = Stroke(130f))

    // The pockets: deep, with a net of thread, in a ring of brass.
    for (n in 0..3) {
        val at = Offset(if (n % 3 == 0) -H else H, if (n < 2) -H else H)
        drawCircle(Color.Black.copy(alpha = 0.35f), P + 620f, at + Offset(0f, 160f))
        drawCircle(ink.brass, P + 380f, at)
        drawCircle(Color(0xFF150A08), P, at)
        withTransform({ clipPath(Path().apply { addOval(androidx.compose.ui.geometry.Rect(at, P - 60f)) }) }) {
            drawCircle(Brush.radialGradient(listOf(Color.Black, Color(0xFF3A1E16)), at + Offset(0f, 300f), P * 1.05f), P, at)
            for (k in -4..4) {
                drawLine(ink.cream.copy(alpha = 0.42f), at + Offset(k * 760f - P, -P), at + Offset(k * 760f + P, P), 95f)
                drawLine(ink.cream.copy(alpha = 0.42f), at + Offset(k * 760f + P, -P), at + Offset(k * 760f - P, P), 95f)
            }
        }
        drawCircle(Color.Black.copy(alpha = 0.35f), P - 190f, at + Offset(0f, -140f), style = Stroke(420f))
        drawCircle(Color.White.copy(alpha = 0.45f), P + 380f, at, style = Stroke(90f))
    }

    // The lamp's light on the varnish.
    drawRoundRect(Brush.radialGradient(0f to Color(0xFFFFEBC4).copy(alpha = if (ink.dark) 0.26f else 0.36f), 0.5f to Color(0xFFFFE0AA).copy(alpha = if (ink.dark) 0.07f else 0.10f), 1f to Color.Black.copy(alpha = if (ink.dark) 0.30f else 0.12f), center = Offset(-3000f, -9000f), radius = WHOLE * 1.35f), Offset(-WHOLE, -WHOLE), all, corner)
}

private fun dyeAt(ink: RoseInk, seat: Int) = ink.dyes[seat.coerceIn(0, 3)]

// Every line that is drawn while something moves is made once.
private val THIN = Stroke(130f)
private val LOOP = Stroke(210f)
private val GROOVE = Stroke(120f)
private val MILLED = Stroke(260f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(330f, 226f)))
private val RING = Stroke(170f)
private val SHINE = Stroke(150f, cap = StrokeCap.Round)
private val UNDER = Stroke(300f, cap = StrokeCap.Round)
private val CORD = Stroke(270f, cap = StrokeCap.Round)
private val PLY = Stroke(230f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(330f, 390f)))
private val BOW = Stroke(230f, join = StrokeJoin.Round)
private val bow = Path().apply { for (k in listOf(-1f, 1f)) { moveTo(0f, 0f); cubicTo(k * 500f, -1050f, k * 1500f, -700f, 0f, 0f) } }

/** A coin: a turned button with four holes. The pale one has a smooth rim with a line in it, the dark one a milled rim; the queen has a knot instead of holes. */
internal fun DrawScope.coin(ink: RoseInk, i: Int, x: Float, y: Float, size: Float = 1f, dark: Float = 0f, alpha: Float = 1f, lifted: Boolean = false) {
    if (alpha <= 0f) return
    val far = if (lifted) 900f else 150f
    translate(x + x * 0.008f + far * 0.4f, y + y * 0.008f + far) { scale(R * size, R * size, Offset.Zero) { drawCircle(ink.shadow, 1.22f, Offset.Zero, alpha = alpha * (1 - dark) * if (lifted) 0.6f else 1f) } }
    withTransform({ translate(x, y); scale(size, size, Offset.Zero) }) {
        drawCircle(if (i == 0) ink.queen else if (i < 10) ink.pale else ink.brown, R, Offset.Zero, alpha = alpha)
        // As it runs it turns: by where it lies, so that it never jumps.
        rotate((x + y) * 0.011f + i * 37f, Offset.Zero) {
            when {
                i == 0 -> {
                    val c = Color(0xFFFFF1E4).copy(alpha = alpha)
                    drawCircle(c, R * 0.8f, Offset.Zero, style = THIN)
                    drawCircle(c, R * 0.25f, Offset(-R * 0.27f, 0f), style = LOOP)
                    drawCircle(c, R * 0.25f, Offset(R * 0.27f, 0f), style = LOOP)
                    drawLine(c, Offset(0f, 0f), Offset(-R * 0.36f, R * 0.56f), 200f, StrokeCap.Round)
                    drawLine(c, Offset(0f, 0f), Offset(R * 0.36f, R * 0.56f), 200f, StrokeCap.Round)
                    drawCircle(c, R * 0.13f, Offset.Zero)
                }
                i < 10 -> {
                    drawCircle(Color(0xFF8C5F36).copy(alpha = 0.75f * alpha), R * 0.74f, Offset.Zero, style = GROOVE)
                    holes(Color(0xFF5B3520).copy(alpha = alpha), Color(0xFFB04A5C).copy(alpha = alpha))
                }
                else -> {
                    drawCircle(Color(0xFFD9B58A).copy(alpha = 0.8f * alpha), R * 0.86f, Offset.Zero, style = MILLED)
                    holes(Color(0xFFF0DDB8).copy(alpha = alpha), Color(0xFFC9A46C).copy(alpha = 0.8f * alpha))
                }
            }
        }
        drawCircle(Color.White.copy(alpha = (if (i in 1..9) 0.75f else 0.32f) * alpha), R * 0.17f, Offset(-R * 0.46f, -R * 0.52f))
        if (dark > 0f) drawCircle(Color.Black.copy(alpha = dark * alpha), R, Offset.Zero)
    }
}

private fun DrawScope.holes(hole: Color, thread: Color) {
    val o = R * 0.26f
    drawLine(thread, Offset(-o, -o), Offset(o, o), 130f)
    drawLine(thread, Offset(o, -o), Offset(-o, o), 130f)
    for (a in 0..3) drawCircle(hole, R * 0.135f, Offset(if (a % 2 == 0) -o else o, if (a < 2) -o else o))
}

/** The striker: a large polished disc in the seat's colour with the seat's shape in it. */
internal fun DrawScope.striker(ink: RoseInk, seat: Int, x: Float, y: Float, size: Float = 1f, dark: Float = 0f, alpha: Float = 1f) {
    if (alpha <= 0f) return
    translate(x + x * 0.008f + 70f, y + y * 0.008f + 230f) { scale(S * size, S * size, Offset.Zero) { drawCircle(ink.shadow, 1.22f, Offset.Zero, alpha = alpha * (1 - dark)) } }
    withTransform({ translate(x, y); scale(size, size, Offset.Zero) }) {
        drawCircle(ink.discs[seat.coerceIn(0, 3)], S, Offset.Zero, alpha = alpha)
        drawCircle(Color.White.copy(alpha = 0.92f * alpha), S * 0.8f, Offset.Zero, style = RING)
        drawCircle(Color.Black.copy(alpha = 0.18f * alpha), S * 0.71f, Offset.Zero, style = GROOVE)
        seatShape(seat, Offset.Zero, S * 0.46f, Color.White.copy(alpha = 0.95f * alpha))
        drawArc(Color.White.copy(alpha = 0.55f * alpha), 200f, 62f, false, Offset(-S * 0.92f, -S * 0.92f), Size(S * 1.84f, S * 1.84f), style = SHINE)
        if (dark > 0f) drawCircle(Color.Black.copy(alpha = dark * alpha), S, Offset.Zero)
    }
}

/** The thread that ties itself round the covered queen: twice round, then a bow. */
internal fun DrawScope.tied(x: Float, y: Float, share: Float, ink: RoseInk) {
    if (share <= 0f) return
    translate(x, y) {
        val round = span((share * 1000).toLong(), 0, 720)
        val r = R + 130f
        drawArc(Color.Black.copy(alpha = 0.3f), -90f, 360f * minOf(1f, round * 2f), false, Offset(-r, -r + 90f), Size(2 * r, 2 * r), style = UNDER)
        drawArc(ink.cream, -90f, 360f * minOf(1f, round * 2f), false, Offset(-r, -r), Size(2 * r, 2 * r), style = CORD)
        if (round > 0.5f) drawArc(ROSE, -90f, 360f * (round * 2f - 1f), false, Offset(-r, -r), Size(2 * r, 2 * r), style = PLY)
        val grown = settle(span((share * 1000).toLong(), 700, 1000))
        if (grown > 0f) withTransform({ translate(0f, -r); scale(grown, grown, Offset.Zero) }) {
            drawPath(bow, ink.cream, style = BOW)
            drawLine(ink.cream, Offset.Zero, Offset(-520f, 640f), 220f, StrokeCap.Round)
            drawLine(ink.cream, Offset.Zero, Offset(520f, 640f), 220f, StrokeCap.Round)
            drawCircle(ink.cream, 260f, Offset.Zero)
        }
    }
}

// ---- the emblem: the board from above, the coins in the middle, a striker on its way

/** The board with its four pockets, a few coins and the striker. In its scene ([p] from 0 to 1) the thread is let go, a coin runs into the corner and a new one lies down. */
internal fun DrawScope.rosewoodEmblem(color: Color, ground: Color, p: Float = 1f) {
    val w = size.minDimension
    val o = Offset((size.width - w) / 2, (size.height - w) / 2)
    fun at(x: Float, y: Float) = o + Offset(w * x, w * y)
    val pen = w * 0.05f
    drawRoundRect(color.copy(alpha = 0.18f), at(0.1f, 0.1f), Size(w * 0.8f, w * 0.8f), CornerRadius(w * 0.1f))
    drawRoundRect(color, at(0.1f, 0.1f), Size(w * 0.8f, w * 0.8f), CornerRadius(w * 0.1f), style = Stroke(pen))
    for (x in listOf(0.2f, 0.8f)) for (y in listOf(0.2f, 0.8f)) drawCircle(color, w * 0.062f, at(x, y))
    drawLine(color, at(0.3f, 0.78f), at(0.7f, 0.78f), w * 0.022f, StrokeCap.Round)
    fun button(x: Float, y: Float, full: Boolean, k: Float = 1f) { if (k <= 0f) return; if (full) drawCircle(color, w * 0.062f * k, at(x, y)) else drawCircle(color, w * 0.05f * k, at(x, y), style = Stroke(w * 0.028f)) }
    button(0.5f, 0.42f, true)
    for (n in 0 until 5) { val a = PI.toFloat() * (0.1f + n * 0.4f); button(0.5f + 0.14f * cos(a), 0.42f + 0.14f * sin(a), n % 2 == 0) }
    // The coin at the upper right is the one that goes home; the striker comes from the line and stops where it was.
    val run = part(p, 0.12f, 0.34f); val roll = out3(part(p, 0.34f, 0.7f)); val back = part(p, 0.84f, 1f)
    val still = p >= 1f
    val sx = 0.4f; val sy = 0.78f; val cx = 0.66f; val cy = 0.34f
    val hx = cx - 0.075f; val hy = cy + 0.127f
    val x = if (still) sx else sx + (hx - sx) * run * (1 - back); val y = if (still) sy else sy + (hy - sy) * run * (1 - back)
    if (still) button(cx, cy, false) else if (roll <= 0f) button(cx, cy, false) else if (back > 0f) button(cx, cy, false, back) else button(cx + (0.8f - cx) * roll, cy + (0.2f - cy) * roll, false, 1f - 0.5f * part(roll, 0.85f, 1f))
    drawCircle(ground, w * 0.09f, at(x, y)); drawCircle(color, w * 0.078f, at(x, y)); drawCircle(ground, w * 0.045f, at(x, y), style = Stroke(w * 0.018f))
}
