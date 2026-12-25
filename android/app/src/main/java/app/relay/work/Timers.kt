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
import app.relay.core.ChatKind
import app.relay.core.Engine
import app.relay.core.Missed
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
        if (e.me.value != null) { // reminders of chats: worked out again on this clock and zone; the others hear when this phone cannot ring
            e.together.plan(System.currentTimeMillis())
            e.together.canRing(exact(c), e.settings.value.notify && c.graph.notifier.allowed(Rings.CHANNEL.also { Rings.channel(c) }))
            Rings.tidy(c, e)
        }
        val next = e.tx { listOfNotNull(nextReminder(), nextLater()?.minus(ahead), nextNudge()).minOrNull() }
        val alarms = c.getSystemService(AlarmManager::class.java)
        val go = PendingIntent.getBroadcast(c, 0, Intent(c, DueReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        when {
            next == null -> alarms.cancel(go)
            exact(c) -> try { alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, go) } catch (_: SecurityException) { alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, go) } // taken back this moment
            else -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, go)
        }
    }

    /**
     * Shows what is due. A reminder is done only once it was shown: with notifications off or refused it stays, and the app
     * tells about it at the next opening. Its words follow what notifications may show; a hidden chat gives nothing away.
     */
    suspend fun remind(c: Context, e: Engine) {
        Rings.ring(c, e)
        val s = e.settings.value
        val n = c.graph.notifier
        val can = s.notify && n.allowed(Notifier.REMIND)
        val due = e.tx {
            dueReminders(System.currentTimeMillis()).map { r ->
                val chat = r.chat?.let { chat(it) }
                Triple(r, chat?.locked == true, chat?.let { if (it.kind == ChatKind.DIRECT) contact(it.id)?.shown else it.title })
            }
        }
        for ((r, hidden, where) in due) {
            val (title, text) = reminderWords(s.preview, hidden, where, r.text)
            val shown = can && n.post("m-${r.id}", n.base(Notifier.REMIND, title, text, r.chat))
            e.tx { reminder(r.id)?.let { put(if (shown) it.copy(done = true) else it.copy(missed = Missed.UNTOLD)) } }
        }
    }

    /** Title and text of a reminder's notification. */
    fun reminderWords(preview: Int, hidden: Boolean, where: String?, text: String): Pair<String, String> = when {
        hidden || preview == Preview.NOTHING -> "Reminder" to ""
        preview == Preview.NAME -> "Reminder" to (where?.let { "About a message in the chat with $it" } ?: "Open the app to see it")
        else -> "Reminder" to text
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
                    c.graph.delivery.hold(10_000)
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
