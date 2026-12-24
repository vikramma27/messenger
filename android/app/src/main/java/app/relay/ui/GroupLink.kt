package app.relay.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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

/** For admins: the group's link, a new one, switching it off, and the people who asked to join. */
@Composable
fun GroupLinkSheet(group: String, onClose: () -> Unit) = Sheet(onClose) {
    val a = LocalActs.current
    val c = LocalContext.current
    val link by remember(group) { a.engine.joins.link(group) }.collectAsStateWithLifecycle(null)
    val asking by remember(group) { a.engine.joins.asking(group) }.collectAsStateWithLifecycle(emptyList())
    var renew by remember { mutableStateOf(false) }
    var stop by remember { mutableStateOf(false) }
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
            Row {
                Button("Copy", kind = Btn.TEXT) { copy(c, x.web(), true); a.say("Copied") }
                Button("New link", kind = Btn.TEXT) { renew = true }
                Button("Switch off", kind = Btn.TEXT) { stop = true }
            }
        }
        if (asking.isNotEmpty()) {
            Section("Asking to join")
            Card(out = 0.dp) {
                asking.forEachIndexed { i, p ->
                    if (i > 0) Line()
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Avatar(p.who, p.name, null, 40.dp)
                        Column(Modifier.weight(1f)) {
                            Say(p.name.ifEmpty { "Somebody" }, Type.titleSmall, lines = 1)
                            Say(p.note.ifEmpty { "@${p.handle}" }, Type.bodySmall, color = Ui.c.text2, lines = 2)
                        }
                        Button("No", kind = Btn.TEXT, small = true) { a.run { engine.joins.decline(group, p.who) } }
                        Button("Let in", kind = Btn.TONAL, small = true) { a.run { engine.joins.approve(group, p.who); say("${p.name.ifEmpty { "They" }} can now read and write in the group.") } }
                    }
                }
            }
        }
        Button("Close", kind = Btn.TEXT, onClick = onClose)
    }
    if (renew) Ask("Make a new link?", "The old link stops working. Whoever asked already can still be let in.", "New link", danger = false, onNo = { renew = false }) { renew = false; a.run { engine.joins.make(group, renew = true) } }
    if (stop) Ask("Switch the link off?", "Nobody can ask to join with it any more. You can make a new one later.", "Switch off", onNo = { stop = false }) { stop = false; a.run { engine.joins.stop(group) } }
}
