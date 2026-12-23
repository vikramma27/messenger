package app.relay.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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

@Composable
private fun BottomBar(nav: Nav) {
    val c = Ui.c
    val n = counts()
    Row(
        Modifier.fillMaxWidth().background(c.surface).drawBehind { drawLine(c.line, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }.navigationBarsPadding().heightIn(min = 80.dp).selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) { DESTS.forEachIndexed { i, d -> Place(d, nav.tab == i, n[i], Modifier.weight(1f)) { nav.tab = i } } }
}

@Composable
fun Rail(nav: Nav) {
    val c = Ui.c
    val n = counts()
    var you by remember { mutableStateOf(false) }
    Column(
        Modifier.width(80.dp).fillMaxHeight().background(c.surface).drawBehind { drawLine(c.line, Offset(size.width, 0f), Offset(size.width, size.height), 1.dp.toPx()) }.systemBarsPadding().padding(vertical = 12.dp).selectableGroup(),
        Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally,
    ) {
        Fab(R.drawable.ic_edit, "New chat") { nav.tab = 0; nav.go(Page.NewChat) }
        Spacer(Modifier.height(8.dp))
        DESTS.forEachIndexed { i, d -> Place(d, nav.tab == i, n[i], Modifier.fillMaxWidth()) { nav.tab = i } }
        Spacer(Modifier.weight(1f))
        MyFace(40) { you = true }
    }
    if (you) YouSheet { you = false }
}

@Composable
private fun Place(d: Dest, on: Boolean, n: Int, modifier: Modifier, onClick: () -> Unit) {
    val c = Ui.c
    val wide by animateDpAsState(if (on) 64.dp else 32.dp, if (Ui.still) snap() else tween(200), label = "pill")
    val said = d.label + when { n > 0 -> ", $n new"; n < 0 -> ", your turn"; else -> "" }
    Column(modifier.clickable(quiet(), null, role = Role.Tab, onClick = onClick).semantics(mergeDescendants = true) { selected = on; contentDescription = said }.padding(vertical = 10.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp, 32.dp), Alignment.Center) {
            if (on) Box(Modifier.size(wide, 32.dp).clip(Shape.m).background(c.container))
            Glyph(if (on) d.on else d.icon, tint = if (on) c.onContainer else c.text2)
            if (n > 0) Box(Modifier.align(Alignment.TopEnd).offset(4.dp, (-3).dp).border(2.dp, c.surface, Shape.full).padding(2.dp).heightIn(min = 18.dp).clip(Shape.full).background(c.fill).padding(horizontal = 5.dp), Alignment.Center) { Text(if (n > 99) "99+" else "$n", color = c.onFill, style = Type.captionBold) }
            if (n < 0) Box(Modifier.align(Alignment.TopEnd).offset((-14).dp, 2.dp).size(8.dp).clip(Shape.full).background(c.primary))
        }
        Text(d.label, color = if (on) c.text else c.text2, style = Type.labelSmall, textAlign = TextAlign.Center)
    }
}

/** This person's own picture, as the way to the profile and the settings. */
@Composable
fun MyFace(side: Int, onClick: () -> Unit) {
    val me by LocalActs.current.engine.me.collectAsStateWithLifecycle()
    Box(Modifier.size(48.dp).clip(Shape.full).clickable(onClickLabel = "Profile and settings", role = Role.Button, onClick = onClick).semantics { contentDescription = "You" }, Alignment.Center) { me?.let { Avatar(it.id, it.name, it.picture, side.dp) } }
}
