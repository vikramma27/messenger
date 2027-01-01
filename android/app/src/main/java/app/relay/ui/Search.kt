package app.relay.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.ChatItem
import app.relay.core.ChatKind
import app.relay.core.FileItem
import app.relay.core.FileKind
import app.relay.core.Hit
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity

/** What the store finds, or nothing when it cannot answer. A look that is cut short, because one goes on writing, is no answer. */
internal suspend fun <T> answers(ask: suspend () -> List<T>): List<T> = runCatching { ask() }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(emptyList())

/** Finds chats, messages and files on this phone. The server has no index and no text to search. */
@Composable
fun Search(chats: List<ChatItem>, onClose: () -> Unit) {
    val a = LocalActs.current
    val nav = LocalNav.current
    var text by rememberSaveable { mutableStateOf("") }
    var part by rememberSaveable { mutableStateOf(0) }
    val focus = remember { FocusRequester() }
    // Each answer knows what it was looked for with: "Nothing found" only once the words on screen were searched, never while that runs.
    var most by remember(text) { mutableIntStateOf(200) }
    val found by produceState("" to emptyList<Hit>(), text, most) { value = if (text.isBlank()) text to emptyList() else { delay(120); text to answers { a.chats.search(text, most = most + 1) } } }
    var mostFiles by remember(text) { mutableIntStateOf(50) }
    val filed by produceState("" to emptyList<FileItem>(), text, mostFiles) { value = if (text.isBlank()) text to emptyList() else { delay(120); text to answers { a.engine.tx { findFiles(text.trim(), mostFiles + 1) } } } }
    val hits = found.second; val files = filed.second
    // The list below is asked by itself as soon as a word changes, before this is: it takes the word from here, so that it never puts a new word together with the answer to the last one.
    val words = text; val searched = found.first == words && filed.first == words
    val people = if (text.isBlank()) emptyList() else chats.filter { x -> x.shown.contains(text.trim(), true) || x.contact?.handle?.contains(text.trim().removePrefix("@"), true) == true }
    val ours by a.engine.settings.collectAsStateWithLifecycle(); val inApp = if (part == 0) remember(text, ours.vaultHidden) { SettingsIndex.among(text, ours.vaultHidden) } else emptyList()
    val faces = remember(chats) { chats.associateBy { it.chat.id } }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val list = rememberLazyListState()
    val asked = remember(text, part) { android.os.SystemClock.uptimeMillis() }
    val fresh = { android.os.SystemClock.uptimeMillis() - asked < 1_200 }
    val first = people.firstOrNull()?.chat?.id ?: hits.firstOrNull()?.message?.chat ?: files.firstOrNull()?.chat
    val still = Ui.still; val tug = remember { androidx.compose.animation.core.Animatable(1f) }
    LaunchedEffect(text, first) { if (first != null && !still) { tug.snapTo(0f); tug.animateTo(1f, tween(620, easing = LinearEasing)) } }
    val pulled = first?.let { dyeOf(it).solid }
    PlaceStage("Search", placeDye(Spot.CHATS), Figure.Icon(R.drawable.ic_search), tight = true, bar = { TopBar("", onClose, actions = {
            Field(text, { text = it }, "", Modifier.weight(1000f).padding(end = 12.dp, top = 3.dp, bottom = 3.dp).focusRequester(focus), hint = "Search chats and messages", keyboard = KeyboardOptions(imeAction = ImeAction.Search),
                start = { Glyph(R.drawable.ic_search, size = 20.dp, tint = Ui.c.text3) }, end = if (text.isEmpty()) null else { { IconBtn(R.drawable.ic_close, "Clear", Modifier.size(32.dp), size = 20.dp) { text = "" } } })
        }) }) { Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().drawBehind { val v = tug.value; if (v < 1f && pulled != null) { val x = CORD.toPx(); cord(Path().apply { moveTo(x, -20.dp.toPx()); lineTo(x, size.height + 4.dp.toPx()) }, pulled.copy(alpha = ((0.62f - v) * 5f).coerceIn(0f, 1f)), (4f + 4f * (1f - v)).dp.toPx(), false) } }.padding(top = HEM_ROOM).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            listOf("All", "Chats", "Messages", "Files").forEachIndexed { i, x -> Chip(x, part == i) { part = i } }
        }
        // What is found hangs on threads that the letters pull out of the cloth above, each in the colour of its chat.
        LazyColumn(Modifier.weight(1f), list) {
            val before = if (part in 0..1) people.size else 0
            if (part in 0..1 && people.isNotEmpty()) {
                item { Section("Chats") }
                itemsIndexed(people, { _, x -> "c" + x.chat.id }) { i, x -> Box(Modifier.caught(dyeOf(x.chat.id).solid, i, fresh).leads("chat/${x.chat.id}")) { Box(woven()) { ChatRow(x) { nav.go(Page.Talk(x.chat.id)) } } } }
            }
            if (inApp.isNotEmpty()) { item { Section("In this app") }; itemsIndexed(inApp, { _, x -> "a" + x.title + x.where }) { _, x -> Item(x.title, x.where.ifEmpty { null }, x.icon) { nav.go(x.page) } } }
            if (part == 0 || part == 2) hits.takeIf { it.isNotEmpty() }?.let { some ->
                val more = some.size > most // one more than shown came back: there are more
                item { Section(if (more) "Messages, the newest $most" else "Messages") }
                itemsIndexed(some.take(most), { _, h -> "m" + h.message.id }) { i, h -> Box(Modifier.caught(dyeOf(h.message.chat).solid, before + i, fresh).leads("hit/${h.message.guid}")) { Box(woven()) { HitRow(h, words, faces[h.message.chat], after = i > 0 && some[i - 1].message.chat == h.message.chat, before = i + 1 < minOf(some.size, most) && some[i + 1].message.chat == h.message.chat) { nav.go(Page.Talk(h.message.chat, h.message.guid, find = words.trim())) } } } }
                if (more) item { Button("Show more", Modifier.padding(16.dp), Btn.TONAL) { most += 200 } }
            }
            if ((part == 0 || part == 3) && files.isNotEmpty()) {
                item { Section(if (files.size > mostFiles) "Files, the newest $mostFiles" else "Files") }
                itemsIndexed(files.take(mostFiles), { _, f -> "f" + f.file.id }) { i, f -> Box(Modifier.caught(dyeOf(f.chat).solid, before + (if (part == 0) minOf(hits.size, most) else 0) + i, fresh)) { Box(woven()) { FileLine(f) { nav.go(Page.Talk(f.chat, f.file.message)) } } } }
                if (files.size > mostFiles) item { Button("Show more files", Modifier.padding(16.dp), Btn.TONAL) { mostFiles += 200 } }
            }
            val none = (part > 1 || people.isEmpty()) && (part == 1 || part == 3 || hits.isEmpty()) && (part == 1 || part == 2 || files.isEmpty())
            if (words.isNotBlank() && none && inApp.isEmpty() && (searched || part == 1)) item { Empty("Nothing found", "Try a shorter word, or another spelling.", Modifier.heightIn(max = 360.dp), scene = Bare.LENS) }
            if (words.isBlank()) item { Empty("Search on this phone", "Your messages are read only here. The service cannot search them.", Modifier.heightIn(max = 360.dp), scene = Bare.LENS) }
        }
    } }
}

/**
 * A message that was found, with the face of the [chat] it stands in: people look for who said it before they read. Several of one chat below each
 * other hang on one thread in its dye, and only the first says its name. [after]: one of the same chat stands above, [before]: one below.
 */
@Composable
fun HitRow(h: Hit, words: String, chat: ChatItem?, after: Boolean = false, before: Boolean = false, onClick: () -> Unit) { val dye = dyeOf(h.message.chat).solid; val ground = Ui.c.bg; Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).drawBehind {
        if (!after && !before) return@drawBehind
        val x = CORD.toPx(); val y = size.height / 2
        thread(Offset(x, if (after) 0f else y), Offset(x, if (before) size.height else y), dye, 3.dp.toPx())
        if (after) knot(Offset(x, y), dye, ground, 5.dp.toPx())
    }.heightIn(min = if (after) 56.dp else 72.dp).padding(start = 32.dp, end = 20.dp, top = 10.dp, bottom = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically, // the columns of a chat row
) {
    if (after) Spacer(Modifier.width(52.dp)) else if (chat?.chat?.kind == ChatKind.SELF) ClothTile(52.dp) else Avatar(h.message.chat, chat?.shown ?: h.title, chat?.avatar, 52.dp, group = chat?.chat?.kind == ChatKind.GROUP)
    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val who = if (h.message.mine) "You" else h.senderName ?: "Contact"
            Say(if (after) who else h.title.ifEmpty { NOTES } + if (h.message.mine || h.title != who) " · $who" else "", if (after) Type.label else Type.titleSmall, Modifier.weight(1f), if (after) Ui.c.text2 else Color.Unspecified, lines = 1)
            Text(moment(LocalContext.current, h.message.at), color = Ui.c.text3, style = Type.meta)
        }
        val body = remember(h.message.body, words) { around(h.message.body, words) }
        Seamed(marked(body, words), remember(body, words) { found(body, words) }, dye, Type.bodySmall.forText(body), Ui.c.text2, lines = if (LocalDensity.current.fontScale > 1.7f) 4 else 2) // what was found is read whole, also with the largest letters
    }
} }

/** The part of a long text that holds the first word found. */
internal fun around(text: String, words: String): String {
    val at = found(text, words).firstOrNull()?.first ?: words.trim().split(Regex("\\s+")).map { text.indexOf(it, ignoreCase = true) }.filter { it >= 0 }.minOrNull() ?: 0
    val space = if (at < 60) -1 else text.lastIndexOf(' ', at - 30)
    // Without a space near (a long address, Chinese or Japanese), it starts a little before the word found, never in the middle of a character.
    val from = if (at < 60) 0 else if (space >= at - 90) space else (at - 30).let { if (Character.isLowSurrogate(text[it])) it - 1 else it }
    return (if (from > 0) "…" else "") + text.substring(from).trim().replace('\n', ' ')
}

@Composable
private fun marked(text: String, words: String): AnnotatedString {
    val style = SpanStyle(MARK_INK, fontWeight = FontWeight.Bold, background = MARK)
    return buildAnnotatedString {
        append(text)
        found(text, words).forEach { addStyle(style, it.first, it.last + 1) }
    }
}

@Composable
fun FileLine(f: FileItem, onClick: () -> Unit) {
    val c = LocalContext.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 72.dp).padding(start = 32.dp, end = 20.dp, top = 10.dp, bottom = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        val small = remember(f.file.id) { tiny(f.file.thumb) }
        Box(Modifier.size(52.dp).clip(Shape.s).background(Ui.c.surface2), Alignment.Center) {
            if (small != null) Image(small, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Glyph(when (f.file.kind) { FileKind.VOICE -> R.drawable.ic_mic; FileKind.AUDIO -> R.drawable.ic_music_note; FileKind.IMAGE -> R.drawable.ic_image; FileKind.VIDEO -> R.drawable.ic_videocam; else -> R.drawable.ic_description }, tint = Ui.c.text2)
        }
        Column(Modifier.weight(1f)) {
            Say(f.file.name.ifEmpty { when (f.file.kind) { FileKind.VOICE -> "Voice message"; FileKind.IMAGE -> "Photo"; FileKind.VIDEO -> "Video"; else -> "File" } }, Type.titleSmall, lines = 1)
            Say(listOfNotNull(if (f.file.millis > 0) length(f.file.millis) else null, size(c, f.file.size), moment(c, f.at)).joinToString(" · "), Type.bodySmall, color = Ui.c.text2)
        }
    }
}
