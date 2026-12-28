package app.relay.core

import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLog
import java.io.IOException

/** What the engine writes to the phone's log and to its record of what went wrong: never what an error's text says. */
@RunWith(RobolectricTestRunner::class)
class LogTest {
    private val personal = listOf("Contact Name", "+44 7700 900123", "a secret message", "q83vEjRWeJq83vEjRWeJ", "203.0.113.7", "someone@example.org")
    private val text = personal.joinToString(" ")
    private var phone: Phone? = null
    @After fun down() { phone?.close() }

    @Test fun faultsSayTheirKindOnly() {
        val p = Phone("Host").also { phone = it }
        ShadowLog.clear(); Diary.clear()
        p.e.fault("message skipped", IOException(text, IllegalArgumentException(text)))
        p.e.scope.launch { throw IllegalStateException(text) }
        val until = System.currentTimeMillis() + 10_000
        while ((ShadowLog.getLogs().none { it.msg.contains("background work failed") } || Diary.lines().none { it.contains("BACKGROUND_FAILED") }) /* the record is written a moment after the log */ && System.currentTimeMillis() < until) Thread.sleep(20)
        val logs = ShadowLog.getLogs().joinToString("\n") { "${it.tag} ${it.msg} ${it.throwable?.message.orEmpty()}" }
        val record = Diary.lines().joinToString("\n")
        assertTrue(logs, logs.contains("message skipped: IOException"))
        assertTrue(logs, logs.contains("background work failed: IllegalStateException"))
        assertTrue(record, record.contains("MESSAGE_SKIPPED") && record.contains("BACKGROUND_FAILED"))
        for (s in personal) {
            assertFalse("in the log: $s", logs.contains(s))
            assertFalse("in the record: $s", record.contains(s))
        }
    }
}
