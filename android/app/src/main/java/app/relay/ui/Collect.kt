package app.relay.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Bond
import app.relay.core.ChatItem
import app.relay.core.ChatKind
import app.relay.core.FileKind
import app.relay.core.ListItem
import app.relay.core.Message
import app.relay.core.MessageItem
import app.relay.core.Reminder
import app.relay.core.newId
import kotlinx.coroutines.launch

// ---- starred messages

@Composable
fun StarredPage() {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val all by remember { a.dao.starredFlow() }.collectAsStateWithLifecycle(null)
    val names = titles()
    Hall("Starred messages", R.drawable.ic_star_fill, Ui.c.dyes[1], { nav.back() }) {
        val list = all
        if (list == null) Box(Modifier.padding(top = HEM_ROOM)) { Skeleton() } else if (list.isEmpty()) Empty("No stars yet", "Press a message for long and choose the star to find it again here.", Modifier.padding(top = HEM_ROOM), scene = Bare.STAR)
        else LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = HEM_ROOM - 4.dp, bottom = 24.dp)) {
            itemsIndexed(list, { _, x -> x.message.id }) { i, x ->
                val m = x.message
                val name = names[m.chat] ?: "Chat"
                Starred(x, name, list.getOrNull(i - 1)?.message?.chat == m.chat, list.getOrNull(i + 1)?.message?.chat == m.chat, moment(c, m.at), Modifier.animateItem(), { nav.go(Page.Talk(m.chat, m.guid)) }) { failed -> a.run { try { chats.star(listOf(m), false) } catch (x: Exception) { failed(); throw x } } }
            }
        }
    }
}

/**
 * One star: it is the knot on the thread of its chat. What follows from the same chat hangs on the same piece, and only the first of them says whose it is.
 * [above], [below]: whether the neighbour is of the same chat. A star that is taken away comes loose at once, then its row goes.
 */
@Composable
private fun Starred(x: MessageItem, name: String, above: Boolean, below: Boolean, time: String, modifier: Modifier, onOpen: () -> Unit, onOff: (failed: () -> Unit) -> Unit) {
    val c = Ui.c; val m = x.message; val dye = dyeOf(m.chat).solid
    var off by remember(m.id) { mutableStateOf(false) }
    val tied by animateFloatAsState(if (off) 0f else 1f, if (Ui.still) snap() else Motion.tie(), label = "star")
    val head = if (above) 0.dp else 34.dp
    val file = x.files.firstOrNull()
    Row(modifier.fillMaxWidth().clickable(onClick = onOpen).drawBehind {
        val at = 36.dp.toPx(); val y = (head + 32.dp).toPx()
        val from = if (above) 0f else 16.dp.toPx(); val to = if (below) size.height else minOf(size.height - 10.dp.toPx(), y + 40.dp.toPx())
        thread(Offset(at, from), Offset(at, to), dye, 2.6.dp.toPx())
        if (!above) knot(Offset(at, from), dye, c.bg, 3.dp.toPx(), ring = 0f)
        if (!below) knot(Offset(at, to), dye, c.bg, 3.dp.toPx(), ring = 0f)
        drawCircle(c.bg, 15.dp.toPx(), Offset(at, y))
    }.padding(end = 16.dp)) {
        Box(Modifier.padding(start = 12.dp, top = head + 8.dp).graphicsLayer { val k = 0.8f + 0.2f * tied; scaleX = k; scaleY = k; rotationZ = -36f * (1f - tied) }) {
            IconBtn(if (off) R.drawable.ic_star else R.drawable.ic_star_fill, "Take the star away", tint = dye, enabled = !off, size = 26.dp) { off = true; onOff { off = false } }
        }
        Column(Modifier.weight(1f).padding(start = 8.dp, top = if (above) 10.dp else 12.dp, bottom = 12.dp), Arrangement.spacedBy(2.dp)) {
            if (!above) Row(Modifier.padding(bottom = 4.dp).heightIn(min = 26.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Avatar(m.chat, name, null, 26.dp); Say(name, Type.titleSmall, color = dye, lines = 1) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Say(time, Type.caption, if (above) Modifier.semantics { contentDescription = "$name, $time" } else Modifier, c.text2, 1)
                    Say(preview(m, file?.kind ?: -1), Type.body, color = c.text, lines = 4)
                }
                if (file != null && !file.once && (file.kind == FileKind.IMAGE || file.kind == FileKind.VIDEO)) Picture(file, Modifier.size(56.dp).clip(Shape.s), side = 240)
            }
        }
    }
}

/** What every chat is called here. */
@Composable
internal fun titles(): Map<String, String> {
    val a = LocalActs.current
    val all by remember { a.dao.chatListFlow() }.collectAsStateWithLifecycle(emptyList())
    return remember(all) { all.associate { it.chat.id to it.shown } }
}

// ---- lists

@Composable
fun ListsPage() {
    val a = LocalActs.current
    val nav = LocalNav.current
    val me by a.engine.me.collectAsStateWithLifecycle()
    val all by remember { a.dao.listsFlow(null) }.collectAsStateWithLifecycle(null)
    val names = titles(); val looks = memoryLooks(null)
    var where by remember { mutableStateOf(false) }
    var new by remember { mutableStateOf<String?>(null) }
    Box(Modifier.fillMaxSize()) {
        Hall("Lists", R.drawable.ic_checklist, Ui.c.dyes[2], { nav.back() }) {
            val list = all
            if (list == null) Box(Modifier.padding(top = HEM_ROOM)) { Skeleton() } else if (list.isEmpty()) Empty("No lists yet", "Shopping, packing, plans: everybody in the chat adds to the same list and ticks things off.", Modifier.padding(top = HEM_ROOM), action = "New list", scene = Bare.TICKS) { where = true }
            else LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = HEM_ROOM, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(list, { it.id }) { l ->
                    val items by remember(l.id) { a.dao.itemsFlow(l.id) }.collectAsStateWithLifecycle(emptyList())
                    Dyed(l.chat) {
                        val dye = Ui.dye.solid; val c = Ui.c
                        val share = if (items.isEmpty()) 0f else items.count { it.done } / items.size.toFloat()
                        // Its thread runs along the foot of the card, whole as far as things are done.
                        Column(Modifier.fillMaxWidth().clip(Shape.l).background(c.surface).border(1.dp, c.line, Shape.l).clickable { nav.go(Page.OneList(l.id, l.chat)) }.drawBehind {
                            val y = size.height - 16.dp.toPx(); val from = 20.dp.toPx(); val to = size.width - 20.dp.toPx(); val at = from + (to - from) * share
                            if (items.isEmpty()) return@drawBehind
                            if (share < 1f) drawLine(c.lineStrong, Offset(at, y), Offset(to, y), 1.6.dp.toPx(), StrokeCap.Round, future())
                            if (share > 0f) drawLine(dye, Offset(from, y), Offset(at, y), 3.dp.toPx(), StrokeCap.Round)
                            knot(Offset(at, y), dye, c.surface, 6.dp.toPx(), open = share < 1f, ring = 2.dp.toPx())
                        }.padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = if (items.isEmpty()) 16.dp else 32.dp), Arrangement.spacedBy(6.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { Say(l.title, Type.title, Modifier.weight(1f), lines = 1); if (items.isNotEmpty()) Say("${items.count { it.done }} of ${items.size}", Type.label, color = c.text2) }
                            Say(if (l.chat == me?.id) "Only you" else names[l.chat] ?: "Chat", Type.caption, color = dye)
                            items.filter { !it.done }.take(3).forEach { Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(9.dp).border(1.6.dp, dye, Shape.full)); Say(it.text, Type.bodySmall, color = c.text2, lines = 1) } }
                            LookStrip(looks[l.id].orEmpty(), 56.dp)
                            if (items.isNotEmpty() && items.all { it.done }) Say("Everything is done", Type.bodySmall, color = c.success)
                        }
                    }
                }
            }
        }
        if (all?.isNotEmpty() == true) Fab(R.drawable.ic_add, "New list", Modifier.align(Alignment.BottomEnd).padding(16.dp)) { where = true }
    }
    if (where) PickChats("Who shares the list?", 1, { where = false }) { where = false; new = it.first() }
    new?.let { NewSharedSheet(it) { new = null } }
}

/** So long a line of a list may be. */
private const val LINE = 500

@Composable
fun ListPage(id: String) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val l by remember { a.dao.listFlow(id) }.collectAsStateWithLifecycle(null)
    val all by remember { a.dao.itemsFlow(id) }.collectAsStateWithLifecycle(null)
    val self by a.engine.me.collectAsStateWithLifecycle()
    val me = self?.id.orEmpty()
    val names = titles()
    var text by rememberSaveable { mutableStateOf("") }
    var editing by rememberSaveable { mutableStateOf("") }
    var rename by rememberSaveable { mutableStateOf(false) }
    var gone by remember { mutableStateOf(false) }
    val list = l
    if (list?.kind == app.relay.core.Shared.NOTE) return NotePage(list)
    val bucket = list?.kind == app.relay.core.Shared.BUCKET
    var there by remember { mutableStateOf(false) } // it was here: its chat may be erased while the page is open
    LaunchedEffect(list == null, list?.gone) { if (list != null) there = true; if (list?.gone == true || list == null && there) { a.say("The list was deleted."); nav.back() } }
    fun add() {
        val whole = text.trim(); val t = whole.take(LINE).trim()
        if (t.isEmpty() || list == null) return
        text = whole.drop(LINE)
        if (text.isNotEmpty()) a.say("One line holds $LINE letters. The rest is still in the field.")
        a.run { try { chats.putItem(list, ListItem(newId(), id, t, false, (all.orEmpty().maxOfOrNull { it.position } ?: 0.0) + 1, engine.now(), me)) } catch (x: Exception) { if (text.isEmpty()) text = t; throw x } } // what was typed comes back
    }
    val last = remember { arrayOf(l) }; if (l != null) last[0] = l
    val shown = l ?: last[0] ?: return // it comes a moment later, and the cloth in the colour of its chat with it
    val looks = memoryLooks(shown.chat, id); fun journal(item: String = "") = nav.go(Page.Journal(shown.chat, id, item))
    val items = all; val count = items?.size ?: 0; val ready = items?.count { it.done } ?: 0; val whole = count > 0 && ready == count
    // The last thing is done: the thread is tied off once below it. Something new opens it again.
    val tie = remember { Animatable(1f) }; val still = Ui.still; val rows = rememberLazyListState()
    LaunchedEffect(whole, items == null) { if (items == null) return@LaunchedEffect; if (!whole) tie.snapTo(0f) else if (tie.value < 1f) { launch { if (still) rows.scrollToItem(count) else rows.animateScrollToItem(count) }; if (still) tie.snapTo(1f) else tie.animateTo(1f, tween(350, easing = Film.glide)) } }
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0; val tight = clothFall() == 0.dp
    val note = kindName(shown.kind) + " · " + if (shown.chat == me) "Only you" else "Shared with ${names[shown.chat] ?: "a chat"}"
    Dyed(shown.chat) {
        PlaceStage(shown.title, dyeOf(shown.chat), Figure.Icon(kindIcon(shown.kind)), Modifier.imePadding(), onBack = { nav.back() }, note = note, stand = if (typing) Stand.SLIM else Stand.FULL, woven = true, actions = {
            if (count > 0) Say("$ready of $count", Type.titleSmall, Modifier.padding(start = 4.dp), Ui.c.text, 1)
            if (bucket || looks.isNotEmpty()) IconBtn(R.drawable.ic_book, "Journal") { journal() }
            Menu(listOf(MenuItem("Rename", R.drawable.ic_edit) { rename = true }, MenuItem("Journal", R.drawable.ic_book) { journal() }, MenuItem("Open the chat", R.drawable.ic_chat_bubble) { list?.let { nav.talk(it.chat) } },
                MenuItem("Take out what is done", R.drawable.ic_check_circle) { val done = all.orEmpty().filter { it.done }; if (list != null) if (done.isEmpty()) a.say("Nothing is done yet.") else a.run {
                    done.forEach { chats.putItem(list, it) { now -> now.copy(gone = true) } }
                    a.say("${plural(done.size, "thing")} taken out for everybody", "Undo") { a.run { done.forEach { chats.putItem(list, it) { now -> now.copy(gone = false) } } } }
                } },
                MenuItem("Delete the list", R.drawable.ic_delete, true) { gone = true }))
        }) {
            Column(Modifier.fillMaxSize()) {
                if (items == null) Box(Modifier.weight(1f).padding(top = HEM_ROOM)) { Skeleton() }
                else if (items.isEmpty()) Empty("Nothing on it yet", if (bucket) "Write the first thing to do one day below." else "Write the first thing below.", Modifier.weight(1f).padding(top = HEM_ROOM), scene = Bare.TICKS)
                else LazyColumn(Modifier.weight(1f), rows, PaddingValues(top = if (tight) HEM_ROOM - 8.dp else HEM_ROOM, bottom = 16.dp)) {
                    itemsIndexed(items, { _, x -> x.id }) { i, x ->
                        Bead(x.text, x.done, items.getOrNull(i - 1)?.done, items.getOrNull(i + 1)?.done ?: if (whole) true else null, if (bucket) "Done one day" else "Done", Modifier.animateItem(), if (tight) 48.dp else 60.dp, looks[x.id].orEmpty(), if (bucket || looks[x.id] != null) ({ journal(x.id) }) else null, { a.run { chats.putItem(shown, x) { now -> now.copy(done = !x.done) } } }) { editing = x.id }
                    }
                    if (whole) item("tied") { TiedOff { tie.value } }
                    if (tight) item("who") { Say(note, Type.caption, Modifier.padding(start = 60.dp, end = 16.dp, top = 12.dp), Ui.c.text2) } // on a low phone the cloth has no room for it
                }
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = if (tight) 4.dp else 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Field(text, { text = it }, "", Modifier.weight(1f), "Add something", keyboard = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), actions = KeyboardActions { add() })
                    Box(Modifier.size(52.dp).clip(Shape.full).background(if (text.isBlank()) Ui.c.surface2 else Ui.c.ink).clickable(enabled = text.isNotBlank(), onClickLabel = "Add") { add() }.semantics { contentDescription = "Add" }, Alignment.Center) { Glyph(R.drawable.ic_add, tint = if (text.isBlank()) Ui.c.text3 else Ui.c.onInk) }
                }
            }
        }
    }
    all?.find { it.id == editing }?.let { x ->
        Words2("Change", x.text, LINE, { editing = "" }, extra = { Button("Photos, videos and words", Modifier.fillMaxWidth(), Btn.TONAL, icon = R.drawable.ic_book) { editing = ""; journal(x.id) } }, danger = "Take it out", onDanger = { editing = ""; if (list != null) a.run { chats.putItem(list, x) { now -> now.copy(gone = true) } } }) { t -> editing = ""; if (list != null) a.run { chats.putItem(list, x) { now -> now.copy(text = t) } } }
    }
    if (rename && list != null) Words2("Name of the list", list.title, 120, { rename = false }) { t -> rename = false; a.run { chats.changeList(list.copy(title = t)) } }
    if (gone && list != null) Ask("Delete “${list.title}”?", "It disappears for everybody in the chat." + if (looks.isNotEmpty()) " The photos of its journal stay in the chat." else "", "Delete", onNo = { gone = false }) { gone = false; a.run { chats.changeList(list.copy(gone = true)) } }
}

/**
 * One line of a list is a knot on the list's thread: an open ring while it is still to do, tied when it is done. Between two things that are
 * done the thread is whole, towards what is to come it is dashed. [before] and [after]: whether its neighbours are done, null at the ends.
 */
@Composable
internal fun Bead(text: String, done: Boolean, before: Boolean?, after: Boolean?, word: String, modifier: Modifier = Modifier, high: Dp = 60.dp, /** Of its journal, newest first. */ looks: List<app.relay.core.FileRow> = emptyList(), onBook: (() -> Unit)? = null, onTurn: () -> Unit, onEdit: () -> Unit) {
    val c = Ui.c; val dye = Ui.dye.solid
    val tied by animateFloatAsState(if (done) 1f else 0f, if (Ui.still) snap() else Motion.tie(), label = "tie")
    val tap = haptics()
    Row(
        modifier.fillMaxWidth().toggleable(done, role = Role.Checkbox) { tap.play(Tap.PICK); onTurn() }.semantics { stateDescription = if (done) word else "To do" }.drawBehind {
            val m = Offset(34.dp.toPx(), size.height / 2); val r = 10.dp.toPx()
            fun part(from: Float, to: Float, whole: Boolean) = thread(Offset(m.x, from), Offset(m.x, to), if (whole) dye else c.lineStrong, (if (whole) 3 else 2).dp.toPx(), effect = if (whole) null else future())
            if (before != null) part(0f, m.y - r, before && done)
            if (after != null) part(m.y + r, size.height, done && after)
            knot(m, dye, c.bg, r, open = true, ring = 2.5.dp.toPx())
            if (tied > 0f) {
                drawCircle(dye, r * tied.coerceAtMost(1.12f), m)
                val k = tied.coerceIn(0f, 1f); val s = 4.dp.toPx() * k // a sign as well as a colour
                drawLine(c.bg, m + Offset(-s, 0f), m + Offset(-s * 0.2f, s * 0.8f), 2.dp.toPx(), StrokeCap.Round); drawLine(c.bg, m + Offset(-s * 0.2f, s * 0.8f), m + Offset(s, -s * 0.7f), 2.dp.toPx(), StrokeCap.Round)
            }
        }.heightIn(min = high).padding(start = 60.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = if (high < 60.dp) 4.dp else 10.dp), Arrangement.spacedBy(6.dp)) {
            SayLinked(text, if (done) Type.body.copy(textDecoration = TextDecoration.LineThrough) else Type.body, color = if (done) c.text3 else c.text)
            LookStrip(looks, 48.dp, onBook)
        }
        if (onBook != null) IconBtn(R.drawable.ic_book, "Photos and words of $text", tint = c.text3, onClick = onBook)
        IconBtn(R.drawable.ic_edit, "Change $text", tint = c.text3, onClick = onEdit)
    }
}

/** The end of a list that is done: its thread runs out into one large knot. [share]: how far it is tied. */
@Composable
private fun TiedOff(share: () -> Float) {
    val dye = Ui.dye.solid
    Row(Modifier.fillMaxWidth().drawWithCache {
        val x = 34.dp.toPx(); val w = 4.dp.toPx(); val s = 5.6.dp.toPx(); val mid = 40.dp.toPx()
        val k = Knot.running(x + mid, -3 * s, s, w, x, x + mid + 30.dp.toPx()) // lying, and turned round the point where the thread comes in
        onDrawBehind { rotate(90f, Offset(x, 0f)) { k.upTo(share()).forEach { cord(it, dye, w, shadow = false) } } }
    }.heightIn(min = 80.dp).padding(start = 84.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Say("Everything is done", Type.title, Modifier.graphicsLayer { alpha = ((share() - 0.4f) / 0.6f).coerceIn(0f, 1f) }, Ui.c.text)
    }
}

/** A sheet with one field. */
@Composable
fun Words2(title: String, start: String, most: Int, onClose: () -> Unit, danger: String? = null, onDanger: () -> Unit = {}, note: String? = null, empty: Boolean = false, /** More that belongs to it, under the field. */ extra: @Composable () -> Unit = {}, onDone: (String) -> Unit) = Sheet(onClose) {
    var t by rememberSaveable(title) { mutableStateOf(start) }
    Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
        Say(title, Type.title)
        Field(t, { t = it.take(most) }, title, note = note, single = most <= 120, lines = 4, keyboard = KeyboardOptions(KeyboardCapitalization.Sentences))
        extra()
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            if (danger != null) Button(danger, kind = Btn.TEXT, onClick = onDanger) else Box(Modifier.width(1.dp))
            Button("Save", Modifier.weight(1f).padding(start = 12.dp), enabled = empty || t.isNotBlank()) { onDone(t.trim()) }
        }
    }
}

// ---- reminders

@Composable
fun RemindersPage() {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val all by remember { a.dao.remindersFlow() }.collectAsStateWithLifecycle(null)
    val hidden by remember { a.dao.hiddenRemindersFlow() }.collectAsStateWithLifecycle(emptyList())
    val host = LocalHost.current
    var see by remember { mutableStateOf(false) } // those of hidden chats, after confirming; closed again when the app goes
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { if (host != null) see = false }
    val names = titles()
    var new by rememberSaveable { mutableStateOf(false) }
    var words by rememberSaveable { mutableStateOf(0L) } // one of one's own whose words are being changed
    var other by rememberSaveable { mutableStateOf(0L) } // one that is given another time
    var asked by rememberSaveable { mutableStateOf<String?>(null) } // the words of a new one, while its time is chosen
    fun save(r: Reminder) = a.run { if (r.at <= System.currentTimeMillis()) return@run say("Choose a time that is still to come."); engine.tx { put(r) }; app.relay.work.Timers.plan(c, engine) }
    Box(Modifier.fillMaxSize()) {
        Hall("Reminders", R.drawable.ic_alarm, Ui.c.dyes[6], { nav.back() }) {
            val list = all
            if (list == null) Box(Modifier.padding(top = HEM_ROOM)) { Skeleton() } else if (list.isEmpty() && hidden.isEmpty()) Empty("Nothing to remember", "Set one here, or press a message for long and choose “Remind me”.", Modifier.padding(top = HEM_ROOM), action = "New reminder", scene = Bare.BELL) { new = true }
            else {
                val ink = Ui.c.ink; val soft = Ui.c.lineStrong
                val some = list + if (see) hidden else emptyList(); val now = rememberNow(30_000)
                // The thread is whole up to what comes next, as if the time had been sewn to there; from there it is dashed, for what is to come.
                val next = some.filter { it.missed == app.relay.core.Missed.NO && it.at > now }.minByOrNull { it.at }?.id
                val order = some.groupBy { if (it.missed != app.relay.core.Missed.NO) "Earlier" else day(it.at) }
                val before = remember(order, next) { var n = 0; var found = -1; order.forEach { (_, x) -> n++; x.forEach { if (it.id == next) found = n; n++ } }; found }
                val rows = rememberLazyListState()
                LazyColumn(Modifier.weight(1f).drawBehind {
                    val x = 22.dp.toPx(); val info = rows.layoutInfo; val seen = info.visibleItemsInfo
                    val y = when {
                        before < 0 || seen.isEmpty() || seen.first().index > before -> 0f
                        seen.last().index < before -> size.height
                        else -> (seen.first { it.index == before }.offset - info.viewportStartOffset + DUE.roundToPx()).toFloat().coerceIn(0f, size.height)
                    }
                    if (y < size.height) thread(Offset(x, y), Offset(x, size.height), soft, 2.2.dp.toPx(), effect = future())
                    if (y > 0f) thread(Offset(x, 0f), Offset(x, y), ink, 3.dp.toPx())
                }, rows, PaddingValues(top = HEM_ROOM - 8.dp, bottom = 96.dp)) {
                    order.forEach { (d, some) ->
                        item("day/$d") { Text(d.uppercase(), Modifier.padding(start = 44.dp, top = 16.dp, bottom = 4.dp).semantics { heading() }, color = if (d == "Earlier") Ui.c.danger else Ui.c.text2, style = Type.labelSmall.copy(letterSpacing = 0.5.sp)) }
                        items(some, { it.id }) { r ->
                            Due(r, if (r.id == next) untilWords(r.at - now) else null, if (r.missed != app.relay.core.Missed.NO) "Missed · ${dayAndTime(c, r.at)}" else clock(c, r.at), r.chat?.let { names[it] }, Modifier.animateItem(),
                                { other = r.id },
                                { a.run { engine.tx { dropReminder(r.id) }; app.relay.work.Timers.plan(c, engine) } }) { r.chat?.let { nav.go(Page.Talk(it, r.message)) } ?: run { words = r.id } }
                        }
                    }
                    if (hidden.isNotEmpty() && !see) item("hidden") {
                        Item(modifier = Modifier.padding(start = 28.dp, top = 8.dp), title = "Reminders in hidden chats", note = if (hidden.size == 1) "1 reminder. Confirm that it is you to see it." else "${hidden.size} reminders. Confirm that it is you to see them.", icon = R.drawable.ic_visibility_off) {
                            if (host == null) see = true else if (host.canLock()) host.confirm("Show hidden reminders") { see = true } else nav.go(Page.Archive(true))
                        }
                    }
                }
            }
        }
        if (all?.isNotEmpty() == true) Fab(R.drawable.ic_add, "New reminder", Modifier.align(Alignment.BottomEnd).padding(16.dp)) { new = true }
    }
    all?.find { it.id == words }?.let { r -> Words2("Remind me of", r.text, 200, { words = 0 }) { t -> words = 0; a.run { engine.tx { put(r.copy(text = t)) }; app.relay.work.Timers.plan(c, engine) } } }
    // The words stay until a time is chosen: whoever closes the calendar is back at them.
    if (new) Words2("Remind me of", "", 200, { new = false }) { t -> asked = t }
    asked?.let { t -> WhenSheet("When?", remember { Cal.now() + 3_600_000 }, { asked = null }, "Remind me") { new = false; save(Reminder(text = t, at = it)) } }
    (all.orEmpty() + if (see) hidden else emptyList()).find { it.id == other }?.let { r -> androidx.compose.runtime.key(r.id) { WhenSheet("Another time", r.at, { other = 0 }, "Remind me") { save(r.copy(at = it, missed = app.relay.core.Missed.NO)) } } }
}

/** "In 25 minutes", "In 2 hours", "In 3 days". */
internal fun untilWords(ms: Long): String {
    val m = (ms + 30_000) / 60_000
    return if (m < 1) "In a moment" else "In " + if (m < 60) plural(m.toInt(), "minute") else if (m < 1_440) plural(((m + 30) / 60).toInt(), "hour") else plural(((m + 720) / 1_440).toInt(), "day")
}

/** So far below the top of a reminder is its knot. */
private val DUE = 36.dp

/** One reminder, tied to the thread at its time. A touch leads to its message, or to its words. [soon]: only of the one that comes next: how long it is until then. */
@Composable
private fun Due(r: Reminder, soon: String?, time: String, chat: String?, modifier: Modifier, onTime: () -> Unit, onDone: () -> Unit, onOpen: () -> Unit) {
    val c = Ui.c
    val missed = r.missed != app.relay.core.Missed.NO
    val dye = if (missed) c.danger else r.chat?.let { dyeOf(it).solid } ?: c.ink
    Column(
        modifier.fillMaxWidth().drawBehind {
            val at = Offset(22.dp.toPx(), DUE.toPx())
            drawLine(dye, at, Offset(45.dp.toPx(), at.y), (if (soon != null) 3 else 2).dp.toPx(), StrokeCap.Round, if (soon != null) null else PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 5.dp.toPx())))
            if (soon != null) knot(at, dye, c.bg, 8.dp.toPx()) else knot(at, dye, c.bg, 6.dp.toPx(), open = true, ring = 2.2.dp.toPx())
        }.padding(start = 44.dp, end = 14.dp, top = 6.dp, bottom = 6.dp).clip(Shape.l).background(c.surface).border(if (soon != null) 2.dp else 1.2.dp, if (soon != null) dye else c.line, Shape.l).clickable(onClick = onOpen).padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 8.dp),
        Arrangement.spacedBy(4.dp),
    ) {
        if (soon != null) Say(soon, Type.title, color = dye)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Say(time, Type.titleSmall, Modifier.weight(1f), if (missed) c.danger else c.text, 1)
            if (chat != null) Say(chat, Type.caption, Modifier.widthIn(max = 150.dp), dye, 1)
        }
        SayLinked(r.text, Type.body, color = c.text, lines = 4)
        FlowRow(Modifier.padding(top = 4.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { Button("Done", kind = Btn.TONAL, small = true, icon = R.drawable.ic_check, onClick = onDone); Button("Another time", kind = Btn.TONAL, small = true, onClick = onTime) }
    }
}

// ---- choosing chats: sharing from other apps, forwarding, new lists

private fun open(x: ChatItem) = !x.chat.left && !x.chat.locked && (x.chat.kind != ChatKind.DIRECT || x.contact?.bond == Bond.FRIEND)

@Composable
private fun ChatTicks(picked: Set<String>, most: Int, modifier: Modifier = Modifier, ground: Color = Ui.c.bg, sticker: Int = 0, onSticker: () -> Unit = {}, onChange: (Set<String>) -> Unit) {
    val a = LocalActs.current
    val me by a.engine.me.collectAsStateWithLifecycle()
    val chats by remember { a.dao.chatListFlow() }.collectAsStateWithLifecycle(null)
    val friends by remember { a.dao.friendsFlow() }.collectAsStateWithLifecycle(emptyList())
    var text by rememberSaveable { mutableStateOf("") }
    val list = chats; val state = rememberLazyListState(); val high = LocalWindowInfo.current.containerSize.height >= with(LocalDensity.current) { 640.dp.toPx() }
    LaunchedEffect(sticker) { if (sticker > 0 && high && state.firstVisibleItemIndex <= 1) state.scrollToItem(0) } // it comes a moment after the chats, and would lie above what is seen
    Column(modifier.fillMaxWidth()) {
        Field(text, { text = it }, "", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), "Search", start = { Glyph(R.drawable.ic_search, size = 20.dp, tint = Ui.c.text3) })
        fun fits(s: String) = text.isBlank() || s.contains(text.trim(), true)
        fun turn(id: String) { if (id !in picked && most > 1 && picked.size >= most) return a.say("Up to $most chats at once."); onChange(if (id in picked) picked - id else if (most == 1) setOf(id) else picked + id) }
        @Composable fun row(id: String, name: String, picture: String?, group: Boolean) = Row(Modifier.fillMaxWidth().clickable(role = Role.Checkbox) { turn(id) }.padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Avatar(id, name, picture, 44.dp, group = group)
            Say(name, Type.titleSmall, Modifier.weight(1f), lines = 1)
            if (id in picked) Glyph(R.drawable.ic_check_circle, tint = Ui.c.ink, label = "Chosen")
        }
        if (list == null) Skeleton(4) else LazyColumn(Modifier.weight(1f, false).fades(state, ground), state) {
            val self = me?.id.orEmpty()
            // Pictures may also be kept as stickers. On a low page this stands below the chats, which are what most people come for.
            fun keep() { if (sticker > 0 && text.isBlank()) item("sticker") { Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onSticker).padding(horizontal = 16.dp, vertical = 8.dp).heightIn(min = 44.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Box(Modifier.size(44.dp).clip(Shape.full).background(Ui.c.surface2), Alignment.Center) { Glyph(R.drawable.ic_sticker, tint = Ui.c.text) }; Say("Keep as ${if (sticker == 1) "a sticker" else "stickers"}", Type.titleSmall) } } }
            if (high) keep()
            if (fits(NOTES)) item(self) { row(self, NOTES, me?.picture, false) }
            val recent = list.filter { open(it) && it.chat.id != self && fits(it.shown) }
            items(recent, { it.chat.id }) { x -> row(x.chat.id, x.shown, if (x.chat.kind == ChatKind.GROUP) x.chat.avatar else x.contact?.avatar, x.chat.kind == ChatKind.GROUP) }
            val others = friends.filter { f -> list.none { it.chat.id == f.id } && fits(f.shown) }
            items(others, { it.id }) { f -> row(f.id, f.shown, f.avatar, false) }
            if (!high) keep()
            if (!fits(NOTES) && recent.isEmpty() && others.isEmpty()) item("nobody") { Say("No chat has this name.", Type.body, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), color = Ui.c.text2) }
        }
    }
}

@Composable
fun PickChats(title: String, most: Int, onClose: () -> Unit, onDone: (List<String>) -> Unit) = Sheet(onClose, own = true) {
    var picked by remember { mutableStateOf(emptySet<String>()) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) { Say(title, Type.title, Modifier.weight(1f)); if (most > 1) Button("Done", small = true, enabled = picked.isNotEmpty()) { onDone(picked.toList()) } }
    ChatTicks(picked, most, Modifier.weight(1f, false), Ui.c.surface) { if (most == 1 && it.isNotEmpty()) onDone(it.toList()) else picked = it }
}

/** Takes what another app shared and asks which chats get it. */
@Composable
fun SharePage(id: Int) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val x = remember { Outside[id] }
    val kept = rememberKept("share/$id", kotlinx.serialization.builtins.SetSerializer(kotlinx.serialization.serializer<String>())) { emptySet() } // the chats chosen wait through the lock
    var picked by kept::value
    // Picked in Android's share sheet: chosen already, unless it is hidden or closed by now.
    var taken by rememberSaveable(id) { mutableStateOf(false) } // once: whoever chose another chat meanwhile keeps it, also after the lock
    LaunchedEffect(x?.chat) { if (!taken) x?.chat?.let { id -> val ok = a.engine.tx { chat(id) }?.let { !it.locked && !it.left } == true; taken = true; if (ok) picked = setOf(id) } }
    var words by rememberSaveable { mutableStateOf(x?.text.orEmpty().take(app.relay.core.Chats.MAX_TEXT)) }
    LaunchedEffect(x) { if ((x?.text?.length ?: 0) > app.relay.core.Chats.MAX_TEXT) a.say("The shared text is longer than a message can be. The end was left out.") }
    var one by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(x) { if (x == null) { a.say("The app was closed meanwhile. Share it again from the other app."); nav.back() } } // the other app's files are out of reach now
    if (x == null) return
    // Stickers from another app: a file of them goes where they are looked at first; pictures may be kept as stickers instead of being sent.
    val kinds by androidx.compose.runtime.produceState<List<Attach.Picked>>(emptyList(), x) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { x.files.mapNotNull { u -> runCatching { Attach.look(c, u) }.getOrNull() } } }
    LaunchedEffect(kinds) { if (kinds.any { BringIn.isPack(it.name) }) nav.replace(Page.Bring(id)) }
    if (one) return SendPage(picked.first(), x.files, false, words, null, { one = false }) { nav.talkFrom(Page.Share(id), picked.first()) }
    val dye = Ui.c.dyes[0]
    PlaceStage("Send to", dye, Figure.Icon(R.drawable.ic_share), Modifier.imePadding(), onBack = { nav.back() }, tight = true, woven = true) {
        Handed(goesOut(x.files, words), whoGets(picked), dye, foot = { side -> Footed(side, {
            val label = if (x.files.isEmpty()) "Message" else "Add words"
            Field(words, { if (it.length > app.relay.core.Chats.MAX_TEXT) a.say("This is as long as a message can be."); words = it.take(app.relay.core.Chats.MAX_TEXT) }, if (side) "" else label, hint = if (side) label else "", single = false, lines = if (side) 1 else 4)
        }) {
            Button(if (picked.size > 1) "Send to ${picked.size} chats" else "Send", Modifier.fillMaxWidth(), enabled = picked.isNotEmpty() && (x.files.isNotEmpty() || words.isNotBlank()), busy = busy, tight = side) {
                if (busy) return@Button // a second touch before the button has changed
                if (x.files.isNotEmpty() && picked.size == 1 && x.walk == null) one = true // with a last look, as from inside the app
                else {
                    busy = true; val here = Page.Share(id); val text = words.trim(); val to = picked
                    fun front() = nav.stack.lastOrNull() == here // something else may have been shared meanwhile: its page stays
                    fun again(why: String, chats: Set<String>) = a.say(why, "Open it again", rests = 60_000) { nav.go(Page.Share(Outside.keep(text, x.files, chats.singleOrNull(), x.walk))) }
                    a.run {
                        try {
                            val files = x.files.map { Attach.file(c, engine, Attach.look(c, it)) }
                            // One chat that takes nothing any more must not stop the others, and those that have it are not asked again.
                            val sent = ArrayList<String>(); var why: Exception? = null
                            for (chat in to) try { chats.send(chat, text, if (sent.isEmpty()) files else files.map { engine.media.copy(it) }, walk = x.walk); sent += chat }
                                catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (x: Exception) { why = x }
                            val left = to - sent.toSet()
                            why?.let { if (sent.isEmpty()) { if (front()) throw it; return@run again("What you shared was not sent. ${explain(it)}", to) } }
                            when {
                                left.isNotEmpty() -> { picked = left; val told = "Sent to ${plural(sent.size, "chat")}. ${plural(left.size, "chat")} did not take it: ${why?.let { explain(it) }.orEmpty()}"; if (front()) say(told) else again(told, left) }
                                sent.size == 1 -> if (!nav.talkFrom(here, sent.first())) say("Sent")
                                else -> { nav.done(here); say("Sent to ${sent.size} chats") }
                            }
                        } finally { busy = false }
                    }
                }
            }
        } }) { m ->
            val all = kinds.isNotEmpty() && kinds.size == x.files.size && kinds.all { it.kind == FileKind.IMAGE }
            ChatTicks(picked, 10, m, sticker = if (all) kinds.size else 0, onSticker = { if (!busy) nav.replace(Page.Bring(id)) }) { picked = it }
        }
    }
}

@Composable
fun ForwardPage(guids: List<String>) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val all by produceState<List<Message>?>(null) { value = a.engine.tx { guids.mapNotNull { message(it) }.filter { !it.deleted }.sortedBy { it.at } } }
    val kept = rememberKept("forward/" + guids.joinToString(","), kotlinx.serialization.builtins.SetSerializer(kotlinx.serialization.serializer<String>())) { emptySet() }
    var picked by kept::value
    val own = rememberKept("forward-words/" + guids.joinToString(","), kotlinx.serialization.serializer<String>()) { "" }
    var getting by remember { mutableIntStateOf(-1) } // files still on their way; -1: not sending
    val list = all
    LaunchedEffect(list) { if (list?.isEmpty() == true) nav.back() }
    val dye = Ui.c.dyes[0]
    PlaceStage("Forward to", dye, Figure.Icon(R.drawable.ic_forward), Modifier.imePadding(), onBack = { nav.back() }, tight = true, woven = true) {
        Handed(goesOn(list), whoGets(picked), dye, foot = { side -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (getting > 0) Say("Getting ${plural(getting, "file")} from the chat first…", Type.caption, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Ui.c.text2)
            Footed(side, { Field(own.value, { if (it.length > app.relay.core.Chats.MAX_TEXT) a.say("This is as long as a message can be."); own.value = it.take(app.relay.core.Chats.MAX_TEXT) }, "", hint = "Add a line of your own", single = false, lines = if (side) 1 else 3) }) { Button(if (picked.size > 1) "Forward to ${picked.size} chats" else "Forward", Modifier.fillMaxWidth(), enabled = picked.isNotEmpty() && list != null, busy = getting >= 0, tight = side) {
                if (getting >= 0) return@Button
                val to = picked.toList(); val here = Page.Forward(guids)
                getting = 0
                a.run {
                    try {
                        val r = chats.forward(list!!, to, own.value) { getting = it }
                        val missing = forwardWords(r)
                        val refused = if (r.refused == 0) null else if (r.refused == to.size) "You are no longer in ${if (to.size == 1) "this chat" else "these chats"} or connected, so nothing went." else "${plural(r.refused, "chat")} could not take it: you are no longer in it or connected."
                        if (r.sent == 0) return@run say(refused ?: missing ?: "Nothing could be forwarded.")
                        if (to.size == 1) nav.talkFrom(here, to.first()) else nav.done(here)
                        say(refused ?: missing ?: if (to.size == 1) "Forwarded" else "Forwarded to ${to.size} chats")
                    } finally { getting = -1 }
                }
            } }
        } }) { m -> ChatTicks(picked, 10, m) { picked = it } }
    }
}

/** What forwarding left out, in plain words; null when everything went. */
fun forwardWords(r: app.relay.core.Chats.Forwarded): String? {
    val n = r.lost.values.sum()
    if (n == 0 && r.messages == 0) return null
    if (n == 0) return if (r.messages == 1) "1 message had nothing left to forward." else "${r.messages} messages had nothing left to forward."
    val what = r.lost.entries.joinToString(" and ") { (k, v) -> plural(v, when (k) { FileKind.IMAGE -> "photo"; FileKind.VIDEO -> "video"; FileKind.VOICE -> "voice message"; FileKind.AUDIO -> "sound"; FileKind.STICKER -> "sticker"; else -> "file" }) }
    return "$what could not be had and ${if (n == 1) "was" else "were"} not forwarded."
}

/** Pins a message for everybody, for a while or until somebody takes it off. */
@Composable
fun PinSheet(m: Message, onClose: () -> Unit) = Sheet(onClose) {
    val a = LocalActs.current
    fun pin(span: Long) { onClose(); a.run { chats.pin(m, true, if (span == 0L) 0 else engine.now() + span) } }
    Say("Pin for everybody", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
    Item("For a day") { pin(app.relay.core.Engine.DAY) }
    Item("For a week") { pin(7 * app.relay.core.Engine.DAY) }
    Item("For a month") { pin(30 * app.relay.core.Engine.DAY) }
    Item("Until it is taken off") { pin(0) }
}
