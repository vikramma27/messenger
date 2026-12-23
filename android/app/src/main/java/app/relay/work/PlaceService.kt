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
import app.relay.R
import app.relay.graph
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** Shares the position with one or more chats until a chosen time, with a notification that can stop it. Uses the phone's own location service, not Google's. */
class PlaceService : Service() {
    private var ending: Job? = null
    private var last = 0L
    private val listener = object : LocationListener {
        override fun onLocationChanged(l: Location) {
            val t = System.currentTimeMillis()
            if (t - last < 15_000) return
            last = t
            shares.value.forEach { (guid, until) -> graph.scope.launch { runCatching { graph.engine.chats.movePlace(guid, l.latitude, l.longitude, l.accuracy, until) } } }
        }
        override fun onProviderEnabled(p: String) = Unit
        override fun onProviderDisabled(p: String) = Unit
        @Deprecated("needed on older phones") override fun onStatusChanged(p: String?, s: Int, b: android.os.Bundle?) = Unit
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("MissingPermission") // checked by allowed()
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) { stopAll(); return START_NOT_STICKY }
        val stop = android.app.PendingIntent.getService(this, 0, Intent(this, PlaceService::class.java).setAction(STOP), android.app.PendingIntent.FLAG_IMMUTABLE)
        val n = graph.notifier.base(Notifier.ONGOING, "Sharing your location", "Only with the chat you chose").setOngoing(true).setAutoCancel(false).addAction(R.drawable.ic_stop, "Stop", stop).build()
        try {
            ServiceCompat.startForeground(this, Notifier.PLACE, n, if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0)
        } catch (_: Exception) { stopSelf(); return START_NOT_STICKY }
        if (shares.value.isEmpty() || !allowed(this)) { stopSelf(); return START_NOT_STICKY }
        val m = getSystemService(LocationManager::class.java)
        m.removeUpdates(listener)
        providers(m).forEach { m.requestLocationUpdates(it, 15_000, 10f, listener, Looper.getMainLooper()) }
        ending?.cancel()
        ending = graph.scope.launch {
            while (shares.value.isNotEmpty()) {
                delay((shares.value.values.min() - graph.engine.now()).coerceAtLeast(500))
                shares.value = shares.value.filterValues { it > graph.engine.now() }
            }
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun stopAll() {
        val now = graph.engine.now()
        shares.value.keys.forEach { g -> graph.scope.launch { stop(this@PlaceService, g, now) } }
        shares.value = emptyMap()
        stopSelf()
    }

    override fun onDestroy() {
        ending?.cancel()
        getSystemService(LocationManager::class.java).removeUpdates(listener)
    }

    companion object {
        private const val STOP = "stop"
        /** Message id to the time the sharing ends. */
        val shares = kotlinx.coroutines.flow.MutableStateFlow<Map<String, Long>>(emptyMap())

        fun allowed(c: Context) = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION).any { ContextCompat.checkSelfPermission(c, it) == PackageManager.PERMISSION_GRANTED }

        fun start(c: Context, guid: String, until: Long) {
            shares.value += guid to until
            ContextCompat.startForegroundService(c, Intent(c, PlaceService::class.java))
        }

        suspend fun stop(c: Context, guid: String, now: Long = c.graph.engine.now()) {
            shares.value -= guid
            val e = c.graph.engine
            val p = e.tx { message(guid) }?.let { app.relay.core.json.decodeFromString(app.relay.core.Content.serializer(), it.extra) as? app.relay.core.Place } ?: return
            runCatching { e.chats.movePlace(guid, p.lat, p.lon, p.accuracy, now) }
            if (shares.value.isEmpty()) c.stopService(Intent(c, PlaceService::class.java))
        }

        private fun providers(m: LocationManager) = m.getProviders(true).filter { it != LocationManager.PASSIVE_PROVIDER }.let { all -> if ("fused" in all) listOf("fused") else all }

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
