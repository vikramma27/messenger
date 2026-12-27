package app.relay

import app.relay.calls.Effort
import org.junit.Assert.assertEquals
import org.junit.Test

/** When a phone that does not keep up with many pictures asks for less, and for all again. A look every four seconds, as in a call. */
class EffortTest {
    private val effort = Effort()
    private var t = 1_000L
    /** Looks for [seconds] at seven pictures, of which [poor] stutter; gives the steps it went through. */
    private fun run(seconds: Int, poor: Int, come: Int = 7, hot: Boolean = false): List<Int> {
        val all = ArrayList<Int>()
        repeat(seconds / 4) { t += 4_000; if (effort.look(t, come, poor, hot)) all += effort.step }
        return all
    }

    @Test fun whoKeepsUpLosesNothing() {
        assertEquals(emptyList<Int>(), run(600, 0)); assertEquals(960, effort.of(960))
        assertEquals("one that stutters is the doing of its sender", emptyList<Int>(), run(600, 1))
        assertEquals("three of seven are not most of them", emptyList<Int>(), run(600, 3))
        assertEquals("a single picture says nothing about this phone", emptyList<Int>(), run(600, 1, come = 1))
        assertEquals("nothing comes", emptyList<Int>(), run(600, 0, come = 0))
    }

    @Test fun oneBadMomentIsNone() = repeat(50) { assertEquals(emptyList<Int>(), run(4, 7) + run(4, 0)) }

    @Test fun smallerFirstThenFewer() {
        assertEquals(listOf(1, 2, Effort.FEW), run(24, 7))
        assertEquals("there is nothing below that", emptyList<Int>(), run(600, 7))
    }

    @Test fun theSizesOfTheSteps() {
        assertEquals(960, effort.of(960)); run(8, 7); assertEquals(480, effort.of(960)); run(8, 7); assertEquals(240, effort.of(960)); run(8, 7); assertEquals(240, effort.of(960))
        assertEquals("never so small that nobody is seen", 120, effort.of(200)); assertEquals("not shown stays not shown", 0, effort.of(0))
    }

    @Test fun aHotPhoneAsksForLessWhateverComes() {
        assertEquals(listOf(1, 2, Effort.FEW), run(60, 0, hot = true))
        assertEquals(listOf(2, 1, 0), run(120, 0))
    }

    @Test fun backStepByStepAndLaterWhenItDoesNotLast() {
        run(8, 7); assertEquals("not at once", emptyList<Int>(), run(20, 0)); assertEquals(listOf(0), run(4, 0))
        assertEquals("too much again, soon after", listOf(1), run(8, 7))
        assertEquals("now it waits twice as long", emptyList<Int>(), run(40, 0)); assertEquals(listOf(0), run(4, 0))
        run(80, 0) // it held
        run(8, 7); assertEquals("as at first", emptyList<Int>(), run(20, 0)); assertEquals(listOf(0), run(4, 0))
    }

    @Test fun whileNothingComesNothingIsKnown() {
        run(8, 7)
        assertEquals("the page was left: no picture comes, that proves nothing", emptyList<Int>(), run(600, 0, come = 0))
        assertEquals(1, effort.step); assertEquals(listOf(0), run(24, 0))
    }
}
