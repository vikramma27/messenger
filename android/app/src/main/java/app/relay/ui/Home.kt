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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.animation.core.animateFloatAsState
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
    // The page follows the bead along the bar's thread: it comes in from the side the bead travels to.
    androidx.compose.animation.AnimatedContent(nav.tab, Modifier.fillMaxSize(), { Film.place(targetState.ordinal - initialState.ordinal, still) }, label = "place") { at ->
        keep.SaveableStateProvider(at) {
            when (at) { Spot.CHATS -> ChatList(); Spot.STATUS -> StatusTab(); Spot.CALLS -> CallsTab(); Spot.PLAY -> PlayTab(); Spot.ASSISTANT -> AssistantTab() }
        }
    }
}

/**
 * The head of each place: its name, what can be done there, and always in the same corner this person's own picture, the way to
 * the profile and the settings. A wide screen has the picture in the rail.
 */
@Composable
fun HomeBar(title: String, line: Boolean = false, actions: @Composable RowScope.() -> Unit = {}) {
    val nav = LocalNav.current
    TopBar(title, line = line) { actions(); if (room() == Room.COMPACT) MyFace(38) { nav.go(Page.You) } }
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
    val letters = letters(room - 8.dp)
    Row(
        Modifier.fillMaxWidth().background(c.bg).drawBehind {
            val x = size.width * (2 * at + 1) / (2 * spots.size)
            fun f(v: Float) = v.dp.toPx()
            val w = minOf(f(58f), size.width / spots.size * 0.78f) // the dip belongs to one place
            val swing = f(2.5f)
            drawPath(Path().apply {
                moveTo(0f, f(1f)); quadraticTo((x - w) / 2, f(1f) + swing * 2 * pluck.at(0.3f, 1f), (x - w), f(1f))
                cubicTo(x - w * 0.52f, f(1f), x - w * 0.45f, f(9f), x, f(9f)); cubicTo(x + w * 0.45f, f(9f), x + w * 0.52f, f(1f), x + w, f(1f))
                quadraticTo((x + w + size.width) / 2, f(1f) - swing * 2 * pluck.at(0.3f, 1f), size.width, f(1f))
            }, c.ink, style = Stroke(f(1.5f), cap = StrokeCap.Round))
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
        }.systemBarsPadding().padding(vertical = 12.dp).selectableGroup(),
        Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally,
    ) {
        Fab(R.drawable.ic_edit, "New chat") { nav.tab = Spot.CHATS; nav.go(Page.NewChat) }
        Spacer(Modifier.height(8.dp))
        spots().forEach { s -> Place(s, nav.tab == s, n[s], letters, Modifier.width(80.dp).height(68.dp).onGloballyPositioned { tops[s] = it.positionInRoot().y + it.size.height / 2f }) { nav.tab = s } }
        Spacer(Modifier.weight(1f))
        MyFace(40) { nav.go(Page.You) }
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
private fun Place(d: Spot, on: Boolean, sign: Sign?, letters: TextUnit, modifier: Modifier, onClick: () -> Unit) {
    val c = Ui.c
    val n = sign?.n ?: 0
    val said = d.label + when { n > 0 -> ", $n new"; sign?.dot != null -> ", ${sign.dot}"; else -> "" }
    val tap = haptics()
    Column(modifier.clickable(quiet(), null, role = Role.Tab) { tap.play(Tap.PICK); onClick() }.semantics(mergeDescendants = true) { selected = on; contentDescription = said }.padding(top = 10.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp, 30.dp), Alignment.Center) {
            Glyph(if (on) d.on else d.icon, tint = if (on) c.text else c.text2)
            if (n > 0) Box(Modifier.align(Alignment.TopEnd).offset(0.dp, (-4).dp).clip(Shape.full).background(c.bg).padding(2.dp).heightIn(min = 19.dp).widthIn(min = 19.dp).clip(Shape.full).background(c.ink).padding(horizontal = 5.dp), Alignment.Center) { Text(if (n > 99) "99+" else "$n", Modifier.clearAndSetSemantics { }, color = c.onInk, style = Type.meta.copy(fontSize = letters * 0.88f, fontWeight = FontWeight(650))) }
            if (sign?.dot != null) Box(Modifier.align(Alignment.TopEnd).offset((-12).dp, 1.dp).size(9.dp).clip(Shape.full).background(c.dyes[0].solid))
        }
        Whole(d.label, placeStyle(letters, on), Modifier.clearAndSetSemantics { testTag = "place" }, if (on) c.text else c.text2)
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
