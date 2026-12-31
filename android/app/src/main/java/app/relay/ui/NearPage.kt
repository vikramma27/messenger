package app.relay.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.Engine
import app.relay.core.Memory
import app.relay.core.NearBook
import app.relay.core.Nears
import app.relay.core.Patch
import app.relay.work.Timers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// ---- words

/** The usual words of a greeting, in the language this person chose for the assistant. */
internal fun greetingWords(morning: Boolean, language: String) = when (language) {
    "ta" -> if (morning) "காலை வணக்கம்" else "இனிய இரவு"
    "tl" -> if (morning) "Kaalai vanakkam" else "Iniya iravu"
    else -> if (morning) "Good morning" else "Good night"
}

/** What each patch stands for, in the order of its figure. */
internal val PATCH_WORDS = listOf("Thank you", "Well done", "You cheered me up", "You helped me", "You listened", "Proud of you")

/** Where the greetings of the two stand, in one line. */
internal fun greetsWords(b: NearBook, name: String) = when {
    b.greeting -> "They go out by themselves, each at most once a day. Who has already written says it themselves."
    b.mine.greets -> "Waits until $name turns it on, too"
    b.theirs.greets -> "$name would like this. It begins when you turn it on, too"
    else -> "Go out by themselves once you have both turned this on"
}

internal fun suitsWords(b: NearBook, today: Long, half: (Int) -> String): Pair<String, String> = Nears.suits(b, today)?.let {
    "Mostly around ${half(it * 30)}" to "At this time you were both here on several of the last fourteen days. A guess, and only on this phone."
} ?: ("Not known yet" to "This phone counts by itself when you are both here. After four such days a time stands here. Nothing of it is sent.")

@Composable
internal fun rememberNear(chat: String): State<NearBook> { val e = LocalActs.current.engine; return remember(chat) { e.nears.flow(chat) }.collectAsStateWithLifecycle(NearBook()) }

// ---- who needs support: one list for the whole app, looked at again every minute because it ends by itself

private val needing = java.util.WeakHashMap<Engine, kotlinx.coroutines.flow.StateFlow<Set<String>>>()

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
private fun needingOf(e: Engine) = synchronized(needing) {
    needing.getOrPut(e) {
        kotlinx.coroutines.flow.flow { while (true) { emit(Unit); delay(60_000) } }.let { t -> kotlinx.coroutines.flow.combine(t, e.nears.allFlow()) { _, all -> val now = e.now(); all.filterValues { it.needs(it.theirs, now) > 0 }.keys } }
            .stateIn(e.scope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), emptySet())
    }
}
@Composable internal fun needs(who: String): Boolean { val e = LocalActs.current.engine; val all by remember(e) { needingOf(e) }.collectAsStateWithLifecycle(); return who in all }

/** A soft light of thread round a face: they could use some support. It stands still: a sign that moves all day would be an alarm. */
internal fun Modifier.glow(on: Boolean, dye: Color): Modifier = if (!on) this else drawBehind {
    val r = size.minDimension / 2; val o = Offset(size.width / 2, size.height / 2)
    for (i in 3 downTo 1) drawCircle(dye.copy(alpha = 0.13f), r + (2.5f * i).dp.toPx(), o)
    val n = 18; for (i in 0 until n) { val a = (2 * PI * i / n).toFloat(); val d = Offset(cos(a), sin(a)); val long = if (i % 2 == 0) 6.5f else 4.5f; drawLine(dye, o + d * (r + 2.5.dp.toPx()), o + d * (r + long.dp.toPx()), 1.8.dp.toPx(), StrokeCap.Round) }
}

// ---- in the chat

/** Above the messages: one of the two could use some support. */
@Composable
internal fun NearStrip(chat: String, name: String, near: State<NearBook>) {
    val a = LocalActs.current; val b = near.value; val dye = Ui.dye
    var now by remember { mutableStateOf(a.engine.now()) }
    LaunchedEffect(b.mine.support, b.theirs.support) { while (b.mine.support > 0 || b.theirs.support > 0) { now = a.engine.now(); delay(60_000) } }
    val theirs = b.needs(b.theirs, now); val mine = b.needs(b.mine, now)
    if (theirs == 0L && mine == 0L) return
    @Composable fun strip(title: String, note: String?, deed: String?, go: () -> Unit) = Row(
        Modifier.fillMaxWidth().background(dye.tint).padding(start = 16.dp, end = 4.dp).heightIn(min = 52.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Box(Modifier.size(16.dp).glow(true, dye.solid).clip(Shape.full).background(dye.solid))
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) { Say(title, Type.titleSmall); if (note != null) Say(note, Type.bodySmall, color = Ui.c.text2) }
        if (deed != null) Button(deed, kind = Btn.TEXT, small = true, onClick = go)
    }
    if (theirs > 0) { val said = b.mine.heard == theirs; strip("$name could use some support", if (said) "They know that you are here" else null, if (said) null else "I am here") { a.run { engine.nears.here(chat) } } }
    if (mine > 0) strip(if (b.theirs.heard == mine) "$name is here for you" else "Your thread glows for $name", if (b.theirs.heard == mine) null else "Without a word from you, for a day at most", "Put it out") { a.run { engine.nears.support(chat, false) } }
    Line()
}

/** Below a message: whoever read it answers later. */
@Composable
internal fun PromiseLine(mine: Boolean, name: String) = Row(Modifier.padding(top = 3.dp, start = 4.dp, end = 4.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
    Glyph(R.drawable.ic_later, size = 14.dp, tint = Ui.c.text2); Say(if (mine) "$name has seen it and answers later" else "You answer later", Type.caption, color = Ui.c.text2)
}

/** While a question is written: this person asked much the same here before. A line that leads there, no more. */
@Composable
internal fun AskedBefore(chat: String, w: Writing, onShow: (String) -> Unit) {
    val e = LocalActs.current.engine
    var found by remember(chat) { mutableStateOf<Pair<String, Long>?>(null) }
    var away by remember(chat) { mutableStateOf<String?>(null) }
    LaunchedEffect(chat, w) {
        snapshotFlow { if (w.edit != null) "" else w.text.text.toString() }.collectLatest { t ->
            if (t.isBlank()) { found = null; return@collectLatest }
            delay(700) // whoever goes on typing is left alone
            found = e.nears.asked(chat, t)?.let { it.guid to it.at }
        }
    }
    val f = found?.takeIf { it.first != away }
    var last by remember { mutableStateOf(f) }; if (f != null) last = f
    AnimatedVisibility(f != null) {
        val x = last ?: return@AnimatedVisibility
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Glyph(R.drawable.ic_history, size = 18.dp, tint = Ui.c.text2)
            Say("You asked this before: ${day(x.second)}", Type.bodySmall, Modifier.weight(1f).clickable(onClickLabel = "Show the question", role = Role.Button) { onShow(x.first) }.padding(vertical = 12.dp), Ui.c.text2)
            Button("Show", kind = Btn.TEXT, small = true) { onShow(x.first) }
            IconBtn(R.drawable.ic_close, "Not now", tint = Ui.c.text2) { away = x.first }
        }
    }
}

/** Over the words of a greeting that went out by itself: the sun comes up, or the moon stands over the land. It moves once, when it arrives. */
@Composable
internal fun GreetScene(m: Memory, fresh: Boolean, modifier: Modifier) {
    val morning = m.item != Nears.NIGHT; val still = Ui.still
    val rise = remember { Animatable(if (fresh && !still) 0f else 1f) }
    LaunchedEffect(Unit) { if (rise.value < 1f) rise.animateTo(1f, tween(2_600, easing = Film.glide)) }
    val moon = Night.text
    Box(modifier.padding(4.dp).fillMaxWidth().widthAtLeast().height(92.dp).clip(Shape.m).dawn(if (morning) 0.15f + 0.8f * rise.value else 0f, true, card = true).drawBehind {
        if (!morning) { // a crescent: a full moon with the night laid over it
            val r = 15.dp.toPx(); val o = Offset(size.width * 0.5f, size.height * (0.70f - 0.34f * rise.value)); val cut = Path().apply { addOval(androidx.compose.ui.geometry.Rect(o + Offset(r * 0.55f, -r * 0.25f), r * 0.92f)) }
            val full = Path().apply { addOval(androidx.compose.ui.geometry.Rect(o, r)) }
            drawCircle(moon.copy(alpha = 0.10f), r * 2.1f, o, blendMode = androidx.compose.ui.graphics.BlendMode.SrcOver)
            drawPath(Path.combine(androidx.compose.ui.graphics.PathOperation.Difference, full, cut), moon)
        }
    }.semantics { contentDescription = if (morning) "Sunrise" else "Moonlight" })
}
private fun Modifier.widthAtLeast() = width(210.dp)

// ---- patches

/** A thank-you as a patch of cloth: a figure in thread, a seam round it. [sewn]: how much of the seam is there. */
internal fun DrawScope.patch(kind: Int, cloth: Color, thread: Color, sewn: Float = 1f) {
    val s = size.minDimension; val e = s * 0.05f; val box = Size(s - 2 * e, s - 2 * e); val r = CornerRadius(s * 0.16f)
    drawRoundRect(cloth, Offset(e, e), box, r)
    val seam = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(e * 2.6f, e * 2.6f, s - e * 2.6f, s - e * 2.6f, CornerRadius(s * 0.10f))) }
    val part = Path(); val pm = PathMeasure().apply { setPath(seam, false) }; pm.getSegment(0f, pm.length * sewn, part, true)
    drawPath(part, thread, style = Stroke(s * 0.022f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(s * 0.055f, s * 0.045f))))
    val o = Offset(s / 2, s / 2); val q = s * 0.21f; val line = Stroke(s * 0.045f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun ray(a: Float) = Offset(cos(a), sin(a))
    val top = (-PI / 2).toFloat(); val round = (2 * PI).toFloat()
    when (kind) {
        1 -> drawPath(Path().apply { for (i in 0 until 10) { val p = o + ray(top + round * i / 10) * (if (i % 2 == 0) q * 1.12f else q * 0.48f); if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }; close() }, thread, style = line)
        2 -> { drawCircle(thread, q * 0.52f, o, style = line); for (i in 0 until 8) drawLine(thread, o + ray(round * i / 8) * (q * 0.86f), o + ray(round * i / 8) * (q * 1.2f), line.width, StrokeCap.Round) }
        3 -> { for (i in 0 until 4) drawCircle(thread, q * 0.42f, o + ray(round * i / 4 + round / 8) * (q * 0.58f), style = line); drawLine(thread, o, o + Offset(q * 0.25f, q * 1.25f), line.width, StrokeCap.Round) }
        4 -> for (i in 1..3) drawArc(thread, -55f, 110f, false, o + Offset(-q * 1.0f - q * 0.42f * i, -q * 0.42f * i), Size(q * 0.84f * i, q * 0.84f * i), style = line)
        5 -> drawPath(Path().apply { moveTo(o.x - q, o.y + q * 0.7f); lineTo(o.x - q * 1.1f, o.y - q * 0.5f); lineTo(o.x - q * 0.45f, o.y); lineTo(o.x, o.y - q * 0.95f); lineTo(o.x + q * 0.45f, o.y); lineTo(o.x + q * 1.1f, o.y - q * 0.5f); lineTo(o.x + q, o.y + q * 0.7f); close() }, thread, style = line)
        else -> drawPath(Path().apply {
            moveTo(o.x, o.y + q); cubicTo(o.x - q * 1.7f, o.y - q * 0.1f, o.x - q * 0.9f, o.y - q * 1.3f, o.x, o.y - q * 0.4f); cubicTo(o.x + q * 0.9f, o.y - q * 1.3f, o.x + q * 1.7f, o.y - q * 0.1f, o.x, o.y + q); close()
        }, thread, style = line)
    }
}

@Composable
private fun PatchView(kind: Int, sew: Boolean, modifier: Modifier) {
    val still = Ui.still; val run = remember { Animatable(if (sew && !still) 0f else 1f) }
    LaunchedEffect(Unit) { if (run.value < 1f) run.animateTo(1f, tween(1_100, easing = Film.glide)) }
    val d = Ui.c.dyes[(kind * 3 + 1) % Ui.c.dyes.size]
    Canvas(modifier) { patch(kind, d.cloth, d.onCloth, run.value) }
}

// ---- the page

/** What is only between the two: support without words, greetings, thank-you patches, and when a call would suit both. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NearPage(chat: String) {
    val a = LocalActs.current; val nav = LocalNav.current; val c = LocalContext.current
    val all by remember { a.dao.chatListFlow() }.collectAsStateWithLifecycle(emptyList())
    val name = all.find { it.chat.id == chat }?.shown ?: "Your contact"
    val near = rememberNear(chat); val b = near.value; val now = a.engine.now(); val dye = dyeOf(chat)
    val s by a.engine.settings.collectAsStateWithLifecycle()
    var asks by rememberSaveable { mutableStateOf("") }
    val sun = rememberSun(b.sunMorning || b.sunNight)
    val opened = remember { now }
    Hall("Between you two", R.drawable.ic_favorite, dye, { nav.back() }, note = name) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).oneColumn().padding(top = HEM_ROOM - 8.dp, bottom = 32.dp).navigationBarsPadding(), Arrangement.spacedBy(12.dp)) {
            val theirs = b.needs(b.theirs, now); val mine = b.needs(b.mine, now)
            Section("Support")
            Card {
                if (theirs > 0) {
                    Item("$name could use some support", if (b.mine.heard == theirs) "They know that you are here" else null, R.drawable.ic_favorite)
                    if (b.mine.heard != theirs) Button("I am here", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) { a.run { engine.nears.here(chat) } }
                    Line()
                }
                Toggle("I could use some support", if (mine > 0 && b.theirs.heard == mine) "$name is here for you" else "Your thread glows for $name, without a word from you. It goes out after a day. This is no emergency call.", mine > 0, icon = R.drawable.ic_lightbulb) { on -> a.run { engine.nears.support(chat, on) } }
            }
            Section("Greetings")
            Card {
                Toggle("Good morning and good night", greetsWords(b, name), b.mine.greets, icon = R.drawable.ic_dark_mode) { on -> a.run { engine.nears.greet(chat, on); Timers.plan(c, engine) } }
                if (b.mine.greets) {
                    Line(); Item("Good morning at", greetWhen(b, true, sun), R.drawable.ic_schedule) { asks = "morning" }
                    Line(); Item("Good night at", greetWhen(b, false, sun), R.drawable.ic_schedule) { asks = "night" }
                    if (b.sunMorning || b.sunNight) { Line(); Item("Sun of", sunPlaceWords(sun), R.drawable.ic_location_on) { asks = "sun" } }
                    Line(); Item("Your words", listOf(true, false).joinToString(" · ") { m -> (if (m) b.wordsMorning else b.wordsNight).ifEmpty { greetingWords(m, s.aiLanguage) } }, R.drawable.ic_edit) { asks = "words" }
                }
            }
            Section("Whenever there is time")
            Card {
                Item("Word chain", "One word each, on one thread", R.drawable.ic_link) { nav.go(Page.NewChain(chat)) }
            }
            Section("A good time to call")
            Card { val (t, n) = suitsWords(b, LocalDate.now().toEpochDay()) { minuteWords(c, it) }; Item(t, n, R.drawable.ic_call) }
            Section("Thank-you patches")
            Card {
                if (b.patches.isEmpty()) Say("For something $name did. Each one is sewn onto a cloth that you both see.", Type.body, Modifier.padding(16.dp), Ui.c.text2)
                else FlowRow(Modifier.padding(12.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(12.dp)) { b.patches.asReversed().forEach { p -> androidx.compose.runtime.key(p.id) { PatchTile(p, name, p.at >= opened) } } }
                ThankCloth(b, name) { on -> a.run { engine.nears.count(chat, on) } }
                Button("Sew on a thank-you", Modifier.fillMaxWidth().padding(16.dp), Btn.TONAL, icon = R.drawable.ic_add) { asks = "patch" }
            }
        }
    }
    when (asks) {
        "morning" -> GreetWhen(chat, b, true, sun, { asks = "" }) { asks = "morning-clock" }
        "night" -> GreetWhen(chat, b, false, sun, { asks = "" }) { asks = "night-clock" }
        "sun" -> SunPlaceSheet({ asks = "" }) { asks = "" }
        "morning-clock" -> ClockSheet("Good morning at", b.morning, { asks = "" }) { t -> asks = ""; if (t in Nears.DAWN until Nears.NOON) a.run { engine.nears.hours(chat, t, engine.nears.of(chat).night); engine.nears.sun(chat, true, false); Timers.plan(c, engine) } else a.say("Between ${minuteWords(c, Nears.DAWN)} and noon, please.") }
        "night-clock" -> ClockSheet("Good night at", b.night, { asks = "" }) { t -> asks = ""; if (t >= Nears.DUSK) a.run { engine.nears.hours(chat, engine.nears.of(chat).morning, t); engine.nears.sun(chat, false, false); Timers.plan(c, engine) } else a.say("Between ${minuteWords(c, Nears.DUSK)} and midnight, please.") }
        "words" -> GreetingSheet(chat, b, s.aiLanguage) { asks = "" }
        "patch" -> PatchSheet(chat, name) { asks = "" }
    }
}

@Composable
private fun PatchTile(p: Patch, name: String, sew: Boolean) = Column(
    Modifier.width(96.dp).semantics(mergeDescendants = true) { }, Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally,
) {
    PatchView(p.kind, sew, Modifier.size(84.dp).rotate(((p.id.hashCode() and 7) - 3.5f) * 0.9f))
    Say(p.text.ifEmpty { PATCH_WORDS[p.kind.coerceIn(PATCH_WORDS.indices)] }, Type.captionBold, align = androidx.compose.ui.text.style.TextAlign.Center, lines = 3)
    Say(if (p.mine) "From you, ${day(p.at)}" else "From $name, ${day(p.at)}", Type.caption, color = Ui.c.text2, align = androidx.compose.ui.text.style.TextAlign.Center, lines = 2)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PatchSheet(chat: String, name: String, onClose: () -> Unit) = Sheet(onClose) {
    val a = LocalActs.current
    var kind by rememberSaveable { mutableIntStateOf(0) }; var text by rememberSaveable { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
        Say("A thank-you for $name", Type.title)
        FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            Nears.PATCHES.forEach { k -> Box(Modifier.size(76.dp).clip(Shape.m).background(if (k == kind) Ui.dye.tint else Color.Transparent).clickable(onClickLabel = "Choose it", role = Role.RadioButton) { kind = k }.semantics { contentDescription = PATCH_WORDS[k] }, Alignment.Center) { PatchView(k, false, Modifier.size(64.dp)) } }
        }
        Say(PATCH_WORDS[kind], Type.titleSmall)
        Field(text, { text = it.take(Nears.TEXT) }, "What for (if you like)", hint = "For staying on the phone so late", single = false, lines = 3)
        Button("Sew it on", Modifier.fillMaxWidth().padding(vertical = 8.dp), busy = busy) { busy = true; a.run({ onClose() }) { try { engine.nears.thank(chat, kind, text) } catch (x: Throwable) { busy = false; throw x } } }
    }
}

@Composable
private fun GreetingSheet(chat: String, b: NearBook, language: String, onClose: () -> Unit) = Sheet(onClose) {
    val a = LocalActs.current
    var morning by rememberSaveable { mutableStateOf(b.wordsMorning) }; var night by rememberSaveable { mutableStateOf(b.wordsNight) }
    Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
        Say("Your words", Type.title)
        Field(morning, { morning = it.take(Nears.TEXT) }, "In the morning", hint = greetingWords(true, language))
        Field(night, { night = it.take(Nears.TEXT) }, "At night", hint = greetingWords(false, language))
        Button("Save", Modifier.fillMaxWidth().padding(vertical = 8.dp)) { a.run({ onClose() }) { engine.nears.words(chat, morning, night) } }
    }
}
