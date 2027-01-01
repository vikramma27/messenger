package app.relay.work

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import app.relay.core.ChatKind
import app.relay.core.Chats
import app.relay.core.Engine
import app.relay.core.Missed
import app.relay.core.Online
import app.relay.core.Preview
import app.relay.graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Wakes the phone for reminders and for messages that wait for their time. The alarm itself knows nothing about them. */
object Timers {
    /** Without this permission Android may be some minutes late. */
    fun exact(c: Context) = Build.VERSION.SDK_INT < 31 || c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    private val turn = Mutex()

    /**
     * One after the other: two at once could leave the alarm of the one that had looked first, and a new reminder would never ring.
     * Not on the thread of the page that asks: were that page's work never taken up again, the turn would stay taken and no reminder planned any more.
     */
    suspend fun plan(c: Context, e: Engine) = withContext(Dispatchers.IO) { turn.withLock { planned(c, e) } }

    private suspend fun planned(c: Context, e: Engine) {
        val ahead = e.now() - System.currentTimeMillis()
        if (e.me.value != null) { // reminders of chats: worked out again on this clock and zone; the others hear when this phone cannot ring
            unlessFull { e.together.plan(System.currentTimeMillis()) }
            unlessFull { e.together.canRing(exact(c), e.settings.value.notify && c.graph.notifier.allowed(Rings.CHANNEL.also { Rings.channel(c) })) }
            Rings.tidy(c, e)
        }
        unlessFull { Morning.plan(c, e) }
        if (e.me.value != null) app.relay.ui.freshSun(c, e)
        val next = e.tx { listOfNotNull(nextReminder(), nextLater()?.minus(ahead), nextNudge()).minOrNull() }.let { t -> listOfNotNull(t, if (e.me.value == null) null else e.nears.next(System.currentTimeMillis()), if (e.me.value == null) null else e.wakes.nextUnheard()?.minus(ahead), if (e.me.value == null) null else e.together.nextQuiet(e.now())?.minus(ahead), if (e.me.value == null) null else e.sos.run()?.takeIf { it.counts }?.due?.minus(ahead), PlayBells.next(c, e), if (e.me.value == null) null else e.threads.next()).minOrNull() }
            ?.let { if (stuck) maxOf(it, System.currentTimeMillis() + 15 * 60_000L) else it }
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
        stuck = false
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
            val shown = can && once("m-${r.id}-${r.at}") { n.post("m-${r.id}", n.base(Notifier.REMIND, title, text, r.chat)) }
            unlessFull { e.tx { reminder(r.id)?.let { put(if (shown) it.copy(done = true) else it.copy(missed = Missed.UNTOLD)) } } }
        }
    }

    /**
     * A full phone cannot write down that something was shown. It is still shown once and not at every look, and the next look is a
     * quarter of an hour later instead of at once again and again.
     */
    @Volatile private var stuck = false
    private val said = java.util.Collections.synchronizedSet(LinkedHashSet<String>())
    internal fun once(key: String, show: () -> Boolean): Boolean = key in said || show().also { if (it) said += key }
    internal suspend fun unlessFull(write: suspend () -> Unit) {
        try { write() } catch (x: Exception) { if (app.relay.core.Trouble.of(x) != app.relay.core.Trouble.FULL) throw x; stuck = true }
    }

    /** Title and text of a reminder's notification. */
    fun reminderWords(preview: Int, hidden: Boolean, where: String?, text: String): Pair<String, String> = when {
        hidden || preview == Preview.NOTHING -> "Reminder" to ""
        preview == Preview.NAME -> "Reminder" to (where?.let { "About a message in the chat with $it" } ?: "Open the app to see it")
        else -> "Reminder" to text
    }

    /** What an alarm is for, within the few seconds Android gives. [open]: the app's data, which may be only just opening. */
    internal suspend fun wake(c: Context, within: Long = 8_500, open: suspend () -> Engine) {
        val whole = withTimeoutOrNull(within) {
            val e = open()
            Sos.go(c, e)
            remind(c, e)
            greet(c, e)
            unlessFull { PlayBells.ring(c, e) }
            unlessFull { missed(c, e) }
            var keys = false; unlessFull { keys = e.threads.release(); ThreadBells.ring(c, e) } // the knots of today: keys go out, or one is awaited
            if (keys || e.me.value != null && e.tx { nextLater() }?.let { it <= e.now() + 1_000 } == true || lineless(e)) {
                send(c, e)
                delay(1_200)
            }
            plan(c, e)
        }
        if (whole == null) goOn(c) // a slow phone: the seconds were over before all was done, and an alarm rings only once
    }

    /** Somebody was to be woken or reminded, and no answer or no word has come from their phone: whoever set it is told. */
    internal suspend fun missed(c: Context, e: Engine) {
        if (e.me.value == null) return
        for (w in e.wakes.silent(Morning.clock() + ahead(e))) c.graph.notifier.ringFor(e, w, true)
        for (x in e.together.quiet(e.now())) c.graph.notifier.nudged(e, x)
    }
    private fun ahead(e: Engine) = e.now() - System.currentTimeMillis()

    /** The greetings whose time has come. They are written down here and go out like any message, as soon as there is a network. */
    internal suspend fun greet(c: Context, e: Engine) {
        if (e.me.value == null) return
        var some = false
        unlessFull { e.nears.due(System.currentTimeMillis()) { m -> some = true; app.relay.ui.greetingWords(m, e.settings.value.aiLanguage) } }
        if (some && e.online.value != Online.ON) send(c, e)
    }

    /**
     * The time of a planned message came while the app still ran in the background. There it has no line, so the message waits for one, and nothing
     * would open it: its time is over, and with it the alarm. So the line is asked for here.
     */
    internal suspend fun late(c: Context, e: Engine) { if (e.online.value != Online.ON && lineless(e)) send(c, e) }
    private suspend fun lineless(e: Engine) = e.me.value != null && e.tx { laterFailed(Chats.OFFLINE) }.isNotEmpty()

    /** Opens the line for what is due. The work goes on by itself if these seconds are not enough, and without a network as soon as there is one. */
    private fun send(c: Context, e: Engine) {
        goOn(c, LATER, NetworkType.CONNECTED)
        c.graph.delivery.hold(10_000)
        e.upkeep()
        e.kick()
    }

    /** What was sent without a network goes as soon as there is one. */
    internal fun later(c: Context) = goOn(c, LATER, NetworkType.CONNECTED)

    /** The work of an alarm, without its few seconds. */
    private fun goOn(c: Context, name: String = DUE, needs: NetworkType = NetworkType.NOT_REQUIRED) {
        WorkManager.getInstance(c).enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<Check>().setConstraints(Constraints(requiredNetworkType = needs)).build())
    }
    internal const val DUE = "due"
    internal const val LATER = "later"
}

/** An alarm rang. */
class DueReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val done = goAsync()
        // Whatever goes wrong: without this word Android calls the whole app stuck.
        c.graph.scope.launch { try { Timers.wake(c) { c.graph.ready() } } finally { done.finish() } }
    }
}
