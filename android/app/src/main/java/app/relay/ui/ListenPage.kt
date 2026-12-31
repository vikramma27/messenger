package app.relay.ui

import android.media.AudioManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.PagingConfig
import app.relay.R
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.FileState
import app.relay.core.ListenBook
import app.relay.core.ListenEar
import app.relay.core.ListenLink
import app.relay.core.sounds
import app.relay.work.Hush
import app.relay.work.ListenPlay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

// ---- words

/** What a piece of music is called: its file name without the ending. */
internal fun trackName(f: FileRow?): String = when { f == null -> "Music"; f.name.isNotBlank() -> f.name.substringBeforeLast('.').ifBlank { f.name }; f.kind == FileKind.VOICE -> "Voice message"; else -> "Music" }

internal const val NO_STREAMING = "Music from streaming services cannot be played here. Their terms do not allow it, so a room plays only files that one of you has."

/** How it stands with the other one, in one line. */
internal fun partnerWords(b: ListenBook, l: ListenLink, name: String, now: Long): String = when {
    b.partner == 0 && b.refused -> "$name does not want to listen now"
    b.partner == 0 -> if (b.knows) "$name is invited and not in the room yet" else "$name is invited. No answer from their phone yet"
    l.heard > 0 && now - l.heard > 90_000 -> "The phone of $name does not answer. It goes on here"
    l.ear == ListenEar.COMING -> "The file is still on its way to $name"
    l.ear == ListenEar.BROKEN -> "The phone of $name cannot play this file"
    l.ear == ListenEar.GONE -> "$name no longer has this file"
    l.ear == ListenEar.MUTE -> "$name is in the room, and their phone is silent at the moment"
    else -> "$name is in the room"
}

/** What keeps this phone from sounding; null: nothing. */
internal fun ownWords(n: ListenPlay.Now): String? = when {
    n.ear == ListenEar.COMING -> "The file is not here yet. The music begins by itself, at the right place, as soon as it is."
    n.ear == ListenEar.BROKEN -> "This phone cannot play this file. It is damaged, or of a kind that Android does not know."
    n.ear == ListenEar.GONE -> "This file is no longer on this phone, or it was deleted in the chat."
    n.hush == Hush.NO_HEADPHONES -> "Silent here during the call: without headphones the microphone would hear the music and send it along. Put headphones on, and you hear it at the right place."
    n.hush == Hush.RINGS -> "Silent while it rings."
    n.hush == Hush.OTHER && n.state.playing -> "Something else has the sound of this phone at the moment."
    else -> null
}

/** How far the two are apart, as it was measured, and what of it nobody can measure. */
internal fun apartWords(own: Long?, l: ListenLink): String {
    val sure = l.sure; val theirs = l.off
    return if (own == null || theirs == null || sure == null) "How well you are together is still being measured."
    else "About ${abs(own - theirs)} ms apart, measured to within $sure ms. What Bluetooth headphones add on their own way cannot be measured."
}

// ---- in the chat

/** Above the messages, while a room is open: who invites, or what is heard. */
@Composable
internal fun ListenStrip(chat: String, name: String) {
    val a = LocalActs.current; val nav = LocalNav.current; val e = a.engine; val room = a.graph.room
    val b by remember(chat) { e.listens.flow(chat) }.collectAsStateWithLifecycle(ListenBook()); val me by e.me.collectAsStateWithLifecycle()
    if (!b.open(e.now())) return
    val here by remember(chat) { room.now.map { n -> n?.takeIf { it.chat == chat }?.let { it.state.playing to trackName(it.file) } }.distinctUntilChanged() }.collectAsStateWithLifecycle(null)
    val dye = Ui.dye; val h = here
    Row(Modifier.fillMaxWidth().background(dye.tint).clickable(onClickLabel = "Open the listening room", role = Role.Button) { nav.go(Page.Listen(chat)) }.padding(start = 16.dp, end = 4.dp).heightIn(min = 52.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Glyph(R.drawable.ic_headphones, size = 20.dp, tint = dye.solid)
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Say(if (b.inside) "Listening room" else if (b.partner != 0 || b.by == me?.id) "The listening room is still open" else "$name invites you to listen together", Type.titleSmall)
            if (b.inside && h != null) Say(h.second, Type.bodySmall, color = Ui.c.text2, lines = 1)
        }
        if (b.inside && h != null) IconBtn(if (h.first) R.drawable.ic_pause else R.drawable.ic_play_arrow, if (h.first) "Pause for both" else "Play for both") { room.toggle() }
        else if (!b.inside) Button("Look", kind = Btn.TEXT, small = true) { nav.go(Page.Listen(chat)) }
    }
    Line()
}

// ---- the page

/** Two people, one spool: both hear the same music at the same moment. */
@Composable
fun ListenPage(chat: String) = Dyed(chat) {
    val a = LocalActs.current; val nav = LocalNav.current; val e = a.engine
    val all by remember { a.dao.chatListFlow() }.collectAsStateWithLifecycle(emptyList())
    val item = all.find { it.chat.id == chat }; val name = item?.shown ?: "Your contact"
    val b by remember(chat) { e.listens.flow(chat) }.collectAsStateWithLifecycle(ListenBook())
    var picks by rememberSaveable { mutableStateOf(false) }
    val open = b.open(e.now())
    Hall("Listening room", R.drawable.ic_headphones, dyeOf(chat), { nav.back() }, note = name) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).oneColumn().padding(top = HEM_ROOM, bottom = 32.dp).navigationBarsPadding(), Arrangement.spacedBy(14.dp)) {
            Stage(chat, name, item?.avatar, open && b.inside, open && b.partner != 0)
            when {
                open && b.inside -> Inside(chat, name, b) { picks = true }
                open -> Invited(chat, name, b)
                else -> Closed(name, b) { picks = true }
            }
            Say(NO_STREAMING, Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
        }
    }
    if (picks) MusicSheet(chat) { picks = false }
}

@Composable
private fun ColumnScope.Closed(name: String, b: ListenBook, onPick: () -> Unit) {
    Say(if (b.old) "$name has an older version of the app, which knows no listening room. The music is in the chat as a file. After an update you can listen together."
        else "Choose music or a sound file. It goes to $name as an ordinary encrypted file, and they are invited. Nothing plays on their phone before they join.", Type.body, Modifier.padding(horizontal = 20.dp), if (b.old) Ui.c.warn else Ui.c.text2)
    Button(if (b.old) "Try once more" else "Choose music", Modifier.fillMaxWidth().padding(horizontal = 16.dp), icon = R.drawable.ic_music_note, onClick = onPick)
}

@Composable
private fun ColumnScope.Invited(chat: String, name: String, b: ListenBook) {
    val a = LocalActs.current; val me by a.engine.me.collectAsStateWithLifecycle(); val own = b.by == me?.id || b.partner != 0 // was in it before
    Say(if (own) "The room is still open. You left it" else "$name invites you to listen together", Type.title, Modifier.padding(horizontal = 20.dp).fillMaxWidth(), align = TextAlign.Center)
    Say("You both hear the same music at the same moment, and either of you can pause it or move it. It plays from your phone's own sound.", Type.body, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
    var busy by remember { mutableStateOf(false) }
    Button("Join", Modifier.fillMaxWidth().padding(horizontal = 16.dp), icon = R.drawable.ic_headphones, busy = busy) { busy = true; a.run { try { engine.listens.join(chat) } finally { busy = false } } }
    Button("Not now", Modifier.fillMaxWidth().padding(horizontal = 16.dp), Btn.TEXT) { a.run { engine.listens.refuse(chat) } }
    Tracks(chat, b, null)
}

@Composable
private fun ColumnScope.Inside(chat: String, name: String, b: ListenBook, onPick: () -> Unit) {
    val a = LocalActs.current; val room = a.graph.room
    Place(chat)
    Told(chat, name, b)
    if (b.partner == 0) Button("Invite once more", Modifier.fillMaxWidth().padding(horizontal = 16.dp), Btn.TONAL, small = true) { a.run { engine.listens.invite(chat); say("$name is asked once more.") } }
    Section("Music")
    Tracks(chat, b) { room.go(it) }
    if (b.tracks.size < app.relay.core.Listens.MANY) Button("Add music", Modifier.fillMaxWidth().padding(horizontal = 16.dp), Btn.TONAL, icon = R.drawable.ic_add, onClick = onPick)
    Button("Leave the room", Modifier.fillMaxWidth().padding(horizontal = 16.dp), Btn.TEXT, icon = R.drawable.ic_logout) { room.leave() }
}

/** The place in the track, and the buttons. They count for both. */
@Composable
private fun Place(chat: String) {
    val room = LocalActs.current.graph.room; val n = room.now.collectAsStateWithLifecycle().value?.takeIf { it.chat == chat } ?: return
    val long = n.book.track(n.state.track)?.millis?.takeIf { it > 0 } ?: n.file?.millis ?: 0; val plays = n.state.playing; val c = Ui.c
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        Say(trackName(n.file), Type.title, Modifier.fillMaxWidth(), align = TextAlign.Center, lines = 2)
        YarnLine(n.file?.wave.orEmpty(), long, n.at, plays, 1f, Ui.dye.solid, c.bg, lead = false) { share -> if (long > 0) room.seek((long * share).toLong()) }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Say(length(n.at), Type.meta, color = c.text2); Say(if (long > 0) length(long) else "", Type.meta, color = c.text2) }
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(R.drawable.ic_replay, "From the beginning") { room.seek(0) }
            Box(Modifier.size(68.dp).clip(Shape.full).background(Ui.dye.solid).clickable(role = Role.Button, onClickLabel = if (plays) "Pause for both" else "Play for both") { room.toggle() }.semantics { contentDescription = if (plays) "Pause for both" else "Play for both" }, Alignment.Center) {
                Glyph(if (plays) R.drawable.ic_pause else R.drawable.ic_play_arrow, size = 34.dp, tint = Ui.dye.onSolid)
            }
            IconBtn(R.drawable.ic_skip_next, "Next track", enabled = n.book.tracks.lastOrNull()?.key != n.state.track) { room.next() }
        }
    }
}

/** How it stands with the other one and with this phone, and how well the two are together. */
@Composable
private fun Told(chat: String, name: String, b: ListenBook) {
    val a = LocalActs.current; val e = a.engine; val room = a.graph.room; val c = LocalContext.current
    val n = room.now.collectAsStateWithLifecycle().value?.takeIf { it.chat == chat } ?: return
    val links by e.listens.links.collectAsStateWithLifecycle(); val l = links[chat] ?: ListenLink()
    val calls by a.graph.calls.busy.collectAsStateWithLifecycle()
    val way by a.graph.calls.route.now.collectAsStateWithLifecycle()
    var asks by remember { mutableStateOf(false) }; LaunchedEffect(calls, n.hush, way) { asks = calls && room.asksHeadphones() }
    val sound = remember { c.getSystemService(AudioManager::class.java) }
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp)) {
            Say(partnerWords(b, l, name, e.listens.clock()), Type.titleSmall)
            ownWords(n)?.let { Say(it, Type.bodySmall, color = if (n.ear == ListenEar.BROKEN || n.ear == ListenEar.GONE) Ui.c.warn else Ui.c.text2) }
            if (!calls && sound.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) Say("The volume for media is at zero on this phone.", Type.bodySmall, color = Ui.c.warn)
            else if (!calls && sound.ringerMode != AudioManager.RINGER_MODE_NORMAL) Say("Your phone is on silent. That is for ringing: music is heard all the same.", Type.bodySmall, color = Ui.c.text2)
        }
        if (asks) { Line(); Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
            Say("Do you hear this call through headphones? A Bluetooth loudspeaker looks the same to the app, and from one the music would get into the call.", Type.bodySmall)
            Button("Yes, these are headphones", kind = Btn.TONAL, small = true) { room.headphones(); asks = false }
        } }
        if (b.partner != 0 && n.state.playing && n.ear == ListenEar.PLAYS) { Line(); Say(apartWords(n.off, l), Type.bodySmall, Modifier.padding(16.dp), Ui.c.text2) }
    }
}

@Composable
private fun Tracks(chat: String, b: ListenBook, onGo: ((String) -> Unit)?) {
    val a = LocalActs.current
    val files by produceState(emptyMap<String, FileRow?>(), b.tracks) { value = a.engine.tx { b.tracks.associate { t -> t.key to files(t.guid).getOrNull(t.n) } } }
    val at = a.graph.room.now.collectAsStateWithLifecycle().value?.takeIf { it.chat == chat }?.state?.track ?: b.state.track
    Card { b.tracks.forEachIndexed { i, t ->
        if (i > 0) Line()
        val f = files[t.key]
        Item(trackName(f), listOfNotNull(if (t.key == at) "This one" else null, t.millis.takeIf { it > 0 }?.let(::length)).joinToString(" · ").ifEmpty { null }, if (t.key == at) R.drawable.ic_headphones else R.drawable.ic_music_note, onClick = if (onGo == null || t.key == at) null else ({ onGo(t.key) }))
    } }
}

// ---- choosing music

/** Sounds of this chat, or a file of the phone. */
@Composable
private fun MusicSheet(chat: String, onClose: () -> Unit) = Sheet(onClose) {
    val a = LocalActs.current; val c = LocalContext.current; val lock = a.graph.lock
    var busy by remember { mutableStateOf(false) }
    var told by remember { mutableStateOf<Attach.Picked?>(null) } // the file tells where it was made: said before it goes
    fun send(p: Attach.Picked) { busy = true; a.run({ onClose() }) { try {
        val f = Attach.file(c, engine, p); check(f.sounds) { "no_sound" }
        val g = chats.send(chat, "", listOf(f)); engine.listens.start(chat, g, turn = false)
    } catch (x: Attach.Unsendable) { say(x.words) } finally { busy = false } } }
    fun take(u: Uri) { a.run {
        val p = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Attach.look(c, u) }
        if (p.kind != FileKind.AUDIO) say("This is no music or sound file.") else if (kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Attach.placed(c, p) }) told = p else send(p)
    } }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { lock.returned(it != null); if (it != null) take(it) }
    val here = pages(chat, PagingConfig(30)) { a.dao.gallery(chat, listOf(FileKind.AUDIO, FileKind.VOICE)) }
    Say("Choose music", Type.title, Modifier.padding(horizontal = 20.dp))
    Button("From this phone", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), Btn.TONAL, icon = R.drawable.ic_folder, busy = busy) {
        lock.trip(); try { file.launch(arrayOf("audio/*", "application/ogg")) } catch (_: android.content.ActivityNotFoundException) { lock.stayed(); a.say("This phone has no app for choosing files.") }
    }
    if (here.itemCount > 0) Section("From this chat")
    LazyColumn(Modifier.heightIn(max = 420.dp)) { items(here.itemCount) { i -> here[i]?.let { x ->
        Item(trackName(x.file), listOfNotNull(x.file.millis.takeIf { it > 0 }?.let(::length), day(x.at), if (x.file.state != FileState.READY) "Not on this phone yet" else null).joinToString(" · "), if (x.file.kind == FileKind.VOICE) R.drawable.ic_mic else R.drawable.ic_music_note) {
            if (!busy) { busy = true; a.run({ onClose() }) { try { val m = engine.tx { file(x.file.id)?.let { f -> f.message to files(f.message).indexOfFirst { it.id == f.id } } } ?: error("gone"); engine.listens.start(chat, m.first, m.second, turn = false) } finally { busy = false } } }
        }
    } } }
    told?.let { p -> Ask("Send this file?", Attach.placedWords(false), "Send", danger = false, onNo = { told = null }) { told = null; send(p) } }
}

// ---- the spool

/** The faces of the two, each with a thread to one spool, which turns while the music plays. A thread is loose while its person is not in the room. */
@Composable
private fun Stage(chat: String, name: String, face: String?, mine: Boolean, theirs: Boolean) {
    val a = LocalActs.current; val me = a.engine.me.collectAsStateWithLifecycle().value ?: return
    val n = a.graph.room.now.collectAsStateWithLifecycle().value?.takeIf { it.chat == chat }
    val long = n?.book?.track(n.state.track)?.millis ?: 0; val plays = n?.ear.let { it == ListenEar.PLAYS || it == ListenEar.MUTE }
    val share = if (n != null && long > 0) (n.at.toFloat() / long).coerceIn(0f, 1f) else 0f
    val still = Ui.still; var turn by remember { mutableFloatStateOf(0.4f) }
    LaunchedEffect(plays, still) { if (plays && !still) { var last = withFrameNanos { it }; while (true) withFrameNanos { t -> turn += ((t - last) / 1e9f).coerceIn(0f, 0.1f) * 1.9f; last = t } } }
    val one = dyeOf(me.id).solid; val two = dyeOf(chat).solid.let { if (it == one) Ui.c.text else it }; val wood = Ui.c.lineStrong; val rim = Ui.c.surface2
    Box(Modifier.fillMaxWidth().height(230.dp).padding(horizontal = 20.dp).semantics { contentDescription = if (plays) "Two threads run to one spool, which turns" else "Two threads and one spool, which rests" }) {
        Canvas(Modifier.matchParentSize()) { spool(turn, share, one, two, wood, rim, mine, theirs, plays && !still) }
        Column(Modifier.align(Alignment.BottomStart).widthIn(max = 96.dp), horizontalAlignment = Alignment.CenterHorizontally) { Avatar(me.id, me.name, me.picture, 56.dp); Say("You", Type.caption, lines = 1) }
        Column(Modifier.align(Alignment.BottomEnd).widthIn(max = 96.dp), horizontalAlignment = Alignment.CenterHorizontally) { Avatar(chat, name, face, 56.dp); Say(name, Type.caption, lines = 1) }
    }
}

/** [turn]: how far it has turned, in radians; [share]: how much of the track is wound on. */
internal fun DrawScope.spool(turn: Float, share: Float, one: Color, two: Color, wood: Color, rim: Color, mine: Boolean, theirs: Boolean, runs: Boolean) {
    val w = size.width; val h = size.height; val mid = w / 2; val half = minOf(w * 0.17f, 64.dp.toPx()); val top = h * 0.12f; val foot = h * 0.80f; val flat = half * 0.24f; val wide = half * 1.32f
    val thick = 5.dp.toPx(); val rows = ((foot - top - 2 * flat) / (thick * 1.25f)).toInt().coerceAtLeast(4); val wound = (rows * (0.22f + 0.78f * share)).coerceIn(2f, rows.toFloat())
    fun y(i: Float) = foot - flat - i * (foot - top - 2 * flat) / rows
    /** A round of the wood, seen from a little above, with its spokes. */
    fun plate(at: Float, below: Boolean) {
        val r = Size(2 * wide, 2 * flat)
        if (below) drawOval(wood, Offset(mid - wide, at - flat + 6.dp.toPx()), r)
        drawOval(rim, Offset(mid - wide, at - flat), r); drawOval(wood, Offset(mid - wide, at - flat), r, style = Stroke(2.dp.toPx()))
        for (k in 0 until 6) { val a = turn + k * PI.toFloat() / 3; drawLine(wood, Offset(mid + cos(a) * wide * 0.3f, at + sin(a) * flat * 0.3f), Offset(mid + cos(a) * wide * 0.86f, at + sin(a) * flat * 0.86f), 2.dp.toPx(), StrokeCap.Round) }
    }
    plate(foot, true)
    drawRect(wood, Offset(mid - half * 0.42f, top), Size(half * 0.84f, foot - top - flat * 0.4f))
    // The two threads lie on it in turns. Small shadows run round with it: by them one sees that it turns.
    for (i in 0 until wound.toInt()) {
        val c = if (i % 2 == 0) one else two; val at = y(i + 0.5f); val bend = flat * 0.62f
        val p = Path().apply { moveTo(mid - half, at - bend * 0.4f); quadraticTo(mid, at + bend, mid + half, at - bend * 0.4f) }
        drawPath(p, c, style = Stroke(thick, cap = StrokeCap.Round))
        for (k in 0 until 5) { val a = turn + k * 2 * PI.toFloat() / 5 + i * 0.7f; if (sin(a) > 0.12f) { val x = cos(a); drawLine(Color.Black.copy(alpha = 0.22f), Offset(mid + x * half - 2.dp.toPx(), at + bend * (0.3f - 0.7f * x * x) - thick * 0.3f), Offset(mid + x * half + 2.dp.toPx(), at + bend * (0.3f - 0.7f * x * x) + thick * 0.3f), 1.6.dp.toPx(), StrokeCap.Round) } }
    }
    plate(top + flat * 0.2f, false)
    // From each face to where the winding is just now; loose, and not on it, while that person is not in the room.
    val on = y(wound)
    for ((side, c, here) in listOf(Triple(-1f, one, mine), Triple(1f, two, theirs))) {
        val from = Offset(mid + side * (w / 2 - 28.dp.toPx()), h - 78.dp.toPx()); val sway = if (runs) sin(turn * 5f + side) * 3.dp.toPx() else 0f
        val p = Path().apply {
            moveTo(from.x, from.y)
            if (here) cubicTo(from.x, on - h * 0.12f + sway, mid + side * half * 2.1f, on - sway, mid + side * half, on)
            else cubicTo(from.x, from.y - h * 0.18f, from.x - side * w * 0.10f, from.y - h * 0.16f, from.x - side * w * 0.12f, from.y - h * 0.02f)
        }
        drawPath(p, c, style = Stroke(3.6.dp.toPx(), cap = StrokeCap.Round))
    }
}
