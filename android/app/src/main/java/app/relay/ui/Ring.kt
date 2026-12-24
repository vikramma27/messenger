package app.relay.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.core.Contact
import app.relay.core.Engine
import app.relay.core.Kv
import app.relay.core.StoryGroup
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// The ring: whoever has a status wears a thread round their picture, one piece for each part. A part not seen yet is a strong
// thread in their dye, a seen one a thin plain one, so seen and unseen differ by shape, not by colour alone. When a status arrives
// the thread runs round once and glows as it closes; when a place opens, the unseen rings make one slow turn; then all rests.

/** How long the ring moves. The arrival stays under 700 ms; the turn on opening is slow and happens once. */
object RingFilm {
    const val ARRIVE = 680
    const val DRAWN = 0.7f // share of the arrival in which the thread runs round; the glow follows as it closes
    const val TURN = 1100
    const val TURN_BY = -34f
}

/** How far the ring is in its movement: [drawn] how much of the thread is round (1 = closed), [glow] the light as it closes, [turn] in degrees. */
@Immutable data class RingPose(val drawn: Float = 1f, val glow: Float = 0f, val turn: Float = 0f) {
    companion object {
        /** The arrival at [u] (0 to 1). */
        fun arrive(u: Float) = RingPose(Film.enter.transform((u / RingFilm.DRAWN).coerceIn(0f, 1f)), if (u <= 0.55f || u >= 1f) 0f else sin(PI.toFloat() * (u - 0.55f) / 0.45f))
        fun turn(u: Float) = RingPose(turn = RingFilm.TURN_BY * (1f - Film.glide.transform(u.coerceIn(0f, 1f))))
        val REST = RingPose()
    }
}

/** How far outside a picture of [size] its ring runs. */
fun ringOut(size: Dp): Dp = (size.value * 0.09f).coerceIn(3f, 5f).dp

/**
 * The ring around a round picture filling this scope: [parts] pieces from twelve o'clock, the last [fresh] not seen yet.
 * [left]: the share of the day still to come (one's own ring); after it the thread is thin, and a knot marks where the day stands.
 * [send]: while a part is sent, the thread runs round as far as it got, over a thin plain circle.
 */
fun DrawScope.ringOf(
    parts: Int, fresh: Int, dye: Color, plain: Color, out: Float, pose: RingPose = RingPose.REST, left: Float = 1f, send: Float? = null,
) {
    val r = size.minDimension / 2 + out
    val tl = Offset(center.x - r, center.y - r); val box = Size(r * 2, r * 2)
    val thick = 2.6.dp.toPx(); val thin = 1.2.dp.toPx()
    fun at(deg: Float) = Offset(center.x + r * cos(deg * PI.toFloat() / 180f), center.y + r * sin(deg * PI.toFloat() / 180f))
    val top = -90f + pose.turn
    if (send != null) {
        drawArc(plain, 0f, 360f, false, tl, box, style = Stroke(thin))
        val sweep = 360f * send.coerceIn(0f, 1f)
        if (sweep > 0.5f) drawArc(dye, -90f, sweep, false, tl, box, style = Stroke(thick, cap = StrokeCap.Round))
        drawCircle(dye, thick * 1.25f, at(-90f + sweep))
        return
    }
    if (parts <= 0) return
    val gap = if (parts > 1) minOf(14f, 120f / parts) else 0f
    val part = 360f / parts
    val cap = if (parts > 12) StrokeCap.Butt else StrokeCap.Round
    val reach = 360f * pose.drawn // the thread runs round as far as this
    val day = 360f * left.coerceIn(0f, 1f)
    for (i in 0 until parts) {
        val from = i * part + gap / 2
        val to = minOf((i + 1) * part - gap / 2, reach)
        if (to <= from) break
        val new = i >= parts - fresh
        // Within the day still to come the part is strong; the part of the day that is over is thin.
        val strong = minOf(to, day)
        if (strong > from) {
            if (pose.glow > 0f && new) drawArc(dye.copy(alpha = 0.2f * pose.glow), top + from, strong - from, false, tl, box, style = Stroke(thick + 7.dp.toPx() * pose.glow, cap = StrokeCap.Round))
            drawArc(if (new) dye else plain, top + from, strong - from, false, tl, box, style = Stroke(if (new) thick else thin, cap = cap))
        }
        if (to > maxOf(from, strong)) drawArc(plain, top + maxOf(from, strong), to - maxOf(from, strong), false, tl, box, style = Stroke(thin, cap = cap))
    }
    if (pose.drawn < 1f) drawCircle(dye, thick * 1.25f, at(top + reach)) // the end of the thread, as it runs
    else if (left < 1f) drawCircle(dye, thick * 1.1f, at(top + day)) // where the day stands
}

/** The movement of one ring: the arrival when [latest] grows while it is shown, one turn when it is first shown with something new. */
@Stable
class RingMotion(moving: Boolean) {
    internal val arrive = Animatable(1f)
    internal val turn = Animatable(if (moving) 0f else 1f)
    val pose: RingPose get() = if (arrive.value < 1f) RingPose.arrive(arrive.value) else if (turn.value < 1f) RingPose.turn(turn.value) else RingPose.REST
}

/** [latest]: the newest part, null while not known yet (what is there when a place opens is no arrival). */
@Composable
fun rememberRingMotion(latest: Long?, fresh: Boolean, turn: Boolean = fresh): RingMotion {
    val still = Ui.still
    val m = remember { RingMotion(turn && !still) }
    var known by remember { mutableLongStateOf(latest ?: -1L) }
    LaunchedEffect(Unit) { if (m.turn.value < 1f) m.turn.animateTo(1f, tween(RingFilm.TURN, easing = LinearEasing)) }
    LaunchedEffect(latest) {
        if (latest == null) return@LaunchedEffect
        val grew = known >= 0 && latest > known
        known = latest
        if (!grew || !fresh || still) return@LaunchedEffect
        m.turn.snapTo(1f)
        m.arrive.snapTo(0f)
        m.arrive.animateTo(1f, tween(RingFilm.ARRIVE, easing = LinearEasing))
    }
    return m
}

/** A ring round this round thing, drawn only: nothing is laid out again when a status comes or goes. */
@Composable
fun Modifier.statusRing(parts: Int, fresh: Int, dye: Color, latest: Long, out: Dp, plain: Color = Ui.c.lineStrong): Modifier {
    val m = rememberRingMotion(latest, fresh > 0)
    return drawBehind { ringOf(parts, fresh, dye, plain, out.toPx(), m.pose) }
}

fun ringWords(parts: Int, fresh: Int) = when {
    fresh <= 0 -> "Status, seen"
    fresh == parts -> if (parts == 1) "New status" else "New status, $parts parts"
    else -> "New status, $fresh of $parts parts new"
}

// ---- who has a status: one list for the whole app, renewed at the minute so that a status that ended goes by itself

private val rings = java.util.WeakHashMap<Engine, StateFlow<Map<String, StoryGroup>>>()

/** They live as long as the engine: once it stops, nobody asks its database any more. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun ringsOf(e: Engine): StateFlow<Map<String, StoryGroup>> = synchronized(rings) {
    rings.getOrPut(e) {
        flow { while (true) { emit(Unit); delay(60_000 - e.now() % 60_000) } } // a status that ended goes at the minute
            .flatMapLatest { e.dao.storyGroupsFlow(e.now()) }.map { l -> l.associateBy { it.contact.id } }
            .stateIn(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate), SharingStarted.WhileSubscribed(5_000), emptyMap())
    }
}

@Composable
fun rememberRings(): Map<String, StoryGroup> {
    val a = LocalActs.current
    val on = a.engine.settings.collectAsStateWithLifecycle().value.showStatus
    val f = remember(a.engine) { ringsOf(a.engine) }
    val all = f.collectAsStateWithLifecycle().value
    val me = a.engine.me.collectAsStateWithLifecycle().value?.id
    return if (!on) emptyMap() else if (me != null && me in all) all - me else all
}

/**
 * A ring around a picture while the person has a status that is up (muted and blocked people have none). A tap opens the status;
 * a long press their page, where [person] says that it is not already open.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StatusRing(id: String, size: Dp, modifier: Modifier = Modifier, person: Boolean = true, content: @Composable () -> Unit) {
    val g = rememberRings()[id]
    val nav = LocalNav.current
    if (g == null) return Box(modifier) { content() }
    Box(modifier.statusRing(g.count, g.fresh, dyeOf(id).solid, g.latest, ringOut(size)).clip(CircleShape)
        .combinedClickable(onClickLabel = "Show the status", onLongClickLabel = if (person) "Their page" else null, onLongClick = if (person) ({ nav.go(Page.Info(id)) }) else null) { nav.go(Page.Status(id)) }
        .semantics { contentDescription = ringWords(g.count, g.fresh) }) { content() }
}

// ---- one's own ring

/**
 * This person's own status as their ring shows it: [parts] up, until [ends]; [sending] how far a part being sent got;
 * [failed] a part did not go; [news] somebody saw it since they last looked; [viewers] who saw it, the latest first.
 */
@Immutable
class MyRing(
    val parts: Int, val latest: Long, val ends: Long, val now: Long, val sending: Float? = null, val failed: Boolean = false, val news: Boolean = false,
    val viewers: List<Contact> = emptyList(),
) {
    val left: Float get() = ((ends - now).toFloat() / DAY).coerceIn(0f, 1f)
    /** Nothing is up: kept so that the first part to arrive is seen arriving. */
    val up get() = parts > 0 || sending != null
    companion object { const val DAY = 24 * 3_600_000L }
}

/** "14 h left", "40 min left". */
fun leftWords(ends: Long, now: Long): String {
    val m = ((ends - now) / 60_000).coerceAtLeast(1)
    return if (m >= 60) "${m / 60} h left" else "$m min left"
}

fun myRingWords(r: MyRing): String = buildString {
    append("Your status")
    when {
        r.sending != null -> append(" is being sent, ${(r.sending * 100).toInt()}%")
        else -> append(": ${plural(r.parts, "part")}, ${leftWords(r.ends, r.now)}")
    }
    if (r.failed) append(", a part was not sent")
    if (r.news) append(", new viewers")
}

/** When this person last looked at who saw their status: what came after is new. */
object MyLook {
    const val KEY = "status/looked"
    fun mark(t: app.relay.core.Tx, at: Long) = t.put(Kv(KEY, at.toString().encodeToByteArray()))
}

/** This person's own ring, or null while they have no status up. */
@OptIn(ExperimentalCoroutinesApi::class)
@Composable
fun rememberMyRing(): MyRing? {
    val a = LocalActs.current
    val me = a.engine.me.collectAsStateWithLifecycle().value?.id ?: return null
    val now = rememberMinute()
    val loaded by remember(me, now) { a.dao.storiesFlow(me, now) }.collectAsStateWithLifecycle(null)
    val stories = loaded.orEmpty()
    val seen by remember(me, now) { a.dao.myViewersFlow(me, now) }.collectAsStateWithLifecycle(emptyList())
    val last by remember(me, now) { a.dao.myLastViewFlow(me, now) }.collectAsStateWithLifecycle(null)
    val looked by remember { a.dao.kvFlow(MyLook.KEY) }.collectAsStateWithLifecycle(null)
    val posting by a.engine.media.posting.collectAsStateWithLifecycle()
    val refused by a.engine.media.refused.collectAsStateWithLifecycle()
    val sending = posting.values.takeIf { it.isNotEmpty() }?.let { p -> p.sumOf { it.share.toDouble() }.toFloat() / p.size }
    if (stories.isEmpty() && sending == null) return if (loaded == null) null else MyRing(0, 0L, now, now)
    val lookedAt = looked?.decodeToString()?.toLongOrNull() ?: 0L
    return MyRing(
        stories.size, stories.maxOfOrNull { it.at } ?: 0L, stories.maxOfOrNull { it.expiresAt } ?: now, now, sending,
        stories.any { "story:${it.guid}" in refused }, (last ?: 0L) > lookedAt, seen.map { it.contact },
    )
}

/** The common clock, renewed at each new minute. */
@Composable
fun rememberMinute(): Long {
    val e = LocalActs.current.engine
    var now by remember { mutableLongStateOf(e.now()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000 - e.now() % 60_000 + 50); now = e.now() } }
    return now
}

/**
 * One's own ring round this round thing: the parts, the share of the day still to come, the thread running round while a part
 * is sent. [sign]: a small dot when somebody saw it since the last look, a warning when a part did not go.
 */
@Composable
fun Modifier.myRing(r: MyRing?, dye: Color, out: Dp, sign: Boolean = true): Modifier {
    val c = Ui.c
    val m = rememberRingMotion(r?.latest, true, turn = false)
    if (r == null || !r.up) return this
    return drawBehind { ringOf(r.parts, r.parts, dye, c.lineStrong, out.toPx(), m.pose, r.left, r.sending) }.then(if (!sign || !r.failed && !r.news) Modifier else Modifier.drawWithContentAfter {
        val rr = size.minDimension / 2; val d = rr * 0.7071f
        val at = Offset(center.x + d, center.y + d)
        if (r.failed) {
            val k = 7.dp.toPx()
            drawCircle(c.bg, k + 2.dp.toPx(), at); drawCircle(c.danger, k, at)
            drawLine(c.onDanger, at - Offset(0f, k * 0.5f), at + Offset(0f, k * 0.12f), 1.8.dp.toPx(), StrokeCap.Round)
            drawCircle(c.onDanger, 1.1.dp.toPx(), at + Offset(0f, k * 0.5f))
        } else knot(at, dye, c.bg, 4.dp.toPx(), ring = 2.dp.toPx())
    })
}

private fun Modifier.drawWithContentAfter(block: DrawScope.() -> Unit) = drawWithContent { drawContent(); block() }
