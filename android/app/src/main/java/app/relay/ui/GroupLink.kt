package app.relay.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.BuildConfig
import app.relay.R
import kotlin.math.abs
import kotlinx.coroutines.delay

/** So many who ask are shown at once; the others move up. */
private const val ASKERS = 20

/** For admins: the group's link, a new one, switching it off, and the people who asked to join. */
@Composable
fun GroupLinkSheet(group: String, onClose: () -> Unit) = Sheet(onClose, own = true) { Dyed(group) {
    val a = LocalActs.current
    val c = LocalContext.current
    val link by remember(group) { a.engine.joins.link(group) }.collectAsStateWithLifecycle(null)
    val asking by remember(group) { a.engine.joins.asking(group) }.collectAsStateWithLifecycle(emptyList())
    var renew by remember { mutableStateOf(false) }
    var stop by remember { mutableStateOf(false) }
    var tied by remember { mutableStateOf(false) } // "Let all in" was touched: the rings are tied and drawn in. The letting in itself has begun already.
    LaunchedEffect(tied) { if (tied) { delay(2_500); tied = false } } // whoever still waits then could not be let in
    fun letIn(who: List<app.relay.core.Asking>) = a.run {
        val x = engine.joins.approve(group, who.map { it.who })
        val old = who.filter { it.who in x.old }.map { it.name.ifEmpty { "Somebody" } }
        say(when {
            old.isNotEmpty() -> (if (x.inside.size == 1) "One is in. " else if (x.inside.isNotEmpty()) "${x.inside.size} are in. " else "") + "${named(old)} ${if (old.size == 1) "has" else "have"} an app that is too old for a group of more than ${app.relay.core.Engine.SMALL_GROUP} people. " +
                if (x.told.size == x.old.size) "They were sent the link to the newest one. Let them in after that." else "They need the newest one first."
            who.size == 1 -> "${who[0].name.ifEmpty { "They" }} can now read and write in the group."
            x.inside.size == who.size -> "They can all read and write in the group now."
            else -> "${x.inside.size} of ${who.size} are in now. The others could not be reached."
        })
    }
    val x = link
    val low = with(LocalDensity.current) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp() } < 640.dp
    // The link is a thread that hangs from the sheet's own: whole while it is on, with the code on a tag at its end, and cut while it is off.
    HungFrom(x != null)
    val roll = rememberScrollState()
    Column(Modifier.fillMaxWidth().weight(1f, false).fades(roll, Ui.c.surface).verticalScroll(roll).padding(horizontal = 24.dp).padding(bottom = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        if (x != null) CodeTag(x.link(BuildConfig.SCHEME), if (low && asking.isNotEmpty()) 124.dp else 200.dp)
        Say("Invite with a link", Type.title, align = TextAlign.Center)
        if (asking.isNotEmpty()) Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            Say(if (asking.size == 1) "1 person asks to join" else "${asking.size} people ask to join", Type.label, color = Ui.c.text2)
            // They wait on the same thread, each on a ring that is still open.
            val names = asking.take(3).joinToString { it.name.ifEmpty { "Somebody" } } + if (asking.size > 3) " and ${asking.size - 3} more" else ""
            val gone by animateFloatAsState(if (tied) 1f else 0f, if (Ui.still) snap() else tween(300, easing = Film.glide), label = "drawn in")
            Box(Modifier.widthIn(max = (48 * asking.size + 6).dp).graphicsLayer { alpha = 1 - 0.75f * gone; translationY = -14.dp.toPx() * gone }) { FaceThread(asking.map { OnThread(it.who, it.name, null, tied) }, Ui.dye.solid, said = "Waiting: $names") }
            if (asking.size > 1) Button("Let all ${asking.size} in", kind = Btn.TONAL) { tied = true; letIn(asking) }
        }
        if (x == null) {
            Say("Whoever has the link can ask to join. Nobody is in before an admin lets them in.", color = Ui.c.text2, align = TextAlign.Center)
            Button("Make a link", icon = R.drawable.ic_link) { a.run { engine.joins.make(group) } }
        } else {
            Say("Whoever has the link can ask to join. Nobody is in before an admin lets them in.", Type.bodySmall, color = Ui.c.text2, align = TextAlign.Center)
            val app = stringResource(R.string.app_name)
            Button("Send the link", icon = R.drawable.ic_share) { c.pass(invitation(x, app), "Send the link with") }
            FlowRow(horizontalArrangement = Arrangement.Center) { // on a narrow phone the last one stands below, whole
                Button("Copy", kind = Btn.TEXT) { copy(c, x.web(), true); a.say("Copied") }
                Button("New link", kind = Btn.TEXT) { renew = true }
                Button("Switch off", kind = Btn.TEXT) { stop = true }
            }
        }
        if (asking.isNotEmpty()) {
            Section("Asking to join")
            Card(out = 0.dp) {
                asking.take(ASKERS).forEachIndexed { i, p ->
                    if (i > 0) Line()
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Avatar(p.who, p.name, null, 40.dp)
                        // On a narrow phone the two buttons stand below: whom to let in has to be read whole.
                        FlowRow(Modifier.weight(1f), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.padding(end = 12.dp)) {
                                Say(p.name.ifEmpty { "Somebody" }, Type.titleSmall, lines = 1)
                                Say(p.note.ifEmpty { "@${p.handle}" }, Type.bodySmall, color = Ui.c.text2, lines = 2)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Button("No", kind = Btn.TEXT, small = true) { a.run { engine.joins.decline(group, p.who) } }
                                Button("Let in", kind = Btn.TONAL, small = true) { letIn(listOf(p)) }
                            }
                        }
                    }
                }
            }
        }
        if (asking.size > ASKERS) Say("${asking.size - ASKERS} more are waiting.", Type.bodySmall, color = Ui.c.text2)
        Button("Close", kind = Btn.TEXT, onClick = onClose)
    }
    if (renew) Ask("Make a new link?", "The old link stops working. Whoever asked already can still be let in.", "New link", danger = false, onNo = { renew = false }) { renew = false; a.run { engine.joins.make(group, renew = true) } }
    if (stop) Ask("Switch the link off?", "Nobody can ask to join with it any more. You can make a new one later.", "Switch off", onNo = { stop = false }) { stop = false; a.run { engine.joins.stop(group) } }
} }

/** The piece of thread between the sheet's own and what hangs from it; [whole] or cut, with its strands apart. */
@Composable
private fun HungFrom(whole: Boolean) {
    val dye = Ui.dye.solid
    Canvas(Modifier.fillMaxWidth().height(if (whole) 14.dp else 58.dp).testTag(if (whole) "link-on" else "link-off").clearAndSetSemantics { }) {
        val x = size.width / 2; val top = -17.dp.toPx(); val w = 4.dp.toPx(); val u = 1.dp.toPx()
        if (whole) return@Canvas cord(Path().apply { moveTo(x, top); lineTo(x, size.height) }, dye, w)
        val end = size.height - 22 * u
        cord(Path().apply { moveTo(x, top); quadraticTo(x + 3 * u, end / 2, x, end) }, dye, w)
        for (i in -2..2) drawPath(Path().apply { moveTo(x, end - w); quadraticTo(x + 1.2f * i * u, end + 7 * u, x + 4.2f * i * u, end + (17 - 2.5f * abs(i)) * u) }, dye, style = Stroke(1.5f * u, cap = StrokeCap.Round))
    }
}

/** The code on a tag at the end of the thread. A new link makes the thread swing once. */
@Composable
private fun CodeTag(link: String, side: Dp) {
    val c = Ui.c; val dye = Ui.dye; val paper = if (c.dark) dye.tint else c.bg; val edge = c.lineStrong.copy(alpha = if (c.dark) 0.6f else 0.5f)
    val pluck = rememberPluck(); val still = Ui.still; val first = remember { arrayOf(link) }
    LaunchedEffect(link) { if (first[0] != link) { first[0] = link; if (!still) pluck.go() } }
    Box(Modifier.graphicsLayer { rotationZ = if (pluck.still) 0f else 2.5f * pluck.at(0.5f, 1f); transformOrigin = TransformOrigin(0.5f, 0f) }.drawBehind {
        val x = size.width / 2; val top = 12.dp.toPx(); val cut = 20.dp.toPx(); val r = 14.dp.toPx(); val eye = Offset(x, top + 15.dp.toPx())
        val tag = Path().apply { moveTo(cut, top); lineTo(size.width - cut, top); lineTo(size.width, top + cut); lineTo(size.width, size.height - r); quadraticTo(size.width, size.height, size.width - r, size.height); lineTo(r, size.height); quadraticTo(0f, size.height, 0f, size.height - r); lineTo(0f, top + cut); close() }
        drawPath(tag, paper); drawPath(tag, edge, style = Stroke(1.2.dp.toPx()))
        drawCircle(edge, 6.dp.toPx(), eye, style = Stroke(1.5.dp.toPx()))
        cord(Path().apply { moveTo(x, 0f); lineTo(eye.x, eye.y) }, dye.solid, 4.dp.toPx())
        knot(eye, dye.solid, paper, 4.5.dp.toPx(), ring = 0f)
    }.padding(start = 12.dp, end = 12.dp, top = 38.dp, bottom = 12.dp)) { Qr(link, Modifier.size(side), "Code of the group's link") }
}
