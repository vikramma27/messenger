package app.relay

import app.relay.ai.Habits
import app.relay.ai.Habits.Line
import app.relay.ai.Habits.Scene
import app.relay.ai.Kind
import app.relay.ai.Sayings
import app.relay.ai.Simple
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

/** How the suggested replies understand spellings and kinds of messages, how time and tone count, and how often they are right in invented chats of sixty days. */
class HabitsTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(day: Int, hour: Int, minute: Int = 0) = LocalDate.of(2026, 10, 1).plusDays(day.toLong()).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    // ---- words and kinds

    @Test fun oneWordInManySpellings() {
        val wrong = ArrayList<String>()
        for (row in listOf("epdi eppadi yepdi epadi eppudi எப்படி", "seri sari serri saringa சரி", "vandhuten vandhutten vanthuten vandhuttaen vandhuteen வந்துட்டேன்", "sapten saapten sapitten saptean சாப்பிட்டேன்", "iruken irukken irukkaen irken இருக்கேன்",
            "naalaiku naalaikku nalaiku naalaikki நாளைக்கு", "enga yenga engae எங்க", "varen varren varaen வரேன்", "paravala paravaillai paravalla பரவாயில்ல", "theriyala theriyalai therila தெரியல", "solren sollren solluren சொல்றேன்", "innum inum இன்னும்"))
            for (w in row.split(' ')) { val a = Sayings.read(row.substringBefore(' ')).meaning; val b = Sayings.read(w).meaning; if (a != b) wrong += "$w is $b, not $a" }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
        for ((a, b) in listOf("enga" to "inga", "varen" to "varala", "sapten" to "sapdala", "illa" to "ellam", "poren" to "varen", "seri" to "sorry", "party" to "pretty")) assertTrue("$a is not $b", Sayings.read(a).marks != Sayings.read(b).marks)
    }

    @Test fun kindsOfMessages() {
        val wrong = ArrayList<String>()
        fun all(k: Kind, vararg l: String) = l.forEach { val got = Sayings.read(it).kind; if (got != k) wrong += "$it: $got, not $k" }
        all(Kind.WHERE, "enga iruka?", "enga da iruka", "Where are you?", "where r u now", "எங்க இருக்கீங்க?", "engada poriya")
        all(Kind.EATEN, "saptiya", "Saptingala?", "Have you eaten?", "had lunch?", "சாப்பிட்டியா", "lunch aacha?")
        all(Kind.DOING, "enna panra", "enna pannitu iruka da".replace("pannitu iruka ", "panre "), "What are you doing?", "wyd", "என்ன பண்றீங்க?", "Saptiya? Enna panra?")
        all(Kind.HOW, "epdi iruka", "How are you?", "how r u", "எப்படி இருக்கீங்க")
        all(Kind.WHEN, "eppo varuva", "When are you coming?", "எப்போ வருவீங்க", "eppo varuveenga")
        all(Kind.PLAN, "kadaiku polama?", "Shall we go to the beach?", "naalaiku pogalama da")
        all(Kind.WILL, "milk vaangitu vaa", "Can you call me later?", "naalaiku varuviya?", "seekiram vaa", "call pannu", "Please close the door")
        all(Kind.ASKED, "Are you free?", "Did you finish the report?", "meeting mudinjidha?")
        all(Kind.OPEN, "Where is the blue folder?", "Blue or green?", "yaar vandha", "When is the exam?", "How much sugar?")
        all(Kind.THANKS, "Thanks a lot!", "romba nandri", "மிக்க நன்றி"); all(Kind.SORRY, "sorry da", "Sorry, I am late", "மன்னிச்சிடு")
        all(Kind.NIGHT, "good night", "gn da", "இனிய இரவு வணக்கம்"); all(Kind.MORNING, "Good morning!", "gm", "காலை வணக்கம்")
        all(Kind.FESTIVAL, "Happy Diwali!", "iniya pongal vazhthukkal", "தீபாவளி நல்வாழ்த்துகள்", "Eid Mubarak"); all(Kind.BIRTHDAY, "Happy birthday da", "iniya pirandhanaal vaazhthukkal", "இனிய பிறந்தநாள் வாழ்த்துகள்", "hbd")
        all(Kind.SAD, "Thatha irandhutaru", "My uncle passed away", "பாட்டி காலமாயிட்டாங்க", "avar sethutaru"); all(Kind.GRAVE, "appa hospital la irukaru", "I have fever", "உடம்பு சரியில்ல", "exam la fail aayiten")
        all(Kind.PRIVATE, "send me 500", "OTP sollu", "konjam panam venum", "I love you", "promise pannu", "unga address enna", "பணம் அனுப்பு", "un number kudu")
        all(Kind.LAUGH, "😂😂", "haha", "hahaha lol"); all(Kind.OK, "ok", "seri da", "👍", "சரி"); all(Kind.GREET, "Hi", "hello da", "வணக்கம்"); all(Kind.COMING, "varen da", "vandhuten", "On my way")
        all(Kind.NONE, "The train to the mountains was late", "Avan nethu oru padam paathan"); all(Kind.OPEN, "my phone died", "I died laughing")
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    // ---- time and tone

    private var n = 0L
    private fun talk(day: Int, hour: Int, vararg l: String) = l.mapIndexed { i, s -> n++; Line(n, "g$n", if (s.startsWith("Me: ")) "" else "host", s.startsWith("Me: "), at(day, hour, i), s.removePrefix("Me: ")) }
    private fun ask(lines: List<Line>, day: Int, hour: Int, text: String) = Habits(zone).suggest(Scene("host", lines, listOf(text), "now", "host", at(day, hour, 30))).map { it.text }

    @Test fun theHourOfTheDayDecidesBetweenTwoHabits() {
        val l = (0 until 12).flatMap { talk(it, 11, "enga iruka?", "Me: office la dhaan") + talk(it, 21, "enga iruka?", "Me: veetla dhaan") }
        assertEquals("office la dhaan", ask(l, 12, 11, "enga irukka").first()); assertEquals("veetla dhaan", ask(l, 12, 21, "enga irukka").first())
    }

    @Test fun latelyCountsMoreThanLongAgo() {
        val l = (0 until 10).flatMap { talk(it, 13, "enna panra?", "Me: padichitu iruken") } + (80 until 88).flatMap { talk(it, 13, "enna panra?", "Me: velai la iruken") }
        assertEquals("velai la iruken", ask(l, 90, 13, "enna panra").first())
    }

    /** What never got an answer gets none offered, also when the other one wrote on later; and what was once answered so and once so is not guessed. */
    @Test fun silenceIsLearnedToo() {
        val h = Habits(zone); val l = ArrayList<Line>(); var n = 0L
        fun add(day: Int, hour: Int, text: String, mine: Boolean = false, minute: Int = 0) { n++; l += Line(n, "g$n", if (mine) "" else "x", mine, at(day, hour, minute), text) }
        for (d in 0..7) { add(d, 9, "mm seri"); add(d, 11, "saptiya"); add(d, 11, "sapten", true, 2); add(d, 15, "avan bike seat maathitan"); if (d % 2 == 0) add(d, 15, listOf("nice", "aiyo", "oh", "apdiya")[d / 2], true, 3) }
        fun ask(text: String, hour: Int) = h.suggest(Scene("x", l, listOf(text), "new", "x", at(8, hour))).map { it.text }
        assertEquals(emptyList<String>(), ask("mm seri", 9)); assertEquals(emptyList<String>(), ask("avan bike seat maathitan", 15)); assertEquals("sapten", ask("saptiya", 11).first())
    }

    /** A start is written the way this person writes here: small letters, no exclamation marks, "da" at the end. */
    @Test fun aStartTakesOnTheTone() {
        val l = (0 until 8).flatMap { talk(it, 13, "padam epdi iruku", "Me: semma da") + talk(it, 18, "match paathiya", "Me: illa da") }
        val r = ask(l, 9, 13, "seekiram vaa"); assertTrue("$r", "seri da" in r)
        val e = (0 until 12).flatMap { talk(it, 13, "The report is ready", "Me: great") }
        val t = ask(e, 13, 13, "Thanks a lot!"); assertTrue("$t", t.isNotEmpty() && t.all { it[0].isLowerCase() && '!' !in it })
    }

    // ---- how often it is right

    /** The answers of the app until now, kept here to compare with. */
    private object Before {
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

        fun of(text: String): List<String> = RULES.firstOrNull { it.r.containsMatchIn(text) }?.let { when (Simple.language(text)) { "ta" -> it.ta; "tl" -> it.tl; else -> it.en } }.orEmpty()
    }

    /** What an incoming message is about ([ins]: its wordings) and what this person answers: "intent@hours weight: wording/wording". */
    private class Theme(val often: Int, val ins: List<String>, val outs: List<Out>)
    private class Out(val intent: String, val hours: IntRange, val weight: Int, val texts: List<String>)
    private class One(val id: String, val themes: List<Theme>, val odd: List<String>)

    private fun one(id: String, text: String): One {
        val rows = text.trim().lines().map { it.trim() }.filter { it.isNotEmpty() }; val all = ArrayList<Theme>(); var odd = emptyList<String>()
        for (r in rows) {
            if (r.startsWith("odd ")) { odd = r.removePrefix("odd ").split('/').map { it.trim() }; continue }
            val (head, outs) = r.split("=>"); val often = head.trim().substringBefore(' ').toInt()
            all += Theme(often, head.trim().substringAfter(' ').split('/').map { it.trim() }, outs.split(';').map { o ->
                val (h, t) = o.split(':', limit = 2); val (name, w) = h.trim().split(' '); val span = name.substringAfter('@', "").ifEmpty { "0-23" }.split('-').map { it.toInt() }
                Out(name.substringBefore('@'), span[0]..span[1], w.toInt(), t.split('/').map { it.trim() }) })
        }
        return One(id, all, odd)
    }

    /** Six people this person talks with, each in another way. */
    private val six = listOf(
        one("host", """
            4 enga iruka/dei enga iruka/enga da/enga irukka machan => work@9-17 6: office la da/office la iruken; home@18-23 6: veetla da/veetla dhaan; home@0-8 5: veetla da; way 2: vandhute iruken da/on the way da
            3 saptiya/saptiya da/saptacha/lunch aacha => yes 5: sapten da/ippo dhaan sapten; notyet 3: innum illa da/innum sapdala da; yes 1: hm sapten
            3 enna panra/enna panra da/enna pannra ippo => work@9-17 6: velai la iruken da/meeting la iruken; idle@18-23 6: summa dhaan da/onnum illa da; idle@0-8 3: summa dhaan da
            3 varuviya/innaiku varuviya da/evening varuva la/ground ku varuviya => ok 5: varen da/seri varen/kandippa varen da; no 3: innaiku mudiyadhu da/illa da varala; tell 2: apram solren da/paathu solren
            2 polama/padam polama/tea ku polama da/bike la polama => ok 6: polam da/vaa polam; no 2: innaiku vendam da; tell 1: apram paakalam da
            2 seekiram vaa/sikram vaa da/konjam seekram va => way 4: vandhute iruken da/on the way da; soon 3: 2 nimisham da/idho vandhuten da
            3 😂😂/haha semma da/lol => laugh 6: 😂😂/🤣🤣/haha; right 1: aama da
            2 gn da/good night da/seri thoongaporen gn => gn 6: gn da/good night da
            1 thanks da/romba thanks machan => welcome 5: paravala da/adhellam onnum illa da; laugh 1: 😂
            2 call pannu/free ah irundha call pannu/call panna mudiyuma => ok 4: seri da/panren da; later 4: apram panren da/konja neram kalichu panren
            2 eppo varuva/evlo neram aagum/eppo da varuva => soon 5: ippo vandhuduven da/konja nerathula varen; tell 2: apram solren da
            odd nethu antha bridge pakkathula oru periya maram vizhundhuduchu/un cycle chain thirumba kazhanduchu/avan pudhu guitar vaangirukan/mazhai romba pesudhu inga
        """),
        one("contact", """
            4 saptingala/saptacha pa/enna sapteenga => yes 7: Sapten, neenga saptingala/Sapten, neenga; notyet 3: Innum illa, ini dhaan sapdanum
            3 enga irukinga/veetla irukingala/enga irukeenga pa => work@9-17 6: Office la iruken; home@18-23 6: Veetla dhaan iruken; home@0-8 5: Veetla dhaan iruken; way 2: Vandhutu iruken
            2 epdi irukinga/udambu epdi iruku/nalla irukingala => fine 7: Nalla iruken, neenga epdi irukinga/Nalla iruken neenga
            2 eppo varinga/eppo varuveenga/enaiku varinga => soon 3: Konja nerathula varen; weekend 5: Sunday varen/Vara Sunday varen
            2 paal vaangitu vanga/kaai vaangitu vaanga/marundhu vaangitu vanga => ok 7: Seri vaangitu varen/Seringa; way 1: Vandhutu iruken
            2 kovilukku pogalama/veliya pogalama => ok 5: Seri pogalam; no 2: Innaiku mudiyadhu, naalaiku pogalam
            2 gm/good morning/kaalai vanakkam => gm 7: Good morning/Good morning 🙏
            2 good night/iravu vanakkam => gn 7: Good night, nalla thoongunga/Good night
            1 romba nandri/nandri pa => welcome 6: Paravala/Idhuku ellam edhuku nandri
            2 phone pannunga/konjam call pannunga => ok 4: Seri panren; later 4: Konja nerathula panren
            odd pakkathu veetla pudhusa oru poonai vandhuruku/maadila thakkali chedi nalla valarndhuruku/current pona vaaram rendu thadava pochu
        """),
        one("guest", """
            4 சாப்பிட்டியா/சாப்டியா/சாப்பிட்டாச்சா => yes 6: சாப்பிட்டேன், நீ/இப்ப தான் சாப்பிட்டேன்; notyet 3: இன்னும் இல்ல
            3 எங்க இருக்க/எங்க இருக்கே/வீட்டுக்கு வந்துட்டியா => work@9-17 6: ஆபீஸ்ல இருக்கேன்; home@18-23 6: வீட்ல தான்/வீட்ல இருக்கேன்; home@0-8 4: வீட்ல தான்; way 2: வந்துட்டு இருக்கேன்
            3 என்ன பண்ற/என்ன பண்ணுற இப்ப => work@9-17 6: வேலைல இருக்கேன்; idle@18-23 6: சும்மா தான் இருக்கேன்/டிவி பாக்குறேன்; idle@0-8 3: சும்மா தான் இருக்கேன்
            2 எப்போ வருவ/எப்ப வருவ => soon 5: கொஞ்ச நேரத்துல வரேன்; tell 2: அப்புறம் சொல்றேன்
            2 நாளைக்கு வருவியா/சாயங்காலம் வருவியா => ok 5: கண்டிப்பா வரேன்/சரி வரேன்; no 3: முடியாது, வேலை இருக்கு
            2 கடைக்கு போலாமா/வெளிய போலாமா => ok 6: போலாம் வா/சரி போலாம்; no 2: இன்னைக்கு வேண்டாம்
            2 காலை வணக்கம்/குட் மார்னிங் => gm 7: காலை வணக்கம்/காலை வணக்கம் 😊
            2 இனிய இரவு/குட் நைட் => gn 7: இனிய இரவு/நல்லா தூங்கு
            1 நன்றி/ரொம்ப நன்றி => welcome 6: பரவாயில்ல
            odd மாடியில புது விளக்கு போட்டிருக்காங்க/பக்கத்து தெருவுல ஒரே கூட்டம்/அந்த புத்தகத்தை நேத்து முடிச்சேன்
        """),
        one("player", """
            3 Are you free for a quick call?/Can we talk for a bit?/Do you have a moment? => ok 5: Sure, call me now./Yes, go ahead.; later 4: In a meeting, will call you back./Can we do it after lunch?
            2 Did you finish the slides?/Is the report done?/Have you completed the draft? => done 4: Yes, just finished it./Done, please check.; notyet 4: Not yet, almost there./Still working on it.
            2 Can you review this today?/Could you please check my draft?/Can you take a look? => ok 6: Sure, will do./Okay, I will take a look.; later 2: Tomorrow morning okay?
            2 Good morning!/Morning/Good morning team mate => gm 7: Good morning!/Morning!
            2 Thanks a lot!/Thank you so much/Thanks for the help => welcome 7: You're welcome./Happy to help.
            2 Are you coming to the office today?/Will you be in office today? => ok 5: Yes, on my way./Yes, I will be there.; no 3: No, working from home today.
            2 Where are you?/Are you at your desk? => work@9-17 5: At my desk./In the meeting room.; way 2: On my way.; home@18-23 5: Already left for the day.
            2 Lunch?/Shall we go for lunch?/Coffee? => ok 6: Yes, let's go./Give me a minute.; no 2: Not today, sorry.
            1 Sorry for the delay/Sorry, I am running late => fine 6: No problem./No worries, take your time.
            odd The new printer is on the third floor now/The client liked the green version better/They painted the lift lobby again
        """),
        one("neighbour", """
            3 where are you da/enga iruka bro/where r u => work@9-17 6: At office bro/office bro; home@18-23 6: Home bro/veetla bro; home@0-8 4: Home bro; way 2: On the way bro
            3 what doing/enna panra bro/wyd => work@9-17 6: Working bro, konjam busy; idle@18-23 6: Chilling bro/Nothing bro, summa; idle@0-8 2: Chilling bro
            2 gym varuviya/gym coming ah/today gym ah => ok 5: Yes bro coming/varen bro; no 4: Today no bro, tired/innaiku skip bro
            2 had dinner/dinner aacha/saptiya bro => yes 6: Yes bro, nee/Done bro; notyet 3: Not yet bro
            2 match pakkalama/movie polama bro/weekend plan ah => ok 5: Done bro polam/Sure bro; tell 3: Will check and tell bro
            2 thanks bro/thank you so much bro => welcome 6: Anytime bro/No issues bro
            2 lol/😂😂/haha bro => laugh 6: 😂😂😂/haha bro
            2 call me/call when free => later 5: Will call in some time bro; ok 3: Calling bro/ok bro
            1 sorry bro/sorry bro late aagum => fine 6: No issues bro/Its ok bro
            2 gn bro/good night => gn 6: Gn bro/Good night bro
            odd That new cafe near the signal is always full/avan bike seat maathitan/somebody parked right across our gate
        """),
        one("cousin", """
            4 yenga iruke/engha iruka/yenga da => work@9-17 6: clg la/clg la iruken; home@18-23 6: veetla than/vitla than; home@0-8 4: vitla than; way 2: bus la iruken
            3 yenna pandre/enna pandra/yenna pannitu iruke => study@9-17 5: class la iruken; idle@18-23 6: chumma than/reels paathutu iruken; idle@0-8 3: chumma than
            3 saptuteya/saptiyaa/sapdiya => yes 6: mm saptachu/saptutten; notyet 3: illa inime than
            2 naalaiku variya/oorukku variya/leave ku variya => ok 5: mm varen; no 3: illa exam iruku; tell 2: theriyala paakalam
            2 phone panna/oru call pannu => later 5: k aprm panren; ok 3: k k
            2 vanthutiya/reach aayitiya/veetuku poitiya => yes 6: mm vanthuten/reached; way 3: innum illa bus la iruken
            2 gd nyt/gn/good nyt => gn 6: gn/gud nyt
            1 tq/tnx => welcome 6: paravala/its ok
            2 k/seri/mm => nothing 8: -; ok 1: mm
            odd maamaa pudhu radio vaangi maatitaru/antha kutty naai romba koraikudhu/thenga maram la irundhu oru kaai vizhundhuchu
        """),
    )

    /** Three others with other words, written at the same time and not looked at while the engine was made. */
    private val three = listOf(
        one("friend4", """
            3 enga irukeenga sir/sir enga irukinga => work@8-18 6: Site la iruken/Site la dhaan; home@19-23 6: Veetuku vandhuten/Veetla iruken; way 2: Vandhukitu iruken
            3 saar saptacha/tiffin saptingala => yes 6: Aachu, neenga/Aachu; notyet 3: Innum illa, velai pogudhu
            2 innaiku mudinjiduma/velai mudinjidha sir => done 4: Mudinjuduchu; notyet 5: Innum konjam iruku/Naalaiku mudichuduvom
            2 naalaiku varuveengala/kaalaila varuveengala => ok 6: Varen, kaalaila vandhuduven; no 2: Naalaiku leave
            2 cement anuppunga/konjam aal anuppunga => ok 6: Seri anuppuren/Anuppiduren
            2 vanakkam sir/vanakkam => hi 7: Vanakkam/Vanakkam sollunga
            1 nandri sir/romba nandri sir => welcome 5: Irukattum/Paravala
            odd andha jannal kambi konjam valanjiruku/kinathu motor sathama iruku
        """),
        one("friend5", """
            3 You home?/Where you at?/home yet? => home@17-23 6: yep home/just got home; work@8-16 6: nope still at work; home@0-7 3: yep home
            2 Wanna grab dinner?/pizza tonight?/movie tonight? => ok 6: yesss lets go/im in; no 3: cant tonight, so tired
            2 how was your day/how was work => fine 5: it was okay, long day/pretty good, yours?
            2 what are you up to/wyd => idle@17-23 6: nothing much, watching stuff; work@8-16 5: working ugh
            2 night!/good night/sleep tight => gn 7: night night/nighty night
            2 lol/hahaha/😂 => laugh 6: lol/😂😂
            2 did you eat/eaten yet? => yes 5: yeah had noodles/yep; notyet 4: not yet, soon
            1 sorry im late/sorry!! => fine 6: all good/no worries
            odd the lamp in the hallway flickers again/they moved the bench to the pond side
        """),
        one("friend6", """
            3 எங்கடா இருக்க/எங்க டா => work@9-18 6: கடைல டா/கடைல தான் டா; home@19-23 6: வீட்ல டா; home@0-8 3: வீட்ல டா
            2 சாப்டியா டா/சாப்பிட்டியா மச்சி => yes 6: ஆச்சு டா/சாப்டேன் டா; notyet 3: இல்ல டா பசிக்குது
            2 கிரிக்கெட் வரியா/விளையாட வரியா டா => ok 6: வரேன் டா/இதோ வரேன்; no 3: இன்னைக்கு முடியாது டா
            2 எப்ப டா வருவ/இன்னும் எவ்ளோ நேரம் => soon 6: ரெண்டு நிமிஷம் டா/வந்துட்டே இருக்கேன் டா
            2 குட் நைட் டா/தூங்க போறேன் => gn 6: குட் நைட் டா
            1 தேங்க்ஸ் டா/நன்றி டா => welcome 5: பரவால்ல டா/விடு டா
            odd அந்த பழைய பாலம் திரும்ப திறந்துட்டாங்க/நேத்து ஆத்துல தண்ணி நிறைய
        """),
    )

    /** Which of the ready-made answers, the new start's and the old way's, say the same as which intent. */
    private val ready = mapOf(
        "home" to "veetla iruken/at home/வீட்ல இருக்கேன்/veetla/வீட்டில்", "way" to "vandhutu iruken/on my way/வந்துட்டு இருக்கேன்", "yes" to "sapten nee/sapten neenga/sapten/yes and you/aama/yes/சாப்பிட்டேன் நீ/சாப்பிட்டேன் நீங்க/சாப்பிட்டேன்/ஆமா/ஆமாங்க/aamanga",
        "notyet" to "innum illa/not yet/இன்னும் இல்ல", "idle" to "summa dhaan iruken/nothing much you/சும்மா தான் இருக்கேன்", "work" to "velai la iruken/working/வேலைல இருக்கேன்", "fine" to "nalla iruken nee/nalla iruken neenga/nalla iruken/no problem/its all right/im fine and you/நல்லா இருக்கேன் நீங்க",
        "soon" to "konja nerathula/in a while/கொஞ்ச நேரத்துல", "tell" to "apram solren/ill tell you/let me check/paathu solren/solren/ill tell you soon/பாத்து சொல்றேன்/பார்த்து சொல்றேன்/சொல்றேன்/அப்புறம் சொல்றேன்", "ok" to "seri/ok/okay/polam/sounds good/yes/aama/சரி/போலாம்/ஆமா/great/super",
        "no" to "innaiku mudiyadhu/mudiyadhu sorry/i cant sorry/no/no sorry/illa/illanga/இல்ல/முடியாது மன்னிக்கவும்/இன்னைக்கு முடியாது", "welcome" to "paravala/youre welcome/any time/eppavum/பரவாயில்ல/பரவாயில்லை/no problem", "gm" to "good morning/காலை வணக்கம்/morning how are you", "gn" to "good night/இனிய இரவு/nalla thoongu/nalla thoongunga/sleep well/நல்லா தூங்கு/நல்லா தூங்குங்க",
        "laugh" to "😂", "done" to "yes/aama", "hi" to "hi/vanakkam",
    ).flatMap { (k, v) -> v.split('/').map { flat(it) to k } }.groupBy({ it.first }, { it.second })

    /** Two texts are the same words when only case, signs, "da" and doubled letters differ. This is the test's own measure, not the engine's. */
    private fun flat(s: String): String = Regex("[\\p{L}\\p{M}]+").findAll(s.lowercase().replace("'", "").replace("’", "")).map { it.value }.filter { it !in setOf("da", "bro", "machan", "டா") }
        .joinToString(" ") { w -> w.replace("th", "d").replace("dh", "d").replace(Regex("(.)\\1+"), "$1").let { if (it.any { c -> c in '\u0B80'..'\u0BFF' }) it else it.first() + it.drop(1).filter { c -> c !in "aeiou" } } }.ifEmpty { if (s.any { it.code > 0xD000 }) "😂" else s }

    /** People do not type a word the same way twice. */
    private fun typed(s: String, r: Random, much: Double): String {
        if (s.any { it in '\u0B80'..'\u0BFF' } || r.nextDouble() > much) return s
        return when (r.nextInt(7)) { 0 -> s.replaceFirst("aa", "a"); 1 -> s.replaceFirst("dh", "th"); 2 -> s.replaceFirst("ee", "i"); 3 -> s.replaceFirst("kk", "k").replaceFirst("tt", "t"); 4 -> s + s.last(); 5 -> s.replaceFirstChar { if (it.isUpperCase()) it.lowercaseChar() else it.uppercaseChar() }; else -> s.replaceFirst("en", "ean") }
    }

    private class Score { var asked = 0; var hit = 0; var first = 0; var shown = 0; var offers = 0; var odd = 0; var oddShown = 0; var none = 0; var noneShown = 0
        fun line(name: String) = "%-10s right among three %5.1f %%, first %5.1f %%, something shown %5.1f %%, right where shown %5.1f %%, shown where nothing fits %5.1f %% (%d questions, %d odd ones)".format(name, 100.0 * hit / asked, 100.0 * first / asked, 100.0 * shown / asked, 100.0 * hit / maxOf(1, shown), 100.0 * oddShown / maxOf(1, odd), asked, odd) }

    /** Sixty days of [people]; what is written on the days of [tested] is guessed before it is learned. Gives the new way's score, the old way's, and what was wrong. */
    private fun play(people: List<One>, seed: Int, tested: IntRange, wrong: MutableList<String>? = null, start: Boolean = true): Triple<Map<String, Score>, Map<String, Score>, Double> {
        val r = Random(seed); val chats = people.associate { it.id to ArrayList<Line>() }; val meant = people.associate { it.id to HashMap<String, MutableSet<String>>() }
        val now = people.associate { it.id to Score() }; val was = people.associate { it.id to Score() }; var id = 0L; val h = Habits({ zone }, start); var spent = 0L; var calls = 0
        for (day in 0 until 60) {
            val shared = h.share(chats, emptyMap(), emptySet(), at(day, 6))
            for (p in people) {
                val chat = chats.getValue(p.id); val sum = p.themes.sumOf { it.often }
                for (hour in (7..23).filter { r.nextInt(100) < 65 }) {
                    val minute = r.nextInt(50); val odd = r.nextInt(100) < 12
                    var k = r.nextInt(sum); val t = p.themes.first { k -= it.often; k < 0 }
                    val text = typed(if (odd) p.odd.random(r) + " " + listOf("", "da", "innaiku", "paaru").random(r) else t.ins.random(r), r, 0.35).trim()
                    val outs = t.outs.filter { hour in it.hours }.ifEmpty { t.outs }; var o = r.nextInt(outs.sumOf { it.weight }); val out = outs.first { o -= it.weight; o < 0 }
                    val said = if (odd) (if (r.nextBoolean()) null else "odd" to listOf("apdiya", "oh", "aiyo", "nice").random(r)) else if (out.intent == "nothing") null else out.intent to typed(out.texts.random(r), r, 0.15)
                    val guid = "m${++id}"; val at = at(day, hour, minute)
                    if (day in tested) {
                        val t0 = System.nanoTime(); val picks = h.suggest(Scene(p.id, chat.toList(), listOf(text), guid, p.id, at), shared); spent += System.nanoTime() - t0; calls++
                        h.offered(guid, p.id, picks); val offer = picks.map { it.text }
                        for ((s, l) in listOf(now.getValue(p.id) to offer, was.getValue(p.id) to Before.of(text))) {
                            if (odd) { s.odd++; if (l.isNotEmpty()) s.oddShown++; if (l === offer && l.isNotEmpty()) wrong?.add("${p.id} ODD: $text -> $l"); continue }
                            if (said == null) { s.none++; if (l.isNotEmpty()) s.noneShown++; continue }
                            val right = l.map { x -> flat(x) == flat(said.second) || said.first in meant.getValue(p.id)[flat(x)].orEmpty() || said.first in ready[flat(x)].orEmpty() }
                            s.asked++; if (l.isNotEmpty()) s.shown++; if (true in right) s.hit++; if (right.firstOrNull() == true) s.first++
                            if (l === offer && true !in right) wrong?.add("${p.id} $hour h: $text -> $l, was ${said.second} (${said.first}), read as ${Sayings.read(text).kind}")
                        }
                    }
                    chat += Line(id, guid, p.id, false, at, text)
                    if (said != null) { meant.getValue(p.id).getOrPut(flat(said.second)) { HashSet() } += said.first; id++; chat += Line(id, "m$id", "", true, at + (1 + r.nextInt(6)) * 60_000L, said.second) }
                }
            }
        }
        return Triple(now, was, spent / 1e6 / calls)
    }
    private fun Map<String, Score>.all() = Score().also { a -> values.forEach { a.asked += it.asked; a.hit += it.hit; a.first += it.first; a.shown += it.shown; a.odd += it.odd; a.oddShown += it.oddShown; a.none += it.none; a.noneShown += it.noneShown } }

    @Test fun sixtyDaysWithSixPeople() {
        val out = StringBuilder(); val wrong = ArrayList<String>()
        fun tell(title: String, people: List<One>, days: IntRange, list: MutableList<String>?): Pair<Score, Score> {
            val (now, was, ms) = play(people, 7, days, list); out.append("$title\n")
            now.forEach { (k, v) -> out.append("  now    ${v.line(k)}\n  before ${was.getValue(k).line(k)}\n") }
            val a = now.all(); val b = was.all(); out.append("  NOW    ${a.line("all")}\n  BEFORE ${b.line("all")}\n  after \"ok\" and the like, which got no answer: shown now ${a.noneShown} of ${a.none}, before ${b.noneShown}\n  ${"%.2f".format(ms)} ms for each on this computer\n\n"); return a to b
        }
        val (a, b) = tell("Six people, the last ten of sixty days held back", six, 50..59, wrong)
        val (c, d) = tell("The same six, the first five days", six, 0..4, null)
        val (e, f) = tell("Three others, the last ten days", three, 50..59, null)
        // Does our own start help at all, and for how long?
        for (days in listOf(0..1, 2..4, 5..9, 50..59)) { val (on, _, _) = play(six, 11, days); val (off, _, _) = play(six, 11, days, start = false)
            out.append("Days ${days.first + 1} to ${days.last + 1}\n  with the start    ${on.all().line("all")}\n  without the start ${off.all().line("all")}\n") }
        File("build/measurements").mkdirs(); File("build/measurements/replies.txt").writeText(out.toString() + "\nNot right, of the six:\n" + wrong.joinToString("\n")); println(out)
        fun share(s: Score) = 100 * s.hit / s.asked
        assertTrue("$out", share(a) >= 80 && share(a) >= share(b) + 30)
        assertTrue("$out", share(c) >= share(d)); assertTrue("$out", share(e) >= 65 && share(e) >= share(f) + 25)
        assertTrue("$out", a.oddShown * 100 <= a.odd * 15)
    }
}
