package app.relay

import app.relay.ai.Spoken
import org.junit.Assert.assertEquals
import org.junit.Test

/** Mixed speech in the letters people type it in. */
class SpokenTest {
    @Test fun tamilInLatinLetters() {
        for ((ta, tl) in listOf("எப்போ" to "eppo", "வரேன்" to "varen", "நான்" to "naan", "வாங்க" to "vaanga", "பஞ்சு" to "panju", "வந்து" to "vandhu", "கண்டு" to "kandu", "அம்மா" to "ammaa", "வீடு" to "veedu", "பாட்டு" to "paattu", "காத்து" to "kaathu", "அச்சம்" to "acham", "நேற்று" to "netru", "பழம்" to "pazham", "தம்பி" to "thambi", "ஃபோன்" to "fon", "ஆஃபீஸ்" to "aafees", "ஊரு" to "ooru", "என்றால்" to "endraal")) assertEquals(ta, tl, Spoken.write(ta))
        assertEquals("", Spoken.latin("")); assertEquals("ok, 5 mani 12.30!", Spoken.latin("ok, 5 மணி 12.30!"))
    }
    @Test fun wordsOfTheChatsKeepTheirSpelling() {
        val k = Spoken.known(listOf("Kalyanam eppo da", "kalyanam 5th", "kalyaanam", "office la meeting iruku"), listOf("Contact Person", "விருந்தினர்"))
        assertEquals("kalyanam", Spoken.latin("கல்யாணம்", k)); assertEquals("an English word heard in Tamil letters", "meeting", Spoken.latin("மீட்டிங்", k)); assertEquals("a name with its large letter", "Contact", Spoken.latin("கொண்டாக்ட்", k)); assertEquals("English stays as it is", "Meeting at five", Spoken.latin("Meeting at five", k))
    }
    @Test fun shortWordsAreNotGuessed() { val k = Spoken.known(listOf("nee va po"), emptyList()); assertEquals("naa", Spoken.latin("நா", k)) }
}
