package app.relay.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.PagingConfig
import app.relay.R
import app.relay.calls.rememberCaller
import app.relay.core.Bond
import app.relay.core.ChatItem
import app.relay.core.ChatKind
import app.relay.core.Contact
import app.relay.core.Engine
import app.relay.core.Everyone
import app.relay.core.FileItem
import app.relay.core.FileKind
import app.relay.core.FileState
import app.relay.core.MessageItem
import app.relay.core.MessageKind
import app.relay.core.Person2
import kotlinx.coroutines.flow.map

val TIMERS = listOf(0 to "Off", 3_600 to "1 hour", 86_400 to "1 day", 604_800 to "1 week", 2_592_000 to "30 days")

/** Everything about one person or group. Also works for people without a chat, such as group members. */
@Composable
fun ChatInfo(chat: String) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val item by remember(chat) { a.dao.chatFlow(chat) }.collectAsStateWithLifecycle(null)
    val person by remember(chat) { a.dao.contactFlow(chat) }.collectAsStateWithLifecycle(null)
    val x = item; val p = person; val c = LocalContext.current
    val live by a.engine.live.collectAsStateWithLifecycle()
    val s by a.engine.settings.collectAsStateWithLifecycle()
    val people by remember(chat) { a.dao.peopleFlow(chat) }.collectAsStateWithLifecycle(emptyList())
    val group = x?.chat?.kind == ChatKind.GROUP; val self = x?.chat?.kind == ChatKind.SELF
    val name = if (group) x!!.chat.title else if (self) NOTES else p?.shown.orEmpty()
    val under = if (group && x!!.chat.left) OUT else if (group) plural(people.size, "member") + (if (x!!.chat.until > 0) " \u00b7 ends ${dayAndTimeIn(c, x.chat.until)}" else "") else if (self) "Only on your devices"
        else if (p != null) listOf("@${p.handle}".takeIf { p.handle.isNotEmpty() }.orEmpty(), if (p.bond == Bond.FRIEND && s.presence) seen(c, p, live[p.id]?.online == true) else "").filter { it.isNotEmpty() }.joinToString(" \u00b7 ") else ""
    // Their cloth: their colour, and the mark they drew for themselves woven in.
    val cloth = rememberCloth()
    PlaceStage(name, dyeOf(chat), Figure.Mark(chat), cloth = cloth, onBack = { nav.back() }, note = under, woven = true, face = {
        if (self) Dyed(chat) { ClothTile(84.dp) }
        else if (group) Avatar(chat, name, x!!.chat.avatar, 84.dp, Modifier.shared(Travel.face(chat), Shape.full), group = true)
        else StatusRing(chat, 84.dp, person = false) { Avatar(chat, name, p?.avatar, 84.dp, Modifier.shared(Travel.face(chat), Shape.full)) }
    }, actions = {
            if (x?.chat?.kind == ChatKind.GROUP && !x.chat.left) { val me = a.engine.me.collectAsStateWithLifecycle().value?.id; val admin by produceState(false, x) { value = me != null && a.engine.tx { member(chat, me)?.admin == true } }; if (admin) IconBtn(R.drawable.ic_edit, "Edit the group") { nav.go(Page.EditGroup(chat)) } }
    }) {
        Threaded(cloth, dyeOf(chat).solid) { // the thread of the chat with them goes on here
            when {
                group -> GroupInfo(x!!)
                self -> { Shared(chat); Danger { ClearItem(x) } }
                p != null -> PersonInfo(p, x)
            }
        }
    }
}

private class Reach(val icon: Int, val name: String, val go: () -> Unit)

/** The ways to a person or a group, all in one row, each on a thread from the hem: with large letters the names get smaller together, so that none is cut and none falls into a row of its own. */
@Composable
private fun Ways(all: List<Reach>) = BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), Alignment.Center) {
    val here = LocalDensity.current; val measure = rememberTextMeasurer(); val plain = Type.caption; val names = all.map { it.name }; val most = maxWidth / all.size
    val long = remember(names, here, plain) { names.maxOf { measure.measure(it, plain, maxLines = 1, softWrap = false).size.width } }
    val size = with(here) { (plain.fontSize.toPx() * minOf(1f, (most - 8.dp).toPx() / long)).toSp() }
    val wide = with(here) { minOf(most, maxOf(long.toDp() + 28.dp, 76.dp)) }
    Row {
        all.forEachIndexed { i, w ->
            val touch = remember(w.name) { MutableInteractionSource() }; val down by touch.collectIsPressedAsState()
            Column(Modifier.width(wide).dangles(HEM_ROOM + 10.dp, i, down).clip(Shape.m).clickable(touch, LocalIndication.current, onClick = w.go).padding(vertical = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                Box(Modifier.size(48.dp).clip(Shape.full).background(Ui.c.surface2), Alignment.Center) { Glyph(w.icon, tint = Ui.c.text) }
                Say(w.name, plain.copy(fontSize = size), Modifier.testTag("way"), Ui.c.text2, 1)
            }
        }
    }
}

@Composable
private fun PersonInfo(p: Contact, x: ChatItem?) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val live by a.engine.live.collectAsStateWithLifecycle()
    val s by a.engine.settings.collectAsStateWithLifecycle()
    val call = rememberCaller()
    val friend = p.bond == Bond.FRIEND
    var edit by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var block by remember { mutableStateOf(false) }
    var drop by remember { mutableStateOf(false) }
    var play by remember { mutableStateOf(false) }
    if (play) app.relay.games.PlayWith(p.id, p.shown) { play = false }
    if (friend) Ways(listOfNotNull(
        Reach(R.drawable.ic_chat_bubble, "Message") { a.run { chats.change(p.id) { it }; nav.talk(p.id) } }, Reach(R.drawable.ic_call, "Call") { call(p.id, false) },
        Reach(R.drawable.ic_videocam, "Video") { call(p.id, true) }, if (x != null) Reach(R.drawable.ic_casino, "Play") { play = true } else null,
    )) else FlowRow(Modifier.fillMaxWidth().padding(vertical = 10.dp), Arrangement.Center) {
        when (p.bond) {
            Bond.ASKING -> { Button("Decline", Modifier.weight(1f).padding(start = 16.dp, end = 10.dp), Btn.TONAL) { a.run { chats.answer(p.id, false) } }; Button("Accept", Modifier.weight(1f).padding(end = 16.dp)) { a.run { chats.answer(p.id, true) } } }
            Bond.ASKED -> Say("Waiting for an answer", color = Ui.c.text2)
            Bond.BLOCKED -> Button("Unblock", kind = Btn.TONAL) { a.run { chats.block(p.id, false) } }
            Bond.ME -> Unit
            else -> Button("Ask to connect", icon = R.drawable.ic_person_add) { a.run { chats.ask(p.id, p.name, p.handle) } }
        }
    }
    if (p.about.isNotBlank()) Say(p.about, Type.body, Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 2.dp, bottom = 12.dp), align = TextAlign.Center)
    Card { Item("Safety code", if (p.changedAt > 0) "It has changed. Check it before you write." else if (p.verified) "Checked by you" else "Compare it once to be sure nobody is in between", R.drawable.ic_shield_person, end = { if (p.verified && p.changedAt == 0L) Glyph(R.drawable.ic_check_circle, tint = Ui.c.success, label = "Checked") else Glyph(R.drawable.ic_chevron_right, tint = Ui.c.text3) }) { nav.go(Page.Safety(p.id)) } }
    if (friend) app.relay.games.HeadToHeadItem(p.id, p.shown)
    if (x != null) { Shared(p.id); ChatSettings(x, true) }
    if (friend || p.bond == Bond.ASKED) {
        Section("About this contact")
        Card {
            Item("Your name for them", p.alias ?: "Not set. They never see it.", R.drawable.ic_edit) { edit = true }
            Line()
            Item("Label and note", listOf(p.labels, p.note).filter { it.isNotBlank() }.joinToString(" · ").ifEmpty { "Only for you" }, R.drawable.ic_label) { edit = true }
            Line()
            Toggle("Favourite", "Shown first in your contacts", p.favourite, icon = R.drawable.ic_favorite) { on -> a.run { chats.changeContact(p.id) { it.copy(favourite = on) } } }
            Line()
            Toggle("Hide their status", null, p.hideStory, icon = R.drawable.ic_visibility_off) { on -> a.run { chats.changeContact(p.id) { it.copy(hideStory = on) } } }
        }
    }
    val groups by remember(p.id) { a.dao.groupsWith(p.id) }.collectAsStateWithLifecycle(emptyList())
    if (groups.isNotEmpty() || friend) {
        Section("Groups you share")
        Card {
            groups.forEach { g -> Item(g.title, end = { Avatar(g.id, g.title, g.avatar, 32.dp, group = true) }) { nav.talk(g.id) }; Line() }
            if (friend) Item("New group with ${p.shown}", icon = R.drawable.ic_group_add) { nav.go(Page.NewGroup(p.id)) }
        }
    }
    Danger {
        if (x != null) { ClearItem(x); Line() }
        if (p.bond != Bond.BLOCKED && p.bond != Bond.ME) { Item("Block ${p.shown}", "They cannot write, call or see your status. They are not told.", R.drawable.ic_block, danger = true) { block = true } }
        if (friend || p.bond == Bond.ASKED) { Line(); Item("Remove contact", "You can connect again with an invitation", R.drawable.ic_person, danger = true) { drop = true } }
    }
    if (edit) EditContact(p) { edit = false }
    if (block) Ask("Block ${p.shown}?", "Messages and calls from them no longer reach you. You stay in shared groups.", "Block", onNo = { block = false }) { block = false; a.run { chats.block(p.id, true) } }
    if (drop) Ask("Remove ${p.shown}?", "You can no longer write to each other. The chat stays until you delete it.", "Remove", onNo = { drop = false }) { drop = false; a.run { chats.remove(p.id) } }
}

@Composable
private fun EditContact(p: Contact, onClose: () -> Unit) = Sheet(onClose) {
    val a = LocalActs.current
    var alias by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(p.alias.orEmpty()) }
    var label by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(p.labels) }
    var note by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(p.note) }
    Column(Modifier.padding(horizontal = 20.dp).imePadding(), Arrangement.spacedBy(14.dp)) {
        Say("About this contact", Type.title)
        Field(alias, { alias = it.take(60) }, "Your name for them", hint = p.name.ifEmpty { p.handle }, keyboard = KeyboardOptions(KeyboardCapitalization.Words))
        Column { Say("Label", Type.label, Modifier.padding(bottom = 6.dp), Ui.c.text2); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("Family", "Friends", "Work").forEach { l -> Chip(l, label == l) { label = if (label == l) "" else l } } } }
        Field(note, { note = it.take(500) }, "Note", hint = "Only you see this", single = false, lines = 4, keyboard = KeyboardOptions(KeyboardCapitalization.Sentences))
        Button("Save") { onClose(); a.run { chats.changeContact(p.id) { it.copy(alias = alias.trim().ifEmpty { null }, labels = label, note = note.trim()) } } }
    }
}

@Composable
private fun GroupInfo(x: ChatItem) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val id = x.chat.id
    val me by a.engine.me.collectAsStateWithLifecycle()
    val people by remember(id) { a.dao.peopleFlow(id) }.collectAsStateWithLifecycle(emptyList())
    val admin = people.any { it.contact.id == me?.id && it.admin }
    val call = rememberCaller()
    val hub = rememberHub() // back from a member's page shows their sheet again
    var whoId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val who = if (hub.shown) people.find { it.contact.id == whoId } else null
    var add by remember { mutableStateOf(false) }
    var joinLink by remember { mutableStateOf(false) }
    var leave by remember { mutableStateOf(false) }
    if (!x.chat.left) Ways(listOfNotNull(
        Reach(R.drawable.ic_chat_bubble, "Message") { nav.talk(id) }, Reach(R.drawable.ic_call, "Call") { call(id, false) }, Reach(R.drawable.ic_videocam, "Video") { call(id, true) },
        if (admin) Reach(R.drawable.ic_person_add, "Add") { add = true } else null, if (admin) Reach(R.drawable.ic_link, "Link") { joinLink = true } else null,
    ))
    if (x.chat.about.isNotBlank()) Say(x.chat.about, Type.body, Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 2.dp, bottom = 12.dp), align = TextAlign.Center)
    if (joinLink) GroupLinkSheet(id) { joinLink = false }
    Shared(id)
    ChatSettings(x, !x.chat.left && admin)
    if (admin && !x.chat.left) Card(Modifier.padding(top = 12.dp)) {
        Toggle("Only admins name everybody", "Who writes @everybody reaches all members, also those who are muted.", Everyone.naming(x.chat.everyone) == Everyone.ADMINS, icon = R.drawable.ic_groups) { on -> a.run { chats.setEveryone(id, if (on) Everyone.ADMINS else Everyone.ALL) } }
        Line()
        Toggle("Only admins write", "The others read, react and vote. Every phone in the group keeps to it.", Everyone.quiet(x.chat.everyone), icon = R.drawable.ic_edit) { on -> a.run { chats.setQuiet(id, on) } }
    }
    Section(if (x.chat.left) "Members when you were last in it" else plural(people.size, "member"))
    Card {
        (if (people.size > FOLD) people.take(FEW) else people).forEachIndexed { i, p ->
            if (i > 0) Line()
            MemberRow(p, me?.id, x.chat.creator) { whoId = p.contact.id; hub.show() }
        }
        if (people.size > FOLD) { Line(); Item("All ${people.size} members", icon = R.drawable.ic_groups, end = { Glyph(R.drawable.ic_chevron_right, tint = Ui.c.text3) }) { nav.go(Page.Members(id)) } }
    }
    Danger {
        ClearItem(x)
        if (!x.chat.left) { Line(); Item("Leave the group", if (admin && people.count { it.admin } == 1 && people.size > 1) "Somebody else becomes the admin" else null, R.drawable.ic_logout, danger = true) { leave = true } }
    }
    who?.let { MemberSheet(id, x.chat.creator, it, admin, hub) }
    if (add) PickPeople("Add people", people.map { it.contact.id }.toSet(), Engine.MAX_GROUP - people.size, { add = false }) { all -> add = false; a.run { chats.addPeople(id, all) } }
    if (leave) LeaveAsk(x.chat.title, people.any { !it.admin && it.contact.id != me?.id }, { leave = false }) { quiet -> leave = false; a.run { chats.leave(id, quiet) } }
}

@Composable
private fun Danger(content: @Composable () -> Unit) { Spacer(Modifier.height(20.dp)); Card { content() }; Spacer(Modifier.height(24.dp)) }

@Composable
private fun ClearItem(x: ChatItem) {
    val a = LocalActs.current
    val nav = LocalNav.current
    var ask by remember { mutableStateOf(false) }
    val later by remember(x.chat.id) { a.dao.laterFlow(x.chat.id) }.collectAsStateWithLifecycle(emptyList())
    val also = when (later.size) { 0 -> ""; 1 -> " The message waiting to be sent goes too."; else -> " The ${later.size} messages waiting to be sent go too." }
    Item("Delete messages", "On all your devices. The others keep theirs.", R.drawable.ic_delete, danger = true) { ask = true }
    if (ask) Sheet({ ask = false }) {
        Say("Delete the messages with ${x.title.ifEmpty { "yourself" }}?", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        Item("Empty the chat", "It stays in your list.$also", R.drawable.ic_restart_alt, danger = true) { ask = false; a.run { chats.clear(x.chat.id, false) } }
        if (x.chat.kind != ChatKind.GROUP || x.chat.left) Item("Delete the chat", "Messages and files go, the contact stays.$also", R.drawable.ic_delete, danger = true) { ask = false; nav.home(); a.run { chats.clear(x.chat.id, true) } }
        Item("Cancel", icon = R.drawable.ic_close) { ask = false }
    }
}

/** A few recent pictures and the way to everything else that was shared. */
@Composable
private fun Shared(chat: String) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val looks by remember(chat) { a.dao.looksFlow(chat) }.collectAsStateWithLifecycle(emptyList())
    val lists by remember(chat) { a.dao.listsFlow(chat) }.collectAsStateWithLifecycle(emptyList())
    Section("Shared here")
    Card {
        if (looks.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(6.dp)) {
            val last = looks.takeLast(4).reversed()
            last.forEach { f -> Box(Modifier.weight(1f).aspectRatio(1f).clip(Shape.s).clickable(onClickLabel = "Open") { nav.go(Page.Viewer(f.file.id, chat)) }.semantics { contentDescription = if (f.file.kind == FileKind.VIDEO) "Video" else "Photo" }) { Picture(f.file, Modifier.fillMaxSize(), side = 240) } }
            repeat(4 - last.size) { Spacer(Modifier.weight(1f)) }
        }
        Item("Photos, files and links", icon = R.drawable.ic_photo_library, end = { Glyph(R.drawable.ic_chevron_right, tint = Ui.c.text3) }) { nav.go(Page.Gallery(chat)) }
        Line(); ExportItem(chat)
        lists.forEach { l -> Line(); Item(l.title, "List", R.drawable.ic_checklist) { nav.go(Page.OneList(l.id)) } }
    }
}

@Composable
private fun ChatSettings(x: ChatItem, mayTimer: Boolean) {
    val a = LocalActs.current
    val c = LocalContext.current
    val now = rememberNow(30_000)
    val host = LocalHost.current
    val nav = LocalNav.current
    var timer by remember { mutableStateOf(false) }
    var mute by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf(false) }
    var copies by remember { mutableStateOf(false) }
    fun save(to: Long?) = a.run { engine.save { it.copy(saveChats = if (to == null) it.saveChats - x.chat.id else it.saveChats + (x.chat.id to to)) } }
    val copy = app.relay.work.rememberMayCopy { save(a.engine.now()) }
    val muted = x.chat.mutedUntil > now
    Section("This chat")
    Column(Modifier.padding(horizontal = 20.dp)) { Swatches(LocalLooks.current.dye(x.chat.id), "Colour on your devices") { n -> a.run { chats.change(x.chat.id) { it.copy(dye = n) } } } }
    Card {
        WallpaperItem(x.chat.id); Line()
        Item("Disappearing messages", TIMERS.find { it.first == x.chat.timer }?.second ?: span(x.chat.timer), R.drawable.ic_timer, enabled = mayTimer) { timer = true }
        Line()
        Item("Mute", if (!muted) "Off" else if (x.chat.mutedUntil > now + 10 * 365 * Engine.DAY) "Always" else "Until ${dayAndTimeIn(c, x.chat.mutedUntil)}", R.drawable.ic_notifications_off) { mute = true } // the sheet also has "Not muted": one tap never undoes a mute by mistake
        Line()
        Item("Sound", if (x.chat.tone.isEmpty()) "The same as all chats" else app.relay.work.Tone.title(c, x.chat.tone, false), R.drawable.ic_music_note, end = { Glyph(R.drawable.ic_chevron_right, tint = Ui.c.text3) }) { nav.go(Page.Sounds(CHAT_SOUND + x.chat.id)) }
        Line()
        val set by a.engine.settings.collectAsStateWithLifecycle(); val own = set.saveChats[x.chat.id]
        Item("Save to the phone's gallery", if (own == null) "As for all chats: " + (if (app.relay.work.Copies.since(set, x.chat.id, x.chat.locked) > 0) "on" else "off") else if (own > 0) "On" else "Off", R.drawable.ic_save) { copies = true }
        Line()
        Toggle("Lock this chat", "Hidden from the list, from notifications and from screenshots. It opens with whatever locks the app, or with the phone's lock.", x.chat.locked, icon = R.drawable.ic_fingerprint) { on ->
            if (host == null || host.canLock()) { if (host == null) a.run { chats.change(x.chat.id) { it.copy(locked = on) } } else host.confirm(if (on) "Lock this chat" else "Unlock this chat") { a.run { chats.change(x.chat.id) { it.copy(locked = on) } } } }
            else if (on) code = true else a.run { chats.change(x.chat.id) { it.copy(locked = false) } }
        }
    }
    if (x.chat.kind != ChatKind.SELF) { Section("Calls"); Card { RecordItem(x.chat.id); Line(); Item("Recordings", "Calls you have recorded with ${if (x.chat.kind == ChatKind.GROUP) "this group" else "them"}", R.drawable.ic_record, end = { Glyph(R.drawable.ic_chevron_right, tint = Ui.c.text3) }) { nav.go(Page.Recordings(x.chat.id)) } } }
    if (code) CodeFirst({ code = false }) { code = false; a.run { chats.change(x.chat.id) { it.copy(locked = true, pinned = 0) } } }
    if (mute) MuteSheet({ mute = false }) { t -> a.run { chats.change(x.chat.id) { it.copy(mutedUntil = t) } } }
    if (copies) Sheet({ copies = false }) {
        val set by a.engine.settings.collectAsStateWithLifecycle(); val own = set.saveChats[x.chat.id]
        Say("Save to the phone's gallery", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        Say("Photos and videos you receive here from now on are copied there. Other apps can read the copies, and they stay when a message is deleted. Never what can be viewed once or disappears.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
        Choice("As for all chats", null, own == null) { copies = false; save(null) }
        Choice("On", null, own != null && own > 0) { copies = false; copy() }
        Choice("Off", null, own == 0L) { copies = false; save(0) }
    }
    if (timer) Sheet({ timer = false }) {
        Say("Disappearing messages", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        Say("New messages vanish from every phone this long after they were read. Somebody can still photograph a screen.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
        TIMERS.forEach { (t, n) -> Choice(n, null, x.chat.timer == t) { timer = false; a.run { chats.setTimer(x.chat.id, t) } } }
    }
}

// ---- everything that was shared

@Composable
fun GalleryPage(chat: String?) {
    val a = LocalActs.current
    val nav = LocalNav.current
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) } // the same tab after a photo was opened
    val kinds = when (tab) { 0 -> listOf(FileKind.IMAGE, FileKind.VIDEO); 1 -> listOf(FileKind.FILE); 2 -> listOf(FileKind.VOICE, FileKind.AUDIO); else -> emptyList() }
    Hall(if (chat == null) "Photos and files" else "Shared here", R.drawable.ic_image, if (chat == null) Ui.c.dyes[3] else dyeOf(chat), { nav.back() }) {
        Spacer(Modifier.height(HEM_ROOM - 8.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp)) { listOf("Photos", "Documents", "Voice", "Links").forEachIndexed { i, n -> Chip(n, tab == i) { tab = i } } }
        if (tab == 3) Links(chat) else {
            val whose = if (chat == null) "your chats" else "this chat"
            val items = pages(tab, PagingConfig(60)) { a.dao.gallery(chat, kinds) }
            if (items.itemCount == 0 && !items.loadState.refresh.let { it is androidx.paging.LoadState.Loading }) Empty("Nothing yet", when (tab) { 0 -> "Photos and videos from $whose appear here."; 1 -> "Documents from $whose appear here."; else -> "Voice messages from $whose appear here." }, scene = when (tab) { 0 -> Bare.FRAMES; 1 -> Bare.SHEETS; else -> Bare.WAVE })
            else if (tab == 0) LazyVerticalGrid(GridCells.Adaptive(110.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(items.itemCount) { i -> items[i]?.let { f ->
                    Box(Modifier.aspectRatio(1f).clickable(onClickLabel = "Open") { nav.go(Page.Viewer(f.file.id, f.chat)) }.semantics { contentDescription = (if (f.file.kind == FileKind.VIDEO) "Video" else "Photo") + ", " + day(f.at) }) {
                        Picture(f.file, Modifier.fillMaxSize(), side = 360)
                        if (f.file.kind == FileKind.VIDEO) Text(length(f.file.millis), Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(Shape.full).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 6.dp, vertical = 1.dp), color = Color.White, style = Type.meta)
                    }
                } }
            } else LazyColumn(Modifier.fillMaxSize()) { items(items.itemCount) { i -> items[i]?.let { FileEntry(it) } } }
        }
    }
}

@Composable
private fun FileEntry(f: FileItem) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val sound = f.file.kind != FileKind.FILE
    val name by produceState("", f.sender) { value = if (f.sender == a.engine.me.value?.id) "You" else a.engine.tx { contact(f.sender) }?.shown ?: "Somebody" }
    val now by a.graph.voice.now.collectAsStateWithLifecycle()
    val on = now?.file?.id == f.file.id && now?.playing == true
    Item(if (sound) f.file.name.ifEmpty { "Voice message" } else f.file.name.ifEmpty { "Document" }, "$name · ${dayAndTime(c, f.at)} · " + if (sound) length(f.file.millis) else size(c, f.file.size), if (sound) (if (on) R.drawable.ic_pause else R.drawable.ic_play_arrow) else R.drawable.ic_description,
        onLong = { nav.talk(f.chat, f.file.message) }, end = { IconBtn(R.drawable.ic_chat_bubble, "Show in chat", tint = Ui.c.text3, size = 20.dp) { nav.talk(f.chat, f.file.message) } }) {
        when {
            f.file.state != FileState.READY -> a.run { load(f.file) }
            f.file.kind == FileKind.AUDIO -> nav.go(Page.Look(f.file.id)) // a song or a recording gets its own room; voice messages play here
            sound -> a.graph.voice.play(a.engine, f.file, f.chat, name)
            ownLook(f.file.kind, f.file.mime) -> nav.go(Page.Look(f.file.id))
            else -> openOutside(c, f.file)
        }
    }
}

@Composable
private fun Links(chat: String?) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    var most by rememberSaveable { androidx.compose.runtime.mutableIntStateOf(300) }
    val all by remember(most) { a.dao.linksFlow(chat, most + 1) }.collectAsStateWithLifecycle(emptyList())
    val rows = remember(all) { all.take(most).flatMap { m -> links(m.body).map { it.value to m } } }
    if (rows.isEmpty()) Empty("Nothing yet", "Links from ${if (chat == null) "your chats" else "this chat"} appear here.", scene = Bare.CHAIN)
    else LazyColumn(Modifier.fillMaxSize()) { items(rows + if (all.size > most) listOf(null) else emptyList()) { row ->
        val (url, m) = row ?: return@items Button("Show more", Modifier.padding(16.dp), Btn.TONAL) { most += 300 }
        Item(url.substringAfter("://").trimEnd('/'), dayAndTime(c, m.at), R.drawable.ic_link, onLong = { nav.talk(m.chat, m.guid) }, end = { IconBtn(R.drawable.ic_chat_bubble, "Show in chat", tint = Ui.c.text3, size = 20.dp) { nav.talk(m.chat, m.guid) } }) {
            if (runCatching { c.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }.isFailure) a.say("There is no browser on this phone.")
        }
    } }
}

// ---- one message

@Composable
fun MessageInfoPage(guid: String) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val now by remember { a.dao.messageFlow(guid).map { listOf(it) } }.collectAsStateWithLifecycle(null)
    val last = remember { arrayOfNulls<MessageItem>(1) } // what stood here stays in sight while the page closes
    val x = now?.single()?.also { last[0] = it } ?: last[0]
    val gone = now != null && now!!.single() == null
    LaunchedEffect(gone) { if (gone && nav.stack.lastOrNull() == Page.MessageInfo(guid)) { a.say(DELETED); nav.back() } }
    val receipts by remember { a.dao.receiptsFlow(guid) }.collectAsStateWithLifecycle(emptyList())
    val old by remember { a.dao.oldTextFlow(guid) }.collectAsStateWithLifecycle(emptyList())
    val everyone by remember { a.dao.everyoneFlow() }.collectAsStateWithLifecycle(emptyList())
    val names = remember(everyone) { everyone.associateBy { it.id } }
    val m = x?.message
    if (m == null) return Box(Modifier.fillMaxSize()) // for a moment: the colour of its chat is not known yet
    Hall("Details", R.drawable.ic_info, dyeOf(m.chat), { nav.back() }) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = HEM_ROOM).safeBottom()) {
            Card {
                Say(preview(m, x!!.files.firstOrNull()?.kind ?: -1), Type.body, Modifier.padding(16.dp))
                Line(); Item("Sent", dayAndTime(c, m.at), R.drawable.ic_schedule)
                if (m.expiresAt > 0) { Line(); Item("Disappears", dayAndTime(c, m.expiresAt), R.drawable.ic_timer) } else if (m.timer > 0) { Line(); Item("Disappears", "${span(m.timer)} after it was read", R.drawable.ic_timer) }
            }
            if (m.mine) {
                val people by produceState(emptyList<String>()) { value = a.engine.tx { members(m.chat).filter { it != a.engine.me.value?.id }.ifEmpty { listOf(m.chat) } } }
                val by = receipts.associateBy { it.who }
                val large = people.size >= Engine.SMALL_GROUP
                @Composable fun part(title: String, who: List<String>, at: (String) -> Long) { if (who.isNotEmpty()) {
                    var all by rememberSaveable(title) { mutableStateOf(false) }
                    Section(if (large) "$title: ${who.size}" else title)
                    Card {
                        (if (all || who.size <= FOLD) who else who.take(FEW)).forEachIndexed { i, id -> if (i > 0) Line(); Reader(id, names[id], at(id).takeIf { it > 0 }?.let { dayAndTime(c, it) }) }
                        if (!all && who.size > FOLD) { Line(); Item("Show all ${who.size}", icon = R.drawable.ic_groups) { all = true } }
                    }
                } }
                val heard by remember { a.engine.chats.heardFlow(guid) }.collectAsStateWithLifecycle(emptyMap())
                part("Played", people.filter { it in heard }) { heard.getValue(it) }
                part("Read", people.filter { (by[it]?.read ?: 0) > 0 }) { by[it]!!.read }
                if (large) { // there the phones say only that something was read, not that it came
                    part("Not read yet", people.filter { (by[it]?.read ?: 0) == 0L }) { 0 }
                    Say("Whoever has switched off read receipts stays under “Not read yet”.", Type.bodySmall, Modifier.padding(horizontal = 20.dp, vertical = 12.dp), Ui.c.text2)
                } else {
                    part("Delivered", people.filter { by[it]?.let { r -> r.read == 0L && r.delivered > 0 } == true }) { by[it]!!.delivered }
                    part("Not delivered yet", people.filter { by[it] == null }) { 0 }
                }
            }
            if (old.isNotEmpty()) { Section("Earlier versions"); Card { old.forEachIndexed { i, o -> if (i > 0) Line(); Item(o.body, dayAndTime(c, o.at)) } } }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Somebody who has a message, or not yet: the face, the name, and when. */
@Composable
private fun Reader(id: String, p: Contact?, time: String?) = Row(
    Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    val name = p?.shown ?: "Somebody"
    Avatar(id, name, p?.avatar, 40.dp)
    Column(Modifier.weight(1f)) { Say(name, Type.titleSmall, lines = 1); if (time != null) Say(time, Type.bodySmall, color = Ui.c.text2) }
}

// ---- nobody in between

@Composable
fun SafetyPage(who: String) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val p by remember { a.dao.contactFlow(who) }.collectAsStateWithLifecycle(null)
    val me by a.engine.me.collectAsStateWithLifecycle()
    var looked by remember { mutableStateOf(false) }
    val s by produceState<app.relay.core.Crypto.Safety?>(null, p?.changedAt) { value = runCatching { a.engine.safety(who) }.getOrNull(); looked = true }
    var scan by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    val x = p ?: return
    if (scan) return Column(Modifier.fillMaxSize()) {
        TopBar("Scan their code", { scan = false }, soft = false)
        CodeScanner("To compare the safety code on the other phone. The camera is used only while this screen is open.", Modifier.weight(1f).safeBottom(), true, note) { t ->
            val bytes = runCatching { android.util.Base64.decode(t.removePrefix("safety:"), android.util.Base64.NO_WRAP or android.util.Base64.URL_SAFE) }.getOrNull()
            if (!t.startsWith("safety:") || bytes == null) note = "That is not a safety code."
            else a.run { if (engine.safetyMatches(who, bytes)) { engine.acceptIdentity(who, true); scan = false; say("The codes match. Nobody is in between.") } else note = "The codes do not match. Compare on both phones again; if they still differ, do not send anything private." }
        }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar("Safety code", { nav.back() })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).safeBottom(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (x.changedAt > 0) Say("The code with ${x.shown} has changed. This happens when they move to a new phone without a backup. It could also mean that somebody has put themselves in between.", Type.body, Modifier.clip(Shape.m).background(Ui.c.surface2).padding(16.dp), Ui.c.warn)
            // Whether it was compared is seen before it is read: two loose ends, or one knot. It closes while one looks.
            me?.let { m -> TwoThreads({ Avatar(m.id, m.name, m.picture, 64.dp) }, { Avatar(who, x.shown, x.avatar, 64.dp) }, dyeOf(m.id).solid, dyeOf(who).solid, x.verified && x.changedAt == 0L) }
            Say("Meet ${x.shown}, or read the digits to each other in a call. If both phones show the same, nobody can read along.", Type.body, Modifier.padding(top = 4.dp, bottom = 16.dp), Ui.c.text2, align = TextAlign.Center)
            val code = s
            if (code == null && looked) Say("There is no code yet. It is made with the first message between you and ${x.shown}.", Type.body, Modifier.padding(vertical = 16.dp), align = TextAlign.Center)
            else if (code == null) Spinner() else {
                Qr("safety:" + android.util.Base64.encodeToString(code.code, android.util.Base64.NO_WRAP or android.util.Base64.URL_SAFE), Modifier.size(if (emptyHigh(5_000.dp) < 440.dp) 180.dp else 220.dp), "Safety code for ${x.shown}")
                BoxWithConstraints(Modifier.padding(vertical = 20.dp)) {
                    // As many groups in a row as stand there whole: a digit that slips into the next line is read out in the wrong place.
                    val look = Type.title.copy(fontFeatureSettings = "tnum"); val ruler = rememberTextMeasurer(); val groups = code.digits.chunked(5); val room = maxWidth
                    val wide = with(LocalDensity.current) { groups.maxOf { ruler.measure(it, look, softWrap = false).size.width }.toDp() } + 1.dp
                    val most = (4 downTo 2).firstOrNull { wide * it + 12.dp * (it - 1) <= room } ?: 1
                    Column(Modifier.semantics(mergeDescendants = true) { }, Arrangement.spacedBy(6.dp)) {
                        groups.chunked(most).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(if (most == 1) 0.dp else minOf(18.dp, (room - wide * most) / (most - 1)))) { row.forEach { Text(it, color = Ui.c.text, style = look, softWrap = false, maxLines = 1) } } }
                    }
                }
                Button("Scan their code", icon = R.drawable.ic_qr_code_scanner) { note = null; scan = true }
                Spacer(Modifier.height(8.dp))
                if (x.verified && x.changedAt == 0L) Button("Checked. Take it back", kind = Btn.TEXT) { a.run { engine.acceptIdentity(who, false) } }
                else Button("I compared the digits: they match", kind = Btn.TONAL) { a.run { engine.acceptIdentity(who, true); say("Marked as checked.") } }
                if (x.changedAt > 0) Button("Go on without checking", kind = Btn.TEXT) { a.run { engine.acceptIdentity(who, false); nav.back() } }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
