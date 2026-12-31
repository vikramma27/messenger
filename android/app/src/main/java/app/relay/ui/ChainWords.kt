package app.relay.ui

import android.content.Context
import app.relay.core.Letters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.lang.ref.SoftReference

/** The English words of the app's own list, of four to six letters. A star in the file: everybody knows the word, so it may be a hint. scripts/words/make.py writes it. */
internal class WordBook(val all: Set<String>, val known: List<String>) {
    companion object {
        private var kept = SoftReference<WordBook>(null)
        suspend fun of(c: Context): WordBook = kept.get() ?: withContext(Dispatchers.IO) {
            val all = HashSet<String>(60_000); val known = ArrayList<String>()
            c.assets.open("words.txt").bufferedReader().useLines { l -> l.forEach { w -> val s = w.removeSuffix("*"); if (s.isNotEmpty()) { all += s; if (s.length < w.length) known += s } } }
            WordBook(all, known).also { kept = SoftReference(it) }
        }
    }
}

/** Everyday Tamil words for a hint, chosen for this app: at least one for every letter a Tamil word can begin with. */
internal val TAMIL_WORDS = ("அம்மா அப்பா அரிசி ஆடு ஆறு இலை இரவு ஈரம் உப்பு ஊஞ்சல் எறும்பு எலி ஏணி ஐந்து ஒட்டகம் ஓடம் " +
    "காகம் கடல் குடை கதவு கண் கிளி கோழி குதிரை காலை சங்கு சாவி சிங்கம் சூரியன் செடி சேவல் சோறு சக்கரம் ஞாயிறு ஞானம் டமாரம் டப்பா " +
    "தேன் தாமரை தண்ணீர் தலை திராட்சை துணி தோட்டம் தங்கம் தேநீர் தாத்தா நரி நாய் நிலா நூல் நெல் நெருப்பு நகரம் நாற்காலி நட்சத்திரம் நண்பன் " +
    "பால் பூ பழம் பறவை பாட்டி பல் புலி பூனை பேருந்து படம் பந்து பாம்பு மரம் மலை மழை மாடு மீன் முயல் மேகம் மயில் மணி மான் மூக்கு மாலை " +
    "யானை யாழ் ரயில் ரோஜா ராஜா ராணி ரொட்டி லட்டு லாரி வீடு வானம் வாழை வண்டி வாத்து விளக்கு வெயில் வயல் வில் வாசல்").split(' ')

/** A word that would fit and was not said yet; easy ones first. Null when this app knows none. */
internal fun hintFor(last: String, said: Collection<String>, book: WordBook): String? {
    val had = said.mapTo(HashSet()) { Letters.bare(it) }
    fun from(l: Collection<String>) = l.filter { Letters.follows(last, it) && it !in had }.randomOrNull()
    return if (Letters.tamil(last)) from(TAMIL_WORDS) else from(book.known) ?: from(book.all)
}

/** With what the next word begins, as it is said: "“e”", "“ன” or “ந”". */
internal fun beginsWith(last: String): String = Letters.after(last).joinToString(" or ") { "“$it”" }
