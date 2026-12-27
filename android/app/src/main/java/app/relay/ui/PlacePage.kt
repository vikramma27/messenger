package app.relay.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.core.Shelf
import app.relay.core.ShelfTrouble
import app.relay.work.Attics
import app.relay.work.Way
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** What the app says about a place before the person connects it. [address]: the same for everybody there, so nobody has to type it. */
private class Known(val place: String, val title: String, val note: String, val address: String, val steps: List<String>, val user: String, val word: String)

private fun known(app: String) = listOf(
    Known(Way.KOOFR, "Koofr", "koofr.eu", "https://app.koofr.net/dav/Koofr", listOf(
        "Sign in at app.koofr.net in your browser. In the preferences, open Password.",
        "Make a new password for apps there, name it $app, and copy it.",
        "Type it here, together with the e-mail address of your account."), "E-mail address of your account", "Password for apps"),
    // Their notice of 20 April 2026, still so on 27 December 2026. When it ends, the second sentence goes.
    Known(Way.INFINI, "InfiniCLOUD", "infini-cloud.net. New accounts have to wait for a place there at the moment.", "", listOf(
        "Sign in at infini-cloud.net in your browser, open My Page, and turn on Apps Connection.",
        "The page shows an address, an ID and a password for apps. That password is shown only once: copy it.",
        "Type all three here."), "Connection ID", "Apps password"),
    Known(Way.OTHER, "Another cloud", "With an address that other apps can use (WebDAV)", "", listOf(
        "Many clouds give an address for other apps. Look for the word WebDAV on their help pages.",
        "If yours can make a password only for apps, use that one, not the one you sign in with."), "User name", "Password"),
)

/**
 * Where the copy shall lie when it is not at Google: the person chooses the place and types how to get in, and it is tried before it is used.
 * [typed]: how it was until now, without the password. [google]: their Google Drive can be chosen here, too. [now]: what the place is called where a copy lies already. [onDone]: the choice stands in [Attics.next].
 */
@Composable
internal fun PlacePage(attics: Attics, typed: Way?, google: Boolean, now: String?, onClose: () -> Unit, onDone: () -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var place by rememberSaveable { mutableStateOf(typed?.place) }
    var address by rememberSaveable { mutableStateOf(typed?.address.orEmpty()) }
    var user by rememberSaveable { mutableStateOf(typed?.user.orEmpty()) }
    // Only here, and only while the page is open: Android would write anything else down for the time the app is closed.
    var word by remember { mutableStateOf("") }
    var seen by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var good by remember { mutableStateOf<Pair<Way, Shelf.Room?>?>(null) }
    var wrong by remember { mutableStateOf<String?>(null) }
    val app = stringResource(R.string.app_name); val all = remember(app) { known(app) }
    val at = all.firstOrNull { it.place == place }
    fun choose(p: String?) { place = p; address = ""; user = ""; if (p != null && p == typed?.place) { address = typed.address; user = typed.user }; word = ""; seen = false; good = null; wrong = null }
    val back = { if (busy) Unit else if (at == null || at.place == typed?.place) onClose() else choose(null) }
    BackHandler(onBack = back)
    val scroll = rememberScrollState(); val still = Ui.still; val focus = LocalFocusManager.current
    // On a small phone the answer, and the button that goes on, would stand below the edge.
    LaunchedEffect(good, wrong) { if (good != null || wrong != null) { withFrameNanos { }; if (still) scroll.scrollTo(scroll.maxValue) else scroll.animateScrollTo(scroll.maxValue) } }
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(at?.title ?: "Choose a cloud", back)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).oneColumn().padding(horizontal = 16.dp, vertical = 8.dp).safeBottom(), Arrangement.spacedBy(14.dp)) {
            if (at == null) {
                Say("Your copy can lie at any of these. You need an account there. If you have none, open one on their own page first.", Type.body, Modifier.padding(4.dp), Ui.c.text2)
                Card(out = 0.dp) {
                    if (google) { Item("Google Drive", "With your Google account", R.drawable.ic_backup) { attics.chooseGoogle(); onDone() }; Line() }
                    all.forEachIndexed { i, k -> if (i > 0) Line(); Item(k.title, k.note, if (k.place == Way.OTHER) R.drawable.ic_link else R.drawable.ic_backup) { choose(k.place) } }
                }
                if (now != null) Say("The copy that lies in $now now stays there, but nothing new goes into it, and only the recovery key opens it then. If you do not want to leave it there, go back, switch the copy off, and delete it first.", Type.bodySmall, Modifier.padding(4.dp), Ui.c.text2)
                return@Column
            }
            Column(Modifier.padding(horizontal = 4.dp), Arrangement.spacedBy(10.dp)) { at.steps.forEach { Knotted(it) } }
            fun changed() { good = null; wrong = null }
            val plainText = KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Uri)
            if (at.address.isEmpty()) Field(address, { address = it.take(500); changed() }, "Address", hint = "https://", keyboard = plainText)
            Field(user, { user = it.take(200); changed() }, at.user, keyboard = plainText.copy(keyboardType = KeyboardType.Email))
            Private()
            Field(word, { word = it.take(500); changed() }, at.word, keyboard = plainText.copy(keyboardType = KeyboardType.Password),
                visual = if (seen) VisualTransformation.None else PasswordVisualTransformation(),
                end = { IconBtn(if (seen) R.drawable.ic_visibility_off else R.drawable.ic_visibility, if (seen) "Hide the password" else "Show the password") { seen = !seen } })
            Say("The password stays on this phone, under lock and key, and goes to this address only.", Type.bodySmall, Modifier.padding(horizontal = 4.dp), Ui.c.text2)
            val way = Way(at.place, at.address.ifEmpty { address.trim().let { if ("://" in it) it else "https://$it" } }, user.trim(), word.trim())
            val g = good?.takeIf { it.first == way }
            wrong?.let { Say(it, Type.body, Modifier.padding(horizontal = 4.dp), Ui.c.danger) }
            if (g != null) Card(out = 0.dp) { Item("It works", g.second?.let { r -> r.all?.let { "${size(c, (it - r.used).coerceAtLeast(0))} free there" } } ?: "How much is free is not said there", R.drawable.ic_check_circle) }
            if (g != null) Button(if (at.place == Way.OTHER) "Use this cloud" else "Use ${at.place}", Modifier.fillMaxWidth()) { attics.choose(way); onDone() }
            else Button("Test it", Modifier.fillMaxWidth(), busy = busy, enabled = user.isNotBlank() && word.isNotBlank() && (at.address.isNotEmpty() || address.isNotBlank())) {
                busy = true; wrong = null; focus.clearFocus() // the keyboard would cover the answer
                scope.launch {
                    try { good = way to attics.trial(way) } catch (x: CancellationException) { throw x } catch (x: Exception) { wrong = placeTrouble(x, at.place) } finally { busy = false }
                }
            }
            if (at.place == typed?.place) Button("Choose another place", Modifier.fillMaxWidth(), Btn.TEXT, enabled = !busy) { choose(null) }
        }
    }
}

/** On a phone where Google is not to be had: the same copy at another place. */
@Composable
internal fun OwnCloud(enabled: Boolean, onClick: () -> Unit) {
    Section("Or a cloud of your own", side = 4.dp)
    Say("A copy that is kept up to date all day by itself, in a cloud you have an account with. A code of six digits opens it.", Type.body, Modifier.padding(4.dp), Ui.c.text2)
    Button("Use a cloud", Modifier.fillMaxWidth(), Btn.TONAL, icon = R.drawable.ic_backup, enabled = enabled, onClick = onClick)
}

/** Why a place cannot be used the way it was typed. */
internal fun placeTrouble(x: Throwable, place: String): String = when {
    x is IllegalArgumentException -> "This address is not safe for a password. It has to begin with https://"
    x is ShelfTrouble && x.why == ShelfTrouble.Why.ASK -> if (place == Way.OTHER) "The name or the password is not right. Some clouds want a password that was made only for apps." else "The name or the password is not right. It has to be the password for apps, not the one you sign in with."
    x is ShelfTrouble && x.why == ShelfTrouble.Why.GONE -> "There is no folder at this address. Check it letter by letter."
    x is ShelfTrouble && x.why == ShelfTrouble.Why.ODD -> "Something answers at this address, but not the way a cloud for files does. Check the address."
    x is javax.net.ssl.SSLException -> "This address could not show that it is what it says, so the password was not sent. Check the address."
    x is java.net.UnknownHostException -> "This address was not found. Check it, and your connection."
    else -> explain(x)
}
