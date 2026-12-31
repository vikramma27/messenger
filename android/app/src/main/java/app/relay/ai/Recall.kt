package app.relay.ai

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Finds what was said, without any model: takes a question apart, weighs messages against it and lifts the asked thing out of the
 * words, a day, a place, a number, a password. It only picks from what stands there and says nothing of its own.
 * Plain Kotlin without Android, for English, Tamil and Tamil in Latin letters.
 */
object Recall {
    enum class Want { BIRTHDAY, WHEN, TIME, WHERE, PHONE, NUMBER, MAIL, LINK, MONEY, MANY, WHO, THING, SAID }

    /** One message. [who] wrote it, [chat] is the name of the chat it stands in. */
    class Line(val key: Long, val text: String, val who: String, val chat: String, val mine: Boolean, val at: Long, val group: Boolean = false)

    /** One word of a question with its other names. [light]: a word that says little, such as "going". */
    class Topic(val word: String, val same: List<String>, val person: Boolean, val light: Boolean)

    /** A question taken apart: what is wanted, about what, and whose it is. [own]: the asker's own. [since]: only what was written in these days. */
    class Asked(val want: Want, val about: List<Topic>, val persons: List<Topic>, val own: Boolean, val my: Boolean, val said: Boolean, val since: ClosedRange<LocalDate>?, val people: Set<String>, val address: Boolean) {
        /** A birthday, a number, an address: it belongs to somebody, and whose it is decides. */
        val personal get() = want in PERSONAL || address
        internal val sign get() = if (address) ADDRESSED else KEYS[want]?.sign
        /** What such a thing is called in a message, to look it up. */
        val called: List<String> get() = if (address) KEYS.getValue(Want.WHERE).terms else KEYS[want]?.terms.orEmpty()
        /** A question about nothing: there is no word in it to look for. */
        val empty get() = about.isEmpty() && persons.isEmpty() && !own && want != Want.BIRTHDAY && !(address || want == Want.LINK)
        /** Only persons are named: "What did Contact say?" */
        val onlyPersons get() = !personal && about.isNotEmpty() && about.all { it.person }
    }

    /** What a message gives. [met]: how much of the question it covers, 0 to 1. [said] stands in it word for word; [means] is the day it comes to. [whole]: the sentence, nothing smaller was found. */
    class Fit(val line: Line, val met: Double, val said: String?, val means: String?, val whole: Boolean, val score: Double) { val sure get() = met >= SURE && said != null }

    const val SURE = 0.66

    // ---- letters and words

    private const val L = "(?<![\\p{L}\\p{M}\\p{N}])"
    private const val R = "(?![\\p{L}\\p{M}\\p{N}])"
    private fun word(p: String) = Regex("$L(?:$p)$R", RegexOption.IGNORE_CASE)
    /** Begins so; Tamil hangs its endings on the word. */
    private fun open(p: String) = Regex("$L(?:$p)[\\p{L}\\p{M}]*", RegexOption.IGNORE_CASE)
    private val TOKEN = Regex("[\\p{L}\\p{M}\\p{N}]+")
    private val TAMIL = Regex("[\\u0B80-\\u0BFF]")

    private class Key(val sign: Regex, val terms: List<String>)

    private val BIRTH = open("birth ?da(?:y|te)|date of birth|birth|b'?day|dob|born|(?:pirantha|pirandha|piranda|porantha|porandha|poranda|poranthe)(?: ?(?:naal|nal|thethi|date))?|பிறந்த(?: ?(?:நாள்|தேதி))?|பொறந்த(?: ?நாள்)?")
    private val NUMBERED = open("(?:phone|mobile|cell|contact|telephone|landline|போன்|மொபைல்) ?(?:numbers?|num|no|nambar|namber|நம்பர்|எண்)|ph\\.? ?no|numbers?|nambar|namber|நம்பர்|phone|mobile|போன்|மொபைல்|கைபேசி|call")
    private val MAILED = open("e-?mail|mail ?id|gmail|மின்னஞ்சல்|மெயில்")
    private val ADDRESSED = open("address|mugavari|முகவரி|அட்ரஸ்")
    /** What marks a personal thing in a message, and what to look it up by. */
    private val KEYS = mapOf(
        Want.BIRTHDAY to Key(BIRTH, listOf("birth", "bday", "b-day", "dob", "born", "pirantha", "pirandha", "piranda", "porantha", "porandha", "poranda", "பிறந்த", "பொறந்த")),
        Want.PHONE to Key(NUMBERED, listOf("number", "phone", "mobile", "nambar", "call", "நம்பர்", "போன்", "எண்")),
        Want.MAIL to Key(MAILED, listOf("mail", "email", "e-mail", "gmail", "மின்னஞ்சல்", "மெயில்")),
        Want.LINK to Key(word("links?|website|url|லிங்க்"), listOf("http", "www")),
        Want.WHERE to Key(ADDRESSED, listOf("address", "mugavari", "முகவரி", "அட்ரஸ்")),
    )
    private val PERSONAL = setOf(Want.BIRTHDAY, Want.PHONE, Want.MAIL)

    /** Words for the same thing. The first of a row says nothing more than the others. */
    private val SAME = listOf(
        "birthday bday born birth pirantha pirandha porantha porandha பிறந்த பொறந்த", "wedding marriage married kalyanam kalyana thirumanam கல்யாண திருமண", "meeting meet appointment sandhippu சந்திப்பு சந்திக்க மீட்டிங்", "doctor dr hospital clinic டாக்டர் மருத்துவ ஆஸ்பத்திரி",
        "mother mom mum mummy amma அம்மா", "father dad daddy appa அப்பா", "brother bro anna thambi அண்ணா அண்ணன் தம்பி", "sister sis akka thangachi thangai அக்கா தங்கை தங்கச்சி",
        "wife manaivi pondatti மனைவி பொண்டாட்டி", "husband kanavan purushan கணவ புருஷ", "son paiyan மகன் பையன்", "daughter ponnu மகள் பொண்ணு", "grandmother grandma granny paatti பாட்டி", "grandfather grandpa thatha தாத்தா",
        "house home flat apartment veedu veetu veetla வீடு வீட்டு வீட்ல", "rent vaadagai vadagai வாடகை", "key keys saavi chavi சாவி", "address mugavari முகவரி அட்ரஸ்", "price cost costs rate vilai விலை",
        "food saapadu sapadu சாப்பாடு", "exam test pariksha paritchai பரீட்சை தேர்வு எக்ஸாம்", "party function vizha விழா பார்ட்டி", "password passcode passwd pwd பாஸ்வேர்ட் கடவுச்சொல்", "wifi wi-fi வைஃபை வைபை",
        "car vandi வண்டி கார்", "job work office velai வேலை ஆபீஸ்", "movie film cinema padam படம் சினிமா", "trip travel tour journey payanam பயணம் ட்ரிப்", "gift present parisu பரிசு கிப்ட்", "umbrella kudai குடை",
        "flight plane விமான ஃப்ளைட்", "train rayil ரயில் ட்ரெயின்", "bus பஸ் பேருந்து", "school palli பள்ளி ஸ்கூல்", "college kalloori கல்லூரி காலேஜ்", "money panam kaasu பணம் காசு", "medicine tablet marundhu marunthu மருந்து மாத்திரை",
        "colour color niram நிறம் கலர்", "favourite favorite fav pudicha pidicha பிடித்த புடிச்ச", "ticket டிக்கெட்", "shop store kadai கடை", "temple kovil koil கோவில் கோயில்",
    ).map { it.split(' ') }
    /** The everyday words of the table that stand in Latin letters. */
    internal fun everyday() = SAME.flatten().filter { w -> w.length > 2 && !TAMIL.containsMatchIn(w) }
    private val FAMILY = setOf("mother", "father", "brother", "sister", "wife", "husband", "son", "daughter", "grandmother", "grandfather")
    private val LIGHT = ("go going goes went gone come comes coming came bring bringing get getting take taking make making start starts starting begin begins leave leaving left reach reaching arrive arriving happen happening happened " +
        "visit give gave given lend lent put kept keep keeping stay staying live lives living pay paid paying buy bought planned plan like likes price cost costs rate exact full real new old next varum varuva poren pora poga vara vandhu").split(' ').toSet()

    private val ENDINGS_TA = listOf("த்துக்கும்", "த்துக்கு", "த்தோட", "த்துல", "த்தில்", "த்தை", "வுடைய", "யுடைய", "ுடைய", "க்கும்", "க்கு", "வோட", "யோட", "ோட", "ில்", "ும்", "ம்", "யை", "வை", "ை")
    private val ENDINGS_TL = listOf("athukku", "athuku", "athula", "athoda", "ukku", "uku", "kku", "voda", "yoda", "oda", "am")
    private val WHOLE = setOf("evening", "morning", "wedding", "building", "ceiling", "string", "spring", "king", "ring", "need", "seed", "speed")

    /** A word without its ending, so that "kalyanathuku" finds "kalyanam" and "keys" finds "key". */
    internal fun stem(w: String, tanglish: Boolean): String {
        fun cut(ends: List<String>, least: Int) = ends.firstOrNull { w.endsWith(it) && w.length - it.length >= least }?.let { w.dropLast(it.length) }
        if (TAMIL.containsMatchIn(w)) return cut(ENDINGS_TA, 3) ?: w
        if (tanglish) cut(ENDINGS_TL, 4)?.let { return it }
        if (w in WHOLE || w.any { it.isDigit() }) return w
        return cut(listOf("ing", "ies", "ed"), 4) ?: if (w.length > 3 && w.endsWith("s") && !w.endsWith("ss") && !w.endsWith("us") && !w.endsWith("is")) w.dropLast(1) else w
    }

    /** The first of the words that mean the same thing as [w], or null: "amma" and "mom" are both "mother". */
    internal fun kin(w: String): String? { val t = stem(w, true); return SAME.firstOrNull { r -> r.any { it == w || it == t } }?.first() }

    private fun begins(token: String, w: String) = if (w.length > 3 || TAMIL.containsMatchIn(w)) token.startsWith(w) else token == w || token == w + "s"

    // ---- the question

    private val Q_TIME = word("(?:at )?what time|which time|enna (?:neram|time)|(?:neram|time) enna|(?:ethana|ethanai|evlo|enna) mani(?:kku|ku)?|(?:எத்தனை|என்ன) மணி(?:க்கு)?|என்ன நேரம்")
    private val Q_WHEN = word("when(?:'?s)?|what(?: is|'s|’s)? the date|what (?:day|date)|which (?:day|date)|date|eppo|eppa|epo|eppadhu|eppodhu|eppothu|ennaikku|enaikku|ennaiku|enaiku|enniku|எப்போ|எப்போது|எப்ப|எப்பொழுது|என்னைக்கு|என்னிக்கு|எந்த நாள்|எந்த தேதி|என்ன தேதி|தேதி")
    private val Q_WHERE = word("where(?:'?s)?|which place|what place|venue|location|address|enga|enge|engae|engha|yenga|mugavari|எங்க|எங்கே|எங்கு|எந்த இடம்|முகவரி|அட்ரஸ்")
    private val Q_ADDRESS = word("address|mugavari|முகவரி|அட்ரஸ்")
    private val Q_LINK = word("links?|website|web ?site|url|லிங்க்")
    private val Q_MONEY = word("how much|price|cost|costs|amount|rent|fees?|salary|budget|evlo|evvalavu|evalavu|evalo|எவ்வளவு|எவ்ளோ|விலை|வாடகை|vaadagai|vadagai")
    private val Q_MANY = word("how many|ethana|ethanai|எத்தனை")
    private val Q_PHONE = word("(?:phone|mobile|cell|contact|telephone|landline|போன்|மொபைல்) ?(?:numbers?|num|no|nambar|namber|நம்பர்|எண்)|ph\\.? ?no")
    private val Q_NUMBER = word("numbers?|nambar|namber|நம்பர்|எண்")
    private val Q_WHO = word("who(?:'?s)?|whom|yaar|yaaru|யார்|யாரு")
    private val Q_WHAT = word("what|what's|what’s|whats|which|enna|என்ன|எது")
    private val Q_SAID = word("say|says|said|tell|told|write|wrote|written|talk|talks|talked|talking|discuss|discussed|discussing|discussion|mention|mentioned|speak|spoke|spoken|chatted|conversation|messages?|chats?|about|regarding|sonna|sonnan|sonnaan|sonnanga|sonnaanga|pesinom|pesunom|pesina|pathi|சொன்ன|சொன்னான்|சொன்னாள்|சொன்னாங்க|சொன்னார்|பேசின|பேசினோம்|பத்தி|பற்றி")
    private val VOICED = word("said|say|says|told|tell|wrote|write|mentioned|asked|sent|sonna|sonnan|sonnaan|sonnanga|sonnaanga|sonnadhu|சொன்னது|சொன்னாங்க|சொன்னான்|சொன்னாள்")
    /** Things that have a word or a number of their own: asked for with the bare name, too. */
    private val NAMED = word("password|passcode|passwd|pwd|pin|pin code|pincode|code|otp|pnr|size|blood group|username|user id|colour|color|brand|model|பாஸ்வேர்ட்|கடவுச்சொல்")
    private val LAST: List<Pair<Regex, (LocalDate) -> ClosedRange<LocalDate>>> = listOf(
        word("yesterday|nethu|netthu|nethikku|நேத்து|நேற்று") to { d: LocalDate -> d.minusDays(1)..d.minusDays(1) },
        word("last week|pona vaaram|போன வாரம்|கடந்த வாரம்") to { d: LocalDate -> d.minusDays(14)..d.minusDays(1) },
        word("last month|pona maasam|போன மாசம்|கடந்த மாதம்") to { d: LocalDate -> d.minusMonths(1).withDayOfMonth(1)..d.withDayOfMonth(1).minusDays(1) },
        word("today|innaikku|innaiku|inniku|இன்னைக்கு|இன்னிக்கு|இன்று") to { d: LocalDate -> d..d },
    )

    /** Words that only belong to the kind of a question and need not stand in a message. */
    private val PLAIN = mapOf(
        Want.BIRTHDAY to "birth birthday birthdate birthdays date day dob bday born naal thethi party நாள் தேதி", Want.WHEN to "date day time thethi naal தேதி நாள்", Want.TIME to "time mani neram clock மணி நேரம்",
        Want.WHERE to "place location venue address mugavari முகவரி அட்ரஸ் இடம் idam", Want.PHONE to "phone mobile cell telephone landline number numbers num no nambar namber நம்பர் எண் போன் மொபைல் ph", Want.NUMBER to "number numbers no nambar namber நம்பர் எண்",
        Want.MAIL to "mail email id gmail address e மின்னஞ்சல் மெயில் ஐடி", Want.LINK to "link links website url site web லிங்க்", Want.MONEY to "much amount money cash panam kaasu பணம் காசு evlo evvalavu evalavu evalo எவ்வளவு எவ்ளோ", Want.MANY to "many ethana ethanai எத்தனை",
        Want.WHO to "", Want.THING to "", Want.SAID to "",
    ).mapValues { it.value.split(' ').toSet() }

    /** The feast and what belongs to it, not the day. */
    private val AROUND_BIRTH = word("gifts?|presents?|cake|party|function|dinner|lunch|trip|celebrations?|parisu|பரிசு|பார்ட்டி")
    private val FEAST = Regex("^ +(?:party|function|dinner|lunch|trip|celebrations?|cake|gifts?|presents?|treat|பார்ட்டி)$R", RegexOption.IGNORE_CASE)
    private val PAST = Regex("$L(?:did|was|were|said|told|wrote|sent|talked|discussed|spoke|sonna\\p{L}*|pesin\\p{L}*|சொன்ன[\\p{L}\\p{M}]*|பேசி[\\p{L}\\p{M}]*)$R")
    private val TANGLISH = Regex("$L(?:eppo|enga|evlo|ethana|yaaru?|pathi|\\p{L}+oda)$R")
    private val POSSESSED = word("my|your|his|her|their|the|en|என்|exact")
    /** What goes before a question and says nothing: "Can you tell me". */
    private val POLITE = Regex("^(?:(?:please|pls|plz|kindly|hey|hi|hello|ok|can|could|would|will|do|you|i want to know|i need to know|i need|i forgot|let me know|remind me|tell me|show me|give me|find me|find|search for|search|know|check)[ ,]+)+")
    /** What a friend is called beside the name: "my friend Host". */
    private val BESIDE = setOf("friend", "buddy", "colleague", "cousin", "uncle", "aunt", "aunty", "neighbour", "neighbor", "boss", "sir", "madam", "mr", "mrs", "ms", "nanban", "thozhi")
    private val GIVE = listOf("give", "gave", "given")
    /** "What colour is the car?" is answered by "The car is red". */
    private val LOOKS = setOf("colour", "color", "size", "brand", "model")
    private val SELF = word("my|mine|en|ennoda|enoda|என்|என்னோட|என்னுடைய")

    /** Takes a question apart. [people] are the names of this person's contacts, [today] the day it is asked, [within] the person whose chat is asked about. */
    fun ask(question: String, people: Collection<String> = emptyList(), today: LocalDate = LocalDate.now(), within: String? = null): Asked {
        val q = question.lowercase().replace('’', '\'').trim().replace(POLITE, "")
        val names = people.flatMap { n -> TOKEN.findAll(n.lowercase()).map { it.value } }.filter { it.length > 1 }.toSet()
        val tanglish = Simple.language(question) != "en" || TANGLISH.containsMatchIn(q)
        val said = Q_SAID.containsMatchIn(q)
        val pointed = Q_TIME.containsMatchIn(q) || Q_WHEN.containsMatchIn(q)
        val birth = BIRTH.find(q)?.takeIf { !AROUND_BIRTH.containsMatchIn(q) }?.takeIf { b ->
            // The day itself is asked for, not a present for it: somebody stands right beside the word, or "when" is asked.
            pointed || ((!Q_WHERE.containsMatchIn(q) && !Q_WHO.containsMatchIn(q) && !said && !Q_MONEY.containsMatchIn(q)) && (q.substring(0, b.range.first).trimEnd().let { p -> p.isEmpty() || p.endsWith("'s") || p.endsWith("oda") || p.endsWith("ோட") || POSSESSED.findAll(p).any { it.range.last == p.length - 1 } || names.any { p.endsWith(it) } } || q.substring(b.range.last + 1).trimStart().let { it.startsWith("of ") || it.startsWith("for ") || it.isEmpty() || it.startsWith("?") }))
        }
        val want = when {
            birth != null && !Q_WHERE.containsMatchIn(q) -> Want.BIRTHDAY
            Q_TIME.containsMatchIn(q) -> Want.TIME
            MAILED.containsMatchIn(q) && !Q_WHEN.containsMatchIn(q) && !said -> Want.MAIL
            Q_WHERE.containsMatchIn(q) -> Want.WHERE
            Q_PHONE.containsMatchIn(q) -> Want.PHONE
            Q_WHEN.containsMatchIn(q) -> Want.WHEN
            Q_WHO.containsMatchIn(q) -> Want.WHO
            Q_MANY.containsMatchIn(q) -> Want.MANY
            Q_LINK.containsMatchIn(q) -> Want.LINK
            Q_MONEY.containsMatchIn(q) && !said -> Want.MONEY
            Q_NUMBER.containsMatchIn(q) -> Want.NUMBER
            said -> Want.SAID
            Q_WHAT.containsMatchIn(q) || NAMED.containsMatchIn(q) -> Want.THING
            else -> Want.SAID
        }
        val since = if (pointed || !PAST.containsMatchIn(q)) null else LAST.firstOrNull { it.first.containsMatchIn(q) }
        val rest = (if (since != null) q.replace(since.first, " ") else q).let { if (want == Want.PHONE) it.replace(Q_PHONE, " ") else it } // "contact number": there the word is no name
        val drop = PLAIN.getValue(want)
        val called = TOKEN.findAll(q).any { it.value in names }
        val topics = Simple.words(rest).filter { it !in drop && !(called && it in BESIDE) && !(want == Want.BIRTHDAY && BIRTH.matches(it)) }.map { w ->
            val s = stem(w, tanglish)
            val name = names.any { it == w || it == s || (w.length > 3 && it.startsWith(w)) }
            val row = if (name) null else SAME.firstOrNull { r -> r.any { it == w || it == s || (TAMIL.containsMatchIn(it) && w.startsWith(it)) } }
            val person = name || row?.first() in FAMILY
            Topic(w, (row.orEmpty() + s + (if (s in GIVE) GIVE else emptyList())).distinct(), person, w in LIGHT || s in LIGHT || (want == Want.THING && s in LOOKS))
        }
        // A number that is not of a thing is somebody's telephone number.
        val kind = if (want == Want.NUMBER && topics.isNotEmpty() && topics.all { it.person }) Want.PHONE else want
        val address = kind == Want.WHERE && Q_ADDRESS.containsMatchIn(q)
        val personal = kind in PERSONAL || address
        val my = SELF.containsMatchIn(q)
        val own = personal && my && topics.none { it.person }
        val persons = if (!personal) emptyList() else topics.filter { it.person }.ifEmpty { // asked inside one chat, it is about whoever is there
            within?.takeIf { !own && topics.isEmpty() }?.let { n -> TOKEN.find(n.lowercase())?.value }?.let { listOf(Topic(it, listOf(it), true, false)) }.orEmpty() }
        return Asked(kind, topics - persons.toSet(), persons, own, my, said, since?.second?.invoke(today), names, address)
    }

    // ---- days and times

    private const val MONTH = "jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sept?(?:ember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?|ஜனவரி|பிப்ரவரி|மார்ச்|ஏப்ரல்|மே|ஜூன்|ஜூலை|ஆகஸ்ட்|செப்டம்பர்|அக்டோபர்|நவம்பர்|டிசம்பர்"
    private val TA_MONTHS = listOf("ஜனவரி", "பிப்ரவரி", "மார்ச்", "ஏப்ரல்", "மே", "ஜூன்", "ஜூலை", "ஆகஸ்ட்", "செப்டம்பர்", "அக்டோபர்", "நவம்பர்", "டிசம்பர்")
    private fun month(s: String) = TA_MONTHS.indexOf(s).takeIf { it >= 0 }?.plus(1) ?: (listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec").indexOf(s.lowercase().take(3)) + 1)
    private const val TH = "(?:st|nd|rd|th|ஆம்|ம்|ந்தேதி)?"
    private const val WEEKDAYS = "mon(?:day)?|tue(?:s(?:day)?)?|wed(?:nesday)?|thu(?:r(?:s(?:day)?)?)?|fri(?:day)?|saturday|sunday|thingal(?: ?k[ie]lamai)?|sevvai(?: ?k[ie]lamai)?|[bp]udhan(?: ?k[ie]lamai)?|viya[lz]h?an(?: ?k[ie]lamai)?|velli(?: ?k[ie]lamai)?|sani(?: ?k[ie]lamai)|nya+[iy]+[rt]+[iru]*(?: ?k[ie]lamai)?|திங்கட்கிழமை|திங்கள்?(?:கிழமை)?|செவ்வாய்?(?:கிழமை)?|புதன்?(?:கிழமை)?|வியாழன்?(?:கிழமை)?|வியாழக்கிழமை|வெள்ளி(?:க்கிழமை|கிழமை)?|சனிக்?கிழமை|ஞாயிறு|ஞாயிற்றுக்கிழமை"
    private fun weekday(s: String): DayOfWeek? = listOf("mon|thing|திங்", "tue|sev|செவ்", "wed|budh|pudh|புத", "thu|viya|வியா", "fri|vell|வெள்", "sat|sani|சனி", "sun|nya|ஞாயி").indexOfFirst { p -> p.split('|').any { s.lowercase().startsWith(it) } }.takeIf { it >= 0 }?.let { DayOfWeek.of(it + 1) }

    private val D_WORDS = word("([0-9]{1,2}) ?$TH(?: of)? ?($MONTH)(?:,? ?([0-9]{4})(?![0-9]))?")
    private val D_WORDS2 = word("($MONTH)\\.? ?(?:the )?([0-9]{1,2}) ?(?:st|nd|rd|th)?(?![0-9:.][0-9])(?:,? ?([0-9]{4})(?![0-9]))?")
    private val D_ISO = word("([0-9]{4})-([0-9]{1,2})-([0-9]{1,2})")
    private val D_FULL = word("([0-9]{1,2})([/.-])([0-9]{1,2})\\2([0-9]{4}|[0-9]{2})")
    private val D_SHORT = word("([0-9]{1,2})/([0-9]{1,2})(?!/)")
    private val D_NTH = word("([0-9]{1,2})(?:st|nd|rd|th)(?! (?:floor|street|cross|main|block|standard|class|std|time|row|one))|([0-9]{1,2}) ?(?:aam |ஆம் |ம் )?(?:thethi|theedhi|theethi|தேதி)(?:க்கு)?")
    private val D_NEAR = listOf(
        word("day after tomorrow|naalanaikku|naalanaiku|naalanniku|naalaannaikku|நாளன்னைக்கு|நாளை மறுநாள்|நாளைன்னைக்கு") to 2L,
        word("tomorrow|tmrw|tmr|tomo|tmrow|naalaikku|naalaiku|naalaiki|nalaikku|nalaiku|nalaiki|naalai|nalai|நாளை|நாளைக்கு|நாளைக்கி") to 1L,
        word("today|tonight|innaikku|innaiku|inniku|innikku|இன்று|இன்னைக்கு|இன்னிக்கு") to 0L,
        word("yesterday|nethu|netthu|nethikku|நேத்து|நேற்று") to -1L,
    )
    private val D_WEEK = word("(?:(this|next|coming|last|intha|indha|adutha|aduththa|pona|இந்த|அடுத்த|போன) )?($WEEKDAYS)")
    private val D_EVERY = word("(?:[0-9]{1,2}(?:st|nd|rd|th)? of )?(?:every|each) (?:$WEEKDAYS|day|week|weekend|month|year|morning|evening|night)")
    private val D_LOOSE = word("(?:next|this|coming|adutha|aduththa|indha|intha|அடுத்த|இந்த) (?:week(?:end)?|month|year|vaaram|maasam|varusham|வாரம்|மாசம்|மாதம்|வருஷம்)|in (?:a|two|three|four|[0-9]{1,2}) (?:days?|weeks?|months?)|(?:$MONTH) [0-9]{4}")

    private const val COUNT = "one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve"
    private const val PART = "(?:(?:in the |at )?(?:early )?(?:morning|evening|afternoon|night|noon))"
    private const val PART_TA = "kaalaila|kaalai|kalaila|maalaila|maalai|malaila|madhyanam|mathiyam|saayangalam|sayangalam|saayandhram|rathiri|raathiri|iravu|night|evening|morning|காலையில|காலைல|காலை|மாலையில|மாலை|மதியம்|சாயங்காலம்|சாயந்திரம்|ராத்திரி|இரவு|நைட்"
    private val T_ALL = listOf(
        word("(?:(?:$PART_TA) )?[0-9]{1,2}(?:[:.][0-9]{2})? ?(?:mani(?: ?(?:kku|ku))?|மணி(?:க்கு)?)"),
        word("[0-9]{1,2}(?:[:.][0-9]{2})? ?(?:am|pm|a\\.m\\.?|p\\.m\\.?|o'?clock)(?: $PART)?"),
        word("[0-9]{1,2}:[0-9]{2}(?: (?:hrs|hours))?(?: $PART)?"),
        word("(?:half past|quarter past|quarter to) (?:$COUNT|[0-9]{1,2})(?: $PART)?"),
        word("(?<=(?:at|by|around|from|till|until) )(?:$COUNT|[0-9]{1,2}(?:[.:][0-9]{2})?)(?: $PART| sharp| tonight)?(?=\\s*(?:[,;!?)]|\\.(?![0-9])|$|in |on |by |at |near |and |or |for |with |to |from |sharp|today|tomorrow|tonight|we |i |then |$WEEKDAYS))"),
        word("noon|midnight"),
        word("(?<!good )(?:$PART_TA)"),
    )

    private class Day(val at: IntRange, val date: LocalDate?, val told: Boolean, val year: Boolean)

    private fun date(y: Int, m: Int, d: Int) = runCatching { LocalDate.of(y, m, d) }.getOrNull()
    /** Without a year: the one nearest after the message, or shortly before it. */
    private fun near(m: Int, d: Int, from: LocalDate): LocalDate? = (0..4).firstNotNullOfOrNull { date(from.year + it, m, d)?.takeIf { x -> x >= from.minusDays(60) } }

    private fun days(s: String, from: LocalDate): List<Day> {
        val all = ArrayList<Day>()
        fun add(r: IntRange, d: LocalDate?, told: Boolean, year: Boolean) { if (all.none { it.at.first <= r.last && r.first <= it.at.last }) all += Day(r, d, told, year) }
        D_EVERY.findAll(s).forEach { add(it.range, null, false, false) }
        D_WORDS.findAll(s).forEach { x -> val (d, m, y) = x.destructured; val day = if (y.isEmpty()) near(month(m), d.toInt(), from) else date(y.toInt(), month(m), d.toInt()); if (day != null) add(x.range, day, true, y.isNotEmpty()) }
        D_WORDS2.findAll(s).forEach { x -> val (m, d, y) = x.destructured; val day = if (y.isEmpty()) near(month(m), d.toInt(), from) else date(y.toInt(), month(m), d.toInt()); if (day != null) add(x.range, day, true, y.isNotEmpty()) }
        D_ISO.findAll(s).forEach { x -> val (y, m, d) = x.destructured; date(y.toInt(), m.toInt(), d.toInt())?.let { add(x.range, it, false, true) } }
        D_FULL.findAll(s).forEach { x ->
            val a = x.groupValues[1].toInt(); val b = x.groupValues[3].toInt(); val c = x.groupValues[4]
            val y = c.toInt().let { if (c.length == 4) it else if (it > (from.year + 10) % 100) 1900 + it else 2000 + it }
            (date(y, b, a) ?: date(y, a, b))?.let { add(x.range, it, false, true) } // the day comes first, as in India; the other way round only if it cannot be so
        }
        D_SHORT.findAll(s).forEach { x -> val a = x.groupValues[1].toInt(); val b = x.groupValues[2].toInt(); if (x.value != "24/7") (near(b, a, from) ?: near(a, b, from))?.let { add(x.range, it, false, false) } }
        D_NEAR.forEach { (r, n) -> r.findAll(s).forEach { add(it.range, from.plusDays(n), false, true) } }
        D_WEEK.findAll(s).forEach { x ->
            val how = x.groupValues[1].lowercase(); val w = weekday(x.groupValues[2]) ?: return@forEach
            // "Next Friday" is the coming one for some and the one after for others: then no day is claimed.
            val d = if (how == "last" || how == "pona" || how == "போன") from.with(TemporalAdjusters.previous(w)) else if (how == "next" || how == "adutha" || how == "aduththa" || how == "அடுத்த") null else from.with(TemporalAdjusters.next(w))
            add(x.range, d, false, true)
        }
        D_NTH.findAll(s).forEach { x -> val d = (x.groupValues[1].ifEmpty { x.groupValues[2] }).toInt(); if (d in 1..31) add(x.range, (0L..2L).firstNotNullOfOrNull { m -> from.plusMonths(m).let { date(it.year, it.monthValue, d) }?.takeIf { it >= from } }, false, true) }
        D_LOOSE.findAll(s).forEach { add(it.range, null, false, false) }
        // "Monday, 3 March" is one day, told twice.
        return all.sortedBy { it.at.first }.fold(ArrayList()) { l, d -> val b = l.lastOrNull(); if (b != null && d.at.first - b.at.last <= 3) l[l.size - 1] = Day(b.at.first..d.at.last, if (d.told) d.date else b.date ?: d.date, b.told || d.told, b.year || d.year) else l += d; l }
    }

    private fun times(s: String): List<IntRange> {
        val all = ArrayList<IntRange>()
        T_ALL.forEach { r -> r.findAll(s).forEach { x -> if (all.none { it.first <= x.range.last && x.range.first <= it.last }) all += x.range } }
        return all.sortedBy { it.first }
    }

    private val LONG = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.ENGLISH)
    private val FULL = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)
    private val SHORT = DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH)

    // ---- taking a thing out of the words

    private class Got(val at: IntRange, val text: String, val means: String? = null)

    /** How far a thing stands from what was asked about; behind it is nearer than before it, and a comma or an "and" between them parts them. */
    private val PARTED = Regex("[,;]| and | but ", RegexOption.IGNORE_CASE)
    private fun apart(s: String, key: IntRange?, at: IntRange): Int {
        if (key == null) return at.first
        if (at.first <= key.last && key.first <= at.last) return 0
        val between = if (at.first > key.last) s.substring(key.last + 1, at.first) else s.substring(at.last + 1, key.first)
        return between.length + (if (at.first < key.first) 6 else 0) + (if (PARTED.containsMatchIn(between)) 40 else 0)
    }
    private fun <T> nearest(s: String, key: IntRange?, all: List<T>, at: (T) -> IntRange): T? = all.minByOrNull { apart(s, key, at(it)) }

    private fun moment(s: String, key: IntRange?, from: LocalDate, time: Boolean): Got? {
        val d = nearest(s, key, days(s, from)) { it.at }
        val clock = times(s)
        val t = nearest(s, d?.at ?: key, clock) { it }
        if (d == null) return t?.let { Got(it, s.substring(it)) }
        val means = d.date?.takeIf { !d.told }?.format(LONG)
        if (t == null) return if (time) null else Got(d.at, s.substring(d.at), means)
        val first = minOf(d.at.first, t.first); val last = maxOf(d.at.last, t.last)
        val gap = if (d.at.first < t.first) t.first - d.at.last - 1 else d.at.first - t.last - 1
        val inside = if (gap <= 0) "" else if (d.at.first < t.first) s.substring(d.at.last + 1, t.first) else s.substring(t.last + 1, d.at.first)
        // Side by side they are read as they were written; far apart they are named one after the other.
        return if (gap <= 14 && '.' !in inside) Got(first..last, s.substring(first..last), means) else Got(d.at, s.substring(d.at) + ", " + s.substring(t), means)
    }

    private fun birthday(s: String, key: IntRange?, from: LocalDate): Got? = nearest(s, key, days(s, from).filter { it.date != null }) { it.at }?.let { d ->
        Got(d.at, s.substring(d.at), if (d.told) null else if (d.year && s.substring(d.at).any(Char::isDigit) && d.date!!.year < from.year) d.date.format(FULL) else d.date!!.format(SHORT))
    }

    private val PHONE = Regex("(?<![\\p{L}\\p{N}/.-])\\+?[0-9(][0-9() -]{6,17}[0-9](?![\\p{L}\\p{N}/])")
    private fun phones(s: String) = PHONE.findAll(s).filter { x -> x.value.count(Char::isDigit) in 7..15 && D_ISO.find(x.value) == null && D_FULL.find(x.value) == null }.map { it.range }.toList()
    private val MAIL = Regex("[\\p{L}\\p{N}._%+-]+@[\\p{L}\\p{N}-]+(?:\\.[\\p{L}\\p{N}-]+)+")
    private val LINK = Regex("(?:https?://|www\\.)[^\\s<>\"]+", RegexOption.IGNORE_CASE)
    private val MONEY = Regex("(?:(?:₹|\\$|€|£|(?<![\\p{L}])(?:rs|inr|usd|eur)\\.?) ?[0-9][0-9,]*(?:\\.[0-9]+)?(?: ?(?:k|lakhs?|crores?|cr|million|லட்சம்|கோடி)$R)?|$L[0-9][0-9,]*(?:\\.[0-9]+)? ?(?:k|lakhs?|crores?|rupees|rs|inr|/-|euros?|dollars?|rooba|ruba|roobai|ரூபாய்|ரூபா|லட்சம்|கோடி|ஆயிரம்)(?![\\p{L}\\p{M}\\p{N}]))", RegexOption.IGNORE_CASE)
    private val FIGURE = Regex("(?<![\\p{L}\\p{N}.,/:-])(?:[A-Z]{2}|[A-Z][0-9]|[0-9][A-Z]) [0-9]{2,5}(?![\\p{L}\\p{N}])|(?<![\\p{L}\\p{N}.,/:-])(?:[A-Z]{1,4}-?)?[0-9][0-9\\p{L}/-]*(?:,[0-9]{2,3})*")
    private val COUNTED = word("(?:[0-9]+|$COUNT|a|half a|few) (?:dozen|hundred|thousand|lakhs?)|[0-9]+|$COUNT|oru|rendu|moonu|naalu|anju|aaru|ezhu|ettu|ombadhu|pathu|ஒரு|ரெண்டு|இரண்டு|மூணு|மூன்று|நாலு|நான்கு|அஞ்சு|ஐந்து|ஆறு|ஏழு|எட்டு|ஒன்பது|பத்து")

    private const val BEFORE = "at|in|inside|near|behind|under|on|by|opposite(?: to)?|beside|above|below|outside|next to|in front of|on top of|to|from"
    private val PLACE = Regex("$L($BEFORE) +((?:the|a|my|our|your|his|her|their|this|that) +)?([\\p{L}\\p{M}\\p{N}'’&./-]+(?: +[\\p{L}\\p{M}\\p{N}'’&./-]+){0,7})", RegexOption.IGNORE_CASE)
    private val STOP = (BEFORE.replace(Regex("\\(\\?:[^)]*\\)"), "").split('|').filter { ' ' !in it } + "and but so because if when while tomorrow today tonight yesterday for with till until i we you he she they please then now is are was were it its it's since after before which who that will around about at".split(' ')).toSet()
    private val NO_PLACE = ("time moment minute minutes hour hours morning evening afternoon night noon midnight day days week weeks month months year all least once first last fact case general touch person way charge advance me you him her us them it this that my your  the a an " +
        "$COUNT half quarter mind order detail details english tamil total cash hurry trouble love sale stock sunday monday tuesday wednesday thursday friday saturday").replace('|', ' ').split(' ').toSet()
    private val AT_TA = Regex("$L((?:[\\p{L}\\p{M}\\p{N}]+ +)?[\\p{L}\\p{M}\\p{N}]+ +(?:மேல|மேலே|கீழ|கீழே|உள்ள|உள்ளே|பக்கத்துல|பக்கத்தில்|கிட்ட|பின்னாடி|முன்னாடி|வெளிய|mela|mele|keezha|keela|kizha|ulla|pakkathula|pakkathla|kitta|pinnadi|munnadi|veliya)|[\\p{L}\\p{M}]{2,}(?:த்துல|த்தில்|ில்|ுல|லயே|ல)|(?!illa|nalla|ella|enna|vella|solla|pulla|killa|kolla|mella|chella|thalla|sella|alla|villa)[a-z]{2,}(?:thula|thla|ula|la)|(?:[a-z]+ ){0,1}[a-z]{3,} la)$R", RegexOption.IGNORE_CASE)
    private val NOT_AT_TA = Regex("(?:ல்ல|யல|ரல|டல|க்கல|ள்ள|காலைல|மாலைல|மணில)$|(?:yala|rala|kala|dala|aila)$", RegexOption.IGNORE_CASE)
    private val STREET = Regex("[^\\n;]*[0-9][^\\n;]*?$L(?:road|rd|street|st|nagar|colony|avenue|ave|cross|salai|lane|layout|theru|தெரு|சாலை|நகர்|ரோடு)$R[^\\n;]*", RegexOption.IGNORE_CASE)

    private val SPOKEN_TAMIL = word("[a-z]{3,}(?:uthu|udhu|kuthu|anum|aanga|chu)|iruk[a-z]+|vech[a-z]+|vach[a-z]+")
    private val BARE_DAY = Regex("(?:$MONTH)|[0-9]{1,2}(?:[:.][0-9]{2})?(?:st|nd|rd|th|am|pm)?", RegexOption.IGNORE_CASE)

    private fun place(s: String, key: IntRange?): Got? {
        val all = ArrayList<Pair<IntRange, Int>>()
        var from = 0
        while (true) {
            val x = PLACE.find(s, from) ?: break
            from = x.groups[1]!!.range.last + 1
            val words = TOKEN_AT.findAll(x.groupValues[3]).toList()
            val first = words.first().value.lowercase()
            val how = x.groupValues[1].lowercase()
            if (first in NO_PLACE || first in STOP || D_NEAR.any { it.first.matches(first) } || D_WEEK.matches(first) || BARE_DAY.matches(first)) continue
            if ((how == "to" || how == "from") && x.groupValues[2].isEmpty() && !words.first().value[0].isUpperCase()) continue // "to buy" is no place
            var end = words.first().range.last
            for (w in words.drop(1)) { if (w.value.lowercase().trim('.') in STOP || D_WEEK.matches(w.value)) break; end = w.range.last }
            val at = x.range.first..(x.groups[3]!!.range.first + end)
            all += at.first..(at.last - (s.substring(at).length - s.substring(at).trimEnd('.', '-', '/', ' ').length)) to if (how == "to" || how == "from" || how == "by") 12 else 0
        }
        val spoken = Simple.language(s) // an umbrella also ends in "la": Latin letters count only where Tamil is written in them
        AT_TA.findAll(s).forEach { x -> if (NOT_AT_TA.containsMatchIn(x.value) || (spoken != "tl" && !TAMIL.containsMatchIn(x.value) && !SPOKEN_TAMIL.containsMatchIn(s))) return@forEach
            // "The key table on is": the thing itself is no part of its place.
            var start = if (key != null && key.last in x.range) key.last + 1 else x.range.first
            while (start <= x.range.last && s[start] == ' ') start++
            if (start < x.range.last) all += start..x.range.last to 0
        }
        // "In level 3 near the lift" is one place, told twice.
        val joined = all.sortedBy { it.first.first }.fold(ArrayList<Pair<IntRange, Int>>()) { l, p -> val b = l.lastOrNull(); if (b != null && p.first.first <= b.first.last + 2) l[l.size - 1] = b.first.first..maxOf(b.first.last, p.first.last) to b.second else l += p; l }
        val best = joined.minByOrNull { apart(s, key, it.first) + it.second } ?: return null
        return Got(best.first, s.substring(best.first))
    }
    private val TOKEN_AT = Regex("[^ ]+")

    private const val IS = "(?:(?:'s|’s|is|was|are|were|will be|would be|became|na|nna|aa|dhaan|thaan|enbadhu|என்பது|தான்)(?=[\\s“\":]|$)|[=:–—→-]+)"
    private val AFTER = Regex("^[\\s,)\"”]*(?:$IS[\\s:=“\"]*)?(?:now +)?", RegexOption.IGNORE_CASE)
    private val HAS_IS = Regex("^[\\s,)\"”]*$IS", RegexOption.IGNORE_CASE)
    /** What says nothing about the thing, though it stands where the thing would. */
    private val NO_THING = Regex("(?:not|wrong|the same|same|changed|different|ok|okay|correct|right|here|there|below|above|attached|important|this|that|it|has|have|had|does|did|will|can|for|of|in|on|at|to|from|with|and|or|again|too|also|expired|working|gone|lost|after|before|near|until|till|since|during|into|about|around|every)$R.*", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val SAID_BEFORE = Regex("^(?:.*[,;] )?(.+?) +(?:is|was|are|were) +(?:(?:the|my|our|your|his|her|a) +)?(?:[\\p{L}\\p{N}'’-]+ +){0,2}$", RegexOption.IGNORE_CASE)
    private val TAIL = Regex("(?:\\s+(?:irukku|iruku|irukkum|dhaan|thaan|than|da|di|இருக்கு|இருக்கும்|தான்))+$|[\\s.,;]+$", RegexOption.IGNORE_CASE)
    private val CUT = Regex(",? (?:but|because|so|and (?:the|then|i|we|it|please)|if|please)$R", RegexOption.IGNORE_CASE)

    /** What a thing is: "the password is …", "… is the password", and without "is", as Tamil says it. */
    private val SECRET = word("password|passcode|passwd|pwd|username|pin|otp|code|பாஸ்வேர்ட்|கடவுச்சொல்")
    private fun thing(s: String, key: IntRange?): Got? {
        if (key == null || s.trimEnd().endsWith("?")) return null
        val rest = s.substring(key.last + 1)
        val lead = AFTER.find(rest)?.value?.length ?: 0
        var said = rest.substring(lead)
        CUT.find(said)?.let { if (it.range.first > 0) said = said.substring(0, it.range.first) }
        said = said.replace(TAIL, "").replace(TAIL, "").trim().trim('“', '”', '"')
        val few = TOKEN_AT.findAll(said).count()
        // A password goes to its first gap, what follows is said to the reader: "tulip#19 dont share".
        if (few > 1 && SECRET.matches(s.substring(key))) TOKEN_AT.find(said)!!.value.let { w -> if (w.any { !it.isLetter() } && w.any { it.isLetterOrDigit() }) said = w.trimEnd(',', ';', '.') }
        val at = s.indexOf(said, key.last + 1)
        if (said.any { it.isLetterOrDigit() } && at >= 0 && !NO_THING.matches(said) && (HAS_IS.containsMatchIn(rest) || few <= 3) && said.length <= 160) return Got(at until at + said.length, said)
        val before = SAID_BEFORE.find(s.substring(0, key.first))?.groups?.get(1) ?: return null
        return if (NO_THING.matches(before.value) || before.value.lowercase() in setOf("what", "these", "those", "which", "who")) null else Got(before.range, before.value)
    }

    private val CODES = word("pnr|otp|pin|pincode|code")

    private fun take(want: Want, s: String, key: IntRange?, from: LocalDate, address: Boolean): Got? {
        fun of(r: IntRange?) = r?.let { Got(it, s.substring(it)) }
        return when (want) {
            Want.BIRTHDAY -> birthday(s, key, from)
            Want.WHEN -> moment(s, key, from, false)
            Want.TIME -> moment(s, key, from, true)?.let { g -> if (times(s).isEmpty()) null else g }
            Want.PHONE -> of(nearest(s, key, phones(s)) { it })
            Want.MAIL -> of(nearest(s, key, MAIL.findAll(s).map { it.range }.toList()) { it })
            Want.LINK -> of(nearest(s, key, LINK.findAll(s).map { x -> x.range.first..(x.range.last - (x.value.length - x.value.trimEnd('.', ',', ')', '!', '?').length)) }.toList()) { it })
            Want.MONEY -> of(nearest(s, key, MONEY.findAll(s).map { it.range }.toList().ifEmpty { plainFigures(s).filter { r -> s.substring(r).count(Char::isDigit) >= 2 } }) { it })
            Want.NUMBER -> of(nearest(s, key, phones(s) + FIGURE.findAll(s).map { it.range }) { it })
            Want.MANY -> nearest(s, key, COUNTED.findAll(s).map { it.range }.toList()) { it }?.let { r -> if (key != null && key.first in r.last + 2..r.last + 2) of(r.first..key.last) else of(r) }
            Want.WHERE -> (if (address) thing(s, key ?: Q_ADDRESS.find(s)?.range)?.takeIf { g -> g.text.length > 8 } ?: STREET.find(s)?.let { x -> Got(x.range, x.value.trim()) } else null) ?: place(s, key)
            // A code is its figures, whatever stands around them.
            Want.THING -> (if (key != null && CODES.matches(s.substring(key))) of(nearest(s, key, plainFigures(s).filter { r -> s.substring(r).count(Char::isDigit) >= 3 }) { it }?.let { r -> if (s.getOrNull(r.last + 1) in setOf('#', '*')) r.first..r.last + 1 else r }) else null) ?: thing(s, key)
            Want.WHO, Want.SAID -> null
        }
    }
    /** Figures that are neither a day nor a time. */
    private fun plainFigures(s: String): List<IntRange> { val not = times(s) + D_WORDS.findAll(s).map { it.range } + D_FULL.findAll(s).map { it.range }; return FIGURE.findAll(s).map { it.range }.filter { r -> not.none { it.first <= r.last && r.first <= it.last } }.toList() }

    // ---- weighing

    private val PARTS = Regex("(?<=[!?।])\\s+|\\n+|(?<=[\\p{L}\\p{M}\\p{N})]{2})\\.\\s+(?=[\\p{L}\\p{N}\"“])")
    private val TITLE = Regex("$L(?:dr|mr|mrs|ms|no|rs|st|prof|sri|thiru)$", RegexOption.IGNORE_CASE)
    /** The sentences of a text. "Dr. X", "Rs. 500" and "5.30" stay whole. */
    internal fun parts(text: String): List<String> {
        val all = ArrayList<String>(); var from = 0
        PARTS.findAll(text).forEach { x -> if (!TITLE.containsMatchIn(text.substring(from, x.range.first))) { all += text.substring(from, x.range.first + if (x.value.startsWith(".")) 1 else 0).trim(); from = x.range.last + 1 } }
        all += text.substring(from).trim()
        return all.filter { it.isNotEmpty() }
    }

    private fun spots(s: String, t: Topic): List<IntRange> = TOKEN.findAll(s.lowercase()).filter { x -> t.same.any { begins(x.value, it) } }.map { it.range }.toList() + t.same.filter { '-' in it }.mapNotNull { w -> s.lowercase().indexOf(w).takeIf { it >= 0 }?.let { it until it + w.length } }
    private fun named(name: String, t: Topic) = TOKEN.findAll(name.lowercase()).any { x -> t.same.any { x.value == it || (it.length > 2 && x.value.startsWith(it)) } }

    private enum class Whose { SENDER, OTHER, THIRD, NAMED, OPEN }
    private val MINE = Regex("$L(?:my|mine|en|ennoda|enoda|ennudaiya|என்|என்னோட|என்னுடைய|எனது|i was|i am|i'm|naan|நான்)$", RegexOption.IGNORE_CASE)
    private val YOURS = Regex("$L(?:your|ur|un|unnoda|unoda|ungaloda|unga|you were|உன்|உன்னோட|உங்க|உங்களோட|உங்கள்|உங்களுடைய)$", RegexOption.IGNORE_CASE)
    private val THEIRS = Regex("$L(?:his|her|their|he was|she was|avanoda|avaloda|avaroda|avangaloda|avan|aval|avar|அவனோட|அவளோட|அவரோட|அவங்களோட|அவங்க)$", RegexOption.IGNORE_CASE)
    private val OF_A_NAME = Regex("([\\p{L}\\p{M}\\p{N}]+?)(?:['’]s?| was| oda|voda|yoda|oda|வோட|யோட|ோட|வுடைய|யுடைய|ுடைய)$", RegexOption.IGNORE_CASE)
    private val BEHIND = Regex("^\\s*(?:of|for)\\s+(my |your |his |her |our |the )?([\\p{L}\\p{M}\\p{N}]+)", RegexOption.IGNORE_CASE)
    private val FAMILY_WORDS = SAME.filter { it.first() in FAMILY }.flatten()

    /** Between whose it is and what it is: "my new number". */
    private val KIND_OF = Regex("(?:$L(?:new|old|other|second|current|office|home|personal|work|real|exact|actual|puthu|புது) +)+$", RegexOption.IGNORE_CASE)

    /** Whose thing a sentence tells of, by the words around [key]. */
    private fun whose(s: String, key: IntRange?, people: Set<String>): Pair<Whose, String> {
        if (key == null) return Whose.OPEN to ""
        val pre = s.substring(0, key.first).replace(KIND_OF, "").trimEnd()
        BEHIND.find(s.substring(key.last + 1))?.let { x -> val n = x.groupValues[2].lowercase(); return when (n) { "me", "mine" -> Whose.SENDER to ""; "you", "yours" -> Whose.OTHER to ""; "him", "her", "them" -> Whose.THIRD to ""; else -> Whose.NAMED to n } }
        if (MINE.containsMatchIn(pre)) return Whose.SENDER to ""
        if (YOURS.containsMatchIn(pre)) return Whose.OTHER to ""
        if (THEIRS.containsMatchIn(pre)) return Whose.THIRD to ""
        OF_A_NAME.find(pre)?.let { return Whose.NAMED to it.groupValues[1].lowercase() }
        val last = TOKEN.findAll(pre).lastOrNull()?.takeIf { it.range.last == pre.length - 1 }?.value?.lowercase()
        if (last != null && (last in people || FAMILY_WORDS.any { begins(last, it) })) return Whose.NAMED to last
        return Whose.OPEN to ""
    }

    /** How well a message tells of the person who is asked about: 1 surely, 0 it is somebody else. */
    private fun ownership(q: Asked, l: Line, s: String, key: IntRange?): Double {
        val (whose, name) = whose(s, key, q.people)
        if (q.own) return when (whose) { Whose.SENDER -> if (l.mine) 1.0 else 0.0; Whose.OTHER -> if (!l.mine && !l.group) 1.0 else 0.0; Whose.OPEN -> if (l.mine) 0.7 else 0.0; else -> 0.0 }
        val p = q.persons.lastOrNull() ?: return if (whose == Whose.OPEN || whose == Whose.NAMED) 0.9 else 0.8
        // "Contact's mother": the mother is meant, and Contact tells of her.
        val teller = q.persons.dropLast(1).lastOrNull()?.let { t -> if (spots(s, t).isNotEmpty()) 1.0 else if (!l.mine && named(l.who, t)) 1.0 else if (named(l.chat, t)) 0.5 else 0.2 } ?: 1.0
        val here = spots(l.text, p).isNotEmpty()
        val mine = if (q.my && !l.mine && q.persons.size == 1 && FAMILY_WORDS.contains(p.word)) 0.6 else 1.0 // "my mother": somebody else's mother is not meant
        return teller * mine * when (whose) {
            Whose.NAMED -> if (p.same.any { begins(name, it) }) 0.9 else 0.0 // what somebody says of themselves counts more than what others say of them
            Whose.SENDER -> if (!l.mine && named(l.who, p)) 1.0 else 0.0
            Whose.OTHER -> if (l.mine && !l.group && named(l.chat, p)) 0.9 else if (here) 0.8 else 0.0
            Whose.THIRD -> if (here) 0.9 else 0.2
            Whose.OPEN -> if (here) 0.95 else if (!l.mine && named(l.who, p)) 0.72 else if (!l.group && named(l.chat, p)) 0.5 else 0.0
        }
    }

    private val WISH = Regex("happy (?:birth ?day|b'?day)|happy returns|(?:பிறந்த ?நாள்|pirantha ?naal|pirandha ?naal) ?(?:நல்)?(?:வாழ்த்து|vaazhthu|vazhthu)", RegexOption.IGNORE_CASE)
    private val NOT_THE_DAY = open("belated|late|advance|early|tomorrow|yesterday|naalai|nethu|நாளை|நேத்து")

    private val I_DO = word("i|i'll|i'm|i'd|i've|i’ll|i’m|i’d|i’ve|me|naan|நான்")

    private fun dayOf(l: Line, zone: ZoneId) = Instant.ofEpochMilli(l.at).atZone(zone).toLocalDate()
    private fun shown(want: Want, g: Got) = if (want == Want.WHERE) g.text.replaceFirstChar { it.uppercaseChar() } else g.text

    /** How well one message fits, and what it gives. */
    fun weigh(q: Asked, l: Line, zone: ZoneId = ZoneId.systemDefault()): Fit {
        val from = dayOf(l, zone)
        val sign = if (q.personal) q.sign else null
        val total = q.about.sumOf { if (it.light) 0.35 else 1.0 }
        var best: Fit? = null
        val all = parts(l.text)
        for ((i, s) in all.withIndex()) {
            var got = 0.0; var key: IntRange? = null; var slight = true
            for (t in q.about) {
                val worth = if (t.light) 0.35 else 1.0
                val here = spots(s, t).lastOrNull()
                // What stands nearest to the last word of weight is what is meant: in "12 people are coming" that is "people".
                if (here != null) { got += worth; val less = t.light && t.same.none { it in LOOKS }; if (!t.person && (key == null || (slight && !less) || (slight == less && here.last > key.last))) { key = here; slight = less } }
                else got += worth * when {
                    all.any { spots(it, t).isNotEmpty() } -> 0.85 // it stands in another sentence of the same message
                    !l.mine && named(l.who, t) -> 0.9
                    named(l.chat, t) -> if (t.person && l.group) 0.4 else 0.7
                    else -> 0.0
                }
            }
            val sure = if (total == 0.0) 1.0 else got / total
            // Where the thing is called by its name, here or in the sentence before: "It is my birthday soon. 14 March!"
            val mark = sign?.find(s)?.range
            val before = if (mark == null) all.getOrNull(i - 1)?.let { p -> sign?.find(p)?.let { p to it.range } } else null
            var met = sure
            var out: Got? = null
            if (q.personal) {
                met *= if (before != null) ownership(q, l, before.first, before.second) else ownership(q, l, s, mark)
                if (q.want == Want.BIRTHDAY && WISH.containsMatchIn(s) && days(s, from).isEmpty()) {
                    // A wish on the day itself tells the day.
                    val to = if (NOT_THE_DAY.containsMatchIn(l.text)) null else from.format(SHORT)
                    val person = q.persons.lastOrNull()
                    val theirs = if (q.own) !l.mine && !l.group else person != null && (spots(l.text, person).isNotEmpty() || (l.mine && !l.group && named(l.chat, person)))
                    val f = Fit(l, if (theirs) 0.7 else 0.0, to, if (to == null) null else WISHED, false, if (theirs && to != null) 1.2 else 0.1)
                    if (best == null || f.score > best.score) best = f
                    continue
                }
                if (mark == null && before == null && q.want == Want.BIRTHDAY) met = 0.0
                // The day of the party is not the day of the birth.
                if (mark != null && q.want == Want.BIRTHDAY && FEAST.containsMatchIn(s.substring(mark.last + 1))) met = minOf(met, 0.4)
                out = if (met == 0.0) null else take(q.want, s, mark, from, q.address)
                // A number without a word about whose it is, beside other words: it may be anybody's.
                if (mark == null && before == null && out != null && q.about.isEmpty() && Simple.words(s.replaceRange(out.at, " ")).any { w -> q.persons.none { p -> p.same.any { begins(w, it) } } }) met = minOf(met, 0.5)
            } else if (got > 0 || total == 0.0) {
                // "The name of the doctor is Dr. Green": the word before the "is" is meant, not its like behind it.
                if (q.want == Want.THING) q.about.filter { !it.person }.flatMap { spots(s, it) }.filter { HAS_IS.containsMatchIn(s.substring(it.last + 1)) }.maxByOrNull { it.last }?.let { key = it }
                out = take(q.want, s, key, from, q.address)
                if (q.want == Want.WHO && sure >= SURE) out = if (q.said || VOICED.containsMatchIn(s) || I_DO.containsMatchIn(s)) Got(s.indices, if (l.mine) "You" else l.who) else null
            }
            val questioned = s.endsWith("?")
            val score = met + (if (out != null) 1.0 else 0.0) - (if (questioned) 0.4 else 0.0)
            if (best == null || score > best.score) best = Fit(l, met, out?.let { shown(q.want, it) }, out?.means, false, score)
        }
        val b = best ?: return Fit(l, 0.0, null, null, false, 0.0)
        if (b.said != null) return b
        // Nothing smaller to lift out: the sentence itself is what was said.
        val s = all.maxByOrNull { p -> q.about.sumOf { t -> if (spots(p, t).isNotEmpty()) (if (t.light) 0.35 else 1.0) else 0.0 } - if (p.endsWith("?")) 0.2 else 0.0 }.orEmpty()
        return Fit(l, b.met, if (q.personal || b.met == 0.0) null else s.take(400), null, true, b.score)
    }

    /** Said as the meaning when a day was read from a wish and not from words about it. */
    const val WISHED = "wished"

    /** For these any short answer will do, whatever it is made of. */
    private val WORDS_DO = setOf(Want.THING, Want.WHERE, Want.WHO, Want.NUMBER)
    private val ASKS = listOf(Q_WHAT, Q_WHEN, Q_WHERE, Q_MANY, Q_WHO, open("send|give|tell|share|please|pls|plz|sollu|anuppu|kudu|சொல்லு|அனுப்பு|குடு"))
    private val NO_ANSWER = Regex("(?:ok|okay|yes|no|sure|wait|hi|hello|hmm+|let me .*|one (?:sec|minute|moment).*|i (?:don['’]?t|do not) know.*|no idea.*|theriyala.*|theriyadhu.*|தெரியல.*|தெரியாது.*|seri|சரி)[ .!]*", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    /** The words of [asking] ask for the thing; what came after it in the chat, [next], may be the answer: "When is your birthday?", "14 March". */
    fun reply(q: Asked, asking: Line, next: List<Line>, zone: ZoneId = ZoneId.systemDefault()): Fit? {
        if ('?' !in asking.text && ASKS.none { it.containsMatchIn(asking.text) }) return null
        val total = q.about.sumOf { if (it.light) 0.35 else 1.0 }
        val told = q.about.sumOf { t -> (if (t.light) 0.35 else 1.0) * (if (spots(asking.text, t).isNotEmpty()) 1.0 else if (named(asking.who, t) && !asking.mine || named(asking.chat, t)) 0.8 else 0.0) }
        var met = if (total == 0.0) 1.0 else told / total
        if (q.personal) {
            val key = q.sign?.find(asking.text)?.range ?: return null
            if (WISH.containsMatchIn(asking.text)) return null
            val (whose, name) = whose(asking.text, key, q.people)
            val p = q.persons.lastOrNull()
            // "Your birthday", asked by this person in Contact's chat, is Contact's; asked by Contact it is this person's own.
            met *= if (q.own) when (whose) { Whose.OTHER -> if (!asking.mine && !asking.group) 1.0 else 0.0; Whose.SENDER -> if (asking.mine) 1.0 else 0.0; Whose.OPEN -> if (asking.mine) 0.0 else 0.7; else -> 0.0 }
            else if (p == null) 0.8 else when (whose) {
                Whose.NAMED -> if (p.same.any { begins(name, it) }) 1.0 else 0.0
                Whose.OTHER -> if (asking.mine && !asking.group && named(asking.chat, p)) 1.0 else 0.0
                Whose.SENDER -> if (!asking.mine && named(asking.who, p)) 1.0 else 0.0
                Whose.OPEN -> if (spots(asking.text, p).isNotEmpty()) 0.95 else if (asking.mine && !asking.group && named(asking.chat, p)) 0.8 else 0.0
                Whose.THIRD -> 0.2
            }
        }
        if (met < SURE) return null
        for (l in next.take(5)) {
            if (l.at - asking.at > 86_400_000L) break
            val other = l.mine != asking.mine || l.who != asking.who
            if (!other || '?' in l.text) continue // nobody answers their own question, nor with another one
            val from = dayOf(l, zone)
            val g = parts(l.text).firstNotNullOfOrNull { s -> take(q.want, s, null, from, q.address) }
            if (g != null) return Fit(l, met * 0.95, shown(q.want, g), g.means, false, met + 0.75)
            if (q.want in WORDS_DO && l.text.length <= 120 && !NO_ANSWER.matches(l.text.trim())) return Fit(l, met * 0.9, l.text.trim(), null, false, met + 0.6)
        }
        return null
    }

    /** The best first; of two that are equally good the newer one, as somebody may have corrected themselves. */
    val BEST: Comparator<Fit> = compareByDescending<Fit> { Math.round(it.score * 8) }.thenByDescending { it.line.at }

    private val YEAR = Regex("(?<![0-9])[12][0-9]{3}(?![0-9])")
    /** The answer among all that fit: of two that say the same the one that says more, a birthday with its year. Null when none is good enough. */
    fun best(all: List<Fit>, zone: ZoneId = ZoneId.systemDefault()): Fit? {
        val good = all.filter { it.sure }.sortedWith(BEST)
        val first = good.firstOrNull() ?: return null
        fun year(f: Fit) = YEAR.containsMatchIn(f.said.orEmpty()) || (f.means != null && f.means != WISHED && YEAR.containsMatchIn(f.means))
        return if (first.whole || year(first)) first else good.firstOrNull { !it.whole && year(it) && it.score > first.score - 0.5 && same(it, first, zone) } ?: first
    }

    /** Whether two answers say the same: "14 March" and "14th march 1998" do. */
    fun same(a: Fit, b: Fit, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        fun flat(s: String?) = s.orEmpty().lowercase().filter(Char::isLetterOrDigit)
        if (flat(a.said) == flat(b.said)) return true
        val x = days(a.said.orEmpty(), dayOf(a.line, zone)).firstOrNull()?.date; val y = days(b.said.orEmpty(), dayOf(b.line, zone)).firstOrNull()?.date
        return x != null && y != null && x.month == y.month && x.dayOfMonth == y.dayOfMonth
    }
}
