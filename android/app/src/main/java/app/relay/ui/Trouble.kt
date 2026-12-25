package app.relay.ui

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.Graph
import app.relay.MainActivity
import app.relay.graph
import app.relay.core.Engine
import app.relay.core.Message
import app.relay.core.Trouble
import app.relay.work.Backups
import kotlinx.coroutines.flow.flowOf

// When something is wrong: a message that did not go, chats that cannot be opened, a phone that was signed out.

/** Android's page for the phone's storage, where the person sees what takes the space. */
fun freeSpace(c: Context) {
    val go = Intent(android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { c.startActivity(go) }.onFailure { runCatching { c.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
}

/** "Not sent" under a message of this person. A tap tells why and offers "Try again" and "Delete". */
@Composable
fun NotSentLine(m: Message) {
    val a = LocalActs.current
    var open by remember { mutableStateOf(false) }
    Say("Not sent", Type.captionBold, Modifier.clip(Shape.s).clickable(onClickLabel = "See why") { open = true }.padding(horizontal = 8.dp, vertical = 8.dp), Ui.c.danger)
    if (open) {
        val why by remember(m.guid) { a.chats.why(m.guid) }.collectAsStateWithLifecycle(null)
        Sheet({ open = false }, full = false) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 20.dp), Arrangement.spacedBy(14.dp)) {
                Say("Not sent", Type.title, Modifier.semantics { heading() })
                Say(notSent(why), Type.body, color = Ui.c.text2)
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                    Button("Delete", Modifier.weight(1f), Btn.TONAL) { open = false; a.run { chats.delete(listOf(m), false) } }
                    if (why != Engine.WHY_GONE) Button("Try again", Modifier.weight(1f)) { open = false; a.run { chats.retry(m.guid) } }
                }
            }
        }
    }
}

/** Under the clock of a waiting message that the service refused for its limit: so it does not look stuck for no reason. */
@Composable
fun WaitingWhy(m: Message) {
    val a = LocalActs.current
    val why by remember(m.guid) { if (m.mine) a.chats.why(m.guid) else flowOf(null) }.collectAsStateWithLifecycle(null)
    if (why == Engine.WHY_LIMIT) Say("Waits: the free service has reached its limit for now", Type.caption, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), Ui.c.text2)
}

/** The chats could not be opened at the start. Never a crash at every start: what happened, and the ways out. */
@Composable
fun BrokenPage(host: MainActivity, why: Throwable) {
    val full = Trouble.of(why) == Trouble.FULL
    var erase by remember { mutableStateOf(false) }
    var restore by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(14.dp, androidx.compose.ui.Alignment.CenterVertically)) {
        Say("Your chats could not be opened", Type.headline, Modifier.semantics { heading() })
        Say(if (full) "This phone is full, so the app cannot open its data. Free some space, then try again. Nothing is lost." else "The data of the app on this phone is damaged or cannot be read. Try again first. If that does not help, restore your backup, or erase and start new.", Type.body, color = Ui.c.text2)
        Button("Try again", Modifier.fillMaxWidth()) { host.graph.openAgain() }
        if (full) Button("Free up space", Modifier.fillMaxWidth(), Btn.TONAL) { freeSpace(host) }
        else {
            Button("Restore from a backup", Modifier.fillMaxWidth(), Btn.TONAL) { restore = true }
            Button("Erase and start new", Modifier.fillMaxWidth(), Btn.TEXT) { erase = true }
        }
    }
    if (restore) Ask("Restore from a backup?", "What cannot be opened is erased and the app closes. Open it again and choose “Restore from a backup”, with your backup file and its recovery key. $VAULT_STAYS", "Erase and close", onNo = { restore = false }) { host.graph.reset(keepVault = true) }
    if (erase) Ask("Erase and start new?", "What cannot be opened is erased. Without a backup it cannot come back. $VAULT_STAYS", "Erase", onNo = { erase = false }) { host.graph.reset(keepVault = true) }
}

/** The vault is in no backup, and has nothing to do with the account: erasing the chats must not take it along. Said whether there is one or not, or it would tell of a hidden one. */
private const val VAULT_STAYS = "A vault on this phone stays, behind its PIN."

/** The same words on both phones: see the question "Remove …?" on the page Devices. */
const val SIGNED_OUT = "It gets no new messages and does not try to connect any more."

/**
 * This phone was removed from the account, or the service no longer knows the account, or a restored backup could not sign in.
 * It does not try again by itself; the person chooses.
 */
@Composable
fun SignedOutPage(host: MainActivity, graph: Graph, at: Long) {
    val a = LocalActs.current
    val e = graph.engine
    val c = LocalContext.current
    val me by e.me.collectAsState()
    val restored = me?.device == 0
    val key by produceState<String?>(null) { value = e.account.recoveryKey() }
    var busy by remember { mutableStateOf(false) }
    var erase by remember { mutableStateOf(false) }
    var reopen by remember { mutableStateOf(false) }
    val gone by produceState<Boolean?>(null, at) { value = e.account.accountGone() } // null: the service cannot be asked now
    val file = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { u ->
        if (u != null) { busy = true; a.run({ a.say("The backup is saved") }) { try { Backups.single(c, u) { engine.account.backup(it, true) } } finally { busy = false } } }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(14.dp, androidx.compose.ui.Alignment.CenterVertically)) {
        if (gone == true) {
            Say("The service no longer knows your account", Type.headline, Modifier.semantics { heading() })
            Say("It was deleted, or the service lost it. You can open a new account with these chats. Your contacts and groups learn it by themselves, because your safety code stays the same. Contacts with an older version of the app have to connect with you again.", Type.body, color = Ui.c.text2)
            Button("Open a new account with these chats", Modifier.fillMaxWidth(), busy = busy) { reopen = true }
        } else {
            Say(if (restored) "Your backup is open, but not signed in" else "This phone was signed out on ${worded(at, "dMMMM")}", Type.headline, Modifier.semantics { heading() })
            Say(when {
                gone == false && !restored -> "It was removed from your account on another phone. Your account still exists: link this phone again from a phone that is signed in. $SIGNED_OUT The chats on it stay here until you erase them."
                restored -> "The service did not take the account of this backup, or could not be reached. You can read the chats. Try again when the phone is online."
                else -> "It was removed from your account on another phone, or the service no longer knows the account. $SIGNED_OUT The chats on it stay here until you erase them."
            }, Type.body, color = Ui.c.text2)
        }
        if (gone == true) Unit else if (restored) Button("Try again", Modifier.fillMaxWidth(), busy = busy) { busy = true; a.run({ a.say("Signed in again") }) { try { engine.account.enterAgain() } finally { busy = false } } }
        else Button("Link it again", Modifier.fillMaxWidth(), enabled = !busy) { graph.begin = "link"; a.run { engine.account.forgetHere() } }
        Button("Read the chats here", Modifier.fillMaxWidth(), Btn.TONAL, enabled = !busy) { graph.reading.value = true }
        if (key != null) Button("Save a backup of what is here", Modifier.fillMaxWidth(), Btn.TONAL, enabled = !busy) { file.launch(Backups.name(System.currentTimeMillis())) }
        Button("Erase and start new", Modifier.fillMaxWidth(), Btn.TEXT, enabled = !busy) { erase = true }
    }
    if (reopen) Ask("Open a new account?", "Your chats, contacts and groups stay. Each contact sees a line in your chat that you have a new account.", "Open", danger = false, onNo = { reopen = false }) {
        reopen = false; busy = true; a.run({ a.say("Your new account is open") }) { try { engine.account.reopen() } finally { busy = false } }
    }
    if (erase) Ask("Erase this phone?", (if (key != null) "Every chat on it is erased. Save a backup first if you want to keep them." else "Every chat on it is erased and cannot come back.") + " $VAULT_STAYS", "Erase", onNo = { erase = false }) { graph.reset(keepVault = true) }
}
