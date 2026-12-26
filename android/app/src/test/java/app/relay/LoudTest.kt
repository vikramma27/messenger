package app.relay

import app.relay.core.Recording
import app.relay.record.DAY
import app.relay.record.Loud
import app.relay.record.Who
import app.relay.record.roomWords
import org.junit.Assert.*
import org.junit.Test

/** Who speaks at a moment of a recording, what is left out as silence, and how long the free space lasts. */
class LoudTest {
    private fun loud(vararg rows: String) = Loud(rows.indices.map { Who("$it", "Player $it") }, rows.map { r -> ByteArray(r.length) { (r[it].digitToInt() * 13).toByte() } }, rows[0].length)

    @Test fun whoeverIsLoudestLeads() { val l = loud("9900", "0580"); assertEquals(listOf(0, 0, 1, -1), (0..3).map { l.leads(it) }); assertEquals(-1, l.leads(-1)); assertEquals(-1, l.leads(99)) }
    @Test fun silenceIsLeftOutButNotABreath() {
        val l = loud("9" + "0".repeat(20) + "99" + "000" + "9")
        assertEquals("a moment before the word", 5_000L, l.afterSilence(250)); assertNull("somebody speaks", l.afterSilence(0)); assertNull("only a breath", l.afterSilence(23 * 250L)); assertNull("nearly there", l.afterSilence(18 * 250L))
        assertEquals("silent to the end", 10 * 250L, loud("9000000000").afterSilence(300))
    }
    @Test fun aRecordingInWhichNobodySpoke() { val l = loud("0000000000"); assertEquals(2_500L, l.afterSilence(0)); assertTrue((0..9).all { l.leads(it) == -1 }) }

    private fun rec(ago: Long, hours: Double, bytes: Long) = Recording("$ago", "c", "p", "Contact", false, "", "f", "", 1_000 * DAY - ago * DAY, millis = (hours * 3_600_000).toLong(), bytes = bytes)
    private val now = 1_000 * DAY
    @Test fun howLongTheFreeSpaceLasts() {
        assertEquals("", roomWords(10_000_000_000, emptyList(), now)); assertTrue("full" in roomWords(150_000_000, listOf(rec(1, 1.0, 15_000_000)), now))
        assertEquals("There is room for about 650 more hours.", roomWords(10_200_000_000, listOf(rec(1, 1.0, 15_000_000)), now))
        assertEquals("three in ten days, 300 MB: 30 MB a day", "At this rate the free space lasts about 10 months.", roomWords(10_200_000_000, listOf(rec(10, 1.0, 100_000_000), rec(5, 1.0, 100_000_000), rec(1, 1.0, 100_000_000)), now))
        assertTrue("many years" in roomWords(900_000_000_000, listOf(rec(10, 1.0, 1_000_000), rec(5, 1.0, 1_000_000), rec(1, 1.0, 1_000_000)), now))
    }
}
