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
import app.relay.core.Engine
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
            coming = false
            stopSelf()
            return START_NOT_STICKY
        }
        coming = false
        if (intent == null) on = true // Android itself brought it back
        if (!on) { stopSelf(); return START_NOT_STICKY } // not wanted any more since it was asked for, see [stop]
        return START_STICKY
    }

    override fun onDestroy() { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE); super.onDestroy() }

    companion object {
        const val CHECK = "check"
        /** The own line was asked for (and with it its quiet notification); for tests and the settings. */
        @Volatile var on = false
            private set

        /** Asked for, but not in the foreground yet. */
        @Volatile private var coming = false

        fun start(c: Context) {
            val was = on
            on = true; coming = true
            try { ContextCompat.startForegroundService(c, Intent(c, LinkService::class.java)) } catch (_: IllegalStateException) { on = was; coming = false }
            check(c)
        }

        /** Ends the permanent connection. The check about every 15 minutes goes on: messages still come without it, as the settings say. */
        fun stop(c: Context) {
            on = false
            if (!coming) c.stopService(Intent(c, LinkService::class.java)) // ended before it has come to the foreground, Android would end the whole app
            check(c)
        }

        /** The safety net, in both states. */
        fun check(c: Context) {
            WorkManager.getInstance(c).enqueueUniquePeriodicWork(CHECK, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<Check>(15, TimeUnit.MINUTES).setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED)).build())
        }
    }
}

/** The safety net: fetches what is waiting even when the phone has stopped the service. */
class Check(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result {
        val g = applicationContext.graph
        val e = g.ready()
        if (e.me.value == null) return Result.success()
        Timers.unlessFull { g.strides.look(e) }
        g.delivery.hold(40_000) // the line opens for this check and closes again by itself, whichever way messages come
        e.prove(Engine.WOKEN)
        e.kick()
        if (!g.delivery.viaGoogle.value && e.settings.value.stayConnected) LinkService.start(applicationContext) // Android may have stopped it
        withTimeoutOrNull(30_000) { e.online.first { it == Online.ON }; e.caughtUp.first { it }; delay(2_000) }
        Timers.remind(applicationContext, e)
        Timers.plan(applicationContext, e)
        return Result.success()
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)) return
        val done = goAsync()
        c.graph.scope.launch {
            if (i.action == Intent.ACTION_MY_PACKAGE_REPLACED) c.graph.updates.renewed()
            withTimeoutOrNull(8_000) {
                val e = c.graph.ready()
                if (i.action == Intent.ACTION_TIME_CHANGED) e.clockMoved()
                if (e.me.value != null) { if (!c.graph.delivery.viaGoogle.value && e.settings.value.stayConnected) LinkService.start(c) else LinkService.check(c) }
                Timers.remind(c, e)
                Timers.plan(c, e)
                // The counter began at nothing again, or the hours have moved: what is known until now is written down by the old clock.
                if (e.walks.plan().on) { c.graph.strides.next(); Timers.unlessFull { c.graph.strides.look(e) } }
                // Android forgets every notification when the phone starts, and those of an app that is updated.
                if (i.action == Intent.ACTION_BOOT_COMPLETED || i.action == Intent.ACTION_MY_PACKAGE_REPLACED) c.graph.notifier.restore(e)
            }
            done.finish()
        }
    }
}
