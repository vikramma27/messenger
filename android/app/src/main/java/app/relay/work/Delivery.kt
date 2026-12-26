package app.relay.work

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.relay.R
import app.relay.Graph
import app.relay.core.Engine
import app.relay.core.Online
import app.relay.core.Refused
import app.relay.core.Straight
import app.relay.graph
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/** Google's wake-up signal (Firebase Cloud Messaging), as far as the app needs it. A build without Google has none. */
interface Pusher {
    /** Google services are on this phone and the app was built with a Firebase project. */
    val ready: Boolean
    /** This phone's address at Google, or null when Google gives none now. */
    suspend fun address(): String?
    /** Google no longer knows the address: ask for a new one. */
    suspend fun renew()
}

object NoPush : Pusher {
    override val ready = false
    override suspend fun address(): String? = null
    override suspend fun renew() = Unit
}

/**
 * How messages and calls reach this phone. With Google services, and once the service has confirmed that it can wake
 * this phone through Google, there is no line of its own in the background and no permanent notification: the line is
 * open while the app is on screen, during calls, live location and uploads, and for a short while after a wake-up.
 * Otherwise (no Google services, the person chose "Without Google", or the service could not take the address) the app's
 * own line stays open with its quiet notification, as before. Never both at once, and the change happens by itself.
 */
class Delivery(private val graph: Graph) {
    private val prefs = graph.app.getSharedPreferences("delivery", Context.MODE_PRIVATE)
    /** The address the service took; kept on this phone only (not in backups or on linked phones). */
    private val confirmed = MutableStateFlow(prefs.getString(ADDRESS, "").orEmpty())
    private val renewed = MutableStateFlow(0)
    private val holds = MutableStateFlow(0)
    private val busy = MutableStateFlow(false)

    /** Google services and a Firebase project: "Without Google" can be chosen in the settings. */
    val possible: Boolean get() = graph.pusher.ready

    /** Google wakes this phone: no own line in the background. */
    val viaGoogle: StateFlow<Boolean> = confirmed.map { it.isNotEmpty() && possible }.stateIn(graph.scope, SharingStarted.Eagerly, confirmed.value.isNotEmpty() && possible)

    /** The line must be open for a while: after a wake-up, the periodic check, a reminder, during uploads and live location. */
    val holding: StateFlow<Boolean> = combine(holds, busy) { h, b -> h > 0 || b }.stateIn(graph.scope, SharingStarted.Eagerly, false)

    /** Keeps the line open for [ms], next to any other reason. */
    fun hold(ms: Long) {
        holds.update { it + 1 }
        graph.scope.launch { try { delay(ms) } finally { holds.update { it - 1 } } }
    }

    /** Google gave this phone a new address. */
    fun newAddress() = renewed.update { it + 1 }

    fun start(e: Engine) {
        // A file that goes from phone to phone begins on the other one's word, also while nobody looks at this one.
        val straight = e.straight.now.map { all -> all.values.any { it.step in Straight.BUSY } }.distinctUntilChanged()
        val sending = combine(e.media.progress, straight) { p, s -> p.isNotEmpty() || s }.distinctUntilChanged()
        graph.scope.launch { combine(sending, PlaceService.shares.map { it.isNotEmpty() }) { a, b -> a || b }.collect { busy.value = it } }
        // Files that leave while the app is in front go on when it is left: Android shows that they are on their way.
        graph.scope.launch {
            combine(sending, combine(graph.visible, straight) { v, s -> v || s }, viaGoogle) { s, v, g -> Triple(s, v, g) }.distinctUntilChanged().collect { (s, v, g) ->
                if (!s) SendService.stop(graph.app) else if (v && g) SendService.start(graph.app)
            }
        }
        graph.scope.launch {
            combine(e.online, e.wakeKnown, e.settings.map { it.withoutGoogle }.distinctUntilChanged(), e.me.map { it != null }.distinctUntilChanged(), renewed) { on, known, no, joined, new ->
                Triple(on == Online.ON, known, no || !joined) to new // a new address is a reason of its own to tell the service
            }.distinctUntilChanged().collect { (now, _) ->
                val (on, known, no) = now
                if (no || !possible) forget() // the own line opens at once
                if (on) settle(e, known, no)
            }
        }
    }

    private var asked = false
    private suspend fun settle(e: Engine, known: Boolean?, no: Boolean) {
        if (!no && possible) {
            // No answer from Google just now: what the service took before still holds, and no permanent notification comes back for that.
            val a = graph.pusher.address() ?: return if (known == false) forget() else Unit
            if (a == confirmed.value && known != false) return // taken already (or the service has not said yet)
            try {
                e.wakeAt(a)
                confirm(a)
            } catch (x: Refused) {
                forget() // the service cannot wake this phone: its own line stays
                if (x.code == "address" && !asked) { asked = true; graph.pusher.renew(); newAddress() } // once: Google gives another one
            } catch (_: IOException) { } // tried again with the next line
        } else if (known == true) {
            try { e.wakeAt(null) } catch (_: IOException) { } // the service forgets the address; if not now, the next time
        }
    }

    private fun confirm(a: String) { prefs.edit().putString(ADDRESS, a).apply(); confirmed.value = a }
    private fun forget() { if (confirmed.value.isEmpty()) return; prefs.edit().remove(ADDRESS).apply(); confirmed.value = "" }

    companion object {
        private const val ADDRESS = "address"
        /** How long the line stays open after a wake-up: enough to fetch, answer and show. */
        const val AFTER_WAKE = 30_000L
        /** After leaving the screen: "online" ends properly and what was just written leaves. */
        const val LINGER = 15_000L
    }
}

/**
 * Google woke this phone. Runs on Google's thread, which holds the phone awake meanwhile: opens the line, waits until
 * everything that waited has come (or a call rings, which keeps the line by itself) and gives the notifications a moment.
 */
fun woken(c: Context) = runBlocking {
    val g = c.graph
    val e = withTimeoutOrNull(4_000) { g.ready() } ?: return@runBlocking
    if (e.me.value == null) return@runBlocking
    // A phone that was off gets every signal that was kept for it, one right after the other: the first one is enough.
    if (e.online.value == Online.ON && e.caughtUp.value && System.nanoTime() - wokenAt.getAndSet(System.nanoTime()) in 0..AT_ONCE) return@runBlocking
    g.delivery.hold(Delivery.AFTER_WAKE)
    e.prove(Engine.WOKEN) // Google was asked because nothing answered here: a line that looks open is most likely dead
    e.kick()
    withTimeoutOrNull(8_000) { combine(e.online, e.caughtUp, g.calls.busy) { on, up, call -> call || (on == Online.ON && up) }.first { it } }
    delay(800)
}

private val wokenAt = java.util.concurrent.atomic.AtomicLong(System.nanoTime() - 2 * AT_ONCE)
private const val AT_ONCE = 5_000_000_000L

/** Files on their way after the app was left; shown only if it takes longer than a few seconds. */
class SendService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val straight = (graph.state.value as? Graph.State.Open)?.engine?.straight?.now?.value?.values.orEmpty().any { it.step in Straight.BUSY }
            val title = if (straight) "Large file" else "Sending"
            val n = graph.notifier.base(Notifier.ONGOING, title, if (straight) "It goes straight from phone to phone" else "Files are on their way", shown = title, sign = if (straight) R.drawable.ic_sync else R.drawable.ic_upload).of(4).setOngoing(true).setProgress(0, 0, true)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED).build()
            ServiceCompat.startForeground(this, ID, n, if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        } catch (_: Exception) { on = false } // Android refused: the files go the next time the line is open
        coming = false
        if (!on) stopSelf()
        return START_NOT_STICKY
    }

    /** Android allows this kind of work for some hours a day. */
    override fun onTimeout(startId: Int, fgsType: Int) { on = false; stopSelf() }

    companion object {
        const val ID = 21
        @Volatile var on = false
            private set
        /** Asked for, but not in the foreground yet: ended now, Android would end the whole app. It then ends by itself. */
        @Volatile private var coming = false
        fun start(c: Context) {
            on = true; coming = true
            try { ContextCompat.startForegroundService(c, Intent(c, SendService::class.java)) } catch (_: IllegalStateException) { on = false; coming = false }
        }
        fun stop(c: Context) { if (on) { on = false; if (!coming) c.stopService(Intent(c, SendService::class.java)) } }
    }
}
