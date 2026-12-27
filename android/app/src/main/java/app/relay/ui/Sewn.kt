package app.relay.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp

// Two things that are sewn on many pages: the faces of those who belong to one thing, on one thread, and a thread as long as its share.

/** Somebody on the thread. [picture] as in [Avatar]. [tied]: a closed knot; otherwise an open ring on a dashed piece of thread. */
@Immutable
internal class OnThread(val id: String, val name: String, val picture: String?, val tied: Boolean = true)

/** Several people who belong to one thing, on one thread, 52 dp high. As many as there is room for; the last place says how many more. [said]: the one sentence for a screen reader. */
@Composable
internal fun FaceThread(who: List<OnThread>, dye: Color, modifier: Modifier = Modifier, said: String, onAll: (() -> Unit)? = null) {
    val c = Ui.c
    BoxWithConstraints(modifier.fillMaxWidth().height(52.dp).then(if (onAll != null) Modifier.clickable(role = Role.Button, onClick = onAll) else Modifier).clearAndSetSemantics { contentDescription = said }) {
        val step = 48.dp; val room = ((maxWidth - 4.dp) / step).toInt().coerceAtLeast(1)
        val shown = if (who.size > room) who.take(room - 1) else who
        Canvas(Modifier.matchParentSize()) { val y = 6.dp.toPx(); thread(Offset(0f, y), Offset(size.width, y), dye, 2.4.dp.toPx()); shown.forEachIndexed { i, o -> knot(Offset((step * i + 24.dp).toPx(), y), dye, c.bg, 4.dp.toPx(), !o.tied) } }
        shown.forEachIndexed { i, o -> Avatar(o.id, o.name, o.picture, 36.dp, Modifier.offset(step * i + 6.dp, 14.dp)) }
        if (shown.size < who.size) Box(Modifier.offset(step * shown.size + 2.dp, 14.dp).size(44.dp, 36.dp), Alignment.Center) { Whole("+${who.size - shown.size}", Type.label, color = c.text2) }
    }
}

/** How much of something: a whole thread up to its [share], with a knot at its end when [tied], and dashed from there. Hidden from a screen reader: the words beside it say the number. */
@Composable
internal fun Measured(share: Float, modifier: Modifier = Modifier, ink: Color = Ui.dye.solid, soft: Color = Ui.c.lineStrong, tied: Boolean = true) {
    val at by animateFloatAsState(share.coerceIn(0f, 1f), if (Ui.still) snap() else tween(300), label = "measured"); val ground = Ui.c.bg
    Canvas(modifier.fillMaxWidth().height(14.dp).clearAndSetSemantics { }) {
        val m = size.height / 2; val e = 6.dp.toPx(); val x = e + (size.width - 2 * e) * at
        if (at < 1f) thread(Offset(x, m), Offset(size.width - 2.dp.toPx(), m), soft, 2.dp.toPx(), effect = future())
        if (at > 0f) { cord(Path().apply { moveTo(2.dp.toPx(), m); lineTo(x, m) }, ink, 4.dp.toPx()); if (tied) knot(Offset(x, m), ink, ground, 5.dp.toPx(), ring = 1.dp.toPx()) }
    }
}
