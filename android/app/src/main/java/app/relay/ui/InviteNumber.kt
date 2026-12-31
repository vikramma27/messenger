package app.relay.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.core.Bond
import app.relay.core.Crypto
import app.relay.core.Found
import app.relay.core.Invite
import app.relay.core.unb64
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * People by phone number. An invitation goes to the app for text messages and nowhere else, and it is the proof as well: only who holds the number
 * gets it. Looking for a number asks our service, for one number and only at a touch.
 */
internal object ByNumber {
    /** What can be dialled, or null: too short, too long, or no number at all. Digits of other scripts count as well. */
    fun clean(text: String): String? {
        val t = text.trim(); if (t.any { it.isLetter() }) return null
        val n = PhoneNumberUtils.stripSeparators(PhoneNumberUtils.convertKeypadLettersToDigits(t.map { c -> if (c.isDigit()) Character.digit(c, 10).digitToChar() else c }.joinToString("")))
        val digits = n.count(Char::isDigit)
        return n.takeIf { digits in 7..15 && n.withIndex().all { (i, c) -> c.isDigit() || c == '+' && i == 0 } }
    }
    /** The same number as the whole world writes it, +914412345678, or null. Without a country in front it is one of the country of this phone. */
    fun world(c: Context, number: String): String? {
        val t = c.getSystemService(TelephonyManager::class.java)
        val land = listOf(t?.simCountryIso, t?.networkCountryIso, Locale.getDefault().country).firstOrNull { !it.isNullOrBlank() } ?: return number.takeIf { it.startsWith("+") }
        return PhoneNumberUtils.formatNumberToE164(number, land.uppercase(Locale.ROOT)) ?: number.takeIf { it.startsWith("+") } // an old phone does not know every new range of numbers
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
    fun invite(sent: String? = null, go: (Invite) -> Unit) { if (busy) return; busy = true; a.run { try { go(engine.account.friendCode(false, sent)) } finally { busy = false } } }
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(if (number.isNotEmpty()) "Invite" else if (list) "Your address book" else "Invite by phone number", { back() })
        if (number.isNotEmpty()) return@Column Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).oneColumn().padding(20.dp).safeBottom(), Arrangement.spacedBy(14.dp)) {
            Say(name.ifBlank { number }, Type.title); if (name.isNotBlank()) Say(number, Type.body, color = Ui.c.text2)
            Say("Your text message app opens with the invitation written for this number. You tap Send there. When they open the link, the app is installed if needed, and you two are connected.", Type.body, color = Ui.c.text2)
            Button("Write the text message", Modifier.fillMaxWidth(), icon = R.drawable.ic_chat_bubble, busy = busy) { invite(ByNumber.world(c, number) ?: number) { i -> if (!ByNumber.open(c, ByNumber.message(number, i, brand))) { a.say("This phone has no app for text messages. Choose another app."); c.pass(invitation(i, brand), "Send the link with") } } }
            Button("Send with another app", Modifier.fillMaxWidth(), Btn.TONAL, icon = R.drawable.ic_share, enabled = !busy) { invite { i -> c.pass(invitation(i, brand), "Send the link with") } }
            Say("Whoever opens this text holds this number. Then your phone marks it as confirmed. A link sent with another app confirms nothing.", Type.bodySmall, color = Ui.c.text2)
            NumberSearch(number)
            Say("The link is good for one person, for 7 days. A text message can cost what your phone plan asks for it; the app takes nothing.", Type.bodySmall, color = Ui.c.text2)
        }
        if (list) return@Column BookList(Modifier.weight(1f)) { who, n -> ByNumber.clean(n)?.let { name = who; number = it } ?: a.say("No text message can go to this number.") }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).oneColumn().padding(vertical = 12.dp).safeBottom(), Arrangement.spacedBy(14.dp)) {
            Card { Item("From your address book", "The number stays on this phone. It is not sent to our service.", R.drawable.ic_person) { open() } }
            Section("Or type it in")
            Field(typed, { typed = it.take(40) }, "Phone number", Modifier.padding(horizontal = 20.dp), "+91 …", keyboard = KeyboardOptions(keyboardType = KeyboardType.Phone))
            Button("Continue", Modifier.padding(horizontal = 20.dp).fillMaxWidth(), enabled = ByNumber.clean(typed) != null) { ByNumber.clean(typed)?.let { name = ""; number = it } }
            OwnNumber()
        }
    }
}

/** Whether somebody with this number is here already. Only who allowed it is found, and what they typed is not proven. */
@Composable
private fun NumberSearch(number: String) {
    val a = LocalActs.current; val nav = LocalNav.current; val c = LocalContext.current
    var busy by remember(number) { mutableStateOf(false) }
    var people by remember(number) { mutableStateOf<List<Found>?>(null) }
    val world = remember(number) { ByNumber.world(c, number) }
    Button("Look for this number here", Modifier.fillMaxWidth(), Btn.TONAL, icon = R.drawable.ic_search, busy = busy, enabled = world != null) { if (!busy) { busy = true; a.run { try { people = engine.account.findNumber(world!!) } finally { busy = false } } } }
    if (world == null) Say("To look for it, write the country in front, such as +91.", Type.bodySmall, color = Ui.c.text2)
    val found = people ?: return
    if (found.isEmpty()) return Say("Nobody with this number can be found. They may not be here, or have not allowed it. Send them the invitation.", Type.bodySmall, color = Ui.c.text2)
    Card { found.forEachIndexed { i, f -> if (i > 0) Line(); Item("@${f.handle}", "Says this is their number. Not confirmed.", R.drawable.ic_person_add) {
        a.run { if (dao.contact(f.accountId)?.bond == Bond.FRIEND) nav.go(Page.Info(f.accountId)) else { chats.ask(f.accountId, handle = f.handle, key = Crypto.fingerprint(f.identityKey.unb64())); say("Request sent.") } }
    } } }
    Say("Anybody can type any number. To be sure, send the text message above: once they open it, the number is confirmed.", Type.bodySmall, color = Ui.c.text2)
}

/** To be found by the own number: off until the person switches it on. */
@Composable
private fun OwnNumber() {
    val a = LocalActs.current; val c = LocalContext.current
    val own by remember { a.engine.account.ownNumberFlow() }.collectAsStateWithLifecycle(null)
    var ask by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    Section("Your own number")
    Card { Toggle("Let people find me by my number", own?.let { "Whoever types $it can ask to connect." } ?: "Off: only your invitation and your handle work.", own != null, icon = R.drawable.ic_call) { on -> if (on) ask = true else a.run { engine.account.setNumber("") } } }
    if (ask) Sheet({ ask = false }) {
        val world = ByNumber.clean(text)?.let { ByNumber.world(c, it) }
        Column(Modifier.padding(horizontal = 20.dp).imePadding(), Arrangement.spacedBy(14.dp)) {
            Say("Your phone number", Type.title)
            Say("Our service keeps a locked form of it, not the number itself. Others can only check a number they already have.", Type.bodySmall, color = Ui.c.text2)
            Field(text, { text = it.take(40) }, "", hint = "+91 …", keyboard = KeyboardOptions(keyboardType = KeyboardType.Phone))
            Button("Allow", Modifier.fillMaxWidth(), enabled = world != null, busy = busy) { if (!busy) { busy = true; a.run { try { engine.account.setNumber(world!!); ask = false } finally { busy = false } } } }
        }
    }
}
