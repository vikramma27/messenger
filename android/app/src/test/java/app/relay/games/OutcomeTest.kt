package app.relay.games

import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** What stands over a finished game. */
class OutcomeTest {
    /** The same words when all six rows are used up and when everybody gave up after one: a number of rows would be wrong for the second. */
    @Test fun aWordNobodyFoundIsToldWithoutANumberOfRows() =
        assertEquals("Nobody found it", outcome("words", buildJsonObject { put("winners", buildJsonArray { }) }, listOf("You", "Contact")))
}
