package app.relay

import app.relay.ui.found
import org.junit.Assert.assertEquals
import org.junit.Test

/** The marks in a message stand exactly where the search found its words. */
class SoughtTest {
    private fun marked(text: String, words: String) = found(text, words).map { text.substring(it.first, it.last + 1) }

    @Test fun marksWhatTheSearchFinds() {
        assertEquals("at the beginning of a word, capitals or not", listOf("Bread", "bread"), marked("Bread and breadcrumbs, no gingerbread", "bread"))
        assertEquals("a part of it, while it is still being typed", listOf("Br", "br"), marked("Bread and breadcrumbs", "br"))
        assertEquals("several words", listOf("salt", "bread"), marked("salt on bread", "bread salt"))
        assertEquals("accents do not matter, either way", listOf("Café", "cafe"), marked("Café or cafe", "café"))
        assertEquals(listOf("Zürich"), marked("In Zürich", "zurich"))
        assertEquals("an accent written as a sign of its own belongs to its letter", listOf("Cafe\u0301s"), marked("Cafe\u0301s here", "cafés"))
        assertEquals("signs beside a word do not count", listOf("tag", "tag"), marked("#tag and tag", "#tag"))
        assertEquals(listOf("don't"), marked("I don't know", "don't"))
        assertEquals("Tamil, with its vowel signs", listOf("வணக்கம்"), marked("நண்பா வணக்கம்", "வணக்கம்"))
        assertEquals("not in the middle of a Tamil word", emptyList<String>(), marked("நல்வணக்கம்", "வணக்கம்"))
        assertEquals("beside a picture sign", listOf("tea"), marked("🍵tea", "tea"))
        assertEquals("numbers", listOf("2026"), marked("in 2026!", "2026"))
    }

    @Test fun nothingToMark() {
        for (w in listOf("", "   ", "\"", "*", "?!", "\" *")) assertEquals("“$w”", emptyList<String>(), marked("Bread and salt", w))
        assertEquals(emptyList<String>(), marked("", "bread"))
        assertEquals("words that overlap become one mark", listOf("bread"), marked("bread", "bre bread b"))
    }

    @Test fun aVeryLongTextIsQuick() {
        val text = "word and another one, ".repeat(5_000) + "needle"
        val start = System.nanoTime()
        assertEquals(1, found(text, "needle").size)
        assertEquals(5_000, found(text, "word").size)
        val ms = (System.nanoTime() - start) / 1_000_000
        assertEquals("within half a second: $ms ms", true, ms < 500)
    }
}
