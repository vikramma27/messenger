package app.relay

import app.relay.ui.Cal
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.TimeZone

/** The calendar and the clock as numbers: what was typed, what is offered first, the nights with an hour more or less. */
class CalTest {
    private val zone0 = TimeZone.getDefault()
    @After fun tearDown() { TimeZone.setDefault(zone0) }
    private fun day(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d)
    private val today = day(2030, 3, 14)
    private fun typed(d: String, m: String, y: String, was: LocalDate = today, least: LocalDate = today) = Cal.day(d, m, y, was, least)

    @Test fun whatIsLeftEmptyStays() {
        assertEquals(today, typed("", "", ""))
        assertEquals(day(2030, 3, 20), typed("20", "", ""))
        assertEquals(day(2031, 3, 14), typed("", "", "2031"))
        assertEquals("two figures are a year of this century", day(2031, 3, 14), typed("", "", "31"))
    }

    @Test fun aDayThatIsOverMeansTheNextOne() {
        assertEquals("the 5th comes in April", day(2030, 4, 5), typed("5", "", ""))
        assertEquals("January comes next year", day(2031, 1, 5), typed("5", "1", ""))
        assertEquals("the 31st: March has one", day(2030, 3, 31), typed("31", "", ""))
        assertEquals("the 30th after January: not in February", day(2031, 3, 30), typed("30", "", "", day(2031, 2, 1), day(2031, 2, 1)))
        assertEquals("a year that was written counts, also when it is over", day(2029, 3, 14), typed("", "", "2029"))
    }

    @Test fun daysThatDoNotExist() {
        assertNull(typed("31", "4", "")); assertNull(typed("0", "", "")); assertNull(typed("32", "", "")); assertNull(typed("1", "13", "")); assertNull(typed("1", "0", ""))
        assertNull(typed("29", "2", "2031"))
        assertEquals("a leap day comes in 2032", day(2032, 2, 29), typed("29", "2", ""))
        assertEquals("2100 has none, and the calendar ends before", null, typed("29", "2", "", day(2097, 3, 1), day(2097, 3, 1)))
        assertNull("after the end of the calendar", typed("1", "1", "2100"))
        assertEquals(Cal.LAST, typed("31", "12", "2099"))
    }

    @Test fun theClockAsTyped() {
        val was = 18 * 60 + 45
        assertEquals(was, Cal.clock("", "", was, null)); assertEquals(18 * 60 + 5, Cal.clock("", "5", was, null)); assertEquals(7 * 60 + 45, Cal.clock("7", "", was, null))
        assertEquals("midnight", 0, Cal.clock("0", "0", was, null)); assertEquals(23 * 60 + 59, Cal.clock("23", "59", was, null))
        assertNull(Cal.clock("24", "", was, null)); assertNull(Cal.clock("", "60", was, null))
    }

    @Test fun theClockOfTwelveHours() {
        val was = 18 * 60 + 45
        assertEquals("7 in the evening", 19 * 60 + 45, Cal.clock("7", "", was, true)); assertEquals("7 in the morning", 7 * 60 + 45, Cal.clock("7", "", was, false))
        assertEquals("12 at night", 45, Cal.clock("12", "", was, false)); assertEquals("12 at noon", 12 * 60 + 45, Cal.clock("12", "", was, true))
        assertEquals("only the half of the day is changed", 6 * 60 + 45, Cal.clock("", "", was, false))
        assertEquals("written as on a clock of 24 hours", 21 * 60 + 45, Cal.clock("21", "", was, false)); assertEquals(45, Cal.clock("0", "", was, true))
    }

    @Test fun whatIsOfferedFirst() {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        val now = Cal.at(today, 10 * 60 + 20)
        fun offer(at: Long) = Cal.offer(at, now)
        assertEquals("still to come: itself", LocalDateTime.of(2030, 5, 1, 7, 0), offer(Cal.at(day(2030, 5, 1), 420)))
        assertEquals("missed yesterday evening: this evening", LocalDateTime.of(2030, 3, 14, 18, 0), offer(Cal.at(day(2030, 3, 13), 18 * 60)))
        assertEquals("missed this morning: tomorrow morning", LocalDateTime.of(2030, 3, 15, 8, 0), offer(Cal.at(today, 8 * 60)))
        assertEquals("this very minute is over", LocalDateTime.of(2030, 3, 15, 10, 20), offer(now))
    }

    /** On 31 March 2030 the clocks go from 2 to 3 in the night, on 27 October 2030 from 3 back to 2. */
    @Test fun theNightsWithAnHourMoreOrLess() {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        val spring = day(2030, 3, 31); val autumn = day(2030, 10, 27)
        assertEquals("half past two is left out: it is half past three", LocalDateTime.of(2030, 3, 31, 3, 30), Cal.local(Cal.at(spring, 150)))
        assertEquals(LocalDateTime.of(2030, 10, 27, 2, 30), Cal.local(Cal.at(autumn, 150)))
        assertEquals("the day of spring has 23 hours", 23 * 3_600_000L, Cal.at(spring.plusDays(1), 0) - Cal.at(spring, 0))
        assertEquals("the day of autumn has 25", 25 * 3_600_000L, Cal.at(autumn.plusDays(1), 0) - Cal.at(autumn, 0))
    }
}
