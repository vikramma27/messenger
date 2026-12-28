package app.relay.ui

import android.content.Context
import android.content.Intent
import android.provider.Settings.ACTION_SECURITY_SETTINGS
import androidx.core.view.WindowCompat
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.MainActivity
import app.relay.R
import app.relay.core.Preview
import app.relay.core.Settings
import app.relay.core.Vault
import app.relay.graph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The colour of the cloth that locks the app. */
internal const val LOCK_DYE = 5

/** The finger that stands in for the person's own code. */
private fun appFinger(c: Context) = Finger(c, "app.finger", "Use the code")

/** A page over everything that is open, in a window of its own: what lies below keeps its state and cannot be read or touched. */
@Composable
internal fun Over(onClose: () -> Unit, content: @Composable () -> Unit) = Waits { waits ->
    Dialog(onClose, DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val signs = remember { Signs() }; val top = signs.pages.lastOrNull()?.dark ?: true; val low = signs.pages.lastOrNull { it.bottom }?.dark ?: true // white, for the cloth of the keypad, unless the page wants others
        SideEffect { window?.let { WindowCompat.getInsetsController(it, it.decorView).run { isAppearanceLightStatusBars = !top; isAppearanceLightNavigationBars = !low } } }
        Box(Modifier.fillMaxSize().background(Ui.c.bg)) { CompositionLocalProvider(LocalSigns provides signs) { waits(content) }; ButtonGround(signs) } } }

/** Asks for the app's own code, or for the finger that stands in for it. */
@Composable
private fun CodePad(host: MainActivity, title: String, line: String, onBack: (() -> Unit)?, foot: String? = null, onOk: () -> Unit) {
    val scope = rememberCoroutineScope()
    val finger = remember { appFinger(host) }
    var busy by remember { mutableStateOf(false) }
    var has by remember { mutableStateOf(finger.on && finger.possible) }
    var changed by remember { mutableStateOf(false) }
    fun scan() { if (!finger.open(host, title) { _, _ -> onOk() }) { has = false; changed = true } }
    LaunchedEffect(Unit) { if (has) scan() }
    PinPad(title, if (changed) "The phone's fingerprints changed. Use your code, then turn the fingerprint on again." else line, busy, onBack, 4, if (has) ({ scan() }) else null, foot, "code", null, dye = LOCK_DYE) { code, wrong ->
        busy = true
        scope.launch { try { when (val r = host.graph.code.check(code)) { Vault.Answer.Open -> onOk(); is Vault.Answer.Wrong -> wrong(if (r.waitMillis > 0) "wait ${r.waitMillis}" else "Wrong code") } } catch (x: CancellationException) { throw x } catch (x: Exception) { wrong(explain(x)) } finally { busy = false } }
    }
}

/** What [MainActivity.confirm] shows when the person has an own code. */
@Composable
fun AskCode(host: MainActivity) {
    val x = host.asking.collectAsStateWithLifecycle().value ?: return
    Over({ host.asking.value = null }) { CodePad(host, x.title, "Your code for this app", { host.asking.value = null }) { host.asking.value = null; x.onOk() } }
}

@Composable
fun LockScreen(host: MainActivity) {
    val own by host.graph.code.on.collectAsStateWithLifecycle()
    if (own) return CodePad(host, "Locked", "Your code for this app", null, "Forgot the code? Nobody can reset it. Remove the app's data in Android's settings and start again with your backup.") { host.graph.lock.open() }
    val (_, seen) = rememberAccess()
    val possible = remember(seen) { host.hasPhoneLock() }
    val dye = Ui.c.dyes[LOCK_DYE]
    LightBars()
    OnCloth(dye) { Box(Modifier.fillMaxSize().laced(dye) { 0f }.safeDrawingPadding().padding(24.dp), Alignment.Center) { Column(Modifier.patch().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Glyph(R.drawable.mark, Modifier.padding(bottom = 24.dp), 56.dp, Ui.c.ink)
        Say("Locked", Type.headline)
        Say(if (possible) "Your messages stay hidden until you unlock." else "This phone has no screen lock any more, and the app opens with it. Set one in Android's settings, then come back.", Type.body, Modifier.padding(top = 8.dp, bottom = 28.dp), Ui.c.text2, align = TextAlign.Center)
        if (possible) Button("Unlock", Modifier.widthIn(max = 280.dp), icon = R.drawable.ic_fingerprint) { host.askUnlock() }
        else Button("Open Android's settings", Modifier.widthIn(max = 320.dp)) { runCatching { host.startActivity(Intent(ACTION_SECURITY_SETTINGS)) } }
    } } }
}

/** The rows about the lock on the privacy page. */
@Composable
fun LockRows(s: Settings, set: ((Settings) -> Settings) -> Unit) {
    val a = LocalActs.current
    val host = LocalHost.current
    val c = LocalContext.current
    val own by a.graph.code.on.collectAsStateWithLifecycle()
    val finger = remember { appFinger(c) }
    var how by remember { mutableStateOf(false) }
    var new by remember { mutableStateOf(false) }
    var quick by remember(own) { mutableStateOf(own && finger.on) }
    fun lock(on: Boolean) = set { it.copy(lock = on) }
    fun drop() { finger.off(); quick = false; a.run { graph.code.off() } }

    Toggle("Lock the app", if (!s.lock) "Asks for the phone's lock or a code of your own." else if (own) "Opens with your own code${if (quick) " or your fingerprint" else ""}." else "Opens with your fingerprint, face or the phone's lock.", s.lock, icon = R.drawable.ic_fingerprint) { on ->
        // Without a lock of the phone, one's own code is all that guards the hidden chats: it stays for them.
        if (on) how = true else host?.confirm("Stop locking the app") { a.run {
            val alone = own && !host.hasPhoneLock(); val chats = alone && engine.tx { hiddenChats() } > 0
            lock(false)
            if (chats) say("Your code stays: it guards your hidden chats.") else if (alone && s.aiLock) say("Your code stays: it opens the assistant.") else drop()
        } }
    }
    if (s.lock) {
        Line(); Item("Opens with", if (own) "A code of your own" else "The phone's lock", R.drawable.ic_key) { host?.confirm("Change the lock") { how = true } }
        if (own) { Line(); Item("Change the code", null, R.drawable.ic_edit) { host?.confirm("Change the code") { new = true } } }
        if (own && finger.possible) { Line(); Toggle("Fingerprint instead of the code", "Or your face, where the phone counts it as secure. Stops working when a new finger is added to the phone.", quick, icon = R.drawable.ic_fingerprint) { on ->
            if (!on) { finger.off(); quick = false } else host?.confirm("Fingerprint instead of the code") { finger.enable(host, 0, byteArrayOf(1), "Your fingerprint") { quick = true } }
        } }
    }
    if (s.ai || s.aiLock) { Line(); AssistantLockRow(s, set) }
    val nav = LocalNav.current
    if (s.lock) { Line(); Item("Notifications show", when (s.preview) { Preview.ALL -> "Who and what"; Preview.NAME -> "Who, not what"; else -> "Only “New message”" }, R.drawable.ic_notifications) { nav.go(Page.Settings("notifications")) } }
    if (how) Sheet({ how = false }) {
        Say("What opens the app?", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        val (_, seen) = rememberAccess()
        val phone = remember(seen) { host?.hasPhoneLock() == true } // looked at again when the person comes back from Android's settings
        Choice("The phone's lock", if (phone) "Fingerprint, face, or this phone's PIN, pattern or password." else "This phone has no screen lock yet. Tap to set one in Android's settings.", s.lock && !own) {
            if (!phone) runCatching { c.startActivity(Intent(ACTION_SECURITY_SETTINGS)) }
            else { how = false; if (!s.lock || own) host?.phoneLock("Lock the app") { drop(); lock(true) } }
        }
        Choice("A code of your own", "Only for this app. Somebody who knows the phone's PIN does not get in.", s.lock && own) { how = false; if (!own) new = true else if (!s.lock) host?.confirm("Lock the app") { lock(true) } } // set earlier for hidden chats: who has forgotten it must not lock themselves out
    }
    if (new) Over({ new = false }) {
        NewCode({ new = false }) { code ->
            a.graph.code.set(code)
            finger.off(); quick = false // a finger was tied to the old choice
            lock(true); new = false
            a.say("Your code is set.")
        }
    }
}

@Composable
internal fun NewCode(onBack: () -> Unit, onCode: suspend (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var first by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    PinPad(if (first == null) "Choose a code" else "The same code again", "4 to 16 digits. 6 or more are safest.", busy, { if (first != null) first = null else onBack() }, 4,
        foot = "Nobody can reset it. If you forget it, the app's data must be removed and comes back only from your backup.", word = "code", note = null, dye = LOCK_DYE) { code, wrong ->
        when (first) { null -> first = code; code -> { busy = true; scope.launch { try { onCode(code) } catch (x: CancellationException) { throw x } catch (x: Exception) { wrong(explain(x)) } finally { busy = false } } }; else -> { first = null; wrong("The two codes differ. Start again.") } }
    }
}
