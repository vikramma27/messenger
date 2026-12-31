package app.relay.worlds

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.core.Garden
import app.relay.core.GardenGift
import app.relay.core.GardenKin
import app.relay.core.GardenNote
import app.relay.core.GardenShelf
import app.relay.core.GardenTask
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Field
import app.relay.ui.Glyph
import app.relay.ui.Item
import app.relay.ui.Line
import app.relay.ui.Say
import app.relay.ui.Section
import app.relay.ui.Segment
import app.relay.ui.Shape
import app.relay.ui.Sheet
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.knot
import kotlin.math.roundToInt

// What can be read about a garden: a life and its family, everybody who is there, the woven bands, the diary, the things to try. The time stands meanwhile.

/** Opens what [part] says. [onKeep]: something was changed that should not be lost. */
@Composable
internal fun GardenParts(l: GardenLive, part: GardenPart, away: GardenAway?, onPart: (GardenPart) -> Unit, onChoose: (Int) -> Unit, onKeep: () -> Unit) {
    val close = { onPart(GardenPart.NONE) }
    when (part) {
        GardenPart.LIFE -> Life(l, l.view.chosen, close, onKeep)
        GardenPart.WHO -> Who(l, close) { onChoose(it); onPart(GardenPart.LIFE) }
        GardenPart.BANDS -> Bands(l, close)
        GardenPart.DIARY -> Diary(l.g, close)
        GardenPart.TASKS -> Tasks(l.g, close)
        GardenPart.NAME -> Naming(l, close, onKeep)
        GardenPart.AWAY -> Away(l.g, away, close) { onPart(GardenPart.DIARY) }
        GardenPart.NONE, GardenPart.SEND, GardenPart.DROP -> Unit
    }
}

@Composable private fun Head(text: String) = Say(text, Type.title, Modifier.padding(horizontal = 20.dp, vertical = 4.dp).semantics { heading() })

// ---- one life

@Composable
private fun Life(l: GardenLive, first: Int, onClose: () -> Unit, onKeep: () -> Unit) = Sheet(onClose) {
    val g = l.g; var who by rememberSaveable { mutableIntStateOf(first) }; var tick by remember { mutableIntStateOf(0) }; tick
    val k = g.kin[who]; if (k == null) { Head("Nobody remembers it"); Say("Whoever lived long ago and has no family left is forgotten one day.", Type.body, Modifier.padding(20.dp), Ui.c.text2); return@Sheet }
    val i = g.find(who); var name by rememberSaveable(who) { mutableStateOf(g.names[who].orEmpty()) }
    Canvas(Modifier.fillMaxWidth().height(120.dp).semantics { contentDescription = "${called(g, who)}, a ${kindName(k)}" }) { drawIntoCanvas { l.art.portrait(it.nativeCanvas, size.width, size.height, k.kind, k.hue, k.size) } }
    Head(called(g, who))
    Say(if (i >= 0) doingWords(g, i) + "." else ended(k), Type.body, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
    if (i >= 0) { Section("Fed"); Gauge(g.fed(i), if (g.fed(i) < .3f) Ui.c.danger else Ui.dye.solid, "${(g.fed(i) * 100).roundToInt()} percent") }
    Section("What it was born with")
    Trait("Size", k.size, g.mean(k.kind, g.size)); Trait("Speed", k.speed, g.mean(k.kind, g.speed)); Trait("Sight", k.sight, g.mean(k.kind, g.sight))
    Say("The knot shows the mean of all ${kindName(k)}s that live now.", Type.caption, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
    if (i >= 0 || who in g.names) {
        Section("Name")
        Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(8.dp)) { Field(name, { name = it.take(GardenNote.NAME) }, "", hint = "Give it a name"); Button("Keep the name", kind = Btn.TONAL, enabled = GardenNote.clean(name) != g.names[who].orEmpty()) { g.name(who, name); name = g.names[who].orEmpty(); l.told(); onKeep(); tick++ } }
    }
    Section("Parents")
    if (k.mum == 0) Item("It came from outside", "Nobody here knows its parents") else { Relative(g, k.mum, "Mother") { who = it }; if (k.dad != 0) Relative(g, k.dad, "Father") { who = it } }
    val children = g.children(who); Section(if (k.kids == 0) "No children" else if (k.kids == 1) "1 child" else "${k.kids} children")
    children.takeLast(12).forEach { c -> Relative(g, c.id, null) { who = it } }
    if (k.kids > minOf(12, children.size)) Say("The others are not shown.", Type.caption, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
    Mothers(g, who) { who = it }
}

private fun kindName(k: GardenKin) = if (k.kind == Garden.GRAZER) "grazer" else "hunter"
private fun days(steps: Int) = (steps / Garden.DAY).let { if (it == 1) "1 day" else "$it days" }
private fun ended(k: GardenKin) = "Lived ${days(k.died - k.born)}, until day ${k.died / Garden.DAY}, and " + when (k.why) { Garden.EATEN -> "was caught by a hunter."; Garden.HUNGER -> "died of hunger."; else -> "died of old age." }
private fun shortly(g: Garden, k: GardenKin) = if (k.died < 0) "Lives, ${days(g.time - k.born)} old" else "Lived ${days(k.died - k.born)}"

@Composable
private fun Relative(g: Garden, id: Int, what: String?, onGo: (Int) -> Unit) { val k = g.kin[id]; Item(called(g, id), listOfNotNull(what, k?.let { shortly(g, it) }).joinToString(". "), onClick = if (k == null) null else ({ onGo(id) })) }

/** From mother to mother, as one thread with a knot for each. */
@Composable
private fun Mothers(g: Garden, who: Int, onGo: (Int) -> Unit) {
    val line = g.line(who); if (line.size < 2) return
    Section("The thread of its mothers"); val ground = Ui.c.surface; val yarn = Ui.c.lineStrong; val shown = line.take(14)
    shown.forEachIndexed { n, k ->
        val coat = Color(GardenInk.coat(k.hue)); val last = n == shown.lastIndex
        Row(Modifier.fillMaxWidth().then(if (n == 0) Modifier else Modifier.clickable(role = Role.Button) { onGo(k.id) }).drawBehind { val x = 32.dp.toPx(); if (n > 0) drawLine(yarn, Offset(x, 0f), Offset(x, size.height / 2), 2.dp.toPx()); if (!last || line.size > shown.size) drawLine(yarn, Offset(x, size.height / 2), Offset(x, size.height), 2.dp.toPx()); knot(Offset(x, size.height / 2), coat, ground, (4 + 3 * k.size).dp.toPx()) }.padding(start = 56.dp, end = 20.dp).heightIn(min = 48.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 6.dp)) { Say(called(g, k.id), Type.label); Say("Generation ${k.gen}. ${shortly(g, k)}", Type.caption, color = Ui.c.text2) }
        }
    }
    if (line.size > shown.size) Say("${line.size - shown.size} mothers before them are remembered as well.", Type.caption, Modifier.padding(start = 56.dp, end = 20.dp), Ui.c.text2)
}

@Composable
private fun Gauge(share: Float, color: Color, words: String, mark: Float = -1f) {
    val track = Ui.c.surface3; val knot = Ui.c.text; val ground = Ui.c.surface
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 24.dp).height(18.dp).semantics { contentDescription = words }) {
        val y = size.height / 2; val t = 7.dp.toPx(); drawLine(track, Offset(0f, y), Offset(size.width, y), t, StrokeCap.Round); if (share > .01f) drawLine(color, Offset(0f, y), Offset(size.width * share.coerceIn(0f, 1f), y), t, StrokeCap.Round)
        if (mark >= 0) knot(Offset(size.width * mark.coerceIn(0f, 1f), y), knot, ground, 4.dp.toPx(), ring = 1.5.dp.toPx())
    }
}

@Composable
private fun Trait(name: String, v: Float, mean: Float) {
    fun share(x: Float) = (x - Garden.LEAST) / (Garden.LARGEST - Garden.LEAST)
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp)) { Say(name, Type.label, Modifier.weight(1f)); Say(times(v), Type.label, color = Ui.c.text2) }
    Gauge(share(v), Ui.dye.solid, "$name ${times(v)}, the mean is ${times(mean)}", if (mean > 0) share(mean) else -1f)
}
internal fun times(v: Float) = (v * 100).roundToInt().let { "${it / 100}.${(it % 100).toString().padStart(2, '0')}" }

// ---- everybody

@Composable
private fun Who(l: GardenLive, onClose: () -> Unit, onPick: (Int) -> Unit) = Sheet(onClose, own = true) {
    val g = l.g; var kind by rememberSaveable { mutableIntStateOf(0) }
    val all = remember(kind) { (0 until Garden.BEINGS).filter { g.kind[it] == kind + 1 }.sortedWith(compareBy<Int>({ g.id[it] !in g.names }, { -g.age(it) })) }
    Head("Who lives here"); Segment(listOf("Grazers", "Hunters"), kind, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { kind = it }
    if (all.isEmpty()) Say(if (kind == 0) "No grazers live here. You can let two in: choose “Grazers” below the glass." else "No hunters live here. You can let two in: choose “Hunters” below the glass.", Type.body, Modifier.padding(20.dp), Ui.c.text2)
    LazyColumn(Modifier.weight(1f, false)) { items(all, { it }) { i -> Item(called(g, g.id[i]), doingWords(g, i), front = { Canvas(Modifier.size(52.dp, 38.dp)) { drawIntoCanvas { l.art.portrait(it.nativeCanvas, size.width, size.height, g.kind[i], g.hue[i], g.size[i]) } } }) { onPick(g.id[i]) } } }
}

// ---- the bands

@Composable
private fun Bands(l: GardenLive, onClose: () -> Unit) = Sheet(onClose) {
    val g = l.g; val gift = l.jar.gift; var kind by rememberSaveable { mutableIntStateOf(0) }; val d = Ui.c.dyes
    Head("Bands of the past"); Say("Each band is woven from the first day to today. The thicker it is, the more there were.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
    Band(g, "Green", 0, d[2].solid, Garden.PLANTS, gift); Band(g, "Grazers", 1, d[1].solid, Garden.MOST_GRAZERS, gift); Band(g, "Hunters", 2, d[5].solid, Garden.MOST_HUNTERS, gift)
    if (gift != null) { Say("The stitches are the garden that was sent to you.", Type.bodySmall, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), Ui.c.text2); GardenShelf.compared(g, gift).takeIf { it.isNotEmpty() }?.let { Say(it, Type.titleSmall, Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) } }
    Section("How they changed"); Segment(listOf("Grazers", "Hunters"), kind, Modifier.padding(horizontal = 16.dp)) { kind = it }
    Changes(g, kind)
}

@Composable
private fun Band(g: Garden, name: String, col: Int, color: Color, most: Int, gift: GardenGift?) {
    val rows = g.rows; val top = (0 until rows).maxOf { g.was(it, col) }; val now = g.was(rows - 1, col); val first = g.was(0, col); val other = Ui.c.text; val winter = Ui.c.surface3
    val words = "$first → $now, most $top"
    if (LocalDensity.current.fontScale > 1.4f) Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp)) { Say(name, Type.label); Say(words, Type.label, color = Ui.c.text2) }
    else Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp)) { Say(name, Type.label, Modifier.weight(1f)); Say(words, Type.label, color = Ui.c.text2) }
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp).height(64.dp).clip(Shape.xs).semantics { contentDescription = "$name: $first at the beginning, $now now, at most $top" }) {
        val days = ((rows - 1) * g.stride).coerceAtLeast(1); val high = maxOf(top, 1).toFloat().coerceAtMost(most.toFloat()); winters(days, winter); weave(rows, color) { g.was(it, col) / high }
        if (gift != null && gift.past.size >= 6) { val n = gift.past.size / 3
            fun at(i: Int) = Offset(size.width * (gift.day * i / (n - 1f)) / days, size.height / 2 * (1 - ((gift.past[i * 3 + col].toInt() and 255) / high).coerceAtMost(1f)))
            for (i in 0 until n - 1) { val a = at(i); val b = at(i + 1); if (a.x < size.width) drawLine(other, a, a + (b - a) * .6f, 1.8.dp.toPx(), StrokeCap.Round) } }
    }
}

private fun DrawScope.winters(days: Int, color: Color) { var d = 30; while (d < days) { drawRect(color, Offset(size.width * d / days, 0f), Size(size.width * minOf(Garden.SEASON, days - d) / days, size.height)); d += Garden.YEAR } }

/** Threads of the weft, one beside the other, each as long as the number of its day. */
private fun DrawScope.weave(rows: Int, color: Color, share: (Int) -> Float) {
    val step = 3.dp.toPx(); val n = (size.width / step).toInt(); val dark = androidx.compose.ui.graphics.lerp(color, Color.Black, .22f); val mid = size.height / 2
    for (i in 0 until n) { val at = i / (n - 1f).coerceAtLeast(1f) * (rows - 1); val r = at.toInt().coerceAtMost(rows - 1); val v = share(r) + (share((r + 1).coerceAtMost(rows - 1)) - share(r)) * (at - r); val h = v * (mid - step / 2); val x = (i + .5f) * step; if (v > 0) drawLine(if (i % 2 == 0) color else dark, Offset(x, mid - h), Offset(x, mid + h), step * .86f, StrokeCap.Round) }
}

/** The mean of what they are born with, day after day, and their colour. */
@Composable
private fun Changes(g: Garden, kind: Int) {
    val from = 3 + kind * 4; val rows = (0 until g.rows).filter { g.was(it, 1 + kind) > 0 }; val c = Ui.c; val inks = listOf(c.dyes[3].solid, c.dyes[0].solid, c.dyes[6].solid); val names = listOf("Size", "Speed", "Sight"); val grid = c.line
    if (rows.isEmpty()) return Say("There were none.", Type.body, Modifier.padding(20.dp), c.text2)
    val a = rows.first(); val b = rows.last()
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp).height(110.dp).semantics { contentDescription = names.indices.joinToString(". ") { "${names[it]} from ${times(g.was(a, from + it) / 100f)} to ${times(g.was(b, from + it) / 100f)}" } }) {
        val lo = rows.minOf { r -> (0..2).minOf { g.was(r, from + it) } } - 5; val hi = rows.maxOf { r -> (0..2).maxOf { g.was(r, from + it) } } + 5; val strip = 14.dp.toPx(); val high = size.height - strip - 6.dp.toPx(); val whole = (g.rows - 1).coerceAtLeast(1)
        fun x(r: Int) = size.width * r / whole
        fun y(v: Int) = high * (1 - (v - lo) / (hi - lo).toFloat())
        if (100 in lo..hi) drawLine(grid, Offset(0f, y(100)), Offset(size.width, y(100)), 1.dp.toPx())
        for (t in 0..2) if (rows.size == 1) drawCircle(inks[t], 3.dp.toPx(), Offset(x(a) + 4.dp.toPx(), y(g.was(a, from + t)))) else for (i in 1 until rows.size) drawLine(inks[t], Offset(x(rows[i - 1]), y(g.was(rows[i - 1], from + t))), Offset(x(rows[i]), y(g.was(rows[i], from + t))), 2.4.dp.toPx(), StrokeCap.Round)
        val wide = maxOf(size.width / whole, 1f) + 1f; for (r in rows) drawRect(Color(GardenInk.coat(g.was(r, from + 3) / 255f)), Offset(x(r), size.height - strip), Size(minOf(wide, size.width - x(r)).coerceAtLeast(0f), strip))
    }
    Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(6.dp)) {
        names.forEachIndexed { t, n -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(18.dp, 4.dp).clip(Shape.full).background(inks[t])); Say(n, Type.label, Modifier.weight(1f)); Say("${times(g.was(a, from + t) / 100f)} → ${times(g.was(b, from + t) / 100f)}", Type.label, color = c.text2) } }
        Say("The strip below shows their colour. " + changed(if (kind == 0) "grazers" else "hunters", names, a, b, g, from), Type.bodySmall, color = c.text2)
    }
}
private fun changed(who: String, names: List<String>, a: Int, b: Int, g: Garden, from: Int): String {
    val by = (0..2).map { g.was(b, from + it) * 100 / maxOf(1, g.was(a, from + it)) - 100 }; val most = by.indices.maxBy { kotlin.math.abs(by[it]) }; val n = by[most]
    return if (kotlin.math.abs(n) < 4) "The $who are still much as they were." else "What changed most in the $who: ${names[most].lowercase()}, ${kotlin.math.abs(n)} percent ${if (n > 0) "more" else "less"} than at the beginning."
}

// ---- diary, things to try, name, and what was missed

@Composable
private fun Diary(g: Garden, onClose: () -> Unit) = Sheet(onClose, own = true) {
    Head("Diary"); val all = remember { g.diary.asReversed().toList() }
    LazyColumn(Modifier.weight(1f, false).padding(top = 6.dp)) { items(all.size) { i -> Entry(all[i], i == 0 || all[i - 1].day != all[i].day, i < all.lastIndex) } }
}

@Composable
private fun Entry(n: GardenNote, dated: Boolean, more: Boolean) {
    val yarn = Ui.c.lineStrong; val ground = Ui.c.surface; val grave = n.what == GardenNote.NO_HUNTERS || n.what == GardenNote.NO_GRAZERS; val ink = if (grave) Ui.c.danger else if (n.what == GardenNote.TASK) Ui.c.success else Ui.dye.solid
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }.drawBehind { val x = 28.dp.toPx(); val y = 16.dp.toPx(); drawLine(yarn, Offset(x, if (dated) y else 0f), Offset(x, if (more) size.height else y), 1.6.dp.toPx()); if (dated || grave || n.what == GardenNote.TASK) knot(Offset(x, y), ink, ground, 5.dp.toPx()) }.padding(start = 50.dp, end = 20.dp, top = 6.dp, bottom = 6.dp)) {
        if (dated) Say("Day ${n.day}", Type.captionBold, color = Ui.c.text2); Say(n.words, Type.body)
    }
}

@Composable
private fun Tasks(g: Garden, onClose: () -> Unit) = Sheet(onClose) {
    Head("Things to try"); Say("There is no clock and nothing to lose. Leave the garden alone or help it along, as you like.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
    GardenTask.entries.forEach { t ->
        val done = g.done and t.bit != 0; val (is0, of) = t.far(g)
        Item(t.title, t.note + if (done) " Done." else if (!t.fits(g)) " Only in a garden that begins as ${if (t.start == Garden.ISLAND) "an island" else if (t.start == Garden.DESERT) "a desert" else "a pond"}." else " Now ${is0.coerceAtMost(of)} of $of.", enabled = done || t.fits(g), end = if (done) ({ Glyph(R.drawable.ic_check_circle, tint = Ui.c.success) }) else null)
    }
}

@Composable
private fun Naming(l: GardenLive, onClose: () -> Unit, onKeep: () -> Unit) = Sheet(onClose) {
    var name by rememberSaveable { mutableStateOf(l.jar.name) }
    Column(Modifier.padding(horizontal = 20.dp).imePadding(), Arrangement.spacedBy(12.dp)) {
        Say("Name of the garden", Type.title); Field(name, { name = it.take(60) }, "", hint = "Name")
        Say("Its number is ${l.g.number}. Whoever begins ${aStart(l.g.start).lowercase()} with it grows the same garden.", Type.bodySmall, color = Ui.c.text2)
        Button("Keep the name", enabled = GardenNote.clean(name).isNotEmpty()) { l.jar.name = GardenNote.clean(name); l.told(); onKeep(); onClose() }
    }
}

@Composable
private fun ColumnScope.Change(what: String, was: Int, now: Int) = Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) { Say(what, Type.body, Modifier.weight(1f)); Say("$was → $now", Type.titleSmall) }

@Composable
private fun Away(g: Garden, w: GardenAway?, onClose: () -> Unit, onDiary: () -> Unit) = Sheet(onClose) {
    if (w == null) { Head("Welcome back"); Say("Nothing was missed.", Type.body, Modifier.padding(20.dp)); return@Sheet }
    Head("While you were away"); Say((if (w.days == 1) "One day went by in the garden." else "${w.days} days went by in the garden.") + (if (w.days == GardenShelf.CATCH_UP) " It does not live on for longer without you." else ""), Type.body, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), Ui.c.text2)
    Change("Green", w.green, g.green.toInt()); Change("Grazers", w.grazers, g.grazers); Change("Hunters", w.hunters, g.hunters); Line(Modifier.padding(vertical = 8.dp))
    val all = g.diary.filter { it.day > w.from }.takeLast(6)
    if (all.isEmpty()) Say("Quiet days. Nothing was written down.", Type.body, Modifier.padding(horizontal = 20.dp)) else all.forEachIndexed { i, n -> Entry(n, i == 0 || all[i - 1].day != n.day, i < all.lastIndex) }
    Button("Look at it", Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), onClick = onClose); Button("The whole diary", Modifier.padding(horizontal = 16.dp).fillMaxWidth(), Btn.TEXT, onClick = onDiary)
}
