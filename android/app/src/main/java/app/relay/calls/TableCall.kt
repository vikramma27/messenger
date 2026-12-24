package app.relay.calls

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.Graph
import app.relay.R
import app.relay.core.Bond
import app.relay.core.ChatKind
import app.relay.games.LocalCallStrip
import app.relay.games.LocalSeatVideo
import app.relay.ui.Avatar
import app.relay.ui.Glyph
import app.relay.ui.IconBtn
import app.relay.ui.LocalActs
import app.relay.ui.Say
import app.relay.ui.Type
import app.relay.ui.Ui
import kotlinx.coroutines.delay

/*
 * The call sits down at the table: in a call, a game table shows the live pictures (or the faces, with a ring that
 * moves with the voice) in its seats, and a thin strip at its top holds the call's controls. The call itself does not
 * change: the same connections, the same pictures, the same sound route. Leaving the table brings the call page back.
 */

/** The games that can be played over a call (Bazaar is being removed). */
val CALL_GAMES = listOf("ludo", "vannam", "words", "beads")

/** How many table strips are on screen; while one is, the app's green call strip steps aside. */
internal object TableStrips { var shown by mutableIntStateOf(0) }

/** Sets up a table for the game (with the timer the person chose last, none at first) and asks everybody in the call to sit down. */
internal suspend fun Graph.setTable(kind: String): String {
    val t = tables.create(kind)
    calls.offerTable(t.id, t.secret, t.kind)
    return t.id
}

/** Opens the table in the app's main window; the call folds into it. */
internal fun Graph.openTable(context: Context, room: String) {
    calls.sitAt(room)
    context.startActivity(notifier.intent("game/$room"))
}

/**
 * From a table without a call: rings the people at it, from the chat the table was posted in, or the chat with the one
 * other person. Returns a sentence to say when it cannot, else null; the call then starts straight in the seats.
 */
internal suspend fun Graph.callTable(room: String, video: Boolean): String? {
    val t = tables.rooms.value[room] ?: return "This table is not open"
    val e = engine
    val me = e.me.value?.id
    val people = t.seats.orEmpty().filter { !it.bot && !it.left && it.account != me }.map { it.account }.distinct()
    if (people.isEmpty()) return "Nobody else sits at this table"
    val chat = e.tx {
        gameMessage(room)?.chat?.takeIf { chat(it) != null }
            ?: people.singleOrNull()?.takeIf { chat(it) != null && contact(it)?.bond == Bond.FRIEND }
    } ?: return "Only people you share a chat with can be rung from the table"
    val group = e.tx { chat(chat)?.kind == ChatKind.GROUP }
    calls.ring(chat, video, people.take(Calls.PEOPLE - 1).takeIf { group }, TableAsk(t.id, t.secret, t.kind, "", true, seated = true))?.let { return it }
    calls.sitAt(room)
    return null
}

/** The one who set the table from the call starts it once everybody in the call sits there (or every seat is taken). */
internal suspend fun Graph.startWhenAllSit(room: String) {
    val c = calls.now.value?.takeIf { it.stage != Stage.OVER && it.stage != Stage.ASKING } ?: return
    val r = tables.rooms.value[room] ?: return
    if (r.status != "lobby" || r.you != r.host || c.table?.let { it.room == room && it.mine } != true) return
    val sitting = r.seats.orEmpty().count { !it.bot && !it.left }
    if (sitting >= minOf(r.maxSeats, c.others.size + 1) && sitting >= r.minSeats) runCatching { tables.op(room, "start") }
}

/** Who at the table can be called: somebody else who is a person, not the app. */
private fun callable(graph: Graph, room: String): Boolean {
    val me = graph.engine.me.value?.id
    return graph.tables.rooms.value[room]?.seats.orEmpty().any { !it.bot && !it.left && it.account != me }
}

private tailrec fun Context.activity(): Activity? = this as? Activity ?: (this as? ContextWrapper)?.baseContext?.activity()

/**
 * Around a game table: during a call gives the table the live faces ([LocalSeatVideo]) and the call's strip
 * ([LocalCallStrip]); without one, a strip to call the people at the table. Leaving the table during a call brings the
 * call page back; when the call ends, the table goes on without it.
 */
@Composable
fun TableCall(room: String, content: @Composable () -> Unit) {
    val acts = LocalActs.current
    val graph = acts.graph
    val calls = graph.calls
    val context = LocalContext.current
    val now by calls.now.collectAsStateWithLifecycle()
    val all by graph.tables.rooms.collectAsStateWithLifecycle()
    val t = all[room]
    val c = now?.takeIf { it.stage != Stage.OVER && it.stage != Stage.ASKING }
    val seen = awake()
    var big by remember { mutableStateOf<String?>(null) }

    // Sitting down: the others send small pictures, and the voices are read for the rings.
    LaunchedEffect(c, seen) { if (c != null && seen) { calls.sitAt(room); calls.watched = true } }
    DisposableEffect(room) {
        onDispose {
            val x = calls.now.value ?: return@onDispose
            val a = context.activity()
            if (x.atTable != room || a?.isChangingConfigurations == true) return@onDispose
            calls.sitAt(null)
            calls.watched = false
            // Leaving the table: the call page comes back and the call goes on. Not when the whole app is closed.
            if (x.stage != Stage.OVER && x.stage != Stage.ASKING && a?.isFinishing != true) context.startActivity(Calls.intent(context))
        }
    }
    // The call ends at the table: the table goes on without it.
    val stage = now?.stage
    LaunchedEffect(stage) {
        val x = calls.now.value ?: return@LaunchedEffect
        if (stage == Stage.OVER && x.atTable == room) { acts.say(x.note.ifEmpty { "Call ended. The game goes on." }); delay(1_500); calls.close() }
    }
    // Everybody in the call is there: the table starts by itself.
    LaunchedEffect(t?.rev, c?.others?.size) { graph.startWhenAllSit(room) }

    val me = graph.engine.me.collectAsStateWithLifecycle().value?.id
    val faces: ((String, Modifier) -> (@Composable () -> Unit)?)? = remember(c, me) {
        if (c == null) null else ({ who: String, m: Modifier ->
            val s = c.seats.find { it.who == who && it.here }
            if (s == null && who != me) null else { val face: @Composable () -> Unit = { LiveFace(c, s, m) { big = who } }; face }
        })
    }
    val calling = rememberTableCaller(room)
    val inCall: @Composable () -> Unit = { if (c != null) Shown { TableStrip(c) } }
    val noCall: @Composable () -> Unit = { CallTheTable(calling) }
    val strip = if (c != null) inCall else if (t != null && callable(graph, room)) noCall else null
    CompositionLocalProvider(LocalSeatVideo provides faces, LocalCallStrip provides strip) {
        Box(Modifier.fillMaxSize()) {
            content()
            val x = c
            val who = big
            AnimatedVisibility(x != null && who != null, Modifier.align(Alignment.Center), enter = fadeIn() + scaleIn(initialScale = 0.6f), exit = fadeOut() + scaleOut(targetScale = 0.6f)) {
                if (x != null && who != null) LiveFace(x, x.seats.find { it.who == who && it.here }, Modifier.size(240.dp)) { big = null }
            }
        }
    }
    LaunchedEffect(big) { if (big != null) { delay(2_500); big = null } }
}

@Composable
private fun Shown(content: @Composable () -> Unit) {
    DisposableEffect(Unit) { TableStrips.shown++; onDispose { TableStrips.shown-- } }
    content()
}

/** One face at the table: the live picture when the camera is on, else the face with a ring that grows with the voice. */
@Composable
private fun LiveFace(c: Call, s: Seat?, modifier: Modifier, onTap: () -> Unit) {
    val calls = LocalActs.current.graph.calls
    val camera = if (s == null) c.camera else s.camera
    val picture = if (s == null) calls.room?.self else s.picture
    val name = s?.name ?: "You"
    val ring = Ui.dye.solid
    val still = Ui.still
    // Glides into the seat once, quickly; nothing moves afterwards unless somebody speaks.
    val come = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { come.animateTo(1f, app.relay.ui.Motion.soft(still)) }
    BoxWithConstraints(
        modifier
            .graphicsLayer { val k = 0.6f + 0.4f * come.value; scaleX = k; scaleY = k; alpha = come.value }
            .drawBehind {
                val level = (s?.level ?: 0f).coerceIn(0f, 1f) // read while drawing: a level change redraws, nothing recomposes
                if (level > 0.02f) drawCircle(ring, size.minDimension / 2f + 2.dp.toPx() + level * 4.dp.toPx(), style = Stroke(2.dp.toPx() + level * 2.dp.toPx()))
            }
            .clip(CircleShape)
            .background(Ui.dye.cloth)
            .semantics { contentDescription = if (s == null) "You, in the call" else "$name, in the call"; onClick("Show larger") { onTap(); true } }
            .clickable(onClick = onTap),
        Alignment.Center,
    ) {
        if (camera && picture != null) Film(picture, s == null && c.front, Modifier.fillMaxSize())
        else Avatar(s?.who ?: "me", name, s?.avatar, minOf(maxWidth, maxHeight))
    }
}

/** The call at the top of the table: time, microphone, camera, sound, the call page and hang up. */
@Composable
private fun TableStrip(c: Call) {
    val graph = LocalActs.current.graph
    val calls = graph.calls
    val context = LocalContext.current
    val ways by calls.route.ways.collectAsStateWithLifecycle()
    val way by calls.route.now.collectAsStateWithLifecycle()
    val p = Ui.c
    Row(Modifier.fillMaxSize().background(p.surface2).padding(horizontal = 8.dp), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
        Glyph(if (c.video) R.drawable.ic_videocam else R.drawable.ic_call_fill, size = 16.dp, tint = p.success)
        Say(answerWords(c) ?: elapsed(c), Type.label, Modifier.padding(start = 6.dp).weight(1f).clickable(onClickLabel = "Open the call page") { context.startActivity(Calls.intent(context)) }.semantics { liveRegion = LiveRegionMode.Polite }, p.text, 1)
        IconBtn(if (c.muted) R.drawable.ic_mic_off else R.drawable.ic_mic, if (c.muted) "Unmute" else "Mute", tint = if (c.muted) p.danger else p.text, size = 20.dp) { calls.mute(!c.muted) }
        IconBtn(if (c.camera) R.drawable.ic_videocam else R.drawable.ic_videocam_off, if (c.camera) "Stop video" else "Video", size = 20.dp) {
            // The question for the camera is asked on the call page, where the answer can be shown.
            if (c.camera || context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) { calls.camera(!c.camera); CallService.refresh(context) }
            else context.startActivity(Calls.intent(context))
        }
        if (ways.size > 1) IconBtn(when (way?.kind) { Route.Kind.BLUETOOTH -> R.drawable.ic_bluetooth; Route.Kind.WIRED -> R.drawable.ic_headphones; else -> R.drawable.ic_volume_up }, "Sound from ${way?.name ?: "the phone"}", tint = if (way?.kind == Route.Kind.SPEAKER) p.success else p.text, size = 20.dp) {
            val i = ways.indexOfFirst { it == way }
            calls.route.choose(ways[(i + 1).mod(ways.size)])
        }
        if (c.sharing) IconBtn(R.drawable.ic_screen_share, "Stop sharing your screen", tint = p.danger, size = 20.dp) { calls.share(null) } // stopping is never hidden
        IconBtn(R.drawable.ic_call_end, "End the call", tint = p.danger, size = 20.dp) { calls.hangUp() }
    }
}

/** Without a call: one touch rings the people at the table, and the call starts in the seats. */
@Composable
private fun CallTheTable(call: (Boolean) -> Unit) {
    val p = Ui.c
    Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        Say("Talk while you play", Type.caption, Modifier.weight(1f), p.text2, 1)
        IconBtn(R.drawable.ic_call, "Call the table", size = 20.dp) { call(false) }
        IconBtn(R.drawable.ic_videocam, "Video call the table", size = 20.dp) { call(true) }
    }
}

/** Asks for the microphone (and the camera) first, then rings the table without leaving it. */
@Composable
private fun rememberTableCaller(room: String): (Boolean) -> Unit {
    val acts = LocalActs.current
    val context = LocalContext.current
    var video by remember { mutableStateOf(false) }
    fun go(v: Boolean) = acts.run { acts.graph.callTable(room, v && context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)?.let { acts.say(it) } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[Manifest.permission.RECORD_AUDIO] == false) acts.say("Android is not allowing the microphone, so the call cannot start. You can change that in the app's settings.") else go(video)
    }
    return remember(room) { { v ->
        video = v
        val need = listOfNotNull(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA.takeIf { v }).filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (need.isEmpty()) go(v) else ask.launch(need.toTypedArray())
    } }
}
