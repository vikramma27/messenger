package app.relay.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import app.relay.core.Engine
import app.relay.core.Step
import app.relay.graph
import app.relay.core.Woken
import app.relay.work.Morning
import app.relay.work.MorningVoice
import app.relay.work.Timers
import kotlinx.coroutines.launch

/** The page stands before the locked screen and lights it. Android 8.0 knows only the older words for this; without them it rings behind a dark screen. */
@Suppress("DEPRECATION")
internal fun ComponentActivity.overTheLock() {
    if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
    else window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
}

/** The page of a wake-up. It stands before the locked screen and shows nothing but the wake-up there; nothing of the chats can be reached from it without unlocking. */
class MorningActivity : ComponentActivity() {
    private var engine by mutableStateOf<Engine?>(null)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        overTheLock()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (!Morning.unlocked(this)) return finishAndRemoveTask()
        setContent {
            val e = engine ?: return@setContent
            val s by e.settings.collectAsState()
            val id by Morning.now.collectAsState()
            AppTheme(s.theme, s.textScale, s.reduceMotion) {
                CompositionLocalProvider(LocalHaptics provides s.haptics) {
                    id?.let { MorningPage(e, it, ::close) { chat, call -> leave(chat, call) } }
                }
            }
        }
        lifecycleScope.launch {
            val e = graph.ready()
            // The app was ended in the middle of a morning: what is still going on is found again.
            if (Morning.now.value == null) Morning.now.value = e.tx { liveWakes() }.firstOrNull { it.here && it.step != Step.IDLE }?.id
            if (Morning.now.value == null) return@launch finishAndRemoveTask()
            engine = e
            act(intent)
            Morning.now.collect { if (it == null) finishAndRemoveTask() }
        }
    }

    override fun onStart() { super.onStart(); Morning.seen = true }
    override fun onStop() { Morning.seen = false; super.onStop() }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); act(i) }

    private fun act(i: Intent?) {
        val come = i?.action == Morning.COME; val look = i?.action == Morning.LOOK; i?.action = null
        if (look) lifecycleScope.launch { val e = graph.ready(); Morning.now.value?.let { e.wakes.noticed(it, Woken.SEEN, Morning.clock()); e.kick() } }
        if (come) lifecycleScope.launch { val e = graph.ready(); Morning.now.value?.let { MorningVoice.accept(e, it); Timers.plan(applicationContext, e) } }
    }

    private fun close() { graph.notifier.cancel(Morning.TAG); Morning.now.value = null }

    /** Out into the app: Android asks for the lock of the phone first, and a hidden chat for its own. */
    private fun leave(chat: String, @Suppress("UNUSED_PARAMETER") call: Boolean) { startActivity(graph.notifier.intent("chat/$chat").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); close() }
}
