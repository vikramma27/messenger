package app.relay.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The typing signal as an older app knows it. */
@Serializable private data class Old(val on: Boolean, val voice: Boolean = false)

/** The writing signal: only a coarse rhythm leaves the phone, as often as before, inside the same fleeting signal; old apps keep working. */
@RunWith(RobolectricTestRunner::class)
class TypingTest {
    private lateinit var relay: Relay
    private val phones = ArrayList<Phone>()

    @Before fun up() { relay = Relay() }
    @After fun down() { phones.forEach { it.close() }; relay.close() }

    private suspend fun person(name: String) = relay.join(name, name.lowercase()).also { phones += it }
    private suspend fun pair(): Pair<Phone, Phone> {
        val a = person("Host"); val b = person("Guest"); befriend(a, b)
        b.e.open.value = a.id; b.e.look(true)
        a.e.chats.hereIAm(listOf(b.id)); b.e.chats.hereIAm(listOf(a.id))
        until("both there") { a.e.live.value[b.id]?.online == true && b.e.live.value[a.id]?.online == true }
        return a to b
    }
    private fun Phone.sees(other: Phone) = e.live.value[other.id]?.takeIf { it.typingUntil > e.now() }

    @Test fun fourStepsOnlyAndNeverFiner() {
        for (edits in 0..200) for (ms in longArrayOf(0, 1_000, 3_000, 5_000, 12_000, 60_000)) for (k in 0..10) {
            val s = Rhythm.step(edits, ms, k / 10f)
            assertTrue("$edits in $ms: $s", s in 1..4)
        }
        // The same pace lands on one step or the one next to it, never further: the edges move by chance.
        for (edits in 1..60) {
            val all = (0..20).map { Rhythm.step(edits, 3_000, it / 20f) }.toSet()
            assertTrue("$edits: $all", all.max() - all.min() <= 1)
        }
        assertEquals(1, Rhythm.step(2, 3_000, 0.5f)) // careful, single stitches
        assertEquals(4, Rhythm.step(24, 3_000, 0.5f)) // quick and tight
        assertEquals("a long wait is not a fast pace", 1, Rhythm.step(1, 60_000, 1f))
    }

    @Test fun olderAppsReadItAndAreRead() {
        val sent = json.encodeToString(Content.serializer(), Typing(true, pace = 3, undo = true, kind = Writes.PHOTO.wire))
        // An older app knows only "on" and "voice" and leaves the rest without an error.
        val fields = Json.parseToJsonElement(sent).jsonObject
        val old = Json { ignoreUnknownKeys = true }.decodeFromJsonElement(Old.serializer(), JsonObject(fields - "t"))
        assertEquals(Old(true, false), old)
        assertEquals("typing", fields["t"].toString().trim('"'))
        // What an older app sends shows as words being written at a steady pace, or as recording.
        val plain = json.decodeFromString(Content.serializer(), """{"t":"typing","on":true}""") as Typing
        assertEquals(Writes.TEXT, Writes.of(plain)); assertEquals(0, plain.pace); assertFalse(plain.undo)
        assertEquals(Writes.VOICE, Writes.of(json.decodeFromString(Content.serializer(), """{"t":"typing","on":true,"voice":true}""") as Typing))
        assertEquals("an unknown kind is words", Writes.TEXT, Writes.of(Typing(true, kind = "dance")))
        // Nothing but the four fields ever leaves: no letters, lengths or times.
        assertEquals(setOf("t", "on", "pace", "undo", "kind"), fields.keys)
    }

    @Test fun theRhythmTravelsNoMoreOftenThanBefore() = runBlocking {
        val (a, b) = pair()
        val before = a.e.hints
        a.e.chats.typed(b.id)
        until("writing") { b.sees(a) != null }
        assertEquals("the first signal says a steady pace", Rhythm.STEADY, b.sees(a)!!.pace)
        val first = a.e.hints
        repeat(28) { a.e.chats.typed(b.id); delay(125) } // quick typing, for three and a half seconds
        until("quick") { b.sees(a)?.pace == 4 }
        assertFalse(b.sees(a)!!.undo)
        repeat(9) { a.e.chats.typed(b.id, undo = true); delay(450) } // taking words back, slowly
        until("taking back") { b.sees(a)?.undo == true }
        val sent = a.e.hints - before
        assertTrue("one signal in three seconds at most: $sent in about eight seconds", sent in 2..4)
        assertTrue(first - before == 1)
        a.e.chats.send(b.id, "x")
        until("the message ends it") { b.e.live.value[a.id]?.typingUntil == 0L }
    }

    @Test fun otherKindsAndTheirEnd() = runBlocking {
        val (a, b) = pair()
        a.e.chats.making(b.id, Writes.VOICE)
        until("recording") { b.sees(a)?.kind == Writes.VOICE }
        assertTrue("older apps see recording", b.sees(a)!!.voice)
        a.e.chats.making(b.id, Writes.PHOTO) // a new kind goes at once
        until("a photo") { b.sees(a)?.kind == Writes.PHOTO }
        a.e.chats.typing(b.id, false)
        until("ended") { b.sees(a) == null }
        // A signal that comes after the message, on a slower way, is left.
        a.e.chats.typed(b.id)
        until("writing again") { b.sees(a) != null }
        a.e.chats.send(b.id, "here")
        until("message") { b.text(a.id).any { it.body == "here" } && b.sees(a) == null }
        a.moved = -60_000
        a.e.whisper(listOf(b.id), Typing(true))
        delay(1_500)
        assertEquals("a late signal does not bring the thread back", null, b.sees(a))
        a.moved = 0
    }

    @Test fun theSwitchWorksBothWaysAndBlockedShowNothing() = runBlocking {
        val (a, b) = pair()
        a.e.save { it.copy(typing = false) }
        val h = a.e.hints
        a.e.chats.typed(b.id); a.e.chats.making(b.id, Writes.VOICE)
        delay(1_200)
        assertEquals("nothing leaves when it is off", h, a.e.hints)
        assertEquals(null, b.sees(a))
        a.e.save { it.copy(typing = true) }
        b.e.save { it.copy(typing = false) }
        a.e.chats.typed(b.id)
        until("sent") { a.e.hints > h }
        delay(1_200)
        assertEquals("who shows none sees none", null, b.sees(a))
        b.e.save { it.copy(typing = true) }
        b.e.chats.block(a.id, true)
        a.e.chats.typing(b.id, false); delay(3_100)
        a.e.chats.typed(b.id)
        delay(1_500)
        assertEquals("a blocked person's thread never shows", null, b.sees(a))
    }
}
