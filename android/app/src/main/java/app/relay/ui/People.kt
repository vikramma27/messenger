package app.relay.ui

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.border
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import app.relay.R
import app.relay.core.Bond
import app.relay.core.Contact
import app.relay.core.FileRow
import app.relay.core.Found
import app.relay.core.Invite
import app.relay.core.Refused
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInParent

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
        Field(text, { text = it; none = false }, "", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), "Name or exact handle", keyboard = KeyboardOptions(KeyboardCapitalization.None, imeAction = ImeAction.Search), actions = KeyboardActions { if (list.isEmpty() && text.length >= 3) find() }, start = { Glyph(R.drawable.ic_search, size = 20.dp, tint = Ui.c.text3) })
        if (labels.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { labels.forEach { l -> Chip(l, label == l) { label = if (label == l) "" else l } } }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            if (text.isBlank()) {
                item { Item("Invite somebody", "Show a code or send a link", R.drawable.ic_qr_code) { nav.go(Page.Invite()) } }
                item { Item("Invite by phone number", "From your address book, or type a number", R.drawable.ic_contact) { nav.go(Page.InviteNumber) } }
                item { Item("Scan a code", null, R.drawable.ic_qr_code_scanner) { nav.go(Page.Scan(Scan.INVITE)) } }
                item { Item("New group", null, R.drawable.ic_group_add) { nav.go(Page.NewGroup()) } }
                item { Item("Temporary group", "Ends and erases itself at a time you choose", R.drawable.ic_hourglass_empty) { nav.go(Page.NewGroup(temporary = true)) } }
                item { Item(NOTES, "Only on your devices", R.drawable.ic_edit_note) { a.engine.me.value?.id?.let { id -> a.run { chats.change(id) { it }; nav.talk(id) } } } }
            }
            val (first, rest) = list.partition { it.favourite }
            if (first.isNotEmpty()) { item { Section("Favourites") }; items(first, { it.id }) { PersonRow(it) { a.run { chats.change(it.id) { x -> x }; nav.talk(it.id) } } } }
            rest.groupBy { it.shown.firstOrNull()?.uppercaseChar()?.takeIf(Char::isLetter)?.toString() ?: "#" }.forEach { (k, v) -> item(k) { Section(k) }; items(v, { it.id }) { PersonRow(it) { a.run { chats.change(it.id) { x -> x }; nav.talk(it.id) } } } }
            if (text.trim().removePrefix("@").length >= 3 && all.orEmpty().none { it.handle.equals(text.trim().removePrefix("@"), true) }) item {
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
                    Button("Look for @${text.trim().removePrefix("@").lowercase()} on the service", kind = Btn.TONAL, busy = busy) { find() }
                    if (none) Say("Nobody with this handle can be found. They may not have allowed it; ask for their invitation instead.", Type.bodySmall, color = Ui.c.text2)
                }
            }
            if (all?.isEmpty() == true && text.isBlank()) item { Empty("Nobody here yet", "Everybody you invite appears in this list.", Modifier.heightIn(max = 400.dp), scene = Bare.ENDS) }
        }
    }
    val noted = rememberSaveable { mutableStateOf("") } // written once, it is there again for the next look
    found?.let { f -> Sheet({ found = null }) {
        var note by noted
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
private fun Tick(on: Boolean) = Box(Modifier.size(24.dp).clip(Shape.full).then(if (on) Modifier.background(Ui.c.ink) else Modifier.border(2.dp, Ui.c.lineStrong, Shape.full)), Alignment.Center) { if (on) Glyph(R.drawable.ic_check, size = 16.dp, tint = Ui.c.onInk) }

/** Contacts to tick, in a sheet. */
@Composable
fun PickPeople(title: String, without: Set<String>, most: Int, onClose: () -> Unit, onDone: (List<String>) -> Unit) = Sheet(onClose, own = true) {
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
            items(list, { it.id }) { p -> PersonRow(p, { Tick(p.id in picked) }) { if (p.id in picked) onChange(picked - p.id) else if (picked.size < most) onChange(picked + p.id) else a.say(explain(IllegalArgumentException("too_many"))) } }
            if (list.isEmpty()) item { Say(if (all.isEmpty()) "You have no contacts yet. Invite somebody first." else "Nobody else to add.", Type.body, Modifier.fillMaxWidth().padding(32.dp), Ui.c.text2, align = TextAlign.Center) }
        }
    }
}

@Composable
fun NewGroupPage(add: String?, temporary: Boolean) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    var picked by rememberSaveable(stateSaver = Several) { mutableStateOf(setOfNotNull(add)) }
    var title by rememberSaveable { mutableStateOf("") }
    var picture by rememberSaveable(stateSaver = Picture) { mutableStateOf<FileRow?>(null) }
    var hours by rememberSaveable { mutableStateOf(if (temporary) 24 else 0) }
    var dye by rememberSaveable { androidx.compose.runtime.mutableIntStateOf((System.nanoTime() / 1000 % 8).toInt()) }
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(if (temporary) "Temporary group" else "New group", { nav.back() }) {
            Button("Create", small = true, enabled = title.isNotBlank() && picked.isNotEmpty(), busy = busy, modifier = Modifier.padding(end = 12.dp)) {
                if (busy) return@Button
                busy = true; val from = nav.stack.lastOrNull()
                a.run { try { nav.talkFrom(from, chats.createGroup(title.trim(), picked.toList(), picture = picture, until = if (hours > 0) engine.now() + hours * 3_600_000L else 0, dye = dye)) } finally { busy = false } }
            }
        }
        LazyColumn(Modifier.weight(1f)) {
            item { androidx.compose.runtime.CompositionLocalProvider(LocalLooks provides Looks(emptyMap(), mapOf("new" to dye))) { PicturePick("new", title.ifBlank { "G" }, picture?.let { "${it.path}:${it.key}" }, true, { picture = it }, { picture = null }) } }
            item { Column(Modifier.padding(horizontal = 16.dp)) { Swatches(dye) { dye = it } } }
            item { Field(title, { title = it.take(80) }, "Name", Modifier.padding(horizontal = 16.dp), "Weekend trip", keyboard = KeyboardOptions(KeyboardCapitalization.Sentences)) }
            if (temporary) item {
                Section("Ends after", side = 16.dp)
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { listOf(1 to "1 hour", 24 to "1 day", 72 to "3 days", 168 to "1 week").forEach { (h, n) -> Chip(n, hours == h) { hours = h } } }
                Say("It lives until ${dayAndTimeIn(c, System.currentTimeMillis() + hours * 3_600_000L)}. Then the group and its messages are erased on every phone. Somebody can still photograph a screen.", Type.bodySmall, Modifier.padding(16.dp), Ui.c.text2)
            }
            item { Section(if (picked.isEmpty()) "Members" else "Members: ${picked.size + 1} with you", side = 16.dp) }
            item { PeopleTicks(picked, emptySet(), app.relay.core.Engine.MAX_GROUP - 1, Modifier.fillMaxWidth().height(420.dp)) { picked = it } }
        }
    }
}

/** Chosen people, and a picture that was taken over but not saved yet: they wait through the lock, turning the phone, and Android ending the app. */
internal val Several = androidx.compose.runtime.saveable.Saver<Set<String>, ArrayList<String>>({ ArrayList(it) }, { it.toSet() })
internal val Picture = androidx.compose.runtime.saveable.listSaver<FileRow?, Any>(
    { f -> if (f == null) emptyList() else listOf(f.id, f.message, f.kind, f.mime, f.size, f.width, f.height, f.key, f.hash, f.path.orEmpty(), f.state) },
    { x -> if (x.isEmpty()) null else FileRow(x[0] as Long, x[1] as String, x[2] as Int, x[3] as String, x[4] as Long, width = x[5] as Int, height = x[6] as Int, key = x[7] as String, hash = x[8] as String, path = (x[9] as String).ifEmpty { null }, state = x[10] as Int) },
)

@Composable
fun EditGroupPage(chat: String) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val item by remember { a.dao.chatFlow(chat) }.collectAsStateWithLifecycle(null)
    val g = item?.chat ?: return
    var title by rememberSaveable { mutableStateOf(g.title) }
    var about by rememberSaveable { mutableStateOf(g.about) }
    var picture by rememberSaveable(stateSaver = Picture) { mutableStateOf<FileRow?>(null) }
    var drop by rememberSaveable { mutableStateOf(false) }
    val natural = LocalLooks.current.dye(chat)
    var dye by rememberSaveable { androidx.compose.runtime.mutableIntStateOf(if (g.hue >= 0) g.hue else natural) }
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar("Edit group", { nav.back() }) { Button("Save", small = true, enabled = title.isNotBlank(), busy = busy, modifier = Modifier.padding(end = 12.dp)) {
            if (!busy) { busy = true; a.run { try { chats.editGroup(chat, title.trim(), about.trim(), picture, drop, if (g.hue < 0 && dye == natural) -1 else dye); nav.done(Page.EditGroup(chat)) } finally { busy = false } } }
        } }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).safeBottom(), Arrangement.spacedBy(16.dp)) {
            PicturePick(chat, title, picture?.let { "${it.path}:${it.key}" } ?: if (drop) null else g.avatar, true, { picture = it; drop = false }, { picture = null; drop = true })
            Refused("group:$chat") // the service did not take the new picture: why, and try again
            Field(title, { title = it.take(80) }, "Name", keyboard = KeyboardOptions(KeyboardCapitalization.Sentences))
            Swatches(dye) { dye = it }
            Field(about, { about = it.take(500) }, "About", hint = "What this group is for", single = false, keyboard = KeyboardOptions(KeyboardCapitalization.Sentences))
        }
    }
}

/** It has just been hung up, and swings until it rests; each new [again] hangs it up once more. */
@Composable
internal fun rememberSwing(again: Any): androidx.compose.animation.core.Animatable<Float, androidx.compose.animation.core.AnimationVector1D> {
    val still = Ui.still
    val swing = remember { androidx.compose.animation.core.Animatable(if (still) 0f else -5f) }
    androidx.compose.runtime.LaunchedEffect(again) { if (!still) { swing.snapTo(-5f); swing.animateTo(0f, androidx.compose.animation.core.spring(0.22f, 60f)) } }
    return swing
}

/** A paper tag on a string, on the cloth of the person it belongs to. [turned]: from its front, 0, to its back, 1. */
@Composable
internal fun HungTag(swing: () -> Float, turned: () -> Float = { 0f }, back: (@Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit)? = null, front: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val over by remember { androidx.compose.runtime.derivedStateOf { turned() >= 0.5f } }
    Box(Modifier.fillMaxWidth().cloth(Ui.dye.cloth).padding(bottom = 32.dp), Alignment.TopCenter) {
        Column(Modifier.graphicsLayer {
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f); rotationZ = swing()
            val t = turned(); rotationY = if (t < 0.5f) 180f * t else 180f * t - 180f; cameraDistance = 18f
        }, horizontalAlignment = Alignment.CenterHorizontally) {
            val paper = Ui.c.surface; val hole = Ui.dye.cloth
            androidx.compose.foundation.Canvas(Modifier.size(300.dp, 76.dp)) {
                cord(androidx.compose.ui.graphics.Path().apply { moveTo(center.x - 9.dp.toPx(), 0f); quadraticTo(center.x - 7.dp.toPx(), 40.dp.toPx(), center.x, 64.dp.toPx()) }, androidx.compose.ui.graphics.Color(0xFFF8F6F1), 4.dp.toPx(), false)
                // The top of the tag, with its corners cut and a hole for the string.
                val y = 46.dp.toPx(); val cut = 26.dp.toPx()
                drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(0f, size.height); lineTo(0f, y + cut); lineTo(cut, y); lineTo(size.width - cut, y); lineTo(size.width, y + cut); lineTo(size.width, size.height); close() }, paper)
                drawCircle(hole, 7.dp.toPx(), androidx.compose.ui.geometry.Offset(center.x, 64.dp.toPx()))
                cord(androidx.compose.ui.graphics.Path().apply { moveTo(center.x, 64.dp.toPx()); quadraticTo(center.x + 8.dp.toPx(), 40.dp.toPx(), center.x + 9.dp.toPx(), 0f) }, androidx.compose.ui.graphics.Color(0xFFF8F6F1), 4.dp.toPx(), false)
            }
            Column(Modifier.width(300.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(bottomStart = 26.dp, bottomEnd = 26.dp)).background(Ui.c.surface).padding(start = 20.dp, end = 20.dp, bottom = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) { if (over && back != null) back() else front() }
        }
    }
}

/** A code that connects one person: a tag on a string. Made fresh each time, so that an old picture of it is worthless. */
@Composable
fun InvitePage() {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    var error by remember { mutableStateOf<String?>(null) }
    var again by remember { mutableStateOf(0) }
    val me by a.engine.me.collectAsStateWithLifecycle()
    val code by produceState<Invite?>(null, again) { value = null; error = null; try { value = a.engine.account.friendCode(false) } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (x: Exception) { error = explain(x) } }
    val x = code
    val swing = rememberSwing(again)
    Private()
    // On a low screen, or with large letters, what is done with the code stays below the page: it lay under the edge, and nothing said that there was more.
    val near = androidx.compose.ui.platform.LocalDensity.current
    val high = with(near) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp() / fontScale.coerceIn(1f, 1.35f) }
    val low = high < 780.dp
    val brand = stringResource(R.string.app_name)
    val link: @Composable (Modifier) -> Unit = { m -> Button("Send as a link", m, icon = R.drawable.ic_share, enabled = x != null) { x?.let { c.pass(invitation(it, brand), "Send the link with") } } }
    val others: @Composable () -> Unit = {
        Button("Copy", kind = Btn.TEXT, enabled = x != null) { x?.let { copy(c, it.web(), true); a.say("Copied. Send it only to the person it is for.") } }
        Button("New code", kind = Btn.TEXT) { again++ }
    }
    val side = if (low) 200.dp else 248.dp
    Dyed(me?.id.orEmpty()) { Column(Modifier.fillMaxSize()) {
        TopBar("Your invitation", { nav.back() }) { IconBtn(R.drawable.ic_qr_code_scanner, "Scan a code") { nav.go(Page.Scan(Scan.INVITE)) } }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).then(if (low) Modifier else Modifier.safeBottom()), horizontalAlignment = Alignment.CenterHorizontally) {
            HungTag({ swing.value }) {
                Box(Modifier.size(side).semantics { if (x != null) contentDescription = "Invitation code from ${me?.name}" }, Alignment.Center) {
                    if (x != null) Qr(x.link(BuildConfig.SCHEME), Modifier.fillMaxSize(), "Invitation code")
                    else if (error != null) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) { Say(error!!, Type.body, align = TextAlign.Center); Button("Try again", kind = Btn.TONAL, small = true) { again++ } }
                    else Spinner(36.dp)
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    me?.let { m -> Avatar(m.id, m.name, m.picture, 44.dp); Column(Modifier.weight(1f)) { Say(m.name, Type.titleSmall, lines = 1); Say("@${m.handle}", Type.bodySmall, color = Ui.c.text2, lines = 1) } }
                }
            }
            Column(Modifier.widthIn(max = 480.dp).padding(horizontal = 24.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Say("Good for one person, for 7 days. They install the app, scan this or open the link, and you are connected.", Type.body, Modifier.padding(bottom = 16.dp), Ui.c.text2, align = TextAlign.Center)
                if (!low) { link(Modifier); Row { others() } }
                Say("Whoever has the code can connect with you. In person is safest: then the safety code counts as checked.", Type.bodySmall, Modifier.padding(vertical = 8.dp), Ui.c.text2, align = TextAlign.Center)
            }
        }
        if (low) Column(Modifier.fillMaxWidth().background(Ui.c.bg).safeBottom().padding(horizontal = 24.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (high < 440.dp && near.fontScale < 1.3f) Row(verticalAlignment = Alignment.CenterVertically) { link(Modifier.weight(1f)); others() }
            else { link(Modifier); FlowRow(horizontalArrangement = Arrangement.Center) { others() } } // with the largest letters one stands below the other
        }
    } }
}

@Composable
fun ScanPage(what: Int) {
    val nav = LocalNav.current
    var note by remember { mutableStateOf<String?>(null) }
    var got by remember { mutableStateOf<Invite?>(null) }
    var paste by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        TopBar("Scan a code", { nav.back() }, soft = false) { Button("Paste a link", kind = Btn.TEXT, small = true) { paste = true } }
        CodeScanner("To read an invitation. The camera is used only while this screen is open.", Modifier.weight(1f).safeBottom(), got == null, note) { t -> note = null; got = Invite.parse(t, BuildConfig.SCHEME) ?: run { note = if (what == Scan.INVITE && t.startsWith("${BuildConfig.SCHEME}://link")) "This code links a device. Use it on the new phone, not here." else "That is not an invitation."; null } }
    }
    if (paste) Sheet({ paste = false }) {
        var t by rememberSaveable { mutableStateOf("") }
        Column(Modifier.padding(horizontal = 20.dp).imePadding(), Arrangement.spacedBy(12.dp)) { Say("Paste the link", Type.title); Field(t, { t = it.trim() }, "", hint = "https://…", single = false, lines = 4); Button("Continue", enabled = t.isNotEmpty()) { paste = false; got = Invite.parse(t, BuildConfig.SCHEME); if (got == null) note = "That is not an invitation, or it is damaged." } }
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
        val group = invite.group
        if (who == null) { Say("This invitation is for a new account", Type.title, align = TextAlign.Center); Say("You already have one on this phone. Pass the invitation on to the person it is for.", color = Ui.c.text2, align = TextAlign.Center) }
        else if (who == me?.id) Say("This is your own invitation. Somebody else has to scan it.", Type.title, align = TextAlign.Center)
        else if (!same) { Say("This invitation is for another version of the app", Type.title, align = TextAlign.Center); Say("${invite.who.ifEmpty { "This person" }} uses a different service, so you cannot reach each other. Install the same app on both phones.", color = Ui.c.text2, align = TextAlign.Center); Button("Show my invitation") { onClose(); nav.go(Page.Invite()) } }
        else if (group != null) {
            Avatar(group, invite.title, null, 72.dp, group = true)
            Say(invite.title.ifEmpty { "A group" }, Type.headline, align = TextAlign.Center)
            Say("${invite.who.ifEmpty { "An admin" }} invites you to this group. You are in once an admin lets you in.", color = Ui.c.text2, align = TextAlign.Center)
            Button("Ask to join", busy = busy) { if (busy) return@Button; busy = true; a.run { try { engine.joins.ask(invite); onClose(); nav.home(); nav.tab = Spot.CHATS; say("Asked. The group appears in your chats once an admin lets you in.") } finally { busy = false } } }
        }
        else {
            // Two people, two threads: the ends reach for each other, and are tied when you say yes.
            androidx.compose.runtime.CompositionLocalProvider(LocalLooks provides LocalLooks.current.meeting(who, invite.mark)) { TwoThreads({ Avatar(who, invite.who, null, 72.dp) }, { me?.let { Avatar(it.id, it.name, it.picture, 72.dp) } }, dyeOf(who).solid, dyeOf(me?.id.orEmpty()).solid, busy) }
            Say(invite.who.ifEmpty { "Somebody" }, Type.headline, align = TextAlign.Center)
            Say("wants to connect with you", color = Ui.c.text2)
            Button("Connect", busy = busy) { if (busy) return@Button; busy = true; a.run { try { chats.ask(who, invite.who, key = invite.key, secret = invite.secret, scanned = scanned, mark = invite.mark); onClose(); nav.home(); nav.tab = Spot.CHATS; me?.let { nav.met = Met(who, it.id, invite.who, it.name, null, it.picture) }; say("Connected as soon as ${invite.who.ifEmpty { "the other phone" }} is online.") } finally { busy = false } } }
        }
        Button("Close", kind = Btn.TEXT, onClick = onClose)
    }
}

/** People who asked to connect. */
/** Words without an edge of their own: where they begin a line, they stand under what begins the line above, not [inset] further in. */
private fun Modifier.flushFirst(inset: androidx.compose.ui.unit.Dp) = layout { m, k ->
    val p = m.measure(k)
    layout(p.width, p.height) { p.place(if ((coordinates?.positionInParent()?.x ?: 1f) < 1f) -inset.roundToPx() else 0, 0) }
}

@Composable
fun AskedPage() {
    val a = LocalActs.current
    val nav = LocalNav.current
    val asking by remember { a.dao.bondFlow(Bond.ASKING) }.collectAsStateWithLifecycle(null)
    val asked by remember { a.dao.bondFlow(Bond.ASKED) }.collectAsStateWithLifecycle(emptyList())
    val me by a.engine.me.collectAsStateWithLifecycle()
    Hall("Requests", R.drawable.ic_person_add, placeDye(Spot.CHATS), { nav.back() }) {
        if (asking?.isEmpty() == true && asked.isEmpty()) Empty("No requests", "When somebody finds your handle and asks to connect, it appears here.", Modifier.padding(top = HEM_ROOM), scene = Bare.ENDS)
        else LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = HEM_ROOM - 8.dp, bottom = 24.dp)) {
            items(asking.orEmpty(), { it.id }) { p -> Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                var yes by remember { mutableStateOf(false) }
                Reaching(p, yes) { nav.go(Page.Info(p.id)) }
                if (p.hello.isNotBlank()) Say("\u201c${p.hello}\u201d", Type.body, Modifier.padding(start = 24.dp, end = 16.dp, top = 4.dp))
                FlowRow(Modifier.padding(start = 24.dp, end = 16.dp, top = 10.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(8.dp)) { Button("Accept", small = true) { yes = true; a.run({ me?.let { nav.met = Met(p.id, it.id, p.shown, it.name, p.avatar, it.picture) } }) { chats.answer(p.id, true) } }; Button("Decline", kind = Btn.TONAL, small = true) { a.run { chats.answer(p.id, false) } }; Button("Block", Modifier.flushFirst(14.dp), kind = Btn.TEXT, small = true) { a.run { chats.block(p.id, true) } } }
            } }
            if (asked.isNotEmpty()) { item { Section("Waiting for their answer") }; items(asked, { it.id }) { p -> Box(Modifier.reachingOut(me?.id.orEmpty())) { PersonRow(p, { Button("Take back", kind = Btn.TEXT, small = true) { a.run { chats.remove(p.id) } } }) { nav.go(Page.Info(p.id)) } } } }
        }
    }
}

/**
 * Somebody who asks to connect: their thread comes in from the left edge as in the list of calls, dashed, because it holds nothing yet, and ends in an open
 * loop at their face. [tied]: this person said yes, and it is pulled tight.
 */
@Composable
private fun Reaching(p: Contact, tied: Boolean, onClick: () -> Unit) {
    val dye = dyeOf(p.id).solid; val ground = Ui.c.bg
    val k by animateFloatAsState(if (tied) 1f else 0f, if (Ui.still) snap() else tween(260, easing = Film.enter), label = "tied")
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).drawBehind {
        val u = 1.dp.toPx(); val m = size.height / 2; val e = 66 * u // where the loop lies, beside the face
        val sag = 1 - k
        val way = Path().apply { moveTo(-4 * u, m - 16 * u * sag); cubicTo(18 * u, m - 20 * u * sag, 30 * u, m + 16 * u * sag, e - 20 * u * sag, m + 10 * u * sag) }
        if (k < 1f) {
            drawPath(way, dye, 1 - k, Stroke(3 * u, cap = StrokeCap.Round, pathEffect = future()))
            val loop = Path().apply { moveTo(e - 20 * u, m + 10 * u); cubicTo(e - 6 * u, m + 8 * u, e + 3 * u, m - 2 * u, e - 4 * u, m - 9 * u); cubicTo(e - 11 * u, m - 14 * u, e - 19 * u, m - 5 * u, e - 11 * u, m + 1 * u); cubicTo(e - 7 * u, m + 4 * u, e - 2 * u, m + 6 * u, e + 3 * u, m + 6 * u) }
            drawPath(loop, dye, 1 - k, Stroke(3 * u, cap = StrokeCap.Round))
        }
        if (k > 0f) { drawPath(way, dye, k, Stroke(4 * u, cap = StrokeCap.Round)); knot(Offset(e, m), dye, ground, 5.5f * u * k) }
    }.padding(start = 74.dp, end = 16.dp, top = 9.dp, bottom = 9.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Avatar(p.id, p.shown, p.avatar, 52.dp)
        Column(Modifier.weight(1f)) {
            Say(p.shown, Type.titleSmall, lines = 2)
            val under = listOf(p.labels, if (p.handle.isEmpty()) "" else "@${p.handle}").filter { it.isNotBlank() }.joinToString(" · ")
            if (under.isNotEmpty()) Say(under, Type.bodySmall, color = Ui.c.text2, lines = 1)
        }
    }
}

/** Below somebody I have asked: my own thread goes out to the right, dashed, and ends open. */
@Composable
private fun Modifier.reachingOut(me: String): Modifier {
    val dye = dyeOf(me).solid
    return padding(bottom = 4.dp).drawBehind {
        val u = 1.dp.toPx(); val y = size.height - 3 * u; val e = size.width - 40 * u
        drawPath(Path().apply { moveTo(16 * u, y - 5 * u); cubicTo(26 * u, y + 2 * u, 40 * u, y, 60 * u, y); lineTo(e, y) }, dye, style = Stroke(3 * u, cap = StrokeCap.Round, pathEffect = future()))
        drawPath(Path().apply { moveTo(e + 4 * u, y); cubicTo(e + 16 * u, y, e + 24 * u, y - 8 * u, e + 17 * u, y - 13 * u); cubicTo(e + 9 * u, y - 17 * u, e + 3 * u, y - 9 * u, e + 9 * u, y - 4 * u) }, dye, style = Stroke(3 * u, cap = StrokeCap.Round))
    }.padding(bottom = 10.dp)
}

/** What "Send as a link" hands to the other apps: a sentence and an https link that can be tapped anywhere. */
fun invitation(i: Invite, app: String): Intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, i.message(app))
