package app.relay.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files as JFiles

/** The record of what went wrong: what a person may pass on, so nothing personal may get in. */
class DiaryTest {
    private val personal = listOf("Contact Name", "+91 98765 43210", "4155550123", "a secret message", "q83vEjRWeJq83vEjRWeJ", "dGhpcyBpcyBhIGtleQ==", "203.0.113.7", "someone@example.org", "https://example.org/x")

    private fun fresh(): File = JFiles.createTempDirectory("diary").toFile().also { Diary.clear(); Diary.open(it) }

    @Test fun nothingPersonalGetsIn() {
        val dir = fresh()
        val text = personal.joinToString(" ")
        Diary.note(Diary.Kind.SENDING_STOPPED, IOException(text, IllegalStateException(text)))
        Diary.note(Diary.Kind.MESSAGE_SKIPPED, object : RuntimeException(text) {}) // a class without a name
        Diary.note(Diary.kindOf(text), RuntimeException(text))
        Diary.note(Diary.Kind.CALL_FAILED)
        val all = Diary.lines().joinToString("\n") + "\n" + Diary.readable().joinToString("\n") + "\n" + File(dir, "events.txt").readText()
        for (p in personal) assertFalse("in the record: $p", all.contains(p, ignoreCase = true))
        assertTrue(Diary.lines()[0], Diary.lines()[0].matches(Regex("""\d{4}-\d\d-\d\dT\d\d:\d\d:\d\dZ SENDING_STOPPED IOException IllegalStateException network""")))
        assertTrue(Diary.lines()[2].contains(" OTHER "))
    }

    @Test fun keptToItsSizeAndAcrossAStart() {
        val dir = fresh()
        repeat(Diary.MAX_LINES + 50) { Diary.note(Diary.Kind.WILL_RETRY, IOException("x")) }
        assertEquals(Diary.MAX_LINES, Diary.lines().size)
        assertTrue(File(dir, "events.txt").length() < 64 * 1024)
        Diary.open(dir) // the app started again
        assertEquals(Diary.MAX_LINES, Diary.lines().size)
    }

    @Test fun aChangedFileBringsNothingIn() {
        val dir = fresh()
        File(dir, "events.txt").writeText("2026-12-24T10:00:00Z SENDING_STOPPED IOException\nContact Name wrote this\n2026-12-24T10:00:01Z OTHER hello@example.org\n")
        Diary.open(dir)
        assertEquals(listOf("2026-12-24T10:00:00Z SENDING_STOPPED IOException"), Diary.lines())
    }

    @Test fun readNewestFirstInWords() {
        fresh()
        Diary.clock = { 0L }
        try {
            Diary.note(Diary.Kind.STARTED)
            Diary.note(Diary.Kind.BACKUP_FAILED, IOException("No space left on device"))
        } finally {
            Diary.clock = System::currentTimeMillis
        }
        assertEquals(listOf("1970-01-01 00:00:00 UTC  a backup was not made  (IOException full)", "1970-01-01 00:00:00 UTC  the app started"), Diary.readable())
        Diary.clear()
        assertTrue(Diary.readable().isEmpty())
    }
}
