package app.relay.ui

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.ai.Ears
import app.relay.ai.Tongues
import app.relay.core.Engine
import app.relay.core.Step
import app.relay.core.WakeReply
import app.relay.core.WakeUp
import app.relay.core.WakeWords
import app.relay.core.Wakes
import app.relay.core.Woken
import app.relay.core.Yes
import app.relay.graph
import app.relay.work.Bells
import app.relay.work.Morning
import app.relay.work.MorningVoice
import app.relay.work.Timers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The morning list, in the order of [Wakes.THINGS]. */
internal val MORNING = listOf("Drink some water", "Brush your teeth", "Freshen up", "Have breakfast", "Leave the house")

/** Hears an answer in the language [code] and gives the words as they grow. False: this phone cannot listen now. Tests answer for it. */
internal var listener: suspend (android.content.Context, String, (String) -> Unit) -> Boolean = { c, code, heard ->
    val t = Tongues.of(code)
    c.graph.tongues.listen(t, heard = heard) || runCatching { Ears(c).listen("${t.code}-IN").collect { heard(it) } }.isSuccess // else what Android itself has
}

/**
 * The page somebody wakes up to: the sun rises over a woven land while it rings, stands higher when they are coming, and is up when they are awake.
 * Every answer has a button; speaking is only another way to press it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MorningPage(e: Engine, id: String, onClose: () -> Unit, onOut: (String, Boolean) -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val w by remember(id) { e.dao.wakeFlow(id) }.collectAsState(null as WakeUp?)
    val s by e.settings.collectAsState()
    val x = w ?: return
    val words by produceState<Pair<String?, String>?>(null, x.id, x.text) { value = Morning.words(e, x) }
    var asleep by remember { mutableStateOf("") } // why another "again" is not possible, or that nothing was understood
    var own by remember { mutableStateOf(false) }
    var up by rememberSaveable(id) { mutableStateOf(false) } // awake is not yet up
    var greeted by remember(id) { mutableStateOf(false) }
    val awake = x.step == Step.IDLE && x.state == Woken.AWAKE
    // What ended without this person, or by the other one, leaves the page.
    LaunchedEffect(x.gone, x.step, x.state, x.yes) { if (x.gone || x.yes != Yes.YES || x.step == Step.IDLE && x.state != Woken.AWAKE && x.state != Woken.NONE) onClose() }
    BackHandler { if (awake) onClose() } // going back is no answer: it would go on ringing without a page
    fun then(what: suspend () -> Unit) { scope.launch { what(); Timers.plan(c.applicationContext, e); e.kick() } }
    fun aloud(text: String) { if (s.wakeSpeaks) MorningVoice.say(c, text) }
    // First the phone speaks, then it listens: else it would hear itself.
    LaunchedEffect(x.step == Step.ASKS, words == null) {
        if (x.step != Step.ASKS) { greeted = false; return@LaunchedEffect }
        val t = words ?: return@LaunchedEffect
        if (!greeted) { delay(500); MorningVoice.welcome(c, e, x, t.first, t.second).join() } // what was recorded goes on to its end
        greeted = true
    }
    fun nap(minutes: Int) = then { if (e.wakes.nap(id, minutes, Morning.clock())) { aloud("Okay. I ring again at ${minuteWords(c, java.time.Instant.ofEpochMilli(Morning.clock() + minutes * 60_000L).atZone(java.time.ZoneId.systemDefault()).let { it.hour * 60 + it.minute })}. Do not fall back into deep sleep."); onClose() } else asleep = if (x.naps >= Wakes.NAPS) "That was ${Wakes.NAPS} times. Now it is time to get up." else "Not that long: an hour in all is the most." }
    fun answer(r: WakeReply?) { when (r) { WakeReply.Awake -> then { e.wakes.awake(id, Morning.clock()); aloud("Wonderful. Are you standing up?") }; WakeReply.Stop -> then { MorningVoice.hush(); e.wakes.skip(id, Morning.clock()) }; is WakeReply.Later -> nap(r.minutes); null -> asleep = "I did not understand that. Say it once more, or touch a button." } }

    val rise by animateFloatAsState(when { awake && up -> 1f; awake -> 0.84f; x.step == Step.ASKS -> 0.56f; x.step == Step.NAPS -> 0.08f; else -> 0.24f }, tween(if (Ui.still) 0 else 2_600), label = "sun")
    Box(Modifier.fillMaxSize().dawn(rise, Ui.still)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(top = 24.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                Say(minuteWords(c, x.minute), Type.title, color = LIGHT)
                val (who, text) = words ?: (null to "")
                Say(when {
                    awake -> "Good morning"
                    x.step == Step.ASKS -> "Are you awake?"
                    who != null -> "$who wakes you"
                    else -> "Time to wake up"
                }, Type.display, Modifier.semantics { heading(); liveRegion = LiveRegionMode.Assertive }, LIGHT, align = TextAlign.Center)
                if (awake) Say(if (who != null) "$who knows that you are awake." else "A good day to you.", Type.body, color = LIGHT, align = TextAlign.Center)
                else if (text.isNotEmpty()) Say(text, Type.titleSmall, color = LIGHT, align = TextAlign.Center)
                if (x.step == Step.RINGS && x.round > 1) Say("Round ${x.round} of ${Wakes.ROUNDS}", Type.caption, color = LIGHT)
            }
            Spacer(Modifier.defaultMinSize(minHeight = 220.dp))
            Column(Modifier.widthIn(max = 520.dp).fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                if (asleep.isNotEmpty() && !awake) Say(asleep, Type.body, Modifier.clip(Shape.m).background(DEEP).padding(horizontal = 14.dp, vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }, LIGHT, align = TextAlign.Center)
                AnimatedContent(if (awake) { if (up) 3 else 2 } else if (x.step == Step.ASKS) 1 else 0, transitionSpec = { fadeIn(tween(500)) togetherWith fadeOut(tween(200)) }, label = "answers") { stage ->
                    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                        when (stage) {
                            0 -> {
                                Large("I am coming", true) { then { MorningVoice.accept(e, id) } }
                                Naps(own, { own = true }, { nap(it) }) { then { e.wakes.skip(id, Morning.clock()) } }
                            }
                            1 -> {
                                if (s.wakeBySpeech && greeted) Hearing(s.wakeTongue) { said, sure -> val r = WakeWords.of(said); if (r != null || sure) answer(r) }
                                Large("I am awake", true) { answer(WakeReply.Awake) }
                                Naps(own, { own = true }, { nap(it) }) { answer(WakeReply.Stop) }
                                Say("Without an answer it rings again.", Type.caption, color = LIGHT, align = TextAlign.Center)
                            }
                            2 -> Standing({ aloud(it) }) { up = true; aloud("Great. Have a good day.") }
                            else -> Risen(e, x, words?.first, onClose) { onOut(x.chat, it) }
                        }
                    }
                }
            }
        }
    }
}

/** Again in a while: three usual times, one's own, or not at all today. The same while it rings and after "I am coming". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Naps(own: Boolean, onOwn: () -> Unit, onNap: (Int) -> Unit, onStop: () -> Unit) {
    if (own) return Mine(onNap)
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Arrangement.spacedBy(10.dp)) {
        listOf(5, 10, 15).forEach { m -> Small("$m minutes") { onNap(m) } }
        Small("Other time", onOwn); Small("Not today", onStop)
    }
}

/** Awake, and still in bed? Who lies there gets a tune that climbs until they stand, for twenty seconds at most. */
@Composable
private fun ColumnScope.Standing(onSay: (String) -> Unit, onUp: () -> Unit) {
    val c = LocalContext.current
    var times by remember { mutableIntStateOf(0) }
    val tune = remember { Morning.loud(c) }
    LaunchedEffect(times) {
        if (times == 0) return@LaunchedEffect
        MorningVoice.hush(); tune.stop()
        tune.start(Bells.UP, Wakes.ROUNDS, null, c.getSystemService(android.media.AudioManager::class.java).mode != android.media.AudioManager.MODE_NORMAL)
        delay(20_000); tune.stop()
        onSay(CHEER[(times - 1) % CHEER.size]) // said once the tune is over: both at once are understood by nobody
    }
    DisposableEffect(Unit) { onDispose { tune.stop() } }
    Say("Are you standing up?", Type.titleSmall, Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite }, LIGHT, align = TextAlign.Center)
    if (times > 0) Say(CHEER[(times - 1) % CHEER.size], Type.body, Modifier.clip(Shape.m).background(DEEP).padding(horizontal = 14.dp, vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }, LIGHT, align = TextAlign.Center)
    Large("I am up", true) { tune.stop(); onUp() }
    Large("Still lying down", false) { times++ }
}
private val CHEER = listOf("One foot on the floor, then the other.", "Stretch your arms as far as they go. Now sit up.", "The first step is the longest one. You can do it.")

/** After getting up: the small list, whether the other one sees it, and the way to them. */
@Composable
private fun ColumnScope.Risen(e: Engine, x: WakeUp, who: String?, onClose: () -> Unit, onOut: (Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth().clip(Shape.l).background(DEEP).padding(vertical = 6.dp)) {
        MORNING.forEachIndexed { i, t ->
            val on = x.steps and (1 shl i) != 0
            Row(Modifier.fillMaxWidth().clickable(role = Role.Checkbox, onClickLabel = if (on) "Not done" else "Done") { scope.launch { e.wakes.tick(x.id, i, !on) } }.semantics { if (on) stateOf("Done") }.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                if (on) Glyph(R.drawable.ic_check_circle, tint = LIGHT) else Box(Modifier.size(24.dp).padding(3.dp).border(2.dp, LIGHT, CircleShape)); Say(t, Type.body, color = if (on) LIGHT.copy(alpha = 0.7f) else LIGHT)
            }
        }
        if (who != null) Row(Modifier.fillMaxWidth().clickable(role = Role.Switch, onClickLabel = "Change") { scope.launch { e.wakes.share(x.id, !x.shares) } }.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Say(if (x.shares) "$who sees this list. Touch here so that only you see it." else "Only you see this list. Touch here to show it to $who.", Type.caption, color = LIGHT)
        }
    }
    if (who != null) Large("Write or call $who", false) { onOut(true) }
    Large("Start the day", true, onClick = onClose)
}

private fun androidx.compose.ui.semantics.SemanticsPropertyReceiver.stateOf(x: String) { this[androidx.compose.ui.semantics.SemanticsProperties.StateDescription] = x }

/** Minutes of one's own. */
@Composable
private fun Mine(onMinutes: (Int) -> Unit) {
    var n by remember { mutableFloatStateOf(20f) }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        Small("Less") { n = (n - 5f).coerceAtLeast(5f) }
        Say("${n.toInt()} minutes", Type.titleSmall, color = LIGHT)
        Small("More") { n = (n + 5f).coerceAtMost(Wakes.MOST_NAP.toFloat()) }
    }
    Large("Ring again in ${n.toInt()} minutes", false) { onMinutes(n.toInt()) }
}

/** Listens for a few seconds, on this phone only. Nothing is kept. [onSaid]: the words, and whether the speaker has ended. */
@Composable
internal fun Hearing(tongue: String, onSaid: (String, Boolean) -> Unit) {
    val c = LocalContext.current
    var said by remember { mutableStateOf("") }; var on by remember { mutableStateOf(true) }; var able by remember { mutableStateOf(true) }
    if (!Access(c).has(Manifest.permission.RECORD_AUDIO)) return Say("To answer by speaking, allow the microphone in the app once.", Type.caption, color = LIGHT, align = TextAlign.Center)
    LaunchedEffect(on) {
        if (!on) return@LaunchedEffect
        delay(700) // the last bell has to die away
        said = ""
        able = listener(c, tongue) { said = it }
        val x = said; on = false
        if (x.isNotEmpty()) onSaid(x, true)
    }
    Row(Modifier.clip(Shape.full).background(DEEP).clickable(enabled = !on, role = Role.Button, onClickLabel = "Listen once more") { on = true }.padding(horizontal = 18.dp, vertical = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Glyph(R.drawable.ic_mic, tint = LIGHT)
        Say(if (!able) "This phone cannot listen now. The buttons do the same." else if (on) said.ifEmpty { "Say “I'm awake” or “5 minutes”" } else "Touch to speak once more", Type.body, color = LIGHT)
    }
}

@Composable
private fun Large(text: String, first: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) = Box(
    modifier.fillMaxWidth().defaultMinSize(minHeight = 64.dp).clip(Shape.button).background(if (first) LIGHT else DEEP).then(if (first) Modifier else Modifier.border(1.4.dp, LIGHT.copy(alpha = 0.5f), Shape.button)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp), Alignment.Center,
) { Say(text, Type.titleSmall, color = if (first) INK else LIGHT, align = TextAlign.Center) }

@Composable
private fun Small(text: String, onClick: () -> Unit) = Box(Modifier.defaultMinSize(minHeight = 52.dp).clip(Shape.full).background(DEEP).border(1.2.dp, LIGHT.copy(alpha = 0.5f), Shape.full).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp), Alignment.Center) { Say(text, Type.body, color = LIGHT) }

// The sky has the same light in both themes: it is dark in the room, and the morning comes from the page.
private val LIGHT = Night.text
private val INK = Day.text
private val DEEP = Night.bg.copy(alpha = 0.55f)

/**
 * The woven morning. [rise]: 0 before the dawn, 1 the sun is up. Rows of threads carry the colour of the sky from the night above to the light at the
 * edge of the land; stars are knots that come undone one after the other; the sun is wound of thread and its rays are stitches.
 * [card]: a small picture behind words. Its land lies low and its stars at the sides, so that no thread runs through a letter.
 */
@Composable
internal fun Modifier.dawn(rise: Float, still: Boolean, card: Boolean = false): Modifier {
    var t by remember { mutableLongStateOf(0L) }
    LaunchedEffect(still) { if (!still) { val from = withFrameMillis { it }; while (true) withFrameMillis { t = it - from } } }
    val night = Night.dyes[5].cloth; val rose = Day.dyes[7].solid; val gold = Day.dyes[1].solid; val glow = Night.dyes[1].solid; val sky = Day.dyes[4].solid; val land = Night.dyes[3].cloth
    return drawBehind { morning(rise, t / 1000f, card, night, rose, gold, glow, sky, land); if (card) drawRect(Night.bg.copy(alpha = 0.3f)) } // white words stand before a bright sun
}

private fun DrawScope.morning(u: Float, t: Float, card: Boolean, night: Color, rose: Color, gold: Color, glow: Color, sky: Color, land: Color) {
    val w = size.width; val h = size.height; val edge = h * if (card) 0.84f else 0.62f
    val words = if (card) 0f else 252.dp.toPx() // so far down reach the time, two lines of the title and the words: nothing small flies among them
    val top = lerp(lerp(Night.bg, night, 0.5f), sky, (u * 1.1f - 0.35f).coerceIn(0f, 1f)); val low = lerp(lerp(night, rose, (u * 2.2f).coerceIn(0f, 1f)), glow, (u * 1.5f - 0.5f).coerceIn(0f, 1f))
    drawRect(Brush.verticalGradient(listOf(top, lerp(top, low, 0.45f), low), 0f, edge))
    val sun = Offset(w / 2, edge + h * 0.10f - (h * 0.30f) * u); val r = w * 0.17f
    drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = 0.75f * u.coerceAtLeast(0.15f)), Color.Transparent), sun, r * 4.2f), r * 4.2f, sun)
    // rays: stitches that grow out of the sun, turning slowly
    val rays = 24; val line = 2.4.dp.toPx()
    for (i in 0 until rays) {
        val a = (2 * PI * i / rays + t * 0.02).toFloat(); val long = r * (0.32f + 0.22f * sin(t * 0.9f + i * 1.7f) * 0.5f + 0.5f * u) * if (i % 2 == 0) 1f else 0.6f; val d = Offset(cos(a), sin(a))
        drawLine(glow.copy(alpha = 0.25f + 0.6f * u), sun + d * (r * 1.16f), sun + d * (r * 1.16f + long), line, StrokeCap.Round)
    }
    drawCircle(lerp(rose, glow, 0.3f + 0.7f * u), r, sun)
    for (k in 1..6) drawCircle(lerp(gold, Color.White, 0.25f * u).copy(alpha = 0.55f), r * k / 6.6f, sun + Offset(sin(t * 0.3f + k) * r * 0.012f, 0f), style = Stroke(1.6.dp.toPx())) // wound of thread
    // the weft of the sky lies over everything that shines
    val step = 5.dp.toPx(); var y = 0f
    while (y < edge) { drawLine(Color.Black.copy(alpha = 0.07f), Offset(0f, y), Offset(w, y), 1.dp.toPx()); y += step }
    // stars: small knots; each comes undone at its own hour
    for (i in 0 until 34) {
        val a = 1f - ((u - i / 34f * 0.42f) / 0.16f).coerceIn(0f, 1f); if (a <= 0f) continue
        // These two numbers scatter evenly (0.618 with 0.382 would stand in one line). On the page they leave out the lines of the title.
        val x = (i * 0.7549f + 0.13f) % 1f; val y1 = (i * 0.5698f + 0.07f) % 1f; if (card && x in 0.17f..0.83f) continue
        val p = Offset(w * x, if (card) edge * 0.8f * y1 else if (i % 6 == 0) h * 0.045f * y1 else maxOf(h * 0.21f, words).let { it + (maxOf(h * 0.48f, it + 40.dp.toPx()) - it) * y1 }); val q = (1.6f + i % 3 * 0.7f).dp.toPx() * (0.85f + 0.15f * sin(t * 1.3f + i))
        drawLine(Night.text.copy(alpha = 0.85f * a), p - Offset(q, q), p + Offset(q, q), 1.3.dp.toPx(), StrokeCap.Round); drawLine(Night.text.copy(alpha = 0.85f * a), p - Offset(q, -q), p + Offset(q, -q), 1.3.dp.toPx(), StrokeCap.Round)
    }
    val dash = PathEffect.dashPathEffect(floatArrayOf(9.dp.toPx(), 7.dp.toPx()))
    // the land: three hems of cloth, the nearest the darkest, each with its seam
    for (k in 0..2) {
        val base = edge + k * h * if (card) 0.05f else 0.085f; val wave = Path().apply {
            moveTo(0f, h); lineTo(0f, base)
            for (i in 0..24) { val x = w * i / 24f; lineTo(x, base + sin(i * (0.42f + 0.1f * k) + k * 2.1f) * h * 0.016f) }
            lineTo(w, h); close()
        }
        val dye = lerp(lerp(land, glow, 0.22f * u * (1f - k / 3f)), Night.bg, k * 0.28f)
        drawPath(wave, dye)
        val seam = Path().apply { for (i in 0..24) { val x = w * i / 24f; val yy = base + 9.dp.toPx() + sin(i * (0.42f + 0.1f * k) + k * 2.1f) * h * 0.016f; if (i == 0) moveTo(x, yy) else lineTo(x, yy) } }
        drawPath(seam, Night.text.copy(alpha = 0.35f + 0.2f * u), style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, pathEffect = dash))
    }
    // two birds of thread, once it is light
    if (u > 0.6f) for (i in 0..1) {
        val f = ((t * 0.018f + i * 0.13f) % 1.2f) - 0.1f; val p = Offset(w * f, maxOf(edge * (0.30f + 0.06f * i), words + 14.dp.toPx() * i) + sin(t * 0.7f + i) * 8.dp.toPx()); val s = 9.dp.toPx(); val flap = sin(t * 5f + i * 2f) * s * 0.5f
        drawPath(Path().apply { moveTo(p.x - s, p.y - flap); quadraticTo(p.x - s * 0.4f, p.y - s * 0.5f, p.x, p.y); quadraticTo(p.x + s * 0.4f, p.y - s * 0.5f, p.x + s, p.y - flap) }, INK.copy(alpha = (u - 0.6f) * 2f), style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round))
    }
}
