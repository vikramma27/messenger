package app.relay.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Asks before leaving a group. [choice]: there are members who are no admins, so whether they are told makes a difference. */
@Composable
internal fun LeaveAsk(title: String, choice: Boolean, onNo: () -> Unit, onLeave: (quiet: Boolean) -> Unit) {
    var quiet by rememberSaveable { mutableStateOf(true) }
    Ask("Leave $title?", "You keep what is on this phone." + if (choice) "" else " The others see that you left.", "Leave", onNo = onNo, extra = if (!choice) null else ({
        // Where the room is scarce the words are more useful than the picture. The switch begins where the question begins.
        Column(Modifier.layout { m, c -> val p = 16.dp.roundToPx(); val x = m.measure(c.copy(minWidth = 0, maxWidth = c.maxWidth + 2 * p)); layout(c.maxWidth, x.height) { x.place(-p, 0) } }) {
            if (!low() && LocalDensity.current.fontScale < 1.4f) Threads(quiet, Modifier.padding(horizontal = 16.dp))
            Toggle("Leave quietly", if (quiet) "Only the admins see a line in the chat. You are missing in the list of members, and an older app may still show the line to everybody." else "Everybody sees a line in the chat.", quiet) { quiet = it }
        }
    })) { onLeave(choice && quiet) }
}

/** The group is a bundle of threads, and one of them goes: pulled out quietly the others hang on as they were, otherwise all of them swing. */
@Composable
private fun Threads(quiet: Boolean, modifier: Modifier) {
    val still = Ui.still; val c = Ui.c; val dyes = c.dyes
    val out = remember { Animatable(0f) }; val pluck = rememberPluck()
    LaunchedEffect(quiet) {
        if (still) return@LaunchedEffect out.snapTo(0.5f)
        out.snapTo(0f); delay(260)
        if (!quiet) launch { delay(120); pluck.go() }
        out.animateTo(1f, tween(if (quiet) 1_100 else 520, easing = Film.glide))
    }
    Canvas(modifier.fillMaxWidth().height(64.dp).padding(vertical = 6.dp).clearAndSetSemantics { }) {
        val w = 4.dp.toPx(); val far = 12.dp.toPx()
        clipRect {
            for (i in 0..4) {
                val y = size.height * (i + 0.5f) / 5; val own = i == 2
                val gone = if (own) out.value * (size.width + 2 * far) else 0f
                if (own && out.value >= 1f) continue
                val line = Path().apply {
                    val n = 28
                    for (k in 0..n) { val u = k / n.toFloat(); val x = -far + (size.width + 2 * far) * u + gone; val v = y + 1.6.dp.toPx() * kotlin.math.sin(u * 9f + i * 1.7f) + if (own) 0f else 5.dp.toPx() * pluck.at(u); if (k == 0) moveTo(x, v) else lineTo(x, v) }
                }
                cord(line, if (own) c.ink else dyes[(i * 2 + 1) % dyes.size].solid, w, false)
            }
        }
    }
}
