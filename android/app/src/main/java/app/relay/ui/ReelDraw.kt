package app.relay.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import app.relay.games.Swatch
import app.relay.games.lay
import app.relay.record.Loud
import app.relay.record.WAVE

// ---- a recorded call as thread: wound on a bobbin in the list, run off it in the player. Everything here is sewn once into a picture and then only moved.

/** The person's own thread in a recording stands beside all eight dyes. */
@Composable internal fun ownThread(): Color = Ui.c.text2

/** Wound yarn between two pieces of wood. [wave]: from left to right who spoke, two digits a step (this person, the others). [full]: how thick it is wound, for how long the call was. */
internal fun DrawScope.bobbin(wave: String, mine: Color, theirs: Color, wood: Color, full: Float) {
    val w = size.width; val h = size.height; val side = minOf(h * 0.26f, w * 0.12f); val mid = h / 2
    val body = Rect(side * 0.7f, 0f, w - side * 0.7f, h); val n = if (wave.length >= 2 * WAVE) WAVE else 0
    drawRoundRect(lerp(wood, theirs, 0.25f), Offset(body.left, h * 0.36f), Size(body.width, h * 0.28f), CornerRadius(h * 0.04f))
    val turns = maxOf(6, (body.width / (h * 0.115f)).toInt()); val gap = body.width / turns; val lean = gap * 0.9f
    clipRect(body.left, 0f, body.right, h) {
        for (i in -1..turns) {
            val at = if (n == 0) 0 else ((i + 0.5f) / turns * n).toInt().coerceIn(0, n - 1)
            val me = if (n == 0) 3 else wave[at * 2].digitToIntOrNull() ?: 0; val they = if (n == 0) 4 else wave[at * 2 + 1].digitToIntOrNull() ?: 0; val v = maxOf(me, they)
            val high = h * (0.30f + 0.30f * full + 0.22f * v / 9f) ; val x = body.left + i * gap
            val dye = if (v < 2) lerp(theirs, wood, 0.55f) else if (me > they) mine else theirs
            drawLine(lerp(dye, Color.Black, 0.28f), Offset(x + gap * 0.12f, mid + high / 2), Offset(x + lean + gap * 0.12f, mid - high / 2), gap * 0.98f, StrokeCap.Round)
            drawLine(dye, Offset(x, mid + high / 2), Offset(x + lean, mid - high / 2), gap * 0.8f, StrokeCap.Round)
            drawLine(lerp(dye, Color.White, 0.35f), Offset(x + lean * 0.62f, mid - high * 0.12f), Offset(x + lean * 0.9f, mid - high * 0.38f), gap * 0.2f, StrokeCap.Round)
        }
    }
    for (x in listOf(0f, w - side)) {
        drawRoundRect(lerp(wood, Color.Black, 0.25f), Offset(x + side * 0.08f, h * 0.05f), Size(side, h * 0.95f), CornerRadius(side * 0.45f))
        drawRoundRect(wood, Offset(x, 0f), Size(side, h * 0.95f), CornerRadius(side * 0.45f))
        drawRoundRect(lerp(wood, Color.White, 0.3f), Offset(x + side * 0.22f, h * 0.1f), Size(side * 0.18f, h * 0.7f), CornerRadius(side * 0.1f))
    }
}

/** A bobbin that lies in the list; it rolls in from the side when the place is opened. [come]: how far it has come, 0 to 1, read while drawing. */
@Composable
internal fun BobbinPicture(wave: String, theirs: Color, full: Float, modifier: Modifier, come: () -> Float = { 1f }) {
    val mine = ownThread(); val wood = Ui.c.lineStrong
    Spacer(modifier.drawWithCache {
        val s = Swatch(Rect(0f, 0f, size.width, size.height)) { bobbin(wave, mine, theirs, wood, full) }
        onDrawBehind { val u = Film.enter.transform(come().coerceIn(0f, 1f)); if (u > 0f) translate(-(1f - u) * (size.width + 40.dp.toPx())) { lay(s) } }
    })
}

/** The yarn of a stretch of the call, twisted like the thread on the bobbins: in the dye of whoever is loudest, as thick as they were loud, a single grey thread where nobody spoke. [slots]: which quarters of a second, [step]: how wide [per] of them are. */
internal fun DrawScope.yarn(loud: Loud, dyes: List<Color>, slots: IntRange, per: Int, step: Float, y: Float, most: Float, quiet: Color) {
    fun volume(s: Int): Float { var m = 0; for (k in s until s + per) { val l = loud.leads(k); if (l >= 0) m = maxOf(m, loud.at(l, k)) }; return if (m < Loud.SPOKEN) 0f else (m - Loud.SPOKEN + 24) / (151f - Loud.SPOKEN) }
    fun lead(s: Int): Int { val n = IntArray(dyes.size); for (k in s until s + per) { val l = loud.leads(k); if (l in n.indices) n[l] += loud.at(l, k) }; val i = n.indices.maxByOrNull { n[it] } ?: -1; return if (i >= 0 && n[i] > 0) i else -1 }
    val count = (slots.last - slots.first) / per + 1; val long = count * step; val thin = 2.dp.toPx()
    val turns = maxOf(1, (long / (most * 0.2f).coerceIn(3.dp.toPx(), 7.dp.toPx())).toInt()); val gap = long / turns
    // between two values the thread grows and thins evenly, also over the edge to the next piece of it
    fun thick(x: Float): Float { val at = x / step - 0.5f; val i = kotlin.math.floor(at).toInt(); val u = at - i; val a = volume(slots.first + i * per); val b = volume(slots.first + (i + 1) * per); return a + (b - a) * u }
    drawLine(quiet, Offset(0f, y), Offset(long, y), thin)
    for (k in 0 until turns) {
        val x = (k + 0.5f) * gap; val i = (x / step).toInt().coerceIn(0, count - 1); val who = lead(slots.first + i * per); if (who < 0) continue
        val dye = dyes[who]; val half = (thin + (most - thin) * thick(x)) / 2; val lean = minOf(gap * 0.75f, half * 0.6f); val from = Offset(x - lean, y + half - gap * 0.4f); val to = Offset(x + lean, y - half + gap * 0.4f)
        drawLine(lerp(dye, Color.Black, 0.3f), from + Offset(gap * 0.14f, 0f), to + Offset(gap * 0.14f, 0f), gap * 1.02f, StrokeCap.Round)
        drawLine(dye, from, to, gap * 0.82f, StrokeCap.Round)
        drawLine(lerp(dye, Color.White, 0.35f), from + (to - from) * 0.58f, from + (to - from) * 0.88f, gap * 0.2f, StrokeCap.Round)
    }
}

/** The wheel of the reel that rolls along while the thread comes off it. */
internal fun DrawScope.wheel(at: Offset, r: Float, turn: Float, dye: Color, wood: Color) {
    drawCircle(lerp(wood, Color.Black, 0.2f), r, at + Offset(0f, r * 0.06f)); drawCircle(wood, r, at); drawCircle(dye, r * 0.74f, at)
    rotate(turn, at) { for (k in 0 until 6) { rotate(k * 60f, at) { drawLine(lerp(dye, Color.White, 0.35f), at + Offset(r * 0.3f, -r * 0.12f), at + Offset(r * 0.66f, r * 0.12f), r * 0.07f, StrokeCap.Round) } } }
    drawCircle(wood, r * 0.24f, at); drawCircle(lerp(wood, Color.Black, 0.45f), r * 0.09f, at)
}
