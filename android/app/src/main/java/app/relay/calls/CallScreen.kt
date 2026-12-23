package app.relay.calls

import android.Manifest
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.Graph
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameNanos
import app.relay.ui.Dyed
import app.relay.ui.cloth
import app.relay.R
import app.relay.ui.Access
import app.relay.ui.Ask
import app.relay.ui.Avatar
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Choice
import app.relay.ui.Glyph
import app.relay.ui.Item
import app.relay.ui.KeepScreenOn
import app.relay.ui.LocalActs
import app.relay.ui.Motion
import app.relay.ui.Say
import app.relay.ui.Shape
import app.relay.ui.Sheet
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.length
import app.relay.ui.safeBottom
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.webrtc.VideoTrack
import kotlin.math.roundToInt

/** Starts a call from any page, after asking for the microphone and, with video, the camera. */
@Composable
fun rememberCaller(): (String, Boolean) -> Unit {
    val a = LocalActs.current
    val c = LocalContext.current
    var want by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var refused by remember { mutableStateOf(false) }
    fun go(chat: String, video: Boolean) { a.run { if (!graph.calls.ring(chat, video)) return@run say("End the current call first."); c.startActivity(Calls.intent(c)) } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        val w = want
        want = null
        if (w != null) { if (r[Manifest.permission.RECORD_AUDIO] == false) refused = true else go(w.first, w.second && r[Manifest.permission.CAMERA] != false) }
    }
    if (refused) Ask("The microphone is needed for calls", "Android is not allowing it at the moment. You can change that in the app's settings.", "Open settings", danger = false, no = "Not now", onNo = { refused = false }) { refused = false; Access(c).openDetails() }
    return remember(c) { { chat, video ->
        val access = Access(c)
        val need = listOfNotNull(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA.takeIf { video }).filter { !access.has(it) }
        if (need.isEmpty()) go(chat, video) else { want = chat to video; ask.launch(need.toTypedArray()) }
    } }
}

@Composable
private fun elapsed(c: Call): String {
    var t by remember { mutableLongStateOf(0) }
    LaunchedEffect(c.since) { while (c.since > 0) { t = SystemClock.elapsedRealtime() - c.since; delay(1000 - t % 1000) } }
    return length(t)
}

@Composable
private fun status(c: Call): String = when (c.stage) {
    Stage.ASKING -> if (c.video) "Incoming video call · Encrypted" else "Incoming voice call · Encrypted"
    Stage.CALLING -> if (c.seats.any { it.place == Place.RINGING }) "Ringing…" else "Calling…"
    Stage.JOINING -> "Connecting…"
    Stage.LOST -> "Reconnecting…"
    Stage.OVER -> c.note.ifEmpty { "Call ended" }
    Stage.ON -> if (c.held) "On hold" else elapsed(c)
}

/** The strip in the app while a call goes on. */
@Composable
fun CallStrip(graph: Graph) {
    val c by graph.calls.now.collectAsStateWithLifecycle()
    val x = c?.takeIf { it.stage != Stage.OVER } ?: return
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().background(Ui.c.success).clickable(onClickLabel = "Return to the call") { context.startActivity(Calls.intent(context)) }.statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Glyph(if (x.video) R.drawable.ic_videocam else R.drawable.ic_call_fill, size = 18.dp, tint = Ui.c.onSuccess)
        Say(x.title, Type.label, Modifier.weight(1f), Ui.c.onSuccess, 1)
        Say(status(x).substringBefore(" ·"), Type.caption, color = Ui.c.onSuccess, lines = 1)
    }
}

@Composable
fun CallScreen(c: Call, small: Boolean, refused: Boolean, onAnswer: (Boolean) -> Unit, onCamera: (Boolean) -> Unit, onShrink: () -> Unit) {
    val calls = LocalActs.current.graph.calls
    val filmed = c.stage != Stage.ASKING && c.stage != Stage.OVER && (c.others.any { it.camera && it.picture != null } || c.camera)
    if (c.stage != Stage.OVER && (filmed || c.stage == Stage.ASKING)) KeepScreenOn()
    BackHandler(c.stage != Stage.OVER) { if (c.stage != Stage.ASKING) onShrink() }
    if (small) return Small(c)
    Dyed(if (c.group) c.chat else c.others.firstOrNull()?.who ?: c.chat) { Box(Modifier.fillMaxSize().background(if (filmed) Color.Black else Ui.c.bg)) {
        when {
            c.stage == Stage.ASKING -> Incoming(c, onAnswer)
            c.stage == Stage.OVER -> Over(c)
            else -> Talking(c, filmed, onCamera, onShrink)
        }
        if (refused) Say("Android is not allowing the microphone. Open the app's settings to change that.", Type.body, Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(16.dp).clip(Shape.m).background(Ui.c.surface2).padding(14.dp), Ui.c.danger)
    } }
}

/** The call while nobody is filmed: cloth in the other person's colour, their name in the largest letters, their face, and two cords. */
@Composable
private fun Stage2(c: Call, line: String, note: String, low: Dp, ringing: Boolean, together: Boolean, level: Float, modifier: Modifier = Modifier, extra: @Composable () -> Unit = {}) = BoxWithConstraints(modifier.fillMaxSize()) {
    val dye = Ui.dye
    val still = Ui.still
    val phase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(ringing) { if (ringing && !still) { val t0 = withFrameNanos { it }; while (true) phase.floatValue = (withFrameNanos { it } - t0) / 1e9f * 2.4f } }
    val space = maxHeight - low // what is left above the panel
    val flat = maxWidth > maxHeight
    val face = if (space < 420.dp) 88.dp else 140.dp
    val centre = if (flat) space / 2 + 10.dp else maxOf(space * 0.6f, 250.dp).coerceAtMost(space - face / 2 - 24.dp)
    val at = with(androidx.compose.ui.platform.LocalDensity.current) { Offset(maxWidth.toPx() * (if (flat) 0.75f else 0.5f), centre.toPx()) }
    Box(Modifier.fillMaxWidth().height(space + 32.dp).cloth(dye.cloth, if (ringing && !still) 0.6f else 0f, at) { phase.floatValue }) {
        Box((if (flat) Modifier.align(Alignment.TopEnd).fillMaxWidth(0.5f) else Modifier.fillMaxWidth()).fillMaxHeight()) {
            Cords(ringing, together, level, centre, face)
            Avatar(c.chat, c.title, c.avatar, face, Modifier.align(Alignment.TopCenter).offset(y = centre - face / 2), group = c.group)
        }
        Column((if (flat) Modifier.fillMaxWidth(0.5f).align(Alignment.CenterStart) else Modifier.fillMaxWidth()).statusBarsPadding().padding(start = 24.dp, end = 24.dp, top = if (flat) 0.dp else 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Say(line, Type.label.copy(letterSpacing = 0.6.sp), Modifier.semantics { if (!together) liveRegion = LiveRegionMode.Polite }, dye.onCloth, align = TextAlign.Center)
            Say(c.title, if (c.title.length > 14) Type.display else Type.callName, Modifier.padding(top = 4.dp).semantics { heading() }, dye.onCloth, 2, TextAlign.Center)
            Say(note, Type.bodySmall, Modifier.padding(top = 4.dp), dye.onCloth, 2, TextAlign.Center)
            extra()
        }
    }
}

@Composable
private fun Incoming(c: Call, onAnswer: (Boolean) -> Unit) = Box(Modifier.fillMaxSize()) {
    val a = LocalActs.current
    var words by remember { mutableStateOf(false) }
    var low by remember { mutableStateOf(270.dp) }
    val d = androidx.compose.ui.platform.LocalDensity.current
    Stage2(c, if (c.video) "Video call" else "Voice call", if (c.group) "${c.seats.find { it.who == c.caller }?.name ?: "Somebody"} is calling \u00b7 Encrypted" else "Encrypted \u00b7 " + androidx.compose.ui.res.stringResource(R.string.app_name), low, true, false, 0f)
    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { low = with(d) { it.height.toDp() } }.clip(Shape.sheet).background(Ui.c.bg).navigationBarsPadding().padding(top = 26.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(horizontal = 20.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Round(R.drawable.ic_call_end, "Decline", 76.dp, Ui.c.danger, Ui.c.onDanger) { a.graph.calls.decline() }
            if (!c.group) Round(R.drawable.ic_chat_bubble, "Message", 56.dp, Ui.c.surface2, Ui.c.text) { words = true }
            if (c.video) Round(R.drawable.ic_call, "Voice only", 56.dp, Ui.c.surface2, Ui.c.text) { onAnswer(false) }
            Round(if (c.video) R.drawable.ic_videocam else R.drawable.ic_call_fill, "Accept", 76.dp, Ui.c.success, Ui.c.onSuccess) { onAnswer(c.video) }
        }
        KnotSlide({ a.graph.calls.decline() }, { onAnswer(c.video) }, Modifier.widthIn(max = 520.dp).padding(horizontal = 20.dp, vertical = 6.dp))
        Say("Or slide the knot left or right", Type.caption, color = Ui.c.text2)
    }
    if (words) Sheet({ words = false }) {
        Say("Decline with a message", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        listOf("I will call you back soon.", "Can you write to me instead?", "I am on my way.", "Not now, sorry.").forEach { t -> Item(t) { words = false; a.graph.calls.decline(); a.run { chats.send(c.chat, t) } } }
    }
}

/** A round button with its name under it, so that nobody has to guess. */
@Composable
private fun Round(icon: Int, name: String, size: Dp, back: Color, ink: Color, label: Color = Ui.c.text2, onClick: () -> Unit) = Column(
    Modifier.widthIn(min = 64.dp).clip(Shape.m).clickable(onClickLabel = name, role = Role.Button, onClick = onClick), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally,
) {
    Box(Modifier.size(size).clip(Shape.full).background(back), Alignment.Center) { Glyph(icon, tint = ink, size = if (size > 60.dp) 30.dp else 24.dp) }
    Say(name, Type.caption, color = label, lines = 1)
}

@Composable
private fun Talking(c: Call, filmed: Boolean, onCamera: (Boolean) -> Unit, onShrink: () -> Unit) {
    val a = LocalActs.current
    var bars by remember { mutableStateOf(true) }
    val reader = (LocalContext.current.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE) as android.view.accessibility.AccessibilityManager).isTouchExplorationEnabled
    LaunchedEffect(bars, filmed) { if (filmed && bars && !reader) { delay(4_000); bars = false } else if (!filmed) bars = true }
    val live = c.others
    val ink = if (filmed) Color.White else Ui.dye.onCloth
    var low by remember { mutableStateOf(150.dp) }
    val d = androidx.compose.ui.platform.LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize().pointerInput(filmed) { detectTapGestures { if (filmed) bars = !bars } }) {
        val wide = maxWidth > maxHeight
        if (filmed) Films(c, live, wide)
        else Stage2(c, status(c), quality(c), low, c.stage == Stage.CALLING, c.stage == Stage.ON, live.maxOfOrNull { it.level } ?: 0f) { if (c.group) People(c) }
        AnimatedVisibility(bars, Modifier.align(Alignment.TopCenter), enter = fadeIn(Motion.fast()), exit = fadeOut(Motion.fast())) {
            Row(Modifier.fillMaxWidth().background(if (filmed) Color.Black.copy(alpha = 0.35f) else Color.Transparent).statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                app.relay.ui.IconBtn(R.drawable.ic_keyboard_arrow_down, "Make the call small", tint = ink, onClick = onShrink)
                if (filmed) Column(Modifier.weight(1f)) { Say(c.title, Type.titleSmall, color = ink, lines = 1); Say(status(c) + if (c.weak) " · Weak connection" else "", Type.caption, color = ink.copy(alpha = 0.85f)) } else Spacer(Modifier.weight(1f))
                if (c.camera) app.relay.ui.IconBtn(R.drawable.ic_cameraswitch, "Switch camera", tint = ink) { a.graph.calls.flip() }
            }
        }
        AnimatedVisibility(bars, Modifier.align(Alignment.BottomCenter), enter = fadeIn(Motion.fast()), exit = fadeOut(Motion.fast())) { Box(Modifier.onSizeChanged { if (it.height > 0) low = with(d) { it.height.toDp() } }) { Controls(c, onCamera) } }
    }
}

private fun quality(c: Call) = when { c.stage != Stage.ON -> " "; c.held -> "Another call is active"; c.others.isEmpty() -> "Waiting for the others"; c.weak -> "Weak connection"; else -> "Good connection · Encrypted" }

@Composable
private fun People(c: Call) = androidx.compose.foundation.layout.FlowRow(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Arrangement.spacedBy(6.dp)) {
    val ink = Ui.dye.onCloth
    c.seats.forEach { s ->
        Row(Modifier.clip(Shape.full).background(ink.copy(alpha = 0.14f)).padding(start = 4.dp, end = 10.dp, top = 3.dp, bottom = 3.dp).semantics(mergeDescendants = true) { }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Avatar(s.who, s.name, s.avatar, 22.dp)
            Say(s.name.substringBefore(' ') + when (s.place) { Place.ASKED -> ", calling"; Place.RINGING -> ", ringing"; Place.JOINING -> ", connecting"; Place.ON -> if (s.muted) ", muted" else ""; Place.LOST -> ", reconnecting"; Place.GONE -> ", not in the call" }, Type.caption, color = ink, lines = 1)
        }
    }
}

@Composable
private fun Film(t: Any?, mirror: Boolean, modifier: Modifier) = AndroidView({ VideoView(it) }, modifier, update = { it.show(t as? VideoTrack, mirror) }, onRelease = { it.show(null, false) })

@Composable
private fun Films(c: Call, live: List<Seat>, wide: Boolean) {
    val mine = LocalActs.current.graph.calls.room?.self
    if (live.size <= 1) {
        val s = live.firstOrNull()
        if (s != null && s.camera && s.picture != null) {
            Box(Modifier.fillMaxSize().background(Ui.dye.cloth), Alignment.Center) { Avatar(c.chat, c.title, c.avatar, 96.dp, group = c.group) } // until the first picture is there
            Film(s.picture, false, Modifier.fillMaxSize().semantics { contentDescription = "Video of ${s.name}" })
            if (c.camera) Corner { Film(mine, c.front, Modifier.fillMaxSize().semantics { contentDescription = "Your own video" }) }
        } else { Film(mine, c.front, Modifier.fillMaxSize().semantics { contentDescription = "Your own video" }); Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)), Alignment.Center) { Avatar(c.chat, c.title, c.avatar, 96.dp, group = c.group) } }
        return
    }
    val all: List<Seat?> = live + listOf(null) // the last one is this phone
    val rows = if (wide) listOf(all) else all.chunked(if (all.size > 3) 2 else 1)
    Column(Modifier.fillMaxSize(), Arrangement.spacedBy(2.dp)) { rows.forEach { row -> Row(Modifier.weight(1f).fillMaxWidth(), Arrangement.spacedBy(2.dp)) { row.forEach { s ->
        Box(Modifier.weight(1f).fillMaxHeight().background(Color(0xFF1B1A20)), Alignment.Center) {
            val on = if (s == null) c.camera else s.camera && s.picture != null
            if (on) Film(if (s == null) mine else s.picture, s == null && c.front, Modifier.fillMaxSize()) else Avatar(s?.who ?: "me", s?.name ?: "You", s?.avatar, 72.dp)
            Row(Modifier.align(Alignment.BottomStart).padding(8.dp).clip(Shape.full).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 8.dp, vertical = 3.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { if (s?.muted ?: c.muted) Glyph(R.drawable.ic_mic_off, size = 12.dp, tint = Color.White, label = "Muted"); Say(s?.name ?: "You", Type.caption, color = Color.White, lines = 1) }
        }
    } } } }
}

/** This phone's own picture: drag it to any corner. */
@Composable
private fun Corner(content: @Composable () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
    val scope = rememberCoroutineScope()
    val d = androidx.compose.ui.platform.LocalDensity.current
    val most = with(d) { Offset((maxWidth - 96.dp).toPx(), (maxHeight - 128.dp - 172.dp).toPx()) }
    val top = with(d) { 52.dp.toPx() }
    val at = remember(maxWidth) { Animatable(Offset(most.x, top), Offset.VectorConverter) }
    Box(Modifier.offset { IntOffset(at.value.x.roundToInt(), at.value.y.roundToInt()) }.size(96.dp, 128.dp).clip(Shape.m).background(Color.Black).pointerInput(most) {
        detectDragGestures(onDragEnd = { scope.launch { at.animateTo(Offset(if (at.value.x > most.x / 2) most.x else 0f, if (at.value.y > (most.y + top) / 2) most.y else top), Motion.soft()) } }) { x, by -> x.consume(); scope.launch { at.snapTo(Offset((at.value.x + by.x).coerceIn(0f, most.x), (at.value.y + by.y).coerceIn(top, most.y))) } }
    }) { content() }
}

@Composable
private fun Controls(c: Call, onCamera: (Boolean) -> Unit) {
    val a = LocalActs.current
    val calls = a.graph.calls
    val context = LocalContext.current
    val ways by calls.route.ways.collectAsStateWithLifecycle()
    val way by calls.route.now.collectAsStateWithLifecycle()
    var pick by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    val p = Ui.c
    fun home(target: String) { context.startActivity(a.graph.notifier.intent(target)) }
    Column(Modifier.fillMaxWidth().widthIn(max = 560.dp).clip(Shape.sheet).background(p.bg).padding(top = 18.dp).safeBottom(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (c.note.isNotEmpty()) Say(c.note, Type.bodySmall, Modifier.padding(bottom = 10.dp), p.warn)
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), Arrangement.SpaceEvenly) {
            @Composable fun flat(icon: Int, name: String, on: Boolean, act: () -> Unit) = Round(icon, name, 56.dp, if (on) p.ink else p.surface2, if (on) p.onInk else p.text, onClick = act)
            flat(if (c.muted) R.drawable.ic_mic_off else R.drawable.ic_mic, if (c.muted) "Unmute" else "Mute", c.muted) { calls.mute(!c.muted) }
            flat(when (way?.kind) { Route.Kind.BLUETOOTH -> R.drawable.ic_bluetooth; Route.Kind.WIRED -> R.drawable.ic_headphones; else -> R.drawable.ic_volume_up }, when (way?.kind) { Route.Kind.BLUETOOTH -> "Bluetooth"; Route.Kind.WIRED -> "Headset"; else -> "Speaker" }, way?.kind == Route.Kind.SPEAKER) {
                if (ways.size > 2) pick = true else ways.find { it != way }?.let(calls.route::choose)
            }
            flat(if (c.camera) R.drawable.ic_videocam else R.drawable.ic_videocam_off, if (c.camera) "Stop video" else "Video", c.camera) { onCamera(!c.camera) }
            flat(R.drawable.ic_more_vert, "More", false) { more = true }
            Round(R.drawable.ic_call_end, "End", 60.dp, p.danger, p.onDanger) { calls.hangUp() }
        }
        Spacer(Modifier.height(18.dp))
    }
    if (pick) Sheet({ pick = false }) { Say("Sound from", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp)); ways.forEach { w -> Choice(w.name, null, w == way) { pick = false; calls.route.choose(w) } } }
    if (more) Sheet({ more = false }) {
        Item("Open the chat", "The call goes on", R.drawable.ic_chat_bubble) { more = false; home("chat/${c.chat}") }
        Item("Play a game together", "The call goes on", R.drawable.ic_casino) { more = false; home("play") }
        if (c.group && c.seats.any { !it.here }) Item("Ring the others again", c.seats.filter { !it.here }.joinToString(", ") { it.name }, R.drawable.ic_group_add) { more = false; calls.ringAgain() }
        if (c.group) c.others.forEach { s -> Item(s.name, if (s.weak) "Weak connection" else if (s.muted) "Muted" else "In the call", R.drawable.ic_person) }
    }
}

@Composable
private fun Over(c: Call) {
    val calls = LocalActs.current.graph.calls
    val again = rememberCaller()
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Avatar(c.chat, c.title, c.avatar, 112.dp, group = c.group)
        Say(c.title, Type.display, Modifier.padding(top = 20.dp), align = TextAlign.Center, lines = 2)
        Say(c.note.ifEmpty { "Call ended" }, Type.body, Modifier.padding(top = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }, Ui.c.text2, align = TextAlign.Center)
        if (c.note.isNotEmpty()) { Spacer(Modifier.height(28.dp)); Button("Call again", Modifier.widthIn(max = 420.dp), icon = R.drawable.ic_call) { calls.close(); again(c.chat, c.video) }; Button("Close", kind = Btn.TEXT) { calls.close() } }
    }
}

/** What fits in the small window: the other person, or their rings. */
@Composable
private fun Small(c: Call) = Box(Modifier.fillMaxSize().background(Ui.dye.cloth), Alignment.Center) {
    val s = c.others.firstOrNull { it.camera && it.picture != null }
    if (s != null) Film(s.picture, false, Modifier.fillMaxSize())
    else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) { Avatar(c.chat, c.title, c.avatar, 56.dp, group = c.group); Text(status(c).substringBefore(" ·"), color = Color.White, style = Type.caption) }
}
