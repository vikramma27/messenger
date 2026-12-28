package app.relay.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import app.relay.calls.Stage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// ---- a missed call is a torn thread; whoever calls back ties it again

/** The torn end of a thread at [end], which came from [way] (1 from the left, -1 from the right): five loose plies, [u] of their length. */
internal fun DrawScope.frayed(end: Offset, way: Float, w: Float, color: Color, u: Float = 1f) {
    if (u <= 0f) return
    for (i in -2..2) drawPath(Path().apply {
        moveTo(end.x - way * w, end.y)
        quadraticTo(end.x + way * 7.dp.toPx() * u, end.y + i * 1.dp.toPx(), end.x + way * (17 - 2 * abs(i)).dp.toPx() * u, end.y + (i * 3.6f + 1f).dp.toPx() * u)
    }, color, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
}

/** How far the two ends of a missed call have come together: 0 torn, 1 tied. */
@Stable
internal class Mend(private val scope: CoroutineScope, private val still: Boolean, private val going: suspend () -> Unit) {
    private val u = Animatable(0f)
    val at get() = u.value
    private var job: Job? = null
    /** Once the call goes out ([going]), not already when the app asks whether to call; nobody waits for the picture. Torn again when the page comes back, if nobody answered. */
    fun tie() { job?.cancel(); job = scope.launch { going(); u.animateTo(1f, if (still) snap() else tween(260, easing = Film.enter)); delay(2_400); u.snapTo(0f) } }
}

@Composable
internal fun rememberMend(chat: String): Mend { val scope = rememberCoroutineScope(); val still = Ui.still; val calls = LocalActs.current.graph.calls; return remember(still, chat) { Mend(scope, still) { calls.now.first { it != null && it.chat == chat && it.stage != Stage.OVER } } } }

/** Under a missed call in a chat: their torn thread on the left, and the button that holds the other end of it. */
@Composable
internal fun CallBackRow(chat: String, modifier: Modifier = Modifier, onCall: () -> Unit) {
    val torn = Ui.c.danger; val own = Ui.c.ink; val ground = Ui.dye.tint
    val mend = rememberMend(chat)
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
        Canvas(Modifier.weight(1f).height(30.dp).clearAndSetSemantics { }) {
            val u = mend.at; val y = size.height / 2; val w = 4.dp.toPx()
            val meet = size.width * 0.55f
            val a = Offset((size.width * 0.30f).let { it + (meet - it) * u }, y); val b = Offset((size.width * 0.80f).let { it + (meet - it) * u }, y)
            val sag = 4.dp.toPx() * (1f - u)
            cord(Path().apply { moveTo(-4.dp.toPx(), y - sag); quadraticTo(a.x * 0.5f, y + sag, a.x, a.y) }, torn, w, false)
            cord(Path().apply { moveTo(size.width + 4.dp.toPx(), y); quadraticTo((b.x + size.width) / 2, y + sag, b.x, b.y) }, own, w, false)
            frayed(a, 1f, w, torn, 1f - u); frayed(b, -1f, w, own, (1f - u) * 0.6f)
            if (u > 0.5f) knot(Offset(meet, y), own, ground, 6.dp.toPx() * ((u - 0.5f) * 2f))
        }
        Button("Call back", small = true) { mend.tie(); onCall() }
    }
}
