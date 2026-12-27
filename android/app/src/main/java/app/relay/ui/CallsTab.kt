package app.relay.ui

import androidx.compose.ui.graphics.Path
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Animatable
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
import kotlinx.coroutines.flow.flowOf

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
    // The missed ones are looked for among all calls, not only among the newest that are read here.
    val lost by remember(most, missed) { if (missed) a.dao.lostCallsFlow(most + 1) else flowOf(null) }.collectAsStateWithLifecycle(null)
    val list = if (missed) lost else all
    val going by a.graph.calls.live.collectAsStateWithLifecycle()
    val mine by a.graph.calls.now.collectAsStateWithLifecycle()
    val (access, seen) = rememberAccess()
    val full = remember(seen) { access.fullScreen }
    // Calls in groups that go on without this phone: one line each, with the way in.
    val open = going.values.filter { l -> l.until > SystemClock.elapsedRealtime() && mine?.let { it.chat == l.chat && it.stage != app.relay.calls.Stage.OVER } != true }.sortedByDescending { it.at }
    // Missed, and not talked to since: these ask to be called back. The newest stands first.
    val owed = remember(all) { val since = HashSet<String>(); all.orEmpty().filter { x -> (x.call.end == CallEnd.MISSED && x.call.chat !in since).also { if (x.call.mine || x.call.answeredAt > 0) since += x.call.chat } }.mapTo(HashSet()) { it.call.id } }
    // The threads of the calls are drawn out one after another when the place is opened.
    val still = Ui.still; val drawn = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(list != null) { if (list != null && drawn.value < 1f) drawn.animateTo(1f, tween(760, 80, LinearEasing)) }
    Box(Modifier.fillMaxSize()) {
        HomeStage(Spot.CALLS, actions = { IconBtn(R.drawable.ic_record, "Recordings", tint = Ui.c.text) { nav.go(Page.Recordings()) }; if (all?.isNotEmpty() == true) Menu(listOf(MenuItem("Delete the call history", R.drawable.ic_delete, true) { clear = true }), tint = Ui.c.text) }) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = HEM_ROOM, bottom = 96.dp)) {
                if (!full) item("screen") { Nudge(R.drawable.ic_call, "Calls cannot show when locked", "Android does not allow it at the moment. Allow it, so a call fills the screen while the phone is locked.") { access.askFullScreen() } }
                items(open, { "live" + it.chat }) { l -> Going(l) { call(l.chat, false) } }
                if (all?.isNotEmpty() == true) item("chips") { Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp)) { Chip("All", !missed) { missed = false }; Chip("Missed", missed) { missed = true } } }
                when {
                    all == null || list == null -> item("wait") { Skeleton() }
                    all!!.isEmpty() && open.isNotEmpty() -> Unit
                    all!!.isEmpty() -> item("none") { Empty("No calls yet", "Voice and video calls go straight from phone to phone, encrypted.", Modifier.heightIn(max = placeHigh(520.dp)), action = "New call", scene = Bare.COIL) { new = true } }
                    list.isEmpty() -> item("none") { Empty("Nothing missed", "Calls you did not answer appear here.", Modifier.heightIn(max = placeHigh(460.dp)), scene = Bare.COIL) }
                    else -> {
                        itemsIndexed(list.take(most), { _, x -> x.call.id }) { i, x -> CallLine(x, moment(c, x.call.startedAt), { ((drawn.value * 1.6f) - minOf(i, 8) * 0.075f).coerceIn(0f, 1f) }, Modifier.leads("call/${x.call.chat}"), x.call.id in owed, { nav.go(Page.Info(x.call.chat)) }) { call(x.call.chat, x.call.video) } }
                        if (list.size > most) item("more") { Button("Show more", Modifier.padding(16.dp), Btn.TONAL) { most += MANY_CALLS } }
                    }
                }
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

/** How long a call lasted, as the length of its thread: a minute is clearly more than nothing, and an hour goes across the page. */
internal fun spanOf(millis: Long): Float = (kotlin.math.ln(1f + millis / 1000f) / kotlin.math.ln(3_601f)).coerceIn(0.10f, 1f)

@Composable
private fun CallLine(x: CallItem, time: String, drawn: () -> Float, modifier: Modifier, /** Missed, and nobody has called back yet. */ owed: Boolean, onOpen: () -> Unit, onCall: () -> Unit) { val hue = dyeOf(x.call.chat).solid; val c = Ui.c; val mend = rememberMend(); Row(modifier.fillMaxWidth().clickable(onClickLabel = "Details", onClick = onOpen).drawBehind {
    // Each call is a thread: it comes in from the left when they called and goes out to the right when you did, as long as you talked. A missed one is torn.
    val torn = x.call.end == CallEnd.MISSED; val y = size.height - 8.dp.toPx(); val u = Film.enter.transform(drawn())
    val talked = if (x.call.answeredAt > 0) maxOf(x.call.endedAt - x.call.answeredAt, 0) else 0
    val far = (if (torn) 0.24f else spanOf(talked)) * (size.width - 28.dp.toPx()) * u; if (far < 1f) return@drawBehind
    val way = if (x.call.mine) -1f else 1f; val from = if (x.call.mine) size.width + 4.dp.toPx() else -4.dp.toPx(); val end = Offset(from + way * far, y)
    val sag = 5.dp.toPx() * (1f - 0.6f * u); val w = 5.5.dp.toPx(); val dye = if (torn) c.danger else hue
    cord(Path().apply { moveTo(from, y - sag); quadraticTo(from + way * far * 0.5f, y + sag, end.x, end.y) }, dye, w, false)
    // Called back: the own thread comes from the other side and is tied to the torn end.
    val m = mend.at
    if (torn && m > 0f) cord(Path().apply { val right = size.width + 4.dp.toPx(); moveTo(right, y); lineTo(right + (end.x - right) * m, y) }, hue, w, false)
    if (torn && m < 1f) frayed(end, way, w, dye, u * (1f - m))
    else knot(end, if (torn) hue else dye, c.bg, 6.dp.toPx(), open = !torn && talked == 0L)
}.heightIn(min = 88.dp).padding(start = 20.dp, end = 4.dp, top = 8.dp, bottom = 20.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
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
    // With room for it the button says what it is for; a narrow row or large letters leave the sign alone.
    if (owed && LocalDensity.current.fontScale <= 1.15f && androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 360) Button("Call back", Modifier.padding(end = 8.dp), Btn.TONAL, true) { mend.tie(); onCall() }
    else IconBtn(if (k.video) R.drawable.ic_videocam else R.drawable.ic_call, if (owed) "Call back" else if (k.video) "Video call" else "Voice call", tint = if (owed) Ui.c.danger else Ui.c.ink) { if (owed) mend.tie(); onCall() }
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
        if (groups.isNotEmpty()) { item { Section("Groups, up to ${app.relay.calls.Calls.PEOPLE} people in a call; in larger ones you choose whom to ring") }; items(groups, { it.chat.id }) { g -> Item(g.title, end = { both(g.chat.id) }) { onCall(g.chat.id, false) } } }
        if (friends.isEmpty()) item { Say("You can call somebody as soon as you are connected.", Type.body, Modifier.padding(32.dp), Ui.c.text2) }
    }
}
