package app.relay.worlds

import android.Manifest
import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.ChatKind
import app.relay.core.KnotInside
import app.relay.core.ThreadBook
import app.relay.core.Threads
import app.relay.core.WorldCard
import app.relay.ui.Attach
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.CalendarSheet
import app.relay.ui.Card
import app.relay.ui.Chip
import app.relay.ui.Choice
import app.relay.ui.ClockSheet
import app.relay.ui.Day
import app.relay.ui.Dyed
import app.relay.ui.Field
import app.relay.ui.HEM_ROOM
import app.relay.ui.Hall
import app.relay.ui.IconBtn
import app.relay.ui.Item
import app.relay.ui.Line
import app.relay.ui.LocalActs
import app.relay.ui.LocalNav
import app.relay.ui.Page
import app.relay.ui.Picture
import app.relay.ui.Say
import app.relay.ui.Section
import app.relay.ui.Shape
import app.relay.ui.Sheet
import app.relay.ui.Toggle
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.VoiceTake
import app.relay.ui.day
import app.relay.ui.dayAndTime
import app.relay.ui.minuteWords
import app.relay.ui.oneColumn
import app.relay.ui.rememberAccess
import app.relay.ui.rememberGallery
import app.relay.ui.rememberNow
import app.relay.ui.safeBottom
import app.relay.ui.shown
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext

@Composable
fun NewThreadPage(chat: String) { val nav = LocalNav.current; ThreadForm(chat, null, { nav.back() }) { id -> nav.back(); nav.go(Page.Thread(chat, id)) } }

/** The first day that can still have a knot at [minute]: today while that time is some minutes away. */
internal fun firstDay(minute: Int, now: ZonedDateTime = ZonedDateTime.now()): LocalDate = now.toLocalDate().let { if (it.atTime(minute / 60, minute % 60).atZone(now.zone).isAfter(now.plusMinutes(10))) it else it.plusDays(1) }

/** The days, the hour and the rules of a countdown: of a new one, or of [old] that nobody has got yet. */
@Composable
internal fun ThreadForm(chat: String, old: ThreadBook?, onBack: () -> Unit, onDone: (String) -> Unit) {
    val a = LocalActs.current; val nav = LocalNav.current; val c = LocalContext.current; val zone = remember { ZoneId.systemDefault() }; val me = a.engine.me.collectAsStateWithLifecycle().value?.id.orEmpty()
    val item by remember(chat) { a.dao.chatFlow(chat) }.collectAsStateWithLifecycle(null); val group = item?.chat?.kind == ChatKind.GROUP; val self = item?.chat?.kind == ChatKind.SELF
    fun wall(i: Int) = java.time.Instant.ofEpochMilli(a.wall(old!!.times[i])).atZone(zone)
    var look by rememberSaveable { mutableIntStateOf(old?.look ?: 0) }; var title by rememberSaveable { mutableStateOf(old?.title ?: LOOKS[0].title) }; var minute by rememberSaveable { mutableIntStateOf(old?.let { wall(0).run { hour * 60 + this.minute } } ?: (8 * 60)) }
    var last by rememberSaveable { mutableLongStateOf(old?.let { wall(it.times.lastIndex).toLocalDate().toEpochDay() } ?: (LocalDate.now().toEpochDay() + 7)) }
    val first = firstDay(minute); val days = (last - first.toEpochDay() + 1).toInt(); val fits = days in 1..Threads.DAYS.toInt()
    /** 0: one for every day. */ var knots by rememberSaveable { mutableIntStateOf(old?.times?.size?.takeIf { it != days } ?: 0) }; val many = if (knots == 0) days else knots.coerceIn(1, days.coerceAtLeast(1))
    var sealed by rememberSaveable { mutableStateOf(old?.sealed ?: true) }; var fill by rememberSaveable { mutableStateOf(old?.fill ?: false) }; var open by rememberSaveable { mutableStateOf(old?.open ?: false) }; var asks by rememberSaveable { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val all by remember(chat) { a.engine.threads.booksFlow(chat) }.collectAsStateWithLifecycle(emptyList())
    Dyed(LOOKS[look].color) { Hall(if (old == null) "A new countdown" else "Change the days", LOOKS[look].icon, LOOKS[look].color, onBack, note = item?.let { if (self) "For yourself" else "With ${it.shown}" }) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).oneColumn().padding(top = HEM_ROOM, bottom = 16.dp), Arrangement.spacedBy(12.dp)) {
            Say("A cord with a knot for each day. When a day comes, its knot is drawn open.", Type.body, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
            FlowRow(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { LOOKS.forEachIndexed { i, l -> Chip(l.name, i == look, l.icon) { if (title.isBlank() || title == LOOKS[look].title) title = l.title; look = i } } }
            Field(title, { title = it.take(WorldCard.TITLE) }, "Its title", Modifier.padding(horizontal = 16.dp), note = if (self) null else "Everybody in the chat reads it at once.", keyboard = KeyboardOptions(KeyboardCapitalization.Sentences))
            Card {
                Item("The day it leads to", day(LocalDate.ofEpochDay(last).atStartOfDay(zone).toInstant().toEpochMilli()), R.drawable.ic_event) { asks = "day" }; Line()
                Item("The hour of each day", minuteWords(c, minute), R.drawable.ic_schedule) { asks = "hour" }; Line()
                Item("Knots", if (!fits) "Choose a day first" else if (many == days) "One for every day" else "Spread over $days days, the last on the last day", front = null, end = { Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBtn(R.drawable.ic_remove, "One knot less", enabled = fits && many > 1) { knots = many - 1 }; Say("${many.coerceAtLeast(0)}", Type.title, Modifier.widthIn(min = 28.dp), align = TextAlign.Center); IconBtn(R.drawable.ic_add, "One knot more", enabled = fits && many < days) { knots = if (many + 1 >= days) 0 else many + 1 } } })
            }
            Say(if (days < 1) "That day has no hour left for a knot. Choose a later one." else if (!fits) "A cord has at most ${Threads.DAYS} days. Choose an earlier one." else "The first knot opens ${day(first.atStartOfDay(zone).toInstant().toEpochMilli()).let { if (many == 1) "on the last day" else if (it == "Today" || it == "Tomorrow") it.lowercase() else "on $it" }}. Elsewhere in the world it is the same moment, at the hour of that place.", Type.caption, Modifier.padding(horizontal = 20.dp), if (fits) Ui.c.text2 else Ui.c.danger)
            if (!self) {
                Section("Who holds the keys")
                Card { Choice("Day by day, from my phone", "What is in a knot goes ahead, sealed. Its key leaves your phone on the day. If your phone is off then, the knot opens when it is back.", sealed) { sealed = true }; Line(); Choice("All at once", "Every knot opens on time, also when your phone is off. A skilled person could look early.", !sealed) { sealed = false } }
            }
            if (group) Card { Toggle("Everybody may fill knots", "Each empty knot belongs to whoever fills it first", fill, icon = R.drawable.ic_group) { fill = it }; Line(); Toggle("Everybody sees the answers", "Otherwise only you and whoever asked. Votes in a poll are always seen by all", open, icon = R.drawable.ic_visibility) { open = it } }
            if (old == null && all.isNotEmpty()) { Section("In this chat"); Card { val now = rememberNow(30_000); all.take(20).forEachIndexed { i, b -> if (i > 0) Line(); Item(b.title, threadState(b, now, me), b.looks().icon) { nav.go(Page.Thread(chat, b.id)) } } } }
        }
        Column(Modifier.oneColumn().imePadding().padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 12.dp).safeBottom()) {
            Button(if (old == null) "Go on to the knots" else "Save the days", Modifier.fillMaxWidth(), enabled = fits && title.isNotBlank(), busy = busy) {
                if (busy) return@Button; busy = true
                a.run { try { onDone(engine.threads.plan(chat, title, look, Threads.times(firstDay(minute), LocalDate.ofEpochDay(last), many, minute, zone).map { due(it) }, sealed || self, fill && group, open && group, old?.id)) } finally { busy = false } }
            }
        }
    }
        when (asks) { "day" -> CalendarSheet("The day it leads to", LocalDate.ofEpochDay(last), { asks = "" }) { last = it.toEpochDay() }; "hour" -> ClockSheet("When do the knots open?", minute, { asks = "" }) { minute = it } }
    }
}

/** Ties something into knot [n], or changes it. */
@Composable
internal fun KnotSheet(b: ThreadBook, n: Int, was: KnotInside?, onClose: () -> Unit) {
    val a = LocalActs.current; val c = LocalContext.current; val look = b.looks(); val old = b.knots[n]; var kind by rememberSaveable { mutableIntStateOf(was?.kind ?: KnotInside.WORDS) }; var text by rememberSaveable { mutableStateOf(was?.text.orEmpty()) }; var many by rememberSaveable { mutableStateOf(was?.many ?: false) }; var lock by rememberSaveable { mutableStateOf(old?.lock ?: false) }
    var options by rememberSaveable { mutableStateOf(was?.options?.takeIf { it.isNotEmpty() } ?: listOf("", "")) }; var photo by rememberSaveable { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }; val voice = rememberVoice()
    val gallery = rememberGallery { photo = it.firstOrNull()?.toString() }; val had by remember(old?.part) { old?.let { a.dao.filesFlow(it.part) } ?: flowOf(emptyList()) }.collectAsStateWithLifecycle(emptyList()); val file = had.firstOrNull()?.takeIf { was?.kind == kind }; val asks = kind == KnotInside.QUESTION || kind == KnotInside.POLL
    val ready = !busy && !voice.on && when (kind) { KnotInside.PICTURE -> photo != null || file != null; KnotInside.VOICE -> voice.done != null || file != null; KnotInside.POLL -> text.isNotBlank() && options.map { it.trim() }.filter { it.isNotEmpty() }.distinct().size > 1; else -> text.isNotBlank() }
    Sheet({ if (!busy) onClose() }) { Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
        Say(dayAndTime(c, a.wall(b.times[n])), Type.title, Modifier.semantics { heading() })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(Triple(KnotInside.WORDS, "Words", R.drawable.ic_edit), Triple(KnotInside.PICTURE, "Picture", R.drawable.ic_image), Triple(KnotInside.VOICE, "Voice", R.drawable.ic_mic), Triple(KnotInside.QUESTION, "Question", R.drawable.ic_help), Triple(KnotInside.CLUE, "Clue", R.drawable.ic_lightbulb), Triple(KnotInside.POLL, "Poll", R.drawable.ic_ballot)).forEach { (k, t, i) -> Chip(t, kind == k, i) { if (voice.on) voice.stop(); kind = k } } }
        if (kind == KnotInside.PICTURE) {
            val p by produceState<ImageBitmap?>(null, photo) { value = photo?.let { u -> runCatching { Attach.bitmap(c, Uri.parse(u), 720).asImageBitmap() }.getOrNull() } }
            if (p != null) Image(p!!, "The picture you chose", Modifier.fillMaxWidth().heightIn(max = 220.dp).clip(Shape.m), contentScale = ContentScale.Crop) else if (photo == null && file != null) Picture(file, Modifier.fillMaxWidth().height(180.dp).clip(Shape.m))
            Button(if (photo != null || file != null) "Choose another picture" else "Choose a picture", Modifier.fillMaxWidth(), Btn.TONAL, icon = R.drawable.ic_photo_library) { gallery.open() }
        }
        if (kind == KnotInside.VOICE) VoiceKnot(voice, file != null)
        Field(text, { text = it.take(Threads.TEXT) }, when (kind) { KnotInside.QUESTION, KnotInside.POLL -> "Your question"; KnotInside.PICTURE, KnotInside.VOICE -> "A few words (if you like)"; KnotInside.CLUE -> "The clue"; else -> "Your words" }, hint = look.ideas[(if (asks) 1 else n % 2 * 2).coerceAtMost(look.ideas.lastIndex)], single = false, lines = 6, keyboard = KeyboardOptions(KeyboardCapitalization.Sentences))
        if (kind == KnotInside.POLL) {
            options.forEachIndexed { i, o -> Field(o, { v -> options = options.toMutableList().also { it[i] = v.take(120) } }, "Choice ${i + 1}", keyboard = KeyboardOptions(KeyboardCapitalization.Sentences)) }
            if (options.size < Threads.OPTIONS) Button("One more choice", kind = Btn.TEXT, small = true, icon = R.drawable.ic_add) { options = options + "" }
        }
    }
        if (kind == KnotInside.POLL) Toggle("Several choices", "Everybody may choose more than one", many) { many = it }
        if (asks && n < b.times.lastIndex) Toggle("The next knot waits for the answer", "It stays shut for everybody who has not answered yet. Any answer counts", lock) { lock = it }
        Column(Modifier.padding(horizontal = 20.dp).padding(top = 12.dp), Arrangement.spacedBy(6.dp)) {
            Button(if (old == null) "Tie it in" else "Tie this in instead", Modifier.fillMaxWidth(), enabled = ready, busy = busy) {
                if (busy) return@Button; busy = true
                a.run {
                    try {
                        val f = when (kind) { KnotInside.PICTURE -> photo?.let { Attach.image(engine, Attach.bitmap(c, Uri.parse(it), 2048), hd = false, c = c) }; KnotInside.VOICE -> voice.done?.let { (f, ms, wave) -> withContext(Dispatchers.IO) { Attach.voice(engine, f.copyTo(File.createTempFile("voice", ".ogg", c.cacheDir), true), ms, wave) } } /* the recording itself stays until it is tied in */; else -> null }
                        try { engine.threads.fill(b.chat, b.id, n, KnotInside(kind, text.trim(), options = if (kind == KnotInside.POLL) options else emptyList(), many = many && kind == KnotInside.POLL), lock && n < b.times.lastIndex, f) } catch (x: Throwable) { engine.files.drop(f?.path); throw x }
                        onClose()
                    } finally { busy = false }
                }
            }
            if (old != null) Button("Take it out", Modifier.fillMaxWidth(), Btn.TEXT, enabled = !busy) { a.run({ onClose() }) { engine.threads.empty(b.chat, b.id, n) } }
        }
    }
}

/**
 * A recording that lasts as long as its sheet does, also when the phone is turned or the page is made anew: a running one ends then, and what was said is
 * there. It ends as well when the app is left or a call comes. With the sheet it goes, and the microphone is free.
 */
@Composable
private fun rememberVoice(): VoiceTake {
    val a = LocalActs.current; val c = LocalContext.current; val page = LocalActivity.current
    val v = rememberSaveable(saver = listSaver<VoiceTake, String>({ it.kept() }) { x -> VoiceTake(c).also { it.back(x) } }) { VoiceTake(c) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { v.stop() }
    val busy by a.graph.calls.busy.collectAsStateWithLifecycle(); LaunchedEffect(busy) { if (busy) v.stop() }
    DisposableEffect(v) { onDispose { if (page == null || page.isFinishing || !page.isChangingConfigurations && !page.isDestroyed) v.drop() } }
    return v
}

@Composable
private fun VoiceKnot(v: VoiceTake, had: Boolean) {
    val a = LocalActs.current; val access = rememberAccess().first
    fun go() { a.graph.voice.pause(); if (a.graph.calls.busy.value) a.say("End the call first. Then you can record.") else if (!v.start()) a.say("The microphone is in use by another app.") }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) go() else a.say("Allow the microphone to record your voice.") }
    LaunchedEffect(v.on) { while (v.on) { v.look(); delay(200) } }
    val s = (v.millis / 1000).toInt(); val long = "%d:%02d".format(s / 60, s % 60)
    Card(out = 0.dp) { when {
        v.on -> Item("Recording $long", "Touch to stop. A minute at most.", R.drawable.ic_stop) { v.stop() }
        v.done != null -> Item("Your voice, $long", "Touch to record it anew", R.drawable.ic_mic) { go() }
        else -> Item(if (had) "Record another one" else "Record your voice", if (had) "Until then the one in the knot stays" else "A minute at most", R.drawable.ic_mic) { if (access.has(Manifest.permission.RECORD_AUDIO)) go() else ask.launch(Manifest.permission.RECORD_AUDIO) }
    } }
}
