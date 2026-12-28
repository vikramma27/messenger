package app.relay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.relay.core.Engine
import app.relay.core.Quarters
import app.relay.core.Walk
import app.relay.core.WalkDay
import app.relay.work.Counted
import app.relay.work.StepSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/** A step counter made of nothing: a virtual phone and the tests have none. */
class Pretended(count: Long = 1_000) : StepSource {
    private val now = MutableStateFlow(Counted(count))
    override val there = true
    override fun counts(): Flow<Counted> = now
    fun walk(n: Long) { now.value = Counted(now.value.count + n) }
}

/** The days of nobody: the way to work, a round at noon, an evening walk, long Sundays, and now and then a day of which nothing is known. */
object Invented {
    fun day(d: LocalDate, until: Int = Quarters.MANY): Quarters = Quarters().also { x ->
        val n = d.toEpochDay(); if (n % 17 == 5L) return@also
        fun some(q: Int, most: Int) = ((n * 7_919 + q * 104_729) % 1_009).toInt() * most / 1_009
        for (q in 0 until until.coerceIn(0, Quarters.MANY)) {
            val hour = (q / 4 + Walk.DAWN) % 24
            val steps = when {
                d.dayOfWeek == DayOfWeek.SUNDAY && hour in 10..12 -> 900 + some(q, 600)
                d.dayOfWeek != DayOfWeek.SUNDAY && (q in 10..12 || q in 50..52) -> 700 + some(q, 700)
                hour == 12 -> 120 + some(q, 300)
                hour in 18..19 && n % 3 != 0L -> 500 + some(q, 1_000)
                hour in 8..21 -> if (some(q, 10) > 5) some(q, 160) else 0
                hour == 23 && n % 5 == 0L -> 90
                else -> 0
            }
            x.add(q, steps, steps * 60 / 105, false)
        }
    }

    /** The last [days] days up to this quarter of an hour. */
    suspend fun fill(e: Engine, days: Int) {
        val slot = Walk.slot(e.now(), ZoneId.systemDefault()); val today = Math.floorDiv(slot, Quarters.MANY.toLong())
        e.walks.change { it.copy(on = true, since = e.now() - days * 86_400_000L, asked = true) }
        e.tx { for (d in today - days + 1..today) put(WalkDay(d, day(LocalDate.ofEpochDay(d), if (d == today) Math.floorMod(slot, Quarters.MANY.toLong()).toInt() + 1 else Quarters.MANY).bytes())) }
    }
}

/**
 * Only in the second app for the try-outs: gives it a step counter that is moved from outside ([walk] steps more), and [days] invented days.
 * See scripts/device/walk.py.
 */
class Walked : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val g = c.graph; val done = goAsync(); val days = i.getIntExtra("days", 0).coerceIn(0, 800); val walk = i.getIntExtra("walk", 0).coerceIn(0, 100_000)
        val source = g.strides.source as? Pretended ?: Pretended().also { g.strides.source = it }
        g.scope.launch {
            try {
                val e = g.ready(); if (days > 0) Invented.fill(e, days)
                if (walk > 0) { source.walk(walk.toLong()); g.strides.look(e) }
                done.resultData = "pretended $days days, $walk steps"
            } finally { done.finish() }
        }
    }
}
