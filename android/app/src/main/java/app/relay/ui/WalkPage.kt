package app.relay.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.Door
import app.relay.Graph
import app.relay.R
import app.relay.core.DayPart
import app.relay.core.Offers
import app.relay.core.Quarters
import app.relay.core.Span
import app.relay.core.Stroll
import app.relay.core.Tally
import app.relay.core.Walk
import app.relay.core.WalkCard
import app.relay.core.WalkPlan
import app.relay.work.Strides
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.math.roundToInt

/** The walk's own colour: moss. */
internal const val WALK_DYE = 2

/** The moment the views are drawn for: the quarter of an hour it is, by the clock of this place. */
@Composable
internal fun rememberSlot(again: Any?): Long {
    val e = LocalActs.current.engine; var round by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { round++ }
    return remember(again, round) { Walk.slot(e.now(), ZoneId.systemDefault()) }
}
internal fun dayOf(slot: Long): LocalDate = LocalDate.ofEpochDay(Walk.dayOf(slot))
internal fun firstOfWeek() = WeekFields.of(Locale.getDefault()).firstDayOfWeek

/**
 * The person's own walk: a day as a band of cloth, woven as high as it was walked, and the same for weeks, months and years. Everything on it lies on
 * this phone alone. While the page is open its numbers follow every step.
 */
@Composable
fun WalkPage() {
    val a = LocalActs.current; val nav = LocalNav.current; val e = a.engine; val strides = a.graph.strides
    val plan by remember { e.walks.plan }.collectAsStateWithLifecycle(null)
    val first by remember { e.walks.first }.collectAsStateWithLifecycle(-1L)
    var round by remember { mutableIntStateOf(0) }; LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { round++ }
    val allowed = remember(round, plan?.on) { strides.allowed() }
    DisposableEffect(strides) { strides.watched.value++; onDispose { strides.watched.value-- } }
    val cloth = rememberCloth(); val dye = Ui.c.dyes[WALK_DYE]
    Dyed(dye) { PlaceStage("Your walk", dye, Figure.Icon(R.drawable.ic_steps), cloth = cloth, onBack = { nav.back() }, woven = true) {
        val p = plan; if (p == null || first == -1L) return@PlaceStage
        if (first == null && !p.on) Box(Modifier.fillMaxSize().padding(top = HEM_ROOM)) { if (strides.there) Inviting(true) { on -> if (!on) nav.done(Page.Walk) } else Empty("This phone cannot count steps", "It has no counter for them inside, so there is nothing to show here. On a phone that has one, your walk appears by itself.", scene = Bare.ENDS) }
        else Threaded(cloth, dye.solid, gap = 14.dp) {
            if (p.on && strides.there && !allowed) NotAllowed { round++ }
            if (p.on && !p.asked) AboutYouCard(p)
            WalkViews(p, first)
            Section("Your walk, your way")
            WalkChoices(p)
            Spacer(Modifier.height(16.dp))
        }
    } }
}

/** Android took the permission back, or this is another phone than the one that counted. */
@Composable
private fun NotAllowed(onChange: () -> Unit) {
    val a = LocalActs.current; val c = LocalContext.current; val access = remember { Access(c) }; var refused by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) a.run { graph.strides.begin(engine) } else refused = true; onChange() }
    Card { Column(Modifier.padding(16.dp), Arrangement.spacedBy(10.dp)) {
        Say("Not counting now", Type.titleSmall); Say("Android does not let the app ask for your steps at the moment. What was counted before is still here.", Type.bodySmall, color = Ui.c.text2)
        Button(if (refused) "Open Android's settings" else "Allow", small = true) { if (refused) access.openDetails() else ask.launch(Strides.PERMISSION) }
    } }
}

/** Asked once, and only for those who want it closer. */
@Composable
private fun AboutYouCard(p: WalkPlan) {
    val a = LocalActs.current; var open by rememberSaveable { mutableStateOf(false) }
    Card { Column(Modifier.padding(16.dp), Arrangement.spacedBy(10.dp)) {
        Say("Closer to you?", Type.titleSmall); Say("With your height and weight, distance and calories come out closer. Without them the app takes a person in the middle. They stay on this phone.", Type.bodySmall, color = Ui.c.text2)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Button("Say it", kind = Btn.TONAL, small = true) { open = true }; Button("No need", kind = Btn.TEXT, small = true) { a.run { engine.walks.change { it.copy(asked = true) } } } }
    } }
    if (open) BodySheet(p) { open = false }
}

@Composable
private fun WalkViews(p: WalkPlan, first: Long?) {
    val nav = LocalNav.current; val c = LocalContext.current; val scope = rememberCoroutineScope(); val still = Ui.still
    var at by rememberSaveable { mutableIntStateOf(0) }; var part by rememberSaveable { mutableIntStateOf(0) }
    val span = Span.entries[at]; val half = DayPart.entries[part]; val slot = rememberSlot(first); val today = dayOf(slot); val week = remember { firstOfWeek() }; val now = span.begin(today, week)
    val oldest = first?.let { span.begin(minOf(LocalDate.ofEpochDay(it), today), week) } ?: now
    val many = 1 + when (span) { Span.DAY -> ChronoUnit.DAYS; Span.WEEK -> ChronoUnit.WEEKS; Span.MONTH -> ChronoUnit.MONTHS; Span.YEAR -> ChronoUnit.YEARS }.between(oldest, now).toInt()
    SpanPick(at, Modifier.tied(at = androidx.compose.ui.unit.Dp.Unspecified)) { at = it }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        PartChips(half) { part = it.ordinal }
        Say(if (half == DayPart.WHOLE) "From midnight to midnight" else hoursWords(c, half), Type.caption, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
    }
    key(span) {
        val pages = rememberPagerState { many }; val back = pages.currentPage; val begin = span.next(now, -back.toLong())
        fun go(to: Int) { scope.launch { if (still) pages.scrollToPage(to) else pages.animateScrollToPage(to) } }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            IconBtn(R.drawable.ic_chevron_right, "Earlier", Modifier.scale(-1f, 1f), enabled = back < many - 1) { go(back + 1) }
            Whole(spanWords(span, begin, today), Type.title, Modifier.weight(1f, false).semantics { heading(); liveRegion = LiveRegionMode.Polite })
            IconBtn(R.drawable.ic_chevron_right, "Later", enabled = back > 0) { go(back - 1) }
        }
        HorizontalPager(pages, Modifier.fillMaxWidth(), reverseLayout = true, verticalAlignment = Alignment.Top, key = { it }) { i ->
            val b = span.next(now, -i.toLong()); val x = rememberStroll(span, half, b, slot, p)
            if (x == null) Box(Modifier.fillMaxWidth().height(420.dp)) else key(half) { StrollView(x, p.goal, today) { nav.go(Page.WalkMake(x.span.ordinal, x.part.ordinal, x.begin.toEpochDay())) } }
        }
    }
}

/** Day, week, month, year. With large letters the words stay whole: the row can be pushed then. */
@Composable
internal fun SpanPick(at: Int, /** Inside its margins. */ tied: Modifier = Modifier, onPick: (Int) -> Unit) = if ((LocalLetters.current ?: 1f) <= 1.25f) Segment(Span.entries.map { it.word }, at, Modifier.padding(horizontal = 16.dp).then(tied), onPick)
    else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { Span.entries.forEachIndexed { i, s -> Chip(s.word, on = i == at) { onPick(i) } } }

/** The five parts of a day, in one row that can be pushed. */
@Composable
internal fun PartChips(at: DayPart, onPick: (DayPart) -> Unit) = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { DayPart.entries.forEach { d -> Chip(d.word, on = d == at) { onPick(d) } } }

@Composable
internal fun rememberStroll(span: Span, part: DayPart, begin: LocalDate, slot: Long, p: WalkPlan): Stroll? {
    val e = LocalActs.current.engine; val days by remember(span, begin) { e.walks.days(Walk.needs(span, begin)) }.collectAsStateWithLifecycle(null)
    val now = rememberSlot(days).coerceAtLeast(slot)
    return remember(days, part, now, p) { days?.let { Walk.stroll(span, part, begin, now, it, p.body, p.goal) } }
}

/** One time as it was walked. [onCard]: the way to a card of it. */
@Composable
internal fun StrollView(x: Stroll, goal: Int, today: LocalDate, onCard: () -> Unit) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
    val c = LocalContext.current; val still = Ui.still; val dye = Ui.dye
    var woven by rememberSaveable(x.span, x.begin) { mutableStateOf(false) }; val share = remember { Animatable(if (still || woven) 1f else 0f) }
    LaunchedEffect(Unit) { if (share.value < 1f && !x.empty) share.animateTo(1f, tween(1_100, 120, LinearEasing)); woven = true }
    val going = x.today || today in x.begin..<x.end
    if (x.empty || going && x.sum.steps == 0L) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp), Arrangement.spacedBy(8.dp)) {
            Say(if (going) "Nothing yet" else "Nothing is known of this time", Type.headline)
            Say(if (going) "The first steps show up here within a quarter of an hour, or at once while this page is open." else "The phone was off, or it was not counting. That is a gap, not a zero.", Type.body, color = Ui.c.text2)
        }
        return@Column
    }
    val lines = listOfNotNull(goalWords(x, goal), beforeWords(x), if (x.sum.rough) "In part spread evenly: the phone could not be asked for a while" else null)
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).semantics(mergeDescendants = true) { }) {
        val u = share.value.let { 1f - (1f - it) * (1f - it) * (1f - it) }
        // It counts up for the eye; the ear hears the number once.
        Whole(many((x.sum.steps * u).toLong()), Type.numeral, Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = steps(x.sum.steps) }, dye.solid)
        Say("steps", Type.title, Modifier.clearAndSetSemantics { })
        lines.forEach { Say(it, Type.bodySmall, Modifier.padding(top = 2.dp), Ui.c.text2) }
    }
    var picked by remember(x.span, x.part, x.begin) { mutableIntStateOf(-1) }
    Band(x, share::value, picked, Modifier.padding(horizontal = 20.dp)) { picked = if (it == picked) -1 else it }
    Say(if (picked < 0) "Touch the band for its numbers" else "${barWords(c, x, picked)}: ${tallyWords(x.bars[picked]).replaceFirstChar(Char::lowercase)}", Type.bodySmall, Modifier.fillMaxWidth().padding(horizontal = 24.dp).heightIn(min = 42.dp).semantics { liveRegion = LiveRegionMode.Polite }, if (picked < 0) Ui.c.text3 else Ui.c.text)
    Facts(x.sum, Modifier.padding(horizontal = 16.dp))
    x.best?.let { (d, n) -> Card { Item("Best day: ${steps(n)}", named("EEEEdMMMM", d), R.drawable.ic_star); x.average?.let { Line(); Item("A usual day: ${steps(it)}", "Today and days that are half unknown do not count", R.drawable.ic_history) } } }
    Button("Make a card", Modifier.padding(horizontal = 16.dp).fillMaxWidth(), icon = R.drawable.ic_share, onClick = onCard)
}

/** What the steps come to. Always "about": it is worked out, not measured. */
@Composable
private fun Facts(t: Tally, modifier: Modifier) {
    val all = listOf(wayWords(t.meters.toLong()) to "distance", "${many(t.kcal.toLong())} kcal" to "of energy", timeWords(t.minutes) to "on foot")
    val large = (LocalLetters.current ?: 1f) > 1.25f
    @Composable fun one(v: String, w: String, m: Modifier) = Column(m.semantics(mergeDescendants = true) { }, horizontalAlignment = if (large) Alignment.Start else Alignment.CenterHorizontally) { Whole(v, Type.title); Say(w, Type.caption, color = Ui.c.text2, align = if (large) null else TextAlign.Center) }
    Card(modifier.then(Modifier), out = 0.dp, tie = false) {
        if (large) Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp), Arrangement.spacedBy(10.dp)) { all.forEach { (v, w) -> one(v, w, Modifier.fillMaxWidth()) } }
        else Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 14.dp), Arrangement.spacedBy(6.dp)) { all.forEach { (v, w) -> one(v, w, Modifier.weight(1f)) } }
        Say("All three are worked out from your steps: about right, never exact.", Type.caption, Modifier.padding(16.dp), Ui.c.text2)
    }
}

/** The band of a view, to be touched. For whoever hears it, it is a slider that goes from hour to hour, or from day to day. */
@Composable
internal fun Band(x: Stroll, share: () -> Float, picked: Int, modifier: Modifier = Modifier, onPick: (Int) -> Unit) = Column(modifier.fillMaxWidth()) {
    val c = LocalContext.current; val dye = Ui.dye; val loose = Ui.c.lineStrong; val bars = remember(x) { WalkCard.bars(x) }; val tap = haptics(); val pick by rememberUpdatedState(onPick); val pale = androidx.compose.ui.graphics.lerp(dye.solid, Ui.c.bg, 0.36f)
    Spacer(Modifier.fillMaxWidth().height(168.dp).pointerInput(x.bars.size) { detectTapGestures { at -> tap.play(Tap.PICK); pick((at.x / size.width * x.bars.size).toInt().coerceIn(0, x.bars.lastIndex)) } }
        .semantics {
            contentDescription = "The band: ${when (x.span) { Span.DAY -> "hours"; Span.YEAR -> "months"; else -> "days" }}. Swipe up or down to go through them"
            stateDescription = if (picked < 0) tallyWords(x.sum) else "${barWords(c, x, picked)}: ${tallyWords(x.bars[picked])}"
            progressBarRangeInfo = ProgressBarRangeInfo(picked.coerceAtLeast(0).toFloat(), 0f..x.bars.lastIndex.toFloat(), (x.bars.size - 2).coerceAtLeast(0))
            setProgress { v -> v.roundToInt().coerceIn(0, x.bars.lastIndex).let { if (it != picked) pick(it) }; true }
        }
        .drawWithCache { val band = WalkBand(bars, size, density); onDrawBehind { band.draw(this, dye.solid, loose, share(), picked, pale) } })
    BandNames(x)
}

/** Names below the band: as many as have room, each under its bar. */
@Composable
private fun BandNames(x: Stroll) {
    val c = LocalContext.current; val n = x.bars.size
    val names = remember(x.span, x.part, x.begin) { (0 until n).map { i -> when (x.span) {
        Span.DAY -> hourWords(c, x.part, i).substringBefore(" to ").let { h -> if (h.any(Char::isLetter)) h.replace(":00", "").filterNot(Char::isWhitespace).lowercase() else h.substringBefore(':') }
        Span.WEEK -> named("EEE", x.begin.plusDays(i.toLong())); Span.MONTH -> (i + 1).toString(); Span.YEAR -> named("LLL", x.begin.withMonth(i + 1))
    } } }
    androidx.compose.ui.layout.Layout({ names.forEach { Say(it, Type.meta, color = Ui.c.text2, lines = 1) } }, Modifier.fillMaxWidth().padding(top = 6.dp).clearAndSetSemantics { }) { m, k ->
        val all = m.map { it.measure(androidx.compose.ui.unit.Constraints()) }; val w = k.maxWidth; val each = w.toFloat() / n; val need = all.maxOf { it.width } + 6.dp.roundToPx()
        val step = (1..n).first { it * each >= need || it == n }.let { s -> if (n in listOf(5, 7, 12) || s < 2) s else (if (x.span == Span.DAY) listOf(2, 3, 4, 6, 8, 12, 24) else listOf(2, 5, 7, 10, 15, 31)).firstOrNull { it >= s } ?: n }
        layout(w, all.maxOf { it.height }) { all.forEachIndexed { i, p -> if (i % step == 0) p.placeRelative(((i + 0.5f) * each - p.width / 2f).roundToInt().coerceIn(0, (w - p.width).coerceAtLeast(0)), 0) } }
    }
}

// ---- what can be chosen about it

@Composable
private fun WalkChoices(p: WalkPlan) {
    val a = LocalActs.current; val strides = a.graph.strides; val c = LocalContext.current; val check by remember { a.engine.walks.checked }.collectAsStateWithLifecycle(null); val today = dayOf(rememberSlot(check))
    var sheet by rememberSaveable { mutableStateOf("") }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) a.run { graph.strides.begin(engine) } else a.say("Without Android's permission the app cannot ask for your steps.") }
    Card {
        Item("A goal of your own", if (p.goal > 0) "${steps(p.goal.toLong())} a day" else "None. It is only for you", R.drawable.ic_star) { sheet = "goal" }; Line()
        Item("About you", if (p.height == 0 && p.weight == 0 && p.stride == 0) "Not said: a person in the middle is taken" else listOfNotNull(p.height.takeIf { it > 0 }?.let { "$it cm" }, p.weight.takeIf { it > 0 }?.let { "$it kg" }, p.stride.takeIf { it > 0 }?.let { "a step of $it cm" }).joinToString(", "), R.drawable.ic_person) { sheet = "body" }; Line()
        Item("How it is counted", null, R.drawable.ic_info) { sheet = "how" }
    }
    Card {
        if (strides.there) { Toggle("Count my steps", if (p.on) "On since ${named("dMMMMyyyy", java.time.Instant.ofEpochMilli(p.since).atZone(ZoneId.systemDefault()).toLocalDate())}" else "Off. What was counted is still here", p.on) { on -> if (!on) sheet = "off" else if (strides.allowed()) a.run { graph.strides.begin(engine) } else ask.launch(Strides.PERMISSION) }; Line() }
        Item("Delete all of it", "Everything counted so far, on this phone", R.drawable.ic_delete, danger = true) { sheet = "delete" }
    }
    when (sheet) {
        "goal" -> GoalSheet(p) { sheet = "" }
        "body" -> BodySheet(p) { sheet = "" }
        "how" -> Sheet({ sheet = "" }) { Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 20.dp), Arrangement.spacedBy(12.dp)) {
            Say("How it is counted", Type.title, Modifier.semantics { heading() })
            for (t in listOfNotNull("A small part inside your phone counts your steps by itself. The app asks it for the number about every quarter of an hour, and at every step while this page is open. It does not use your location.",
                if (check == null) null else "Google's step recorder on this phone counts along, also while the app is closed. It needs no account and keeps its own list on this phone, ten days at most. For every quarter of an hour that it has recorded, its number is used. That takes a few minutes, so a number can still change a little.",
                check?.off?.get(today.toEpochDay())?.let { n -> if (n > 0) "Today ${steps(n.toLong())} counted by the small part were taken out, for the recorder did not see them." else if (n < 0) "Today ${steps(-n.toLong())} that the small part had missed were added." else null },
                "The day goes from midnight to midnight. Another app can still show another number: it may have started at another time, or count a watch as well. No phone counts exactly: slow walking, a bumpy ride or a phone left on the table change the number.",
                "Counting began when you turned it on. What you walked before that, or while the phone was off, is not known.", "Distance, calories and time are worked out from your steps, their pace and what you said about yourself. They are about right, never exact.",
                "All of it lies on this phone, encrypted, and in your own backup if you make one. Nobody else gets it, unless you send a card.")) Say(t, Type.body, color = Ui.c.text2)
        } }
        "off" -> Ask("Stop counting?", "What was counted so far can stay here, or go with it.", "Stop and keep it", danger = false, onNo = { sheet = "" }, extra = { Button("Stop and delete it", Modifier.fillMaxWidth(), Btn.DANGER) { sheet = ""; a.run { graph.strides.end(engine, forget = true); say("Deleted. Nothing is counted any more.") } } }) { sheet = ""; a.run { graph.strides.end(engine, forget = false) } }
        "delete" -> Ask("Delete all of it?", "Every day that was counted goes from this phone. Nobody can bring it back." + if (p.on) " Counting goes on from now." else "", "Delete", onNo = { sheet = "" }) { sheet = ""; a.run { engine.walks.clear(); say("Deleted") } }
    }
}

private fun digits(t: String, most: Int) = t.filter { it in '0'..'9' }.take(most)

@Composable
private fun GoalSheet(p: WalkPlan, onClose: () -> Unit) {
    val a = LocalActs.current; var text by rememberSaveable { mutableStateOf(p.goal.takeIf { it > 0 }?.toString().orEmpty()) }; val n = text.toIntOrNull() ?: 0; val ok = n in WalkPlan.GOALS
    Sheet(onClose) { Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 20.dp), Arrangement.spacedBy(14.dp)) {
        Say("A goal of your own", Type.title, Modifier.semantics { heading() }); Say("A number of steps for a day that feels good to you. The band shows when you are there. Nobody counts the days when you are not.", Type.bodySmall, color = Ui.c.text2)
        Field(text, { text = digits(it, 5) }, "Steps a day", keyboard = KeyboardOptions(keyboardType = KeyboardType.Number), bad = text.isNotEmpty() && !ok, note = if (text.isNotEmpty() && !ok) "From ${many(WalkPlan.GOALS.first.toLong())} to ${many(WalkPlan.GOALS.last.toLong())}" else null)
        Button("Save", Modifier.fillMaxWidth(), enabled = ok) { a.run { engine.walks.change { it.copy(goal = n) } }; onClose() }
        if (p.goal > 0) Button("No goal", Modifier.fillMaxWidth(), Btn.TEXT) { a.run { engine.walks.change { it.copy(goal = 0) } }; onClose() }
    } }
}

@Composable
private fun BodySheet(p: WalkPlan, onClose: () -> Unit) {
    val a = LocalActs.current; fun Int.said() = takeIf { it > 0 }?.toString().orEmpty()
    var high by rememberSaveable { mutableStateOf(p.height.said()) }; var heavy by rememberSaveable { mutableStateOf(p.weight.said()) }; var step by rememberSaveable { mutableStateOf(p.stride.said()) }
    fun ok(t: String, r: IntRange) = t.isEmpty() || t.toInt() in r
    Sheet(onClose) { Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 20.dp), Arrangement.spacedBy(14.dp)) {
        Say("About you", Type.title, Modifier.semantics { heading() }); Say("All of it can stay empty. It is used for distance and calories, and it stays on this phone.", Type.bodySmall, color = Ui.c.text2)
        @Composable fun one(t: String, label: String, r: IntRange, hint: String? = null, set: (String) -> Unit) = Field(t, { set(digits(it, 3)) }, label, keyboard = KeyboardOptions(keyboardType = KeyboardType.Number), bad = !ok(t, r), note = if (!ok(t, r)) "From ${r.first} to ${r.last}" else hint)
        one(high, "Height in cm", WalkPlan.HEIGHTS) { high = it }; one(heavy, "Weight in kg", WalkPlan.WEIGHTS) { heavy = it }; one(step, "Length of your step in cm", WalkPlan.STRIDES, "Walk ten steps, measure the way, divide by ten. Empty: it follows from your height.") { step = it }
        Button("Save", Modifier.fillMaxWidth(), enabled = ok(high, WalkPlan.HEIGHTS) && ok(heavy, WalkPlan.WEIGHTS) && ok(step, WalkPlan.STRIDES)) { a.run { engine.walks.change { it.copy(height = high.toIntOrNull() ?: 0, weight = heavy.toIntOrNull() ?: 0, stride = step.toIntOrNull() ?: 0, asked = true) } }; onClose() }
    } }
}

// ---- the invitation

/** Whether the app may ask by itself now: this phone can count, it is not on yet, and it was not asked too often. [start]: a page of the start. */
internal suspend fun Graph.mayInvite(start: Boolean = false): Boolean {
    val e = engine; if (!strides.there) return false
    val on = e.walks.plan().on
    if (on && strides.allowed()) return false
    // A person who counted on the phone before this one: Android has to be asked again here.
    if (on) return start
    return e.offers.mayAsk(Offers.WALK, if (start) Offers.When.START else Offers.When.AT_ONCE)
}

/**
 * The invitation to the walk, whole: what one gets, a small moving scene, "Turn on" with Android's question after it, what happens when that is refused,
 * and "Not now". Whoever shows it asks [mayInvite] first; that it was shown it writes down itself. It fills the room it gets, or takes what it needs inside a page that scrolls.
 */
@Composable
fun WalkInvite(onDone: () -> Unit) = Inviting(false) { onDone() }

@Composable
private fun Inviting(/** On the walk's own page, which has its cloth already and is not an offer. */ own: Boolean, /** Whether it is on now. */ onDone: (Boolean) -> Unit) {
    val a = LocalActs.current; val g = a.graph; val c = LocalContext.current; val access = remember { Access(c) }; val dye = Ui.c.dyes[WALK_DYE]
    var told by rememberSaveable { mutableStateOf(own) }; LaunchedEffect(Unit) { if (!told) { told = true; g.engine.offers.asked(Offers.WALK) } }
    var refused by rememberSaveable { mutableIntStateOf(0) }; var busy by remember { mutableStateOf(false) }
    fun on() { if (busy) return; busy = true; a.run { try { graph.strides.begin(engine); say("Counting begins now"); onDone(true) } finally { busy = false } } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) on() else refused++ }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (refused > 0 && g.strides.allowed()) { refused = 0; on() } } // allowed in Android's settings
    val words = @Composable { Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        Say(if (refused > 0) "Android did not allow it" else "See how far your day goes", Type.headline, Modifier.semantics { heading(); if (refused > 0) liveRegion = LiveRegionMode.Polite })
        if (refused > 0) Say("Without this permission the phone does not tell the app your steps. It is only about steps, not about where you are. You can allow it now, or turn it on later on your own page.", Type.body, color = Ui.c.text2)
        else {
            Say("Steps, distance, calories and time on foot, woven into a band for each day, week, month and year. And cards of it for your friends, when you feel like it.", Type.body, color = Ui.c.text2)
            Say("Counting begins the moment you turn it on. What you walked before is not known.", Type.titleSmall)
            Say("It stays on this phone, encrypted. No location is used.", Type.bodySmall, color = Ui.c.text2)
        }
    } }
    val buttons = @Composable { Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        Button(if (refused > 1) "Open Android's settings" else if (refused > 0) "Ask again" else "Turn on", Modifier.fillMaxWidth(), busy = busy) { if (g.strides.allowed()) on() else if (refused > 1) access.openDetails() else ask.launch(Strides.PERMISSION) }
        Button("Not now", Modifier.fillMaxWidth(), Btn.OUTLINE) { onDone(false) }
    } }
    Dyed(dye) { BoxWithConstraints(Modifier.fillMaxWidth()) {
        val inside = Modifier.padding(horizontal = 24.dp); val high = (maxHeight * if (own) 0.34f else 0.42f).coerceIn(120.dp, 380.dp)
        if (constraints.maxHeight == androidx.compose.ui.unit.Constraints.Infinity) Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp)) { WalkScene(Modifier.fillMaxWidth().height(190.dp), null); Box(inside) { words() }; Box(inside) { buttons() } }
        else if (maxWidth > maxHeight && maxHeight < 520.dp) Row(Modifier.fillMaxSize()) { // a phone that lies down
            InviteScene(own, dye, Modifier.weight(0.8f).fillMaxSize())
            Column(Modifier.weight(1f).fillMaxSize()) { val s = rememberScrollState(); Column(Modifier.weight(1f).verticalScroll(s).padding(horizontal = 24.dp, vertical = 12.dp)) { words() }; Box(inside.padding(bottom = 12.dp).safeBottom()) { buttons() } }
        } else Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            // The scene takes the room that the words leave, so that nobody has to push the page to read all of it.
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) { val room = maxHeight
                Layout({ InviteScene(own, dye, Modifier.fillMaxSize()); Box(inside.widthIn(max = 520.dp)) { words() } }, Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) { m, k ->
                    val gap = 20.dp.roundToPx(); val text = m[1].measure(k.copy(minWidth = 0, minHeight = 0)); val low = minOf(150.dp, high).roundToPx()
                    val scene = m[0].measure(androidx.compose.ui.unit.Constraints.fixed(k.maxWidth, (room.roundToPx() - text.height - gap - 4.dp.roundToPx()).coerceIn(low, high.roundToPx())))
                    layout(k.maxWidth, scene.height + gap + text.height) { scene.place(0, 0); text.place((k.maxWidth - text.width) / 2, scene.height + gap) }
                }
            }
            Box(inside.widthIn(max = 520.dp).padding(top = 8.dp, bottom = 16.dp).safeBottom()) { buttons() }
        }
    } }
}

/** The scene hangs as a piece of cloth from the top, like the head of every place of the app; on the walk's own page it lies on the paper below that cloth. */
@Composable
private fun InviteScene(own: Boolean, dye: Dye, modifier: Modifier) = if (own) WalkScene(modifier, null) else {
    LightBars(bottom = false)
    Box(modifier.clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)).cloth(dye.cloth).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))) { WalkScene(Modifier.fillMaxSize().padding(vertical = 16.dp), dye) }
}

/** The last page of the start before the chats. Back is "Not now". */
@Composable
internal fun WalkStart(onDone: () -> Unit) { BackHandler { onDone() }; Box(Modifier.fillMaxSize().background(Ui.c.bg).pointerInput(Unit) { detectTapGestures { } }) { WalkInvite(onDone) } }

/** The same page for somebody who has had the app for a while. */
@Composable
internal fun WalkOfferPage() { val nav = LocalNav.current; Box(Modifier.fillMaxSize().background(Ui.c.bg)) { WalkInvite { nav.done(Page.WalkOffer) } } }

/**
 * Shows the invitation once by itself after an update, and once more three weeks later: when the app lies open on its first page, and nobody writes,
 * plays or is in a call. A page "What is new" that shows [WalkInvite] itself has it asked before, and this one then keeps quiet.
 */
@Composable
internal fun OffersWalk(nav: Nav, door: Door?) {
    val a = LocalActs.current; val g = a.graph; var round by remember { mutableIntStateOf(0) }; LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { round++ } // also an app that Android kept for three weeks is opened anew
    val home = nav.stack.size == 1; val call by g.calls.now.collectAsStateWithLifecycle()
    LaunchedEffect(round, home, door == null, call == null) {
        if (round == 0 || !home || door != null || call != null) return@LaunchedEffect
        delay(500); if (g.mayInvite() && nav.stack.size == 1) nav.go(Page.WalkOffer)
    }
}

/** The way in on the person's own page: today's band, as far as it is woven. */
@Composable
internal fun WalkCardRow() {
    val a = LocalActs.current; val nav = LocalNav.current; val e = a.engine; val dye = Ui.c.dyes[WALK_DYE]
    val plan by remember { e.walks.plan }.collectAsStateWithLifecycle(null); val first by remember { e.walks.first }.collectAsStateWithLifecycle(null)
    val p = plan ?: return; if (!a.graph.strides.there && first == null) return // a phone that cannot count says nothing of it here
    val slot = rememberSlot(null); val today = dayOf(slot); val x = if (first == null) null else rememberStroll(Span.DAY, DayPart.WHOLE, today, slot, p)
    Card(Modifier.padding(top = 10.dp)) {
        Item("Your walk", if (x != null && !x.empty) "Today ${steps(x.sum.steps)}, about ${wayWords(x.sum.meters.toLong())}" else if (p.on) "The first steps show up here soon" else "Steps, distance and calories of your days", R.drawable.ic_steps) { nav.go(Page.Walk) }
        if (x != null && !x.empty) { val loose = Ui.c.lineStrong; val pale = androidx.compose.ui.graphics.lerp(dye.solid, Ui.c.surface, 0.36f); val bars = remember(x) { WalkCard.bars(x) }
            Spacer(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp).height(52.dp).clearAndSetSemantics { }.drawWithCache { val band = WalkBand(bars, size, density); onDrawBehind { band.draw(this, dye.solid, loose, second = pale) } }) }
    }
}

/** The invented day of the scene: nobody's own. */
private val SHOWN = listOf(0, 4, 38, 52, 12, 8, 22, 30, 14, 10, 18, 46, 88, 100, 34, 10, 4, 0)

/** Somebody walks along the thread, and behind them the day is woven. Once; then it stands. */
@Composable
internal fun WalkScene(modifier: Modifier, /** It is shown on the cloth of this dye. */ on: Dye?) {
    val still = Ui.still; val solid = on?.onCloth ?: Ui.dye.solid; val loose = on?.onCloth?.copy(alpha = 0.5f) ?: Ui.c.lineStrong; val pale = androidx.compose.ui.graphics.lerp(solid, on?.cloth ?: Ui.c.bg, 0.36f); val shoe = on?.onCloth ?: Ui.c.text
    var seen by rememberSaveable { mutableStateOf(false) }; val go = remember { Animatable(if (still || seen) 1f else 0f) }
    LaunchedEffect(Unit) { if (go.value < 1f) { go.animateTo(1f, tween(3_400, 250, LinearEasing)) }; seen = true }
    Canvas(modifier.padding(horizontal = 24.dp).clearAndSetSemantics { }) { scene(go.value, SHOWN, solid, pale, loose, shoe) }
}
