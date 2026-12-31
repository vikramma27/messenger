package app.relay.ui

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import app.relay.Graph
import app.relay.R
import app.relay.core.Settings
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Whether what was talked about with the assistant may be seen now. It lives as long as the app: turning the phone changes nothing. It shuts when the app
 * is left, and when the page was away for more than a short moment. Answers that are being written belong to the app and go on behind it.
 */
class AssistantLock {
    val open = MutableStateFlow(false)
    private var awayAt = 0L
    private fun now() = SystemClock.elapsedRealtime()

    fun unlock() { awayAt = 0; open.value = true }
    /** The app is left. */
    fun shut() { awayAt = 0; open.value = false }
    /** The page is gone from the screen. */
    internal fun away() { if (open.value) awayAt = now() }
    /** The page is about to be shown: asked before its first picture. The lock of the app is another one and opens nothing here. */
    internal fun here() {
        if (awayAt > 0 && now() - awayAt > SHORT) open.value = false
        awayAt = 0
    }

    internal companion object { const val SHORT = 30_000L }
}

private const val OPEN = "Open the assistant"

/** The assistant's place. While it is locked nothing of the talk is there at all: not under a cover, not while the page slides in, not for a screen reader. */
@Composable
fun AssistantTab() {
    val a = LocalActs.current; val host = LocalHost.current; val nav = LocalNav.current
    val lock = a.graph.assistantLock
    val s by a.engine.settings.collectAsStateWithLifecycle()
    val guarded = s.ai && s.aiLock && host != null
    val open by remember(lock, guarded) { if (guarded) lock.here(); lock.open }.collectAsState()
    val kept = rememberSaveableStateHolder() // what was begun in the field waits behind the lock
    if (guarded) {
        Private()
        DisposableEffect(lock) { onDispose { if (!host.isChangingConfigurations) lock.away() } }
        // A call has a page of its own: the app is not left then, but this page is gone from the screen all the same.
        LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (!host.isChangingConfigurations) lock.away() }
        LifecycleEventEffect(Lifecycle.Event.ON_START) { lock.here() }
    }
    val shut = guarded && !open
    val was = remember { booleanArrayOf(shut) }; var parts by remember { mutableStateOf(false) }
    if (was[0] != shut) { parts = was[0]; was[0] = shut }
    Box(Modifier.fillMaxSize()) {
        if (shut) Shut(lock) else kept.SaveableStateProvider("talk") { AssistantRoom() }
        if (parts && !shut) Parting(placeDye(Spot.ASSISTANT)) { parts = false }
    }
    // The question comes by itself, once, when the page is in front: not while it only shows behind a page that is drawn back.
    var asked by rememberSaveable { mutableStateOf(false) }
    val awake = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
    val front = nav.stack.size == 1 || room() == Room.WIDE
    // Put away is put away until the app was left, not for ever. The phone's own lock has a page of its own on older phones: going there is no leaving.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (host?.isChangingConfigurations == false && !host.locking) asked = false }
    LaunchedEffect(shut, awake, front, asked) {
        if (!shut) { asked = false; return@LaunchedEffect }
        if (asked || !awake || !front) return@LaunchedEffect
        delay(250) // a notification that opens a chat goes there first
        if (host?.canLock() == true) { asked = true; host.confirm(OPEN) { lock.unlock() } }
    }
}

/** The page in place of the talk. A phone whose lock was taken away, or whose fingers changed, still opens it: with its PIN, or with a code that is chosen now. */
@Composable
private fun Shut(lock: AssistantLock) {
    val host = LocalHost.current
    var code by remember { mutableStateOf(false) }
    HomeStage(Spot.ASSISTANT) {
        Empty("Locked", "What you talk about with the assistant opens only for you. An answer that was being written goes on behind it.", Modifier.padding(top = HEM_ROOM), "Open", scene = Bare.LOCK) {
            if (host?.canLock() == false) code = true else host?.confirm(OPEN) { lock.unlock() }
        }
    }
    if (code) CodeFirst({ code = false }, "The assistant needs a lock", CODE) { code = false; lock.unlock() }
}

private const val CODE = "This phone has no screen lock. Choose a code of your own for this app: it opens the assistant, and nobody else can."

/** Switches the lock on: at once where the phone or the app has one already, or else after a code was chosen. */
@Composable
private fun LockIt(onClose: () -> Unit, onOn: () -> Unit) {
    val host = LocalHost.current
    val ready = remember { host?.canLock() != false }
    if (ready) LaunchedEffect(Unit) { onOn() } else CodeFirst(onClose, "The assistant needs a lock", CODE) { onOn() }
}

/** With what it opens, in words. */
@Composable
private fun opener(): String {
    val own by LocalActs.current.graph.code.on.collectAsStateWithLifecycle()
    return if (own) "your code for this app" else "your fingerprint, your face or the phone's PIN"
}

/** The switch, in the settings of the assistant and beside the lock of the app. */
@Composable
internal fun AssistantLockRow(s: Settings, set: ((Settings) -> Settings) -> Unit) {
    val a = LocalActs.current; val host = LocalHost.current
    var on by remember { mutableStateOf(false) }
    Toggle("Lock the assistant", if (s.aiLock) "What you talked about opens with ${opener()}. It shuts when you leave the app, or the page for more than half a minute." else "What you talk about there opens only for you.", s.aiLock, icon = R.drawable.ic_fingerprint) { x ->
        if (x) on = true else host?.confirm("Stop locking the assistant") { set { it.copy(aiLock = false) } }
    }
    if (on) LockIt({ on = false }) { on = false; a.graph.assistantLock.shut(); set { it.copy(aiLock = true, aiLockAsked = true) } }
}

internal fun offers(s: Settings) = !s.aiLock && !s.aiLockAsked

/** Offered once, where the assistant is opened for the first time. */
@Composable
internal fun OfferLock() {
    val a = LocalActs.current
    var on by remember { mutableStateOf(false) }
    Card(out = 0.dp) { Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
        Say("Lock the assistant?", Type.titleSmall)
        Say("Then what you talk about here opens only with ${opener()}. You can change it in the assistant's settings.", Type.bodySmall, color = Ui.c.text2)
        FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            Button("Lock it", small = true, kind = Btn.TONAL, icon = R.drawable.ic_fingerprint) { on = true }
            Button("Not now", small = true, kind = Btn.TEXT) { a.run { engine.save { it.copy(aiLockAsked = true) } } }
        }
    } }
    if (on) LockIt({ on = false }) { on = false; a.graph.assistantLock.unlock(); a.run { engine.save { it.copy(aiLock = true, aiLockAsked = true) }; say("The assistant is locked when you leave.") } }
}
