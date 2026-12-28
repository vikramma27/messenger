package app.relay.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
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
import androidx.compose.ui.focus.FocusRequester
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.relay.work.Comings
import app.relay.work.Knock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Where the person is on the way in: asked whether they have an account, signing in, opening one, or waiting for Blomp's letter. */
private enum class Step { ASK, HAVE, NEW, WAIT }

/**
 * The way in at Blomp, with nothing to copy from anywhere. Whoever has an account types its address and password. Whoever has none gives an address; the app makes
 * the password, opens Blomp's own page, waits, and asks by itself whether the account is open. Then it goes on by itself ([onDone]; the choice stands in [Attics.next]).
 * [typed]: how it was until now. [onOther]: another place, when there is a list of them behind this page. [back]: on a new phone, where a copy shall come back.
 */
@Composable
internal fun BlompPage(attics: Attics, typed: Way?, onClose: () -> Unit, onOther: (() -> Unit)?, back: Boolean = false, onDone: () -> Unit) {
    var step by rememberSaveable { mutableStateOf(if (typed != null) Step.HAVE else if (attics.coming.now != null) Step.WAIT else Step.ASK) }
    var mail by rememberSaveable { mutableStateOf(typed?.user.orEmpty()) }
    /** This phone has no browser: said on the page that waits. */
    var lost by remember { mutableStateOf(false) }
    var full by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope(); val c = LocalContext.current
    when (step) {
        Step.ASK -> BlompAsk(back, onClose, { step = Step.NEW }) { step = Step.HAVE }
        Step.HAVE -> BlompSignIn(attics, mail, { mail = it }, { if (typed != null) onClose() else step = Step.ASK }, onOther, back, onDone)
        Step.NEW -> BlompNew(mail, { mail = it }, full, { step = Step.ASK }) { word ->
            // Only when they are kept does the person go away: Android may end the app while Blomp's page is open.
            full = false; scope.launch { try { attics.begin(mail.trim(), word); copy(c, word, true, BLOMP_CLIP); lost = !webOver(c, Blomp.NEW); step = Step.WAIT } catch (_: java.io.IOException) { full = true } }
        }
        Step.WAIT -> BlompWait(attics, if (lost) NO_PAGE else null, onClose, { scope.launch { attics.coming.now?.let { mail = it.mail }; attics.forgetComing(); step = Step.HAVE } }, { step = Step.ASK }, onDone)
    }
}

/** The page of one step: what it says scrolls, and what one presses stands fast at the foot. */
@Composable
private fun BlompFrame(onClose: () -> Unit, scroll: androidx.compose.foundation.ScrollState, foot: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar("Blomp", onClose)
        Column(Modifier.weight(1f).fillMaxWidth().fades(scroll).verticalScroll(scroll).oneColumn().padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp), content = content)
        Column(Modifier.fillMaxWidth().oneColumn().padding(horizontal = 16.dp, vertical = 8.dp).safeBottom(), Arrangement.spacedBy(10.dp), content = foot)
    }
}

@Composable
private fun Cloths(said: String, moving: Boolean = false, loose: Boolean = false) { val low = lowScreen(); TwinCloth(0f, moving = moving, on = false, loose = if (loose) Loose.THERE else null, said = said, side = if (low) 48.dp else 72.dp, high = if (low) 88.dp else 132.dp) }

@Composable
private fun BlompAsk(back: Boolean, onClose: () -> Unit, onNew: () -> Unit, onHave: () -> Unit) = BlompFrame(onClose, rememberScrollState(), {
    // On a new phone the copy lies in an account the person has already.
    @Composable fun new(kind: Btn) = Button("I am new to Blomp", Modifier.fillMaxWidth(), kind, onClick = onNew)
    @Composable fun have(kind: Btn) = Button("I have an account", Modifier.fillMaxWidth(), kind, onClick = onHave)
    if (back) { have(Btn.PRIMARY); new(Btn.TONAL) } else { new(Btn.PRIMARY); have(Btn.TONAL) }
}) {
    Cloths("This phone, and an empty place at Blomp")
    Say(if (back) "Is your copy at Blomp?" else "40 GB free, for you alone", Type.title)
    Say(if (back) "Then you have an account there: sign in with the same address. A new account has no copy in it yet." else "Blomp keeps your copy in an account of your own. If you have none yet, the app takes you through it: you only need an e-mail address.", Type.body, color = Ui.c.text2)
}

@Composable
private fun PasswordField(word: String, onWord: (String) -> Unit, new: Boolean, note: String? = null, bad: Boolean = false, onGo: () -> Unit) {
    var seen by remember { mutableStateOf(false) }
    Field(word, { onWord(it.take(500)) }, "Password", note = note, bad = bad, keyboard = KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Password, ImeAction.Go), actions = KeyboardActions(onGo = { onGo() }), secret = !seen, fill = if (new) ContentType.NewPassword else ContentType.Password,
        end = { IconBtn(if (seen) R.drawable.ic_visibility_off else R.drawable.ic_visibility, if (seen) "Hide the password" else "Show the password") { seen = !seen } })
}

@Composable
private fun MailField(mail: String, onMail: (String) -> Unit, first: FocusRequester? = null) =
    Field(mail, { onMail(it.take(200)) }, "E-mail address", keyboard = KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Email, ImeAction.Next), fill = ContentType.EmailAddress + ContentType.Username, focus = first)

private fun isMail(s: String) = s.trim().let { '@' in it.drop(1).dropLast(1) && it.none(Char::isWhitespace) }

@Composable
private fun BlompSignIn(attics: Attics, mail: String, onMail: (String) -> Unit, onClose: () -> Unit, onOther: (() -> Unit)?, back: Boolean, onDone: () -> Unit) {
    val c = LocalContext.current; val scope = rememberCoroutineScope(); val focus = LocalFocusManager.current; val fills = LocalAutofillManager.current
    // Only here, and only while the page is open: Android would write anything else down for the time the app is closed.
    var word by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var wrong by remember { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState(); val still = Ui.still
    val ready = isMail(mail) && word.isNotEmpty()
    fun go() {
        if (busy || !ready) return
        busy = true; wrong = null; focus.clearFocus() // the keyboard would cover the answer
        val way = Way(Way.BLOMP, Blomp.ENTER, mail.trim(), word)
        scope.launch {
            try { attics.trial(way); fills?.commit(); attics.choose(way); onDone() }
            catch (x: CancellationException) { throw x } catch (x: Exception) { wrong = blompTrouble(x) } finally { busy = false }
        }
    }
    LaunchedEffect(busy, wrong) { if (busy || wrong != null) { withFrameNanos { }; if (still) scroll.scrollTo(0) else scroll.animateScrollTo(0) } }
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    Private()
    BlompFrame({ if (!busy) onClose() }, scroll, {
        wrong?.let { Say(it, Type.body, Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, Ui.c.danger) }
        Button("Connect", Modifier.fillMaxWidth(), busy = busy, enabled = ready) { go() }
    }) {
        if (!typing) Cloths(when { busy -> "This phone asks at Blomp"; wrong != null -> "This phone and Blomp are not connected"; else -> "This phone, and an empty place at Blomp" }, busy, wrong != null)
        Say(if (back) "The same address as on your old phone, and its password. If the old phone is still there, it shows the password under Backup." else "Sign in with your account at Blomp.", Type.body, color = Ui.c.text2)
        MailField(mail, { onMail(it); wrong = null })
        PasswordField(word, { word = it; wrong = null }, new = false) { go() }
        Say("The password stays on this phone, under lock and key, and goes to Blomp only.", Type.bodySmall, color = Ui.c.text2)
        Button("Forgot password", Modifier.fillMaxWidth(), Btn.TEXT, enabled = !busy) { if (!web(c, Blomp.FORGOT)) wrong = NO_BROWSER }
        if (onOther != null) Button("Choose another place", Modifier.fillMaxWidth(), Btn.TEXT, enabled = !busy, onClick = onOther)
    }
}

/** The address, a password the app has made, and what will have to be done on Blomp's page. The form there is the person's own: the app neither fills it in nor sends it. */
@Composable
private fun BlompNew(mail: String, onMail: (String) -> Unit, full: Boolean, onClose: () -> Unit, onGo: (String) -> Unit) {
    val fills = LocalAutofillManager.current
    var word by remember { mutableStateOf(Comings.make()) }
    var own by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { withFrameNanos { }; if (mail.isEmpty()) runCatching { first.requestFocus() } } // one touch less: the keyboard comes, and with it the address the phone knows
    val good = Comings.fits(word)
    fun go() { if (!isMail(mail) || !good) return; fills?.commit(); onGo(word) }
    Private()
    BlompFrame(onClose, rememberScrollState(), {
        if (full) Say("This phone is full. Free some space, then try again.", Type.body, Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, Ui.c.danger)
        Button("Create my account", Modifier.fillMaxWidth(), enabled = isMail(mail) && good) { go() }
    }) {
        Column {
            ThreadStep("On Blomp's page, type your name and your address, and paste the password into both fields. It is copied for you.", false, false, true, false)
            ThreadStep("Make up any name for their forum, tick the terms and the robot check, and send it.", false, false, false, false)
            ThreadStep("Open the link in the letter from Blomp, and come back here.", false, false, false, true)
        }
        MailField(mail, onMail, first)
        PasswordField(word, { word = it; own = true }, new = true, note = if (own) "12 signs or more, with a letter, a digit, and one like @, $ or !" else "Made by the app, only for this. You need not remember it: this phone keeps it under lock and key, and shows it to you under Backup.", bad = own && word.isNotEmpty() && !good) { go() }
        if (!own) Button("Use my own instead", Modifier.fillMaxWidth(), Btn.TEXT) { own = true; word = "" }
        else Button("Make one for me", Modifier.fillMaxWidth(), Btn.TEXT) { own = false; word = Comings.make() }
    }
}

/** Calm while the letter is on its way: each time the person comes back, and now and then while they look, the app asks at Blomp whether the account is open. */
@Composable
private fun BlompWait(attics: Attics, first: String?, onClose: () -> Unit, onHave: () -> Unit, onOver: () -> Unit, onDone: () -> Unit) {
    val c = LocalContext.current; val scope = rememberCoroutineScope()
    var kept by remember { mutableStateOf(attics.coming.now) }
    val it0 = kept ?: return LaunchedEffect(Unit) { onOver() }
    /** The address while it is corrected: with a wrong one no letter ever comes. */
    var fixed by remember { mutableStateOf<String?>(null) }
    var asks by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<Knock?>(if (it0.locked) Knock.LOCKED else null) }
    /** The app asks no more by itself while the page is open. */
    var rests by remember { mutableStateOf(it0.locked) }
    var note by remember { mutableStateOf(first) }
    var seen by remember { mutableStateOf(false) }
    var sure by remember { mutableStateOf(false) }
    /** With another address the asking begins anew. */
    var round by remember { mutableStateOf(0) }
    suspend fun knock() {
        if (asks) return
        asks = true
        try {
            val k = attics.knock(); said = k
            if (k == Knock.OPEN) { val now = attics.coming.now ?: return; unclip(c); attics.choose(now.way); onDone() }
        } finally { asks = false }
    }
    val life = LocalLifecycleOwner.current
    LaunchedEffect(life, round) { life.repeatOnLifecycle(Lifecycle.State.RESUMED) {
        var back = true; var asked = 0
        while (true) {
            val now = attics.coming.now
            if (now == null) { onOver(); break }
            if (now.locked || !back && maxOf(asked, now.tried) >= Comings.MOST) { rests = true; break }
            val wait = (if (back) Comings.GAP else Comings.pause(now.tried)) * attics.tick - (attics.coming.clock() - now.last).coerceAtLeast(0)
            if (wait > 0) withContext(Dispatchers.Default) { delay(wait) }
            back = false; rests = false; asked++
            knock()
            if (said == Knock.OPEN) break
        }
    } }
    Private()
    BlompFrame(onClose, rememberScrollState(), {
        note?.let { Say(it, Type.body, Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, Ui.c.text2) }
        Button("Open my mail", Modifier.fillMaxWidth()) { note = if (mailApp(c)) null else "No mail app was found here. The letter from Blomp is where you read your mail." }
        Button("Open Blomp's page again", Modifier.fillMaxWidth(), Btn.TONAL) { copy(c, it0.word, true, BLOMP_CLIP); note = if (webOver(c, Blomp.NEW)) null else NO_PAGE }
    }) {
        Cloths("This phone, and an empty place at Blomp", asks)
        Say("Waiting for your click in the letter from Blomp", Type.title, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        Say(when {
            said == Knock.LOCKED -> "Blomp takes no more tries for a while. Open the link in the letter, wait half an hour, then try again."
            said == Knock.LOST -> "Blomp could not be reached just now. The app tries again by itself."
            rests -> "Once you have opened the link, try again here."
            else -> "Open the link in it. This page notices by itself and goes on."
        }, Type.body, color = Ui.c.text2)
        if (rests) Button("Try again", Modifier.fillMaxWidth(), Btn.TONAL, busy = asks) { scope.launch { knock() } }
        Card(out = 0.dp) {
            Item("Your address", "${it0.mail}\nTap to correct it.", R.drawable.ic_person) { fixed = it0.mail }; Line()
            Item("Your password", if (seen) it0.word else "Tap to see it", R.drawable.ic_key) { seen = !seen }
        }
        Button("Send the letter again", Modifier.fillMaxWidth(), Btn.TEXT) { note = if (webOver(c, Blomp.LETTER)) null else NO_PAGE }
        Button("I have an account", Modifier.fillMaxWidth(), Btn.TEXT) { sure = true }
    }
    fixed?.let { f -> Ask("Correct your address", "The password stays the same. If you typed the wrong address on Blomp's page as well, send it once more there with the right one.", "Correct it", danger = false, onNo = { fixed = null }, extra = { MailField(f, { fixed = it }) }) {
        if (isMail(f)) { fixed = null; scope.launch { try { attics.begin(f.trim(), it0.word); kept = attics.coming.now; said = null; rests = false; round++ } catch (_: java.io.IOException) { note = "This phone is full. Free some space, then try again." } } }
    } }
    if (sure) Ask("Sign in with another account?", "The app then forgets the password it keeps for ${it0.mail}.", "Forget it", danger = false, onNo = { sure = false }) { sure = false; unclip(c); onHave() }
}

private const val BLOMP_CLIP = "password for Blomp"
private const val NO_PAGE = "There is no browser on this phone. You can open dashboard.blomp.com on any other one: the address and the password are here."

/** Takes the password off the clipboard, if it is what lies there. Android tells what a clip is called without anybody reading it. */
private fun unclip(c: Context) = runCatching {
    val m = c.getSystemService(ClipboardManager::class.java)
    if (m.primaryClipDescription?.label == BLOMP_CLIP) { if (Build.VERSION.SDK_INT >= 28) m.clearPrimaryClip() else m.setPrimaryClip(ClipData.newPlainText("", "")) }
}

/** A page of the browser that lies over the app, where the browser can do that: the app stands right behind it. Otherwise the browser itself. */
private fun webOver(c: Context, url: String) = runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).putExtras(Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) })) }.isSuccess

private fun mailApp(c: Context) = runCatching { c.startActivity(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_EMAIL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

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
