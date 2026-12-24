package app.relay.games

import org.junit.Assert.assertTrue
import org.junit.Test

/** Moves that come in a row are all shown, in order, and the table has caught up at most [SHOWN_MAX] after the last one came. */
class PacerTest {
    /** Plays acts of these lengths, coming at these times, frame by frame as the reel does; returns when the last one ends. */
    private fun play(lengths: List<Long>, arrivals: List<Long>): Long {
        val p = Pacer()
        var now = 0L
        var i = 0 // the act on screen
        var done = 0f
        var came = 0
        var shown = 0
        while (shown < lengths.size) {
            while (came < arrivals.size && arrivals[came] <= now) {
                came++
                p.arrive(now, (lengths.subList(i, came).sum() - done).toLong())
            }
            if (i >= came) { now += 16; continue }
            val left = (lengths.subList(i, came).sum() - done).toLong()
            done += 16 * p.speed(now, left)
            now += 16
            if (done >= lengths[i]) { done = 0f; i++; shown++ }
        }
        return now
    }

    @Test fun everythingIsShownWithinTwoSecondsOfTheLast() {
        for ((lengths, arrivals) in listOf(
            listOf(1500L) to listOf(0L),
            listOf(1500L, 1500L, 1500L) to listOf(0L, 900L, 1800L), // computers, a move each 0.9 s
            listOf(1500L, 2400L, 1500L) to listOf(0L, 0L, 0L), // coming back after a pause: three at once
            listOf(1500L, 1500L, 1500L, 1500L) to listOf(0L, 100L, 200L, 300L), // extra turns
        )) {
            val end = play(lengths, arrivals)
            assertTrue("$lengths at $arrivals end at $end", end - arrivals.last() <= SHOWN_MAX + 32)
            assertTrue("never faster than four times: $end", end >= lengths.sum() / 4)
        }
    }
}
