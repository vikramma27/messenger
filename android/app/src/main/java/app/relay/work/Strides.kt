package app.relay.work

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat
import app.relay.Graph
import app.relay.core.Engine
import app.relay.core.StepLook
import app.relay.core.Offers
import app.relay.core.Recorded
import app.relay.core.Walk
import app.relay.graph
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** What the step counter of a phone says. [count] since the phone started, [last]: when the last step was, on the clock since that start; 0 when it does not say. */
class Counted(val count: Long, val last: Long = 0)

/** The step counter of the phone; tests and the installer for the try-outs put their own here, for a virtual phone has none. */
interface StepSource {
    val there: Boolean
    /** Says the count now and at every further step, as long as somebody listens. */
    fun counts(): Flow<Counted>
    /** Keeps the counter awake as long as somebody listens, and says nothing. Android lets it count for sure only then. */
    fun hold(): Flow<Unit> = emptyFlow()
    fun up(): Long = SystemClock.elapsedRealtime()
    fun boot(c: Context): Int = Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT, 0)
}

/**
 * What writes the steps down on the phone while the app is closed, or null in a build without it. It is the recorder of Google's services that lie on the
 * phone, the same for every app that asks: no account, no location, and what it writes stays on the phone.
 */
interface StepRecorder {
    /** What it has written down since [from]; null: it is not there, or does not answer. From the first time on it writes. Both by the clock of the phone. */
    suspend fun read(from: Long, to: Long): List<Recorded>?
    suspend fun end()
}

/** The chip counts by itself, also while the app is closed: this only asks it for the number. No location. */
class PhoneSteps(c: Context) : StepSource {
    private val all = c.getSystemService(SensorManager::class.java)
    private val sensor: Sensor? by lazy { all?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) }
    override val there get() = sensor != null
    override fun counts(): Flow<Counted> = hear(0).conflate()
    /** The chip collects what it has to say for ten minutes and wakes nobody for it. */
    override fun hold(): Flow<Unit> = hear(600_000_000).conflate().map { }
    private fun hear(late: Int): Flow<Counted> = callbackFlow {
        val hears = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) { trySend(Counted(e.values[0].toLong(), e.timestamp / 1_000_000)) }
            override fun onAccuracyChanged(s: Sensor?, n: Int) = Unit
        }
        val on = sensor?.let { s -> runCatching { all!!.registerListener(hears, s, SensorManager.SENSOR_DELAY_NORMAL, late, Handler(Looper.getMainLooper())) }.getOrDefault(false) } == true
        if (!on) close()
        awaitClose { all?.unregisterListener(hears) }
    }
}

/**
 * Looks at the step counter now and then and lets [app.relay.core.Walks] write down what it says: at the end of every quarter of an hour while the
 * phone is awake anyway, when the app is opened, with the regular check, after a restart and when the clock or the place changes. Nothing wakes the
 * phone. As long as the app is in memory it stays registered with the counter, as Android asks of everybody who counts. For the time in which it is
 * not, and against steps nobody made, the recorder of the phone is asked too: where it has written, its number stands.
 */
class Strides(private val g: Graph, var source: StepSource = PhoneSteps(g.app), var recorder: StepRecorder? = googleRecorder(g.app)) {
    private val app = g.app
    private val turn = Mutex()
    /** The page of the walk is on screen: its numbers follow every step. */
    val watched = MutableStateFlow(0)

    val there get() = source.there
    fun allowed() = Build.VERSION.SDK_INT < 29 || ContextCompat.checkSelfPermission(app, PERMISSION) == PackageManager.PERMISSION_GRANTED

    private fun Counted.look(e: Engine) = source.up().let { up -> StepLook(count, up, e.now(), source.boot(app), java.time.ZoneId.systemDefault().id, last.takeIf { it in 1..up } ?: 0) }
    /** Some phones give an app that rests in the background no number. Then the next look knows it. */
    private suspend fun ask(): Counted? = if (!there || !allowed()) null else withTimeoutOrNull(PATIENCE) { source.counts().first() }

    /** What the recorder has, by the clock of the app. It gets its own time and no more: without an answer the counter alone counts. */
    private suspend fun recorded(e: Engine): List<Recorded>? {
        val r = recorder ?: return null; if (!there || !allowed()) return null
        val from = e.walks.asks(); val ahead = e.now() - System.currentTimeMillis()
        return withTimeoutOrNull(PATIENCE) { r.read(from - ahead, e.now() - ahead) }?.map { it.copy(from = it.from + ahead, to = it.to + ahead) }
    }

    suspend fun look(e: Engine) = turn.withLock { if (e.walks.plan().on) { val more = recorded(e); ask()?.let { e.walks.note(it.look(e), more) } } }

    /** The person has turned it on, and Android allows it. */
    suspend fun begin(e: Engine) { turn.withLock { e.walks.begin(ask()?.look(e)); recorded(e) }; e.offers.done(Offers.WALK); next() }
    suspend fun end(e: Engine, forget: Boolean) { turn.withLock { if (!forget) ask()?.let { e.walks.note(it.look(e)) }; e.walks.end(forget) }; withTimeoutOrNull(PATIENCE) { recorder?.end() }; app.getSystemService(AlarmManager::class.java).cancel(ring()) }

    fun start(e: Engine) {
        val on = e.walks.plan.map { it.on }.distinctUntilChanged()
        g.scope.launch { combine(on, g.visible, watched) { o, v, w -> Triple(o, v, v && w > 0) }.distinctUntilChanged().collectLatest { (o, v, w) ->
            if (!o) return@collectLatest
            next()
            if (w) { look(e); follow(e) } else if (v) look(e)
        } }
        // Allowed or not is looked at again whenever the app comes to the front.
        g.scope.launch { combine(on, g.visible) { o, _ -> o && there && allowed() }.distinctUntilChanged().collectLatest { if (it) source.hold().collect { } } }
    }
    private suspend fun follow(e: Engine) = coroutineScope {
        if (there && allowed()) source.counts().collect { x -> turn.withLock { e.walks.note(x.look(e)) }; delay(EACH) } // several steps at a time
    }

    private fun ring() = PendingIntent.getBroadcast(app, 0, Intent(app, StepReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    /** The next look: just after the quarter of an hour is over, so that its steps are its own. This alarm does not wake a phone that sleeps; it waits until something else does. */
    fun next() {
        val now = System.currentTimeMillis(); val wait = Walk.QUARTER - now % Walk.QUARTER + 2_000
        runCatching { app.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + wait, ring()) }
    }

    companion object {
        const val PERMISSION = Manifest.permission.ACTIVITY_RECOGNITION
        private const val PATIENCE = 3_000L
        private const val EACH = 2_000L
    }
}

/** A quarter of an hour is over. */
class StepReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val done = goAsync(); val g = c.graph
        g.scope.launch { try { withTimeoutOrNull(8_000) { val e = g.ready(); if (e.walks.plan().on) { g.strides.next(); g.strides.look(e) } } } finally { done.finish() } }
    }
}
