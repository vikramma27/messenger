package app.relay.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Contact
import app.relay.core.Settings
import app.relay.core.shows

// Who sees when this person is online and was last here: the contacts or nobody, and for single persons something else.

private const val TITLE = "Online and last seen"
private const val BOTH = "It counts both ways: from whom you hide it, you do not see theirs."

private fun wide(s: Settings) = if (s.presence) "My contacts" else "Nobody"
private fun except(s: Settings): String {
    val yes = s.presenceOf.count { it.value }; val no = s.presenceOf.size - yes
    return listOfNotNull(if (yes > 0) "always for ${plural(yes, "person", "people")}" else null, if (no > 0) "never for ${plural(no, "person", "people")}" else null).joinToString(", ")
}
private fun Settings.with(who: Collection<String>, may: Boolean?) = copy(presenceOf = if (may == null) presenceOf - who.toSet() else presenceOf + who.associateWith { may })

/** In the settings: who sees it, and how many are treated otherwise. */
@Composable
internal fun SightRow(s: Settings, set: ((Settings) -> Settings) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Item(TITLE, listOf(wide(s), except(s)).filter { it.isNotEmpty() }.joinToString(", ") + ".") { open = true }
    if (open) SightSheet(s, set) { open = false }
}

@Composable
private fun SightSheet(s: Settings, set: ((Settings) -> Settings) -> Unit, onClose: () -> Unit) {
    val a = LocalActs.current
    var add by rememberSaveable { mutableStateOf(0) } // 1: people who always see it, 2: people who never do
    val known by remember { a.dao.everyoneFlow() }.collectAsStateWithLifecycle(emptyList())
    val others = remember(known, s.presenceOf) { known.filter { it.id in s.presenceOf }.sortedBy { it.shown.lowercase() } }
    if (add == 0) Sheet(onClose, own = true) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Say(TITLE, Type.title, Modifier.padding(horizontal = 20.dp))
            Say("Who sees when you have the app open, and when you last had. $BOTH", Type.bodySmall, Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp), Ui.c.text2)
            Card(Modifier.selectableGroup()) {
                Choice("My contacts", "In groups, too, only those you are connected with", s.presence) { set { it.copy(presence = true) } }; Line()
                Choice("Nobody", "Nothing is sent, and nothing is kept", !s.presence) { set { it.copy(presence = false) } }
            }
            Section("Something else for single people")
            Card {
                others.forEach { p -> val may = s.presenceOf[p.id] == true
                    PersonRow(p, { Button(if (may) "Always" else "Never", kind = Btn.TONAL, small = true) { set { it.with(listOf(p.id), !may) } }; IconBtn(R.drawable.ic_close, "No exception for ${p.shown}") { set { it.with(listOf(p.id), null) } } }) { set { it.with(listOf(p.id), !may) } }
                    Line()
                }
                Item("They always see it", "Also while others do not", R.drawable.ic_visibility) { add = 1 }; Line()
                Item("They never see it", "Also while others do. They are not told.", R.drawable.ic_visibility_off) { add = 2 }
            }
            Spacer(Modifier.height(8.dp))
            Say("A linked phone or tablet has its own choice.", Type.bodySmall, Modifier.fillMaxWidth().padding(horizontal = 20.dp), Ui.c.text2)
        }
    }
    if (add != 0) { val may = add == 1; PickPeople(if (may) "Always see it" else "Never see it", s.presenceOf.keys, 1_000, { add = 0 }) { who -> add = 0; set { it.with(who, may) } } }
}

/** On the page of a person. */
@Composable
internal fun SightOfOne(p: Contact, s: Settings) {
    val a = LocalActs.current; var open by rememberSaveable { mutableStateOf(false) }
    fun put(may: Boolean?) { open = false; a.run { engine.save { it.with(listOf(p.id), may) } } }
    val own = s.presenceOf[p.id]
    Item("Sees when you are online", when (own) { true -> "Always, whatever holds for others"; false -> "Never. You do not see it of them either."; null -> if (s.shows(p.id, true)) "Yes, like your other contacts" else "No, like your other contacts" }, if (s.shows(p.id, true)) R.drawable.ic_visibility else R.drawable.ic_visibility_off) { open = true }
    if (open) Sheet({ open = false }) {
        Say("May ${p.shown} see when you are online and were last here?", Type.title, Modifier.padding(horizontal = 20.dp))
        Say(BOTH, Type.bodySmall, Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp), Ui.c.text2)
        Card(Modifier.selectableGroup()) {
            Choice("Like your other contacts", if (s.presence) "They see it now" else "Nobody sees it now", own == null) { put(null) }; Line()
            Choice("Always", "Also while others do not", own == true) { put(true) }; Line()
            Choice("Never", "They are not told", own == false) { put(false) }
        }
        Spacer(Modifier.height(16.dp))
    }
}
