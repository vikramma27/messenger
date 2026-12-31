package app.relay.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan
import kotlinx.serialization.Serializable

/** For which place the sun is worked out. Kept on this person's phones only, and only to a tenth of a degree, about ten kilometres. [auto]: where this phone is; else the city [name]. */
@Serializable
data class SunPlace(val lat: Double, val lon: Double, val name: String = "", val auto: Boolean = false) {
    fun coarse() = copy(lat = (lat * 10).roundToInt() / 10.0, lon = (lon * 10).roundToInt() / 10.0)
    val sound get() = lat in -90.0..90.0 && lon in -180.0..180.0 // false for what is no number
}

/** When the sun rises and sets, worked out on the phone with the usual equations of its path (Meeus, low accuracy: within a minute or two below the polar circles). */
object Sun {
    /** The upper edge of the sun at the horizon, lifted by the air. */
    private const val EDGE = -0.833
    private const val DAY = 86_400_000L
    private const val HOUR = 3_600_000L

    /** On a day at a place. [rise] or [set] null: it does not that day, for it stays up ([up]) or down. */
    class Day(val rise: Long?, val set: Long?, val up: Boolean)

    private fun rad(x: Double) = Math.toRadians(x)

    /** Its height over the equator in radians, and by how many minutes a sundial is ahead of the clock. */
    private fun path(ms: Double): Pair<Double, Double> {
        val t = (ms / DAY + 2440587.5 - 2451545.0) / 36525
        val l = (280.46646 + t * (36000.76983 + t * 0.0003032)) % 360; val m = 357.52911 + t * (35999.05029 - 0.0001537 * t); val e = 0.016708634 - t * (0.000042037 + 0.0000001267 * t)
        val c = sin(rad(m)) * (1.914602 - t * (0.004817 + 0.000014 * t)) + sin(rad(2 * m)) * (0.019993 - 0.000101 * t) + sin(rad(3 * m)) * 0.000289
        val om = 125.04 - 1934.136 * t; val seen = l + c - 0.00569 - 0.00478 * sin(rad(om))
        val tilt = 23 + (26 + (21.448 - t * (46.815 + t * (0.00059 - t * 0.001813))) / 60) / 60 + 0.00256 * cos(rad(om))
        val y = tan(rad(tilt / 2)).let { it * it }
        val ahead = 4 * Math.toDegrees(y * sin(2 * rad(l)) - 2 * e * sin(rad(m)) + 4 * e * y * sin(rad(m)) * cos(2 * rad(l)) - 0.5 * y * y * sin(4 * rad(l)) - 1.25 * e * e * sin(2 * rad(m)))
        return asin(sin(rad(tilt)) * sin(rad(seen))) to ahead
    }

    /** The day of the sun around [noon], noon by the mean sun of that place. */
    private fun around(noon: Long, lat: Double): Day {
        val la = lat.coerceIn(-89.9, 89.9); var up = false
        fun edge(side: Int): Long? {
            var t = noon.toDouble()
            repeat(5) {
                val (high, ahead) = path(t)
                val x = (sin(rad(EDGE)) - sin(rad(la)) * sin(high)) / (cos(rad(la)) * cos(high))
                if (abs(x) > 1) { up = x < -1; return null }
                t = noon - ahead * 60_000 + side * Math.toDegrees(acos(x)) * 240_000
            }
            return t.toLong()
        }
        return Day(edge(-1), edge(1), up)
    }

    /**
     * The sun on [day] of the clock in [zone]. Null: the place lies in another part of the world than that clock, so its sun says nothing about the morning here.
     */
    fun on(day: LocalDate, zone: ZoneId, p: SunPlace): Day? {
        if (!p.sound) return null
        val here = day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val noon = (-1L..1L).map { day.toEpochDay().plus(it) * DAY + DAY / 2 - (p.lon * 240_000).toLong() }.minBy { abs(it - here) }
        return if (abs(noon - here) > 4 * HOUR) null else around(noon, p.lat)
    }

    /** The minute of the clock at which it rises ([morning]) or sets on that day, never earlier than [Nears.DAWN] and never after midnight. Null: not that day, or not here. */
    fun minute(morning: Boolean, day: Long, zone: ZoneId, p: SunPlace): Int? {
        val d = LocalDate.ofEpochDay(day); val at = on(d, zone, p)?.let { if (morning) it.rise else it.set } ?: return null
        val z = Instant.ofEpochMilli(at + 30_000).atZone(zone); val m = z.hour * 60 + z.minute + (z.toLocalDate().toEpochDay() - day).toInt() * 1440
        return if (morning) m.coerceIn(Nears.DAWN, 1439) else m.coerceIn(0, 1439)
    }
}
