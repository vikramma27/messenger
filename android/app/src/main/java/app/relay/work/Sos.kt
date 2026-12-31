package app.relay.work

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.BatteryManager
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import app.relay.R
import app.relay.calls.CallBack
import app.relay.core.Bond
import app.relay.core.Engine
import app.relay.core.Message
import app.relay.core.Place
import app.relay.core.Preview
import app.relay.core.SendState
import app.relay.core.SosMark
import app.relay.core.SosRun
import app.relay.core.SosSetup
import app.relay.core.memory
import app.relay.core.sos
import app.relay.graph
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Date

/**
 * The silent SOS on this phone: the ways in (tile, widget, volume key) all end in [press]. Everything that runs is in the book of the engine
 * ([app.relay.core.Soses]); what is shown follows that book, so it is right again after Android ended the app.
 */
object Sos {
    /** Somebody else's SOS: loud, and a channel of its own, so that Android can let it through where nothing else may ring. */
    const val CHANNEL = "sos"
    /** This person's own: without a sound and without coming down over the screen. */
    const val OWN = "sos.own"
    internal const val TAG = "sos-run"
    internal fun tag(chat: String) = "sos-$chat"
    /** How often a real one rings again while nobody has looked, and after how long. */
    private const val AGAIN = 3
    internal var pause = 20_000L
    /** So long after the press the phone of whoever pressed stays silent for calls and answers, unless they are safe before. */
    private const val HUSH = 12 * Engine.HOUR

    /** What is prepared and what runs, for the ways in, which have no time to ask. Null: not known yet. */
    val setup = MutableStateFlow<SosSetup?>(null)
    val now = MutableStateFlow<SosRun?>(null)
    /** How many of the chosen people have it by now. */
    val reached = MutableStateFlow(0)
    val ready get() = !setup.value?.people.isNullOrEmpty()

    /** A real SOS of this person runs: a phone that rings now could betray them. */
    fun hushed(c: Context) = now.value.let { it != null && it.out && !it.test && c.graph.engine.now() - it.at < HUSH }

    fun channels(c: Context) {
        val m = c.getSystemService(NotificationManager::class.java)
        if (m.getNotificationChannel(CHANNEL) == null) m.createNotificationChannel(NotificationChannel(CHANNEL, "SOS from others", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Somebody who chose you calls for help"; lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            enableVibration(true); vibrationPattern = longArrayOf(0, 900, 300, 900, 300, 900, 300, 300, 200, 300, 200, 300, 200, 900, 300, 900, 300, 900)
        })
        if (m.getNotificationChannel(OWN) == null) m.createNotificationChannel(NotificationChannel(OWN, "Your own SOS", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Whether it was sent, without a sound"; lockscreenVisibility = Notification.VISIBILITY_PUBLIC; setSound(null, null); enableVibration(false); setShowBadge(false)
        })
    }

    // ---- the phone of whoever presses

    /** Follows the book: shows what runs, sends when the time has come, and fetches the place. */
    fun start(c: Context, e: Engine) {
        channels(c)
        c.graph.scope.launch { e.sos.setupFlow().collect { setup.value = it; SosWidget.refresh(c); SosTile.refresh(c) } }
        c.graph.scope.launch {
            e.ready.first { it }
            e.sos.runFlow().collectLatest { r ->
                now.value = r; reached.value = 0
                SosWidget.refresh(c); SosTile.refresh(c)
                if (r == null || r.step == SosRun.OVER || e.now() - r.at > Engine.DAY && r.out) { c.graph.notifier.cancel(TAG); PlaceService.await(c, false); if (r != null) endPlaces(c, r); return@collectLatest }
                if (r.counts) {
                    show(c, r)
                    while (e.now() < r.due) delay((r.due - e.now()).coerceIn(20, 500))
                    c.graph.scope.launch { go(c, e) } // not in here: what it writes down ends this turn
                    return@collectLatest
                }
                if (r.place && !r.elsewhere && r.places.isEmpty() && e.now() - r.at < Engine.HOUR) c.graph.scope.launch { place(c, e, r.id) } else if (r.live == 0 || r.elsewhere || !r.place) PlaceService.await(c, false)
                if (r.sent.isEmpty()) { show(c, r); return@collectLatest }
                combine(r.sent.values.map { e.dao.messageFlow(it) }) { all -> all.count { x -> x?.message?.state.let { it == SendState.SENT || it == SendState.DELIVERED || it == SendState.READ } } }.distinctUntilChanged().collect { n ->
                    if (n > 0 && felt != r.id && e.now() - r.at < 10 * 60_000) { felt = r.id; if (!r.elsewhere) tremble(c, 2) }
                    reached.value = n; show(c, r, n)
                }
            }
        }
    }
    /** The SOS whose "sent" was felt already. */
    private var felt = ""

    /** Pressed, wherever that was. False: nobody is chosen, so nothing can go out and the setup should open. */
    suspend fun press(c: Context, test: Boolean = false): Boolean {
        val e = c.graph.ready()
        if (e.me.value == null) return false
        channels(c)
        val (r, began) = try { e.sos.press(test, low(c)) } catch (x: IllegalStateException) { if (x is kotlinx.coroutines.CancellationException) throw x; return false }
        if (!began) return true
        tremble(c, 1)
        c.graph.delivery.hold(60_000)
        if (r.place) PlaceService.await(c, true) // from the press on: a moment later Android may no longer allow it
        Timers.plan(c, e) // should Android put the app to sleep within the ten seconds
        return true
    }

    /** Sends what is due; also from the alarm. */
    suspend fun go(c: Context, e: Engine) {
        if (e.me.value == null) return
        val r = e.sos.due { words(c, it) } ?: return
        if (!r.out) return
        c.graph.delivery.hold(60_000)
        e.upkeep(); e.kick()
        if (r.sent.isEmpty()) return
        Timers.later(c) // without a network it goes when there is one, also when Android has ended the app by then
    }

    suspend fun takeBack(c: Context) { val e = c.graph.ready(); if (e.sos.takeBack()) { tremble(c, 1); PlaceService.await(c, false); Timers.plan(c, e) } }

    /** It is over for everybody; the live place stops as well, see [start]. */
    suspend fun safe(c: Context): Boolean { val e = c.graph.ready(); val r = e.sos.safe(SAFE) ?: return false; endPlaces(c, r); c.graph.delivery.hold(20_000); e.kick(); return true }

    private suspend fun endPlaces(c: Context, r: SosRun) = r.places.values.filter { it in PlaceService.shares.value }.forEach { PlaceService.stop(c, it) }

    private val turn = Mutex()
    /** The place follows the words. A rough one is worth more than none; a better one takes its place. */
    private suspend fun place(c: Context, e: Engine, id: String) = turn.withLock {
        suspend fun wanted() = e.sos.run()?.let { it.id == id && it.out && it.places.isEmpty() } == true
        while (wanted() && e.now() - (now.value?.at ?: 0) < Engine.HOUR) {
            val l = PlaceService.last(c) ?: PlaceService.once(c)
            if (l == null) { if (!PlaceService.allowed(c)) { PlaceService.await(c, false); return@withLock }; delay(15_000); continue }
            val r = e.sos.run()?.takeIf { it.id == id } ?: return@withLock
            val until = if (r.live > 0) e.now() + r.live * 60_000L else 0L
            val x = e.sos.place(Place(l.latitude, l.longitude, l.accuracy, until = until)) ?: return@withLock
            e.kick()
            if (until > 0) PlaceService.share(c, x.places.values.associateWith { until })
            else if (l.accuracy > 60 || System.currentTimeMillis() - l.time > 60_000) { delay(8_000); PlaceService.once(c)?.let { e.sos.closer(it.latitude, it.longitude, it.accuracy) } }
        }
        PlaceService.await(c, false)
    }

    /** The battery is nearly empty: a live place would take the rest of it. */
    internal fun low(c: Context): Boolean {
        val b = c.getSystemService(BatteryManager::class.java) ?: return false
        return !b.isCharging && b.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) in 1..15
    }

    /** Hardly to be heard, only to be felt in the hand. As an alarm, for Android lets nothing else tremble from an app that is not open. */
    private fun tremble(c: Context, times: Int) {
        val v = c.getSystemService(Vibrator::class.java) ?: return
        val e = if (times == 1) VibrationEffect.createOneShot(40, 90) else VibrationEffect.createWaveform(longArrayOf(0, 40, 120, 40), intArrayOf(0, 90, 0, 90), -1)
        runCatching { if (Build.VERSION.SDK_INT >= 33) v.vibrate(e, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM)) else @Suppress("DEPRECATION") v.vibrate(e, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()) }
    }

    const val SAFE = "I am safe."
    const val HELP = "I need help."
    /** The message itself. It has to be understood without this app knowing what it is: an older one shows only these words. */
    internal fun words(c: Context, r: SosRun): String {
        val at = DateFormat.getTimeFormat(c).format(Date(r.at)); val own = r.words.ifEmpty { HELP }
        return if (r.test) "TEST, NOT AN EMERGENCY. This is how my SOS would look:\n\n$own\n\nPressed at $at."
        else "SOS\n\n$own\n\nPressed at $at.${if (r.place) " My place follows if my phone can find it." else ""} If I am in danger, call the emergency number: 112."
    }

    /** What the quiet note, the widget and the tile say. Never a name: it can be read on a locked phone. */
    internal fun says(r: SosRun, n: Int): Pair<String, String> = when {
        r.counts -> (if (r.test) "The test goes out in ten seconds" else "Goes out in ten seconds") to "Take it back if it was a mistake"
        r.sent.isEmpty() -> "Not sent" to "None of the people you chose can be reached any more"
        n == 0 -> "Not sent yet" to "Goes out by itself as soon as there is a network"
        else -> (if (r.test) "Test sent" else "Sent") + (if (n < r.sent.size) " to $n of ${r.sent.size}" else "") to if (r.test) "Only a test" else "Say when you are safe"
    }

    private fun show(c: Context, r: SosRun, n: Int = 0) {
        val s = c.graph.notifier; val (title, text) = says(r, n)
        if (r.test && r.out && c.graph.engine.now() - r.at > 10 * 60_000) return s.cancel(TAG)
        val b = s.plain(OWN, title, R.drawable.ic_check_circle).setContentText(text)
            .setOngoing(r.counts).setAutoCancel(false).setOnlyAlertOnce(true).setSilent(true).setShowWhen(false).setVisibility(NotificationCompat.VISIBILITY_PUBLIC).setContentIntent(s.open("sos"))
        if (r.counts) b.addAction(NotificationCompat.Action.Builder(R.drawable.ic_undo, "Take it back", order(c, SosReceiver.BACK)).build())
        else if (!r.test) b.addAction(NotificationCompat.Action.Builder(R.drawable.ic_check, "I am safe", s.open("sos/safe")).build()) // through the lock of the phone: whoever took it could say so otherwise
        if (r.test && r.out) b.setTimeoutAfter(10 * 60_000)
        s.show(TAG, b)
    }

    internal fun order(c: Context, what: String): PendingIntent = PendingIntent.getBroadcast(c, what.hashCode(), Intent(c, SosReceiver::class.java).setAction(what), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    // ---- the phone of whoever is called

    /** A message came. True: it is told here, and not as a message. */
    suspend fun heard(c: Context, e: Engine, m: Message): Boolean {
        val s = m.memory()?.sos() ?: return false
        if (m.mine || e.sos.muted(m.chat) || e.tx { contact(m.chat)?.bond } != Bond.FRIEND) return false
        val h = e.sos.heard(m.chat)?.takeIf { it.id == s.id } ?: return false
        if (s.kind == SosMark.SAFE) { c.graph.notifier.cancel(tag(m.chat)); if (h.guid.isEmpty()) return false; tell(c, e, m.chat, safe = true); return true }
        if (h.safe > 0) return false
        channels(c); tell(c, e, m.chat)
        if (!h.test) c.graph.scope.launch { repeat(AGAIN) { delay(pause); val x = e.sos.heard(m.chat); if (x?.id != s.id || x.looked || x.safe > 0 || !stands(c, m.chat)) return@launch; tell(c, e, m.chat) } }
        return true
    }

    private fun stands(c: Context, chat: String) = runCatching { c.getSystemService(NotificationManager::class.java).activeNotifications.any { it.tag == tag(chat) } }.getOrDefault(false)

    private suspend fun tell(c: Context, e: Engine, chat: String, safe: Boolean = false, quiet: Boolean = false) {
        val h = e.sos.heard(chat) ?: return; val n = c.graph.notifier
        val (who, row) = e.tx { contact(chat) to chat(chat) }; if (who == null) return
        val s = e.settings.value; val hidden = row?.locked == true; val nameless = hidden || s.preview == Preview.NOTHING; val name = if (nameless) "Your contact" else who.shown
        val at = DateFormat.getTimeFormat(c).format(Date(h.at)); val page = if (hidden) "home" else "sos/$chat"
        if (safe) return n.show(tag(chat), n.base(Notifier.QUIET, "$name is safe", if (nameless) "" else "The SOS is over", open = page, shown = "Somebody is safe", sign = R.drawable.ic_check_circle).apply { if (quiet) setSilent(true); with(n) { if (!nameless) like(e, who.id, who.avatar) } })
        val b = n.base(CHANNEL, if (h.test) "Test: SOS from $name" else "SOS from $name", if (h.test) "Only a test, nobody is in danger" else "Pressed at $at. Open it: words, place, and call", open = page, shown = if (h.test) "Test of an SOS" else "Somebody calls for help", sign = R.drawable.ic_error)
            .setCategory(NotificationCompat.CATEGORY_ALARM).setPriority(NotificationCompat.PRIORITY_MAX).setAutoCancel(false)
        with(n) { if (!nameless) (b as Woven).like(e, who.id, who.avatar) }
        if (!nameless && !h.test) b.addAction(NotificationCompat.Action.Builder(R.drawable.ic_call, "Call", PendingIntent.getActivity(c, tag(chat).hashCode(), CallBack.intent(c, chat, false), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build())
        if (quiet) b.setSilent(true)
        n.show(tag(chat), b)
    }

    /** The chat was hidden while its SOS stood there: it stays, without the name. */
    suspend fun unnamed(c: Context, e: Engine, chat: String) { if (stands(c, chat)) e.sos.heard(chat)?.let { tell(c, e, chat, safe = it.safe > 0, quiet = true) } }

    /** After the phone started again Android has forgotten the notifications: what nobody has looked at yet stands there again. */
    suspend fun restore(c: Context, e: Engine) = e.sos.everyHeard().filterValues { !it.looked && !it.test && it.safe == 0L && it.guid.isNotEmpty() && e.now() - it.came < Engine.DAY }.keys.forEach { if (!e.sos.muted(it)) { channels(c); tell(c, e, it, quiet = true) } }

    /** Its page is open. */
    suspend fun look(c: Context, e: Engine, chat: String) { e.sos.look(chat); c.graph.notifier.cancel(tag(chat)) }
}

/** Presses on the widget and in the quiet note. Not open to other apps: none of them can send an SOS. */
class SosReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val done = goAsync()
        // The press goes on also when the chats open slower than Android gives time here.
        val work = c.graph.scope.launch { when (i.action) { PRESS -> Sos.press(c); BACK -> Sos.takeBack(c) } }
        c.graph.scope.launch { try { withTimeoutOrNull(8_500) { work.join() } } finally { done.finish() } }
    }
    companion object { const val PRESS = "app.relay.SOS_PRESS"; const val BACK = "app.relay.SOS_BACK" }
}
