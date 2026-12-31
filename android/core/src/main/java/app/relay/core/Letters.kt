package app.relay.core

import java.text.Normalizer

/**
 * What a word chain asks of a word: its first and its last letter as a reader sees them, not as a computer counts them. The Tamil "மா" is one letter written
 * with two signs. Worked out here and not by Android, whose rules change from version to version: two phones must never disagree about a letter.
 */
object Letters {
    const val LONGEST = 40
    private const val ZWNJ = 0x200C; private const val ZWJ = 0x200D
    private fun mark(c: Int) = c == ZWJ || c == ZWNJ || Character.getType(c).let { it == Character.NON_SPACING_MARK.toInt() || it == Character.COMBINING_SPACING_MARK.toInt() || it == Character.ENCLOSING_MARK.toInt() }

    /** The word as it is kept: one word of letters, small, in one spelling. Null for anything else. */
    fun word(s: String): String? {
        if (s.length > 4 * LONGEST) return null
        val w = Normalizer.normalize(s.trim(), Normalizer.Form.NFC).lowercase(java.util.Locale.ROOT)
        val all = w.codePoints().toArray()
        return w.takeIf { w.length <= LONGEST && all.size >= 2 && Character.isLetter(all[0]) && all.all { Character.isLetter(it) || mark(it) } }
    }

    /** The letters of a word, each with all signs that belong to it. */
    fun of(w: String): List<String> {
        val out = ArrayList<StringBuilder>()
        w.codePoints().forEach { c -> if (mark(c) && out.isNotEmpty()) out.last().appendCodePoint(c) else out += StringBuilder().appendCodePoint(c) }
        return out.map { it.toString() }
    }

    /** What two letters have in common when one may follow the other: "ம்", "மா" and "மி" are all "ம"; "é" is "e". */
    fun base(letter: String): String {
        val c = letter.codePointAt(0)
        return if (c in 0xAC00..0xD7A3) String(Character.toChars(c)) else String(Character.toChars(Normalizer.normalize(letter, Normalizer.Form.NFD).codePointAt(0)))
    }

    /** Hardly any Tamil word begins with these; the letter that sounds nearest to it may stand for it. */
    private val NEAREST = mapOf("ன" to "ந", "ண" to "ந", "ள" to "ல", "ழ" to "ல", "ற" to "ர", "ங" to "க", "ட" to "த", "ஜ" to "ச", "ஷ" to "ச", "ஸ" to "ச", "ஹ" to "க")

    /** With what the next word may begin: the last letter first, then the one that may stand for it. */
    fun after(w: String): List<String> = base(of(w).last()).let { listOfNotNull(it, NEAREST[it]) }
    fun follows(before: String, next: String) = base(of(next).first()) in after(before)
    /** Two spellings of one word. */
    fun same(a: String, b: String) = bare(a) == bare(b)
    fun bare(w: String) = w.filter { it.code != ZWJ && it.code != ZWNJ }
    fun tamil(w: String) = w.any { it in '\u0B80'..'\u0BFF' }
    fun english(w: String) = w.all { it in 'a'..'z' }
}
