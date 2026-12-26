package app.relay.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.relay.core.MessageItem
import app.relay.core.Notes
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

// ---- a reaction has its moment
//
// For about a second the whole page is hearts, laughter, a stamp. Then only the small sign at the message is left. It is seen once, by the
// one who gives it and by the one who gets it while looking; what was there already when the page opened is not played again.

@Composable
internal fun Feels(s: Theatre, f: Fabric, x: MessageItem) {
    val life = LocalLifecycleOwner.current.lifecycle
    val known = remember(x.message.guid) { x.reactions.mapTo(HashSet()) { it.who + it.emoji } }
    LaunchedEffect(x.reactions) {
        val now = x.reactions.mapTo(HashSet()) { it.who + it.emoji }
        val new = x.reactions.filter { it.who + it.emoji !in known && it.emoji != Notes.DONE }
        known.clear(); known += now
        val e = new.lastOrNull()?.emoji ?: return@LaunchedEffect
        if (life.currentState.isAtLeast(Lifecycle.State.RESUMED) && s.seen(f)) s.feel(e, f, x.message.mine)
    }
}

/** One large moment at a time; a new one takes the place of the last. */
internal fun Theatre.feel(e: String, f: Fabric, mine: Boolean) {
    playing().filterIsInstance<Feeling>().forEach { it.fade() }
    play(Feeling(e, f, mine))
}

internal class Feeling(private val e: String, private val f: Fabric, private val mine: Boolean) : Act(1_250f) {
    override val room get() = Span.PAGE
    private val what = e.replace("\uFE0F", "").let { k -> when { k.startsWith("❤") -> 'h'; k == "😂" || k == "🤣" -> 'l'; k.startsWith("👍") -> 't'; k == "😮" -> 'o'; k == "😢" || k == "😭" -> 's'; k.startsWith("🙏") -> 'p'; else -> 'x' } }
    private var from0 = Offset.Unspecified
    private var cut = -1f
    private var hit = false
    private var age = 0f
    private val yarn = Strand(40); private val line = Path()
    fun fade() { if (cut < 0) cut = age }
    override fun ended(t: Float) = t >= long || cut >= 0 && t > cut + 120f
    override fun step(s: Theatre, t: Float) {
        age = t
        if (!hit && t >= when (what) { 't' -> DOWN; 'p' -> MEET; else -> 60f }) {
            hit = true
            when (what) { 'l' -> s.kick(5.5f, quick = true); 't' -> s.kick(3.8f, quick = true); 'o' -> s.kick(-5f); 'p' -> s.kick(2.2f); 'h' -> s.kick(1.6f); else -> s.kick(2.4f) }
        }
    }

    override fun DrawScope.draw(s: Theatre, t: Float) {
        val p = s.paints ?: return
        s.at(f.place)?.let { from0 = Offset(if (mine) it.left + 26.dp.toPx() else it.left + 34.dp.toPx(), it.bottom + 4.dp.toPx()) }
        if (from0 == Offset.Unspecified) return
        val o = Offset(from0.x, from0.y.coerceIn(size.height * 0.1f, size.height * 0.92f))
        val a = minOf(1f, (long - t) / 230f, if (cut >= 0) 1f - (t - cut) / 120f else 1f).coerceIn(0f, 1f)
        when (what) { 'h' -> hearts(s, p, o, t, a); 'l' -> laugh(s, p, o, t, a); 't' -> stamp(s, p, t, a); 'o' -> wonder(s, p, o, t, a); 's' -> tears(s, p, o, t, a); 'p' -> thanks(s, p, t, a); else -> large(s, p, t, a) }
    }

    private fun DrawScope.veil(color: Color, t: Float, a: Float, much: Float) = drawRect(color, alpha = much * a * gentle(t / 140f))

    // ---- hearts on threads: one large, and a flock behind it
    private fun DrawScope.hearts(s: Theatre, p: Paints, o: Offset, t: Float, a: Float) {
        val red = if (p.c.dark) Color(0xFFE5533D) else Color(0xFFC8321F); val light = lerp(red, Color.White, 0.42f); val deep = lerp(red, Color.Black, 0.28f)
        fun sewn(r: Float, color: Color) = s.once(listOf("heart", r, color)) { flat(Rect(-r * 1.02f, -r * 0.86f, r * 1.02f, r)) {
            val h = Path().apply { moveTo(0f, r * 0.82f); cubicTo(-r * 1.28f, r * 0.02f, -r * 0.86f, -r * 0.98f, 0f, -r * 0.36f); cubicTo(r * 0.86f, -r * 0.98f, r * 1.28f, r * 0.02f, 0f, r * 0.82f); close() }
            translate(r * 0.05f, r * 0.12f) { drawPath(h, Color.Black, 0.20f) }
            drawPath(h, color)
            scale(0.82f, Offset.Zero) { drawPath(h, light, 1f, Stroke(r * 0.045f, cap = StrokeCap.Round, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(r * 0.13f, r * 0.11f)))) }
        } }
        val large = sewn(128.dp.toPx(), red); val some = sewn(56.dp.toPx(), red); val dark = sewn(56.dp.toPx(), deep)
        veil(p.c.bg, t, a, 0.35f)
        for (i in 0..13) {
            val k = ((t - i * 34f) / 900f).coerceIn(0f, 1.2f); if (k <= 0f) continue
            val big = (18f + 38f * lot(i * 7 + 3)).dp.toPx(); val x = mid(o.x, size.width * (0.04f + 0.92f * ((i * 5 % 14) / 13f)), swift(k * 1.5f)) + 14.dp.toPx() * sin(t * 0.008f + i)
            val y = o.y - (o.y + big * 3) * (k * (0.45f + 0.65f * k))
            heart(Offset(x, y), big * springy(k * 3f), 9f * sin(t * 0.009f + i * 1.7f), if (i % 3 == 0) dark else some, 56.dp.toPx(), if (i % 3 == 0) deep else red, o, a, i)
        }
        val k = (t / 1_050f).coerceIn(0f, 1f)
        val beat = 1f + 0.10f * abs(sin(t * 0.0105f)) * (1 - k)
        val at = Offset(mid(o.x, size.width / 2, swift(k * 1.8f)), mid(o.y, size.height * 0.36f, swift(k * 1.5f)) - 46.dp.toPx() * k * k)
        heart(at, 128.dp.toPx() * springy(t / 460f) * beat, 6f * sin(t * 0.006f), large, 128.dp.toPx(), red, o, a, 99)
    }
    /** [f]: its picture, [full] large. */
    private fun DrawScope.heart(at: Offset, r: Float, turn: Float, f: Flat, full: Float, color: Color, end: Offset, a: Float, i: Int) {
        if (r < 2f) return
        val low = Offset(at.x, at.y + r * 0.8f)
        line.rewind(); line.moveTo(low.x, low.y); line.cubicTo(low.x + 26.dp.toPx() * sin(i + 1f), mid(low.y, end.y, 0.35f), end.x + 30.dp.toPx() * cos(i * 2f), mid(low.y, end.y, 0.75f), end.x, end.y)
        drawPath(line, color, 0.75f * a, Stroke((if (i == 99) 4f else 2f).dp.toPx(), cap = StrokeCap.Round))
        rotate(turn, at) { scale(r / full, at) { put(f, at, a) } }
    }

    // ---- laughter: the thread of the page itself laughs, and everything on it shakes
    private fun DrawScope.laugh(s: Theatre, p: Paints, o: Offset, t: Float, a: Float) {
        veil(p.c.bg, t, a, 0.45f)
        val k = springy(t / 420f); val ha = abs(sin(t * 0.0125f)) // ha, ha, ha
        val m = Offset(size.width / 2, size.height * 0.43f + 16.dp.toPx() * ha)
        val w = minOf(size.width * 0.40f, 210.dp.toPx()) * k; val deep = w * (0.55f + 0.55f * ha)
        val l = Offset(mid(o.x, m.x - w, k), mid(o.y, m.y, k)); val r = Offset(mid(o.x, m.x + w, k), mid(o.y, m.y, k))
        val gold = s.once("rope of gold") { laidRope(GOLD, 13.dp.toPx()) }
        val dark = s.once("below the mouth") { val e = Size(200.dp.toPx(), 100.dp.toPx()); shadowOf(Path().apply { addOval(Rect(Offset.Zero, e)) }, e, 16.dp.toPx()) }
        val tear = water(s)
        // Two bent threads, and what lies between them: only the threads are more than a plain surface, and they are pictures that are bent.
        val c = Offset(m.x, m.y + w * 0.20f); val r1 = Offset(r.x - w * 0.06f, r.y + deep * 1.25f); val l1 = Offset(l.x + w * 0.06f, l.y + deep * 1.25f); val under = 14.dp.toPx() * k.coerceIn(0f, 1f)
        fill(dark, Rect(l.x - 0.2f * w, l.y - 0.05f * w + under, r.x + 0.2f * w, l.y + deep * 1.15f + under), 0.30f * a)
        line.rewind(); line.moveTo(l.x, l.y); line.quadraticTo(c.x, c.y, r.x, r.y); line.cubicTo(r1.x, r1.y, l1.x, l1.y, l.x, l.y); line.close(); drawPath(line, Color(0xFF4A120D), a)
        line.rewind(); line.moveTo(l.x + w * 0.10f, l.y + w * 0.03f); line.quadraticTo(m.x, m.y + w * 0.22f, r.x - w * 0.10f, r.y + w * 0.03f); line.quadraticTo(m.x, m.y + w * 0.52f, l.x + w * 0.10f, l.y + w * 0.03f); line.close(); drawPath(line, Color(0xFFF6EFE2), a)
        fun rope(a0: Offset, b0: Offset, c0: Offset, big: Float) { val long = ((c0 - a0).getDistance() + (b0 - a0).getDistance() + (c0 - b0).getDistance()) / 2; yarn.lay(gold, long, big = big) { bow(a0, b0, c0, it / long.coerceAtLeast(1f)) }; with(yarn) { put(gold, a) } }
        // the ends of the thread run out to both edges of the page
        rope(Offset(-10f, l.y - 60.dp.toPx() * (1 - ha)), Offset(l.x * 0.5f, l.y - 10.dp.toPx()), l, 0.6f); rope(Offset(size.width + 10f, r.y - 60.dp.toPx() * ha), Offset((r.x + size.width) / 2, r.y - 10.dp.toPx()), r, 0.6f)
        val long = (2 * w + (r1 - r).getDistance() + (l1 - r1).getDistance() + (l - l1).getDistance()) / 2
        yarn.lay(gold, long) { bow(r, r1, l1, l, it / long.coerceAtLeast(1f)) }; with(yarn) { put(gold, a) }
        rope(l, c, r, 1f); drawCircle(GOLD, 6.5.dp.toPx(), l, a); drawCircle(GOLD, 6.5.dp.toPx(), r, a)
        for (side in intArrayOf(-1, 1)) {
            val e = Offset(m.x + side * w * 0.55f, m.y - w * 0.52f - 12.dp.toPx() * ha)
            val e0 = Offset(e.x - w * 0.27f, e.y + w * 0.13f); val e1 = Offset(e.x + w * 0.27f, e.y + w * 0.13f)
            rope(e0, Offset(e.x, e.y - w * 0.30f), e1, 1f); drawCircle(GOLD, 6.5.dp.toPx(), e0, a); drawCircle(GOLD, 6.5.dp.toPx(), e1, a)
            for (j in 0..3) { val q = ((t - 160f - j * 170f) / 520f); if (q in 0f..1f) drop(tear, Offset(e.x + side * (w * 0.36f + w * 0.75f * q), e.y + w * 0.16f - w * 0.5f * q + w * 1.3f * q * q), 15.dp.toPx() * (1 - 0.3f * q), side * -60f * (1 - q), a) }
        }
    }
    /** A drop of water, 58 dp large. */
    private fun DrawScope.water(s: Theatre) = s.once("drop") { val r = DROP.dp.toPx(); flat(Rect(-r * 1.05f, -r * 1.55f, r * 1.05f, r * 1.1f)) {
        val d = Path().apply { moveTo(0f, -r * 1.5f); cubicTo(r * 0.35f, -r * 0.7f, r, -r * 0.2f, r, r * 0.35f); cubicTo(r, r * 1.25f, -r, r * 1.25f, -r, r * 0.35f); cubicTo(-r, -r * 0.2f, -r * 0.35f, -r * 0.7f, 0f, -r * 1.5f); close() }
        drawPath(d, Color(0xFF4F9BC8)); drawCircle(Color.White, r * 0.22f, Offset(-r * 0.38f, r * 0.28f), 0.7f)
    } }
    private fun DrawScope.drop(f: Flat, at: Offset, r: Float, turn: Float, a: Float) = rotate(turn, at) { scale(r / DROP.dp.toPx(), at) { put(f, at, a) } }

    // ---- the thumb: a seal that comes down on the page
    private fun DrawScope.stamp(s: Theatre, p: Paints, t: Float, a: Float) {
        val r = minOf(size.width * 0.34f, 180.dp.toPx()); val m = Offset(size.width / 2, size.height * 0.42f)
        val fall = (t / DOWN).coerceIn(0f, 1f); val after = t - DOWN
        val seal = s.once(listOf("seal", r, p.dye.cloth)) { flat(Rect(-r, -r, r, r).inflate(2f)) {
            drawCircle(p.dye.cloth, r, Offset.Zero); drawCircle(p.dye.onCloth, r * 0.90f, Offset.Zero, 0.9f, Stroke(3.dp.toPx(), cap = StrokeCap.Round, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(11.dp.toPx(), 8.dp.toPx()))))
            translate(-r * 0.62f, -r * 0.66f) { scale(r * 1.24f / 100f, Offset.Zero) { drawPath(THUMB, p.dye.onCloth); drawPath(CUFF, p.dye.onCloth); for (y in floatArrayOf(57f, 70f, 82f)) drawLine(p.dye.cloth, Offset(64f, y), Offset(86f, y), 2.6f, StrokeCap.Round) } }
        } }
        val big = if (after < 0) mid(3.4f, 0.94f, fall * fall) else 0.94f + 0.06f * springy(after / 260f)
        veil(p.c.scrim, t, a, 0.30f)
        if (after > 0) for (i in 0 until 26) { // threads fly out from under it
            val an = i / 26f * 2 * PI.toFloat() + 0.2f * lot(i); val k = swift(after / 420f); val x = r * (1.02f + (0.55f + 0.75f * lot(i + 40)) * k); val z = r * (0.10f + 0.34f * lot(i + 9)) * (1 - 0.55f * k)
            drawLine(if (i % 3 == 0) p.c.text else p.dye.solid, Offset(m.x + cos(an) * x, m.y + sin(an) * x), Offset(m.x + cos(an) * (x + z), m.y + sin(an) * (x + z)), 5.dp.toPx() * (1 - 0.6f * k), StrokeCap.Round, alpha = a * (1f - ((after - 260f) / 420f).coerceIn(0f, 1f)))
        }
        rotate(-9f + 16f * (1 - fall), m) { scale(big, m) {
            val high = (if (after < 0) 44.dp.toPx() * (1 - fall) + 10.dp.toPx() else 6.dp.toPx())
            for (j in 0..3) drawCircle(Color.Black, r + high * 0.35f * j, m + Offset(high * 0.3f, high), 0.07f * a)
            put(seal, m, a)
        } }
    }

    // ---- wonder: a mouth of thread opens, rings run out over the page
    private fun DrawScope.wonder(s: Theatre, p: Paints, o: Offset, t: Float, a: Float) {
        val m = Offset(mid(o.x, size.width / 2, swift(t / 300f)), mid(o.y, size.height * 0.44f, swift(t / 300f)))
        veil(p.c.bg, t, a, 0.40f)
        for (i in 0..5) { val k = (t - 60f - i * 105f) / 760f; if (k > 0f && k < 1f) drawCircle(if (i % 2 == 0) p.dye.solid else GOLD, 40.dp.toPx() + size.height * 0.62f * swift(k), m, a * (1 - k), Stroke((16f * (1 - k) + 2f).dp.toPx())) }
        val k = springy((t - 40f) / 520f); val w = minOf(size.width * 0.19f, 100.dp.toPx()) * k; val h = w * (1.15f + 0.35f * gentle(t / 700f))
        val c = m + Offset(0f, 58.dp.toPx())
        drawOval(Color(0xFF3A0F0C), Offset(c.x - w, c.y - h), Size(w * 2, h * 2), a)
        val gold = s.once("rope of gold") { laidRope(GOLD, 13.dp.toPx()) }; val round = (PI.toFloat() * (w + h)).coerceAtLeast(1f)
        yarn.lay(gold, round, big = 14f / 13f, thick = { k.coerceAtLeast(0f) }) { val an = it / round * 2 * PI.toFloat(); Offset(c.x + w * cos(an), c.y + h * sin(an)) }; with(yarn) { put(gold, a) }
        for (x in intArrayOf(-1, 1)) {
            val e = Offset(m.x + x * w * 1.35f, m.y - w * 1.15f - 10.dp.toPx() * k); val r = w * 0.52f
            drawCircle(Color(0xFFFBF7EF), r, e, a); drawCircle(GOLD, r, e, a, Stroke(8.dp.toPx() * k.coerceAtLeast(0f))); drawCircle(Color(0xFF1C1A17), r * 0.38f, e, a)
            val b0 = Offset(e.x - r, e.y - r * 1.5f); val b1 = Offset(e.x, e.y - r * 2.35f); val b2 = Offset(e.x + r, e.y - r * 1.5f)
            yarn.lay(gold, 2.3f * r, big = 9f / 13f, thick = { k.coerceAtLeast(0f) }) { bow(b0, b1, b2, it / (2.3f * r).coerceAtLeast(1f)) }; with(yarn) { put(gold, a) }
        }
    }

    // ---- sorrow: the light goes blue, threads fall like rain, and one tear runs down the page
    private fun DrawScope.tears(s: Theatre, p: Paints, o: Offset, t: Float, a: Float) {
        val blue = Color(0xFF4F9BC8); val far = if (p.c.dark) Color(0xFF0C1A26) else Color(0xFF6E93AB)
        val tear = water(s)
        veil(far, t, a, if (p.c.dark) 0.72f else 0.62f)
        for (i in 0 until 46) { val x = size.width * lot(i); val v = 0.75f + 0.8f * lot(i + 77); val long0 = (60f + 110f * lot(i + 31)).dp.toPx(); val y = (t / 620f * v - 0.7f * lot(i + 5)) * (size.height + long0) - long0 * 0.2f; if (y > 0) drawLine(if (i % 3 == 0) Color.White else blue, Offset(x + 10.dp.toPx(), y - long0), Offset(x, y), (1.6f + 2.4f * lot(i + 13)).dp.toPx(), StrokeCap.Round, alpha = 0.75f * a) }
        val k = (t / 900f).coerceIn(0f, 1f); val hang = gentle(t / 380f); val run = ((t - 380f) / 520f).coerceIn(0f, 1f).let { it * it }
        val top = Offset(size.width / 2, -10f); val r = 58.dp.toPx() * hang; val at = Offset(size.width / 2, mid(size.height * 0.30f, size.height * 0.98f, run))
        if (run < 1f) { drawLine(Color.White, top, at - Offset(0f, r * 1.4f), 4.dp.toPx() * (1 - 0.6f * run), StrokeCap.Round, alpha = 0.9f * a); drop(tear, at, r, 0f, a) }
        else for (i in 0..2) { val q = ((t - 900f - i * 60f) / 330f).coerceIn(0f, 1f); if (q > 0) drawOval(Color.White, Offset(at.x - 190.dp.toPx() * q, at.y - 46.dp.toPx() * q), Size(380.dp.toPx() * q, 92.dp.toPx() * q), a * (1 - q) * k, Stroke(4.dp.toPx())) }
    }

    // ---- thanks: two hands meet, and light goes out from between them
    private fun DrawScope.thanks(s: Theatre, p: Paints, t: Float, a: Float) {
        val m = Offset(size.width / 2, size.height * 0.42f); val h = minOf(size.height * 0.30f, 250.dp.toPx()); val on = t - MEET
        /** One hand, as if it were the right one: its zero is at the wrist's height of the palm's edge. */
        fun hand(skin: Color) = s.once(listOf("hand", h, skin, p.dye.solid)) { val u = h / 100f; flat(Rect(-1f * u, -u, 36f * u, 107f * u)) { scale(u, Offset.Zero) {
            translate(1.6f, 2.6f) { drawPath(PALM, Color.Black, 0.22f) }
            drawPath(PALM, skin); drawPath(PALM, Color(0xFF7A4526), 1f, Stroke(1.5f, join = StrokeJoin.Round)); drawPath(THUMBLINE, Color(0xFF7A4526), 1f, Stroke(1.5f, cap = StrokeCap.Round)); drawPath(SLEEVE, p.dye.solid); drawPath(SLEEVE, p.dye.onSolid, 0.8f, Stroke(1.2f, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(3f, 2.4f))))
        } } }
        val left = hand(Color(0xFFE9B98C)); val right = hand(Color(0xFFDDA877))
        veil(p.c.scrim, t, a, 0.42f)
        if (on > 0) for (i in 0 until 28) { val an = -PI.toFloat() / 2 + (i - 13.5f) / 28f * 2 * PI.toFloat(); val k = swift(on / 380f); val r0 = h * (0.66f + 0.12f * (i % 2)); val r1 = r0 + size.height * (if (i % 2 == 0) 0.40f else 0.24f) * k; val back = r0 + (r1 - r0) * gentle((on - 260f) / 420f)
            drawLine(if (i % 2 == 0) GOLD else p.dye.solid, Offset(m.x + cos(an) * back, m.y + sin(an) * back), Offset(m.x + cos(an) * r1, m.y + sin(an) * r1), (if (i % 2 == 0) 6f else 4f).dp.toPx(), StrokeCap.Round, alpha = a) }
        val away = size.width * 0.62f * (1 - gentle(t / MEET)) + if (on > 0) 7.dp.toPx() * exp(-on / 90f) * abs(sin(on / 38f)) else 0f
        for (side in intArrayOf(-1, 1)) translate(m.x + side * away, m.y - h / 2) { scale(side.toFloat(), 1f, Offset.Zero) { rotate(11f * (away / size.width) * 2, Offset(0f, h)) { put(if (side < 0) left else right, Offset.Zero, a) } } }
    }

    // ---- any other one: let down on a thread, as large as the page allows
    private fun DrawScope.large(s: Theatre, p: Paints, t: Float, a: Float) {
        val fall = springy(t / 620f); val turn = 15f * exp(-t / 520f) * cos(t / 105f); val end = size.height * 0.40f
        val sign = s.once(listOf("sign", e, size.width)) { val m = p.measure.measure(e, TextStyle(fontSize = with(p.density) { minOf(size.width * 0.42f, 190.dp.toPx()).toSp() })); flat(Rect(-m.size.width / 2f, -m.size.height / 2f, m.size.width / 2f, m.size.height / 2f)) { drawText(m, topLeft = Offset(-m.size.width / 2f, -m.size.height / 2f)) } }
        val tall = sign.box.height
        veil(p.c.bg, t, a, 0.35f)
        rotate(turn, Offset(size.width / 2, -size.height * 0.1f)) {
            val y = mid(-160.dp.toPx(), end, fall)
            drawLine(p.dye.solid, Offset(size.width / 2, -size.height * 0.3f), Offset(size.width / 2, y - tall * 0.36f), 5.dp.toPx(), StrokeCap.Round, alpha = a)
            drawCircle(p.dye.solid, 9.dp.toPx(), Offset(size.width / 2, y - tall * 0.40f), a)
            put(sign, Offset(size.width / 2, y), a)
        }
    }

    private companion object {
        val GOLD = Color(0xFFEBA91F)
        const val DROP = 58; const val DOWN = 170f; const val MEET = 260f
        val THUMB = Path().apply { moveTo(32f, 50f); cubicTo(41f, 43f, 46f, 31f, 47f, 17f); cubicTo(48f, 6f, 63f, 7f, 63f, 21f); cubicTo(63f, 31f, 60f, 38f, 58f, 43f); lineTo(83f, 43f); cubicTo(93f, 43f, 96f, 54f, 88f, 58f); cubicTo(95f, 61f, 94f, 70f, 87f, 72f); cubicTo(92f, 75f, 90f, 83f, 83f, 84f); cubicTo(86f, 90f, 81f, 95f, 73f, 95f); lineTo(48f, 95f); cubicTo(41f, 95f, 36f, 92f, 32f, 88f); close() }
        val CUFF = Path().apply { addRoundRect(RoundRect(Rect(6f, 46f, 26f, 94f), CornerRadius(5f))) }
        val PALM = Path().apply { moveTo(0.4f, 3f); cubicTo(7f, 1f, 12f, 8f, 14f, 20f); cubicTo(16f, 32f, 21f, 38f, 25f, 48f); cubicTo(29f, 58f, 28f, 70f, 27f, 82f); lineTo(0.4f, 82f); close() }
        val THUMBLINE = Path().apply { moveTo(3f, 40f); cubicTo(9f, 42f, 15f, 50f, 17f, 62f) }
        val SLEEVE = Path().apply { addRoundRect(RoundRect(Rect(0.4f, 80f, 32f, 102f), CornerRadius(3f))) }
    }
}
