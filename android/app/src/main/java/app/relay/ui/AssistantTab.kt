package app.relay.ui

import android.Manifest
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import kotlinx.coroutines.flow.collectLatest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.layout.size
import app.relay.R
import app.relay.ai.Own
import app.relay.ai.Assistant
import app.relay.ai.Assistant.Task
import app.relay.ai.Mind
import app.relay.ai.Recall
import app.relay.ai.Simple
import app.relay.core.ChatKind
import app.relay.core.Hit
import app.relay.core.Message
import app.relay.core.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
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
    /** What was lifted out of a message, when the answer is just that. */
    var fact by mutableStateOf<Fact?>(null)
    /** The person stopped it: what is there is not the whole answer. */
    var cut by mutableStateOf(false)
    var job: Job? = null
}

/** The thing itself as it stands in [hit]: a day, a place, a number, or with [quote] the whole sentence. [means] is the day it comes to; [also] was written too. */
class Fact(val hit: Hit, val said: String, val means: String?, val quote: Boolean, val also: String?)

internal object Talk { // survives a change of tab, is gone with the app
    val turns = mutableStateListOf<Turn>()
    /** What was said about chats that are hidden or gone by now goes with them. */
    fun forget(gone: (String) -> Boolean) {
        turns.filter { t -> t.chat?.let(gone) == true || t.found.any { gone(it.message.chat) } }.forEach { it.job?.cancel(); turns -= it }
    }
}

/** What to say when no answer came. */
internal fun refusal(x: Exception) = when ((x as? Own.Refused)?.why) {
    Own.Why.BUSY -> "The phone's model is busy with another app. Try again in a moment."
    Own.Why.REST -> "Android lets each app use its model only for a while, to save the battery. Try again later, or use a downloaded model."
    Own.Why.HIDDEN -> "Android's model only answers while the app is open. Stay here and try again."
    Own.Why.LONG -> "That is too much text for the phone's model. Try a shorter piece."
    Own.Why.GONE -> "Android's model is not there at the moment. Look in the assistant's settings."
    else -> if (x.message == app.relay.ai.LOST) NO_ANSWER else "That did not work. Try a shorter text, or another model in the settings."
}

/** Said when a model ends without a word, or thinks on without an answer. */
internal const val NO_ANSWER = "No answer came. Try again, ask in fewer words, or choose another model in the settings."

private fun Acts.run(t: Turn, flow: suspend Assistant.() -> Flow<String>?) {
    t.busy = true; t.bad = false; t.text = ""
    t.job = graph.scope.launch {
        try { val f = graph.assistant.flow(); if (f == null) { t.text = NO_MODEL; t.bad = true } else { f.collect { t.text = it }; if (t.text.isBlank()) { t.text = NO_ANSWER; t.bad = true } } }
        catch (x: CancellationException) { throw x }
        catch (x: Exception) { t.text = refusal(x); t.bad = true }
        finally { t.busy = false }
    }
}

/** The assistant itself; [AssistantTab] says when it may be seen. */
@Composable
internal fun AssistantRoom() {
    val a = LocalActs.current
    val nav = LocalNav.current
    val brain = a.graph.assistant
    val s by a.engine.settings.collectAsStateWithLifecycle()
    val mind by brain.mind.collectAsStateWithLifecycle()
    val scope by brain.scope.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") } // waits through the lock and a visit to the settings
    var task by rememberSaveable { mutableStateOf(Task.ASK) }
    var pick by remember { mutableStateOf<Task?>(null) }
    val turns = Talk.turns
    val at = rememberLazyListState()
    val keys = LocalSoftwareKeyboardController.current
    LaunchedEffect(s.ai, s.aiEngine) { brain.wake() }

    fun send(t: Task, body: String, chat: Pair<String, String>?, new: Int = 0, alone: Boolean = false) {
        val shown = when (t) { Task.SUM -> if (new > 0) "Sum up $new new messages in ${chat?.second}" else "Sum up ${chat?.second ?: "the chat"}"; Task.REPLY -> "Draft a reply to ${chat?.second ?: "this"}"; else -> body }
        val turn = Turn(t, shown, body, chat?.first)
        turns += turn
        a.run(turn) {
            when {
                t == Task.SUM && chat != null -> summary(chat.first, if (new > 0) new else 50)
                t == Task.REPLY && chat != null -> aboutChat(chat.first, true, body)
                t == Task.ASK && !alone -> {
                    val r = recall(body, chat?.first)
                    val told = r.told; val from = r.source
                    turn.found = r.all; turn.nothing = r.all.isEmpty()
                    val ready = speaks()
                    when {
                        // The thing itself is there: it is given as it was written, at once and without a model, which could only make mistakes in it.
                        told?.said != null && from != null && (!told.whole || !ready) -> { turn.fact = Fact(from, told.said, told.means, told.whole, r.also); flowOf(told.said) }
                        chat != null && ready -> aboutChat(chat.first, false, body, r.all.sortedBy { it.message.at })
                        r.all.isEmpty() -> if (chat != null && lines(chat.first, 1).isEmpty() && lines(chat.first).isEmpty()) flowOf(app.relay.ai.NOTHING_WRITTEN) else flowOf(NOTHING_FOUND + if (chat != null) "this chat." else "your chats.")
                        else -> (if (ready) answer(body, r.all.sortedBy { it.message.at }) else null) ?: flowOf(if (told == null && r.all.size > 1) NOT_CLEAR else NEAREST)
                    }
                }
                // A text to rewrite stays in its own language, whatever the chip says.
                else -> if (t == Task.REWRITE) rewrite(body) else ask(t, body)
            }
        }
    }
    val fresh by brain.fresh.collectAsStateWithLifecycle()
    LaunchedEffect(fresh) { if (fresh > 0 && s.ai) { val n = fresh; brain.fresh.value = 0; scope?.let { send(Task.SUM, "", it, n) } } }

    // What is left over the keyboard decides what may stand beside the field: on the smallest phones the head alone filled it, and the field lay behind the keys.
    val near = androidx.compose.ui.platform.LocalDensity.current
    val window = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height
    val ime = WindowInsets.ime; val clock = WindowInsets.statusBars
    val typing by remember(near) { derivedStateOf { ime.getBottom(near) > 0 } } // not on every step of the keyboard's way
    val fits by remember(near, window) { derivedStateOf { if (ime.getBottom(near) == 0) ALL_OF_IT else with(near) { (window - ime.getBottom(near) - clock.getTop(near)).toDp() / fontScale.coerceIn(1f, 1.35f) }.let { if (it < 190.dp) ONLY_FIELD else if (it < 380.dp) WITH_BAR else ALL_OF_IT } } }
    val head = if (fits == ONLY_FIELD) Stand.NONE else if (fits == WITH_BAR || typing || turns.isNotEmpty()) Stand.SLIM else Stand.FULL
    HomeStage(Spot.ASSISTANT, stand = head, actions = {
        Menu(listOfNotNull(if (turns.isNotEmpty()) MenuItem("Clear this page", R.drawable.ic_delete) { turns.forEach { it.job?.cancel() }; turns.clear() } else null, MenuItem((mind as? Mind.Ready)?.let { "Model: ${it.name}" } ?: "Language model", R.drawable.ic_settings) { nav.go(Page.Settings("assistant")) }))
    }) { Column(Modifier.fillMaxSize()) {
        if (head > Stand.NONE) Spacer(Modifier.height(HEM_ROOM - 4.dp))
        if (!s.ai) return@Column Empty("An assistant of your own", "It finds what was said in your chats, sums up long ones, translates between English, Tamil and Tanglish, and helps you write. It runs on this phone: nothing you ask and nothing it reads is sent anywhere.", Modifier.weight(1f), "Turn it on", scene = Bare.BRAID) { a.run { engine.save { it.copy(ai = true) } } }
        // The threads of this person's own chats are spun into one: large while the page waits, a slim band while it answers or somebody types.
        val chats by remember { a.dao.chatListFlow() }.collectAsStateWithLifecycle(emptyList())
        val looks = LocalLooks.current
        val own = chats.filter { !it.chat.locked && !it.chat.archived }.map { looks.dye(it.chat.id) }.distinct().take(5)
        val dyes = (own + listOf(0, 4, 6, 2)).distinct().take(maxOf(4, own.size)).map { Ui.c.dyes[it].solid }
        val short = with(near) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp() } < 680.dp || near.fontScale > 1.3f // there the tasks need the room
        val talking = turns.isNotEmpty()
        // Where there is little room, over the keyboard or with large letters, the choice makes way for the answer. It stands at the top of the list then and is
        // never gone; which chat is read, the field says by itself, with the face and the name of it.
        val tight = with(near) { window.toDp() } / near.fontScale < 420.dp
        val beside = if (fits == ALL_OF_IT) !(tight && talking) else fits == WITH_BAR && !talking
        val alone = scope?.takeIf { !beside && task == Task.ASK }
        val about: @Composable (Modifier) -> Unit = { m ->
            Row(m.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                if (scope != null) scope?.let { Chip("Reading: ${it.second}  ✕", true) { brain.scope.value = null } }
                else if (task == Task.ASK) Chip("Only one chat", false) { pick = Task.ASK }
                if (task != Task.ASK) Chip((if (task == Task.TRANSLATE) "Translate to ${TONGUES.first { it.first == s.aiLanguage }.second}" else "Rewrite") + "  ✕", true) { task = Task.ASK }
            }
        }
        val offer = !talking && offers(s) // it has the room that the words of the head take otherwise
        val slim = short || talking || typing || offer
        val high by androidx.compose.animation.core.animateDpAsState(if (fits < ALL_OF_IT) 0.dp else if (slim) 40.dp else 92.dp, Motion.soft(Ui.still), label = "spindle")
        val bend = androidx.compose.animation.core.animateFloatAsState(if (talking) 1f else 0f, Motion.soft(Ui.still), label = "bend")
        if (high > 1.dp) Spindle(dyes, turns.lastOrNull()?.busy == true, (mind as? Mind.Loading)?.share, Modifier.fillMaxWidth().height(high), 16.dp + SPUN) { bend.value }
        if (!slim) Say("Ask your chats", Type.headline, Modifier.padding(horizontal = 20.dp).padding(top = 6.dp).semantics { heading() })
        // During a talk the room belongs to the talk: the head folds to the spun thread alone, and while somebody types the languages go too.
        Folds(!talking && fits == ALL_OF_IT) { Say(if (short) "Runs on this phone and sends nothing." else "Runs on this phone. It reads your chats here and sends nothing anywhere." + if (slim) "" else " Ask for a birthday, a place, an amount or any word that was written.", Type.bodySmall, Modifier.padding(horizontal = 20.dp).padding(top = if (slim) 6.dp else 0.dp), Ui.c.text2) }
        Folds((!talking || (!typing && !short)) && fits == ALL_OF_IT) { Row(Modifier.fillMaxWidth().then(if (talking) Modifier.drawBehind { spun((16.dp + SPUN).toPx(), 0f, size.height, dyes) }.padding(start = 28.dp) else Modifier).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) { TONGUES.forEach { (id, n) -> Chip(n, s.aiLanguage == id) { a.run { engine.save { it.copy(aiLanguage = id) } } } } } }
        LazyColumn(Modifier.weight(1f).then(followEnd(at, talking, turns.size) { turns.lastOrNull()?.fact != null }).spunInto(at, dyes, 16.dp + SPUN, if (head > Stand.NONE && high <= 1.dp) HEM_ROOM else 0.dp, talking).fades(at), at, PaddingValues(16.dp, if (short && !talking) 8.dp else 16.dp, 16.dp, 16.dp), verticalArrangement = Arrangement.spacedBy(BETWEEN)) {
            item("top") {
                // The spun thread comes down from the spindle to the first answer, behind whatever stands here.
                Column(Modifier.fillMaxWidth().drawBehind { if (talking) spun(SPUN.toPx(), -16.dp.toPx(), size.height + 1.dp.toPx(), dyes) }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!beside) about(Modifier.outBy(16.dp).padding(start = 16.dp + if (talking) BESIDE else 0.dp)) // up to the edge of the page: a long name has the room
                    if (offer) OfferLock() // once, where it is seen without looking for it
                    if (turns.isEmpty()) { // what it can do comes before what it is made of
                        Column(verticalArrangement = Arrangement.spacedBy(if (short) 4.dp else 10.dp)) { // all four in sight, on the smallest phone too
                            Pair2({ Quick("Sum up a chat", R.drawable.ic_summarize, 0, it, short) { if (scope != null) send(Task.SUM, "", scope) else pick = Task.SUM } }, { Quick("Translate a text", R.drawable.ic_translate, 4, it, short) { task = Task.TRANSLATE } })
                            Pair2({ Quick("Rewrite my text", R.drawable.ic_edit_note, 6, it, short) { task = Task.REWRITE } }, { Quick("Draft a reply", R.drawable.ic_reply, 2, it, short) { if (scope != null) send(Task.REPLY, "", scope) else pick = Task.REPLY } })
                        }
                    }
                    MindCard(mind) { nav.go(Page.Settings("assistant")) }
                }
            }
            items(turns, { System.identityHashCode(it) }) { t -> TurnView(t, dyes, t === turns.lastOrNull(), mind is Mind.Ready, { send(Task.ASK, t.source, null, alone = true) }) { how -> val n = Turn(Task.ASK, how, t.text, t.chat); turns += n; val from = t.text; a.run(n) { ask(Task.REWRITE, if (how == "Shorter") "Make this much shorter:\n$from" else from, TONGUES.find { it.second == how }?.first ?: app.relay.ai.Simple.language(from)) } } }
        }
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(6.dp)) {
            Folds(beside) { about(Modifier) }
            Row(verticalAlignment = Alignment.Bottom) {
                // The words in the empty field stand there whole: on a narrow phone, with large letters or beside a face there are fewer of them.
                val ruler = rememberTextMeasurer(); val room = with(near) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width - (24 + 60 + 32 + (if (brain.ears.can) 56 else 0) + if (alone != null) 34 else 0).dp.toPx() }
                fun fitting(vararg words: String) = words.firstOrNull { ruler.measure(it, Type.body.forText(it), softWrap = false, maxLines = 1).size.width <= room } ?: words.last()
                val hint = when { task == Task.TRANSLATE -> fitting("Text to translate", "Translate"); task == Task.REWRITE -> fitting("Text to rewrite", "Rewrite"); alone != null -> fitting("Ask about ${alone.second}", "About ${alone.second}", alone.second); scope != null -> fitting("Ask about this chat", "Ask this chat", "Ask"); else -> fitting("Ask about your chats", "Ask your chats", "Ask") }
                Field(text, { text = it.take(4_000) }, "", Modifier.weight(1f), hint, single = false, lines = 5, start = alone?.let { (id, name) -> ({ Box(Modifier.semantics { contentDescription = "Only this chat is read: $name" }) { val x = chats.firstOrNull { it.chat.id == id }; Avatar(id, name, x?.avatar, 26.dp, group = x?.chat?.kind == ChatKind.GROUP) } }) }, end = if (brain.ears.can) ({ Dictate(s.aiLanguage, { text }) { text = it.take(4_000) } }) else null)
                val last = turns.lastOrNull()
                // One round key in one place: it sends, and while an answer is written it stops it.
                @Composable fun key(name: String, sign: Int, on: Boolean, go: () -> Unit) = Box(Modifier.padding(start = 8.dp, bottom = 3.dp).size(52.dp).clip(Shape.full).background(if (on) Ui.c.ink else Ui.c.surface3).clickable(enabled = on, onClickLabel = name, onClick = go).semantics { contentDescription = name }, Alignment.Center) { Glyph(sign, tint = if (on) Ui.c.onInk else Ui.c.text3) }
                if (last?.busy == true) key("Stop", R.drawable.ic_close, true) { last.cut = true; last.job?.cancel() }
                else key("Send", R.drawable.ic_arrow_upward, text.isNotBlank()) { send(task, text.trim(), scope.takeIf { task == Task.ASK }); text = ""; keys?.hide() }
            }
        }
    } }
    pick?.let { t -> PickChats(when (t) { Task.SUM -> "Sum up which chat?"; Task.ASK -> "Ask about which chat?"; else -> "Reply to which chat?" }, 1, { pick = null }) { ids -> pick = null; a.run {
        val c = dao.chatFlow(ids.first()).first()
        if (c != null) if (t == Task.ASK) brain.scope.value = ids.first() to c.shown else send(t, "", ids.first() to c.shown, if (t == Task.SUM && c.chat.unread >= MANY) c.chat.unread else 0)
    } } }
}

/** How much of the page there is room for over the keyboard: only the field, the bar as well, or everything. */
private const val ONLY_FIELD = 0; private const val WITH_BAR = 1; private const val ALL_OF_IT = 2

/** A line of the head that is there or folded away; the page below takes its room without a jump. */
@Composable
private fun ColumnScope.Folds(shown: Boolean, content: @Composable () -> Unit) {
    val still = Ui.still
    AnimatedVisibility(shown, enter = if (still) EnterTransition.None else expandVertically(Motion.soft()) + fadeIn(), exit = if (still) ExitTransition.None else shrinkVertically(Motion.soft()) + fadeOut()) { content() }
}

/** How many there are, and how large the last one in sight is. */
private fun LazyListState.shape() = layoutInfo.let { it.totalItemsCount to it.visibleItemsInfo.lastOrNull()?.size }
private fun LazyListState.last() = layoutInfo.let { l -> l.visibleItemsInfo.lastOrNull()?.takeIf { it.index == l.totalItemsCount - 1 } }
/** How far its end lies out of sight; null when the last one is not there at all. */
private fun LazyListState.short(): Int? = last()?.let { it.offset + it.size + layoutInfo.afterContentPadding - layoutInfo.viewportEndOffset }
private fun LazyListState.overfull(): Boolean = last()?.let { it.size > layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset - layoutInfo.beforeContentPadding - layoutInfo.afterContentPadding } == true

/**
 * Goes after the end until it is reached, from picture to picture: a glide with a goal of its own would be begun anew with every change of size, as while the
 * keyboard closes or a row unfolds, and would leave the end cut off until all of that stands still. Where only the room has changed and not what
 * was written ([known]), the end goes along at once.
 */
private suspend fun LazyListState.chase(still: Boolean, follows: () -> Boolean, known: () -> Any?, found: () -> Boolean) {
    // While a finger holds the list it cannot be moved from here; the next picture tries again.
    suspend fun held(move: suspend () -> Unit) = try { move() } catch (_: CancellationException) { currentCoroutineContext().ensureActive() }
    var was = 0L
    while (follows() && canScrollForward) {
        if (found() && overfull()) {
            held { scrollToItem(layoutInfo.totalItemsCount - 1) }
            snapshotFlow { !follows() || !found() || !overfull() }.first { it } // with the keyboard gone there may be room for all of it
            withFrameNanos { }; was = 0L; continue
        }
        val far = short()
        if (far != null && shape() == known()) { held { scrollBy(maxOf(1f, far.toFloat())) }; if (canScrollForward) withFrameNanos { }; was = 0L; continue }
        val now = withFrameNanos { it }; val past = if (was == 0L) 16_666_667L else now - was; was = now
        val m = short()
        held { if (still || m == null) scrollToItem(layoutInfo.totalItemsCount - 1, 1_000_000) else scrollBy(maxOf(1f, m * (1f - kotlin.math.exp(-past / 80_000_000f)))) }
    }
}

/**
 * Keeps the end of a growing list in sight. Whoever scrolls reads in peace; back at the end, or with something new ([again]), it
 * follows again. Only what a finger, a wheel or a screen reader moves comes by here as scrolling, not the list's own following.
 * What is [found] at once and does not fit is shown from its beginning: the answer stands there, and where it comes from below it.
 */
@Composable
internal fun followEnd(at: LazyListState, on: Boolean, again: Any, found: () -> Boolean = { false }): Modifier {
    var follow by remember { mutableStateOf(true) }
    val still = Ui.still
    LaunchedEffect(again) { follow = true }
    LaunchedEffect(at, on, still) {
        if (!on) return@LaunchedEffect
        var known: Any? = null // what stood there when the end was last in sight
        launch { snapshotFlow { if (at.canScrollForward) null else at.shape() }.collect { if (it != null) known = it } }
        snapshotFlow { follow && at.canScrollForward }.collectLatest { if (it) at.chase(still, { follow }, { known }, found) }
    }
    return Modifier.nestedScroll(remember(at) { object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (consumed.y != 0f || available.y != 0f) follow = !at.canScrollForward
            return Offset.Zero
        }
    } })
}

@Composable
private fun Quick(text: String, icon: Int, dye: Int, modifier: Modifier, low: Boolean, onClick: () -> Unit) {
    val c = Ui.c
    val d = c.dyes[dye]
    val pluck = rememberPluck()
    val still = Ui.still
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // A task hangs on a thread of its own, as a chat does; touching it plucks the thread.
    Row(
        modifier.fillMaxHeight().heightIn(min = if (low) 52.dp else 72.dp).clip(Shape.m).clickable { if (!still) scope.launch { pluck.go() }; onClick() }.drawBehind {
            val x = 12.dp.toPx(); val swing = 4.dp.toPx()
            thread(androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Offset(x, size.height), d.solid, 3.5.dp.toPx(), pluck, swing, 1f)
            knot(androidx.compose.ui.geometry.Offset(x + swing * pluck.at(0.5f, 1f), size.height / 2), d.solid, c.bg, 5.dp.toPx(), ring = 2.dp.toPx())
        }.padding(start = 28.dp, end = 8.dp).padding(vertical = if (low) 4.dp else 10.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) { Glyph(icon, tint = d.solid, size = 26.dp); Say(text, Type.label) }
}

/** What is missing, or how far the download is. Shows nothing when all is well. */
@Composable
private fun MindCard(m: Mind, onSettings: () -> Unit) {
    val a = LocalActs.current
    when (m) {
        is Mind.Simple -> Card(out = 0.dp) { Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
            Say(if (m.own != null) "This phone has Gemini Nano" else "Simple helpers are on", Type.titleSmall)
            val failed by a.graph.assistant.failed.collectAsStateWithLifecycle()
            failed?.let { Say(problem(it), Type.bodySmall, color = Ui.c.danger) } // why the last download did not finish
            Say(if (m.own != null) "Android can fetch its own model. All apps share it." else "They find what was said and take out the day, the place, the number or the link. To translate, rewrite and answer in words, choose a model.", Type.bodySmall, color = Ui.c.text2)
            Button(if (m.own != null) "Get it" else "Choose a model", small = true, kind = Btn.TONAL) { if (m.own != null) a.graph.assistant.fetch(m.own) else onSettings() }
        } }
        is Mind.Loading -> Card(out = 0.dp) { Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            if (m.share > 0f) ProgressRing(m.share, 28.dp) else Spinner()
            Say(if (m.waits) "${(m.share * 100).toInt()} % of the model is here. The rest follows by itself when the right connection is there." else if (m.share > 0f) "Downloading the model, ${(m.share * 100).toInt()} %. You can leave the app." else "Downloading the model", Type.bodySmall, Modifier.weight(1f))
            Button("Stop", kind = Btn.TEXT, small = true) { a.graph.assistant.stopFetching() }
        } }
        else -> Unit
    }
}

/** Which threads an answer is spun from: that of the chat it came from, those of several, or all that run into the spindle. */
@Composable
private fun strands(t: Turn, all: List<Color>): List<Color> {
    val looks = LocalLooks.current; val c = Ui.c
    if (t.bad) return listOf(c.warn)
    if (t.none()) return listOf(c.lineStrong)
    return (t.fact?.let { listOf(it.hit.message.chat) } ?: t.found.map { it.message.chat }.ifEmpty { listOfNotNull(t.chat) }).map { looks.dye(it) }.distinct().take(5).map { c.dyes[it].solid }.ifEmpty { all }
}

private fun Turn.none() = text.startsWith(NOTHING_FOUND) || text == app.relay.ai.NOTHING_WRITTEN
private fun Turn.end(lost: Boolean = false) = if (busy) SpunEnd.RUNS else if (cut) SpunEnd.CUT else if (bad || lost || none()) SpunEnd.LOOSE else SpunEnd.TIED

@Composable
private fun TurnView(t: Turn, dyes: List<Color>, last: Boolean, ready: Boolean, onAlone: () -> Unit, onMore: (String) -> Unit) {
    val a = LocalActs.current
    val nav = LocalNav.current
    // From here the words go behind what is begun in that chat already: nothing written is lost.
    fun insert(w: String) { val chat = t.chat ?: return; a.run({ nav.talk(chat) }) { chats.change(chat) { it.copy(draft = listOf(it.draft.trim(), w).filter(String::isNotEmpty).joinToString("\n")) } } }
    val f = t.fact
    // Read again: with its message the answer goes, too.
    val now = if (f == null) Still.THERE else remember(f) { a.dao.messageFlow(f.hit.message.guid).map { m -> m?.message.let { if (it == null || it.deleted || it.away > 0) Still.GONE else if (it.body != f.hit.message.body) Still.CHANGED else Still.THERE } } }.collectAsStateWithLifecycle(Still.THERE, minActiveState = androidx.lifecycle.Lifecycle.State.CREATED).value
    val end = t.end(now != Still.THERE)
    val own = if (now != Still.THERE) listOf(Ui.c.warn) else strands(t, dyes); val hangs = own.first().takeIf { end == SpunEnd.TIED }
    BesideSpun(end, own, dyes, last) { way ->
        Say(t.shown, Type.body, Modifier.align(Alignment.End).padding(start = BESIDE).widthIn(max = 320.dp).clip(Shape.l).background(Ui.c.ink).padding(horizontal = 16.dp, vertical = 11.dp), Ui.c.onInk)
        if (f == null) {
            Answer(way, t.text, t.busy, t.bad, if (t.chat != null) ::insert else null, if (ready && !t.bad && !t.nothing) onMore else null, keep = !t.none() && t.text !in listOf(NOT_CLEAR, NEAREST), cut = t.cut, hangs = hangs, ends = t.found.isEmpty())
            if (t.nothing && ready) Chip("Answer without my chats", false, onClick = onAlone)
        } else when (now) {
            Still.THERE -> Answer(way, if (f.quote) "“${f.said}”" else f.said, t.busy, false, if (t.chat != null) ::insert else null, null, f, hangs = hangs, ends = t.found.isEmpty())
            Still.GONE -> Answer(way, "The message with the answer was deleted.", false, true, null, null)
            Still.CHANGED -> Answer(way, "The message with the answer was changed. Ask again.", false, true, null, null)
        }
        if (t.found.isNotEmpty()) Found(t.found, way, end == SpunEnd.TIED, f?.said)
    }
}

private enum class Still { THERE, CHANGED, GONE }

/** Where an answer comes from. A tap opens the message in its chat. */
@Composable
private fun Found(all: List<Hit>, way: SpunWay, tied: Boolean, said: String? = null) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    var more by remember(all) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(start = BESIDE), Arrangement.spacedBy(6.dp)) {
        // Under a thing that was lifted out stands first the message it came from; the others only touch on it.
        val few = if (said != null) 1 else 3
        Say(if (all.size == 1) "From one message" else if (said != null) "From this message" else "From ${all.size} messages", Type.captionBold, color = Ui.c.text2)
        val shown = if (more) all else all.take(few)
        shown.forEach { h -> androidx.compose.runtime.key(h.message.id) {
            // Read again: a message that was deleted or changed since does not stay readable here.
            val now by remember(h.message.guid) { a.dao.messageFlow(h.message.guid) }.collectAsStateWithLifecycle(null, minActiveState = androidx.lifecycle.Lifecycle.State.CREATED)
            val body = now?.message?.let { if (it.deleted || it.away > 0) "Message deleted" else it.body }.orEmpty()
            Column(Modifier.fillMaxWidth().then(if (h === shown.last()) Modifier.onPlaced { way.source = way.y(it) + it.size.height / 2f } else Modifier).tiedTo(dyeOf(h.message.chat).solid, tied).clip(Shape.m).background(Ui.c.surface2).clickable(onClickLabel = "Open the message") { nav.talk(h.message.chat, h.message.guid) }.padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(2.dp)) {
                Say(listOfNotNull(h.title, (if (h.message.mine) "You" else h.senderName)?.takeIf { it != h.title }, dayAndTime(c, h.message.at)).joinToString(" · "), Type.caption, color = Ui.c.text2, lines = 1)
                val part = remember(body, said) { if (said == null) null else pointed(body, said) }
                if (part == null) Say(body, Type.bodySmall, lines = 2) else Text(part, color = Ui.c.text, style = Type.bodySmall.forText(body), maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
        } }
        if (all.size > few) Chip(if (more) "Fewer" else if (said != null) "${all.size - 1} more about this" else "All ${all.size}", false) { more = !more }
    }
}

/** The part of a message in which [said] stands, with it marked; null when it does not stand there. */
internal fun pointed(text: String, said: String): AnnotatedString? {
    val flat = text.replace('\n', ' ')
    val at = flat.indexOf(said.replace('\n', ' '), ignoreCase = true)
    if (at < 0 || said.length >= flat.trim().length) return null // the whole message is the answer: nothing to point at
    val from = if (at < 70) 0 else flat.lastIndexOf(' ', at - 40).let { if (it < at - 90) (at - 40).let { i -> if (Character.isLowSurrogate(flat[i])) i - 1 else i } else it + 1 }
    return buildAnnotatedString {
        if (from > 0) append("…")
        val first = at - from + length
        append(flat.substring(from))
        addStyle(SpanStyle(MARK_INK, fontWeight = FontWeight.Bold, background = MARK), first, first + said.length)
    }
}

/** What the app itself says when there is no answer: nothing in it is worth copying or sending. */
private const val NOTHING_FOUND = "I found nothing about this in "; private const val NOT_CLEAR = "I found no clear answer. These messages come nearest."; private const val NEAREST = "This message comes nearest."

/** A note beside the spun thread, never a bubble: nobody should take it for a person. What it proposes [hangs] on the thread by this dye, and there the thread [ends] when nothing comes below it. */
@Composable
private fun Answer(way: SpunWay, text: String, busy: Boolean, bad: Boolean, onInsert: ((String) -> Unit)?, onMore: ((String) -> Unit)?, fact: Fact? = null, keep: Boolean = true, cut: Boolean = false, hangs: Color? = null, ends: Boolean = true) {
    val c = LocalContext.current
    val p = Ui.c
    val bare = fact?.said ?: text // without the quotation marks
    val line = with(androidx.compose.ui.platform.LocalDensity.current) { 14.dp.toPx() }
    Column(Modifier.fillMaxWidth().onPlaced { way.from = way.y(it) + line }.padding(start = BESIDE, top = 6.dp, bottom = 10.dp), Arrangement.spacedBy(10.dp)) {
        Column(Modifier.fillMaxWidth().onPlaced { way.words = way.y(it) + it.size.height - line * 0.6f }, Arrangement.spacedBy(10.dp)) {
            Say(if (busy) "Thinking on this phone\u2026" else if (cut) "Stopped" else "Assistant", Type.captionBold, color = p.text2)
            // A thing that was found stands large, it is what one came for; a sentence stands as it was said.
            if (text.isNotEmpty()) SelectionContainer { Say(text, if (fact == null) Type.body else if (text.length <= 28) Type.headline else Type.title, Modifier.semantics { if (!busy) liveRegion = LiveRegionMode.Polite }) }
            if (fact != null && !busy) {
                val means = if (fact.means == Recall.WISHED) "Somebody wished a happy birthday on that day." else fact.means?.let { "That is $it." }
                if (means != null) Say(means, Type.bodySmall, color = p.text2)
                if (fact.also != null) Say("Another message says: ${fact.also}. This one is newer or clearer.", Type.bodySmall, color = p.text2)
            }
        }
        if (!busy && text.isNotEmpty() && !bad && keep) {
            if (onInsert != null) Proposal("Insert in chat", "It goes into the message field, after what you have begun. Nothing is sent.", hangs, if (hangs == null) Modifier else Modifier.onPlaced { if (ends) way.source = way.y(it) + it.size.height / 2f }.tiedTo(hangs, true)) { onInsert(bare) }
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Chip("Copy", false) { copy(c, bare) }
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
    // Nobody listens on when the page is left or the app goes to the back.
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { job?.cancel() } }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { job?.cancel() }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) go() else a.say("Allow the microphone in Android's settings to speak instead of typing.") }
    IconBtn(if (job != null) R.drawable.ic_close else R.drawable.ic_mic, if (job != null) "Stop listening" else "Speak", tint = if (job != null) Ui.c.danger else Ui.c.text2) {
        if (job != null) job?.cancel() else if (ContextCompat.checkSelfPermission(c, Manifest.permission.RECORD_AUDIO) == 0) go() else ask.launch(Manifest.permission.RECORD_AUDIO)
    }
}

/** From the menu of one message. */
@Composable
fun AssistSheet(m: Message, onClose: () -> Unit, onInsert: ((String) -> Unit)? = null) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val s by a.engine.settings.collectAsStateWithLifecycle()
    val mind by a.graph.assistant.mind.collectAsStateWithLifecycle()
    var turn by remember { mutableStateOf<Turn?>(null) }
    LaunchedEffect(Unit) { a.graph.assistant.wake() }
    fun go(t: Task, language: String = s.aiLanguage) { turn?.job?.cancel(); val n = Turn(t, "", m.body, m.chat); turn = n; a.run(n) { ask(t, m.body, language) } }
    Sheet({ turn?.job?.cancel(); onClose() }, own = true) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
            Say("Help with this message", Type.title)
            Say("The assistant reads only this message, on this phone.", Type.caption, color = Ui.c.success)
            Say(m.body, Type.bodySmall, Modifier.fillMaxWidth().clip(Shape.s).background(Ui.c.surface2).padding(12.dp), Ui.c.text2, 6)
            if (mind is Mind.Simple || mind is Mind.Loading) MindCard(mind) { onClose(); nav.go(Page.Settings("assistant")) }
            Section("Translate to", side = 0.dp)
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { TONGUES.filter { it.first != Simple.language(m.body) }.forEach { (id, n) -> Chip(n, false) { go(Task.TRANSLATE, id) } } }
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Chip("Explain", false) { go(Task.EXPLAIN) }
                if (!m.mine) Chip("Draft a reply", false) { go(Task.REPLY, Simple.language(m.body)) }
                if (m.mine) Chip("Write it better", false) { go(Task.REWRITE, Simple.language(m.body)) }
            }
            turn?.let { t -> androidx.compose.runtime.key(t) { BesideSpun(t.end(), strands(t, Ui.c.dyes.take(1).map { it.solid }), emptyList(), true, Ui.c.surface) { way -> Answer(way, t.text, t.busy, t.bad, onInsert, null, cut = t.cut, hangs = strands(t, Ui.c.dyes.take(1).map { it.solid }).first().takeIf { t.end() == SpunEnd.TIED }) } } }
        }
    }
}

/** The assistant's part of the settings. */
@Composable
fun AssistantPart(s: Settings, set: ((Settings) -> Settings) -> Unit) {
    val brain = LocalActs.current.graph.assistant
    LaunchedEffect(s.ai) { brain.wake() }
    Card { Toggle("Assistant", "Finds what was said, sums up, translates and helps you write. It runs on this phone and sends nothing.", s.ai, icon = R.drawable.ic_assist) { x -> set { it.copy(ai = x) } } }
    if (!s.ai) {
        // What one would switch on, before it is on: the page is not a single row on empty paper.
        BareSign(Bare.BRAID, Modifier.fillMaxWidth().height(170.dp))
        Say("Your chats run together into one answer.", Type.title, Modifier.padding(horizontal = 24.dp))
        listOf("Find what was said, in all chats or in one", "Sum up a long chat", "Translate between English, Tamil and Tanglish", "Rewrite your text, or draft a reply").forEach { Knotted(it, Modifier.padding(horizontal = 24.dp)) }
        return
    }
    Card { AssistantLockRow(s, set) }
    ModelList(s)
    Section("Answers in")
    Card { TONGUES.forEachIndexed { i, (id, n) -> if (i > 0) Line(); Choice(n, null, s.aiLanguage == id) { set { it.copy(aiLanguage = id) } } } }
    Card { Toggle("Suggest replies", "Up to three short answers above the text field.", s.aiReplies) { x -> set { it.copy(aiReplies = x) } } }
    Section("Voice messages")
    Say(hearing(brain.ears.can, brain.canHear), Type.bodySmall, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), Ui.c.text2)
}

/** What the settings say about voice into text: Android's own recogniser, the model's ears, or neither and what would help. */
internal fun hearing(android: Boolean, any: Boolean) = when {
    android -> "This phone can turn voice into text. Tap the text sign on a voice message; the language can be changed there and is kept for each person."
    any -> "Gemma 4 writes voice messages down on this phone, as Android's own recognition needs Android 13. Tap the text sign on a voice message. It takes some seconds and may make mistakes."
    else -> "This phone cannot turn voice into text by itself: that needs Android 13. Gemma 4 E2B, from the list of models, can write voice messages down instead."
}
