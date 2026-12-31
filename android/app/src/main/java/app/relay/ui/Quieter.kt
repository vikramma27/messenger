package app.relay.ui

import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R

/** The phone's own filter on the sound of one recording. */
interface NoiseFilter {
    /** False when the phone refuses. */
    fun set(on: Boolean): Boolean
    fun release()
}

/**
 * Less noise in a voice message: Android's own suppressor on the sound of the recorder, before it is written down, so that there never is another version.
 * Its level goes along, because a voice without its room is quieter. The part against an echo stays out: nothing plays while somebody records.
 * The recorder tells the number of its sound only since Android 10, and only a moment after it began; until then this asks again.
 */
class Quieter(private val makes: (Int) -> NoiseFilter? = ::phoneSieve) {
    private var wanted = false
    private var sieve: NoiseFilter? = null
    private var asked = 0
    /** The phone has a filter by its own word, and yet it does not run. */
    var refused = false
        private set

    fun want(on: Boolean) {
        wanted = on
        val s = sieve ?: return
        if (!s.set(on) && on) refuse()
    }

    /** Called some twenty times a second while it records. [session]: the number of the recorder's sound, null while there is none. */
    fun look(session: () -> Int?) {
        if (!wanted || refused || sieve != null) return
        val n = session()?.takeIf { it > 0 } ?: run { if (++asked >= PATIENCE) refuse(); return }
        val s = runCatching { makes(n) }.getOrNull() ?: return refuse()
        sieve = s
        if (!s.set(true)) refuse()
    }

    private fun refuse() { refused = true; release() }
    fun release() { sieve?.let { runCatching { it.release() } }; sieve = null }

    companion object {
        /** Asks for two seconds. */
        const val PATIENCE = 40
        val there: Boolean get() = Build.VERSION.SDK_INT >= 29 && runCatching { NoiseSuppressor.isAvailable() }.getOrDefault(false)
    }
}

private fun phoneSieve(session: Int): NoiseFilter? {
    val noise = NoiseSuppressor.create(session) ?: return null
    val level = if (runCatching { AutomaticGainControl.isAvailable() }.getOrDefault(false)) runCatching { AutomaticGainControl.create(session) }.getOrNull() else null
    return object : NoiseFilter {
        override fun set(on: Boolean): Boolean {
            runCatching { level?.setEnabled(on) } // helps, and is not what was asked for
            return runCatching { noise.setEnabled(on); noise.enabled == on }.getOrDefault(false)
        }
        override fun release() { runCatching { noise.release() }; runCatching { level?.release() } }
    }
}

/** The switch above the line of a recording. Not there on a phone without a filter. */
@Composable
internal fun LessNoise(onChange: (Boolean) -> Unit) {
    val a = LocalActs.current; val c = LocalContext.current
    if (!remember { Rig.quiet(c) }) return
    val s by a.engine.settings.collectAsStateWithLifecycle()
    val on = s.lessNoise
    Row(Modifier.padding(start = 12.dp, top = 4.dp)) {
        Chip("Less noise", on, if (on) R.drawable.ic_check else R.drawable.ic_blur_on, modifier = Modifier.semantics { role = Role.Switch; toggleableState = ToggleableState(on) }) { onChange(!on); a.run { engine.save { it.copy(lessNoise = !on) } } }
    }
}
