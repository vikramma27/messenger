package app.relay.ui

import android.Manifest
import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.ai.Tongues
import app.relay.core.ChatKind
import app.relay.core.Memory
import app.relay.core.Nudges
import app.relay.core.Repeat
import app.relay.core.Unable
import app.relay.core.WakeKind
import app.relay.core.WakeReply
import app.relay.core.WakeUp
import app.relay.core.WakeWords
import app.relay.core.Wakes
import app.relay.core.Woken
import app.relay.core.Yes
import app.relay.core.newId
import app.relay.work.Morning
import app.relay.work.MorningVoice
import app.relay.work.Timers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle

// ---- words

internal fun wakeWhen(c: Context, w: WakeUp) = whenWords(c, w.repeat, w.days, w.start, 0, listOf(w.minute))

internal fun wokenTitle(w: WakeUp, name: String): String = when {
    w.yes == Yes.NO -> "$name does not want to be woken"
    w.state == Woken.AWAKE -> "$name is awake"
    w.state == Woken.SKIPPED -> "$name said: not today"
    w.state == Woken.MISSED -> "$name did not answer the wake-up"
    w.state == Woken.OFF -> "The phone of $name was off"
    w.state == Woken.RINGS -> "It rings for $name now"
    w.state == Woken.ANSWERED -> "$name is getting up"
    w.state == Woken.LATER -> "$name sleeps on a little"
    w.state == Woken.SEEN -> "$name opened the wake-up"
    w.state == Woken.WIPED -> "$name wiped the wake-up away"
    else -> "$name agreed to be woken"
}
internal fun wokenNote(c: Context, w: WakeUp): String = when {
    w.yes == Yes.NO -> ""
    w.state == Woken.MISSED -> "It rang ${Wakes.ROUNDS} times, until ${android.text.format.DateFormat.getTimeFormat(c).format(java.util.Date(w.stateAt))}. You could call them."
    w.state == Woken.OFF -> "It could not ring at ${minuteWords(c, w.minute)}. You could call them."
    w.state == Woken.LATER && w.until > 0 -> "Rings again at ${android.text.format.DateFormat.getTimeFormat(c).format(java.util.Date(w.until + 1_000))}"
    w.state == Woken.ANSWERED -> "The phone asks now whether they are awake."
    w.state == Woken.SEEN -> "No answer yet. It goes on ringing."
    w.state == Woken.WIPED -> "No answer yet. It goes on: ${Wakes.ROUNDS} times in all. You could call them."
    else -> wakeWhen(c, w)
}

/** One line about where a wake-up stands, for the one who asked ([mine]) or the one who is woken. */
internal fun wakeState(c: Context, w: WakeUp, name: String, mine: Boolean, own: Boolean): String {
    // The clocks of two phones differ by a breath: 5:59:59.9 is six o'clock.
    fun at(t: Long) = android.text.format.DateFormat.getTimeFormat(c).format(java.util.Date(t + 1_000))
    return when {
        w.gone -> "Taken back"
        w.yes == Yes.NO -> if (mine) "$name does not want this" else "You said no"
        w.yes == Yes.OPEN -> if (!mine) "Waits for your yes" else if (w.said == 0L) "Not on their phone yet. Their app has to be 1.8.0 or newer" else "Waits for the yes of $name"
        w.state == Woken.RINGS -> "It rings now"
        w.state == Woken.SEEN -> if (mine) "$name opened it, no answer yet" else "It rings now"
        w.state == Woken.WIPED -> if (mine) "$name wiped it away, no answer yet" else "It rings again soon"
        w.state == Woken.ANSWERED -> if (mine) "$name is getting up" else "Are you awake?"
        w.state == Woken.LATER -> if (mine && w.until > 0) "$name sleeps on until ${at(w.until)}" else if (w.next > 0) "Rings again at ${at(w.next)}" else "Rings again soon"
        w.state == Woken.AWAKE -> (if (mine && !own) "$name was awake" else "You were awake") + " at ${at(w.stateAt)}"
        w.state == Woken.SKIPPED -> "Not today"
        w.state == Woken.MISSED -> "No answer at the last one"
        w.state == Woken.OFF -> "The phone was off at the last one"
        mine && !own && w.flags and (Unable.ALARM or Unable.NOTICE) != 0 -> "Agreed, but their phone may not ring"
        mine && !own -> "Ready on their phone"
        !w.here -> "Rings on your other phone"
        else -> "Rings on this phone"
    }
}

private fun kindWords(k: Int) = when (k) { WakeKind.GENTLE -> "Gentle bells"; WakeKind.VOICE -> "Your voice"; WakeKind.WORDS -> "Your words"; else -> "Like a call" }

// ---- the page

/** Waking somebody, or oneself: asked here, agreed to here, and seen here how it went. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WakePage(chat: String, id: String?) {
    val a = LocalActs.current; val nav = LocalNav.current; val c = LocalContext.current
    val me by a.engine.me.collectAsStateWithLifecycle()
    val all by remember { a.dao.chatListFlow() }.collectAsStateWithLifecycle(emptyList())
    val item = all.find { it.chat.id == chat }
    val old by remember(id) { id?.let { a.dao.wakeFlow(it) } ?: flowOf(null) }.collectAsStateWithLifecycle(null)
    val own = item?.chat?.kind == ChatKind.SELF
    val name = item?.shown ?: "Your contact"
    val self = me?.id.orEmpty()
    var there by remember { mutableStateOf(false) }
    LaunchedEffect(old) { if (old != null) there = true else if (there) nav.back() }
    val w = old
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(if (own) "Wake me up" else if (w != null && w.maker != self) "$name wakes you" else "Wake $name", { nav.back() })
        if (id != null && w == null) return@Column Skeleton()
        if (w != null && w.maker != self) Asked(w, name) else Asking(chat, w, name, own)
    }
}

/** For the one who wakes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.Asking(chat: String, w: WakeUp?, name: String, own: Boolean) {
    val a = LocalActs.current; val nav = LocalNav.current; val c = LocalContext.current
    // The next time the clock shows it, until somebody chooses a day.
    fun next(at: Int): Long { val now = java.time.LocalDateTime.now(); return now.toLocalDate().toEpochDay() + if (now.hour * 60 + now.minute >= at) 1 else 0 }
    var dayChosen by rememberSaveable { mutableStateOf(w != null) }
    var minute by rememberSaveable(w?.id) { mutableIntStateOf(w?.minute ?: (6 * 60)) }
    var repeat by rememberSaveable(w?.id) { mutableIntStateOf(w?.repeat ?: Repeat.ONCE) }
    var days by rememberSaveable(w?.id) { mutableIntStateOf(w?.days ?: 0) }
    var start by rememberSaveable(w?.id) { mutableLongStateOf(w?.start ?: next(6 * 60)) }
    var kind by rememberSaveable(w?.id) { mutableIntStateOf(w?.kind ?: WakeKind.CALL) }
    var text by rememberSaveable(w?.id) { mutableStateOf(w?.text.orEmpty()) }
    val voice = rememberVoiceTake(); var sent by rememberSaveable { mutableStateOf(listOf("", "")) } // a recording that is in the chat already, and its message: asking again does not send it twice
    var asks by rememberSaveable { mutableStateOf("") }; var stop by rememberSaveable { mutableStateOf(false) }; var busy by remember { mutableStateOf(false) }
    val gone = w?.gone == true
    var call by rememberSaveable(w?.id) { mutableStateOf(false) }; var alone by rememberSaveable(w?.id) { mutableStateOf(false) }; var known by rememberSaveable(w?.id) { mutableStateOf(w == null) }
    LaunchedEffect(w?.id) { if (!known && w != null) a.engine.wakes.more(w.id).let { call = it.call; alone = it.alone; known = true } }
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).oneColumn().padding(16.dp), Arrangement.spacedBy(14.dp)) {
        if (w != null) Card(out = 0.dp) { Item(wakeState(c, w, name, true, own), if (own) null else flagWords(w.flags, name) ?: apart(w, name), R.drawable.ic_alarm) }
        if (w != null && !own && (w.state == Woken.MISSED || w.state == Woken.OFF)) { val call = app.relay.calls.rememberCaller(); Button("Call now", Modifier.fillMaxWidth(), Btn.TONAL, icon = R.drawable.ic_call) { call(chat, false) } }
        if (w != null && !own && w.shares) Card(out = 0.dp) { MORNING.forEachIndexed { i, t -> val on = w.steps and (1 shl i) != 0; Item(t, if (on) "Done" else null, if (on) R.drawable.ic_check_circle else R.drawable.ic_schedule) } }
        Say("When", Type.label, color = Ui.c.text2)
        Item("Time", minuteWords(c, minute), R.drawable.ic_alarm) { asks = "time" }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Once" to Repeat.ONCE, "Every day" to Repeat.DAILY, "Some days" to Repeat.WEEKDAYS).forEach { (t, r) -> Chip(t, repeat == r) { repeat = r; if (r == Repeat.WEEKDAYS && days == 0) days = 0x1f } }
        }
        val locale = LocalConfiguration.current.locales[0]
        if (repeat == Repeat.WEEKDAYS) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { DayOfWeek.entries.forEach { d -> val bit = Nudges.weekday(d); Chip(d.getDisplayName(TextStyle.SHORT, locale), days and bit != 0) { (days xor bit).let { if (it != 0) days = it } } } }
        Item(if (repeat == Repeat.ONCE) "Day" else "From", day(LocalDate.ofEpochDay(start).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()), R.drawable.ic_event) { asks = "day" }
        if (!own) Say("By the clock where $name is.", Type.caption, color = Ui.c.text3)
        Say("How", Type.label, color = Ui.c.text2)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(WakeKind.CALL, WakeKind.GENTLE, WakeKind.VOICE, WakeKind.WORDS).filter { !own || it != WakeKind.VOICE }.forEach { k -> Chip(kindWords(k), kind == k) { if (voice.on) voice.stop(); kind = k } } }
        Say(when (kind) {
            WakeKind.GENTLE -> "Slow bells that begin very softly and grow for forty seconds."
            WakeKind.VOICE -> "A few bells, then your voice, again and again."
            WakeKind.WORDS -> "Your words stand large on the page, with clear bells, and are read out if the phone has a voice for them."
            else -> "Clear bells, like a call that does not give up at once."
        }, Type.bodySmall, color = Ui.c.text2)
        if (kind == WakeKind.VOICE) { VoicePart(voice, w?.voice?.isNotEmpty() == true); Card(out = 0.dp) { Toggle("Only your voice", "No bells below it. The last round has them all the same, and so has a phone that cannot play your voice.", alone, icon = R.drawable.ic_mic) { alone = it } } }
        Field(text, { text = it.take(Wakes.TEXT) }, if (kind == WakeKind.WORDS) "Your words" else "A few words (if you like)", hint = "The train goes at seven", single = false, lines = 3, keyboard = KeyboardOptions(KeyboardCapitalization.Sentences))
        WakeWriter(text, minute, if (own) null else name) { text = it }
        if (!own) Card(out = 0.dp) { Toggle("Call if nobody answers", "This phone then rings for a minute and offers to call $name with one touch. That call rings on their phone even if it is silent. Nothing calls by itself, and $name sees this before saying yes.", call, icon = R.drawable.ic_call) { call = it } }
        Say(if (own) "It rings on this phone, also without the internet and after a restart." else "$name is asked first. After a yes their phone rings by itself, also without the internet. It rings up to ${Wakes.ROUNDS} times, and you hear how it went.", Type.caption, color = Ui.c.text3)
        if (own) Needs()
        if (w != null && !gone) Button("Take it back", Modifier.fillMaxWidth(), Btn.TEXT) { stop = true }
    }
    Box(Modifier.fillMaxWidth().background(Ui.c.surface).navigationBarsPadding().padding(12.dp)) {
        val ready = !gone && !busy && known && !voice.on && (kind != WakeKind.WORDS || text.isNotBlank()) && (kind != WakeKind.VOICE || voice.done != null || w?.voice?.isNotEmpty() == true)
        Button(if (w != null) "Save" else if (own) "Set it" else "Ask $name", Modifier.fillMaxWidth(), enabled = ready, busy = busy) {
            val wall = if (repeat == Repeat.ONCE) Nudges.instant(Nudges.slot(start, minute), ZoneId.systemDefault()) else Long.MAX_VALUE
            // Where the other one lives it may be earlier: only what is over everywhere is refused.
            if (wall <= System.currentTimeMillis() - (if (own) 0 else 26 * 3_600_000L)) return@Button a.say("Choose a time that is still to come.")
            busy = true
            a.run({ nav.back(); a.say(if (w != null) "Changed" else if (own) "The alarm is set" else "$name is asked now") }) {
                try {
                    val said = if (kind == WakeKind.VOICE) voice.done?.let { (f, ms, wave) -> sent[1].takeIf { sent[0] == f.path } ?: chats.send(chat, "", listOf(withContext(Dispatchers.IO) { Attach.voice(engine, f.copyTo(File.createTempFile("voice", ".ogg", c.cacheDir), true), ms, wave) }), memory = Memory(newId(), "wake")).also { sent = listOf(f.path, it) } } ?: w?.voice.orEmpty() else ""
                    engine.wakes.ask(chat, minute, repeat, days, start, kind, text, said, w?.id, call, alone)
                    Timers.plan(c, engine)
                } catch (x: Throwable) { busy = false; throw x }
            }
        }
    }
    when (asks) {
        "time" -> ClockSheet("Wake up at", minute, { asks = "" }) { minute = it; if (!dayChosen) start = next(it) }
        "day" -> CalendarSheet(if (repeat == Repeat.ONCE) "Which day?" else "From which day?", LocalDate.ofEpochDay(start), { asks = "" }) { start = it.toEpochDay(); dayChosen = true }
    }
    if (stop && w != null) Ask("Take this wake-up back?", if (own) "It does not ring any more." else "It does not ring on the phone of $name any more, as soon as that phone hears of it.", "Take it back", onNo = { stop = false }) { stop = false; a.run({ nav.back() }) { engine.wakes.stop(w.id); Timers.plan(c, engine) } }
}

/** For the one who is to be woken: nothing rings without a yes. */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.Asked(w: WakeUp, name: String) {
    val a = LocalActs.current; val c = LocalContext.current
    val always by remember(w.chat) { a.engine.wakes.alwaysFlow(w.chat) }.collectAsStateWithLifecycle(null)
    var every by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).oneColumn().padding(16.dp), Arrangement.spacedBy(14.dp)) {
        Box(Modifier.fillMaxWidth().clip(Shape.l).dawn(if (w.yes == Yes.YES) 0.9f else 0.3f, true, card = true).padding(horizontal = 20.dp, vertical = 44.dp), Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Say(minuteWords(c, w.minute), Type.display, color = Night.text); Say(wakeWhen(c, w), Type.body, color = Night.text)
                if (w.text.isNotEmpty()) Say(w.text, Type.titleSmall, color = Night.text)
            }
        }
        Say(wakeState(c, w, name, false, false), Type.titleSmall)
        if (w.gone) return@Column
        if (w.yes != Yes.YES) Say("$name would like to wake you. Your phone would ring at this time by itself, and $name would hear whether you are awake, sleep on, or wiped it away. Nothing rings without your yes, and you can take it back at any time.", Type.body, color = Ui.c.text2)
        val more by remember(w.id) { a.engine.wakes.moreFlow(w.id) }.collectAsStateWithLifecycle(app.relay.core.WakeMore())
        if (more.call) Card(out = 0.dp) { Item("$name may call if you do not answer", "For half an hour after that their call rings here like an alarm, also when the phone is silent. You answer it as always.", R.drawable.ic_call) }
        Toggle("Always from $name", "Also later times, without asking you again", if (w.yes == Yes.YES) always != null else every) { on -> if (w.yes == Yes.YES) a.run { engine.wakes.always(w.chat, on); Timers.plan(c, engine) } else every = on }
        if (w.yes == Yes.YES && w.here) Needs()
    }
    if (!w.gone) Box(Modifier.fillMaxWidth().background(Ui.c.surface).navigationBarsPadding().padding(12.dp)) {
        fun say(yes: Boolean) = a.run { engine.wakes.agree(w.id, yes, yes && every); Timers.plan(c, engine) }
        if (w.yes == Yes.YES) Button(if (w.here) "Do not wake me" else "Ring on this phone instead", Modifier.fillMaxWidth(), Btn.OUTLINE) { say(!w.here) }
        else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (w.yes == Yes.OPEN) Button("No", Modifier.weight(1f), Btn.OUTLINE) { say(false) }
            Button("Yes, wake me", Modifier.weight(1f)) { say(true) }
        }
    }
}

/** What this phone needs so that it surely rings, with the way to each switch; and answering by speaking. */
@Composable
internal fun Needs() {
    val a = LocalActs.current; val c = LocalContext.current
    val (access, seen) = rememberAccess(); val s by a.engine.settings.collectAsStateWithLifecycle()
    val x = remember(seen) { Morning.unable(c) }
    LaunchedEffect(x) { a.run { engine.wakes.able(x) } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) a.run { engine.save { it.copy(wakeBySpeech = true) } } else a.say("Without the microphone the buttons remain.") }
    var voice by remember { mutableStateOf(true) }
    LaunchedEffect(s.wakeSpeaks, seen) { voice = !s.wakeSpeaks || MorningVoice.ready(c) }
    Card(out = 0.dp) {
        if (x == 0) Item("This phone is ready", "It rings also while it sleeps, without the internet and after a restart", R.drawable.ic_check_circle)
        if (x and Unable.ALARM != 0) Item("Allow alarms", "Without this it may ring some minutes late", R.drawable.ic_alarm) { access.askExact() }
        if (x and Unable.NOTICE != 0) Item("Allow notifications", "Without them nothing can ring", R.drawable.ic_notifications) { access.openNotifications() }
        if (x and Unable.SCREEN != 0) Item("Allow the page before the locked screen", "Without it only a small note comes, with the sound", R.drawable.ic_call) { access.askFullScreen() }
        if (x and Unable.BATTERY != 0) Item("The battery saver holds the app back", "Allow it to work in the background", R.drawable.ic_bolt) { access.openDetails() }
        if (x and Unable.HUSH != 0) Item("Do not disturb is on, with total silence", "Allow alarms there, or nothing can be heard", R.drawable.ic_notifications_off) { runCatching { c.startActivity(android.content.Intent("android.settings.ZEN_MODE_SETTINGS")) } }
        if (x and Unable.QUIET != 0) Item("The alarms of this phone are silent", "Turn up the volume of alarms, or it only trembles", R.drawable.ic_notifications_off) { runCatching { c.startActivity(android.content.Intent(android.provider.Settings.ACTION_SOUND_SETTINGS)) } }
        Toggle("It speaks to you", "After “I am coming” your phone says who wakes you and reads the words out, and says when it rings again. With a voice that is on this phone, never over the internet.", s.wakeSpeaks, icon = R.drawable.ic_volume_up) { on -> a.run { engine.save { it.copy(wakeSpeaks = on) } } }
        if (s.wakeSpeaks && !voice) Item("No voice on this phone yet", "It rings all the same. Android can fetch a voice: touch here for its settings", R.drawable.ic_volume_up) { runCatching { c.startActivity(android.content.Intent("com.android.settings.TTS_SETTINGS")) } }
        Toggle("Answer by speaking", "After “I am coming” the phone listens for a moment, in Tamil or English. It understands you by itself, and nothing is kept.", s.wakeBySpeech, icon = R.drawable.ic_mic) { on ->
            if (on && !access.has(Manifest.permission.RECORD_AUDIO)) ask.launch(Manifest.permission.RECORD_AUDIO) else a.run { engine.save { it.copy(wakeBySpeech = on) } }
        }
        if (s.wakeBySpeech) Speech(s.wakeTongue)
    }
}

/** The language of the answer, the small recogniser for it, and a try before it is needed. */
@Composable
private fun Speech(code: String) {
    val a = LocalActs.current; val c = LocalContext.current; val ears = a.graph.tongues; val t = Tongues.of(code)
    val coming by ears.coming.collectAsStateWithLifecycle(); val turn by ears.turn.collectAsStateWithLifecycle()
    val here = remember(t, turn) { ears.has(t) }
    var ask by remember { mutableStateOf(false) }; var tries by remember { mutableStateOf(false) }; var heard by remember { mutableStateOf("") }
    Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp)) { Tongues.ALL.forEach { x -> Chip(x.name, x.code == t.code) { tries = false; heard = ""; a.run { engine.save { it.copy(wakeTongue = x.code) } } } } }
    if (ears.can) Item(if (here) "It understands ${t.name}" else if (coming?.first == t.code) "It comes, ${((coming?.second ?: 0f) * 100).toInt()} %" else "Get what it needs for ${t.name}", if (here) "Touch to remove it, ${size(c, t.size)}" else if (coming != null) "You can go on meanwhile" else "${size(c, t.size)}, once, from GitHub. Afterwards nothing you say leaves this phone.", if (here) R.drawable.ic_check_circle else R.drawable.ic_download, onClick = if (coming != null) null else ({ ask = true }))
    val near = remember { BringIntoViewRequester() }; LaunchedEffect(tries, heard) { if (tries) { delay(80); near.bringIntoView() } }
    Column(Modifier.bringIntoViewRequester(near)) {
        if (tries) Column(Modifier.fillMaxWidth().padding(12.dp).clip(Shape.m).dawn(0.4f, true, card = true).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) { Hearing(code) { said, _ -> heard = said } }
        else Item("Try it", "Say “I'm awake” or “5 minutes more”", R.drawable.ic_mic) { heard = ""; tries = true }
        if (heard.isNotEmpty()) Say("“$heard”: " + when (val r = WakeWords.of(heard)) { WakeReply.Awake -> "you are awake."; WakeReply.Stop -> "not today."; is WakeReply.Later -> "again in ${r.minutes} minutes."; null -> "not understood. It would ask again." }, Type.body, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    }
    if (ask) Ask(if (here) "Remove it?" else "Download ${size(c, t.size)}?", if (here) without(t.name) else "It is the open recogniser tinyASR. It stays on this phone and works without the internet.", if (here) "Remove" else "Download", danger = here, onNo = { ask = false }) { ask = false; if (here) ears.drop(t) else ears.fetch(t) { a.fault(it) } }
}

private fun flagWords(flags: Int, name: String): String? = when {
    flags and Unable.NOTICE != 0 -> "The phone of $name does not allow notifications. It cannot ring like that."
    flags and Unable.ALARM != 0 -> "The phone of $name does not allow exact alarms. It may ring some minutes late."
    flags and Unable.HUSH != 0 -> "Do not disturb is on there and lets no alarm through just now."
    flags and Unable.QUIET != 0 -> "The alarms of that phone are silent just now."
    flags and Unable.SCREEN != 0 -> "The page cannot come before the locked screen there. It rings all the same."
    flags and Unable.BATTERY != 0 -> "The battery saver holds the app back there."
    else -> null
}
/** Says how late it is there when it is another hour than here. */
private fun apart(w: WakeUp, name: String): String? { val by = w.offset - ZoneId.systemDefault().rules.getOffset(Instant.now()).totalSeconds / 60; return if (w.said == 0L || by == 0) null else "$name is ${kotlin.math.abs(by) / 60} h" + (kotlin.math.abs(by) % 60).let { if (it > 0) " $it min" else "" } + (if (by > 0) " ahead of you" else " behind you") }

/** A recording for the morning, at most a minute. */
internal class VoiceTake(private val c: Context) {
    var on by mutableStateOf(false); private set
    var done by mutableStateOf<Triple<File, Long, String>?>(null); private set
    var millis by mutableLongStateOf(0L)
    private var mic: Mic? = null
    fun start(): Boolean { drop(); val m = Rig.mic(c); return try { m.start(); mic = m; on = true; true } catch (_: Exception) { m.cancel(); false } }
    fun look() { mic?.let { it.level(); millis = it.millis; if (millis >= 60_000) stop() } }
    fun stop() { val m = mic ?: return; mic = null; on = false; done = m.finish(); millis = done?.second ?: 0 }
    fun drop() { mic?.cancel(); mic = null; on = false; done?.first?.delete(); done = null; millis = 0 }
    /** What was recorded, for the page that is made anew when the phone is turned; it ends there, and the microphone is free. */
    fun kept(): List<String> { stop(); return done?.let { (f, ms, wave) -> listOf(f.path, "$ms", wave) }.orEmpty() }
    fun back(x: List<String>) { if (x.size == 3) File(x[0]).takeIf { it.exists() }?.let { done = Triple(it, x[1].toLongOrNull() ?: 0, x[2]); millis = done!!.second } }
}

/**
 * A recording that lasts as long as its page or sheet does, also when the phone is turned, the page is made anew, or the lock of the app covers it: a
 * running one ends then, and what was said is there. It ends as well when the app is left or a call comes. With the page it goes, and the microphone is free.
 */
@Composable
internal fun rememberVoiceTake(): VoiceTake {
    val g = LocalActs.current.graph; val c = LocalContext.current; val page = LocalActivity.current
    val v = rememberSaveable(saver = listSaver<VoiceTake, String>({ it.kept() }) { x -> VoiceTake(c).also { it.back(x) } }) { VoiceTake(c) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { v.stop() }
    val busy by g.calls.busy.collectAsStateWithLifecycle(); LaunchedEffect(busy) { if (busy) v.stop() }
    DisposableEffect(v) { onDispose { if (page != null && !page.isFinishing && (page.isChangingConfigurations || page.isDestroyed || g.lock.shown.value)) v.stop() else v.drop() } }
    return v
}

@Composable
private fun VoicePart(v: VoiceTake, had: Boolean) {
    val a = LocalActs.current; val access = rememberAccess().first
    fun go() { a.graph.voice.pause(); if (a.graph.calls.busy.value) a.say("End the call first. Then you can record.") else if (!v.start()) a.say("The microphone is in use by another app.") }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) go() else a.say("Allow the microphone to record your voice.") }
    LaunchedEffect(v.on) { while (v.on) { v.look(); delay(200) } }
    val s = (v.millis / 1000).toInt(); val long = "%d:%02d".format(s / 60, s % 60)
    Card(out = 0.dp) {
        when {
            v.on -> Item("Recording $long", "Touch to stop. A minute at most.", R.drawable.ic_stop) { v.stop() }
            v.done != null -> Item("Your voice, $long", "Touch to record it anew", R.drawable.ic_mic) { go() }
            else -> Item(if (had) "Record another one" else "Record your voice", if (had) "The one you sent stays until then" else "It also stands in the chat, where both of you can hear it", R.drawable.ic_mic) { if (access.has(Manifest.permission.RECORD_AUDIO)) go() else ask.launch(Manifest.permission.RECORD_AUDIO) }
        }
    }
}

/** A wake-up in its chat: who, when, and for the one who is asked the way to answer. */
@Composable
internal fun WakePiece(id: String, mine: Boolean, quiet: androidx.compose.ui.graphics.Color, meta: @Composable () -> Unit) {
    val a = LocalActs.current; val nav = LocalNav.current; val c = LocalContext.current
    val w by remember(id) { a.dao.wakeFlow(id) }.collectAsStateWithLifecycle(null)
    val all by remember { a.dao.everyoneFlow() }.collectAsStateWithLifecycle(emptyList())
    val x = w ?: return Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) { Say("A wake-up that is no longer here", Type.bubble, color = quiet); meta() }
    val own = x.maker == x.sleeper; val name = all.find { it.id == (if (mine) x.sleeper else x.maker) }?.shown ?: "Your contact"
    Column(Modifier.clickable(onClickLabel = "Open the wake-up") { nav.go(Page.Wake(x.chat, x.id)) }.padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.clip(Shape.m).dawn(if (x.state == Woken.AWAKE) 1f else if (x.yes == Yes.YES) 0.7f else 0.3f, true, card = true).padding(horizontal = 14.dp, vertical = 12.dp)) { Say(minuteWords(c, x.minute), Type.titleSmall, color = Night.text) }
            Column(Modifier.weight(1f, false)) { Say(if (own) "Wake-up" else if (mine) "You wake $name" else "$name wakes you", Type.bubble); Say(wakeWhen(c, x), Type.caption, color = quiet) }
        }
        if (x.text.isNotEmpty()) Say(x.text, Type.bubble)
        Say(wakeState(c, x, name, mine, own), Type.caption, color = quiet)
        meta()
    }
}
