package app.relay.ui

import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Chain
import app.relay.core.ChainBook
import app.relay.core.ChainItem
import app.relay.core.ChainStart
import app.relay.core.Letters
import app.relay.core.Message
import app.relay.core.Online
import app.relay.core.Plays
import app.relay.work.ShareProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import kotlin.math.roundToInt

// ---- the thread

/** The words on their thread. The newest one is tied on: the thread runs to it, then it is there. */
@Composable
internal fun ChainThread(words: List<ChainItem>, name: String, modifier: Modifier = Modifier, small: Boolean = false, /** Brings the newest word into sight. */ newest: BringIntoViewRequester? = null) {
    val mine = Ui.dye; val theirs = Ui.c.dyes.let { d -> d[(d.indexOfFirst { it.name == mine.name } + d.size / 2) % d.size] }; val still = Ui.still
    var seen by remember { mutableStateOf(words.last().id) }; val run = remember { Animatable(1f) }
    LaunchedEffect(words.last().id) { if (seen != words.last().id) { seen = words.last().id; if (!still) { run.snapTo(0f); run.animateTo(1f, tween(900, easing = Film.glide)) } } }
    var at by remember { mutableStateOf(emptyList<Rect>()) }
    val path = remember(at) { if (at.isEmpty()) Path() else threadOf(at) }; val old = remember(at) { if (at.size < 2) Path() else threadOf(at.dropLast(1)) }
    val line = mine.solid.copy(alpha = 0.75f)
    Layout({ words.forEachIndexed { i, w -> Word(w, if (w.mine) mine else theirs, name, small, Modifier.graphicsLayer { if (i == words.lastIndex) alpha = ((run.value - 0.55f) / 0.45f).coerceIn(0f, 1f) }.then(if (newest != null && i == words.lastIndex) Modifier.bringIntoViewRequester(newest) else Modifier)) } }, modifier.fillMaxWidth().drawBehind {
        val w = 3.dp.toPx(); if (run.value >= 1f || at.size < 2) chainThread(path, 1f, line, w)
        else { val a = androidx.compose.ui.graphics.PathMeasure().apply { setPath(old, false) }.length; val b = androidx.compose.ui.graphics.PathMeasure().apply { setPath(path, false) }.length; chainThread(path, if (b > 0f) (a + (b - a) * run.value) / b else 1f, line, w) }
    }) { m, k ->
        val all = m.map { it.measure(Constraints(maxWidth = k.maxWidth)) }
        val r = snake(all.map { Size(it.width.toFloat(), it.height.toFloat()) }, k.maxWidth.toFloat(), (if (small) 12.dp else 18.dp).toPx(), (if (small) 8.dp else 16.dp).toPx())
        if (r != at) at = r
        layout(k.maxWidth, r.maxOf { it.bottom }.roundToInt()) { all.forEachIndexed { i, p -> p.place(r[i].left.roundToInt(), r[i].top.roundToInt()) } }
    }
}

@Composable
private fun Word(w: ChainItem, dye: Dye, name: String, small: Boolean, modifier: Modifier) {
    val letters = remember(w.text) { Letters.of(w.text) }
    // The letter that the next word needs stands out: underlined, not only in colour.
    val text = remember(letters) { buildAnnotatedString { letters.dropLast(1).forEach { append(it) }; withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) { append(letters.last()) } } }
    val style = (if (small) Type.label else Type.body).forText(w.text)
    Text(text, modifier.semantics { contentDescription = "${w.text}, ${if (w.mine) "from you" else "from $name"}" }.drawBehind { wordLabel(Rect(androidx.compose.ui.geometry.Offset.Zero, size), dye.tint, dye.solid, density) }
        .padding(horizontal = 13.dp, vertical = if (small) 6.dp else 9.dp), color = Ui.c.text, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Where the thread stands, in one line. */
internal fun chainState(t: Chain, name: String): String = when {
    t.words.isEmpty() -> "This thread is not on this phone"
    t.ended > 0 -> "Finished, with ${t.words.size} words"
    t.full -> "As long as a thread can be: ${t.words.size} words"
    t.gone -> "$name has taken the thread away. ${t.words.size} words"
    t.stop?.mine == false -> "$name would like to end it here"
    t.turn -> "Your turn: a word with ${beginsWith(t.words.last().text)}"
    else -> "$name's turn, whenever there is time"
}

/** The chain in the chat: its last words, and whose turn it is. */
@Composable
internal fun ChainPiece(m: Message, s: ChainStart, name: String, quiet: Color, time: @Composable () -> Unit) {
    val e = LocalActs.current.engine; val nav = LocalNav.current
    val b by remember(m.guid) { e.plays.chainFlow(m.chat, m.guid) }.collectAsStateWithLifecycle(null)
    val t = remember(b) { b?.read() }; val words = t?.words?.takeIf { it.isNotEmpty() } ?: listOf(ChainItem(m.guid, 0, "", s.word, m.at, m.mine))
    Column(Modifier.asCard().clickable(onClickLabel = "Open the word chain") { nav.go(Page.Chain(m.chat, m.guid)) }.padding(12.dp), Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(R.drawable.ic_link, size = 20.dp); Say("Word chain", Type.titleSmall, Modifier.weight(1f)); if (words.size > 1) Say("${words.size} words", Type.caption, color = quiet) }
        ChainThread(words.takeLast(4), name, small = true)
        Timed(time) { Say(t?.let { chainState(it, name) } ?: "Tap to open", Type.caption, color = quiet) }
    }
}

// ---- the page of one chain

@Composable
private fun threadName(chat: String): String { val a = LocalActs.current; val all by remember { a.dao.chatListFlow() }.collectAsStateWithLifecycle(emptyList()); return all.find { it.chat.id == chat }?.shown ?: "Your contact" }
@Composable
private fun rememberBook(): WordBook? { val c = LocalContext.current; val b by produceState<WordBook?>(null) { value = WordBook.of(c) }; return b }

@Composable
fun ChainPage(chat: String, id: String) {
    val a = LocalActs.current; val nav = LocalNav.current; val name = threadName(chat); val book = rememberBook()
    val b by remember(id) { a.engine.plays.chainFlow(chat, id) }.collectAsStateWithLifecycle(null); val x = b; val t = remember(x) { x?.read() }
    val at = rememberScrollState(); var ends by remember { mutableStateOf(false) }; val newest = remember { BringIntoViewRequester() }
    LaunchedEffect(id) { a.engine.plays.chainAgain(chat, id) }
    LaunchedEffect(t?.words?.size) { if (t != null) { kotlinx.coroutines.delay(120); newest.bringIntoView() } }
    Dyed(chat) { Hall("Word chain", R.drawable.ic_link, dyeOf(chat), { nav.back() }, note = "With $name") {
        if (x?.start == null || t == null) { Say("This thread is no longer on this phone.", Type.body, Modifier.padding(20.dp).padding(top = HEM_ROOM), Ui.c.text2); return@Hall }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(at).oneColumn().padding(top = HEM_ROOM, bottom = 16.dp), Arrangement.spacedBy(14.dp)) {
            Say(if (x.start!!.free) "Any word in any language. You two decide what counts." else "English words of four to six letters, from the app's own list.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
            ChainThread(t.words, name, Modifier.padding(horizontal = 16.dp), newest = newest)
            if (!x.start!!.free && book != null) t.words.lastOrNull { !it.mine && it.text !in book.all }?.let { Say("“${it.text}” is not in the list on this phone. $name's app let it through.", Type.caption, Modifier.padding(horizontal = 20.dp), Ui.c.text2) }
            if (t.over) Finished(t) else { StopLine(x, t, name); Card { Toggle("Remind me when it is my turn", "After about a day, by day, at most once a day and three times for one word", !x.quiet, icon = R.drawable.ic_alarm) { on -> a.run { engine.plays.remind(chat, id, on) } } }
                if (t.stop == null && t.words.size > 1) Button("End the thread", Modifier.padding(horizontal = 16.dp), Btn.TEXT, small = true) { ends = true } }
        }
        if (!t.over) Turn(x, t, name, book)
    } }
    if (ends) Ask("End the thread?", "$name is asked, too. It is finished once you have both agreed. Then you can share a picture of it.", "Ask $name", danger = false, onNo = { ends = false }) { ends = false; a.run { engine.plays.stop(chat, id) } }
}

/** One of the two would like to end. */
@Composable
private fun StopLine(b: ChainBook, t: Chain, name: String) {
    val a = LocalActs.current; val s = t.stop ?: return
    Card { Column(Modifier.padding(16.dp), Arrangement.spacedBy(10.dp)) {
        Say(if (s.mine) "You would like to end it here" else "$name would like to end it here", Type.titleSmall)
        Say(if (s.mine) "Until $name agrees, the thread goes on." else "If you agree, the thread is finished on both phones.", Type.bodySmall, color = Ui.c.text2)
        if (!s.mine) Button("Agree and finish", Modifier.fillMaxWidth()) { a.run { engine.plays.stop(b.chat, b.id) } }
        Button(if (s.mine) "Go on after all" else "Rather go on", Modifier.fillMaxWidth(), Btn.TONAL) { a.run { engine.plays.goOn(b.chat, b.id) } }
    } }
}

/** The place for the next word. Nothing here counts the time. */
@Composable
private fun Turn(b: ChainBook, t: Chain, name: String, book: WordBook?) = Column(Modifier.oneColumn().imePadding().padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 12.dp).safeBottom(), Arrangement.spacedBy(8.dp)) {
    val a = LocalActs.current; val last = t.words.last(); val free = b.start!!.free; val online by a.engine.online.collectAsStateWithLifecycle()
    if (!t.turn) { Say(if (online == Online.ON) "It is $name's turn. No hurry: the thread waits as long as you both like." else "It is $name's turn. Your word goes out when this phone is online again.", Type.bodySmall, color = Ui.c.text2); return@Column }
    var text by rememberSaveable(last.id) { mutableStateOf("") }; var wrong by remember(last.id) { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }
    val now = rememberNow(60_000)
    fun add() { if (busy) return; wrong = wordTrouble(text, t, free, book); if (wrong != null || text.isBlank()) return; busy = true; a.run { try { engine.plays.add(b.chat, b.id, text); text = "" } finally { busy = false } } }
    Field(text, { text = it.take(Letters.LONGEST); wrong = null }, "Your word", hint = "Begins with ${beginsWith(last.text)}", note = wrong, bad = wrong != null, keyboard = KeyboardOptions(KeyboardCapitalization.None, imeAction = ImeAction.Send), actions = KeyboardActions(onSend = { add() }))
    Button("Tie it on", Modifier.fillMaxWidth(), enabled = text.isNotBlank(), busy = busy) { add() }
    if (now - last.at > Plays.HINT && book != null) Button("Give me a hint", kind = Btn.TEXT, small = true, icon = R.drawable.ic_lightbulb) {
        val w = hintFor(last.text, t.words.map { it.text }, book); if (w == null) a.say("This app knows no more word with ${beginsWith(last.text)}. You could end the thread together.") else { text = w; wrong = null }
    }
}

/** Why a word cannot be tied on, said before it is sent; null when it can. */
internal fun wordTrouble(text: String, t: Chain, free: Boolean, book: WordBook?): String? {
    val w = Letters.word(text) ?: return if (text.isBlank()) null else "One word, of letters only, please."
    val last = t.words.last().text
    return when {
        !free && !Letters.english(w) -> "This thread is made of English words."
        !Letters.follows(last, w) -> "It has to begin with ${beginsWith(last)}."
        t.words.any { Letters.same(it.text, w) } -> "“$w” is in the thread already."
        !free && book != null && w !in book.all -> if (w.length !in 4..6) "The list has words of four to six letters." else "“$w” is not in the list."
        else -> null
    }
}

/** A thread that is done: its picture, for a chat, for the status or for another app. */
@Composable
private fun Finished(t: Chain) {
    val a = LocalActs.current; val nav = LocalNav.current; val c = LocalContext.current; val m = rememberTextMeasurer(0); var busy by remember { mutableStateOf(false) }
    val dye = Day.dyes[Ui.c.dyes.indexOfFirst { it.name == Ui.dye.name }.coerceAtLeast(0)]; val other = Day.dyes[(Day.dyes.indexOf(dye) + Day.dyes.size / 2) % Day.dyes.size]
    suspend fun made() = withContext(Dispatchers.Default) { ChainPicture.jpeg(ChainPicture.draw(t.words, m, Type.headline, Type.body, dye, other)) }
    fun go(what: suspend () -> Unit) { if (busy) return; busy = true; a.run { try { what() } finally { busy = false } } }
    Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
        Say(if (t.gone) "The thread was taken away on the other phone. Here it stays as it is." else if (t.full) "The thread is as long as it can be: ${t.words.size} words." else "Finished together, with ${t.words.size} words.", Type.titleSmall)
        if (t.words.size > 1) {
            Say("A picture of it shows the words and no names.", Type.bodySmall, color = Ui.c.text2)
            Button("Send the picture to a chat", Modifier.fillMaxWidth(), busy = busy, icon = R.drawable.ic_forward) { go { val b = made(); val u = withContext(Dispatchers.IO) { Uri.fromFile(Taken.fresh(c, video = false, vault = false).also { it.writeBytes(b) }) }; nav.go(Page.Share(Outside.keep("", listOf(u)))) } }
            Button("Share it with another app", Modifier.fillMaxWidth(), Btn.TONAL, enabled = !busy, icon = R.drawable.ic_share) { go { val b = made(); ShareProvider.send(c, listOf(Triple("words.jpg", "image/jpeg") { ByteArrayInputStream(b) })) } }
        }
    }
}

// ---- beginning one

@Composable
fun NewChainPage(chat: String) {
    val a = LocalActs.current; val nav = LocalNav.current; val name = threadName(chat); val book = rememberBook()
    var free by rememberSaveable { mutableStateOf(false) }; var text by rememberSaveable { mutableStateOf("") }; var wrong by remember { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }
    val old by remember(chat) { a.engine.plays.chainsFlow(chat) }.collectAsStateWithLifecycle(emptyList())
    fun begin() {
        val w = Letters.word(text)
        wrong = if (w == null) "One word, of letters only, please." else if (!free && !Letters.english(w)) "For words in other languages choose “Free words”." else if (!free && book != null && w !in book.all) (if (w.length !in 4..6) "The list has words of four to six letters." else "“$w” is not in the list.") else null
        if (wrong != null || busy) return; busy = true
        a.run { try { val id = engine.plays.begin(chat, text, free); nav.back(); nav.go(Page.Chain(chat, id)) } finally { busy = false } }
    }
    Dyed(chat) { Hall("Word chain", R.drawable.ic_link, dyeOf(chat), { nav.back() }, note = "With $name") {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).oneColumn().padding(top = HEM_ROOM, bottom = 24.dp).imePadding(), Arrangement.spacedBy(12.dp)) {
            Say("One word each, whenever there is time. Every word begins with the last letter of the one before, and no word comes twice.", Type.body, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
            Card { Choice("English", "Words of four to six letters, from the app's own list", !free) { free = false; wrong = null }; Line(); Choice("Free words", "Any language, also Tamil. You two decide what counts", free) { free = true; wrong = null } }
            if (free) Say("In Tamil the last letter counts with its sign left out: after மாலை comes a word with ல, லா or லி. Hardly any Tamil word begins with ன், ண், ள், ழ், ற், ட், ங் or ஜ், so ந, ல, ர, த, க or ச may stand for them.", Type.caption, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
            Field(text, { text = it.take(Letters.LONGEST); wrong = null }, "The first word", Modifier.padding(horizontal = 16.dp), hint = if (free) "மரம்" else "apple", note = wrong, bad = wrong != null, keyboard = KeyboardOptions(KeyboardCapitalization.None, imeAction = ImeAction.Send), actions = KeyboardActions(onSend = { begin() }))
            Button("Begin", Modifier.fillMaxWidth().padding(horizontal = 16.dp), enabled = text.isNotBlank(), busy = busy) { begin() }
            Say("The thread stays in the chat, also where messages disappear, until one of you deletes it.", Type.caption, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
            if (old.isNotEmpty()) { Section("Your threads"); Card { old.take(20).forEachIndexed { i, b -> val t = remember(b) { b.read() }; if (i > 0) Line(); Item(t.words.takeLast(3).joinToString(" · ") { it.text }, chainState(t, name), R.drawable.ic_link) { nav.go(Page.Chain(chat, b.id)) } } } }
        }
    } }
}
