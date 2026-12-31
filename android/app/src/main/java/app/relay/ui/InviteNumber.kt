package app.relay.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.telephony.PhoneNumberUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.core.Invite
import kotlinx.coroutines.launch

/** An invitation to one phone number. The number goes to the app for text messages and nowhere else: not to the service, and it is not kept. */
internal object ByNumber {
    /** What can be dialled, or null: too short, too long, or no number at all. Digits of other scripts count as well. */
    fun clean(text: String): String? {
        val t = text.trim(); if (t.any { it.isLetter() }) return null
        val n = PhoneNumberUtils.stripSeparators(PhoneNumberUtils.convertKeypadLettersToDigits(t.map { c -> if (c.isDigit()) Character.digit(c, 10).digitToChar() else c }.joinToString("")))
        val digits = n.count(Char::isDigit)
        return n.takeIf { digits in 7..15 && n.withIndex().all { (i, c) -> c.isDigit() || c == '+' && i == 0 } }
    }
    /** The phone's app for text messages, with the number and the words filled in. The person taps Send there. */
    fun message(number: String, i: Invite, app: String): Intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)).putExtra("sms_body", i.message(app))
    fun open(c: Context, i: Intent) = try { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }
}

@Composable
fun InviteNumberPage() {
    val a = LocalActs.current; val nav = LocalNav.current; val c = LocalContext.current
    val scope = rememberCoroutineScope(); val brand = stringResource(R.string.app_name)
    var typed by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var number by rememberSaveable { mutableStateOf("") } // chosen; empty: still choosing
    var list by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val book = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val u = r.data?.data; a.graph.lock.returned(u != null)
        if (u != null) scope.launch { val p = picked(c, u); val n = p?.phones?.firstOrNull()?.let(ByNumber::clean); if (n == null) a.say("This entry has no number that can be used. Type it in instead.") else { name = p.name; number = n } }
    }
    val open = rememberBook({ list = true }) {
        a.graph.lock.trip(); try { book.launch(Intent(Intent.ACTION_PICK).setType(ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE)) } catch (_: ActivityNotFoundException) { a.graph.lock.stayed(); a.say("This phone has no address book app. Type the number in instead.") }
    }
    fun back() { if (number.isNotEmpty()) { number = ""; name = "" } else if (list) list = false else nav.back() }
    BackHandler(number.isNotEmpty() || list) { back() }
    /** A new code for each person: it is good for one. It is made only when somebody is really invited. */
    fun invite(go: (Invite) -> Unit) { if (busy) return; busy = true; a.run { try { go(engine.account.friendCode(false)) } finally { busy = false } } }
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(if (number.isNotEmpty()) "Invite" else if (list) "Your address book" else "Invite by phone number", { back() })
        if (number.isNotEmpty()) return@Column Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).oneColumn().padding(20.dp).safeBottom(), Arrangement.spacedBy(14.dp)) {
            Say(name.ifBlank { number }, Type.title); if (name.isNotBlank()) Say(number, Type.body, color = Ui.c.text2)
            Say("Your text message app opens with the invitation written for this number. You tap Send there. When they open the link, the app is installed if needed, and you two are connected.", Type.body, color = Ui.c.text2)
            Button("Write the text message", Modifier.fillMaxWidth(), icon = R.drawable.ic_chat_bubble, busy = busy) { invite { i -> if (!ByNumber.open(c, ByNumber.message(number, i, brand))) { a.say("This phone has no app for text messages. Choose another app."); c.pass(invitation(i, brand), "Send the link with") } } }
            Button("Send with another app", Modifier.fillMaxWidth(), Btn.TONAL, icon = R.drawable.ic_share, enabled = !busy) { invite { i -> c.pass(invitation(i, brand), "Send the link with") } }
            Say("The link is good for one person, for 7 days. A text message can cost what your phone plan asks for it; the app takes nothing.", Type.bodySmall, color = Ui.c.text2)
        }
        if (list) return@Column BookList(Modifier.weight(1f)) { who, n -> ByNumber.clean(n)?.let { name = who; number = it } ?: a.say("No text message can go to this number.") }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).oneColumn().padding(vertical = 12.dp).safeBottom(), Arrangement.spacedBy(14.dp)) {
            Card { Item("From your address book", "The number stays on this phone. It is not sent to our service.", R.drawable.ic_person) { open() } }
            Section("Or type it in")
            Field(typed, { typed = it.take(40) }, "Phone number", Modifier.padding(horizontal = 20.dp), "+91 …", keyboard = KeyboardOptions(keyboardType = KeyboardType.Phone))
            Button("Continue", Modifier.padding(horizontal = 20.dp).fillMaxWidth(), enabled = ByNumber.clean(typed) != null) { ByNumber.clean(typed)?.let { name = ""; number = it } }
        }
    }
}
