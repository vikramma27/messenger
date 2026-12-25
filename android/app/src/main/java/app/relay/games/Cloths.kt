package app.relay.games

import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// The cloths of Twofold: twenty-four patterns sewn on linen, and the plum cloth they are folded into.
// Everything is drawn once into small pictures of the size it has on the tray; what moves only moves those pictures.

/**
 * One pattern: [one] and [many] are its name, [hue] and [other] its two colours. Its [sewn] pieces lie on top of each other, the lowest
 * first: a letter for the colour (m its own, d darker, l lighter, a the other one, c the linen, k the dark thread), a number
 * where it is a line of that width, and the outline in a square of 100 (O x y r is a circle).
 */
internal class Motif(val one: String, val many: String, val hue: Int, val other: Int, vararg val sewn: String) {
    class Piece(val tone: Char, val wide: Float, val path: Path)
    val pieces: List<Piece> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        sewn.map { s ->
            val (how, line) = s.split(':', limit = 2)
            val round = Regex("O(\\S+) (\\S+) (\\S+)").replace(line) { m ->
                val (x, y, r) = m.groupValues.drop(1).map { it.toFloat() }
                "M${x - r} $y A$r $r 0 1 0 ${x + r} $y A$r $r 0 1 0 ${x - r} $y Z"
            }
            Piece(how[0], how.drop(1).toFloatOrNull() ?: 0f, PathParser().parsePathString(round).toPath())
        }
    }
}

/** The number of a pattern at the service is its place here: never change the order, only add at the end. */
internal val motifs = listOf(
    Motif("a bird", "birds", 4, 1,
        "m:M22 44 C22 28 36 22 47 27 C56 31 60 40 70 45 L95 36 L97 46 L73 60 C64 74 42 76 31 64 C25 58 22 52 22 44 Z",
        "d:M42 44 C54 42 66 48 74 57 C62 66 46 62 42 44 Z",
        "a:M23 39 L7 45 L23 50 Z",
        "c:O33 39 3.6",
        "k4:M42 71 L39 89 M53 71 L54 89 M33 89 H45 M48 89 H60",
    ),
    Motif("a knot", "knots", 0, 1,
        "m13:M4 33 C26 33 68 16 68 50 C68 84 26 67 4 67",
        "c20:M80 33.5 C62 31 32 24 32 50 C32 58 34 64 39 67.5",
        "a13:M96 33 C74 33 32 16 32 50 C32 84 74 67 96 67",
        "c20:M39 29.5 C52 27 62 30 66 40",
        "m13:M30 31.5 C50 26 68 24 68 50 C68 55 67 59 65 62",
    ),
    Motif("a bobbin", "bobbins", 5, 7,
        "a:M20 14 C20 11 80 11 80 14 V25 H20 Z",
        "a:M20 75 H80 V86 C80 89 20 89 20 86 Z",
        "m:M29 25 H71 C77 40 77 60 71 75 H29 C23 60 23 40 29 25 Z",
        "l3.4:M27 37 L73 31 M25.5 48 L74.5 42 M25.5 59 L74.5 53 M27 70 L73 64",
        "m4:M72 70 C88 70 82 92 95 92",
    ),
    Motif("a thimble", "thimbles", 7, 1,
        "m:M20 80 L31 34 C37 8 70 12 72 38 L78 84 C62 92 34 90 20 80 Z",
        "d:M17 74 C34 88 62 90 81 79 L82 89 C62 101 32 98 14 85 Z",
        "a:O43 28 3.6",
        "a:O58 29 3.6",
        "a:O37 42 3.6",
        "a:O51 43 3.6",
        "a:O65 44 3.6",
        "a:O34 56 3.6",
        "a:O50 58 3.6",
        "a:O67 58 3.6",
        "a:O31 69 3.6",
        "a:O49 72 3.6",
        "a:O69 71 3.6",
    ),
    Motif("a button", "buttons", 3, 1,
        "m:O50 50 40",
        "d5:O50 50 30",
        "c:O39 39 6.5",
        "c:O61 39 6.5",
        "c:O39 61 6.5",
        "c:O61 61 6.5",
        "a5:M39 39 L61 61 M61 39 L39 61",
    ),
    Motif("a needle", "needles", 0, 7,
        "k:M8 93 L72 21 C78 14 88 13 90 17 C92 21 89 28 83 33 Z",
        "c:M74 28 C78 23 83 20 85 21.5 C86 23 83 27 78.5 31 Z",
        "m5.5:M81 25 C60 6 30 6 22 24 C14 42 44 44 46 58 C48 74 70 66 72 80 C73 88 82 92 92 88",
    ),
    Motif("a lamp", "lamps", 1, 0,
        "m:M35 12 H65 L82 48 H18 Z",
        "d:M18 48 H82 V54 H18 Z",
        "k7:M50 54 V80",
        "k:M30 80 H70 C74 80 76 90 76 90 H24 C24 90 26 80 30 80 Z",
        "a4:M30 61 L24 72 M70 61 L76 72",
    ),
    Motif("a kite", "kites", 0, 1,
        "m:M50 5 L80 36 L50 71 L20 36 Z",
        "a:M50 5 L80 36 H50 Z",
        "a:M50 71 L20 36 H50 Z",
        "k3:M50 5 V71 M20 36 H80",
        "k3.4:M50 71 C40 78 62 84 50 96",
        "m:M50 79 L37 73 V85 Z",
        "m:M54 87 L67 81 V93 Z",
    ),
    Motif("a boat", "boats", 4, 1,
        "m:M8 62 H92 C88 80 76 85 66 85 H32 C22 85 12 78 8 62 Z",
        "k4.5:M48 62 V8",
        "a:M53 10 C76 22 84 40 82 55 H53 Z",
        "l:M43 20 V55 H18 C23 40 31 28 43 20 Z",
        "d4:M8 95 C16 88 24 88 30 94 C36 99 44 88 50 94 C56 99 64 88 70 94 C76 99 84 90 92 94",
    ),
    Motif("a drum", "drums", 7, 0,
        "k5:M24 6 L44 30 M80 4 L60 30",
        "k:O24 7 5",
        "k:O80 6 5",
        "m:M16 40 V72 C16 92 84 92 84 72 V40 Z",
        "c:M16 40 C16 24 84 24 84 40 C84 56 16 56 16 40 Z",
        "d3.5:M16 40 C16 24 84 24 84 40 C84 56 16 56 16 40 Z",
        "a5:M17 50 L30 82 L50 56 L70 82 L83 50",
    ),
    Motif("a leaf", "leaves", 2, 1,
        "m:M14 88 C2 42 36 8 90 10 C94 62 62 98 14 88 Z",
        "c4.6:M10 94 L74 28",
        "c3.6:M34 68 L30 44 M34 68 L58 73 M50 52 L47 28 M50 52 L74 55",
    ),
    Motif("a moon", "moons", 5, 1,
        "m:M66 8 C32 6 8 32 12 60 C16 86 46 100 72 86 C80 82 86 76 90 68 C66 74 46 62 44 42 C42 28 50 14 66 8 Z",
        "a:O70 40 5.5",
        "a:O88 28 4",
        "a:O82 52 3.4",
    ),
    Motif("a fish", "fish", 1, 0,
        "m:M8 50 C22 24 52 22 70 46 L93 26 C88 42 88 58 93 74 L70 54 C52 78 22 76 8 50 Z",
        "a:M40 30 C44 14 56 16 62 34 C54 30 48 28 40 30 Z",
        "d4:M34 36 C42 44 42 56 34 64",
        "d3.4:M48 38 C54 45 54 55 48 62",
        "c:O22 46 4",
    ),
    Motif("a bell", "bells", 1, 7,
        "a6:M50 22 C38 6 62 6 50 22",
        "m:M50 16 C74 18 72 44 76 58 C78 66 88 70 90 78 H10 C12 70 22 66 24 58 C28 44 26 18 50 16 Z",
        "d:M14 72 H86 L90 80 H10 Z",
        "a:O50 87 8.5",
    ),
    Motif("a key", "keys", 7, 1,
        "m9:O30 30 17",
        "m10:M42 42 L88 88",
        "m9:M66 66 L80 52 M78 78 L92 64",
        "a:O30 30 5",
    ),
    Motif("an umbrella", "umbrellas", 6, 1,
        "k5:M50 8 V80 C50 94 30 94 30 80",
        "m:M6 52 C8 22 32 12 50 12 C68 12 92 22 94 52 C86 43 72 43 65 52 C60 43 40 43 35 52 C28 43 14 43 6 52 Z",
        "l:M50 12 C40 20 35 36 35 52 C40 43 60 43 65 52 C65 36 60 20 50 12 Z",
    ),
    Motif("a lotus flower", "lotus flowers", 6, 2,
        "l:M50 74 C24 72 6 58 4 40 C22 40 40 52 50 74 Z",
        "l:M50 74 C76 72 94 58 96 40 C78 40 60 52 50 74 Z",
        "m:M50 74 C32 60 22 40 28 20 C42 28 52 48 50 74 Z",
        "m:M50 74 C68 60 78 40 72 20 C58 28 48 48 50 74 Z",
        "d:M50 76 C36 58 36 30 50 10 C64 30 64 58 50 76 Z",
        "a:M14 78 C34 72 66 72 86 78 C74 92 26 92 14 78 Z",
    ),
    Motif("a pair of scissors", "scissors", 4, 0,
        "k:M44 58 L70 6 C76 14 76 24 72 32 L54 64 Z",
        "d:M56 58 L30 6 C24 14 24 24 28 32 L46 64 Z",
        "m8:O29 78 13",
        "m8:O71 78 13",
        "m9:M53 56 L38 68 M47 56 L62 68",
        "c:O50 53 3.4",
    ),
    Motif("a house", "houses", 0, 4,
        "l:M20 44 H80 V90 H20 Z",
        "m:M50 8 L94 48 H6 Z",
        "m:M66 12 H77 V30 H66 Z",
        "a:M42 62 H58 V90 H42 Z",
        "d:M27 56 H37 V68 H27 Z",
        "d:M63 56 H73 V68 H63 Z",
    ),
    Motif("a cup", "cups", 3, 1,
        "m7:M70 48 C92 42 94 70 68 70",
        "m:M16 40 H74 C74 66 66 80 58 82 H32 C24 80 16 66 16 40 Z",
        "d:M8 84 H82 C80 93 72 94 66 94 H24 C18 94 10 93 8 84 Z",
        "a4.5:M32 32 C24 24 40 20 32 8 M46 32 C38 24 54 20 46 8 M60 32 C52 24 68 20 60 8",
        "a5:M17 52 H73",
    ),
    Motif("a snail", "snails", 2, 0,
        "m:M4 88 C10 80 20 82 28 80 H66 C78 80 76 60 80 50 C84 40 96 46 94 56 C92 72 90 88 74 88 Z",
        "m3.4:M82 48 L76 32 M89 47 L92 30",
        "m:O76 31 3.4",
        "m:O92 29 3.4",
        "a:O42 52 30",
        "c5:M42 54 C36 56 34 46 42 44 C54 42 58 58 46 64 C30 70 20 52 30 40 C42 26 64 36 65 54",
    ),
    Motif("a mango", "mangoes", 1, 2,
        "m:M78 6 C96 26 96 66 76 84 C56 102 22 98 11 76 C0 50 18 31 40 32 C62 33 76 26 78 6 Z",
        "a:M70 38 C76 50 74 64 64 73 C52 84 32 82 26 69 C20 55 30 44 44 45 C56 46 65 44 70 38 Z",
        "c:O46 62 9",
        "c:O81 40 3",
        "c:O80 54 3",
    ),
    Motif("a comb", "combs", 5, 6,
        "m:M8 16 C8 8 92 8 92 16 V44 H8 Z",
        "m:M8 40 H17 V92 L12.5 95 L8 92 Z",
        "m:M23 40 H31 V88 L27 92 L23 88 Z",
        "m:M38 40 H46 V88 L42 92 L38 88 Z",
        "m:M54 40 H62 V88 L58 92 L54 88 Z",
        "m:M69 40 H77 V88 L73 92 L69 88 Z",
        "m:M83 40 H92 V92 L87.5 95 L83 92 Z",
        "a:O30 26 4.6",
        "a:O50 26 4.6",
        "a:O70 26 4.6",
    ),
    Motif("a star", "stars", 4, 1,
        "m:M50 4 L61 38 L96 38 L68 59 L79 94 L50 72 L21 94 L32 59 L4 38 L39 38 Z",
        "l:M50 4 L61 38 L50 52 Z",
        "l:M96 38 L68 59 L50 52 Z",
        "l:M79 94 L50 72 L50 52 Z",
        "l:M21 94 L32 59 L50 52 Z",
        "l:M4 38 L39 38 L50 52 Z",
    ),
)

/** What the pattern [p] is called; a newer service may know more of them than this app. */
internal fun oneOf(p: Int) = motifs.getOrNull(p)?.one ?: "pattern ${p + 1}"
internal fun manyOf(p: Int) = motifs.getOrNull(p)?.many ?: "pair of pattern ${p + 1}"

private val HUES = listOf(Color(0xFFB23A26), Color(0xFFD08A14), Color(0xFF55801F), Color(0xFF0E7C6B), Color(0xFF1B72B4), Color(0xFF5654B8), Color(0xFFC2437A), Color(0xFF7A5230))
private val INK = Color(0xFF3B2F2A)

/** Draws a pattern into a square of side [s] at [o]. One that this app does not know yet is a known one inside a ring of its own. */
internal fun DrawScope.motif(p: Int, o: Offset, s: Float, linen: Color, stitched: Boolean = true) {
    val known = p in motifs.indices
    val m = motifs[if (known) p else (p % motifs.size + motifs.size) % motifs.size]
    val main = HUES[m.hue]
    val other = HUES[m.other]
    translate(o.x, o.y) { scale(s / 100f, s / 100f, Offset.Zero) { scale(if (known) 1f else 0.72f, if (known) 1f else 0.72f, Offset(50f, 50f)) {
        if (stitched) translate(1.6f, 2.6f) { m.pieces.first().let { if (it.wide == 0f) drawPath(it.path, INK.copy(alpha = 0.22f)) else drawPath(it.path, INK.copy(alpha = 0.22f), style = Stroke(it.wide, cap = StrokeCap.Round, join = StrokeJoin.Round)) } }
        for (x in m.pieces) {
            val c = when (x.tone) { 'm' -> main; 'd' -> lerp(main, Color(0xFF140A0A), 0.32f); 'l' -> lerp(main, Color(0xFFFFFAF0), 0.5f); 'a' -> other; 'c' -> linen; else -> INK }
            if (x.wide > 0f) drawPath(x.path, c, style = Stroke(x.wide, cap = StrokeCap.Round, join = StrokeJoin.Round))
            else {
                drawPath(x.path, c)
                // Sewn on: small light stitches along the edge of the larger pieces.
                if (stitched && x.tone != 'c' && x.path.getBounds().let { it.width > 26f && it.height > 12f }) drawPath(x.path, Color.White.copy(alpha = 0.42f), style = Stroke(1.3f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.4f, 3.6f))))
            }
        }
    }
        if (!known) for (k in 0..p % 12) { val a = k * 2 * PI.toFloat() / (p % 12 + 1); drawCircle(main, 5f, Offset(50f + 45f * sin(a), 50f - 45f * cos(a))) }
    } }
}

/** The part of a cloth's width that its hem covers on each side once it lies open. */
internal const val HEM = 0.10f

/** The pictures of the cloths for one size of the tray: [w] by [h] pixels, each with soft corners. */
internal class Cloths(val w: Int, val h: Int, private val density: Float, plum: Color, private val thread: Color, dark: Boolean) {
    private val r = CornerRadius(minOf(w, h) * 0.09f)
    private val dye = plum
    val linen = if (dark) Color(0xFFE3D6BE) else Color(0xFFF5EBD8)
    /** Room around the shadow's picture, in pixels. */
    val pad = (minOf(w, h) * 0.16f).toInt().coerceAtLeast(2)

    private fun picture(width: Int, height: Int, draw: DrawScope.() -> Unit): ImageBitmap = ImageBitmap(width, height).also {
        CanvasDrawScope().draw(Density(density), LayoutDirection.Ltr, Canvas(it), Size(width.toFloat(), height.toFloat()), draw)
    }

    /** The threads of the weave: fine lines across and along, a little uneven. */
    private fun DrawScope.weave(dark: Float, light: Float) {
        val step = (1.7f * density).coerceAtLeast(2f)
        var y = step / 2; var k = 0
        while (y < size.height) { drawLine(Color.Black.copy(alpha = dark * (0.7f + 0.3f * ((k * 7) % 5) / 4f)), Offset(0f, y), Offset(size.width, y), step * 0.28f); y += step; k++ }
        var x = step / 2; k = 0
        while (x < size.width) { drawLine(Color.White.copy(alpha = light * (0.6f + 0.4f * ((k * 5) % 7) / 6f)), Offset(x, 0f), Offset(x, size.height), step * 0.28f); x += step; k++ }
    }

    private fun outline(width: Float, height: Float) = Path().apply { addRoundRect(RoundRect(0f, 0f, width, height, r)) }

    /** The soft shadow of a cloth: [pad] larger on every side. */
    val shadow: ImageBitmap = picture(w + 2 * pad, h + 2 * pad) {
        val n = 9
        for (i in 0 until n) {
            val g = pad * (0.9f - 1.5f * i / n)
            drawRoundRect(Color(0xFF1C0F08).copy(alpha = 0.055f), Offset(pad - g, pad - g), Size(w + 2 * g, h + 2 * g), CornerRadius((r.x + g).coerceAtLeast(1f)))
        }
    }

    private fun DrawScope.folded(tied: Boolean) = clipPath(outline(size.width, size.height)) {
        val m = size.minDimension
        drawRect(dye)
        drawRect(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.20f), Color.Transparent, Color.Black.copy(alpha = 0.20f)), Offset(size.width * 0.1f, 0f), Offset(size.width * 0.9f, size.height)))
        weave(0.16f, 0.10f)
        // The two flaps meet in the middle: the right one a little under the left.
        val c = size.width / 2
        drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.34f), Color.Transparent), c, c + m * 0.10f), Offset(c, 0f), Size(m * 0.10f, size.height))
        drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.22f)), c - m * 0.07f, c), Offset(c - m * 0.07f, 0f), Size(m * 0.07f, size.height))
        drawLine(Color.Black.copy(alpha = 0.45f), Offset(c, 0f), Offset(c, size.height), (m * 0.014f).coerceAtLeast(1f))
        // The running stitch round the edge and beside the seam.
        val dash = PathEffect.dashPathEffect(floatArrayOf(m * 0.055f, m * 0.045f))
        val e = m * 0.075f
        drawRoundRect(thread.copy(alpha = 0.55f), Offset(e, e), Size(size.width - 2 * e, size.height - 2 * e), CornerRadius(r.x * 0.6f), style = Stroke((m * 0.017f).coerceAtLeast(1f), pathEffect = dash))
        // An edge that catches the lamp, and one that does not.
        drawRoundRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.38f), Color.Transparent, Color.Black.copy(alpha = 0.30f))), style = Stroke((m * 0.028f).coerceAtLeast(1f)), cornerRadius = r)
        if (tied) bow(Offset(c, size.height / 2), m * 0.115f, 1f)
    }

    /** The bow that holds the two flaps; [k] from 1 (tied) to 0 (gone). */
    fun DrawScope.bow(at: Offset, s: Float, k: Float) {
        if (k <= 0f) return
        val w = s * 0.24f
        val far = s * (1f + 0.8f * (1 - k))
        for (side in intArrayOf(-1, 1)) {
            val p = Path().apply {
                moveTo(at.x, at.y); cubicTo(at.x + side * far * 0.7f, at.y - s * 1.05f * k, at.x + side * far * 1.55f, at.y - s * 0.15f, at.x, at.y)
                moveTo(at.x, at.y); quadraticTo(at.x + side * far * 0.4f, at.y + s * 0.6f, at.x + side * far * 0.85f, at.y + s * 0.95f)
            }
            translate(s * 0.05f, s * 0.14f) { drawPath(p, Color.Black.copy(alpha = 0.35f * k), style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
            drawPath(p, thread.copy(alpha = k), style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        drawCircle(thread.copy(alpha = k), s * 0.24f, at)
        drawCircle(Color.Black.copy(alpha = 0.25f * k), s * 0.24f, at, style = Stroke(w * 0.3f))
    }

    /** Folded and tied, as it lies on the tray. */
    val tied: ImageBitmap = picture(w, h) { folded(true) }
    /** Folded, the bow undone: the flaps are taken from it. */
    val plain: ImageBitmap = picture(w, h) { folded(false) }

    // Asked for while drawing, and made ahead of time on another thread ([all]).
    private val faces = ConcurrentHashMap<Int, ImageBitmap>()
    private val squares = ConcurrentHashMap<Int, ImageBitmap>()
    private val little = minOf(w, h, (56 * density).toInt()).coerceAtLeast(2)

    /** Makes every pattern's picture, whichever of them lie on this tray: the first one that is turned must not wait for its own. */
    suspend fun all() { for (p in motifs.indices) { currentCoroutineContext().ensureActive(); face(p) } }

    /** The cloth lying open with the pattern [p] on it. */
    fun face(p: Int): ImageBitmap = faces.getOrPut(p) { open(p, w, h) }
    /** The same as a square, for a pile and for the band. */
    private fun square(p: Int): ImageBitmap = squares.getOrPut(p) { open(p, little, little) }

    private fun open(p: Int, w: Int, h: Int): ImageBitmap =
        picture(w, h) {
            clipPath(outline(size.width, size.height)) {
                drawRect(linen)
                weave(0.055f, 0.35f)
                drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.28f), Color.Transparent, Color(0xFF6B4A20).copy(alpha = 0.16f)), Offset(size.width * 0.42f, size.height * 0.36f), size.maxDimension * 0.75f))
                val room = size.width * (1 - 2 * HEM)
                val s = minOf(room, size.height) * 0.86f
                motif(p, Offset((size.width - s) / 2, (size.height - s) / 2), s, linen)
                hems(1f)
                drawRoundRect(Color(0xFF6B4A20).copy(alpha = 0.35f), cornerRadius = r, style = Stroke((size.minDimension * 0.02f).coerceAtLeast(1f)))
            }
        }

    /** The turned-under edges left and right, [k] of their width. */
    private fun DrawScope.hems(k: Float) {
        if (k <= 0f) return
        val b = size.width * HEM * k
        for (side in 0..1) {
            val x = if (side == 0) 0f else size.width - b
            drawRect(dye, Offset(x, 0f), Size(b, size.height))
            drawRect(Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.Black.copy(alpha = 0.22f)), x, x + b), Offset(x, 0f), Size(b, size.height))
            val inner = if (side == 0) b else size.width - b
            val out = size.width * 0.05f * (if (side == 0) 1 else -1)
            drawRect(Brush.horizontalGradient(if (side == 0) listOf(Color.Black.copy(alpha = 0.26f), Color.Transparent) else listOf(Color.Transparent, Color.Black.copy(alpha = 0.26f)), minOf(inner, inner + out), maxOf(inner, inner + out)), Offset(minOf(inner, inner + out), 0f), Size(size.width * 0.05f, size.height))
            drawLine(thread.copy(alpha = 0.7f), Offset(x + b / 2, size.height * 0.05f), Offset(x + b / 2, size.height * 0.97f), (b * 0.13f).coerceAtLeast(1f), pathEffect = PathEffect.dashPathEffect(floatArrayOf(b * 0.5f, b * 0.42f)))
        }
    }

    // ---- turning one over

    private val matrix = Matrix()
    private val from = FloatArray(8)
    private val to = FloatArray(8)
    private val piece = Rect()
    private val place = RectF()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint()
    private val px = FloatArray(STRIPS + 1)
    private val pz = FloatArray(STRIPS + 1)

    /**
     * A cloth at [at] (its middle), [x] of the way from folded (0) to open (1), [lift] from lying (0) to held up (1), leaning by [turn]
     * degrees and drawn at [k] of its size. [p] is its pattern, -1 while nobody knows it. The two flaps rise on their hinges, the free
     * edge ahead of the rest, let the light run over them, and are turned under on the other side.
     */
    fun DrawScope.cloth(at: Offset, x: Float, lift: Float, p: Int, turn: Float = 0f, k: Float = 1f, crease: Boolean = false, alpha: Float = 1f) {
        val s = k * (1f + 0.09f * lift)
        // The shadow goes down and away from the lamp the higher the cloth is held.
        val far = minOf(w, h) * k * (0.035f + 0.15f * lift)
        translate(at.x + far * 0.25f, at.y + far) { rotate(turn, Offset.Zero) { scale(s * (1f + 0.05f * lift), s * (1f + 0.05f * lift), Offset.Zero) {
            drawImage(shadow, Offset(-w / 2f - pad, -h / 2f - pad), alpha = alpha * (1f - 0.35f * lift))
        } } }
        translate(at.x, at.y) { rotate(turn, Offset.Zero) { scale(s, s, Offset.Zero) {
            val o = Offset(-w / 2f, -h / 2f)
            if (x <= 0f || p < 0) {
                drawImage(tied, o, alpha = alpha)
                if (crease) worn()
            } else if (x >= 1f) drawImage(face(p), o, alpha = alpha)
            else {
                drawImage(face(p), o)
                val hem = part(x, 0.62f, 0.96f)
                // The hem is not there yet: linen lies where it will be, and gives way as the flap is turned under.
                if (hem < 1f) { val b = w * HEM; val d = b * maxOf(hem, 0.12f); drawRect(linen, Offset(-w / 2f + d, -h / 2f + d * 0.4f), Size(b * 1.55f - d, h - d * 0.8f)); drawRect(linen, Offset(w / 2f - b * 1.55f, -h / 2f + d * 0.4f), Size(b * 1.55f - d, h - d * 0.8f)) }
                // What the flaps still keep in their shade.
                drawRect(Color(0xFF2A1420).copy(alpha = 0.42f * (1f - part(x, 0.1f, 0.8f))), o, Size(w.toFloat(), h.toFloat()))
                flap(-1, x); flap(1, x)
                val undone = 1f - part(x, 0f, 0.22f)
                if (undone > 0f) bow(Offset(0f, 0f), minOf(w, h) * 0.115f, undone)
            }
        } } }
    }

    /** The soft crease of a cloth that was opened before, for the person who has switched hints on. */
    private fun DrawScope.worn() {
        val m = minOf(w, h).toFloat()
        for (i in 0..1) {
            val y = -h / 2f + h * (0.24f + 0.52f * i)
            drawLine(Color.Black.copy(alpha = 0.30f), Offset(-w * 0.34f, y + m * 0.02f), Offset(w * 0.34f, y - m * 0.02f), m * 0.03f, StrokeCap.Round)
            drawLine(Color.White.copy(alpha = 0.42f), Offset(-w * 0.34f, y + m * 0.045f), Offset(w * 0.34f, y + m * 0.005f), m * 0.018f, StrokeCap.Round)
        }
    }

    private fun DrawScope.flap(side: Int, x: Float) {
        val e = inOut(part(x, 0.04f, 0.80f))
        val turned = e * 1.92f // a little more than a quarter turn, in radians
        val bend = sin(PI.toFloat() * part(x, 0.02f, 0.86f)) * 0.42f
        val whole = w / 2f
        val long = whole * (1f - 0.80f * part(x, 0.55f, 0.92f)) // the far edge is turned under
        if (x >= 0.96f) return
        val far = w * 2.6f
        px[0] = 0f; pz[0] = 0f
        for (i in 0 until STRIPS) {
            val a = turned + bend * (i - (STRIPS - 1) / 2f)
            px[i + 1] = px[i] + long / STRIPS * cos(a); pz[i + 1] = pz[i] + long / STRIPS * sin(a)
        }
        val canvas = drawContext.canvas.nativeCanvas
        val picture = plain.asAndroidBitmap()
        for (i in 0 until STRIPS) {
            val a = turned + bend * (i - (STRIPS - 1) / 2f)
            // Where this strip lies in the picture of the folded cloth, from the hinge inwards.
            val u0 = whole * i / STRIPS; val u1 = whole * (i + 1) / STRIPS
            val sx0 = if (side < 0) u0 else w - u0; val sx1 = if (side < 0) u1 else w - u1
            val f0 = far / (far - pz[i]); val f1 = far / (far - pz[i + 1])
            val x0 = side * (whole - px[i]) * f0; val x1 = side * (whole - px[i + 1]) * f1
            val t0 = (-h / 2f - h * 0.10f) * f0 + h * 0.10f; val b0 = (h / 2f - h * 0.10f) * f0 + h * 0.10f
            val t1 = (-h / 2f - h * 0.10f) * f1 + h * 0.10f; val b1 = (h / 2f - h * 0.10f) * f1 + h * 0.10f
            if (kotlin.math.abs(x1 - x0) < 0.6f) continue
            from[0] = sx0; from[1] = 0f; from[2] = sx1; from[3] = 0f; from[4] = sx1; from[5] = h.toFloat(); from[6] = sx0; from[7] = h.toFloat()
            to[0] = x0; to[1] = t0; to[2] = x1; to[3] = t1; to[4] = x1; to[5] = b1; to[6] = x0; to[7] = b0
            if (!matrix.setPolyToPoly(from, 0, to, 0, 4)) continue
            val l = minOf(sx0, sx1); val r = maxOf(sx0, sx1)
            piece.set(l.toInt(), 0, kotlin.math.ceil(r).toInt(), h); place.set(piece)
            canvas.save(); canvas.concat(matrix)
            val over = a < PI.toFloat() / 2
            if (over) canvas.drawBitmap(picture, piece, place, paint)
            else { shade.color = android.graphics.Color.rgb(240, 228, 206); canvas.drawRect(place, shade) } // the lining, seen from inside
            // The lamp hangs above: a flap is brightest a little after it begins to rise and dark when it stands on edge. The shade on the linen inside is warm.
            val dim = (sin(a).coerceAtLeast(0f) * if (side < 0) 0.34f else 0.52f).coerceIn(0f, 1f)
            shade.color = if (over) android.graphics.Color.argb((255 * dim).toInt(), 24, 8, 20) else android.graphics.Color.argb((255 * dim * 0.85f).toInt(), 122, 78, 40); canvas.drawRect(place, shade)
            val glint = (1f - kotlin.math.abs(a - 0.55f) / 0.45f).coerceIn(0f, 1f) * if (side < 0) 0.34f else 0.16f
            if (glint > 0f) { shade.color = android.graphics.Color.argb((255 * glint).toInt(), 255, 240, 214); canvas.drawRect(place, shade) }
            canvas.restore()
        }
    }

    /** A small square of the open cloth, for a pile or the band: at [o] (top left) with side [s]. */
    fun DrawScope.patch(p: Int, o: Offset, s: Float, alpha: Float = 1f) {
        drawImage(square(p), IntOffset.Zero, IntSize(little, little), IntOffset(o.x.toInt(), o.y.toInt()), IntSize(s.toInt().coerceAtLeast(1), s.toInt().coerceAtLeast(1)), alpha = alpha, filterQuality = FilterQuality.Medium)
    }

    private companion object { const val STRIPS = 4 }
}
