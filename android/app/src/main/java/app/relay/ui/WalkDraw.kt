package app.relay.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import app.relay.core.WalkCard
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// ---- the band: a time as cloth, woven as high as it was walked

/**
 * The band of a view, sewn once for its size: each bar is a strip of cloth, a row of weave for every bit of the way. Where nobody walked there is only
 * the thread below; where nothing is known the thread itself is loose. [bars]: 0 to 100, -1 unknown. [unit]: a dp in its pixels.
 */
internal class WalkBand(bars: List<Int>, val size: Size, private val unit: Float) {
    private class Strip(val box: Rect, val light: Path, val deep: Path, val known: Boolean)
    private val foot = size.height - 6 * unit
    private val each = size.width / bars.size.coerceAtLeast(1)
    private val strips = bars.mapIndexed { i, b ->
        val gap = minOf(each * 0.2f, 5 * unit); val l = i * each + gap / 2; val r = (i + 1) * each - gap / 2; val room = foot - 5 * unit
        val row = maxOf(4.6f * unit, room / 40); val rows = if (b <= 0) 0 else maxOf(1, (room * b / 100 / row).roundToInt()); val cells = maxOf(1, ((r - l) / (7.5f * unit)).roundToInt()); val wide = (r - l) / cells
        val light = Path(); val deep = Path(); val s = 0.45f * unit
        for (y in 0 until rows) {
            val low = foot - 5 * unit - y * row; val shift = if (y % 2 == 0) 0f else -wide / 2
            for (x in 0..cells) { val a = maxOf(l, l + shift + x * wide) ; val z = minOf(r, l + shift + (x + 1) * wide); if (z - a > 1.2f * s) (if ((x + y / 2) % 2 == 0) deep else light).addRoundRect(RoundRect(Rect(a + s, low - row + s, z - s, low - s), CornerRadius(1.6f * unit))) }
        }
        Strip(Rect(l, foot - 5 * unit - rows * row, r, foot - 5 * unit), light, deep, b >= 0)
    }

    fun at(x: Float) = (x / each).toInt().coerceIn(0, strips.lastIndex)
    fun middle(i: Int) = Offset(strips[i].box.center.x, strips[i].box.top)

    /** [share] of it is woven, from the left and from below; [picked]: this one stands out. */
    fun draw(s: DrawScope, color: Color, loose: Color, share: Float = 1f, picked: Int = -1, second: Color = lerp(color, loose, 0.42f)) = with(s) {
        val n = strips.size; val end = this@WalkBand.size.width * share.coerceIn(0f, 1f)
        strips.forEachIndexed { i, x ->
            val u = if (share >= 1f) 1f else ((share * 1.6f - 0.6f * i / n)).coerceIn(0f, 1f).let { 1f - (1f - it) * (1f - it) }
            val pale = if (picked >= 0 && picked != i) 0.34f else 1f
            if (x.box.height > 0 && u > 0f) {
                if (u >= 1f) { drawPath(x.deep, color, pale); drawPath(x.light, second, pale) }
                else clipRect(x.box.left, x.box.bottom - x.box.height * u, x.box.right, x.box.bottom) { drawPath(x.deep, color, pale); drawPath(x.light, second, pale) }
            }
            if (i > 0 && strips[i - 1].known == x.known) return@forEachIndexed // one thread for all that belong together, without a seam
            var last = i; while (last + 1 < n && strips[last + 1].known == x.known) last++
            val a = i * each; val z = minOf((last + 1) * each, end)
            if (z > a) if (x.known) drawLine(color, Offset(a, foot), Offset(z, foot), 3 * unit) else drawLine(loose, Offset(a + 2 * unit, foot), Offset(z, foot), 2 * unit, StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(2 * unit, 5 * unit)))
        }
        if (share > 0f && share < 1f) drawCircle(color, 5 * unit, Offset(end, foot)) // the shuttle
    }
}

/** Two shoes that go along the thread, a stitch behind each step; the band rises where they have been. */
internal fun DrawScope.scene(u: Float, bars: List<Int>, color: Color, second: Color, loose: Color, shoe: Color) {
    val dp = density; val high = size.height * 0.66f
    drawContext.transform.translate(0f, size.height * 0.2f); WalkBand(bars, Size(size.width, high), dp).draw(this, color, loose, u, second = second); drawContext.transform.translate(0f, -size.height * 0.2f)
    val floor = size.height * 0.2f + high - 6 * dp; val n = 15; val k = 15 * dp
    for (i in 0 until n) { val x = size.width * (i + 0.5f) / n; if (x < size.width * u) drawLine(second, Offset(x - 5 * dp, floor + 13 * dp), Offset(x + 5 * dp, floor + 13 * dp), 3 * dp, StrokeCap.Round) }
    // The feet as seen from above, one before the other: the front one is on its way while the other one stands.
    val at = u * n; val i = at.toInt(); val part = if (u >= 1f) 1f else (at - i).coerceIn(0f, 1f); val each = size.width / n
    val y = (size.height * 0.12f).coerceAtLeast(k * 0.9f)
    for (foot in 0..1) { val moves = (i + foot) % 2 == 0; val x = (if (moves) (i - 1 + 2 * part) else i.toFloat()) * each; sole(Offset(x.coerceIn(k, size.width - k), y), 90f, foot == 0, k, if (moves && u < 1f) shoe.copy(alpha = 0.72f) else shoe) }
}

// ---- the cards

/** A sticker on a card: its middle and its width in shares of the card. */
internal class Placed(val id: Long, val image: ImageBitmap, val x: Float, val y: Float, val wide: Float = 0.3f)

/** Everything that is on a card. The same thing is drawn for the preview, for the file that is sent and wherever it is shown, so nobody gets anything else than what was seen. */
internal class CardArt(val card: WalkCard, val dye: Dye, val photo: ImageBitmap? = null, val words: String = "", val stickers: List<Placed> = emptyList(), val joke: Int = 0)

/** What the looks are called. New ones go to the end: the number travels with the card. */
internal val WALK_LOOKS = listOf("Woven", "Spool", "Award", "Trail", "Loud", "Receipt", "Patch")
internal const val CARD_WIDE = 1080
internal const val CARD_HIGH = 1350
private const val W = 1080f
private const val H = 1350f
private const val PATCH = 6

/** The file that is sent. */
internal fun CardArt.picture(m: TextMeasurer): ImageBitmap = ImageBitmap(CARD_WIDE, CARD_HIGH).also { b -> CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(b), Size(W, H)) { card(this@picture, m) } }

private class Pen(val m: TextMeasurer, val ink: Color) {
    /** Laid out smaller until it fits: a card has no second page. */
    fun lay(text: String, style: TextStyle, size: Float, wide: Float, lines: Int = 1, align: TextAlign = TextAlign.Start): TextLayoutResult {
        var k = 1f
        while (true) {
            val s = size * k
            val x = m.measure(text, style.copy(fontSize = s.sp, lineHeight = (s * 1.12f).sp, letterSpacing = 0.sp, textAlign = align), TextOverflow.Ellipsis, maxLines = lines, constraints = Constraints(minWidth = if (align == TextAlign.Start) 0 else wide.toInt(), maxWidth = wide.toInt()), density = Density(1f), layoutDirection = LayoutDirection.Ltr)
            if (!x.hasVisualOverflow && (lines > 1 || x.lineCount == 1) || k < 0.35f) return x
            k -= 0.06f
        }
    }
    /** One size for all that stand side by side: that of the longest one. */
    fun size(all: List<String>, style: TextStyle, size: Float, wide: Float) = all.minOf { lay(it, style, size, wide).layoutInput.style.fontSize.value }
}

internal fun DrawScope.card(a: CardArt, m: TextMeasurer) = scale(size.width / W, size.height / H, Offset.Zero) {
    val w = a.card; val on = if (a.photo != null) Color.White else a.dye.onCloth
    ground(a)
    val pen = Pen(m, on); val foot = if (a.words.isBlank()) 1262f else 1140f
    when (w.look.takeIf { it in WALK_LOOKS.indices } ?: 0) {
        1 -> spool(a, pen, foot); 2 -> award(a, pen, foot); 3 -> trail(a, pen, foot); 4 -> loud(a, pen, foot); 5 -> receipt(a, pen, foot); PATCH -> patch(a, pen, foot)
        else -> woven(a, pen, foot)
    }
    if (a.words.isNotBlank()) { // sewn on, a little crooked, as by hand
        val t = pen.lay(a.words.trim(), Type.title, 50f, 820f, 2, TextAlign.Center); val h = t.size.height + 44f; val box = Rect(Offset(96f, 1222f - h / 2), Size(888f, h))
        rotate(-1.6f, box.center) { label(box, a.dye.onCloth, a.dye.cloth); drawText(t, a.dye.cloth, Offset(540f - t.size.width / 2f, box.top + 22f)) }
    }
    a.stickers.forEach { s -> val wide = s.wide * W; val high = wide * s.image.height / s.image.width; drawImage(s.image, dstOffset = IntOffset((s.x * W - wide / 2).toInt(), (s.y * H - high / 2).toInt()), dstSize = IntSize(wide.toInt(), high.toInt())) }
}

private fun DrawScope.ground(a: CardArt) {
    val p = a.photo
    if (p != null) {
        val k = maxOf(W / p.width, H / p.height); val sw = (W / k).toInt().coerceIn(1, p.width); val sh = (H / k).toInt().coerceIn(1, p.height)
        drawImage(p, IntOffset((p.width - sw) / 2, (p.height - sh) / 2), IntSize(sw, sh), IntOffset.Zero, IntSize(CARD_WIDE, CARD_HIGH))
        if (a.card.look != PATCH) drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.55f), 0.45f to Color.Black.copy(alpha = 0.34f), 1f to Color.Black.copy(alpha = 0.66f), startY = 0f, endY = H), size = Size(W, H))
    } else {
        drawRect(a.dye.cloth, size = Size(W, H))
        var y = 0f; while (y < H) { drawLine(Color.Black.copy(alpha = 0.07f), Offset(0f, y), Offset(W, y), 2f); y += 9f }
        var x = 0f; while (x < W) { drawLine(Color.White.copy(alpha = 0.035f), Offset(x, 0f), Offset(x, H), 3f); x += 9f }
    }
    val c = if (p != null) Color.White else a.dye.onCloth
    drawRoundRect(c.copy(alpha = 0.72f), Offset(30f, 30f), Size(W - 60f, H - 60f), CornerRadius(44f), Stroke(5f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(24f, 18f))))
}

/** A piece of cloth sewn on, with its shadow and its stitches. */
private fun DrawScope.label(box: Rect, color: Color, stitch: Color, round: Float = 22f) {
    drawRoundRect(Color.Black.copy(alpha = 0.22f), box.topLeft + Offset(5f, 10f), box.size, CornerRadius(round))
    drawRoundRect(color, box.topLeft, box.size, CornerRadius(round))
    drawRoundRect(stitch.copy(alpha = 0.6f), box.topLeft + Offset(11f, 11f), Size(box.width - 22f, box.height - 22f), CornerRadius(round * 0.6f), Stroke(3.4f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(15f, 11f))))
}

/** The foot of somebody who walks along [turn] degrees, in stitches. */
private fun DrawScope.sole(at: Offset, turn: Float, left: Boolean, k: Float, color: Color, filled: Boolean = true) = rotate(turn, at) {
    val x = at.x + if (left) -0.62f * k else 0.62f * k
    val front = Path().apply { addOval(Rect(x - 0.36f * k, at.y - 0.95f * k, x + 0.36f * k, at.y + 0.1f * k)) }; val heel = Path().apply { addOval(Rect(x - 0.27f * k, at.y + 0.24f * k, x + 0.27f * k, at.y + 0.8f * k)) }
    for (p in listOf(front, heel)) if (filled) drawPath(p, color) else drawPath(p, color, style = Stroke(0.1f * k, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.2f * k, 0.16f * k))))
}

/** The first number large, with its unit; returns where it ends. */
private fun DrawScope.hero(pen: Pen, w: WalkCard, y: Float, size: Float, x: Float = 84f, wide: Float = 912f, align: TextAlign = TextAlign.Start): Float {
    val (n, u) = numbersOf(w).firstOrNull() ?: return y
    val a = pen.lay(n, Type.numeral, size, wide, 1, align); val b = pen.lay(u, Type.title, size * 0.3f, wide, 1, align)
    drawText(a, pen.ink, Offset(x, y)); drawText(b, pen.ink, Offset(x, y + a.size.height * 0.86f)); return y + a.size.height * 0.86f + b.size.height
}
/** The other numbers side by side, with the same room between them; [middle]: each over the middle of its own part. */
private fun DrawScope.rest(pen: Pen, w: WalkCard, y: Float, x: Float = 84f, wide: Float = 912f, size: Float = 62f, middle: Boolean = false): Float {
    val all = numbersOf(w).drop(1); if (all.isEmpty()) return y
    val each = wide / all.size; var low = y; val one = pen.size(all.map { it.first }, Type.number, size, each - 34f)
    val laid = all.map { (n, u) -> pen.lay(n, Type.number, one, each - 24f) to pen.lay(u, Type.label, size * 0.6f, each - 24f) }; val widths = laid.map { (a, b) -> maxOf(a.size.width, b.size.width).toFloat() }
    val gap = if (laid.size < 2) 0f else ((wide - widths.sum()) / (laid.size - 1)).coerceIn(24f, 150f); var at = x
    laid.forEachIndexed { i, (a, b) ->
        val m = x + (i + 0.5f) * each
        drawText(a, pen.ink, Offset(if (middle) m - a.size.width / 2f else at, y)); drawText(b, pen.ink, Offset(if (middle) m - b.size.width / 2f else at, y + a.size.height)); low = maxOf(low, y + a.size.height + b.size.height); at += widths[i] + gap
    }
    return low
}
private fun DrawScope.title(pen: Pen, w: WalkCard, y: Float, align: TextAlign = TextAlign.Start, size: Float = 50f, wide: Float = 912f): Float { val t = pen.lay(titleOf(w), Type.title, size, wide, 2, align); drawText(t, pen.ink, Offset(84f, y)); return y + t.size.height }
private fun DrawScope.hours(a: CardArt, pen: Pen, box: Rect) { if (a.card.bars.isNotEmpty()) translated(box.left, box.top) { WalkBand(a.card.bars, box.size, 3f).draw(this, pen.ink, pen.ink.copy(alpha = 0.55f), second = pen.ink.copy(alpha = 0.6f)) } }
private inline fun DrawScope.translated(x: Float, y: Float, draw: DrawScope.() -> Unit) { drawContext.transform.translate(x, y); try { draw() } finally { drawContext.transform.translate(-x, -y) } }

/** The day as the band it was: the quiet one. */
private fun DrawScope.woven(a: CardArt, pen: Pen, foot: Float) {
    var y = title(pen, a.card, 84f) + 24f; val bare = numbersOf(a.card).isEmpty()
    y = hero(pen, a.card, y, 236f) + 34f; y = rest(pen, a.card, y) + 44f
    if (a.card.bars.isNotEmpty()) hours(a, pen, Rect(84f, if (bare) y + 60f else y, W - 84f, foot))
    else { var x = 130f; var i = 0; val line = (y + foot) / 2; while (x < W - 100f) { sole(Offset(x, line + if (i % 2 == 0) -26f else 26f), 90f, i % 2 == 0, 50f, pen.ink.copy(alpha = 0.35f + 0.6f * x / W)); x += 92f; i++ } }
}

/** A spool that went for a walk and left its thread all over the place. */
private fun DrawScope.spool(a: CardArt, pen: Pen, foot: Float) {
    var y = title(pen, a.card, 84f) + 8f; y = hero(pen, a.card, y, 168f) + 16f; y = rest(pen, a.card, y, size = 50f) + 24f
    val joke = pen.lay(jokes(a.card).let { it[Math.floorMod(a.joke, it.size)] }, Type.title, 50f, 912f, 2, TextAlign.Center); val low = foot - joke.size.height; drawText(joke, pen.ink, Offset(84f, low))
    val band = if (a.card.bars.isEmpty()) 0f else 130f; if (band > 0) hours(a, pen, Rect(84f, low - 20f - band, W - 84f, low - 20f))
    val floor = low - 36f - band - (if (band > 0) 16f else 0f); val high = (floor - y).coerceAtLeast(150f); val k = minOf(high / 430f, 1.25f); val cx = 600f; val wood = Color(0xFFE2B77A); val dark = Color(0xFF6B4A24); val yarn = if (a.photo == null) a.dye.onCloth else a.dye.solid; val shoes = if (a.photo == null) Color(0xFFF2C14E) else a.dye.solid
    fun p(x: Float, up: Float) = Offset(cx + x * k, floor - up * k)
    // its thread, back to where it began
    cord(Path().apply { val s = p(-92f, 180f); moveTo(s.x, s.y); cubicTo(s.x - 190f * k, s.y + 230f * k, s.x - 60f * k, s.y - 120f * k, s.x - 250f * k, s.y + 60f * k); cubicTo(s.x - 330f * k, s.y + 130f * k, 160f, floor - 40f * k, 30f, floor - 8f) }, yarn, 13f * k, false)
    // legs in the middle of a stride, and shoes that have seen something
    for ((x, to, toe) in listOf(Triple(-34f, -96f, -14f), Triple(34f, 92f, 12f))) {
        drawPath(Path().apply { val h = p(x, 130f); val n = p((x + to) / 2 + 20f, 74f); val f = p(to, 26f); moveTo(h.x, h.y); quadraticTo(n.x, n.y, f.x, f.y) }, dark, style = Stroke(17f * k, cap = StrokeCap.Round))
        rotate(toe, p(to, 14f)) { val s = p(to - 26f, 34f); drawPath(Path().apply { addRoundRect(RoundRect(Rect(s, Size(84f * k, 34f * k)), CornerRadius(17f * k))) }, shoes); drawLine(Color.White, p(to - 20f, 2f), p(to + 54f, 2f), 8f * k, StrokeCap.Round); drawLine(Color.White, p(to + 6f, 32f), p(to + 18f, 20f), 5f * k, StrokeCap.Round) }
    }
    rotate(5f, p(0f, 250f)) {
        fun plate(up: Float) { val s = p(-128f, up); drawRoundRect(Color.Black.copy(alpha = 0.2f), s + Offset(3f, 8f), Size(256f * k, 46f * k), CornerRadius(20f * k)); drawRoundRect(wood, s, Size(256f * k, 46f * k), CornerRadius(20f * k)) }
        drawRect(yarn, p(-98f, 340f), Size(196f * k, 180f * k))
        for (i in 0 until 12) { val up = 336f - i * 15f; drawLine(Color.Black.copy(alpha = 0.16f), p(-98f, up - 6f), p(98f, up), 4f * k) }
        plate(382f); plate(168f)
        for (x in listOf(-34f, 34f)) { drawCircle(Color.White, 23f * k, p(x, 270f)); drawCircle(dark, 11f * k, p(x + 7f, 266f)) }
        drawPath(Path().apply { val s = p(-26f, 226f); val e = p(34f, 230f); val m = p(6f, 196f); moveTo(s.x, s.y); quadraticTo(m.x, m.y, e.x, e.y) }, dark, style = Stroke(8f * k, cap = StrokeCap.Round))
    }
    drawLine(pen.ink.copy(alpha = 0.6f), Offset(84f, floor + 6f), Offset(W - 84f, floor + 6f), 4f, StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(18f, 16f)))
}

/** An honour with a ribbon, for something nobody competes in. */
private fun DrawScope.award(a: CardArt, pen: Pen, foot: Float) {
    val (name, why) = awards(a.card).let { it[Math.floorMod(a.joke, it.size)] }; val gold = Color(0xFFE9B44C); val deep = Color(0xFF8A5A12); val c = Offset(540f, 330f); val r = 172f
    val band = if (a.photo == null) a.dye.onCloth else a.dye.solid
    for (side in listOf(-1f, 1f)) drawPath(Path().apply { moveTo(540f + side * 30f, 34f); lineTo(540f + side * 170f, 34f); lineTo(540f + side * 60f, 230f); lineTo(540f - side * 40f, 230f); close() }, if (side < 0) band else lerp(band, Color.Black, 0.18f))
    drawPath(Path().apply { for (i in 0..720) { val t = i * PI.toFloat() / 360; val q = r + 9f * sin(28 * t); val x = c.x + q * cos(t); val y = c.y + 6f + q * sin(t); if (i == 0) moveTo(x, y) else lineTo(x, y) }; close() }, deep)
    drawPath(Path().apply { for (i in 0..720) { val t = i * PI.toFloat() / 360; val q = r + 9f * sin(28 * t); val x = c.x + q * cos(t); val y = c.y + q * sin(t); if (i == 0) moveTo(x, y) else lineTo(x, y) }; close() }, gold)
    drawCircle(deep, r - 30f, c, style = Stroke(5f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 13f))))
    sole(c + Offset(4f, -8f), 14f, true, 84f, deep); sole(c + Offset(-4f, 16f), 14f, false, 84f, deep)
    var y = 548f; val t = pen.lay(name, Type.display, 88f, 912f, 2, TextAlign.Center); drawText(t, pen.ink, Offset(84f, y)); y += t.size.height + 12f
    val s = pen.lay(why, Type.title, 44f, 860f, 2, TextAlign.Center); drawText(s, pen.ink, Offset(110f, y)); y += s.size.height + 30f
    val time = pen.lay(titleOf(a.card), Type.label, 38f, 912f, 1, TextAlign.Center); drawText(time, pen.ink, Offset(84f, y)); y += time.size.height + 26f
    val all = numbersOf(a.card); val high = foot - y; val bars = a.card.bars.isNotEmpty()
    if (all.isNotEmpty()) { val each = 912f / all.size; val rowed = if (bars) minOf(118f, high * 0.45f) else high; val k = pen.size(all.map { it.first }, Type.number, minOf(84f, rowed * 0.44f), each - 26f); all.forEachIndexed { i, (n, u) -> val p = pen.lay(n, Type.number, k, each - 16f, 1, TextAlign.Center); val q = pen.lay(u, Type.label, k * 0.55f, each - 16f, 1, TextAlign.Center); val top = y + if (bars) 0f else (rowed - p.size.height - q.size.height) / 2; drawText(p, pen.ink, Offset(92f + i * each, top)); drawText(q, pen.ink, Offset(92f + i * each, top + p.size.height)) }; y += if (bars) k * 2f + 16f else rowed }
    if (bars) hours(a, pen, Rect(150f, y, W - 150f, foot))
}

/** The way itself, foot by foot, up the card. */
private fun DrawScope.trail(a: CardArt, pen: Pen, foot: Float) {
    val n = 26; fun at(u: Float) = Offset(540f + 330f * sin(u * 2 * PI.toFloat() * 1.05f + 0.5f) * (1f - 0.25f * u), 1290f - u * 1240f)
    val path = Path().apply { for (i in 0..80) { val q = at(i / 80f); if (i == 0) moveTo(q.x, q.y) else lineTo(q.x, q.y) } }
    drawPath(path, pen.ink.copy(alpha = 0.22f), style = Stroke(118f, cap = StrokeCap.Round, join = StrokeJoin.Round)); drawPath(path, pen.ink.copy(alpha = 0.5f), style = Stroke(5f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(20f, 20f))))
    for (i in 1 until n) { val u = i / n.toFloat(); val p = at(u); val q = at(u + 0.01f); val turn = Math.toDegrees(kotlin.math.atan2((q.x - p.x).toDouble(), (p.y - q.y).toDouble())).toFloat(); sole(p, turn, i % 2 == 0, 34f, pen.ink) }
    // the numbers on a piece of cloth over it
    val paper = a.dye.onCloth; val ink = Pen(pen.m, a.dye.cloth); val all = numbersOf(a.card); val bars = a.card.bars.isNotEmpty()
    val t = ink.lay(titleOf(a.card), Type.title, 46f, 700f, 2, TextAlign.Center); val h = all.firstOrNull()?.let { ink.lay(it.first, Type.numeral, 190f, 700f, 1, TextAlign.Center) to ink.lay(it.second, Type.title, 58f, 700f, 1, TextAlign.Center) }
    val rest = all.drop(1); val high = 60f + t.size.height + (h?.let { it.first.size.height * 0.94f + it.second.size.height + 10f } ?: 0f) + (if (rest.isEmpty()) 0f else 128f) + (if (bars) 190f else 0f) + 34f
    val box = Rect(Offset(140f, ((foot + 60f - high) / 2).coerceAtLeast(70f)), Size(800f, high))
    label(box, paper, a.dye.cloth, 34f); var y = box.top + 46f; drawText(t, ink.ink, Offset(190f, y)); y += t.size.height + 8f
    h?.let { (p, q) -> drawText(p, ink.ink, Offset(190f, y)); y += p.size.height * 0.94f; drawText(q, ink.ink, Offset(190f, y)); y += q.size.height + 18f }
    if (rest.isNotEmpty()) { rest(ink, a.card, y, 200f, 700f, 48f, middle = true); y += 122f }
    if (bars) translated(200f, y) { WalkBand(a.card.bars, Size(680f, 170f), 2.6f).draw(this, a.dye.cloth, a.dye.cloth.copy(alpha = 0.5f), second = a.dye.cloth.copy(alpha = 0.62f)) }
}

/** For whoever wants the neighbours to know. */
private fun DrawScope.loud(a: CardArt, pen: Pen, foot: Float) {
    val y = title(pen, a.card, 84f); val (n, u) = numbersOf(a.card).firstOrNull() ?: ("What a walk" to ""); val bars = a.card.bars.isNotEmpty(); val low = foot - if (bars) 210f else 0f
    val text = pen.lay(jokes(a.card).let { it[Math.floorMod(a.joke, it.size)] }, Type.display, 62f, 860f, 3, TextAlign.Center); val rest = numbersOf(a.card).drop(1); val under = if (rest.isEmpty()) 0f else 140f
    val box = Rect(Offset(70f, low - under - text.size.height - 84f), Size(940f, text.size.height + 56f)); val shout = Color(0xFFF2C14E); val dark = Color(0xFF2B1D05)
    // As large as the room between the title and the piece of cloth, with the corners that a turned line needs.
    val room = box.top - y - 40f; val middle = (y + box.top) / 2 - 4f; val style = Type.numeral.copy(fontWeight = Type.display.fontWeight, fontFamily = Type.display.fontFamily); var size = 430f
    while (true) {
        val big = pen.lay(n, style, size, 860f, if (u.isEmpty()) 2 else 1, TextAlign.Center); val unit = if (u.isEmpty()) null else pen.lay("$u!", Type.display, minOf(92f, size * 0.5f), 860f, 1, TextAlign.Center)
        val wide = (0 until big.lineCount).maxOf { big.getLineRight(it) - big.getLineLeft(it) }; val high = big.size.height * 0.9f + (unit?.size?.height ?: 0) + 60f
        if (high + wide * 0.12f > room && size > 90f) { size -= 20f; continue }
        rotate(-7f, Offset(540f, middle)) {
            val top = middle - (high - 60f) / 2
            for (i in 4 downTo 1) drawText(big, pen.ink.copy(alpha = 0.12f + 0.05f * (4 - i)), Offset(110f + 11f * i, top + 12f * i)); drawText(big, pen.ink, Offset(110f, top))
            unit?.let { drawText(it, pen.ink, Offset(110f, top + big.size.height * 0.9f)) }
        }
        break
    }
    rotate(3f, box.center) { label(box, shout, dark, 14f); drawText(text, dark, Offset(110f, box.top + 28f)) }
    if (rest.isNotEmpty()) rest(pen, a.card, low - under + 14f, size = 56f)
    if (bars) hours(a, pen, Rect(84f, low + 16f, W - 84f, foot))
}

/** Everything properly accounted for. */
private fun DrawScope.receipt(a: CardArt, pen: Pen, foot: Float) {
    val paper = Color(0xFFFBF7EC); val ink = Color(0xFF2A2721); val p = Pen(pen.m, ink); val l = 170f; val r = 910f; val top = 64f; val low = foot + 8f; val plain = Type.numeral.copy(fontWeight = Type.label.fontWeight, fontFamily = Type.label.fontFamily)
    val sheet = Path().apply { moveTo(l, top); lineTo(r, top); lineTo(r, low); val n = 18; val each = (r - l) / n; for (i in 0 until n) { lineTo(r - each * (i + 0.5f), low - 24f); lineTo(r - each * (i + 1), low) }; close() }
    translated(6f, 14f) { drawPath(sheet, Color.Black.copy(alpha = 0.24f)) }; drawPath(sheet, paper)
    fun rule(y: Float) = drawLine(ink.copy(alpha = 0.7f), Offset(l + 50f, y), Offset(r - 50f, y), 3f, StrokeCap.Butt, PathEffect.dashPathEffect(floatArrayOf(12f, 9f)))
    fun row(y: Float, what: String, sum: String, size: Float = 42f, strong: Boolean = false): Float {
        val s = p.lay(sum, if (strong) Type.number else plain, size, 330f); val w = p.lay(what, if (strong) Type.number else plain, size, 620f - s.size.width); drawText(w, ink, Offset(l + 50f, y)); drawText(s, ink, Offset(r - 50f - s.size.width, y))
        val from = l + 62f + w.size.width; val to = r - 62f - s.size.width; if (to > from) drawLine(ink.copy(alpha = 0.5f), Offset(from, y + size * 0.86f), Offset(to, y + size * 0.86f), 3f, StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(1f, 11f))); return y + size * 1.42f
    }
    val head = p.lay("Receipt for a walk", Type.display, 66f, r - l - 100f, 1, TextAlign.Center); drawText(head, ink, Offset(l + 50f, top + 40f)); var y = top + 46f + head.size.height
    val t = p.lay(titleOf(a.card), Type.label, 38f, r - l - 100f, 2, TextAlign.Center); drawText(t, ink, Offset(l + 50f, y)); y += t.size.height + 20f; rule(y); y += 22f
    val w = a.card; w.steps?.let { y = row(y, "Steps, by hand", many(it)) }; w.meters?.let { y = row(y, "Way, as it lay", wayWords(it)) }; w.minutes?.let { y = row(y, "Time, well spent", timeWords(it)) }; w.kcal?.let { y = row(y, "Engine, own", "${many(it)} kcal") }
    y = row(y, "Fresh air", "free"); if (low - y > 620f) y = row(y, "Birds, various", "free"); rule(y + 6f); y = row(y + 24f, "Total, in feet", "2", 58f, true); rule(y + 4f); y += 26f
    val end = low - 60f; val joke = p.lay(jokes(w).let { it[Math.floorMod(a.joke, it.size)] }, Type.label, 38f, r - l - 110f, 2, TextAlign.Center)
    if (w.bars.isNotEmpty()) { // the hours as the bars at the foot of every receipt
        val high = (end - joke.size.height - 24f - y).coerceIn(60f, 230f); val each = (r - l - 120f) / w.bars.size; w.bars.forEachIndexed { i, b -> if (b >= 0) { val h = 10f + (high - 10f) * b / 100f; drawRect(ink, Offset(l + 60f + i * each, y + high - h), Size(each * 0.62f, h)) } else drawCircle(ink.copy(alpha = 0.5f), 3f, Offset(l + 60f + (i + 0.31f) * each, y + high - 4f)) }; y += high + 18f
    }
    drawText(joke, ink, Offset(l + 55f, y + ((end - joke.size.height - y) / 2).coerceAtLeast(0f)))
}

/** The photo speaks; the numbers are a piece of cloth sewn on below. */
private fun DrawScope.patch(a: CardArt, pen: Pen, foot: Float) {
    val ink = Pen(pen.m, a.dye.cloth); val all = numbersOf(a.card); val bars = a.card.bars.isNotEmpty(); val t = ink.lay(titleOf(a.card), Type.title, 44f, 800f, 1)
    val each = 820f / all.size.coerceAtLeast(1); val one = if (all.isEmpty()) 0f else pen.size(all.map { it.first }, Type.number, 66f, each - 28f)
    val laid = all.map { (n, u) -> ink.lay(n, Type.number, one, each - 20f) to ink.lay(u, Type.label, 36f, each - 20f) }; val row = if (laid.isEmpty()) 0f else laid.maxOf { (n, u) -> n.size.height * 0.94f + u.size.height } + 18f
    val high = 56f + t.size.height + row + (if (bars) 150f else 0f) + 34f; val box = Rect(Offset(84f, foot - high), Size(912f, high))
    if (a.photo == null) { val room = box.top - 84f; var i = 0; for (y in 0 until (room / 210f).toInt()) for (x in 0 until 5) { sole(Offset(170f + x * 186f, 190f + y * 210f), if (y % 2 == 0) 16f else -16f, i % 2 == 0, 64f, pen.ink.copy(alpha = if (i % 3 == 0) 0.8f else 0.3f), i % 3 == 0); i++ } }
    rotate(-1.2f, box.center) {
        label(box, a.dye.onCloth, a.dye.cloth, 28f); drawText(t, ink.ink, Offset(130f, box.top + 38f)); var y = box.top + 48f + t.size.height
        laid.forEachIndexed { i, (n, u) -> drawText(n, ink.ink, Offset(130f + i * each, y)); drawText(u, ink.ink, Offset(130f + i * each, y + n.size.height * 0.94f)) }; y += row
        if (bars) translated(130f, y) { WalkBand(a.card.bars, Size(820f, 140f), 2.4f).draw(this, a.dye.cloth, a.dye.cloth.copy(alpha = 0.5f), second = a.dye.cloth.copy(alpha = 0.62f)) }
    }
}
