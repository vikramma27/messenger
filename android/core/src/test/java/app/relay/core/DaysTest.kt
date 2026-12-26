package app.relay.core

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** The days of a chat that can be gone to: each message belongs to the day that stood on the calendar when it was written. */
@RunWith(RobolectricTestRunner::class)
class DaysTest {
    @Test fun aDayIsTheDayOfItsOwnClock() {
        val relay = Relay()
        val a = kotlinx.coroutines.runBlocking { relay.join("Local User", "local_user") }
        try { kotlinx.coroutines.runBlocking {
            var n = 0
            suspend fun wrote(at: String, zone: String, chat: String) = a.e.tx { add(Message(guid = "day-${n++}", chat = chat, sender = a.id, mine = true, at = LocalDateTime.parse(at).atZone(ZoneId.of(zone)).toInstant().toEpochMilli(), body = "x", state = SendState.SENT)) }
            fun day(s: String) = LocalDate.parse(s).toEpochDay()
            val berlin = "Europe/Berlin"
            // summer and winter, each a few minutes before and after midnight; the change of the clock in between
            for (t in listOf("2025-07-01T23:50", "2025-07-02T00:05", "2025-12-01T23:50", "2025-12-02T00:05", "2025-10-26T02:30", "2025-03-30T03:10")) wrote(t, berlin, "one")
            assertEquals(setOf("2025-07-01", "2025-07-02", "2025-12-01", "2025-12-02", "2025-10-26", "2025-03-30").map(::day).toSet(), a.e.chats.days("one", ZoneId.of(berlin)))
            // zones that are half an hour or three quarters away
            for (z in listOf("Asia/Kolkata", "Asia/Kathmandu", "America/St_Johns", "Pacific/Chatham")) {
                wrote("2025-07-01T23:50", z, z); wrote("2025-07-03T00:01", z, z)
                assertEquals(z, setOf(day("2025-07-01"), day("2025-07-03")), a.e.chats.days(z, ZoneId.of(z)))
            }
            assertEquals("a chat without a message", emptySet<Long>(), a.e.chats.days("nobody"))
        } } finally { a.close(); relay.close() }
    }
}
