package app.relay.worlds

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import app.relay.core.AtlasCard
import app.relay.ui.Palette
import app.relay.ui.Ui
import kotlin.math.cos
import kotlin.math.sin

/** What is sewn on the strip above a card: by its sort, and for buildings and realms by the part of the world. It tells of no certain building; a picture of that is not claimed. */
internal enum class AtlasMotif { TOWER, STUPA, PAGODA, DOME, COLUMNS, PYRAMID, STEPS, BOAT, SHIP, CARAVAN, SCROLL, WHEEL, STARS, BANNERS, LAMP;
    companion object {
        fun of(c: AtlasCard): AtlasMotif = when (c.kind) {
            'B', 'R' -> when (c.region) { "ta" -> TOWER; "in" -> STUPA; "cn" -> PAGODA; "se" -> if (c.kind == 'B') STEPS else PAGODA; "me" -> DOME; "af" -> if (c.year < 400) PYRAMID else DOME; "am" -> STEPS; "oc" -> BOAT; else -> COLUMNS }
            'T' -> if (c.region == "oc") BOAT else if (c.region == "me" || c.region == "cn") CARAVAN else SHIP
            'W' -> SCROLL; 'I' -> if (c.id.length % 2 == 0) WHEEL else STARS; 'P' -> LAMP; else -> BANNERS
        }
    }
}

/** A strip of cloth with a scene on it. It moves as long as it is seen, and not at all where less movement is wanted. */
@Composable
internal fun AtlasScene(c: AtlasCard, modifier: Modifier = Modifier) {
    val p = Ui.c; val still = Ui.still; var t by remember(c) { mutableFloatStateOf(0f) }; val path = remember { Path() }; val m = remember(c) { AtlasMotif.of(c) }
    LaunchedEffect(c, still) { if (!still) { var last = withFrameNanos { it }; while (true) withFrameNanos { n -> t += ((n - last) / 1e9f).coerceIn(0f, 0.1f); last = n } } }
    Canvas(modifier.fillMaxWidth().height(84.dp).clipToBounds()) { scene(m, c.id.hashCode(), p.dyes[dyeFor(c.kind)].cloth, p, path, t) }
}

private fun DrawScope.scene(m: AtlasMotif, seed: Int, cloth: Color, p: Palette, path: Path, t: Float) {
    val w = size.width; val h = size.height; val dp = density; val night = Math.floorMod(seed, 3) == 0 || m == AtlasMotif.STARS; val light = Color.White
    val sky = if (night) lerp(cloth, Color.Black, 0.55f) else cloth; val far = lerp(sky, light, 0.16f); val near = lerp(sky, Color.Black, 0.30f); val thread = lerp(sky, light, 0.78f)
    drawRect(Brush.verticalGradient(listOf(sky, lerp(sky, light, if (night) 0.10f else 0.26f))))
    val sunX = w * (0.16f + 0.68f * (Math.floorMod(seed / 7, 100) / 100f)); val sun = Offset(sunX, h * 0.34f)
    if (night) for (i in 0 until 26) { val a = 0.3f + 0.35f * sin(t * 1.3f + i * 1.7f); drawCircle(light, 0.9f * dp, Offset(((i * 7919 + seed and 0xFFFF) % 1000) / 1000f * w, ((i * 104729) % 997) / 997f * h * 0.7f), alpha = a.coerceAtLeast(0.1f)) }
    drawCircle(light, 11f * dp, sun, alpha = if (night) 0.75f else 0.9f); for (i in 1..3) drawCircle(light, (11f + i * 7f + sin(t * 0.8f + i) * 1.2f) * dp, sun, alpha = 0.16f / i, style = Stroke(1.4f * dp))
    if (night) drawCircle(sky, 9.5f * dp, sun + Offset(4.5f * dp, -2.5f * dp))
    hill(path, w, h, h * 0.70f, 7f * dp, t * 0.05f + seed % 7, far); val ground = h * 0.86f; val sea = m == AtlasMotif.SHIP || m == AtlasMotif.BOAT
    val mid = if (sunX > w / 2) w * 0.32f else w * 0.68f; val u = h * 0.86f / 74f // one unit of the drawings below; they are 74 high at most
    if (sea) { for (i in 0..2) wave(path, w, h, ground - (8f - i * 6f) * dp, 3.2f * dp, t * (0.5f + 0.25f * i) + i * 2f, lerp(far, near, i / 2f)); val rock = sin(t * 0.9f) * 1.6f * dp; (if (m == AtlasMotif.SHIP) ::ship else ::boat).let { it(this, path, mid, ground - 5f * dp + rock, u, near, thread, t) }; wave(path, w, h, ground + 3f * dp, 2.6f * dp, t * 1.1f, near) }
    else { hill(path, w, h, ground, 2.5f * dp, 1f, near)
        when (m) {
            AtlasMotif.TOWER -> { for (i in 0 until 8) { val a = (25f - 2.4f * i) * u; val y = ground - (8f + 6.6f * i) * u; box(mid, y, a, 6f * u, near); line(mid - a, y, mid + a, y, thread, 1f * dp); for (k in -3..3) drawCircle(thread, 0.8f * dp, Offset(mid + k * a / 4f, y - 3f * u), alpha = 0.7f) }; box(mid, ground, 25f * u, 9f * u, near); box(mid, ground, 4f * u, 7f * u, sky); for (k in -1..1) line(mid + k * 4f * u, ground - 61f * u, mid + k * 4f * u, ground - 66f * u, thread, 1.6f * dp) }
            AtlasMotif.STUPA -> { box(mid, ground, 34f * u, 6f * u, near); drawArc(near, 180f, 180f, true, Offset(mid - 27f * u, ground - 33f * u), Size(54f * u, 54f * u)); drawArc(thread, 190f, 160f, false, Offset(mid - 23f * u, ground - 29f * u), Size(46f * u, 46f * u), style = Stroke(1f * dp)); box(mid, ground - 32f * u, 6f * u, 5f * u, near); line(mid, ground - 36f * u, mid, ground - 54f * u, thread, 1.4f * dp); for (i in 0..2) line(mid - (7f - 2 * i) * u, ground - (41f + 5 * i) * u, mid + (7f - 2 * i) * u, ground - (41f + 5 * i) * u, thread, 1.6f * dp) }
            AtlasMotif.PAGODA -> { for (i in 0 until 5) { val a = (26f - 3.8f * i) * u; val y = ground - 11.5f * i * u; box(mid, y, a * 0.6f, 9f * u, near); path.rewind(); path.moveTo(mid - a, y - 8f * u); path.quadraticTo(mid - a * 0.5f, y - 10f * u, mid - a * 0.35f, y - 14f * u); path.lineTo(mid + a * 0.35f, y - 14f * u); path.quadraticTo(mid + a * 0.5f, y - 10f * u, mid + a, y - 8f * u); path.close(); drawPath(path, near); line(mid - a * 0.9f, y - 8f * u, mid + a * 0.9f, y - 8f * u, thread, 1f * dp) }; line(mid, ground - 59f * u, mid, ground - 68f * u, thread, 1.6f * dp) }
            AtlasMotif.DOME -> { box(mid, ground, 30f * u, 20f * u, near); path.rewind(); path.moveTo(mid - 17f * u, ground - 20f * u); path.cubicTo(mid - 23f * u, ground - 38f * u, mid - 6f * u, ground - 42f * u, mid, ground - 53f * u); path.cubicTo(mid + 6f * u, ground - 42f * u, mid + 23f * u, ground - 38f * u, mid + 17f * u, ground - 20f * u); drawPath(path, near); drawPath(path, thread, style = Stroke(1f * dp)); for (s in listOf(-1, 1)) { box(mid + s * 38f * u, ground, 3f * u, 46f * u, near); drawCircle(near, 4.4f * u, Offset(mid + s * 38f * u, ground - 47f * u)); line(mid + s * 38f * u - 4f * u, ground - 34f * u, mid + s * 38f * u + 4f * u, ground - 34f * u, thread, 1f * dp) }; drawArc(sky, 180f, 180f, true, Offset(mid - 6f * u, ground - 16f * u), Size(12f * u, 12f * u)); box(mid, ground, 6f * u, 10f * u, sky) }
            AtlasMotif.COLUMNS -> { box(mid, ground, 38f * u, 4f * u, near); for (i in -3..3) { box(mid + i * 10f * u, ground - 4f * u, 2.6f * u, 26f * u, near); line(mid + i * 10f * u, ground - 6f * u, mid + i * 10f * u, ground - 28f * u, thread, 0.8f * dp) }; box(mid, ground - 30f * u, 37f * u, 4f * u, near); path.rewind(); path.moveTo(mid - 38f * u, ground - 34f * u); path.lineTo(mid, ground - 50f * u); path.lineTo(mid + 38f * u, ground - 34f * u); path.close(); drawPath(path, near); line(mid - 28f * u, ground - 36f * u, mid + 28f * u, ground - 36f * u, thread, 1f * dp) }
            AtlasMotif.PYRAMID -> for ((x, s) in listOf(-34f to 30f, 30f to 38f, -2f to 52f)) { path.rewind(); path.moveTo(mid + (x - s * 0.82f) * u, ground); path.lineTo(mid + x * u, ground - s * u); path.lineTo(mid + (x + s * 0.82f) * u, ground); path.close(); drawPath(path, lerp(near, far, 0.25f)); path.rewind(); path.moveTo(mid + x * u, ground - s * u); path.lineTo(mid + (x + s * 0.82f) * u, ground); path.lineTo(mid + (x + s * 0.16f) * u, ground); path.close(); drawPath(path, near) }
            AtlasMotif.STEPS -> { for (i in 0 until 6) { val a = (36f - 5f * i) * u; val y = ground - 8f * i * u; box(mid, y, a, 8f * u, near); line(mid - a, y - 8f * u, mid + a, y - 8f * u, thread, 1f * dp) }; box(mid, ground - 48f * u, 8f * u, 9f * u, near); for (i in 0 until 12) line(mid - 4f * u, ground - 4f * i * u, mid + 4f * u, ground - 4f * i * u, sky, 1.2f * dp) }
            AtlasMotif.CARAVAN -> for (i in 0..3) { val x = ((i * 0.27f + t * 0.012f) % 1.15f - 0.08f) * w; val y = ground + sin(t * 2.2f + i) * 0.8f * dp; camel(path, x, y, u * 0.62f, near, thread, t + i) }
            AtlasMotif.SCROLL -> { box(mid, ground - 8f * u, 40f * u, 34f * u, thread); for (s in listOf(-1, 1)) { box(mid + s * 41f * u, ground - 5f * u, 3.4f * u, 40f * u, near) }; for (i in 0 until 5) { val long = 30f * (0.62f + 0.38f * sin(seed + i * 2.1f).let { it * it }); val come = ((t * 0.35f - i * 0.16f).coerceIn(0f, 1f)).let { if (t == 0f) 1f else it }; line(mid - 30f * u, ground - (36f - 6f * i) * u, mid - 30f * u + 2 * long * u * come, ground - (36f - 6f * i) * u, near, 1.5f * dp) } }
            AtlasMotif.WHEEL -> { val at = Offset(mid, ground - 30f * u); val r = 26f * u; drawCircle(near, r, at, style = Stroke(5f * u)); drawCircle(thread, r, at, style = Stroke(1f * dp)); drawCircle(near, 5f * u, at); for (i in 0 until 12) { val a = t * 0.25f + i * 0.5236f; drawLine(near, at, at + Offset(cos(a), sin(a)) * r, 2f * u); drawCircle(thread, 1f * dp, at + Offset(cos(a), sin(a)) * r) } }
            AtlasMotif.STARS -> { val x = floatArrayOf(-38f, -22f, -4f, 10f, 26f, 40f); val y = floatArrayOf(30f, 48f, 38f, 56f, 44f, 60f); for (i in 0 until 5) drawLine(thread, Offset(mid + x[i] * u, ground - y[i] * u), Offset(mid + x[i + 1] * u, ground - y[i + 1] * u), 0.9f * dp, alpha = 0.6f); for (i in 0..5) drawCircle(light, (2f + 0.6f * sin(t * 1.5f + i)) * dp, Offset(mid + x[i] * u, ground - y[i] * u)); line(mid - 3f * u, ground, mid + 3f * u, ground - 20f * u, near, 3f * dp) }
            AtlasMotif.BANNERS -> for (i in -2..2) { val x = mid + i * 17f * u; val high = (52f - 6f * kotlin.math.abs(i)) * u; line(x, ground, x, ground - high, near, 1.8f * dp); path.rewind(); path.moveTo(x, ground - high); for (k in 1..8) path.lineTo(x + k * 1.7f * u, ground - high + sin(t * 3f - k * 0.7f + i) * k * 0.22f * u); for (k in 8 downTo 0) path.lineTo(x + k * 1.7f * u, ground - high + 13f * u + sin(t * 3f - k * 0.7f + i) * k * 0.22f * u); path.close(); drawPath(path, if (i % 2 == 0) thread else near) }
            AtlasMotif.LAMP -> { box(mid, ground, 15f * u, 4f * u, near); box(mid, ground - 4f * u, 2.4f * u, 30f * u, near); drawArc(near, 0f, 180f, true, Offset(mid - 17f * u, ground - 44f * u), Size(34f * u, 20f * u)); for (i in -1..1) { val f = 1f + 0.14f * sin(t * 7f + i * 2f); val x = mid + i * 11f * u; val y = ground - 35f * u; drawCircle(light, 9f * u * f, Offset(x, y - 5f * u), alpha = 0.14f); path.rewind(); path.moveTo(x, y - 14f * u * f); path.quadraticTo(x + 5f * u, y - 3f * u, x, y); path.quadraticTo(x - 5f * u, y - 3f * u, x, y - 14f * u * f); drawPath(path, thread) } }
            else -> {}
        } }
    // The hem: this strip is cloth.
    var x = 3f * dp; while (x < w) { drawLine(thread, Offset(x, h - 2.5f * dp), Offset(x + 5f * dp, h - 2.5f * dp), 1.2f * dp, StrokeCap.Round, alpha = 0.55f); x += 9f * dp }
}
private fun DrawScope.box(mid: Float, low: Float, half: Float, high: Float, c: Color) = drawRect(c, Offset(mid - half, low - high), Size(2 * half, high))
private fun DrawScope.line(x0: Float, y0: Float, x1: Float, y1: Float, c: Color, wide: Float) = drawLine(c, Offset(x0, y0), Offset(x1, y1), wide, StrokeCap.Round)
private fun DrawScope.hill(path: Path, w: Float, h: Float, y: Float, up: Float, at: Float, c: Color) { path.rewind(); path.moveTo(0f, h); for (i in 0..24) path.lineTo(w * i / 24, y - up * (sin(i * 0.42f + at) + 0.5f * sin(i * 0.93f + at * 2))); path.lineTo(w, h); path.close(); drawPath(path, c) }
private fun DrawScope.wave(path: Path, w: Float, h: Float, y: Float, up: Float, at: Float, c: Color) { path.rewind(); path.moveTo(0f, h); for (i in 0..40) path.lineTo(w * i / 40, y + up * sin(i * 0.8f + at)); path.lineTo(w, h); path.close(); drawPath(path, c) }
private fun ship(s: DrawScope, path: Path, x: Float, y: Float, u: Float, near: Color, thread: Color, t: Float) = with(s) {
    path.rewind(); path.moveTo(x - 34f * u, y - 12f * u); path.quadraticTo(x, y + 8f * u, x + 36f * u, y - 16f * u); path.lineTo(x + 24f * u, y + 2f * u); path.lineTo(x - 22f * u, y + 2f * u); path.close(); drawPath(path, near)
    val full = 3f * u * sin(t * 0.9f); for ((m, high) in listOf(-10f to 42f, 12f to 50f)) { line(x + m * u, y - 4f * u, x + m * u, y - high * u, near, 1.6f * density); path.rewind(); path.moveTo(x + m * u, y - high * u); path.quadraticTo(x + (m + 17f) * u + full, y - high * 0.62f * u, x + m * u, y - 14f * u); path.close(); drawPath(path, thread) } }
private fun boat(s: DrawScope, path: Path, x: Float, y: Float, u: Float, near: Color, thread: Color, t: Float) = with(s) {
    for (d in listOf(0f, 9f)) { path.rewind(); path.moveTo(x - 30f * u, y - (9f + d) * u); path.quadraticTo(x, y + (5f - d) * u, x + 30f * u, y - (11f + d) * u); path.quadraticTo(x, y - (1f + d) * u, x - 30f * u, y - (9f + d) * u); drawPath(path, near) }
    line(x, y - 4f * u, x, y - 46f * u, near, 1.6f * density); path.rewind(); path.moveTo(x, y - 6f * u); path.quadraticTo(x + (26f + 3f * sin(t)) * u, y - 24f * u, x + 20f * u, y - 48f * u); path.quadraticTo(x + 8f * u, y - 30f * u, x, y - 6f * u); drawPath(path, thread) }
private fun DrawScope.camel(path: Path, x: Float, y: Float, u: Float, near: Color, thread: Color, t: Float) {
    for (i in 0..3) line(x + (-14f + i * 9f) * u, y - 20f * u, x + (-14f + i * 9f + 2.6f * sin(t * 2.2f + i * 1.6f)) * u, y, near, 2.6f * u)
    path.rewind(); path.moveTo(x - 20f * u, y - 18f * u); path.quadraticTo(x - 16f * u, y - 32f * u, x - 6f * u, y - 30f * u); path.quadraticTo(x - 1f * u, y - 48f * u, x + 6f * u, y - 30f * u); path.quadraticTo(x + 18f * u, y - 30f * u, x + 20f * u, y - 24f * u); path.quadraticTo(x + 26f * u, y - 22f * u, x + 27f * u, y - 42f * u); path.lineTo(x + 38f * u, y - 42f * u); path.lineTo(x + 37f * u, y - 37f * u); path.lineTo(x + 31f * u, y - 37f * u); path.quadraticTo(x + 30f * u, y - 16f * u, x + 16f * u, y - 16f * u); path.close(); drawPath(path, near); box(x, y - 22f * u, 7f * u, 9f * u, thread) }
