package app.relay.ui

import android.text.format.DateFormat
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import app.relay.R
import app.relay.core.Answer
import app.relay.core.ChatKind
import app.relay.core.ListRow
import app.relay.core.Nudge
import app.relay.core.NudgeSeen
import app.relay.core.NudgeTell
import app.relay.core.Told
import app.relay.work.Notifier
import app.relay.work.Rings
import app.relay.core.mayAgain
import app.relay.core.Nudges
import app.relay.core.Repeat
import app.relay.core.Shared
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Calendar
import java.util.Locale

// ---- words

fun kindName(kind: Int) = when (kind) { Shared.TODO -> "To-do list"; Shared.BUCKET -> "Bucket list"; Shared.NOTE -> "Note"; else -> "List" }
fun kindIcon(kind: Int) = when (kind) { Shared.TODO -> R.drawable.ic_check_circle; Shared.BUCKET -> R.drawable.ic_star; Shared.NOTE -> R.drawable.ic_sticky_note_2; else -> R.drawable.ic_checklist }

/** "18:00" or "6:00 pm" for a minute of the day, as this phone shows times. */
fun minuteWords(c: android.content.Context, minute: Int): String {
    val k = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, minute / 60); set(Calendar.MINUTE, minute % 60) }
    return DateFormat.getTimeFormat(c).format(k.time)
}

private fun weekdayName(d: DayOfWeek, long: Boolean = false) = d.getDisplayName(if (long) TextStyle.FULL else TextStyle.SHORT, Locale.getDefault())

private fun ordinal(n: Int) = "$n" + if (n % 100 in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }

/** When a reminder rings, in words: "Every day at 08:00 and 20:00", "Mon and Thu at 18:00, until 30 Jan". */
fun whenWords(c: android.content.Context, repeat: Int, days: Int, start: Long, end: Long, times: List<Int>): String {
    val at = times.sorted().map { minuteWords(c, it) }.let { if (it.size > 1) it.dropLast(1).joinToString(", ") + " and " + it.last() else it.firstOrNull().orEmpty() }
    val first = LocalDate.ofEpochDay(start)
    val wall = first.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val how = when (repeat) {
        Repeat.ONCE -> day(wall)
        Repeat.DAILY -> "Every day"
        Repeat.WEEKDAYS -> DayOfWeek.entries.filter { days and Nudges.weekday(it) != 0 }.let { d -> if (d.size == 7) "Every day" else if (d.size == 5 && d.none { it.value > 5 }) "Every weekday" else d.joinToString(", ") { weekdayName(it) } }
        Repeat.WEEKLY -> "Every ${weekdayName(first.dayOfWeek, true)}"
        Repeat.MONTHLY -> "Every month on the ${ordinal(first.dayOfMonth)}"
        else -> ""
    }
    val until = if (end > 0 && repeat != Repeat.ONCE) ", until ${day(LocalDate.ofEpochDay(end).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())}" else ""
    return "$how at $at$until"
}

/** The title of the news about a reminder: what [who] did with it, or that nothing was heard. Only what the phones said: whether somebody looked at it, Android does not know. */
fun nudgedTitle(what: Int, who: String, several: Boolean = false): String = when (what) {
    Answer.DONE -> "$who: done"
    Answer.LATER -> "$who put it off by 10 minutes"
    Answer.SEEN -> "$who opened your reminder"
    Answer.WIPED -> "$who wiped your reminder away"
    Answer.UNSHOWN -> "Your reminder could not show for $who"
    Answer.RANG -> "Your reminder rings for $who now"
    Told.OFF -> "$who turned your reminder off"
    Told.NO_WORD -> if (several) "No word from the phones of $who" else "No word from the phone of $who"
    else -> if (several) "$who have not answered your reminder" else "$who has not answered your reminder"
}

/** What is to be known beside the title. */
fun nudgedNote(c: android.content.Context, what: Int, s: NudgeSeen?): String? = when (what) {
    Answer.DONE -> s?.let { "At ${clock(c, it.stateAt)}" }
    Answer.SEEN, Answer.WIPED -> "No answer yet"
    Answer.UNSHOWN -> "Their phone does not let it"
    Told.QUIET -> s?.let { "It rang at ${clock(c, it.stateAt)}" }
    Told.NO_WORD -> "Their phone may be off or without a network"
    else -> null
}

/** A reminder that rang here and has no answer yet: the two answers of its notification, for whoever opened it or wiped it away. */
@Composable
private fun RangHere(n: Nudge, s: NudgeSeen) {
    val a = LocalActs.current; val c = LocalContext.current
    Column(Modifier.fillMaxWidth().clip(Shape.m).background(Ui.c.surface).padding(14.dp), Arrangement.spacedBy(10.dp)) {
        Say("Rang at ${minuteWords(c, Nudges.minute(s.slot))}", Type.label)
        Say(n.text, Type.body)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            Button("Done", Modifier.weight(1f), small = true, icon = R.drawable.ic_check) { a.run { Rings.answer(c, engine, n.id, s.slot, true) } }
            Button("In 10 minutes", Modifier.weight(1f), small = true, kind = Btn.TONAL) { a.run { Rings.answer(c, engine, n.id, s.slot, false) } }
        }
    }
}

/** What waits for an answer of [me] among [seen]: a day long, then it is over. */
private fun waiting(n: Nudge, seen: List<NudgeSeen>, me: String): NudgeSeen? =
    if (n.gone || n.maker == me || !n.forMe(me)) null else seen.find { it.nudge == n.id && it.who == me && it.state in Answer.OPEN && System.currentTimeMillis() - it.stateAt < 24 * 3_600_000L }

/** While the page is before somebody's eyes, what rang counts as opened. */
@Composable
private fun Looked(chat: String, id: String?, rang: Any) {
    val a = LocalActs.current
    val there = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
    LaunchedEffect(chat, id, rang, there) { if (there) a.run { engine.together.looked(chat, id) } }
}

/**
 * What the one who set a reminder knows about one person's phone: whether it arrived, how the last time went, and what keeps
 * it from ringing. Only what that phone said: nothing is guessed.
 */
fun answerWords(c: android.content.Context, n: Nudge, s: NudgeSeen?, myOffset: Int): List<String> {
    if (s == null) return listOf("Not on their phone yet. It goes as soon as their phone is online.")
    val out = ArrayList<String>()
    out += if (s.seen >= n.at) "On their phone" else "Their phone has an older version of it"
    when {
        s.flags and Answer.OFF != 0 -> out += "They turned this reminder off"
        s.flags and Answer.REFUSED != 0 -> out += "They turned off reminders from this chat"
        s.flags and Answer.NO_NOTICE != 0 -> out += "Their phone does not let the app show notifications, so it cannot ring"
        s.flags and Answer.NO_ALARM != 0 -> out += "Their phone may ring some minutes late"
    }
    if (s.slot > 0) {
        val due = "${minuteWords(c, Nudges.minute(s.slot))} on ${weekdayName(LocalDate.ofEpochDay(Nudges.day(s.slot)).dayOfWeek)} ${LocalDate.ofEpochDay(Nudges.day(s.slot)).dayOfMonth}"
        when (s.state) {
            Answer.RANG -> out += "Rang at $due, not answered yet"
            Answer.DONE -> out += "Done for $due, at ${clock(c, s.stateAt)}"
            Answer.LATER -> out += "Put off by 10 minutes at ${clock(c, s.stateAt)}"
            Answer.SEEN -> out += "Opened at ${clock(c, s.stateAt)}, not answered yet"
            Answer.WIPED -> out += "Wiped away at ${clock(c, s.stateAt)} without an answer"
            Answer.UNSHOWN -> out += "Was due at $due but could not show"
        }
    }
    if (s.zone.isNotEmpty() && s.offset != myOffset) {
        val d = s.offset - myOffset
        val h = kotlin.math.abs(d) / 60; val m = kotlin.math.abs(d) % 60
        out += "Rings by their clock, ${if (m == 0) plural(h, "hour") else "$h h $m min"} ${if (d > 0) "ahead of" else "behind"} yours"
    }
    return out
}

private fun myOffset() = ZoneId.systemDefault().rules.getOffset(Instant.now()).totalSeconds / 60

// ---- one chat's lists, notes and reminders

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TogetherPage(chat: String) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val x by remember { a.dao.chatListFlow() }.collectAsStateWithLifecycle(emptyList())
    val item = x.find { it.chat.id == chat }
    val me by a.engine.me.collectAsStateWithLifecycle()
    val lists by remember { a.dao.listsFlow(chat) }.collectAsStateWithLifecycle(null)
    val items by remember { a.dao.itemsOfChatFlow(chat) }.collectAsStateWithLifecycle(emptyList())
    val nudges by remember { a.dao.nudgesFlow(chat) }.collectAsStateWithLifecycle(null)
    val seen by remember { a.dao.seenOfChatFlow(chat) }.collectAsStateWithLifecycle(emptyList())
    val refused by remember { a.engine.together.refusedFlow(chat) }.collectAsStateWithLifecycle(false)
    val wakes by remember { a.dao.wakesOfFlow(chat) }.collectAsStateWithLifecycle(emptyList())
    var new by rememberSaveable { mutableStateOf(false) }
    val everyone by remember { a.dao.everyoneFlow() }.collectAsStateWithLifecycle(emptyList())
    val members by remember(chat) { a.dao.peopleFlow(chat) }.collectAsStateWithLifecycle(emptyList())
    fun name(id: String) = everyone.find { it.id == id }?.shown
    val self = me?.id.orEmpty()
    val mine = item?.chat?.kind == ChatKind.SELF
    val group = item?.chat?.kind == ChatKind.GROUP
    val rang = nudges.orEmpty().mapNotNull { n -> waiting(n, seen, self)?.let { n to it } }
    Looked(chat, null, rang.map { it.second.stateAt })
    Box(Modifier.fillMaxSize()) {
        Hall("Lists, notes and reminders", R.drawable.ic_checklist, dyeOf(chat), { nav.back() }, note = if (mine) "Only you" else item?.shown) {
            if (lists == null || nudges == null) return@Hall Box(Modifier.padding(top = HEM_ROOM)) { Skeleton() }
            if (lists!!.isEmpty() && nudges!!.isEmpty() && wakes.isEmpty()) return@Hall Empty(
                "Nothing kept here yet",
                if (mine) "Lists, notes and reminders for yourself." else "What you keep here is the same on every phone of this chat, also when one is offline. A reminder rings on the other phone at the time you choose.",
                Modifier.padding(top = HEM_ROOM), action = "New reminder", second = "New list or note", onSecond = { new = true }, scene = Bare.TICKS,
            ) { nav.go(Page.Nudge(chat)) }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = HEM_ROOM - 8.dp, bottom = 112.dp)) {
                val ns = nudges.orEmpty()
                if (ns.isNotEmpty()) item("rh") { Section("Reminders", Modifier.semantics { heading() }) }
                items(rang, { "q/" + it.first.id }) { (n, s) -> Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { RangHere(n, s) } }
                items(ns, { "n/" + it.id }) { n ->
                    val forMe = n.forMe(self)
                    val by = if (n.maker == self) "You" else name(n.maker) ?: "Somebody"
                    val who = when {
                        n.folk.isEmpty() -> if (mine) null else "For everybody"
                        n.folk == listOf(self) -> "For you"
                        n.folk.size > FOLD -> "For ${n.folk.size} people"
                        else -> "For " + n.folk.joinToString(", ") { if (it == self) "you" else name(it) ?: "a member" }
                    }
                    val others = n.folk.ifEmpty { members.map { it.contact.id }.ifEmpty { listOf(chat) } }.filter { it != self }
                    val told = if (n.maker == self && !mine) others.mapNotNull { p -> seen.find { it.nudge == n.id && it.who == p } }.let { s ->
                        when { s.isEmpty() -> "Not on their phone yet"; s.size < others.size -> "On ${s.size} of ${others.size} phones"; else -> answerWords(c, n, s.first(), myOffset()).getOrNull(1) ?: "On their phone" }
                    } else null
                    Item(n.text, listOfNotNull(whenWords(c, n.repeat, n.days, n.start, n.end, n.clock), who, if (n.maker != self) "Set by $by" else null, if (n.off && forMe) "Off on your phone" else null, told).joinToString(" · "),
                        R.drawable.ic_alarm) { nav.go(Page.Nudge(chat, n.id)) }
                }
                if (wakes.isNotEmpty()) item("wh") { Section("Wake-ups", Modifier.semantics { heading() }) }
                items(wakes, { "w/" + it.id }) { w ->
                    val name = item?.shown ?: "Your contact"; val asked = w.maker == self
                    Item(if (w.maker == w.sleeper) wakeWhen(c, w) else if (asked) "You wake $name, ${wakeWhen(c, w)}" else "$name wakes you, ${wakeWhen(c, w)}", listOfNotNull(w.text.ifEmpty { null }, wakeState(c, w, name, asked, w.maker == w.sleeper)).joinToString(" · "), R.drawable.ic_alarm) { nav.go(Page.Wake(chat, w.id)) }
                }
                if (item?.chat?.kind == ChatKind.DIRECT) item("near") { Item("Between you two", "Greetings, support without words, thank-you patches", R.drawable.ic_favorite) { nav.go(Page.Near(chat)) } }
                val ls = lists.orEmpty()
                if (ls.isNotEmpty()) item("lh") { Section("Lists and notes", Modifier.semantics { heading() }) }
                items(ls, { "l/" + it.id }) { l ->
                    val mineItems = items.filter { it.list == l.id }
                    val note = when (l.kind) {
                        Shared.NOTE -> l.body.lineSequence().firstOrNull { it.isNotBlank() }?.take(80) ?: "Empty note"
                        else -> if (mineItems.isEmpty()) "Empty" else "${mineItems.count { it.done }} of ${mineItems.size} ${if (l.kind == Shared.BUCKET) "done" else "ticked"}"
                    }
                    Item(l.title, "${kindName(l.kind)} · $note" + if (l.other.isNotEmpty()) " · Two versions" else "", kindIcon(l.kind)) { nav.go(Page.OneList(l.id, chat)) }
                }
                if (!mine && ns.any { it.maker != self && it.forMe(self) }) item("off") {
                    Line()
                    Toggle("Reminders from this chat", if (refused) "None ring on your phone. The others see that." else "They ring on your phone at the time chosen", !refused) { on -> a.run { engine.together.refuse(chat, !on); app.relay.work.Timers.plan(c, engine) } }
                }
            }
        }
        if (lists?.isNotEmpty() == true || nudges?.isNotEmpty() == true || wakes.isNotEmpty()) Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Button("List or note", Modifier.weight(1f), kind = Btn.TONAL, icon = R.drawable.ic_add) { new = true }
            Button("Reminder", Modifier.weight(1f), icon = R.drawable.ic_alarm) { nav.go(Page.Nudge(chat)) }
        }
    }
    if (new) NewSharedSheet(chat) { new = false }
}

/** A new list, to-do list, bucket list or note for a chat. */
@Composable
fun NewSharedSheet(chat: String, start: Int = Shared.LIST, onClose: () -> Unit) = Sheet(onClose) {
    val a = LocalActs.current
    val nav = LocalNav.current
    var t by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var kind by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(start) }
    Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
        Say("New", Type.title)
        Segment(listOf("List", "To-do", "Bucket", "Note"), kind) { kind = it }
        Button("A countdown to a day", kind = Btn.TEXT, icon = R.drawable.ic_cord) { onClose(); nav.go(Page.NewThread(chat)) }
        Say(when (kind) {
            Shared.TODO -> "Things to get done. Everybody in this chat ticks them off and sees who did."
            Shared.BUCKET -> "Things to do one day, together. Each can have its photos, videos and words, and they become a journal."
            Shared.NOTE -> "Words everybody can change. When two change it at once, nothing is lost."
            else -> "Everybody in this chat can add to it and tick things off."
        }, Type.bodySmall, color = Ui.c.text2)
        Field(t, { t = it.take(120) }, "Name", hint = when (kind) { Shared.TODO -> "Before the trip"; Shared.BUCKET -> "One day"; Shared.NOTE -> "Door code"; else -> "Shopping" }, keyboard = KeyboardOptions(KeyboardCapitalization.Sentences))
        Button("Create", enabled = t.isNotBlank()) { onClose(); a.run { nav.go(Page.OneList(engine.together.create(chat, kind, t.trim()), chat)) } }
    }
}

// ---- a note

@Composable
fun NotePage(l: ListRow) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val me by a.engine.me.collectAsStateWithLifecycle()
    val names = titles()
    val everyone by remember { a.dao.everyoneFlow() }.collectAsStateWithLifecycle(emptyList())
    fun name(id: String) = everyone.find { it.id == id }?.shown
    // What is typed stays while the words of others arrive; it goes out after a short pause and when the page closes.
    var text by rememberSaveable(l.id) { mutableStateOf(l.body) }
    var grew by rememberSaveable(l.id) { mutableStateOf(l.body) } // the words that were here when the typing began
    var typed by rememberSaveable(l.id) { mutableStateOf(false) }
    var rename by rememberSaveable { mutableStateOf(false) }
    var gone by remember { mutableStateOf(false) }
    LaunchedEffect(l.bodyAt) { if (!typed) { text = l.body; grew = l.body } }
    fun keep() { if (!typed) return; val t = text; val was = grew; typed = false; grew = t; a.run { engine.together.write(l.id, t, grew = was) } }
    LaunchedEffect(text, typed) { if (typed) { kotlinx.coroutines.delay(900); keep() } }
    // Whatever ends the page, the arrow, the back gesture or the app's lock: the last letters are written down.
    DisposableEffect(l.id) { onDispose { if (typed) { val t = text; val was = grew; a.graph.scope.launch { runCatching { a.engine.together.write(l.id, t, grew = was) } } } } }
    val who = if (l.bodyWho == me?.id) "you" else name(l.bodyWho) ?: "somebody"
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(l.title, { keep(); nav.back() }, note = if (l.chat == me?.id) "Only you" else "Shared with ${names[l.chat] ?: "a chat"}") {
            Menu(listOf(MenuItem("Rename", R.drawable.ic_edit) { rename = true }, MenuItem("Open the chat", R.drawable.ic_chat_bubble) { nav.talk(l.chat) }, MenuItem("Delete the note", R.drawable.ic_delete, true) { gone = true }))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(12.dp)) {
            if (l.other.isNotEmpty()) Column(Modifier.fillMaxWidth().clip(Shape.l).background(Ui.c.surface).padding(16.dp), Arrangement.spacedBy(8.dp)) {
                val by = if (l.otherWho == me?.id) "You" else name(l.otherWho) ?: "Somebody"
                Say("Two versions", Type.titleSmall)
                Say("$by changed this note at the same time${if (l.otherAt > 0) ", ${moment(c, l.otherAt)}" else ""}. These lines are only in that version:", Type.bodySmall, color = Ui.c.text2)
                Say(l.other, Type.body, Modifier.fillMaxWidth().clip(Shape.m).background(Ui.c.surface2).padding(12.dp))
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    Button("Take them in", Modifier.weight(1f), small = true) { val t = (text.trimEnd() + "\n" + l.other).trim(); text = t; grew = t; typed = false; a.run { engine.together.write(l.id, t, settle = true) } }
                    Button("Leave them out", Modifier.weight(1f), kind = Btn.OUTLINE, small = true) { val t = text; grew = t; typed = false; a.run { engine.together.write(l.id, t, settle = true) } }
                }
            }
            Field(text, { if (it.length > app.relay.core.Together.NOTE) a.say("A note holds 10,000 letters. The end was left out."); text = it.take(app.relay.core.Together.NOTE); typed = true }, "", Modifier.heightIn(min = 240.dp), hint = "Write here", single = false, lines = 40, keyboard = KeyboardOptions(KeyboardCapitalization.Sentences))
            WebRow(text)
            if (l.bodyAt > 0) Say("Last changed by $who, ${moment(c, l.bodyAt)}", Type.caption, color = Ui.c.text3)
        }
    }
    if (rename) Words2("Name of the note", l.title, 120, { rename = false }) { t -> rename = false; a.run { chats.changeList(l.copy(title = t)) } }
    if (gone) Ask("Delete “${l.title}”?", "It disappears for everybody in the chat.", "Delete", onNo = { gone = false }) { gone = false; a.run { chats.changeList(l.copy(gone = true)) } }
}

// ---- a reminder: set, change, and what became of it

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NudgePage(chat: String, id: String?) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val me by a.engine.me.collectAsStateWithLifecycle()
    val self = me?.id.orEmpty()
    val all by remember { a.dao.chatListFlow() }.collectAsStateWithLifecycle(emptyList())
    val x = all.find { it.chat.id == chat }
    val old by remember(id) { id?.let { a.dao.nudgeFlow(it) } ?: flowOf(null) }.collectAsStateWithLifecycle(null)
    val seen by remember(id) { id?.let { a.dao.seenFlow(it) } ?: flowOf(emptyList()) }.collectAsStateWithLifecycle(emptyList())
    val members by remember(chat) { a.dao.peopleFlow(chat) }.collectAsStateWithLifecycle(emptyList())
    val people = members.map { it.contact.id }
    val everyone by remember { a.dao.everyoneFlow() }.collectAsStateWithLifecycle(emptyList())
    fun name(id: String) = everyone.find { it.id == id }?.shown
    val group = x?.chat?.kind == ChatKind.GROUP
    val mine = x?.chat?.kind == ChatKind.SELF
    val today = remember { LocalDate.now().toEpochDay() }
    var text by rememberSaveable { mutableStateOf("") }
    var folk by rememberSaveable { mutableStateOf(listOf<String>()) } // empty: everybody
    var times by rememberSaveable { mutableStateOf(listOf(18 * 60)) }
    var repeat by rememberSaveable { mutableStateOf(Repeat.ONCE) }
    var days by rememberSaveable { mutableStateOf(0) }
    var start by rememberSaveable { mutableStateOf(today) }
    var end by rememberSaveable { mutableStateOf(0L) }
    var loaded by rememberSaveable { mutableStateOf(id == null) }
    var there by remember { mutableStateOf(false) } // it was here: its chat may be erased while the page is open
    var stop by remember { mutableStateOf(false) }
    var asks by rememberSaveable { mutableStateOf("") } // which sheet is open: a time, the first day, the last one
    var busy by remember { mutableStateOf(false) }
    var choose by remember { mutableStateOf(false) }
    if (choose) ChooseMember("For whom", members.map { it.contact }, folk.toSet(), { choose = false }, several = true) { p -> if (p != null) folk = if (p.id in folk) folk - p.id else folk + p.id }
    val n = old
    LaunchedEffect(n) {
        if (n != null && !loaded) { text = n.text; folk = n.folk; times = n.clock; repeat = n.repeat; days = n.days; start = n.start; end = n.end; loaded = true }
        if (n != null) there = true
        if (n?.gone == true || n == null && there) { a.say("The reminder was stopped."); nav.back() }
    }
    // In a chat of two the other person is chosen at first: that is what reminders between two people are for.
    var first by rememberSaveable { mutableStateOf(true) } // once: "Both" stays chosen when the app was locked meanwhile
    LaunchedEffect(x?.chat?.id) { if (x != null && first) { first = false; if (id == null && x.chat.kind == ChatKind.DIRECT) folk = listOf(chat) } }
    val editable = n == null || n.maker == self || n.forMe(self)
    val rang = n?.let { waiting(it, seen, self) }
    if (n != null) { Looked(chat, n.id, rang?.stateAt ?: 0L); if (n.maker == self) LaunchedEffect(seen) { a.graph.notifier.cancel(Notifier.NUDGED + n.id) } }
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(if (n == null) "New reminder" else "Reminder", { nav.back() }, note = if (mine) "For you" else x?.shown) {
            if (n != null && editable) Menu(listOf(MenuItem("Stop for everybody", R.drawable.ic_delete, true) { stop = true }))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp)) {
            if (n != null && n.maker == self && !mine) {
                Say("On their phones", Type.titleSmall, Modifier.semantics { heading() })
                val them = n.folk.ifEmpty { people.ifEmpty { listOf(chat) } }.filter { it != self }
                var every by rememberSaveable { mutableStateOf(false) }
                (if (every || them.size <= FOLD) them else them.take(FEW)).forEach { p ->
                    val who = if (!group) x?.shown ?: "Contact" else name(p) ?: "A member"
                    Column(Modifier.fillMaxWidth().clip(Shape.m).background(Ui.c.surface).padding(14.dp), Arrangement.spacedBy(4.dp)) {
                        Say(who, Type.label)
                        answerWords(c, n, seen.find { it.who == p }, myOffset()).forEach { Say(it, Type.bodySmall, color = Ui.c.text2) }
                    }
                }
                if (!every && them.size > FOLD) Button("Show all ${them.size}", kind = Btn.TONAL, small = true) { every = true }
                if (!n.gone && seen.any { it.who in them && it.mayAgain(a.engine.now()) }) Button("Remind again now", kind = Btn.TONAL, small = true, icon = R.drawable.ic_alarm) { a.run { a.say(if (engine.together.ringAgain(n.id)) "It rings once more." else "You asked a moment ago.") } }
                val tell by remember(n.id) { a.engine.together.tellFlow(n.id) }.collectAsStateWithLifecycle(NudgeTell())
                Say("Tell me", Type.label, color = Ui.c.text2)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Everything" to NudgeTell.ALL, "Only if it is not done" to NudgeTell.OPEN, "Nothing" to NudgeTell.NONE).forEach { (w, m) -> Chip(w, tell.mode == m) { a.run { engine.together.tellMe(n.id, m) } } }
                }
            }
            if (n != null && n.maker != self) {
                val by = name(n.maker) ?: "Somebody"
                if (rang != null) RangHere(n, rang)
                Say(if (n.forMe(self)) "Set by $by, who hears whether you answer it, and with read receipts on also whether you open it or wipe it away." else "Set by $by", Type.bodySmall, color = Ui.c.text2)
                if (n.forMe(self)) Toggle("Rings on my phone", if (n.off) "Off. $by sees that." else "At the times below, by your clock", !n.off) { on -> a.run { engine.together.turnOff(n.id, !on); app.relay.work.Timers.plan(c, engine) } }
            }
            Field(text, { if (it.length > app.relay.core.Together.NUDGE_TEXT) a.say("A reminder holds ${app.relay.core.Together.NUDGE_TEXT} letters."); text = it.take(app.relay.core.Together.NUDGE_TEXT) }, "Remind of", hint = "Take the tablets", single = false, lines = 3, keyboard = KeyboardOptions(KeyboardCapitalization.Sentences))
            WebRow(text)
            if (!mine) {
                Say("For whom", Type.label, color = Ui.c.text2)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (group) {
                        Chip("Everybody", folk.isEmpty()) { folk = emptyList() }
                        // Of many people only those who are chosen, and this person; the others are in a list with a search.
                        (if (people.size > FOLD) people.filter { it == self || it in folk } else people).forEach { p -> val shown = if (p == self) "Me" else name(p) ?: "Member"; Chip(shown, p in folk) { folk = if (p in folk) folk - p else folk + p } }
                        if (people.size > FOLD) Chip("Choose people", icon = R.drawable.ic_groups) { choose = true }
                    } else {
                        Chip(x?.shown ?: "Them", folk == listOf(chat)) { folk = listOf(chat) }
                        Chip("Me", folk == listOf(self)) { folk = listOf(self) }
                        Chip("Both", folk.isEmpty()) { folk = emptyList() }
                    }
                }
                if (group && folk.isEmpty()) Say("Also for whoever joins later.", Type.caption, color = Ui.c.text3)
            }
            Say("At", Type.label, color = Ui.c.text2)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                times.sorted().forEach { t -> Chip(minuteWords(c, t), true, R.drawable.ic_close) { if (times.size > 1) times = times - t else a.say("A reminder needs at least one time.") } }
                if (times.size < app.relay.core.Together.MOST_TIMES) {
                    listOf("Morning" to 8 * 60, "Noon" to 12 * 60, "Evening" to 18 * 60, "Night" to 21 * 60).filter { it.second !in times }.forEach { (w, t) -> Chip("$w ${minuteWords(c, t)}", icon = R.drawable.ic_add) { times = (times + t).sorted() } }
                    Chip("Other time", icon = R.drawable.ic_schedule) {
                        asks = "time"
                    }
                }
            }
            Say("Repeat", Type.label, color = Ui.c.text2)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Once" to Repeat.ONCE, "Every day" to Repeat.DAILY, "Some days" to Repeat.WEEKDAYS, "Every week" to Repeat.WEEKLY, "Every month" to Repeat.MONTHLY).forEach { (w, r) ->
                    Chip(w, repeat == r) { repeat = r; if (r == Repeat.WEEKDAYS && days == 0) days = Nudges.weekday(LocalDate.ofEpochDay(start).dayOfWeek) }
                }
            }
            if (repeat == Repeat.WEEKDAYS) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DayOfWeek.entries.forEach { d -> val bit = Nudges.weekday(d); Chip(weekdayName(d), days and bit != 0) { val nd = days xor bit; if (nd != 0) days = nd } }
            }
            Item(if (repeat == Repeat.ONCE) "Day" else "From", day(LocalDate.ofEpochDay(start).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()), R.drawable.ic_event) { asks = "start" }
            if (repeat != Repeat.ONCE) Item("Until", if (end == 0L) "No end" else day(LocalDate.ofEpochDay(end).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()), R.drawable.ic_event,
                end = { if (end > 0) IconBtn(R.drawable.ic_close, "No end", tint = Ui.c.text3) { end = 0 } }) { asks = "end" }
            Say(whenWords(c, repeat, days, start, end, times) + if (mine) "" else ", by the clock of each person reminded.", Type.bodySmall, color = Ui.c.text2)
            if (!mine && !group && folk != listOf(self)) Say("It rings on their phone by itself, also when yours is off. You are told whether it was opened, answered, wiped away or left lying.", Type.caption, color = Ui.c.text3)
        }
        Box(Modifier.fillMaxWidth().background(Ui.c.surface).navigationBarsPadding().padding(12.dp)) {
            Button(if (n == null) "Set the reminder" else "Save", Modifier.fillMaxWidth(), enabled = editable && text.isNotBlank() && !busy, busy = busy) {
                val wall = if (repeat == Repeat.ONCE) Nudges.instant(Nudges.slot(start, times.max()), ZoneId.systemDefault()) else Long.MAX_VALUE
                if (wall <= System.currentTimeMillis()) return@Button a.say("Choose a time that is still to come.")
                if (busy) return@Button
                busy = true
                a.run({ nav.back(); a.say(if (n == null) "Reminder set" else "Reminder changed") }) {
                    try {
                        engine.together.remind(chat, text, folk, times, repeat, days, start, end, id)
                        app.relay.work.Timers.plan(c, engine)
                    } catch (x: Throwable) { busy = false; throw x } // set: a second touch must not close the page behind it too
                }
            }
        }
    }
    when (asks) {
        "time" -> ClockSheet("Other time", 18 * 60, { asks = "" }) { t -> if (t !in times) times = (times + t).sorted() }
        "start" -> CalendarSheet(if (repeat == Repeat.ONCE) "Which day?" else "From which day?", LocalDate.ofEpochDay(start), { asks = "" }) { d -> start = d.toEpochDay(); if (end in 1 until start) end = start }
        "end" -> CalendarSheet("Until which day?", LocalDate.ofEpochDay(if (end > 0) end else maxOf(start, today)), { asks = "" }, LocalDate.ofEpochDay(maxOf(start, today))) { d -> end = maxOf(d.toEpochDay(), start) }
    }
    if (stop && n != null) Ask("Stop this reminder?", "It stops for everybody it is for.", "Stop", onNo = { stop = false }) { stop = false; a.run { engine.together.stop(n.id); app.relay.work.Timers.plan(c, engine) } }
}

/** The one line a reminder has in its chat: what it is, when, and the way to it. It never adds a message each time it rings. */
@Composable
fun NudgeLine(id: String, by: String) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val n by remember(id) { a.dao.nudgeFlow(id) }.collectAsStateWithLifecycle(null)
    val x = n ?: return
    Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.clip(Shape.full).background(Ui.c.surface).clickable(onClickLabel = "Show the reminder") { nav.go(Page.Nudge(x.chat, x.id)) }.padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Glyph(R.drawable.ic_alarm, size = 18.dp, tint = Ui.c.text2)
            Column {
                Say(if (x.gone) "$by stopped a reminder: ${x.text}" else "$by set a reminder: ${x.text}", Type.caption, color = Ui.c.text)
                if (!x.gone) Say(whenWords(c, x.repeat, x.days, x.start, x.end, x.clock), Type.meta, color = Ui.c.text2)
            }
        }
    }
}
