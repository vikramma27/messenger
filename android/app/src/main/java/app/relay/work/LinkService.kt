package app.relay.work

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.relay.core.Online
import app.relay.graph
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/**
 * Keeps the app's own connection to the relay open, so that messages and calls arrive at
 * once without any push company. It only holds the process; the engine does the work.
 */
class LinkService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            ServiceCompat.startForeground(this, Notifier.LINK, graph.notifier.link(), if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING else 0)
        } catch (_: Exception) { // Android refuses this in some background situations; the periodic check takes over
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    companion object {
        fun start(c: Context) {
            try { ContextCompat.startForegroundService(c, Intent(c, LinkService::class.java)) } catch (_: IllegalStateException) { }
            WorkManager.getInstance(c).enqueueUniquePeriodicWork("check", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<Check>(15, TimeUnit.MINUTES).setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED)).build())
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, LinkService::class.java))
            WorkManager.getInstance(c).cancelUniqueWork("check")
        }
    }
}

/** The safety net: fetches what is waiting even when the phone has stopped the service. */
class Check(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result {
        val e = applicationContext.graph.ready()
        if (e.me.value == null) return Result.success()
        e.wanted.value = true
        e.kick()
        LinkService.start(applicationContext)
        withTimeoutOrNull(30_000) { e.online.first { it == Online.ON }; delay(5_000) }
        return Result.success()
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)) return
        val done = goAsync()
        c.graph.scope.launch {
            withTimeoutOrNull(8_000) {
                val e = c.graph.ready()
                if (i.action == Intent.ACTION_TIME_CHANGED) e.clockMoved()
                if (e.me.value != null && e.settings.value.stayConnected) LinkService.start(c)
                Timers.remind(c, e)
                Timers.plan(c, e)
            }
            done.finish()
        }
    }
}
