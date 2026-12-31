package app.relay.ai

/**
 * How far somebody is with what they are about: on the way, there, busy with it, done, on the way back, home. With it a sentence is understood to have
 * been told in other words ("I'm at the counter" says "reached the hotel"), or to be past ("got the parcel, coming home"). English, Tamil and Tamil in
 * Latin letters. Plain Kotlin; it only recognises. What it does not understand says nothing, and nothing follows from it.
 */
internal object Course {
    enum class Step { GOING, THERE, BUSY, DONE, BACK, HOME }

    /** [least] and [most]: the first and the last step the words speak of. [about]: known subjects; [other]: whether words of weight stand there that are not known. [bare]: only "leaving", without from where or where to. */
    class State(val least: Step?, val most: Step?, val about: Set<String>, val other: Boolean, val bare: Boolean, val from: Boolean, val question: Boolean, val yes: Boolean)

    private fun words(s: String) = s.trim().split(Regex("\\s+")).map { it.replace('_', ' ') }
    private val STEPS: Map<Step, List<String>> = mapOf(
        Step.GOING to words("leaving left starting started going heading omw on_my_way on_the_way coming walking driving riding kelambiten kelambitten kilambiten kilambitten kelambitom kelamburen kilamburen poren poitu poittu varen vandhutu vanthutu கிளம்பிட்டேன் கிளம்புறேன் போறேன் வரேன் வந்துட்டு போயிட்டு"),
        Step.THERE to words("reached arrived reach reaching i'm_here im_here am_here i'm_at im_at am_at standing vandhuten vandhutten vanthuten vanthutten vandhachu vanthachu vandhutom inga_iruken inga_irukken la_iruken la_irukken வந்துட்டேன் வந்தாச்சு இங்க_இருக்கேன் ல_இருக்கேன்"),
        Step.BUSY to words("waiting ordering ordered order_pannitu order_panniten collecting collect picking buying paying billing counter queue packing preparing token inside sitting ready_aaguthu wait_pannitu wait_panren vaangitu vanguren vaanguren காத்துட்டு வாங்கிட்டு வாங்குறேன்"),
        Step.DONE to words("got parcel_ready order_ready food_ready parcel_is_ready order_is_ready food_is_ready collected picked bought received paid finished done completed over packed ate vaangiten vaangitten vangiten vangitten vaangiyachu vaangitom eduthuten eduthutten mudinjudhu mudinjuduchu mudinjiruchu mudichiten mudichitten sapten saapten வாங்கிட்டேன் வாங்கியாச்சு எடுத்துட்டேன் முடிஞ்சுது முடிஞ்சிடுச்சு முடிச்சிட்டேன் சாப்பிட்டேன்"),
        Step.BACK to words("returning heading_back going_back coming_back on_my_way_back on_the_way_back way_back thirumbi திரும்பி"),
    )
    private val SUBJECTS: Map<String, List<String>> = mapOf(
        "food" to words("hotel restaurant mess canteen cafe bakery parcel takeaway order food dinner lunch breakfast tiffin meal meals biryani briyani biriyani parotta parota dosa dosai idli idly chapati chapathi noodles pizza burger tea coffee juice snacks chutney sambar counter sapadu saapadu ஹோட்டல் பார்சல் சாப்பாடு பிரியாணி பரோட்டா தோசை இட்லி டிபன் டீ காபி"),
        "work" to words("office ofc work meeting desk shift client site factory velai ஆபீஸ் வேலை மீட்டிங்"),
        "learn" to words("college school class tuition library campus exam காலேஜ் ஸ்கூல் கிளாஸ்"),
        "shop" to words("shop store market mall supermarket groceries vegetables milk kadai kadaila kadaiku கடை கடைக்கு கடைல பால்"),
        "care" to words("hospital clinic doctor pharmacy medical medicine medicines tablets ஹாஸ்பிடல் டாக்டர் மருந்து"),
        "ride" to words("station airport bus train flight stop platform ஸ்டேஷன் பஸ் டிரெயின்"),
        "play" to words("gym ground turf court pool park practice ஜிம்"),
        "pray" to words("temple kovil koil church mosque கோவில் கோயில்"),
    )
    private val HOME = words("home house veetuku veetukku veettukku veetla veettula veetula veedu வீட்டுக்கு வீட்ல வீட்டுல வீடு").toSet()
    private val FROM = Regex(" (?:leaving|left|starting|started)(?: from)?(?: my| the)? (?:home|house) | veet\\S* (?:irundhu|irunthu|vittu|kelamb\\S*|kilamb\\S*) | வீட்(?:ல|டுல) (?:இருந்து|கிளம்\\S*) ")
    /** Not so far yet, or only meant to be. */
    private val PLANNED = Regex(" (?:not|no|didn't|didnt|haven't|havent|hasn't|isn't|don't|won't|yet|will|i'll|ill|gonna|about to|going to|soon|almost|nearly|when|once|before|if|should|innum|illa|illai|varala|varalai|vaangala|mudiyala|varuven|இன்னும்|இல்ல|இல்லை|வரல|வாங்கல) ")
    private val CLAUSE = Regex("[.,;!?\\n]+|\\s(?:and|but|then|so|aana|apram|appuram|அப்புறம்|ஆனா)\\s", RegexOption.IGNORE_CASE)

    private fun steps(line: String) = STEPS.filterValues { all -> all.any { " $it " in line } }.keys

    private fun step(line: String): Step? {
        val found = steps(line); if (found.isEmpty() && HOME.none { " $it " in line }) return null
        val home = HOME.any { " $it " in line }; val planned = PLANNED.containsMatchIn(line)
        if (planned) return when { Step.THERE in found -> Step.GOING; Step.DONE in found || Step.BUSY in found || Step.BACK in found -> Step.BUSY; else -> null }
        if (home) return when { FROM.containsMatchIn(line) -> Step.GOING; Step.THERE in found || " at home " in line || Regex(" (?:veetla|வீட்ல|வீட்டுல) ").containsMatchIn(line) && found.isEmpty() || " back home " in line && found.isEmpty() -> Step.HOME; Step.GOING in found || Step.BACK in found -> Step.BACK; else -> found.maxOrNull() }
        return found.maxOrNull()
    }

    private val kept = object : LinkedHashMap<String, State>(256, 0.75f, true) { override fun removeEldestEntry(x: MutableMap.MutableEntry<String, State>) = size > 1_000 }
    @Synchronized fun read(text: String): State = kept.getOrPut(text) {
        val said = Sayings.read(text)
        fun line(s: String) = " " + Sayings.read(s).spoken.joinToString(" ") { it.raw } + " "
        val whole = line(text); val all = text.split(CLAUSE).filter { it.isNotBlank() }.map(::line).mapNotNull(::step)
        val about = SUBJECTS.filterValues { l -> l.any { " $it " in whole } }.keys + (if (HOME.any { " $it " in whole }) setOf("home") else emptySet())
        val known = STEPS.values.flatten().flatMapTo(HashSet()) { it.split(' ') } + SUBJECTS.values.flatten() + HOME
        val other = said.spoken.any { w -> w.raw.length > 2 && w.raw !in known && w.form == null }
        val from = FROM.containsMatchIn(whole)
        State(all.minOrNull(), all.maxOrNull(), about, other, all.maxOrNull() == Step.GOING && about.isEmpty() && !other && LEAVES.containsMatchIn(whole), from, said.question, said.has("yes") && said.only("yes"))
    }
    private val LEAVES = Regex(" (?:leaving|left|starting|started|kelamb\\S*|kilamb\\S*|கிளம்\\S*) ")

    /** Whether [m], said by the same person since, tells what [s] would tell, or shows that it is past. */
    fun tells(s: State, m: State): Boolean {
        val want = s.least ?: return false; val got = m.most ?: return false
        if (m.question || m.from) return false
        if (m.bare) return want in Step.THERE..Step.DONE
        if (got == Step.HOME || got == Step.BACK) return want < got && "home" !in s.about || got == Step.HOME && want == Step.HOME
        if (got < want) return false
        if (s.from && want == Step.GOING && got == Step.THERE) return true // whoever has arrived somewhere has left home
        val shared = s.about.any { it in m.about }
        return shared || s.about.isEmpty() && got == Step.THERE || m.about.isEmpty() && !m.other
    }
    /** Whether the other one shows with [m] that they know what [s] would tell: "is the parcel ready?" is asked of somebody who is there. "Waiting for dinner" shows nothing. */
    fun knows(s: State, m: State): Boolean {
        val want = s.least ?: return false; val got = m.most ?: return false
        return want in Step.THERE..Step.BUSY && got == Step.DONE && s.about.any { it in m.about }
    }
    /** What a plain "yes" to the question [q] says. */
    fun agreed(q: State) = State(q.least, q.most, q.about, q.other, q.bare, q.from, false, false)
}
