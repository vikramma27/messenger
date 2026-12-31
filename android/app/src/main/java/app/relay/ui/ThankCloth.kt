package app.relay.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.relay.core.NearBook

// The thank-yous of two people, counted together: a cloth on the loom grows with each. Who gave how many is said nowhere.

/** What the cloth has become, and from how many on. */
internal val CLOTHS = listOf(5 to "a ribbon", 10 to "a handkerchief", 25 to "a scarf", 50 to "a shawl", 100 to "a blanket", 200 to "a tapestry", 500 to "a sail", 1_000 to "a sky of cloth")

/** The last one that is done, and the next one. */
internal fun clothOf(n: Int) = CLOTHS.lastOrNull { it.first <= n } to CLOTHS.firstOrNull { it.first > n }

internal fun clothWords(n: Int): String {
    val (has, next) = clothOf(n)
    val now = when { n == 0 -> "The loom is set up."; has == null -> "The first threads are in."; has.first == n -> "It has just become ${has.second}."; else -> "It is ${has.second} by now." }
    return if (next == null) now else "$now ${plural(next.first - n, "more thank-you", "more thank-yous")} and it is ${next.second}."
}

@Composable
internal fun ThankCloth(b: NearBook, name: String, onCount: (Boolean) -> Unit) = Column(Modifier.fillMaxWidth()) {
    if (b.counting) Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
        val n = b.sewn; val still = Ui.still; val next = clothOf(n).second?.first ?: n
        val grown = remember { Animatable(n.toFloat()) }
        LaunchedEffect(n) { if (still || n < grown.value) grown.snapTo(n.toFloat()) else grown.animateTo(n.toFloat(), tween(900, easing = Film.glide)) }
        val dye = Ui.dye; val warp = Ui.c.lineStrong
        Spacer(Modifier.fillMaxWidth().height(72.dp).clip(Shape.s).drawBehind { loom(if (next == 0) 0f else (grown.value / next).coerceIn(0f, 1f), dye.cloth, dye.solid, warp) }.semantics { contentDescription = "A cloth on the loom" })
        Say(plural(n, "thank-you", "thank-yous") + " between you", Type.titleSmall)
        Say(clothWords(n), Type.bodySmall, color = Ui.c.text2)
    }
    Line()
    Toggle("Count them together", when { !b.mine.counts -> "Off for both of you"; !b.theirs.counts -> "$name does not want it, so neither of you sees a number"; else -> "One number for both. Who gave how many is not said." }, b.mine.counts, onChange = onCount)
    Line()
}

/** The warp hangs whole; the weft fills it from below, row by row, as far as [done]. */
private fun DrawScope.loom(done: Float, cloth: Color, thread: Color, warp: Color) {
    val gap = 7.dp.toPx(); val rows = 9; val high = size.height / rows; val across = (size.width / gap).toInt(); val step = size.width / across
    for (i in 0 until across) { val x = step * (i + 0.5f); drawLine(warp, Offset(x, 0f), Offset(x, size.height), 1.2.dp.toPx()) }
    val all = done * rows; val w = high * 0.62f
    for (r in 0 until rows) {
        val part = (all - r).coerceIn(0f, 1f); if (part <= 0f) return
        val y = size.height - high * (r + 0.5f); val right = r % 2 == 0; val end = size.width * part // to and fro, as the shuttle goes
        val from = if (right) 0f else size.width; val to = if (right) end else size.width - end
        drawLine(cloth, Offset(from, y), Offset(to, y), w)
        for (i in 0 until across) if ((i + r) % 2 == 0) { val x = step * (i + 0.5f); if (if (right) x <= to else x >= to) drawLine(thread, Offset(x - step * 0.42f, y), Offset(x + step * 0.42f, y), w * 0.42f, StrokeCap.Round) }
        if (part < 1f) drawCircle(thread, w * 0.55f, Offset(to, y))
    }
}
