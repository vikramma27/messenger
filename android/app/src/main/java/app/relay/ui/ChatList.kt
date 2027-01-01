package app.relay.ui

import androidx.compose.ui.layout.layout
import android.content.Intent
import android.provider.Settings.ACTION_WIFI_SETTINGS
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Bond
import app.relay.core.ChatItem
import app.relay.core.ChatKind
import app.relay.core.FileKind
import app.relay.core.MessageKind
import app.relay.core.Notice
import app.relay.core.SendState
import app.relay.core.json
import app.relay.work.Reach
import app.relay.worlds.knotLight
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.heading

/** The chat with oneself, by the same name everywhere. */
const val NOTES = "Note to self"
/** Under the name of a group this person has left or was taken out of: who is in it now, nobody tells this phone. */
internal const val OUT = "Not a member any more"
val ChatItem.shown: String get() = if (chat.kind == ChatKind.SELF) NOTES else title

/** The time, refreshed every [every] milliseconds while the screen is visible. */
@Composable
fun rememberNow(every: Long = 1_000): Long {
    val e = LocalActs.current.engine
    var now by remember { mutableLongStateOf(e.now()) }
    LaunchedEffect(every) { while (true) { now = e.now(); delay(every) } }
    return now
}

/** The colour of the chat as it can be seen on one's own bubble, which is dark by day and light by night. */
@Composable
internal fun dyeOnBubble(d: Dye = Ui.dye): Color { val c = Ui.c; val i = c.dyes.indexOfFirst { it.name == d.name }.coerceAtLeast(0); return (if (c.dark) Day else Night).dyes[i].solid }

/** The delivery state as a drawn shape: a clock, a ring, a ring with a dot, a filled dot, a warning. Read is also told by its colour, [read]: it is the one state that people look for. */
@Composable
fun StateMark(state: Int, color: Color, modifier: Modifier = Modifier, read: Color = color) {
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
            else -> drawCircle(read, r + 0.8.dp.toPx())
        }
    }
}

private sealed interface Filter {
    data object All : Filter
    data object Unread : Filter
    data object Groups : Filter
    data object Later : Filter
    data class In(val folder: Long) : Filter

    companion object {
        /** Kept when a chat is opened and the list comes back. */
        val saver = androidx.compose.runtime.saveable.Saver<Filter, String>(
            save = { when (it) { All -> "all"; Unread -> "unread"; Groups -> "groups"; Later -> "later"; is In -> "in:${it.folder}" } },
            restore = { when (it) { "unread" -> Unread; "groups" -> Groups; "later" -> Later; else -> it.removePrefix("in:").toLongOrNull()?.let(::In) ?: All } },
        )
    }
}

@Composable
fun ChatList() {
    val a = LocalActs.current
    val nav = LocalNav.current
    val all by produceState<List<ChatItem>?>(null) { a.dao.chatListFlow().collect { value = it } }
    val named by remember { a.dao.foldersFlow() }.collectAsStateWithLifecycle(null)
    val folders = named.orEmpty()
    val inFolders by remember { a.dao.inFoldersFlow() }.collectAsStateWithLifecycle(emptyList())
    val asked by remember { a.dao.bondFlow(Bond.ASKING) }.collectAsStateWithLifecycle(emptyList())
    val unanswered by remember { a.dao.bondFlow(Bond.ASKED) }.collectAsStateWithLifecycle(emptyList()) // their phone may be off for hours: the list says so
    val s by a.engine.settings.collectAsStateWithLifecycle()
    val planned by remember { a.dao.laterFlow(null) }.collectAsStateWithLifecycle(null) // null: not read yet
    val later = planned.orEmpty()
    val waiting = later.groupingBy { it.later.chat }.eachCount()
    var filter by rememberSaveable(stateSaver = Filter.saver) { mutableStateOf<Filter>(Filter.All) }
    var picked by remember { mutableStateOf(emptySet<String>()) }
    var searching by rememberSaveable { mutableStateOf(false) }
    val fresh = rememberHub() // the sheet of new things comes back with back from the page it opened
    var folder by rememberSaveable { mutableStateOf<Long?>(null) } // 0: a new one
    val access = rememberAccess(); KeepLockScreen(access)
    val visits = rememberVisits()
    val list = rememberLazyListState()
    val open = all.orEmpty().filter { !it.chat.archived && !it.chat.locked }
    // A folder and "Later" are chosen on purpose: their archived chats show there too.
    val shown = (if (filter is Filter.In || filter == Filter.Later) all.orEmpty().filter { !it.chat.locked } else open).filter { x ->
        when (val f = filter) { Filter.All -> true; Filter.Unread -> x.chat.unread > 0 || x.chat.markedUnread; Filter.Groups -> x.chat.kind == ChatKind.GROUP; Filter.Later -> x.chat.id in waiting; is Filter.In -> inFolders.any { it.chat == x.chat.id && it.folder == f.folder } }
    }
    val unread = open.count { it.chat.unread > 0 || it.chat.markedUnread }
    val keyed by produceState(false, s.backupNoted, s.backupLast, s.attic) { value = a.engine.account.recoveryKey() != null } // an account that came from a backup has its key, but no folder yet
    val archived = all.orEmpty().count { it.chat.archived && !it.chat.locked }
    val locked = all.orEmpty().count { it.chat.locked }
    LaunchedEffect(planned?.isEmpty()) { if (planned?.isEmpty() == true && filter == Filter.Later) filter = Filter.All }
    // The chosen folder is gone, also when another phone of this person removed it.
    LaunchedEffect(named, filter) { val f = filter; if (f is Filter.In && named?.none { it.id == f.folder } == true) filter = Filter.All }
    LaunchedEffect(filter) { picked = emptySet() } // what was picked under another filter is out of sight
    BackHandler(picked.isNotEmpty()) { picked = emptySet() }
    BackHandler(searching) { searching = false }
    if (searching) return Search(all.orEmpty().filter { !it.chat.locked }) { searching = false }

    val newer by a.graph.updates.state.collectAsStateWithLifecycle()
    val few = filter == Filter.All && shown.size in 1..5 && picked.isEmpty() && room() == Room.COMPACT
    val hold: (@Composable () -> Unit)? = if (picked.isNotEmpty()) ({ PickedBar(all.orEmpty().filter { it.chat.id in picked }) { picked = emptySet() } }) else null
    Box(Modifier.fillMaxSize()) {
        HomeStage(Spot.CHATS, stringResource(R.string.app_name), named = if (s.vaultHidden) Modifier.combinedClickable(quiet(), null, onLongClick = { nav.go(Page.Vault) }) { } else Modifier, bar = hold,
            actions = { IconBtn(R.drawable.ic_search, "Search") { searching = true } }) { Column(Modifier.fillMaxSize()) {
            // Below the hem, and only where there is something to say.
            Box(Modifier.layout { m, k -> val p = m.measure(k); val top = if (p.height > 0) HEM_ROOM.roundToPx() else 0; layout(p.width, p.height + top) { p.place(0, top) } }) { Column { ConnectionBanner() } }
            when {
                all == null -> Box(Modifier.padding(top = HEM_ROOM)) { Skeleton() }
                else -> Box(Modifier.weight(1f)) { LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(top = HEM_ROOM, bottom = 88.dp)) {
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
                    // While there is nothing else, a notice hangs from the end of the loose thread instead of lying above it.
                    val hung = if (shown.isEmpty() && filter == Filter.All && archived == 0) ArrayList<HungNote>() else null
                    fun note(key: String, @DrawableRes icon: Int, title: String, body: String, onClose: (() -> Unit)? = null, onClick: () -> Unit) { if (hung != null) hung += HungNote(title, body, onClose, onClick) else item(key) { Nudge(icon, title, body, onClose, onClick) } }
                    if (asked.isNotEmpty()) note("asked", R.drawable.ic_person_add, if (asked.size == 1) "${asked[0].shown} wants to connect" else "${asked.size} people want to connect", "See who it is before you answer.") { nav.go(Page.Asked) }
                    if (unanswered.isNotEmpty()) note("unanswered", R.drawable.ic_hourglass_empty, if (unanswered.size == 1) "Waiting for ${unanswered[0].shown}" else "Waiting for ${unanswered.size} people", "The chat opens here by itself once their phone has answered.") { nav.go(Page.Asked) }
                    val backups = app.relay.work.Backups.health(s, keyed, System.currentTimeMillis()) // stays until the first file exists; back when they stop
                    if (backups != null && open.any { it.last?.kind == MessageKind.TEXT }) item("key") { backupTrouble(backups, app.relay.work.Backups.last(s), s.atticPlace).let { (t, b) -> Nudge(R.drawable.ic_key, t, b) { nav.go(Page.Backup) } } }
                    else if (!keyed && !s.backupNoted && open.any { it.last?.kind == MessageKind.TEXT }) item("key") {
                        Nudge(R.drawable.ic_key, "Keep a copy of your chats", "Without one, nobody can bring them back on a new phone.", { a.run { engine.save { it.copy(backupNoted = true) } } }) { nav.go(Page.Backup) }
                    }
                    else if (s.atticComing > 0 && !s.atticComingSeen && System.currentTimeMillis() - s.atticComing in 0..app.relay.work.Comings.LONGEST) item("coming") {
                        val seen: () -> Unit = { a.run { engine.save { it.copy(atticComingSeen = true) } } }
                        Nudge(R.drawable.ic_backup, "Your copy at Blomp is nearly ready", "Open the link in the e-mail from Blomp. The rest goes by itself.", seen) { seen(); nav.go(Page.Backup) }
                    }
                    else if (moreRoom(s)) item("room") {
                        Nudge(R.drawable.ic_backup, "More room for your copy", "Blomp gives 40 GB free. Your copy can move there from Google Drive, if you like.", { a.run { engine.save { it.copy(atticOffered = true) } } }) { nav.go(Page.Backup) }
                    }
                    newer.takeIf { it is app.relay.work.Updates.State.Found || it is app.relay.work.Updates.State.Ready }?.version?.takeIf { it.code > s.updateSeen }?.let { v ->
                        note("update", R.drawable.ic_download, "Version ${v.version} is there", "Touch to see what is new. Your chats stay.", { a.run { engine.save { it.copy(updateSeen = v.code) } } }) { nav.go(Page.Settings("update")) }
                    }
                    if (s.missedLocked && !access.first.fullScreen) note("screen", R.drawable.ic_call, "You missed a call on the lock screen", "Allow full-screen calls, so your phone can show them.", { a.run { engine.save { it.copy(missedLocked = false) } } }) { access.first.askFullScreen() }
                    if (locked > 0) item("locked") { Shelf(R.drawable.ic_visibility_off, "Hidden chats", locked) { nav.go(Page.Archive(true)) } }
                    if (archived > 0) item("archived") { Shelf(R.drawable.ic_archive, "Archived", archived) { nav.go(Page.Archive()) } }
                    items(shown, { it.chat.id }) { x ->
                        SwipeRow(Modifier.animateItem().leads("chat/${x.chat.id}"), R.drawable.ic_archive, "Archive", picked.isEmpty(), { archive(a, x, true) }) {
                            ChatRow(x, x.chat.id in picked, waiting[x.chat.id] ?: 0, { picked = if (x.chat.id in picked) picked - x.chat.id else picked + x.chat.id }, visit = visits[x.chat.id]) {
                                if (picked.isEmpty()) nav.talk(x.chat.id) else picked = if (x.chat.id in picked) picked - x.chat.id else picked + x.chat.id
                            }
                        }
                    }
                    if (few && shown.size <= 2) item("more") { Shelf(R.drawable.ic_person_add, "Invite someone", note = "A code or a link for one person") { nav.go(Page.Invite()) } }
                    if (shown.isEmpty()) item("empty") {
                        val rows = 48.dp * (if (locked > 0) 1 else 0) + 48.dp * (if (archived > 0) 1 else 0) // of what stands above it already
                        // A notice at the foot and the button above it cover no word: the page stays above both as long as they are there.
                        val said by androidx.compose.animation.core.animateDpAsState(if (LocalSaid.current?.note != null) 140.dp else 0.dp, if (Ui.still) androidx.compose.animation.core.snap() else androidx.compose.animation.core.tween(220, easing = Film.glide), label = "notice")
                        @Composable fun under(most: Dp) = maxOf(placeHigh(most + rows) - rows, 228.dp).let { if (said > 0.dp) maxOf(it - said, minOf(it, 180.dp)) else it }
                        Box(Modifier.fillParentMaxWidth().padding(top = 10.dp).heightIn(min = 360.dp)) {
                            when (filter) {
                                Filter.All -> if (archived > 0) Empty("All put away", "Your chats are in the archive. A new message brings its chat back here, unless the chat is muted.", Modifier.heightIn(max = under(460.dp)), scene = Bare.SPOOL) else Dyed(a.engine.me.collectAsStateWithLifecycle().value?.id.orEmpty()) { if (!hung.isNullOrEmpty()) HungEmpty(hung, { nav.go(Page.Scan(Scan.INVITE)) }) { nav.go(Page.Invite()) } else Empty("No threads yet", if (LocalDensity.current.fontScale > 1.45f) "Begin with one person." /* so that the first button stands on the first screen */ else "Every person you add gets a thread here, in a colour of their own. Send somebody your invitation, or scan theirs.", Modifier.heightIn(max = under(560.dp)), "Invite someone", "Scan their invitation", { nav.go(Page.Scan(Scan.INVITE)) }) { nav.go(Page.Invite()) } }
                                Filter.Unread -> Empty("All read", "New messages show up here until you open them.", Modifier.heightIn(max = under(460.dp)))
                                Filter.Later -> Unit
                                Filter.Groups -> Empty("No groups yet", "Bring up to ${app.relay.core.Engine.MAX_GROUP} people together.", Modifier.heightIn(max = under(520.dp)), "New group", scene = Bare.MEET) { nav.go(Page.NewGroup()) }
                                is Filter.In -> Empty("This folder is empty", "Choose which chats belong here.", Modifier.heightIn(max = under(520.dp)), "Choose chats") { folder = (filter as Filter.In).folder }
                            }
                        }
                    }
                }
                    // The threads of these few chats run on through the empty page to the pencil.
                    if (few) LooseEnds(list, shown.last().chat.id, shown.map { dyeOf(it.chat.id).solid }, Modifier.matchParentSize().padding(top = HEM_ROOM))
                }
            }
        } }
        if (picked.isEmpty() && (open.isNotEmpty() || archived > 0) && room() == Room.COMPACT) Fab(R.drawable.ic_edit, "New chat", Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 16.dp)) { fresh.show() }
    }
    if (fresh.shown) Sheet({ fresh.close() }) {
        fun go(p: Page) = fresh.go(nav, p)
        Item("New chat", "With somebody in your circle", R.drawable.ic_chat_bubble) { go(Page.NewChat) }
        Item("New group", "Up to ${app.relay.core.Engine.MAX_GROUP} people", R.drawable.ic_group_add) { go(Page.NewGroup()) }
        Item("Temporary chat", "A group that erases itself on every phone when its time is up", R.drawable.ic_timer) { go(Page.NewGroup(temporary = true)) }
        Item("Invite someone", "A code for one person", R.drawable.ic_qr_code) { go(Page.Invite()) }
        Item("Scan their invitation", null, R.drawable.ic_qr_code_scanner) { go(Page.Scan(Scan.INVITE)) }
    }
    folder?.let { id -> FolderSheet(folders.find { it.id == id }, all.orEmpty().filter { !it.chat.locked }, inFolders.filter { it.folder == id }.map { it.chat }.toSet(), { if (filter == Filter.In(id)) filter = Filter.All }) { folder = null } }
}

private fun archive(a: Acts, x: ChatItem, on: Boolean) {
    a.run { chats.change(x.chat.id) { it.copy(archived = on, pinned = if (on) 0 else it.pinned) } }
    a.say(if (on) "Archived" else "Back in your chats", "Undo") { a.run { chats.change(x.chat.id) { it.copy(archived = !on, pinned = x.chat.pinned) } } }
}

/** What connection there is, in words, and only when something is wrong. */
@Composable
fun ConnectionBanner() {
    val a = LocalActs.current
    val late by a.graph.cut.collectAsStateWithLifecycle()
    val full by a.engine.noRoom.collectAsStateWithLifecycle()
    if (full) {
        val c = LocalContext.current
        Snag(R.drawable.ic_storage, "This phone is full. New messages wait at the service until there is room.", "Free up space") { freeSpace(c) }
        return
    }
    if (!late) return
    val reach by a.graph.net.reach.collectAsStateWithLifecycle()
    val c = LocalContext.current
    val words = when (reach) {
        Reach.NONE -> "Waiting for the network. Messages will go when it is back."
        Reach.SIGN_IN -> "This Wi-Fi wants you to sign in first. Messages will go after that."
        Reach.SILENT -> "This network has no internet at the moment. Messages will go when it is back."
        Reach.OPEN -> "The service cannot be reached. Messages will go when it is back."
    }
    when (reach) {
        Reach.NONE -> Snag(R.drawable.ic_wifi_off, words)
        Reach.SIGN_IN -> Snag(R.drawable.ic_wifi_off, words, "Open Wi-Fi") { runCatching { c.startActivity(Intent(ACTION_WIFI_SETTINGS)) } } // Android offers the page to sign in there
        else -> Snag(R.drawable.ic_wifi_off, words, "Retry") { a.engine.kick() }
    }
}

/** What is wrong, above the chats, and the key that helps: beside the words, or below them where both have no room in one line. */
@Composable
private fun Snag(@DrawableRes icon: Int, words: String, key: String? = null, onKey: () -> Unit = {}) = BoxWithConstraints(Modifier.fillMaxWidth().background(Ui.c.surface2).heightIn(min = 40.dp), Alignment.CenterStart) {
    val below = key != null && maxWidth / LocalDensity.current.fontScale < 300.dp
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = if (key == null || below) 20.dp else 0.dp), Arrangement.spacedBy(10.dp), if (below) Alignment.Top else Alignment.CenterVertically) {
        Glyph(icon, Modifier.padding(top = if (below) 10.dp else 0.dp), 16.dp, Ui.c.text)
        Column(Modifier.weight(1f)) {
            Say(words, Type.caption, Modifier.padding(top = 8.dp, bottom = if (below) 0.dp else 8.dp), Ui.c.text)
            if (key != null && below) Button(key, Modifier.offset(x = (-14).dp), Btn.TEXT, small = true, onClick = onKey) // its word stands in line with the words
        }
        if (key != null && !below) Button(key, kind = Btn.TEXT, small = true, onClick = onKey)
    }
}

@Composable
internal fun Nudge(@DrawableRes icon: Int, title: String, body: String, onClose: (() -> Unit)? = null, onClick: () -> Unit) = Row(
    Modifier.padding(horizontal = 14.dp, vertical = 6.dp).fillMaxWidth().clip(Shape.l).background(Ui.c.surface).border(1.2.dp, Ui.c.line, Shape.l).combinedClickable(role = Role.Button, onClick = onClick).heightIn(min = 64.dp).padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Box(Modifier.size(40.dp).clip(Shape.full).background(Ui.dye.tint), Alignment.Center) { Glyph(icon, size = 22.dp, tint = Ui.dye.solid) }
    Column(Modifier.weight(1f)) { Say(title, Type.titleSmall); Say(body, Type.bodySmall, color = Ui.c.text2) }
    if (onClose != null) IconBtn(R.drawable.ic_close, "Not now", tint = Ui.c.text2, size = 20.dp, onClick = onClose) else Glyph(R.drawable.ic_chevron_right, Modifier.padding(end = 12.dp), tint = Ui.c.text2)
}

/** Something the empty list has to say. */
private class HungNote(val title: String, val body: String, val onClose: (() -> Unit)?, val onClick: () -> Unit)

/** The empty list while there is a notice: it hangs as a tag from the end of the loose thread, above the words and the two ways on. Without one the thread lies as [Empty] draws it. */
@Composable
private fun HungEmpty(all: List<HungNote>, onScan: () -> Unit, onInvite: () -> Unit) = Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
    val low = with(LocalDensity.current) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp() / maxOf(1f, fontScale) } < 640.dp
    all.forEachIndexed { i, n -> HungTag(n, i == 0, low) }
    Column(Modifier.padding(start = 24.dp, end = 24.dp, top = if (low) 12.dp else 24.dp), Arrangement.spacedBy(10.dp)) {
        Say("No threads yet", Type.headline, Modifier.semantics { heading() })
        if (!low) Say("Every person you add gets a thread here, in a colour of their own. Send somebody your invitation, or scan theirs.", Type.body, Modifier.widthIn(max = 420.dp), Ui.c.text2)
        Button("Invite someone", Modifier.padding(top = if (low) 0.dp else 10.dp).widthIn(max = 420.dp), onClick = onInvite)
        Button("Scan their invitation", Modifier.widthIn(max = 420.dp), Btn.OUTLINE, onClick = onScan)
    }
}

/** A tag with a notice on it. The [first] one hangs from the loose thread that comes in from the left edge, the next ones from the tag above. */
@Composable
private fun HungTag(n: HungNote, first: Boolean, low: Boolean) {
    val c = Ui.c; val dye = Ui.dye; val paper = if (c.dark) dye.tint else c.surface; val edge = if (c.dark) c.lineStrong.copy(alpha = 0.6f) else c.lineStrong
    val air = if (!first) 14.dp else if (low) 20.dp else 44.dp; val hole = 14.dp
    Box(Modifier.fillMaxWidth().drawBehind {
        val side = 24.dp.toPx(); val top = air.toPx(); val cut = 16.dp.toPx(); val r = 12.dp.toPx(); val right = minOf(size.width - side, side + 420.dp.toPx())
        val x = side + (right - side) * 0.42f; val eye = Offset(x, top + hole.toPx())
        val tag = Path().apply {
            moveTo(side + cut, top); lineTo(right - cut, top); lineTo(right, top + cut); lineTo(right, size.height - r); quadraticTo(right, size.height, right - r, size.height)
            lineTo(side + r, size.height); quadraticTo(side, size.height, side, size.height - r); lineTo(side, top + cut); close()
        }
        translate(0f, 2.dp.toPx()) { drawPath(tag, Color.Black.copy(alpha = if (c.dark) 0.3f else 0.10f)) }
        drawPath(tag, paper); drawPath(tag, edge, style = Stroke(1.2.dp.toPx()))
        drawCircle(c.bg, 5.dp.toPx(), eye); drawCircle(edge, 5.dp.toPx(), eye, style = Stroke(1.5.dp.toPx()))
        val line = Path().apply { if (first) { moveTo(-8.dp.toPx(), top * 0.35f); cubicTo(x * 0.5f, top * 0.1f - 4.dp.toPx(), x + 6.dp.toPx(), top * 0.1f, eye.x, eye.y) } else { moveTo(x, -1.dp.toPx()); lineTo(eye.x, eye.y) } }
        cord(line, dye.solid, (if (first && !low) 5.dp else 4.dp).toPx())
        knot(eye, dye.solid, paper, 4.dp.toPx(), ring = 0f)
    }.padding(start = 24.dp, end = 24.dp, top = air)) {
        Row(Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(Shape.s).combinedClickable(role = Role.Button, onClick = n.onClick).heightIn(min = 64.dp).padding(start = 16.dp, top = hole + 10.dp, bottom = 12.dp, end = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Say(n.title, Type.titleSmall); Say(n.body, Type.bodySmall, color = c.text2) }
            if (n.onClose != null) IconBtn(R.drawable.ic_close, "Not now", tint = c.text2, size = 20.dp, onClick = n.onClose) else Glyph(R.drawable.ic_chevron_right, Modifier.padding(end = 12.dp), tint = c.text2)
        }
    }
}

@Composable
private fun Shelf(@DrawableRes icon: Int, name: String, n: Int = 0, note: String? = null, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().combinedClickable(role = Role.Button, onClick = onClick).heightIn(min = if (note == null) 48.dp else 64.dp).padding(start = 32.dp, end = 20.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Box(Modifier.width(52.dp), Alignment.Center) { Glyph(icon, size = 20.dp, tint = Ui.c.text2) }
    if (note == null) { Say(name, Type.titleSmall, Modifier.weight(1f), Ui.c.text2); Text("$n", color = Ui.c.text3, style = Type.meta) }
    else Column(Modifier.weight(1f)) { Say(name, Type.titleSmall); Say(note, Type.bodySmall, color = Ui.c.text2) }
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
fun ChatRow(x: ChatItem, picked: Boolean = false, waiting: Int = 0, onLong: (() -> Unit)? = null, /** The chat is put away: its thread is wound up. */ wound: Boolean = false, /** It is taken back: the thread unwinds. */ back: Boolean = false, /** A reaction that comes just now. */ visit: Visit? = null, onClick: () -> Unit) {
    val a = LocalActs.current
    val c = Ui.c
    val chat = x.chat
    val last = x.last
    val new = chat.unread > 0 || chat.markedUnread
    val writing = writers(chat.id) { "" }
    val typing = writing.isNotEmpty()
    val tap = haptics()
    val dye = dyeOf(chat.id)
    val voiced by a.graph.voice.drafts.chats.collectAsStateWithLifecycle()
    val still = Ui.still
    val pluck = rememberPluck()
    val newest = last?.takeIf { !it.mine }?.guid
    val seen = remember(chat.id) { arrayOf(newest) }
    LaunchedEffect(newest) { if (newest != null && newest != seen[0] && !still) pluck.go(); seen[0] = newest }
    val graph = LocalActs.current.graph
    val draft = remember(chat.id, chat.draft) { graph.going.without(chat.id, chat.draft) } // what was sent this moment is no draft
    LaunchedEffect(visit) { if (visit != null && !still) pluck.go() }
    LaunchedEffect(writing.firstOrNull()?.heard) { if (typing && !still) pluck.go() } // the thread is plucked at each of their signals, in their rhythm
    val loose by androidx.compose.animation.core.animateFloatAsState(if (back) 1f else 0f, if (still) androidx.compose.animation.core.snap() else androidx.compose.animation.core.tween(300, easing = Film.glide), label = "unwound")
    Row(
        Modifier.fillMaxWidth().background(if (picked) c.surface2 else Color.Transparent).combinedClickable(role = Role.Button, onLongClick = onLong?.let { { tap.play(Tap.LONG); it() } }, onLongClickLabel = "Select", onClick = onClick)
            .semantics { selected = picked }.drawBehind {
                if (wound) return@drawBehind coil(dye.solid, c.bg, if (new) chat.unread.coerceIn(1, 3) else 0, loose)
                if (!new && !typing) return@drawBehind
                val at = 22.dp.toPx(); val swing = 4.5.dp.toPx()
                // At night what is new lies in the light of its own thread; by day the paper is light enough.
                if (new && c.dark && !picked) {
                    val far = size.width * 0.5f; val k = size.height * 0.56f / far
                    scale(1f, k, Offset(at, size.height / 2)) { drawCircle(Brush.radialGradient(0f to dye.solid.copy(alpha = 0.30f), 0.4f to dye.solid.copy(alpha = 0.13f), 1f to Color.Transparent, center = Offset(at, size.height / 2), radius = far), far, Offset(at, size.height / 2)) }
                }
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
            if (chat.kind == ChatKind.SELF) ClothTile(52.dp, Modifier.knotLight(chat.id, dye.solid).then(edge))
            else if (chat.kind == ChatKind.DIRECT) StatusRing(chat.id, 52.dp) { Avatar(chat.id, x.shown, x.avatar, 52.dp, Modifier.glow(needs(chat.id), dye.solid).knotLight(chat.id, dye.solid).then(edge).shared(Travel.face(chat.id), Shape.full)) } // a ring while they have a status; a tap on it opens it
            else Avatar(chat.id, x.shown, x.avatar, 52.dp, Modifier.knotLight(chat.id, dye.solid).then(edge).shared(Travel.face(chat.id), Shape.full), group = chat.kind == ChatKind.GROUP) // the face travels to the chat's bar
            if (picked) Box(Modifier.align(Alignment.BottomEnd).size(22.dp).clip(Shape.full).background(c.bg).padding(2.dp).clip(Shape.full).background(c.ink), Alignment.Center) { Glyph(R.drawable.ic_check, size = 13.dp, tint = c.onInk, label = "Selected") }
            else if (visit != null) VisitSign(visit, dye.solid, Modifier.align(Alignment.BottomEnd))
            else if (chat.kind == ChatKind.DIRECT && elsewhere(chat.id)) CordBadge(dye.solid, Modifier.align(Alignment.BottomEnd))
        }
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            // With the largest letters the time goes to its own line, so that the name is read to its end.
            val big = LocalDensity.current.fontScale > 1.7f
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Say(x.shown, Type.titleSmall, Modifier.weight(1f), lines = 1)
                if (!big) Text(moment(LocalContext.current, last?.at ?: chat.lastAt), color = if (new) c.text else c.text2, style = if (new) Type.meta.copy(fontWeight = FontWeight(680)) else Type.meta)
            }
            if (big) Text(moment(LocalContext.current, last?.at ?: chat.lastAt), color = c.text2, style = Type.meta)
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                val tone = if (new) c.text else c.text2
                when {
                    typing -> { StrandMark(writing[0], dye.solid, Modifier.padding(end = 4.dp)); Say(writingLine(writing, false), Type.bodySmall, Modifier.weight(1f), dye.solid, 1) }
                    chat.id in voiced && !new -> Say("Voice draft", Type.bodySmall, Modifier.weight(1f), c.warn, 1)
                    draft.isNotEmpty() && !new -> { Say("Draft:", Type.bodySmall, color = c.warn); Say(draft.replace('\n', ' '), Type.bodySmall, Modifier.weight(1f), c.text2, 1) }
                    last == null -> Say(if (chat.until > 0) "Goes away ${dayAndTimeIn(LocalContext.current, chat.until)}" else "", Type.bodySmall, Modifier.weight(1f), tone, 1)
                    else -> {
                        if (last.mine && last.kind != MessageKind.CALL && last.kind != MessageKind.NOTICE && chat.kind != ChatKind.SELF) StateMark(last.state, tone, read = dye.solid)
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

/** The thread of a chat that was put away: wound up on itself where it hangs in the list. What has come since hangs out of it, a knot for each up to three. [loose]: how far it is unwound, 0 to 1. */
private fun DrawScope.coil(dye: Color, ground: Color, knots: Int, loose: Float) {
    val x = 16.dp.toPx(); val r = 10.dp.toPx(); val w = 2.6.dp.toPx(); val y = if (knots > 0) 25.dp.toPx() else size.height / 2
    if (knots > 0 && loose < 1f) {
        val end = minOf(y + r + (9 + 11 * knots).dp.toPx(), size.height - 3.dp.toPx())
        cord(Path().apply { moveTo(x + r * 0.9f, y); cubicTo(x + r * 1.1f, y + r, x + 2.dp.toPx(), y + r + 2.dp.toPx(), x + 3.dp.toPx(), end) }, dye, w)
        repeat(knots) { i -> knot(Offset(x + 3.dp.toPx(), minOf(y + r + (9 + 11 * i).dp.toPx(), size.height - 6.dp.toPx())), dye, ground, 3.8.dp.toPx(), ring = 1.6.dp.toPx()) }
    }
    val turns = 2.6f * (1 - loose)
    if (turns > 0.05f) {
        val path = Path(); val n = 72
        for (i in 0..n) { val u = i / n.toFloat(); val a = 2 * Math.PI.toFloat() * turns * u; val q = r * (0.2f + 0.8f * u) * (1 - 0.4f * loose); val o = Offset(x + q * kotlin.math.cos(a), y + q * kotlin.math.sin(a)); if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) }
        cord(path, dye, w)
    }
    if (loose > 0f) thread(Offset(22.dp.toPx(), y - y * loose), Offset(22.dp.toPx(), y + (size.height - y) * loose), dye, 3.5.dp.toPx() * loose.coerceAtLeast(0.6f))
}

@DrawableRes
private fun icon(x: ChatItem): Int? = when (x.last?.kind) {
    MessageKind.PLACE -> R.drawable.ic_location_on
    MessageKind.GAME -> R.drawable.ic_casino
    MessageKind.POLL -> R.drawable.ic_ballot
    MessageKind.LIST -> R.drawable.ic_checklist
    MessageKind.WAKE -> R.drawable.ic_alarm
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
        IconBtn(R.drawable.ic_archive, "Archive") {
            val was = all.map { it.chat.id to it.chat.pinned }
            each { it.copy(archived = true, pinned = 0) }
            a.say(if (was.size == 1) "Archived" else "${was.size} archived", "Undo") { a.run { was.forEach { (id, pin) -> chats.change(id) { it.copy(archived = false, pinned = pin) } } } }
        }
        Menu(listOf(
            if (unread) MenuItem("Mark as read", R.drawable.ic_done_all) { val ids = all.map { it.chat.id }; onDone(); a.run { ids.forEach { chats.read(it) } } }
            else MenuItem("Mark as unread", R.drawable.ic_mark_chat_unread) { each { it.copy(markedUnread = true) } },
            MenuItem("Hide behind the lock", R.drawable.ic_visibility_off) { if (host?.canLock() == false) code = all.map { it.chat.id } else hide(a, all.map { it.chat.id }, onDone) },
            MenuItem("Delete from this account", R.drawable.ic_delete, true) { delete = true },
        ))
    }
    Papered {
    if (mute) MuteSheet({ mute = false }) { until -> each { it.copy(mutedUntil = until) } }
    code?.let { ids -> CodeFirst({ code = null }) { code = null; hide(a, ids, onDone) } }
    if (delete) Ask(if (all.size == 1) "Delete this chat?" else "Delete ${all.size} chats?", "The messages and files are erased on your devices. The other people keep theirs. Groups stay; leave them from the group's page.", "Delete", onNo = { delete = false }) {
        val ids = all.map { it.chat }
        delete = false; onDone()
        a.run { ids.forEach { chats.clear(it.id, it.kind != ChatKind.GROUP || it.left) } }
    }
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
internal fun CodeFirst(onClose: () -> Unit, title: String = "Hidden chats need a lock", why: String = "This phone has no screen lock. Choose a code of your own for this app: it opens your hidden chats, and nobody else can.", onSet: () -> Unit) {
    val a = LocalActs.current
    var pad by remember { mutableStateOf(false) }
    if (!pad) Ask(title, why, "Choose a code", danger = false, onNo = onClose) { pad = true }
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
private fun FolderSheet(f: app.relay.core.Folder?, all: List<ChatItem>, inside: Set<String>, onGone: () -> Unit, onClose: () -> Unit) = Sheet(onClose, own = true) {
    val a = LocalActs.current
    var name by rememberSaveable { mutableStateOf(f?.name.orEmpty()) }
    var chosen by rememberSaveable { mutableStateOf(if (f == null) emptySet() else inside) }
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
    front = { Avatar(id, name, picture, 40.dp, group = group) }, // the face stands before the name, as in every other list
    end = {
        Box(Modifier.size(24.dp).clip(Shape.full).then(if (on) Modifier.background(Ui.c.ink) else Modifier.border(2.dp, Ui.c.lineStrong, Shape.full)), Alignment.Center) { if (on) Glyph(R.drawable.ic_check, size = 16.dp, tint = Ui.c.onInk) }
    },
)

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
    // Away from the app, the hidden chats close again: whoever picks the phone up next is asked first.
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { if (locked && host != null) open = false }
    if (code) CodeFirst({ code = false }) { code = false; open = true }
    if (locked) Private()
    Hall(if (locked) "Hidden chats" else "Archived", if (locked) R.drawable.ic_visibility_off else R.drawable.ic_archive, placeDye(Spot.CHATS), { nav.back() }) {
        val shown = all.filter { if (locked) it.chat.locked else it.chat.archived && !it.chat.locked }
        when {
            !open -> Empty("Hidden", "Confirm that it is you.", Modifier.padding(top = HEM_ROOM), action = "Open", scene = Bare.EYE) { if (host?.canLock() == false) code = true else host?.confirm("Open hidden chats") { open = true } }
            shown.isEmpty() -> Empty(if (locked) "No hidden chats" else "Nothing archived", if (locked) "Select a chat in the list to hide it behind the lock." else "Swipe a chat to the left to put it away.", Modifier.padding(top = HEM_ROOM), scene = if (locked) Bare.EYE else Bare.SPOOL)
            else -> LazyColumn(Modifier.weight(1f).safeBottom(), contentPadding = PaddingValues(top = HEM_ROOM - 8.dp)) {
                items(shown, { it.chat.id }) { x ->
                    val still = Ui.still; var back by remember { mutableStateOf(false) }
                    // The thread unwinds before the eyes, then the row goes. The work belongs to the app, not to this page: leaving it loses nothing.
                    SwipeRow(Modifier.animateItem(), R.drawable.ic_unarchive, if (locked) "Show again" else "Take back", !back, {
                        if (!back) { back = true; a.run { if (!still) delay(260); if (locked) chats.change(x.chat.id) { it.copy(locked = false) } else archive(a, x, false) } }
                    }) { ChatRow(x, wound = true, back = back) { nav.go(Page.Talk(x.chat.id)) } }
                }
            }
        }
    }
}
