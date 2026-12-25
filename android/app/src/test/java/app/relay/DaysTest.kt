package app.relay

import app.relay.ui.Days
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

/** Choosing a time when the day ends meanwhile, and on the two days a year that are shorter or longer than the others. */
class DaysTest {
    private val home = TimeZone.getDefault()
    private val zone = ZoneId.of("Europe/Vienna")
    @Before fun up() = TimeZone.setDefault(TimeZone.getTimeZone(zone))
    @After fun down() = TimeZone.setDefault(home)

    private fun moment(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()

    @Test fun aSheetOpenOverMidnightKeepsTheChosenMoment() {
        val before = Days.start(moment("2026-12-25T23:58"))
        val chosen = 1440 + 8 * 60 // tomorrow at eight
        assertEquals(moment("2026-12-26T08:00"), Days.at(before, chosen))
        val after = Days.start(moment("2026-12-26T00:01"))
        val days = Days.between(before.timeInMillis, after.timeInMillis)
        assertEquals(1, days)
        assertEquals("the same moment, now called today", moment("2026-12-26T08:00"), Days.at(after, chosen - days * 1440))
    }

    @Test fun theClockIsRightWhenTheHourChanges() {
        val spring = Days.start(moment("2027-03-27T12:00"))
        assertEquals("the short night", moment("2027-03-28T08:00"), Days.at(spring, 1440 + 480))
        assertEquals(1, Days.between(spring.timeInMillis, Days.start(moment("2027-03-28T12:00")).timeInMillis))
        assertEquals("the short day itself", 1, Days.between(Days.start(moment("2027-03-28T12:00")).timeInMillis, Days.start(moment("2027-03-29T12:00")).timeInMillis))
        val autumn = Days.start(moment("2027-10-31T00:30"))
        assertEquals("the long day", moment("2027-10-31T20:00"), Days.at(autumn, 20 * 60))
        assertEquals(1, Days.between(autumn.timeInMillis, Days.start(moment("2027-11-01T00:30")).timeInMillis))
    }

    @Test fun theLastDayOfTheYearIsFollowedByTheFirst() {
        assertEquals(moment("2027-01-01T09:15"), Days.at(Days.start(moment("2026-12-31T22:00")), 1440 + 9 * 60 + 15))
    }
}
