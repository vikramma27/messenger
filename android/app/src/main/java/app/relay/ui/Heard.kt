package app.relay.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.core.Message

/** What the sender reads: "Played", and in a group by how many. */
internal fun playedWords(by: Int, group: Boolean) = if (!group) "Played" else if (by == 1) "Played by one" else "Played by $by"

/**
 * Whether a voice message was listened to. Its yarn begins with a knot; whoever listens pulls the thread through it.
 * Who got it sees the knot until then. Who sent it sees nothing until then, and afterwards the open loop and the word.
 */
@Composable
internal fun HeardMark(m: Message, group: Boolean, quiet: Color, dye: Color) {
    val a = LocalActs.current
    val by by remember(m.guid) { a.engine.chats.heardFlow(m.guid) }.collectAsStateWithLifecycle(null)
    val n = by?.size ?: return
    val before = remember(m.guid) { booleanArrayOf(false) }; if (n == 0) before[0] = true // seen while nobody had listened yet: then the news moves
    if (!m.mine) { if (m.at >= a.graph.voice.since) Unplayed(n == 0, dye) }
    else if (n > 0) Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) { Loop(before[0], quiet); Text(playedWords(n, group), color = quiet, style = Type.meta) }
}

/** The knot at the beginning of the yarn. It comes undone when the message is played, and is gone. */
@Composable
private fun Unplayed(closed: Boolean, color: Color) {
    val u by animateFloatAsState(if (closed) 0f else 1f, if (Ui.still) snap() else tween(420, easing = Film.enter), label = "undone")
    if (u >= 1f) return
    Canvas(Modifier.size(18.dp, 14.dp).then(if (closed) Modifier.semantics { contentDescription = "Not played yet" } else Modifier)) {
        val y = size.height / 2; val c = color.copy(alpha = 1f - u)
        drawLine(c, Offset(0f, y), Offset(size.width * (1f - 0.5f * u), y), 1.8.dp.toPx(), StrokeCap.Round)
        drawCircle(c, 4.dp.toPx() * (1f - 0.6f * u), Offset(size.width / 2, y))
    }
}

/** The open loop that is left of the knot: one line that runs in from the left, turns once and goes on. */
@Composable
private fun Loop(comes: Boolean, color: Color) {
    val still = Ui.still
    val u = remember { Animatable(if (comes && !still) 0f else 1f) }
    LaunchedEffect(Unit) { u.animateTo(1f, tween(520, easing = Film.enter)) }
    Canvas(Modifier.size(18.dp, 14.dp)) {
        val y = size.height / 2; val x = size.width / 2; val w = 1.8.dp.toPx(); val r = 4.dp.toPx()
        clipRect(right = size.width * u.value) {
            drawPath(Path().apply { moveTo(0.5f * w, y + r); quadraticTo(x, y + r, x + r, y); cubicTo(x + r, y - 1.5f * r, x - r, y - 1.5f * r, x - r, y); quadraticTo(x, y + r, size.width - 0.5f * w, y + r) }, color, style = Stroke(w, cap = StrokeCap.Round))
        }
    }
}
