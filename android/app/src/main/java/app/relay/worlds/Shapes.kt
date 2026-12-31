package app.relay.worlds

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.relay.R
import app.relay.core.FileState
import app.relay.core.FileKind
import app.relay.core.sounds
import app.relay.ui.Access
import app.relay.ui.Ask
import app.relay.ui.Attach
import app.relay.ui.Btn
import app.relay.ui.Button
import app.relay.ui.Card
import app.relay.ui.ChannelSource
import app.relay.ui.Chip
import app.relay.ui.Dyed
import app.relay.ui.HEM_ROOM
import app.relay.ui.Hall
import app.relay.ui.IconBtn
import app.relay.ui.Item
import app.relay.ui.KeepScreenOn
import app.relay.ui.LightBars
import app.relay.ui.Line
import app.relay.ui.LocalActs
import app.relay.ui.LocalHost
import app.relay.ui.LocalNav
import app.relay.ui.Night
import app.relay.ui.OnCloth
import app.relay.ui.Outside
import app.relay.ui.Page
import app.relay.ui.ProgressRing
import app.relay.ui.Say
import app.relay.ui.Section
import app.relay.ui.Shape
import app.relay.ui.Sheet
import app.relay.ui.Toggle
import app.relay.ui.Type
import app.relay.ui.Ui
import app.relay.ui.YarnLine
import app.relay.ui.length
import app.relay.ui.oneColumn
import app.relay.ui.placed
import app.relay.ui.rememberPlace
import app.relay.ui.saved
import app.relay.ui.trackName
import app.relay.ui.unmake
import app.relay.ui.whole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.IOException

/** What was chosen the last time, kept on this phone. */
private class ShapeTaste(c: Context) {
    private val p = c.getSharedPreferences("shapes", Context.MODE_PRIVATE)
    var look: Int get() = p.getInt("look", 0).coerceIn(0, ShapeLook.entries.size - 1); set(v) { p.edit().putInt("look", v).apply() }
    var calm: Boolean get() = p.getBoolean("calm", false); set(v) { p.edit().putBoolean("calm", v).apply() }
    var dyes: IntArray
        get() = p.getString("dyes", null).orEmpty().split(',').mapNotNull { it.toIntOrNull() }.filter { it in Night.dyes.indices }.distinct().take(ShapePaint.MANY).ifEmpty { listOf(5, 1, 7, 3) }.toIntArray()
        set(v) { p.edit().putString("dyes", v.joinToString(",")).apply() }
}

/** What sounds look like. [file]: a voice message or a song of a chat; 0: the person chooses where the sound comes from. */
@Composable
fun ShapesPage(file: Long) {
    val nav = LocalNav.current
    var uri by rememberSaveable { mutableStateOf("") }; var room by rememberSaveable { mutableStateOf(false) }
    when {
        file != 0L -> OfChat(file)
        uri.isNotEmpty() -> { BackHandler { uri = "" }; OfPhone(uri) { uri = "" } }
        room -> { BackHandler { room = false }; Showing(remember { ShapeFrom("What this room sounds like") }, "room") { room = false } }
        else -> Choose({ nav.back() }, { room = true }) { uri = it.toString() }
    }
}

// ---- where the sound comes from

@Composable
private fun OfChat(file: Long) {
    val a = LocalActs.current; val nav = LocalNav.current; val e = a.engine
    val f by produceState<ShapeFrom?>(null, file) {
        val x = e.tx { file(file)?.takeIf { f -> f.sounds && f.state == FileState.READY && message(f.message)?.deleted == false } }
        if (x == null) { a.say("This sound is no longer on this phone."); nav.back() } else value = ShapeFrom(trackName(x), x.millis, x.wave) { ChannelSource { e.media.seek(x) } }
    }
    val from = f ?: return
    // Deleted here or by its sender while it is shown: then it is gone here, too.
    LaunchedEffect(file) {
        val guid = e.tx { file(file)?.message } ?: return@LaunchedEffect
        combine(e.dao.fileFlow(file), e.dao.messageFlow(guid)) { row, m -> row?.path == null || m == null || m.message.deleted }.first { it }
        a.say("This sound was deleted."); nav.done(Page.Shapes(file))
    }
    Showing(from, "file/$file") { nav.back() }
}

@Composable
private fun OfPhone(uri: String, onBack: () -> Unit) {
    val c = LocalContext.current; val a = LocalActs.current
    val f by produceState<ShapeFrom?>(null, uri) {
        val u = Uri.parse(uri)
        value = withContext(Dispatchers.IO) { runCatching { val p = Attach.look(c, u); ShapeFrom(p.name.substringBeforeLast('.').ifBlank { "A sound of this phone" }, Attach.soundLength(c, u)) { ChannelSource { opened(c, u) } } }.getOrNull() }
        if (value == null) { a.say(Attach.UNREADABLE); onBack() }
    }
    f?.let { Showing(it, uri, onBack) }
}

/** Closing the channel closes the file. */
private fun opened(c: Context, u: Uri) = ParcelFileDescriptor.AutoCloseInputStream(c.contentResolver.openFileDescriptor(u, "r") ?: throw IOException("no file")).channel

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choose(onBack: () -> Unit, onRoom: () -> Unit, onFile: (Uri) -> Unit) {
    val a = LocalActs.current; val c = LocalContext.current; val lock = a.graph.lock; val taste = remember { ShapeTaste(c) }
    var look by remember { mutableIntStateOf(taste.look) }; var asks by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        lock.returned(u != null)
        if (u != null) a.run { if (withContext(Dispatchers.IO) { runCatching { Attach.look(c, u) }.getOrNull() }?.kind == FileKind.AUDIO) onFile(u) else say("This is no music or sound file.") }
    }
    Hall("Shapes of sound", R.drawable.ic_blur_on, Ui.c.dyes[5], onBack) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).oneColumn().padding(top = HEM_ROOM, bottom = 32.dp).navigationBarsPadding(), Arrangement.spacedBy(12.dp)) {
            Sample(look, taste.dyes, taste.calm || Ui.still)
            FlowRow(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { ShapeLook.entries.forEachIndexed { i, l -> Chip(l.title, i == look) { look = i; taste.look = i } } }
            Say(ShapeLook.entries[look].told, Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
            Section("What do you want to see?")
            Card {
                Item("This room", "The microphone listens while you look. Nothing is recorded, unless you make a video.", R.drawable.ic_mic) { if (Access(c).has(Manifest.permission.RECORD_AUDIO)) onRoom() else asks = true }
                Line()
                Item("A sound of this phone", "Music or any other sound file", R.drawable.ic_music_note) { lock.trip(); try { pick.launch(arrayOf("audio/*", "application/ogg")) } catch (_: ActivityNotFoundException) { lock.stayed(); a.say("This phone has no app for choosing files.") } }
            }
            Say("A voice message or a song of a chat: hold it there, and choose “See it as shapes”.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
        }
    }
    if (asks) Microphone({ asks = false }) { asks = false; onRoom() }
}

@Composable
private fun Microphone(onNo: () -> Unit, onYes: () -> Unit) {
    val access = Access(LocalContext.current); var refused by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) onYes() else refused = true }
    Ask("Use the microphone?", if (refused) "Android is not allowing it at the moment. You can change that in the app's settings." else "To show what this room sounds like. Nothing is recorded, unless you make a video.", if (refused) "Open settings" else "Continue", danger = false, no = "Not now", onNo = onNo) {
        if (refused) { onNo(); access.openDetails() } else ask.launch(Manifest.permission.RECORD_AUDIO)
    }
}

/** The look that is chosen, moved by a piece of music that nobody hears. */
@Composable
private fun Sample(look: Int, dyes: IntArray, calm: Boolean) {
    val still = Ui.still; val paint = remember { ShapePaint() }; val b = remember { ByteArray(ShapeInput.SIZE) }; val world = remember { arrayOfNulls<ShapeWorld>(1) }; val n = remember { intArrayOf(0) }
    var tick by remember { mutableIntStateOf(0) }
    fun on(w: ShapeWorld, steps: Int) = repeat(steps) { pretended(n[0]++, b); ShapeInput.write(b, look, false, 0f, 0f); w.step(b) }
    LaunchedEffect(look, still) {
        if (still) { world[0]?.let { on(it, 400) }; tick++; return@LaunchedEffect }
        var last = withInfiniteAnimationFrameNanos { it }; var owed = 0f
        while (true) withInfiniteAnimationFrameNanos { t -> owed += ((t - last) / 1e9f).coerceIn(0f, 0.1f); last = t; val k = (owed / ShapeWorld.DT).toInt(); owed -= k * ShapeWorld.DT; if (k > 0) { world[0]?.let { on(it, k) }; tick++ } }
    }
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(230.dp).clip(Shape.l).onSizeChanged { s ->
        val k = minOf(s.width, s.height).toFloat(); if (k >= 2f) { world[0] = ShapeWorld((s.width / k).coerceAtMost(3f), (s.height / k).coerceAtMost(3f), calm).also { on(it, 400) }; tick++ }
    }.semantics { contentDescription = "${ShapeLook.entries[look].title}, as an example" }) { if (tick >= 0) world[0]?.let { w -> drawIntoCanvas { paint.draw(it.nativeCanvas, size.width.toInt(), size.height.toInt(), w, dyes) } } }
}

// ---- the showing

@Composable
private fun Showing(from: ShapeFrom, key: String, onBack: () -> Unit) {
    val a = LocalActs.current; val c = LocalContext.current; val scope = rememberCoroutineScope(); val still = Ui.still; val taste = remember { ShapeTaste(c) }
    val s = remember(from) { ShapeShow(a.graph, c, scope, from, taste.look, taste.dyes, still || taste.calm).also { ShapeRig.last = it } }
    var begun by rememberSaveable(key) { mutableStateOf(false) } // after the lock it waits to be touched: nobody expects a sound then
    var bars by rememberSaveable { mutableStateOf(true) }; var touches by remember { mutableIntStateOf(0) }; var colours by remember { mutableStateOf(false) }
    DisposableEffect(s) { onDispose { s.close(); if (ShapeRig.last === s) ShapeRig.last = null } }
    LaunchedEffect(s) { if (!begun) { begun = true; s.play() } }
    LaunchedEffect(s, still) { s.calm(still || taste.calm) }
    LaunchedEffect(s) { a.graph.calls.busy.collect { if (it) s.rest() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { s.rest() }
    LaunchedEffect(s.awake, s) { if (s.awake) { var last = withInfiniteAnimationFrameNanos { it }; while (true) withInfiniteAnimationFrameNanos { t -> s.frame((t - last) / 1e9f); last = t } } }
    val reads = remember { c.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true }
    LaunchedEffect(s.playing, bars, touches, colours) { if (s.playing && bars && !colours && !still && !reads) { delay(5_000); bars = false } }
    if (s.playing || s.making >= 0f) KeepScreenOn()
    WholeScreen(!bars); LightBars()
    val dye = Night.dyes[s.dyes.first()]
    Dyed(dye) { OnCloth(dye) { Box(Modifier.fillMaxSize().background(Night.bg)) {
        Picture(s, bars) { bars = !bars }
        if (s.making >= 0f) Making(s)
        else {
            if (bars) Top(s, onBack)
            if (s.taken >= 0) Taking(s) else if (bars) Controls(s, { look -> touches++; s.choose(look); taste.look = look }, { touches++ }) { colours = true }
        }
    }
    if (colours) Colours(s, still, { s.dyes = it; taste.dyes = it }, { taste.calm = it; s.calm(it || still) }) { colours = false }
    Ready(s) } }
}

/** The clock and the phone's own buttons go while nothing but the picture is wanted; a swipe from the edge brings them. */
@Composable
private fun WholeScreen(on: Boolean) {
    val host = LocalHost.current ?: return
    DisposableEffect(on) {
        val b = WindowCompat.getInsetsController(host.window, host.window.decorView)
        if (on) { b.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; b.hide(WindowInsetsCompat.Type.systemBars()) }
        onDispose { if (on) b.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

@Composable
private fun Picture(s: ShapeShow, bars: Boolean, onTap: () -> Unit) {
    val paint = remember { ShapePaint() }; val tap by androidx.compose.runtime.rememberUpdatedState(onTap)
    Canvas(Modifier.fillMaxSize().onSizeChanged { s.size(it.width, it.height) }.semantics { contentDescription = "${ShapeLook.entries[s.look].title}, moved by the sound"; onClick(if (bars) "Hide the buttons" else "Show the buttons") { tap(); true } }
        .pointerInput(s) { awaitEachGesture {
            val first = awaitFirstDown(); var far = false; val since = first.uptimeMillis; var last = since
            try {
                s.touch(true, first.position.x / size.width, first.position.y / size.height)
                while (true) {
                    val e = awaitPointerEvent(); val p = e.changes.firstOrNull { it.id == first.id } ?: break
                    last = p.uptimeMillis; if ((p.position - first.position).getDistance() > viewConfiguration.touchSlop) far = true
                    if (!p.pressed) break
                    p.consume(); s.touch(true, p.position.x / size.width, p.position.y / size.height)
                }
            } finally { s.touch(false, 0.5f, 0.5f) }
            if (!far && last - since < viewConfiguration.longPressTimeoutMillis) tap()
        } }) { if (s.tick >= 0) s.world?.let { w -> drawIntoCanvas { paint.draw(it.nativeCanvas, size.width.toInt(), size.height.toInt(), w, s.dyes) } } }
}

private val scrim = Night.scrim

@Composable
private fun BoxScope.Top(s: ShapeShow, onBack: () -> Unit) = Row(Modifier.align(Alignment.TopStart).fillMaxWidth().background(Brush.verticalGradient(listOf(scrim.copy(alpha = 0.62f), scrim.copy(alpha = 0f)))).windowInsetsPadding(WindowInsets.safeDrawing).padding(start = 4.dp, end = 16.dp, bottom = 24.dp), verticalAlignment = Alignment.CenterVertically) {
    IconBtn(R.drawable.ic_arrow_back, "Back", onClick = onBack)
    Say(s.from.name, Type.title, Modifier.weight(1f).padding(start = 4.dp), lines = 2)
}

@Composable
private fun BoxScope.Foot(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) = Column(
    Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(scrim.copy(alpha = 0f), scrim.copy(alpha = 0.66f), scrim.copy(alpha = 0.78f)))).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 28.dp, bottom = 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally, content)

@Composable
private fun BoxScope.Controls(s: ShapeShow, onLook: (Int) -> Unit, onTouch: () -> Unit, onColours: () -> Unit) = Foot {
    s.fault?.let { Say(it, Type.body, Modifier.widthIn(max = 480.dp).padding(horizontal = 20.dp, vertical = 8.dp)) }
    val along = rememberScrollState(); LaunchedEffect(along.maxValue) { if (along.maxValue in 1 until Int.MAX_VALUE) along.scrollTo(along.maxValue * s.look / (ShapeLook.entries.size - 1)) } // the one that is chosen is in sight
    Row(Modifier.fillMaxWidth().horizontalScroll(along).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) { ShapeLook.entries.forEachIndexed { i, l -> Chip(l.title, i == s.look) { onLook(i) } } }
    if (!s.live && s.fault == null) Column(Modifier.widthIn(max = 640.dp).padding(horizontal = 20.dp)) {
        YarnLine(s.from.wave, s.long, s.at, s.playing, 1f, Ui.c.text, Ui.dye.cloth, lead = false) { onTouch(); s.seek(it) }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Say(length(s.at), Type.meta); if (s.long > 0) Say(length(s.long), Type.meta) }
    }
    if (s.fault == null) Row(Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 16.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
        IconBtn(R.drawable.ic_palette, "Colours and calm", onClick = onColours)
        IconBtn(if (s.live) (if (s.playing) R.drawable.ic_mic else R.drawable.ic_mic_off) else if (s.playing) R.drawable.ic_pause else R.drawable.ic_play_arrow, if (s.live) (if (s.playing) "Stop listening" else "Listen") else if (s.playing) "Pause" else "Play", size = 36.dp) { onTouch(); s.toggle() }
        IconBtn(R.drawable.ic_videocam, "Make a video") { onTouch(); s.film() }
    }
}

@Composable
private fun BoxScope.Taking(s: ShapeShow) = Foot {
    Say("${length(s.taken * 1000L)} of ${length(ShapeTake.LONGEST * 1000L)}", Type.titleSmall)
    Button("Finish the video", Modifier.padding(horizontal = 16.dp), icon = R.drawable.ic_stop) { s.finish() }
}

@Composable
private fun BoxScope.Making(s: ShapeShow) = Foot {
    val part = (s.making * 100).toInt().coerceIn(0, 100)
    Box(Modifier.semantics { contentDescription = "$part percent" }) { ProgressRing(s.making, 72.dp, Ui.c.text) }
    Say("Your video is being made on this phone", Type.titleSmall, Modifier.padding(horizontal = 20.dp).semantics { liveRegion = LiveRegionMode.Polite })
    Button("Cancel", kind = Btn.TEXT) { s.cancel() }
}

@Composable
private fun Colours(s: ShapeShow, still: Boolean, onDyes: (IntArray) -> Unit, onCalm: (Boolean) -> Unit, onClose: () -> Unit) = Sheet(onClose) {
    Say("Colours", Type.title, Modifier.padding(horizontal = 20.dp))
    Say("Up to ${ShapePaint.MANY}. The first one dyes the cloth behind the picture.", Type.bodySmall, Modifier.padding(horizontal = 20.dp), Ui.c.text2)
    Night.dyes.forEachIndexed { i, d ->
        val on = i in s.dyes; val full = !on && s.dyes.size >= ShapePaint.MANY; val alone = on && s.dyes.size == 1
        Item(d.name, if (alone) "One has to stay" else if (on) "Number ${s.dyes.indexOf(i) + 1}" else null, enabled = !full && !alone,
            front = { Box(Modifier.size(28.dp).clip(Shape.full).background(d.solid)) }, end = { app.relay.ui.Tied(on, !full && !alone) }) { onDyes(if (on) s.dyes.filter { it != i }.toIntArray() else s.dyes + i) }
    }
    Toggle("Calm", if (still) "On, because this phone asks for less movement" else "Slower and softer, without the kick of the beat", s.calm, enabled = !still) { onCalm(it) }
}

/** What was made, and where it goes. */
@Composable
private fun Ready(s: ShapeShow) {
    val a = LocalActs.current; val nav = LocalNav.current; val c = LocalContext.current
    val film = s.made?.extension != "jpg"; val word = if (film) "video" else "picture"
    val place = rememberPlace({ if (s.made?.extension == "jpg") "image/jpeg" else "video/mp4" }) { u, down ->
        val f = s.made
        a.run { if (f == null) { withContext(Dispatchers.IO) { unmake(c, u) }; say("It could not be saved.") } else { whole(c, u) { o -> f.inputStream().use { it.copyTo(o, 1 shl 16) } }; if (down) saved(c, placed("Saved", true), u) else say("Saved") } }
    }
    if (s.refused) Ask("This phone cannot make the video", "None of its encoders took it. The last moment can become a picture instead.", "Make a picture", danger = false, no = "Leave it", onNo = { s.instead(false) }) { s.instead(true) }
    var away by remember(s.made) { mutableStateOf(false) }
    if (s.made != null && !away) Sheet({ s.drop() }) {
        Say("Your $word is ready", Type.title, Modifier.padding(horizontal = 20.dp))
        Item("Send it to a chat", null, R.drawable.ic_forward) { s.give()?.let { nav.go(Page.Share(Outside.keep("", listOf(Uri.fromFile(it))))) } }
        Item("Save it on this phone", null, R.drawable.ic_download) { away = true; place(if (film) "Shapes of sound.mp4" else "Shapes of sound.jpg") }
        Item("Throw it away", "It is kept nowhere else", R.drawable.ic_delete, danger = true) { s.drop() }
    }
    if (s.made != null && away) Kept(word) { away = false }
}

/** While the question where to stands, and after it: the way back to what was made. */
@Composable
private fun Kept(word: String, onBack: () -> Unit) = Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 64.dp), Alignment.TopCenter) { Button("Your $word", small = true, onClick = onBack) }
