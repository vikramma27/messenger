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
