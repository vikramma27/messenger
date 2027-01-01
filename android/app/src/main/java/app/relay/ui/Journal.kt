package app.relay.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.FileState
import app.relay.core.ListItem
import app.relay.core.Memory
import app.relay.core.Message
import app.relay.core.MessageItem
import app.relay.core.SendState
import app.relay.core.memory
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// The journal of a list: the photos, videos and words that belong to its things, by the day they happened, and the days on which things were done.

/** One leaf of it. Without a message it says that the thing was done. */
internal class DayLeaf(val day: Long, val at: Long, val item: String, val x: MessageItem? = null)

private fun dayAt(at: Long) = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
private fun noon(day: Long) = LocalDate.ofEpochDay(day).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
/** When it was ticked off; an older app did not write it down, there the last change counts. */
private val ListItem.tied get() = if (doneAt > 0) doneAt else at

/** Newest first. [only]: one thing of the list; empty: all of them. */
internal fun leaves(items: List<ListItem>, all: List<MessageItem>, only: String = ""): List<DayLeaf> =
    (all.mapNotNull { x -> x.message.memory()?.takeIf { only.isEmpty() || it.item == only }?.let { m -> DayLeaf(if (m.day > 0) m.day.toLong() else dayAt(x.message.at), x.message.at, m.item, x) } } +
        items.filter { it.done && !it.gone && (only.isEmpty() || it.id == only) }.map { DayLeaf(dayAt(it.tied), it.tied, it.id) }).sortedWith(compareByDescending<DayLeaf> { it.day }.thenByDescending { it.at })

/** The day a leaf belongs to, on its chip; 0: today, when it is sent. */
internal fun dayName(day: Int) = if (day == 0) "Today" else day(noon(day.toLong()))

/** The days that are over, back for sixty years: which one was it? */
@Composable
internal fun MemoryDay(onClose: () -> Unit, onDay: (Int) -> Unit) {
    val today = remember { LocalDate.now().toEpochDay() }
    DaySheet(remember { (LocalDate.now().minusYears(60).toEpochDay()..today).toSet() }, onClose, "When was it?", true) { d -> onDay(if (d.toEpochDay() == today) 0 else d.toEpochDay().toInt()) }
}

/** The pictures of the journals, newest first: by list, or with [list] by the thing of that list. */
@Composable
internal fun memoryLooks(chat: String?, list: String = ""): Map<String, List<FileRow>> {
    val a = LocalActs.current
    return remember(chat, list) {
        a.dao.memoryLooksFlow(chat, Memory.MARK + if (list.isEmpty()) "" else "$list\"").map { all ->
            all.mapNotNull { f -> memoryIn(f.body)?.let { (if (list.isEmpty()) it.list else it.item) to f.file } }.groupBy({ it.first }, { it.second })
        }
    }.collectAsStateWithLifecycle(emptyMap()).value
}
private fun memoryIn(extra: String) = runCatching { app.relay.core.json.decodeFromString(app.relay.core.Extra.serializer(), extra).memory }.getOrNull()

/** Four small pictures at most, and how many more there are. */
@Composable
internal fun LookStrip(all: List<FileRow>, side: Dp, onOpen: (() -> Unit)? = null) {
    if (all.isEmpty()) return
    Row(Modifier.then(if (onOpen != null) Modifier.clip(Shape.s).clickable(onClickLabel = "Open the journal", role = Role.Button, onClick = onOpen) else Modifier).semantics { contentDescription = plural(all.size, "photo or video", "photos and videos") }, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
        all.take(4).forEach { f -> Box(Modifier.size(side).clip(Shape.s), Alignment.Center) { Picture(f, Modifier.fillMaxSize(), side = 240); if (f.kind == FileKind.VIDEO) Glyph(R.drawable.ic_play_arrow, size = 20.dp, tint = Color.White) } }
        if (all.size > 4) Say("+${all.size - 4}", Type.label, Modifier.padding(start = 4.dp), Ui.c.text2)
    }
}

/** The addresses in what is being written: in a field they cannot be touched, here they can. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WebRow(text: String) {
    val all = remember(text) { webIn(text).map { it.second }.distinct().take(12) }
    if (all.isEmpty()) return
    val open = LocalUriHandler.current; val a = LocalActs.current
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        all.forEach { url -> Button(shortWeb(url), kind = Btn.TONAL, small = true, icon = R.drawable.ic_open_in_new) { runCatching { open.openUri(url) }.onFailure { a.say("No app on this phone opens this address.") } } }
    }
}

/** What of a list a message in the chat belongs to. */
@Composable
internal fun memoryOf(m: Message): Memory? = remember(m.extra) { m.memory() }

/** In the chat, above a photo that belongs to a list: what it is for, and the way there. */
@Composable
internal fun MemoryLine(m: Memory, chat: String, color: Color, modifier: Modifier) {
    val a = LocalActs.current; val nav = LocalNav.current
    val list by remember(m.list) { a.dao.listFlow(m.list) }.collectAsStateWithLifecycle(null)
    val items by remember(m.list) { a.dao.everyItemFlow(m.list) }.collectAsStateWithLifecycle(emptyList())
    val x = items.find { it.id == m.item }
    if (list?.chat != chat || list?.gone == true || x == null) return
    Row(modifier.clickable(onClickLabel = "Open its journal", role = Role.Button) { nav.go(Page.Journal(chat, m.list, m.item)) }.heightIn(min = 40.dp).padding(horizontal = 12.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Glyph(R.drawable.ic_book, size = 18.dp, tint = color); Say("${list!!.title}: ${x.text}", Type.caption, Modifier.weight(1f, false), color, 1)
    }
}

@Composable
fun JournalPage(chat: String, list: String, item: String) {
    val a = LocalActs.current; val nav = LocalNav.current; val c = Ui.c; val context = LocalContext.current
    val l by remember { a.dao.listFlow(list) }.collectAsStateWithLifecycle(null)
    val items by remember { a.dao.everyItemFlow(list) }.collectAsStateWithLifecycle(null)
    val messages by remember { a.dao.memoriesFlow(chat, Memory.MARK + "$list\"") }.collectAsStateWithLifecycle(null)
    val timer by remember { a.dao.chatFlow(chat).map { it?.chat?.timer ?: 0 } }.collectAsStateWithLifecycle(0)
    val everyone by remember { a.dao.everyoneFlow() }.collectAsStateWithLifecycle(emptyList())
    val me by a.engine.me.collectAsStateWithLifecycle()
    var files by rememberSaveable { mutableStateOf<List<Uri>?>(null) } // what was picked is still here after the lock
    var writes by rememberSaveable { mutableStateOf(false) }
    var asks by rememberSaveable { mutableStateOf(false) } // for which thing, on the page of the whole list
    var away by rememberSaveable { mutableStateOf("") }
    var there by remember { mutableStateOf(false) }
    LaunchedEffect(l == null, l?.gone) { if (l != null) there = true; if (l?.gone == true || l == null && there) nav.back() }
    val x = items?.find { it.id == item }
    val gallery = rememberGallery(20, films = true, onCamera = { nav.go(Page.Camera(chat, memory = Memory(list, item))) }) { all -> files = all.onEach { hold(context, it, true) } }
    val row = l ?: return
    val all = remember(items, messages, item) { val i = items; val m = messages; if (i == null || m == null) null else leaves(i, m, item) }
    fun name(id: String) = if (id == me?.id) "You" else everyone.find { it.id == id }?.shown ?: "Somebody"
    val alone = chat == me?.id
    Dyed(chat) { Box(Modifier.fillMaxSize()) {
        // Android 10 drew the words of the cloth over the page that covers them: what is covered is not drawn at all.
        PlaceStage(row.title, dyeOf(chat), Figure.Icon(R.drawable.ic_book), Modifier.drawWithContent { if (files == null) drawContent() }, onBack = { nav.back() }, note = if (item.isEmpty()) "Journal" else "Photos, videos and words", woven = true, actions = {
            if (item.isNotEmpty()) Menu(listOf(MenuItem("The whole journal", R.drawable.ic_book) { nav.go(Page.Journal(chat, list)) }, MenuItem("Open the chat", R.drawable.ic_chat_bubble) { nav.talk(chat) }))
        }) {
            Column(Modifier.fillMaxSize()) {
                val leafs = all
                if (leafs == null) Box(Modifier.weight(1f).padding(top = HEM_ROOM)) { Skeleton(4) }
                else LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = HEM_ROOM, bottom = 20.dp)) {
                    if (x != null) item("thing") { Thing(x) { a.run { chats.putItem(row, x) { now -> now.copy(done = !x.done) } } } }
                    if (leafs.none { it.x != null }) item("empty") {
                        Empty("No photos or words yet", if (item.isEmpty()) "Open a thing of this list and add the photos, videos and words of that day. Here they stand together, day by day." else "Add the photos, videos and words of that day. " + if (alone) "They stay here for you." else "They stay here, for everybody in the chat.", Modifier.fillParentMaxHeight(if (item.isEmpty()) 1f else 0.7f), scene = Bare.FRAMES)
                    }
                    itemsIndexed(leafs, { _, f -> f.x?.message?.guid ?: "done/${f.item}" }) { i, f ->
                        val before = leafs.getOrNull(i - 1)
                        LeafRow(f, items!!.find { it.id == f.item }?.text.orEmpty(), named = item.isEmpty(), first = before?.day != f.day, top = i == 0, last = i == leafs.lastIndex,
                            by = f.x?.takeIf { !alone }?.let { if (it.message.mine) "You" else name(it.message.sender) }, onItem = { nav.go(Page.Journal(chat, list, f.item)) }, onAway = { away = f.x?.message?.guid.orEmpty() })
                    }
                }
                if (timer > 0) Say("Messages in this chat disappear. What you add here stays until it is taken out.", Type.caption, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), c.text2)
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp)) {
                    if (item.isEmpty()) Button("Add to a thing", Modifier.weight(1f), icon = R.drawable.ic_add, enabled = items?.any { !it.gone } == true) { asks = true }
                    else {
                        Button("Photos, videos", Modifier.weight(1f), icon = R.drawable.ic_photo_library, enabled = x != null, tight = true) { gallery.open() }
                        Button("Words", Modifier.weight(1f), Btn.TONAL, icon = R.drawable.ic_edit, enabled = x != null, tight = true) { writes = true }
                    }
                }
            }
        }
        files?.let { some ->
            fun close() { some.forEach { hold(context, it, false) }; files = null }
            SendPage(chat, some, false, "", null, onClose = { close() }, memory = Memory(list, item)) { files = null }
        }
    } }
    if (writes) WordsOfDay({ writes = false }) { t, day -> writes = false; a.run { chats.send(chat, t, memory = Memory(list, item, day)) } }
    if (asks) Sheet({ asks = false }) {
        Say("Which thing is it about?", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { heading() })
        items.orEmpty().filter { !it.gone }.sortedWith(compareByDescending<ListItem> { it.done }.thenByDescending { it.tied }).forEach { t -> Item(t.text, if (t.done) "Done, ${day(t.tied)}" else null, if (t.done) R.drawable.ic_check_circle else R.drawable.ic_star) { asks = false; nav.go(Page.Journal(chat, list, t.id)) } }
    }
    messages?.find { it.message.guid == away }?.let { m ->
        val mine = m.message.mine
        Ask("Take this out of the journal?", if (alone) "It is deleted from your notes as well." else if (mine) "It is deleted from the chat as well, for everybody." else "It is deleted from the chat as well, on your devices. The others keep it.", "Delete", onNo = { away = "" }) { away = ""; a.run { chats.delete(listOf(m.message), mine && !alone) } }
    }
}

/** The thing itself, on top of its page: its words with their links, and whether it is done. */
@Composable
private fun Thing(x: ListItem, onTurn: () -> Unit) {
    val c = Ui.c; val dye = Ui.dye.solid; val tap = haptics()
    Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp).fillMaxWidth().clip(Shape.l).background(c.surface).border(1.dp, c.line, Shape.l).padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 8.dp), Arrangement.spacedBy(4.dp)) {
        SayLinked(x.text, Type.title, color = c.text)
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(x.done, role = Role.Checkbox) { tap.play(Tap.PICK); onTurn() }.semantics { stateDescription = if (x.done) "Done" else "To do" }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Glyph(if (x.done) R.drawable.ic_check_circle else R.drawable.ic_star, tint = dye)
            Say(if (x.done) "Done, ${day(x.tied)}" else "Still to do. Tap when it is done", Type.label, color = c.text2)
        }
    }
}

private val TIE = 34.dp

/** One leaf on the thread of the journal. [first]: the first of its day, which stands above it. */
@Composable
private fun LeafRow(f: DayLeaf, thing: String, named: Boolean, first: Boolean, top: Boolean, last: Boolean, by: String?, onItem: () -> Unit, onAway: () -> Unit) {
    val c = Ui.c; val dye = Ui.dye.solid; val nav = LocalNav.current; val x = f.x
    Column(Modifier.fillMaxWidth().drawBehind {
        val at = TIE.toPx(); val y = 22.dp.toPx()
        thread(Offset(at, if (top) y else 0f), Offset(at, if (last) y.coerceAtMost(size.height) else size.height), dye, 2.6.dp.toPx())
        if (first) knot(Offset(at, y), dye, c.bg, 8.dp.toPx())
    }.padding(start = 58.dp, end = 16.dp, top = 8.dp, bottom = 10.dp), Arrangement.spacedBy(8.dp)) {
        if (first) Say(day(noon(f.day)), Type.title, Modifier.semantics { heading() }, c.text)
        if (x == null) return@Column Row(Modifier.then(if (named) Modifier.clip(Shape.s).clickable(onClick = onItem) else Modifier).heightIn(min = 32.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Glyph(R.drawable.ic_check_circle, size = 20.dp, tint = dye); Say(if (named) "Done: $thing" else "Done", Type.titleSmall, Modifier.weight(1f, false), c.text, 2)
        }
        val m = x.message; val looks = x.files.filter { !it.once && (it.kind == FileKind.IMAGE || it.kind == FileKind.VIDEO) }; val busy = m.mine && m.state == SendState.WAITING
        Column(Modifier.fillMaxWidth().clip(Shape.l).background(c.surface).border(1.dp, c.line, Shape.l), Arrangement.spacedBy(2.dp)) {
            if (named && thing.isNotEmpty()) Say(thing, Type.titleSmall, Modifier.fillMaxWidth().clickable(onClickLabel = "Open this thing", onClick = onItem).padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 6.dp), dye, 2)
            if (looks.size == 1) looks[0].let { p -> Look(p, m.chat, busy, Modifier.fillMaxWidth().aspectRatio(if (p.width > 0 && p.height > 0) (p.width.toFloat() / p.height).coerceIn(0.75f, 1.9f) else 1.3f)) }
            else looks.chunked(2).forEach { two -> Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) { two.forEach { p -> Look(p, m.chat, busy, Modifier.weight(1f).aspectRatio(if (two.size == 1) 2f else 1f)) } } }
            x.files.filter { it !in looks && !it.once }.forEach { p -> Papers(p) }
            if (m.body.isNotBlank()) SayLinked(m.body, Type.body, Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp), c.text)
            Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Say(listOfNotNull(by, if (m.state == SendState.FAILED) "Not sent. Open the chat to try again" else if (busy) "On its way" else null).joinToString(" · "), Type.caption, Modifier.weight(1f), if (m.state == SendState.FAILED) c.danger else c.text2)
                Menu(listOf(MenuItem("Show in the chat", R.drawable.ic_chat_bubble) { nav.talk(m.chat, m.guid) }, MenuItem("Delete", R.drawable.ic_delete, true, onClick = onAway)), tint = c.text3)
            }
        }
    }
}

/** One photo or video, large: a touch opens it, or fetches it first. */
@Composable
private fun Look(f: FileRow, chat: String, busy: Boolean, modifier: Modifier) {
    val a = LocalActs.current; val nav = LocalNav.current; val ready = f.state == FileState.READY
    Box(modifier.growsFrom(f.id).clickable(onClickLabel = if (ready) "Open" else "Load") { if (a.engine.media.making(f)) Unit else if (ready) nav.go(Page.Viewer(f.id, chat)) else a.run { load(f) } }.semantics { contentDescription = if (f.kind == FileKind.VIDEO) "Video" else "Photo" }, Alignment.Center) {
        Picture(f, Modifier.fillMaxSize())
        if (!ready || busy) Box(Modifier.size(56.dp).clip(Shape.full).background(Color.Black.copy(alpha = 0.5f)), Alignment.Center) { Loading(f, busy) }
        else if (f.kind == FileKind.VIDEO) Box(Modifier.size(52.dp).clip(Shape.full).background(Color.Black.copy(alpha = 0.5f)), Alignment.Center) { Glyph(R.drawable.ic_play_arrow, tint = Color.White) }
    }
}

/** A file that this phone cannot show as a picture. */
@Composable
private fun Papers(f: FileRow) {
    val a = LocalActs.current; val nav = LocalNav.current; val c = LocalContext.current
    Item(f.name.ifEmpty { "File" }, size(c, f.size), R.drawable.ic_description) { if (f.state != FileState.READY) a.run { load(f) } else if (ownLook(f.kind, f.mime)) nav.go(Page.Look(f.id)) else openOutside(c, f) }
}

/** Words for the journal, and the day they belong to. */
@Composable
private fun WordsOfDay(onClose: () -> Unit, onDone: (String, Int) -> Unit) = Sheet(onClose) {
    var t by rememberSaveable { mutableStateOf("") }; var at by rememberSaveable { mutableIntStateOf(0) }; var dating by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
        Say("Words", Type.title, Modifier.semantics { heading() })
        Field(t, { t = it.take(4_000) }, "How was it?", single = false, lines = 8, keyboard = KeyboardOptions(KeyboardCapitalization.Sentences))
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Chip(dayName(at), at > 0, R.drawable.ic_history) { dating = true }
            Button("Save", Modifier.weight(1f), enabled = t.isNotBlank()) { onDone(t.trim(), at) }
        }
    }
    if (dating) MemoryDay({ dating = false }) { dating = false; at = it }
}
