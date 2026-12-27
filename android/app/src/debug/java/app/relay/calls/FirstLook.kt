package app.relay.calls

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.lifecycle.lifecycleScope
import app.relay.Graph
import app.relay.graph
import app.relay.ui.Acts
import app.relay.ui.AppTheme
import app.relay.ui.LocalActs
import app.relay.ui.LocalHaptics
import app.relay.ui.LocalSaid
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Only in the second app for the try-outs: the page of a call as the first thing this process draws, and how long the main thread stood still at a
 * stretch meanwhile. "drawn" 0 to 3: the page with so much of it in its very first picture; without it: as the app draws it. See scripts/device/trial.py.
 */
class FirstLook : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge()
        val g = graph; val much = intent.getIntExtra("drawn", -1)
        lifecycleScope.launch {
            val e = (g.state.first { it is Graph.State.Open } as Graph.State.Open).engine; val s = e.settings.value
            val c = Call("look", "look", false, false, "look", "Contact", null, e.now(), false).also { it.seats += Seat("look", "Contact", null); it.stage = Stage.JOINING }
            val hand = Handler(Looper.getMainLooper()); val from = SystemClock.elapsedRealtime(); var last = from; var stood = 0L
            hand.post(object : Runnable {
                override fun run() {
                    val t = SystemClock.elapsedRealtime(); stood = maxOf(stood, t - last); last = t
                    if (t - from < 14_000) hand.postDelayed(this, 10) else Log.i("trial", "result {\"stood\":$stood}")
                }
            })
            setContent {
                val acts = remember { Acts(g, g.scope) }
                AppTheme(s.theme, s.textScale, s.reduceMotion) {
                    CompositionLocalProvider(LocalActs provides acts, LocalSaid provides acts, LocalHaptics provides false) {
                        if (much < 0) CallScreen(c, false, false, {}, {}) else CallScreen(c, false, false, {}, {}, drawn = much)
                    }
                }
            }
        }
    }
}
