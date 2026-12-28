package app.relay.ui

import androidx.compose.animation.core.tween
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import app.relay.R
import app.relay.core.FileKind
import app.relay.core.LaterItem
import app.relay.work.Timers
import java.util.Calendar

private const val DAYS = 30

/** Days and minutes as the wall clock counts them: a day of 23 or 25 hours, when the clocks change, is a day like every other. */
internal object Days {
    fun start(now: Long = System.currentTimeMillis()): Calendar = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }

    /** The moment so many minutes on the clock after the day [today] began; more than 1440 is a later day. */
    fun at(today: Calendar, minutes: Int): Long = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, Math.floorDiv(minutes, 1440)); set(Calendar.HOUR_OF_DAY, Math.floorMod(minutes, 1440) / 60); set(Calendar.MINUTE, Math.floorMod(minutes, 1440) % 60) }.timeInMillis

    fun between(from: Long, to: Long): Int = Math.round((to - from) / 86_400_000.0).toInt()
}

/**
 * Chooses a time by pulling a thread through a knot: one step is a quarter of an hour, and the next day follows the last hour.
 * The exact minute can be typed. Times are the phone's own clock.
 */
@Composable
fun TimeSheet(title: String, note: String? = null, verb: String = "Send", onClose: () -> Unit, onTime: (Long) -> Unit) = Sheet(onClose, own = true) {
    val a = LocalActs.current
    val c = LocalContext.current
    val tap = haptics()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    // Open over midnight: "today" moves on, and the time chosen stays the same time.
    val tick = rememberNow(30_000) / 60_000
    val date = remember(tick) { Calendar.getInstance().run { get(Calendar.YEAR) * 1000 + get(Calendar.DAY_OF_YEAR) } }
    val today = remember(date) { Days.start() }
    fun at(minutes: Int) = Days.at(today, minutes)
    val clockNow = remember(tick) { Calendar.getInstance().run { get(Calendar.HOUR_OF_DAY) * 60 + get(Calendar.MINUTE) } }
    val first = (clockNow + 5 + 14) / 15 * 15
    val last = first + DAYS * 1440
    val reel = remember { Animatable(1440f + 8 * 60) }
    var was by remember { mutableStateOf(today.timeInMillis) }
    LaunchedEffect(first, today) {
        val days = Days.between(was, today.timeInMillis)
        if (days != 0) { was = today.timeInMillis; reel.updateBounds(null, null); reel.snapTo(reel.value - days * 1440) }
        reel.updateBounds(first.toFloat(), last.toFloat())
    }
    val chosen = Math.round(reel.value / 15) * 15
    val dayOf = Math.floorDiv(chosen, 1440)
    LaunchedEffect(chosen) { if (reel.isRunning || reel.value != 1440f + 8 * 60) tap.play(Tap.PICK) }
    fun go(minutes: Int) { scope.launch { reel.animateTo(minutes.toFloat().coerceIn(first.toFloat(), last.toFloat()), Motion.page()) } }
    fun take(t: Long) { if (t <= System.currentTimeMillis()) a.say("Choose a time that is still to come.") else { onClose(); onTime(t) } }
    var typing by rememberSaveable { mutableStateOf(false) }
    fun type() { typing = true }
    val time = clock(c, at(chosen))

    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) { Say(title, Type.headline, Modifier.weight(1f).semantics { heading() }); IconBtn(R.drawable.ic_close, "Close", onClick = onClose) }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), Arrangement.spacedBy(8.dp)) {
            Chip("In 1 hour") { take(System.currentTimeMillis() + 3_600_000) }
            if (clockNow < 19 * 60) Chip("This evening", chosen == 20 * 60) { go(20 * 60) }
            Chip("Tomorrow ${clock(c, at(1440 + 480))}", chosen == 1440 + 480) { go(1440 + 480) }
            val saturday = Math.floorMod(Calendar.SATURDAY - today.get(Calendar.DAY_OF_WEEK), 7).let { if (it < 2) it + 7 else it } * 1440 + 540
            Chip("${android.text.format.DateFormat.format("EEE", at(saturday))} ${clock(c, at(saturday))}", chosen == saturday) { go(saturday) }
        }
        val days = rememberLazyListState()
        LaunchedEffect(dayOf) { if (days.layoutInfo.visibleItemsInfo.none { it.index == dayOf && it.offset >= 0 && it.offset + it.size <= days.layoutInfo.viewportEndOffset }) days.animateScrollToItem((dayOf - 1).coerceAtLeast(0)) }
        LazyRow(Modifier.fillMaxWidth().padding(top = 6.dp).selectableGroup(), days, PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(DAYS + 1) { d ->
                val on = d == dayOf
                val name = if (d == 0) "Today" else android.text.format.DateFormat.format("EEE", at(d * 1440)).toString()
                Column(
                    Modifier.widthIn(min = 58.dp).clip(Shape.m).background(if (on) Ui.c.ink else Ui.c.surface2).selectable(on, role = Role.RadioButton) { go(d * 1440 + Math.floorMod(chosen, 1440)) }.semantics(mergeDescendants = true) { contentDescription = day(at(d * 1440)) }.padding(horizontal = 8.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(name, Modifier.clearAndSetSemantics { }, color = if (on) Ui.c.onInk else Ui.c.text2, style = Type.labelSmall)
                    Text(android.text.format.DateFormat.format("d", at(d * 1440)).toString(), Modifier.clearAndSetSemantics { }, color = if (on) Ui.c.onInk else Ui.c.text, style = Type.day.copy(fontSize = 21.sp, lineHeight = 26.sp))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(worded(at(chosen), "EEEEdMMMM").uppercase(), color = Ui.c.text2, style = Type.labelSmall.copy(letterSpacing = 0.4.sp))
                val big = time.takeWhile { it.isDigit() || it in ":." }
                Row(Modifier.clip(Shape.m).clickable(onClickLabel = "Type a time") { type() }.semantics(mergeDescendants = true) { contentDescription = time }, Arrangement.spacedBy(6.dp)) {
                    Text(big, Modifier.alignByBaseline().clearAndSetSemantics { }, style = Type.numeral, maxLines = 1, softWrap = false)
                    if (time.length > big.length) Text(time.removePrefix(big).trim(), Modifier.alignByBaseline().clearAndSetSemantics { }, color = Ui.c.text2, style = Type.titleSmall)
                }
                Say("Pull the thread, or", Type.caption, color = Ui.c.text2)
                Button("Type a time", Modifier.padding(top = 6.dp), kind = Btn.OUTLINE, small = true, icon = R.drawable.ic_edit) { type() }
            }
            val step = with(density) { 1.dp.toPx() } // one minute for each dp
            val decay = remember(density) { splineBasedDecay<Float>(density) }
            val c2 = Ui.c
            val measure = rememberTextMeasurer()
            val label = Type.meta
            Canvas(
                Modifier.size(118.dp, 220.dp).draggable(rememberDraggableState { d -> scope.launch { reel.snapTo(reel.value - d / step) } }, Orientation.Vertical, onDragStopped = { v -> scope.launch { reel.animateDecay(-v / step, decay); reel.animateTo(Math.round(reel.value / 15) * 15f, Motion.soft()) } })
                    .semantics {
                        contentDescription = "Time"; stateDescription = "${day(at(chosen))}, $time"
                        progressBarRangeInfo = ProgressBarRangeInfo(chosen.toFloat(), first.toFloat()..last.toFloat())
                        setProgress { go(Math.round(it)); true }
                        customActions = listOf(CustomAccessibilityAction("A quarter of an hour later") { go(chosen + 15); true }, CustomAccessibilityAction("A quarter of an hour earlier") { go(chosen - 15); true })
                    },
            ) {
                val x = 54.dp.toPx(); val mid = size.height / 2
                val open = mid - label.lineHeight.toPx() * 0.6f // no hour lies over the days above, not even half a line of it
                fun fade(y: Float) = ((1f - kotlin.math.abs(y - mid) / open) * 1.4f).coerceIn(0f, 1f)
                drawLine(Brush.verticalGradient(0f to Color.Transparent, 0.2f to c2.ink, 0.8f to c2.ink, 1f to Color.Transparent), Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
                val from = Math.floorDiv((reel.value - mid / step).toInt(), 15) * 15
                var m = from
                while (m <= reel.value + mid / step) {
                    val y = mid + (m - reel.value) * step
                    if (m in first..last) {
                        val hour = m % 60 == 0
                        drawLine((if (hour) c2.text else c2.lineStrong).copy(alpha = fade(y)), Offset(x - (if (hour) 18 else 10).dp.toPx(), y), Offset(x, y), 1.4.dp.toPx(), StrokeCap.Round)
                        if (hour && kotlin.math.abs(y - mid) > 16.dp.toPx()) { val t = measure.measure(clock(c, at(m)), label); drawText(t, c2.text2.copy(alpha = fade(y)), Offset(x + 10.dp.toPx(), y - t.size.height / 2)) }
                    }
                    m += 15
                }
                knot(Offset(x, mid), c2.ink, c2.surface, 12.dp.toPx(), ring = 4.dp.toPx())
                drawCircle(c2.onInk, 3.dp.toPx(), Offset(x, mid))
            }
        }
        if (note != null) Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth().clip(Shape.m).background(Ui.c.surface2).padding(14.dp), Arrangement.spacedBy(12.dp)) { Glyph(R.drawable.ic_phone, size = 20.dp, tint = Ui.c.text2); Say(note, Type.bodySmall, color = Ui.c.text2) }
        val spoken = when (dayOf) { 0 -> "today"; 1 -> "tomorrow"; else -> day(at(chosen)) }
        Button("$verb $spoken at $time", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), icon = R.drawable.ic_schedule) { take(at(chosen)) }
    }
    if (typing) WhenSheet(title, at(chosen), { typing = false }, verb, typed = true) { take(it) } // to the minute, and as far ahead as one likes
}

const val WAITS_HERE = "It goes from this phone. If the phone is off then, it goes once the phone is back on; after 12 hours it waits for your word."

/** Where the conversation stands: above it what was said, below it what will be. */
@Composable
fun NowLine() {
    val c = LocalContext.current
    val now = rememberNow(20_000)
    val dye = Ui.dye; val line = Ui.c.lineStrong
    Box(Modifier.fillMaxWidth().height(34.dp).drawBehind {
        val y = size.height / 2; val x = 10.dp.toPx()
        drawLine(line, Offset(x, y), Offset(size.width - 14.dp.toPx(), y), 1.dp.toPx())
        drawCircle(dye.ground, 8.dp.toPx(), Offset(x, y)); drawCircle(dye.solid, 6.75.dp.toPx(), Offset(x, y), style = Stroke(2.5.dp.toPx())); drawCircle(dye.solid, 3.dp.toPx(), Offset(x, y))
    }, Alignment.Center) { Text("NOW \u00b7 ${clock(c, LocalActs.current.wall(now))}", Modifier.background(dye.ground).padding(horizontal = 10.dp), color = Ui.c.text2, style = Type.labelSmall.copy(letterSpacing = 0.4.sp)) }
}

/** A message that is written but not sent: only an outline, on the thread that is still to come. */
@Composable
fun LaterBubble(x: LaterItem, onClick: () -> Unit) {
    val a = LocalActs.current
    val c = LocalContext.current
    val dye = Ui.dye; val line = Ui.c.lineStrong
    val bad = x.later.failed.isNotEmpty()
    val color = if (bad) Ui.c.danger else Ui.c.text2
    Column(Modifier.fillMaxWidth().drawBehind {
        val o = Offset(10.dp.toPx(), 18.dp.toPx())
        drawCircle(dye.ground, 9.dp.toPx(), o); drawCircle(dye.solid, 7.dp.toPx(), o, style = Stroke(1.8.dp.toPx()))
        drawLine(dye.solid, o, Offset(o.x, o.y - 4.dp.toPx()), 1.6.dp.toPx(), StrokeCap.Round); drawLine(dye.solid, o, Offset(o.x + 3.dp.toPx(), o.y), 1.6.dp.toPx(), StrokeCap.Round)
    }.padding(start = 48.dp, end = 14.dp, top = 8.dp, bottom = 4.dp), Arrangement.spacedBy(4.dp), Alignment.End) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(if (bad) R.drawable.ic_error else R.drawable.ic_schedule, size = 14.dp, tint = color)
            Say(if (bad) "Did not go out" else "Sends ${dayAndTimeIn(c, a.wall(x.later.at))}", Type.labelSmall, color = color)
        }
        val shape = RoundedCornerShape(20.dp, Shape.tie, 20.dp, 20.dp)
        Row(Modifier.widthIn(max = 480.dp).clip(shape).clickable(onClickLabel = "Change or send now", onClick = onClick).dashed(if (bad) Ui.c.danger else line, 20.dp).padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            x.files.firstOrNull()?.let { f -> Glyph(when (f.kind) { FileKind.IMAGE, FileKind.VIDEO, FileKind.STICKER -> R.drawable.ic_image; FileKind.VOICE, FileKind.AUDIO -> R.drawable.ic_mic; else -> R.drawable.ic_description }, size = 18.dp, tint = Ui.c.text2) }
            Say(waits(x), Type.bubble, lines = 6)
        }
    }
}

fun Modifier.dashed(color: Color, round: androidx.compose.ui.unit.Dp) = drawBehind {
    val w = 1.6.dp.toPx()
    drawRoundRect(color, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius(round.toPx()), Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))))
}

@Composable
fun MoreLater(n: Int, onClick: () -> Unit) = Box(Modifier.fillMaxWidth().padding(end = 14.dp), Alignment.CenterEnd) { Button("$n more to send later", kind = Btn.TEXT, small = true, onClick = onClick) }

/** What waits, in one line. */
fun waits(x: LaterItem): String = x.later.body.replace('\n', ' ').ifBlank {
    val n = x.files.size
    when (x.files.firstOrNull()?.kind) { FileKind.IMAGE -> if (n == 1) "Photo" else "$n photos"; FileKind.VIDEO -> "Video"; FileKind.VOICE -> "Voice message"; FileKind.AUDIO -> "Audio"; FileKind.STICKER -> "Sticker"; else -> if (n < 2) "Document" else "$n files" }
}

private fun trouble(why: String) = when (why) {
    "late" -> "The phone was off or offline at that time. Nothing was sent."
    app.relay.core.Chats.OFFLINE -> "Waiting for a connection. It goes once the phone is online, up to 12 hours late."
    "not_connected" -> "You are not connected with this person any more."
    "left" -> "You are no longer in this group."
    else -> "It could not be sent."
}

/** Shown above the keyboard while something in this chat waits for its time. */
@Composable
fun WaitingStrip(chat: String) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val all by remember(chat) { a.dao.laterFlow(chat) }.collectAsStateWithLifecycle(emptyList())
    if (all.isEmpty()) return
    val stuck = all.count { it.later.failed.isNotEmpty() }
    val next = all.filter { it.later.failed.isEmpty() }.minOfOrNull { it.later.at }
    Row(
        Modifier.fillMaxWidth().background(Ui.c.surface2).clickable(onClickLabel = "Show") { nav.go(Page.Waiting(chat)) }.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Glyph(if (stuck > 0) R.drawable.ic_error else R.drawable.ic_schedule, size = 20.dp, tint = if (stuck > 0) Ui.c.danger else Ui.c.text2)
        Say(if (stuck > 0) "${plural(stuck, "scheduled message")} did not go out" else "${plural(all.size, "message")} scheduled, next ${dayAndTimeIn(c, a.wall(next ?: 0))}", Type.bodySmall, Modifier.weight(1f), if (stuck > 0) Ui.c.danger else Ui.c.text2, 1)
        Glyph(R.drawable.ic_chevron_right, size = 20.dp, tint = Ui.c.text3)
    }
}

/** Everything that waits for its time: in one chat, or in all of them. */
@Composable
fun WaitingPage(chat: String?) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val (access, _) = rememberAccess()
    val all by remember(chat) { a.dao.laterFlow(chat) }.collectAsStateWithLifecycle(null)
    val names = titles()
    // Which message and which sheet are open stays through the lock; the message is read again from the list.
    var opened by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var part by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    fun close() { opened = null; part = "" }
    // No clock ticks here: the time is told anew once a minute, and when the page comes back.
    var now by remember { mutableLongStateOf(a.engine.now()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000L - a.engine.now() % 60_000L); now = a.engine.now() } }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_START) { now = a.engine.now() }
    // What goes out while the page is open leaves before one's eyes; what the person deletes is gone at once.
    val still = Ui.still
    val seen = remember(chat) { arrayOf<List<LaterItem>?>(null) }; val gone = remember(chat) { mutableStateListOf<Gone>() }; val dropped = remember { HashSet<String>() }
    all?.let { l -> if (seen[0] !== l) { if (!still) seen[0]?.forEach { o -> val g = o.later.guid; if (g !in dropped && l.none { it.later.guid == g } && gone.none { it.x.later.guid == g }) gone += Gone(o) }; seen[0] = l } }
    Hall("Scheduled messages", R.drawable.ic_schedule, Ui.c.dyes[3], { nav.back() }) {
        val list = all
        if (list == null) Box(Modifier.padding(top = HEM_ROOM)) { Skeleton() }
        else if (list.isEmpty() && gone.isEmpty()) Empty("Nothing waiting", "Hold the send button in any chat to choose a time.", Modifier.padding(top = HEM_ROOM), scene = Bare.CLOCK)
        else {
            @Composable fun said() = Say("${list.size} waiting. They go from this phone. If it is off then, they go once it is back on; after 12 hours they wait for your word.", Type.bodySmall, Modifier.padding(start = 44.dp, top = 6.dp, end = 20.dp, bottom = 4.dp), Ui.c.text2)
            @Composable fun late() = Box(Modifier.padding(start = 44.dp, end = 20.dp)) { PermissionRow(R.drawable.ic_alarm, "Exact times", "Without this Android may send scheduled messages some minutes late.", false, false) { access.askExact() } }
            val ink = Ui.c.ink; val ground = Ui.c.bg
            val rows = androidx.compose.foundation.lazy.rememberLazyListState(); val line = lineHigh(Type.titleSmall)
            val shown = if (gone.isEmpty()) list else (list + gone.map { it.x }.filter { o -> list.none { it.later.guid == o.later.guid } }).sortedBy { it.later.at }
            val next = list.firstOrNull { it.later.failed.isEmpty() && it.later.at > now }?.later?.guid
            // When one above has left, the others move up. The end of the thread goes with them where it was in sight; otherwise it waits until they stand: it is at its new place at once, and would lie over them.
            val many = remember { intArrayOf(0) }; val ended = remember { floatArrayOf(-1f) }; val up = tween<androidx.compose.ui.unit.IntOffset>(UP, easing = Film.glide)
            val inSight = remember(shown.size) { androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { rows.layoutInfo.visibleItemsInfo.any { it.key == "end" } } }
            val after = remember(shown.size) { Animatable(if (shown.size < many[0] && !still) 0f else 1f).also { many[0] = shown.size } }
            LaunchedEffect(after) { if (after.value < 1f) after.animateTo(1f, if (inSight) tween(UP, easing = Film.glide) else tween(200, delayMillis = UP)) }
            LazyColumn(Modifier.weight(1f).drawBehind {
                val top = rows.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "now" }?.let { it.offset - rows.layoutInfo.viewportStartOffset + line.toPx() / 2 }
                val x = 22.dp.toPx(); val last = rows.layoutInfo.visibleItemsInfo.lastOrNull(); val goal = if (last?.key == "end") minOf(size.height, last.offset - rows.layoutInfo.viewportStartOffset + last.size - 9.dp.toPx()) else size.height // the thread ends where nothing follows
                val end = if (after.value < 1f && ended[0] >= 0f) ended[0] + (goal - ended[0]) * after.value else goal; if (after.value >= 1f) ended[0] = goal
                thread(Offset(x, top ?: 0f), Offset(x, end), ink, 2.4.dp.toPx(), effect = future())
                // Up to one that has just gone out, the time has come: that piece is whole.
                for (g in gone) rows.layoutInfo.visibleItemsInfo.firstOrNull { it.key == g.x.later.guid }?.let { val to = it.offset - rows.layoutInfo.viewportStartOffset + 44.dp.toPx(); val from = top ?: 0f; thread(Offset(x, from), Offset(x, from + (to - from) * (g.u.value * 1.6f).coerceAtMost(1f)), ink, 3.4.dp.toPx()) }
                if (top != null) knot(Offset(x, top), ink, ground, 7.dp.toPx())
                if (last?.key == "end" && (end < size.height || after.value >= 1f)) knot(Offset(x, end), ink, ground, 5.dp.toPx())
            }, rows, contentPadding = PaddingValues(top = HEM_ROOM, bottom = 32.dp)) {
                item("now") { Row(Modifier.padding(start = 44.dp, end = 20.dp).semantics(mergeDescendants = true) { }, Arrangement.spacedBy(8.dp)) { Say("Now", Type.titleSmall, Modifier.alignByBaseline()); Say(clock(c, a.wall(now)), Type.bodySmall, Modifier.alignByBaseline(), Ui.c.text2) } }
                item("said") { Column { said(); if (!Timers.exact(c)) late() } }
                shown.groupBy { day(a.wall(it.later.at)) }.forEach { (d, all) ->
                    item("day/$d") { Text(d.uppercase(), Modifier.animateItem(placementSpec = up).padding(start = 44.dp, top = 16.dp, bottom = 4.dp), color = Ui.c.text2, style = Type.labelSmall.copy(letterSpacing = 0.5.sp)) }
                    items(all, { it.later.guid }) { x ->
                        val g = gone.firstOrNull { it.x.later.guid == x.later.guid }
                        if (g != null) LaunchedEffect(g) { g.u.animateTo(1f, androidx.compose.animation.core.tween(460, easing = Film.glide)); gone.remove(g) }
                        Box(Modifier.animateItem(placementSpec = up).graphicsLayer { if (g != null) { val u = ((g.u.value - 0.35f) / 0.65f).coerceIn(0f, 1f); translationX = size.width * u; alpha = 1f - 0.6f * u } }) { Tied(x, if (x.later.guid == next) soon(x.later.at - now) else null, names[x.later.chat].orEmpty(), { a.run { chats.sendLaterNow(x.later.guid) } }, { opened = x.later.guid; part = "time" }) { what -> if (what == "chat") nav.talk(x.later.chat) else { opened = x.later.guid; part = what } } } }
                }
                item("end") {
                    Text("NOTHING AFTER THIS", Modifier.animateItem(placementSpec = up).graphicsLayer { alpha = if (inSight) 1f else after.value }.padding(start = 44.dp, top = 20.dp), color = Ui.c.text3, style = Type.labelSmall.copy(letterSpacing = 0.5.sp))
                }
            }
        }
    }
    val x = all?.firstOrNull { it.later.guid == opened } ?: return
    val guid = x.later.guid
    when (part) {
        "time" -> TimeSheet("Send later", WAITS_HERE, "Send", { close() }) { t -> close(); a.run { chats.reschedule(guid, due(t)); say("It goes out ${dayAndTimeIn(c, t)}.") } }
        "text" -> RewriteSheet(guid, x.later.body, x.files.isEmpty(), { close() }) { t -> close(); a.run { chats.rewriteLater(guid, t) } }
        "drop" -> Ask("Delete this scheduled message?", "It will not be sent. This cannot be undone.", "Delete", onNo = { close() }) { close(); dropped += guid; a.run { chats.cancelLater(guid) } }
        else -> close()
    }
}

/** So long the rows take to move up into the room of one that has left. */
private const val UP = 420

/** One that has just gone out, and how far it has left the page. */
@androidx.compose.runtime.Stable
private class Gone(val x: LaterItem) { val u = Animatable(0f) }

/** How long it still takes, as people say it. */
internal fun soon(ms: Long): String {
    val m = ((ms + 30_000) / 60_000).toInt()
    return if (m < 1) "in less than a minute" else if (m < 60) "in ${plural(m, "minute")}" else if (m < 24 * 60) "in about ${plural((m + 30) / 60, "hour")}" else "in ${plural((m + 720) / 1_440, "day")}"
}

/** One waiting message, tied to the thread at its time. [soon]: how long until then, for the one that goes next. */
@Composable
private fun Tied(x: LaterItem, soon: String?, name: String, onNow: () -> Unit, onTime: () -> Unit, onMore: (String) -> Unit) = Dyed(x.later.chat) {
    val a = LocalActs.current
    val c = LocalContext.current
    val ink = Ui.c.ink; val bg = Ui.c.bg
    val bad = x.later.failed.isNotEmpty()
    Column(
        Modifier.fillMaxWidth().drawBehind {
            val y = 44.dp.toPx(); val at = Offset(22.dp.toPx(), y)
            drawLine(ink, at, Offset(45.dp.toPx(), y), 2.dp.toPx(), StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 5.dp.toPx())))
            knot(at, ink, bg, 5.dp.toPx(), open = true)
        }.padding(start = 44.dp, end = 14.dp, top = 6.dp, bottom = 6.dp).clip(Shape.l).background(Ui.c.surface).border(1.2.dp, Ui.c.line, Shape.l).padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 10.dp),
        Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(x.later.chat, name, null, 40.dp)
            Column(Modifier.weight(1f)) { Say(name, Type.titleSmall, lines = 1); Say(if (bad) trouble(x.later.failed) else clock(c, a.wall(x.later.at)) + (soon?.let { ", $it" } ?: ""), Type.bodySmall, color = if (bad) Ui.c.danger else Ui.c.text2) }
            Menu(listOf(MenuItem("Change the words", R.drawable.ic_edit) { onMore("text") }, MenuItem("Open the chat", R.drawable.ic_chat_bubble) { onMore("chat") }, MenuItem("Delete", R.drawable.ic_delete, true) { onMore("drop") }))
        }
        Say(waits(x), Type.body, Modifier.padding(end = 8.dp).fillMaxWidth().dashed(Ui.c.lineStrong, 16.dp).padding(horizontal = 14.dp, vertical = 10.dp), lines = 6)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Button("Send now", kind = Btn.TONAL, small = true, onClick = onNow); Button("Change time", kind = Btn.TONAL, small = true, onClick = onTime) }
    }
}

@Composable
private fun RewriteSheet(guid: String, start: String, needed: Boolean, onClose: () -> Unit, onDone: (String) -> Unit) = Sheet(onClose) {
    val kept = rememberKept("rewrite/$guid", kotlinx.serialization.serializer<String>()) { start }
    var t by kept::value
    Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
        Say("Change the words", Type.title)
        Field(t, { t = it }, "", hint = "Message", single = false, lines = 8)
        Button("Save", enabled = !needed || t.isNotBlank()) { onDone(t.trim()) }
    }
}
