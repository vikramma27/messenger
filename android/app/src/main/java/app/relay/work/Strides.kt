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
    fun up(): Long = SystemClock.elapsedRealtime()
    fun boot(c: Context): Int = Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT, 0)
}

/** The chip counts by itself, also while the app is closed: this only asks it for the number. No location, no Google. */
class PhoneSteps(c: Context) : StepSource {
    private val all = c.getSystemService(SensorManager::class.java)
    private val sensor: Sensor? by lazy { all?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) }
    override val there get() = sensor != null
    override fun counts(): Flow<Counted> = callbackFlow {
        val hears = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) { trySend(Counted(e.values[0].toLong(), e.timestamp / 1_000_000)) }
            override fun onAccuracyChanged(s: Sensor?, n: Int) = Unit
        }
        val on = sensor?.let { s -> runCatching { all!!.registerListener(hears, s, SensorManager.SENSOR_DELAY_NORMAL, 0, Handler(Looper.getMainLooper())) }.getOrDefault(false) } == true
        if (!on) close()
        awaitClose { all?.unregisterListener(hears) }
    }.conflate()
}

/**
 * Looks at the step counter now and then and lets [app.relay.core.Walks] write down what it says: at the end of every quarter of an hour while the
 * phone is awake anyway, when the app is opened, with the regular check, after a restart and when the clock or the place changes. Nothing runs in
 * between and nothing wakes the phone. Whatever lies between two looks is not lost, for the chip goes on counting.
 */
class Strides(private val g: Graph, var source: StepSource = PhoneSteps(g.app)) {
    private val app = g.app
    private val turn = Mutex()
    /** The page of the walk is on screen: its numbers follow every step. */
    val watched = MutableStateFlow(0)

    val there get() = source.there
    fun allowed() = Build.VERSION.SDK_INT < 29 || ContextCompat.checkSelfPermission(app, PERMISSION) == PackageManager.PERMISSION_GRANTED

    private fun Counted.look(e: Engine) = source.up().let { up -> StepLook(count, up, e.now(), source.boot(app), java.time.ZoneId.systemDefault().id, last.takeIf { it in 1..up } ?: 0) }
    /** Some phones give an app that rests in the background no number. Then the next look knows it. */
    private suspend fun ask(): Counted? = if (!there || !allowed()) null else withTimeoutOrNull(PATIENCE) { source.counts().first() }

    suspend fun look(e: Engine) = turn.withLock { if (e.walks.plan().on) ask()?.let { e.walks.note(it.look(e)) } }

    /** The person has turned it on, and Android allows it. */
    suspend fun begin(e: Engine) { turn.withLock { e.walks.begin(ask()?.look(e)) }; e.offers.done(Offers.WALK); next() }
    suspend fun end(e: Engine, forget: Boolean) { turn.withLock { if (!forget) ask()?.let { e.walks.note(it.look(e)) }; e.walks.end(forget) }; app.getSystemService(AlarmManager::class.java).cancel(ring()) }

    fun start(e: Engine) {
        val on = e.walks.plan.map { it.on }.distinctUntilChanged()
        g.scope.launch { combine(on, g.visible, watched) { o, v, w -> Triple(o, v, v && w > 0) }.distinctUntilChanged().collectLatest { (o, v, w) ->
            if (!o) return@collectLatest
            next()
            if (w) follow(e) else if (v) look(e)
        } }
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
