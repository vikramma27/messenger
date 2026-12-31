package app.relay.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Sunrise and sunset against the times that the US Naval Observatory publishes, and what a greeting does with them. */
@RunWith(RobolectricTestRunner::class)
class SunTest {
    private fun say(ms: Long?, zone: String) = ms?.let { Instant.ofEpochMilli(it).atZone(ZoneId.of(zone)).let { z -> z.hour * 60 + z.minute + z.second / 60.0 } }
    private fun check(day: String, lat: Double, lon: Double, zone: String, rise: String, set: String) {
        val d = Sun.on(LocalDate.parse(day), ZoneId.of(zone), SunPlace(lat, lon))!!
        fun near(what: String, said: String, got: Double?) { val (h, m) = said.split(':').map { it.toInt() }; val off = abs(got!! - (h * 60 + m)).let { minOf(it, 1440 - it) }; assertTrue("$day $lat $lon $what: $said, not $got", off <= 1.5) }
        near("rise", rise, say(d.rise, zone)); near("set", set, say(d.set, zone))
    }

    @Test fun itRisesAndSetsWhenTheObservatorySaysSo() {
        check("2026-06-21", 13.08, 80.27, "Asia/Kolkata", "05:44", "18:38"); check("2026-12-21", 13.08, 80.27, "Asia/Kolkata", "06:26", "17:48"); check("2026-02-10", 28.61, 77.21, "Asia/Kolkata", "07:04", "18:07")
        check("2026-03-20", 51.51, -0.13, "Europe/London", "06:03", "18:13"); check("2026-06-21", 51.51, -0.13, "Europe/London", "04:43", "21:22"); check("2026-12-21", 51.51, -0.13, "Europe/London", "08:04", "15:53")
        check("2026-09-23", 40.71, -74.01, "America/New_York", "06:45", "18:51"); check("2026-07-01", -33.87, 151.21, "Australia/Sydney", "07:01", "16:57"); check("2026-08-08", -54.80, -68.30, "America/Argentina/Ushuaia", "09:09", "18:10")
    }
    @Test fun onTheOtherSideOfTheDateLine() = check("2026-05-01", -13.83, -171.77, "Pacific/Apia", "06:36", "18:13")

    @Test fun nearThePolesItStaysUpOrDown() {
        val oslo = ZoneId.of("Europe/Oslo"); val p = SunPlace(69.65, 18.96)
        Sun.on(LocalDate.parse("2026-06-21"), oslo, p)!!.let { assertNull(it.rise); assertNull(it.set); assertTrue(it.up) }
        Sun.on(LocalDate.parse("2026-12-21"), oslo, p)!!.let { assertNull(it.rise); assertNull(it.set); assertFalse(it.up) }
        for (lat in listOf(90.0, -90.0)) for (m in 1..12) Sun.on(LocalDate.of(2026, m, 5), oslo, SunPlace(lat, 18.0))!!.let { assertNull("$lat $m", it.rise) }
        // It sets after midnight: the greeting still belongs to this evening.
        val ice = ZoneId.of("Atlantic/Reykjavik"); val r = SunPlace(64.15, -21.94); val day = LocalDate.parse("2026-06-21").toEpochDay()
        val set = Sun.on(LocalDate.parse("2026-06-21"), ice, r)!!.set!!; assertEquals(LocalDate.parse("2026-06-22"), Instant.ofEpochMilli(set).atZone(ice).toLocalDate())
        assertEquals(1439, Sun.minute(false, day, ice, r)); assertEquals("nobody is greeted at three", Nears.DAWN, Sun.minute(true, day, ice, r))
    }

    @Test fun aPlaceFarFromTheClockSaysNothing() {
        val d = LocalDate.parse("2026-05-01"); assertNull(Sun.on(d, ZoneId.of("America/New_York"), SunPlace(13.1, 80.3))); assertNotNull("one clock for a wide land", Sun.on(d, ZoneId.of("Asia/Shanghai"), SunPlace(39.5, 76.0)))
        for (p in listOf(SunPlace(91.0, 0.0), SunPlace(0.0, 181.0), SunPlace(Double.NaN, 0.0))) assertNull(Sun.on(d, ZoneId.of("UTC"), p))
        assertEquals(SunPlace(13.1, 80.3), SunPlace(13.0827, 80.2707).coarse())
    }

    /** Each city lies where its clock says, and the sun rises there on a day in spring. */
    @Test fun everyCityLiesWhereItsClockSays() {
        val d = LocalDate.parse("2026-03-20")
        assertEquals(Cities.all.size, Cities.all.map { it.name + it.land }.toSet().size); assertTrue(Cities.all.size > 120)
        for (x in Cities.all) { val s = Sun.on(d, ZoneId.of(x.zone), SunPlace(x.lat, x.lon)); assertNotNull(x.name, s?.rise); val m = Sun.minute(true, d.toEpochDay(), ZoneId.of(x.zone), SunPlace(x.lat, x.lon))!!; assertTrue("${x.name} $m", m in 300..510) }
        assertEquals("Chennai", Cities.find("", "Asia/Kolkata").first().name); assertEquals("Chennai", Cities.find("", "Asia/Calcutta").first().name); assertEquals(listOf("Madurai"), Cities.find(" madur", "UTC").map { it.name }); assertTrue(Cities.find("india", "UTC").size > 30); assertTrue(Cities.find("nowhere", "UTC").isEmpty())
    }

    @Test fun aGreetingGoesWithTheSun() = runBlocking {
        val relay = Relay(); val a = relay.join("Host", "host"); val b = relay.join("Guest", "guest")
        try {
            befriend(a, b); val zone = ZoneId.of("Asia/Kolkata"); val day = LocalDate.now(zone).plusDays(1); val d = day.toEpochDay()
            fun at(minute: Int, on: Long = d) = LocalDate.ofEpochDay(on).atStartOfDay(zone).plusMinutes(minute.toLong()).toInstant().toEpochMilli()
            suspend fun said() = a.e.tx { latest(b.id, 50).map { it.message }.filter { it.mine && it.kind == MessageKind.TEXT }.reversed().map { it.body } }
            suspend fun due(now: Long) = a.e.nears.due(now, zone) { if (it) "Good morning" else "Good night" }
            a.e.nears.greet(b.id, true); b.e.nears.greet(a.id, true); until("both") { a.e.nears.of(b.id).greeting }
            assertTrue("not without a place", runCatching { a.e.nears.sun(b.id, true, true) }.isFailure); assertTrue(runCatching { a.e.nears.place(SunPlace(200.0, 0.0)) }.isFailure)
            a.e.nears.place(SunPlace(13.0827, 80.2707, "Chennai")); assertEquals(SunPlace(13.1, 80.3, "Chennai"), a.e.nears.place()); assertNull("the other one hears nothing of it", b.e.nears.place())
            a.e.nears.sun(b.id, true, true); a.e.nears.sun(b.id, false, true)
            val rise = Sun.minute(true, d, zone, SunPlace(13.1, 80.3))!!; val set = Sun.minute(false, d, zone, SunPlace(13.1, 80.3))!!; assertTrue("$rise $set", rise in 330..410 && set in 1050..1130)
            assertEquals(at(rise), a.e.nears.next(at(200), zone)); due(at(rise - 1)); assertTrue(said().isEmpty()); due(at(rise)); due(at(rise + 1)); assertEquals(listOf("Good morning"), said())
            assertEquals(at(set), a.e.nears.next(at(rise + 1), zone)); due(at(set)); due(at(1320)); assertEquals("once, and not by the clock as well", listOf("Good morning", "Good night"), said())
            // Where it does not rise, and far from that place, the clock counts.
            a.e.nears.place(SunPlace(-89.0, 80.3, "South")); val x = a.e.nears.next(at(200, d + 1), zone)!!; assertEquals(at(420, d + 1), x)
            a.e.nears.sun(b.id, true, false); a.e.nears.place(SunPlace(13.1, 80.3)); assertEquals(at(420, d + 1), a.e.nears.next(at(200, d + 1), zone))
        } finally { a.close(); b.close(); relay.close() }
    }
}
