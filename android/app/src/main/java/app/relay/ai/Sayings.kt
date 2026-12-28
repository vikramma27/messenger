package app.relay.ai

import java.text.Normalizer

/** What kind of thing somebody says, as far as an answer depends on it. */
enum class Kind {
    /** Money, codes, addresses, promises, love: nothing is ever offered for these. */ PRIVATE,
    /** Somebody died. */ SAD, /** Somebody is ill, hurt or in trouble. */ GRAVE,
    BIRTHDAY, FESTIVAL, CONGRATS, NIGHT, MORNING, EVENING, THANKS, SORRY, LAUGH, WHERE, EATEN, DOING, HOW, WHEN, PLAN,
    /** Asked to do something. */ WILL, /** A question for yes or no. */ ASKED, /** A question only its answer fits. */ OPEN,
    COMING, BYE, GREET, OK, NONE,
}

/**
 * Everyday words as people type them, in English, Tamil and Tamil in Latin letters, where nobody agrees on a spelling: "epdi", "eppadi" and
 * "எப்படி" are one word here, "seri" and "ok" say the same. Plain Kotlin without Android; it only recognises, it never writes.
 */
internal object Sayings {
    /** One word in all its spellings. [sense]: what it says; [about]: what it is about, the same for "varen" and "varuviya". [light]: it says next to nothing by itself. */
    class Form(val id: Int, val about: String, val sense: String, val light: Boolean, val tamil: Set<String>)
    /** A word where it stands. [call]: a form of address. [hung]: one hangs on the word, as in "varenda". */
    class Word(val raw: String, val from: Int, val to: Int, val form: Form?, val call: Boolean, val hung: Boolean, val tongue: String?)

    // about sense ; English ; Tamil in Latin letters ; Tamil. A word in both of the first two belongs to neither language. * light, _ a space.
    private const val TABLE = """
ok ok ; ok okay okey oki okie okei k kk okk ; ok okay okey oki okie okei k kk okk ; ஓகே ஓக்கே
ok ok ; - ; seri sari serri sarri sarii serii seringa saringa ; சரி சரிங்க
yes yes ; yes yeah yep yup yea yess of_course ; yes ya s ss ; -
yes yes ; - ; aama ama aamaa aamam amam aam aamanga amanga ; ஆமா ஆமாம் ஆம் ஆமாங்க
no no ; no nope noo ; no ; -
no no ; - ; illa ille illai illae ila illaa illanga ; இல்ல இல்லை இல்லே இல்லங்க
good good ; good great nice awesome cool excellent perfect wow lovely ; good nice great ; -
good good ; super superb mass ; super sooper superu semma sema semmaya mass ; சூப்பர் செம அருமை
good good ; - ; nalla nallaa nallathu nalladhu nala ; நல்ல நல்லா நல்லது
fine good ; fine fyn ; fine ; -
come come.i ; coming ; varen varean varein vareen varren vaaren varenga varuven varuvaen vaaren ; வரேன் வர்றேன் வருவேன் வாரேன்
come come.did ; reached arrived ; vandhuten vandhutten vanthuten vanthutten vandhen vanthen vandhachu vanthachu vandhutom vanthutom reached ; வந்துட்டேன் வந்தேன் வந்தாச்சு
come come.not ; - ; varala varla varamaten varamatten varalai ; வரல வரலை வரமாட்டேன்
come come.ask ; - ; varuviya varuva varuve variya varriya varuveengala varuvingala varuvinga varuveenga varingala vareengala vareenga vandhutiya vandhutingala vandhiya vandha vareya ; வருவியா வர்றியா வரீங்களா வருவீங்களா வருவீங்க வருவே வந்துட்டியா
come come.do ; come ; va vaa vaanga vanga ; வா வாங்க
come come.on ; omw on_my_way on_the_way ; vandhutu vanthutu vandhuttu vandhukitu vandhundu vandhukittu vandhutte ; வந்துட்டு வந்துகிட்டு
go go.i ; going ; poren porean porein pogren poaren ; போறேன்
go go.did ; left ; poiten poitten poittean poyiten poitom ; போயிட்டேன்
go go.ask ; - ; poriya poringa poreenga poringala poitiya ; போறியா போறீங்களா போயிட்டியா
go go.do ; go ; po ponga poidu ; போ போங்க
go go.we ; let's lets shall_we ; polam polaam polama polaama pogalam pogalama pogalaama ; போலாம் போலாமா போகலாம் போகலாமா
start start.did ; started starting leaving ; kelambiten kelambitten kilambiten kilambitten kelambitom kilambitom kelamburen kilamburen kelambaren ; கிளம்பிட்டேன் கிளம்புறேன்
start start.ask ; - ; kelambitiya kilambitiya kelambitingala kilambitingala ; கிளம்பிட்டியா கிளம்பிட்டீங்களா
start start.we ; - ; kelambalama kilambalama kelambalam kilambalam ; கிளம்பலாமா கிளம்பலாம்
eat eat.i ; ate ; sapten saapten saptean sapitten saaptten saptuten saptachu saaptachu ; சாப்பிட்டேன் சாப்டேன் சாப்பிட்டாச்சு சாப்டாச்சு
eat eat.ask ; - ; sapta saptiya saptaya saapteya saapta saptacha saptingala sapteengala saptinga sapteenga sapitiya ; சாப்பிட்டியா சாப்டியா சாப்பிட்டீங்களா சாப்டீங்களா சாப்பிட்டாச்சா சாப்டாச்சா
eat eat.not ; - ; sapdala saapdala sapidala saapidala saptala ; சாப்பிடல சாப்டல சாப்பிடலை
eat eat.do ; eat eaten food lunch dinner breakfast tiffin meal ; sapadu saapadu sapdu saapdu lunch dinner breakfast tiffin ; சாப்பாடு சாப்பிடு லஞ்ச் டின்னர் டிபன்
eat eat.go ; eating ; sapduren saapduren sapdren sapidren saptu ; சாப்பிடுறேன் சாப்டுறேன்
eat eat.we ; - ; sapdalam sapidalam saapdalam sapdalama ; சாப்பிடலாம் சாப்பிடலாமா
do do.ask ; doing ; panra pandra panre pandre pannura pannure panringa panreenga pandringa pandreenga panriya ; பண்ற பண்ணுற பண்றே பண்றீங்க பண்ணுறீங்க
do do.i ; - ; panren pandren panrean pannuren pannren pandrean panraen ; பண்றேன் பண்ணுறேன்
do do.did ; done finished completed ; panniten pannitten mudinjudhu mudinjathu mudinjiduchu mudinjiruchu mudichiten mudichitten ; பண்ணிட்டேன் முடிஞ்சிடுச்சு முடிஞ்சது முடிச்சிட்டேன்
do do.askdid ; - ; mudinjidha mudinjutha mudinjuducha pannitiya mudichitiya ; முடிஞ்சுதா முடிஞ்சிடுச்சா பண்ணிட்டியா முடிச்சிட்டியா
do do.we ; - ; pannalam pannalaam pannalama pannalaama ; பண்ணலாம் பண்ணலாமா
do do.do ; - ; pannu pannunga ; பண்ணு பண்ணுங்க
do do.not ; - ; pannala pannalai ; பண்ணல
can can ; can could able possible ; mudiyum mudiyuma ; முடியும் முடியுமா
can can.not ; can't cant cannot couldn't ; mudiyadhu mudiyathu mudiyaadhu mudiyaathu mudiyala mudila ; முடியாது முடியல முடியலை
be be.i * ; am i'm im ; iruken irukken irken irukean irukkean irukkiren ; இருக்கேன் இருக்கிறேன்
be be.you * ; - ; iruka irukka iruke irukke irukinga irukeenga irukkeenga irukkinga irukura irukkura irukiya irukkiya irukingala ; இருக்க இருக்கே இருக்கீங்க இருக்கியா இருக்கீங்களா
be be.it * ; is are was were be ; iruku irukku irukum irundhuchu irukudhu ; இருக்கு இருக்கும் இருக்குது
how how ; how ; epdi eppadi epadi yepdi yeppadi eppudi eppdi ; எப்படி எப்டி
where where ; where whr ; enga enge engae yenga yenge ; எங்க எங்கே எங்கு
when when ; when ; eppo epo eppa eppodhu eppothu yeppo yepo ; எப்போ எப்ப எப்போது
what what ; what wat wht what's whats ; enna yenna ena ennanga ; என்ன
what what.up ; whats_up what's_up wassup sup wyd ; enna_vishayam enna_visayam ; என்ன_விஷயம்
why why ; why ; yen yaen ean ; ஏன்
who who ; who ; yaar yaaru yaru ; யார் யாரு
which which ; which ; edhu ethu endha ; எது எந்த
much much ; much many ; evlo evalo evvalavu evalavu ethana ethanai ; எவ்வளவு எவ்ளோ எத்தனை
here here ; here ; inga inge ingae ; இங்க இங்கே
there there ; there ; anga ange angae ; அங்க அங்கே
now now ; now ; ippo ipo ippa ippothu ippodhu ippove ; இப்போ இப்ப இப்பவே
now just ; just ; ippodhaan ippothaan ini inimel inimey ; இனி இனிமே
later later ; later after ; apram aprama appuram apuram aparam appram apparam aprm ; அப்புறம் அப்பறம் அப்புறமா
soon soon ; soon quickly quick fast ; seekiram seekram sikiram sikram seekirama ; சீக்கிரம் சீக்கிரமா
time time ; time while mins minutes ; neram nerathula nerathla time ; நேரம் நேரத்துல
day today ; today tonight ; innaiku innaikku iniku inniku innikku inaiku ; இன்னைக்கு இன்னிக்கு இன்று
day tomorrow ; tomorrow tmrw tmr tomo ; naalaiku naalaikku nalaiku nalaikku naalai nalaiki naliku ; நாளைக்கு நாளை
day yesterday ; yesterday ; nethu netthu nethiku ; நேத்து நேற்று
day morning ; morning mrng ; kaalaila kalaila kaalai kaalaiyila ; காலைல காலை
day evening ; evening eve ; sayangalam saayangalam saayandharam evening ; சாயங்காலம் சாயந்திரம்
day night ; night nite ; rathiri raathiri iravu night ; ராத்திரி நைட் இரவு
wish morning.wish ; good_morning gm gud_morning ; good_morning gm gud_morning kaalai_vanakkam kalai_vanakkam ; காலை_வணக்கம் குட்_மார்னிங்
wish evening.wish ; good_evening good_afternoon ; good_evening good_afternoon ; மாலை_வணக்கம்
wish night.wish ; good_night gn gud_night goodnight gdnt ; good_night gn gud_night goodnight iniya_iravu iravu_vanakkam ; இனிய_இரவு இரவு_வணக்கம் குட்_நைட்
yet yet ; yet still ; innum inum innu ; இன்னும்
home home ; home house ; veetla veetula veettula veettla vitla vetla home ; வீட்ல வீட்டுல
home home ; - ; veetuku veetukku veettukku vitku ; வீட்டுக்கு வீட்டுக்கு
home home ; - ; veedu veettu ; வீடு
work work ; office work working ; office ofc velai vela velaila work ; ஆபீஸ் ஆபீஸ்ல வேலை வேலைல
work meeting ; meeting ; meeting ; மீட்டிங் மீட்டிங்ல
out out ; out outside ; veliya velila veliye ; வெளிய வெளியே
road way ; - ; vazhila vazhiyila valila ; வழில வழியில
road road ; bus train traffic ; bus train traffic ; பஸ் டிரெயின் டிராபிக்
shop shop ; shop market ; kadaila kadaiku kadaikku kadai ; கடை கடைல கடைக்கு
learn class ; class college school ; class college school ; கிளாஸ் காலேஜ் ஸ்கூல்
busy busy ; busy ; busy bisi ; பிஸி
busy free ; free ; free ; ஃப்ரீ
call call ; call calling ; call koopidu kooppidu koopidren kooppidren koopduren koopiduren ; கால் கூப்பிடு கூப்பிடுறேன்
tell tell.i ; tell text message ; solren soldren solrean sollren solluren solraen ; சொல்றேன் சொல்லுறேன்
tell tell.do ; say ; sollu sollunga solu solunga ; சொல்லு சொல்லுங்க
see see.i ; see check checking look ; paakren pakren pakuren paakuren paathu pathu parthu paathutu ; பாக்குறேன் பார்த்து பாத்து பாத்துட்டு
see see.we ; see_you see_ya ; paakalam pakalam paakalaam paapom papom paappom ; பாக்கலாம் பார்க்கலாம் பாப்போம்
care care ; take_care tc care ; pathuko paathuko paathukko pathukonga paathukonga paathukkonga ; பாத்துக்கோ பாத்துக்கோங்க
know know ; know ; theriyum theriyuma ; தெரியும் தெரியுமா
know know.not ; dunno idk ; theriyala theriyadhu theriyathu therla theriyaadhu ; தெரியல தெரியாது
want want ; want need ; venum venuma vendum ; வேணும் வேணுமா
want want.not ; - ; vendam venam vendaam venaam ; வேண்டாம் வேணாம்
wait wait ; wait hold ; iru irunga wait ; இரு இருங்க
leave leave ; leave never_mind ; vidu vidunga ; விடு விடுங்க
sleep sleep ; sleep sleeping sleepy ; thoonguren thoongiten thoongitten thoongu thoongunga thungu thoonga thookam ; தூங்குறேன் தூங்கு தூங்குங்க தூங்க தூக்கம்
thanks thanks ; thanks thank thank_you thank_u thx tnx tq ty thanku thankyou ; thanks thank_you thx tnx tq nandri nanri ; நன்றி தேங்க்ஸ்
sorry sorry ; sorry soory ; sorry sori sorri mannichidu mannichuko manichidu mannichidunga ; சாரி மன்னிச்சிடு மன்னிக்கவும்
fine welcome ; no_problem no_worries you're_welcome your_welcome youre_welcome welcome any_time anytime it's_ok it's_okay its_ok its_okay it's_fine its_fine ; paravala paravalla paravaillai parava paravayilla paravaala paravailla no_problem welcome ; பரவாயில்ல பரவாயில்லை பரவால்ல
hi hi ; hi hey hello helo hii hai ; hi hey hello helo hii hai vanakkam vanakam vannakam ; வணக்கம் ஹாய் ஹலோ
bye bye ; bye byee tata cya ; bye byee tata ; பை டாட்டா
haha haha ; haha hehe lol lmao rofl hihi ; haha hehe lol hihi ; ஹாஹா ஹிஹி
hm hm ; hmm hm mm mmm hmmm ; hmm hm mm mmm hmmm ; ம்ம் ம்
happen happen ; happened ; aachu achu aachi aachuda aaguthu aagudhu aagum agum ; ஆச்சு ஆகுது ஆகும்
happen happen.ask ; - ; aacha achaa ; ஆச்சா
late late ; late ; late ; லேட்
none none ; nothing ; onnum onnume onumilla ; ஒண்ணும் ஒன்னும்
same simply ; chilling resting relaxing ; summa chumma summave ; சும்மா
sure sure ; sure definitely ; sure ; -
maybe maybe ; maybe perhaps ; maybe ; -
ready ready ; ready ; ready ; ரெடி
talk talk ; talk speak chat ; pesalam pesuren pesren pesu pesunga ; பேசலாம் பேசுறேன் பேசு
well well ; health ; udambu ; உடம்பு
brave brave ; - ; thairiyama dhairiyama thairiyam ; தைரியமா
sad sad ; - ; varuthama varuthamaa kashtama kastama ; வருத்தமா கஷ்டமா
not not * ; not don't dont didn't didnt won't isn't aren't haven't ; - ; -
very very * ; very so really too much ; romba rombo rumba roomba ; ரொம்ப
little little * ; little bit some ; konjam konja konjo konjum koncham ; கொஞ்சம் கொஞ்ச
i i * ; i me my mine ; naan nan naa enaku enakku ennaku naanum ; நான் எனக்கு நானும்
you you * ; you u ur your r ; nee ni unaku unakku unakum unakkum ; நீ உனக்கு உனக்கும்
you you * ; - ; neenga ninga neengalum ungaluku ungalukku ungalukum ungalukkum ; நீங்க உங்களுக்கு உங்களுக்கும்
x that * ; that it its it's this ; adhu athu idhu ithu adhellam athellam ; அது இது
x only * ; only than ; dhaan dhan thaan than ; தான்
x also * ; also again and but if then ; aana apo appo ; ஆனா அப்போ
x of * ; a an the to in at on for of with by from as up about ; la ku kku nu oda ; ல கு
x do * ; do does did have has had will would should let get got ; - ; -
x ah * ; ah oh aa ; ah aa oh ; ஆ ஓ
x we * ; we us they he she him her all any more been ; namma nama ellam ellaam avan aval avanga ; நம்ம எல்லாம்
x please * ; please pls plz ; please pls plz ; ப்ளீஸ்
"""
    /** Forms of address: they belong to the chat they were used in. */
    private val CALLS = ("da di daa dii dei dey dai doi machan machi macha machaan mapla mapilla mapilai mams maams maapla bro broo bruh dude sis sister anna annaa annan annae akka akkaa thambi thangachi sir saar mam maam ma'am madam " +
        "ma maa pa paa amma appa mama chithi athai kanna chellam thangam dear darling baby babe honey hubby boss thala thalaiva nanba nanban nanbaa buddy ji guru kutty pappa mate man " +
        "டா டி டேய் மச்சான் மச்சி மாப்ள அண்ணா அண்ணே அக்கா தம்பி தங்கச்சி சார் மேடம் மா பா அம்மா அப்பா கண்ணா செல்லம் தங்கம் நண்பா தல").split(' ').toSet()
    /** These two are also those who are talked about. */
    private val PARENTS = setOf("amma", "appa", "அம்மா", "அப்பா", "mama", "man")
    private val POLITE = ("sir saar mam maam ma'am madam anna annaa annan annae akka akkaa neenga ninga neengalum ungaluku ungalukku ungalukum ungalukkum நீங்க உங்களுக்கு உங்களுக்கும் சார் மேடம் அண்ணா அண்ணே அக்கா").split(' ').toSet()
    private val CLOSE = "da di daa dii dei dey dai machan machi macha machaan mapla maapla nee ni unaku unakku unakum unakkum டா டி டேய் மச்சான் மச்சி மாப்ள நீ உனக்கு உனக்கும்".split(' ').toSet()

    private val exact = HashMap<String, Form>()
    private val sounds = HashMap<String, Form>()
    private val both = HashSet<String>()
    private val phrases = HashMap<String, Form>()

    private val TOKEN = Regex("[\\p{L}\\p{M}\\p{N}]+(?:['’][\\p{L}]+)*")
    private val LONG = Regex("(.)\\1{2,}")
    private val TWICE = Regex("(.)\\1+")
    private fun tamil(s: String) = s.any { it in '\u0B80'..'\u0BFF' }

    private const val SOFT = "aeiou"
    private val LETTERS = "க=k ங=n ச=s ஞ=n ட=t ண=n த=t ந=n ப=p ம=m ய=y ர=r ல=l வ=v ழ=l ள=l ற=r ன=n ஜ=s ஷ=s ஸ=s ஹ=h".split(' ').associate { it[0] to it[2] }
    private val SIGNS = mapOf('\u0BBE' to 'a', '\u0BBF' to 'i', '\u0BC0' to 'i', '\u0BC1' to 'u', '\u0BC2' to 'u', '\u0BC6' to 'e', '\u0BC7' to 'e', '\u0BC8' to 'e', '\u0BCA' to 'o', '\u0BCB' to 'o', '\u0BCC' to 'o')
    private val VOWELS = "அ=a ஆ=a இ=i ஈ=i உ=u ஊ=u எ=e ஏ=e ஐ=e ஒ=o ஓ=o ஔ=o".split(' ').associate { it[0] to it[2] }
    private fun latin(w: String): String = buildString {
        w.forEachIndexed { i, c ->
            val k = LETTERS[c]
            if (k != null) { append(k); val n = w.getOrNull(i + 1); if (n == null || (n !in SIGNS && n != '\u0BCD')) append('a') } else (SIGNS[c] ?: VOWELS[c])?.let { append(it) }
        }
    }

    init {
        TABLE.trim().lines().forEachIndexed { i, row ->
            val (head, en, tl, ta) = row.split(';').map { it.trim() }
            val h = head.split(' ')
            fun words(s: String) = if (s == "-") emptyList() else s.split(' ')
            val f = Form(i, h[0], h[1], h.size > 2, (words(tl) + words(ta)).toSet())
            both += words(en).filter { it in words(tl) }.map { it.replace('_', ' ') }
            for (w in words(en) + words(tl) + words(ta)) if ('_' in w) phrases.putIfAbsent(w.replace('_', ' '), f) else exact.putIfAbsent(w, f)
            for (w in words(tl) + words(ta)) if ('_' !in w && w.length > 3) sounds.putIfAbsent(key(w), f)
        }
    }

    /** How a word sounds, whoever types it: "vandhuten", "vanthutten" and "வந்துட்டேன்" come out alike. The first and the last vowel stay, for "enga" is not "inga". */
    fun key(word: String): String {
        val s = (if (tamil(word)) latin(word) else word.lowercase()).let { if (it.length > 5 && it.endsWith("lai")) it.dropLast(1) else it } // "theriyalai" is "theriyala"
        val b = StringBuilder(); var i = 0
        while (i < s.length) {
            val c = s[i]; val two = if (i + 1 < s.length) s.substring(i, i + 2) else ""
            var step = 1
            val o: Char? = when (two) {
                "zh" -> { step = 2; 'l' }
                "th", "dh" -> { step = 2; 't' }
                "ch", "sh" -> { step = 2; 's' }
                "kh", "gh", "ck" -> { step = 2; 'k' }
                "ph", "bh" -> { step = 2; 'p' }
                "aa" -> { step = 2; 'a' }
                "ee", "ii", "ie" -> { step = 2; if (two == "ee" && i + 3 == s.length && s[i + 2] == 'n') 'e' else 'i' } // "vandhuteen" is "vandhuten"
                "oo", "uu" -> { step = 2; 'u' }
                "ae", "ai", "ei", "ea" -> { step = 2; 'e' }
                "oa", "ou", "au" -> { step = 2; 'o' }
                else -> when (c) {
                    'd' -> 't'; 'g', 'q', 'c' -> 'k'; 'b', 'f' -> 'p'; 'w' -> 'v'; 'j', 'z', 'x' -> 's'; 'h', '\'', '’' -> null
                    'y' -> if (i == s.length - 1 && i > 0 && s[i - 1] !in SOFT) 'i' else if (i == 0 && s.getOrNull(1) != 'e') 'y' else null
                    else -> c
                }
            }
            if (o != null && b.lastOrNull() != o) b.append(o)
            i += step
        }
        val first = b.indexOfFirst { it in SOFT }; val last = b.indexOfLast { it in SOFT }
        return b.filterIndexed { n, c -> c !in SOFT || n == first || n == last }.toString()
    }

    /** The spelling in the table that is meant: "okkkk" is "ok". */
    private fun find(w: String): String? = if (w in exact) w else if (HAHA.matches(w)) "haha" else if (!LONG.containsMatchIn(w)) null else listOf(w.replace(LONG, "$1"), w.replace(LONG, "$1$1"), w.replace(TWICE, "$1")).firstOrNull { it in exact }
    private val HAHA = Regex("(?:ha|he|hi){2,}h?|(?:ஹா|ஹி){2,}")
    private fun heard(w: String): Form? = if (w.length < 4 && !tamil(w) || w.any(Char::isDigit) || w.startsWith("ch") || w.startsWith("sh")) null else key(w).takeIf { it.length > 1 }?.let { sounds[it] }

    private fun word(raw: String, from: Int, to: Int): Word {
        val w = raw.lowercase().replace('’', '\'')
        if (w in CALLS) return Word(w, from, to, null, true, false, if (w in setOf("sir", "sister", "dear", "darling", "baby", "babe", "honey", "bro", "broo", "dude", "sis", "boss", "man", "mate", "buddy", "madam", "mam", "maam", "ma'am")) null else if (tamil(w)) "ta" else "tl")
        val m = find(w); var f = m?.let { exact[it] }; var hung = false
        if (f == null && w.length > 4) for (end in listOf("da", "di", "டா", "டி")) if (w.endsWith(end)) { val b = exact[w.removeSuffix(end)]; if (b != null && !b.light) { f = b; hung = true } }
        if (f == null) f = heard(w)
        val t = if (tamil(w)) "ta" else if (f == null) "en?" else if (m == null) "tl" else if (m in both) null else if (m in f.tamil) "tl" else "en"
        return Word(w, from, to, f, false, hung, t)
    }

    /** A text taken apart. */
    class Said(val text: String, val words: List<Word>, val signs: List<String>) {
        /** Without forms of address. */
        val spoken = words.filter { !it.call }
        private val senses = spoken.mapNotNullTo(HashSet()) { it.form?.sense }
        fun has(sense: String) = sense in senses
        fun about(what: String) = spoken.any { it.form?.about == what }
        /** Nothing else of weight stands there. */
        fun only(vararg ok: String) = spoken.all { val f = it.form; f != null && (f.light || f.sense in ok || f.about in ok) }
        /** en, tl (Tamil in Latin letters), ta, or null for "ok" and "super", which belong to all. */
        val tongue: String? = words.map { it.tongue }.let { t -> if ("ta" in t) "ta" else if ("tl" in t || Simple.language(text) == "tl") "tl" else if (t.any { it == "en" } || t.count { it == "en?" } > 0) "en" else null }
        val question: Boolean = '?' in text || ASKING.any(::has) || spoken.lastOrNull()?.let { w -> w.form?.sense?.let { ".ask" in it } == true || w.raw.length > 5 && Q_END.containsMatchIn(w.raw) } == true
        /** What it says, whatever the spelling, the address and the politeness; two answers with the same meaning are one choice. */
        val meaning: Set<String> = if (has("yet") && senses.any { it == "no" || it.endsWith(".not") }) setOf("not yet") else spoken.filter { it.form?.light != true }.map { it.form?.sense ?: ("~" + key(Recall.stem(it.raw, true))) }.toSet().ifEmpty { spoken.map { it.form!!.sense }.toSet() }
            .ifEmpty { signs.map { sign(it) }.toSet() }
        val kind: Kind by lazy {
            val whole = kindOf(this); val parts = text.split(PARTS).filter { it.isNotBlank() }
            // "Saptiya? Enna panra?" is two things; what forbids an answer counts wherever it stands.
            if (whole in HEAVY || parts.size !in 2..5) whole else parts.map { kindOf(read(it)) }.let { l -> l.lastOrNull { it != Kind.NONE && it != Kind.OK && it != Kind.OPEN && it != Kind.GREET } ?: whole }
        }
        /** What makes it like another message, and how much. */
        val marks: Map<String, Float> by lazy {
            val m = HashMap<String, Float>()
            for (w in spoken) {
                val f = w.form
                if (w.raw == "sry") { m["=ok"] = 0.3f; m["=sorry"] = 0.3f } // it is written for both
                else if (f == null) m["~" + key(Recall.kin(w.raw) ?: Recall.stem(w.raw, tongue != "en"))] = 1f
                else if (f.light) m.merge("=" + f.sense, 0.08f, ::maxOf)
                else { m["=" + f.sense] = if (f.sense in ASKING) 1f else 0.6f; m.merge("+" + f.about, 0.45f, ::maxOf) }
            }
            signs.forEach { m["=" + sign(it)] = 0.5f }
            m
        }
    }
    private val PARTS = Regex("(?<=[?!.])\\s+|\\n+")
    /** What decides over everything else that was said with it. */
    val HEAVY = setOf(Kind.PRIVATE, Kind.SAD, Kind.GRAVE)
    private val ASKING = setOf("how", "where", "when", "what", "what.up", "why", "who", "which", "much")
    private val Q_END = Regex("(?:iya|iyaa|ingala|eengala|uma|umaa|acha|aacha|idha|utha|udha|யா|மா|ங்களா|ச்சா|தா)$")

    private val LAUGHS = setOf("😂", "🤣", "😆", "😹", "😅", "😄", "😁", "😀", "😝", "😜")
    private fun sign(s: String) = if (s in LAUGHS) "haha" else if (s == "👍" || s == "👌") "ok" else s

    /** The little pictures in a text, each by itself, without skin colours. */
    private fun signs(s: String): List<String> {
        val all = ArrayList<String>(); var i = 0
        while (i < s.length) { val c = s.codePointAt(i); if (c in 0x1F300..0x1FAFF && c !in 0x1F3FB..0x1F3FF || c in 0x2600..0x27BF || c == 0x2B50) all += String(Character.toChars(c)); i += Character.charCount(c) }
        return all.distinct()
    }

    fun read(text: String): Said {
        val s = Normalizer.normalize(text, Normalizer.Form.NFC)
        val t = TOKEN.findAll(s).toList()
        val words = ArrayList<Word>(); var i = 0
        while (i < t.size) {
            val two = if (i + 1 < t.size) (t[i].value + " " + t[i + 1].value).lowercase().replace('’', '\'') else ""
            val three = if (i + 2 < t.size) two + " " + t[i + 2].value.lowercase() else ""
            val n = if (three in phrases) 3 else if (two in phrases) 2 else 1
            val p = if (n == 3) three else two
            if (n > 1) words += Word(p, t[i].range.first, t[i + n - 1].range.last + 1, phrases[p], false, false, if (tamil(p)) "ta" else if (p in both) null else if (p.replace(' ', '_') in phrases.getValue(p).tamil) "tl" else "en")
            else { val x = t[i]; val w = word(x.value, x.range.first, x.range.last + 1)
                // "Appa hospital la": the father himself; "seri pa": a form of address stands at the end, or before a comma.
                val named = w.call && w.raw in PARENTS && !(i == t.size - 1 && i > 0) && s.getOrNull(x.range.last + 1) != ','
                words += if (named) Word(w.raw, w.from, w.to, null, false, false, w.tongue) else w }
            i += n
        }
        return Said(s, words, signs(s))
    }

    /** Any of the everyday words, and none that names a matter. */
    fun everyday(s: Said) = s.spoken.all { it.form != null && !it.hung } && s.signs.all { it in EVERYDAY_SIGNS }
    private val EVERYDAY_SIGNS = LAUGHS + setOf("👍", "👌", "🙏", "😊", "🙂", "😃", "🎉", "✌", "👋")
    fun known(word: String) = word in exact || word in CALLS
    fun polite(w: Word) = w.raw in POLITE || w.raw.length > 4 && (w.raw.endsWith("nga") || w.raw.endsWith("ngala") || w.raw.endsWith("ங்க") || w.raw.endsWith("ங்களா")) && w.form?.sense != "where"
    fun close(w: Word) = w.raw in CLOSE || w.hung

    // ---- kinds

    private const val L = "(?<![\\p{L}\\p{M}\\p{N}])"
    private const val R = "(?![\\p{L}\\p{M}\\p{N}])"
    private fun rx(p: String) = Regex("$L(?:$p)", RegexOption.IGNORE_CASE)

    /** What is never offered, never learned from, and answered with nothing: money, codes, addresses, promises, love. */
    private val SECRET = rx("(?:otp|pass ?words?|pass ?codes?|passwd|pwd|pin|pin ?code|pincode|cvv|upi|ifsc|aadh?aa?r|pan card|user ?name|account|acc no|address|mugavari|door no|street|nagar|flat no|(?:phone|mobile|contact|un|unga|your) ?(?:number|no|nambar|namber)|number|nambar|code)$R" +
        "|முகவரி|பாஸ்வேர்ட்|கடவுச்சொல்|நம்பர்|அட்ரஸ்|அக்கவுண்ட்|ஓடிபி|தெரு$R")
    private val MONEY = rx("(?:money|cash|panam|panatha|kaasu|kasu|rupees?|rupaai?|rooba|rs|inr|loan|kadan|lend|borrow|gpay|g ?pay|google pay|phonepe|phone pe|paytm|salary|sambalam|pay|paid|payment|emi|invest\\p{L}*|lakhs?|latcham|crores?|kodi|thousand|aayiram|ayiram|hundred|nooru)$R|பண(?:ம்|த்த)|காசு|கடன்|ரூபா|சம்பள|லட்ச|ஆயிரம்|நூறு|கோடி$R")
    private val SIGN = Regex("[₹\\$€£]|[^\\s]@[^\\s]|https?:|www\\.|\\.(?:com|in|org|net)(?![\\p{L}])")
    private val SENT = Regex("$L(?:send|give|transfer|kudu|kudunga|anuppu|anuppunga|tha|thaanga|குடு|அனுப்பு)$R.*\\p{N}{2}|\\p{N}{2}.*$L(?:send|transfer|kudu|kudunga|anuppu|anuppunga|குடு|அனுப்பு)$R", RegexOption.IGNORE_CASE)
    private val LOVE = rx("(?:i )?(?:love|luv|lv) (?:you|u|ya|this man|her|him)$R|ily$R|kadhal|kaadhal|காதல|marry me|kalyanam panni|i miss (?:you|u)$R")
    private val SWORN = rx("promis|swear$R|sathiya|saththiya|சத்திய|guarantee|vaakku$R|வாக்கு")
    fun secret(text: String) = SECRET.containsMatchIn(text) || MONEY.containsMatchIn(text) || SIGN.containsMatchIn(text)
    fun sworn(text: String) = LOVE.containsMatchIn(text) || SWORN.containsMatchIn(text)

    private val DEATH = rx("pass(?:ed)? ?away|died$R|(?:is|was) dead$R|(?:is|are) no more$R(?! \\p{L})|death$R|funeral|rip$R|expired$R|condolence|(?:irandh|iranth)\\p{L}+|seth?thut\\p{L}*|sethut\\p{L}*|seththu ?po\\p{L}*|sethu ?po\\p{L}*|saavu$R|thavarit\\p{L}*|thavari ?po\\p{L}*|kaa?lam ?aa?(?:yi|iy|na|gi)\\p{L}*|maranam|இறந்த|காலமா(?:யி|னா|கி|ன )|மறைந்த|மறைவு|செத்து|தவறிட்|தவறி ?போ|மரண|சாவு")
    private val THINGS = rx("(?:phone|mobile|battery|laptop|charger|car|bike|network|wifi|wi-fi|internet|licen[cs]e|card|subscription|plan|pack|ticket|passport|போன்|laughing|of laughter)$R")
    private val ILL = rx("hospital|accident|fever|surgery|operation$R|icu$R|cancer|injur|fractur|sick$R|unwell|not (?:feeling )?well$R|fail(?:ed)?$R|fail ?aa\\p{L}*|kaa?ch?chal|joram$R|udambu (?:sari|seri|mudiya)|adi ?pat|vali(?:kk?udhu|kk?uthu)|thalai ?vali|crying|azhu|lost (?:my|his|her)|velai po|break ?up|broke up|depress|sad$R|மருத்துவமனை|ஆஸ்பத்திரி|ஹாஸ்பிடல்|விபத்து|காய்ச்சல்|உடம்பு (?:சரி|முடிய)|தலைவலி|வலிக்|அடிபட்|பெயில்|ஃபெயில்|அழு")
    private val HURT = setOf("😢", "💔", "😔", "😞", "😥")
    private val BIRTH = rx("(?:happy|hpy|iniya|இனிய)[^.!?]{0,14}?(?:b'?day|birth ?day|piran(?:dh|th|d|t)a ?naa?l|பிறந்த ?நாள்)|hbd$R|happy returns|(?:piran(?:dh|th|d|t)a ?naa?l|பிறந்த ?நாள்) ?(?:nal)?(?:vaa?(?:zh|l)(?:th)?thu|வாழ்த்து|நல்வாழ்த்து)")
    private const val FEASTS = "diwali|deepavali|deepawali|pongal|new year|puth?h?aandu|puthandu|christmas|xmas|eid|ramz[ae]n|ramadan|bakrid|onam|holi|navrat\\p{L}*|vinayagar? \\p{L}+|ganesh \\p{L}+|ayudha \\p{L}+|easter|karthigai|தீபாவளி|பொங்கல்|புத்தாண்டு|கிறிஸ்துமஸ்|ரம்ஜான்|ஈத்"
    private val FEAST = rx("(?:happy|hpy|merry|iniya|இனிய)[^.!?]{0,12}?(?:$FEASTS)|eid mubarak|(?:$FEASTS) ?(?:thirunaal |திருநாள் )?(?:nal)?(?:vaa?(?:zh|l)(?:th)?thu|wishes|வாழ்த்து|நல்வாழ்த்து)")
    private val PRAISED = rx("congrat|vaa?(?:zh|l)(?:th)?thu(?:k?kal|gal)|வாழ்த்து")
    private val CHOICE = rx("or$R|illa(?:na|naa)$R|அல்லது$R")
    private val DENIED = rx("(?:didn'?t|don'?t|won'?t|isn'?t|aren'?t|haven'?t|can'?t|couldn'?t|illaya|illayaa|இல்லையா)$R")
    private val AUX = Regex("^(?:(?:hey|hi|so|and|but|dear|bro|dei)[ ,]+)*(?:is|are|am|was|were|do|does|did|have|has|had|can|could|will|would|shall|should|may|you coming|you free|free|busy)$R", RegexOption.IGNORE_CASE)
    private val WANTED = Regex("^(?:(?:hey|hi|so|and|but|bro|dei|please|pls|plz)[ ,]+)*(?:can|could|will|would) (?:you|u)$R|$L(?:please|pls|plz)$R", RegexOption.IGNORE_CASE)
    private val WHOLE = Regex("(?:aa|ah|ya|ma|cha|ala|idha|udha|utha|[iu]ma|ingala|eengala|a)$|ா$")

    private fun kindOf(s: Said): Kind {
        val t = s.text.replace('’', '\''); val n = s.spoken.size
        if (secret(t) || sworn(t) || SENT.containsMatchIn(t)) return Kind.PRIVATE
        val laughs = s.has("haha") || s.signs.any { it in LAUGHS }
        if (DEATH.containsMatchIn(t)) return if (laughs || THINGS.containsMatchIn(t)) Kind.OPEN else Kind.SAD
        if (ILL.containsMatchIn(t) || s.signs.any { it in HURT }) return if (laughs) Kind.OPEN else Kind.GRAVE
        if (n == 0) return if (laughs) Kind.LAUGH else if (s.signs.isNotEmpty() && s.signs.all { sign(it) == "ok" }) Kind.OK else Kind.NONE
        if (s.only("haha")) return Kind.LAUGH
        if (BIRTH.containsMatchIn(t)) return Kind.BIRTHDAY
        if (FEAST.containsMatchIn(t)) return Kind.FESTIVAL
        if (PRAISED.containsMatchIn(t)) return Kind.CONGRATS
        if (s.has("night.wish")) return Kind.NIGHT
        if (s.has("morning.wish")) return Kind.MORNING
        if (s.has("evening.wish")) return Kind.EVENING
        if (n <= 9 && (s.has("sorry") || n > 2 && s.words.any { it.raw == "sry" })) return Kind.SORRY
        if (n <= 9 && s.has("thanks")) return Kind.THANKS
        if (s.question && (CHOICE.containsMatchIn(t) || DENIED.containsMatchIn(t))) return Kind.OPEN
        val you = s.has("you") || s.has("be.you")
        when {
            s.has("what.up") -> return Kind.DOING
            s.has("where") -> return if (s.only("where", "now", "go.ask", "come.on", "there", "here") && (you || n <= 2 || s.has("go.ask"))) Kind.WHERE else Kind.OPEN
            s.has("what") -> return if (s.has("do.ask") && s.only("what", "do.ask", "now", "there", "home", "today")) Kind.DOING else Kind.OPEN
            s.has("when") -> return if ((s.about("come") || s.has("start.ask") || s.has("go.ask")) && s.only("when", "come", "go", "start", "home", "here", "today", "tomorrow", "work")) Kind.WHEN else Kind.OPEN
            s.has("how") -> return if (you && s.only("how", "now", "well", "good", "hi", "do.ask", "day")) Kind.HOW else Kind.OPEN
            ASKING.any(s::has) -> return Kind.OPEN
        }
        if (s.spoken.any { it.form?.sense?.endsWith(".we") == true && it.form.sense != "see.we" } && n in 2..10) return Kind.PLAN
        if (s.about("eat") && s.question && !s.has("can") && !s.has("want") && s.only("eat", "happen.ask", "happen", "now", "yet", "do.askdid", "do.did", "day", "good")) return Kind.EATEN
        if (WANTED.containsMatchIn(t) || s.question && (s.has("come.ask") && !s.has("come.did") || s.has("can"))) return Kind.WILL
        if (!s.question && n in 2..10 && !s.has("not") && s.spoken.last().form?.sense in setOf("come.do", "do.do")) return Kind.WILL
        if (s.has("come.do") && !s.question && s.only("come.do", "soon", "home", "here", "now", "today", "tomorrow", "go.we")) return Kind.WILL
        if (s.question) { val w = s.spoken.last().raw; return if (AUX.containsMatchIn(t) || (s.tongue == "tl" || s.tongue == "ta") && WHOLE.containsMatchIn(w)) Kind.ASKED else Kind.OPEN }
        if (n <= 6 && !s.has("not") && !s.has("come.not") && (s.has("come.i") || s.has("come.did") || s.has("start.did") || s.has("come.on")) && s.only("come", "start", "home", "work", "road", "soon", "now", "today", "tomorrow", "ok", "just")) return Kind.COMING
        if (n <= 5 && s.has("bye")) return Kind.BYE
        if (n <= 4 && s.has("hi")) return Kind.GREET
        if (s.only("ok", "yes", "no", "good", "hm", "welcome", "haha")) return Kind.OK
        return Kind.NONE
    }

    private val GLAD = setOf("good", "haha", "ok", "yes", "welcome", "bye", "hi", "simply", "thanks", "free")
    private val HUSHED = setOf("🙏", "😔", "😢", "😞", "😥", "🕊", "❤", "🤗")
    /** Whether an answer may stand under sad news: nothing cheerful, nothing light. */
    fun grave(s: Said) = GLAD.none(s::has) && s.signs.all { it in HUSHED } && '!' !in s.text
}
