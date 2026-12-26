package app.relay.games

import app.relay.core.Room as Table
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** What stands over a finished game. */
class OutcomeTest {
    /** The same words when all six rows are used up and when everybody gave up after one: a number of rows would be wrong for the second. */
    @Test fun aWordNobodyFoundIsToldWithoutANumberOfRows() =
        assertEquals("Nobody found it", outcome("words", buildJsonObject { put("winners", buildJsonArray { }) }, listOf("You", "Contact")))

    private fun board(rows: String, lying: List<Int>) = Json.parseToJsonElement("""{"lying":[${lying.joinToString(",") { "$it,0,0" }}],"players":[$rows]}""").jsonObject
    private fun row(coins: Int, queen: Boolean = false, out: Boolean = false) = """{"coins":[${(1..coins).joinToString(",")}],"queen":$queen,"out":$out}"""
    private fun told(rows: List<String>, lying: List<Int>) = factsOf(Table("t", "carrom", "", 0, "done", 1, you = 0, minSeats = 2, maxSeats = 4), board(rows.joinToString(","), lying), listOf("You", "Contact", "Guest", "Player").take(rows.size))

    /** A game of Rosewood that stops with coins on the board: whoever sees the end reads why. */
    @Test fun rosewoodSaysWhyItEndsWithCoinsOnTheBoard() {
        val why = "40 shots without a new coin: the points decided."
        assertEquals(listOf("Contact pocketed 8 coins.", why), told(listOf(row(0), row(8)), (0..10).toList()))
        assertEquals("the queen was never covered", why, told(listOf(row(9), row(3)), listOf(0, 10, 11)).last())
        assertEquals("three at the table", "60 shots without a new coin: the points decided.", told(listOf(row(4), row(3), row(2, true)), (1..9).toList()).last())
        // Won with the last coin of one's own: the others' may lie there. Somebody left: that is what the page says already.
        assertEquals(listOf("You pocketed 9 coins, Contact 4.", "The queen went to you.", "5 coins stayed on the board."), told(listOf(row(9, true), row(4)), (1..5).toList()))
        assertEquals("One coin stayed on the board.", told(listOf(row(5), row(4, out = true)), listOf(3)).last())
    }
}
