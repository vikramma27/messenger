package app.relay.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// ---- pictures and voices as cloth and yarn

/** The message around this part comes just now, before the eyes of the reader. */
internal val LocalComes = staticCompositionLocalOf { false }

/** A picture that is loaded: first coarse, as squares of thick yarn; when it is there the fine one is woven over it from the top, row by row. */
@Composable
internal fun Loomed(small: ImageBitmap?, big: ImageBitmap?, modifier: Modifier, scale: ContentScale) = Box(modifier.clipToBounds()) {
    val fine = remember { Animatable(if (big != null) 1f else 0f) } // one that is known already just stands
    LaunchedEffect(big != null) { if (big != null && fine.value < 1f) fine.animateTo(1f, tween(620, easing = LinearEasing)) }
    if (small != null) Image(small, null, Modifier.fillMaxSize().drawWithContent { if (fine.value < 1f) { drawContent(); coarse() } }, contentScale = scale, filterQuality = FilterQuality.None)
    if (big != null) Image(big, null, Modifier.fillMaxSize().drawWithContent {
        val v = fine.value
        if (v >= 1f) return@drawWithContent drawContent()
        val n = 12; val b = size.height / n; val q = v * n; val r = q.toInt(); val u = q - r; val right = r % 2 == 0
        clipRect(0f, 0f, size.width, r * b) { this@drawWithContent.drawContent() }
        clipRect(if (right) 0f else size.width * (1 - u), r * b, if (right) size.width * u else size.width, (r + 1) * b) { this@drawWithContent.drawContent() }
        val x = size.width * if (right) u else 1 - u; val y = (r + 0.5f) * b
        drawLine(Color.White, Offset(0f, r * b), Offset(size.width, r * b), 2.dp.toPx(), alpha = 0.55f)
        boat(Offset(x, y), if (right) 90f else -90f, 22.dp.toPx(), Color(0xFFF4EDE0), Color(0xFF8B4A2B), Color(0xFF3A2A1E))
    }, contentScale = scale)
}
private fun DrawScope.coarse() {
    val step = 13.dp.toPx(); val nx = (size.width / step).toInt() + 1; val ny = (size.height / step).toInt() + 1
    for (i in 0..nx) drawLine(Color.Black, Offset(i * step, 0f), Offset(i * step, size.height), 1.6.dp.toPx(), alpha = 0.16f)
    for (i in 0..ny) { drawLine(Color.Black, Offset(0f, i * step), Offset(size.width, i * step), 1.6.dp.toPx(), alpha = 0.16f); drawLine(Color.White, Offset(0f, i * step + 2.dp.toPx()), Offset(size.width, i * step + 2.dp.toPx()), 1.dp.toPx(), alpha = 0.16f) }
}

/** A picture in the hand: it tips the way the finger pulls it, as a card held at one corner, and stands up out of its bubble when it is opened. */
internal fun Modifier.hangsLoose(f: Frame, comes: () -> Float) = graphicsLayer {
    val v = comes(); val k = 1.9f * sin(PI.toFloat() * v.coerceIn(0f, 1f)) * (1f - v); val w = size.width.coerceAtLeast(1f); val h = size.height.coerceAtLeast(1f)
    rotationX = 30f * k - (f.pull.y / h * 46f).coerceIn(-32f, 32f)
    rotationY = (f.pull.x / w * 52f).coerceIn(-34f, 34f); rotationZ = (f.pull.x / w * 15f).coerceIn(-12f, 12f); cameraDistance = 7f
}

/** A voice that comes just now: the ball rolls over the message and leaves its yarn behind. */
@Composable
internal fun Modifier.unwinds(yarn: Color, eye: Color): Modifier {
    if (!LocalComes.current || Ui.still) return this
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(300); p.animateTo(1f, tween(640, easing = LinearEasing)) }
    return drawWithContent {
        val v = p.value
        if (v >= 1f) return@drawWithContent drawContent()
        val x = size.width * gentle(v)
        clipRect(-20.dp.toPx(), 0f, x, size.height) { this@drawWithContent.drawContent() }
        val r = 17.dp.toPx() * sqrt(1f - 0.93f * v); val m = Offset(x + r * 0.3f, size.height - r)
        drawCircle(Color.Black, r, m + Offset(2.dp.toPx(), 3.dp.toPx()), 0.2f); drawCircle(yarn, r, m)
        rotate(x / r * 57.3f, m) { for (i in 0..5) { val a = i / 6f * PI.toFloat(); val c = Offset(cos(a), sin(a)) * r * 0.86f; drawLine(eye, m - c + Offset(c.y, -c.x) * 0.35f, m + c + Offset(c.y, -c.x) * 0.35f, 1.4.dp.toPx(), StrokeCap.Round, alpha = 0.7f) } }
    }
}
