package app.relay.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.calls.Call
import app.relay.record.Now
import kotlin.math.PI
import kotlin.math.sin

/** The recording of this call, if one runs. */
@Composable
internal fun taping(c: Call): Now? { val now by LocalActs.current.graph.tape.now.collectAsStateWithLifecycle(); return now?.takeIf { it.call == c.id } }

/**
 * A small spool that winds up the voices of the call: the sign that this phone records, for the person who records and nobody else.
 * It turns only while somebody speaks and stands still in the silence; on hold the thread hangs loose. [ink]: the wood; [mine] and [theirs]: the two threads.
 */
@Composable
internal fun ReelSign(c: Call, t: Now, ink: Color, mine: Color, theirs: Color, modifier: Modifier = Modifier, wide: Dp = 26.dp) {
    val rests = c.held
    val talks = !rests && (c.voice.speaks || c.seats.any { it.voice.speaks })
    var turn by remember(t) { mutableFloatStateOf(0f) }
    val still = Ui.still
    LaunchedEffect(talks, still) { if (talks && !still) { var last = withFrameNanos { it }; while (true) withFrameNanos { turn += (it - last) / 1e9f; last = it } } }
    Spacer(modifier.size(wide, wide * 0.77f).semantics { contentDescription = if (rests) "The recording rests" else "Recording on this phone" }.drawWithCache {
        val w = size.width; val h = size.height
        val flange = w * 0.11f; val left = w * 0.02f; val right = w * 0.66f; val gap = (right - left - flange) / 5.5f
        onDrawBehind {
            // the more is recorded the fuller the spool: thin at the beginning, full after a good quarter of an hour
            val minutes = t.taping.long() / 60e9f; val full = 0.42f + 0.34f * (minutes / (minutes + 5f))
            val body = Rect(Offset(left + flange, h * (1 - full) / 2), Size(right - left - flange, h * full))
            drawRoundRect(ink.copy(alpha = 0.35f), body.topLeft, body.size, CornerRadius(w * 0.03f))
            clipRect(body.left, body.top, body.right, body.bottom) {
                val run = turn * 1.6f % 2f
                for (i in -3..8) { val x = body.left + (i + run - 1f) * gap; drawLine(if (i and 1 == 0) mine else theirs, Offset(x, body.bottom + 1f), Offset(x + gap * 0.9f, body.top - 1f), gap * 0.78f) }
            }
            for (x in listOf(left, right)) drawRoundRect(ink, Offset(x, h * 0.04f), Size(flange, h * 0.92f), CornerRadius(flange / 2))
            // the thread that runs in from the side: tight and trembling while they speak, slack when nothing comes
            val from = Offset(right, h * 0.5f); val to = Offset(w, if (rests) h * 0.95f else h * 0.5f); var was = from
            for (k in 1..8) { val u = k / 8f; val p = Offset(from.x + (to.x - from.x) * u, from.y + (to.y - from.y) * u * u + if (rests) 0f else sin(u * 2 * PI.toFloat() - turn * 9f) * h * 0.13f * sin(u * PI.toFloat())); drawLine(theirs, was, p, w * 0.07f, StrokeCap.Round); was = p }
        }
    })
}
