package app.relay.work

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import app.relay.core.Engine
import app.relay.core.Preview
import app.relay.graph
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Wakes the phone for reminders and for messages that wait for their time. The alarm itself knows nothing about them. */
object Timers {
    /** Without this permission Android may be some minutes late. */
    fun exact(c: Context) = Build.VERSION.SDK_INT < 31 || c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    suspend fun plan(c: Context, e: Engine) {
        val ahead = e.now() - System.currentTimeMillis()
        val next = e.tx { listOfNotNull(nextReminder(), nextLater()?.minus(ahead)).minOrNull() }
        val alarms = c.getSystemService(AlarmManager::class.java)
        val go = PendingIntent.getBroadcast(c, 0, Intent(c, DueReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        when {
            next == null -> alarms.cancel(go)
            exact(c) -> try { alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, go) } catch (_: SecurityException) { alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, go) } // taken back this moment
            else -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, go)
        }
    }

    suspend fun remind(c: Context, e: Engine) {
        val hide = e.settings.value.preview == Preview.NOTHING
        val n = c.graph.notifier
        e.tx { dueReminders(System.currentTimeMillis()).onEach { put(it.copy(done = true)) } }
            .forEach { r -> n.show("m-${r.id}", n.base(Notifier.REMIND, "Reminder", if (hide) "" else r.text, r.chat)) }
    }
}

class DueReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val done = goAsync()
        c.graph.scope.launch {
            withTimeoutOrNull(8_500) {
                val e = c.graph.ready()
                Timers.remind(c, e)
                if (e.me.value != null && e.tx { nextLater() }?.let { it <= e.now() + 1_000 } == true) {
                    // Goes on by itself if these seconds are not enough.
                    WorkManager.getInstance(c).enqueueUniqueWork("due", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<Check>().build())
                    e.wanted.value = true
                    e.upkeep()
                    e.kick()
                    delay(1_200)
                }
                Timers.plan(c, e)
            }
            done.finish()
        }
    }
}
