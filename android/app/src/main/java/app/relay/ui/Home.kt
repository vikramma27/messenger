package app.relay.ui

import androidx.annotation.DrawableRes
import kotlinx.coroutines.delay
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Path
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.widthIn
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.games.PlayTab
import kotlinx.serialization.json.jsonPrimitive

/** The places of the app, in the order of the bar. */
enum class Spot(val label: String, @DrawableRes val icon: Int, @DrawableRes val on: Int) {
    CHATS("Chats", R.drawable.ic_chat_bubble, R.drawable.ic_chat_bubble_fill), STATUS("Status", R.drawable.ic_status, R.drawable.ic_status_fill), CALLS("Calls", R.drawable.ic_call, R.drawable.ic_call_fill),
    PLAY("Play", R.drawable.ic_casino, R.drawable.ic_casino_fill), ASSISTANT("Assistant", R.drawable.ic_assist, R.drawable.ic_assist_fill),
}

/** Whoever wants nothing to do with status switches it off in the settings; its place goes too. */
@Composable
internal fun firstBead() = 1f / (2 * spots().size)

@Composable
private fun spots(): List<Spot> {
    val s by LocalActs.current.engine.settings.collectAsStateWithLifecycle()
    return if (s.showStatus) Spot.entries else Spot.entries - Spot.STATUS
}

private val BAR = 80.dp

/** The places of the app. The bar below them never hides and never moves. */
@Composable
fun Home(nav: Nav, tab: @Composable () -> Unit = { Tab(nav) }) {
    if (room() == Room.MEDIUM) Row(Modifier.fillMaxSize()) { Rail(nav); Box(Modifier.weight(1f)) { tab() } }
    else Column(Modifier.fillMaxSize()) {
        // The bar's room is told to the page above it: a field there rises only by what the keyboard covers, not by the bar once more.
        Box(Modifier.weight(1f).fillMaxWidth().consumeWindowInsets(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom).add(WindowInsets(bottom = BAR)))) { tab() }
        BottomBar(nav)
    }
}

@Composable
fun Tab(nav: Nav) {
    val keep = rememberSaveableStateHolder()
    androidx.activity.compose.BackHandler(nav.tab != Spot.CHATS && nav.stack.size == 1) { nav.tab = Spot.CHATS }
    val gone = nav.tab !in spots()
    LaunchedEffect(gone) { if (gone) nav.tab = Spot.CHATS }
    val still = Ui.still
    val c = Ui.c
    val spots = spots()
    val way = remember { Turning(nav.tab) }
    if (way.at != nav.tab) { way.side = if (nav.tab.ordinal > way.at.ordinal) 1f else -1f; way.at = nav.tab }
    val dye = placeDye(nav.tab).solid
    // The whole room turns to the side the bead travels to; the new cloth hangs on a thread that comes up from the bar.
    androidx.compose.animation.AnimatedContent(nav.tab, Modifier.fillMaxSize().drawWithContent {
        drawContent()
        val t = way.coming ?: return@drawWithContent; val a = t.away()
        if (still || a <= 0.002f || a >= 0.998f) return@drawWithContent
        val x = if (way.side > 0f) size.width * a else size.width * (1f - a); val foot = size.width * (2 * spots.indexOf(nav.tab) + 1) / (2 * spots.size)
        val from = Offset(x, t.hem - 12.dp.toPx()); val to = Offset(foot, size.height + 8.dp.toPx())
        val slack = 46.dp.toPx() * (1f - a) * way.side
        cord(Path().apply { moveTo(from.x, from.y); cubicTo(from.x - slack, from.y + (to.y - from.y) * 0.4f, to.x + slack, to.y - (to.y - from.y) * 0.3f, to.x, to.y) }, dye.copy(alpha = (3f * a).coerceAtMost(1f)), 7.dp.toPx(), true)
        knot(from, dye, c.bg, 9.dp.toPx())
    }, { Film.place(targetState.ordinal - initialState.ordinal, still) }, label = "place") { at ->
        val away = transition.animateFloat({ tween(Film.PLACE, easing = ROOM) }, label = "turn") { if (it == EnterExitState.Visible) 0f else 1f }
        val turn = remember(still) { RoomTurn({ if (still) 0f else away.value }, { if (at == nav.tab) way.side else -way.side }) }
        if (at == nav.tab) way.coming = turn
        CompositionLocalProvider(LocalTurn provides turn) { keep.SaveableStateProvider(at) {
            when (at) { Spot.CHATS -> ChatList(); Spot.STATUS -> StatusTab(); Spot.CALLS -> CallsTab(); Spot.PLAY -> PlayTab(); Spot.ASSISTANT -> AssistantTab() }
        } }
    }
}

/** Which way the room turns, and the place that comes. Read only while drawing. */
private class Turning(var at: Spot) { var side = 1f; var coming: RoomTurn? = null }
/** The room starts at once, is half way after a tenth of a second and comes to rest without a jerk. */
private val ROOM = CubicBezierEasing(0.24f, 0.10f, 0.10f, 1f)

/** Every place has a cloth in a colour of its own. */
@Composable
fun placeDye(s: Spot): Dye = Ui.c.dyes[when (s) { Spot.CHATS -> 0; Spot.STATUS -> 1; Spot.CALLS -> 3; Spot.PLAY -> 6; Spot.ASSISTANT -> 5 }]

/** The stage of one of the places of the bar: its cloth, and always in the same corner this person's own picture. A wide screen has the picture in the rail. */
@Composable
fun HomeStage(
    spot: Spot, title: String = spot.label, cloth: HeadCloth = rememberCloth(), stand: Int = Stand.FULL, named: Modifier = Modifier, bar: (@Composable () -> Unit)? = null, steady: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {}, body: @Composable () -> Unit,
) {
    val nav = LocalNav.current
    PlaceStage(title, placeDye(spot), Figure.Icon(if (spot == Spot.CHATS) R.drawable.mark else spot.on), cloth = cloth, stand = stand, named = named, bar = bar, steady = steady, actions = { actions(); if (room() == Room.COMPACT) MyFace(38) { nav.go(Page.You) } }, body = body)
}

/** What the bar reports at a place: a number, or a dot with a meaning. */
private class Sign(val n: Int = 0, val dot: String? = null)

/** Unread chats, new status, missed calls, and whether it is somebody's turn: the only things the bar reports. */
@Composable
private fun signs(): Map<Spot, Sign> {
    val a = LocalActs.current
    val chats by remember { a.dao.chatListFlow() }.collectAsStateWithLifecycle(emptyList())
    val missed by remember { a.dao.missedFlow() }.collectAsStateWithLifecycle(0)
    val rooms by a.graph.tables.rooms.collectAsState()
    val now = a.engine.now()
    val minute = rememberNow(60_000)
    val me by a.engine.me.collectAsStateWithLifecycle()
    val stories by remember(minute / 60_000) { a.dao.storyGroupsFlow(minute) }.collectAsStateWithLifecycle(emptyList())
    val turn = rooms.values.any { it.status == "playing" && it.game?.get("turn")?.jsonPrimitive?.content == it.you.toString() }
    return mapOf(
        Spot.CHATS to Sign(chats.count { (it.chat.unread > 0 || it.chat.markedUnread) && !it.chat.archived && !it.chat.locked && it.chat.mutedUntil < now }), Spot.CALLS to Sign(missed),
        Spot.STATUS to Sign(dot = "new status".takeIf { stories.any { it.fresh > 0 && it.contact.id != me?.id } }), Spot.PLAY to Sign(dot = "your turn".takeIf { turn }),
    )
}

/** A thread runs along the top of the bar and sags at the place where you are; a bead lies in the dip. */
@Composable
private fun BottomBar(nav: Nav) {
    val c = Ui.c
    val spots = spots()
    val n = signs()
    val still = Ui.still
    val at by animateFloatAsState(spots.indexOf(nav.tab).coerceAtLeast(0).toFloat(), Motion.sag(still), label = "sag")
    val pluck = rememberPluck()
    LaunchedEffect(nav.tab) { if (!still) { delay(200); pluck.go() } }
    val room = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } / spots.size
    val torn = rememberTorn(); val dawn = LocalDawn.current
    val letters = letters(room - 8.dp)
    Row(
        Modifier.fillMaxWidth().background(c.bg).drawBehind {
            val x = size.width * (2 * at + 1) / (2 * spots.size)
            fun f(v: Float) = v.dp.toPx()
            val w = minOf(f(58f), size.width / spots.size * 0.78f) // the dip belongs to one place
            val swing = f(2.5f)
            val line = Path().apply {
                moveTo(0f, f(1f)); quadraticTo((x - w) / 2, f(1f) + swing * 2 * pluck.at(0.3f, 1f), (x - w), f(1f))
                cubicTo(x - w * 0.52f, f(1f), x - w * 0.45f, f(9f), x, f(9f)); cubicTo(x + w * 0.45f, f(9f), x + w * 0.52f, f(1f), x + w, f(1f))
                quadraticTo((x + w + size.width) / 2, f(1f) - swing * 2 * pluck.at(0.3f, 1f), size.width, f(1f))
            }
            val u = dawn?.share() ?: 1f
            // While the app opens, the line runs out from the bead to both sides.
            if (u < 1f) { val far = size.width * ((u - 0.62f) / 0.38f).coerceIn(0f, 1f); if (far > 0f) clipRect(x - far, -f(4f), x + far, f(24f)) { drawPath(line, c.ink, style = Stroke(f(1.5f), cap = StrokeCap.Round)) } }
            else if (torn.whole) drawPath(line, c.ink, style = Stroke(f(1.5f), cap = StrokeCap.Round))
            else torn(torn, line, x, w, c)
            if (u < 0.78f && dawn?.first == true) return@drawBehind
            drawCircle(c.ink, f(3.5f), Offset(x, f(9.5f)))
        }.navigationBarsPadding().height(BAR).selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) { spots.forEach { s -> Place(s, nav.tab == s, n[s], letters, Modifier.weight(1f).fillMaxHeight()) { nav.tab = s } } }
}

@Composable
fun Rail(nav: Nav) {
    val c = Ui.c
    val n = signs()
    val letters = letters(72.dp)
    val tops = remember { mutableStateMapOf<Spot, Float>() }
    val y by animateFloatAsState(tops[nav.tab] ?: 0f, Motion.sag(Ui.still), label = "sag")
    Column(
        Modifier.width(88.dp).fillMaxHeight().background(c.bg).drawBehind {
            val w = size.width - 1.dp.toPx(); fun f(v: Float) = v.dp.toPx()
            drawPath(Path().apply { moveTo(w, 0f); lineTo(w, y - f(58f)); cubicTo(w, y - f(30f), w - f(8f), y - f(26f), w - f(8f), y); cubicTo(w - f(8f), y + f(26f), w, y + f(30f), w, y + f(58f)); lineTo(w, size.height) }, c.ink, style = Stroke(f(1.5f)))
            drawCircle(c.ink, f(3.5f), Offset(w - f(8.5f), y))
        }.systemBarsPadding().padding(vertical = if (low()) 4.dp else 12.dp).selectableGroup(),
        Arrangement.spacedBy(if (low()) 2.dp else 8.dp), Alignment.CenterHorizontally,
    ) {
        // A phone that lies on its side is too low for all of it below each other: what is new and one's own face stand beside each other then, and the places are signs without words.
        if (low()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp, 48.dp).clickable(quiet(), null, role = Role.Button) { nav.tab = Spot.CHATS; nav.go(Page.NewChat) }.semantics { contentDescription = "New chat" }, Alignment.Center) { Box(Modifier.size(38.dp).clip(Shape.m).background(c.ink), Alignment.Center) { Glyph(R.drawable.ic_edit, size = 20.dp, tint = c.bg) } }
                Box(Modifier.size(44.dp, 48.dp), Alignment.Center) { MyFace(34) { nav.go(Page.You) } }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                spots().forEach { s -> Place(s, nav.tab == s, n[s], letters, Modifier.width(80.dp).height(48.dp).onGloballyPositioned { tops[s] = it.positionInRoot().y + it.size.height / 2f }, words = false) { nav.tab = s } }
            }
        } else {
            Fab(R.drawable.ic_edit, "New chat") { nav.tab = Spot.CHATS; nav.go(Page.NewChat) }
            Spacer(Modifier.height(8.dp))
            spots().forEach { s -> Place(s, nav.tab == s, n[s], letters, Modifier.width(80.dp).height(68.dp).onGloballyPositioned { tops[s] = it.positionInRoot().y + it.size.height / 2f }) { nav.tab = s } }
            Spacer(Modifier.weight(1f))
            MyFace(40) { nav.go(Page.You) }
        }
    }
}

private fun placeStyle(size: TextUnit, on: Boolean) = Type.labelSmall.copy(fontSize = size, lineHeight = size * 1.35f, fontWeight = FontWeight(if (on) 680 else 500), textAlign = TextAlign.Center)

/** One size for all the places: the bar keeps its height at every text size, and the longest word stays clear of its neighbour and of the edge. */
@Composable
private fun letters(room: Dp): TextUnit {
    val d = LocalDensity.current
    val measure = rememberTextMeasurer()
    val spots = spots()
    return remember(d, room, spots) {
        with(d) {
            val px = minOf(13.sp.toPx(), 15.dp.toPx())
            val widest = spots.maxOf { measure.measure(it.label, placeStyle(px.toSp(), true), maxLines = 1, softWrap = false).size.width }
            (px * minOf(1f, room.toPx() / widest)).toSp()
        }
    }
}

@Composable
private fun Place(d: Spot, on: Boolean, sign: Sign?, letters: TextUnit, modifier: Modifier, words: Boolean = true, onClick: () -> Unit) {
    val c = Ui.c
    val n = sign?.n ?: 0
    val said = d.label + when { n > 0 -> ", $n new"; sign?.dot != null -> ", ${sign.dot}"; else -> "" }
    val tap = haptics()
    Column(modifier.clickable(quiet(), null, role = Role.Tab) { tap.play(Tap.PICK); onClick() }.semantics(mergeDescendants = true) { selected = on; contentDescription = said }.padding(top = if (words) 10.dp else 0.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp, 30.dp), Alignment.Center) {
            Glyph(if (on) d.on else d.icon, Modifier.leaps(d, on), tint = if (on) c.text else c.text2)
            if (n > 0) Box(Modifier.align(Alignment.TopEnd).offset(0.dp, (-4).dp).clip(Shape.full).background(c.bg).padding(2.dp).heightIn(min = 19.dp).widthIn(min = 19.dp).clip(Shape.full).background(c.ink).padding(horizontal = 5.dp), Alignment.Center) { Text(if (n > 99) "99+" else "$n", Modifier.clearAndSetSemantics { }, color = c.onInk, style = Type.meta.copy(fontSize = letters * 0.88f, fontWeight = FontWeight(650))) }
            if (sign?.dot != null) Box(Modifier.align(Alignment.TopEnd).offset((-12).dp, 1.dp).size(9.dp).clip(Shape.full).background(c.dyes[0].solid))
        }
        if (words) Whole(d.label, placeStyle(letters, on), Modifier.clearAndSetSemantics { testTag = "place" }, if (on) c.text else c.text2)
    }
}

/** This person's own picture, as the way to their page. While their status is up it wears their ring, with a sign for news. */
@Composable
fun MyFace(side: Int, onClick: () -> Unit) {
    val me by LocalActs.current.engine.me.collectAsStateWithLifecycle()
    val ring = rememberMyRing()
    val dye = me?.let { dyeOf(it.id).solid } ?: Ui.dye.solid
    Box(Modifier.size(48.dp).clip(Shape.full).clickable(onClickLabel = "Profile and settings", role = Role.Button, onClick = onClick)
        .semantics { contentDescription = "You" + (ring?.takeIf { it.up }?.let { ", " + myRingWords(it).replaceFirstChar(Char::lowercase) } ?: "") }, Alignment.Center) {
        me?.let { Box(Modifier.size(side.dp).myRing(ring, dye, ((48 - side) / 2 - 1).coerceIn(2, 4).dp)) { Avatar(it.id, it.name, it.picture, side.dp) } }
    }
}

/** The sign of a place gives a jump of its own when one goes there: the bubble hops, the ring turns, the telephone rings, the die rolls, the threads twist. */
@Composable
private fun Modifier.leaps(s: Spot, on: Boolean): Modifier {
    val u = remember { Animatable(1f) }; val still = Ui.still; val was = remember { booleanArrayOf(on) }
    LaunchedEffect(on) { if (on && !was[0] && !still) { was[0] = true; u.snapTo(0f); u.animateTo(1f, tween(560, easing = LinearEasing)) }; was[0] = on; if (!on) u.snapTo(1f) }
    return graphicsLayer {
        val v = u.value; if (v >= 1f) return@graphicsLayer
        val hop = kotlin.math.sin(Math.PI.toFloat() * minOf(1f, v / 0.62f)); val rest = (1f - v) * (1f - v)
        translationY = -17.dp.toPx() * hop; scaleX = 1f + 0.42f * hop; scaleY = scaleX
        when (s) {
            Spot.CHATS -> { val land = if (v > 0.62f) kotlin.math.sin(Math.PI.toFloat() * (v - 0.62f) / 0.38f) else 0f; scaleX += 0.26f * land; scaleY -= 0.26f * land; rotationZ = -20f * hop }
            Spot.STATUS -> rotationZ = 360f * Film.glide.transform(v)
            Spot.CALLS -> rotationZ = 30f * rest * kotlin.math.sin(v * 44f)
            Spot.PLAY -> { rotationZ = 270f * Film.glide.transform(v) + 90f * v; rotationX = 180f * hop * rest }
            Spot.ASSISTANT -> rotationY = 360f * Film.glide.transform(v)
        }
    }
}

// ---- lost and found again

/** The thread of the bar as the picture of the connection: [gap] 0 whole, 1 torn; [light] runs along it when it is whole again. */
@androidx.compose.runtime.Stable
internal class Torn { val gap = Animatable(0f); val light = Animatable(1f); val sway = Pluck(); val whole get() = gap.value == 0f && light.value >= 1f }

/** Torn when the connection has been gone for as long as the words about it take to appear. */
@Composable
private fun rememberTorn(): Torn {
    val a = LocalActs.current; val still = Ui.still
    val on by a.engine.online.collectAsStateWithLifecycle(); val wanted by a.engine.wanted.collectAsStateWithLifecycle()
    val lost = wanted && on != app.relay.core.Online.ON
    val x = remember { Torn() }; val feel = haptics()
    LaunchedEffect(lost, still) {
        if (lost) { delay(4_000); if (still) x.gap.snapTo(1f) else { x.light.snapTo(1f); x.gap.animateTo(1f, tween(420, easing = LinearEasing)); x.sway.go() } }
        else if (x.gap.value > 0f) { if (still) x.gap.snapTo(0f) else { x.light.snapTo(0f); x.gap.animateTo(0f, tween(340, easing = Film.glide)); feel.play(Tap.LOCK); x.light.animateTo(1f, tween(760, easing = LinearEasing)) } }
    }
    return x
}

/** Two ends that hang from the bar, open into their fibres; caught, they are drawn up and tied, and a light runs along the thread. */
private fun DrawScope.torn(t: Torn, line: Path, bead: Float, dip: Float, c: Palette) {
    val g = t.gap.value; val f = density
    // It tears beside the bead, where there is most of it.
    val m = if (bead + dip < size.width * 0.62f) (bead + dip + size.width) / 2 else (bead - dip) / 2
    if (g <= 0f) {
        val v = t.light.value; val x = -60f * f + (size.width + 120f * f) * v
        drawPath(line, c.ink, style = Stroke(1.5f * f, cap = StrokeCap.Round))
        clipRect(x - 74f * f, -f * 14, x + 26f * f, f * 40) { drawPath(line, c.dyes[1].solid.copy(alpha = 0.35f), style = Stroke(12f * f, cap = StrokeCap.Round)); drawPath(line, c.dyes[1].solid, style = Stroke(5f * f, cap = StrokeCap.Round)) }
        val k = (1f - v).let { it * it }; if (k > 0f) knot(Offset(m, f), c.ink, c.bg, 6f * f + 4f * f * k)
        return
    }
    val open = 26f * f * g; val fall = 44f * f * g * g
    clipRect(-f, -f * 4, m - open - 18f * f, f * 60) { drawPath(line, c.ink, style = Stroke(1.5f * f, cap = StrokeCap.Round)) }
    clipRect(m + open + 18f * f, -f * 4, size.width + f, f * 60) { drawPath(line, c.ink, style = Stroke(1.5f * f, cap = StrokeCap.Round)) }
    for (s in listOf(-1f, 1f)) {
        val from = Offset(m + s * (open + 18f * f), f); val sway = 9f * f * t.sway.at(0.5f, 1f)
        val end = Offset(m + s * (open * 0.42f + 3f * f) + sway * s, f + fall)
        drawPath(Path().apply { moveTo(from.x, from.y); cubicTo(from.x - s * 13f * f, from.y, end.x + s * 2f * f, end.y - 22f * f * g, end.x, end.y) }, c.danger, style = Stroke(2.6f * f, cap = StrokeCap.Round))
        for (i in -2..2) drawPath(Path().apply { moveTo(end.x, end.y); quadraticTo(end.x + i * 1.5f * f, end.y + 5f * f * g, end.x + i * 4.2f * f + sway * 0.5f, end.y + (12f - kotlin.math.abs(i) * 2f) * f * g) }, c.danger, style = Stroke(1.2f * f, cap = StrokeCap.Round))
    }
}
