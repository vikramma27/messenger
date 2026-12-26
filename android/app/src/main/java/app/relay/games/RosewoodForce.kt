package app.relay.games

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.relay.ui.Shape
import app.relay.ui.Type
import app.relay.ui.Whole
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

// The force of a shot, and coins in a row. The bar beside the board fills while the thread is drawn: rows of weft, the higher
// the wider and hotter. The blow is seen where the striker meets the first coin, and the board feels it. Whoever pockets again
// and again lays a cord round the field for every coin; from the second on the room goes dark for a moment and the number
// strikes in. A miss, and the cords fall.

private val CREAM = Color(0xFFFFF3DC)
private val AMBER = Color(0xFFFFA63D)
private val HOT = Color(0xFFFF4B3E)
private val NIGHT = Color(0xFF1B0D0A)

/** How hot a force of [s] (0 to 1) is, in the hand of the seat with this [dye]. */
private fun heat(s: Float, dye: Color): Color = when {
    s < 0.45f -> lerp(CREAM, lerp(dye, Color.White, 0.25f), s / 0.45f)
    s < 0.75f -> lerp(lerp(dye, Color.White, 0.25f), AMBER, (s - 0.45f) / 0.3f)
    else -> lerp(AMBER, HOT, (s - 0.75f) / 0.25f)
}

/** What a force is called; the same words as the keys of "Aim at" where they mean the same. */
internal fun forceWord(percent: Int) = when { percent < 34 -> "Soft"; percent < 67 -> "Firm"; percent < 96 -> "Hard"; else -> "Full force" }

/**
 * The bar of force beside the field, on the side the hand is not on. [force]: 0 to 1, below 0 nothing is drawn; [shine]: how
 * much of it is there; [exact]: the number is known (somebody else's hand is told in eighths only); [last]: my shot before.
 */
@Composable
internal fun ForceBar(whole: Dp, onLeft: Boolean, dye: Color, last: Int, exact: () -> Boolean, force: () -> Float, shine: () -> Float) {
    val percent by remember(force, exact) { derivedStateOf { if (exact()) (force() * 100).roundToInt().coerceIn(-1, 100) else -1 } }
    val high = whole * 0.52f
    val wide = 58.dp
    Column(
        Modifier.width(wide).offset(x = if (onLeft) whole * 0.075f else whole - whole * 0.075f - wide, y = whole * 0.115f)
            .graphicsLayer { alpha = shine() }.clearAndSetSemantics { }.testTag("force"),
        Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally,
    ) {
        Column(Modifier.fillMaxWidth().clip(Shape.s).background(NIGHT.copy(alpha = 0.86f)).padding(horizontal = 4.dp, vertical = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val hot = heat(percent.coerceAtLeast(0) / 100f, dye)
            Whole(if (percent >= 0) "$percent" else " ", Type.headline.copy(textAlign = TextAlign.Center), color = hot, least = 0.5f)
            Whole(if (percent >= 0) forceWord(percent) else " ", Type.meta.copy(textAlign = TextAlign.Center), color = CREAM, least = 0.7f)
        }
        Canvas(Modifier.width(34.dp).height(high)) { rows(force().coerceIn(0f, 1f), last, dye) }
    }
}


private const val ROWS = 22

private fun DrawScope.rows(s: Float, last: Int, dye: Color) {
    drawRoundRect(NIGHT.copy(alpha = 0.78f), cornerRadius = CornerRadius(12.dp.toPx()))
    val pad = 6.dp.toPx()
    val step = (size.height - 2 * pad) / ROWS
    val thick = step * 0.62f
    val lit = s * ROWS
    fun y(n: Float) = size.height - pad - (n + 0.5f) * step
    fun half(n: Float) = (size.width / 2 - pad) * (0.42f + 0.58f * (n / (ROWS - 1)))
    if (s > 0f) { // the glow of the uppermost row
        val top = (lit - 1f).coerceAtLeast(0f)
        drawCircle(heat(s, dye).copy(alpha = 0.35f), size.width * (0.5f + 0.35f * s), Offset(size.width / 2, y(top)))
    }
    for (n in 0 until ROWS) {
        val part = (lit - n).coerceIn(0f, 1f)
        val w = half(n.toFloat())
        val a = Offset(size.width / 2 - w + thick / 2, y(n.toFloat())); val b = Offset(size.width / 2 + w - thick / 2, a.y)
        drawLine(CREAM.copy(alpha = 0.16f), a, b, thick, StrokeCap.Round)
        if (part > 0f) {
            val c = heat((n + 1f) / ROWS, dye)
            drawLine(c.copy(alpha = part), a, b, thick, StrokeCap.Round)
            drawLine(Color.White.copy(alpha = 0.4f * part), a + Offset(0f, -thick * 0.2f), b + Offset(0f, -thick * 0.2f), thick * 0.18f, StrokeCap.Round)
        }
    }
    if (last in 1..100) { // where my last shot was: two small pegs, to find it again
        val at = y(last / 100f * ROWS - 0.5f)
        for (k in listOf(0f, size.width)) { drawCircle(NIGHT, 5.dp.toPx(), Offset(k, at)); drawCircle(CREAM, 3.5.dp.toPx(), Offset(k, at)) }
    }
}

/** Under the striker in the hand: the harder it is drawn, the hotter it glows. */
internal fun DrawScope.glowUnder(place: Offset, s: Float, dye: Color) {
    if (s <= 0f) return
    val c = heat(s, dye)
    for (k in 3 downTo 1) drawCircle(c.copy(alpha = 0.10f + 0.12f * s), 2065f * (1.1f + (0.35f + 0.55f * s) * k), place)
}

/** The blow: a ring and splinters of light where the striker meets the first coin; as large as the shot was hard. */
internal fun DrawScope.blow(ms: Long, plan: RosePlan, side: Int, dye: Color) {
    if (plan.hitAt < 0 || ms == REST) return
    val u = (ms - plan.hitAt) / 420f
    if (u <= 0f || u >= 1f) return
    val p = plan.hitForce
    if (p < 0.12f) return
    val at = Offset(rightOf(side, plan.hitX, plan.hitY), -aheadOf(side, plan.hitX, plan.hitY))
    val e = 1f - (1f - u).pow(3)
    val c = heat(p, dye)
    val far = 2200f + 11_000f * p
    drawCircle(c.copy(alpha = 0.55f * (1 - u)), 2000f + far * e, at, style = Stroke(150f + 900f * p * (1 - u)))
    if (u < 0.35f) drawCircle(Color.White.copy(alpha = (0.35f - u) * 2f * p), 2600f + 3000f * p, at)
    val n = 8 + (14 * p).roundToInt()
    for (k in 0 until n) {
        val a = (k + 0.7f * noise(k + 3f)) / n * 2 * PI.toFloat()
        val r = (0.55f + 0.6f * noise(k * 1.7f)) * far * e
        val dir = Offset(cos(a), sin(a))
        drawLine(lerp(Color.White, c, u).copy(alpha = 1 - u), at + dir * (1800f + r * 0.72f), at + dir * (1800f + r), 210f * (1 - 0.6f * u), StrokeCap.Round)
    }
}

/** How far the board gives way under a hard blow, as a share of the full jolt along the shot. */
internal fun jolt(ms: Long, plan: RosePlan): Float {
    if (ms == REST || plan.hitAt < 0) return 0f
    val t = (ms - plan.hitAt).toFloat()
    if (t <= 0f || t > 420f) return 0f
    return plan.hitForce * plan.hitForce * sin(t / 24f) * exp(-t / 95f)
}

// ---- coins in a row

/** The way of a cord round the field, inside of the cushions and round the pockets. */
private val round = Path().apply {
    val e = 36_100f; val s = 30_400f; val q = 30_200f
    moveTo(-s, -e); lineTo(s, -e); quadraticTo(q, -q, e, -s); lineTo(e, s); quadraticTo(q, q, s, e); lineTo(-s, e); quadraticTo(-q, q, -e, s); lineTo(-e, -s); quadraticTo(-q, -q, -s, -e); close()
}
private val measure = PathMeasure().apply { setPath(round, true) }
private val piece = Path()
internal const val MOST_CORDS = 6

private fun cordColour(k: Int, dye: Color) = when (k % 3) { 0 -> lerp(dye, Color.White, 0.3f); 1 -> CREAM; else -> AMBER }

/** The cords that lie round the field for [n] in a row; [gone]: how far they have come loose, 0 to 1. */
internal fun DrawScope.cords(n: Int, dye: Color, gone: Float = 0f) {
    if (n <= 0 || gone >= 1f) return
    for (k in 0 until minOf(n, MOST_CORDS)) {
        val s = 1f - 0.021f * k + gone * (0.05f + 0.03f * noise(k + 1f))
        scale(s, s, Offset.Zero) {
            drawPath(round, Color.Black.copy(alpha = 0.3f * (1 - gone)), style = Stroke(460f, cap = StrokeCap.Round))
            drawPath(round, cordColour(k, dye).copy(alpha = 1 - gone), style = Stroke(300f * (1 - 0.7f * gone), cap = StrokeCap.Round))
        }
    }
}

/** The moment of a run on the board: it goes dark, the cords race round the field, light bursts out of the pocket. */
internal fun DrawScope.runLight(ms: Long, plan: RosePlan, side: Int, dye: Color) {
    if (plan.runAt < 0 || ms == REST || ms < plan.runAt) return
    val t = ms - plan.runAt
    if (t >= RUN_SHOWN) return
    val n = plan.run
    val on = span(t, 0, 110) * (1 - span(t, RUN_SHOWN - 280, RUN_SHOWN))
    drawRoundRect(NIGHT.copy(alpha = 0.62f * on), Offset(-WHOLE, -WHOLE), Size(2 * WHOLE, 2 * WHOLE), CornerRadius(3600f))
    val from = Offset(rightOf(side, plan.lastX, plan.lastY), -aheadOf(side, plan.lastX, plan.lastY))
    // The burst out of the pocket, towards the middle: more threads with every coin.
    val b = span(t, 0, 760)
    val e = 1f - (1f - b).pow(3)
    if (b < 1f) {
        for (r in 4 downTo 1) drawCircle(AMBER.copy(alpha = 0.16f * (1 - b)), (3500f + 14_000f * e) * r / 4f, from)
        val inward = kotlin.math.atan2(-from.y, -from.x)
        val threads = 18 + 9 * minOf(n, 6)
        for (k in 0 until threads) {
            val a = inward + (noise(k + 0.3f) - 0.5f) * 2.5f
            val far = (14_000f + 40_000f * noise(k * 1.9f + 2f)) * e
            val dir = Offset(cos(a), sin(a))
            drawLine(cordColour(k, dye).copy(alpha = (1 - b) * 0.95f), from + dir * (far * 0.78f), from + dir * far, 330f * (1 - 0.6f * b), StrokeCap.Round)
        }
    }
    // One cord after the other runs round, each with a light at its head.
    for (k in 0 until minOf(n, MOST_CORDS)) {
        val u = inOut(span(t, 40L + 70L * k, 640L + 70L * k))
        if (u <= 0f) continue
        val s = 1f - 0.021f * k
        val c = cordColour(k, dye)
        piece.reset()
        measure.getSegment(0f, measure.length * u, piece, true)
        scale(s, s, Offset.Zero) {
            drawPath(piece, c.copy(alpha = 0.28f * on), style = Stroke(1500f, cap = StrokeCap.Round))
            drawPath(piece, c, style = Stroke(300f, cap = StrokeCap.Round))
            if (u < 1f) { val head = measure.getPosition(measure.length * u); drawCircle(Color.White.copy(alpha = 0.9f), 620f, head); drawCircle(c.copy(alpha = 0.4f), 1900f, head) }
        }
    }
}

/** What stands under the number. */
internal fun runWords(n: Int, name: String?): String {
    val many = when (n) { 2 -> "Two in a row"; 3 -> "Three in a row"; 4 -> "Four in a row"; 5 -> "Five in a row"; else -> "$n in a row" }
    return if (name == null) "$many!" else "$name: ${many.replaceFirstChar { it.lowercase() }}"
}

/** The number of a run: it strikes in over the whole board, stands for a breath, and rises away. [name]: whose it is, null: mine. */
@Composable
internal fun RunNumber(plan: RosePlan, dye: Color, name: String?, whole: Dp, at: () -> Long) {
    val size = with(LocalDensity.current) { (whole * 0.5f).toSp() }
    val style = remember(size) { Type.display.copy(fontSize = size, lineHeight = size, textAlign = TextAlign.Center) }
    Box(
        Modifier.fillMaxSize().clearAndSetSemantics { }.testTag("run").graphicsLayer {
            val ms = at()
            val t = if (ms == REST || plan.runAt < 0) -1L else ms - plan.runAt
            if (t < 0 || t >= RUN_SHOWN) { alpha = 0f; return@graphicsLayer }
            val land = span(t, 0, 170); val leave = inOut(span(t, RUN_SHOWN - 260, RUN_SHOWN))
            val shake = if (t in 170..420) exp(-(t - 170) / 70f) * sin((t - 170) / 15f) else 0f
            val s = (2.6f - 1.6f * out3(land)) * (1f - 0.35f * leave)
            scaleX = s; scaleY = s
            rotationZ = -5f * (1 - land) + 1.6f * shake
            translationY = -leave * this.size.height * 0.22f
            alpha = land * (1f - leave)
        },
        Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(contentAlignment = Alignment.Center) {
                // Thick as cut out of cloth: its side in the dye of the seat, its face light.
                for (k in 5 downTo 1) Whole("${plan.run}", style, Modifier.offset(y = 1.6.dp * k), lerp(dye, Color.Black, 0.12f * k))
                Whole("${plan.run}", style, color = CREAM)
            }
            Box(Modifier.clip(Shape.s).background(CREAM).padding(horizontal = 16.dp, vertical = 5.dp)) { Whole(runWords(plan.run, name), Type.title, color = NIGHT) }
        }
    }
}
