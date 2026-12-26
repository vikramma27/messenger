package app.relay.games

import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.toSize
import app.relay.R
import app.relay.ui.Tap
import app.relay.ui.Type
import app.relay.ui.Whole
import app.relay.ui.forText
import app.relay.ui.haptics
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.coroutines.delay

// The end of a game, about five seconds: the room goes dark but for one lamp, a ribbon is woven upwards for everybody, their numbers count up,
// and it stays open who wins until the last moment. Then the winner's ribbon shoots past the others, a knot ties itself, the name stands there
// large, and threads fly. Whoever has lost gets the same scene, calm. A touch goes to its end. The stage is not taken away afterwards: it settles into
// the one that stays (EndStage.kt).

/** When each part of it begins, in ms. */
internal object EndPlan {
    const val DARK = 450L
    const val WOVEN = 2_650L // nearly all of it is woven; now they stand level
    const val SHOOT = 3_050L
    const val KNOT = 3_300L
    const val NAME = 3_380L
    const val FACTS = 3_900L
    const val FACT_EACH = 260L
    const val OUT = 5_250L // the great stage settles into the one that stays
    const val WHOLE = 5_950L
}

/** How far up the ribbon of [lane] is woven at [ms]: all rise together, fast and then slower, each stops at its own length; the winner's shoots on alone. */
internal fun woven(end: Ending, lane: Lane, ms: Long): Float {
    val x = span(ms, EndPlan.DARK, EndPlan.WOVEN)
    val open = level(end)
    val up = open * (1f - (1f - x).pow(2.4f))
    if (!lane.won) return minOf(lane.share, if (end.even) up / open * lane.share else up)
    if (ms < EndPlan.SHOOT) return minOf(up, lane.share)
    val s = span(ms, EndPlan.SHOOT, EndPlan.SHOOT + 420)
    val over = 1f + 0.07f * sin(PI.toFloat() * s) * (1f - s)
    return (open + (1f - open) * (1f - (1f - s).pow(3))) * lane.share * over
}

/** Where the winner's ribbon waits: beside the best of the others, so that nobody can tell. */
internal fun level(end: Ending) = (end.lanes.filter { !it.won }.maxOfOrNull { it.share } ?: 0.7f).coerceIn(0.55f, 1f)

/** The number that stands on a ribbon woven that far. */
internal fun counted(lane: Lane, up: Float) = if (lane.share <= 0f) lane.value.toFloat() else lane.value * (up / lane.share).coerceIn(0f, 1f)

internal val DARKNESS = Color(0xFF0D0A08)
private val LAMP = Color(0xFFFFD9A0)

/** How far the great stage has settled into the smaller one that stays: 0 while it plays, 1 from then on. */
internal fun settled(ms: Long) = inOut(span(ms, EndPlan.OUT, EndPlan.WHOLE))

/** Where a lamp looks: the middle of its light and half its width, as shares of the width in which the ribbons stand. */
internal class Beam(val x: Float, val half: Float)

/**
 * Two lamps look for the winner. They sweep over everybody, against each other, and until the last moment their way is the same whoever wins;
 * then both stop on the winning ribbon. In a draw each of them stops on its own.
 */
internal fun aim(end: Ending, lamp: Int, ms: Long): Beam {
    val n = end.lanes.size
    val best = end.lanes.indices.filter { end.lanes[it].won }.ifEmpty { end.lanes.indices.filter { end.lanes[it].place == 1 } }.ifEmpty { listOf(0) }
    val mine = if (best.size == 1) best else if (lamp == 0) best.take((best.size + 1) / 2) else best.takeLast((best.size + 1) / 2)
    val x = (mine.first() + mine.last() + 1) / 2f / n; val half = ((mine.last() - mine.first() + 1.3f) / 2f / n).coerceAtMost(0.32f)
    val t = minOf(ms, EndPlan.SHOOT) / 430f; val way = 0.36f * if (lamp == 0) sin(t) else -sin(t + 0.7f)
    val e = out3(span(ms, EndPlan.SHOOT, EndPlan.SHOOT + 320))
    return Beam(mix(0.5f + way, x, e), mix(0.12f, half, e))
}

/** Where things stand on the page, first large (A) and then in the stage that stays (B). Read only while drawing: a finger that moves the page moves the ribbons with it. */
internal class Places {
    var stage by mutableStateOf(Offset.Zero)
    var loomA by mutableStateOf<Rect?>(null); var loomB by mutableStateOf<Rect?>(null)
    var titleA by mutableStateOf<Rect?>(null); var titleB by mutableStateOf<Rect?>(null)
    /** The part of the page that can be moved with a finger. */
    var view by mutableStateOf<Rect?>(null)
    var picture by mutableStateOf<Rect?>(null)
    fun here(r: Rect?) = r?.translate(-stage)
}
internal fun Modifier.at(to: (Rect) -> Unit) = onGloballyPositioned { to(Rect(it.positionInRoot(), it.size.toSize())) }

/** The title cut out of cloth: its lines and how tall its letters are. Null in [titleCut]: signs the cloth has no pattern for, or too many of them; they stand there as words. */
internal class TitleCut(val parts: List<String>, val tall: Float, val high: Float)

@Composable
internal fun titleCut(e: Finish, wide: Dp, high: Dp): TitleCut? {
    val context = LocalContext.current; val density = LocalDensity.current
    return remember(e.title, e.mood, wide, high, density) {
        with(density) {
            if (e.title.any { it.isSurrogate() }) return@with null
            // How tall the letters can be on one line, or on two where one would be small.
            fun tall(all: List<String>) = all.minOf { glyphs(context, it, 100f).getBounds().let { b -> if (b.width <= 0f) 0f else minOf(high.toPx() * 0.8f / (1f + 1.25f * (all.size - 1)), wide.toPx() * 0.94f * 100f / b.width) } }
            val one = listOf(e.title); val first = tall(one)
            val cut = e.title.indices.filter { e.title[it] == ' ' }.minByOrNull { kotlin.math.abs(it - e.title.length / 2) }
            val two = if (first >= 34.dp.toPx() || cut == null) one else listOf(e.title.take(cut), e.title.drop(cut + 1))
            val (parts, t) = if (two.size > 1 && tall(two) > first) two to tall(two) else one to first
            if (t < 24.dp.toPx()) null else TitleCut(parts, t, t * (1.2f + 1.25f * (parts.size - 1)) + (if (e.mood == Mood.WIN) 18.dp else 6.dp).toPx())
        }
    }
}

/** The ribbons in one place of the page: their middles [xs], each with [each] of width, standing on [foot], [high] at the most, [w] wide, with numbers as tall as [d]. */
private class Loomed(val xs: List<Float>, val foot: Float, val each: Float, val high: Float, val w: Float, val d: Float) {
    /** Where the place [p] is, counted in ribbons, also between two of them. */
    fun x(p: Float): Float { if (xs.size == 1) return xs[0] + p * each; val i = p.toInt().coerceIn(0, xs.size - 2); return xs[i] + (p - i) * (xs[i + 1] - xs[i]) }
}
private fun mix(a: Loomed, b: Loomed, k: Float) = if (k <= 0f) a else if (k >= 1f) b
    else Loomed(a.xs.indices.map { mix(a.xs[it], b.xs[it], k) }, mix(a.foot, b.foot, k), mix(a.each, b.each, k), mix(a.high, b.high, k), mix(a.w, b.w, k), mix(a.d, b.d, k))

/** One or two ribbons stand at the sides of the finished board, each in a place of the width [side]: how wide it is, and how tall its number, of [most] figures. */
internal class Sides(val side: Dp, most: Int, step: Float) {
    val w = min(side * 0.66f, 60.dp); val d = min(side * 0.92f / (most * step), 40.dp)
    /** What stands over a ribbon as high as the board: the bow and the number. */
    val over = d * 1.5f + w * 0.62f
}
@Composable
internal fun sidesOf(end: Ending, side: Dp): Sides { val d = digitsOf(20.dp); return Sides(side, end.lanes.maxOf { it.value.toString().length }, d.step / d.high) }

private val WIDE = 72.dp
private val TALL = 44.dp

/**
 * The room of the end and all that moves in it: the dark, two lamps, the ribbons with bow and numbers, the title, the flying threads. One drawing over the whole
 * page, so that nothing is taken away and put up again when the great stage settles into the one that stays.
 */
@Composable
internal fun EndCanvas(end: Ending, e: Finish, ms: () -> Long, places: Places, cut: TitleCut?, instant: Boolean, into: Boolean, sides: Sides?) {
    val context = LocalContext.current
    val dyes = end.lanes.map { if (it.seat < 4) seatDye(it.seat).let { d -> d.solid to d.cloth } else seatColor(it.seat) to seatColor(it.seat) }
    val sewn = if (end.even && e.mood == Mood.DRAW) LEAD_NIGHT else e.dye.solid // a draw is in nobody's dye
    val threads = if (e.mood == Mood.WIN) listOf(e.dye.solid, e.other.solid, LEAD_NIGHT, CHALK) else emptyList()
    val digit = digitsOf(TALL); val most = end.lanes.maxOf { it.value.toString().length }
    val ends = remember { ThreadEnds() }
    val win = e.mood == Mood.WIN
    Spacer(Modifier.fillMaxSize().drawWithCache {
        val n = end.lanes.size; val w = WIDE.toPx()
        val round = Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.34f), 0.18f to Color.Transparent, 0.6f to Color.White.copy(alpha = 0.10f), 1f to Color.Black.copy(alpha = 0.30f), startX = 0f, endX = w)
        val cloths = dyes.map { ribbonCloth(w, it.second, round, inkOn(it.second), this) }
        val tie = bow(w * 0.52f); val bows = HashMap<Color, Swatch>(); fun bowOf(c: Color) = bows.getOrPut(c) { Swatch((tie.loops.getBounds().let { a -> tie.ends.getBounds().let { b -> Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)) } }).inflate(w * 0.12f)) { bow(tie, c, w) } }
        val boat = (w * 0.2f).let { b -> Path().apply { moveTo(-b, 0f); quadraticTo(0f, -b * 0.7f, b, 0f); quadraticTo(0f, b * 0.7f, -b, 0f); close() } }.let { p -> Swatch(p.room(1f)) { drawPath(p, LAMP) } }
        val bits = Bits(this, threads)
        val cuts = cut?.parts.orEmpty().map { cutOut(context, it, cut!!.tall, this) }; val cloth = weave(sewn, this)
        val light = Brush.verticalGradient(0f to LAMP.copy(alpha = 0.30f), 0.8f to LAMP.copy(alpha = 0.12f), 1f to Color.Transparent, startY = 0f, endY = 1000f) // drawn as high as the floor lies deep, and gone where it meets it
        val pool = Brush.radialGradient(listOf(LAMP.copy(alpha = 0.42f), Color.Transparent), Offset.Zero, 100f)
        val glow = Brush.radialGradient(listOf(LAMP.copy(alpha = 0.12f), Color.Transparent), Offset(size.width / 2, 0f), size.maxDimension * 0.7f)
        val cone = Path(); val cord = Path()
        fun place(r: Rect, by: Sides?): Loomed {
            if (by != null) { val side = by.side.toPx(); return Loomed(if (n == 1) listOf(r.right - side / 2) else listOf(r.left + side / 2, r.right - side / 2), r.bottom, side, r.height, by.w.toPx(), by.d.toPx()) }
            val each = r.width / n
            return Loomed(List(n) { r.left + each * (it + 0.5f) }, r.bottom, each, r.height, minOf(each * 0.62f, 92.dp.toPx(), r.height * 0.24f), minOf(if (n > 4) 34.dp.toPx() else TALL.toPx(), each * 0.9f / (most * digit.step / digit.high), r.height * 0.18f).coerceAtLeast(12.dp.toPx()))
        }
        onDrawBehind {
            val now = ms(); val k = settled(now)
            drawRect(DARKNESS.copy(alpha = if (instant) 1f else minOf(1f, 0.98f * span(now, 0, EndPlan.DARK) + 0.02f * k)))
            val a = places.here(places.loomA) ?: places.here(places.loomB) ?: return@onDrawBehind; val b = places.here(places.loomB) ?: a
            val first0 = place(a, if (places.loomA == null) sides else null); val g = if (places.loomA == null) first0 else mix(first0, place(b, sides), k)
            val top = g.d * 1.5f + g.w * 0.62f; val far = (g.high - top).coerceAtLeast(1f) // room for the number, and for the knot under it
            val lit = out3(span(now, 160, 700))
            val deep = if (into) 20.dp.toPx() * k else 0f // the ribbons go on into the card with the score between two people
            // At rest a part of the page can be moved: the ribbons go with it, and end where it ends.
            val view = places.here(places.view)
            drawRect(glow, alpha = lit)
            for (lamp in 0..1) {
                val aim = aim(end, lamp, now); val x = g.x(aim.x * n - 0.5f); val half = aim.half * g.each * n; val from = size.width * (if (lamp == 0) 0.36f else 0.64f)
                cone.rewind(); cone.moveTo(from - half * 0.16f, -10f); cone.lineTo(from + half * 0.16f, -10f); cone.lineTo(x + half, 1000f); cone.lineTo(x - half, 1000f); cone.close()
                val floor = (g.foot + half * 0.2f).coerceAtLeast(1f)
                withTransform({ scale(1f, floor / 1000f, Offset.Zero) }) { drawPath(cone, light, alpha = lit) }
                withTransform({ translate(x, g.foot); scale(half * 1.7f / 100f, half * 0.5f / 100f, Offset.Zero) }) { drawCircle(pool, 100f, Offset.Zero, alpha = lit) }
            }
            clipped(if (k >= 1f) view else null) {
                if (now <= EndPlan.DARK / 2) return@clipped
                val tied = span(now, EndPlan.KNOT, EndPlan.KNOT + 360); val s = g.w / w
                end.lanes.forEachIndexed { i, lane ->
                    val up = woven(end, lane, now); val h = far * up; val x = g.xs[i]; val y = g.foot - h
                    val dim = if (lane.left) 0.45f else if (lane.won || end.even || n == 1 || now < EndPlan.SHOOT) 1f else 1f - 0.35f * span(now, EndPlan.SHOOT, EndPlan.SHOOT + 500)
                    withTransform({ translate(x - g.w / 2, y); scale(s, s, Offset.Zero) }) {
                        ribbon(w, (h + deep) / s, cloths[i], boat, dyes[i].second, dim, woven = now < EndPlan.WOVEN || lane.won && now < EndPlan.SHOOT + 420, ms = now, phase = i * 2f, ragged = lane.left)
                    }
                    if (lane.won && tied > 0f) withTransform({ translate(x, y); val by = s * tied * (1f + 0.5f * sin(PI.toFloat() * tied)); scale(by, by, Offset.Zero) }) { lay(bowOf(dyes[i].first)) }
                    val lift = if (lane.won) g.w * 0.55f * tied else 0f; val value = counted(lane, up)
                    withTransform({ translate(x, y - g.d * 0.95f - lift); scale(g.d / digit.high, g.d / digit.high, Offset.Zero) }) {
                        val chalk = CHALK.copy(alpha = minOf(1f, dim + 0.2f))
                        if (lane.found) counter(value, digit, digit.step * maxOf(value.toInt(), 1).toString().length / 2f, chalk) else drawLine(chalk, Offset(-digit.high * 0.3f, 0f), Offset(digit.high * 0.3f, 0f), digit.high * 0.17f, StrokeCap.Round)
                    }
                }
                // Nobody is ahead: one knot ties the ribbons that stand level.
                val same = end.lanes.indices.filter { end.lanes[it].place == 1 }
                if (end.even && tied > 0f && same.size > 1) {
                    val x0 = g.xs[same.first()]; val x1 = g.xs[same.last()]; val y = g.foot - far * end.lanes[same.first()].share + g.w * 0.45f; val mid = (x0 + x1) / 2; val rise = if (sides == null) 0f else g.w * 0.75f * k // over the board that stands between them
                    cord.rewind(); cord.moveTo(x0, y); cord.quadraticTo((x0 + mid) / 2, y + g.w * 0.5f - rise * 1.6f, mid, y - rise); cord.quadraticTo((x1 + mid) / 2, y + g.w * 0.5f - rise * 1.6f, x1, y)
                    drawPath(cord, Color.Black.copy(alpha = 0.4f), alpha = tied, style = Stroke(g.w * 0.2f, cap = StrokeCap.Round)); drawPath(cord, CHALK, alpha = tied, style = Stroke(g.w * 0.13f, cap = StrokeCap.Round))
                    withTransform({ translate(mid, y - rise); val by = s * tied * (1f + 0.4f * sin(PI.toFloat() * tied)); scale(by, by, Offset.Zero) }) { lay(bowOf(CHALK)) }
                }
            }
            // The winner's threads burst out from where the knot is tied, and sink slowly, behind every word.
            val first = end.lanes.indexOfFirst { it.won }
            if (threads.isNotEmpty() && first >= 0) fly(ends, bits, Offset(g.xs[first], g.foot - far * woven(end, end.lanes[first], maxOf(now, EndPlan.SHOOT + 420))), size, span(now, EndPlan.KNOT, EndPlan.WHOLE))
            // Who won, cut out of cloth; it strikes in, and calmly where it is a defeat.
            if (cut == null) return@onDrawBehind
            val t0 = places.here(places.titleA) ?: places.here(places.titleB) ?: return@onDrawBehind; val t1 = places.here(places.titleB) ?: t0
            val q = span(now, EndPlan.NAME, EndPlan.NAME + if (win) 260L else 700L); if (q <= 0f) return@onDrawBehind
            val by = mix(t0.height, t1.height, k) / cut.high * if (win) 1f + 0.9f * (1f - q) * (1f - q) else 0.94f + 0.06f * out3(q)
            val mid = Offset(mix(t0.center.x, t1.center.x, k), mix(t0.center.y, t1.center.y, k))
            // A picture of its own fades as one piece: no layer is needed for it.
            val seen = if (win) minOf(1f, q * 3f) else q
            withTransform({ translate(mid.x, mid.y); scale(by, by, Offset.Zero); rotate(if (win) -2.5f else 0f, Offset.Zero) }) {
                cuts.forEachIndexed { i, c -> translate(top = (i - (cuts.size - 1) / 2f) * cut.tall * 1.25f) { cutCloth(c, cloth, sewn, seen) } }
            }
        }
    })
}

private inline fun DrawScope.clipped(to: Rect?, draw: DrawScope.() -> Unit) { if (to == null) draw() else clipRect(0f, to.top, size.width, to.bottom) { draw() } }

/** What is written in the great scene, and the room it leaves for the ribbons and for the title. */
@Composable
internal fun EndWords(end: Ending, e: Finish, ms: () -> Long, places: Places, cut: TitleCut?, titleHigh: Dp, lying: Boolean, low: Boolean, line: Boolean, facts: Int) {
    val title: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
            if (cut != null) Spacer(Modifier.fillMaxWidth().height(with(LocalDensity.current) { cut.high.toDp() }).at { places.titleA = it })
            else Box(Modifier.fillMaxWidth().heightIn(max = titleHigh), Alignment.Center) { Whole(e.title, Type.display.copy(textAlign = TextAlign.Center), Modifier.fillMaxWidth().graphicsLayer { alpha = span(ms(), EndPlan.NAME, EndPlan.NAME + 400) }, CHALK, 0.45f, 2) }
            if (line) Whole(e.line, Type.body.copy(textAlign = TextAlign.Center), Modifier.fillMaxWidth().graphicsLayer { alpha = span(ms(), EndPlan.NAME + 260, EndPlan.NAME + 600) }, CHALK.copy(alpha = 0.92f), 0.7f)
        }
    }
    val loom: @Composable (Modifier) -> Unit = { m ->
        Column(m, Arrangement.spacedBy(6.dp)) { Spacer(Modifier.weight(1f).fillMaxWidth().testTag("ribbons").at { places.loomA = it }); Feet(end, ms, low, !low, CHALK) }
    }
    val out = Modifier.fillMaxSize().graphicsLayer { alpha = 1f - span(ms(), EndPlan.OUT, EndPlan.OUT + 260) }.navigationBarsPadding()
    if (lying) Row(out.padding(horizontal = 24.dp, vertical = 10.dp), Arrangement.spacedBy(24.dp), Alignment.CenterVertically) {
        loom(Modifier.weight(1.15f).fillMaxHeight())
        Column(Modifier.weight(1f), Arrangement.spacedBy(if (low) 10.dp else 22.dp), Alignment.CenterHorizontally) { title(); Facts(end.facts.take(facts), ms) }
    } else Column(out.padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        title()
        loom(Modifier.weight(1f).widthIn(max = 640.dp).fillMaxWidth())
        Facts(end.facts.take(facts), ms)
    }
}

/** Everybody's sign and name at the foot of their ribbon, and what their number counts. */
@Composable
internal fun Feet(end: Ending, ms: () -> Long, small: Boolean, counts: Boolean, ink: Color, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth()) {
    end.lanes.forEach { lane ->
        Column(Modifier.weight(1f).padding(horizontal = 3.dp).graphicsLayer { alpha = span(ms(), 250, 600) }, Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally) {
            Box(Modifier.padding(top = 2.dp)) { Mark(lane.seat, if (small) 14.dp else 20.dp) }
            Foot(lane.name, Type.label, ink)
            if (counts) Foot(if (lane.left) "Left" else lane.words, Type.meta, ink.copy(alpha = 0.85f), Modifier.graphicsLayer { alpha = span(ms(), EndPlan.KNOT, EndPlan.KNOT + 400) })
        }
    }
}

/** A word under a ribbon: as large as its longest part has room for, never below 11 dp, and broken only between words. */
@Composable
internal fun Foot(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, to: TextAlign = TextAlign.Center) = BoxWithConstraints(modifier.fillMaxWidth(), Alignment.Center) {
    val ruler = rememberTextMeasurer(4); val density = LocalDensity.current; val full = style.forText(text)
    val size = remember(text, density, constraints.maxWidth, full) {
        val least = with(density) { 11.dp.toPx() }; val parts = text.split(' ')
        // Measured at each size: the room between the letters does not shrink with them.
        val sizes = generateSequence(with(density) { full.fontSize.toPx() }) { it * 0.94f }.takeWhile { it > least }.map { with(density) { it.toSp() } }
        sizes.firstOrNull { s -> parts.all { ruler.measure(it, full.copy(fontSize = s), softWrap = false, maxLines = 1, density = density).size.width + 1 <= constraints.maxWidth } } ?: with(density) { least.toSp() }
    }
    BasicText(text, style = full.copy(fontSize = size, lineHeight = 1.2.em, color = color, textAlign = to), modifier = Modifier.fillMaxWidth(), maxLines = 2, overflow = TextOverflow.Ellipsis)
}

/** The cloth of a ribbon [w] wide: its weave, its round shade and the two seams, in one small piece that is laid again and again below itself. */
private fun ribbonCloth(w: Float, color: Color, round: Brush, ink: Color, on: androidx.compose.ui.draw.CacheDrawScope): Brush {
    val weft = with(on) { 1.25f.dp.toPx() }.toInt().coerceAtLeast(1) * 8 // the pattern of [weave] begins anew after so many points
    val high = with(on) { ceil(52.dp.toPx() / weft).toInt() * weft }; val each = high / 4f; val thick = with(on) { 1.6f.dp.toPx() }
    val cloth = weave(color, on); val to = ImageBitmap(ceil(w).toInt(), high)
    androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(on, androidx.compose.ui.unit.LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(to), Size(ceil(w), high.toFloat())) {
        drawRect(cloth); drawRect(round)
        for (k in 0..3) for (x in listOf(0.12f, 0.88f)) drawLine(ink.copy(alpha = 0.75f), Offset(w * x, each * (k + 0.23f)), Offset(w * x, each * (k + 0.77f)), thick, StrokeCap.Round)
    }
    return ShaderBrush(ImageShader(to, TileMode.Clamp, TileMode.Repeated))
}

/** One ribbon of cloth, [w] wide and [h] long, from 0, 0 downwards; while it is [woven] its warp stands above it and the shuttle goes to and fro. */
private fun DrawScope.ribbon(w: Float, h: Float, cloth: Brush, boat: Swatch, color: Color, dim: Float, woven: Boolean, ms: Long, phase: Float, ragged: Boolean) {
    if (h <= 1f) return
    if (woven || ragged) for (k in 0..6) {
        val q = w * (0.08f + 0.14f * k); val up = w * (if (ragged) 0.12f + 0.16f * ((k * 5) % 4) / 3f else 0.42f)
        drawLine(color.copy(alpha = 0.85f * dim), Offset(q, 1f), Offset(q + if (ragged) w * 0.05f * ((k % 3) - 1) else 0f, -up), w * 0.028f, StrokeCap.Round)
    }
    drawRect(Color.Black.copy(alpha = 0.45f), Offset(w * 0.07f, w * 0.05f), Size(w, h))
    drawRect(cloth, Offset.Zero, Size(w, h))
    if (dim < 1f) drawRect(DARKNESS.copy(alpha = 1f - dim), Offset.Zero, Size(w, h))
    if (woven && !ragged) {
        // The shuttle: a boat of light wood that crosses as the ribbon grows, with the thread it lays.
        val s = 0.5f + 0.5f * sin(ms / 62f + phase); val cx = w * s
        drawLine(CHALK.copy(alpha = 0.9f), Offset.Zero, Offset(cx, 0f), w * 0.05f, StrokeCap.Round)
        drawCircle(LAMP.copy(alpha = 0.35f), w * 0.34f, Offset(cx, 0f))
        translate(cx) { lay(boat) }
    }
}

/** A bow of ribbon round 0, 0, [r] to each side: two loops, two ends, the knot. */
private class Bow(val loops: Path, val ends: Path, val fold: Path, val r: Float)
private fun bow(r: Float) = Bow(
    Path().apply { for (s in listOf(-1f, 1f)) { moveTo(0f, 0f); cubicTo(s * r * 0.5f, -r * 0.95f, s * r * 1.35f, -r * 0.8f, s * r * 1.2f, -r * 0.05f); cubicTo(s * r * 1.1f, r * 0.5f, s * r * 0.4f, r * 0.35f, 0f, 0f); close() } },
    Path().apply { for (s in listOf(-1f, 1f)) { moveTo(0f, 0f); lineTo(s * r * 0.35f, r * 1.25f); lineTo(s * r * 0.62f, r * 0.98f); lineTo(s * r * 0.92f, r * 1.1f); close() } },
    Path().apply { for (s in listOf(-1f, 1f)) { moveTo(s * r * 0.2f, -r * 0.06f); quadraticTo(s * r * 0.6f, -r * 0.5f, s * r * 0.95f, -r * 0.3f) } }, r,
)
private fun DrawScope.bow(b: Bow, color: Color, w: Float) {
    val rim = Stroke(w * 0.07f, join = StrokeJoin.Round); val ink = inkOn(color)
    for (p in listOf(b.ends, b.loops)) { translate(w * 0.03f, w * 0.06f) { drawPath(p, Color.Black.copy(alpha = 0.4f)) }; drawPath(p, ink, style = rim); drawPath(p, color) }
    drawPath(b.fold, Color.Black.copy(alpha = 0.3f), style = Stroke(w * 0.05f, cap = StrokeCap.Round))
    drawCircle(ink, b.r * 0.29f, Offset.Zero); drawCircle(color, b.r * 0.23f, Offset.Zero); drawCircle(Color.White.copy(alpha = 0.3f), b.r * 0.08f, Offset(-b.r * 0.07f, -b.r * 0.07f))
}

/** What the game was made of, one after the other. */
@Composable
private fun Facts(facts: List<String>, ms: () -> Long) = Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) {
    facts.forEachIndexed { i, f ->
        Whole(f, Type.body.copy(textAlign = TextAlign.Center), Modifier.fillMaxWidth().graphicsLayer {
            val k = out3(span(ms(), EndPlan.FACTS + i * EndPlan.FACT_EACH, EndPlan.FACTS + i * EndPlan.FACT_EACH + 380)); alpha = k; translationY = (1f - k) * 14.dp.toPx()
        }, CHALK, 0.75f, 2)
    }
}

/** How each end of thread flies, thrown once. */
private class ThreadEnds { val all = kotlin.random.Random(11).let { r -> List(90) { FloatArray(6) { r.nextFloat() } } } }

/** One end of thread, sewn once for each way it can be bent, in white; [inks] are the dyes it flies in. */
private class Bits(on: androidx.compose.ui.draw.CacheDrawScope, dyes: List<Color>) {
    val long = with(on) { 15.dp.toPx() }; private val thick = with(on) { 4.2f.dp.toPx() }
    val inks = dyes.map { ColorFilter.tint(it) }
    private val bent = (0..BENDS).map { k -> val y = (2f * k / BENDS - 1f) * 0.7f * long; val p = Path().apply { moveTo(-long, 0f); quadraticTo(0f, y, long, 0f) }; Swatch(p.room(thick)) { drawPath(p, Color.White, style = Stroke(thick, cap = StrokeCap.Round)) } }
    /** Bent by [k] from -1 to 1. */
    fun of(k: Float) = bent[((k + 1f) / 2f * BENDS + 0.5f).toInt().coerceIn(0, BENDS)]
}
private const val BENDS = 12

/** Short ends of thread thrown up from the knot at [from] over the whole [stage]; they sail down, each in its own way. */
private fun DrawScope.fly(ends: ThreadEnds, bits: Bits, from: Offset, stage: Size, t: Float) {
    if (t <= 0f || t >= 1f) return
    ends.all.forEachIndexed { i, x ->
        val out = 1f - (1f - minOf(1f, t * (2.4f + x[0]))).pow(3)
        val angle = -PI.toFloat() * (0.04f + 0.92f * x[1]); val far = stage.maxDimension * (0.16f + 0.42f * x[2])
        val p = Offset(from.x + cos(angle) * far * out + sin(t * 7f + x[3] * 6f) * 10.dp.toPx(), from.y + sin(angle) * far * 0.62f * out + stage.height * (0.72f + 0.3f * x[4]) * t * t)
        val turn = x[3] * 6.28f + t * (6f + 8f * x[5]) * (if (i % 2 == 0) 1 else -1); val l = (6f + 9f * x[4]).dp.toPx()
        val k = l / bits.long
        withTransform({ translate(p.x, p.y); rotate(turn * 180f / PI.toFloat(), Offset.Zero); scale(k, k, Offset.Zero) }) { lay(bits.of(sin(t * 9f + x[5] * 6f)), minOf(1f, 3.5f * (1f - t)), bits.inks[i % bits.inks.size]) }
    }
}

/** The ticks of the counting, faster at the start and rising; then the knot. The phone's silent mode is kept, and a hand feels only its own end. */
@Composable
internal fun EndSounds(end: Ending, e: Finish) {
    val context = LocalContext.current
    val tap = haptics()
    val pool = remember { SoundPool.Builder().setMaxStreams(3).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build() }
    val sounds = remember(pool) { intArrayOf(R.raw.bead, R.raw.strike, R.raw.tie).map { pool.load(context, it, 1) } }
    DisposableEffect(pool) { onDispose { pool.release() } }
    LaunchedEffect(Unit) {
        fun play(which: Int, loud: Float, rate: Float) { if (context.getSystemService(AudioManager::class.java)?.ringerMode == AudioManager.RINGER_MODE_NORMAL) pool.play(sounds[which], loud, loud, 1, 0, rate) }
        var now = 0L
        suspend fun until(ms: Long) { delay((ms - now).coerceAtLeast(0)); now = maxOf(now, ms) }
        for (k in 1..TICKS) { until(tick(k)); play(0, 0.3f, 0.9f + 0.05f * k); if (e.mood != Mood.LOSS) tap.play(Tap.PICK) }
        until(EndPlan.SHOOT); if (e.mood != Mood.LOSS) play(1, 0.7f, 1f)
        until(EndPlan.KNOT + 120); play(2, if (e.mood == Mood.LOSS) 0.4f else 0.8f, 1f); if (e.mood == Mood.WIN) tap.play(Tap.LOCK)
    }
}

private const val TICKS = 14
/** When the [k]th tick is heard: each stands for the same piece of ribbon, so they come slower as it slows. */
internal fun tick(k: Int): Long = EndPlan.DARK + ((EndPlan.WOVEN - EndPlan.DARK) * (1.0 - (1.0 - k / (TICKS + 1.0)).pow(1 / 2.4))).toLong()
