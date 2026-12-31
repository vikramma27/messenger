package app.relay.calls

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.os.Build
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.relay.Graph
import app.relay.R
import app.relay.core.ChatKind
import app.relay.core.Refused
import app.relay.core.Room as Table
import app.relay.games.LocalCallStrip
import app.relay.games.LocalSeatVideo
import app.relay.games.LocalCallRoom
import app.relay.games.CallRoomUi
import app.relay.ui.Avatar
import app.relay.ui.Glyph
import app.relay.ui.IconBtn
import app.relay.ui.LocalActs
import app.relay.ui.LocalHost
import app.relay.ui.Say
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.ReelSign
import app.relay.ui.Whole
import app.relay.ui.dyeOf
import app.relay.ui.taping
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/*
 * The call sits down at the table: in a call, a game table shows the live pictures (or the faces, with a ring that
 * moves with the voice) in its seats, and a thin strip at its top holds the call's controls. The call itself does not
 * change: the same connections, the same pictures, the same sound route. Leaving the table brings the call page back.
 */

/** The games that can be played over a call (Bazaar is being removed). */
val CALL_GAMES = listOf("ludo", "vannam", "words", "beads", "carrom", "pairs", "boxes")

/** How many table strips are on screen; while one is, the app's green call strip steps aside. */
internal object TableStrips { var shown by mutableIntStateOf(0) }

/** Sets up a table for the game (with the timer the person chose last, none at first) and asks everybody in the call to sit down. */
internal suspend fun Graph.setTable(kind: String): String {
    return tables.open(kind) { t -> calls.offerTable(t.id, t.secret, t.kind) }.id
}

/**
 * The table a call has something to say of, and whether this person sits there. A game that runs and was seen in this call: the way back to it.
 * Somebody of the call who waits at a table where this person has a seat, before a round or with the wish for another one: a question. A game that
 * is over, or a table nobody is at: nothing. It goes by what the service says of the tables ([all]) and by which page is in front, so that it does
 * not matter how anybody left a table, nor whether a word of the call was lost.
 */
internal fun tableOf(c: Call, all: Map<String, Table>): Pair<TableAsk?, Boolean> {
    val t = c.table
    val open = openAsk(c) != null
    val stays = t to (t != null && c.sat == t.room)
    fun Table.others() = seats.orEmpty().let { s -> s.indices.filter { i -> i != you && !s[i].bot && !s[i].left && c.seats.any { it.who == s[i].account && it.place != Place.GONE } } }
    fun seat(r: Table) = TableAsk(r.id, r.secret, r.kind, "", r.you == r.host, false).let { n -> if (t != null && !open && t.room == n.room && (t.mine || !n.mine)) t else n } to true
    // At a table with somebody of the call: that is the table of this call, also when it was found another way.
    c.atTable?.let { at -> return all[at]?.takeIf { it.you >= 0 && !open && it.others().isNotEmpty() }?.let(::seat) ?: stays }
    if (t != null) {
        val r = all[t.room]
        if (open && !t.waits && (r == null || r.status == "lobby")) return stays // asked in the call, and not answered yet
        if (!open && t.mine && c.sat != t.room) return stays // set this very moment: its page is on the way
    }
    fun question(r: Table): TableAsk? {
        if (r.you < 0 || r.id in c.refused || r.kind !in CALL_GAMES || r.status == "playing" || r.status == "lobby" && r.you == r.host) return null
        val there = r.others().filter { it in r.here && (r.status == "lobby" || r.seats!![it].again) }
        val who = r.seats?.getOrNull(there.find { it == r.host } ?: there.firstOrNull() ?: return null)?.account ?: return null
        if (open && t!!.waits && t.room == r.id && t.from == who && t.again == (r.status == "done")) return t
        return TableAsk(r.id, r.secret, r.kind, c.seats.find { it.who == who }?.name ?: "Somebody", false, false, who, true, r.status == "done")
    }
    fun leads(r: Table) = r.you >= 0 && (r.id in c.been || !open && t?.room == r.id) && r.others().let { o -> o.isNotEmpty() && (r.status == "playing" || r.status == "lobby" && r.you == r.host && o.any { it in r.here }) }
    val mine = all.values.sortedBy { it.id != t?.room } // the one that is shown now keeps its place
    mine.firstNotNullOfOrNull(::question)?.let { return it to false }
    return mine.find(::leads)?.let(::seat) ?: (null to false)
}

/** "Join": sits down at the table one was asked to. The one who may begin another round begins it with that, for it was wished for. */
internal suspend fun Graph.comeTo(t: TableAsk) {
    try { tables.join(t.room, t.secret) } catch (x: Refused) { calls.askGone(t.room); throw x }
    val r = tables.rooms.value[t.room]
    if (t.again && r != null && r.status == "done" && r.you == r.host) runCatching { tables.op(t.room, "rematch") }
}

/** What opens the table [room] to somebody who was asked to it in the call and does not sit there yet; empty for everybody else. */
internal fun Graph.tableSecret(room: String): String = calls.now.value?.table?.takeIf { !it.mine && it.room == room && room !in tables.rooms.value }?.secret.orEmpty()

/** "Join" on the line of the call, on whatever page: sits down at the table and goes there, not by way of the page of the call. Null, or why it cannot. */
internal suspend fun Graph.joinTable(context: Context, t: TableAsk): String? {
    try { comeTo(t) } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (_: Exception) { return "The table is no longer open" }
    openTable(context, t.room)
    return null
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
    val chat = tableChat(room, people) ?: return "Only people you share a chat with can be rung from the table"
    val group = e.tx { chat(chat)?.kind == ChatKind.GROUP }
    calls.ring(chat, video, people.take(Calls.PEOPLE - 1).takeIf { group }, TableAsk(t.id, t.secret, t.kind, "", true, seated = true))?.let { return it }
    calls.sitAt(room)
    return null
}

/**
 * The one who set the table from the call starts it once everybody in the call, and everybody still rung, sits there (or every seat is taken);
 * never for one alone. It begins when all of them have it before them: whoever has sat down is still on the way from the call to the table.
 * False when it should have been started and the service could not be reached.
 */
internal suspend fun Graph.startWhenAllSit(room: String): Boolean {
    val c = calls.now.value?.takeIf { it.stage != Stage.OVER && it.stage != Stage.ASKING } ?: return true
    val r = tables.rooms.value[room] ?: return true
    if (r.status != "lobby" || r.gathers || r.stopped == "left" || r.you != r.host || c.table?.let { it.room == room && it.mine } != true) return true
    val sitting = r.seats.orEmpty().count { !it.bot && !it.left }
    return sitting < minOf(r.maxSeats, c.expected + 1) || sitting < maxOf(2, r.minSeats) || runCatching { tables.begin(room) }.isSuccess
}

/**
 * Everybody in the call is there: the table starts by itself. Not the page looks after that but the app, as long as it lives: with another
 * app in front the page sleeps, and those who have sat down would wait in vain for the one who asked them.
 */
internal fun Graph.startTables() = scope.launch {
    launch {
        calls.now.collectLatest { c ->
            if (c != null) combine(snapshotFlow { listOf(c.stage, c.atTable, c.table, c.sat, c.been, c.refused, c.seats.map { it.who to it.place }) }, tables.rooms) { _, all -> all }.collect { calls.look(it) }
        }
    }
    calls.now.collectLatest { c ->
        if (c != null) combine(snapshotFlow { listOf(c.stage, c.others.size, c.expected, c.table?.room) }, tables.rooms) { call, all -> c.table?.takeIf { it.mine }?.let { all[it.room] }?.let { Triple(it.id, it.rev, call) } }
            .distinctUntilChanged().conflate().collect { t -> if (t != null) for (n in 1..5) { if (startWhenAllSit(t.first)) break; delay(2_000) } }
    }
}

/** Who at the table can be called: somebody else who is a person, not the app. */
private fun callable(graph: Graph, room: String): Boolean {
    val me = graph.engine.me.value?.id
    return graph.tables.rooms.value[room]?.seats.orEmpty().any { !it.bot && !it.left && it.account != me }
}

private tailrec fun Context.activity(): Activity? = this as? Activity ?: (this as? ContextWrapper)?.baseContext?.activity()

/**
 * Leaving the app from the table during a video call: the other person stays in sight in a small window over the other apps, as
 * from the call page. The table itself is not in sight then, and the others are told so; the call's end closes the window.
 */
@Composable
private fun SmallWindow(c: Call?, room: String) {
    val host = LocalHost.current ?: return
    val graph = LocalActs.current.graph
    val can = remember(host) { host.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) }
    if (!can) return
    var small by remember(host) { mutableStateOf(host.isInPictureInPictureMode) }
    DisposableEffect(host) {
        val l = androidx.core.util.Consumer<androidx.core.app.PictureInPictureModeChangedInfo> { small = it.isInPictureInPictureMode }
        host.addOnPictureInPictureModeChangedListener(l)
        onDispose { host.removeOnPictureInPictureModeChangedListener(l) }
    }
    val call by rememberUpdatedState(c)
    val on = c != null && floats(c) // as from the call page: only while somebody else is seen
    fun shape(auto: Boolean) { call?.let { runCatching { host.setPictureInPictureParams(host.callWindow(it, auto)) } } }
    LaunchedEffect(c, on, c?.muted) { shape(on) }
    DisposableEffect(on) {
        if (on && Build.VERSION.SDK_INT < 31) host.taken = { call?.let { runCatching { host.enterPictureInPictureMode(host.callWindow(it, false)) } } }
        onDispose { if (on) { host.taken = null; if (Build.VERSION.SDK_INT >= 31) runCatching { host.setPictureInPictureParams(PictureInPictureParams.Builder().setAutoEnterEnabled(false).build()) } } }
    }
    val away = c != null && c.atTable != room // the call page is in front: whoever is seen there is not shown a second time here
    val still by rememberUpdatedState(small)
    val covered = small && c != null && !away
    DisposableEffect(covered) {
        if (covered) { host.cover = { call?.let { Small(it) } }; graph.tables.shown(false); graph.calls.watched = false }
        onDispose {
            if (!covered) return@onDispose
            host.cover = null
            if (call?.let { it.atTable != room } == true) return@onDispose // the call page looks after the call now, and the table stays out of sight
            val back = !still && host.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) // the window was made large again, not closed
            graph.tables.shown(back); graph.calls.watched = back && call != null
        }
    }
    LaunchedEffect(small, c == null || away) { if (small && (c == null || away)) host.moveTaskToBack(true) }
}

/** The tables whose page is there now, by room: how often. */
private val tables = java.util.concurrent.ConcurrentHashMap<String, Int>()

/**
 * Around a game table: during a call the table is a room with everybody in the call in it ([LocalCallRoom]): their live
 * pictures, or their faces with a ring that moves with the voice, above the table (beside it on a wide screen) from the lobby
 * to the end of the game, with the call's buttons on one's own picture. Without a call, a strip to call the people at the table.
 * Leaving the table during a call brings the call page back; when the call ends, the table goes on without it.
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
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current

    // Sitting down: the others send pictures no larger than the table shows, and the voices are read for the rings.
    DisposableEffect(room) { tables.merge(room, 1, Int::plus); onDispose { tables.computeIfPresent(room) { _, n -> if (n > 1) n - 1 else null } } }
    // By the page's own coming and going, not by what is drawn: while the app is away nothing is drawn, and a return would go unnoticed.
    LaunchedEffect(c, room, life) { if (c != null) life.repeatOnLifecycle(Lifecycle.State.STARTED) { calls.sitAt(room); calls.watched = true; calls.wake() } } // a camera that rested while the app was away films again
    DisposableEffect(room) {
        onDispose {
            val x = calls.now.value ?: run { calls.watched = false; return@onDispose }
            val a = context.activity()
            if (x.atTable != room || a?.isChangingConfigurations == true) return@onDispose
            // The app's lock lies over the table: the person still sits there, and nothing may open over the lock.
            if (graph.lock.shown.value) { calls.watched = false; graph.scope.launch { graph.lock.shown.first { !it }; delay(1_000); if (tables[room] == null && calls.now.value?.atTable == room) calls.sitAt(null) }; return@onDispose }
            calls.sitAt(null)
            calls.watched = false
            // Leaving the table: the call page comes back and the call goes on. Not when the whole app is closed.
            if (x.stage != Stage.OVER && x.stage != Stage.ASKING && a?.isFinishing != true) context.startActivity(Calls.intent(context))
        }
    }
    SmallWindow(c, room)
    // The call ends at the table: the table goes on without it.
    val stage = now?.stage
    LaunchedEffect(stage) {
        val x = calls.now.value ?: return@LaunchedEffect
        if (stage == Stage.OVER && x.atTable == room) { acts.say(x.note.ifEmpty { if (graph.tables.rooms.value[room]?.status == "playing") "Call ended. The game goes on." else "Call ended" }); delay(1_500); calls.close() }
    }
    val meNow = graph.engine.me.collectAsStateWithLifecycle().value
    val me = meNow?.id
    // The small faces some boards draw at their seats (Shades) stay faces with a ring: the live pictures are in the room.
    val faces: ((String, Modifier) -> (@Composable () -> Unit)?)? = remember(c, me) {
        if (c == null) null else ({ who: String, m: Modifier ->
            val s = c.seats.find { it.who == who && it.here }
            if (s == null && who != me) null else { val face: @Composable () -> Unit = { LiveFace(c, s, m) }; face }
        })
    }
    val grown = remember(room) { mutableStateOf<String?>(null) }
    val ways by calls.route.ways.collectAsStateWithLifecycle()
    val way by calls.route.now.collectAsStateWithLifecycle()
    val roomUi = if (c == null || me == null || meNow == null) null else {
        val accounts = remember(c, me, c.seats.map { it.who to it.place }) { (listOf(me) + c.seats.filter { it.place != Place.GONE }.map { it.who }).toSet() }
        val self = Me(me, meNow.name.ifEmpty { "You" }, meNow.picture) { calls.room?.self }
        val off = c.muted; val films = c.camera // the buttons do what they showed when they were drawn
        val buttons = RoomActs(
            reel = taping(c),
            mute = { calls.mute(!off, c.id) },
            camera = {
                // The question for the camera is asked on the call page, where the answer can be shown.
                if (films || context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) { calls.camera(!films, c.id); CallService.refresh(context) }
                else context.startActivity(Calls.intent(context))
            },
            route = if (ways.size > 1) ({ val i = ways.indexOfFirst { it == way }; calls.route.choose(ways[(i + 1).mod(ways.size)]) }) else null,
            routeIcon = when (way?.kind) { Route.Kind.BLUETOOTH -> R.drawable.ic_bluetooth; Route.Kind.WIRED -> R.drawable.ic_headphones; else -> R.drawable.ic_volume_up },
            routeWords = "Sound from ${way?.name ?: "the phone"}",
            end = { calls.hangUp() },
            page = { context.startActivity(Calls.intent(context)) },
            resume = { calls.resume() },
            fit = { px -> calls.fit(px) },
            shows = calls::shows,
            loud = way.away,
            unshare = { calls.share(null) },
        )
        CallRoomUi(accounts, grown, { cards, wide, m -> Shown { CallRoom(c, self, cards, wide, grown, buttons, m) } }, c.table?.let { it.room == room && it.mine } == true && c.answers.values.none { !it }) { acc -> c.seats.any { it.who == acc && it.here && it.small } }
    }
    LaunchedEffect(c == null) { if (c == null) grown.value = null }
    val calling = rememberTableCaller(room)
    val noCall: @Composable () -> Unit = { CallTheTable(calling) }
    val strip = if (c == null && t != null && callable(graph, room)) noCall else null
    CompositionLocalProvider(LocalSeatVideo provides faces, LocalCallStrip provides strip, LocalCallRoom provides roomUi) { Banded(c) { content() } }
}

@Composable
private fun Shown(content: @Composable () -> Unit) {
    DisposableEffect(Unit) { TableStrips.shown++; onDispose { TableStrips.shown-- } }
    content()
}

/** A small face at a seat on a board: the face with a ring that grows with the voice. */
@Composable
private fun LiveFace(c: Call, s: Seat?, modifier: Modifier) {
    val name = s?.name ?: "You"
    val ring = Ui.dye.solid
    BoxWithConstraints(
        modifier
            .drawBehind {
                val level = (s?.level ?: 0f).coerceIn(0f, 1f) // read while drawing: a level change redraws, nothing recomposes
                if (level > 0.02f) drawCircle(ring, size.minDimension / 2f + 1.dp.toPx() + level * 3.dp.toPx(), style = Stroke(1.5f.dp.toPx() + level * 1.5f.dp.toPx()))
            }
            .clip(CircleShape)
            .semantics { contentDescription = if (s == null) "You, in the call" else "$name, in the call" },
        Alignment.Center,
    ) { Avatar(s?.who ?: "me", name, s?.avatar, minOf(maxWidth, maxHeight)) }
}

/** The call at the top of the table: time, microphone, camera, sound, the call page and hang up. It does what [acts] say and asks nothing else of the app. */
@Composable
internal fun TableStrip(c: Call, acts: RoomActs) = BoxWithConstraints(Modifier.fillMaxSize().background(Ui.c.surface2).padding(horizontal = 8.dp)) {
    val p = Ui.c
    // In the narrow column beside a board every button stays whole: each is a little narrower, and the sign of the call gives way to its time. The sign of a recording
    // never gives way: it takes its room first, and the time stands whole beside it or not at all.
    val reel = acts.reel
    val sign = if (reel != null) 25.dp else 0.dp
    val count = 3 + (if (acts.route != null) 1 else 0) + if (c.sharing) 1 else 0
    val narrow = maxWidth < 90.dp + 50.dp * count
    val each = if (narrow) minOf(48.dp, maxOf(32.dp, (maxWidth - 46.dp - sign) / count)) else 48.dp
    val one = Modifier.width(each)
    val timed = !narrow || maxWidth - each * count - sign >= 40.dp
    Row(Modifier.fillMaxSize(), Arrangement.spacedBy(if (narrow) 0.dp else 2.dp), Alignment.CenterVertically) {
        if (reel != null) ReelSign(c, reel, p.text2, dyeOf("me").solid, dyeOf(c.key).solid, wide = 22.dp)
        else if (!narrow || !timed) Glyph(if (c.video) R.drawable.ic_videocam else R.drawable.ic_call_fill, size = 16.dp, tint = p.success)
        Box(Modifier.padding(start = if (!narrow) 6.dp else if (reel != null) 3.dp else 0.dp).weight(1f).clickable(onClickLabel = "Open the call page", onClick = acts.page).semantics { liveRegion = LiveRegionMode.Polite }) {
            if (timed) Whole(answerWords(c) ?: if (c.rests) "On hold" else elapsed(c), Type.label, color = p.text)
        }
        IconBtn(if (c.muted) R.drawable.ic_mic_off else R.drawable.ic_mic, if (c.muted) "Unmute" else "Mute", one, tint = if (c.muted) p.danger else p.text, size = 20.dp) { acts.mute() }
        IconBtn(if (c.camera) R.drawable.ic_videocam else R.drawable.ic_videocam_off, if (c.camera) "Stop video" else "Video", one, size = 20.dp) { acts.camera() }
        acts.route?.let { IconBtn(acts.routeIcon, acts.routeWords, one, tint = if (acts.loud) p.success else p.text, size = 20.dp) { it() } }
        if (c.sharing) IconBtn(R.drawable.ic_screen_share, "Stop sharing your screen", one, tint = p.danger, size = 20.dp) { acts.unshare() } // stopping is never hidden
        IconBtn(R.drawable.ic_call_end, "End the call", one, tint = p.danger, size = 20.dp) { acts.end() }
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

/** Asks whether to call, then for the microphone (and the camera), and rings the table without leaving it. */
@Composable
private fun rememberTableCaller(room: String): (Boolean) -> Unit {
    val acts = LocalActs.current
    val context = LocalContext.current
    var video by remember { mutableStateOf(false) }
    fun go(v: Boolean) = acts.run { acts.graph.callTable(room, v && context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)?.let { acts.say(it) } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[Manifest.permission.RECORD_AUDIO] == false) acts.say("Android is not allowing the microphone, so the call cannot start. You can change that in the app's settings.") else go(video)
    }
    fun start(v: Boolean) {
        video = v
        val need = listOfNotNull(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA.takeIf { v }).filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (need.isEmpty()) go(v) else ask.launch(need.toTypedArray())
    }
    var wish by remember { mutableStateOf<Wish?>(null) }
    wish?.let { w -> AskCall(w, { wish = null }) { wish = null; start(w.video) } }
    LaunchedEffect(wish) { if (wish != null) { acts.graph.calls.now.first { it != null && it.stage != Stage.OVER }; wish = null } }
    return remember(room) { { v -> acts.run { val w = graph.tableWish(room, v); if (w == null) start(v) /* it says why nobody can be rung */ else if (wish == null) wish = w } } }
}
