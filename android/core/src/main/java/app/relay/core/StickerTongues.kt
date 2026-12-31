package app.relay.core

/**
 * Words that mean the same to whoever looks for a sticker: first in English, as the tables of the stickers have them, then as Tamil and Hindi are typed in Latin
 * letters, then in their own. Made by hand, on the phone. A word that is also an everyday word of another language here (maan is a deer, man is not) is left out.
 */
internal object StickerTongues {
    private val ROWS = """
laugh lol haha funny | sirippu siripu hasi hansi mazaak comedy | சிரிப்பு हँसी हंसी मज़ाक
smile happy | magizhchi sandhosham santhosham khushi khush muskaan | மகிழ்ச்சி சந்தோஷம் புன்னகை खुशी ख़ुशी मुस्कान
love heart | kadhal kaadhal anbu pyaar pyar ishq mohabbat dil | காதல் அன்பு இதயம் प्यार इश्क़ दिल मोहब्बत
kiss | mutham muththam umma chumma pappi | முத்தம் உம்மா चुम्मा पप्पी
sad cry | sogam azhugai azhuthu dukhi udaas rona | சோகம் அழுகை அழுது दुखी उदास रोना
angry | kovam kobam kopam gussa krodh | கோபம் கோவம் गुस्सा ग़ुस्सा
fear shock scream | bayam payam adhirchi athirchi darr | பயம் அதிர்ச்சி डर
wow surprise super awesome | semma vera sema aacharyam kamaal zabardast | சூப்பர் செம்ம ஆச்சரியம் वाह कमाल ज़बरदस्त
thanks thank please | nandri nanri shukriya dhanyavaad dhanyavad | நன்றி शुक्रिया धन्यवाद
hello hi | vanakkam vanakam namaste namaskar | வணக்கம் नमस्ते नमस्कार प्रणाम
pray folded | kumbidu saami prarthana pooja puja | கும்பிடு சாமி பிரார்த்தனை பூஜை प्रार्थना पूजा
bye | poitu varen alvida | போயிட்டு अलविदा
sorry | mannichidu mannippu maaf maafi | மன்னிச்சிடு மன்னிப்பு माफ़ माफ़ी माफ
yes ok agree | aama aamaam seri sari haan theek | ஆமா ஆமாம் சரி हाँ हां ठीक
no not never | illa illai vendam venaam nahi nahin | இல்லை இல்ல வேண்டாம் नहीं ना
good right | nalla nallathu nalladhu accha achha badhiya | நல்ல நல்லது अच्छा बढ़िया
bad wrong | mosam thappu bura galat | மோசம் தப்பு बुरा ग़लत गलत
sleep sleepy night | thookkam thookam thoongu iravu neend raat ratri | தூக்கம் தூங்கு இரவு नींद रात सोना
tired | kalaippu asathi thakan thaka | களைப்பு அசதி थकान थका थक
morning sun | kaalai kalai suriyan sooriyan subah suraj savera | காலை சூரியன் सुबह सूरज सवेरा
moon | nila nilaa chaand chand | நிலா चाँद चांद
star | natchathiram nakshatram sitara taara | நட்சத்திரம் तारा सितारा
rain | mazhai malai baarish barish | மழை बारिश
cloud weather | megam mausam baadal | மேகம் मौसम बादल
cold winter | kulir thandi sardi | குளிர் ठंड सर्दी
hot summer heat | veyil veiyil garmi | வெயில் சூடு गर्मी
fire | neruppu theeppori aag | நெருப்பு आग
water wave sea | thanni thanneer kadal paani samundar | தண்ணி தண்ணீர் கடல் पानी समुद्र
flower | malar phool | மலர் பூ फूल
tree plant leaf | maram chedi ped paudha | மரம் செடி पेड़ पौधा
food eat hungry tasty | saapadu sapadu saappadu pasi pasikkudhu khana khaana bhookh | சாப்பாடு சாப்பிடு பசி खाना भूख
drink | kudi peena | குடி पीना
tea | theneer chai chaay | தேநீர் டீ चाय
coffee | kaapi kaappi | காபி कॉफ़ी कॉफी
milk | paal doodh | பால் दूध
fruit | pazham palam phal | பழம் फल
mango | maambazham mambalam | மாம்பழம் आम
sweet cake | inippu mithai mithaai | இனிப்பு கேக் मिठाई मीठा
rice | saadham sadham chawal | சாதம் சோறு चावल
egg | muttai anda | முட்டை अंडा
birthday | pirandhanaal pirandha piranthanaal janmadin | பிறந்தநாள் பிறந்த जन्मदिन
congratulations celebrate | vaazhthukkal vazhthukkal valthukkal badhai mubarak | வாழ்த்துகள் வாழ்த்து बधाई मुबारक
party | kondattam jashn | கொண்டாட்டம் பார்ட்டி पार्टी जश्न
gift present | parisu tohfa uphaar | பரிசு तोहफ़ा तोहफा उपहार
diwali lamp fireworks | deepavali vilakku pattasu diya pataka patakha | தீபாவளி விளக்கு பட்டாசு दिवाली दीवाली दीया पटाखा
money coin | panam kaasu paisa rupaya | பணம் காசு पैसा रुपया
work office | velai kaam naukri | வேலை काम नौकरी
exam study book | padippu padikka thervu puthagam puththagam pariksha padhai kitaab | படிப்பு தேர்வு புத்தகம் परीक्षा पढ़ाई किताब
music song | paattu paatu isai gaana sangeet | பாட்டு இசை गाना संगीत
dance dances | aattam nadanam naach | ஆட்டம் நடனம் नाच
play game | vilaiyattu vilayattu khel | விளையாட்டு खेल
cricket | kirikket | கிரிக்கெட் क्रिकेट
win cup trophy | vetri jeet | வெற்றி जीत
strong power | balam sakthi shakti taaqat | பலம் சக்தி शक्ति ताक़त
hand | haath | கை हाथ
clap | kaithattal kaithattu taali | கைதட்டு கைதட்டல் ताली
eye eyes look see | kannu paaru aankh dekho | கண் கண்ணு பாரு आँख आंख देखो
think doubt | yosanai yosi sandhegam santhegam soch shak | யோசனை யோசி சந்தேகம் सोच शक
question what | enna kelvi kya sawaal | என்ன கேள்வி क्या सवाल
quiet silent hush | amaidhi amaithi chup shaant | அமைதி चुप शांत
sick fever medicine | kaichal kaaichal marundhu bukhar bukhaar dawa | காய்ச்சல் மருந்து बुखार दवा बीमार
home house | veedu veetla veettukku ghar | வீடு வீட்டுக்கு घर
dog | naai naayi kutta | நாய் कुत्ता
cat | poonai billi | பூனை बिल्ली
monkey | kurangu bandar | குரங்கு बंदर
cow ox | maadu gaay gaai | மாடு பசு गाय
horse | kudhirai ghoda | குதிரை घोड़ा
tiger | puli baagh | புலி बाघ
lion | singam sher | சிங்கம் शेर
rabbit | muyal khargosh | முயல் खरगोश
bird | paravai chidiya | பறவை चिड़िया पक्षी
peacock | mayil | மயில் मोर
fish | meen machhli machli | மீன் मछली
snake | paambu pambu saanp | பாம்பு साँप सांप
butterfly | pattaampoochi vannathupoochi titli | பட்டாம்பூச்சி வண்ணத்துப்பூச்சி तितली
goat | aadu bakri | ஆடு बकरी
ghost | pisasu bhoot | பேய் பிசாசு भूत
clown joke crazy | komaali paithiyam pagal joker | கோமாளி பைத்தியம் पागल जोकर
time late clock | neram samayam ghadi | நேரம் மணி समय घड़ी
fast rocket start | vegam seekiram jaldi | வேகம் சீக்கிரம் जल्दी
car travel | vandi payanam gaadi safar | வண்டி பயணம் கார் गाड़ी सफ़र सफर
bus | perundhu | பஸ் பேருந்து बस
train | rayil | ரயில் रेल ट्रेन
airplane plane | vimaanam vimanam jahaaz | விமானம் जहाज़ विमान
phone call | tholaipesi | போன் फ़ोन फोन
friend | nanban nanbi dost yaar | நண்பன் நண்பா தோழி दोस्त यार
family | kudumbam parivaar | குடும்பம் परिवार
beautiful cute nice shine | azhagu alagu sundar | அழகு सुंदर
proud | perumai garv | பெருமை गर्व
luck | adhirshtam athirshtam kismat | அதிர்ஷ்டம் किस्मत
hug comfort | kattipidi gale | கட்டிப்பிடி அணைப்பு गले
hundred | nooru sau | நூறு सौ
thumb | kattaiviral angootha | கட்டைவிரல் अंगूठा
finger point | viral ungli | விரல் उंगली
king crown queen | raja rani maharaja | ராஜா ராணி राजा रानी
"""
    /** What each word stands for in the tables, and the same by its sound for the longer ones: of the short ones too many sound alike. */
    private val exact = HashMap<String, HashSet<String>>(); private val heard = HashMap<String, HashSet<String>>()
    init {
        for (l in ROWS.lines()) {
            if (l.isBlank()) continue
            val p = l.split('|'); val mean = p[0].trim().split(' ').map(StickerWords::plain)
            for (w in p.flatMap { it.trim().split(' ') }) { if (w.isEmpty()) continue; val q = StickerWords.plain(w); exact.getOrPut(q) { HashSet() } += mean; if (q.length >= 5) StickerWords.sound(q).takeIf { it.length >= 4 }?.let { heard.getOrPut(it) { HashSet() } += mean } }
        }
    }
    /** The English words of the tables that [q], a plain word, can mean; [ear]: how it sounds. */
    fun of(q: String, ear: String): Set<String> = exact[q] ?: heard[ear].orEmpty()
    internal val rows get() = ROWS.lines().filter { it.isNotBlank() }
}
