package app.relay.work

import android.media.AudioManager
import android.os.Build
import app.relay.Graph
import app.relay.calls.Stage
import app.relay.core.Engine
import app.relay.core.Online
import app.relay.core.Settings
import app.relay.core.showsAny
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Whether the person of this phone is in a call: an ordinary one, one of another app, or one of this app. Android says only that a call has the
 * sound, which needs no permission; which app it is and with whom is not known here, and so it is never said. Nothing is looked at before the
 * person has turned it on, nor while no line is open: there would be nobody to tell.
 */
class OtherCalls(private val graph: Graph) {
    private val audio by lazy { graph.app.getSystemService(AudioManager::class.java) }
    private val changed = Channel<Unit>(Channel.CONFLATED)
    private var listener: Any? = null

    /** A voice message held to the ear uses the sound as a call does, and is none. */
    private fun outside() = when (audio.mode) {
        AudioManager.MODE_IN_CALL -> true // never this app
        AudioManager.MODE_IN_COMMUNICATION -> graph.voice.now.value?.ear != true && graph.calls.now.value?.stage.let { it == null || it == Stage.ASKING }
        else -> false
    }
    private fun own() = graph.calls.now.value?.stage.let { it == Stage.ON || it == Stage.LOST }

    fun start(e: Engine) {
        graph.scope.launch { graph.calls.busy.collect { changed.trySend(Unit) } }
        graph.scope.launch {
            combine(e.settings.map(::wanted).distinctUntilChanged(), e.online.map { it == Online.ON }.distinctUntilChanged()) { on, line -> on to line }.collectLatest { (on, line) ->
                if (!on) e.calling.value = false
                if (!on || !line) return@collectLatest
                try { listen(true); watch(e) } finally { listen(false) }
            }
        }
    }

    private suspend fun watch(e: Engine) {
        while (true) {
            // A sound that begins as a call and is gone a moment later was none.
            val now = own() || outside() && run { delay(STEADY); outside() }
            e.calling.value = now
            // Android tells of every change from version 12 on, and what this app does it knows by itself; the look now and then is for older ones, and for what was missed.
            withTimeoutOrNull(if (listener != null && !now) SELDOM else OFTEN) { changed.receive() }
        }
    }

    private fun listen(on: Boolean) {
        if (Build.VERSION.SDK_INT < 31) return
        if (on && listener == null) runCatching { val l = AudioManager.OnModeChangedListener { changed.trySend(Unit) }; audio.addOnModeChangedListener(graph.app.mainExecutor, l); listener = l }
        else if (!on) { (listener as? AudioManager.OnModeChangedListener)?.let { runCatching { audio.removeOnModeChangedListener(it) } }; listener = null }
    }

    companion object {
        fun wanted(s: Settings) = s.showsAny && s.inCall
        private const val STEADY = 1_500L
        private const val OFTEN = 8_000L
        private const val SELDOM = 120_000L
    }
}
