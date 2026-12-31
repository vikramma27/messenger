package app.relay.work

import android.Manifest
import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import app.relay.R
import app.relay.graph
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Shares the position with one or more chats until a chosen time, with a notification that can stop it. Uses the phone's own
 * location service, not Google's. The shares are kept in the messages themselves: when Android ends the app, they go on after
 * it starts again, or end properly for both sides; nobody keeps seeing "live" with an old position.
 */
class PlaceService : Service() {
    private var ending: Job? = null
    private var last = 0L
    private var dark = false
    private val listener = object : LocationListener {
        override fun onLocationChanged(l: Location) {
            val t = android.os.SystemClock.elapsedRealtime() // a phone clock set back must not stop the updates
            if (dark) { dark = false; tell() }
            if (t - last < 15_000) return
            last = t
            shares.value.forEach { (guid, until) -> graph.scope.launch { if (runCatching { graph.engine.chats.movePlace(guid, l.latitude, l.longitude, l.accuracy, until) }.getOrDefault(true)) return@launch; over(guid) } }
        }
        override fun onProviderEnabled(p: String) { if (dark && on()) { dark = false; tell() } }
        override fun onProviderDisabled(p: String) { if (!on()) { dark = true; tell() } }
        @Deprecated("needed on older phones") override fun onStatusChanged(p: String?, s: Int, b: android.os.Bundle?) = Unit
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun on() = LocationManagerCompat.isLocationEnabled(getSystemService(LocationManager::class.java))

    private fun note() = graph.notifier.place(dark, waits = shares.value.isEmpty())
        .setOngoing(true).setAutoCancel(false).addAction(R.drawable.ic_stop, "Stop", android.app.PendingIntent.getService(this, 0, Intent(this, PlaceService::class.java).setAction(STOP), android.app.PendingIntent.FLAG_IMMUTABLE)).build()

    private fun tell() = runCatching { getSystemService(android.app.NotificationManager::class.java).notify(Notifier.PLACE, note()) }

    @SuppressLint("MissingPermission") // checked by allowed()
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) { stopAll(); return START_NOT_STICKY }
        dark = !on()
        try {
            ServiceCompat.startForeground(this, Notifier.PLACE, note(), if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0)
        } catch (_: Exception) { // Android refused: the share must not look started
            graph.scope.launch { endAll(this@PlaceService) }
            stopSelf(); return START_NOT_STICKY
        }
        runs = true
        graph.scope.launch {
            if (intent == null) shares.value = graph.engine.chats.liveShares() // Android started it again after ending the app
            if (shares.value.isEmpty() && !awaited) { stopSelf(); return@launch }
            if (!allowed(this@PlaceService)) { endAll(this@PlaceService); stopSelf(); return@launch }
            listen()
        }
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun listen() {
        val m = getSystemService(LocationManager::class.java)
        m.removeUpdates(listener)
        providers(m, all = true).forEach { m.requestLocationUpdates(it, 15_000, 10f, listener, Looper.getMainLooper()) }
        if (dark) tell()
        ending?.cancel()
        ending = graph.scope.launch {
            while (shares.value.isNotEmpty() || awaited) {
                if (shares.value.isEmpty()) { delay(500); if (shares.value.isNotEmpty()) tell(); continue }
                delay((shares.value.values.min() - graph.engine.now()).coerceAtLeast(500))
                shares.value = shares.value.filterValues { it > graph.engine.now() }
            }
            stopSelf()
        }
    }

    /** The message was deleted or the chat can no longer get it: no position is taken for it any more. */
    private fun over(guid: String) { shares.value -= guid; if (shares.value.isEmpty() && !awaited) stopSelf() }

    private fun stopAll() {
        awaited = false
        val now = graph.engine.now()
        shares.value.keys.forEach { g -> graph.scope.launch { stop(this@PlaceService, g, now) } }
        shares.value = emptyMap()
        stopSelf()
    }

    override fun onDestroy() {
        runs = false
        ending?.cancel()
        getSystemService(LocationManager::class.java).removeUpdates(listener)
    }

    companion object {
        private const val STOP = "stop"
        /** What a locked screen shows of the ongoing notification. */
        const val PUBLIC = "Sharing your location"
        /** Message id to the time the sharing ends. */
        val shares = kotlinx.coroutines.flow.MutableStateFlow<Map<String, Long>>(emptyMap())

        /** What may make live sharing unreliable on this phone now, in the person's words; null when nothing does. */
        fun weak(c: Context): String? {
            if (!androidx.core.app.NotificationManagerCompat.from(c).areNotificationsEnabled()) return "Notifications are off for this app. Android may then stop the sharing, and nothing outside the chat shows that it runs."
            val p = c.getSystemService(android.os.PowerManager::class.java) ?: return null
            if (p.isPowerSaveMode && (Build.VERSION.SDK_INT < 28 || p.locationPowerSaveMode != android.os.PowerManager.LOCATION_MODE_NO_CHANGE)) return "Battery saver is on. While the screen is off, Android may give your position rarely or not at all."
            return null
        }

        fun allowed(c: Context) = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION).any { ContextCompat.checkSelfPermission(c, it) == PackageManager.PERMISSION_GRANTED }

        fun exact(c: Context) = ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

        @Volatile private var runs = false
        /** An SOS was pressed and the place will be wanted in a moment: the service runs already, for later Android may not let it begin. */
        @Volatile private var awaited = false
        fun await(c: Context, on: Boolean) {
            if (on && !allowed(c)) return
            awaited = on
            if (on && !runs) try { ContextCompat.startForegroundService(c, Intent(c, PlaceService::class.java)) } catch (_: Exception) { awaited = false } // then only while the app is open
        }
        /** Shares for an SOS: without a sound when Android refuses, and the others then see where it ended. */
        suspend fun share(c: Context, all: Map<String, Long>) {
            shares.value += all
            if (!runs) try { ContextCompat.startForegroundService(c, Intent(c, PlaceService::class.java)) } catch (_: Exception) { all.keys.forEach { stop(c, it) } }
        }

        /** False when Android does not let the sharing start; then it has ended for both sides already. */
        suspend fun start(c: Context, guid: String, until: Long): Boolean {
            shares.value += guid to until
            return try { ContextCompat.startForegroundService(c, Intent(c, PlaceService::class.java)); true } catch (_: Exception) { endAll(c); false }
        }

        /** After the app starts again: the shares that are still running go on, or end properly where that is not possible. */
        suspend fun resume(c: Context) {
            val live = runCatching { c.graph.engine.chats.liveShares() }.getOrDefault(emptyMap())
            if (live.isEmpty()) return
            shares.value = live
            if (!allowed(c)) return endAll(c)
            try { ContextCompat.startForegroundService(c, Intent(c, PlaceService::class.java)) } catch (_: Exception) { endAll(c) }
        }

        suspend fun stop(c: Context, guid: String, now: Long = c.graph.engine.now()) {
            shares.value -= guid
            val e = c.graph.engine
            // A deleted message has nothing left to read: the share ends all the same, and so does the service.
            val p = e.tx { message(guid) }?.let { runCatching { app.relay.core.json.decodeFromString(app.relay.core.Content.serializer(), it.extra) }.getOrNull() as? app.relay.core.Place }
            if (p != null) runCatching { e.chats.movePlace(guid, p.lat, p.lon, p.accuracy, now) }
            if (shares.value.isEmpty()) c.stopService(Intent(c, PlaceService::class.java))
        }

        /** Ends every share for both sides and says so: the sender must never believe that the others still see them. */
        private suspend fun endAll(c: Context) {
            val all = shares.value.keys.ifEmpty { runCatching { c.graph.engine.chats.liveShares().keys }.getOrDefault(emptySet()) }
            if (all.isEmpty()) return
            val now = c.graph.engine.now()
            all.forEach { stop(c, it, now) }
            shares.value = emptyMap()
            val n = c.graph.notifier
            n.show("place-ended", n.placeEnded().apply { if (Sos.hushed(c)) setSilent(true) })
        }

        private fun providers(m: LocationManager, all: Boolean = false) = (if (all) m.allProviders else m.getProviders(true)).filter { it != LocationManager.PASSIVE_PROVIDER }.let { x -> if ("fused" in x) listOf("fused") else x }

        /**
         * Where Android last saw the phone, if that was just now. Nothing is searched for, so it costs no battery. With the rough position, which is all
         * the suggested words ask for, Android gives an area of about two kilometres; where the exact one is allowed already, that is used.
         */
        @SuppressLint("MissingPermission")
        fun last(c: Context): Location? {
            if (!allowed(c)) return null
            val most = if (exact(c)) 200f else 4_000f
            val m = c.getSystemService(LocationManager::class.java)
            return m.allProviders.mapNotNull { runCatching { m.getLastKnownLocation(it) }.getOrNull() }.filter { System.currentTimeMillis() - it.time < 15 * 60_000 && it.accuracy <= most }.maxByOrNull { it.time }
        }

        /** Where the phone is now, or null when it cannot tell within 20 seconds. */
        @SuppressLint("MissingPermission")
        suspend fun once(c: Context): Location? {
            if (!allowed(c)) return null
            val m = c.getSystemService(LocationManager::class.java)
            val all = providers(m)
            all.mapNotNull { m.getLastKnownLocation(it) }.maxByOrNull { it.time }?.takeIf { System.currentTimeMillis() - it.time < 60_000 }?.let { return it }
            return withTimeoutOrNull(20_000) {
                suspendCancellableCoroutine { k ->
                    val l = object : LocationListener {
                        override fun onLocationChanged(x: Location) { m.removeUpdates(this); if (k.isActive) k.resume(x) }
                        override fun onProviderEnabled(p: String) = Unit
                        override fun onProviderDisabled(p: String) = Unit
                        @Deprecated("needed on older phones") override fun onStatusChanged(p: String?, s: Int, b: android.os.Bundle?) = Unit
                    }
                    k.invokeOnCancellation { m.removeUpdates(l) }
                    if (all.isEmpty()) k.resume(null) else all.forEach { m.requestLocationUpdates(it, 0, 0f, l, Looper.getMainLooper()) }
                }
            }
        }
    }
}
