package app.relay.ai

/** Helpers that need no model. They only pick and match; they never pretend to understand. */
object Simple {
    private val TAMIL = Regex("[\\u0B80-\\u0BFF]")
    private val TANGLISH = Regex("\\b(enna|epdi|eppadi|irukka|iruku|irukku|panra|panren|pannu|vaa|vanga|sapta|saptiya|seri|illa|ama|aama|nalla|romba|inga|anga|enga|eppo|ippo|naan|nee|neenga|da|di|machan|poi|varen|varuva|theriyum|theriyala)\\b", RegexOption.IGNORE_CASE)

    fun language(text: String) = if (TAMIL.containsMatchIn(text)) "ta" else if (TANGLISH.findAll(text).take(2).count() > 0) "tl" else "en"

    private val SMALL = ("a an the and or of to in on at for from with by is are was were be been am do does did has have had can could will would shall should may might must not no yes it its this that these those there here " +
        "i me my mine we us our you your he him his she her they them their what when where which who whom whose why how about say says said tell told ask asked any some all please find show chat chats message messages " +
        "please pls plz whens wheres hows whos decide decided agree agreed discuss discussed discussing discussion talk talks talked talking mention mentioned speak spoke spoken chatted conversation regarding related something anything nothing everything someone somebody anyone anybody thing things kind keyword " +
        "know remember remind telling want wants need needs look search retrieve exactly actually really ever just also only then than so if but as into again wrote write written sent send didn don doesn isn wasn aren won ve ll re im whats " +
        "enna epdi eppadi enga yenga eppo eppa epo eppodhu eppothu ennaikku ennaiku enaikku enniku evlo evalo evalavu evvalavu ethana ethanai yaar yaaru yaaroda en un oru la ku nu nnu da di inga anga ena ennoda enoda unnoda unoda oda kku avan aval avar avanga enakku unakku namma " +
        "sollu sollunga sonna sonnan sonnaan sonnanga sonnaanga theriyuma irukku iruku irukka dhaan thaan pesinom pesunom pesina pathi patthi " +
        "என்ன எது எப்போ எப்போது எப்ப எப்பொழுது எப்படி எங்க எங்கே எங்கு யார் யாரு எவ்வளவு எவ்ளோ எத்தனை என்னைக்கு என்னிக்கு எந்த என் உன் என்னோட உன்னோட என்னுடைய உன்னுடைய அவன் அவள் அவர் அவங்க நான் நீ நீங்க நாங்க நாம " +
        "சொன்ன சொன்னது சொன்னாங்க சொன்னான் சொன்னாள் சொன்னார் பேசின பேசினோம் பற்றி பத்தி இருக்கு இருக்கிறது தான் ஒரு அந்த இந்த").split(' ').toSet()
    private val WORD = Regex("[\\p{L}\\p{M}\\p{N}]+")

    /** What a question is about: its words without the small ones, at most eight. */
    fun words(question: String): List<String> = WORD.findAll(question.lowercase()).map { it.value }.filter { it.length > 1 && it !in SMALL }.distinct().take(8).toList()

    /** Which language somebody most likely speaks, by how they write. Whoever writes Tanglish speaks Tamil. */
    fun speech(texts: List<String>, otherwise: String): String {
        val told = texts.filter { it.count(Char::isLetter) > 3 }
        return if (told.size < 3) (if (otherwise == "en") "en" else "ta") else if (told.count { language(it) != "en" } * 3 >= told.size) "ta" else "en"
    }

    private class Rule(pattern: String, val en: List<String>, val ta: List<String>, val tl: List<String>) { val r = Regex(pattern, RegexOption.IGNORE_CASE) }
    private val RULES = listOf(
        Rule("\\b(thank|thanks|thx|nandri)|நன்றி", listOf("You're welcome", "Any time", "👍"), listOf("பரவாயில்லை", "எப்போதும்", "👍"), listOf("Paravala", "Eppavum", "👍")),
        Rule("good morning|காலை வணக்கம்|kaalai vanakkam", listOf("Good morning!", "Morning! How are you?"), listOf("காலை வணக்கம்!", "வணக்கம், எப்படி இருக்கீங்க?"), listOf("Good morning!", "Morning! Epdi irukka?")),
        Rule("good night|இனிய இரவு|iravu vanakkam", listOf("Good night!", "Sleep well"), listOf("இனிய இரவு!", "நல்லா தூங்குங்க"), listOf("Good night!", "Nalla thoongu")),
        Rule("happy birthday|பிறந்தநாள்|pirantha ?naal", listOf("Thank you so much!", "Thank you 😊"), listOf("மிக்க நன்றி!", "நன்றி 😊"), listOf("Romba thanks!", "Thank you 😊")),
        Rule("where are you|எங்க|எங்கே|\\benga\\b", listOf("On my way", "At home", "I'll call you"), listOf("வந்துட்டு இருக்கேன்", "வீட்டில்", "கூப்பிடுறேன்"), listOf("Vandhutu iruken", "Veetla", "Call panren")),
        Rule("how are you|எப்படி இருக்|epdi iruk|eppadi iruk", listOf("I'm fine, and you?", "All good!"), listOf("நல்லா இருக்கேன், நீங்க?", "எல்லாம் நலம்!"), listOf("Nalla iruken, nee?", "Ellam nallathu!")),
        Rule("sapta|saptiya|சாப்பிட்|\\b(had|have you had) (lunch|dinner|breakfast)", listOf("Yes, and you?", "Not yet"), listOf("சாப்பிட்டேன், நீங்க?", "இன்னும் இல்ல"), listOf("Sapten, nee?", "Innum illa")),
        Rule("sorry|மன்னி|mannich", listOf("No problem", "It's all right"), listOf("பரவாயில்லை", "ஒண்ணும் இல்ல"), listOf("Paravala", "Onnum illa")),
        Rule("\\b(can|could|will|would|shall|do|did|are|is|have) (you|we|i)\\b.*\\?|வர முடியுமா|முடியுமா|varuva", listOf("Yes", "No, sorry", "Let me check"), listOf("சரி", "முடியாது, மன்னிக்கவும்", "பார்த்து சொல்றேன்"), listOf("Seri", "Mudiyadhu, sorry", "Paathu solren")),
        Rule("\\?\\s*$", listOf("Yes", "No", "I'll tell you soon"), listOf("ஆமா", "இல்ல", "சொல்றேன்"), listOf("Aama", "Illa", "Solren")),
        Rule("^(ok|okay|sure|done|seri|சரி)\\W*$", listOf("👍", "Great"), listOf("👍", "நல்லது"), listOf("👍", "Super")),
    )

    fun replies(text: String): List<String> = RULES.firstOrNull { it.r.containsMatchIn(text) }?.let { when (language(text)) { "ta" -> it.ta; "tl" -> it.tl; else -> it.en } }.orEmpty()

    private val WHEN = Regex("\\b(today|tonight|tomorrow|monday|tuesday|wednesday|thursday|friday|saturday|sunday|naalaiku|naalaikku|innaiku|\\d{1,2}([:.]\\d{2})? ?(am|pm)|\\d{1,2}[/.-]\\d{1,2}([/.-]\\d{2,4})?|\\d{1,2}:\\d{2})\\b|நாளை|இன்று|இன்னைக்கு|மணிக்கு", RegexOption.IGNORE_CASE)
    private val LINK = Regex("https?://\\S+")

    /** Questions, dates and links from a chat, word for word. */
    fun points(l: List<Pair<String, String>>): String {
        val theirs = l.filter { it.first != "Me" }
        fun part(title: String, all: List<Pair<String, String>>) = if (all.isEmpty()) null else title + "\n" + all.takeLast(4).joinToString("\n") { "• ${it.first}: ${it.second.replace('\n', ' ').take(140)}" }
        val found = listOfNotNull(part("Questions", theirs.filter { '?' in it.second && !LINK.containsMatchIn(it.second) }), part("Days and times", l.filter { WHEN.containsMatchIn(it.second) }), part("Links", l.filter { LINK.containsMatchIn(it.second) }.map { it.first to LINK.find(it.second)!!.value }))
        return found.ifEmpty { listOfNotNull(part("Last messages", theirs)) }.joinToString("\n\n").ifEmpty { "There is nothing new to read here." }
    }
}
