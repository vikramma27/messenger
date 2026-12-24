package app.relay.ui

import android.Manifest
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.size
import app.relay.R
import app.relay.ai.Assistant
import app.relay.ai.Assistant.Task
import app.relay.ai.MODELS
import app.relay.ai.Mind
import app.relay.ai.Simple
import app.relay.core.Hit
import app.relay.core.Message
import app.relay.core.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

val TONGUES = listOf("en" to "English", "ta" to "தமிழ்", "tl" to "Tanglish")
/** From this many new messages on, summing them up saves time. */
const val MANY = 20
private const val NO_MODEL = "This needs a language model on your phone. Choose one in the assistant's settings; it is downloaded once and then works without the internet."

/** One question and its answer. The page keeps them only while the app runs. */
class Turn(val task: Task, val shown: String, val source: String, val chat: String?) {
    var text by mutableStateOf("")
    var busy by mutableStateOf(true)
    var bad by mutableStateOf(false)
    /** The messages the answer is made of. */
    var found by mutableStateOf(emptyList<Hit>())
    var nothing by mutableStateOf(false)
    var job: Job? = null
}

private object Talk { val turns = mutableStateListOf<Turn>() } // survives a change of tab, is gone with the app

private fun Acts.run(t: Turn, flow: suspend Assistant.() -> Flow<String>?) {
    t.busy = true; t.bad = false; t.text = ""
    t.job = graph.scope.launch {
        try { val f = graph.assistant.flow(); if (f == null) { t.text = NO_MODEL; t.bad = true } else f.collect { t.text = it } }
        catch (x: CancellationException) { throw x }
        catch (x: Exception) { t.text = when { x.message?.contains("busy", true) == true || x.message?.contains("quota", true) == true -> "The model is busy. Try again in a moment."; else -> "That did not work. Try a shorter text, or another model in the settings." }; t.bad = true }
        finally { t.busy = false }
    }
}

@Composable
fun AssistantTab() {
    val a = LocalActs.current
    val nav = LocalNav.current
    val brain = a.graph.assistant
    val s by a.engine.settings.collectAsStateWithLifecycle()
    val mind by brain.mind.collectAsStateWithLifecycle()
    val scope by brain.scope.collectAsStateWithLifecycle()
    var text by remember { mutableStateOf("") }
    var task by remember { mutableStateOf(Task.ASK) }
    var pick by remember { mutableStateOf<Task?>(null) }
    val turns = Talk.turns
    val at = rememberLazyListState()
    LaunchedEffect(s.ai, s.aiEngine) { brain.wake() }
    LaunchedEffect(turns.size) { if (turns.isNotEmpty()) at.animateScrollToItem(turns.size) }

    fun send(t: Task, body: String, chat: Pair<String, String>?, new: Int = 0, alone: Boolean = false) {
        val shown = when (t) { Task.SUM -> if (new > 0) "Sum up $new new messages in ${chat?.second}" else "Sum up ${chat?.second ?: "the chat"}"; Task.REPLY -> "Draft a reply to ${chat?.second ?: "this"}"; else -> body }
        val turn = Turn(t, shown, body, chat?.first)
        turns += turn
        a.run(turn) {
            when {
                t == Task.SUM && chat != null -> summary(chat.first, if (new > 0) new else 50)
                chat != null -> { val l = lines(chat.first).joinToString("\n") { "${it.first}: ${it.second}" }; ask(if (t == Task.REPLY) Task.REPLY else Task.ASK, if (body.isEmpty()) l else "$l\n\nQuestion about these messages: $body") }
                t == Task.ASK && !alone -> {
                    val all = find(body)
                    turn.found = all.asReversed(); turn.nothing = all.isEmpty()
                    if (all.isEmpty()) flowOf("I found nothing about this in your chats.") else answer(body, all) ?: flowOf("These messages fit your question. For an answer in words, choose a language model.")
                }
                else -> ask(t, body)
            }
        }
    }
    val fresh by brain.fresh.collectAsStateWithLifecycle()
    LaunchedEffect(fresh) { if (fresh > 0 && s.ai) { val n = fresh; brain.fresh.value = 0; scope?.let { send(Task.SUM, "", it, n) } } }

    Column(Modifier.fillMaxSize()) {
        TopBar("Assistant") {
            if (s.ai) (mind as? Mind.Ready)?.let { Chip(it.name, false) { nav.go(Page.Settings("assistant")) } }
            Menu(listOfNotNull(if (turns.isNotEmpty()) MenuItem("Clear this page", R.drawable.ic_delete) { turns.forEach { it.job?.cancel() }; turns.clear() } else null, MenuItem("Settings", R.drawable.ic_settings) { nav.go(Page.Settings("assistant")) }))
        }
        if (!s.ai) return@Column Empty("An assistant of your own", "It sums up long chats, translates between English, Tamil and Tanglish, and helps you write. It runs on this phone: nothing you ask and nothing it reads is sent anywhere.", Modifier.weight(1f), "Turn it on") { a.run { engine.save { it.copy(ai = true) } } }
        Say("Runs on this phone. It reads your chats here and sends nothing anywhere.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) { TONGUES.forEach { (id, n) -> Chip(n, s.aiLanguage == id) { a.run { engine.save { it.copy(aiLanguage = id) } } } } }
        LazyColumn(Modifier.weight(1f), at, PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item("top") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    MindCard(mind) { nav.go(Page.Settings("assistant")) }
                    if (turns.isEmpty()) {
                        Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) { Quick("Sum up a chat", R.drawable.ic_summarize, 0, Modifier.weight(1f)) { if (scope != null) send(Task.SUM, "", scope) else pick = Task.SUM }; Quick("Translate a text", R.drawable.ic_translate, 4, Modifier.weight(1f)) { task = Task.TRANSLATE } }
                        Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) { Quick("Rewrite my text", R.drawable.ic_edit_note, 6, Modifier.weight(1f)) { task = Task.REWRITE }; Quick("Draft a reply", R.drawable.ic_reply, 2, Modifier.weight(1f)) { if (scope != null) send(Task.REPLY, "", scope) else pick = Task.REPLY } }
                    }
                }
            }
            items(turns, { System.identityHashCode(it) }) { t -> TurnView(t, mind is Mind.Ready, { send(Task.ASK, t.source, null, alone = true) }) { how -> val n = Turn(Task.ASK, how, t.text, t.chat); turns += n; val from = t.text; a.run(n) { ask(Task.REWRITE, if (how == "Shorter") "Make this much shorter:\n$from" else from, TONGUES.find { it.second == how }?.first ?: s.aiLanguage) } } }
        }
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(6.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                if (scope != null) scope?.let { Chip("Reading: ${it.second}, last 50 messages  ✕", true) { brain.scope.value = null } }
                else if (task == Task.ASK) Chip("Only one chat", false) { pick = Task.ASK }
                if (task != Task.ASK) Chip((if (task == Task.TRANSLATE) "Translate to ${TONGUES.first { it.first == s.aiLanguage }.second}" else "Rewrite") + "  ✕", true) { task = Task.ASK }
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Field(text, { text = it.take(4_000) }, "", Modifier.weight(1f), when (task) { Task.TRANSLATE -> "Text to translate"; Task.REWRITE -> "Text to rewrite"; else -> if (scope != null) "Ask about this chat" else "Ask about your chats" }, single = false, lines = 5, end = if (brain.canHear) ({ Dictate(s.aiLanguage, { text }) { text = it.take(4_000) } }) else null)
                val last = turns.lastOrNull()
                if (last?.busy == true) IconBtn(R.drawable.ic_close, "Stop", tint = Ui.c.ink) { last.job?.cancel() }
                else Box(Modifier.padding(start = 8.dp, bottom = 3.dp).size(52.dp).clip(Shape.full).background(if (text.isBlank()) Ui.c.surface3 else Ui.c.ink).clickable(enabled = text.isNotBlank(), onClickLabel = "Send") { send(task, text.trim(), scope.takeIf { task == Task.ASK }); text = "" }.semantics { contentDescription = "Send" }, Alignment.Center) { Glyph(R.drawable.ic_arrow_upward, tint = if (text.isBlank()) Ui.c.text3 else Ui.c.onInk) }
            }
        }
    }
    pick?.let { t -> PickChats(when (t) { Task.SUM -> "Sum up which chat?"; Task.ASK -> "Ask about which chat?"; else -> "Reply to which chat?" }, 1, { pick = null }) { ids -> pick = null; a.run {
        val c = dao.chatFlow(ids.first()).first()
        if (c != null) if (t == Task.ASK) brain.scope.value = ids.first() to c.shown else send(t, "", ids.first() to c.shown, if (t == Task.SUM && c.chat.unread >= MANY) c.chat.unread else 0)
    } } }
}

@Composable
private fun Quick(text: String, icon: Int, dye: Int, modifier: Modifier, onClick: () -> Unit) = Column(modifier.fillMaxHeight().heightIn(min = 104.dp).clip(Shape.l).background(Ui.c.dyes[dye].tint).clickable(onClick = onClick).padding(16.dp), Arrangement.SpaceBetween) {
    Glyph(icon, tint = Ui.c.dyes[dye].solid, size = 28.dp)
    Say(text, Type.label)
}

/** What is missing, or how far the download is. Shows nothing when all is well. */
@Composable
private fun MindCard(m: Mind, onSettings: () -> Unit) {
    val a = LocalActs.current
    when (m) {
        is Mind.Simple -> Card(out = 0.dp) { Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
            Say(if (m.phone) "This phone has its own model" else "Simple helpers are on", Type.titleSmall)
            Say(if (m.phone) "Android can fetch it. It is shared by all apps." else "Without a language model the assistant can only pick out questions, dates and links, and suggest common replies. To translate, rewrite and answer, choose a model.", Type.bodySmall, color = Ui.c.text2)
            Button(if (m.phone) "Get it" else "Choose a model", small = true, kind = Btn.TONAL) { if (m.phone) a.graph.assistant.fetch(Assistant.PHONE) else onSettings() }
        } }
        is Mind.Loading -> Card(out = 0.dp) { Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            if (m.share > 0f) ProgressRing(m.share, 28.dp) else Spinner()
            Say(if (m.waits) "${(m.share * 100).toInt()} % of the model is here. The rest follows by itself when the right connection is there." else if (m.share > 0f) "Downloading the model, ${(m.share * 100).toInt()} %. You can leave the app." else "Downloading the model", Type.bodySmall, Modifier.weight(1f))
            Button("Stop", kind = Btn.TEXT, small = true) { a.graph.assistant.stopFetching() }
        } }
        else -> Unit
    }
}

@Composable
private fun TurnView(t: Turn, ready: Boolean, onAlone: () -> Unit, onMore: (String) -> Unit) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    Say(t.shown, Type.body, Modifier.align(Alignment.End).widthIn(max = 320.dp).clip(Shape.l).background(Ui.c.ink).padding(horizontal = 16.dp, vertical = 11.dp), Ui.c.onInk)
    Answer(t.text, t.busy, t.bad, t.chat, if (ready && !t.bad && !t.nothing) onMore else null)
    if (t.nothing && ready) Chip("Answer without my chats", false, onClick = onAlone)
    if (t.found.isNotEmpty()) Found(t.found)
}

/** Where an answer comes from. A tap opens the message in its chat. */
@Composable
private fun Found(all: List<Hit>) {
    val nav = LocalNav.current
    val c = LocalContext.current
    var more by remember(all) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(start = 32.dp), Arrangement.spacedBy(6.dp)) {
        Say(if (all.size == 1) "From one message" else "From ${all.size} messages", Type.captionBold, color = Ui.c.text2)
        (if (more) all else all.take(3)).forEach { h ->
            Column(Modifier.fillMaxWidth().clip(Shape.m).background(Ui.c.surface2).clickable(onClickLabel = "Open the message") { nav.talk(h.message.chat, h.message.guid) }.padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(2.dp)) {
                Say(listOfNotNull(h.title, (if (h.message.mine) "You" else h.senderName)?.takeIf { it != h.title }, dayAndTime(c, h.message.at)).joinToString(" · "), Type.caption, color = Ui.c.text2, lines = 1)
                Say(h.message.body, Type.bodySmall, lines = 2)
            }
        }
        if (all.size > 3) Chip(if (more) "Fewer" else "All ${all.size}", false) { more = !more }
    }
}

/** A note, never a bubble: nobody should take it for a person. */
@Composable
private fun Answer(text: String, busy: Boolean, bad: Boolean, chat: String?, onMore: ((String) -> Unit)?) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val p = Ui.c
    val pull = if (busy && !Ui.still) androidx.compose.animation.core.rememberInfiniteTransition(label = "sewing").animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(700, easing = androidx.compose.animation.core.LinearEasing)), label = "pull").value else 0f
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        // The answer hangs from a needle: a dotted thread, because a machine wrote it and nobody has tied it yet.
        androidx.compose.foundation.Canvas(Modifier.width(32.dp).fillMaxHeight()) {
            val x = 10.dp.toPx(); val tip = 30.dp.toPx(); val color = if (bad) p.warn else p.text; val gap = 9.dp.toPx()
            drawLine(if (bad) p.warn else p.lineStrong, androidx.compose.ui.geometry.Offset(x, tip), androidx.compose.ui.geometry.Offset(x, size.height), 2.4.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round, androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 6.dp.toPx()), pull * gap))
            val w = 3.4.dp.toPx()
            drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(x, 0f); quadraticTo(x + w, tip * 0.55f, x + w * 0.8f, tip * 0.8f); quadraticTo(x, tip * 1.12f, x - w * 0.8f, tip * 0.8f); quadraticTo(x - w, tip * 0.55f, x, 0f); close() }, color)
            drawOval(p.bg, androidx.compose.ui.geometry.Offset(x - 1.1.dp.toPx(), tip * 0.66f), androidx.compose.ui.geometry.Size(2.2.dp.toPx(), 6.dp.toPx()))
        }
        Column(Modifier.weight(1f).padding(top = 6.dp, bottom = 10.dp), Arrangement.spacedBy(10.dp)) {
            Say(if (busy) "Thinking on this phone\u2026" else "Assistant", Type.captionBold, color = p.text2)
            if (text.isNotEmpty()) SelectionContainer { Say(text, Type.body, Modifier.semantics { if (!busy) liveRegion = LiveRegionMode.Polite }) }
            if (!busy && text.isNotEmpty() && !bad) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Chip("Copy", false) { copy(c, text) }
                if (chat != null) Chip("Insert in chat", false) { a.run { chats.change(chat) { it.copy(draft = text) }; nav.talk(chat) } }
                if (onMore != null) { Chip("Shorter", false) { onMore("Shorter") }; TONGUES.forEach { (_, n) -> Chip(n, false) { onMore(n) } } }
            }
        }
    }
}

@Composable
private fun Dictate(language: String, had: () -> String, onText: (String) -> Unit) {
    val a = LocalActs.current
    val c = LocalContext.current
    var job by remember { mutableStateOf<Job?>(null) }
    fun go() { val before = had().trim(); job = a.graph.scope.launch { try { a.graph.assistant.ears.listen(if (language == "en") "en-IN" else "ta-IN").collect { onText("$before $it".trim()) } } catch (x: CancellationException) { throw x } catch (x: Exception) { a.say(explain(x)) } finally { job = null } } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) go() else a.say("Allow the microphone in Android's settings to speak instead of typing.") }
    IconBtn(if (job != null) R.drawable.ic_close else R.drawable.ic_mic, if (job != null) "Stop listening" else "Speak", tint = if (job != null) Ui.c.danger else Ui.c.text2) {
        if (job != null) job?.cancel() else if (ContextCompat.checkSelfPermission(c, Manifest.permission.RECORD_AUDIO) == 0) go() else ask.launch(Manifest.permission.RECORD_AUDIO)
    }
}

/** From the menu of one message. */
@Composable
fun AssistSheet(m: Message, onClose: () -> Unit) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val s by a.engine.settings.collectAsStateWithLifecycle()
    val mind by a.graph.assistant.mind.collectAsStateWithLifecycle()
    var turn by remember { mutableStateOf<Turn?>(null) }
    LaunchedEffect(Unit) { a.graph.assistant.wake() }
    fun go(t: Task, language: String = s.aiLanguage) { turn?.job?.cancel(); val n = Turn(t, "", m.body, m.chat); turn = n; a.run(n) { ask(t, m.body, language) } }
    Sheet({ turn?.job?.cancel(); onClose() }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
            Say("Help with this message", Type.title)
            Say("The assistant reads only this message, on this phone.", Type.caption, color = Ui.c.success)
            Say(m.body, Type.bodySmall, Modifier.fillMaxWidth().clip(Shape.s).background(Ui.c.surface2).padding(12.dp), Ui.c.text2, 6)
            if (mind is Mind.Simple || mind is Mind.Loading) MindCard(mind) { onClose(); nav.go(Page.Settings("assistant")) }
            Section("Translate to")
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { TONGUES.filter { it.first != Simple.language(m.body) }.forEach { (id, n) -> Chip(n, false) { go(Task.TRANSLATE, id) } } }
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Chip("Explain", false) { go(Task.EXPLAIN) }
                if (!m.mine) Chip("Draft a reply", false) { go(Task.REPLY, Simple.language(m.body)) }
                if (m.mine) Chip("Write it better", false) { go(Task.REWRITE, Simple.language(m.body)) }
            }
            turn?.let { Answer(it.text, it.busy, it.bad, m.chat, null) }
        }
    }
}

/** The assistant's part of the settings. */
@Composable
fun AssistantPart(s: Settings, set: ((Settings) -> Settings) -> Unit) {
    val a = LocalActs.current
    val c = LocalContext.current
    val brain = a.graph.assistant
    val mind by brain.mind.collectAsStateWithLifecycle()
    val failed by brain.failed.collectAsStateWithLifecycle()
    var drop by remember { mutableStateOf<app.relay.ai.Model?>(null) }
    var load by remember { mutableStateOf<app.relay.ai.Model?>(null) }
    LaunchedEffect(s.ai) { brain.wake() }
    Toggle("Assistant", "Sums up, translates and helps you write. It runs on this phone and sends nothing.", s.ai, icon = R.drawable.ic_assist) { x -> set { it.copy(ai = x) } }
    if (!s.ai) return
    Toggle("Suggest replies", "Up to three short answers above the text field.", s.aiReplies) { x -> set { it.copy(aiReplies = x) } }
    Section("Answers in")
    TONGUES.forEach { (id, n) -> Choice(n, null, s.aiLanguage == id) { set { it.copy(aiLanguage = id) } } }
    Section("Language model")
    Say("The first use downloads the model once from huggingface.co. The site sees your internet address and which model you take, nothing else. You can remove it at any time.", Type.bodySmall, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), Ui.c.text2)
    failed?.let { Say(when (it.message) { "no_space" -> "There is not enough free space on this phone."; "damaged" -> "The download arrived damaged and was removed. Try again."; else -> "The download stopped. Try again: it goes on where it stopped." }, Type.bodySmall, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), Ui.c.danger) }
    MindCard(mind) {}
    Choice("The best this phone has", (mind as? Mind.Ready)?.let { "In use: ${it.name}" } ?: "Nothing yet", s.aiEngine.isEmpty()) { a.run { brain.choose("") } }
    MODELS.forEach { m ->
        val has = remember(mind) { brain.models.has(m) }
        val fits = brain.memory >= m.memory
        Item("${m.name} · ${size(c, m.size)}", if (fits) m.about else "${m.about} This phone has ${brain.memory} GB, so it may be slow or stop.", R.drawable.ic_download, enabled = mind !is Mind.Loading, end = {
            if (has) { if (s.aiEngine == m.id) Glyph(R.drawable.ic_check, tint = Ui.c.ink, label = "In use"); IconBtn(R.drawable.ic_delete, "Remove ${m.name}") { drop = m } }
        }) { if (has) a.run { brain.choose(m.id) } else load = m }
    }
    load?.let { m ->
        val wifi = remember { c.getSystemService(ConnectivityManager::class.java).let { n -> n.getNetworkCapabilities(n.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true } }
        Ask("Download ${size(c, m.size)}?", if (wifi) "You are on Wi-Fi. It goes on when you leave the app, and only over Wi-Fi." else "You are not on Wi-Fi. This would use ${size(c, m.size)} of your mobile data.", if (wifi) "Download" else "Use mobile data", danger = false, no = "Not now", onNo = { load = null },
            extra = if (wifi) null else ({ Button("Wait for Wi-Fi", kind = Btn.TONAL, small = true) { load = null; brain.fetch(m.id) } })) { load = null; brain.fetch(m.id, !wifi) }
    }
    Section("Voice messages")
    Say(if (brain.canHear) "This phone can turn voice into text. Tap the text sign on a voice message; the language can be changed there and is kept for each person." else "This phone cannot turn voice into text. That needs Android 13 and Android's own speech recognition.", Type.bodySmall, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), Ui.c.text2)
    drop?.let { m -> Ask("Remove this model?", "It frees ${size(c, m.size)}. You can download it again later.", "Remove", onNo = { drop = null }) { drop = null; a.run { brain.drop(m) } } }
}
