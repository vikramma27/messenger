package app.relay.work

import android.app.ActivityManager
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.UserManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.relay.R
import app.relay.core.Engine
import app.relay.core.Preview
import app.relay.core.Step
import app.relay.core.Unable
import app.relay.core.WakeKind
import app.relay.core.WakeUp
import app.relay.core.Wakes
import app.relay.core.Woken
import app.relay.core.Yes
import app.relay.graph
import app.relay.ui.ChannelSource
import app.relay.ui.MorningActivity
import app.relay.ui.minuteWords
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Wake-ups ring here, by this phone's own alarm clock: also without the internet, in deep sleep, and after a restart. Until the phone has been unlocked
 * once after a restart the chats cannot be read; then only the time is known, and a plain sound rings.
 */
object Morning {
    const val CHANNEL = "wakeups"
    internal const val TAG = "wake"
    /** Tests give another clock and a quiet instrument. */
    internal var clock: () -> Long = System::currentTimeMillis
    internal var loud: (Context) -> Loud = ::Bells
    /** The page is before somebody's eyes, with the screen on: then no banner lies over it. */
    @Volatile internal var seen = false

    /** The wake-up whose page is open, or shall open. */
    val now = MutableStateFlow<String?>(null)

    fun channel(c: Context) {
        val m = c.getSystemService(NotificationManager::class.java)
        // Without a sound of its own: it is played beside it, at the loudness of alarms, and grows.
        if (m.getNotificationChannel(CHANNEL) == null) m.createNotificationChannel(NotificationChannel(CHANNEL, "Wake-ups", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "When somebody you agreed to wakes you"; setSound(null, null); enableVibration(false); lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
    }

    /** What keeps this phone from waking anybody, see [Unable]. */
    fun unable(c: Context): Int {
        channel(c)
        val m = c.getSystemService(NotificationManager::class.java); var x = 0
        if (!Timers.exact(c)) x = x or Unable.ALARM
        if (!m.areNotificationsEnabled() || m.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) x = x or Unable.NOTICE
        if (Build.VERSION.SDK_INT >= 34 && !m.canUseFullScreenIntent()) x = x or Unable.SCREEN
        if (Build.VERSION.SDK_INT >= 28 && c.getSystemService(ActivityManager::class.java).isBackgroundRestricted) x = x or Unable.BATTERY
        if (c.getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_ALARM) == 0) x = x or Unable.QUIET
        if (m.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_NONE) x = x or Unable.HUSH
        return x
    }

    /** Sets the phone's alarm clock for the next one. It rings on the minute, also in deep sleep, and Android shows its sign at the top of the screen. */
    suspend fun plan(c: Context, e: Engine) {
        if (e.me.value != null) { e.wakes.plan(clock()); e.wakes.able(unable(c)) }
        val next = if (e.me.value == null) null else e.tx { nextWake() }
        Known(c).let { it.next = next ?: 0; it.round = 0 }
        set(c, next)
    }

    internal fun set(c: Context, next: Long?) {
        val alarms = c.getSystemService(AlarmManager::class.java)
        val go = PendingIntent.getBroadcast(c, 0, Intent(c, MorningReceiver::class.java).setAction(RING), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (next == null) return alarms.cancel(go)
        val real = System.currentTimeMillis() + (next - clock())
        val show = PendingIntent.getActivity(c, 0, Intent(c, app.relay.MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        try { if (Timers.exact(c)) return alarms.setAlarmClock(AlarmManager.AlarmClockInfo(real, show), go) } catch (_: SecurityException) { /* taken back this moment */ }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, real, go)
    }

    fun unlocked(c: Context) = c.getSystemService(UserManager::class.java).isUserUnlocked

    /** The person comes to the page: it stands before the locked screen too. */
    fun page(c: Context, action: String = ""): PendingIntent = PendingIntent.getActivity(c, action.hashCode(), Intent(c, MorningActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    internal fun tell(c: Context, what: String): PendingIntent = PendingIntent.getService(c, what.hashCode(), Intent(c, MorningService::class.java).setAction(what), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** Who wakes, and with which words, as far as notifications may show it: the page can be seen by whoever stands before the locked phone. */
    suspend fun words(e: Engine, w: WakeUp): Pair<String?, String> {
        val s = e.settings.value
        val (who, hidden) = e.tx { contact(w.maker)?.shown to (chat(w.chat)?.locked == true) }
        return when {
            w.maker == w.sleeper -> null to if (s.preview == Preview.ALL) w.text else ""
            hidden || s.preview == Preview.NOTHING -> null to ""
            else -> who to if (s.preview == Preview.ALL) w.text else ""
        }
    }

    const val RING = "app.relay.WAKE_RING"; const val NAP = "app.relay.WAKE_NAP"; const val UP = "app.relay.WAKE_UP"; const val COME = "app.relay.WAKE_COME"; /** Somebody touched the note: unlike a page that opens by itself, this is a person. */ const val LOOK = "app.relay.WAKE_LOOK"

    /** All that is known of the next one while the phone is still locked after a restart: when. It lies where Android can read it before the first unlocking, so it holds no word and no name. */
    internal class Known(c: Context) {
        private val p = c.createDeviceProtectedStorageContext().getSharedPreferences("morning", Context.MODE_PRIVATE)
        var next: Long get() = p.getLong("next", 0); set(x) { if (x != next) p.edit().putLong("next", x).commit() }
        var round: Int get() = p.getInt("round", 0); set(x) { if (x != round) p.edit().putInt("round", x).commit() }
        /** The time for which somebody has said that they are awake while the chats could not be read. */
        var up: Long get() = p.getLong("up", 0); set(x) { if (x != up) p.edit().putLong("up", x).commit() }
    }
}

/** The alarm clock has struck, or the phone starts and is not unlocked yet. */
class MorningReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        when (i.action) {
            Morning.RING -> MorningService.ring(c)
            // Android forgets every alarm with a restart. Once it is unlocked, [BootReceiver] sets it from the chats.
            Intent.ACTION_LOCKED_BOOT_COMPLETED -> if (!Morning.unlocked(c)) {
                val k = Morning.Known(c); val now = Morning.clock()
                if (k.next > 0 && now - k.next <= Wakes.LATE) Morning.set(c, maxOf(k.next, now + 3_000))
            }
        }
    }
}

/** It rings: a minute of sound that grows, and the page before the locked screen. It is in front only while it rings. */
class MorningService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var work: Job? = null
    private var sound: Loud? = null
    private var held: PowerManager.WakeLock? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        Morning.channel(this)
        val locked = !Morning.unlocked(this)
        // At once and before anything is known: Android ends an app that keeps it waiting, and the phone must not fall asleep again.
        try {
            inFront(shown ?: plain(locked))
        } catch (_: Exception) { stopSelf(); return START_NOT_STICKY }
        if (held == null) held = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "app:morning").apply { setReferenceCounted(false) }
        held?.acquire(4 * Wakes.RING)
        when (i?.action) {
            Morning.UP -> { val k = Morning.Known(this); k.up = k.next; k.next = 0; Morning.set(this, null); end(); return START_NOT_STICKY }
            Morning.NAP -> scope.launch { nap() }
        }
        if (work?.isActive != true) work = scope.launch { try { if (locked) dark() else morning() } finally { end() } }
        return START_NOT_STICKY
    }

    private var shown: Notification? = null
    private var number = PLAIN
    private fun inFront(n: Notification) = ServiceCompat.startForeground(this, number, n, if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0)

    private suspend fun nap() {
        val e = withTimeoutOrNull(5_000) { graph.ready() } ?: return
        val id = Morning.now.value ?: return
        if (e.wakes.nap(id, 5, Morning.clock())) { Morning.now.value = null; Timers.plan(this, e) } else runCatching { Morning.page(this, Morning.COME).send() } // that was often enough: the page says so
    }

    /** The phone was restarted and nobody has unlocked it yet: three plain rounds, or until somebody says that they are awake. */
    private suspend fun dark() {
        val k = Morning.Known(this)
        if (k.next == 0L || k.round >= Wakes.ROUNDS) return
        k.round++
        ring(WakeKind.CALL, k.round, null)
        delay(Wakes.RING)
        if (k.round < Wakes.ROUNDS) Morning.set(this, Morning.clock() + Wakes.PAUSE)
    }

    private suspend fun morning() {
        // Slow phones need a while to open the chats. Who wants to be woken hears something meanwhile.
        val e = withTimeoutOrNull(SLOW) { graph.ready() } ?: run { ring(WakeKind.CALL, 1, null); withTimeoutOrNull(Wakes.RING) { graph.ready() }.also { hush() } } ?: return
        if (e.me.value == null) return
        while (true) {
            val at = Morning.clock()
            val due = e.wakes.due(at).firstOrNull() ?: break
            val w = e.wakes.ringing(due.id, at) ?: break
            val k = Morning.Known(this)
            if (k.up != 0L && k.up == due.next) { k.up = 0; e.wakes.awake(w.id, at); continue } // said before the phone was unlocked
            Morning.now.value = w.id
            val (who, words) = Morning.words(e, w)
            shown = note(w, who, words).also { startIt(it) }
            val voice = MorningVoice.tape(e, w)
            ring(w.kind, w.round, voice?.let { f -> { ChannelSource { e.media.seek(f) } } }, e.wakes.more(w.id).alone)
            withTimeoutOrNull(Wakes.RING) { e.dao.wakeFlow(w.id).first { it == null || it.gone || it.step != Step.RINGS || it.yes != Yes.YES } }
            hush()
            val then = e.tx { wake(w.id) }
            if (then == null || then.gone) Morning.now.value = null
            e.kick() // whoever counts on it hears it now
        }
        Timers.plan(this, e)
        // It goes on being said, without a sound, until the next round.
        val left = Morning.now.value?.let { id -> e.tx { wake(id) } }
        if (left != null && left.step == Step.RINGS) graph.notifier.post(Morning.TAG, graph.notifier.plain(Morning.CHANNEL, "Rings again at ${time(left.next)}").setSilent(true).setContentIntent(Morning.page(this, Morning.LOOK)).setDeleteIntent(Rings.act(this, Rings.WAKE_WIPED, left.id, left.slot)).setVisibility(NotificationCompat.VISIBILITY_PUBLIC))
        else if (left?.state == Woken.MISSED || left?.state == Woken.OFF) { Morning.now.value = null; graph.notifier.cancel(Morning.TAG) }
    }

    /** Android opens the page over a sleeping screen only for a notification that is new, never for one that changes. So each ringing comes under another number; the one before goes. */
    private fun startIt(n: Notification) { graph.notifier.cancel(Morning.TAG); val was = number; number = if (was == RINGS) RINGS + 1 else RINGS; runCatching { inFront(n) }.onFailure { number = was } }
    private fun time(at: Long) = android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(at))

    private fun ring(kind: Int, round: Int, voice: (() -> android.media.MediaDataSource)?, alone: Boolean = false) {
        hush(); MorningVoice.hush()
        // Somebody who is on the phone is not asleep: the phone only trembles.
        val talks = getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL
        sound = Morning.loud(this).also { x -> runCatching { x.start(kind, round, voice, talks, alone) } }
    }
    private fun hush() { sound?.let { runCatching { it.stop() } }; sound = null }

    private fun plain(locked: Boolean): Notification = NotificationCompat.Builder(this, Morning.CHANNEL).setSmallIcon(R.drawable.mark).setContentTitle("Wake-up").setCategory(NotificationCompat.CATEGORY_ALARM)
        .setPriority(NotificationCompat.PRIORITY_MAX).setOngoing(true).setVisibility(NotificationCompat.VISIBILITY_PUBLIC).setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .apply { if (locked) setContentText("Unlock the phone to see who wakes you").addAction(NotificationCompat.Action.Builder(0, "I am awake", Morning.tell(this@MorningService, Morning.UP)).build()) }.build()

    private fun note(w: WakeUp, who: String?, words: String): Notification = graph.notifier.plain(Morning.CHANNEL, if (who == null) "Time to wake up" else "$who wakes you").setContentText(words.ifEmpty { minuteWords(this, w.minute) })
        .setCategory(NotificationCompat.CATEGORY_ALARM).setPriority(NotificationCompat.PRIORITY_MAX).setOngoing(true).setAutoCancel(false).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE).setContentIntent(Morning.page(this, Morning.LOOK)).setDeleteIntent(Rings.act(this, Rings.WAKE_WIPED, w.id, w.slot)).apply { if (Morning.seen) setSilent(true) else setFullScreenIntent(Morning.page(this@MorningService), true) }
        .addAction(NotificationCompat.Action.Builder(R.drawable.ic_check, "I am coming", Morning.page(this, Morning.COME)).build())
        .addAction(NotificationCompat.Action.Builder(R.drawable.ic_schedule, "In 5 minutes", Morning.tell(this, Morning.NAP)).build()).build()

    private fun end() { hush(); shown = null; ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE); held?.let { if (it.isHeld) it.release() }; stopSelf() }
    override fun onDestroy() { hush(); scope.cancel(); held?.let { if (it.isHeld) it.release() }; super.onDestroy() }

    companion object {
        internal const val PLAIN = 78; private const val RINGS = 79 // and 80
        private const val SLOW = 9_000L
        fun ring(c: Context) {
            try { ContextCompat.startForegroundService(c, Intent(c, MorningService::class.java)) }
            catch (_: Exception) { // Android lets no service begin now, for its alarm was not an exact one: then the notification has to do it
                if (Morning.unlocked(c)) { Morning.channel(c); c.graph.notifier.post(Morning.TAG, c.graph.notifier.plain(Morning.CHANNEL, "Time to wake up").setCategory(NotificationCompat.CATEGORY_ALARM).setPriority(NotificationCompat.PRIORITY_MAX).setContentIntent(Morning.page(c)).setFullScreenIntent(Morning.page(c), true)) }
            }
        }
    }
}
