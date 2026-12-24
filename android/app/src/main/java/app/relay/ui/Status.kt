package app.relay.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import app.relay.R
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.Story

/** Words are printed on cloth; every colour keeps white text readable (at least 4.5 to 1). */
private fun paper(n: Int) = Day.dyes[n.coerceIn(0, Day.dyes.lastIndex)].cloth
@Composable
private fun Modifier.behind(style: Int?): Modifier = if (style == null) background(Color.Black) else cloth(paper(style))
private fun wordsSize(n: Int) = if (n < 60) 34 else if (n < 160) 26 else if (n < 350) 20 else 16

@Composable
fun NewStatusPage(camera: Boolean) {
    val nav = LocalNav.current
    val a = LocalActs.current
    val c = LocalContext.current
    var shoot by rememberSaveable { mutableStateOf(camera) }
    var file by rememberSaveable { mutableStateOf<Uri?>(null) }
    var words by rememberSaveable { mutableStateOf("") }
    var style by rememberSaveable { mutableIntStateOf(0) }
    var hours by rememberSaveable { mutableIntStateOf(24) }
    val hidden = remember { mutableStateListOf<String>() }
    var who by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val friends by remember { a.dao.friendsFlow() }.collectAsStateWithLifecycle(emptyList())
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) file = it }
    if (shoot) return Shutter({ shoot = false; if (file == null && camera) nav.back() }) { file = it; shoot = false }
    fun leave() { file?.let(::drop); nav.back() }
    androidx.activity.compose.BackHandler(onBack = ::leave)
    LightBars()

    fun post() {
        busy = true
        a.run({ leave() }) {
            try { val f = file?.let { Attach.file(c, engine, Attach.look(c, it)) }; chats.postStory(words.trim(), style, f, hours, hidden.toSet()) } finally { busy = false }
        }
    }
    val u = file
    OnBlack(u != null) { Column(Modifier.fillMaxSize().behind(style.takeIf { u == null }).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(R.drawable.ic_close, "Close", tint = Color.White, onClick = ::leave)
            Say("New status", Type.titleSmall, Modifier.weight(1f), Color.White)
            if (u == null) IconBtn(R.drawable.ic_palette, "Another colour", tint = Color.White) { style = (style + 1) % Day.dyes.size } else IconBtn(R.drawable.ic_delete, "Take the picture away", tint = Color.White) { drop(u); file = null }
            IconBtn(R.drawable.ic_photo_library, "Choose a photo or video", tint = Color.White) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
            IconBtn(R.drawable.ic_photo_camera, "Camera", tint = Color.White) { shoot = true }
        }
        if (u == null) Box(Modifier.weight(1f).fillMaxWidth().padding(28.dp), Alignment.Center) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            BasicTextField(words, { words = it.take(700) }, Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Words of your status" }, textStyle = Type.headline.copy(color = Color.White, fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { wordsSize(words.length).dp.toSp() }, lineHeight = androidx.compose.ui.unit.TextUnit.Unspecified, textAlign = TextAlign.Center), cursorBrush = SolidColor(if (words.isEmpty()) Color.Transparent else Color.White))
            if (words.isEmpty()) Say("Write something", Type.headline, color = Color.White.copy(alpha = 0.6f))
        } else {
            val shot by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, u) { value = runCatching { if (Attach.look(c, u).kind == FileKind.VIDEO) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { android.media.MediaMetadataRetriever().use { it.setDataSource(c, u); it.getFrameAtTime(0) } } else Attach.bitmap(c, u, 1600) }.getOrNull() }
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { shot?.let { androidx.compose.foundation.Image(remember(it) { it.asImageBitmap() }, "Your picture", Modifier.fillMaxSize()) } ?: Spinner(color = Color.White) }
            Field(words, { words = it.take(700) }, "", Modifier.padding(12.dp), hint = "Add words", single = false, lines = 3)
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Chip(if (hours == 24) "24 hours" else "$hours hours", false, R.drawable.ic_schedule) { hours = when (hours) { 6 -> 24; 24 -> 48; else -> 6 } }
            Chip(if (hidden.isEmpty()) "All contacts" else "${friends.size - hidden.size} of ${friends.size}", hidden.isNotEmpty(), R.drawable.ic_group) { who = true }
            Box(Modifier.weight(1f))
            Button("Share", enabled = words.isNotBlank() || u != null, busy = busy, small = true) { post() }
        }
    } }
    if (who) Sheet({ who = false }) {
        Say("Who can see it", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        LazyColumn(Modifier.weight(1f, false)) { items(friends, { it.id }) { p -> Toggle(p.shown, null, p.id !in hidden) { on -> if (on) hidden -= p.id else hidden += p.id } } }
        if (friends.isEmpty()) Say("Your status reaches people you are connected with. There is nobody yet.", Type.body, Modifier.padding(24.dp), Ui.c.text2)
    }
}

private const val SHOWN = 6_000

/** Somebody's status, one part after the other. Hold to pause, tap the sides to move. */
@Composable
fun StatusPage(who: String) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val me by a.engine.me.collectAsStateWithLifecycle()
    val start = remember { a.engine.now() }
    val people by remember { a.dao.storyGroupsFlow(start) }.collectAsStateWithLifecycle(null)
    var now by rememberSaveable { mutableStateOf(who) }
    val stories by remember(now) { a.dao.storiesFlow(now, start) }.collectAsStateWithLifecycle(null)
    var at by remember(now) { mutableIntStateOf(-1) }
    var hold by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf(false) }
    var words by remember(now) { mutableStateOf("") }
    val mine = now == me?.id
    val person = people?.find { it.contact.id == now }?.contact
    val all = stories
    LightBars()
    LaunchedEffect(all) { if (all != null) { if (all.isEmpty()) nav.back() else if (at < 0) at = all.indexOfFirst { !it.seen }.coerceAtLeast(0) else if (at > all.lastIndex) at = all.lastIndex } }
    val s = all?.getOrNull(at)
    val files by remember(s?.guid) { a.dao.filesFlow(s?.guid.orEmpty()) }.collectAsStateWithLifecycle(emptyList())
    val f = files.firstOrNull()
    val ready = f == null || f.path != null
    LaunchedEffect(s?.guid) { if (s != null && !s.seen) a.run { chats.seenStory(s) } }
    LaunchedEffect(f?.id, ready) { if (f != null && !ready) a.run { engine.media.fetch(f.id) } }

    fun move(by: Int) {
        val list = all ?: return
        if (at + by in list.indices) { at += by; return }
        val order = people?.map { it.contact.id }.orEmpty()
        val next = order.getOrNull(order.indexOf(now) + by)
        if (next == null || mine) { if (by > 0) nav.back() else at = 0 } else now = next
    }

    val share = remember { Animatable(0f) }
    val length = if (f?.kind == FileKind.VIDEO && f.millis > 0) f.millis.toInt().coerceAtMost(5 * 60_000) else SHOWN + (s?.text?.length ?: 0) * 40
    val reader = (c.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE) as android.view.accessibility.AccessibilityManager).isTouchExplorationEnabled
    LaunchedEffect(s?.guid) { share.snapTo(0f) }
    LaunchedEffect(s?.guid, hold, sheet, ready, words.isEmpty()) {
        if (s == null || hold || sheet || !ready || words.isNotEmpty() || reader) return@LaunchedEffect // a screen reader needs its own time
        // Counted, not animated: with animations switched off in Android an animation ends at once and every part would flash by.
        val step = 50f / length
        while (share.value < 1f) { delay(50); share.snapTo((share.value + step).coerceAtMost(1f)) }
        move(1)
    }

    Column(Modifier.fillMaxSize().behind(s?.style.takeIf { f == null }).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), Arrangement.spacedBy(4.dp)) {
            all.orEmpty().forEachIndexed { i, _ -> androidx.compose.foundation.Canvas(Modifier.weight(1f).height(10.dp).padding(horizontal = 4.dp)) {
                val y = center.y; val w = 2.4.dp.toPx(); val to = size.width * if (i < at) 1f else if (i == at) share.value else 0f
                drawLine(Color.White.copy(alpha = 0.4f), androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y), w, androidx.compose.ui.graphics.StrokeCap.Round)
                if (to > 0f) drawLine(Color.White, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(to, y), w, androidx.compose.ui.graphics.StrokeCap.Round)
                if (i == at) drawCircle(Color.White, 4.dp.toPx(), androidx.compose.ui.geometry.Offset(to, y))
            } }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            IconBtn(R.drawable.ic_arrow_back, "Back", tint = Color.White) { nav.back() }
            Avatar(now, if (mine) me?.name.orEmpty() else person?.shown.orEmpty(), if (mine) me?.picture else person?.avatar, 40.dp)
            Column(Modifier.weight(1f)) { Say(if (mine) "My status" else person?.shown.orEmpty(), Type.titleSmall, color = Color.White, lines = 1); s?.let { Say(moment(c, it.at), Type.caption, color = Color.White.copy(alpha = 0.85f)) } }
            if (mine) IconBtn(R.drawable.ic_add, "Add to my status", tint = Color.White) { nav.go(Page.NewStatus(false)) }
        }
        Box(Modifier.weight(1f).fillMaxWidth().pointerInput(now, at, all?.size) {
            detectTapGestures(onPress = { hold = true; tryAwaitRelease(); hold = false }, onTap = { if (it.x < size.width / 3) move(-1) else move(1) })
        }.semantics { onClick("Next") { move(1); true } }, Alignment.Center) {
            if (s != null) androidx.compose.runtime.key(s.guid) { Part(s, f, ready) }
        }
        if (mine && s != null) Row(Modifier.fillMaxWidth().padding(8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            val seen by remember(s.guid) { a.dao.viewersFlow(s.guid) }.collectAsStateWithLifecycle(emptyList())
            Row(Modifier.clip(Shape.full).clickable(enabled = seen.isNotEmpty()) { sheet = true }.padding(horizontal = 14.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Glyph(R.drawable.ic_visibility, tint = Color.White, size = 20.dp); Say(if (seen.isEmpty()) "Nobody has seen it yet" else "Seen by ${seen.size}", Type.label, color = Color.White) }
            IconBtn(R.drawable.ic_delete, "Delete this part", tint = Color.White) { a.run { chats.deleteStory(s) } }
            if (sheet) Sheet({ sheet = false }) { Say("Seen by", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp)); LazyColumn(Modifier.weight(1f, false)) { items(seen, { it.contact.id }) { p -> PersonRow(p.contact) { sheet = false; nav.talk(p.contact.id) } } } }
        } else if (s != null && person != null) Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Field(words, { words = it.take(2000) }, "", Modifier.weight(1f), "Reply to ${person.shown}")
            Box(Modifier.size(52.dp).clip(Shape.full).background(if (words.isBlank()) Color.White.copy(alpha = 0.2f) else Ui.c.ink).clickable(enabled = words.isNotBlank(), onClickLabel = "Send") {
                val t = words.trim(); words = ""
                a.run({ a.say("Sent to ${person.shown}") }) { chats.send(person.id, "> ${s.text.ifBlank { if (f?.kind == FileKind.VIDEO) "Video" else "Photo" }.take(120).replace("\n", " ")}\n$t") }
            }.semantics { contentDescription = "Send" }, Alignment.Center) { Glyph(R.drawable.ic_arrow_upward, tint = Ui.c.onInk) }
        }
    }
}

@Composable
private fun Part(s: Story, f: FileRow?, ready: Boolean) {
    val a = LocalActs.current
    if (f == null) Say(s.text, Type.headline.copy(fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { wordsSize(s.text.length).dp.toSp() }, lineHeight = androidx.compose.ui.unit.TextUnit.Unspecified), Modifier.padding(28.dp), Color.White, align = TextAlign.Center)
    else Box(Modifier.fillMaxSize(), Alignment.Center) {
        when {
            !ready -> { Picture(f, Modifier.fillMaxSize(), ContentScale.Fit, blank = Color.Black); Spinner(color = Color.White) }
            f.kind == FileKind.VIDEO -> VideoPlayer({ a.engine.media.seek(f) }, f.width, f.height, front = true, bars = false, onTap = {})
            else -> Picture(f, Modifier.fillMaxSize(), ContentScale.Fit, 1600, Color.Black)
        }
        if (s.text.isNotBlank()) Say(s.text, Type.title, Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)))).padding(start = 24.dp, end = 24.dp, top = 56.dp, bottom = 20.dp), Color.White)
    }
}
