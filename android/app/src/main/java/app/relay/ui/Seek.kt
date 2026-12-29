package app.relay.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.core.Contact
import app.relay.core.Hit
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale
import kotlinx.coroutines.delay

/** What is looked for in the open chat: every message marks these [words] in its text; [at] is the message the search stands on. */
class Sought(val words: String, val at: String?)

/** Given by a chat while something is looked for in it. */
val LocalSought = compositionLocalOf<Sought?> { null }

/** The ground of a found word, of the one the search stands on, and the letters on both: the same on light and dark bubbles. */
internal val MARK = Color(0xFFFFE394)
internal val MARK_HERE = Color(0xFFFFB02E)
internal val MARK_INK = Color(0xFF1B1710)

/** Whether [ch] belongs to a word: a letter, a digit, or a sign that hangs on a letter (Tamil vowels). */
private fun joins(ch: Char) = ch.isLetterOrDigit() || Character.getType(ch).let { it == Character.NON_SPACING_MARK.toInt() || it == Character.COMBINING_SPACING_MARK.toInt() }

/** [text] as the search compares it, small and without accents, and where each of its letters stands in [text]. */
private fun plain(text: String): Pair<String, IntArray> {
    val flat = StringBuilder(text.length); val place = IntArray(text.length); var n = 0
    for (i in text.indices) {
        val ch = text[i]
        if (ch in '\u0300'..'\u036F') continue
        val base = if (ch < '\u00C0') ch else java.text.Normalizer.normalize(ch.toString(), java.text.Normalizer.Form.NFD).let { if (it.length > 1 && it[1] in '\u0300'..'\u036F') it[0] else ch }
        flat.append(base.lowercaseChar()); place[n++] = i
    }
    return flat.toString() to place.copyOf(n)
}

/** Where [words] stand in [text], by the rule of the search: each at the beginning of a word, whatever its accents and capitals. */
internal fun found(text: String, words: String): List<IntRange> {
    val want = words.split(Regex("[\\s\"*]+")).map { w -> plain(w).first.trim { !joins(it) } }.filter { it.isNotEmpty() }.distinct()
    if (want.isEmpty() || text.isEmpty()) return emptyList()
    val (flat, place) = plain(text)
    val all = ArrayList<IntRange>()
    for (w in want) {
        var i = flat.indexOf(w)
        while (i >= 0) {
            val end = i + w.length
            if (i == 0 || !joins(flat[i - 1])) all += place[i] until (if (end < place.size) place[end] else text.length)
            i = flat.indexOf(w, i + 1)
        }
    }
    all.sortBy { it.first }
    return all.fold(ArrayList()) { l, r -> if (l.isNotEmpty() && r.first <= l.last().last) l[l.size - 1] = l.last().first..maxOf(l.last().last, r.last) else l += r; l }
}

private const val MOST = 500

/**
 * Finds words in this chat and walks from one place to the next. The newest match is shown at once while the words are typed; the
 * keyboard's search key and the two arrows put the keyboard away, so that the message has the screen. [at]: where the search stands.
 */
@Composable
internal fun SeekBar(chat: String, people: List<Contact>, text: String, onText: (String) -> Unit, at: String?, onClose: () -> Unit, onDate: () -> Unit, onAsking: (Boolean) -> Unit, onJump: (String?) -> Unit) {
    val a = LocalActs.current
    val c = Ui.c
    var who by remember { mutableStateOf<Contact?>(null) } // only what this person wrote
    var choose by remember { mutableStateOf(false) }
    if (choose) ChooseMember("By person", people, setOfNotNull(who?.id), { choose = false }, "Anybody") { who = it; choose = false }
    var i by remember { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    val keys = LocalSoftwareKeyboardController.current
    // Each answer knows what it was looked for with: "Nothing found" is said only of the words that stand there.
    val looked by produceState<Triple<String, Contact?, List<Hit>>?>(null, text, who) {
        if (text.isBlank() && who == null) value = null
        else { delay(150); value = Triple(text, who, answers { a.chats.search(text, chat, who?.id, MOST + 1) }) }
    }
    val hits = looked?.third.orEmpty()
    val done = looked?.let { it.first == text && it.second == who } == true
    LaunchedEffect(Unit) { if (text.isEmpty()) focus.requestFocus() }
    LaunchedEffect(looked) {
        val l = looked ?: return@LaunchedEffect if (text.isBlank()) onJump(null) else Unit
        val there = l.third.indexOfFirst { it.message.guid == at } // the page was turned, or the message was opened from the common search
        i = there.coerceAtLeast(0)
        if (there < 0) onJump(l.third.firstOrNull()?.message?.guid)
    }
    fun step(d: Int) { keys?.hide(); if (hits.isNotEmpty()) { i = (i + d).mod(hits.size); onJump(hits[i].message.guid) } }
    val field = @Composable { m: Modifier ->
        Field(text, onText, "", m.focusRequester(focus).onFocusChanged { onAsking(it.hasFocus) }, hint = "Search in this chat", keyboard = KeyboardOptions(imeAction = ImeAction.Search), actions = KeyboardActions { keys?.hide() },
            end = if (text.isEmpty()) null else { { IconBtn(R.drawable.ic_close, "Clear", Modifier.size(32.dp), size = 20.dp) { onText(""); focus.requestFocus() } } })
    }
    val tools = @Composable {
        IconBtn(R.drawable.ic_event, "Go to a date", onClick = onDate)
        if (people.size > FOLD) IconBtn(R.drawable.ic_person, if (who == null) "By person" else "By ${who!!.shown}", tint = if (who == null) c.text else c.ink) { choose = true }
        else if (people.size > 1) Menu(listOf(MenuItem("Anybody", R.drawable.ic_person) { who = null }) + people.map { p -> MenuItem(p.shown, R.drawable.ic_person) { who = p } }, if (who == null) "By person" else "By ${who!!.shown}", R.drawable.ic_person, if (who == null) c.text else c.ink)
        IconBtn(R.drawable.ic_keyboard_arrow_down, "Older", Modifier.graphicsLayer { rotationZ = 180f }, enabled = hits.size > 1) { step(1) } // the same arrow, turned: a pair
        IconBtn(R.drawable.ic_keyboard_arrow_down, "Newer", enabled = hits.size > 1) { step(-1) }
    }
    val count = when {
        text.isBlank() && who == null -> "Marks every place and goes to the newest."
        !done -> ""
        hits.isEmpty() -> "Nothing found"
        else -> "${i + 1} of ${if (hits.size > MOST) "more than $MOST" else "${hits.size}"}"
    }
    // Where in the life of this chat they lie, the newest on the right.
    val begun by produceState<Long?>(null, chat) { value = runCatching { a.chats.days(chat).minOrNull() }.getOrNull()?.let { LocalDate.ofEpochDay(it).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() } }
    val places = remember(hits, begun) {
        val to = maxOf(System.currentTimeMillis(), hits.maxOfOrNull { it.message.at } ?: 0L); val from = minOf(begun ?: Long.MAX_VALUE, hits.minOfOrNull { it.message.at } ?: to)
        hits.map { ((it.message.at - from).toFloat() / (to - from).coerceAtLeast(1)).coerceIn(0f, 1f) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = maxWidth >= 600.dp
        Column {
            TopBar("", onClose, line = false, actions = {
                field(Modifier.weight(1000f).padding(end = if (wide) 0.dp else 12.dp))
                if (wide) { Say(count, Type.bodySmall, Modifier.padding(horizontal = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, c.text2, 1); tools() }
            })
            if (!wide) {
                Row(Modifier.fillMaxWidth().background(c.bg).padding(start = 20.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Whole(count, Type.bodySmall, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, c.text2, 0.7f, 2)
                    tools()
                }
            }
            TimeThread(places, i, Modifier.background(c.bg))
            Line()
        }
    }
}

/**
 * The time of a chat from its first day to now, as a thread with a knot wherever something was found ([at], 0 to 1, the newest first); the one the
 * search stands on, [here], is tied and larger. It only shows. Found nothing: no thread, but its room stays, so that nothing jumps.
 */
@Composable
private fun TimeThread(at: List<Float>, here: Int, modifier: Modifier = Modifier) {
    val dye = Ui.dye.solid; val ground = Ui.c.bg
    val now by animateFloatAsState(at.getOrElse(here) { 1f }, if (Ui.still) snap() else tween(240, easing = Film.glide), label = "here")
    Canvas(modifier.fillMaxWidth().height(16.dp).testTag("seek-thread").clearAndSetSemantics { }) {
        if (at.isEmpty()) return@Canvas
        val y = size.height / 2 - 1.dp.toPx(); val x0 = 20.dp.toPx(); val long = size.width - 2 * x0; val near = 6.dp.toPx()
        thread(Offset(x0 - 6.dp.toPx(), y), Offset(size.width - x0 + 6.dp.toPx(), y), dye.copy(alpha = 0.75f), 2.dp.toPx())
        var last = Float.MAX_VALUE // so close that they could not be told apart, they are one
        for (k in at) { val x = x0 + long * k; if (last - x < near) continue; last = x; knot(Offset(x, y), dye, ground, 3.4.dp.toPx(), open = true, ring = 1.6.dp.toPx()) }
        knot(Offset(x0 + long * now, y), dye, ground, 5.8.dp.toPx(), ring = 1.5.dp.toPx())
    }
}

/**
 * Goes to a day, a month or a year of a chat. [days] (since 1970) are those with messages: only they can be touched, so nobody ends where
 * nothing was written; the arrows skip months and years without any. [onGo] gets the first day of what was chosen. Null: still looking.
 */
@Composable
internal fun DaySheet(days: Set<Long>?, onClose: () -> Unit, title: String = "Go to a date", /** A day is looked for: a year or a month only leads to its days. */ exact: Boolean = false, onGo: (LocalDate) -> Unit) = Sheet(onClose) {
    val c = Ui.c
    Say(title, Type.title, Modifier.padding(horizontal = 20.dp).padding(bottom = 10.dp).semantics { heading() })
    if (days == null) return@Sheet Skeleton(3)
    if (days.isEmpty()) return@Sheet Say("Nothing was written here yet.", Type.body, Modifier.padding(horizontal = 20.dp, vertical = 16.dp), c.text2)
    val all = remember(days) { days.map(LocalDate::ofEpochDay).sorted() }
    val months = remember(all) { all.map(YearMonth::from).distinct() }
    val years = remember(months) { months.map { it.year }.distinct() }
    var by by rememberSaveable { mutableIntStateOf(0) }
    var at by rememberSaveable { mutableStateOf(months.last().toString()) } // the month that is looked at
    val month = remember(at) { YearMonth.parse(at) }
    val locale = LocalConfiguration.current.locales[0] // follows the phone's language while the sheet is open
    Segment(listOf("Day", "Month", "Year"), by, Modifier.padding(horizontal = 20.dp)) { by = it }
    when (by) {
        0 -> {
            Turn(remember(month) { named("LLLLyyyy", month.atDay(1)) }, months.lastOrNull { it < month }, months.firstOrNull { it > month }, "month") { at = it.toString() }
            val first = remember(locale) { WeekFields.of(locale).firstDayOfWeek }
            WeekNames(remember(first, locale) { List(7) { first.plus(it.toLong()).getDisplayName(TextStyle.SHORT_STANDALONE, locale) } })
            val lead = (month.atDay(1).dayOfWeek.value - first.value + DayOfWeek.entries.size) % 7
            val today = remember { LocalDate.now() }
            // Always six rows: the sheet never changes its height while months pass.
            repeat(6) { row -> Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { repeat(7) { k ->
                val n = row * 7 + k - lead + 1
                val d = if (n in 1..month.lengthOfMonth()) month.atDay(n) else null
                Tile(d?.dayOfMonth?.toString().orEmpty(), d?.let { named("EEEEdMMMMyyyy", it) }.orEmpty(), d != null && d.toEpochDay() in days, Modifier.weight(1f), d == today) { onGo(d!!) }
            } } }
        }
        1 -> {
            val year = month.year
            Turn("$year", years.lastOrNull { it < year }, years.firstOrNull { it > year }, "year") { y -> at = months.first { it.year == y }.toString() }
            repeat(4) { row -> Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { repeat(3) { k ->
                val m = YearMonth.of(year, row * 3 + k + 1)
                Tile(m.month.getDisplayName(TextStyle.SHORT_STANDALONE, locale), named("LLLLyyyy", m.atDay(1)), m in months, Modifier.weight(1f)) { if (exact) { at = m.toString(); by = 0 } else onGo(m.atDay(1)) }
            } } }
        }
        else -> Column(Modifier.padding(top = 12.dp)) {
            years.reversed().chunked(3).forEach { some -> Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { repeat(3) { k -> some.getOrNull(k)?.let { y -> Tile("$y", "$y", true, Modifier.weight(1f)) { if (exact) { at = months.first { it.year == y }.toString(); by = 1 } else onGo(LocalDate.of(y, 1, 1)) } } ?: Spacer(Modifier.weight(1f)) } } }
        }
    }
    if (!exact) Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp), Arrangement.Center) { Button("The very first message", kind = Btn.TEXT) { onGo(all.first()) } }
}

internal fun named(p: String, d: LocalDate) = Locale.getDefault().let { d.format(DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(it, p), it)) }

/** The names of the seven days, all in one size: the longest of them decides how large they can be. The days themselves say their names to a screen reader. */
@Composable
private fun WeekNames(names: List<String>) = BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
    val here = LocalDensity.current; val measure = rememberTextMeasurer(); val room = maxWidth / 7 - 4.dp
    val plain = Type.caption.copy(textAlign = TextAlign.Center)
    val size = remember(names, here, room, plain) {
        with(here) { val px = plain.fontSize.toPx(); (px * minOf(1f, room.toPx() / names.maxOf { measure.measure(it, plain, maxLines = 1, softWrap = false).size.width })).toSp() }
    }
    Row { names.forEach { Say(it, plain.copy(fontSize = size), Modifier.weight(1f).semantics { hideFromAccessibility() }, Ui.c.text3, 1) } }
}

/** What is looked at, between the ways to the one before and the one after it; [what] says of which kind they are. */
@Composable
private fun <T : Any> Turn(title: String, before: T?, after: T?, what: String, onTurn: (T) -> Unit) = Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    IconBtn(R.drawable.ic_chevron_right, "Earlier $what", Modifier.graphicsLayer { rotationZ = 180f }, enabled = before != null) { before?.let(onTurn) }
    Whole(title, Type.titleSmall.copy(textAlign = TextAlign.Center), Modifier.weight(1f).semantics { heading(); liveRegion = LiveRegionMode.Polite }, Ui.c.text)
    IconBtn(R.drawable.ic_chevron_right, "Later $what", enabled = after != null) { after?.let(onTurn) }
}

/** A day, a month or a year: with a knot under it where something was written, pale where nothing was. */
@Composable
private fun Tile(text: String, said: String, has: Boolean, modifier: Modifier, today: Boolean = false, onClick: () -> Unit) {
    val c = Ui.c
    val dye = Ui.dye.solid
    Column(
        modifier.padding(2.dp).heightIn(min = 44.dp).clip(Shape.s).then(if (has) Modifier.background(c.surface2) else Modifier).then(if (today) Modifier.border(1.5.dp, c.lineStrong, Shape.s) else Modifier)
            .then(if (has) Modifier.clickable(onClickLabel = "Go there", role = Role.Button, onClick = onClick).semantics { contentDescription = said } else Modifier.clearAndSetSemantics { }),
        Arrangement.Center, Alignment.CenterHorizontally,
    ) {
        Whole(text, Type.label.copy(textAlign = TextAlign.Center, fontWeight = if (has) FontWeight.Bold else FontWeight.Normal), Modifier.padding(horizontal = 2.dp).clearAndSetSemantics { }, if (has) c.text else c.text3.copy(alpha = 0.7f))
        Box(Modifier.padding(top = 2.dp).size(5.dp).clip(Shape.full).background(if (has) dye else Color.Transparent))
    }
}
