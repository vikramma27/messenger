package app.relay.ui

import androidx.annotation.DrawableRes
import kotlinx.coroutines.delay
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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

private class Dest(val label: String, @DrawableRes val icon: Int, @DrawableRes val on: Int)
private val DESTS = listOf(
    Dest("Chats", R.drawable.ic_chat_bubble, R.drawable.ic_chat_bubble_fill), Dest("Calls", R.drawable.ic_call, R.drawable.ic_call_fill),
    Dest("Play", R.drawable.ic_casino, R.drawable.ic_casino_fill), Dest("Assistant", R.drawable.ic_assist, R.drawable.ic_assist_fill),
)

/** The four places of the app. The bar below them never hides and never moves. */
@Composable
fun Home(nav: Nav) {
    if (room() == Room.MEDIUM) Row(Modifier.fillMaxSize()) { Rail(nav); Box(Modifier.weight(1f)) { Tab(nav) } }
    else Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) { Tab(nav) }
        BottomBar(nav)
    }
}

@Composable
fun Tab(nav: Nav) {
    val keep = rememberSaveableStateHolder()
    androidx.activity.compose.BackHandler(nav.tab != 0 && nav.stack.size == 1) { nav.tab = 0 }
    keep.SaveableStateProvider(nav.tab) {
        when (nav.tab) { 0 -> ChatList(); 1 -> CallsTab(); 2 -> PlayTab(); else -> AssistantTab() }
    }
}

/** Unread chats, missed calls, and whether it is somebody's turn: the only things the bar reports. */
@Composable
private fun counts(): List<Int> {
    val a = LocalActs.current
    val chats by remember { a.dao.chatListFlow() }.collectAsStateWithLifecycle(emptyList())
    val missed by remember { a.dao.missedFlow() }.collectAsStateWithLifecycle(0)
    val rooms by a.graph.tables.rooms.collectAsState()
    val now = a.engine.now()
    val turn = rooms.values.any { it.status == "playing" && it.game?.get("turn")?.jsonPrimitive?.content == it.you.toString() }
    return listOf(chats.count { (it.chat.unread > 0 || it.chat.markedUnread) && !it.chat.archived && it.chat.mutedUntil < now }, missed, if (turn) -1 else 0, 0)
}

/** A thread runs along the top of the bar and sags at the place where you are; a bead lies in the dip. */
@Composable
private fun BottomBar(nav: Nav) {
    val c = Ui.c
    val n = counts()
    val still = Ui.still
    val at by animateFloatAsState(nav.tab.toFloat(), Motion.sag(still), label = "sag")
    val pluck = rememberPluck()
    LaunchedEffect(nav.tab) { if (!still) { delay(200); pluck.go() } }
    Row(
        Modifier.fillMaxWidth().background(c.bg).drawBehind {
            val x = size.width * (2 * at + 1) / 8
            fun f(v: Float) = v.dp.toPx()
            val swing = f(2.5f)
            drawPath(Path().apply {
                moveTo(0f, f(1f)); quadraticTo((x - f(58f)) / 2, f(1f) + swing * 2 * pluck.at(0.3f, 1f), (x - f(58f)), f(1f))
                cubicTo(x - f(30f), f(1f), x - f(26f), f(9f), x, f(9f)); cubicTo(x + f(26f), f(9f), x + f(30f), f(1f), x + f(58f), f(1f))
                quadraticTo((x + f(58f) + size.width) / 2, f(1f) - swing * 2 * pluck.at(0.3f, 1f), size.width, f(1f))
            }, c.ink, style = Stroke(f(1.5f), cap = StrokeCap.Round))
            drawCircle(c.ink, f(3.5f), Offset(x, f(9.5f)))
        }.navigationBarsPadding().height(80.dp).selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) { DESTS.forEachIndexed { i, d -> Place(d, nav.tab == i, n[i], Modifier.weight(1f).fillMaxHeight()) { nav.tab = i } } }
}

@Composable
fun Rail(nav: Nav) {
    val c = Ui.c
    val n = counts()
    var you by remember { mutableStateOf(false) }
    val tops = remember { mutableStateMapOf<Int, Float>() }
    val y by animateFloatAsState(tops[nav.tab] ?: 0f, Motion.sag(Ui.still), label = "sag")
    Column(
        Modifier.width(88.dp).fillMaxHeight().background(c.bg).drawBehind {
            val w = size.width - 1.dp.toPx(); fun f(v: Float) = v.dp.toPx()
            drawPath(Path().apply { moveTo(w, 0f); lineTo(w, y - f(58f)); cubicTo(w, y - f(30f), w - f(8f), y - f(26f), w - f(8f), y); cubicTo(w - f(8f), y + f(26f), w, y + f(30f), w, y + f(58f)); lineTo(w, size.height) }, c.ink, style = Stroke(f(1.5f)))
            drawCircle(c.ink, f(3.5f), Offset(w - f(8.5f), y))
        }.systemBarsPadding().padding(vertical = 12.dp).selectableGroup(),
        Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally,
    ) {
        Fab(R.drawable.ic_edit, "New chat") { nav.tab = 0; nav.go(Page.NewChat) }
        Spacer(Modifier.height(8.dp))
        DESTS.forEachIndexed { i, d -> Place(d, nav.tab == i, n[i], Modifier.width(80.dp).height(72.dp).onGloballyPositioned { tops[i] = it.positionInRoot().y + it.size.height / 2f }) { nav.tab = i } }
        Spacer(Modifier.weight(1f))
        MyFace(44) { you = true }
    }
    if (you) YouSheet { you = false }
}

@Composable
private fun Place(d: Dest, on: Boolean, n: Int, modifier: Modifier, onClick: () -> Unit) {
    val c = Ui.c
    val said = d.label + when { n > 0 -> ", $n new"; n < 0 -> ", your turn"; else -> "" }
    val tap = haptics()
    val px = with(LocalDensity.current) { minOf(13.sp.toPx(), 17.dp.toPx()).toSp() } // the bar keeps its height at every text size
    Column(modifier.clickable(quiet(), null, role = Role.Tab) { tap.play(Tap.PICK); onClick() }.semantics(mergeDescendants = true) { selected = on; contentDescription = said }.padding(top = 10.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp, 30.dp), Alignment.Center) {
            Glyph(if (on) d.on else d.icon, tint = if (on) c.text else c.text2)
            if (n > 0) Box(Modifier.align(Alignment.TopEnd).offset(0.dp, (-4).dp).clip(Shape.full).background(c.bg).padding(2.dp).heightIn(min = 19.dp).widthIn(min = 19.dp).clip(Shape.full).background(c.ink).padding(horizontal = 5.dp), Alignment.Center) { Text(if (n > 99) "99+" else "$n", Modifier.clearAndSetSemantics { }, color = c.onInk, style = Type.meta.copy(fontSize = px * 0.88f, fontWeight = FontWeight(650))) }
            if (n < 0) Box(Modifier.align(Alignment.TopEnd).offset((-12).dp, 1.dp).size(9.dp).clip(Shape.full).background(c.dyes[0].solid))
        }
        Text(d.label, Modifier.clearAndSetSemantics { }, color = if (on) c.text else c.text2, style = Type.labelSmall.copy(fontSize = px, lineHeight = px * 1.35f, fontWeight = FontWeight(if (on) 680 else 500)), maxLines = 1, textAlign = TextAlign.Center)
    }
}

/** This person's own picture, as the way to the profile and the settings. */
@Composable
fun MyFace(side: Int, onClick: () -> Unit) {
    val me by LocalActs.current.engine.me.collectAsStateWithLifecycle()
    Box(Modifier.size(48.dp).clip(Shape.full).clickable(onClickLabel = "Profile and settings", role = Role.Button, onClick = onClick).semantics { contentDescription = "You" }, Alignment.Center) { me?.let { Avatar(it.id, it.name, it.picture, side.dp) } }
}
