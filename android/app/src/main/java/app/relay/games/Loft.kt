package app.relay.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.relay.ui.Dyed
import app.relay.ui.Film
import app.relay.ui.Motion
import app.relay.ui.Say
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
// The cord is drawn through the page from edge to edge; the cloths unroll from it one after the other, and each swings out once.
// Then each plays a short scene of its own game, one at a time, twice round. After that everything rests until the page is opened again.

private const val HANG = 1950 // the cord, the four cloths, and the last swing
private const val SCENE = 2300 // one game's scene
private const val PAUSE = 1500L // between two scenes
private const val BREEZE = 900 // back at this page: the cloths hang already and stir once
private const val CURVE = 12f // how far the lower hem hangs in the middle, in dp

internal fun part(x: Float, a: Float, b: Float) = ((x - a) / (b - a)).coerceIn(0f, 1f)

/** When the cloth with this number begins to unroll. */
private fun begins(n: Int) = 260f + n * 130f

/** How far a cloth leans, in degrees: one swing that dies away, every second cloth to the other side. */
private fun leans(ms: Float, from: Float, long: Float, n: Int, wide: Float): Float {
    val s = part(ms, from, from + long)
    return if (s <= 0f || s >= 1f) 0f else sin(s * PI.toFloat() * 3f) * wide * exp(-3f * s) * if (n % 2 == 0) 1f else -1f
}

@Composable
internal fun Loft(kinds: List<String>, columns: Int, high: Dp, onStart: (String) -> Unit) {
    val still = Ui.still
    val ink = Ui.c.ink
    var hung by rememberSaveable { mutableStateOf(false) } // only the first visit draws the cord
    val rise = remember { Animatable(if (still || hung) 1f else 0f) }
    val breeze = remember { Animatable(1f) }
    val scene = remember { Animatable(1f) }
    var actor by remember { mutableIntStateOf(-1) }
    LaunchedEffect(still) {
        if (still) { rise.snapTo(1f); scene.snapTo(1f); return@LaunchedEffect }
        if (hung) { breeze.snapTo(0f); breeze.animateTo(1f, tween(BREEZE, easing = LinearEasing)) } else rise.animateTo(1f, tween(HANG, easing = LinearEasing))
        hung = true
        repeat(2) { kinds.indices.forEach { i -> delay(PAUSE); actor = i; scene.snapTo(0f); scene.animateTo(1f, tween(SCENE, easing = LinearEasing)) } }
    }
    Column(Modifier.fillMaxWidth()) {
        kinds.chunked(columns).forEachIndexed { row, list ->
            fun top(i: Int) = if ((i + row) % 2 == 0) 20.dp else 42.dp
            Row(
                Modifier.fillMaxWidth().drawBehind {
                    val k = Film.glide.transform(part(rise.value * HANG, row * 160f, row * 160f + 560f))
                    if (k <= 0f) return@drawBehind
                    val side = 16.dp.toPx(); val gap = 12.dp.toPx(); val w = (size.width - 2 * side - gap * (columns - 1)) / columns
                    val out = 12.dp.toPx(); val over = 8.dp.toPx()
                    val p = Path()
                    p.moveTo(-out, top(0).toPx() - over * 2.4f)
                    var x = -out; var y = top(0).toPx() - over * 2.4f
                    for (i in 0 until columns) {
                        val at = top(i).toPx() - over; val a = side + i * (w + gap) + w * 0.2f; val b = a + w * 0.6f
                        p.cubicTo((x + a) / 2, y, (x + a) / 2, at, a, at)
                        p.quadraticTo((a + b) / 2, at + 3.dp.toPx(), b, at) // its own weight pulls the cord down a little
                        x = b; y = at
                    }
                    val end = y - over
                    p.cubicTo((x + size.width) / 2, y, (x + size.width) / 2, end, size.width + out, end)
                    if (k >= 1f) cord(p, ink, 4.dp.toPx())
                    else {
                        // The second row is drawn from the right: it is the same cord coming back.
                        val m = PathMeasure().apply { setPath(p, false) }; val part = Path()
                        if (row % 2 == 0) m.getSegment(0f, m.length * k, part, true) else m.getSegment(m.length * (1 - k), m.length, part, true)
                        cord(part, ink, 4.dp.toPx())
                    }
                }.padding(horizontal = 16.dp).padding(bottom = 12.dp),
                Arrangement.spacedBy(12.dp),
            ) {
                list.forEachIndexed { i, kind ->
                    val n = row * columns + i
                    Flag(
                        kind, Modifier.weight(1f).padding(top = top(i)).height(high),
                        { out3(part(rise.value * HANG, begins(n), begins(n) + 560f)) },
                        { leans(rise.value * HANG, begins(n) + 380f, 1150f, n, 2.8f) + leans(breeze.value * BREEZE, n * 60f, 700f, n, 1.6f) },
                        { if (actor == n) scene.value else 1f }, if (high < 200.dp) 74.dp else 92.dp,
                    ) { onStart(kind) }
                }
            }
        }
    }
}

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
private fun Flag(kind: String, modifier: Modifier, down: () -> Float, lean: () -> Float, play: () -> Float, emblem: Dp, onClick: () -> Unit) = Dyed(gameDye(kind)) {
    val ink = Ui.dye.onCloth
    val dye = Ui.dye.cloth
    val touch = remember { MutableInteractionSource() }
    val held by touch.collectIsPressedAsState()
    val pull by animateFloatAsState(if (held) 1f else 0f, Motion.sag(Ui.still), label = "pull")
    Column(
        modifier.graphicsLayer { transformOrigin = TransformOrigin(0.5f, 0f); rotationZ = lean(); translationY = 5.dp.toPx() * pull }.drawBehind {
            val k = down(); if (k <= 0f) return@drawBehind
            // Two loops hold it on the cord, and the lower hem has a fringe that lags behind the swing.
            for (u in listOf(0.2f, 0.8f)) drawRoundRect(lerp(dye, Color.Black, 0.12f), Offset(size.width * u - 5.dp.toPx(), -14.dp.toPx()), Size(10.dp.toPx(), 20.dp.toPx()), CornerRadius(4.dp.toPx()))
            if (k >= 0.98f) {
                val b = CURVE.dp.toPx(); val lag = -lean() * 1.4.dp.toPx(); val n = 15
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
        Arrangement.Center, Alignment.CenterHorizontally,
    ) {
        Emblem(kind, emblem, ink, dye, play)
        Say(gameName(kind), Type.title, Modifier.padding(top = if (emblem < 92.dp) 6.dp else 10.dp), ink, 1)
        Say(crowd(kind), Type.caption, color = ink, lines = 1)
    }
}
