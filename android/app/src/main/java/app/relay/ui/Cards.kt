package app.relay.ui

import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.tween
import kotlinx.serialization.builtins.nullable
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Bond
import app.relay.core.Content
import app.relay.core.Meet
import app.relay.core.MessageItem
import app.relay.core.PersonCard
import app.relay.core.Reminder
import app.relay.core.json
import app.relay.core.unb64
import app.relay.work.Timers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextOverflow

// ---- somebody to write or call

/** Where the app may not read the address book, Android gives it one row, the one the person taps, and nothing else. */
internal suspend fun picked(c: Context, u: Uri): PersonCard? = withContext(Dispatchers.IO) {
    runCatching {
        c.contentResolver.query(u, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use {
            if (it.moveToFirst()) PersonCard(it.getString(0).orEmpty().take(80), listOfNotNull(it.getString(1)?.take(40))) else null
        }
    }.getOrNull()
}

@Composable
fun GiveCardPage(chat: String) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val kept = rememberKept("card/$chat", PersonCard.serializer().nullable) { null } // what is being filled in waits through the lock
    var card by kept::value
    var busy by remember { mutableStateOf(false) }
    val everyone by remember { a.dao.everyoneFlow() }.collectAsStateWithLifecycle(null)
    val book = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> a.graph.lock.returned(r.data?.data != null); r.data?.data?.let { u -> scope.launch { card = picked(c, u) ?: return@launch a.say("This entry could not be read. Type it in instead.") } } }
    var own by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) } // our own list of the phone's address book
    val open = rememberBook({ own = true }) {
        a.graph.lock.trip(); try { book.launch(Intent(Intent.ACTION_PICK).setType(ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE)) } catch (_: ActivityNotFoundException) { a.graph.lock.stayed(); a.say("This phone has no address book app. Type it in instead.") }
    }
    fun back() { if (card != null) card = null else if (own) own = false else nav.back() }
    androidx.activity.compose.BackHandler(card != null || own) { back() }
    val k = card
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(if (k != null) "Check before sending" else if (own) "Your address book" else "Share a contact", { back() })
        if (k != null) return@Column CardForm(k, { card = it }, busy) { done -> if (!busy) { busy = true; a.run({ kept.done(); nav.done(Page.GiveCard(chat)) }) { try { chats.sendCard(chat, done) } catch (x: Throwable) { busy = false; throw x } } } } // sent: the key stays shut while the page goes
        if (own) return@Column BookList(Modifier.weight(1f)) { name, number -> card = PersonCard(name, listOf(number)) }
        val all = everyone ?: return@Column Skeleton()
        val friends = all.filter { it.bond == Bond.FRIEND && it.id != chat }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (friends.isEmpty()) item { BareSign(Bare.MEET, Modifier.fillMaxWidth().height(150.dp)) }
            item { Card { Item("From your address book", "You choose one number. Nothing else of it leaves this phone.", R.drawable.ic_person) { open()
            }; Line(); Item("Type it in", "A name with a number or an email address", R.drawable.ic_edit) { card = PersonCard("", listOf("")) } } }
            if (friends.isNotEmpty()) item { Section("People you know") }
            items(friends, { it.id }) { p -> PersonRow(p) { a.run { val x = chats.cardOf(p.id); card = x } } }
        }
    }
}

@Composable
private fun CardForm(k: PersonCard, onChange: (PersonCard) -> Unit, busy: Boolean, onSend: (PersonCard) -> Unit) {
    val name = k.name
    val phone = k.phones.firstOrNull().orEmpty()
    val mail = k.mails.firstOrNull().orEmpty()
    val done = PersonCard(name.trim(), listOf(phone.trim()).filter { it.isNotEmpty() }, listOf(mail.trim()).filter { it.isNotEmpty() }, k.person)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).oneColumn().padding(20.dp), Arrangement.spacedBy(14.dp)) {
        if (k.person != null) Say("They can connect with @${k.person!!.handle} straight from your message. Ask first if you are not sure that is welcome.", Type.bodySmall, color = Ui.c.text2)
        Field(name, { onChange(k.copy(name = it.take(80))) }, "Name")
        Field(phone, { onChange(k.copy(phones = listOf(it.take(40)))) }, "Phone number", keyboard = KeyboardOptions(keyboardType = KeyboardType.Phone))
        Field(mail, { onChange(k.copy(mails = listOf(it.take(120)))) }, "Email", keyboard = KeyboardOptions(keyboardType = KeyboardType.Email))
        Button("Send", Modifier.fillMaxWidth(), enabled = done.name.isNotEmpty() && (done.phones.isNotEmpty() || done.mails.isNotEmpty() || done.person != null), busy = busy) { onSend(done) }
    }
}

private fun open(c: Context, i: Intent) = runCatching { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CardPiece(x: MessageItem, t: Thread, meta: @Composable () -> Unit) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val k = remember(x.message.extra) { json.decodeFromString(Content.serializer(), x.message.extra) as PersonCard }
    val mine = x.message.mine
    val quiet = if (mine) Ui.c.bubbleOutMeta else Ui.c.text2
    val strong = if (mine) Ui.c.onInk else Ui.c.ink
    val known by remember(k) { a.dao.everyoneFlow() }.collectAsStateWithLifecycle(emptyList())
    var use by remember { mutableStateOf<Pair<String, Boolean>?>(null) } // a number or an address, and whether it is a number
    val person = k.person
    Column(Modifier.asCard().padding(12.dp), Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(person?.id ?: k.name, k.name, known.find { it.id == person?.id }?.avatar, 48.dp)
            Column(Modifier.weight(1f)) { Say(k.name, Type.titleSmall, lines = 2); Say(person?.let { "@${it.handle}" } ?: "Contact", Type.bodySmall, color = quiet, lines = 1) }
        }
        (k.phones.map { it to true } + k.mails.map { it to false }).forEach { v ->
            Row(Modifier.fillMaxWidth().clip(Shape.s).clickable { use = v }.heightIn(min = 40.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Glyph(if (v.second) R.drawable.ic_call else R.drawable.ic_link, size = 18.dp, tint = quiet); Say(v.first, Type.body, lines = 1) }
        }
        Timed(meta) { FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            @Composable fun act(text: String, go: () -> Unit) = Text(text, Modifier.clip(Shape.s).clickable(onClick = go).padding(vertical = 10.dp), color = strong, style = Type.label)
            if (person != null && person.id != t.me) when (known.find { it.id == person.id }?.bond) {
                Bond.FRIEND -> act("Message") { a.run { chats.change(person.id) { it }; nav.talk(person.id) } } // also when the chat with them was deleted
                Bond.ASKED -> Say("Asked to connect", Type.label, color = quiet)
                Bond.BLOCKED -> Say("Blocked", Type.label, color = quiet)
                else -> act("Connect") { a.run { chats.ask(person.id, person.name, person.handle, person.key.takeIf { it.isNotEmpty() }?.let { app.relay.core.Crypto.fingerprint(it.unb64()) }); say("${k.name} now has your request.") } }
            }
            if (k.phones.isNotEmpty() || k.mails.isNotEmpty()) act("Save") {
                val i = Intent(ContactsContract.Intents.Insert.ACTION).setType(ContactsContract.RawContacts.CONTENT_TYPE).putExtra(ContactsContract.Intents.Insert.NAME, k.name)
                k.phones.firstOrNull()?.let { i.putExtra(ContactsContract.Intents.Insert.PHONE, it) }; k.mails.firstOrNull()?.let { i.putExtra(ContactsContract.Intents.Insert.EMAIL, it) }
                if (!open(c, i)) a.say("This phone has no address book app.")
            }
        } }
    }
    use?.let { (v, phone) -> Sheet({ use = null }) {
        Say(v, Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        fun go(i: Intent) { use = null; if (!open(c, i)) a.say("No app on this phone can do that.") }
        if (phone) { Item("Call with the phone app", null, R.drawable.ic_call) { go(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", v, null))) }; Item("Text message", null, R.drawable.ic_chat_bubble) { go(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", v, null))) } }
        else Item("Write an email", null, R.drawable.ic_edit) { go(Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", v, null))) }
        Item("Copy", null, R.drawable.ic_content_copy) { use = null; copy(c, v) }
    } }
}

// ---- something to meet for

private val LENGTHS = listOf("No end" to 0L, "1 hour" to 1L, "2 hours" to 2L, "3 hours" to 3L, "All evening" to 5L)

/** In two hours; in the evening and at night the next morning at ten. */
internal fun nextGoodHour(now: Long = System.currentTimeMillis()): Long = Calendar.getInstance().apply {
    timeInMillis = now; add(Calendar.HOUR_OF_DAY, 2)
    set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    val hour = get(Calendar.HOUR_OF_DAY)
    if (hour > 21) add(Calendar.DATE, 1)
    if (hour !in 8..21) set(Calendar.HOUR_OF_DAY, 10)
}.timeInMillis

/** A leaf that was torn off: its upper edge is ragged. */
private val Ripped = GenericShape { s, _ ->
    val d = s.width / 52f; val r = 9 * d
    moveTo(0f, 7 * d); lineTo(5 * d, 10 * d); lineTo(11 * d, 6.5f * d); lineTo(16 * d, 9 * d); lineTo(24 * d, 4 * d); lineTo(29 * d, 7.5f * d); lineTo(36 * d, 3 * d); lineTo(41 * d, 6 * d); lineTo(47 * d, 1.5f * d); lineTo(s.width, 4 * d)
    lineTo(s.width, s.height - r); quadraticTo(s.width, s.height, s.width - r, s.height); lineTo(r, s.height); quadraticTo(0f, s.height, 0f, s.height - r); close()
}

/** The leaf of a calendar on which an event stands, in the form as in the chat. Another day is another leaf: the old one goes up and away. [gone]: the day is over, the leaf is torn off. */
@Composable
private fun DayLeaf(at: Long, ink: Color, gone: Boolean = false) {
    val still = Ui.still
    androidx.compose.animation.AnimatedContent(worded(at, "d") to worded(at, "MMM"), Modifier.clip(if (gone) Ripped else Shape.s).background(ink.copy(alpha = if (gone) 0.10f else 0.14f)), transitionSpec = {
        if (still) androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
        else (slideInVertically(tween(260, easing = Film.glide)) { it / 3 } + fadeIn(tween(200))) togetherWith (slideOutVertically(tween(200)) { -it } + fadeOut(tween(160)))
    }, label = "leaf") { (day, month) ->
        Column(Modifier.width(52.dp).padding(top = if (gone) 10.dp else 6.dp, bottom = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Say(day, Type.headline, color = ink)
            Say(month, Type.captionBold, color = ink)
        }
    }
}

/**
 * What everybody sees of an event: its leaf, what it is, when and where, the map and the note. In the chat and, while it is written, in the form.
 * [onTime]: in the form a touch on the leaf and its words chooses the time. [small]: only the leaf and the title, beside a keyboard.
 */
@Composable
private fun MeetFace(m: Meet, mine: Boolean, gone: Boolean, onTime: (() -> Unit)? = null, small: Boolean = false, onMap: (() -> Unit)? = null) {
    val c = LocalContext.current
    val quiet = if (mine) Ui.c.bubbleOutMeta else Ui.c.text2
    val strong = if (mine) Ui.c.onBubbleOut else Ui.c.ink
    Row(if (onTime == null) Modifier else Modifier.fillMaxWidth().clip(Shape.s).clickable(onClickLabel = "Choose the time", onClick = onTime), Arrangement.spacedBy(12.dp), if (small) Alignment.CenterVertically else Alignment.Top) {
        DayLeaf(m.from, if (gone) quiet else strong, gone)
        Column(Modifier.weight(1f)) {
            if (m.title.isBlank()) Say("Your event", Type.titleSmall, color = quiet)
            else Text(m.title, maxLines = if (small) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis, style = Type.titleSmall.copy(textDecoration = if (m.off) TextDecoration.LineThrough else null))
            if (small) return@Column
            Say(if (m.off) "Called off" else dayAndTime(c, m.from) + if (m.to > 0) " \u2013 ${clock(c, m.to)}" else "", Type.bodySmall, color = if (m.off && !mine) Ui.c.danger else quiet)
            if (onTime != null) Say("Tap to change the time", Type.caption, color = quiet)
            if (m.where.isNotBlank()) Say(m.where, Type.bodySmall, color = quiet, lines = 2)
        }
    }
    if (small) return
    m.place?.let { p -> MapPicture(p, Modifier.fillMaxWidth().heightIn(min = 110.dp, max = 110.dp).clip(Shape.s)) { onMap?.invoke() } }
    if (m.note.isNotBlank()) Say(m.note, Type.bodySmall.written(), lines = if (onTime != null) 3 else Int.MAX_VALUE)
}

/** Who comes, on one thread: a tied knot for those who said so, an open one for those who say perhaps. It lies in a bubble, so its colours are the bubble's. */
@Composable
private fun Comers(who: List<OnThread>, dye: Color, ground: Color, quiet: Color, said: String, onAll: () -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth().height(52.dp).clip(Shape.s).clickable(role = Role.Button, onClickLabel = "All answers", onClick = onAll).clearAndSetSemantics { contentDescription = said; role = Role.Button; onClick("All answers") { onAll(); true } }) {
    val step = 46.dp; val room = (maxWidth / step).toInt().coerceAtLeast(1)
    val shown = if (who.size > room) who.take(room - 1) else who
    val far = shown.indexOfLast { it.tied } // whole as far as somebody is sure to come, dashed from there
    Canvas(Modifier.matchParentSize()) {
        val y = 7.dp.toPx(); val x = if (far < 0) 0f else (step * far + 20.dp).toPx()
        if (far >= 0) thread(Offset(1.dp.toPx(), y), Offset(x, y), dye, 2.8.dp.toPx())
        if (far < shown.lastIndex || shown.size < who.size) thread(Offset(x, y), Offset((step * shown.lastIndex + 20.dp).toPx() + if (shown.size < who.size) step.toPx() else 0f, y), dye, 2.dp.toPx(), effect = future())
        shown.forEachIndexed { i, o -> knot(Offset((step * i + 20.dp).toPx(), y), dye, ground, 4.5.dp.toPx(), !o.tied, 2.dp.toPx()) }
    }
    shown.forEachIndexed { i, o -> Avatar(o.id, o.name, o.picture, 36.dp, Modifier.offset(step * i + 2.dp, 15.dp)) }
    if (shown.size < who.size) Box(Modifier.offset(step * shown.size, 15.dp).size(40.dp, 36.dp), Alignment.Center) { Whole("+${who.size - shown.size}", Type.label, color = quiet) }
}

/** A new event, or a change to one of mine. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MeetingPage(chat: String, guid: String?) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    // Read once: an event deleted meanwhile (also from another phone) says so and closes, instead of waiting for ever.
    val old by produceState<Pair<Boolean, Meet?>>(Pair(guid == null, null), guid) { if (guid != null) value = true to a.engine.tx { message(guid) }?.takeIf { !it.deleted }?.let { runCatching { json.decodeFromString(Content.serializer(), it.extra) as? Meet }.getOrNull() } }
    if (guid != null && !old.first) return Column(Modifier.fillMaxSize()) { TopBar("Change the event", { nav.back() }); Skeleton(3) }
    val o = old.second
    if (guid != null && o == null) { LaunchedEffect(Unit) { a.say("This event is not there any more."); nav.back() }; return }
    val kept = rememberKept("meet/$chat/${guid.orEmpty()}", MeetDraft.serializer()) {
        MeetDraft(Meet(o?.title.orEmpty(), o?.from ?: nextGoodHour(), 0, o?.where.orEmpty(), o?.note.orEmpty(), o?.place), o?.takeIf { it.to > 0 }?.let { (it.to - it.from) / 3_600_000 } ?: 0)
    }
    fun change(f: (MeetDraft) -> MeetDraft) { kept.value = f(kept.value) }
    var busy by remember { mutableStateOf(false) }
    fun once(block: suspend Acts.() -> Unit) { if (!busy) { busy = true; a.run({ nav.done(Page.Meeting(chat, guid)) }) { try { block() } catch (x: Throwable) { busy = false; throw x } } } }
    var timing by rememberSaveable { mutableStateOf(false) }
    val title = kept.value.m.title; val from = kept.value.m.from; val last = kept.value.last; val where = kept.value.m.where; val note = kept.value.m.note; val place = kept.value.m.place
    if (kept.value.map) return PlacePicker("Where is it?", place, { change { it.copy(map = false) } }, "Use this point") { p -> change { d -> d.copy(m = d.m.copy(place = p, where = d.m.where.ifBlank { p.label }), map = false) } }
    // On top stands what the others will get, filled in while one writes. Beside the keyboard only its leaf and its title have room; lying down it moves with the page.
    val typing = WindowInsets.isImeVisible
    val low = with(LocalDensity.current) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp() } < 480.dp
    @Composable fun card(small: Boolean) = Tint(Ui.c.onBubbleOut) {
        Column(Modifier.widthIn(max = 312.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp, 6.dp, 20.dp, 20.dp)).background(Ui.c.bubbleOut).testTag("event-card").padding(if (small) 8.dp else 12.dp), Arrangement.spacedBy(10.dp)) {
            MeetFace(Meet(title.trim(), from, if (last > 0) from + last * 3_600_000 else 0, where.trim(), note.trim(), place), true, false, { timing = true }, small) { change { it.copy(map = true) } }
        }
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(if (o == null) "New event" else "Change the event", { nav.back() })
        if (typing && !low) Box(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 6.dp), Alignment.CenterEnd) { card(true) } // below where the bar fades out
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp, if (typing && !low) 8.dp else 14.dp, 20.dp, 20.dp), Arrangement.spacedBy(14.dp)) {
            if (!typing || low) Box(Modifier.fillMaxWidth(), Alignment.CenterEnd) { card(typing) }
            Field(title, { t -> change { it.copy(m = it.m.copy(title = t.take(120))) } }, "What is it?", hint = "Dinner, match, call with everyone…")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { LENGTHS.forEach { (n, h) -> Chip(n, last == h) { change { it.copy(last = h) } } } }
            Field(where, { t -> change { it.copy(m = it.m.copy(where = t.take(120))) } }, "Where?", hint = "A place or a link")
            Item(if (place == null) "Add a point on the map" else "Point on the map added", if (place == null) null else "Tap to move it", R.drawable.ic_map, Modifier.clip(Shape.m).background(Ui.c.surface), end = if (place == null) null else { { IconBtn(R.drawable.ic_close, "Take the point away") { change { it.copy(m = it.m.copy(place = null)) } } } }) { change { it.copy(map = true) } }
            Field(note, { t -> change { it.copy(m = it.m.copy(note = t.take(500))) } }, "Anything to know?", hint = "What to bring, how to get there…", single = false, lines = 5)
            val good = title.isNotBlank() && from > System.currentTimeMillis()
            if (!good && title.isNotBlank()) Say("Choose a time that is still to come.", Type.bodySmall, color = Ui.c.danger)
            Button(if (o == null) "Send to the chat" else "Save the change", Modifier.fillMaxWidth(), enabled = good, busy = busy) {
                val m = Meet(title.trim(), from, if (last > 0) from + last * 3_600_000 else 0, where.trim(), note.trim(), place)
                once { if (guid == null) chats.sendMeet(chat, m) else engine.tx { message(guid) }?.takeIf { !it.deleted }?.let { chats.changeMeet(it, m) } ?: say("This event is not there any more.") }
            }
            if (o != null && !o.off) Button("Call it off", Modifier.fillMaxWidth(), Btn.DANGER, busy = busy) { once { engine.tx { message(guid!!) }?.takeIf { !it.deleted }?.let { chats.changeMeet(it, o.copy(off = true)) } ?: say("This event is not there any more.") } }
        }
    }
    if (timing) WhenSheet("When is it?", from, { timing = false }) { t -> change { it.copy(m = it.m.copy(from = t)) } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MeetPiece(x: MessageItem, t: Thread, meta: @Composable () -> Unit) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val m = remember(x.message.extra) { json.decodeFromString(Content.serializer(), x.message.extra) as Meet }
    val mine = x.message.mine
    val quiet = if (mine) Ui.c.bubbleOutMeta else Ui.c.text2
    val strong = if (mine) Ui.c.onInk else Ui.c.ink
    val said = x.ballots.associate { it.who to it.picks.toIntOrNull() }
    val my = said[t.me]
    var who by remember { mutableStateOf(false) }
    val over = maxOf(m.to, m.from + 3_600_000) < System.currentTimeMillis()
    Column(Modifier.asCard().padding(12.dp), Arrangement.spacedBy(10.dp)) {
        MeetFace(m, mine, over || m.off) { nav.go(Page.SeePlace(x.message.guid)) }
        val coming = said.filterValues { it == 0 }.keys; val perhaps = said.filterValues { it == 1 }.keys
        if (!m.off && coming.size + perhaps.size > 0) Comers(
            (coming.map { it to true } + perhaps.map { it to false }).map { (id, sure) -> OnThread(id, t.name(id), t.picture(id), sure) }, if (mine) dyeOnBubble() else Ui.dye.solid, if (mine) Ui.c.bubbleOut else if (t.group) dyeOf(x.message.sender).tint else Ui.dye.tint, quiet,
            listOf((if (over) "Came: " else "Coming: ") to coming, "Perhaps: " to perhaps).filter { it.second.isNotEmpty() }.joinToString(". ") { (w, all) -> w + all.joinToString { t.name(it) } },
        ) { who = true }
        if (!m.off && !over) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Coming", "Perhaps", "Cannot").forEachIndexed { i, w ->
                val n = said.values.count { it == i }
                Row(Modifier.clip(Shape.full).background(if (my == i) strong else strong.copy(alpha = 0.12f)).clickable { a.run { chats.vote(x.message, listOf(i)) } }.semantics { stateDescription = if (my == i) "Your answer" else "" }.padding(horizontal = 12.dp, vertical = 9.dp), Arrangement.spacedBy(6.dp)) {
                    val ink = if (my == i) (if (mine) Ui.c.ink else Ui.c.onInk) else if (mine) Ui.c.onInk else Ui.c.text
                    Text(w, color = ink, style = Type.label); if (n > 0) Text("$n", color = ink, style = Type.label)
                }
            }
        }
        Timed(meta) { FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            @Composable fun act(text: String, go: () -> Unit) = Text(text, Modifier.clip(Shape.s).clickable(onClick = go).padding(vertical = 8.dp), color = strong, style = Type.label)
            if (!m.off && !over) { act("Remind me") { who = false; val at = maxOf(m.from - 3_600_000, System.currentTimeMillis() + 60_000)
                a.run { engine.tx { val had = remindersOf(x.message.guid).firstOrNull(); put(had?.copy(at = at, text = m.title, missed = 0) ?: Reminder(text = m.title, at = at, chat = x.message.chat, message = x.message.guid)) }; Timers.plan(c, engine); say("Reminder set for ${dayAndTimeIn(c, at)}.") } } }
            if (said.isNotEmpty()) act("Answers") { who = true }
        } }
    }
    if (who) Sheet({ who = false }) {
        Say(m.title, Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        said.entries.sortedBy { it.value ?: 9 }.forEach { (id, v) -> Item(t.name(id), listOf("Coming", "Perhaps", "Cannot come").getOrNull(v ?: -1) ?: "No answer", end = { Avatar(id, t.name(id), t.picture(id), 36.dp) }) }
        if (!m.off) Item("Add to the phone's calendar", null, R.drawable.ic_open_in_new) {
            who = false
            val i = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, m.from).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, if (m.to > 0) m.to else m.from + 3_600_000)
                .putExtra(CalendarContract.Events.TITLE, m.title).putExtra(CalendarContract.Events.EVENT_LOCATION, m.where).putExtra(CalendarContract.Events.DESCRIPTION, m.note)
            if (!open(c, i)) a.say("This phone has no calendar app.")
        }
        if (mine && !m.off && !over) Item("Change or call off", null, R.drawable.ic_edit) { who = false; nav.go(Page.Meeting(x.message.chat, x.message.guid)) }
    }
}

/** How old the last position of a live share is, when it is old enough to say; null while it is fresh. */
fun placeAge(now: Long, moved: Long): String? {
    val min = (now - moved) / 60_000
    return when { now <= 0 || min < 2 -> null; min < 60 -> "Last position $min minutes ago"; else -> "Last position ${min / 60} h ago" }
}

/** An event being written or changed, and whether the map is open: it waits through the lock and turning the phone. */
@kotlinx.serialization.Serializable internal data class MeetDraft(val m: Meet, val last: Long = 0, val map: Boolean = false)
