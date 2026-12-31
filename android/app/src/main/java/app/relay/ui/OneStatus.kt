package app.relay.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.core.Contact
import app.relay.core.OnePerson

// A status for one person: how it is chosen, and how both of them are told.

/** Whom a status is for that is made now: the one [chosen], or the only one who is left of several. Null: more than one, nobody, or everybody of one. */
internal fun aloneFor(chosen: String?, friends: List<Contact>, hidden: Collection<String>): String? =
    chosen ?: if (friends.size < 2) null else friends.filter { it.id !in hidden }.singleOrNull()?.id

internal fun reachWords(only: String?, friends: List<Contact>, hidden: Collection<String>): String {
    if (only != null) return friends.find { it.id == only }?.let { "Only ${it.shown}" } ?: "Nobody"
    val n = friends.count { it.id in hidden }
    return if (n == 0) "All contacts" else "${friends.size - n} of ${friends.size}"
}

/** Who can see this one status. What is chosen here is not kept for the next one. */
@Composable
internal fun WhoSeesThis(friends: List<Contact>, hidden: MutableList<String>, only: String?, onOnly: (String?) -> Unit, onClose: () -> Unit) = Sheet(onClose, own = true) {
    var one by rememberSaveable { mutableStateOf(only != null) }
    Say("Who can see it", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
    if (friends.isEmpty()) return@Sheet Say("Your status reaches people you are connected with. There is nobody yet.", Type.body, Modifier.padding(24.dp), Ui.c.text2)
    Segment(listOf("Several", "One person"), if (one) 1 else 0, Modifier.padding(horizontal = 16.dp)) { one = it == 1; if (!one) onOnly(null) }
    Say(if (one) "Only this person gets it, and only they see that it is for them. Nobody else learns of it." else "Only for this status. The next one starts again with “Who sees my status”.", Type.bodySmall, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), Ui.c.text2)
    Names(friends, hidden, only, one) { onOnly(it); onClose() }
}

@Composable
private fun ColumnScope.Names(friends: List<Contact>, hidden: MutableList<String>, only: String?, one: Boolean, onPick: (String) -> Unit) = LazyColumn(Modifier.weight(1f, false)) {
    items(friends, { it.id }) { p ->
        if (one) Choice(p.shown, on = p.id == only) { onPick(p.id) }
        else Toggle(p.shown, null, p.id !in hidden) { on -> if (on) hidden -= p.id else hidden += p.id }
    }
}

/** Every status that is for one person, and for whom. */
@Composable
internal fun rememberOnePerson(): State<Map<String, String>> { val e = LocalActs.current.engine; return remember { OnePerson.flow(e) }.collectAsStateWithLifecycle(emptyMap()) }

/** Behind the time of a part: for whom it is, when it is for one person. */
@Composable
internal fun onlyWords(only: String?, mine: Boolean): String {
    if (only == null) return ""
    return if (mine) " · Only for ${nameOf(only)}" else " · Only for you"
}
@Composable
internal fun nameOf(id: String): String { val a = LocalActs.current; return remember(id) { a.dao.contactFlow(id) }.collectAsStateWithLifecycle(null).value?.shown?.ifEmpty { null } ?: "this person" }
