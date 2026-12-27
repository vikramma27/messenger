package app.relay.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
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
internal fun MemberRow(p: Person2, me: String?, creator: String?, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().bead(p.contact.id, dyeOf(p.contact.id).solid).then(if (p.contact.id != me) Modifier.clickable(onClick = onClick) else Modifier.semantics(mergeDescendants = true) {}).padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Avatar(p.contact.id, p.contact.shown, p.contact.avatar, 40.dp)
        // With large letters what they are here stands under the name, so that neither is cut.
        FlowRow(Modifier.weight(1f), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.padding(end = 12.dp)) { Say(if (p.contact.id == me) "You" else p.contact.shown, Type.titleSmall, lines = 1); if (p.contact.handle.isNotEmpty()) Say("@${p.contact.handle}", Type.bodySmall, color = Ui.c.text2, lines = 1) }
            if (p.contact.id == creator) Say("Made the group", Type.caption, color = Ui.c.ink) else if (p.admin) Say("Admin", Type.caption, color = Ui.c.ink)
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

/** Everybody in a group, admins first, with a search. */
@Composable
fun MembersPage(chat: String) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val item by remember(chat) { a.dao.chatFlow(chat) }.collectAsStateWithLifecycle(null)
    val people by remember(chat) { a.dao.peopleFlow(chat) }.collectAsStateWithLifecycle(emptyList())
    val me by a.engine.me.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    var whoId by rememberSaveable { mutableStateOf("") }
    val hub = rememberHub() // back from a member's page shows their sheet again
    val x = item?.chat ?: return
    val list = people.filter { it.contact.fits(text.trim()) }
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(plural(people.size, "member"), { nav.back() }, note = x.title)
        Field(text, { text = it }, "", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), "Search")
        LazyColumn(Modifier.weight(1f).safeBottom()) {
            items(list, { it.contact.id }) { p -> MemberRow(p, me?.id, x.creator) { whoId = p.contact.id; hub.show() } }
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
