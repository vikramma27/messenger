package app.relay

import app.relay.core.AtlasMap
import app.relay.worlds.AtlasBall
import app.relay.worlds.away
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The ball of the atlas: where a place stands on it. */
class AtlasBallTest {
    private fun ball(round: Float, lon: Float = 79f, lat: Float = 11f) = AtlasBall().also { it.look(round, lon, AtlasMap.y(lat), 7f, 1000f, 1600f) }

    @Test fun theMiddleStaysInTheMiddleFlatOrRound() { for (g in listOf(0f, 0.3f, 1f)) { val b = ball(g); b.put(79f, AtlasMap.y(11f)); assertEquals(500f, b.x, 0.5f); assertEquals(800f, b.y, 0.5f); assertEquals(1f, b.front, 0.001f) } }
    @Test fun eastIsRightAndNorthIsAbove() { val b = ball(1f); b.put(99f, AtlasMap.y(11f)); assertTrue(b.x > 500f); b.put(79f, AtlasMap.y(31f)); assertTrue(b.y < 800f) }
    @Test fun nothingStandsOutsideTheBallAndWhatIsBehindIsNotSeen() {
        val b = ball(1f); for (lon in -180..180 step 15) for (lat in -55..80 step 9) { b.put(lon.toFloat(), AtlasMap.y(lat.toFloat()), rim = true); assertTrue("$lon $lat", hypot(b.x - 500f, b.y - 800f) <= b.r + 0.5f) }
        assertFalse("the other side", b.seen(-101f, AtlasMap.y(-11f))); assertTrue(b.seen(80f, AtlasMap.y(51f)))
    }
    @Test fun acrossTheDateLineItIsNear() { val b = ball(1f, 175f, 0f); assertTrue(b.seen(-175f, 0f)); assertTrue(b.x > 500f); assertEquals(10f, away(175f, -175f), 0.01f) }
    @Test fun aTouchFindsTheSamePlaceAgain() { for (g in listOf(0f, 1f)) for ((lon, lat) in listOf(79f to 11f, 100f to 40f, 40f to -20f)) { val b = ball(g); b.put(lon, AtlasMap.y(lat)); val p = b.back(b.x, b.y)!!; assertEquals(lon, p.x, 0.1f); assertEquals(lat, AtlasMap.lat(p.y), 0.1f) }; assertEquals("beside the ball", null, ball(1f).back(2f, 2f)) }
    @Test fun itUnrollsWithoutAJump() { assertEquals(0f, AtlasBall.of(62f), 0f); assertEquals(1f, AtlasBall.of(150f), 0f); var last = 0f; for (i in 80..140) { val n = AtlasBall.of(i.toFloat()); assertTrue(n >= last && n - last < 0.08f); last = n } }
}
