package app.relay.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What somebody half asleep may say. The rule above all: who might still sleep is rung again, and nothing is guessed. */
class WakeWordsTest {
    private fun min(n: Int, vararg said: String) = said.forEach { assertEquals(it, WakeReply.Later(n), WakeWords.of(it)) }
    private fun awake(vararg said: String) = said.forEach { assertEquals(it, WakeReply.Awake, WakeWords.of(it)) }
    private fun stop(vararg said: String) = said.forEach { assertEquals(it, WakeReply.Stop, WakeWords.of(it)) }
    private fun unsure(vararg said: String) = said.forEach { assertNull(it, WakeWords.of(it)) }

    @Test fun minutesInBothLanguagesAndScripts() {
        min(5, "Innum 5 minutes.", "5 minutes", "five minutes please", "innum anju nimisham", "இன்னும் அஞ்சு நிமிஷம்", "இன்னும் 5 நிமிடம்", "ஐந்து நிமிடங்கள்", "5min", "five", "௫ நிமிடம்")
        min(10, "10 minutes", "ten more minutes", "பத்து நிமிஷம்", "pathu nimisham", "yes, ten minutes")
        min(15, "fifteen minutes", "பதினஞ்சு நிமிஷம்", "quarter of an hour"); min(25, "twenty five minutes", "twenty-five minutes", "25"); min(30, "half an hour", "arai mani neram", "அரை மணி நேரம்"); min(60, "one hour", "ஒரு மணி நேரம்")
    }
    /** What the small recogniser really wrote down of natural Tamil voices, with its mistakes. */
    @Test fun asTheRecogniserWritesIt() {
        awake("எழுந்துட்டேன்.'", "எழுந்து தேன்.'", "நான் மொழி சுட்டேன்.'", "நான் மொழிச் சுட்டேன்.'", "நான் எழுந்துவிட்டேன்.'", "நான் எழுந்து விட்டேன்.'")
        min(5, "இன்னும் அன்சு நிமிஷம்.'", "இன்னும் அன்சு நிமியம்.'", "இன்னும் ஐந்து நிலிடம்.'", "கொஞ்ச நேரம்.'"); min(10, "பத்து நிமிஷம்.'"); min(15, "15 நிமிளம்.'"); stop("வேண்டாம்.'")
        unsure("ரோமா.'", "இதெல்லாம்.'", "நேத்து", "அவர் இல்லை.'")
    }
    @Test fun aLittleLonger() = min(5, "Konja neram.", "innum konjam", "இன்னும் கொஞ்ச நேரம்", "கொஞ்சம்", "later", "let me sleep", "thookam varuthu", "wait")
    @Test fun awakeIsAwake() = awake("I'm awake.", "I am awake", "awake", "I'm up", "yes", "Yes I am", "aama", "ஆமா", "ezhunthutten", "எழுந்துட்டேன்", "நான் முழிச்சுட்டேன்", "I woke up at five", "I'm not sleeping")
    @Test fun notAwakeIsNotAwake() = min(5, "I'm not awake", "I am not awake yet", "no", "illa", "இல்லை", "not up yet")
    @Test fun noMore() = stop("Cancel.", "stop", "வேண்டாம்", "vendam", "niruthu", "போதும்")
    /** Whoever says both still sleeps. */
    @Test fun ringingAgainWins() { min(5, "yes yes five minutes", "I'm awake just 5 minutes", "stop, five minutes", "cancel, later"); min(10, "awake, no, ten minutes") }
    @Test fun whatIsNotSureIsNotGuessed() = unsure("", "   ", "don't stop", "don't cancel", "don't wake me up", "the train leaves at seven hours", "90 minutes", "0 minutes", "5 or 10 minutes", "hello who is there", "…", "999999999999 minutes", "good morning", "word ".repeat(60))
}
