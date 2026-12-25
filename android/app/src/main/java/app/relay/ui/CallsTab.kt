package app.relay.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import android.os.SystemClock
import app.relay.R
import app.relay.calls.Live
import app.relay.calls.liveLine
import app.relay.calls.rememberCaller
import app.relay.core.CallEnd
import app.relay.core.CallItem
import app.relay.core.CallNote

/** So many calls are read at once. */
internal const val MANY_CALLS = 500

@Composable
fun CallsTab() {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    var most by rememberSaveable { mutableIntStateOf(MANY_CALLS) }
    val all by remember(most) { a.dao.callsFlow(most + 1) }.collectAsStateWithLifecycle(null)
    val call = rememberCaller()
    var missed by rememberSaveable { mutableStateOf(false) }
    var new by remember { mutableStateOf(false) }
    var clear by remember { mutableStateOf(false) }
    LaunchedEffect(all?.firstOrNull()?.call?.id) { a.run { engine.tx { callsSeen() } }; all?.map { it.call.chat }?.distinct()?.forEach { a.graph.notifier.cancel("m-$it") } }
    val list = all?.filter { !missed || it.call.end == CallEnd.MISSED }
    val going by a.graph.calls.live.collectAsStateWithLifecycle()
    val mine by a.graph.calls.now.collectAsStateWithLifecycle()
    val (access, seen) = rememberAccess()
    val full = remember(seen) { access.fullScreen }
    // Calls in groups that go on without this phone: one line each, with the way in.
    val open = going.values.filter { l -> l.until > SystemClock.elapsedRealtime() && mine?.let { it.chat == l.chat && it.stage != app.relay.calls.Stage.OVER } != true }.sortedByDescending { it.at }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            HomeBar("Calls") { if (all?.isNotEmpty() == true) Menu(listOf(MenuItem("Delete the call history", R.drawable.ic_delete, true) { clear = true })) }
            if (!full) Nudge(R.drawable.ic_call, "Calls cannot show when locked", "Android does not allow it at the moment. Allow it, so a call fills the screen while the phone is locked.") { access.askFullScreen() }
            open.forEach { l -> Going(l) { call(l.chat, false) } }
            if (all?.isNotEmpty() == true) Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp)) { Chip("All", !missed) { missed = false }; Chip("Missed", missed) { missed = true } }
            when {
                list == null -> Skeleton()
                all!!.isEmpty() && open.isNotEmpty() -> Unit
                all!!.isEmpty() -> Empty("No calls yet", "Voice and video calls go straight from phone to phone, encrypted.", action = "New call", scene = Bare.COIL) { new = true }
                list.isEmpty() -> Empty("Nothing missed", "Calls you did not answer appear here.", scene = Bare.COIL)
                else -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 96.dp)) { items(list.take(most), { it.call.id }) { x -> CallLine(x, moment(c, x.call.startedAt), { nav.go(Page.Info(x.call.chat)) }) { call(x.call.chat, x.call.video) } }; if (all!!.size > most) item { Button("Show more", Modifier.padding(16.dp), Btn.TONAL) { most += MANY_CALLS } } }
            }
        }
        if (all?.isNotEmpty() == true) Fab(R.drawable.ic_call, "New call", Modifier.align(Alignment.BottomEnd).padding(16.dp)) { new = true }
    }
    if (new) PickCall({ new = false }) { chat, video -> new = false; call(chat, video) }
    if (clear) Ask("Delete the call history?", "The list on this phone is emptied. The lines in your chats stay.", "Delete", onNo = { clear = false }) { clear = false; a.run { engine.tx { dropCalls() } } }
}

/** A call that goes on in a group: who is in it, and Join while there is room. */
@Composable
private fun Going(l: Live, onJoin: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(enabled = !l.full, onClickLabel = "Join the call", onClick = onJoin).heightIn(min = 76.dp).padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    Avatar(l.chat, l.title, l.avatar, 52.dp, group = true)
    Column(Modifier.weight(1f)) {
        Say(l.title, Type.titleSmall, color = Ui.c.text, lines = 1)
        Say(liveLine(l), Type.bodySmall, color = if (l.full) Ui.c.text2 else Ui.c.success, lines = 1)
    }
    if (!l.full) Button("Join", small = true, icon = if (l.video) R.drawable.ic_videocam else R.drawable.ic_call, onClick = onJoin)
}

@Composable
private fun CallLine(x: CallItem, time: String, onOpen: () -> Unit, onCall: () -> Unit) { val hue = dyeOf(x.call.chat).solid; val c = Ui.c; Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Details", onClick = onOpen).drawBehind {
    // The calls of a day hang on one thread; an open knot is a call nobody answered.
    val at = 22.dp.toPx(); val far = if (x.call.end == CallEnd.MISSED) c.danger else hue
    thread(Offset(at, 0f), Offset(at, size.height), c.lineStrong, 2.dp.toPx())
    knot(Offset(at, size.height / 2), far, c.bg, 5.dp.toPx(), open = x.call.end == CallEnd.MISSED)
}.heightIn(min = 76.dp).padding(start = 40.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    val k = x.call
    val missed = k.end == CallEnd.MISSED
    Avatar(k.chat, x.title, x.avatar, 52.dp)
    Column(Modifier.weight(1f)) {
        val big = LocalDensity.current.fontScale > 1.3f // with large letters the time goes to its own line, so the name stays readable
        Row(verticalAlignment = Alignment.CenterVertically) { Say(x.title, Type.titleSmall, Modifier.weight(1f), if (missed) Ui.c.danger else Ui.c.text, lines = 1); if (!big) Say(time, Type.caption, Modifier.padding(start = 8.dp), Ui.c.text2) }
        if (big) Say(time, Type.caption, color = Ui.c.text2)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(if (missed) R.drawable.ic_call_missed else if (k.mine) R.drawable.ic_call_made else R.drawable.ic_call_received, size = 16.dp, tint = if (missed) Ui.c.danger else Ui.c.text3)
            val words = if (k.endedAt == 0L) "Going on now" // kept while it runs, so that a killed app still has it
                else listOf(callWords(CallNote(k.video, k.end, if (k.answeredAt > 0) k.endedAt - k.answeredAt else 0), k.mine), if (k.answeredAt > 0) length(k.endedAt - k.answeredAt) else "").filter { it.isNotEmpty() }.joinToString(" · ")
            Whole(words, Type.bodySmall, color = Ui.c.text2, least = 0.75f, lines = if (big || androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 340) 2 else 1) // the length of a call stands at the end, and must not be what is cut
        }
    }
    IconBtn(if (k.video) R.drawable.ic_videocam else R.drawable.ic_call, if (k.video) "Video call" else "Voice call", tint = Ui.c.ink, onClick = onCall)
} }

/** Friends and groups with a voice and a video button. */
@Composable
private fun PickCall(onClose: () -> Unit, onCall: (String, Boolean) -> Unit) = Sheet(onClose, own = true) {
    val a = LocalActs.current
    val friends by remember { a.dao.friendsFlow() }.collectAsStateWithLifecycle(emptyList())
    val chats by remember { a.dao.chatListFlow() }.collectAsStateWithLifecycle(emptyList())
    val hidden = chats.filter { it.chat.locked }.map { it.chat.id }.toSet() // hidden chats are not offered here
    val groups = chats.filter { it.chat.kind == app.relay.core.ChatKind.GROUP && !it.chat.left && !it.chat.locked }
    @Composable fun both(id: String) = Row { IconBtn(R.drawable.ic_videocam, "Video call", tint = Ui.c.ink) { onCall(id, true) }; IconBtn(R.drawable.ic_call, "Voice call", tint = Ui.c.ink) { onCall(id, false) } }
    Say("New call", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
    LazyColumn(Modifier.weight(1f, false)) {
        items(friends.filter { it.id !in hidden }, { it.id }) { p -> PersonRow(p, { both(p.id) }) { onCall(p.id, false) } }
        if (groups.isNotEmpty()) { item { Section("Groups, up to 6 people in a call; in larger ones you choose whom to ring") }; items(groups, { it.chat.id }) { g -> Item(g.title, end = { both(g.chat.id) }) { onCall(g.chat.id, false) } } }
        if (friends.isEmpty()) item { Say("You can call somebody as soon as you are connected.", Type.body, Modifier.padding(32.dp), Ui.c.text2) }
    }
}
