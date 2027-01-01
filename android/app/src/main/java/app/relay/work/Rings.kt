package app.relay.work

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import app.relay.R
import app.relay.core.ChatKind
import app.relay.core.Engine
import app.relay.core.Answer
import app.relay.core.Nudges
import app.relay.core.Preview
import app.relay.core.Woken
import app.relay.graph
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.ZoneId

/**
 * Reminders that people of a chat set for each other ring here on this phone's own alarm, so they ring on time while the
 * other phone is off, locked or offline. Their notifications have their own channel, with sound, and two buttons.
 */
object Rings {
    const val CHANNEL = "nudges"
    const val DONE = "app.relay.NUDGE_DONE"; const val LATER = "app.relay.NUDGE_LATER"
    const val WIPED = "app.relay.NUDGE_WIPED"; const val AGAIN = "app.relay.NUDGE_AGAIN"; const val WAKE_WIPED = "app.relay.WAKE_WIPED"
    const val SNOOZE = 10 * 60_000L
    /** Missed by longer than this, for example with the phone off all day: it no longer rings, it only counts as not answered. */
    const val TOO_LATE = 6 * Engine.HOUR

    fun channel(c: Context) = c.graph.notifier.reminds()

    fun tag(id: String) = "nudge-$id"

    /** Rings what is due now. A time missed by far too long does not ring; it shows as not answered for the one who set it. */
    suspend fun ring(c: Context, e: Engine, now: Long = System.currentTimeMillis()) {
        if (e.me.value == null) return
        channel(c)
        val zone = ZoneId.systemDefault()
        val n = c.graph.notifier
        val s = e.settings.value
        val can = s.notify && n.allowed(CHANNEL)
        for (d in e.together.due(now, zone)) {
            val due = if (d.again) d.nudge.snooze else Nudges.instant(d.slot, zone)
            val late = now - due
            val words = e.tx {
                val chat = chat(d.nudge.chat)
                val maker = contact(d.nudge.maker)?.shown
                val mine = d.nudge.maker == e.me.value?.id
                ringWords(s.preview, chat?.locked == true, mine, maker, chat?.takeIf { it.kind == ChatKind.GROUP }?.title, d.nudge.text, if (late > 120_000) clock(c, due) else null)
            }
            val shown = can && late <= TOO_LATE && Timers.once("${d.nudge.id}-$due") { n.post(tag(d.nudge.id), build(c, d.nudge.id, d.slot, d.nudge.chat, words)) }
            Timers.unlessFull { e.together.rung(d, shown, now, zone) }
        }
    }

    private fun clock(c: Context, at: Long) = android.text.format.DateFormat.getTimeFormat(c).format(java.util.Date(at))

    /**
     * Title and words of a ringing reminder, by what notifications may show. A hidden chat gives nothing away; the lock screen
     * shows only "Reminder" whatever is chosen, as all notifications of the app.
     */
    fun ringWords(preview: Int, hidden: Boolean, mine: Boolean, maker: String?, group: String?, text: String, lateFrom: String?): Pair<String, String> {
        val who = if (mine) "Reminder" else "${maker ?: "Contact"} reminds you" + (group?.let { " in $it" } ?: "")
        val late = lateFrom?.let { " · Was due at $it" }.orEmpty()
        return when {
            hidden -> (if (mine) "Reminder" else "Contact reminds you") to late.removePrefix(" · ")
            preview == Preview.NOTHING -> "Reminder" to late.removePrefix(" · ")
            preview == Preview.NAME -> who to late.removePrefix(" · ")
            else -> who to text + late
        }
    }

    private fun build(c: Context, id: String, slot: Long, chat: String, w: Pair<String, String>): NotificationCompat.Builder {
        val n = c.graph.notifier
        return n.plain(CHANNEL, w.first).setContentText(w.second.ifEmpty { null })
            .setCategory(NotificationCompat.CATEGORY_REMINDER).setPriority(NotificationCompat.PRIORITY_HIGH).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(n.plain(CHANNEL, "Reminder").build())
            .setContentIntent(n.open("together/$chat")).setAutoCancel(true).setOnlyAlertOnce(false)
            .setDeleteIntent(act(c, WIPED, id, slot)) // wiped away by hand or with "Clear all": Android says no more than that
            .addAction(NotificationCompat.Action.Builder(R.drawable.ic_check, "Done", act(c, DONE, id, slot)).build())
            .addAction(NotificationCompat.Action.Builder(R.drawable.ic_schedule, "In 10 minutes", act(c, LATER, id, slot)).build())
    }

    internal fun act(c: Context, what: String, id: String, slot: Long): PendingIntent = PendingIntent.getBroadcast(c, (what + id).hashCode(),
        Intent(c, RingReceiver::class.java).setAction(what).putExtra("id", id).putExtra("slot", slot), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** "Done" or "In 10 minutes", from the notification or from inside the app. */
    suspend fun answer(c: Context, e: Engine, id: String, slot: Long, done: Boolean) {
        c.graph.notifier.cancel(tag(id))
        if (done) e.together.answer(id, slot, Answer.DONE) else e.together.answer(id, slot, Answer.LATER, System.currentTimeMillis() + SNOOZE)
        Timers.plan(c, e)
    }

    /** Takes notifications away that were answered on another phone of this person, or stopped. */
    suspend fun tidy(c: Context, e: Engine) {
        val me = e.me.value?.id ?: return
        val gone = e.tx { liveNudges().filter { n -> n.off || seenOf(n.id).any { it.who == me && it.slot >= n.rang && (it.state == Answer.DONE || it.state == Answer.LATER) && it.stateAt > 0 } }.map { it.id } }
        gone.forEach { c.graph.notifier.cancel(tag(it)) }
    }

    /** The zone of this phone as the others see it. */
    fun zone(): Pair<String, Int> { val z = ZoneId.systemDefault(); return z.id to z.rules.getOffset(Instant.now()).totalSeconds / 60 }
}

/** The buttons of a reminder's notification and of the news about it, and that it was wiped away. */
class RingReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.getStringExtra("id") ?: return
        val slot = i.getLongExtra("slot", 0)
        val done = goAsync()
        c.graph.scope.launch {
            try {
                withTimeoutOrNull(8_000) {
                    val e = c.graph.ready()
                    when (i.action) {
                        Rings.WIPED -> e.together.noticed(id, slot, Answer.WIPED)
                        Rings.WAKE_WIPED -> e.wakes.noticed(id, Woken.WIPED, Morning.clock())
                        Rings.AGAIN -> { c.graph.notifier.cancel(Notifier.NUDGED + id); e.together.ringAgain(id) }
                        else -> Rings.answer(c, e, id, slot, i.action != Rings.LATER)
                    }
                    e.kick() // the one who set it hears it now
                }
            } finally { done.finish() }
        }
    }
}
