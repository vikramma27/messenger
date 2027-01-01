package app.relay.worlds

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.relay.ui.Glyph
import app.relay.ui.Night
import app.relay.ui.OnBlack
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Type
import app.relay.ui.Ui
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** What a scene is drawn with; made once and used for every picture of it. */
internal class SceneKit(dp: Float) {
    val art = SkyArt.of(dp); val path = Path(); val land = Path()
    val seam = Stroke(1.8f * dp, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6 * dp, 5 * dp)))
    val coast = Stroke(3 * dp, cap = StrokeCap.Round); val thread = Stroke(1.7f * dp, cap = StrokeCap.Round); val stem = Stroke(2.2f * dp, cap = StrokeCap.Round)
}

private const val ROUND = (2 * PI).toFloat()

/** A cloth one steps through into a world. [t]: 0 to 1 and again from the beginning; every movement fits into it a whole number of times. */
@Composable
internal fun WorldGate(title: String, note: String, @DrawableRes icon: Int, dye: Int, modifier: Modifier, t: () -> Float, scene: DrawScope.(SceneKit, Float) -> Unit, onOpen: () -> Unit) = OnBlack {
    val dp = LocalDensity.current.density; val kit = remember(dp) { SceneKit(dp) }; val low = lerp(Night.vault, Night.dyes[dye].cloth, 0.3f)
    val shade = remember(dye) { Brush.verticalGradient(0f to low.copy(alpha = 0f), 0.45f to low.copy(alpha = 0.72f), 1f to low.copy(alpha = 0.95f)) }
    Box(modifier.fillMaxWidth().clip(Shape.l).border(1.dp, Night.dyes[dye].solid.copy(alpha = 0.45f), Shape.l).clickable(role = Role.Button, onClickLabel = "Open", onClick = onOpen).heightIn(min = 196.dp), Alignment.BottomStart) {
        Canvas(Modifier.matchParentSize()) { kit.art.ground(drawContext.canvas.nativeCanvas, size.width, size.height); drawRect(Night.dyes[dye].cloth, alpha = 0.35f); scene(kit, t()) }
        Box(Modifier.matchParentSize()) { Canvas(Modifier.matchParentSize().padding(top = 84.dp)) { drawRect(shade) } }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 120.dp, bottom = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Glyph(icon, tint = Night.dyes[dye].solid)
            Column(Modifier.weight(1f)) { Say(title, Type.title); Say(note, Type.bodySmall, color = Ui.c.text2) }
        }
    }
}

/** A small door: the scene, and only its name. */
@Composable
internal fun WorldDoor(title: String, dye: Int, modifier: Modifier, t: () -> Float, scene: DrawScope.(SceneKit, Float) -> Unit, onOpen: () -> Unit) = OnBlack {
    val dp = LocalDensity.current.density; val kit = remember(dp) { SceneKit(dp) }; val low = lerp(Night.vault, Night.dyes[dye].cloth, 0.3f)
    val shade = remember(dye) { Brush.verticalGradient(0.35f to low.copy(alpha = 0f), 0.75f to low.copy(alpha = 0.86f), 1f to low.copy(alpha = 0.96f)) }
    Box(modifier.clip(Shape.l).border(1.dp, Night.dyes[dye].solid.copy(alpha = 0.45f), Shape.l).clickable(role = Role.Button, onClickLabel = "Open", onClick = onOpen).heightIn(min = 148.dp), Alignment.BottomStart) {
        Canvas(Modifier.matchParentSize()) { kit.art.ground(drawContext.canvas.nativeCanvas, size.width, size.height); drawRect(Night.dyes[dye].cloth, alpha = 0.35f); scene(kit, t()); drawRect(shade) }
        Say(title, Type.titleSmall, Modifier.padding(start = 10.dp, end = 8.dp, top = 96.dp, bottom = 10.dp), lines = 2)
    }
}

/** A star with its planets on their threads. */
internal fun DrawScope.skyScene(k: SceneKit, t: Float) {
    val c = drawContext.canvas.nativeCanvas; val a = k.art; val dp = a.dp; val x = size.width * 0.5f; val y = 78 * dp; val p = a.line
    for (i in 0 until 40) { val sx = ((i * 7919) % 1000) / 1000f * size.width; val sy = ((i * 104729) % 997) / 997f * size.height; p.color = a.words; p.alpha = (70 + 50 * sin(ROUND * (3 * t + i * 0.37f))).toInt(); p.strokeWidth = 1.4f * dp; c.drawPoint(sx, sy, p) }
    a.glow(c, x, y, 78 * dp, 1, 0.55f)
    for (i in 0..3) {
        val r = (34 + 27 * i) * dp; val turns = turnsOf(i); val w = ROUND * (turns * t + 0.13f + i * 0.29f); val dye = 4 + (i * 3) % 4
        p.strokeWidth = (1.9f - 0.2f * i) * dp; p.color = a.light[dye]
        for (q in 0 until 9) { p.alpha = 205 - 21 * q; a.arc(c, x, y, r, w * SkyArt.TURN - (q + 1) * 26f, 26f, p) }
        val px = x + cos(w) * r; val py = y + sin(w) * r; val s = (4.6f + 1.5f * ((i * 2) % 3)) * dp
        a.glow(c, px, py, s * 2.3f, dye, 0.3f); a.ball(c, px, py, s, dye, w * 90f, false); a.dusk(c, px, py, s, w * SkyArt.TURN + 180f)
    }
    a.ball(c, x, y, 15 * dp, 1, t * 360f, true)
}
private fun turnsOf(i: Int) = when (i) { 0 -> 9; 1 -> 6; 2 -> 4; else -> 3 }

/** A meadow at dusk: stems in the wind, knots as flowers, two that graze and one that waits. */
internal fun DrawScope.gardenScene(k: SceneKit, t: Float) {
    val dp = k.art.dp; val w = size.width; val h = size.height; val moss = Night.dyes[2].solid
    k.art.glow(drawContext.canvas.nativeCanvas, w * 0.8f, 40 * dp, 56 * dp, 1, 0.5f); drawCircle(lerp(Night.dyes[1].solid, Color.White, 0.5f), 13 * dp, Offset(w * 0.8f, 40 * dp))
    for (hill in 0..2) {
        val top = (78 + 22 * hill) * dp; val color = lerp(Night.vault, moss, 0.24f + 0.12f * hill); fun y(x: Float) = top + 10 * dp * sin(x / w * (4.2f + hill) + hill * 2f)
        k.path.rewind(); k.path.moveTo(0f, h); var x = 0f; while (x <= w + 12 * dp) { k.path.lineTo(x, y(x)); x += 12 * dp }; k.path.lineTo(w + 12 * dp, h); k.path.close(); drawPath(k.path, color)
        for (row in 0..4) { k.path.rewind(); k.path.moveTo(0f, y(0f) + row * 6 * dp); x = 12 * dp; while (x <= w + 12 * dp) { k.path.lineTo(x, y(x) + row * 6 * dp); x += 12 * dp }; drawPath(k.path, moss, 0.30f - 0.05f * row, k.seam) }
        val many = (w / (24 * dp)).toInt()
        for (i in 0 until many) {
            val sx = (i + 0.3f + 0.5f * ((i * 37 + hill * 11) % 10) / 10f) * w / many; val sy = y(sx) + 3 * dp; val tall = (13 + (i * 53 + hill * 29) % 17) * dp * (0.75f + 0.2f * hill); val wind = 5 * dp * sin(ROUND * (4 * t + sx / w)) + 2 * dp * sin(ROUND * (11 * t + i * 0.31f))
            k.path.rewind(); k.path.moveTo(sx, sy); k.path.quadraticTo(sx, sy - tall * 0.6f, sx + wind, sy - tall); drawPath(k.path, lerp(moss, Color.White, 0.10f * hill), 0.9f, k.stem)
            if ((i + hill) % 3 == 0) { val d = Night.dyes[flowerDye(i + hill)].solid; val at = Offset(sx + wind, sy - tall); drawCircle(d, 3.9f * dp, at); drawCircle(Night.vault, 1.3f * dp, at) }
        }
        if (hill == 1) for (g in 0..1) { val go = (0.22f + g * 0.34f + 0.10f * sin(ROUND * (t + g * 0.4f))) * w; walker(go, y(go) - 6 * dp, 7.5f * dp, Night.dyes[3].solid, if (cos(ROUND * (t + g * 0.4f)) > 0) 1f else -1f, sin(ROUND * 40 * t + g) * 2 * dp) }
        if (hill == 2) { val go = (0.80f + 0.05f * sin(ROUND * 2 * t)) * w; walker(go, y(go) - 7 * dp, 9 * dp, Night.dyes[0].solid, -1f, sin(ROUND * 20 * t) * 2 * dp) }
    }
}
private fun flowerDye(i: Int) = when (i % 4) { 0 -> 7; 1 -> 1; 2 -> 6; else -> 0 }
private fun DrawScope.walker(x: Float, y: Float, r: Float, color: Color, to: Float, gait: Float) {
    for (l in -1..1 step 2) { drawLine(color, Offset(x + l * r * 0.6f, y), Offset(x + l * r * 0.6f + gait * l, y + r * 1.4f), r * 0.24f, StrokeCap.Round) }
    drawOval(color, Offset(x - r * 1.15f, y - r * 0.75f), androidx.compose.ui.geometry.Size(r * 2.3f, r * 1.5f)); drawCircle(lerp(color, Color.White, 0.2f), r * 0.55f, Offset(x + to * r * 1.25f, y - r * 0.55f)); drawCircle(Night.vault, r * 0.13f, Offset(x + to * r * 1.4f, y - r * 0.62f))
}

/** A land of patches whose seams wander with the years, and a way that is being stitched. */
internal fun DrawScope.atlasScene(k: SceneKit, t: Float) {
    val dp = k.art.dp; val w = size.width; val mid = Offset(w * 0.5f, 86 * dp); val wide = w * 0.44f; val high = 74 * dp; val p = k.land; p.rewind()
    for (i in 0..72) { val a = i * ROUND / 72; val r = 1f + 0.11f * sin(3 * a + 0.6f) + 0.07f * sin(7 * a + 2f) + 0.035f * sin(13 * a); val x = mid.x + cos(a) * r * wide; val y = mid.y + sin(a) * r * high; if (i == 0) p.moveTo(x, y) else p.lineTo(x, y) }; p.close()
    for (i in 1..9) drawLine(Night.dyes[4].solid, Offset(0f, i * 24 * dp), Offset(w, i * 24 * dp), dp, alpha = 0.13f)
    for (ring in 3 downTo 1) drawPath(p, Night.dyes[4].solid, 0.12f, if (ring == 1) k.coast else if (ring == 2) k.stem else k.seam)
    clipPath(p) {
        drawRect(lerp(Night.vault, Night.dyes[1].solid, 0.62f))
        for (r in 1..5) {
            val at = -1.05f + r * 0.36f + 0.09f * sin(ROUND * (t + r * 0.23f)); val c = lerp(Night.vault, Night.dyes[patchDye(r)].solid, 0.62f); val q = k.path; q.rewind()
            for (s in 0..14) { val v = -1.3f + s * 2.6f / 14; val u = at + 0.10f * sin(v * 4 + r * 1.7f + 0.8f * sin(ROUND * (t + r * 0.11f))) + 0.12f * v; val x = mid.x + u * wide; val y = mid.y + v * high; if (s == 0) q.moveTo(x, y) else q.lineTo(x, y) }
            q.lineTo(w + 9 * dp, mid.y + 1.3f * high); q.lineTo(w + 9 * dp, mid.y - 1.3f * high); q.close(); drawPath(q, c); drawPath(q, lerp(Night.dyes[patchDye(r)].solid, Color.White, 0.55f), 0.8f, k.seam)
        }
        for (i in 0..8) { val u = -0.8f + 0.2f * i; val v = 0.55f * sin(i * 2.4f); val o = Offset(mid.x + u * wide, mid.y + v * high); drawCircle(Night.vault, 3.6f * dp, o); drawCircle(Night.text, 2.3f * dp, o) }
    }
    drawPath(p, Night.text, 0.75f, k.thread)
    val q = k.path; q.rewind(); val go = 0.5f - 0.5f * cos(ROUND * 2 * t + 2.2f); var x = 0f; var y = 0f
    for (s in 0..(40 * go).toInt()) { val u = s / 40f; x = mid.x + (-0.6f + 1.2f * u) * wide; y = mid.y + (0.35f * sin(u * 6f) - 0.1f) * high; if (s == 0) q.moveTo(x, y) else q.lineTo(x, y) }
    drawPath(q, Night.text, 1f, k.seam); drawCircle(Night.dyes[0].solid, 5 * dp, Offset(x, y)); drawCircle(Night.text, 1.8f * dp, Offset(x, y))
}
private fun patchDye(r: Int) = when (r) { 1 -> 0; 2 -> 3; 3 -> 6; 4 -> 2; else -> 4 }

/** Threads that swing with a sound nobody hears. */
internal fun DrawScope.soundScene(k: SceneKit, t: Float) {
    val dp = k.art.dp; val w = size.width; val n = 13; val ground = lerp(Night.vault, Night.dyes[7].cloth, 0.6f)
    k.art.glow(drawContext.canvas.nativeCanvas, w / 2, 74 * dp, 130 * dp, 7, 0.28f)
    for (row in 0 until n) {
        val base = (36 + row * 9.5f) * dp; val p = k.path; p.rewind(); var x = -4 * dp; var first = true
        while (x <= w + 4 * dp) {
            val u = x / w - 0.5f; val high = exp(-u * u * 15f); val wave = abs(sin(u * 31f + row * 0.9f + ROUND * 5 * t)) * 0.6f + abs(sin(u * 53f - row * 0.5f - ROUND * 8 * t)) * 0.4f; val loud = 0.62f + 0.38f * sin(ROUND * (7 * t + row * 0.09f)); val y = base - 34 * dp * high * wave * loud
            if (first) { p.moveTo(x, y); first = false } else p.lineTo(x, y); x += 4 * dp
        }
        p.lineTo(w + 4 * dp, base + 40 * dp); p.lineTo(-4 * dp, base + 40 * dp); p.close(); drawPath(p, ground, 0.92f)
        drawPath(p, lerp(Night.dyes[if (row % 3 == 0) 6 else 7].solid, Color.White, 0.35f - 0.02f * row), 0.95f, k.thread)
    }
}
