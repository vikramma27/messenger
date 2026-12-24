package app.relay.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Bond
import app.relay.core.ChatItem
import app.relay.core.ChatKind
import app.relay.core.FileKind
import app.relay.core.MessageKind
import app.relay.core.Notice
import app.relay.core.Online
import app.relay.core.SendState
import app.relay.core.json
import kotlinx.coroutines.delay

val ChatItem.shown: String get() = if (chat.kind == ChatKind.SELF) "My notes" else title

/** The time, refreshed every [every] milliseconds while the screen is visible. */
@Composable
fun rememberNow(every: Long = 1_000): Long {
    val e = LocalActs.current.engine
    var now by remember { mutableLongStateOf(e.now()) }
    LaunchedEffect(every) { while (true) { now = e.now(); delay(every) } }
    return now
}

/** The delivery state as a drawn shape: a clock, a ring, a ring with a dot, a filled dot, a warning. */
@Composable
fun StateMark(state: Int, color: Color, modifier: Modifier = Modifier) {
    if (state == SendState.FAILED) return Glyph(R.drawable.ic_error, modifier, 14.dp, Ui.c.danger, "Not sent")
    val said = when (state) { SendState.WAITING -> "Waiting"; SendState.SENT -> "Sent"; SendState.DELIVERED -> "Delivered"; else -> "Read" }
    Canvas(modifier.size(14.dp).semantics { contentDescription = said }) {
        val r = size.minDimension / 2 - 1.5.dp.toPx()
        val s = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round)
        when (state) {
            SendState.WAITING -> {
                drawCircle(color, r, style = Stroke(1.2.dp.toPx()))
                drawLine(color, center, Offset(center.x, center.y - r * 0.6f), 1.2.dp.toPx(), StrokeCap.Round)
                drawLine(color, center, Offset(center.x + r * 0.5f, center.y), 1.2.dp.toPx(), StrokeCap.Round)
            }
            SendState.SENT -> drawCircle(color, r, style = s)
            SendState.DELIVERED -> { drawCircle(color, r, style = s); drawCircle(color, r * 0.42f) }
            else -> drawCircle(color, r + 0.8.dp.toPx())
        }
    }
}

private sealed interface Filter {
    data object All : Filter
    data object Unread : Filter
    data object Groups : Filter
    data object Later : Filter
    data class In(val folder: Long) : Filter
}

@Composable
fun ChatList() {
    val a = LocalActs.current
    val nav = LocalNav.current
    val all by produceState<List<ChatItem>?>(null) { a.dao.chatListFlow().collect { value = it } }
    val folders by remember { a.dao.foldersFlow() }.collectAsStateWithLifecycle(emptyList())
    val inFolders by remember { a.dao.inFoldersFlow() }.collectAsStateWithLifecycle(emptyList())
    val asked by remember { a.dao.bondFlow(Bond.ASKING) }.collectAsStateWithLifecycle(emptyList())
    val s by a.engine.settings.collectAsStateWithLifecycle()
    val later by remember { a.dao.laterFlow(null) }.collectAsStateWithLifecycle(emptyList())
    val waiting = later.groupingBy { it.later.chat }.eachCount()
    var filter by remember { mutableStateOf<Filter>(Filter.All) }
    var picked by remember { mutableStateOf(emptySet<String>()) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var you by remember { mutableStateOf(false) }
    var fresh by remember { mutableStateOf(false) }
    var folder by remember { mutableStateOf<Long?>(null) } // 0: a new one
    val access = rememberAccess()
    val list = rememberLazyListState()
    val lifted by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0 } }
    val open = all.orEmpty().filter { !it.chat.archived && !it.chat.locked }
    val shown = open.filter { x ->
        when (val f = filter) { Filter.All -> true; Filter.Unread -> x.chat.unread > 0 || x.chat.markedUnread; Filter.Groups -> x.chat.kind == ChatKind.GROUP; Filter.Later -> x.chat.id in waiting; is Filter.In -> inFolders.any { it.chat == x.chat.id && it.folder == f.folder } }
    }
    val unread = open.count { it.chat.unread > 0 || it.chat.markedUnread }
    val keyed by produceState(false) { value = a.engine.account.recoveryKey() != null } // an account that came from a backup has its key, but no folder yet
    val archived = all.orEmpty().count { it.chat.archived && !it.chat.locked }
    val locked = all.orEmpty().count { it.chat.locked }
    LaunchedEffect(waiting.isEmpty()) { if (waiting.isEmpty() && filter == Filter.Later) filter = Filter.All }
    BackHandler(picked.isNotEmpty()) { picked = emptySet() }
    BackHandler(searching) { searching = false }
    if (searching) return Search(all.orEmpty().filter { !it.chat.locked }) { searching = false }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (picked.isNotEmpty()) PickedBar(all.orEmpty().filter { it.chat.id in picked }) { picked = emptySet() }
            else TopRow(lifted, { searching = true }, { you = true })
            ConnectionBanner()
            when {
                all == null -> Skeleton()
                else -> LazyColumn(Modifier.weight(1f), list, PaddingValues(bottom = 88.dp)) {
                    if (s.showStatus) item("status") { StatusStrip() }
                    item("chips") {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 6.dp), Arrangement.spacedBy(8.dp)) {
                            Chip("All", filter == Filter.All) { filter = Filter.All }
                            Chip("Unread", filter == Filter.Unread, count = unread) { filter = Filter.Unread }
                            Chip("Groups", filter == Filter.Groups) { filter = Filter.Groups }
                            if (waiting.isNotEmpty()) Chip("Later", filter == Filter.Later, count = later.size) { filter = Filter.Later }
                            folders.forEach { f -> Chip(f.name, filter == Filter.In(f.id), R.drawable.ic_folder, onLong = { folder = f.id }) { filter = Filter.In(f.id) } }
                            Chip("Folder", icon = R.drawable.ic_add) { folder = 0 }
                        }
                    }
                    if (asked.isNotEmpty()) item("asked") { Nudge(R.drawable.ic_person_add, if (asked.size == 1) "${asked[0].shown} wants to connect" else "${asked.size} people want to connect", "See who it is before you answer.") { nav.go(Page.Asked) } }
                    if (!s.backupNoted && s.backupFolder.isEmpty() && open.any { it.last?.kind == MessageKind.TEXT }) item("key") {
                        Nudge(R.drawable.ic_key, if (keyed) "Backups are not running" else "Make a recovery key", if (keyed) "Choose a folder on this phone for them. Your recovery key stays the same." else "With it you can restore your chats on a new phone. Without it nobody can.", { a.run { engine.save { it.copy(backupNoted = true) } } }) { nav.go(Page.Backup) }
                    }
                    if (s.missedLocked && !access.first.fullScreen) item("screen") {
                        Nudge(R.drawable.ic_call, "You missed a call on the lock screen", "Allow full-screen calls, so your phone can show them.", { a.run { engine.save { it.copy(missedLocked = false) } } }) { access.first.askFullScreen() }
                    }
                    if (locked > 0) item("locked") { Shelf(R.drawable.ic_visibility_off, "Hidden chats", locked) { nav.go(Page.Archive(true)) } }
                    if (archived > 0) item("archived") { Shelf(R.drawable.ic_archive, "Archived", archived) { nav.go(Page.Archive()) } }
                    items(shown, { it.chat.id }) { x ->
                        SwipeRow(Modifier.animateItem(), R.drawable.ic_archive, "Archive", picked.isEmpty(), { archive(a, x, true) }) {
                            ChatRow(x, x.chat.id in picked, waiting[x.chat.id] ?: 0, { picked = if (x.chat.id in picked) picked - x.chat.id else picked + x.chat.id }) {
                                if (picked.isEmpty()) nav.talk(x.chat.id) else picked = if (x.chat.id in picked) picked - x.chat.id else picked + x.chat.id
                            }
                        }
                    }
                    if (shown.isEmpty()) item("empty") {
                        Box(Modifier.fillParentMaxWidth().padding(top = 10.dp).heightIn(min = 360.dp)) {
                            when (filter) {
                                Filter.All -> if (archived > 0) Empty("All put away", "Your chats are in the archive. A new message brings its chat back here, unless the chat is muted.", Modifier.heightIn(max = 460.dp)) else Empty("No threads yet", "Every person you add gets a thread here, in a colour of their own. Send somebody your invitation, or scan theirs.", Modifier.heightIn(max = 560.dp), "Invite someone", "Scan an invitation", { nav.go(Page.Scan(Scan.INVITE)) }) { nav.go(Page.Invite()) }
                                Filter.Unread -> Empty("All read", "New messages show up here until you open them.", Modifier.heightIn(max = 460.dp))
                                Filter.Later -> Unit
                                Filter.Groups -> Empty("No groups yet", "Bring up to 50 people together.", Modifier.heightIn(max = 520.dp), "New group") { nav.go(Page.NewGroup()) }
                                is Filter.In -> Empty("This folder is empty", "Choose which chats belong here.", Modifier.heightIn(max = 520.dp), "Choose chats") { folder = (filter as Filter.In).folder }
                            }
                        }
                    }
                }
            }
        }
        if (picked.isEmpty() && open.isNotEmpty() && room() == Room.COMPACT) Fab(R.drawable.ic_edit, "New chat", Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 16.dp)) { fresh = true }
    }
    if (you) YouSheet { you = false }
    if (fresh) Sheet({ fresh = false }) {
        fun go(p: Page) { fresh = false; nav.go(p) }
        Item("New chat", "With somebody in your circle", R.drawable.ic_chat_bubble) { go(Page.NewChat) }
        Item("New group", "Up to 50 people", R.drawable.ic_group_add) { go(Page.NewGroup()) }
        Item("Temporary chat", "A group that erases itself on every phone when its time is up", R.drawable.ic_timer) { go(Page.NewGroup(temporary = true)) }
        Item("Show my invitation", "A code for one person", R.drawable.ic_qr_code) { go(Page.Invite()) }
        Item("Scan an invitation", null, R.drawable.ic_qr_code_scanner) { go(Page.Scan(Scan.INVITE)) }
    }
    folder?.let { id -> FolderSheet(folders.find { it.id == id }, all.orEmpty().filter { !it.chat.locked }, inFolders.filter { it.folder == id }.map { it.chat }.toSet(), { if (filter == Filter.In(id)) filter = Filter.All }) { folder = null } }
}

private fun archive(a: Acts, x: ChatItem, on: Boolean) {
    a.run { chats.change(x.chat.id) { it.copy(archived = on, pinned = if (on) 0 else it.pinned) } }
    a.say(if (on) "Archived" else "Back in your chats", "Undo") { a.run { chats.change(x.chat.id) { it.copy(archived = !on, pinned = x.chat.pinned) } } }
}

@Composable
private fun TopRow(line: Boolean, onSearch: () -> Unit, onYou: () -> Unit) {
    val s by LocalActs.current.engine.settings.collectAsStateWithLifecycle()
    val nav = LocalNav.current
    TopBar("", line = line, modifier = Modifier, actions = {
        Box(Modifier.weight(100f)) {
            Text(stringResource(R.string.app_name), Modifier.then(if (s.vaultHidden) Modifier.combinedClickable(quiet(), null, onLongClick = { nav.go(Page.Vault) }) { } else Modifier).semantics { heading() }, style = Type.tab, maxLines = 1)
        }
        IconBtn(R.drawable.ic_search, "Search", onClick = onSearch)
        MyFace(38, onYou)
    })
}

/** What connection there is, in words, and only when something is wrong. */
@Composable
fun ConnectionBanner() {
    val a = LocalActs.current
    val on by a.engine.online.collectAsStateWithLifecycle()
    val wanted by a.engine.wanted.collectAsStateWithLifecycle()
    val late by produceState(false, on, wanted) { value = false; if (wanted && on != Online.ON) { delay(4_000); value = true } }
    if (!late) return
    val net = LocalContext.current.getSystemService(android.net.ConnectivityManager::class.java).activeNetwork != null
    Row(Modifier.fillMaxWidth().background(Ui.c.surface2).heightIn(min = 40.dp).padding(start = 20.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Glyph(R.drawable.ic_wifi_off, size = 16.dp, tint = Ui.c.text)
        Say(if (net) "The service cannot be reached. Messages will go when it is back." else "Waiting for the network. Messages will go when it is back.", Type.caption, Modifier.weight(1f).padding(vertical = 8.dp), Ui.c.text)
        if (net) Button("Retry", kind = Btn.TEXT, small = true) { a.engine.kick() }
    }
}

@Composable
private fun Nudge(@DrawableRes icon: Int, title: String, body: String, onClose: (() -> Unit)? = null, onClick: () -> Unit) = Row(
    Modifier.padding(horizontal = 14.dp, vertical = 6.dp).fillMaxWidth().clip(Shape.l).background(Ui.c.surface).border(1.2.dp, Ui.c.line, Shape.l).combinedClickable(role = Role.Button, onClick = onClick).heightIn(min = 64.dp).padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Box(Modifier.size(40.dp).clip(Shape.full).background(Ui.dye.tint), Alignment.Center) { Glyph(icon, size = 22.dp, tint = Ui.dye.solid) }
    Column(Modifier.weight(1f)) { Say(title, Type.titleSmall); Say(body, Type.bodySmall, color = Ui.c.text2) }
    if (onClose != null) IconBtn(R.drawable.ic_close, "Not now", tint = Ui.c.text2, size = 20.dp, onClick = onClose) else Glyph(R.drawable.ic_chevron_right, Modifier.padding(end = 12.dp), tint = Ui.c.text2)
}

@Composable
private fun Shelf(@DrawableRes icon: Int, name: String, n: Int, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().combinedClickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(start = 32.dp, end = 20.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Box(Modifier.width(52.dp), Alignment.Center) { Glyph(icon, size = 20.dp, tint = Ui.c.text2) }
    Say(name, Type.titleSmall, Modifier.weight(1f), Ui.c.text2)
    Text("$n", color = Ui.c.text3, style = Type.meta)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeRow(modifier: Modifier, @DrawableRes icon: Int, label: String, enabled: Boolean, onSwipe: () -> Unit, content: @Composable () -> Unit) {
    val state = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(
        state, { Row(Modifier.fillMaxSize().background(Ui.c.surface2).padding(horizontal = 24.dp), Arrangement.spacedBy(8.dp, Alignment.End), Alignment.CenterVertically) { Say(label, Type.label); Glyph(icon, tint = Ui.c.text) } },
        modifier.semantics { customActions = listOf(CustomAccessibilityAction(label) { onSwipe(); true }) }, enableDismissFromStartToEnd = false, gesturesEnabled = enabled,
        onDismiss = { onSwipe() },
    ) { Box(Modifier.background(Ui.c.bg)) { content() } }
    LaunchedEffect(state.settledValue) { if (state.settledValue != SwipeToDismissBoxValue.Settled) state.snapTo(SwipeToDismissBoxValue.Settled) } // the row may stay, for example after "Undo"
}

/** One conversation. It hangs on a thread in its own colour while something in it waits for you; a chat you have read hangs on nothing. */
@Composable
fun ChatRow(x: ChatItem, picked: Boolean = false, waiting: Int = 0, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val a = LocalActs.current
    val c = Ui.c
    val chat = x.chat
    val last = x.last
    val new = chat.unread > 0 || chat.markedUnread
    val live by a.engine.live.collectAsStateWithLifecycle()
    val typing = live.entries.any { (k, v) -> v.typingUntil > a.engine.now() && (k == chat.id || k.startsWith(chat.id + "/")) }
    val tap = haptics()
    val dye = dyeOf(chat.id)
    val still = Ui.still
    val pluck = rememberPluck()
    val newest = last?.takeIf { !it.mine }?.guid
    val seen = remember(chat.id) { arrayOf(newest) }
    LaunchedEffect(newest) { if (newest != null && newest != seen[0] && !still) pluck.go(); seen[0] = newest }
    LaunchedEffect(typing) { while (typing && !still) { pluck.go(); delay(500) } }
    Row(
        Modifier.fillMaxWidth().background(if (picked) c.surface2 else Color.Transparent).combinedClickable(role = Role.Button, onLongClick = onLong?.let { { tap.play(Tap.LONG); it() } }, onLongClickLabel = "Select", onClick = onClick)
            .semantics { selected = picked }.drawBehind {
                if (!new && !typing) return@drawBehind
                val at = 22.dp.toPx(); val swing = 4.5.dp.toPx()
                thread(Offset(at, 0f), Offset(at, size.height), dye.solid, 3.5.dp.toPx(), pluck, swing, 1f)
                repeat(minOf(chat.unread, 3).coerceAtLeast(if (chat.markedUnread) 1 else 0)) { i ->
                    val y = 26.dp.toPx() + i * 13.dp.toPx()
                    knot(Offset(at + swing * pluck.at(y / size.height, 1f), y), dye.solid, c.bg, 4.5.dp.toPx(), ring = 2.dp.toPx())
                }
            }.heightIn(min = 78.dp).padding(start = 32.dp, end = 20.dp, top = 10.dp, bottom = 10.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Box {
            val edge = if (picked) Modifier.border(2.dp, c.ink, Shape.full) else Modifier
            if (chat.kind == ChatKind.SELF) Box(Modifier.size(52.dp).clip(Shape.full).background(dye.tint).then(edge), Alignment.Center) { Glyph(R.drawable.ic_edit_note, tint = dye.solid) }
            else Avatar(chat.id, x.shown, x.avatar, 52.dp, edge, group = chat.kind == ChatKind.GROUP)
            if (picked) Box(Modifier.align(Alignment.BottomEnd).size(22.dp).clip(Shape.full).background(c.bg).padding(2.dp).clip(Shape.full).background(c.ink), Alignment.Center) { Glyph(R.drawable.ic_check, size = 13.dp, tint = c.onInk, label = "Selected") }
        }
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Say(x.shown, Type.titleSmall, Modifier.weight(1f), lines = 1)
                Text(moment(LocalContext.current, last?.at ?: chat.lastAt), color = if (new) c.text else c.text2, style = if (new) Type.meta.copy(fontWeight = FontWeight(680)) else Type.meta)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                val tone = if (new) c.text else c.text2
                when {
                    typing -> Say("typing…", Type.bodySmall, Modifier.weight(1f), dye.solid, 1)
                    chat.draft.isNotEmpty() && !new -> { Say("Draft:", Type.bodySmall, color = c.warn); Say(chat.draft.replace('\n', ' '), Type.bodySmall, Modifier.weight(1f), c.text2, 1) }
                    last == null -> Say(if (chat.until > 0) "Goes away ${dayAndTimeIn(LocalContext.current, chat.until)}" else "", Type.bodySmall, Modifier.weight(1f), tone, 1)
                    else -> {
                        if (last.mine && last.kind != MessageKind.CALL && last.kind != MessageKind.NOTICE && chat.kind != ChatKind.SELF) StateMark(last.state, tone)
                        icon(x)?.let { Glyph(it, size = 16.dp, tint = tone) }
                        val text = if (last.kind == MessageKind.NOTICE) noticeWords(json.decodeFromString(Notice.serializer(), last.extra)) { id -> if (id == a.engine.me.value?.id) "You" else x.contact?.shown ?: x.lastName ?: "Somebody" }
                        else (if (chat.kind == ChatKind.GROUP && !last.mine && last.kind != MessageKind.CALL) "${x.lastName}: " else "") + preview(last, x.lastFile ?: -1)
                        Say(text, Type.bodySmall, Modifier.weight(1f), tone, 1)
                    }
                }
                if (chat.timer > 0 || chat.until > 0) Glyph(R.drawable.ic_timer, size = 16.dp, tint = c.text3, label = "Disappearing messages")
                if (chat.mutedUntil > a.engine.now()) Glyph(R.drawable.ic_notifications_off, size = 16.dp, tint = c.text3, label = "Muted")
                if (waiting > 0) Row(Modifier.semantics(mergeDescendants = true) { contentDescription = "$waiting to be sent later" }, Arrangement.spacedBy(3.dp), Alignment.CenterVertically) { Glyph(R.drawable.ic_later, size = 16.dp, tint = c.text3); Text("$waiting", Modifier.clearAndSetSemantics { }, color = c.text3, style = Type.meta) }
                if (chat.pinned > 0) Glyph(R.drawable.ic_push_pin, size = 16.dp, tint = c.text3, label = "Pinned")
                if (chat.mentions > 0) Box(Modifier.size(22.dp).clip(Shape.full).background(c.ink), Alignment.Center) { Text("@", color = c.onInk, style = Type.captionBold) }
                if (chat.unread > 0) Badge(chat.unread, Modifier.semantics { contentDescription = "${chat.unread} unread" })
                else if (chat.markedUnread) Box(Modifier.size(12.dp).clip(Shape.full).background(c.ink).semantics { contentDescription = "Marked as unread" })
            }
        }
    }
}

@DrawableRes
private fun icon(x: ChatItem): Int? = when (x.last?.kind) {
    MessageKind.PLACE -> R.drawable.ic_location_on
    MessageKind.GAME -> R.drawable.ic_casino
    MessageKind.POLL -> R.drawable.ic_ballot
    MessageKind.LIST -> R.drawable.ic_checklist
    MessageKind.CARD -> R.drawable.ic_person
    MessageKind.MEET -> R.drawable.ic_schedule
    MessageKind.TEXT -> if (x.last?.deleted == true) null else when (x.lastFile) { FileKind.VOICE -> R.drawable.ic_mic; FileKind.IMAGE -> R.drawable.ic_image; FileKind.VIDEO -> R.drawable.ic_videocam; FileKind.AUDIO -> R.drawable.ic_music_note; FileKind.FILE -> R.drawable.ic_description; else -> null }
    else -> null
}

/** What can be done with several chats at once. */
@Composable
private fun PickedBar(all: List<ChatItem>, onDone: () -> Unit) {
    val a = LocalActs.current
    val host = LocalHost.current
    var mute by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf<List<String>?>(null) }
    fun each(change: (app.relay.core.Chat) -> app.relay.core.Chat) { val ids = all.map { it.chat.id }; onDone(); a.run { ids.forEach { chats.change(it, change) } } }
    val pinned = all.all { it.chat.pinned > 0 }
    val unread = all.any { it.chat.unread > 0 || it.chat.markedUnread }
    TopBar("${all.size}", onDone) {
        IconBtn(if (pinned) R.drawable.ic_push_pin_fill else R.drawable.ic_push_pin, if (pinned) "Unpin" else "Pin") { val t = a.engine.now(); each { it.copy(pinned = if (pinned) 0 else t) } }
        IconBtn(R.drawable.ic_notifications_off, "Mute") { mute = true }
        IconBtn(R.drawable.ic_archive, "Archive") { each { it.copy(archived = true, pinned = 0) } }
        Menu(listOf(
            if (unread) MenuItem("Mark as read", R.drawable.ic_done_all) { val ids = all.map { it.chat.id }; onDone(); a.run { ids.forEach { chats.read(it) } } }
            else MenuItem("Mark as unread", R.drawable.ic_mark_chat_unread) { each { it.copy(markedUnread = true) } },
            MenuItem("Hide behind the lock", R.drawable.ic_visibility_off) { if (host?.canLock() == false) code = all.map { it.chat.id } else hide(a, all.map { it.chat.id }, onDone) },
            MenuItem("Delete from this account", R.drawable.ic_delete, true) { delete = true },
        ))
    }
    if (mute) MuteSheet({ mute = false }) { until -> each { it.copy(mutedUntil = until) } }
    code?.let { ids -> CodeFirst({ code = null }) { code = null; hide(a, ids, onDone) } }
    if (delete) Ask(if (all.size == 1) "Delete this chat?" else "Delete ${all.size} chats?", "The messages and files are erased on your devices. The other people keep theirs. Groups stay; leave them from the group's page.", "Delete", onNo = { delete = false }) {
        val ids = all.map { it.chat }
        delete = false; onDone()
        a.run { ids.forEach { chats.clear(it.id, it.kind != ChatKind.GROUP || it.left) } }
    }
}

private fun hide(a: Acts, ids: List<String>, onDone: () -> Unit) {
    onDone()
    a.run { ids.forEach { chats.change(it) { c -> c.copy(locked = true, pinned = 0) } }; say(if (ids.size == 1) "Hidden. Find it under Hidden chats." else "Hidden. Find them under Hidden chats.") }
}

/**
 * Without any lock on the phone a hidden chat would open for anybody. So the person first chooses a code of their own for
 * this app; it opens hidden chats from then on.
 */
@Composable
internal fun CodeFirst(onClose: () -> Unit, onSet: () -> Unit) {
    val a = LocalActs.current
    var pad by remember { mutableStateOf(false) }
    if (!pad) Ask("Hidden chats need a lock", "This phone has no screen lock. Choose a code of your own for this app: it opens your hidden chats, and nobody else can.", "Choose a code", danger = false, onNo = onClose) { pad = true }
    else Over(onClose) { NewCode(onClose) { code -> a.graph.code.set(code); a.say("Your code is set."); onSet() } }
}

@Composable
fun MuteSheet(onClose: () -> Unit, onPick: (Long) -> Unit) = Sheet(onClose) {
    val now = LocalActs.current.engine.now()
    fun pick(t: Long) { onClose(); onPick(t) }
    Say("Mute", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
    Item("For an hour") { pick(now + 3_600_000) }
    Item("For 8 hours") { pick(now + 8 * 3_600_000) }
    Item("For a week") { pick(now + 7 * 86_400_000L) }
    Item("Until I turn it back on") { pick(Long.MAX_VALUE) }
    Item("Not muted") { pick(0) }
}

@Composable
private fun FolderSheet(f: app.relay.core.Folder?, all: List<ChatItem>, inside: Set<String>, onGone: () -> Unit, onClose: () -> Unit) = Sheet(onClose) {
    val a = LocalActs.current
    var name by remember { mutableStateOf(f?.name.orEmpty()) }
    var chosen by remember { mutableStateOf(if (f == null) emptySet() else inside) }
    Column(Modifier.padding(horizontal = 20.dp)) {
        Say(if (f == null) "New folder" else "Folder", Type.title, Modifier.padding(bottom = 12.dp))
        Field(name, { name = it.take(24) }, "Name", hint = "Family")
        Say("A chat can be in several folders.", Type.caption, Modifier.padding(vertical = 8.dp), Ui.c.text2)
    }
    LazyColumn(Modifier.weight(1f, false)) {
        items(all, { it.chat.id }) { x -> PickRow(x.chat.id, x.shown, x.avatar, null, x.chat.id in chosen, x.chat.kind == ChatKind.GROUP) { chosen = if (x.chat.id in chosen) chosen - x.chat.id else chosen + x.chat.id } }
    }
    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
        Button("Save", enabled = name.isNotBlank()) { onClose(); a.run { chats.folder(name.trim(), chosen.toList(), f?.id ?: 0) } }
        if (f != null) Button("Remove this folder", kind = Btn.TEXT, modifier = Modifier.align(Alignment.CenterHorizontally)) { onClose(); onGone(); a.run { chats.dropFolder(f.id) } }
    }
}

/** A person or chat with a tick, for every place where several can be chosen. */
@Composable
fun PickRow(id: String, name: String, picture: String?, note: String?, on: Boolean, group: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) = Item(
    name, note, modifier = Modifier.semantics { selected = on }, enabled = enabled, onClick = onClick,
    end = {
        Avatar(id, name, picture, 40.dp, group = group)
        Box(Modifier.size(24.dp).clip(Shape.full).then(if (on) Modifier.background(Ui.c.ink) else Modifier.border(2.dp, Ui.c.lineStrong, Shape.full)), Alignment.Center) { if (on) Glyph(R.drawable.ic_check, size = 16.dp, tint = Ui.c.onInk) }
    },
)

@Composable
private fun StatusStrip() {
    val a = LocalActs.current
    val nav = LocalNav.current
    val now = rememberNow(60_000)
    val all by remember(now / 60_000) { a.dao.storyGroupsFlow(now) }.collectAsStateWithLifecycle(emptyList())
    val me by a.engine.me.collectAsStateWithLifecycle()
    val mine = all.find { it.contact.id == me?.id }
    val rail = Ui.c.lineStrong
    LazyRow(Modifier.fillMaxWidth().padding(bottom = 6.dp).drawBehind { drawLine(rail, Offset(0f, 4.dp.toPx()), Offset(size.width, 4.dp.toPx()), 1.2.dp.toPx()) }, contentPadding = PaddingValues(horizontal = 12.dp)) {
        item("me") {
            if (mine != null) Face("You", mine.contact.id, me?.name.orEmpty(), me?.picture, false, null, { nav.go(Page.NewStatus(false)) }) { nav.go(Page.Status(mine.contact.id)) }
            else Face("You", null, "", null, false, null) { nav.go(Page.NewStatus(false)) }
        }
        items(all.filter { it.contact.id != me?.id }, { it.contact.id }) { g -> Face(g.contact.shown, g.contact.id, g.contact.shown, g.contact.avatar, g.fresh > 0, g.latest) { nav.go(Page.Status(g.contact.id)) } }
    }
}

/** Somebody's status, hung on the rail. How low is their own, so the row looks hung by hand; new ones hang on a coloured thread. */
@Composable
private fun Face(label: String, id: String?, name: String, picture: String?, fresh: Boolean, newest: Long?, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val c = Ui.c
    val drop = if (id == null) 22 else 14 + Math.floorMod(id.hashCode() ushr 3, 21)
    val dye = id?.let { dyeOf(it) }
    val still = Ui.still
    val pluck = rememberPluck()
    val seen = remember(id) { arrayOf(newest) }
    LaunchedEffect(newest) { if (newest != seen[0] && !still) pluck.go(); seen[0] = newest }
    Column(
        Modifier.width(66.dp).combinedClickable(quiet(), null, role = Role.Button, onLongClick = onLong, onLongClickLabel = if (onLong != null) "New status" else null, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = if (id == null) "Add a status" else if (fresh) "$label, new status" else "$label, status" }
            .drawBehind {
                val x = size.width / 2; val top = 4.dp.toPx(); val end = top + drop.dp.toPx(); val r = 27.dp.toPx(); val sway = 4.5.dp.toPx() * pluck.at(0.5f, 1f)
                val color = if (fresh) dye!!.solid else c.lineStrong; val w = (if (fresh) 2.6f else 1.2f).dp.toPx()
                thread(Offset(x, top), Offset(x + sway, end), color, w)
                drawCircle(color, r, Offset(x + sway, end + r), style = Stroke(w, pathEffect = if (id == null) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())) else null))
            }.padding(top = (4 + drop + 2).dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.graphicsLayer { translationX = 4.5.dp.toPx() * pluck.at(0.5f, 1f) }.size(50.dp), Alignment.Center) { if (id == null) Glyph(R.drawable.ic_add, tint = c.text) else Avatar(id, name, picture, 48.dp) }
        Say(label, Type.labelSmall.copy(fontWeight = FontWeight(if (fresh) 640 else 520)), Modifier.fillMaxWidth().padding(top = 6.dp).clearAndSetSemantics { }, if (fresh) c.text else c.text2, 1, TextAlign.Center)
    }
}

@Composable
fun ArchivePage(locked: Boolean) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val host = LocalHost.current
    var open by rememberSaveable { mutableStateOf(!locked) }
    val all by remember { a.dao.chatListFlow() }.collectAsStateWithLifecycle(emptyList())
    var code by remember { mutableStateOf(false) }
    // Never open at once: without any lock the person first chooses a code.
    LaunchedEffect(Unit) { if (!open) { if (host == null) open = true else if (host.canLock()) host.confirm("Open hidden chats") { open = true } else code = true } }
    if (code) CodeFirst({ code = false }) { code = false; open = true }
    if (locked) Private()
    Column(Modifier.fillMaxSize()) {
        TopBar(if (locked) "Hidden chats" else "Archived", { nav.back() })
        val shown = all.filter { if (locked) it.chat.locked else it.chat.archived && !it.chat.locked }
        when {
            !open -> Empty("Hidden", "Confirm that it is you.", action = "Open") { if (host?.canLock() == false) code = true else host?.confirm("Open hidden chats") { open = true } }
            shown.isEmpty() -> Empty(if (locked) "No hidden chats" else "Nothing archived", if (locked) "Select a chat in the list to hide it behind the lock." else "Swipe a chat to the left to put it away.")
            else -> LazyColumn(Modifier.safeBottom()) {
                items(shown, { it.chat.id }) { x ->
                    SwipeRow(Modifier.animateItem(), R.drawable.ic_unarchive, if (locked) "Show again" else "Take back", true, { if (locked) a.run { chats.change(x.chat.id) { it.copy(locked = false) } } else archive(a, x, false) }) { ChatRow(x) { nav.go(Page.Talk(x.chat.id)) } }
                }
            }
        }
    }
}
