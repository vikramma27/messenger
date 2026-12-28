package app.relay.calls

import android.Manifest
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.relay.Graph
import app.relay.core.Preview
import app.relay.R
import app.relay.graph
import app.relay.ui.Acts
import app.relay.ui.AppTheme
import app.relay.ui.LocalActs
import app.relay.ui.LocalHaptics
import app.relay.ui.LocalLooks
import app.relay.ui.Looks
import app.relay.ui.LocalPictures
import app.relay.ui.LocalSaid
import app.relay.ui.Ui
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The page of a call. It can show over the lock screen, and shows nothing but the call there. */
class CallActivity : ComponentActivity() {
    private var small by mutableStateOf(false)
    private var shown = false // since it was made; before that it is only on its way, perhaps from the table
    private var then: (() -> Unit)? = null
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> val go = then; then = null; if (r[Manifest.permission.RECORD_AUDIO] != false && has(Manifest.permission.RECORD_AUDIO)) go?.invoke() else graph.calls.now.value?.denied = "microphone" }
    /** Android's own question before the screen is shared. */
    private val screen = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data
        val of = shares; shares = null
        if (r.resultCode == RESULT_OK && data != null && of != null) CallService.share(this) { graph.calls.share(data, of) }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        val open = graph.state.value as? Graph.State.Open
        if (open == null || graph.calls.now.value == null) return finishAndRemoveTask()
        val calls = graph.calls
        setContent {
            val s by open.engine.settings.collectAsState()
            val acts = remember { Acts(graph, graph.scope) }
            val c by calls.now.collectAsState()
            val marks by remember { open.engine.dao.looksFlow() }.collectAsState(null)
            val looks = remember(marks) { marks?.let(Looks::of) ?: PhoneOutside.known }
            AppTheme(s.theme, s.textScale, s.reduceMotion) {
                val night = Ui.c.dark
                val pale = !night && c?.stage == Stage.OVER
                LaunchedEffect(night, pale) { // white marks on the dyed top, dark ones on the paper that says the call is over; below, the controls follow the app's own theme
                    enableEdgeToEdge(if (pale) SystemBarStyle.light(0, 0x66000000) else SystemBarStyle.dark(0), if (night) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0x66000000))
                }
                CompositionLocalProvider(LocalActs provides acts, LocalSaid provides acts, LocalPictures provides { open.engine.media.open(it) }, LocalHaptics provides s.haptics, LocalLooks provides looks) {
                    val x = c
                    if (x == null) LaunchedEffect(Unit) { finishAndRemoveTask() }
                    else {
                        LaunchedEffect(x.stage, x.muted, floats(x)) { shape(x) }
                        // The table is in sight and shows everybody itself: over it the small window would show the same person once more.
                        LaunchedEffect(small, x.atTable) { if (small && x.atTable != null) finishAndRemoveTask() }
                        // Whose call it is stays hidden over a locked phone, as in the notification, until it is unlocked.
                        val locked by lock.collectAsState()
                        val w by calls.waiting.collectAsState()
                        LaunchedEffect(x, locked) { x.shut = locked }
                        LaunchedEffect(x, x.stage, locked) { x.veiled = graph.veiled(x, locked) }
                        LaunchedEffect(w, locked) { w?.let { it.veiled = graph.veiled(it, locked) } }
                        // A call started from a game table: once answered, this phone goes straight to its seat there.
                        val t = x.table
                        LaunchedEffect(t, x.stage) {
                            if (t != null && t.seated && !t.mine && x.sat != t.room && x.stage != Stage.ASKING && x.stage != Stage.OVER && runCatching { graph.tables.join(t.room, t.secret) }.isSuccess) toTable(t.room)
                        }
                        CallScreen(x, small, false, ::answer, ::camera, ::shareScreen, ::toTable) { if (!shrink()) moveTaskToBack(true) }
                    }
                }
            }
        }
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { calls.now.collect { if (it == null) finishAndRemoveTask() } } }
        // Somebody went to the table from elsewhere (the line of the call, the notification) while this page lay behind: the call goes on there, and the page is not left among the recent apps.
        lifecycleScope.launch { androidx.compose.runtime.snapshotFlow { calls.now.value?.atTable }.collect { if (it != null && shown && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) finishAndRemoveTask() } }
        act(intent)
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); act(i) }

    /** Whether the phone is locked now, followed while the page is open. */
    private val lock = kotlinx.coroutines.flow.MutableStateFlow(true)
    private val keyguard get() = getSystemService(android.app.KeyguardManager::class.java)
    private val unlocked = object : android.content.BroadcastReceiver() { override fun onReceive(c: android.content.Context, i: Intent) { lock.value = keyguard.isKeyguardLocked } }

    private fun follow() {
        lock.value = keyguard.isKeyguardLocked
        val f = android.content.IntentFilter().apply { addAction(Intent.ACTION_USER_PRESENT); addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF) }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(unlocked, f, RECEIVER_NOT_EXPORTED) else registerReceiver(unlocked, f) // broadcasts of the system
    }

    private fun unfollow() {
        runCatching { unregisterReceiver(unlocked) }
    }

    private fun act(i: Intent?) {
        when (i?.action) {
            // A button of a call that is over, or was another one, answers nothing.
            ANSWER -> graph.calls.now.value?.takeIf { c -> i?.data.let { it == null || it.schemeSpecificPart == c.id } }?.let { answer(it.video) }
            SWAP -> graph.calls.endAndAnswer(i?.data?.schemeSpecificPart)
        }
        i?.action = null; i?.data = null
    }

    private fun has(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun answer(video: Boolean) {
        val need = listOfNotNull(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA.takeIf { video }, Manifest.permission.BLUETOOTH_CONNECT.takeIf { Build.VERSION.SDK_INT >= 31 }).filter { !has(it) }
        val c = graph.calls.now.value ?: return
        // Android's question may stand longer than the call: the answer to it counts for this call only.
        if (need.isEmpty() || need.none { it == Manifest.permission.RECORD_AUDIO || it == Manifest.permission.CAMERA }) graph.calls.answer(video, c.id)
        else { then = { graph.calls.answer(video && has(Manifest.permission.CAMERA), c.id); if (video && !has(Manifest.permission.CAMERA)) c.denied = "camera" }; ask.launch(need.toTypedArray()) }
    }

    private fun camera(on: Boolean) {
        val c = graph.calls.now.value ?: return
        if (!on || has(Manifest.permission.CAMERA)) graph.calls.camera(on, c.id)
        else { then = { if (has(Manifest.permission.CAMERA)) { graph.calls.camera(true, c.id); CallService.refresh(this) } else c.denied = "camera" }; ask.launch(arrayOf(Manifest.permission.CAMERA)) }
        if (on) CallService.refresh(this)
    }

    /** Asks Android first; it shows its own question, and only a yes starts the sharing. */
    private fun shareScreen(on: Boolean) {
        if (!on) return graph.calls.share(null)
        if (!graph.calls.mayShare()) return
        shares = graph.calls.now.value?.id
        runCatching { screen.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent()) }.onFailure { graph.calls.now.value?.note = "Your screen cannot be shared on this phone" }
    }

    /** The call folds into the game table in the main window: this page closes, without the small window, and the call goes on. */
    private fun toTable(room: String) {
        if (Build.VERSION.SDK_INT >= 31) runCatching { setPictureInPictureParams(PictureInPictureParams.Builder().setAutoEnterEnabled(false).build()) }
        folds = true
        graph.openTable(this, room)
        going?.cancel()
        going = lifecycleScope.launch {
            // Never by a time alone: a slow phone had closed this page before the table was drawn, and showed black. Usually the table covers it, see [onStop].
            val end = SystemClock.elapsedRealtime() + 30_000
            while (SystemClock.elapsedRealtime() < end) {
                delay(1_000)
                if (isInMultiWindowMode && graph.tables.standing.value == room) return@launch finishAndRemoveTask() // beside it, on a divided screen: nothing covers this page
            }
            // The table did not come: an ordinary page of a call again.
            folds = false; graph.calls.sitAt(null); graph.calls.now.value?.let(::shape)
        }
    }
    private var going: kotlinx.coroutines.Job? = null
    /** On its way into the table. It stays in sight until the table is drawn over it, so that nothing else is seen between the two, and goes then, see [onStop]. */
    private var folds = false

    // ---- the small window over other apps

    private fun shape(c: Call) {
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        runCatching { setPictureInPictureParams(callWindow(c, floats(c))) }
    }

    private fun shrink(): Boolean = graph.calls.now.value?.let(::floats) == true && packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) && runCatching { enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(9, 16)).build()) }.getOrDefault(false)

    override fun onResume() { super.onResume(); lock.value = keyguard.isKeyguardLocked; CallService.refresh(this); if (graph.state.value is Graph.State.Open) graph.calls.wake() } // now the microphone may be named
    override fun onStart() { super.onStart(); shown = true; follow(); watched(true); if (graph.state.value is Graph.State.Open) graph.calls.sitAt(null) } // the call page is in front, not the table
    override fun onStop() { unfollow(); watched(false); super.onStop(); if (folds) finishAndRemoveTask() }
    /** Closing over the table changes nothing: the table looks at the call then. */
    private fun watched(on: Boolean) { if (graph.state.value is Graph.State.Open && (on || graph.calls.now.value?.atTable == null)) graph.calls.watched = on && !small }
    override fun onUserLeaveHint() { super.onUserLeaveHint(); if (Build.VERSION.SDK_INT < 31 && !folds) shrink() }
    override fun onPictureInPictureModeChanged(on: Boolean, c: Configuration) { super.onPictureInPictureModeChanged(on, c); small = on; watched(!on) }

    companion object { const val ANSWER = "answer"; const val SWAP = "swap"
        /** The call for which Android was asked about the screen; here, because Android may build this page anew behind its question. */
        private var shares: String? = null
    }
}

/**
 * Only a call in which somebody else is seen floats over other apps. A voice call, and a video call while the others have no camera on, have nothing
 * to show there: the window would only lie over the field of a chat and say again what the line at the top of the app and Android's own sign say.
 */
internal fun floats(c: Call) = c.stage != Stage.ASKING && c.stage != Stage.OVER && c.others.any { it.camera && it.picture != null }

/** The small window of a video call over other apps, with "Mute" and "End" in it. [auto]: from Android 12 on it opens by itself when the app is left. */
internal fun android.app.Activity.callWindow(c: Call, auto: Boolean): PictureInPictureParams {
    fun button(icon: Int, name: String, act: String) = RemoteAction(Icon.createWithResource(this, icon), name, name, PendingIntent.getService(this, act.hashCode(), Intent(this, CallService::class.java).setAction(act), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
    val p = PictureInPictureParams.Builder().setAspectRatio(Rational(9, 16)).setActions(listOf(button(if (c.muted) R.drawable.ic_mic_off else R.drawable.ic_mic, if (c.muted) "Unmute" else "Mute", if (c.muted) CallService.UNMUTE else CallService.MUTE), button(R.drawable.ic_call_end, "End", CallService.END)))
    if (Build.VERSION.SDK_INT >= 31) p.setAutoEnterEnabled(auto).setSeamlessResizeEnabled(false)
    return p.build()
}

/** Whether a call's page must hide whose it is: over a locked phone for a hidden chat, or while it rings at "Nothing", as the notification does. */
internal suspend fun Graph.veiled(c: Call, locked: Boolean): Boolean {
    if (!locked) return false
    val e = engine
    return e.tx { chat(c.chat) }?.locked == true || e.settings.value.preview == Preview.NOTHING && c.stage == Stage.ASKING
}
