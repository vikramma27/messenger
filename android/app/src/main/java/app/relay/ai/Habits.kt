package app.relay.ai

import app.relay.ai.Sayings.Said
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min

/**
 * What this person would answer. No model: it looks at what was answered to the like of it before, first in this chat and to this person, and offers
 * those very words. Where little is known yet there is a small start, in the language and the spelling of the chat. It would rather say nothing.
 * It keeps no store: everything is worked out from the messages that are there, so what is deleted is forgotten. Plain Kotlin without Android.
 * [clock]: the time zone this person was in at a moment, for a habit follows the clock on the wall. [start]: whether the small start is used at all.
 */
class Habits(internal val clock: (Long) -> ZoneId = { ZoneId.systemDefault() }, private val start: Boolean = true) {
    constructor(zone: ZoneId) : this({ zone })

    /** A message as it is read here. [text] is empty when nothing may be learned from it; it still stands between the others. [quote]: the message it answers. */
    class Line(val id: Long, val guid: String, val who: String, val mine: Boolean, val at: Long, val text: String, val quote: String = "")

    /**
     * What was just said, and where. [lines]: the chat until now, oldest first. [now]: what came last, one or several short messages of [who].
     * [others]: names that have no business here. [labels]: what kind of person it is, as this person sorted them. [meant]: in a group, whether it is said to this person.
     */
    class Scene(val chat: String, val lines: List<Line>, val now: List<String>, val guid: String, val who: String, val at: Long,
        val group: Boolean = false, val meant: Boolean = true, val others: Set<String> = emptySet(), val labels: Set<String> = emptySet())

    /** Where a phrase was used: message [id] in [chat] with the words [text]. */
    class Use internal constructor(val chat: String, val id: Long, val text: String, internal val shown: String, internal val asked: Asked, internal val at: Long, internal val worth: Double)
    /** One answer that is offered. [uses]: for one that comes from other chats, where it was used; it may only be shown while three of them still stand. */
    class Pick internal constructor(val text: String, val uses: List<Use>, internal val key: String, internal val meaning: Set<String>)
    /** The short everyday phrases this person used with at least three people. */
    class Shared internal constructor(internal val uses: MutableMap<String, List<Use>>, internal val tones: Map<String, Tone>, internal val tongue: String?) {
        fun drop(p: Pick) { uses.remove(p.key) }
    }

    /** What was said before an answer: the marks of all its lines, the last counting most. */
    internal class Asked(val marks: Map<String, Float>, val kind: Kind, val question: Boolean) { val weight = marks.values.sum() }
    /** How somebody is spoken with. [polite]: 1 with respect, -1 as among friends, 0 not known. */
    internal class Tone(val tongue: String?, val polite: Int, val labels: Set<String>)
    /** [said]: the answer, line by line; empty when none came. */
    private class Pair(val asked: Asked, val who: String, val guid: String, val at: Long, val said: List<Line>, val gap: Long)

    private val read = object : LinkedHashMap<String, Said>(512, 0.75f, true) { override fun removeEldestEntry(x: MutableMap.MutableEntry<String, Said>) = size > 8_000 }
    internal fun said(text: String): Said = read.getOrPut(text) { Sayings.read(text) }
    /** What was offered for which message, by its [mark]. */
    private val shown = object : LinkedHashMap<String, Set<String>>() { override fun removeEldestEntry(x: MutableMap.MutableEntry<String, Set<String>>) = size > 1_000 }

    fun forget() { read.clear(); shown.clear() }

    // ---- what may be offered at all

    /** The mark of what is said in a chat: it can be found again and not read back. */
    internal fun mark(chat: String, meaning: Set<String>): String = java.security.MessageDigest.getInstance("SHA-256").digest((chat + "|" + meaning.sorted().joinToString(" ")).encodeToByteArray()).take(8).joinToString("") { "%02x".format(it) }
    fun mark(chat: String, text: String) = mark(chat, said(text).meaning)

    internal fun safe(s: Said, others: Set<String>): Boolean = s.text.length <= LONGEST && s.spoken.size <= 8 && (s.words.isNotEmpty() || s.signs.isNotEmpty()) && s.text.none { it.isDigit() || it == '@' || it == '#' || it == '\n' } &&
        !Sayings.secret(s.text) && !Sayings.sworn(s.text) && s.words.none { w -> w.raw in others || others.any { it.length > 3 && w.raw.startsWith(it) } }

    /** Without the form of address at its beginning and its end; null when one hangs on a word. */
    private fun bare(s: Said): String? {
        if (s.words.any { it.hung } || s.spoken.isEmpty() && s.signs.isEmpty()) return null
        val a = s.words.indexOfFirst { !it.call }; val z = s.words.indexOfLast { !it.call }
        if (a < 0) return if (s.words.isEmpty()) s.text.trim() else null
        if ((a..z).any { s.words[it].call }) return null
        val from = if (a == 0) 0 else s.words[a].from
        val tail = s.text.substring(s.words[z].to)
        return (s.text.substring(from, s.words[z].to) + if (z == s.words.size - 1) tail else tail.filter { it in "?!" }).trim()
    }

    private val gaps = Regex("\\s+")
    private fun tidy(s: String) = s.trim().replace(gaps, " ")

    // ---- questions and their answers

    private fun asked(texts: List<String>): Asked {
        val all = texts.map(::said); val m = HashMap<String, Float>()
        all.asReversed().forEachIndexed { i, s -> val w = if (i == 0) 1f else if (i == 1) 0.6f else 0.35f; s.marks.forEach { (k, v) -> m.merge(k, v * w, ::maxOf) } }
        val kinds = all.map { it.kind }
        val kind = kinds.firstOrNull { it in Sayings.HEAVY } ?: kinds.lastOrNull { it !in LOOSE } ?: kinds.last()
        return Asked(m, kind, all.any { it.question })
    }

    /** Takes a chat apart into what was said to this person and what they answered. */
    private fun pairs(lines: List<Line>, until: Long): List<Pair> {
        val all = ArrayList<Pair>(); var i = 0; val at = HashMap<String, Int>()
        lines.forEachIndexed { n, l -> at[l.guid] = n }
        while (i < lines.size) {
            if (lines[i].mine) { i++; continue }
            var end = i; while (end + 1 < lines.size && !lines[end + 1].mine) end++
            val last = lines[end]
            // What nobody answered before the next was said, half an hour later or more, got no answer: that is learned too.
            val reply = lines.getOrNull(end + 1)?.quote.orEmpty(); var b = i
            for (n in i until end) if (lines[n + 1].at - lines[n].at >= RUN) {
                val l = lines.subList(maxOf(b, n - 2), n + 1); b = n + 1
                if (l.last().text.isEmpty() || reply.isNotEmpty() && l.any { it.guid == reply }) continue
                val a = asked(l.map { it.text }.filter { it.isNotEmpty() }); if (a.kind != Kind.PRIVATE) all += Pair(a, l.last().who, l.last().guid, l.last().at, emptyList(), Long.MAX_VALUE)
            }
            var from = end; while (from > i && end - from < 3 && lines[from - 1].who == last.who && lines[from].at - lines[from - 1].at < RUN) from--
            var to = end; while (to + 1 < lines.size && lines[to + 1].mine && lines[to + 1].at - lines[end + 1].at < ANSWER && to - end < 4) to++
            i = to + 1
            val mine = if (to > end) lines.subList(end + 1, to + 1) else emptyList()
            // An answer that quotes a message belongs to that one.
            val quoted = mine.firstOrNull()?.quote?.takeIf { it.isNotEmpty() }?.let { at[it] }?.let { lines[it] }?.takeIf { !it.mine }
            val heard = if (quoted != null) listOf(quoted) else lines.subList(from, end + 1)
            if (heard.last().text.isEmpty()) continue
            val gap = if (mine.isEmpty()) Long.MAX_VALUE else (mine.first().at - heard.last().at).coerceAtLeast(0)
            if (mine.isEmpty() && until - last.at < LATE) continue // it may still be answered
            if (mine.isNotEmpty() && mine.first().text.isEmpty()) continue // answered with a picture, or with something that is not learned from
            val a = asked(heard.map { it.text }.filter { it.isNotEmpty() })
            if (a.kind == Kind.PRIVATE) continue
            all += Pair(a, heard.last().who, heard.last().guid, heard.last().at, if (gap > LATE) emptyList() else mine.filter { it.text.isNotEmpty() }, gap)
        }
        return all
    }

    private fun like(a: Asked, b: Asked): Double {
        var both = 0f
        val (few, many) = if (a.marks.size < b.marks.size) a to b else b to a
        few.marks.forEach { (k, v) -> many.marks[k]?.let { both += min(v, it) } }
        val words = if (a.weight + b.weight == 0f) 0.0 else 2.0 * both / (a.weight + b.weight)
        val same = a.kind == b.kind
        val x = when {
            same && a.kind !in LOOSE -> 0.55 + 0.45 * words
            same -> words
            a.kind in LOOSE || b.kind in LOOSE -> words * 0.85
            else -> words * 0.6
        }
        return if (a.question == b.question) x else x * 0.8
    }

    private fun hour(at: Long) = Instant.ofEpochMilli(at).atZone(clock(at)).let { it.hour + it.minute / 60.0 }
    private fun rest(at: Long) = Instant.ofEpochMilli(at).atZone(clock(at)).dayOfWeek.value >= 6
    /** What an answer from [at] is worth now: lately more than long ago, and at this time of the day more than at another. */
    private fun timely(at: Long, now: Long, kind: Kind): Double {
        val apart = abs(hour(at) - hour(now)).let { min(it, 24 - it) }; val near = exp(-(apart / 2.5) * (apart / 2.5))
        return exp(-(now - at).coerceAtLeast(0) / 86_400_000.0 / 20).coerceAtLeast(0.1) * (if (kind in HOURLY) 0.2 + 0.8 * near else 0.7 + 0.3 * near) * (if (rest(at) == rest(now)) 1.0 else 0.8)
    }
    private fun prompt(gap: Long) = if (gap < 10 * 60_000L) 1.0 else if (gap < 3_600_000L) 0.9 else 0.7

    // ---- how one speaks here

    private fun tone(lines: List<Line>, labels: Set<String>): Tone {
        val all = lines.filter { it.text.isNotEmpty() }.takeLast(80)
        val mine = all.filter { it.mine }.map { said(it.text) }
        fun tongue(l: List<Said>): String? {
            val t = l.mapNotNull { it.tongue }; if (t.isEmpty()) return null
            val ta = t.count { it == "ta" }; val tl = t.count { it == "tl" }
            return if (ta > 0 && ta >= tl && (ta + tl) * 5 >= t.size) "ta" else if ((ta + tl) * 5 >= t.size) "tl" else "en"
        }
        val polite = mine.count { s -> s.words.any(Sayings::polite) }; val close = mine.count { s -> s.words.any(Sayings::close) }
        val own = mine.count { it.tongue != null }
        return Tone(if (own >= 3) tongue(mine) else tongue(all.map { said(it.text) }), if (polite > close) 1 else if (close > 0) -1 else 0, labels)
    }

    /** The short everyday phrases of [chats], which are open, of one other person each, and keep their messages. Only those three different people heard remain. */
    internal fun share(chats: Map<String, List<Line>>, labels: Map<String, Set<String>>, others: Set<String>, now: Long): Shared {
        val uses = HashMap<String, MutableList<Use>>(); val tones = HashMap<String, Tone>(); val tongues = ArrayList<String>()
        for ((chat, lines) in chats) {
            tones[chat] = tone(lines, labels[chat].orEmpty()).also { t -> t.tongue?.let { tongues += it } }
            for (p in pairs(lines, now)) p.said.take(3).forEach { l ->
                val s = said(l.text)
                if (s.spoken.size > 5 || s.text.length > 40 || !Sayings.everyday(s) || !safe(s, others)) return@forEach
                val b = tidy(bare(s) ?: return@forEach)
                uses.getOrPut(phrase(said(b))) { ArrayList() } += Use(chat, l.id, l.text, b, p.asked, l.at, prompt(p.gap))
            }
        }
        return Shared(uses.filterValues { l -> l.distinctBy { it.chat }.size >= PEOPLE }.toMutableMap(), tones, tongues.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key)
    }
    /** The same phrase in any spelling. */
    private fun phrase(s: Said) = s.spoken.joinToString(" ") { it.form?.id?.toString() ?: it.raw } + s.signs.sorted().joinToString("")

    // ---- the answer

    private class Choice(val meaning: Set<String>) {
        var worth = 0.0; var times = 0; var best = 0.0; var known = true
        val texts = HashMap<String, Double>()
        var uses: List<Use> = emptyList(); var key = ""
        var start = false
    }
    private fun alike(a: Set<String>, b: Set<String>) = a.containsAll(b) || b.containsAll(a)

    /** Up to three answers to what was just said, the likeliest first. Empty when nothing fits. */
    internal fun suggest(x: Scene, shared: Shared? = null, refused: Set<String> = emptySet()): List<Pick> {
        if (x.now.isEmpty() || x.now.all { it.isBlank() }) return emptyList()
        val now = asked(x.now.filter { it.isNotBlank() }.map { it.take(300) })
        if (now.kind == Kind.PRIVATE) return emptyList()
        val lines = x.lines.filter { it.guid != x.guid }
        val pairs = pairs(lines, x.at).takeLast(400)
        val tone = tone(lines, x.labels)
        val all = LinkedHashMap<Set<String>, Choice>()
        var total = 0.0; var silent = 0.0; var kindred = 0
        val vocabulary = HashMap<String, Int>()
        lines.forEach { l -> if (l.mine && l.text.isNotEmpty()) said(l.text).spoken.mapTo(HashSet()) { it.raw }.forEach { vocabulary.merge(it, 1, Int::plus) } }

        for (p in pairs) {
            val near = like(now, p.asked)
            if (near < (if (now.kind in LOOSE) 0.5 else 0.42)) continue
            if (now.kind in Sayings.HEAVY && p.asked.kind != now.kind) continue
            val w = near * near * timely(p.at, x.at, now.kind) * (if (!x.group || p.who == x.who) 1.0 else 0.6)
            if (p.said.isEmpty()) { silent += w; continue }
            total += w; if (now.kind !in LOOSE && p.asked.kind == now.kind) kindred++
            p.said.take(3).forEachIndexed { n, l ->
                var s = said(l.text)
                if (x.group && p.who != x.who && s.words.any { it.call || it.hung }) s = bare(s)?.let(::said) ?: return@forEachIndexed
                if (!fits(s, now, x)) return@forEachIndexed
                val c = all.getOrPut(s.meaning) { Choice(s.meaning) }
                c.worth += w * prompt(p.gap) * (if (n == 0) 1.0 else if (n == 1) 0.75 else 0.5); c.times++; c.best = maxOf(c.best, near)
                c.known = c.known && s.spoken.all { it.form != null || (vocabulary[it.raw] ?: 0) > 1 }
                c.texts.merge(tidy(s.text), w * exp(-(x.at - p.at).coerceAtLeast(0) / 86_400_000.0 / 7), Double::plus) // a new spelling wins over the old one
            }
        }
        // What is said once and has words of its own belonged to that day.
        all.values.removeAll { it.times < 2 && (!it.known || it.best < 0.6) }
        // Mostly this needs no answer: then none is offered.
        if (now.kind in IDLE && silent > 0.8 && silent > 2 * total) return emptyList()

        if (shared != null && total < ENOUGH) for ((key, uses) in shared.uses) {
            val elsewhere = uses.filter { it.chat != x.chat }
            val s = said(uses.groupingBy { it.shown }.eachCount().maxByOrNull { it.value }!!.key)
            if (!fits(s, now, x) || s.tongue != null && s.tongue != (tone.tongue ?: tongueOf(x) ?: shared.tongue)) continue
            var w = 0.0
            for (u in elsewhere) { val near = like(now, u.asked); if (near < 0.55 || now.kind in Sayings.HEAVY && u.asked.kind != now.kind) continue
                val t = shared.tones[u.chat]
                w += near * near * timely(u.at, x.at, now.kind) * u.worth * 0.25 * (0.4 + (if (t != null && t.polite == tone.polite) 0.35 else 0.0) + (if (t != null && t.labels.any { it in x.labels }) 0.25 else 0.0)) }
            if (w < 0.12) continue
            val c = all.getOrPut(s.meaning) { Choice(s.meaning) }
            c.worth += min(w, 1.2); total += min(w, 1.2)
            if (c.texts.isEmpty()) { c.texts[dress(s.text, lines, tone, x)] = w; c.uses = uses; c.key = key }
        }

        // Something was told, nothing asked: only what this person nearly always says to it. Now "nice" and now "aiyo" is no answer one could know.
        if (now.kind in LOOSE) {
            val most = all.values.maxOfOrNull { it.worth } ?: 0.0
            if (most < 0.35 * (total + silent)) all.clear() else all.values.removeAll { it.times < 2 && it.uses.isEmpty() || it.worth < 0.2 * (total + silent) }
        }

        // Our own start is a crutch for the first days: with each answer of this person's own to the like of it, it weighs less, and after six it is gone.
        if (start && kindred < 6 && (!x.group || x.meant || now.kind in FOR_ALL)) starts(now, tone.tongue ?: tongueOf(x) ?: shared?.tongue ?: "en", tone.polite).forEachIndexed { i, t ->
            val d = dress(t, lines, tone, x); val s = said(d); val prior = (START - i * 0.07) * (1 - kindred / 6.0)
            if (d.isEmpty()) return@forEachIndexed
            val c = all.values.firstOrNull { alike(it.meaning, s.meaning) } ?: Choice(s.meaning).also { all[s.meaning] = it; it.start = true }
            c.worth += prior; if (c.texts.isEmpty()) c.texts[d] = prior
        }

        if (refused.isNotEmpty()) all.values.removeAll { mark(x.chat, it.meaning) in refused }
        judge(x.chat, pairs).let { (passed, taken) -> all.values.forEach { c ->
            val no = passed[mark(x.chat, c.meaning)] ?: 0; val yes = taken[mark(x.chat, c.meaning)] ?: 0
            c.worth *= (1 + 0.3 * min(yes, 3)) * (if (yes == 0 && no > 1) Math.pow(0.55, no - 1.0) else 1.0)
        } }
        val sum = all.values.sumOf { it.worth }
        val picks = ArrayList<Pick>()
        for (c in all.values.sortedByDescending { it.worth }) {
            if (picks.size == 3) break
            if (c.worth < (if (c.start) 0.1 else 0.12) || c.worth < sum * 0.08 || picks.any { alike(it.meaning, c.meaning) }) continue
            picks += Pick(c.texts.maxByOrNull { it.value }!!.key, c.uses, c.key, c.meaning)
        }
        return picks
    }

    /** The language of what was just said. */
    private fun tongueOf(x: Scene) = x.now.asReversed().firstNotNullOfOrNull { said(it).tongue }

    private fun fits(s: Said, now: Asked, x: Scene) = safe(s, x.others) && s.meaning.isNotEmpty() && (now.kind != Kind.SAD && now.kind != Kind.GRAVE || Sayings.grave(s))

    /** Notes what was offered for a message, and gives the marks of it. */
    fun offered(guid: String, chat: String, picks: List<Pick>): Set<String> = picks.mapTo(LinkedHashSet()) { mark(chat, it.meaning) }.also { if (it.isNotEmpty()) shown[guid] = it }
    /** The same from what was kept. */
    fun remember(guid: String, marks: Set<String>) { shown.getOrPut(guid) { marks } }

    /** What was offered and what was then written: how often each meaning was passed over, and how often it was taken. */
    private fun judge(chat: String, pairs: List<Pair>): kotlin.Pair<Map<String, Int>, Map<String, Int>> {
        val passed = HashMap<String, Int>(); val taken = HashMap<String, Int>()
        for (p in pairs) { val offer = shown[p.guid] ?: continue; if (p.said.isEmpty()) continue
            val wrote = p.said.map { mark(chat, said(it.text).meaning) }
            offer.forEach { m -> (if (m in wrote) taken else passed).merge(m, 1, Int::plus) } }
        return passed to taken
    }

    // ---- the start, while little is known

    private fun starts(now: Asked, tongue: String, polite: Int): List<String> = BEGIN[now.kind]?.get(tongue).orEmpty().mapNotNull { t ->
        val way = t.split('|'); (if (way.size == 1) t else way[if (polite < 0) 0 else if (polite > 0) 1 else 2]).ifEmpty { null } }

    /** A start in the way of this chat: its spelling, its small letters, and the "da" at the end where that is how these two talk. */
    private fun dress(text: String, lines: List<Line>, tone: Tone, x: Scene): String {
        val mine = lines.filter { it.mine && it.text.isNotEmpty() }.takeLast(80).map { said(it.text) }
        val spelled = HashMap<Int, HashMap<String, Int>>()
        lines.takeLast(200).forEach { l -> if (l.text.isNotEmpty()) said(l.text).words.forEach { w -> val f = w.form
            if (f != null && !w.hung && ' ' !in w.raw && w.tongue == "tl" && w.raw.length > 1 && w.raw.zipWithNext().zipWithNext().none { (a, b) -> a.first == a.second && b.first == b.second }) spelled.getOrPut(f.id) { HashMap() }.merge(w.raw, if (l.mine) 3 else 1, Int::plus) } }
        val s = said(text); val b = StringBuilder(); var from = 0
        for (w in s.words) {
            val own = w.form?.takeIf { w.tongue == "tl" }?.let { f -> spelled[f.id]?.entries?.filter { e -> e.key.endsWith("nga") == w.raw.endsWith("nga") }?.maxByOrNull { it.value }?.key } ?: continue
            b.append(s.text, from, w.from); b.append(if (s.text[w.from].isUpperCase()) own.replaceFirstChar(Char::uppercaseChar) else own); from = w.to
        }
        var t = b.append(s.text, from, s.text.length).toString()
        if (mine.size >= 4) {
            val written = mine.filter { m -> m.text.firstOrNull()?.let { it.isLetter() && (it.isUpperCase() || it.isLowerCase()) } == true }
            if (written.isNotEmpty() && written.count { it.text[0].isLowerCase() } * 5 >= written.size * 3) t = t.replaceFirstChar(Char::lowercaseChar)
            val short = mine.filter { it.spoken.size in 1..4 }
            val end = short.mapNotNull { m -> m.words.lastOrNull()?.takeIf { it.call }?.raw }.groupingBy { it }.eachCount().maxByOrNull { it.value }
            if (!x.group && end != null && end.value >= 4 && end.value * 5 >= short.size * 2 && t.lastOrNull()?.isLetter() == true && ',' !in t && s.kind !in Sayings.HEAVY && (Sayings.read(end.key).tongue == "ta") == (tone.tongue == "ta")) t = "$t ${end.key}"
        }
        if (mine.size >= 10) {
            if (mine.none { it.signs.isNotEmpty() } && s.words.isNotEmpty()) s.signs.forEach { t = t.replace(it, "") }
            if (mine.none { '!' in it.text }) t = t.replace("!", "")
        }
        return tidy(t)
    }

    companion object {
        const val LONGEST = 48
        /** With so many people a phrase must have been used before another one may see it. */
        const val PEOPLE = 3
        /** So long after one message another still belongs to it, and so long after the first line of an answer its others. */
        private const val RUN = 30 * 60_000L; private const val ANSWER = 5 * 60_000L
        /** Later than this it was no answer any more. */
        private const val LATE = 6 * 3_600_000L
        /** From here on this chat knows enough by itself. */
        private const val ENOUGH = 3.0
        private const val START = 0.5
        private val LOOSE = setOf(Kind.NONE, Kind.OPEN)
        private val HOURLY = setOf(Kind.WHERE, Kind.DOING, Kind.EATEN)
        private val IDLE = setOf(Kind.OK, Kind.NONE, Kind.LAUGH, Kind.COMING, Kind.BYE, Kind.THANKS, Kind.NIGHT)
        /** What is said to everybody in a group. */
        private val FOR_ALL = setOf(Kind.FESTIVAL, Kind.MORNING, Kind.NIGHT, Kind.EVENING, Kind.LAUGH, Kind.SAD, Kind.GRAVE)

        private fun set(en: List<String>, tl: List<String>, ta: List<String>) = mapOf("en" to en, "tl" to tl, "ta" to ta)
        /** Among friends | with respect | while neither is known. One text: always the same. */
        private val BEGIN: Map<Kind, Map<String, List<String>>> = mapOf(
            Kind.GREET to set(listOf("Hi!", "How are you?"), listOf("Hi", "Epdi iruka?|Epdi irukinga?|", "Sollu|Sollunga|"), listOf("வணக்கம்", "எப்படி இருக்க?|எப்படி இருக்கீங்க?|", "சொல்லு|சொல்லுங்க|")),
            Kind.MORNING to set(listOf("Good morning!", "Morning! How are you?"), listOf("Good morning", "Epdi iruka?|Epdi irukinga?|"), listOf("காலை வணக்கம்", "எப்படி இருக்க?|எப்படி இருக்கீங்க?|")),
            Kind.EVENING to set(listOf("Good evening!"), listOf("Good evening"), listOf("மாலை வணக்கம்")),
            Kind.NIGHT to set(listOf("Good night!", "Sleep well"), listOf("Good night", "Nalla thoongu|Nalla thoongunga|"), listOf("இனிய இரவு", "நல்லா தூங்கு|நல்லா தூங்குங்க|")),
            Kind.WHERE to set(listOf("At home", "On my way", "I'm out"), listOf("Veetla iruken", "Vandhutu iruken", "Veliya iruken"), listOf("வீட்ல இருக்கேன்", "வந்துட்டு இருக்கேன்", "வெளிய இருக்கேன்")),
            Kind.EATEN to set(listOf("Yes, and you?", "Not yet"), listOf("Sapten, nee?|Sapten, neenga?|Sapten", "Innum illa"), listOf("சாப்பிட்டேன், நீ?|சாப்பிட்டேன், நீங்க?|சாப்பிட்டேன்", "இன்னும் இல்ல")),
            Kind.DOING to set(listOf("Nothing much, you?", "Working"), listOf("Summa dhaan iruken", "Velai la iruken"), listOf("சும்மா தான் இருக்கேன்", "வேலைல இருக்கேன்")),
            Kind.HOW to set(listOf("I'm good, and you?"), listOf("Nalla iruken, nee?|Nalla iruken, neenga?|Nalla iruken"), listOf("நல்லா இருக்கேன், நீ?|நல்லா இருக்கேன், நீங்க?|நல்லா இருக்கேன்")),
            Kind.WHEN to set(listOf("In a while", "I'll tell you"), listOf("Konja nerathula", "Apram solren"), listOf("கொஞ்ச நேரத்துல", "அப்புறம் சொல்றேன்")),
            Kind.THANKS to set(listOf("You're welcome"), listOf("Paravala"), listOf("பரவாயில்ல")),
            Kind.SORRY to set(listOf("No problem"), listOf("Paravala", "Vidu|Vidunga|"), listOf("பரவாயில்ல", "விடு|விடுங்க|")),
            Kind.PLAN to set(listOf("Sounds good", "I can't, sorry", "Let me check"), listOf("Polam", "Innaiku mudiyadhu", "Paathu solren"), listOf("போலாம்", "இன்னைக்கு முடியாது", "பாத்து சொல்றேன்")),
            Kind.WILL to set(listOf("Okay", "I can't, sorry", "Let me check"), listOf("Seri", "Mudiyadhu, sorry", "Paathu solren"), listOf("சரி", "முடியாது, மன்னிக்கவும்", "பாத்து சொல்றேன்")),
            Kind.ASKED to set(listOf("Yes", "No", "Let me check"), listOf("Aama|Aamanga|Aama", "Illa|Illanga|Illa", "Paathu solren"), listOf("ஆமா|ஆமாங்க|ஆமா", "இல்ல|இல்லங்க|இல்ல", "பாத்து சொல்றேன்")),
            Kind.COMING to set(listOf("Okay, see you soon"), listOf("Seri", "Paathu vaa|Paathu vaanga|"), listOf("சரி", "பாத்து வா|பாத்து வாங்க|")),
            Kind.FESTIVAL to set(listOf("Thank you, same to you!"), listOf("Nandri, unakum vaazhthukkal|Nandri, ungalukum vaazhthukkal|Nandri, vaazhthukkal"), listOf("நன்றி, உனக்கும் வாழ்த்துகள்|நன்றி, உங்களுக்கும் வாழ்த்துகள்|நன்றி, வாழ்த்துகள்")),
            Kind.BIRTHDAY to set(listOf("Thank you so much!"), listOf("Romba thanks"), listOf("ரொம்ப நன்றி")),
            Kind.CONGRATS to set(listOf("Thank you so much!"), listOf("Romba thanks"), listOf("ரொம்ப நன்றி")),
            Kind.LAUGH to set(listOf("😂"), listOf("😂"), listOf("😂")),
            Kind.BYE to set(listOf("Bye!", "Take care"), listOf("Bye", "Paathu po|Paathu ponga|"), listOf("பை", "பாத்து போ|பாத்து போங்க|")),
            Kind.SAD to set(listOf("I'm so sorry", "I'm here for you"), listOf("Romba varuthama iruku", "Thairiyama iru|Thairiyama irunga|"), listOf("ரொம்ப வருத்தமா இருக்கு", "தைரியமா இரு|தைரியமா இருங்க|")),
            Kind.GRAVE to set(listOf("What happened?", "Take care"), listOf("Enna aachu?", "Udambu paathuko|Udambu paathukonga|"), listOf("என்ன ஆச்சு?", "உடம்பு பாத்துக்கோ|உடம்பு பாத்துக்கோங்க|")),
        )
    }
}
