package app.relay.games

import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.min
import app.relay.R
import app.relay.ui.Tap
import app.relay.ui.Type
import app.relay.ui.Whole
import app.relay.ui.forText
import app.relay.ui.haptics
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.coroutines.delay

// The end of a game, about five seconds: the room goes dark but for one lamp, a ribbon is woven upwards for everybody, their numbers count up,
// and it stays open who wins until the last moment. Then the winner's ribbon shoots past the others, a knot ties itself, the name stands there
// large, and threads fly. Whoever has lost gets the same scene, calm. A touch goes to its end.

/** When each part of it begins, in ms. */
internal object EndPlan {
    const val DARK = 450L
    const val WOVEN = 2_650L // nearly all of it is woven; now they stand level
    const val SHOOT = 3_050L
    const val KNOT = 3_300L
    const val NAME = 3_380L
    const val FACTS = 3_900L
    const val FACT_EACH = 260L
    const val OUT = 5_250L
    const val WHOLE = 5_650L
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

private val DARKNESS = Color(0xFF0D0A08)
private val LAMP = Color(0xFFFFD9A0)

/** Plays the end once and then calls [done]. [mine]: this person has won, lost, or neither. */
@Composable
internal fun EndShow(end: Ending, e: Finish, done: () -> Unit) {
    val at = remember(end) { Animatable(0f) }
    val finish = rememberUpdatedState(done)
    LaunchedEffect(at) { at.animateTo(EndPlan.WHOLE.toFloat(), tween(EndPlan.WHOLE.toInt(), easing = LinearEasing)); finish.value() }
    fun ms() = at.value.toLong()
    EndSounds(end, e)
    val told = e.title + ". " + end.byPlace.joinToString(". ") { "${it.name}, ${it.words}" } + ". " + end.facts.joinToString(" ")
    BoxWithConstraints(
        Modifier.fillMaxSize().clipToBounds().testTag("end-show")
            .graphicsLayer { alpha = 1f - span(ms(), EndPlan.OUT, EndPlan.WHOLE) }
            .clickable(remember { MutableInteractionSource() }, null, onClick = done)
            .clearAndSetSemantics { contentDescription = told; onClick("Go to the result") { finish.value(); true } }
            .drawWithCache {
                val foot = size.height * 0.9f
                val cone = Path().apply { moveTo(size.width * 0.44f, -10f); lineTo(size.width * 0.56f, -10f); lineTo(size.width * 1.02f, size.height); lineTo(-size.width * 0.02f, size.height); close() }
                val beam = Brush.verticalGradient(listOf(LAMP.copy(alpha = 0.34f), LAMP.copy(alpha = 0.07f), Color.Transparent), 0f, size.height)
                val pool = Brush.radialGradient(listOf(LAMP.copy(alpha = 0.26f), Color.Transparent), Offset(size.width / 2, foot), size.width * 0.62f)
                onDrawBehind {
                    val k = span(ms(), 0, EndPlan.DARK)
                    drawRect(DARKNESS.copy(alpha = 0.98f * k))
                    val lit = out3(span(ms(), 160, 700))
                    drawPath(cone, beam, alpha = lit); drawRect(pool, alpha = lit)
                }
            },
    ) {
        val lying = maxWidth > maxHeight * 1.2f
        val room = maxHeight
        // How much stands there goes by the height and by the letters: first the ribbons, then the title, then one fact after the other. The card of the result says all of it again.
        val lines = room / LocalDensity.current.fontScale
        val low = if (lying) room < 440.dp || lines < 300.dp else room < 560.dp || lines < 440.dp
        val told3 = if (lying) (if (lines < 220.dp) 1 else 3) else if (lines < 360.dp) 1 else if (low) 2 else 3
        val stage = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        val sewn = if (end.even && e.mood == Mood.DRAW) LEAD_NIGHT else e.dye.solid // a draw is in nobody's dye
        val threads = if (e.mood == Mood.WIN) listOf(e.dye.solid, e.other.solid, LEAD_NIGHT, CHALK) else emptyList()
        if (lying) Row(Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 10.dp), Arrangement.spacedBy(24.dp), Alignment.CenterVertically) {
            Loom(end, { ms() }, Modifier.weight(1.15f).fillMaxHeight(), low, stage, threads)
            Column(Modifier.weight(1f), Arrangement.spacedBy(if (low) 10.dp else 22.dp), Alignment.CenterHorizontally) { Title(e, { ms() }, if (low) 84.dp else 150.dp, lines >= 220.dp, sewn); Facts(end.facts.take(told3), { ms() }) }
        } else Column(Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
            Title(e, { ms() }, min(room * 0.2f, 170.dp), !low, sewn)
            Loom(end, { ms() }, Modifier.weight(1f).widthIn(max = 640.dp).fillMaxWidth(), low, stage, threads)
            Facts(end.facts.take(told3), { ms() })
        }
    }
}

/** Who won, cut out of cloth as large as the place allows, and no higher than its letters; it strikes in. Calm where it is a defeat. [line]: with the words under it. */
@Composable
private fun Title(e: Finish, ms: () -> Long, high: Dp, line: Boolean, dye: Color) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
    val context = LocalContext.current
    val win = e.mood == Mood.WIN
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max = high), Alignment.Center) {
        val px = with(LocalDensity.current) { maxWidth.toPx() * 0.94f to maxHeight.toPx() * 0.8f }
        // How tall the letters can be on one line, or on two where one would be small. Signs the cloth has no pattern for, and long lists of names, stand there as words.
        val good = with(LocalDensity.current) { 34.dp.toPx() }
        val (parts, tall) = remember(e.title, px) {
            fun tall(all: List<String>) = all.minOf { glyphs(context, it, 100f).getBounds().let { b -> if (b.width <= 0f) 0f else minOf(px.second / (1f + 1.25f * (all.size - 1)), px.first * 100f / b.width) } }
            if (e.title.any { it.isSurrogate() }) listOf(e.title) to 0f else {
                val one = listOf(e.title); val first = tall(one)
                val cut = e.title.indices.filter { e.title[it] == ' ' }.minByOrNull { kotlin.math.abs(it - e.title.length / 2) }
                val two = if (first >= good || cut == null) one else listOf(e.title.take(cut), e.title.drop(cut + 1))
                if (two.size > 1 && tall(two) > first) two to tall(two) else one to first
            }
        }
        val shown = Modifier.graphicsLayer {
            val k = span(ms(), EndPlan.NAME, EndPlan.NAME + if (win) 260L else 700L)
            alpha = if (win) minOf(1f, k * 3f) else k
            val s = if (win) 1f + 0.9f * (1f - k) * (1f - k) else 0.94f + 0.06f * out3(k); scaleX = s; scaleY = s
        }
        if (tall >= with(LocalDensity.current) { 24.dp.toPx() }) Spacer(shown.fillMaxWidth().height(with(LocalDensity.current) { (tall * (1.2f + 1.25f * (parts.size - 1))).toDp() } + if (win) 18.dp else 6.dp).drawWithCache {
            val cuts = parts.map { cutOut(context, it, tall, this) }; val cloth = weave(dye, this)
            onDrawBehind { translate(size.width / 2, size.height / 2) { rotate(if (win) -2.5f else 0f, Offset.Zero) { cuts.forEachIndexed { i, cut -> translate(top = (i - (cuts.size - 1) / 2f) * tall * 1.25f) { cutCloth(cut, cloth, dye) } } } } }
        }) else Whole(e.title, Type.display.copy(textAlign = TextAlign.Center), shown.fillMaxWidth(), CHALK, 0.45f, 2)
    }
    if (line) Whole(e.line, Type.body.copy(textAlign = TextAlign.Center), Modifier.fillMaxWidth().graphicsLayer { alpha = span(ms(), EndPlan.NAME + 260, EndPlan.NAME + 600) }, CHALK.copy(alpha = 0.92f), 0.7f)
}

/** The ribbons side by side with everybody's sign and name at their foot. */
@Composable
private fun Loom(end: Ending, ms: () -> Long, modifier: Modifier, low: Boolean, stage: Size, threads: List<Color>) = Column(modifier, Arrangement.spacedBy(6.dp)) {
    val dyes = end.lanes.map { seatDye(it.seat) }
    val ends = remember { ThreadEnds() }
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
    // As large as the widest number may be beside its neighbours, and as the height allows.
    val probe = digitsOf(20.dp); val most = end.lanes.maxOf { it.value.toString().length }
    val digit = digitsOf(minOf(if (end.lanes.size > 4) 34.dp else 44.dp, maxWidth / end.lanes.size * 0.9f / (most * probe.step / probe.high), maxHeight * 0.17f).coerceAtLeast(12.dp))
    Spacer(Modifier.fillMaxSize().testTag("ribbons").drawWithCache {
        val n = end.lanes.size; val each = size.width / n
        val w = minOf(each * 0.62f, 92.dp.toPx(), size.height * 0.24f)
        val cloths = dyes.map { weave(it.cloth, this) }
        val round = Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.34f), 0.18f to Color.Transparent, 0.6f to Color.White.copy(alpha = 0.10f), 1f to Color.Black.copy(alpha = 0.30f), startX = 0f, endX = w)
        val top = digit.high * 1.5f + w * 0.62f // room for the number, and for the knot under it
        val far = (size.height - top).coerceAtLeast(1f)
        val seam = Stroke(1.8f.dp.toPx(), cap = StrokeCap.Round, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 6.dp.toPx())))
        val tie = bow(w * 0.52f)
        onDrawBehind {
            val now = ms(); if (now <= EndPlan.DARK / 2) return@onDrawBehind
            val tied = span(now, EndPlan.KNOT, EndPlan.KNOT + 360)
            end.lanes.forEachIndexed { i, lane ->
                val up = woven(end, lane, now); val h = far * up
                val x = each * (i + 0.5f) - w / 2; val y = size.height - h
                val dim = if (lane.left) 0.45f else if (lane.won || end.even || end.lanes.size == 1 || now < EndPlan.SHOOT) 1f else 1f - 0.35f * span(now, EndPlan.SHOOT, EndPlan.SHOOT + 500)
                ribbon(x, y, w, h, cloths[i], round, dyes[i].cloth, seam, dim, woven = now < EndPlan.WOVEN || lane.won && now < EndPlan.SHOOT + 420, ms = now, ragged = lane.left)
                if (lane.won && tied > 0f) translate(x + w / 2, y) { val s = tied * (1f + 0.5f * sin(PI.toFloat() * tied)); scale(s, s, Offset.Zero) { bow(tie, dyes[i].solid, w) } }
                val lift = if (lane.won) w * 0.55f * tied else 0f
                val value = counted(lane, up); val right = x + w / 2 + digit.step * (kotlin.math.max(value.toInt(), 1).toString().length) / 2f
                translate(top = y - digit.high * 0.95f - lift) {
                    val chalk = CHALK.copy(alpha = minOf(1f, dim + 0.2f))
                    if (lane.found) counter(value, digit, right, chalk) else drawLine(chalk, Offset(x + w / 2 - digit.high * 0.3f, 0f), Offset(x + w / 2 + digit.high * 0.3f, 0f), digit.high * 0.17f, StrokeCap.Round)
                }
            }
            // The winner's threads burst out from where the knot is tied, and sink slowly, behind every word.
            val first = end.lanes.indexOfFirst { it.won }
            if (threads.isNotEmpty() && first >= 0) fly(ends, threads, Offset(each * (first + 0.5f), size.height - far * woven(end, end.lanes[first], maxOf(now, EndPlan.SHOOT + 420))), stage, span(now, EndPlan.KNOT, EndPlan.WHOLE))
            // Nobody is ahead: one knot ties the ribbons that stand level.
            if (end.even && tied > 0f) {
                val same = end.lanes.withIndex().filter { it.value.place == 1 }.map { it.index }
                if (same.size > 1) {
                    val a = each * (same.first() + 0.5f); val b = each * (same.last() + 0.5f); val y = size.height - far * end.lanes[same.first()].share + w * 0.45f; val mid = (a + b) / 2
                    val cord = Path().apply { moveTo(a, y); quadraticTo((a + mid) / 2, y + w * 0.5f, mid, y); quadraticTo((b + mid) / 2, y + w * 0.5f, b, y) }
                    drawPath(cord, Color.Black.copy(alpha = 0.4f), alpha = tied, style = Stroke(w * 0.2f, cap = StrokeCap.Round)); drawPath(cord, CHALK, alpha = tied, style = Stroke(w * 0.13f, cap = StrokeCap.Round))
                    translate(mid, y) { val s = tied * (1f + 0.4f * sin(PI.toFloat() * tied)); scale(s, s, Offset.Zero) { bow(tie, CHALK, w) } }
                }
            }
        }
    })
    }
    Row(Modifier.fillMaxWidth()) {
        end.lanes.forEach { lane ->
            Column(Modifier.weight(1f).padding(horizontal = 3.dp).graphicsLayer { alpha = span(ms(), 250, 600) }, Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally) {
                Box(Modifier.padding(top = 2.dp)) { Mark(lane.seat, if (low) 14.dp else 20.dp) }
                Foot(lane.name, Type.label, CHALK)
                if (!low) Foot(if (lane.left) "Left" else lane.words, Type.meta, CHALK.copy(alpha = 0.8f), Modifier.graphicsLayer { alpha = span(ms(), EndPlan.KNOT, EndPlan.KNOT + 400) })
            }
        }
    }
}

/** A word under a ribbon: as large as its longest part has room for, never below 11 dp, and broken only between words. */
@Composable
private fun Foot(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) = BoxWithConstraints(modifier.fillMaxWidth(), Alignment.Center) {
    val ruler = rememberTextMeasurer(4); val density = LocalDensity.current; val full = style.forText(text)
    val size = remember(text, density, constraints.maxWidth, full) {
        val least = with(density) { 11.dp.toPx() }; val parts = text.split(' ')
        // Measured at each size: the room between the letters does not shrink with them.
        val sizes = generateSequence(with(density) { full.fontSize.toPx() }) { it * 0.94f }.takeWhile { it > least }.map { with(density) { it.toSp() } }
        sizes.firstOrNull { s -> parts.all { ruler.measure(it, full.copy(fontSize = s), softWrap = false, maxLines = 1, density = density).size.width + 1 <= constraints.maxWidth } } ?: with(density) { least.toSp() }
    }
    BasicText(text, style = full.copy(fontSize = size, lineHeight = 1.2.em, color = color, textAlign = TextAlign.Center), maxLines = 2, overflow = TextOverflow.Ellipsis)
}

/** One ribbon of cloth from [y] down to the edge; while it is [woven] its warp stands above it and the shuttle goes to and fro. */
private fun DrawScope.ribbon(x: Float, y: Float, w: Float, h: Float, cloth: Brush, round: Brush, color: Color, seam: Stroke, dim: Float, woven: Boolean, ms: Long, ragged: Boolean) {
    if (h <= 1f) return
    val ink = inkOn(color)
    if (woven || ragged) for (k in 0..6) {
        val q = x + w * (0.08f + 0.14f * k); val up = w * (if (ragged) 0.12f + 0.16f * ((k * 5) % 4) / 3f else 0.42f)
        drawLine(color.copy(alpha = 0.85f * dim), Offset(q, y + 1f), Offset(q + if (ragged) w * 0.05f * ((k % 3) - 1) else 0f, y - up), w * 0.028f, StrokeCap.Round)
    }
    translate(x, y) {
        drawRect(Color.Black.copy(alpha = 0.45f), Offset(w * 0.07f, w * 0.05f), Size(w, h))
        drawRect(cloth, Offset.Zero, Size(w, h)); drawRect(round, Offset.Zero, Size(w, h))
        drawLine(ink.copy(alpha = 0.75f), Offset(w * 0.12f, h), Offset(w * 0.12f, w * 0.08f), seam.width, StrokeCap.Round, seam.pathEffect)
        drawLine(ink.copy(alpha = 0.75f), Offset(w * 0.88f, h), Offset(w * 0.88f, w * 0.08f), seam.width, StrokeCap.Round, seam.pathEffect)
        if (dim < 1f) drawRect(DARKNESS.copy(alpha = 1f - dim), Offset.Zero, Size(w, h))
    }
    if (woven && !ragged) {
        // The shuttle: a boat of light wood that crosses as the ribbon grows, with the thread it lays.
        val s = 0.5f + 0.5f * sin(ms / 62f + x); val cx = x + w * s
        drawLine(CHALK.copy(alpha = 0.9f), Offset(x, y), Offset(cx, y), w * 0.05f, StrokeCap.Round)
        drawCircle(LAMP.copy(alpha = 0.35f), w * 0.34f, Offset(cx, y))
        val b = w * 0.2f
        drawPath(Path().apply { moveTo(cx - b, y); quadraticTo(cx, y - b * 0.7f, cx + b, y); quadraticTo(cx, y + b * 0.7f, cx - b, y); close() }, LAMP)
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
private class ThreadEnds { val all = kotlin.random.Random(11).let { r -> List(90) { FloatArray(6) { r.nextFloat() } } }; val path = Path() }

/** Short ends of thread thrown up from the knot at [from] over the whole [stage]; they sail down, each in its own way. */
private fun DrawScope.fly(ends: ThreadEnds, dyes: List<Color>, from: Offset, stage: Size, t: Float) {
    if (t <= 0f || t >= 1f) return
    val path = ends.path
    ends.all.forEachIndexed { i, x ->
        val out = 1f - (1f - minOf(1f, t * (2.4f + x[0]))).pow(3)
        val angle = -PI.toFloat() * (0.04f + 0.92f * x[1]); val far = stage.maxDimension * (0.16f + 0.42f * x[2])
        val p = Offset(from.x + cos(angle) * far * out + sin(t * 7f + x[3] * 6f) * 10.dp.toPx(), from.y + sin(angle) * far * 0.62f * out + stage.height * (0.72f + 0.3f * x[4]) * t * t)
        val turn = x[3] * 6.28f + t * (6f + 8f * x[5]) * (if (i % 2 == 0) 1 else -1); val l = (6f + 9f * x[4]).dp.toPx()
        val d = Offset(cos(turn), sin(turn)) * l; val bend = Offset(-d.y, d.x) * (0.7f * sin(t * 9f + x[5] * 6f))
        path.rewind(); path.moveTo(p.x - d.x, p.y - d.y); path.quadraticTo(p.x + bend.x, p.y + bend.y, p.x + d.x, p.y + d.y)
        drawPath(path, dyes[i % dyes.size].copy(alpha = minOf(1f, 3.5f * (1f - t))), style = Stroke((2.4f + 1.8f * x[0]).dp.toPx(), cap = StrokeCap.Round))
    }
}

/** The ticks of the counting, faster at the start and rising; then the knot. The phone's silent mode is kept, and a hand feels only its own end. */
@Composable
private fun EndSounds(end: Ending, e: Finish) {
    val context = LocalContext.current
    val tap = haptics()
    val pool = remember { SoundPool.Builder().setMaxStreams(3).setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build() }
    val sounds = remember(pool) { intArrayOf(R.raw.bead, R.raw.strike, R.raw.tie).map { pool.load(context, it, 1) } }
    DisposableEffect(pool) { onDispose { pool.release() } }
    LaunchedEffect(end) {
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

/** A ribbon of the end lying in the card of the result, as long as its share of the winner's. */
@Composable
internal fun Band(lane: Lane) {
    val dye = seatDye(lane.seat); val empty = app.relay.ui.Ui.c.line
    Spacer(Modifier.fillMaxWidth().height(10.dp).drawWithCache {
        val cloth = weave(dye.cloth, this); val h = size.height; val thin = 1.2f.dp.toPx()
        val dash = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
        onDrawBehind {
            drawLine(empty, Offset(0f, h / 2), Offset(size.width, h / 2), thin)
            val w = size.width * lane.share; drawRect(cloth, Offset.Zero, Size(w, h), alpha = if (lane.left) 0.45f else 1f)
            drawLine(inkOn(dye.cloth).copy(alpha = 0.7f), Offset(3.dp.toPx(), h / 2), Offset(w, h / 2), thin, StrokeCap.Butt, dash)
        }
    })
}
