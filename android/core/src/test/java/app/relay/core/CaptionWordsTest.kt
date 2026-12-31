package app.relay.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** The words about captions go only to phones that are in the call already: they wake nobody. */
class CaptionWordsTest {
    @Test fun captionsWakeNoPhone() { for (what in listOf("captions", "captions-seen")) assertEquals(what, Wake.NEVER, Wake.of(CallSignal("c", what, sdp = "ta 1"))); assertEquals(Wake.URGENT, Wake.of(CallSignal("c", "ring"))) }
    @Test fun bothAreOffUntilSomebodyWantsThem() { assertEquals(false, Settings().lessNoise); assertEquals("", Settings().callTongue) }
}
