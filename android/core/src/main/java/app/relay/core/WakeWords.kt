package app.relay.core

/** What somebody who has just been woken says to "Are you awake?", in English or Tamil, in either script and mixed. */
sealed interface WakeReply {
    data object Awake : WakeReply
    /** No more ringing today. */
    data object Stop : WakeReply
    /** Ring again in so many minutes. */
    data class Later(val minutes: Int) : WakeReply
}

/**
 * Understands a few answers and nothing else. What is not surely understood is null: then the person is asked again and the buttons stay. When
 * several things were said, ringing again wins over everything, for whoever says "yes, five minutes" still sleeps.
 */
object WakeWords {
    /** Said without a number: "a little longer". */
    const val LITTLE = 5

    private fun set(words: String) = words.split(' ').toHashSet()
    private val AWAKE = set("awake up woke woken risen ezhunthutten ezhundhutten ezhunthuten ezhunthachu ezhundhachu ezhunthuvitten eluntuten elunthuten elundhuten eluntutten elunthutten elundhutten muzhichitten mulichitten muzhichuten mulichuten muzhichutten mulichutten எழுந்துட்டேன் எழுந்திட்டேன் எழுந்துவிட்டேன் எழுந்தாச்சு எழுந்துட்டன் முழிச்சுட்டேன் முழிச்சிட்டேன் மொழிசுட்டேன் மொழிச்சுட்டேன் எழுந்துதேன் முழித்துவிட்டேன் விழித்துவிட்டேன் விழிச்சுட்டேன்")
    private val YES = set("yes yeah yep yup aama aamaa ama amaa aam ஆமா ஆமாம் ஆம்")
    private val STOP = set("cancel stop quiet vendam vendaam venam venaam niruthu niruththu podhum pothum வேண்டாம் வேணாம் நிறுத்து நிறுத்துங்க போதும் கேன்சல் ஸ்டாப்")
    private val LATER = set("later wait snooze sleep sleepy asleep sleeping longer thoongu thungu thookam thukkam thookkam thoongaren thoonguren appuram apparam aprom konjam konja konjum neram தூக்கம் தூங்கு தூங்குறேன் தூங்கறேன் அப்புறம் கொஞ்சம் கொஞ்ச நேரம்")
    private val NOT = set("not no never dont cant isnt arent aint wont illa illai ille illaa இல்ல இல்லை இல்லே")
    private val MINUTES = set("minute minutes min mins minits nimisham nimisam nimidam nimidham nimishem nimishangal nimidangal நிமிஷம் நிமிசம் நிமிடம் நிமிடங்கள் நிமிஷத்துல நிமிடத்தில் மினிட்ஸ் மினிட் மினிட்")
    private val HOURS = set("hour hours mani manineram மணி மணிநேரம்")
    private val HALF = set("half arai அரை")
    private val QUARTER = set("quarter kaal kal கால்")
    private val NUMBERS: Map<String, Int> = HashMap<String, Int>().apply {
        fun n(value: Int, words: String) = words.split(' ').forEach { put(it, value) }
        n(1, "one oru onnu ஒரு ஒன்று ஒண்ணு"); n(2, "two rendu randu irandu ரெண்டு இரண்டு"); n(3, "three moonu munu moondru மூணு மூன்று"); n(4, "four naalu nalu naangu நாலு நான்கு")
        n(5, "five anju anji ainthu aindhu ainju அஞ்சு அன்சு அஞ்ச ஐந்து ஃபைவ்"); n(6, "six aaru ஆறு"); n(7, "seven ezhu elu ஏழு"); n(8, "eight ettu எட்டு"); n(9, "nine onbathu onbadhu ombathu ombodhu ஒன்பது ஒம்பது")
        n(10, "ten pathu paththu patthu பத்து டென்"); n(12, "twelve pannendu பன்னிரண்டு பன்னெண்டு"); n(15, "fifteen pathinanju padhinanju pathinainthu பதினஞ்சு பதினைந்து")
        n(20, "twenty iruvathu irubathu irubadhu இருபது"); n(25, "twentyfive"); n(30, "thirty muppathu muppadhu முப்பது"); n(40, "forty naapathu நாற்பது நாப்பது"); n(45, "fortyfive"); n(50, "fifty ambathu ஐம்பது அம்பது"); n(60, "sixty arubathu அறுபது")
    }
    private val NOW = set("fully already now")

    private fun number(w: String): Int? = NUMBERS[w] ?: w.takeIf { it.isNotEmpty() && it.length <= 4 && it.all(Char::isDigit) }?.fold(0) { n, c -> n * 10 + Character.digit(c, 10) }

    /** [said]: what the recogniser wrote down. Null: not understood. */
    fun of(said: String): WakeReply? {
        val flat = java.text.Normalizer.normalize(said, java.text.Normalizer.Form.NFC).lowercase(java.util.Locale.ROOT).replace("'", "").replace("’", "")
        // Tamil vowel signs are marks, no letters: they belong to the word. "5min" and "twenty-five" are two words each.
        val words = Regex("[0-9௦-௯]+|[\\p{L}\\p{M}]+").findAll(flat).map { it.value }.toList()
        if (words.isEmpty() || words.size > 40) return null
        val not = words.any { it in NOT }
        val unit = words.any { it in MINUTES }; val hour = words.any { it in HOURS }
        // The recogniser sometimes breaks one long word into two.
        val awake = (words.any { it in AWAKE } || words.zipWithNext().any { (a, b) -> a + b in AWAKE }) && !(words.contains("wake") && !words.contains("awake"))
        val ago = words.any { it == "ago" || it == "since" || it == "munnadi" || it == "முன்னாடி" }

        // The largest number that has a unit, "twenty five" being one number.
        val said1 = ArrayList<Int>(); var i = 0
        while (i < words.size) {
            var n = number(words[i])
            if (n != null) { val next = words.getOrNull(i + 1)?.let(::small); if (n in listOf(20, 30, 40, 50) && next != null && words[i].none(Char::isDigit)) { n += next; i++ }; said1 += n }
            i++
        }
        if (!ago) {
            if (hour && words.any { it in HALF }) return Later(30)
            if (hour && words.any { it in QUARTER }) return Later(15)
            if (hour && said1.singleOrNull() == 1 && !unit) return Later(60)
            if (hour && !unit && said1.isNotEmpty()) return null // "wake me at seven": that is no answer to be guessed
            // "I woke at five" says no minutes; "five" alone does.
            if (said1.isNotEmpty() && (unit || !awake)) return said1.distinct().singleOrNull()?.takeIf { it in 1..Wakes.MOST_NAP }?.let(::Later)
        }
        val stop = words.any { it in STOP }
        val later = words.any { it in LATER }
        return when {
            not && (awake || words == listOf("no") || words.size == 1) -> Later(LITTLE) // not awake
            not && stop -> null // "don't stop"
            not && later -> if (words.any { it.startsWith("sleep") || it == "asleep" }) WakeReply.Awake.takeIf { awake || words.contains("asleep") || words.contains("sleeping") } else null
            not -> null
            later -> Later(LITTLE)
            awake -> WakeReply.Awake
            stop -> WakeReply.Stop
            words.any { it in YES } && words.all { it in YES || it in NOW || it == "i" || it == "am" || it == "im" } -> WakeReply.Awake
            else -> null
        }
    }
    private fun small(w: String) = NUMBERS[w]?.takeIf { it in 1..9 }
    private fun Later(n: Int) = WakeReply.Later(n)
}
