package app.relay.ai

/**
 * What the recogniser heard of mixed speech, as people type it: Tamil in Latin letters. A word this person's chats already have is written as it stands there,
 * found by its sound, so that a search finds it and a name is spelt right; English words that came in Tamil letters become English again in the same way.
 */
object Spoken {
    private val TOKEN = Regex("[\\p{L}\\p{M}]+")
    private fun tamil(w: String) = w.any { it in '\u0B80'..'\u0BFF' }
    private const val PULLI = '\u0BCD'
    private val SIGNS = mapOf('\u0BBE' to "aa", '\u0BBF' to "i", '\u0BC0' to "ee", '\u0BC1' to "u", '\u0BC2' to "oo", '\u0BC6' to "e", '\u0BC7' to "e", '\u0BC8' to "ai", '\u0BCA' to "o", '\u0BCB' to "o", '\u0BCC' to "au")
    private val VOWELS = mapOf('அ' to "a", 'ஆ' to "aa", 'இ' to "i", 'ஈ' to "ee", 'உ' to "u", 'ஊ' to "oo", 'எ' to "e", 'ஏ' to "e", 'ஐ' to "ai", 'ஒ' to "o", 'ஓ' to "o", 'ஔ' to "au")
    private val PLAIN = mapOf('ங' to "n", 'ஞ' to "n", 'ண' to "n", 'ந' to "n", 'ம' to "m", 'ய' to "y", 'ர' to "r", 'ல' to "l", 'வ' to "v", 'ழ' to "zh", 'ள' to "l", 'ன' to "n", 'ஜ' to "j", 'ஷ' to "sh", 'ஸ' to "s", 'ஹ' to "h")

    /** One Tamil word in Latin letters. The hard letters sound by what stands before them. */
    fun write(w: String): String = buildString {
        var i = 0
        while (i < w.length) {
            val c = w[i]; val bare = w.getOrNull(i + 1) == PULLI
            val double = bare && w.getOrNull(i + 2) == c
            val nasal = i > 1 && w[i - 1] == PULLI && w[i - 2] in "ஙஞணநமன"; val inside = i > 0 && w[i - 1] != PULLI // between two vowels
            val said = when (c) {
                'ஃ' -> { if (w.getOrNull(i + 1) == 'ப') { append('f'); i++; if (w.getOrNull(i + 1) == PULLI) i++ else if (w.getOrNull(i + 1) !in SIGNS) append('a') }; i++; continue }
                'க' -> if (double) "k" else if (nasal || inside && !bare) "g" else "k"
                'ச' -> if (double) { append("ch"); i += 2; if (w.getOrNull(i + 1) == PULLI) i++ else if (w.getOrNull(i + 1) !in SIGNS) append('a'); i++; continue } else if (nasal) "j" else "s"
                'ட' -> if (double) "t" else if (nasal || inside && !bare) "d" else "t"
                'த' -> if (double) { append("th"); i += 2; if (w.getOrNull(i + 1) == PULLI) i++ else if (w.getOrNull(i + 1) !in SIGNS) append('a'); i++; continue } else if (nasal || inside && !bare) "dh" else "th"
                'ப' -> if (double) "p" else if (nasal || inside && !bare) "b" else "p"
                'ற' -> if (double) "t" else if (nasal) "dr" else "r"
                'ங' -> if (bare && i + 2 == w.length) "ng" else "n"
                else -> PLAIN[c]
            }
            if (said != null) { append(said); if (bare) i++ else if (w.getOrNull(i + 1) !in SIGNS) append('a') } else append(SIGNS[c] ?: VOWELS[c] ?: "")
            i++
        }
    }

    /** How the words of [texts] are spelt, by their sound: the spelling that is used most. [names] come before everything. */
    fun known(texts: List<String>, names: List<String>): Map<String, String> {
        val many = HashMap<String, HashMap<String, Int>>()
        for (t in texts) for (m in TOKEN.findAll(t.take(600))) { val w = m.value.lowercase(); if (w.length in 3..20 && !tamil(w)) sound(w)?.let { many.getOrPut(it) { HashMap() }.merge(w, 1, Int::plus) } }
        val all = HashMap<String, String>(); Recall.everyday().forEach { w -> sound(w)?.let { all.putIfAbsent(it, w) } }
        for ((k, v) in many) all[k] = v.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).first().key
        for (n in names) for (m in TOKEN.findAll(n)) if (!tamil(m.value)) sound(m.value)?.let { all[it] = m.value }
        return all
    }
    /** Short words sound like too many others. */
    private fun sound(w: String) = Sayings.key(if (w.endsWith("ங்")) w + "க்" else w).takeIf { it.length > 2 }

    fun latin(text: String, known: Map<String, String> = emptyMap()) = TOKEN.replace(text) { m -> val w = m.value; if (!tamil(w)) w else sound(w)?.let(known::get) ?: write(w) }
}
