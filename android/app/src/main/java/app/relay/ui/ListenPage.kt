package app.relay.ui

import android.media.AudioManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.PagingConfig
import app.relay.R
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.FileState
import app.relay.core.ListenBook
import app.relay.core.ListenCry
import app.relay.core.ListenEar
import app.relay.core.ListenLink
import app.relay.core.ListenLoop
import app.relay.core.sounds
import app.relay.work.Hush
import app.relay.work.ListenPlay
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

// ---- words

/** What a piece of music is called: its file name without the ending. */
internal fun trackName(f: FileRow?): String = when { f == null -> "Music"; f.name.isNotBlank() -> f.name.substringBeforeLast('.').ifBlank { f.name }; f.kind == FileKind.VOICE -> "Voice message"; else -> "Music" }

internal const val OWN_FILES = "A room plays sound files that one of you has. Whoever has one gives it to the other in this chat."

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

/** Two people, one cloth: both hear the same music at the same moment, and weave it. */
@Composable
fun ListenPage(chat: String) = Dyed(chat) {
    val a = LocalActs.current; val nav = LocalNav.current; val e = a.engine
    val all by remember { a.dao.chatListFlow() }.collectAsStateWithLifecycle(emptyList())
    val item = all.find { it.chat.id == chat }; val name = item?.shown ?: "Your contact"
    val b by remember(chat) { e.listens.flow(chat) }.collectAsStateWithLifecycle(ListenBook())
    var picks by rememberSaveable { mutableStateOf(false) }; var large by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(chat) { a.graph.room.page = chat; onDispose { if (a.graph.room.page == chat) a.graph.room.page = null } }
    val open = b.open(e.now()); val inside = open && b.inside
    if (inside && large) Large(chat, name, b) { large = false }
    else Hall("Listening room", R.drawable.ic_headphones, dyeOf(chat), { nav.back() }, note = name) {
      // Two columns only where each has the room for its words: beside the list of chats, or with large letters, there is one.
      androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) { val wide = inside && maxWidth / androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f) >= 560.dp; Column(Modifier.fillMaxSize()) {
        if (wide) Row(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = HEM_ROOM, bottom = 32.dp).navigationBarsPadding(), Arrangement.spacedBy(14.dp)) { Woven(chat, name, item?.avatar, b, if (low()) 170.dp else 340.dp) { large = true }; Place(chat); Cries(chat, name, b) }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = HEM_ROOM, bottom = 32.dp).navigationBarsPadding(), Arrangement.spacedBy(14.dp)) { Around(chat, name, b) { picks = true } }
        } else Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).oneColumn().padding(top = HEM_ROOM, bottom = 32.dp).navigationBarsPadding(), Arrangement.spacedBy(14.dp)) {
            when {
                inside -> { Woven(chat, name, item?.avatar, b, 300.dp) { large = true }; Place(chat); Cries(chat, name, b); Around(chat, name, b) { picks = true } }
                open -> { Woven(chat, name, item?.avatar, b, 220.dp, null); Invited(chat, name, b) }
                else -> { Woven(chat, name, item?.avatar, b, 200.dp, null); Closed(chat, name, b) { picks = true } }
            }
        }
      } }
    }
    if (picks) MusicSheet(chat) { picks = false }
}

@Composable
private fun ColumnScope.Closed(chat: String, name: String, b: ListenBook, onPick: () -> Unit) {
    val a = LocalActs.current; var busy by remember { mutableStateOf(false) }
    if (b.old) Say("$name has an older version of the app, which knows no listening room. The music is in the chat as a file. After an update you can listen together.", Type.body, Modifier.padding(horizontal = 20.dp), Ui.c.warn)
    else listOf("Choose music or a sound file.", "$name is invited. Nothing plays on their phone before they join.", "Then you both hear the same moment, and both of you can add songs and send signs.").forEach { Knotted(it, Modifier.padding(horizontal = 20.dp)) }
    val past = b.past
    if (past != null) Button(if (past.all.size == 1) "Go on with last time: one song" else "Go on with last time: ${past.all.size} songs", Modifier.fillMaxWidth().padding(horizontal = 16.dp), icon = R.drawable.ic_history, busy = busy) { busy = true; a.run { try { engine.listens.again(chat) } finally { busy = false } } }
    Button(if (b.old) "Try once more" else "Choose music", Modifier.fillMaxWidth().padding(horizontal = 16.dp), if (past != null) Btn.TONAL else Btn.PRIMARY, icon = R.drawable.ic_music_note, onClick = onPick)
    Say(OWN_FILES, Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
}

@Composable
private fun ColumnScope.Invited(chat: String, name: String, b: ListenBook) {
    val a = LocalActs.current; val me by a.engine.me.collectAsStateWithLifecycle(); val own = b.by == me?.id || b.partner != 0 // was in it before
    Say(if (own) "The room is still open. You left it" else "$name invites you to listen together", Type.title, Modifier.padding(horizontal = 20.dp).fillMaxWidth(), align = TextAlign.Center)
    Say("You both hear the same music at the same moment, and either of you can pause it or move it. It plays from your phone's own sound.", Type.body, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
    var busy by remember { mutableStateOf(false) }
    Button("Join", Modifier.fillMaxWidth().padding(horizontal = 16.dp), icon = R.drawable.ic_headphones, busy = busy) { busy = true; a.run { try { engine.listens.join(chat) } finally { busy = false } } }
    Button("Not now", Modifier.fillMaxWidth().padding(horizontal = 16.dp), Btn.TEXT) { a.run { engine.listens.refuse(chat) } }
    Queue(chat, name, b, false)
}

/** What stands beside or below the picture: how it is with the other one, and the queue. */
@Composable
private fun ColumnScope.Around(chat: String, name: String, b: ListenBook, onPick: () -> Unit) {
    val a = LocalActs.current; val room = a.graph.room
    Told(chat, name, b)
    if (b.partner == 0) Button("Invite once more", Modifier.fillMaxWidth().padding(horizontal = 16.dp), Btn.TONAL, small = true) { a.run { engine.listens.invite(chat); say("$name is asked once more.") } }
    else if (!b.wise) Say("$name has an older version of the app. It hears one song after the other, and shows no queue and no signs.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
    Section("Queue")
    Queue(chat, name, b, true)
    if (!b.full) Button("Add music", Modifier.fillMaxWidth().padding(horizontal = 16.dp), Btn.TONAL, icon = R.drawable.ic_add, onClick = onPick)
    else Say("The queue is full.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
    Button("Leave the room", Modifier.fillMaxWidth().padding(horizontal = 16.dp), Btn.TEXT, icon = R.drawable.ic_logout) { room.leave() }
}

/** The colours of the two; where both have the same one, the other takes that of the letters. */
@Composable
private fun pairOf(chat: String): Pair<Color, Color> { val me = LocalActs.current.engine.me.collectAsStateWithLifecycle().value; val one = dyeOf(me?.id.orEmpty()).solid; return one to dyeOf(chat).solid.let { if (it == one) Ui.c.text2 else it } }

/** The cloth of the song between the two faces, with the signs that fly over it. */
@Composable
private fun Woven(chat: String, name: String, face: String?, b: ListenBook, high: androidx.compose.ui.unit.Dp, onLarge: (() -> Unit)?) {
    val a = LocalActs.current; val me = a.engine.me.collectAsStateWithLifecycle().value ?: return
    val n = a.graph.room.now.collectAsStateWithLifecycle().value?.takeIf { it.chat == chat }; val (one, two) = pairOf(chat); val plays = n?.ear.let { it == ListenEar.PLAYS || it == ListenEar.MUTE }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Box(Modifier.fillMaxWidth().height(high).clip(Shape.l).background(Ui.dye.tint)) {
            Picture(n, b, plays, one, two, Modifier.fillMaxWidth().height(high))
            FlyingSigns(chat, name, one, two, Ui.c.surface, Modifier.matchParentSize())
            if (onLarge != null) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).clip(Shape.full).background(Ui.c.surface.copy(alpha = 0.86f))) { IconBtn(R.drawable.ic_crop_free, "Large picture", onClick = onLarge) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.SpaceBetween) {
            Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Avatar(me.id, me.name, me.picture, 36.dp); Say("You", Type.caption, lines = 1) }
            Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp, Alignment.End), Alignment.CenterVertically) { Say(name, Type.caption, Modifier.weight(1f, false), lines = 1); Avatar(chat, name, face, 36.dp) }
        }
    }
}

@Composable
private fun Picture(n: ListenPlay.Now?, b: ListenBook, plays: Boolean, one: Color, two: Color, modifier: Modifier) {
    val a = LocalActs.current; val f = n?.file; val long = n?.book?.track(n.state.track)?.millis?.takeIf { it > 0 } ?: f?.millis ?: 0; val cover = coverOf(f)
    LaunchedEffect(f?.id, f?.state) { if (f != null) a.graph.voice.measure(a.engine, f) } // how loud it is where, for the cloth
    val now by remember(f?.message) { a.engine.dao.filesFlow(f?.message.orEmpty()) }.collectAsStateWithLifecycle(emptyList())
    Box(modifier.semantics { contentDescription = if (plays) "The music is woven into a cloth, row by row" else "The cloth of the music rests" }) {
        // Before anything is chosen a piece of cloth lies here already, half woven: what the two will make.
        if (n == null) SongCloth(null, 100, 58, false, one, two, Ui.c.lineStrong, false, true, Modifier.matchParentSize(), SAMPLE)
        else SongCloth(now.find { it.id == f?.id } ?: f, long, n.at, plays, one, two, Ui.c.lineStrong, b.inside, b.partner != 0, Modifier.matchParentSize())
        if (cover != null) Cover(cover, Ui.c.surface)
    }
}

/** The whole screen for the cloth: what one looks at while listening. */
@Composable
private fun Large(chat: String, name: String, b: ListenBook, onSmall: () -> Unit) {
    val a = LocalActs.current; val n = a.graph.room.now.collectAsStateWithLifecycle().value?.takeIf { it.chat == chat }; val (one, two) = pairOf(chat); val plays = n?.ear.let { it == ListenEar.PLAYS || it == ListenEar.MUTE }
    BackHandler(onBack = onSmall); BareScreen(); if (n?.state?.playing == true) KeepScreenOn()
    Box(Modifier.fillMaxSize().background(Ui.dye.tint)) {
        Picture(n, b, plays, one, two, Modifier.matchParentSize())
        FlyingSigns(chat, name, one, two, Ui.c.surface, Modifier.matchParentSize())
        Box(Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(10.dp).clip(Shape.full).background(Ui.c.surface.copy(alpha = 0.86f))) { IconBtn(R.drawable.ic_close, "Small picture", onClick = onSmall) }
        Column(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(12.dp).widthIn(max = 520.dp).clip(Shape.l).background(Ui.c.surface.copy(alpha = 0.93f)).verticalScroll(rememberScrollState()).padding(vertical = 10.dp), Arrangement.spacedBy(4.dp)) { Place(chat, low()); if (!low()) Cries(chat, name, b) }
    }
}

/** The bars of Android go while this is on the screen; a swipe from the edge brings them for a moment. */
@Composable
private fun BareScreen() {
    val v = androidx.compose.ui.platform.LocalView.current; val w = LocalHost.current?.window
    DisposableEffect(w) {
        val bars = w?.let { androidx.core.view.WindowCompat.getInsetsController(it, v) }
        bars?.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; bars?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        onDispose { bars?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars()) }
    }
}

/** The place in the song, and the buttons. They count for both. [flat]: in one row, for a phone that lies down. */
@Composable
private fun Place(chat: String, flat: Boolean = false) {
    val room = LocalActs.current.graph.room; val n = room.now.collectAsStateWithLifecycle().value?.takeIf { it.chat == chat } ?: return
    val long = n.book.track(n.state.track)?.millis?.takeIf { it > 0 } ?: n.file?.millis ?: 0; val plays = n.state.playing; val c = Ui.c; val none = n.book.tracks.isEmpty()
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), Arrangement.spacedBy(if (flat) 2.dp else 6.dp), Alignment.CenterHorizontally) {
        Say(if (none) "The queue is empty" else trackName(n.file), Type.title, Modifier.fillMaxWidth(), align = TextAlign.Center, lines = if (flat) 1 else 2)
        YarnLine(n.file?.wave.orEmpty(), long, n.at, plays, 1f, Ui.dye.solid, c.bg, lead = false) { share -> if (long > 0) room.seek((long * share).toLong()) }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Say(length(n.at), Type.meta, color = c.text2); Say(if (long > 0) length(long) else "", Type.meta, color = c.text2) }
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(R.drawable.ic_replay, "To the beginning, or the song before", enabled = !none) { room.back() }
            Box(Modifier.size(if (flat) 52.dp else 68.dp).clip(Shape.full).background(Ui.dye.solid).clickable(enabled = !none, role = Role.Button, onClickLabel = if (plays) "Pause for both" else "Play for both") { room.toggle() }.semantics { contentDescription = if (plays) "Pause for both" else "Play for both" }, Alignment.Center) {
                Glyph(if (plays) R.drawable.ic_pause else R.drawable.ic_play_arrow, size = 34.dp, tint = Ui.dye.onSolid)
            }
            IconBtn(R.drawable.ic_skip_next, "Next song", enabled = n.book.next(n.state) != null) { room.next() }
        }
    }
}

/** Signs and a few words, which fly over the picture on both phones. */
@Composable
private fun Cries(chat: String, name: String, b: ListenBook) {
    if (b.partner == 0 || !b.wise) return
    val a = LocalActs.current; val (one, _) = pairOf(chat); var says by rememberSaveable { mutableStateOf(false) }; val hand = haptics()
    fun send(kind: Int, text: String = "") { a.run { if (engine.listens.cry(chat, kind, text)) hand.play(Tap.PICK) else say("A little slower. That was a lot at once.") } }
    androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.Center, Arrangement.Center) {
        for (k in 1..CRIES.size) CryKey(k, one, Ui.c.surface, true) { send(k) }
        Chip("Say", icon = R.drawable.ic_chat_bubble) { says = true }
    }
    if (says) Sheet({ says = false }) {
        var text by rememberSaveable { mutableStateOf("") }; val go = { val t = text; if (ListenCry.tidy(t).isNotEmpty()) { says = false; send(0, t) } }
        Say("A few words over the music", Type.title, Modifier.padding(horizontal = 20.dp))
        Say("They fly over the picture on both phones, and are kept nowhere.", Type.bodySmall, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), Ui.c.text2)
        androidx.compose.foundation.layout.FlowRow(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { QUICK.forEach { q -> Chip(q) { says = false; send(0, q) } } }
        Field(text, { text = it.take(ListenCry.LONG) }, "Your words", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), note = "${text.length} of ${ListenCry.LONG}", keyboard = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Send), actions = androidx.compose.foundation.text.KeyboardActions(onSend = { go() }))
        Button("Let it fly", Modifier.fillMaxWidth().padding(horizontal = 16.dp), enabled = text.isNotBlank(), onClick = go)
    }
}
private val SAMPLE = Loud(FloatArray(120) { 0.5f + 0.34f * kotlin.math.sin(it * 0.37f) * kotlin.math.sin(it * 0.11f + 1f) })
private val QUICK = listOf("This part!", "I love this", "Listen now", "Again, please", "This is us")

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

/** The songs in their order, with who added each. A song is held and pulled to another place, or moved by its menu. */
@Composable
private fun Queue(chat: String, name: String, b: ListenBook, mine: Boolean) {
    val a = LocalActs.current; val room = a.graph.room; val listens = a.engine.listens; val me = a.engine.me.collectAsStateWithLifecycle().value?.id
    val files by produceState(emptyMap<String, FileRow?>(), b.tracks) { value = a.engine.tx { b.tracks.associate { t -> t.key to files(t.guid).getOrNull(t.n) } } }
    val s = room.now.collectAsStateWithLifecycle().value?.takeIf { it.chat == chat }?.state ?: b.state; val live = b.tracks; val by = remember(b.queue) { b.queue.associate { it.key to it.who } }; val here = live.indexOfFirst { it.key == s.track }
    if (mine) androidx.compose.foundation.layout.FlowRow(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
        Chip(when (s.loop) { ListenLoop.ALL -> "Repeats all"; ListenLoop.ONE -> "Repeats this song"; else -> "Repeat" }, s.loop != ListenLoop.NONE, R.drawable.ic_sync) { a.run { listens.loop(chat, (s.loop + 1) % 3) } }
        if (live.size - here > 2) Chip("Mix what follows", icon = R.drawable.ic_swap_horiz) { a.run { listens.mix(chat) } }
    }
    if (live.isEmpty()) { Say("Nothing is in the queue. Add music, and it goes on.", Type.body, Modifier.padding(horizontal = 20.dp), Ui.c.text2); return }
    var held by remember { mutableStateOf<String?>(null) }; var pull by remember { mutableFloatStateOf(0f) }; val high = remember { intArrayOf(1) }; val hand = haptics()
    Card { live.forEachIndexed { i, t -> androidx.compose.runtime.key(t.key) {
        if (i > 0) Line()
        val f = files[t.key]; val on = t.key == s.track; val who = by[t.key].orEmpty().let { if (it == me) "You added it" else if (it == chat) "$name added it" else null }; val title = trackName(f); val at by rememberUpdatedState(i)
        Item(title, listOfNotNull(if (on) "This one" else null, t.millis.takeIf { it > 0 }?.let(::length), who).joinToString(" \u00b7 ").ifEmpty { null }, if (on) R.drawable.ic_headphones else R.drawable.ic_music_note,
            Modifier.onSizeChanged { high[0] = it.height.coerceAtLeast(1) }.zIndex(if (held == t.key) 1f else 0f).graphicsLayer { translationY = if (held == t.key) pull else 0f }.then(if (held == t.key) Modifier.background(Ui.c.surface2) else Modifier)
                .then(if (!mine || live.size < 2) Modifier else Modifier.pointerInput(t.key, live.size) {
                    detectDragGesturesAfterLongPress(onDragStart = { held = t.key; pull = 0f; hand.play(Tap.LONG) }, onDragCancel = { held = null }, onDragEnd = { val to = (at + (pull / high[0]).roundToInt()).coerceIn(0, live.size - 1); held = null; if (to != at) a.run { listens.move(chat, t.key, to) } }) { ch, by -> ch.consume(); pull += by.y }
                }),
            end = if (!mine) null else ({ Menu(listOfNotNull(
                if (!on && i != here + 1) MenuItem("Play it next", R.drawable.ic_skip_next) { a.run { listens.soon(chat, t.key) } } else null,
                if (i > 0) MenuItem("Move up", R.drawable.ic_upload) { a.run { listens.move(chat, t.key, i - 1) } } else null,
                if (i < live.size - 1) MenuItem("Move down", R.drawable.ic_download) { a.run { listens.move(chat, t.key, i + 1) } } else null,
                MenuItem("Take it out", R.drawable.ic_remove) { a.run { listens.take(chat, t.key) } }), "Change $title") }),
            onClick = if (!mine || on) null else ({ room.go(t.key) }))
    } } }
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
