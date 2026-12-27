package app.relay.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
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

/** What the app says about a place before the person connects it. [address]: the same for everybody there, so nobody has to type it. [at]: below which of the [steps] the address is typed, and below which the name and the password. */
private class Known(val place: String, val title: String, val note: String, val address: String, val steps: List<String>, val user: String, val word: String, val at: Pair<Int, Int>)

private fun known(app: String) = listOf(
    Known(Way.KOOFR, "Koofr", "koofr.eu", "https://app.koofr.net/dav/Koofr", listOf(
        "Sign in at app.koofr.net in your browser. In the preferences, open Password.",
        "Make a new password for apps there, name it $app, and copy it.",
        "Type it here, together with the e-mail address of your account."), "E-mail address of your account", "Password for apps", 2 to 2),
    // Their notice of 20 April 2026, still so on 27 December 2026. When it ends, the second sentence goes.
    Known(Way.INFINI, "InfiniCLOUD", "infini-cloud.net. New accounts have to wait for a place there at the moment.", "", listOf(
        "Sign in at infini-cloud.net in your browser, open My Page, and turn on Apps Connection.",
        "The page shows an address, an ID and a password for apps. That password is shown only once: copy it.",
        "Type all three here."), "Connection ID", "Apps password", 2 to 2),
    Known(Way.OTHER, "Another cloud", "With an address that other apps can use (WebDAV)", "", listOf(
        "Many clouds give an address for other apps. Look for the word WebDAV on their help pages.",
        "If yours can make a password only for apps, use that one, not the one you sign in with."), "User name", "Password", 0 to 1),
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
    /** On which side the thread came loose: here, when nothing left this phone, or there. */
    var loose by remember { mutableStateOf(Loose.THERE) }
    val scroll = rememberScrollState()
    val app = stringResource(R.string.app_name); val all = remember(app) { known(app) }
    val at = all.firstOrNull { it.place == place }
    fun choose(p: String?) { place = p; address = ""; user = ""; if (p != null && p == typed?.place) { address = typed.address; user = typed.user }; word = ""; seen = false; good = null; wrong = null; scope.launch { scroll.scrollTo(0) } }
    val there = at?.name() ?: "a cloud"
    val back = { if (busy) Unit else if (at == null || at.place == typed?.place) onClose() else choose(null) }
    BackHandler(onBack = back)
    val still = Ui.still; val focus = LocalFocusManager.current
    // The answer, and the button that goes on, stand fast at the foot; the page turns to the picture, where the thread is tied or has come loose.
    LaunchedEffect(busy, good, wrong) { if (busy || good != null || wrong != null) { withFrameNanos { }; if (still) scroll.scrollTo(0) else scroll.animateScrollTo(0) } }
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(at?.title ?: "Choose a cloud", back)
        Column(Modifier.weight(1f).fillMaxWidth().fades(scroll).verticalScroll(scroll).oneColumn().padding(horizontal = 16.dp, vertical = 8.dp).then(if (at == null) Modifier.safeBottom() else Modifier), Arrangement.spacedBy(14.dp)) {
            // The picture stays while a place is chosen; only the words below it change. While the keyboard is open, its room belongs to what is typed.
            if (!typing) TwinCloth(0f, moving = busy, on = good != null, loose = if (wrong != null) loose else null, tied = good != null,
                said = when { busy -> "This phone asks at $there"; good != null -> "This phone and $there are connected"; wrong != null -> "This phone and $there are not connected"; else -> "This phone, and an empty place in $there" }, side = if (lowScreen()) 48.dp else 72.dp, high = if (lowScreen()) 88.dp else 132.dp)
            if (at == null) {
                Say("Your copy can lie at any of these. You need an account there. If you have none, open one on their own page first.", Type.body, Modifier.padding(4.dp), Ui.c.text2)
                Card(out = 0.dp) {
                    if (google) { Item("Google Drive", "With your Google account", R.drawable.ic_backup) { attics.chooseGoogle(); onDone() }; Line() }
                    all.forEachIndexed { i, k -> if (i > 0) Line(); Item(k.title, k.note, if (k.place == Way.OTHER) R.drawable.ic_link else R.drawable.ic_backup) { choose(k.place) } }
                }
                if (now != null) Say("The copy that lies in $now now stays there, but nothing new goes into it, and only the recovery key opens it then. If you do not want to leave it there, go back, switch the copy off, and delete it first.", Type.bodySmall, Modifier.padding(4.dp), Ui.c.text2)
                return@Column
            }
            fun changed() { good = null; wrong = null }
            val plainText = KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Uri)
            Private()
            Column(Modifier.padding(horizontal = 4.dp)) {
                // A step is done when its fields are filled; one that is done elsewhere, when the password that came of it is here.
                val filled = at.steps.indices.map { i -> (i != at.at.first || at.address.isNotEmpty() || address.isNotBlank()) && (if (i == at.at.second || i != at.at.first) user.isNotBlank() && word.isNotBlank() else true) }
                at.steps.forEachIndexed { i, words -> ThreadStep(words, filled[i], i > 0 && filled[i - 1], i == 0, i == at.steps.lastIndex) {
                    if (i == at.at.first && at.address.isEmpty()) Field(address, { address = it.take(500); changed() }, "Address", hint = "https://", keyboard = plainText)
                    if (i == at.at.second) {
                        Field(user, { user = it.take(200); changed() }, at.user, keyboard = plainText.copy(keyboardType = KeyboardType.Email))
                        Field(word, { word = it.take(500); changed() }, at.word, keyboard = plainText.copy(keyboardType = KeyboardType.Password),
                            visual = if (seen) VisualTransformation.None else PasswordVisualTransformation(),
                            end = { IconBtn(if (seen) R.drawable.ic_visibility_off else R.drawable.ic_visibility, if (seen) "Hide the password" else "Show the password") { seen = !seen } })
                    }
                } }
            }
            Say("The password stays on this phone, under lock and key, and goes to this address only.", Type.bodySmall, Modifier.padding(horizontal = 4.dp), Ui.c.text2)
            if (at.place == typed?.place) Button("Choose another place", Modifier.fillMaxWidth(), Btn.TEXT, enabled = !busy) { choose(null) }
        }
        if (at != null) Column(Modifier.fillMaxWidth().oneColumn().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp).safeBottom(), Arrangement.spacedBy(10.dp)) {
            val way = Way(at.place, at.address.ifEmpty { address.trim().let { if ("://" in it) it else "https://$it" } }, user.trim(), word.trim())
            val g = good?.takeIf { it.first == way }
            wrong?.let { Say(it, Type.body, Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, Ui.c.danger) }
            if (g != null) Card(out = 0.dp) { Item("It works", g.second?.let { r -> r.all?.let { "${size(c, (it - r.used).coerceAtLeast(0))} free there" } } ?: "How much is free is not said there", R.drawable.ic_check_circle) }
            if (g != null) Button(if (at.place == Way.OTHER) "Use this cloud" else "Use ${at.place}", Modifier.fillMaxWidth()) { attics.choose(way); onDone() }
            else Button("Test it", Modifier.fillMaxWidth(), busy = busy, enabled = user.isNotBlank() && word.isNotBlank() && (at.address.isNotEmpty() || address.isNotBlank())) {
                busy = true; wrong = null; focus.clearFocus() // the keyboard would cover the answer
                scope.launch {
                    try { good = way to attics.trial(way) } catch (x: CancellationException) { throw x } catch (x: Exception) { loose = if (x is IllegalArgumentException || online(c) == false) Loose.HERE else Loose.THERE; wrong = placeTrouble(x, at.place) } finally { busy = false }
                }
            }
        }
    }
}

private fun Known.name() = if (place == Way.OTHER) "your cloud" else title

/** Whether Android has a network at all just now; null when it does not say. */
private fun online(c: android.content.Context): Boolean? = runCatching { c.getSystemService(android.net.ConnectivityManager::class.java).let { m -> m.activeNetwork != null } }.getOrNull()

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
