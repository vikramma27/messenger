package app.relay.calls

import android.Manifest
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import app.relay.Graph
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.mutableFloatStateOf
import app.relay.core.ChatKind
import app.relay.ui.Dyed
import app.relay.ui.cloth
import app.relay.ui.cord
import app.relay.ui.knot
import app.relay.R
import app.relay.ui.Access
import app.relay.ui.Ask
import app.relay.ui.Avatar
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Choice
import app.relay.ui.CordMark
import app.relay.ui.Field
import app.relay.ui.Glyph
import app.relay.ui.IconBtn
import app.relay.ui.Item
import app.relay.ui.KeepScreenOn
import app.relay.ui.LocalActs
import app.relay.ui.Motion
import app.relay.ui.Say
import app.relay.ui.SendKey
import app.relay.ui.Shape
import app.relay.ui.Sheet
import app.relay.ui.Stitched
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.Whole
import app.relay.ui.length
import app.relay.ui.ReelSign
import app.relay.ui.rememberTold
import app.relay.ui.safeBottom
import app.relay.ui.taping
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.webrtc.VideoTrack
import kotlin.math.roundToInt
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.key
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import app.relay.ui.future
import app.relay.ui.thread
import app.relay.ui.dyeOf

private class Pick(val chat: String, val video: Boolean, val people: List<Pair<String, String>>)

/**
 * The way to a call from any page. First it asks whether to call at all ([AskCall]); in a group larger than a call the choice of whom to ring is that yes.
 * Only then it asks Android for the microphone and, with video, the camera, and rings. In a group where a call goes on, this joins it: whoever joins has
 * said yes. A call that comes in, or begins elsewhere, while the question stands takes it away.
 */
@Composable
fun rememberCaller(): (String, Boolean) -> Unit {
    val a = LocalActs.current
    val c = LocalContext.current
    var want by remember { mutableStateOf<Triple<String, Boolean, List<String>?>?>(null) }
    var refused by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf<Pick?>(null) }
    var wish by remember { mutableStateOf<Wish?>(null) }
    fun go(chat: String, video: Boolean, only: List<String>?) {
        val camera = !video || Access(c).has(Manifest.permission.CAMERA)
        a.run {
            val why = graph.calls.ring(chat, video && camera, only)
            if (why != null) return@run say(why)
            if (!camera) graph.calls.now.value?.denied = "camera" // the call goes on without the picture, and says so
            c.startActivity(Calls.intent(c))
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        val w = want
        want = null
        if (w != null) { if (r[Manifest.permission.RECORD_AUDIO] == false) refused = true else go(w.first, w.second, w.third) }
    }
    fun start(chat: String, video: Boolean, only: List<String>?) {
        val access = Access(c)
        val need = listOfNotNull(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA.takeIf { video }).filter { !access.has(it) }
        if (need.isEmpty()) go(chat, video, only) else { want = Triple(chat, video, only); ask.launch(need.toTypedArray()) }
    }
    if (refused) Ask("The microphone is needed for calls", "Android is not allowing it at the moment. You can change that in the app's settings.", "Open settings", danger = false, no = "Not now", onNo = { refused = false }) { refused = false; Access(c).openDetails() }
    pick?.let { p -> Choose(p, { pick = null }) { only -> pick = null; start(p.chat, p.video, only) } }
    wish?.let { w -> AskCall(w, { wish = null }) { wish = null; start(w.chat, w.video, null) } }
    LaunchedEffect(wish) { if (wish != null) { a.graph.calls.now.first { it != null && it.stage != Stage.OVER }; wish = null } }
    return remember(c) { { chat, video ->
        a.run {
            val calls = graph.calls
            val free = calls.now.value?.takeIf { it.stage != Stage.OVER } == null
            val many = if (free && calls.fresh(chat) == null) engine.tx { chat(chat)?.takeIf { it.kind == ChatKind.GROUP }?.let { members(chat).filter { m -> m != engine.me.value?.id }.map { m -> m to (contact(m)?.shown ?: "Somebody") } } } else null
            if (many != null && many.size > Calls.PEOPLE - 1) pick = Pick(chat, video, many)
            else if (!free || calls.fresh(chat) != null) start(chat, video, null) // back to the call that runs, or into the one of the group
            else when (val w = graph.wish(chat, video)) { null -> say("Nobody else is in this group yet."); else -> if (wish == null) wish = w }
        }
    } }
}

/** A group larger than a call: as many as it holds are rung; the rest see the call in the chat and can join while there is room. */
@Composable
private fun Choose(p: Pick, onClose: () -> Unit, onRing: (List<String>) -> Unit) = Sheet(onClose, own = true) {
    var on by remember { mutableStateOf(setOf<String>()) }
    val most = Calls.PEOPLE - 1
    Say("Whom to ring", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { heading() })
    Say("Up to $most people besides you. Everybody else in the group sees the call in the chat and can join while there is room.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
    LazyColumn(Modifier.weight(1f, false)) {
        items(p.people, { it.first }) { (id, name) ->
            val chosen = id in on
            Item(name, null, modifier = Modifier.semantics { role = Role.Checkbox; toggleableState = ToggleableState(chosen) }, enabled = chosen || on.size < most, end = { Stitched(chosen, chosen || on.size < most) }) { on = if (chosen) on - id else if (on.size < most) on + id else on }
        }
    }
    Button(if (on.isEmpty()) "Choose who to ring" else "Ring ${on.size} ${if (on.size == 1) "person" else "people"}", Modifier.fillMaxWidth().padding(16.dp), enabled = on.isNotEmpty(), icon = if (p.video) R.drawable.ic_videocam else R.drawable.ic_call) { onRing(on.toList()) }
}

/** True while the page can be seen: animations stop when the screen is off or another app covers it. */
@Composable
internal fun awake(): Boolean = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.STARTED)

@Composable
internal fun elapsed(c: Call): String {
    var t by remember { mutableLongStateOf(0) }
    val seen = awake()
    LaunchedEffect(c.since, seen) { while (c.since > 0) { t = SystemClock.elapsedRealtime() - c.since; if (!seen) break; delay(1000 - t % 1000) } }
    return length(t)
}

@Composable
private fun status(c: Call): String = when (c.stage) {
    Stage.ASKING -> if (c.video) "Incoming video call · Encrypted" else "Incoming voice call · Encrypted"
    Stage.CALLING -> if (c.seats.any { it.place == Place.RINGING }) "Ringing…" else "Calling…"
    Stage.JOINING -> "Connecting…"
    Stage.LOST -> "Reconnecting…"
    Stage.OVER -> c.note.ifEmpty { "Call ended" }
    Stage.ON -> if (c.held) "On hold" else if (c.rests) "On hold, on another call" else elapsed(c)
}

/** Does the line of a call stand over the pages? Not over a table, which shows its own strip for the call, unless somebody asks to another one. */
@Composable
fun callLine(graph: Graph): Boolean {
    val c by graph.calls.now.collectAsStateWithLifecycle()
    return c.let { it != null && it.stage != Stage.OVER && (it.atTable == null && TableStrips.shown == 0 || it.stage == Stage.ON && openAsk(it) != null) }
}

/** The strip in the app while a call goes on. */
@Composable
fun CallStrip(graph: Graph) {
    val c by graph.calls.now.collectAsStateWithLifecycle()
    val x = c.takeIf { callLine(graph) } ?: return
    val context = LocalContext.current; val acts = LocalActs.current
    // Asked to a table: the line says so, with both answers, as long as the ask stands
    val t = openAsk(x)
    if (t != null) {
        Row(Modifier.fillMaxWidth().background(Ui.c.success).clickable(onClickLabel = "Return to the call") { context.startActivity(Calls.intent(context)) }.statusBarsPadding().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Glyph(R.drawable.ic_casino, size = 18.dp, tint = Ui.c.onSuccess)
            Say(tableWords(t), Type.label, Modifier.weight(1f), Ui.c.onSuccess, 2)
            Button("Not now", kind = Btn.TONAL, small = true) { graph.calls.notNow() }
            var busy by remember(t) { mutableStateOf(false) }
            Button("Join", kind = Btn.TONAL, small = true, busy = busy) { if (!busy) { busy = true; acts.run { try { graph.joinTable(context, t)?.let { say(it) } } finally { busy = false } } } }
        }
        return
    }
    // Still ringing, and the app was opened by hand: both answers are on the line, not one touch further away
    if (x.stage == Stage.ASKING) {
        Row(Modifier.fillMaxWidth().background(Ui.c.success).clickable(onClickLabel = "Open the call") { context.startActivity(Calls.intent(context)) }.statusBarsPadding().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Glyph(if (x.video) R.drawable.ic_videocam else R.drawable.ic_call_fill, size = 18.dp, tint = Ui.c.onSuccess)
            Column(Modifier.weight(1f)) {
                Say(x.name, Type.label, color = Ui.c.onSuccess, lines = 1)
                Say(status(x).substringBefore(" \u00b7"), Type.caption, color = Ui.c.onSuccess, lines = 2)
            }
            Button("Decline", kind = Btn.TONAL, small = true) { graph.calls.decline() }
            Button("Accept", kind = Btn.TONAL, small = true) { context.startActivity(Calls.intent(context, CallActivity.ANSWER, x.id)) }
        }
        return
    }
    Row(Modifier.fillMaxWidth().background(Ui.c.success).clickable(onClickLabel = "Return to the call") { context.startActivity(Calls.intent(context)) }.statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Glyph(if (x.sharing) R.drawable.ic_screen_share else if (x.video) R.drawable.ic_videocam else R.drawable.ic_call_fill, size = 18.dp, tint = Ui.c.onSuccess)
        Say(x.name, Type.label, Modifier.weight(1f), Ui.c.onSuccess, 1)
        val reel by graph.tape.now.collectAsStateWithLifecycle()
        reel?.takeIf { it.call == x.id }?.let { ReelSign(x, it, Ui.c.onSuccess, Ui.c.onSuccess, Ui.c.onSuccess.copy(alpha = 0.55f), wide = 24.dp) }
        if (x.readBy.isNotEmpty() || x.captions.step != Written.Step.OFF) Glyph(R.drawable.ic_text_fields, size = 18.dp, tint = Ui.c.onSuccess, label = if (x.readBy.isNotEmpty()) "${x.name} has captions on" else "Captions are on")
        Say(if (x.sharing) "Sharing your screen" else status(x).substringBefore(" ·"), Type.caption, color = Ui.c.onSuccess, lines = 1)
    }
}

/** The bar in a group's chat while a call goes on there without this phone. */
@Composable
fun CallGoingOn(chat: String) {
    val calls = LocalActs.current.graph.calls
    val all by calls.live.collectAsStateWithLifecycle()
    val mine by calls.now.collectAsStateWithLifecycle()
    val l = all[chat]?.takeIf { it.until > SystemClock.elapsedRealtime() } ?: return
    if (mine?.let { it.chat == chat && it.stage != Stage.OVER } == true) return
    val call = rememberCaller()
    Row(Modifier.fillMaxWidth().background(Ui.dye.tint).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Glyph(if (l.video) R.drawable.ic_videocam else R.drawable.ic_call_fill, size = 20.dp, tint = Ui.dye.solid)
        Say(liveLine(l), Type.label, Modifier.weight(1f), Ui.c.text, 2)
        if (!l.full) Button("Join", small = true, icon = R.drawable.ic_call) { call(chat, false) }
    }
}

/** "Call going on, 3 people", and whether there is room. */
fun liveLine(l: Live) = "Call going on, ${l.people.size} ${if (l.people.size == 1) "person" else "people"}" + if (l.full) " · Full" else ""

@Composable
fun CallScreen(c: Call, small: Boolean, refused: Boolean, onAnswer: (Boolean) -> Unit, onCamera: (Boolean) -> Unit, onShare: (Boolean) -> Unit = {}, onTable: (String) -> Unit = {}, drawn: Int = unfolding(), onShrink: () -> Unit = {}) {
    val filmed = c.stage != Stage.ASKING && c.stage != Stage.OVER && (c.others.any { it.camera && it.picture != null } || c.camera)
    if (c.stage != Stage.OVER && (filmed || c.stage == Stage.ASKING)) KeepScreenOn()
    BackHandler(c.stage != Stage.OVER) { if (c.stage != Stage.ASKING) onShrink() }
    if (small) return Small(c)
    CompositionLocalProvider(LocalDrawn provides drawn) { Dyed(if (c.veiled) "" else if (c.group) c.chat else c.others.firstOrNull()?.who ?: c.chat) { Box(Modifier.fillMaxSize().background(if (filmed) Color.Black else Ui.c.bg)) {
        when {
            c.stage == Stage.ASKING -> Incoming(c, onAnswer)
            c.stage == Stage.OVER -> Over(c)
            else -> Banded(c) { Talking(c, filmed, onCamera, onShare, onShrink, onTable) }
        }
        if ((refused || c.denied.isNotEmpty()) && c.stage != Stage.OVER) Denied(c, Modifier.align(Alignment.TopCenter))
    } } }
}

/** How much of the page is drawn by now: 0 the colour, the words and the buttons, 1 the face too, 2 the woven cloth, 3 the cords. */
internal const val WHOLE = 3
internal val LocalDrawn = compositionLocalOf { WHOLE }

/**
 * Answered from a notification, the app wakes in the background, and this page is the first thing the graphics chip has to learn. With everything in one
 * picture a weak phone answered no touch for up to ten seconds, and Android ended the app and the call with it. So the page stands at once, and what is
 * costly follows, one thing in each picture: on a usual phone within the twentieth part of a second.
 */
@Composable
internal fun unfolding(): Int {
    var n by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (n < WHOLE) { withFrameNanos { }; withFrameNanos { }; n++ } } // the first one of the two is the picture that shows what came last
    return n
}

/** The woven cloth, and before it is its turn its plain colour. */
@Composable
private fun Modifier.woven(color: Color, ripple: Float = 0f, origin: Offset? = null, phase: () -> Float = { 0f }) = if (LocalDrawn.current >= 2) cloth(color, ripple, origin, phase) else background(color)

/** Android refused the camera or the microphone: said plainly, with the way to change it. */
@Composable
private fun Denied(c: Call, modifier: Modifier) {
    val context = LocalContext.current
    val text = if (c.denied == "camera") "Android is not allowing the camera, so you are calling without your picture."
        else "Android is not allowing the microphone, so the call cannot start. You can change that in the app's settings."
    Column(modifier.safeDrawingPadding().padding(top = 56.dp, start = 16.dp, end = 16.dp).widthIn(max = 520.dp).fillMaxWidth().clip(Shape.m).background(Ui.c.surface2).padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        Say(text, Type.body, color = Ui.c.text)
        Row(Modifier.align(Alignment.End)) {
            Button("Not now", kind = Btn.TEXT, small = true) { c.denied = "" }
            Button("Open settings", kind = Btn.TEXT, small = true) { Access(context).openDetails() }
        }
    }
}

/** Buttons and names step aside only in a running call with a picture of the others; on hold, connecting, reconnecting, without picture or with a screen reader they stay. */
internal fun barsMayHide(c: Call, reader: Boolean) = !reader && !c.held && c.stage == Stage.ON && c.others.any { it.camera && it.picture != null }

/** The call while nobody is filmed: cloth in the other person's colour, their name in the largest letters, their face, and two cords. */
@Composable
private fun Stage2(c: Call, line: String, note: String, low: Dp, ringing: Boolean, together: Boolean, level: Float, modifier: Modifier = Modifier, high: Dp = 0.dp, sound: Voice? = null, extra: @Composable () -> Unit = {}) = BoxWithConstraints(modifier.fillMaxSize()) {
    val dye = Ui.dye
    val still = Ui.still
    val seen = awake()
    val phase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(ringing, seen) { if (ringing && !still && seen) { val t0 = withInfiniteAnimationFrameNanos { it } - (phase.floatValue / 2.4f * 1e9f).toLong(); while (true) phase.floatValue = (withInfiniteAnimationFrameNanos { it } - t0) / 1e9f * 2.4f } }
    val space = maxHeight - low // what is left above the panel
    val flat = maxWidth > maxHeight
    // [high]: how tall the notices at the top are (on hold, an ask to a table). Upright, the words and the face make way downwards; lying down, the notices
    // have the left half and the words stand under the face.
    val told = high > 0.dp
    val beside = flat && told
    var said by remember { mutableStateOf(0.dp) } // where the words end
    val d = androidx.compose.ui.platform.LocalDensity.current
    val wish = if (space < 420.dp || told && space - said < 200.dp) 88.dp else 140.dp
    // Upright the face stands between the words and the panel: the names of many people on a small phone leave it less room, or none.
    val face = if (flat) wish else listOf(140.dp, 88.dp).firstOrNull { it <= wish && said + it + 50.dp <= space } ?: 56.dp
    val centre = if (flat) space / 2 + (if (beside) (-16).dp else 10.dp) else maxOf(space * 0.6f, 250.dp, said + face / 2 + 26.dp).coerceAtMost(space - face / 2 - if (face < 88.dp) 14.dp else 24.dp)
    val faceless = !flat && said + 12.dp > centre - face / 2 // large print on a small phone: who it is counts more than the picture
    val top by androidx.compose.animation.core.animateDpAsState(if (beside) centre + face / 2 + 4.dp else if (told) 56.dp + high + 12.dp else if (flat) 0.dp else 40.dp, Motion.snappy(true), label = "words")
    val at = with(androidx.compose.ui.platform.LocalDensity.current) { Offset(maxWidth.toPx() * (if (flat) 0.75f else 0.5f), centre.toPx()) }
    val drawn = LocalDrawn.current
    Box(Modifier.fillMaxWidth().height(space + 32.dp).woven(dye.cloth, if (ringing && !still) 0.6f else 0f, at) { phase.floatValue }) {
        Box((if (flat) Modifier.align(Alignment.TopEnd).fillMaxWidth(0.5f) else Modifier.fillMaxWidth()).fillMaxHeight()) {
            if (!beside && !faceless && drawn >= 3) Cords(ringing, together, level, centre, face, Modifier.testTag("call-cords"), awake = seen, sound = sound)
            if (!faceless && drawn >= 1) Avatar(c.key, c.name, c.face, face, Modifier.align(Alignment.TopCenter).offset(y = centre - face / 2).testTag("call-face"), group = c.group)
        }
        Column((if (beside) Modifier.fillMaxWidth(0.5f).align(Alignment.TopEnd) else if (flat) Modifier.fillMaxWidth(0.5f).align(Alignment.CenterStart).statusBarsPadding() else Modifier.fillMaxWidth().onSizeChanged { said = with(d) { it.height.toDp() } }.statusBarsPadding()).padding(start = 24.dp, end = 24.dp, top = top), horizontalAlignment = Alignment.CenterHorizontally) {
            Say(line, Type.label.copy(letterSpacing = 0.6.sp), Modifier.semantics { if (!together) liveRegion = LiveRegionMode.Polite }, dye.onCloth, align = TextAlign.Center)
            Say(c.name, if (beside || told && space - top < 230.dp) Type.title else if (c.name.length > 14 || told) Type.display else Type.callName, Modifier.padding(top = if (beside) 0.dp else 4.dp).semantics { heading() }, dye.onCloth, if (beside) 1 else 2, TextAlign.Center)
            Say(note, Type.bodySmall, Modifier.padding(top = if (beside) 0.dp else 4.dp), dye.onCloth, 2, TextAlign.Center)
            extra()
        }
    }
}

/** The caller gave up while an answer was being written: the words wait in the chat as a draft. */
@Composable
private fun KeepWords(c: Call, own: androidx.compose.runtime.MutableState<String>) {
    val a = LocalActs.current
    DisposableEffect(c) {
        onDispose {
            val t = own.value.trim()
            if (t.isEmpty() || c.stage != Stage.OVER) return@onDispose
            own.value = ""
            a.run({ a.say("What you wrote waits in the chat.") }) { chats.change(c.chat) { it.copy(draft = listOf(it.draft.trim(), t).filter(String::isNotEmpty).joinToString("\n")) } }
        }
    }
}

private val READY = listOf("I will call you back soon.", "Can you write to me instead?", "I am on my way.", "Not now, sorry.")

@Composable
private fun Incoming(c: Call, onAnswer: (Boolean) -> Unit) = Box(Modifier.fillMaxSize()) {
    val a = LocalActs.current
    var words by remember { mutableStateOf(false) }
    val begun = androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") } // closing the sheet does not lose it
    KeepWords(c, begun)
    var low by remember { mutableStateOf(270.dp) }
    val d = androidx.compose.ui.platform.LocalDensity.current
    Stage2(c, if (c.video) "Video call" else "Voice call", if (c.group) "${c.seats.find { it.who == c.caller }?.name ?: "Somebody"} is calling \u00b7 Encrypted" else "Encrypted \u00b7 " + androidx.compose.ui.res.stringResource(R.string.app_name), low, true, false, 0f)
    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { low = with(d) { it.height.toDp() } }.clip(Shape.sheet).background(Ui.c.bg).navigationBarsPadding().padding(top = 26.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Buttons(listOfNotNull("Decline", "Message".takeIf { !c.group }, "Voice only".takeIf { c.video }, "Accept"), 76.dp, Modifier.widthIn(max = 520.dp).padding(horizontal = 8.dp)) { row ->
            Round(row, R.drawable.ic_call_end, "Decline", 76.dp, Ui.c.danger, Ui.c.onDanger) { a.graph.calls.decline() }
            if (!c.group) Round(row, R.drawable.ic_chat_bubble, "Message", 56.dp, Ui.c.surface2, Ui.c.text) { words = true }
            if (c.video) Round(row, R.drawable.ic_call, "Voice only", 56.dp, Ui.c.surface2, Ui.c.text) { onAnswer(false) }
            Round(row, if (c.video) R.drawable.ic_videocam else R.drawable.ic_call_fill, "Accept", 76.dp, Ui.c.success, Ui.c.onSuccess) { onAnswer(c.video) }
        }
        KnotSlide({ a.graph.calls.decline() }, { onAnswer(c.video) }, Modifier.widthIn(max = 520.dp).padding(horizontal = 20.dp, vertical = 6.dp))
        Say("Or slide the knot left or right", Type.caption, color = Ui.c.text2)
    }
    if (words) Sheet({ words = false }) {
        var own by begun
        fun send(t: String) { own = ""; words = false; a.graph.calls.decline(); a.run { chats.send(c.chat, t) } }
        Say("Decline with a message", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { heading() })
        READY.forEach { t -> Item(t) { send(t) } }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Field(own, { own = it.take(300) }, "", Modifier.weight(1f), hint = "Write your own", single = false, lines = 3,
                keyboard = KeyboardOptions(imeAction = ImeAction.Send), actions = KeyboardActions(onSend = { if (own.isNotBlank()) send(own.trim()) }))
            SendKey("Decline and send", text = own, enabled = own.isNotBlank(), high = 48.dp) { send(own.trim()) }
        }
    }
}

/**
 * The round buttons of a call, each with its name under it, so that nobody has to guess. They share the width in equal parts, stand on one
 * line whatever their size, and their names have one size and one line: with large text on a narrow phone all of them are smaller together,
 * until the longest fits. [big]: the widest button of the row.
 */
@Composable
private fun Buttons(names: List<String>, big: Dp, modifier: Modifier = Modifier, content: @Composable RowScope.(Rowed) -> Unit) = BoxWithConstraints(modifier.fillMaxWidth()) {
    val style = Type.caption
    val measure = androidx.compose.ui.text.rememberTextMeasurer(24)
    val d = androidx.compose.ui.platform.LocalDensity.current
    val room = constraints.maxWidth / names.size - with(d) { 6.dp.roundToPx() }
    val fit = remember(names, style, room, d) {
        fun wide(x: Float) = names.maxOf { measure.measure(it, style.copy(fontSize = style.fontSize * x), softWrap = false, maxLines = 1).size.width }
        // Measured again until it fits: the gaps between the letters stay as they are, and Android enlarges small letters more than big ones.
        var x = 1f; var w = wide(x); var go = 0
        while (w > room && x > 0.3f && go++ < 12) { x *= minOf(0.98f, room.coerceAtLeast(1).toFloat() / w); w = wide(x) }
        x
    }
    Row(Modifier.fillMaxWidth()) { content(Rowed(big, if (fit < 1f) style.copy(fontSize = style.fontSize * fit, lineHeight = style.lineHeight * fit) else style)) }
}

/** What the buttons of one row have in common: the height their circles stand in, and the letters of their names. */
private class Rowed(val big: Dp, val letters: androidx.compose.ui.text.TextStyle)

/** One of them. [says]: what it does, for who hears it read out, when the name is only what it is about. */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun RowScope.Round(row: Rowed, icon: Int, name: String, size: Dp, back: Color, ink: Color, says: String = name, onLong: (() -> Unit)? = null, actions: List<Pair<String, () -> Unit>> = emptyList(), onClick: () -> Unit) = Column(
    Modifier.weight(1f).clip(Shape.s)
        .then(if (onLong == null) Modifier.clickable(onClickLabel = says, role = Role.Button, onClick = onClick) else Modifier.combinedClickable(onClickLabel = says, role = Role.Button, onLongClick = onLong, onClick = onClick))
        .semantics { if (says != name) contentDescription = says; if (actions.isNotEmpty()) customActions = actions.map { (n, act) -> androidx.compose.ui.semantics.CustomAccessibilityAction(n) { act(); true } } }
        .padding(bottom = 6.dp),
    Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally,
) {
    Box(Modifier.height(row.big), Alignment.Center) { Box(Modifier.size(size).clip(Shape.full).background(back), Alignment.Center) { Glyph(icon, tint = ink, size = if (size > 60.dp) 30.dp else 24.dp) } }
    Say(name, row.letters, color = Ui.c.text2, lines = 1, align = TextAlign.Center)
}

@Composable
private fun Talking(c: Call, filmed: Boolean, onCamera: (Boolean) -> Unit, onShare: (Boolean) -> Unit, onShrink: () -> Unit, onTable: (String) -> Unit) {
    val a = LocalActs.current
    var bars by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) } // a sheet opened from the buttons is a part of them: they stay as long as it is open
    val reader = (LocalContext.current.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE) as android.view.accessibility.AccessibilityManager).isTouchExplorationEnabled
    val calm = filmed && barsMayHide(c, reader)
    val words = rememberWords(c)
    val context = LocalContext.current
    val writing = c.writing
    // What is said about the call stands above the buttons: something new brings them back, and stays long enough to be read.
    LaunchedEffect(c.note) { if (c.note.isNotEmpty()) bars = true }
    LaunchedEffect(bars, calm, busy, writing, c.note) { if (writing) bars = true; if (calm && bars && !busy && !writing) { delay(if (c.note.isEmpty()) 4_000 else 8_000); bars = false } else if (!calm) bars = true }
    val live = c.others
    val ink = if (filmed) Color.White else Ui.dye.onCloth
    var low by remember { mutableStateOf(150.dp) }
    var rest by remember { mutableStateOf(150.dp) } // the panel with its buttons: the stage behind does not move when the keyboard comes
    var high by remember { mutableStateOf(0.dp) } // the notices at the top
    var head by remember { mutableStateOf(0.dp) } // the name and the time, higher with large text
    val d = androidx.compose.ui.platform.LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize().pointerInput(calm) { detectTapGestures { if (c.writing) c.writing = false else if (calm) bars = !bars } }) {
        val wide = maxWidth > maxHeight
        val voiceRoom = if (wide || writing) 48.dp else 84.dp // the thread of whoever speaks, between the buttons and what is written
        if (filmed) {
            val base = with(d) { WindowInsets.safeDrawing.getBottom(this).toDp() }
            Films(c, live, wide, if (writing) maxHeight else low, head, (if (bars) low else base) + 8.dp, maxHeight, bars) // while somebody writes, their own picture goes to the top and leaves the room to the words
            // One other person: their voice runs under their whole picture, just above the buttons, or at its foot when those have stepped aside.
            val foot by androidx.compose.animation.core.animateDpAsState(if (bars) low + 6.dp else 30.dp, Motion.snappy(true), label = "voice")
            live.singleOrNull()?.let { VoiceThread(it.voice, filmDye(c.key), Color.White, Modifier.align(Alignment.BottomCenter).padding(bottom = foot).fillMaxWidth().height(voiceRoom).testTag("call-voice"), who = c.name, thick = 3.5.dp) }
        }
        else Stage2(c, status(c), quality(c), rest, c.stage == Stage.CALLING, c.stage == Stage.ON, live.maxOfOrNull { it.level } ?: 0f, high = high, sound = (live.firstOrNull { it.voice.speaks } ?: live.firstOrNull())?.voice) { if (c.many && !c.veiled) People(c) }
        AnimatedVisibility(bars, Modifier.align(Alignment.TopCenter), enter = fadeIn(Motion.fast()), exit = fadeOut(Motion.fast())) {
            Row(Modifier.fillMaxWidth().onSizeChanged { head = with(d) { it.height.toDp() } }.background(if (filmed) Color.Black.copy(alpha = 0.35f) else Color.Transparent).statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(R.drawable.ic_keyboard_arrow_down, "Make the call small", tint = ink, onClick = onShrink)
                taping(c)?.let { ReelSign(c, it, ink, if (filmed) filmDye("me") else ink, if (filmed) filmDye(c.key) else ink.copy(alpha = 0.55f), Modifier.padding(start = 2.dp, end = 10.dp)) }
                if (filmed) Column(Modifier.weight(1f)) { Say(c.name, Type.titleSmall, color = ink, lines = 1); Say(status(c) + if (c.weak) " · Weak connection" else "", Type.caption, color = ink.copy(alpha = 0.85f)) } else Spacer(Modifier.weight(1f))
                if (c.camera) IconBtn(R.drawable.ic_cameraswitch, "Switch camera", tint = ink) { a.graph.calls.flip() }
            }
        }
        // The buttons and the name have stepped aside: the sign of the recording stays, small, at the edge.
        if (filmed && !bars) taping(c)?.let { ReelSign(c, it, Color.White, filmDye("me"), filmDye(c.key), Modifier.align(Alignment.TopStart).statusBarsPadding().padding(8.dp).clip(Shape.full).background(Color.Black.copy(alpha = 0.35f)).padding(horizontal = 8.dp, vertical = 5.dp), wide = 20.dp) }
        val half = wide && !filmed // lying down: the face and the words keep the right half
        Column(Modifier.align(if (half) Alignment.TopStart else Alignment.TopCenter).statusBarsPadding().then(if (half) Modifier.fillMaxWidth(0.5f) else Modifier).padding(top = 56.dp, start = 12.dp, end = 12.dp).widthIn(max = 520.dp).fillMaxWidth().onSizeChanged { high = with(d) { it.height.toDp() } }, Arrangement.spacedBy(8.dp)) {
            Waiting()
            openAsk(c)?.let { TableInvite(it, onTable) } ?: c.table?.takeIf { c.atTable == null && (it.mine || c.sat == it.room) }?.let { BackToTable(it, onTable) }
            if (c.sharing) Sharing { onShare(false) }
            if (c.held) Row(Modifier.fillMaxWidth().clip(Shape.m).background(Ui.c.surface2).padding(start = 14.dp, end = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Say("On hold while another call is active", Type.bodySmall, Modifier.weight(1f).padding(vertical = 10.dp), Ui.c.text)
                Button("Back to this call", kind = Btn.TEXT, small = true) { a.graph.calls.resume() }
            }
            else if (c.stage == Stage.ON && c.rests) Row(Modifier.fillMaxWidth().clip(Shape.m).background(Ui.c.surface2).padding(horizontal = 14.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                CordMark(Ui.dye.solid)
                Say(holdWords(c), Type.bodySmall, Modifier.weight(1f).padding(vertical = 10.dp), Ui.c.text)
            }
        }
        // What is written stands over the picture: above the buttons, or above the voice when they have stepped aside.
        val under = if (bars) low else 0.dp
        val voiceHigh = if (filmed && live.size == 1) voiceRoom else 8.dp
        WordsOver(c, words, (maxHeight - under - high - 72.dp).coerceAtLeast(72.dp), { context.startActivity(a.graph.notifier.intent("chat/${c.chat}")) }, Modifier.align(if (wide) Alignment.BottomStart else Alignment.BottomCenter).then(if (bars) Modifier else Modifier.safeBottom()).padding(start = 12.dp, end = 12.dp, bottom = under + voiceHigh + if (bars) 0.dp else 34.dp))
        AnimatedVisibility(bars, Modifier.align(Alignment.BottomCenter), enter = fadeIn(Motion.fast()), exit = fadeOut(Motion.fast())) { Box(Modifier.onSizeChanged { if (it.height > 0) { low = with(d) { it.height.toDp() }; if (!c.writing) rest = low } }) { Controls(c, words, onCamera, onShare, onTable) { busy = it; if (it) bars = true } } }
    }
}

/** What the line at the top says when somebody asks to a table. */
internal fun tableWords(t: TableAsk) = if (t.again) "${t.by} would like another round of ${app.relay.ui.gameName(t.kind)}" else "${t.by} wants to play ${app.relay.ui.gameName(t.kind)}"

/** What the one who set a table hears back: who comes (not once the game has [begun]: then they are there) and who said not now. */
internal fun answerWords(c: Call, begun: Boolean = false): String? {
    if (!c.answered || c.table?.mine != true || c.answers.isEmpty()) return null
    fun named(yes: Boolean) = c.answers.filterValues { it == yes }.keys.map { id -> c.seats.find { it.who == id }?.name ?: "Somebody" }
    val come = named(true); val not = named(false)
    return listOfNotNull(
        come.takeIf { it.isNotEmpty() && !begun }?.let { "${it.joinToString(", ")} ${if (it.size == 1) "is" else "are"} coming" },
        not.takeIf { it.isNotEmpty() }?.let { "${it.joinToString(", ")}: not now" },
    ).joinToString(" · ").ifEmpty { null }
}

/** Somebody in the call has set a game table: one touch sits down at it, and the call goes on there. */
@Composable
private fun TableInvite(t: TableAsk, onTable: (String) -> Unit) {
    val a = LocalActs.current
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(Shape.l).background(Ui.c.surface).padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(R.drawable.ic_casino, size = 24.dp, tint = Ui.dye.solid)
            Say(if (t.again) tableWords(t) else if (t.waits) "${t.by} waits at the table: ${app.relay.ui.gameName(t.kind)}" else "${t.by} has set a table: ${app.relay.ui.gameName(t.kind)}", Type.titleSmall, Modifier.weight(1f), Ui.c.text, 2)
        }
        Row(Modifier.align(Alignment.End)) {
            Button("Not now", kind = Btn.TEXT, small = true) { a.graph.calls.notNow() }
            Button("Join", kind = Btn.TEXT, small = true, busy = busy) { busy = true; a.run(onDone = { busy = false }) { graph.comeTo(t); onTable(t.room) } }
        }
    }
}

/** An ask to a table that still waits for this phone's answer: not once it sat down there, nor while it shows that table. */
internal fun openAsk(c: Call): TableAsk? = c.table?.takeIf { !it.mine && c.atTable != it.room && c.sat != it.room }

/** This phone sits at a table of this call and shows the call page: one touch goes back to the game. */
@Composable
private fun BackToTable(t: TableAsk, onTable: (String) -> Unit) {
    val low = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f // large letters: the button stands below, or the name of the game would be cut
    val back: @Composable () -> Unit = { Button("Back to the table", kind = Btn.TEXT, small = true) { onTable(t.room) } }
    Column(Modifier.fillMaxWidth().clip(Shape.l).background(Ui.c.surface).padding(start = 14.dp, end = 6.dp, top = if (low) 12.dp else 6.dp, bottom = if (low) 4.dp else 6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(R.drawable.ic_casino, size = 24.dp, tint = Ui.dye.solid)
            Say("At the table: ${app.relay.ui.gameName(t.kind)}", Type.titleSmall, Modifier.weight(1f), Ui.c.text, 2)
            if (!low) back()
        }
        if (low) Box(Modifier.align(Alignment.End)) { back() }
    }
}

/** A second call rings inside this one: who it is, and the two answers. */
@Composable
private fun Waiting() {
    val calls = LocalActs.current.graph.calls
    val w by calls.waiting.collectAsStateWithLifecycle()
    val x = w ?: return
    Dyed(if (x.veiled) "" else if (x.group) x.chat else x.caller) {
        Column(Modifier.fillMaxWidth().clip(Shape.l).background(Ui.c.surface).padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 4.dp).semantics { liveRegion = LiveRegionMode.Assertive }) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(x.key, x.name, x.face, 40.dp, group = x.group)
                Column(Modifier.weight(1f)) {
                    Say(x.name, Type.titleSmall, color = Ui.c.text, lines = 1)
                    Say(if (x.video) "Video call waiting" else "Call waiting", Type.caption, color = Ui.dye.solid, lines = 1)
                }
            }
            Row(Modifier.align(Alignment.End)) {
                Button("Decline", kind = Btn.TEXT, small = true) { calls.declineWaiting() }
                Button("End and answer", kind = Btn.TEXT, small = true) { calls.endAndAnswer(x.id) }
            }
        }
    }
}

/** While the screen is shared: a clear mark, and one touch ends it. */
@Composable
private fun Sharing(onStop: () -> Unit) = Row(Modifier.fillMaxWidth().clip(Shape.full).background(Ui.c.danger).padding(start = 16.dp, end = 6.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    Glyph(R.drawable.ic_screen_share, size = 20.dp, tint = Ui.c.onDanger)
    Say("Everybody in the call sees your screen", Type.label, Modifier.weight(1f).padding(vertical = 12.dp), Ui.c.onDanger, 2)
    Box(Modifier.clip(Shape.full).background(Ui.c.onDanger).clickable(onClickLabel = "Stop sharing your screen", role = Role.Button, onClick = onStop).padding(horizontal = 14.dp, vertical = 8.dp)) { Say("Stop", Type.label, color = Ui.c.danger, lines = 1) }
}

/** The others wait, this phone does not: said with the reason, for nobody hears what is spoken now. */
internal fun holdWords(c: Call) = (if (c.many) "Everybody else is" else "${c.name} is") + " on another call. This one is on hold, and nobody hears you until it goes on."

private fun quality(c: Call) = when { c.stage != Stage.ON -> " "; c.waits -> " "; c.others.isEmpty() -> "Waiting for the others"; c.others.any { it.rests } -> "Weak connection, picture paused"; c.weak -> "Weak connection"; c.helps > 0 -> "Your phone connects others in this call"; else -> "Good connection · Encrypted" }

@Composable
private fun People(c: Call) = Column(Modifier.padding(top = 12.dp).testTag("people"), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
    val ink = Ui.dye.onCloth
    // Of many only a few names have room: whoever speaks is among them, and a touch shows all.
    val low = LocalConfiguration.current.screenHeightDp < 640; val large = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
    val hangs = c.seats.count { it.place != Place.GONE } + 1 > FRINGE
    val most = if (low && large && hangs) 2 else if (low || large) 3 else 6
    val seats = c.seats.toList()
    val spoke = remember { HashMap<String, Long>() }
    val stand = remember { arrayOf(emptyList<String>()) }
    val here = seats.filter { it.place != Place.GONE }.map { it.who }
    val speak = seats.filter { it.voice.speaks }.map { it.who }
    val names = remember(here, speak, most) { val t = android.os.SystemClock.elapsedRealtime(); speak.forEach { spoke[it] = t }; inFront(stand[0], here, speak, most) { spoke[it] ?: 0L }.also { stand[0] = it } }
    val few = if (seats.size <= most) seats else names.mapNotNull { n -> seats.find { it.who == n } }
    var all by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(6.dp)) { few.forEach { s ->
        Row(Modifier.clip(Shape.full).background(ink.copy(alpha = 0.14f)).voiceFrame(s.voice, ink, 100.dp /* round at both ends, however high large letters make it: more than half of the height is never taken */).padding(start = 4.dp, end = 10.dp, top = 3.dp, bottom = 3.dp).semantics(mergeDescendants = true) { if (s.voice.speaks) stateDescription = "Speaking" }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Avatar(s.who, s.name, s.avatar, 22.dp)
            Say(s.name.substringBefore(' ') + place(s).let { if (it.isEmpty()) "" else ", $it" }, Type.caption, color = ink, lines = 1)
        }
    }
    if (few.size < seats.size && !hangs) Row(Modifier.clip(Shape.full).background(ink.copy(alpha = 0.14f)).clickable(role = Role.Button, onClickLabel = "Show everybody in the call") { all = true }.heightIn(min = 28.dp).padding(horizontal = 12.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) { Say("${seats.size - few.size} more", Type.caption, color = ink, lines = 1) }
    }
    if (hangs) Column(Modifier.fillMaxWidth().clip(Shape.s).clickable(role = Role.Button, onClickLabel = "Show everybody in the call") { all = true }.heightIn(min = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Fringe(c, if (low) 26.dp else 40.dp)
        if (few.size < seats.size) Say("${seats.size - few.size} more", Type.caption, color = ink, lines = 1)
    }
    if (all) Everybody(c) { all = false }
}

/** With more people than this in a call, everybody hangs in its fringe. */
private const val FRINGE = 8

/** Somebody in the fringe. */
private class Hanging(val voice: Voice, val color: Color, val there: Boolean, val muted: Boolean, val open: androidx.compose.runtime.State<Float>)

/**
 * Everybody in a call of many, also this person, as the fringe of its cloth: a short thread for each, in their colour. Whoever speaks has a longer and
 * brighter one, that goes with their voice; who is muted has no knot at its end, and who is not there yet hangs dashed. It moves only while somebody
 * speaks. [row]: how high one row is; there are as many rows as the width asks for.
 */
@Composable
private fun Fringe(c: Call, row: Dp) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val ink = Ui.dye.onCloth; val still = Ui.still
    val all = c.seats.filter { it.place != Place.GONE }.map { s -> key(s.who) { Hanging(s.voice, filmDye(s.who), s.place == Place.ON, s.muted, opening(s.voice)) } } + Hanging(c.voice, filmDye("me"), true, c.muted, opening(c.voice))
    val time = beats(!still && all.any { it.voice.speaks })
    val rows = ((all.size - 1) / (maxWidth / 13.dp).toInt().coerceAtLeast(1)) + 1; val each = (all.size + rows - 1) / rows
    Canvas(Modifier.fillMaxWidth().height(row * rows + 4.dp)) {
        val now = time.longValue; val high = row.toPx(); val step = minOf(size.width / each, 24.dp.toPx()); val left = (size.width - step * (each - 1)) / 2
        repeat(rows) { r -> thread(Offset(left - step * 0.4f, r * high + 2.dp.toPx()), Offset(size.width - left + step * 0.4f, r * high + 2.dp.toPx()), ink.copy(alpha = 0.7f), 1.8.dp.toPx()) }
        all.forEachIndexed { i, p ->
            val a = Offset(left + step * (i % each), (i / each) * high + 2.dp.toPx())
            if (!p.there) return@forEachIndexed thread(a, a + Offset(0f, high * 0.55f), ink.copy(alpha = 0.6f), 1.8.dp.toPx(), effect = future())
            val open = p.open.value; val color = lerp(p.color, Color.White, 0.3f + 0.45f * open)
            val b = a + Offset(0f, high * (0.44f + open * (if (still) 0.28f else 0.14f + 0.22f * p.voice.near(1 - p.voice.since(now))))); val w = (2.8f + 1.2f * open).dp.toPx()
            drawLine(Color.Black.copy(alpha = 0.22f), a + Offset(0.3f * w, 0.5f * w), b + Offset(0.3f * w, 0.5f * w), w, StrokeCap.Round); drawLine(color, a, b, w, StrokeCap.Round)
            if (!p.muted) drawCircle(color, 1.35f * w, b)
        }
    }
}

/** 1 while they speak, 0 while they do not, and the short way between. */
@Composable
private fun opening(v: Voice) = animateFloatAsState(if (v.speaks) 1f else 0f, if (Ui.still) snap() else tween(if (v.speaks) 160 else 420), label = "speaks")

/** The time thirty times a second, only while [on] and while the page is seen. */
@Composable
private fun beats(on: Boolean): androidx.compose.runtime.LongState {
    val seen = awake()
    val t = remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    LaunchedEffect(on, seen) { if (on && seen) { var last = 0L; while (true) withInfiniteAnimationFrameNanos { if (it - last > 30_000_000) { last = it; t.longValue = System.nanoTime() } } } }
    return t
}

private fun place(s: Seat) = when (s.place) { Place.ASKED -> "calling"; Place.RINGING -> "ringing"; Place.JOINING -> "connecting"; Place.ON -> if (s.held) "on hold, on another call" else if (s.muted) "muted" else ""; Place.LOST -> "reconnecting"; Place.GONE -> "not in the call" }
/** What the list of everybody adds: through whose phone they are reached. */
private fun reached(s: Seat) = listOfNotNull(place(s).ifEmpty { null }, if (s.place == Place.ON && s.through.isNotEmpty()) "reached through ${s.through}" else null).joinToString(", ")

/** Who of [all] stands in front, [most] of them: nobody moves until somebody else speaks, who then takes the place of the one who has been silent longest. */
internal fun inFront(front: List<String>, all: List<String>, speak: List<String>, most: Int, spoke: (String) -> Long): List<String> {
    val out = front.filter { it in all }.take(most).toMutableList()
    for (who in speak) if (who in all && who !in out) {
        if (out.size < most) out += who
        else out.indices.filter { out[it] !in speak }.minByOrNull { spoke(out[it]) }?.let { out[it] = who }
    }
    all.filter { it !in out }.take(most - out.size).forEach { out += it }
    return out
}

/** Everybody in a call of many, with what they are doing. */
@Composable
private fun Everybody(c: Call, onClose: () -> Unit) = Sheet(onClose, own = true) {
    Say("In the call", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { heading() })
    val here = c.seats.count { it.place == Place.ON } + 1
    Say("$here in this call, you included. Up to ${c.most} can talk" + if (c.old) ", because somebody here has an older version of the app." else ".", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
    LazyColumn(Modifier.weight(1f, false).padding(top = 8.dp)) {
        items(c.seats.sortedBy { it.place == Place.GONE }, { it.who }) { s ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).semantics(mergeDescendants = true) { if (s.voice.speaks) stateDescription = "Speaking" }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Box(Modifier.voiceFrame(s.voice, filmDye(s.who), 20.dp)) { Avatar(s.who, s.name, s.avatar, 40.dp) }
                Column(Modifier.weight(1f)) { Say(s.name, Type.body, lines = 1); reached(s).let { if (it.isNotEmpty()) Say(it.replaceFirstChar(Char::uppercase), Type.caption, color = Ui.c.text2, lines = 1) } }
            }
        }
    }
}

/** Tells the call how large this picture of somebody is on the screen, as long as its page can be seen: nobody sends more than is shown. [most]: its size, when it only changes for moments. */
@Composable
internal fun Modifier.watching(track: Any?, shows: ((Any, Any?, Int) -> Unit)?, most: Int = 0): Modifier {
    if (shows == null) return this
    val me = remember { Any() }
    val seen = awake()
    var px by remember { mutableStateOf(0) }
    val size = if (most > 0) most else px
    LaunchedEffect(track, seen, size) { shows(me, if (seen) track else null, size) }
    DisposableEffect(me) { onDispose { shows(me, null, 0) } }
    return if (most > 0) this else onSizeChanged { px = maxOf(it.width, it.height) }
}

@Composable
internal fun Film(t: Any?, mirror: Boolean, modifier: Modifier) = AndroidView({ VideoView(it) }, modifier, update = { it.show(t as? VideoTrack, mirror) }, onRelease = { it.show(null, false) })

/** [under]: how high the buttons stand, for one's own small picture; [head]: how far down the name reaches; [foot]: what covers the lowest names in a [room] of this height. */
@Composable
private fun Films(c: Call, live: List<Seat>, wide: Boolean, under: Dp, head: Dp, foot: Dp, room: Dp, open: Boolean) {
    val mine = LocalActs.current.graph.calls.room?.self
    val shows = LocalActs.current.graph.calls::shows
    val film = LocalFilm.current
    if (live.size <= 1) {
        val s = live.firstOrNull()
        val seen = s != null && s.shown
        // Once somebody has answered, the page is theirs: without their picture their cloth and their face, never one's own face with their sign on it.
        if (s != null && (seen || c.stage == Stage.ON)) {
            // Their face stands in the middle of what is left between the name and the panel below, also while somebody writes above the keyboard.
            val free = room - head - foot
            val from by androidx.compose.animation.core.animateDpAsState(foot.coerceIn(0.dp, room), Motion.snappy(true), label = "face")
            BoxWithConstraints(Modifier.fillMaxSize().woven(Ui.dye.cloth).padding(top = head, bottom = from), Alignment.Center) {
                val clear = if (c.camera) (maxWidth - 240.dp).coerceAtLeast(56.dp) else maxWidth // on a narrow phone it stays clear of one's own picture, 96 wide and 16 from the edge
                val face = @Composable { Avatar(c.key, c.name, c.face, minOf(clear, if (free < 150.dp) 56.dp else if (free < 260.dp) 88.dp else if (seen) 96.dp else 120.dp), Modifier.testTag("film-face"), group = c.group) } // also until the first picture is there
                // Why there is no picture stands under the face; on a phone lying down there is no room below, but beside it.
                if (!seen && free < 190.dp && clear >= 320.dp) Row(Modifier.widthIn(max = clear), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { face(); Say(pictureless(c, s), Type.body, Modifier.weight(1f, false), Ui.dye.onCloth, 2) }
                else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    face()
                    if (!seen && free >= 190.dp) Say(pictureless(c, s), Type.body, color = Ui.dye.onCloth, align = TextAlign.Center)
                }
            }
            if (seen) film(s.picture, false, Modifier.watching(s.picture, shows).fillMaxSize().semantics { contentDescription = "Video of ${s.name}" })
            if (c.camera) Corner(under, head) {
                film(mine, c.front, Modifier.fillMaxSize().semantics { contentDescription = if (s.unsent) "Your own video, paused for the others" else "Your own video" })
                if (s.unsent) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).testTag("own-paused"), Alignment.Center) { Glyph(R.drawable.ic_videocam_off, size = 28.dp, tint = Color.White) }
                VoiceThread(c.voice, filmDye("me"), Color.White, Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(28.dp).testTag("own-voice"), thick = 2.dp)
            }
        } else { film(mine, c.front, Modifier.fillMaxSize().semantics { contentDescription = "Your own video" }); Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)), Alignment.Center) { Avatar(c.key, c.name, c.face, 96.dp, group = c.group) } }
        return
    }
    // Somebody more may stand here for the moment until everybody's camera rests: whoever films goes first.
    val all: List<Seat?> = (if (live.size < Calls.VIDEO_PEOPLE) live else live.sortedByDescending { it.shown }.take(Calls.VIDEO_PEOPLE - 1)) + listOf(null) // the last one is this phone
    val rows = if (wide) all.chunked(if (all.size > 4) (all.size + 1) / 2 else all.size) else all.chunked(if (all.size > 3) 2 else 1)
    // Many low parts: they stand between the name and the buttons, or a whole row would be behind those; they take the page when the buttons step aside.
    val tight = rows.size > if (wide) 1 else 2
    val top by androidx.compose.animation.core.animateDpAsState(if (tight && open) head else 0.dp, Motion.snappy(true), label = "first row")
    val base by androidx.compose.animation.core.animateDpAsState(if (tight && open) (foot - 8.dp).coerceIn(0.dp, room / 2) else 0.dp, Motion.snappy(true), label = "last row")
    val tall = room - top - base
    // How much of a part its name takes: as high as it stands there, for large text does not grow by one measure.
    var named by remember { mutableStateOf(0.dp) }
    val dots = androidx.compose.ui.platform.LocalDensity.current
    val plate = maxOf(30.dp, named + 10.dp)
    // The names of the lowest row stand above the buttons, and go down when those step aside.
    val lift by androidx.compose.animation.core.animateDpAsState(if (tight && open) 8.dp else foot.coerceAtMost(room / rows.size - 42.dp).coerceAtLeast(8.dp), Motion.snappy(true), label = "names")
    // What each part is at its largest: this much of a picture is asked for, and it stays the same while the buttons come and go.
    val most = with(androidx.compose.ui.platform.LocalDensity.current) { maxOf((room / rows.size).roundToPx(), (LocalConfiguration.current.screenWidthDp.dp / rows[0].size).roundToPx()) }
    // The pictures are patches of one cloth: a seam holds them together, and round whoever speaks it is sewn in their colour.
    val sewn = all.map { s -> key(s?.who ?: "me") { Hanging(s?.voice ?: c.voice, filmDye(s?.who ?: "me"), true, false, opening(s?.voice ?: c.voice)) } }
    val still = Ui.still; val time = beats(!still && sewn.any { it.voice.speaks }); val cloth = Ui.dye.cloth
    Column(Modifier.fillMaxSize().padding(top = top, bottom = base).background(cloth).drawWithContent { drawContent(); patches(rows.map { it.size }, 2.dp.toPx(), sewn, cloth, if (still) null else time.longValue) }, Arrangement.spacedBy(2.dp)) { rows.forEachIndexed { n, row -> Row(Modifier.weight(1f).fillMaxWidth(), Arrangement.spacedBy(2.dp)) { row.forEach { s ->
        val voice = s?.voice ?: c.voice; val dye = filmDye(s?.who ?: "me")
        val on = if (s == null) c.camera else s.shown
        Box(Modifier.weight(1f).fillMaxHeight().then(if (on) Modifier.background(Color(0xFF1B1A20)) else Modifier.woven(dyeOf(s?.who ?: "me").cloth)), Alignment.Center) {
            if (on) film(if (s == null) mine else s.picture, s == null && c.front, (if (s != null) Modifier.watching(s.picture, shows, most) else Modifier).fillMaxSize())
            else { // a face stands whole in what can be seen of its part, between the name of the call and the buttons; where that is too little, the name alone says who it is
                val above = if (n == 0 && !tight) head else 0.dp; val below = if (tight) plate + (if (n == rows.lastIndex) lift - 8.dp else 0.dp) else if (n == rows.lastIndex) (lift - 8.dp).coerceAtLeast(0.dp) else 0.dp
                val free = tall / rows.size - above - below
                if (free >= if (tight) 36.dp else 52.dp) Box(Modifier.fillMaxSize().padding(top = above, bottom = below), Alignment.Center) { Avatar(s?.who ?: "me", s?.name ?: "You", s?.avatar, minOf(72.dp, free - 8.dp), Modifier.testTag("face-${s?.who ?: "me"}")) }
            }
            // The voice comes out of the name and runs to the edge of the picture.
            Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = if (n == rows.lastIndex) lift else 8.dp), verticalAlignment = Alignment.CenterVertically) { Row(Modifier.weight(if (s?.muted ?: c.muted) 8f else 3f, false).testTag("name-${s?.who ?: "me"}").onSizeChanged { val h = with(dots) { it.height.toDp() }; if (h != named) named = h }.clip(Shape.full).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 8.dp, vertical = 3.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { if (s?.muted ?: c.muted) Glyph(R.drawable.ic_mic_off, size = 12.dp, tint = Color.White, label = "Muted"); if (s?.rests ?: unseenWords(c).isNotEmpty()) Glyph(R.drawable.ic_wifi_off, size = 12.dp, tint = Color.White, label = "Picture paused"); (s?.name ?: if (c.sharing) "You, sharing your screen" else "You").let { if (dots.fontScale > 1.7f) Whole(it, Type.caption, color = Color.White, least = 0.5f) else Say(it, Type.caption, color = Color.White, lines = 1) } }
                Box(Modifier.weight(2f).heightIn(min = 30.dp)) { VoiceThread(voice, dye, Color.White, Modifier.fillMaxWidth().height(30.dp).testTag("voice-${s?.who ?: "me"}"), Out.START, if (s == null) "" else s.name, 2.5.dp) }
            }
        }
    } } } }
}

/** The seams between the pictures of a call, [row] by row so many side by side with a [gap] between them; round whoever speaks the seam is in their colour and swells with the voice. */
private fun DrawScope.patches(row: List<Int>, gap: Float, all: List<Hanging>, cloth: Color, now: Long?) {
    val high = (size.height - gap * (row.size - 1)) / row.size
    val dash = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 5.dp.toPx())); val cream = Color(0xFFF8F6F1)
    // Dark below and light above: it is seen on a bright picture and on a dark one.
    fun seam(a: Offset, b: Offset) { drawLine(lerp(cloth, Color.Black, 0.35f), a, b, 4.dp.toPx()); drawLine(cream.copy(alpha = 0.9f), a, b, 1.8.dp.toPx(), StrokeCap.Round, dash) }
    fun patch(r: Int, k: Int): Rect { val w = (size.width - gap * (row[r] - 1)) / row[r]; return Rect(Offset(k * (w + gap), r * (high + gap)), Size(w, high)) }
    for (r in row.indices) {
        for (k in 0 until row[r] - 1) patch(r, k).let { seam(Offset(it.right + gap / 2, it.top), Offset(it.right + gap / 2, it.bottom)) }
        if (r < row.lastIndex) patch(r, 0).let { seam(Offset(0f, it.bottom + gap / 2), Offset(size.width, it.bottom + gap / 2)) }
    }
    var i = 0
    for (r in row.indices) for (k in 0 until row[r]) {
        val p = all.getOrNull(i++) ?: continue; val open = p.open.value
        if (open <= 0f) continue
        val w = 3.dp.toPx() * (1f + if (now == null) 0.4f else p.voice.near(1 - p.voice.since(now)))
        val q = patch(r, k).inflate(gap / 2).let { Rect(maxOf(it.left, w / 2 + gap), maxOf(it.top, w / 2 + gap), minOf(it.right, size.width - w / 2 - gap), minOf(it.bottom, size.height - w / 2 - gap)) }
        drawRect(lerp(cloth, Color.Black, 0.35f), q.topLeft, q.size, open, Stroke(w + 2.5.dp.toPx()))
        drawRect(p.color, q.topLeft, q.size, open, Stroke(w, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(11.dp.toPx(), 4.dp.toPx() + w))))
    }
}

/** This phone's own picture: drag it to any corner. [under] is how high the buttons at the bottom stand; it keeps above them, and goes along when they grow or the page is turned. [head]: it hangs below the name and the time. */
@Composable
private fun Corner(under: Dp, head: Dp, content: @Composable BoxScope.() -> Unit) = BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
    val scope = rememberCoroutineScope()
    val d = androidx.compose.ui.platform.LocalDensity.current
    val foot = with(d) { androidx.compose.foundation.layout.WindowInsets.safeDrawing.getBottom(this).toDp() } // the buttons count from the edge of the screen, this from the edge that can be seen
    val sky = with(d) { androidx.compose.foundation.layout.WindowInsets.safeDrawing.getTop(this).toDp() }
    val top = with(d) { maxOf(52.dp, head - sky - 4.dp).toPx() }
    // On a phone that lies down there may be no lower place at all: then it stays at the top, and grows smaller rather than reach behind the buttons.
    val between = maxHeight - (under - foot).coerceAtLeast(0.dp) - with(d) { top.toDp() }
    val tall = if (between <= 0.dp) 128.dp else between.coerceIn(96.dp, 128.dp) // nothing between: somebody writes, and it keeps its size at the top
    val broad = tall * 0.75f
    val most = with(d) { Offset((maxWidth - broad).toPx().coerceAtLeast(0f), (maxHeight - tall - (under - foot).coerceAtLeast(0.dp)).toPx().coerceAtLeast(top)) }
    val at = remember { Animatable(Offset(most.x, top), Offset.VectorConverter) }
    var left by remember { mutableStateOf(false) }
    var low by remember { mutableStateOf(false) }
    fun home() = Offset(if (left) 0f else most.x, if (low) most.y else top)
    LaunchedEffect(most, top) { if (at.value != home()) at.animateTo(home(), Motion.soft()) }
    Box(Modifier.offset { IntOffset(at.value.x.roundToInt(), at.value.y.roundToInt()) }.size(broad, tall).clip(Shape.m).background(Color.Black).testTag("own-small").pointerInput(most, top) {
        detectDragGestures(onDragEnd = { left = at.value.x <= most.x / 2; low = at.value.y > (most.y + top) / 2; scope.launch { at.animateTo(home(), Motion.soft()) } }) { x, by -> x.consume(); scope.launch { at.snapTo(Offset((at.value.x + by.x).coerceIn(0f, most.x), (at.value.y + by.y).coerceIn(top, most.y))) } }
    }) { content() }
}

@Composable
private fun Controls(c: Call, words: Words, onCamera: (Boolean) -> Unit, onShare: (Boolean) -> Unit, onTable: (String) -> Unit, onBusy: (Boolean) -> Unit) {
    val a = LocalActs.current
    val calls = a.graph.calls
    val context = LocalContext.current
    val ways by calls.route.ways.collectAsStateWithLifecycle()
    val way by calls.route.now.collectAsStateWithLifecycle()
    var pick by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    var games by remember { mutableStateOf(false) }
    var seen by remember { mutableStateOf(false) } // what the others see: front, back, or the screen
    val tick = app.relay.ui.haptics()
    val told = rememberTold()
    val open = pick || more || games || seen || adding != null || c.captions.sheet // every sheet below
    LaunchedEffect(open) { onBusy(open) }
    val p = Ui.c
    fun home(target: String) { context.startActivity(a.graph.notifier.intent(target)) }
    fun lens(front: Boolean) { if (c.camera) { if (c.front != front) calls.flip() } else { c.front = front; onCamera(true) } }
    val looks = listOf("Front camera" to { lens(true) }, "Back camera" to { lens(false) }, (if (c.sharing) "Stop sharing your screen" else "Share your screen") to { onShare(!c.sharing) })
    Column(Modifier.fillMaxWidth().widthIn(max = 560.dp).clip(Shape.sheet).background(p.bg).padding(top = 18.dp).safeBottom(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (c.note.isNotEmpty()) Say(c.note, Type.bodySmall, Modifier.padding(bottom = 10.dp, start = 16.dp, end = 16.dp), p.warn, align = TextAlign.Center)
        if (c.writing) WriteLine(c, words)
        else if (c.stage == Stage.ON && !c.held) WriteHandle(c, words, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp))
        // The buttons do what they show, even when a headset has changed it in the very moment of the touch.
        val off = c.muted; val films = c.camera
        val mute = if (off) "Unmute" else "Mute"
        val sound = when (way?.kind) { Route.Kind.BLUETOOTH -> "Bluetooth"; Route.Kind.WIRED -> "Headset"; else -> "Speaker" }
        if (!c.writing) Buttons(listOf(mute, sound, "Video", "More", "End"), 60.dp, Modifier.padding(horizontal = 8.dp)) { row ->
            @Composable fun flat(icon: Int, name: String, on: Boolean, says: String = name, act: () -> Unit) = Round(row, icon, name, 56.dp, if (on) p.ink else p.surface2, if (on) p.onInk else p.text, says = says, onClick = act)
            flat(if (off) R.drawable.ic_mic_off else R.drawable.ic_mic, mute, off) { calls.mute(!off, c.id) }
            flat(when (way?.kind) { Route.Kind.BLUETOOTH -> R.drawable.ic_bluetooth; Route.Kind.WIRED -> R.drawable.ic_headphones; else -> R.drawable.ic_volume_up }, sound, way.away, if (way.away) "$sound on" else sound) {
                if (ways.size > 2) pick = true else ways.find { it != way }?.let(calls.route::choose)
            }
            // A long press chooses what the others see; the screen is shared from there, out of the way. Screen readers get the same as actions.
            Round(row, if (films) R.drawable.ic_videocam else R.drawable.ic_videocam_off, "Video", 56.dp, if (films) p.ink else p.surface2, if (films) p.onInk else p.text, says = if (films) "Stop video" else "Video",
                onLong = { tick.play(app.relay.ui.Tap.LONG); seen = true }, actions = looks) { onCamera(!films) }
            flat(R.drawable.ic_more_vert, "More", false) { more = true }
            Round(row, R.drawable.ic_call_end, "End", 60.dp, p.danger, p.onDanger) { calls.hangUp() }
        }
        Spacer(Modifier.height(12.dp))
    }
    if (seen) Sheet({ seen = false }) {
        Say("What the others see", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { heading() })
        Item("Front camera", null, R.drawable.ic_videocam) { seen = false; lens(true) }
        Item("Back camera", null, R.drawable.ic_cameraswitch) { seen = false; lens(false) }
        if (c.sharing) Item("Stop sharing your screen", null, R.drawable.ic_screen_share) { seen = false; onShare(false) }
        else Item("Share your screen", "Android asks first. Everybody in the call sees what is on your screen.", R.drawable.ic_screen_share) { seen = false; onShare(true) }
    }
    if (pick) Sheet({ pick = false }) { Say("Sound from", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp)); ways.forEach { w -> Choice(w.name, null, w == way) { pick = false; calls.route.choose(w) } } }
    if (more) Sheet({ more = false }) {
        if (c.since > 0) { val runs = taping(c) != null; Item(if (runs) "Stop recording" else "Record this call", if (runs) "The call goes on. What is recorded stays." else "Only on this phone. The others are not told.", if (runs) R.drawable.ic_stop else R.drawable.ic_record) { more = false; if (runs) a.graph.tape.hand(c, false) else told { a.graph.tape.hand(c, true) } } }
        CaptionItem(c) { more = false }
        Item("Open the chat", "The call goes on", R.drawable.ic_chat_bubble) { more = false; home("chat/${c.chat}") }
        c.table?.takeIf { openAsk(c) == null && c.atTable == null }?.let { t -> Item("Back to the ${app.relay.ui.gameName(t.kind)} table", "The call goes on at the table", R.drawable.ic_casino) { more = false; onTable(t.room) } }
        Item("Play a game together", "Everybody in the call is asked to sit down. The call goes on at the table.", R.drawable.ic_casino) { more = false; games = true }
        if (c.many && c.seats.any { !it.here }) Item("Ring the others again", c.seats.filter { !it.here }.joinToString(", ") { it.name }, R.drawable.ic_group_add) { more = false; calls.ringAgain() }
        if (c.others.size < c.most - 1) Item("Add somebody", if (c.group) "Somebody from the group" else "One of your contacts joins the call", R.drawable.ic_person_add) { more = false; a.run { adding = calls.candidates() } }
        if (c.sharing) Item("Stop sharing your screen", null, R.drawable.ic_screen_share) { more = false; onShare(false) }
        if (c.many) c.others.forEach { s -> Item(s.name, if (s.rests) "Weak connection, picture paused" else if (s.weak) "Weak connection" else if (s.held) "On hold, on another call" else if (s.muted) "Muted" else "In the call", R.drawable.ic_person) }
    }
    CaptionSheet(c)
    if (games) Sheet({ games = false }, own = true) {
        Say("Play over the call", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { heading() })
        Column(Modifier.verticalScroll(rememberScrollState())) {
            app.relay.games.gameKinds.filter { it in CALL_GAMES }.forEach { k -> Item( // in the order of the Play page
                app.relay.ui.gameName(k), app.relay.games.about(k), end = { app.relay.games.Emblem(k, 36.dp, app.relay.games.gameDye(k).solid) }) { games = false; a.run { onTable(graph.setTable(k)) } } }
        }
    }
    adding?.let { list -> Add(list, c.most - 1 - c.others.size, { adding = null }) { who -> adding = null; calls.add(who) } }
}

/** Whom to add to the running call. */
@Composable
private fun Add(people: List<Pair<String, String>>, room: Int, onClose: () -> Unit, onAdd: (List<String>) -> Unit) = Sheet(onClose, own = true) {
    var on by remember { mutableStateOf(setOf<String>()) }
    Say("Add somebody", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { heading() })
    if (people.isEmpty()) Say("Everybody you could add is in the call already.", Type.body, Modifier.padding(horizontal = 20.dp, vertical = 12.dp), Ui.c.text2)
    else {
        Say(if (room == 1) "Room for one more person." else "Room for $room more people.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
        LazyColumn(Modifier.weight(1f, false)) {
            items(people, { it.first }) { (id, name) ->
                val chosen = id in on
                Item(name, null, modifier = Modifier.semantics { role = Role.Checkbox; toggleableState = ToggleableState(chosen) }, enabled = chosen || on.size < room, end = { Stitched(chosen, chosen || on.size < room) }) { on = if (chosen) on - id else if (on.size < room) on + id else on }
            }
        }
        Button(if (on.isEmpty()) "Choose who to ring" else "Ring ${on.size} ${if (on.size == 1) "person" else "people"}", Modifier.fillMaxWidth().padding(16.dp), enabled = on.isNotEmpty(), icon = R.drawable.ic_call) { onAdd(on.toList()) }
    }
}

@Composable
private fun Over(c: Call) {
    val calls = LocalActs.current.graph.calls
    val again = rememberCaller()
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(vertical = 24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(156.dp), Alignment.Center) { LetGo(c, Modifier.matchParentSize()); Avatar(c.key, c.name, c.face, 112.dp, group = c.group) }
        Say(c.name, Type.display, Modifier.padding(top = 4.dp, start = 24.dp, end = 24.dp), align = TextAlign.Center, lines = 2)
        Say(c.note.ifEmpty { "Call ended" }, Type.body, Modifier.padding(top = 6.dp, start = 24.dp, end = 24.dp).widthIn(max = 420.dp).semantics { liveRegion = LiveRegionMode.Polite }, Ui.c.text2, align = TextAlign.Center)
        if (c.kept) Say("What you wrote waits in the chat.", Type.bodySmall, Modifier.padding(top = 6.dp, start = 24.dp, end = 24.dp).widthIn(max = 420.dp), Ui.c.text2, align = TextAlign.Center)
        if (c.note.isNotEmpty()) { Spacer(Modifier.height(28.dp)); Button("Call again", Modifier.padding(horizontal = 24.dp).widthIn(max = 420.dp), icon = R.drawable.ic_call) { c.stays = true; again(c.chat, c.chosen) }; Button("Close", kind = Btn.TEXT) { calls.close() } }
    }
}

/** The cord of the call lets go of the face: both ends fall and stay where they fell. */
@Composable
private fun LetGo(c: Call, modifier: Modifier) {
    val still = Ui.still
    val dye = Ui.dye.solid; val other = Ui.c.lineStrong; val ground = Ui.c.bg
    val fall = remember(c) { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(c) { if (fall.value < 1f) fall.animateTo(1f, androidx.compose.animation.core.tween(900, easing = app.relay.ui.Film.glide)) }
    androidx.compose.foundation.Canvas(modifier.testTag("call-ends")) {
        val t = fall.value; val mid = size.width / 2; val y = size.height / 2
        for (side in listOf(-1, 1)) {
            val end = Offset(mid + side * (62.dp.toPx() + 26.dp.toPx() * t), y + 44.dp.toPx() * t)
            val p = androidx.compose.ui.graphics.Path().apply {
                moveTo(mid + side * (mid + 6.dp.toPx()), y - 8.dp.toPx())
                cubicTo(mid + side * mid * 0.74f, y - 8.dp.toPx(), end.x + side * 34.dp.toPx(), end.y + 10.dp.toPx() * t, end.x, end.y)
            }
            cord(p, if (side < 0) dye else other, 5.dp.toPx())
            knot(end, if (side < 0) dye else other, ground, 7.dp.toPx(), open = true)
        }
    }
}

/** What fits in the small window: the other person, or their rings. Nothing moves here. */
@Composable
internal fun Small(c: Call) = Box(Modifier.fillMaxSize().background(Ui.dye.cloth), Alignment.Center) {
    // Of several people the one who speaks is shown, and stays until another one does.
    val filmed = c.others.filter { it.shown }
    var last by remember { mutableStateOf("") }
    val loud = filmed.firstOrNull { it.voice.speaks }?.who
    LaunchedEffect(loud) { if (loud != null && filmed.none { it.who == last && it.voice.speaks }) last = loud }
    val s = filmed.firstOrNull { it.who == last } ?: filmed.firstOrNull()
    if (s != null) Film(s.picture, false, Modifier.watching(s.picture, LocalActs.current.graph.calls::shows).fillMaxSize())
    else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) { Avatar(c.key, c.name, c.face, 56.dp, group = c.group); Text(if (c.sharing) "Sharing your screen" else status(c).substringBefore(" ·"), color = Color.White, style = Type.caption) }
    openAsk(c)?.let { Text("Asked to play", Modifier.align(Alignment.BottomCenter).padding(6.dp).clip(Shape.full).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 8.dp, vertical = 2.dp), color = Color.White, style = Type.caption) }
    if (c.readBy.isNotEmpty()) Glyph(R.drawable.ic_text_fields, Modifier.align(Alignment.TopEnd).padding(6.dp).clip(Shape.full).background(Color.Black.copy(alpha = 0.5f)).padding(4.dp), 16.dp, Color.White, "${c.name} has captions on")
    if (c.sharing && s != null) Box(Modifier.align(Alignment.TopStart).padding(6.dp).size(10.dp).clip(Shape.full).background(Ui.c.danger).semantics { contentDescription = "Sharing your screen" })
}
