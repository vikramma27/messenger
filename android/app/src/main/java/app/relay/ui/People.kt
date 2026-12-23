package app.relay.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.BuildConfig
import app.relay.R
import app.relay.core.Bond
import app.relay.core.Contact
import app.relay.core.FileRow
import app.relay.core.Found
import app.relay.core.Invite
import app.relay.core.Refused

/** The people this person knows, and the ways to meet somebody new. */
@Composable
fun NewChatPage() {
    val a = LocalActs.current
    val nav = LocalNav.current
    val all by remember { a.dao.friendsFlow() }.collectAsStateWithLifecycle(null)
    var text by rememberSaveable { mutableStateOf("") }
    var label by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf<Found?>(null) }
    var none by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val list = all.orEmpty().filter { (label.isEmpty() || it.labels == label) && (text.isBlank() || it.shown.contains(text.trim(), true) || it.handle.contains(text.trim().removePrefix("@"), true)) }
    val labels = remember(all) { all.orEmpty().map { it.labels }.filter { it.isNotBlank() }.distinct() }
    fun find() { busy = true; none = false; a.run { try { found = chats.find(text) } catch (x: Refused) { if (x.status == 404) none = true else throw x } finally { busy = false } } }
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar("New chat", { nav.back() })
        Field(text, { text = it; none = false }, "", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), "Name, or the exact handle of somebody new", keyboard = KeyboardOptions(KeyboardCapitalization.None, imeAction = ImeAction.Search), actions = KeyboardActions { if (list.isEmpty() && text.length >= 3) find() }, start = { Glyph(R.drawable.ic_search, size = 20.dp, tint = Ui.c.text3) })
        if (labels.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { labels.forEach { l -> Chip(l, label == l) { label = if (label == l) "" else l } } }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            if (text.isBlank()) {
                item { Item("Invite somebody", "Show a code or send a link", R.drawable.ic_qr_code) { nav.go(Page.Invite()) } }
                item { Item("Scan a code", null, R.drawable.ic_qr_code_scanner) { nav.go(Page.Scan(Scan.INVITE)) } }
                item { Item("New group", null, R.drawable.ic_group_add) { nav.go(Page.NewGroup()) } }
                item { Item("Temporary group", "Ends and erases itself at a time you choose", R.drawable.ic_hourglass_empty) { nav.go(Page.NewGroup(temporary = true)) } }
                item { Item("Notes to self", "Only on your devices", R.drawable.ic_edit_note) { a.engine.me.value?.id?.let { id -> a.run { chats.change(id) { it }; nav.talk(id) } } } }
            }
            val (first, rest) = list.partition { it.favourite }
            if (first.isNotEmpty()) { item { Section("Favourites") }; items(first, { it.id }) { PersonRow(it) { a.run { chats.change(it.id) { x -> x }; nav.talk(it.id) } } } }
            rest.groupBy { it.shown.firstOrNull()?.uppercaseChar()?.takeIf(Char::isLetter)?.toString() ?: "#" }.forEach { (k, v) -> item(k) { Section(k) }; items(v, { it.id }) { PersonRow(it) { a.run { chats.change(it.id) { x -> x }; nav.talk(it.id) } } } }
            if (text.trim().removePrefix("@").length >= 3 && all.orEmpty().none { it.handle.equals(text.trim().removePrefix("@"), true) }) item {
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
                    Button("Look for @${text.trim().removePrefix("@").lowercase()} on this server", kind = Btn.TONAL, busy = busy) { find() }
                    if (none) Say("Nobody with this handle can be found. They may not have allowed it; ask for their invitation instead.", Type.bodySmall, color = Ui.c.text2)
                }
            }
            if (all?.isEmpty() == true && text.isBlank()) item { Say("Nobody here yet. Everybody you invite appears in this list.", Type.body, Modifier.fillMaxWidth().padding(32.dp), Ui.c.text2, align = TextAlign.Center) }
        }
    }
    found?.let { f -> Sheet({ found = null }) {
        var note by remember { mutableStateOf("") }
        Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(14.dp)) {
            Say("@${f.handle}", Type.title)
            Say("They see your name and this line, and decide. You can write to each other after they accept.", Type.bodySmall, color = Ui.c.text2)
            Field(note, { note = it.take(200) }, "", hint = "Say who you are (optional)", keyboard = KeyboardOptions(KeyboardCapitalization.Sentences))
            Button("Ask to connect") { found = null; a.run { chats.ask(f.accountId, handle = f.handle, key = f.identityKey.let { runCatching { app.relay.core.Crypto.fingerprint(android.util.Base64.decode(it, android.util.Base64.DEFAULT)) }.getOrNull() }, note = note.trim()); say("Request sent.") } }
        }
    } }
}

@Composable
fun PersonRow(p: Contact, end: @Composable () -> Unit = {}, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    Avatar(p.id, p.shown, p.avatar, 44.dp)
    Column(Modifier.weight(1f)) { Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Say(p.shown, Type.titleSmall, lines = 1); if (p.verified) Glyph(R.drawable.ic_shield_person, size = 16.dp, tint = Ui.c.success, label = "Safety code checked") }; val under = listOf(p.labels, if (p.handle.isEmpty()) "" else "@${p.handle}").filter { it.isNotBlank() }.joinToString(" · "); if (under.isNotEmpty()) Say(under, Type.bodySmall, color = Ui.c.text2, lines = 1) }
    end()
}

@Composable
private fun Tick(on: Boolean) = Box(Modifier.size(24.dp).clip(Shape.full).then(if (on) Modifier.background(Ui.c.fill) else Modifier.background(Ui.c.surface3)), Alignment.Center) { if (on) Glyph(R.drawable.ic_check, size = 16.dp, tint = Ui.c.onFill) }

/** Contacts to tick, in a sheet. */
@Composable
fun PickPeople(title: String, without: Set<String>, most: Int, onClose: () -> Unit, onDone: (List<String>) -> Unit) = Sheet(onClose) {
    var picked by remember { mutableStateOf(emptySet<String>()) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) { Say(title, Type.title, Modifier.weight(1f)); Button(if (picked.isEmpty()) "Done" else "Add ${picked.size}", small = true, enabled = picked.isNotEmpty()) { onDone(picked.toList()) } }
    PeopleTicks(picked, without, most, Modifier.weight(1f, false)) { picked = it }
}

@Composable
private fun PeopleTicks(picked: Set<String>, without: Set<String>, most: Int, modifier: Modifier, onChange: (Set<String>) -> Unit) {
    val a = LocalActs.current
    val all by remember { a.dao.friendsFlow() }.collectAsStateWithLifecycle(emptyList())
    var text by remember { mutableStateOf("") }
    val list = all.filter { it.id !in without && (text.isBlank() || it.shown.contains(text.trim(), true)) }
    Column(modifier) {
        if (all.size > 8) Field(text, { text = it }, "", Modifier.padding(16.dp), "Search")
        LazyColumn(Modifier.fillMaxWidth()) {
            items(list, { it.id }) { p -> PersonRow(p, { Tick(p.id in picked) }) { if (p.id in picked) onChange(picked - p.id) else if (picked.size < most) onChange(picked + p.id) else a.say("A group holds at most 50 people.") } }
            if (list.isEmpty()) item { Say(if (all.isEmpty()) "You have no contacts yet. Invite somebody first." else "Nobody else to add.", Type.body, Modifier.fillMaxWidth().padding(32.dp), Ui.c.text2, align = TextAlign.Center) }
        }
    }
}

@Composable
fun NewGroupPage(add: String?, temporary: Boolean) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    var picked by remember { mutableStateOf(setOfNotNull(add)) }
    var title by rememberSaveable { mutableStateOf("") }
    var picture by remember { mutableStateOf<FileRow?>(null) }
    var hours by rememberSaveable { mutableStateOf(if (temporary) 24 else 0) }
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(if (temporary) "Temporary group" else "New group", { nav.back() }) {
            Button("Create", small = true, enabled = title.isNotBlank() && picked.isNotEmpty(), busy = busy, modifier = Modifier.padding(end = 12.dp)) {
                busy = true
                a.run { try { nav.talk(chats.createGroup(title.trim(), picked.toList(), picture = picture, until = if (hours > 0) engine.now() + hours * 3_600_000L else 0)) } finally { busy = false } }
            }
        }
        LazyColumn(Modifier.weight(1f)) {
            item { PicturePick("new", title.ifBlank { "G" }, picture?.let { "${it.path}:${it.key}" }, true, { picture = it }, { picture = null }) }
            item { Field(title, { title = it.take(80) }, "Name", Modifier.padding(horizontal = 16.dp), "Weekend trip", keyboard = KeyboardOptions(KeyboardCapitalization.Sentences)) }
            if (temporary) item {
                Section("Ends after")
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { listOf(1 to "1 hour", 24 to "1 day", 72 to "3 days", 168 to "1 week").forEach { (h, n) -> Chip(n, hours == h) { hours = h } } }
                Say("At ${dayAndTime(c, System.currentTimeMillis() + hours * 3_600_000L)} the group and its messages are erased on every phone. Somebody can still photograph a screen.", Type.bodySmall, Modifier.padding(16.dp), Ui.c.text2)
            }
            item { Section(if (picked.isEmpty()) "Members" else "Members: ${picked.size + 1} with you") }
            item { PeopleTicks(picked, emptySet(), 49, Modifier.fillMaxWidth().height(420.dp)) { picked = it } }
        }
    }
}

@Composable
fun EditGroupPage(chat: String) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val item by remember { a.dao.chatFlow(chat) }.collectAsStateWithLifecycle(null)
    val g = item?.chat ?: return
    var title by rememberSaveable { mutableStateOf(g.title) }
    var about by rememberSaveable { mutableStateOf(g.about) }
    var picture by remember { mutableStateOf<FileRow?>(null) }
    var drop by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar("Edit group", { nav.back() }) { Button("Save", small = true, enabled = title.isNotBlank(), modifier = Modifier.padding(end = 12.dp)) { a.run { chats.editGroup(chat, title.trim(), about.trim(), picture, drop); nav.back() } } }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).safeBottom(), Arrangement.spacedBy(16.dp)) {
            PicturePick(chat, title, picture?.let { "${it.path}:${it.key}" } ?: if (drop) null else g.avatar, true, { picture = it; drop = false }, { picture = null; drop = true })
            Field(title, { title = it.take(80) }, "Name", keyboard = KeyboardOptions(KeyboardCapitalization.Sentences))
            Field(about, { about = it.take(500) }, "About", hint = "What this group is for", single = false, keyboard = KeyboardOptions(KeyboardCapitalization.Sentences))
        }
    }
}

/** A code that connects one person. Made fresh each time, so that an old picture of it is worthless. */
@Composable
fun InvitePage() {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    var door by rememberSaveable { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var again by remember { mutableStateOf(0) }
    val me by a.engine.me.collectAsStateWithLifecycle()
    val code by produceState<Invite?>(null, door, again) { value = null; error = null; try { value = a.engine.account.friendCode(door) } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (x: Exception) { error = explain(x) } }
    Private()
    Column(Modifier.fillMaxSize()) {
        TopBar("Your invitation", { nav.back() }) { IconBtn(R.drawable.ic_qr_code_scanner, "Scan a code") { nav.go(Page.Scan(Scan.INVITE)) } }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).safeBottom(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) { Chip("Somebody new", door) { door = true }; Chip("Already on this server", !door) { door = false } }
            Say(if (door) "Good for one person who does not have the app's server yet. It works for 7 days." else "Connects you with one person who already uses ${me?.server?.name.orEmpty().ifEmpty { "this server" }}.", Type.bodySmall, Modifier.padding(vertical = 8.dp), Ui.c.text2, align = TextAlign.Center)
            val x = code
            Box(Modifier.size(272.dp).semantics { if (x != null) contentDescription = "Invitation code from ${me?.name}" }, Alignment.Center) {
                if (x != null) Qr(x.link(BuildConfig.SCHEME), Modifier.fillMaxSize(), "Invitation code")
                else if (error != null) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) { Say(error!!, Type.body, align = TextAlign.Center); Button("Try again", kind = Btn.TONAL, small = true) { again++ } }
                else Spinner(36.dp)
            }
            Spacer(Modifier.height(20.dp))
            Say(me?.name.orEmpty(), Type.title); Say("@${me?.handle}", Type.bodySmall, color = Ui.c.text2)
            Spacer(Modifier.height(20.dp))
            Button("Send as a link", icon = R.drawable.ic_share, enabled = x != null) { x?.let { c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, it.link(BuildConfig.SCHEME)), null)) } }
            Row { Button("Copy", kind = Btn.TEXT, enabled = x != null) { x?.let { copy(c, it.link(BuildConfig.SCHEME), true); a.say("Copied. Send it only to the person it is for.") } }; Button("New code", kind = Btn.TEXT) { again++ } }
            Say("Whoever has the code can connect with you, so give it only to the person it is for. In person is safest: then the safety code counts as checked.", Type.bodySmall, Modifier.padding(vertical = 12.dp), Ui.c.text2, align = TextAlign.Center)
        }
    }
}

@Composable
fun ScanPage(what: Int) {
    val nav = LocalNav.current
    var note by remember { mutableStateOf<String?>(null) }
    var got by remember { mutableStateOf<Invite?>(null) }
    var paste by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        TopBar("Scan a code", { nav.back() }) { Button("Paste a link", kind = Btn.TEXT, small = true) { paste = true } }
        CodeScanner("To read an invitation. The camera is used only while this screen is open.", Modifier.weight(1f).safeBottom(), got == null, note) { t -> note = null; got = Invite.parse(t, BuildConfig.SCHEME) ?: run { note = if (what == Scan.INVITE && t.startsWith("${BuildConfig.SCHEME}://link")) "This code links a device. Use it on the new phone, not here." else "That is not an invitation."; null } }
    }
    if (paste) Sheet({ paste = false }) {
        var t by remember { mutableStateOf("") }
        Column(Modifier.padding(horizontal = 20.dp).imePadding(), Arrangement.spacedBy(12.dp)) { Say("Paste the link", Type.title); Field(t, { t = it.trim() }, "", hint = "${BuildConfig.SCHEME}://join…", single = false, lines = 4); Button("Continue", enabled = t.isNotEmpty()) { paste = false; got = Invite.parse(t, BuildConfig.SCHEME); if (got == null) note = "That is not an invitation, or it is damaged." } }
    }
    got?.let { FriendLink(it, true) { got = null; nav.back() } }
}

/** What an invitation offers, for somebody who already has an account. */
@Composable
fun FriendLink(invite: Invite, scanned: Boolean = false, onClose: () -> Unit) = Sheet(onClose) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val me by a.engine.me.collectAsStateWithLifecycle()
    val same = me?.server?.let { it.host.equals(invite.server.host, true) || it.pin != null && it.pin == invite.server.pin } == true
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        val who = invite.user
        if (who == null) { Say("This invitation is for a new account", Type.title, align = TextAlign.Center); Say("You already have one on this phone. Pass the invitation on to the person it is for.", color = Ui.c.text2, align = TextAlign.Center) }
        else if (who == me?.id) Say("This is your own invitation. Somebody else has to scan it.", Type.title, align = TextAlign.Center)
        else if (!same) { Say("${invite.who} uses another server", Type.title, align = TextAlign.Center); Say("${invite.server.host} is not the server of your account, and accounts on different servers cannot talk to each other. Ask for an invitation to ${me?.server?.host}, or send yours.", color = Ui.c.text2, align = TextAlign.Center); Button("Show my invitation") { onClose(); nav.go(Page.Invite()) } }
        else {
            Avatar(who, invite.who, null, 72.dp)
            Say(invite.who.ifEmpty { "Somebody" }, Type.headline)
            Say("wants to connect with you", color = Ui.c.text2)
            Button("Connect", busy = busy) { busy = true; a.run { try { chats.ask(who, invite.who, key = invite.key, secret = invite.secret, scanned = scanned); onClose(); say("Connected as soon as ${invite.who.ifEmpty { "the other phone" }} is online.") } finally { busy = false } } }
        }
        Button("Close", kind = Btn.TEXT, onClick = onClose)
    }
}

/** People who asked to connect. */
@Composable
fun AskedPage() {
    val a = LocalActs.current
    val nav = LocalNav.current
    val asking by remember { a.dao.bondFlow(Bond.ASKING) }.collectAsStateWithLifecycle(null)
    val asked by remember { a.dao.bondFlow(Bond.ASKED) }.collectAsStateWithLifecycle(emptyList())
    Column(Modifier.fillMaxSize()) {
        TopBar("Requests", { nav.back() })
        if (asking?.isEmpty() == true && asked.isEmpty()) Empty("No requests", "When somebody finds your handle and asks to connect, it appears here.")
        else LazyColumn(Modifier.weight(1f)) {
            items(asking.orEmpty(), { it.id }) { p -> Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                PersonRow(p) { nav.go(Page.Info(p.id)) }
                if (p.hello.isNotBlank()) Say("\u201c${p.hello}\u201d", Type.body, Modifier.padding(start = 74.dp, end = 16.dp))
                Row(Modifier.padding(start = 74.dp, top = 8.dp), Arrangement.spacedBy(10.dp)) { Button("Accept", small = true) { a.run { chats.answer(p.id, true) } }; Button("Decline", kind = Btn.TONAL, small = true) { a.run { chats.answer(p.id, false) } }; Button("Block", kind = Btn.TEXT, small = true) { a.run { chats.block(p.id, true) } } }
            } }
            if (asked.isNotEmpty()) { item { Section("Waiting for their answer") }; items(asked, { it.id }) { p -> PersonRow(p, { Button("Take back", kind = Btn.TEXT, small = true) { a.run { chats.remove(p.id) } } }) { nav.go(Page.Info(p.id)) } } }
        }
    }
}
