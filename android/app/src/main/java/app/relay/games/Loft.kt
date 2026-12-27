package app.relay.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.relay.ui.Dyed
import app.relay.ui.Film
import app.relay.ui.Motion
import app.relay.ui.Say
import app.relay.ui.Whole
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.cloth
import app.relay.ui.cord
import app.relay.ui.gameName
import app.relay.ui.shared
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

// ---- the loft: the games hang as cloth from one long cord
//
// The cord is drawn through the page from edge to edge, row after row; the cloths unroll from it one after the other, and each swings out once.
// A row that lies below the screen waits rolled up until it is seen. Then the cloths that can be seen play a short scene of their own game, one at a
// time. After that everything rests until the page is opened again.

private const val HANG = 1500 // one row: the cord, its cloths, and the last swing
private const val NEXT = 200L // the row below begins this much later
private const val SCENE = 2300 // one game's scene
private const val PAUSE = 1500L // between two scenes
private const val SCENES = 10 // so many, then it is quiet
private const val BREEZE = 900 // back at this page: the cloths hang already and stir once
private const val CURVE = 12f // how far the lower hem hangs in the middle, in dp

internal fun part(x: Float, a: Float, b: Float) = ((x - a) / (b - a)).coerceIn(0f, 1f)

/** When the cloth with this number in its row begins to unroll. */
private fun begins(i: Int) = 260f + i * 130f

/** How far a cloth leans, in degrees: one swing that dies away, every second cloth to the other side. */
private fun leans(ms: Float, from: Float, long: Float, n: Int, wide: Float): Float {
    val s = part(ms, from, from + long)
    return if (s <= 0f || s >= 1f) 0f else sin(s * PI.toFloat() * 3f) * wide * exp(-3f * s) * if (n % 2 == 0) 1f else -1f
}

/** One cloth in its place: the number of its game, and whether it is as broad as two. */
internal class Hung(val n: Int, val kind: String, val broad: Boolean) { val wide get() = if (broad) 2 else 1 }

/** The rows of the loft. When one place would stay empty at the end, the first cloth is as broad as two: no row has a gap. */
internal fun loftRows(kinds: List<String>, columns: Int): List<List<Hung>> {
    val broad = columns > 1 && (kinds.size + 1) % columns == 0
    val rows = ArrayList<MutableList<Hung>>(); var room = 0
    kinds.forEachIndexed { n, kind ->
        val x = Hung(n, kind, broad && n == 0)
        if (room < x.wide) { rows += ArrayList<Hung>(); room = columns }
        rows.last() += x; room -= x.wide
    }
    return rows
}

/** Which cloth plays next after [last]: the next one that is on the screen, round and round; null: none is. */
internal fun nextScene(last: Int, many: Int, seen: Set<Int>): Int? = (1..many).map { (last + it).mod(many) }.firstOrNull { it in seen }

@Composable
internal fun Loft(kinds: List<String>, columns: Int, high: Dp, onStart: (String) -> Unit) {
    val still = Ui.still
    val scene = remember { Animatable(1f) }
    var actor by remember { mutableIntStateOf(-1) }
    val seen = remember { mutableStateMapOf<Int, Boolean>() } // the cloths that are on the screen as a whole
    val down = remember { mutableStateMapOf<Int, Boolean>() } // the rows that have unrolled
    var early by remember { mutableStateOf(true) } // the rows that are there from the start unroll one after the other
    val rows = remember(kinds, columns) { loftRows(kinds, columns) }
    LaunchedEffect(still, rows) {
        if (still) { scene.snapTo(1f); return@LaunchedEffect }
        delay(HANG.toLong()); early = false
        repeat(SCENES) {
            delay(PAUSE)
            val hang = rows.filterIndexed { row, _ -> row in down }.flatten().map { it.n }.toSet()
            actor = nextScene(actor, kinds.size, seen.keys intersect hang) ?: return@repeat
            scene.snapTo(0f); scene.animateTo(1f, tween(SCENE, easing = LinearEasing))
        }
    }
    Column(Modifier.fillMaxWidth()) {
        rows.forEachIndexed { row, list ->
            Line(row, list, columns, high, { if (early) row * NEXT else 0L }, { n -> if (actor == n) scene.value else 1f }, { n, whole -> if (whole) seen[n] = true else seen.remove(n) }, { down[row] = true }, onStart)
        }
    }
}

/** One row: its piece of the cord and the cloths on it. [play]: where the scene of a cloth stands. [onSeen]: a cloth is on the screen as a whole, or no longer. */
@Composable
private fun Line(row: Int, list: List<Hung>, columns: Int, high: Dp, wait: () -> Long, play: (Int) -> Float, onSeen: (Int, Boolean) -> Unit, onDown: () -> Unit, onStart: (String) -> Unit) {
    val still = Ui.still
    val ink = Ui.c.lineStrong
    var hung by rememberSaveable { mutableStateOf(false) } // only the first visit draws the cord
    var here by remember { mutableStateOf(false) }
    val rise = remember { Animatable(if (still || hung) 1f else 0f) }
    val breeze = remember { Animatable(1f) }
    LaunchedEffect(still, here) {
        if (still) { rise.snapTo(1f); breeze.snapTo(1f); return@LaunchedEffect }
        if (!here) return@LaunchedEffect
        if (hung) { rise.snapTo(1f); breeze.snapTo(0f); breeze.animateTo(1f, tween(BREEZE, easing = LinearEasing)) }
        else { delay(wait()); hung = true; rise.animateTo(1f, tween(HANG, easing = LinearEasing)) }
        onDown()
    }
    val empty = (columns - list.sumOf { it.wide }).coerceAtLeast(0) // places without a cloth at the end
    fun top(i: Int) = if (list[i].broad || (i + row) % 2 == 0) 20.dp else 42.dp
    Row(
        Modifier.fillMaxWidth().onGloballyPositioned { if (!here && it.boundsInWindow().height > it.size.height * 0.25f) here = true }.drawBehind {
            val k = Film.glide.transform(part(rise.value * HANG, 0f, 560f))
            if (k <= 0f) return@drawBehind
            val side = 16.dp.toPx(); val gap = 12.dp.toPx(); val unit = (size.width - 2 * side - gap * (list.size + empty - 1)) / columns
            val out = 12.dp.toPx(); val over = 8.dp.toPx()
            val p = Path()
            var x = -out; var y = top(0).toPx() - over * 2.4f; var left = side
            p.moveTo(x, y)
            list.forEachIndexed { i, one ->
                val w = unit * one.wide; val u = loop(one.broad)
                val at = top(i).toPx() - over; val a = left + w * u; val b = left + w * (1 - u)
                p.cubicTo((x + a) / 2, y, (x + a) / 2, at, a, at)
                p.quadraticTo((a + b) / 2, at + (if (one.broad) 6.dp else 3.dp).toPx(), b, at) // its own weight pulls the cord down a little
                x = b; y = at; left += w + gap
            }
            val end = y - over
            p.cubicTo((x + size.width) / 2, y, (x + size.width) / 2, end, size.width + out, end)
            if (k >= 1f) cord(p, ink, 4.dp.toPx())
            else {
                // Every second row is drawn from the right: it is the same cord coming back.
                val m = PathMeasure().apply { setPath(p, false) }; val part = Path()
                if (row % 2 == 0) m.getSegment(0f, m.length * k, part, true) else m.getSegment(m.length * (1 - k), m.length, part, true)
                cord(part, ink, 4.dp.toPx())
            }
        }.padding(horizontal = 16.dp).padding(bottom = 12.dp),
        Arrangement.spacedBy(12.dp),
    ) {
        list.forEachIndexed { i, one ->
            val n = one.n; val calm = if (one.broad) 0.4f else 1f // a broad cloth hangs heavier
            Flag(
                one.kind, one.broad,
                Modifier.weight(one.wide.toFloat()).padding(top = top(i)).then(if (one.broad) Modifier.heightIn(min = high) else Modifier.height(high)) // the one with a sentence on it grows before a word is cut
                    .onGloballyPositioned { onSeen(n, it.boundsInWindow().height > it.size.height * 0.9f) },
                { out3(part(rise.value * HANG, begins(i), begins(i) + 560f)) },
                { calm * (leans(rise.value * HANG, begins(i) + 380f, HANG - begins(i) - 380f, i + row, 2.8f) + leans(breeze.value * BREEZE, i * 60f, 700f, i + row, 1.6f)) },
                { play(n) }, if (one.broad) 116.dp else if (high < 200.dp) 74.dp else 92.dp,
            ) { onStart(one.kind) }
        }
        repeat(empty) { Spacer(Modifier.weight(1f)) }
    }
}

/** Where the two loops hold a cloth, as a part of its width from each side. */
private fun loop(broad: Boolean) = if (broad) 0.1f else 0.2f

/** A cloth with a curved lower hem. */
private object FlagShape : androidx.compose.ui.graphics.Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = 7f * density.density; val b = CURVE * density.density
        return Outline.Generic(Path().apply {
            moveTo(0f, r); quadraticTo(0f, 0f, r, 0f); lineTo(size.width - r, 0f); quadraticTo(size.width, 0f, size.width, r)
            lineTo(size.width, size.height - b); quadraticTo(size.width / 2, size.height + b, 0f, size.height - b); close()
        })
    }
}

/** One game on its cloth: [down] is how far it has unrolled, [lean] how it hangs in degrees, [play] where its scene stands. A finger on it pulls it down a little. */
@Composable
private fun Flag(kind: String, broad: Boolean, modifier: Modifier, down: () -> Float, lean: () -> Float, play: () -> Float, emblem: Dp, onClick: () -> Unit) = Dyed(gameDye(kind)) {
    val ink = Ui.dye.onCloth
    val dye = Ui.dye.cloth
    val touch = remember { MutableInteractionSource() }
    val held by touch.collectIsPressedAsState()
    val pull by animateFloatAsState(if (held) 1f else 0f, Motion.sag(Ui.still), label = "pull")
    val large = emblem >= 92.dp
    Box(
        modifier.graphicsLayer { transformOrigin = TransformOrigin(0.5f, 0f); rotationZ = lean(); translationY = 5.dp.toPx() * pull }.casts(FlagShape, Ui.dye) { part(down(), 0.9f, 1f) }.drawBehind {
            val k = down(); if (k <= 0f) return@drawBehind
            // Two loops hold it on the cord, and the lower hem has a fringe that lags behind the swing.
            for (u in listOf(loop(broad), 1 - loop(broad))) drawRoundRect(lerp(dye, Color.Black, 0.12f), Offset(size.width * u - 5.dp.toPx(), -14.dp.toPx()), Size(10.dp.toPx(), 20.dp.toPx()), CornerRadius(4.dp.toPx()))
            if (k >= 0.98f) {
                val b = CURVE.dp.toPx(); val lag = -lean() * 1.4.dp.toPx(); val n = if (broad) 31 else 15
                for (i in 0..n) {
                    val u = (i + 0.5f) / (n + 1); val y = size.height - b + 4 * b * u * (1 - u)
                    drawLine(dye, Offset(size.width * u, y - 2.dp.toPx()), Offset(size.width * u + lag, y + 7.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
                }
            }
        }.drawWithContent {
            val k = down()
            if (k >= 1f) return@drawWithContent drawContent()
            if (k <= 0f) return@drawWithContent
            val y = size.height * k; val r = (4 + 11 * (1 - k)).dp.toPx()
            clipRect(bottom = y) { this@drawWithContent.drawContent() }
            // What is not unrolled yet: a roll that gets thinner on its way down.
            drawRoundRect(lerp(dye, Color.Black, 0.28f), Offset(-3.dp.toPx(), y - r), Size(size.width + 6.dp.toPx(), 2 * r), CornerRadius(r))
            drawLine(lerp(dye, Color.White, 0.22f), Offset(4.dp.toPx(), y - r * 0.45f), Offset(size.width - 4.dp.toPx(), y - r * 0.45f), 1.5.dp.toPx(), StrokeCap.Round)
        }.shared("cloth/$kind", FlagShape, bounds = true).clip(FlagShape).cloth(dye)
            .clickable(touch, ripple(), role = Role.Button, onClickLabel = "Start ${gameName(kind)}", onClick = onClick).padding(start = 6.dp, top = 12.dp, end = 6.dp, bottom = 18.dp),
        Alignment.Center,
    ) {
        // The cloth is asked how wide it is, not the screen: beside the list on a tablet it is as narrow as on a small phone. Where the words have little room, the picture gives them some.
        if (broad) BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) { val tight = (maxWidth - emblem - 18.dp) / LocalDensity.current.fontScale < 190.dp; Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(if (tight) 12.dp else 18.dp), Alignment.CenterVertically) {
            Emblem(kind, if (tight) 80.dp else emblem, ink, dye, play)
            Column(Modifier.weight(1f)) {
                Whole(gameName(kind), Type.headline, color = ink) // a name is never cut: beside the picture it gets smaller
                Say(about(kind), Type.bodySmall, Modifier.padding(top = 2.dp, bottom = 6.dp), ink, 4)
                Say(crowd(kind), Type.caption, color = ink, lines = 1)
            }
        } } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Emblem(kind, emblem, ink, dye, play)
            Whole(gameName(kind), Type.title, Modifier.padding(top = if (large) 10.dp else 6.dp), ink)
            Say(crowd(kind), Type.caption, color = ink, lines = 1)
        }
    }
}
