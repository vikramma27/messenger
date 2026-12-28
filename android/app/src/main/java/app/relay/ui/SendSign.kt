package app.relay.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// ---- the sign of sending: an arrow of thread that goes up to the messages, on a round piece of cloth
//
// It stands upright and has no other meaning. What is ours in it is the thread: its end is still being sewn, two stitches in the colour of the chat.
// The cloth is as large as the signs beside it look (40 dp), the place for the finger is larger. See docs/design/v2/DESIGN.md, 5.8.

/** How large the cloth is that is seen; the finger has 48 dp. */
internal val SEND_CLOTH = 40.dp
internal val SEND_TOUCH = 48.dp

/** The thread of the chat on the round cloth, which is dark by day and light by night: so the dye of the other time of day is the one that can be seen there. */
internal val sendYarn: Color @Composable @ReadOnlyComposable get() { val c = Ui.c; return (if (c.dark) Day else Night).dyes[c.dyes.indexOf(Ui.dye).coerceAtLeast(0)].solid }

/** The arrow with its middle at [at]; [k]: how much of it is sewn, from the two stitches at its end over the thread to its head. */
internal fun DrawScope.threadArrow(at: Offset, k: Float, mark: Color, yarn: Color) {
    if (k <= 0.02f) return
    val u = 1.dp.toPx(); val w = 2.6f * u; val x = at.x; val y = at.y + 0.5f * u
    fun part(from: Float, to: Float) = ((k - from) / (to - from)).coerceIn(0f, 1f)
    for ((n, low) in floatArrayOf(10f, 5.4f).withIndex()) { val p = part(n * 0.16f, n * 0.16f + 0.16f); if (p > 0f) drawLine(yarn, Offset(x, y + low * u), Offset(x, y + (low - 1.2f * p) * u), w, StrokeCap.Round, alpha = p) }
    val up = part(0.30f, 0.72f); val top = y + (0.4f - 10.4f * up) * u
    if (up > 0f) drawLine(mark, Offset(x, y + 0.4f * u), Offset(x, top), w, StrokeCap.Round)
    val head = part(0.62f, 1f) * 7.2f * u
    if (head > 0f) for (side in intArrayOf(-1, 1)) drawLine(mark, Offset(x, top), Offset(x + side * head, top + head), w, StrokeCap.Round)
}

/** The head of the arrow alone, as it goes ahead of a thread that flies; [turn] 0: up. */
internal fun DrawScope.arrowHead(at: Offset, turn: Float, color: Color) = rotate(turn, at) {
    val h = 8.dp.toPx(); for (side in intArrayOf(-1, 1)) drawLine(color, at, Offset(at.x + side * h, at.y + h), 3.2.dp.toPx(), StrokeCap.Round)
}

/** The round key that sends, wherever something is written or chosen. [sign]: another picture in its place, such as the one that stops. */
@Composable
internal fun SendKey(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, action: String = label, @DrawableRes sign: Int? = null, high: Dp = 52.dp, onClick: () -> Unit) {
    val c = Ui.c; val still = Ui.still; val yarn = sendYarn
    val touch = remember { MutableInteractionSource() }; val down by touch.collectIsPressedAsState()
    val press = animateFloatAsState(if (down && !still) 1f else 0f, Motion.soft(), label = "press")
    val sewn = remember { Animatable(if (still) 1f else 0f) }; LaunchedEffect(Unit) { if (sewn.value < 1f) sewn.animateTo(1f, Motion.soft()) }
    Box(modifier.size(SEND_TOUCH, high).clickable(touch, ripple(false, SEND_CLOTH / 2), enabled, action, Role.Button, onClick).semantics { contentDescription = label }, Alignment.Center) {
        Box(Modifier.graphicsLayer { val s = 1f - 0.07f * press.value; scaleX = s; scaleY = s }.size(SEND_CLOTH).drawBehind {
            drawCircle(if (enabled) c.ink else c.surface3)
            if (sign == null) threadArrow(center + Offset(0f, 1.5.dp.toPx() * press.value), sewn.value, if (enabled) c.onInk else c.text3, if (enabled) yarn else c.text3)
        }, Alignment.Center) { if (sign != null) Glyph(sign, size = 22.dp, tint = if (enabled) c.onInk else c.text3) }
    }
}
