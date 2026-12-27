package app.relay.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Bond
import app.relay.core.Contact
import app.relay.core.Engine
import app.relay.core.Person2

/** So many people stand below each other on a page that shows other things as well. With more of them the first [FEW], and a way to all. */
internal const val FOLD = 12
internal const val FEW = 8

/** "Player", "Player and Guest", "Player, Guest and 5 others": who is meant, however many there are. */
internal fun named(all: List<String>): String = when {
    all.size < 2 -> all.firstOrNull().orEmpty()
    all.size < 4 -> all.dropLast(1).joinToString(", ") + " and " + all.last()
    else -> all.take(2).joinToString(", ") + " and ${all.size - 2} others"
}

private fun Contact.fits(word: String) = word.isEmpty() || shown.contains(word, true) || handle.startsWith(word.removePrefix("@"), true)

/** One member of a group: the face, the name, and what they may do in it. */
@Composable
internal fun MemberRow(p: Person2, me: String?, creator: String?, /** What is looked for: the letters found are sewn under. */ words: String = "", modifier: Modifier = Modifier, onClick: () -> Unit) =
    Row(modifier.fillMaxWidth().bead(p.contact.id, dyeOf(p.contact.id).solid).then(if (p.contact.id != me) Modifier.clickable(onClick = onClick) else Modifier.semantics(mergeDescendants = true) {}).padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Avatar(p.contact.id, p.contact.shown, p.contact.avatar, 40.dp)
        // With large letters what they are here stands under the name, so that neither is cut.
        FlowRow(Modifier.weight(1f), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.padding(end = 12.dp)) { 
                val name = if (p.contact.id == me) "You" else p.contact.shown; val hue = dyeOf(p.contact.id).solid
                Found(name, words, hue, Type.titleSmall, Ui.c.text)
                if (p.contact.handle.isNotEmpty()) Found("@${p.contact.handle}", if (name.contains(words, true)) "" else words, hue, Type.bodySmall, Ui.c.text2)
            }
            if (p.contact.id == creator) Say("Made the group", Type.caption, color = Ui.c.ink) else if (p.admin) Say("Admin", Type.caption, color = Ui.c.ink)
        }
    }

/** One line of words, with a seam under the first place where [words] stand in it. */
@Composable
private fun Found(text: String, words: String, thread: Color, style: TextStyle, color: Color) {
    val at = if (words.isEmpty()) -1 else text.indexOf(words, ignoreCase = true)
    if (at < 0) Say(text, style, color = color, lines = 1) else Seamed(AnnotatedString(text), listOf(at until at + words.length), thread, style.forText(text), color, lines = 1)
}

/** How a member hangs on the thread of the group: tied who leads it, on an open ring everybody else; the first of a [letter] carries it there. */
@Composable
private fun Hangs(leads: Boolean, letter: String?, first: Boolean, last: Boolean, content: @Composable () -> Unit) {
    val dye = Ui.dye.solid; val ground = Ui.c.bg; val grown = minOf(LocalDensity.current.fontScale, 1.4f) // the ring holds the letter, however large the letters are
    Row(Modifier.fillMaxWidth().drawBehind {
        val x = 26.dp.toPx(); val y = size.height / 2; val r = (if (letter != null) 11 * grown else if (leads) 7f else 5f).dp.toPx()
        thread(Offset(x, if (first) y else 0f), Offset(x, if (last) y else size.height), dye, 3.dp.toPx())
        knot(Offset(x, y), dye, ground, r, open = !leads, ring = 2.dp.toPx())
    }, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.padding(start = 12.dp).width(28.dp).clearAndSetSemantics { }, Alignment.Center) { if (letter != null) with(LocalDensity.current) { Whole(letter, Type.caption.copy(fontSize = (12.dp * grown).toSp(), lineHeight = (16.dp * grown).toSp(), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center), Modifier.widthIn(max = 16.dp * grown), Ui.c.text, 0.5f) } }
        content()
    }
}

/** What can be done with a member of the group [group]. */
@Composable
internal fun MemberSheet(group: String, creator: String?, p: Person2, admin: Boolean, hub: Hub) = Sheet({ hub.close() }) {
    val a = LocalActs.current
    val nav = LocalNav.current
    fun act(b: suspend Acts.() -> Unit) { hub.close(); a.run(block = b) }
    Item(p.contact.shown, "Open details", R.drawable.ic_person) { hub.go(nav, Page.Info(p.contact.id)) }
    if (p.contact.bond == Bond.FRIEND) Item("Message", icon = R.drawable.ic_chat_bubble) { act { chats.change(p.contact.id) { it }; nav.talk(p.contact.id) } }
    // The one who made the group stays, with their right, whatever later admins do.
    if (admin && p.contact.id != creator) {
        Item(if (p.admin) "No longer an admin" else "Make admin", "Admins change the group and its members", R.drawable.ic_shield_person) { act { chats.setAdmin(group, p.contact.id, !p.admin) } }
        Item("Remove from the group", icon = R.drawable.ic_block, danger = true) { act { chats.removePerson(group, p.contact.id) } }
    }
}

/** Everybody in a group on its thread: you, who leads it, and then the others by their names; with a search. */
@Composable
fun MembersPage(chat: String) = Dyed(chat) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val item by remember(chat) { a.dao.chatFlow(chat) }.collectAsStateWithLifecycle(null)
    val people by remember(chat) { a.dao.peopleFlow(chat) }.collectAsStateWithLifecycle(emptyList())
    val me by a.engine.me.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    var whoId by rememberSaveable { mutableStateOf("") }
    val hub = rememberHub() // back from a member's page shows their sheet again
    val x = item?.chat ?: return@Dyed
    val word = text.trim()
    val list = remember(people, word, me?.id, x.creator) { people.filter { it.contact.fits(word) }.sortedBy { if (it.contact.id == me?.id) 0 else if (it.contact.id == x.creator) 1 else if (it.admin) 2 else 3 } }
    // The first of each letter among those who are sorted by their names carries it.
    val letters = remember(list, me?.id) {
        var was = ""
        list.map { p -> if (p.admin || p.contact.id == x.creator || p.contact.id == me?.id) null else p.contact.shown.trim().let { n -> if (n.isEmpty()) "" else String(Character.toChars(n.codePointAt(0))).uppercase() }.let { l -> if (l == was || l.isEmpty() || !Character.isLetterOrDigit(l.codePointAt(0))) null else l.also { was = it } } }
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(plural(people.size, "member"), { nav.back() }, note = x.title)
        Field(text, { text = it }, "", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), "Search")
        LazyColumn(Modifier.weight(1f).safeBottom()) {
            itemsIndexed(list, { _, p -> p.contact.id }) { i, p ->
                Hangs(p.admin || p.contact.id == x.creator, letters.getOrNull(i), i == 0, i == list.lastIndex) { MemberRow(p, me?.id, x.creator, word.removePrefix("@")) { whoId = p.contact.id; hub.show() } }
            }
            if (list.isEmpty() && text.isNotBlank()) item { Nobody() }
        }
    }
    if (hub.shown) people.find { it.contact.id == whoId }?.let { MemberSheet(chat, x.creator, it, people.any { p -> p.contact.id == me?.id && p.admin } && !x.left, hub) }
}

@Composable
private fun Nobody() = Say("Nobody here has that name.", Type.body, Modifier.fillMaxWidth().padding(32.dp), Ui.c.text2, align = TextAlign.Center)

/** One of many people, or several of them, with a search: where a row of names for all of them would fill the page. [anybody]: the way back to all of them. */
@Composable
internal fun ChooseMember(title: String, people: List<Contact>, picked: Set<String>, onClose: () -> Unit, anybody: String? = null, several: Boolean = false, onPick: (Contact?) -> Unit) = Sheet(onClose, own = true) {
    var text by remember { mutableStateOf("") }
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) { Say(title, Type.title, Modifier.weight(1f)); if (several) Button("Done", small = true, onClick = onClose) }
    Field(text, { text = it }, "", Modifier.padding(16.dp), "Search")
    val list = people.filter { it.fits(text.trim()) }
    LazyColumn(Modifier.weight(1f, false).fillMaxWidth()) {
        if (anybody != null && text.isBlank()) item("*") { Item(anybody) { onPick(null) } }
        items(list, { it.id }) { p -> PersonRow(p, { if (p.id in picked) Glyph(R.drawable.ic_check, tint = Ui.c.ink, label = "Chosen") }) { onPick(p) } }
        if (list.isEmpty()) item("-") { Nobody() }
    }
}

/** Somebody's app is too old for a group of more than fifty people: who it is, and the way to tell them. */
@Composable
fun OldAppsAsk(a: Acts) {
    val x = a.old ?: return
    val me by a.engine.me.collectAsStateWithLifecycle()
    val names by produceState<List<String>?>(null, x) { value = a.engine.tx { x.who.filter { it != me?.id }.map { contact(it)?.shown ?: "Somebody" } } }
    val n = names ?: return
    val own = me?.id in x.who
    val body = listOfNotNull(
        "A group can have more than ${Engine.SMALL_GROUP} people once everybody in it has the newest app.",
        if (n.isEmpty()) null else "${named(n)} still ${if (n.size == 1) "has" else "have"} an older one.",
        if (!own) null else "One of your other phones ${if (n.isEmpty()) "still" else "also"} has an older one: update the app there and open it once.",
    ).joinToString(" ")
    val title = "Not everybody can come along yet"
    if (n.isEmpty()) return Waits { Hanging(title, false, { a.old = null }, { a.old = null }, { Say(body, Type.body, color = Ui.c.text2) }) { go -> Button("All right", small = true, onClick = go) } }
    Ask(title, body, "Send them the link", danger = false, no = "Not now", onNo = { a.old = null }) {
        a.old = null
        a.run { chats.askToUpdate(x); say("Sent. Try again once they have updated the app and opened it.") }
    }
}
