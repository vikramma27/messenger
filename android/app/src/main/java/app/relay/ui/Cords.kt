package app.relay.ui

import app.relay.core.shows
import app.relay.core.showsAny
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.core.Offers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

// ---- on another call: two cords wound round each other
//
// Theirs has their colour, the other one has none, for nobody here knows whose it is. What is said runs along them as a swelling, now from the
// one end, now from the other, as two people talk. When the call begins the other cord winds itself round theirs, and when it ends it lets go.

/** What stands wherever there are words for it. */
internal const val OTHER_CALL = "On another call"
/** Where that has no room: a narrow phone with large letters. */
internal const val OTHER_CALL_SHORT = "On a call"

/** Whether [who] is in another call now, and lets it be known. In a call with this phone it is this call, unless they have put it on hold: that only another call does. */
@Composable
internal fun elsewhere(who: String): Boolean {
    val a = LocalActs.current; val e = a.engine
    val s by e.settings.collectAsStateWithLifecycle()
    val until by remember(who) { e.live.map { it[who]?.callUntil ?: 0L }.distinctUntilChanged() }.collectAsStateWithLifecycle(e.live.value[who]?.callUntil ?: 0L)
    val call by a.graph.calls.now.collectAsStateWithLifecycle()
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(until) { while (e.now() < until) delay((until - e.now()).coerceAtLeast(0) + 30); tick++ } // it runs out by itself when nobody says it again
    val seat = call?.takeIf { it.stage != app.relay.calls.Stage.OVER }?.seats?.find { it.who == who && it.here }
    if (seat != null) return seat.held
    return remember(until, tick) { until > e.now() } && s.shows(who, true) && call?.seats?.any { it.who == who } != true
}

private const val STEP = 2.6f // dp between two points of a cord
private const val TALK = 2_300f // ms one of the two speaks

/** How far the cords are apart at [u] (0..1): what is said just now swells there. */
private fun swell(u: Float, t: Float): Float {
    val turn = (t / TALK).toInt(); val x = (t % TALK) / TALK; val from = if (turn % 2 == 0) u else 1f - u
    var s = 0f
    for (k in 0..2) { val at = x * 1.7f - 0.16f * k - 0.1f; val far = (from - at) * 7f; s += (0.95f - 0.2f * k) * exp(-far * far) }
    return s
}

/** Two cords from [a] to [b] at the height [y], [high] from the middle at rest; the second one is wound on as far as [share]. [t]: ms, below 0: at rest. */
internal fun DrawScope.cords(a: Float, b: Float, y: Float, high: Float, turns: Float, wide: Float, theirs: Color, other: Color, ground: Color, t: Float, share: Float = 1f) {
    val n = ((b - a) / (STEP.dp.toPx())).toInt().coerceIn(12, 220); val turn = if (t < 0f) 0.9f else t / 900f
    fun angle(u: Float) = (2 * PI * turns * u - turn).toFloat()
    fun tall(u: Float): Float { val ends = (minOf(u, 1f - u) * 6f).coerceAtMost(1f); return high * ends * (if (t < 0f) 1.15f else 0.62f + swell(u, t)) * ((share - u) * 5f + 1f).coerceIn(0f, 1f) }
    fun at(i: Int, side: Int): Offset { val u = i / n.toFloat(); return Offset(a + (b - a) * u, y + side * tall(u) * sin(angle(u))) }
    // Piece by piece, the one that lies below first; the upper one has a seam of the ground, so that one sees which goes over which.
    for (i in 0 until n) {
        val u = (i + 0.5f) / n; val over = cos(angle(u)) >= 0f; val there = u <= share
        for (up in 0..1) {
            val mine = (up == 1) == over; if (!mine && !there) continue
            val p = at(i, if (mine) 1 else -1); val q = at(i + 1, if (mine) 1 else -1)
            if (up == 1 && there && abs(sin(angle(u))) < 0.55f) drawLine(ground, p, q, wide * 2.1f, StrokeCap.Butt)
            drawLine(if (mine) theirs else other, p, q, wide, StrokeCap.Round)
        }
    }
}

/** ms since it came, for as long as it is seen; -1 where nothing shall move. A call can last an hour: every second picture is enough for it. */
@Composable
private fun running(): () -> Float {
    val still = Ui.still; var now by remember { mutableLongStateOf(0L) }
    LaunchedEffect(still) { if (!still) { val from = withFrameMillis { it }; while (true) withFrameMillis { if (it - from - now >= 30) now = it - from } } }
    return { if (still) -1f else now.toFloat() }
}

/** The small sign beside words, as the strand of somebody who writes. */
@Composable
internal fun CordMark(color: Color, modifier: Modifier = Modifier) {
    val t = running(); val other = Ui.c.text3; val ground = Ui.c.bg
    Canvas(modifier.size(26.dp, 12.dp).clearAndSetSemantics { }) { cords(1.dp.toPx(), size.width - 1.dp.toPx(), size.height / 2, 3.4.dp.toPx(), 1.5f, 1.9.dp.toPx(), color, other, ground, t()) }
}

/** The same at a face in the list of chats. */
@Composable
internal fun CordBadge(color: Color, modifier: Modifier = Modifier) {
    val t = running(); val other = Ui.c.text3; val ground = Ui.c.bg; val c = Ui.c.surface
    Canvas(modifier.size(26.dp).clearAndSetSemantics { contentDescription = OTHER_CALL }) {
        drawCircle(ground); drawCircle(c, size.minDimension / 2 - 2.dp.toPx())
        cords(4.5.dp.toPx(), size.width - 4.5.dp.toPx(), size.height / 2, 4.dp.toPx(), 1f, 2.dp.toPx(), color, other, c, t())
    }
}

/** Below the bar of a chat: the call goes from one side of the page to the other. It winds itself on when it begins, and lets go when it is over. */
@Composable
internal fun CordStrip(on: Boolean, modifier: Modifier = Modifier) {
    val still = Ui.still; val share = remember { Animatable(if (on && still) 1f else 0f) }; val high = remember { Animatable(if (on && still) 1f else 0f) }
    var there by remember { mutableStateOf(on) }
    LaunchedEffect(on, still) {
        if (still) { there = on; val x = if (on) 1f else 0f; share.snapTo(x); high.snapTo(x); return@LaunchedEffect }
        if (on) { there = true; high.animateTo(1f, tween(260, easing = Film.enter)); share.animateTo(1.2f, tween(1_100, easing = Film.glide)) }
        else if (there) { share.animateTo(0f, tween(620, easing = Film.glide)); high.animateTo(0f, tween(240, easing = Film.leave)); there = false }
    }
    if (!there) return
    val t = running(); val theirs = Ui.dye.solid; val other = Ui.c.text3; val ground = Ui.c.bg
    Column(
        modifier.fillMaxWidth().clipToBounds().layout { m, k -> val p = m.measure(k); layout(p.width, (p.height * high.value).toInt()) { p.place(0, (p.height * (high.value - 1f)).toInt()) } }
            .clearAndSetSemantics { contentDescription = "$OTHER_CALL. $WAITS"; liveRegion = LiveRegionMode.Polite }.padding(top = 6.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.fillMaxWidth().height(32.dp)) { cords(-8.dp.toPx(), size.width + 8.dp.toPx(), size.height / 2, 7.dp.toPx(), size.width / 74.dp.toPx(), 3.2.dp.toPx(), theirs, other, ground, t(), share.value) }
        Say(WAITS, Type.caption, Modifier.padding(horizontal = 24.dp).graphicsLayer { alpha = high.value }, Ui.c.text2)
    }
}
private const val WAITS = "What you write waits for them"

// ---- it is told, and asked

/** Asks once whether contacts may see it, and once more three weeks later: when the app lies open on its first page and nothing else wants the person. "What is new" asks as well. */
@Composable
internal fun OffersCalls(nav: Nav, quiet: Boolean) {
    val a = LocalActs.current; val e = a.engine; val s by e.settings.collectAsStateWithLifecycle(); val busy by a.graph.calls.busy.collectAsStateWithLifecycle()
    var asks by rememberSaveable { mutableStateOf(false) }; val free = nav.stack.size == 1 && quiet && !busy && s.introDone && s.showsAny && !s.inCall
    LaunchedEffect(free) { if (free && !asks) { delay(2_500); if (e.offers.mayAsk(Offers.CALLS)) { asks = true; e.offers.asked(Offers.CALLS) } } }
    if (asks && free) AskCalls({ asks = false }) { asks = false; a.run { say(CALLS_ON) } }
}
internal const val CALLS_ON = "Your contacts see it from now on"

/** Yes is said here for the settings, the news and the question alike. */
internal suspend fun app.relay.Graph.showCalls() { engine.save { it.copy(inCall = true) }; engine.offers.done(Offers.CALLS) }

@Composable
private fun AskCalls(onNo: () -> Unit, onYes: () -> Unit) {
    val a = LocalActs.current
    Hanging("Show when you are on a call?", false, onNo, { a.run { graph.showCalls() }; onYes() }, {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            Say("While you speak on the phone or in another app, your contacts see “$OTHER_CALL” and know why you do not answer.", Type.body, color = Ui.c.text2)
            Say("Never with whom, and never in which app. This app does not know it either.", Type.bodySmall, color = Ui.c.text2)
        }
    }, head = { Box(Modifier.fillMaxWidth().height(64.dp).clearAndSetSemantics { }, Alignment.Center) { val t = running(); val theirs = Ui.dye.solid; val other = Ui.c.text3; val ground = Ui.c.surface
        Canvas(Modifier.fillMaxWidth().height(48.dp).clipToBounds()) { cords(-8.dp.toPx(), size.width + 8.dp.toPx(), size.height / 2, 12.dp.toPx(), size.width / 96.dp.toPx(), 5.dp.toPx(), theirs, other, ground, t()) } } }) { go ->
        Button("Not now", kind = Btn.TEXT, small = true, onClick = onNo)
        Button("Turn on", small = true, onClick = go)
    }
}
