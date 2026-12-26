package app.relay.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.BuildConfig
import app.relay.R

/** So many who ask are shown at once; the others move up. */
private const val ASKERS = 20

/** For admins: the group's link, a new one, switching it off, and the people who asked to join. */
@Composable
fun GroupLinkSheet(group: String, onClose: () -> Unit) = Sheet(onClose) {
    val a = LocalActs.current
    val c = LocalContext.current
    val link by remember(group) { a.engine.joins.link(group) }.collectAsStateWithLifecycle(null)
    val asking by remember(group) { a.engine.joins.asking(group) }.collectAsStateWithLifecycle(emptyList())
    var renew by remember { mutableStateOf(false) }
    var stop by remember { mutableStateOf(false) }
    fun letIn(who: List<app.relay.core.Asking>) = a.run {
        val x = engine.joins.approve(group, who.map { it.who })
        val old = who.filter { it.who in x.old }.map { it.name.ifEmpty { "Somebody" } }
        say(when {
            old.isNotEmpty() -> (if (x.inside.size == 1) "One is in. " else if (x.inside.isNotEmpty()) "${x.inside.size} are in. " else "") + "${named(old)} ${if (old.size == 1) "has" else "have"} an app that is too old for a group of more than ${app.relay.core.Engine.SMALL_GROUP} people. " +
                if (x.told.size == x.old.size) "They were sent the link to the newest one. Let them in after that." else "They need the newest one first."
            who.size == 1 -> "${who[0].name.ifEmpty { "They" }} can now read and write in the group."
            x.inside.size == who.size -> "They can all read and write in the group now."
            else -> "${x.inside.size} of ${who.size} are in now. The others could not be reached."
        })
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Say("Invite with a link", Type.title, align = TextAlign.Center)
        val x = link
        if (x == null) {
            Say("Whoever has the link can ask to join. Nobody is in before an admin lets them in.", color = Ui.c.text2, align = TextAlign.Center)
            Button("Make a link", icon = R.drawable.ic_link) { a.run { engine.joins.make(group) } }
        } else {
            Qr(x.link(BuildConfig.SCHEME), Modifier.size(200.dp), "Code of the group's link")
            Say("Whoever has the link can ask to join. Nobody is in before an admin lets them in.", Type.bodySmall, color = Ui.c.text2, align = TextAlign.Center)
            val app = stringResource(R.string.app_name)
            Button("Send the link", icon = R.drawable.ic_share) { c.startActivity(Intent.createChooser(invitation(x, app), null)) }
            FlowRow(horizontalArrangement = Arrangement.Center) { // on a narrow phone the last one stands below, whole
                Button("Copy", kind = Btn.TEXT) { copy(c, x.web(), true); a.say("Copied") }
                Button("New link", kind = Btn.TEXT) { renew = true }
                Button("Switch off", kind = Btn.TEXT) { stop = true }
            }
        }
        if (asking.isNotEmpty()) {
            Section("Asking to join")
            if (asking.size > 1) Button("Let all ${asking.size} in", kind = Btn.TONAL) { letIn(asking) }
            Card(out = 0.dp) {
                asking.take(ASKERS).forEachIndexed { i, p ->
                    if (i > 0) Line()
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Avatar(p.who, p.name, null, 40.dp)
                        // On a narrow phone the two buttons stand below: whom to let in has to be read whole.
                        FlowRow(Modifier.weight(1f), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.padding(end = 12.dp)) {
                                Say(p.name.ifEmpty { "Somebody" }, Type.titleSmall, lines = 1)
                                Say(p.note.ifEmpty { "@${p.handle}" }, Type.bodySmall, color = Ui.c.text2, lines = 2)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Button("No", kind = Btn.TEXT, small = true) { a.run { engine.joins.decline(group, p.who) } }
                                Button("Let in", kind = Btn.TONAL, small = true) { letIn(listOf(p)) }
                            }
                        }
                    }
                }
            }
        }
        if (asking.size > ASKERS) Say("${asking.size - ASKERS} more are waiting.", Type.bodySmall, color = Ui.c.text2)
        Button("Close", kind = Btn.TEXT, onClick = onClose)
    }
    if (renew) Ask("Make a new link?", "The old link stops working. Whoever asked already can still be let in.", "New link", danger = false, onNo = { renew = false }) { renew = false; a.run { engine.joins.make(group, renew = true) } }
    if (stop) Ask("Switch the link off?", "Nobody can ask to join with it any more. You can make a new one later.", "Switch off", onNo = { stop = false }) { stop = false; a.run { engine.joins.stop(group) } }
}
