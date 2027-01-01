package app.relay.worlds

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.core.AtlasTime
import app.relay.ui.IconBtn
import app.relay.ui.Tap
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.Whole
import app.relay.ui.haptics
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** Which marks of the rim carry their year. */
private fun named(year: Int) = when { year < -1000 -> year % 500 == 0; year < 1000 -> year % 200 == 0; year < 1500 -> year % 100 == 0; year < 1800 -> year % 50 == 0; else -> year % 20 == 0 }

/**
 * A wide spool, seen from its side and wound with the years: the thumb turns it, and it runs on when it is let go. The marks close up at both ends, as on
 * something round; small knots on it show where there is something to see. [low]: on a phone that lies on its side the year stands beside the spool, not above it. [onSide]: the next moment before or after; null while a year is guessed.
 */
@Composable
internal fun AtlasWheel(d: AtlasDesk, modifier: Modifier = Modifier, low: Boolean = false, onHand: () -> Unit = {}, onSide: ((Boolean) -> Unit)?) {
    val dye = Ui.c.dyes[5]; val c = Ui.c; val feel = haptics(); val still = Ui.still; val here = LocalDensity.current; val dp = here.density
    val ruler = rememberTextMeasurer(0); val names = remember(here.density, here.fontScale) { HashMap<Int, TextLayoutResult>() }; var felt by remember { mutableIntStateOf(Int.MIN_VALUE) }
    fun turn(px: Float) { d.turn(d.place - px / dp); val mark = floor(d.year / AtlasTime.step(d.year.toFloat()).toFloat()).toInt(); if (mark != felt) { if (felt != Int.MIN_VALUE) feel.play(Tap.PICK); felt = mark } }
    val bend = remember(c) { Brush.horizontalGradient(0f to c.scrim.copy(alpha = 0.62f), 0.22f to c.scrim.copy(alpha = 0.12f), 0.5f to dye.onCloth.copy(alpha = 0.10f), 0.78f to c.scrim.copy(alpha = 0.12f), 1f to c.scrim.copy(alpha = 0.62f)) }
    val high = (76 * here.fontScale.coerceIn(1f, 1.4f)).dp
    val year: @Composable (Modifier) -> Unit = { m ->
        Row(m.padding(horizontal = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            if (onSide != null) { IconBtn(R.drawable.ic_chevron_right, "The moment before", Modifier.rotate(180f)) { onSide(false) }
                IconBtn(if (d.pace > 0) R.drawable.ic_pause else R.drawable.ic_play_arrow, if (d.pace > 0) "Let the time stand" else "Let the time run") { if (d.pace > 0) d.rest() else { onHand(); d.run(1) } } }
            Whole(AtlasTime.words(d.year), Type.number.copy(textAlign = androidx.compose.ui.text.style.TextAlign.Center), Modifier.weight(1f).semantics { contentDescription = "The year: ${AtlasTime.words(d.year)}" }, least = 0.3f)
            if (onSide != null) { IconBtn(R.drawable.ic_speed, if (d.pace == 0) "Let the time run fast" else "Another pace, now ${d.pace} of 3") { onHand(); d.run(if (d.pace == 0) 2 else d.pace % 3 + 1) }
                IconBtn(R.drawable.ic_chevron_right, "The next moment") { onSide(true) } }
        }
    }
    val spool: @Composable (Modifier) -> Unit = { m ->
        Box(m.height(high).clipToBounds()
            .draggable(rememberDraggableState { turn(it) }, Orientation.Horizontal, onDragStarted = { d.hold(); d.rest(); onHand() }, onDragStopped = { v ->
                if (!still && kotlin.math.abs(v) > 80f) { var last = 0f; AnimationState(0f, v).animateDecay(exponentialDecay(0.9f)) { turn(value - last); last = value; if (d.place <= 0f || d.place >= d.end) cancelAnimation() } }
            })
            .clearAndSetSemantics {
                contentDescription = "Time wheel"; stateDescription = AtlasTime.words(d.year); progressBarRangeInfo = ProgressBarRangeInfo(d.place, 0f..d.end, 0)
                setProgress { d.hold(); d.rest(); onHand(); d.turn(it); true }
            }) {
            Canvas(Modifier.fillMaxWidth().height(high)) {
                val w = size.width; val h = size.height; val r = w * 0.53f; val round = r / dp; val ink = dye.onCloth
                drawRect(dye.cloth)
                // The threads wound on it lie one below the other.
                val lie = 5f * dp; var y = lie; while (y < h) { drawLine(ink, Offset(0f, y), Offset(w, y), dp * 0.7f, alpha = 0.09f); y += lie }
                val reach = round * asin((w / 2 / r).coerceAtMost(1f)); val from = d.place - reach; val to = d.place + reach
                fun x(at: Float) = w / 2 + r * sin((at - d.place) / round)
                fun flat(at: Float) = cos((at - d.place) / round)
                var year = AtlasTime.year(from.coerceAtLeast(0f)).toInt(); year -= Math.floorMod(year, AtlasTime.step(year.toFloat())); val last = minOf(AtlasTime.year(to), AtlasTime.year(d.end))
                while (year <= last) {
                    val at = AtlasTime.place(year.toFloat()); val f = flat(at)
                    if (at >= from && year >= AtlasTime.FIRST) { val big = named(year); val px = x(at)
                        drawLine(ink, Offset(px, 0f), Offset(px, h * if (big) 0.34f else 0.2f), (if (big) 2.4f else 1.4f) * dp * (0.4f + 0.6f * f), StrokeCap.Round, alpha = 0.25f + 0.6f * f)
                        if (big) { val name = if (year == 0) 1 else year; val t = names.getOrPut(name) { ruler.measure(AtlasTime.words(name), Type.captionBold, maxLines = 1, softWrap = false) }
                            withTransform({ translate(px, h * 0.40f); scale(f, 1f, Offset.Zero) }) { drawText(t, ink, Offset(-t.size.width / 2f, 0f), alpha = f * f) } } }
                    year += AtlasTime.step(year.toFloat())
                }
                val all = d.atlas.cards; for (i in all.indices) { val a = all[i].at; if (a < from || a > to) continue; drawCircle(ink, 1.9f * dp, Offset(x(a), h - 9f * dp), alpha = 0.75f * flat(a)) }
                drawRect(bend)
                drawLine(ink, Offset(w / 2, 0f), Offset(w / 2, h), 2.6f * dp); drawCircle(ink, 6f * dp, Offset(w / 2, 0f)); drawCircle(dye.solid, 3f * dp, Offset(w / 2, 0f), style = Stroke(1.6f * dp))
            }
        }
    }
    if (low) Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { year(Modifier.weight(0.44f)); spool(Modifier.weight(0.56f)) }
    else Column(modifier.fillMaxWidth()) { year(Modifier.fillMaxWidth()); spool(Modifier.fillMaxWidth()) }
}
