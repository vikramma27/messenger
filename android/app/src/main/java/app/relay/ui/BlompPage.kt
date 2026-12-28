package app.relay.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalAutofillManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.core.ShelfTrouble
import app.relay.work.Attics
import app.relay.work.Blomp
import app.relay.work.Way
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * The way in at Blomp: the address and the password of the account, one button, and nothing to copy from anywhere. Whether they are right is tried at once,
 * and then it goes on by itself ([onDone]; the choice stands in [Attics.next]). [typed]: how it was until now. [onOther]: another place, when there is a list of them behind this page.
 */
@Composable
internal fun BlompPage(attics: Attics, typed: Way?, onClose: () -> Unit, onOther: (() -> Unit)?, onDone: () -> Unit) {
    val c = LocalContext.current; val scope = rememberCoroutineScope(); val focus = LocalFocusManager.current; val fills = LocalAutofillManager.current
    var mail by rememberSaveable { mutableStateOf(typed?.user.orEmpty()) }
    // Only here, and only while the page is open: Android would write anything else down for the time the app is closed.
    var word by remember { mutableStateOf("") }
    var seen by remember { mutableStateOf(false) }
    /** The person has gone to Blomp's page to open an account. */
    var away by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var wrong by remember { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState(); val still = Ui.still
    val ready = '@' in mail.trim().drop(1).dropLast(1) && word.isNotEmpty()
    fun go() {
        if (busy || !ready) return
        busy = true; wrong = null; focus.clearFocus() // the keyboard would cover the answer
        val way = Way(Way.BLOMP, Blomp.ENTER, mail.trim(), word)
        scope.launch {
            try { attics.trial(way); fills?.commit(); attics.choose(way); onDone() }
            catch (x: CancellationException) { throw x } catch (x: Exception) { wrong = blompTrouble(x) } finally { busy = false }
        }
    }
    BackHandler { if (!busy) onClose() }
    LaunchedEffect(busy, wrong) { if (busy || wrong != null) { withFrameNanos { }; if (still) scroll.scrollTo(0) else scroll.animateScrollTo(0) } }
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0; val low = lowScreen()
    Private()
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar("Blomp", { if (!busy) onClose() })
        Column(Modifier.weight(1f).fillMaxWidth().fades(scroll).verticalScroll(scroll).oneColumn().padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp)) {
            if (!typing) TwinCloth(0f, moving = busy, on = false, loose = if (wrong != null) Loose.THERE else null,
                said = when { busy -> "This phone asks at Blomp"; wrong != null -> "This phone and Blomp are not connected"; else -> "This phone, and an empty place at Blomp" }, side = if (low) 48.dp else 72.dp, high = if (low) 88.dp else 132.dp)
            Say(if (away) "First open the link in the letter from Blomp: the account works only after that. Then sign in here." else "Blomp gives everybody 40 GB for nothing. Sign in with your account there.", Type.body, color = Ui.c.text2)
            val plain = KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Email, ImeAction.Next)
            Field(mail, { mail = it.take(200); wrong = null }, "E-mail address", keyboard = plain, fill = ContentType.EmailAddress + ContentType.Username)
            Field(word, { word = it.take(500); wrong = null }, "Password", keyboard = plain.copy(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go), actions = KeyboardActions(onGo = { go() }), secret = !seen, fill = ContentType.Password,
                end = { IconBtn(if (seen) R.drawable.ic_visibility_off else R.drawable.ic_visibility, if (seen) "Hide the password" else "Show the password") { seen = !seen } })
            Say("The password stays on this phone, under lock and key, and goes to Blomp only. Take one that you use nowhere else.", Type.bodySmall, color = Ui.c.text2)
            Button("Create a free account", Modifier.fillMaxWidth(), Btn.TONAL, icon = R.drawable.ic_open_in_new, enabled = !busy) { if (web(c, Blomp.NEW)) { away = true; wrong = null } else wrong = NO_BROWSER }
            if (onOther != null) Button("Choose another place", Modifier.fillMaxWidth(), Btn.TEXT, enabled = !busy, onClick = onOther)
        }
        Column(Modifier.fillMaxWidth().oneColumn().padding(horizontal = 16.dp, vertical = 8.dp).safeBottom(), Arrangement.spacedBy(10.dp)) {
            wrong?.let { Say(it, Type.body, Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, Ui.c.danger) }
            Button("Connect", Modifier.fillMaxWidth(), busy = busy, enabled = ready) { go() }
        }
    }
}

internal const val NO_BROWSER = "There is no browser on this phone."

/** Opens a page in the browser. False: there is none. */
internal fun web(c: Context, url: String) = runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.isSuccess

/** Why Blomp does not let the person in, each reason with what helps. */
internal fun blompTrouble(x: Throwable): String = when {
    x is ShelfTrouble && x.why == ShelfTrouble.Why.ASK -> when (x.detail) {
        Blomp.LOCKED -> "Blomp has locked this account for a while, because a wrong password was typed too often. Wait half an hour, then try again."
        Blomp.CLOSED -> "Blomp has closed this account. Sign in on its page to see why."
        Blomp.OLD -> "Blomp wants a new password for this account. Change it on its page, then type it here."
        Blomp.SHUT -> "Blomp knows this account, but does not open its files yet. If it is new, open the link in the letter from Blomp first."
        else -> "Blomp does not take this address or this password. If the account is new, open the link in the letter from Blomp first."
    }
    x is ShelfTrouble && x.why == ShelfTrouble.Why.FULL -> "There is no room left at Blomp. Free some space there first."
    x is ShelfTrouble && x.why == ShelfTrouble.Why.BUSY -> "Blomp has too much to do at the moment. Try again in a few minutes."
    x is ShelfTrouble -> "Blomp gives an answer the app does not understand. Try again later."
    generateSequence(x) { it.cause }.take(9).any { it is java.security.cert.CertificateExpiredException || it is java.security.cert.CertificateNotYetValidException } -> "No safe line to Blomp: the clock of this phone seems to be wrong. Set the date and the time, then try again."
    x is javax.net.ssl.SSLException -> "This line to Blomp is not safe, so the password was not sent. Try another network."
    x is java.io.IOException -> "Blomp could not be reached. Check your network and try again."
    else -> explain(x)
}
