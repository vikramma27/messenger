package app.relay

import app.relay.ui.nextGoodHour
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

class TimesTest {
    private fun at(day: Int, hour: Int, minute: Int) = Calendar.getInstance().apply { clear(); set(2027, Calendar.MARCH, day, hour, minute) }.timeInMillis

    @Test fun aNewEventIsNeverProposedForTheNight() {
        assertEquals(at(10, 16, 0), nextGoodHour(at(10, 14, 25)))
        assertEquals(at(10, 21, 0), nextGoodHour(at(10, 19, 59)))
        assertEquals(at(11, 10, 0), nextGoodHour(at(10, 20, 0)))
        assertEquals(at(11, 10, 0), nextGoodHour(at(10, 23, 30))) // the two hours lead into the next day
        assertEquals(at(10, 10, 0), nextGoodHour(at(10, 3, 0)))
        assertEquals(at(10, 8, 0), nextGoodHour(at(10, 6, 1)))
        assertEquals(at(32, 10, 0), nextGoodHour(at(31, 21, 0))) // over the end of a month
    }
}
