package app.relay

import android.app.Application
import app.relay.core.Ballot
import app.relay.core.Extra
import app.relay.core.Mention
import app.relay.core.Message
import app.relay.core.Poll
import app.relay.core.json
import app.relay.ui.Writing
import app.relay.ui.counted
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Changing a sent message, and what a poll counts. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class WritingTest {
    private fun sent(body: String, vararg mentions: Mention) = Message(guid = "g1", chat = "c1", sender = "me", mine = true, at = 1, body = body, extra = json.encodeToString(Extra.serializer(), Extra(mentions.toList())))

    @Test fun changingAMessageKeepsWhoItNamesAndTheDraft() {
        val w = Writing("Half a thought")
        w.named += "guest" to "@Guest"
        w.change(sent("Ask @Host about it", Mention("host", 4, 9)))
        assertEquals("Ask @Host about it", w.text.text.toString())
        assertEquals("the draft waits aside", "Half a thought", w.draft)
        w.set("Ask @Host about it today")
        assertEquals("the name stays a mention", listOf(Mention("host", 4, 9)), w.mentions(w.text.text.toString()))

        w.unchange()
        assertNull(w.edit)
        assertEquals("the draft comes back", "Half a thought", w.text.text.toString())
        assertEquals(listOf("guest" to "@Guest"), w.named.toList())
    }

    @Test fun changingTwiceStillKeepsTheFirstDraft() {
        val w = Writing("Mine")
        w.change(sent("One"))
        w.change(sent("Two"))
        w.done()
        assertEquals("Mine", w.text.text.toString())
        w.done()
        assertEquals("", w.text.text.toString())
    }

    @Test fun aSingleChoiceCountsOnceWhateverArrives() {
        val p = Poll("Where do we go?", listOf("The hills", "The beach", "Stay at home"))
        val ballots = listOf(Ballot("m", "guest", "0,2"), Ballot("m", "host", "7,1,1"))
        assertEquals(mapOf("guest" to listOf(0), "host" to listOf(1)), counted(p, ballots))
        assertEquals(mapOf("guest" to listOf(0, 2), "host" to listOf(1)), counted(p.copy(many = true), ballots))
    }
}
