package app.relay.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp

/**
 * How words can look. The signs stand in the text itself, so an app that does not know them shows something readable:
 * `*bold*`, `_italic_`, `~struck~`, `` `fixed width` ``, and before a line "> " for a quote and "- " for a list.
 */
internal enum class Dress(val sign: String, val label: String, val look: SpanStyle? = null) {
    BOLD("*", "Bold", SpanStyle(fontWeight = FontWeight.Bold)), ITALIC("_", "Italic", SpanStyle(fontStyle = FontStyle.Italic)),
    STRUCK("~", "Struck through", SpanStyle(textDecoration = TextDecoration.LineThrough)), CODE("`", "Fixed width", SpanStyle(fontFamily = FontFamily.Monospace)),
    QUOTE("> ", "Quote"), LIST("- ", "List");

    val line get() = look == null
}

private fun form(sign: String) = Regex("""(?<![\p{L}\p{N}$sign])$sign(?=\S)[^$sign\n]+(?<=\S)$sign(?![\p{L}\p{N}$sign])""")
private val FORMS = listOf(form("""\*""") to Dress.BOLD, form("_") to Dress.ITALIC, form("~") to Dress.STRUCK, form("`") to Dress.CODE)
/** For the signs in a message: there, and not seen. */
internal val HIDDEN = SpanStyle(Color.Transparent, 0.sp)

/** Words that wear something; [at] from the first sign to the last. */
internal class Worn(val at: IntRange, val dress: Dress)

/** What a text wears, never inside one of its addresses ([web]). A long text can hold thousands of each: it is read through once for the addresses, not once for every bold word. */
internal fun worn(text: String, web: List<IntRange>): List<Worn> = if (text.none { it in "*_~`" }) emptyList() else FORMS.flatMap { (form, d) -> form.findAll(text).map { Worn(it.range, d) }.filter { w -> web.none { it.first < w.at.last && w.at.first < it.last } } }
internal fun forms(text: String, web: List<IntRange>): List<Pair<IntRange, SpanStyle>> = worn(text, web).map { it.at to it.dress.look!! }

/** A line that is quoted or stands in a list, from its sign to its end. */
internal class Lined(val from: Int, val to: Int, val dress: Dress)
/** "- 5" and "> 100 km" alone are a number and its sign, not a list and not a quote. */
private val NUMBER = Regex("""[->] [\d.,:]+ ?\S{0,3}""")
internal fun lined(text: String): List<Lined> {
    if (!text.contains("> ") && !text.contains("- ") || NUMBER.matches(text)) return emptyList()
    val all = ArrayList<Lined>(); var at = 0
    while (at <= text.length) {
        val end = text.indexOf('\n', at).let { if (it < 0) text.length else it }
        if (end - at > 2 && !text[at + 2].isWhitespace()) (if (text.startsWith("> ", at)) Dress.QUOTE else if (text.startsWith("- ", at)) Dress.LIST else null)?.let { all += Lined(at, end, it) }
        at = end + 1
    }
    return all
}

/** The words alone, for places where nothing can be worn: lists of chats, notes outside the app, reading aloud. */
internal fun bare(text: String): String {
    if (text.none { it in "*_~`>" }) return text
    val gone = HashSet<Int>()
    worn(text, links(text).map { it.range }.toList()).forEach { gone += it.at.first; gone += it.at.last }
    lined(text).forEach { if (it.dress == Dress.QUOTE) { gone += it.from; gone += it.from + 1 } }
    return if (gone.isEmpty()) text else text.filterIndexed { i, _ -> i !in gone }
}

// ---- putting it on and taking it off

/** [text] after a change, and what is chosen in it then. */
internal class Dressed(val text: String, val from: Int, val to: Int)

/** Letters, digits, and the marks that belong to a letter, as in Tamil: a word is not cut between them. */
private fun Char.wordy() = isLetterOrDigit() || category.let { it == CharCategory.NON_SPACING_MARK || it == CharCategory.COMBINING_SPACING_MARK || it == CharCategory.ENCLOSING_MARK }

/** What of the chosen words can wear something: whole words, line by line, without the addresses, the blanks and the signs at the edges. The end is not part of it. */
private fun pieces(text: String, from: Int, to: Int, web: List<IntRange>, all: List<Worn>): List<IntRange> {
    val signs = HashSet<Int>().also { s -> all.forEach { s += it.at.first; s += it.at.last } }
    val heads = lined(text).associate { it.from to it.from + 2 }
    val out = ArrayList<IntRange>()
    fun add(low: Int, high: Int) {
        var s = maxOf(low, from); var e = minOf(high, to)
        while (s < e && (text[s].isWhitespace() || s in signs)) s++
        while (e > s && (text[e - 1].isWhitespace() || e - 1 in signs)) e--
        if (s >= e) return
        while (s > low && text[s].wordy() && text[s - 1].wordy()) s--
        while (e < high && text[e - 1].wordy() && text[e].wordy()) e++
        out += s until e
    }
    var at = 0
    while (at <= text.length && at < to) {
        val end = text.indexOf('\n', at).let { if (it < 0) text.length else it }
        if (end > from) { var p = heads[at] ?: at; for (r in web) if (r.first >= p && r.last < end) { add(p, r.first); p = r.last + 1 }; add(p, end) }
        at = end + 1
    }
    return out
}

/** The lines the choice touches, from their first letter to their end; empty ones are left alone. */
private fun touched(text: String, from: Int, to: Int): List<IntRange> {
    val out = ArrayList<IntRange>(); var at = 0
    while (at <= text.length) {
        val end = text.indexOf('\n', at).let { if (it < 0) text.length else it }
        if (end > from && at < to && text.substring(at, end).isNotBlank()) out += at until end
        at = end + 1
    }
    return out
}

/** Which looks the chosen words wear, all of them. */
internal fun wears(text: String, from: Int, to: Int): Set<Dress> {
    val web = links(text).map { it.range }.toList(); val all = worn(text, web)
    val p = pieces(text, from, to, web, all); val l = touched(text, from, to)
    return Dress.entries.filterTo(HashSet()) { d -> if (d.line) l.isNotEmpty() && l.all { text.startsWith(d.sign, it.first) } else p.isNotEmpty() && p.all { x -> all.any { it.dress == d && it.at.first < x.first && x.last < it.at.last } } }
}

/** Puts [d] on what is chosen, or takes it off when all of it wears it already. Null when it cannot be: the same sign stands in the words, or nothing is left to wear it. */
internal fun dress(text: String, from: Int, to: Int, d: Dress): Dressed? = if (d.line) lines(text, from, to, d) else words(text, from, to, d)

private fun lines(text: String, from: Int, to: Int, d: Dress): Dressed? {
    val all = touched(text, from, to).ifEmpty { return null }
    val off = all.all { text.startsWith(d.sign, it.first) }
    val b = StringBuilder(text); var f = from; var t = to
    for (l in all.asReversed()) {
        var old = if (text.startsWith(Dress.QUOTE.sign, l.first) || text.startsWith(Dress.LIST.sign, l.first)) 2 else 0
        if (!off) while (l.first + old < l.last && text[l.first + old].isWhitespace()) old++ // the sign stands right before the first word
        val new = if (off) "" else d.sign
        b.replace(l.first, l.first + old, new)
        fun moved(p: Int) = if (p >= l.first + old) p + new.length - old else if (p >= l.first) l.first + new.length else p
        f = moved(f); t = moved(t)
    }
    return Dressed(b.toString(), f, t)
}

private fun words(text: String, from: Int, to: Int, d: Dress): Dressed? {
    val web = links(text).map { it.range }.toList(); val all = worn(text, web); val same = all.filter { it.dress == d }
    val some = pieces(text, from, to, web, all).ifEmpty { return null }
    fun within(x: IntRange) = same.firstOrNull { it.at.first < x.first && x.last < it.at.last }
    val off = some.all { within(it) != null }
    fun count(t: String) = worn(t, links(t).map { it.range }.toList()).count { it.dress == d }

    var now = text; var f = 0; var t = -1 // t counts from the end: what changes before it does not move it
    for (x in some.asReversed()) {
        val was = count(now)
        val next: Triple<String, Int, Int> // the text, and what is chosen of this piece in it
        if (off) {
            val r = within(x)!!.at
            /** The part of the old one that stays as it was, with signs of its own. */
            fun rest(p: String): String { val core = p.trim(); return if (core.none { it !in "*_~`" }) p else p.substring(0, p.indexOf(core)) + d.sign + core + d.sign + p.substring(p.indexOf(core) + core.length) }
            val a = now.substring(r.first + 1, x.first); val m = now.substring(x.first, x.last + 1); val z = now.substring(x.last + 1, r.last)
            val l = rest(a); val e = rest(z)
            val part = now.replaceRange(r.first, r.last + 1, l + m + e)
            next = if (count(part) == was - 1 + (if (l != a) 1 else 0) + (if (e != z) 1 else 0)) Triple(part, r.first + l.length, r.first + l.length + m.length)
                else Triple(now.replaceRange(r.first, r.last + 1, a + m + z), r.first + a.length, r.first + a.length + m.length) // it cannot be parted there: all of it comes off
        } else {
            if (within(x) != null) { if (t < 0) t = now.length - x.last - 1; f = x.first; continue }
            var s = x.first; var e = x.last + 1
            same.forEach { if (it.at.first < e && it.at.last >= s) { s = minOf(s, it.at.first); e = maxOf(e, it.at.last + 1) } }
            repeat(3) { all.forEach { if (it.dress != d) { if (it.at.first == s - 1 && it.at.last < e) s--; if (it.at.last == e && it.at.first >= s) e++ } } } // around the whole of what is worn already, not across its edge
            val gone = HashSet<Int>().also { g -> same.forEach { if (it.at.first >= s && it.at.last < e) { g += it.at.first; g += it.at.last } } }
            val inner = now.substring(s, e).filterIndexed { i, _ -> s + i !in gone }
            val done = now.replaceRange(s, e, d.sign + inner + d.sign)
            // A sign that stood alone in the words could pair with a new one: then this look cannot be shown there.
            if (count(done) != was - gone.size / 2 + 1 || worn(done, links(done).map { it.range }.toList()).none { it.dress == d && it.at.first == s && it.at.last == s + 1 + inner.length }) return null
            next = Triple(done, s + 1, s + 1 + inner.length)
        }
        now = next.first; f = next.second; if (t < 0) t = now.length - next.third
    }
    return Dressed(now, f, now.length - t).takeIf { off || d in wears(now, f, now.length - t) }
}
