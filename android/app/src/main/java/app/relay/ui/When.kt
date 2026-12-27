package app.relay.ui

import android.text.format.DateFormat
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import app.relay.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

// Choosing a day and a time. The month is a piece of woven cloth: every day has its stitch, days that are over are crossed out, and the chosen
// one has a button sewn on it. The time hangs on two cords, one for the hour and one for the minute, that are pulled through a knot.
// Whoever would rather type, types. Nothing here is Android's own window.

/** The calendar and the clock as numbers, apart from how they look. */
internal object Cal {
    val LAST: LocalDate = LocalDate.of(2099, 12, 31)
    /** Tests hold the moment fast: a picture must not depend on when it was taken. */
    var held by mutableStateOf<Long?>(null)
    fun now(): Long = held ?: System.currentTimeMillis()

    fun local(at: Long): LocalDateTime = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDateTime()
    /** The moment at which the clock on the wall shows this. In the night when an hour is left out it is that hour later. */
    fun at(day: LocalDate, minutes: Int): Long = day.atTime(minutes / 60, minutes % 60).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** What stands there at first: the moment itself while it is still to come, otherwise the same time today, or tomorrow when that is over too. */
    fun offer(start: Long, moment: Long = now()): LocalDateTime {
        val s = local(start)
        if (start > moment) return s
        val today = local(moment).toLocalDate(); val time = s.hour * 60 + s.minute
        return (if (at(today, time) > moment) today else today.plusDays(1)).atTime(s.hour, s.minute)
    }

    /**
     * The day that was typed. What is left empty stays as it [was], or becomes the next month or year when the day would be over otherwise:
     * "5" on the 27th is the 5th of the next month. "27" is the year 2027. Null: there is no such day.
     */
    fun day(d: String, m: String, y: String, was: LocalDate, least: LocalDate): LocalDate? {
        val day = if (d.isBlank()) was.dayOfMonth else d.toIntOrNull() ?: return null
        val month = if (m.isBlank()) was.monthValue else m.toIntOrNull() ?: return null
        fun of(year: Int, month: Int) = if (month in 1..12 && day in 1..YearMonth.of(year, month).lengthOfMonth()) LocalDate.of(year, month, day) else null
        val all = when {
            y.isNotBlank() -> { val year = y.toIntOrNull() ?: return null; listOfNotNull(of(if (year < 100) 2000 + year else year, month)) }
            m.isNotBlank() -> (0..8).mapNotNull { of(was.year + it, month) } // the 29th of February comes every fourth year, once only after eight
            else -> (0L..12L).mapNotNull { YearMonth.from(was).plusMonths(it).let { x -> of(x.year, x.monthValue) } }
        }
        return (all.firstOrNull { it >= least } ?: all.firstOrNull())?.takeIf { it <= LAST }
    }

    /** The time that was typed, in minutes since midnight; what is left empty stays as it [was]. [afternoon]: null on a phone that counts 24 hours. */
    fun clock(h: String, m: String, was: Int, afternoon: Boolean?): Int? {
        val minute = if (m.isBlank()) was % 60 else m.toIntOrNull()?.takeIf { it in 0..59 } ?: return null
        val typed = if (h.isBlank()) null else h.toIntOrNull()?.takeIf { it in 0..23 } ?: return null
        val hour = when {
            afternoon == null -> typed ?: (was / 60)
            typed != null && (typed == 0 || typed > 12) -> typed // written as on a 24 hour clock
            else -> (typed ?: (was / 60)) % 12 + if (afternoon) 12 else 0
        }
        return hour * 60 + minute
    }

    /** "today", "tomorrow", or the day itself, for the middle of a sentence. */
    fun near(d: LocalDate, today: LocalDate): String = when (d) { today -> "today"; today.plusDays(1) -> "tomorrow"; else -> named(if (d.year == today.year) "EEEdMMM" else "EEEdMMMyyyy", d) }
}

/** A day and a time to the minute. Only what is still to come is taken; whoever closes it changes nothing. [typed]: begins with the keyboard. */
@Composable
fun WhenSheet(title: String, start: Long, onClose: () -> Unit, verb: String = "Set for", typed: Boolean = false, onTime: (Long) -> Unit) {
    val first = remember { Cal.offer(start) }
    Choosing(title, first.toLocalDate(), first.hour * 60 + first.minute, null, verb, typed, onClose) { d, t -> if (d != null && t != null) onTime(Cal.at(d, t)) }
}

/** Only a day: from today on, or from the day [from] on. */
@Composable
fun CalendarSheet(title: String, start: LocalDate, onClose: () -> Unit, from: LocalDate? = null, onDay: (LocalDate) -> Unit) =
    Choosing(title, start, null, from, "Choose", false, onClose) { d, _ -> if (d != null) onDay(d) }

/** Only a time of the day, in minutes since midnight. */
@Composable
fun ClockSheet(title: String, start: Int, onClose: () -> Unit, onMinutes: (Int) -> Unit) =
    Choosing(title, null, start, null, "Choose", false, onClose) { _, t -> if (t != null) onMinutes(t) }

private val EMPTY = listOf("", "", "", "", "") // typed: day, month, year, hour, minute

@Composable
private fun Choosing(title: String, startDay: LocalDate?, startTime: Int?, from: LocalDate?, verb: String, typed: Boolean, onClose: () -> Unit, onDone: (LocalDate?, Int?) -> Unit) {
    val acts = LocalActs.current; val c = LocalContext.current; val tap = haptics(); val here = LocalDensity.current
    val page = LocalWindowInfo.current.containerSize.let { with(here) { DpSize(it.width.toDp(), it.height.toDp()) } }
    val large = (LocalLetters.current ?: here.fontScale) > 1.3f
    // Open over midnight: "today" moves on, and the day that was chosen stays the same day.
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); tick++ } }
    val today = remember(tick, Cal.held) { Cal.local(Cal.now()).toLocalDate() }
    val least = if (from == null || from < today) today else from
    // All of this waits with the page: turning the phone, or the lock, changes nothing in it.
    var day by rememberSaveable { mutableStateOf((startDay?.coerceAtLeast(least) ?: today).toEpochDay()) }
    var time by rememberSaveable { mutableIntStateOf(startTime ?: 0) }
    var typing by rememberSaveable { mutableStateOf(typed) }
    var part by rememberSaveable { mutableIntStateOf(0) }
    var field by rememberSaveable { mutableStateOf(EMPTY) }
    var half by rememberSaveable { mutableStateOf<Boolean?>(null) } // typed on a 12 hour clock: after noon
    val whole = DateFormat.is24HourFormat(c)
    val shown = LocalDate.ofEpochDay(day)
    val d = if (startDay == null) null else if (typing) Cal.day(field[0], field[1], field[2], shown, least) else shown
    val t = if (startTime == null) null else if (typing) Cal.clock(field[3], field[4], time, if (whole) null else half ?: (time >= 720)) else time
    val noDay = startDay != null && d == null; val noTime = startTime != null && t == null
    val wrong = if (noDay) "There is no such day." else if (noTime) "There is no such time." else null
    val gave = remember { booleanArrayOf(false) } // a second quick touch gives no second answer
    fun take() {
        if (gave[0] || wrong != null) return
        if (d != null && (d < least || t != null && Cal.at(d, t) <= Cal.now())) { tap.play(Tap.ERROR); return acts.say(if (t == null) "Choose a day that is still to come." else "Choose a time that is still to come.") }
        gave[0] = true; onClose(); onDone(d, t)
    }
    fun turn() { if (typing) { if (d != null) day = d.toEpochDay(); if (t != null) time = t; field = EMPTY; half = null }; typing = !typing }
    val at = if (d != null && t != null) Cal.at(d, t) else null
    val said = when { // what the button will do, with the moment as the clock will show it
        wrong != null -> wrong.dropLast(1)
        at != null -> "$verb ${Cal.near(Cal.local(at).toLocalDate(), today)} at ${clock(c, at)}"
        d != null -> "$verb ${Cal.near(d, today)}"
        else -> "$verb ${minuteWords(c, t ?: 0)}"
    }
    val low = page.height < 480.dp
    val beside = page.width >= 600.dp && startDay != null && !typing
    val both = startDay != null && startTime != null
    val stacked = both && !beside && !large && page.height >= 760.dp // the day and the time below each other; where there is less room, one of them at a time
    val row = if (low) 36.dp else if (beside) 46.dp else if (page.height < 640.dp) 38.dp else if (stacked && page.height < 860.dp) 40.dp else 44.dp

    Sheet(onClose, own = true) {
        val head: @Composable () -> Unit = {
            Row(Modifier.fillMaxWidth().padding(start = if (beside) 4.dp else 20.dp, end = if (beside) 0.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Say(title, if (beside) Type.title else Type.headline, Modifier.weight(1f).semantics { heading() })
                IconBtn(if (!typing) R.drawable.ic_keyboard else if (startDay != null) R.drawable.ic_event else R.drawable.ic_schedule, if (!typing) "Type it" else if (startDay != null) "Show the calendar" else "Show the clock") { turn() }
                IconBtn(R.drawable.ic_close, "Close", onClick = onClose)
            }
        }
        val go: @Composable (Modifier) -> Unit = { m -> Button(said, m, enabled = wrong == null, icon = if (wrong != null) null else if (startTime != null) R.drawable.ic_schedule else R.drawable.ic_event) { take() } }
        val month: @Composable (Modifier) -> Unit = { m -> MonthCloth(shown, least, today, row, m) { day = it.toEpochDay() } }
        val cords: @Composable (Dp, Modifier) -> Unit = { high, m -> ClockCloth(time, whole, high, m) { time = it } }
        if (beside) Row(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(end = 16.dp, bottom = 14.dp)) {
            month(Modifier.weight(1.12f))
            Column(Modifier.weight(1f).padding(top = if (low) 0.dp else 4.dp), Arrangement.spacedBy(if (low) 8.dp else 14.dp)) {
                head()
                if (startTime != null) cords(if (low) 140.dp else 216.dp, Modifier) else Say(named("EEEEdMMMM", shown), Type.headline, Modifier.padding(horizontal = 4.dp, vertical = 8.dp), Ui.c.text2)
                go(Modifier)
            }
        } else {
            head()
            if (both && !typing && !stacked) Tags(named("EEEdMMM", shown), minuteWords(c, time), part) { part = it }
            Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 10.dp), Arrangement.spacedBy(14.dp)) {
                val side = Modifier.padding(horizontal = 16.dp)
                if (typing) Typed(field, shown.takeIf { startDay != null }, time.takeIf { startTime != null }, whole, (t ?: time) >= 720, noDay, noTime, large, { i, x -> field = field.toMutableList().also { it[i] = x } }, { half = it }) { take() }
                else if (stacked) { month(Modifier); cords(if (page.height < 860.dp) 148.dp else 172.dp, side) }
                else if (both) Crossfade(part, animationSpec = if (Ui.still) snap() else tween(160), label = "part") { p -> if (p == 0) month(Modifier) else cords(monthHigh(row), side) }
                else if (startDay != null) month(Modifier) else cords(if (low) 150.dp else 230.dp, side)
            }
            go(Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        }
    }
}

/** The day and the time as two tags on a thread, where there is room for only one of them below. */
@Composable
private fun Tags(day: String, time: String, at: Int, onPick: (Int) -> Unit) {
    val c = Ui.c
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).drawBehind { drawLine(c.lineStrong, Offset(0f, 4.dp.toPx()), Offset(size.width, 4.dp.toPx()), 1.6.dp.toPx(), StrokeCap.Round) }.padding(top = 10.dp).selectableGroup(), Arrangement.spacedBy(10.dp)) {
        listOf("Day" to day, "Time" to time).forEachIndexed { i, (name, value) ->
            val on = i == at; val ink = if (on) c.onInk else c.text
            Column(
                Modifier.weight(1f).drawBehind { drawLine(c.lineStrong, Offset(size.width / 2, -6.dp.toPx()), Offset(size.width / 2, 7.dp.toPx()), 1.6.dp.toPx(), StrokeCap.Round) }.clip(Shape.m).background(if (on) c.ink else c.surface2)
                    .selectable(on, role = Role.Tab) { onPick(i) }.drawBehind { drawCircle(c.surface, 4.5.dp.toPx(), Offset(size.width / 2, 9.dp.toPx())); drawLine(c.lineStrong, Offset(size.width / 2, 0f), Offset(size.width / 2, 8.dp.toPx()), 1.6.dp.toPx()) }
                    .padding(start = 8.dp, end = 8.dp, top = 15.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Whole(name, Type.caption, color = if (on) c.onInk else c.text2)
                Whole(value, Type.titleSmall, color = ink, least = 0.5f)
            }
        }
    }
}

// ---- the month

private val HEAD = 48.dp
private val NAMES = 24.dp
private val EDGE = 10.dp // from the edge of the cloth to the first day
private val SIDE = 16.dp // from the edge of the sheet to the cloth
/** Always six weeks: the sheet never changes its height while months pass. */
private fun monthHigh(row: Dp) = HEAD + NAMES + row * 6 + 12.dp

/** Where the days of a month stand on the cloth. [lead]: empty places before the first. */
private class Weeks(density: Float, private val w: Float, private val row: Float, private val lead: Int) {
    private val edge = EDGE.value * density; private val top = (HEAD + NAMES).value * density
    val r = minOf((w - 2 * edge) / 7, row) / 2
    fun at(day: Int): Offset { val i = lead + day - 1; return Offset(edge + (i % 7 + 0.5f) * (w - 2 * edge) / 7, top + (i / 7 + 0.5f) * row) }
}

/** The months, one cloth after the other: swiped, or with the arrows. The one that comes swings in as if it hung from above. */
@Composable
private fun MonthCloth(chosen: LocalDate, least: LocalDate, today: LocalDate, row: Dp, modifier: Modifier, onDay: (LocalDate) -> Unit) = BoxWithConstraints(modifier.fillMaxWidth()) {
    val still = Ui.still; val scope = rememberCoroutineScope(); val dye = Ui.dye
    fun number(d: LocalDate) = d.year * 12 + d.monthValue - 1
    val from = rememberSaveable { number(minOf(least, today, chosen)) }
    val pages = number(Cal.LAST) - from + 1
    val pager = rememberPagerState((number(chosen) - from).coerceIn(0, pages - 1)) { pages }
    fun turn(by: Int) { val to = (pager.targetPage + by).coerceIn(0, pages - 1); scope.launch { if (still) pager.scrollToPage(to) else pager.animateScrollToPage(to, animationSpec = Motion.page()) } }
    val wide = maxWidth - SIDE * 2; val locale = LocalConfiguration.current.locales[0] // follows the phone's language while the sheet is open
    val say = remember(locale) { DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMMyyyy"), locale) }
    HorizontalPager(pager, Modifier.fillMaxWidth(), PaddingValues(horizontal = SIDE), pageSpacing = SIDE + 14.dp) { p ->
        val n = from + p
        Month(YearMonth.of(n / 12, n % 12 + 1), chosen, least, today, row, wide, say, Modifier.graphicsLayer {
            if (still) return@graphicsLayer
            val off = (p - pager.currentPage) - pager.currentPageOffsetFraction
            rotationZ = off * 7f; translationY = abs(off) * 18.dp.toPx(); transformOrigin = TransformOrigin(0.5f, -0.3f)
            translationX = off * size.height * 0.16f // its lower corner swings back by 1.3 heights times the sine of 7 degrees: at rest nothing of it looks in
        }, onDay)
    }
    // The arrows stay where they are while the cloths pass below them: one can go on touching.
    Row(Modifier.fillMaxWidth().padding(horizontal = SIDE + 2.dp).height(HEAD + 2.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        IconBtn(R.drawable.ic_chevron_right, "Earlier month", Modifier.graphicsLayer { rotationZ = 180f }, dye.onCloth, pager.targetPage > 0) { turn(-1) }
        IconBtn(R.drawable.ic_chevron_right, "Later month", tint = dye.onCloth, enabled = pager.targetPage < pages - 1) { turn(1) }
    }
}

@Composable
private fun Month(month: YearMonth, chosen: LocalDate, least: LocalDate, today: LocalDate, row: Dp, wide: Dp, say: DateTimeFormatter, modifier: Modifier, onDay: (LocalDate) -> Unit) {
    val dye = Ui.dye; val still = Ui.still; val here = LocalDensity.current
    val locale = LocalConfiguration.current.locales[0]
    val first = remember(locale) { WeekFields.of(locale).firstDayOfWeek }
    val lead = Math.floorMod(month.atDay(1).dayOfWeek.value - first.value, 7); val n = month.lengthOfMonth()
    val on = if (YearMonth.from(chosen) == month) chosen.dayOfMonth else 0
    val now = if (YearMonth.from(today) == month) today.dayOfMonth else 0
    val gone = ChronoUnit.DAYS.between(month.atDay(1), least).coerceIn(0L, n.toLong()).toInt() // so many days are over
    val names = remember(month, say) { (1..n).map { month.atDay(it).format(say) } }
    val pale = lerp(dye.cloth, dye.onCloth, 0.64f)
    val cell = (wide - EDGE * 2) / 7
    fun fits(size: TextUnit, a: Float, b: Float) = with(here) { minOf(size.toPx(), cell.toPx() * a, row.toPx() * b).toSp() } // large letters grow as far as the cloth has room
    val figure = Type.titleSmall.let { it.copy(fontSize = fits(it.fontSize, 0.52f, 0.54f), lineHeight = 1.1.em, fontFeatureSettings = "tnum") }
    val small = Type.labelSmall.let { it.copy(fontSize = with(here) { minOf(it.fontSize.toPx(), cell.toPx() * 0.36f, 17.dp.toPx()).toSp() }, lineHeight = 1.1.em, textAlign = TextAlign.Center) }

    Box(modifier.fillMaxWidth().height(monthHigh(row))) {
        Box(Modifier.matchParentSize().patch(dye) {
            val w = Weeks(density, size.width, row.toPx(), lead); val down = row.toPx() * 0.37f
            for (d in 1..n) {
                val o = w.at(d) + Offset(0f, down)
                if (d <= gone) for (s in 0..1) { val x = 2.6.dp.toPx(); val y = if (s == 0) x else -x; drawLine(pale, o - Offset(x, y), o + Offset(x, y), 1.4.dp.toPx(), StrokeCap.Round, alpha = 0.8f) } // over: crossed out with two stitches
                else if (d != now && d != on) drawLine(dye.onCloth, o - Offset(5.dp.toPx(), 0f), o + Offset(5.dp.toPx(), 0f), 2.dp.toPx(), StrokeCap.Round, alpha = 0.6f)
            }
            if (now > 0) drawCircle(dye.onCloth, w.r * 0.86f, w.at(now), style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.5.dp.toPx()))))
        })
        SewnOn(on, lead, row, dye, still)
        Column(Modifier.fillMaxWidth().padding(horizontal = EDGE).selectableGroup()) {
            Box(Modifier.fillMaxWidth().height(HEAD).padding(horizontal = 44.dp), Alignment.Center) {
                Whole(remember(month, locale) { named("LLLLyyyy", month.atDay(1)) }, Type.title.copy(textAlign = TextAlign.Center), Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite }, dye.onCloth)
            }
            Row(Modifier.fillMaxWidth().height(NAMES), verticalAlignment = Alignment.CenterVertically) {
                repeat(7) { k -> val x = first.plus(k.toLong()); Text(remember(x, locale) { weekday(x, locale) }, Modifier.weight(1f).clearAndSetSemantics { }, color = pale, style = small, maxLines = 1, softWrap = false) } // each day says its own name to a screen reader
            }
            repeat(6) { r -> Row(Modifier.fillMaxWidth().height(row)) { repeat(7) { k ->
                val d = r * 7 + k - lead + 1
                if (d !in 1..n) Spacer(Modifier.weight(1f)) else {
                    val color by animateColorAsState(if (d == on) dye.cloth else if (d <= gone) pale else dye.onCloth, if (still) snap() else tween(150), label = "figure")
                    Box(
                        Modifier.weight(1f).fillMaxHeight().clip(Shape.s).selectable(d == on, enabled = d > gone, role = Role.RadioButton) { onDay(month.atDay(d)) }.semantics(mergeDescendants = true) { contentDescription = if (d == now) "Today, ${names[d - 1]}" else names[d - 1] },
                        Alignment.Center,
                    ) { Text(String.format(locale, "%d", d), Modifier.clearAndSetSemantics { }, color = color, style = figure, maxLines = 1, softWrap = false) }
                }
            } } }
        }
    }
}

/** "Mon", or one letter in a language whose short names are long. */
private fun weekday(d: DayOfWeek, locale: java.util.Locale) = d.getDisplayName(TextStyle.SHORT_STANDALONE, locale).takeIf { it.length <= 4 } ?: d.getDisplayName(TextStyle.NARROW_STANDALONE, locale)

/** The button on the chosen day. It goes from one day to the next on its thread, which is pulled in behind it; in another month it is sewn on anew. */
@Composable
private fun SewnOn(day: Int, lead: Int, row: Dp, dye: Dye, still: Boolean) {
    val was = remember { arrayOfNulls<Offset>(1) } // where it was drawn last
    val from = remember(day) { was[0] }
    val run = remember(day) { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(run) { run.animateTo(1f, tween(480, easing = LinearEasing)) }
    Canvas(Modifier.fillMaxWidth().height(monthHigh(row)).graphicsLayer { }) {
        if (day <= 0) { was[0] = null; return@Canvas }
        val w = Weeks(density, size.width, row.toPx(), lead); val to = w.at(day); val r = w.r * 0.84f; val u = run.value
        if (from == null || u >= 1f) { button(to, r * if (u >= 1f) 1f else springy(u * 1.2f), dye); was[0] = to; return@Canvas }
        val head = mid(from, to, springy(u * 1.5f)); val tail = mid(from, to, gentle((u - 0.2f) / 0.6f)); val far = (head - tail).getDistance()
        if (far > 2f) cord(Path().apply { moveTo(tail.x, tail.y); quadraticTo((tail.x + head.x) / 2, (tail.y + head.y) / 2 + minOf(far * 0.22f, 26.dp.toPx()), head.x, head.y) }, dye.onCloth, 4.dp.toPx())
        button(head, r, dye); was[0] = head
    }
}

private fun DrawScope.button(at: Offset, r: Float, dye: Dye) {
    if (r < 1f) return
    drawCircle(Color.Black, r, at + Offset(1.dp.toPx(), 2.5.dp.toPx()), alpha = 0.24f)
    drawCircle(dye.onCloth, r, at)
    if (r > 6.dp.toPx()) drawCircle(dye.cloth, r - 2.8.dp.toPx(), at, alpha = 0.6f, style = Stroke(1.3.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.4.dp.toPx(), 3.4.dp.toPx()))))
}

/** A piece of woven cloth with a stitched edge and its shadow. It is sewn once, in a layer of its own; what moves lies in others above it. */
@Composable
private fun Modifier.patch(dye: Dye, marks: DrawScope.() -> Unit): Modifier = graphicsLayer { }
    .drawBehind { shade(Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(22.dp.toPx()))) }, 7.dp.toPx()) }
    .clip(RoundedCornerShape(22.dp)).cloth(dye.cloth).drawBehind {
        val e = 5.dp.toPx()
        drawRoundRect(dye.onCloth, Offset(e, e), Size(size.width - 2 * e, size.height - 2 * e), CornerRadius(17.dp.toPx()), Stroke(1.4.dp.toPx(), cap = StrokeCap.Round, pathEffect = seam()), 0.5f)
        marks()
    }

// ---- the clock

private val STEP = 36.dp // from one hour or minute to the next
private val HANGS = 20.dp // where the cord hangs in its half

/** The hour and the minute, each on a cord that runs through a knot. On a phone that counts twelve hours the hour says which half of the day it means. */
@Composable
private fun ClockCloth(minutes: Int, whole: Boolean, high: Dp, modifier: Modifier, onMinutes: (Int) -> Unit) {
    val dye = Ui.dye; val now by rememberUpdatedState(minutes); val locale = LocalConfiguration.current.locales[0]
    val hours = remember(whole, locale) {
        val halves = java.text.DateFormatSymbols.getInstance(locale).amPmStrings
        List(24) { h -> if (whole) AnnotatedString(String.format(locale, "%02d", h)) else buildAnnotatedString { append(String.format(locale, "%d", (h + 11) % 12 + 1)); withStyle(SpanStyle(fontSize = 0.44.em)) { append(" ${halves[h / 12]}") } } }
    }
    val sixty = remember(locale) { List(60) { AnnotatedString(String.format(locale, "%02d", it)) } }
    Box(modifier.fillMaxWidth().height(high)) {
        Box(Modifier.matchParentSize().patch(dye) {
            val m = size.height / 2; val half = 26.dp.toPx() // a darker band across: what stands on it counts
            drawRect(Color.Black, Offset(0f, m - half), Size(size.width, 2 * half), alpha = 0.16f)
            for (s in listOf(-1f, 1f)) drawLine(dye.onCloth, Offset(12.dp.toPx(), m + s * half), Offset(size.width - 12.dp.toPx(), m + s * half), 1.4.dp.toPx(), StrokeCap.Round, seam(), 0.6f)
        })
        Row(Modifier.matchParentSize().padding(horizontal = 12.dp, vertical = 6.dp)) {
            Cord("Hour", minutes / 60, hours, listOf("One hour later" to 1, "One hour earlier" to -1), dye, Modifier.weight(1f)) { onMinutes(it * 60 + now % 60) }
            Cord("Minute", minutes % 60, sixty, listOf("One minute later" to 1, "One minute earlier" to -1, "Ten minutes later" to 10, "Ten minutes earlier" to -10), dye, Modifier.weight(1f)) { onMinutes(now / 60 * 60 + it) }
        }
    }
}

/** One cord. After the last word comes the first again, so that it can be pulled without end; a touch beside the knot brings what was touched. */
@Composable
private fun Cord(name: String, start: Int, words: List<AnnotatedString>, ways: List<Pair<String, Int>>, dye: Dye, modifier: Modifier, onValue: (Int) -> Unit) {
    val n = words.size; val scope = rememberCoroutineScope(); val still = Ui.still; val tap = haptics(); val pluck = rememberPluck()
    val step = with(LocalDensity.current) { STEP.toPx() }
    val reel = remember { Animatable(start.toFloat()) }
    val here by remember(n) { derivedStateOf { Math.floorMod(reel.value.roundToInt(), n) } }
    val tell by rememberUpdatedState(onValue)
    LaunchedEffect(reel, n) { var last = start; snapshotFlow { here }.collect { if (it != last) { last = it; tap.play(Tap.PICK); tell(it) } } }
    val runs = remember { exponentialDecay<Float>(1.1f, 0.5f) }
    fun go(to: Int) { scope.launch { if (still) reel.snapTo(to.toFloat()) else reel.animateTo(to.toFloat(), Motion.soft()) } }
    /** The shorter way round to the word [to]. */
    fun turn(to: Int) { val at = reel.targetValue.roundToInt(); go(at + Math.floorMod(to - at + n / 2, n) - n / 2) }
    val style = Type.number; val measure = rememberTextMeasurer(0); val density = LocalDensity.current
    val laid = remember(style, words, density) { arrayOfNulls<TextLayoutResult>(n) } // each word is set once
    Canvas(
        modifier.fillMaxHeight().draggable(
            rememberDraggableState { d -> scope.launch { reel.snapTo(reel.value - d / step) } }, Orientation.Vertical, startDragImmediately = reel.isRunning, onDragStarted = { reel.stop() }, // a touch holds a running cord
            onDragStopped = { v -> scope.launch { reel.animateDecay(-v / step, runs); reel.animateTo(reel.value.roundToInt().toFloat(), Motion.soft()); if (!still) pluck.go() } },
        ).pointerInput(n) { detectTapGestures { o -> go((reel.value + (o.y - size.height / 2f) / step).roundToInt()) } }
            .semantics {
                contentDescription = name; stateDescription = words[here].text
                progressBarRangeInfo = ProgressBarRangeInfo(here.toFloat(), 0f..(n - 1f), n - 2)
                setProgress { turn(it.roundToInt().coerceIn(0, n - 1)); true }
                customActions = ways.map { (w, by) -> CustomAccessibilityAction(w) { go(reel.targetValue.roundToInt() + by); true } }
            },
    ) {
        val x = HANGS.toPx(); val m = size.height / 2; val v = reel.value; val left = x + 26.dp.toPx()
        thread(Offset(x, 0f), Offset(x, size.height), dye.onCloth, 4.dp.toPx(), pluck, 5.dp.toPx())
        for (i in floor(v - m / step).toInt()..ceil(v + m / step).toInt()) {
            val y = m + (i - v) * step; val near = 1f - abs(y - m) / m
            if (near <= 0f) continue
            val a = gentle(near * 1.7f); val k = Math.floorMod(i, n)
            drawLine(dye.onCloth, Offset(x, y), Offset(x + 13.dp.toPx(), y), 2.dp.toPx(), StrokeCap.Round, alpha = 0.75f * a)
            val l = laid[k] ?: measure.measure(words[k], style, maxLines = 1, softWrap = false).also { laid[k] = it }
            val fit = minOf(1f, (size.width - left) / l.size.width, 50.dp.toPx() / l.size.height); val s = fit * mid(0.52f, 1f, gentle(1f - abs(i - v)))
            withTransform({ scale(s, s, Offset(left, y)) }) { drawText(l, dye.onCloth, Offset(left, y - l.size.height / 2f), a * mid(0.8f, 1f, gentle(1f - abs(i - v)))) }
        }
        drawCircle(Color.Black, 12.dp.toPx(), Offset(x + 1.dp.toPx(), m + 2.5.dp.toPx()), alpha = 0.24f)
        drawCircle(dye.onCloth, 12.dp.toPx(), Offset(x, m)); drawCircle(dye.cloth, 7.dp.toPx(), Offset(x, m), style = Stroke(1.6.dp.toPx())); drawCircle(dye.cloth, 2.6.dp.toPx(), Offset(x, m))
    }
}

// ---- typing it

/** The same with the keyboard: day, month and year in the order of this phone. What stays empty stays as it is; the grey figures say what that is. */
@Composable
private fun Typed(field: List<String>, day: LocalDate?, time: Int?, whole: Boolean, afternoon: Boolean, noDay: Boolean, noTime: Boolean, large: Boolean, onField: (Int, String) -> Unit, onHalf: (Boolean) -> Unit, onDone: () -> Unit) = Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
    val c = LocalContext.current; val focus = remember { FocusRequester() }; val locale = LocalConfiguration.current.locales[0]
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val order = remember(locale) { runCatching { DateFormat.getDateFormatOrder(c).map { when (it) { 'd' -> 0; 'M' -> 1; else -> 2 } } }.getOrNull()?.takeIf { it.sorted() == listOf(0, 1, 2) } ?: listOf(0, 1, 2) }
    val last = if (time != null) 4 else order.last(); val begins = if (day != null) order.first() else 3
    @Composable fun part(i: Int, name: String, hint: String, most: Int, modifier: Modifier, bad: Boolean) = Field(
        field[i], { x -> onField(i, x.filter(Char::isDigit).take(most)) }, name, if (i == begins) modifier.focusRequester(focus) else modifier, hint, bad = bad,
        keyboard = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = if (i == last) ImeAction.Done else ImeAction.Next), actions = KeyboardActions(onDone = { onDone() }),
    )
    if (day != null) {
        @Composable fun one(i: Int, modifier: Modifier) = when (i) {
            0 -> part(0, "Day", String.format(locale, "%d", day.dayOfMonth), 2, modifier, noDay)
            1 -> part(1, "Month", String.format(locale, "%d", day.monthValue), 2, modifier, noDay)
            else -> part(2, "Year", String.format(locale, "%d", day.year), 4, modifier, noDay)
        }
        // With large letters four figures need more than a third of a small phone.
        if (large) { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { order.filter { it != 2 }.forEach { one(it, Modifier.weight(1f)) } }; one(2, Modifier) }
        else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { order.forEach { one(it, Modifier.weight(if (it == 2) 1.3f else 1f)) } }
    }
    if (time != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            part(3, "Hour", String.format(locale, if (whole) "%02d" else "%d", if (whole) time / 60 else (time / 60 + 11) % 12 + 1), 2, Modifier.weight(1f), noTime)
            part(4, "Minute", String.format(locale, "%02d", time % 60), 2, Modifier.weight(1f), noTime)
        }
        if (!whole) Segment(java.text.DateFormatSymbols.getInstance(locale).amPmStrings.toList(), if (afternoon) 1 else 0) { onHalf(it == 1) }
    }
    Say(if (noDay) "There is no such day." else if (noTime) "There is no such time." else "What you leave empty stays as it is.", Type.caption, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, if (noDay || noTime) Ui.c.danger else Ui.c.text2)
}
