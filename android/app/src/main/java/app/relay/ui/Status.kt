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
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.toMutableStateList
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.scale
import app.relay.core.Message
import app.relay.core.unb64
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import app.relay.R
import app.relay.core.FileKind
import app.relay.core.FileRow
import app.relay.core.FileState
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
    var shoot by rememberSaveable { mutableStateOf(camera) }
    val files = rememberSaveable(saver = listSaver<MutableList<Uri>, Uri>({ it.toList() }, { it.toMutableStateList() })) { mutableStateListOf<Uri>().apply { addAll(StatusDraft.picked); StatusDraft.picked = emptyList() } } // chosen on the status place
    var words by rememberSaveable { mutableStateOf("") }
    var style by rememberSaveable { mutableIntStateOf(0) }
    var hours by rememberSaveable { mutableIntStateOf(24) }
    val hidden = rememberSaveable(saver = listSaver<MutableList<String>, String>({ it.toList() }, { it.toMutableStateList() })) { mutableStateListOf<String>() } // kept when Android makes the page anew
    var who by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val loaded by remember { a.dao.friendsFlow() }.collectAsStateWithLifecycle(null)
    val friends = loaded.orEmpty()
    var primed by rememberSaveable { mutableStateOf(false) }
    // Nothing goes before "Who sees my status" is known: a status that should be hidden from somebody must never reach them first.
    // Somebody who becomes a contact while this page is open follows the same choice: "only these" must not reach a new contact.
    val known = rememberSaveable(saver = listSaver<MutableList<String>, String>({ it.toList() }, { it.toMutableStateList() })) { mutableStateListOf<String>() }
    LaunchedEffect(loaded) {
        val new = (loaded ?: return@LaunchedEffect).map { it.id } - known.toSet()
        if (new.isNotEmpty()) { val w = a.engine.tx { StatusWho.read(this) }; hidden.addAll(StatusWho.hidden(w, new) - hidden.toSet()); known.addAll(new) } // as chosen under "Who sees my status"
        primed = true
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { a.graph.lock.returned(it.isNotEmpty()); if (it.isNotEmpty()) { files.clear(); files.addAll(it) } }
    var gone by remember { mutableStateOf(false) }
    fun leave(keep: Boolean = false) { if (gone) return; gone = true; if (!keep) files.forEach(::drop); nav.back() } // what is sent is still being made from the camera's file
    @Composable
    fun Reach() {
        Chip(if (hours == 24) "24 hours" else "$hours hours", false, R.drawable.ic_schedule) { hours = when (hours) { 6 -> 24; 24 -> 48; else -> 6 } }
        Chip(if (hidden.isEmpty()) "All contacts" else "${friends.size - hidden.size} of ${friends.size}", hidden.isNotEmpty(), R.drawable.ic_group) { who = true }
    }
    when {
        // The camera app ends a video after 90 seconds where it follows that; a longer one is cut or split on the next page.
        shoot -> Shutter({ shoot = false; if (files.isEmpty() && camera) nav.back() }, Shrink.STATUS_LONGEST) { files.clear(); files += it; shoot = false }
        // Photos and videos get the same last look as in a chat: words and drawing on them, cutting, sound off; videos longer than 90 seconds are cut or split.
        files.isNotEmpty() && !primed -> Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) { Spinner(color = Color.White) }
        files.isNotEmpty() -> SendPage("", files.toList(), false, words, status = { StatusTo(hours, hidden.toSet(), known.toSet()) }, extra = { Reach() }, onClose = { files.forEach(::drop); files.clear(); if (camera) leave() }) { leave(keep = true) }
        else -> {
            androidx.activity.compose.BackHandler { leave() }
            LightBars()
            fun post() {
                if (busy) return
                busy = true
                a.run { try { chats.postStory(words.trim(), style, null, hours, hidden.toSet(), known.toSet()); leave() } finally { busy = false } }
            }
            Column(Modifier.fillMaxSize().behind(style).statusBarsPadding().navigationBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBtn(R.drawable.ic_close, "Close", tint = Color.White) { leave() }
                    Say("New status", Type.titleSmall, Modifier.weight(1f), Color.White)
                    IconBtn(R.drawable.ic_palette, "Another colour", tint = Color.White) { style = (style + 1) % Day.dyes.size }
                    IconBtn(R.drawable.ic_photo_library, "Choose photos or videos", tint = Color.White) { a.graph.lock.trip(); pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
                    IconBtn(R.drawable.ic_photo_camera, "Camera", tint = Color.White) { shoot = true }
                }
                Box(Modifier.weight(1f).fillMaxWidth().padding(28.dp), Alignment.Center) {
                    val focus = remember { FocusRequester() }
                    LaunchedEffect(Unit) { focus.requestFocus() }
                    BasicTextField(words, { words = it.take(700) }, Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Words of your status" }, textStyle = Type.headline.written().copy(color = Color.White, fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { wordsSize(words.length).dp.toSp() }, lineHeight = androidx.compose.ui.unit.TextUnit.Unspecified, textAlign = TextAlign.Center), cursorBrush = SolidColor(if (words.isEmpty()) Color.Transparent else Color.White))
                    if (words.isEmpty()) Say("Write something", Type.headline, color = Color.White.copy(alpha = 0.6f))
                }
                if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f) Column(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(12.dp)) { // large words need the whole width
                    androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { Reach() }
                    Button("Share", Modifier.fillMaxWidth(), enabled = words.isNotBlank() && primed, busy = busy) { post() }
                } else Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Reach()
                    Box(Modifier.weight(1f))
                    Button("Share", enabled = words.isNotBlank() && primed, busy = busy, small = true) { post() }
                }
            }
        }
    }
    if (who) Sheet({ who = false }, own = true) {
        Say("Who can see it", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        LazyColumn(Modifier.weight(1f, false)) { items(friends, { it.id }) { p -> Toggle(p.shown, null, p.id !in hidden) { on -> if (on) hidden -= p.id else hidden += p.id } } }
        if (friends.isEmpty()) Say("Your status reaches people you are connected with. There is nobody yet.", Type.body, Modifier.padding(24.dp), Ui.c.text2)
    }
}

private const val SHOWN = 6_000

/** Somebody's status, one part after the other. Hold to pause, tap the sides to move, swipe up to react. */
@Composable
fun StatusPage(who: String, seenFirst: Boolean = false) {
    val a = LocalActs.current
    val nav = LocalNav.current
    val c = LocalContext.current
    val me by a.engine.me.collectAsStateWithLifecycle()
    val start = remember { a.engine.now() }
    val people by remember { a.dao.storyGroupsFlow(start) }.collectAsStateWithLifecycle(null)
    var now by rememberSaveable { mutableStateOf(who) }
    val stories by remember(now) { a.dao.storiesFlow(now, start) }.collectAsStateWithLifecycle(null)
    var at by rememberSaveable(now) { mutableIntStateOf(-1) }
    var part by rememberSaveable(now) { mutableStateOf("") } // the part itself: when an earlier one is deleted meanwhile, this one stays
    var hold by remember { mutableStateOf(false) }
    var away by remember { mutableStateOf(false) }
    val seenList = rememberHub() // back from a chat opened from "Seen by" shows the list again
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (seenFirst && !asked) { asked = true; seenList.show() } }
    val sheet = seenList.shown
    var feel by remember { mutableStateOf(false) }
    var words by rememberSaveable(now) { mutableStateOf("") }
    var typing by remember { mutableStateOf(false) }
    var dropping by remember { mutableStateOf(false) }
    // The order of the people as it was when the viewer opened: a person who was just seen moves down in the list, and the next
    // one must still be the next one. Who comes new goes to the end.
    var order by rememberSaveable { mutableStateOf(listOf<String>()) }
    LaunchedEffect(people) { people?.map { it.contact.id }?.let { ids -> order = order.filter { it in ids || it == now } + ids.filter { it !in order } } }
    val audio = remember { c.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager }
    var muted by rememberSaveable { mutableStateOf(audio.ringerMode != android.media.AudioManager.RINGER_MODE_NORMAL) } // follows the phone's silent mode
    val mine = now == me?.id
    // Asked for on its own: somebody whose status is muted is not among those who follow one another, but has a name and can be answered.
    val person = remember(now) { a.dao.contactFlow(now) }.collectAsStateWithLifecycle(null).value?.takeIf { it.id == now }
    val all = stories
    val spot = if (at < 0 || all.isNullOrEmpty()) -1 else all.indexOfFirst { it.guid == part }.let { if (it >= 0) it else at.coerceAtMost(all.lastIndex) }
    fun show(i: Int) { at = i; part = all?.getOrNull(i)?.guid.orEmpty() }
    LightBars()
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { away = true }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { away = false }
    LaunchedEffect(all) { if (all != null) { if (all.isEmpty()) nav.back() else show(if (at < 0) all.indexOfFirst { !it.seen }.coerceAtLeast(0) else spot) } }
    val s = all?.getOrNull(spot)
    LaunchedEffect(mine, s?.guid) { if (mine) a.run { engine.tx { MyLook.mark(this, engine.now()) } } } // what was seen until now is no news any more
    // Null until it is known whether this part has a picture, and whether that is here: until then nothing counts as shown or seen.
    val files = androidx.compose.runtime.key(s?.guid) { remember { a.dao.filesFlow(s?.guid.orEmpty()) }.collectAsStateWithLifecycle(null).value }
    val f = files?.firstOrNull()
    val ready = files != null && (f == null || f.state == FileState.READY) // it has its place on the phone as soon as it begins to come, so that says nothing
    val video = f?.kind == FileKind.VIDEO && ready
    LaunchedEffect(s?.guid, ready) { if (s != null && !s.seen && ready) a.run { chats.seenStory(s) } } // seen when it could be seen
    LaunchedEffect(f?.id, ready) { if (f != null && !ready) a.run { engine.media.fetch(f.id) } }
    // The next part is brought ahead of time only on Wi-Fi or another network that costs nothing.
    val next = all?.getOrNull(spot + 1)
    LaunchedEffect(next?.guid) {
        val net = c.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        if (next != null && !net.isActiveNetworkMetered) runCatching { a.engine.tx { files(next.guid) }.firstOrNull { it.state != FileState.READY }?.let { a.engine.media.fetch(it.id) } }
    }

    fun move(by: Int) {
        val list = all ?: return
        feel = false
        if (spot + by in list.indices) { show(spot + by); return }
        val here = order.indexOf(now) // -1: a muted person, opened on its own
        val nextWho = if (here < 0) null else order.getOrNull(here + by)
        if (nextWho == null || mine) { if (by > 0) nav.back() else show(0) } else now = nextWho
    }

    val share = remember { Animatable(0f) }
    val length = SHOWN + (s?.text?.length ?: 0) * 40
    val reader = (c.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE) as android.view.accessibility.AccessibilityManager).isTouchExplorationEnabled
    val paused = hold || sheet || feel || away || words.isNotEmpty() || typing || dropping
    LaunchedEffect(s?.guid) { share.snapTo(0f) }
    LaunchedEffect(s?.guid, paused, ready, video) {
        if (s == null || paused || !ready || reader || video) return@LaunchedEffect // a screen reader needs its own time; a video counts itself
        // Counted, not animated: with animations switched off in Android an animation ends at once and every part would flash by.
        val step = 50f / length
        while (share.value < 1f) { delay(50); share.snapTo((share.value + step).coerceAtMost(1f)) }
        move(1)
    }
    val scope = rememberCoroutineScope()
    var burst by remember { mutableStateOf("") }

    Box(Modifier.fillMaxSize().shared(Travel.status(now), bounds = true).background(Color.Black)) { // grown out of the card on the status place
    Column(Modifier.fillMaxSize().behind(s?.style.takeIf { f == null }).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), Arrangement.spacedBy(4.dp)) {
            all.orEmpty().forEachIndexed { i, _ -> androidx.compose.foundation.Canvas(Modifier.weight(1f).height(10.dp).padding(horizontal = 4.dp)) {
                val y = center.y; val w = 2.4.dp.toPx(); val to = size.width * if (i < spot) 1f else if (i == spot) share.value else 0f
                drawLine(Color.White.copy(alpha = 0.4f), androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y), w, androidx.compose.ui.graphics.StrokeCap.Round)
                if (to > 0f) drawLine(Color.White, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(to, y), w, androidx.compose.ui.graphics.StrokeCap.Round)
                if (i == spot) drawCircle(Color.White, 4.dp.toPx(), androidx.compose.ui.geometry.Offset(to, y))
            } }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            IconBtn(R.drawable.ic_arrow_back, "Back", tint = Color.White) { nav.back() }
            Avatar(now, if (mine) me?.name.orEmpty() else person?.shown.orEmpty(), if (mine) me?.picture else person?.avatar, 40.dp, Modifier.shared(Travel.face("status/$now"), Shape.full))
            Column(Modifier.weight(1f)) { Say(if (mine) "My status" else person?.shown.orEmpty(), Type.titleSmall, color = Color.White, lines = 1); s?.let { Say(moment(c, it.at), Type.caption, color = Color.White.copy(alpha = 0.85f)) } }
            if (video) IconBtn(if (muted) R.drawable.ic_volume_off else R.drawable.ic_volume_up, if (muted) "Sound is off" else "Sound is on", tint = Color.White) { muted = !muted }
            if (mine) IconBtn(R.drawable.ic_add, "Add to my status", tint = Color.White) { nav.go(Page.NewStatus(false)) }
        }
        if (mine) Posting()
        Box(Modifier.weight(1f).fillMaxWidth().pointerInput(now, s?.guid, all?.size) {
            detectTapGestures(onPress = { hold = true; tryAwaitRelease(); hold = false }, onLongPress = {} /* held to look longer: letting go is no tap */, onTap = { if (it.x < size.width / 3) move(-1) else move(1) })
        }.pointerInput(mine) {
            if (!mine) detectVerticalDragGestures { ch, by -> if (by < -12) { ch.consume(); feel = true } } // swipe up: the reactions
        }.semantics {
            onClick("Next") { move(1); true }
            customActions = listOf(androidx.compose.ui.semantics.CustomAccessibilityAction("Previous") { move(-1); true }, androidx.compose.ui.semantics.CustomAccessibilityAction("Next") { move(1); true })
        }, Alignment.Center) {
            if (s != null) androidx.compose.runtime.key(s.guid) {
                if (video) StoryVideo(f!!, s, paused, muted, { done, whole -> scope.launch { share.snapTo(if (whole > 0) (done.toFloat() / whole).coerceIn(0f, 1f) else 0f) } }) { move(1) }
                else if (files != null) Part(s, f, ready, "part ${spot + 1} of ${all.orEmpty().size}")
            }
        }
        if (mine && s != null) Refused("story:${s.guid}", Color.White)
        if (mine && s != null) Row(Modifier.fillMaxWidth().padding(8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            val seen by remember(s.guid) { a.dao.viewersFlow(s.guid) }.collectAsStateWithLifecycle(emptyList())
            val felt by androidx.compose.runtime.produceState(emptyMap<String, Pair<Long, String?>>(), seen) { value = a.engine.tx { Stories.viewers(this, s.guid, seen.map { it.contact.id }) } }
            Row(Modifier.clip(Shape.full).clickable(enabled = seen.isNotEmpty()) { seenList.show() }.padding(horizontal = 14.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Glyph(R.drawable.ic_visibility, tint = Color.White, size = 20.dp); Say(if (seen.isEmpty()) "Nobody has seen it yet" else "Seen by ${seen.size}", Type.label, color = Color.White) }
            val saver = rememberSaver()
            if (f?.path != null) IconBtn(R.drawable.ic_download, "Save to the phone", tint = Color.White) { saver.save(listOf(f)) }
            IconBtn(R.drawable.ic_delete, "Delete this part for everybody", tint = Color.White) { dropping = true }
            if (dropping) Ask("Delete this part?", "Nobody can see it any more, also those who have not seen it yet.", "Delete", onNo = { dropping = false }) { dropping = false; a.run { chats.deleteStory(s) } }
            if (sheet && seen.isNotEmpty()) Sheet({ seenList.close() }, own = true) {
                Say("Seen by", Type.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                LazyColumn(Modifier.weight(1f, false)) { items(seen, { it.contact.id }) { p ->
                    val (t, e) = felt[p.contact.id] ?: (0L to null)
                    PersonRow(p.contact, { Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { if (e != null) Say(e, Type.title, Modifier.semantics { contentDescription = "Reacted with ${FEELINGS.firstOrNull { it.first == e }?.second ?: e}" }); if (t > 0) Say(moment(c, t), Type.caption, color = Ui.c.text2) } }) { seenList.go(nav, Page.Talk(p.contact.id)) }
                } }
            }
        } else if (s != null && person != null) Column(Modifier.fillMaxWidth()) {
            // A reaction or an answer goes to their chat, quoting this part of the status with its picture.
            var tick by remember(s.guid) { mutableIntStateOf(0) }
            val focus = androidx.compose.ui.platform.LocalFocusManager.current
            val sent by androidx.compose.runtime.produceState<Message?>(null, s.guid, tick) { value = a.engine.tx { Stories.myReaction(this, person.id, s.guid) } }
            var going by remember(s.guid) { mutableStateOf(false) } // a second quick tap waits for the first: never two reactions
            /** [on]: what the button said when it was touched, "React" or "Take back". */
            fun react(e: String, on: Boolean) {
                if (going) return
                feel = false
                going = true
                a.run { try {
                    // Read now: the page may not have looked again since the last tap, and would give a second one.
                    val was = engine.tx { Stories.myReaction(this, person.id, s.guid) }
                    if (on == (was?.body == e)) return@run // done already
                    if (on) burst = e
                    if (was != null) chats.delete(listOf(was), everywhere = true) // taken back in both chats
                    if (on) { chats.send(person.id, e, reply = quoted(s)); a.say("Reaction sent to ${person.shown}") }
                    tick++
                } finally { going = false } }
            }
            if (feel) Feelings(sent?.body, ::react)
            Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Field(words, { words = it.take(2000) }, "", Modifier.weight(1f).onFocusChanged { typing = it.hasFocus }, "Reply to ${person.shown}") // the part waits while an answer is begun
                if (words.isBlank()) {
                    val loved = sent?.body == LOVE
                    IconBtn(R.drawable.ic_mood, "More reactions", tint = Color.White) { feel = !feel }
                    IconBtn(if (loved) R.drawable.ic_favorite_fill else R.drawable.ic_favorite, if (loved) "Take back the heart" else "React with a heart", tint = if (loved) Ui.c.danger else Color.White) { react(LOVE, !loved) }
                } else Box(Modifier.size(52.dp).clip(Shape.full).background(Ui.c.ink).clickable(onClickLabel = "Send") {
                    val t = words.trim(); if (t.isEmpty()) return@clickable // a second touch before the page is drawn again
                    words = ""; focus.clearFocus() // sent: the status goes on
                    a.run({ a.say("Sent to ${person.shown}") }) { try { chats.send(person.id, t, reply = quoted(s)) } catch (x: Exception) { if (words.isBlank()) words = t; throw x } } // nothing typed is lost
                }.semantics { contentDescription = "Send" }, Alignment.Center) { Glyph(R.drawable.ic_arrow_upward, tint = Ui.c.onInk) }
            }
        }
    }
    Burst(burst) { burst = "" }
    }
}

/** A short burst of the emoji sent, in the middle of the screen, then gone. */
@Composable
private fun Burst(e: String, onDone: () -> Unit) {
    if (e.isEmpty()) return
    val still = Ui.still
    val grow = remember(e) { Animatable(if (still) 1f else 0.4f) }
    LaunchedEffect(e) { if (!still) grow.animateTo(1.6f, Motion.medium()); delay(if (still) 700 else 350); onDone() }
    Box(Modifier.fillMaxSize(), Alignment.Center) { Say(e, Type.display, Modifier.scale(grow.value).semantics { contentDescription = "" }) }
}

/** The status parts still being made on this phone, with their share and a cross. */
@Composable
private fun Posting() {
    val a = LocalActs.current
    val all by a.engine.media.posting.collectAsStateWithLifecycle()
    all.forEach { (mark, p) ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).semantics(mergeDescendants = true) { }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            androidx.compose.material3.LinearProgressIndicator({ p.share }, Modifier.weight(1f), color = Color.White, trackColor = Color.White.copy(alpha = 0.3f))
            Say(if (p.left > 1) "Sending, ${p.left} parts left" else "Sending, ${(p.share * 100).toInt()}%", Type.caption, color = Color.White)
            IconBtn(R.drawable.ic_close, "Stop sending", tint = Color.White) { a.engine.media.stopPosting(mark) }
        }
    }
}

/** While [on], the other apps are asked for silence; they get the sound back when the video waits, is muted, ends or closes. */
@Composable
internal fun TakesTheSound(on: Boolean) {
    val c = LocalContext.current
    DisposableEffect(on) {
        val audio = c.getSystemService(android.media.AudioManager::class.java)
        val ask = if (on) android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE).build()).build() else null
        ask?.let { runCatching { audio.requestAudioFocus(it) } }
        onDispose { ask?.let { runCatching { audio.abandonAudioFocusRequest(it) } } }
    }
}

/** A status video: plays at once and counts the share of its true length; pauses while held, during a call and while the app is away. */
@Composable
private fun StoryVideo(f: FileRow, s: Story, paused: Boolean, muted: Boolean, onTime: (Long, Long) -> Unit, onEnd: () -> Unit) {
    val a = LocalActs.current
    val c = LocalContext.current
    val p = remember { android.media.MediaPlayer() }
    var ready by remember { mutableStateOf(false) }
    var bad by remember { mutableStateOf(false) }
    var over by remember { mutableStateOf(false) }
    var shape by remember { mutableStateOf(if (f.width > 0 && f.height > 0) f.width.toFloat() / f.height else 9f / 16) }
    val audio = remember { c.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager }
    val end by androidx.compose.runtime.rememberUpdatedState(onEnd)
    TakesTheSound(ready && !paused && !muted && !over)
    DisposableEffect(f.id) {
        val src = ChannelSource { a.engine.media.seek(f) }
        p.setOnPreparedListener { ready = true }
        p.setOnVideoSizeChangedListener { _, x, y -> if (x > 0 && y > 0) shape = x.toFloat() / y }
        p.setOnCompletionListener { over = true; end() }
        p.setOnErrorListener { _, _, _ -> bad = true; true }
        runCatching { p.setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE).build()); p.setDataSource(src); p.prepareAsync() }.onFailure { bad = true }
        onDispose { p.release(); runCatching { src.close() } }
    }
    LaunchedEffect(ready, muted) { if (ready) p.setVolume(if (muted) 0f else 1f, if (muted) 0f else 1f) }
    LaunchedEffect(ready, paused) {
        if (!ready) return@LaunchedEffect
        if (paused) { runCatching { p.pause() }; return@LaunchedEffect }
        a.graph.voice.pause()
        while (!over) {
            val call = audio.mode == android.media.AudioManager.MODE_IN_CALL || audio.mode == android.media.AudioManager.MODE_IN_COMMUNICATION
            runCatching { if (call && p.isPlaying) p.pause() else if (!call && !p.isPlaying) p.start() } // after a call it goes on where it was
            runCatching { onTime(p.currentPosition.toLong(), p.duration.toLong()) }
            delay(100)
        }
    }
    if (!paused) KeepScreenOn()
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        AndroidView({ x -> android.view.TextureView(x).apply { surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(t: android.graphics.SurfaceTexture, w: Int, h: Int) { runCatching { p.setSurface(android.view.Surface(t)) } }
            override fun onSurfaceTextureSizeChanged(t: android.graphics.SurfaceTexture, w: Int, h: Int) = Unit
            override fun onSurfaceTextureDestroyed(t: android.graphics.SurfaceTexture): Boolean { runCatching { p.setSurface(null) }; return true }
            override fun onSurfaceTextureUpdated(t: android.graphics.SurfaceTexture) = Unit
        } } }, Modifier.aspectRatio(shape).semantics { contentDescription = "Status video" })
        if (bad) Say("This video cannot be played on this phone.", color = Color.White)
        else if (!ready) Spinner(48.dp, Color.White)
        if (s.text.isNotBlank()) Say(s.text, Type.title.written(), Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.4f).wrapContentHeight(Alignment.Bottom).verticalScroll(rememberScrollState()).background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)))).padding(start = 24.dp, end = 24.dp, top = 56.dp, bottom = 20.dp), Color.White)
    }
}

@Composable
private fun Part(s: Story, f: FileRow?, ready: Boolean, which: String = "") {
    val a = LocalActs.current
    if (f == null) Say(s.text, Type.headline.written().copy(lineBreak = androidx.compose.ui.text.style.LineBreak.Heading /* no single word left over on the last line */, fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { wordsSize(s.text.length).dp.toSp() }, lineHeight = androidx.compose.ui.unit.TextUnit.Unspecified), Modifier.verticalScroll(rememberScrollState()).padding(28.dp), Color.White, align = TextAlign.Center) // long words in full
    else Box(Modifier.fillMaxSize(), Alignment.Center) {
        when {
            !ready && (f.state == FileState.FAILED || f.state == FileState.GONE) -> Column(Modifier.padding(24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                val gone = f.state == FileState.GONE
                Say(if (gone) "This part is not there any more." else "This part could not be loaded. Check the connection.", Type.body, color = Color.White, align = androidx.compose.ui.text.style.TextAlign.Center)
                if (!gone) Button("Try again", small = true) { a.run { engine.media.fetch(f.id) } }
            }
            !ready -> { Picture(f, Modifier.fillMaxSize(), ContentScale.Fit, blank = Color.Black); Spinner(color = Color.White) }
            f.kind == FileKind.VIDEO -> VideoPlayer(f.id, { a.engine.media.seek(f) }, f.width, f.height, front = true, bars = false)
            else -> Picture(f, Modifier.fillMaxSize().semantics { contentDescription = listOf("Status photo", which, s.text.take(200)).filter { it.isNotBlank() }.joinToString(", ") }, ContentScale.Fit, 1600, Color.Black)
        }
        if (s.text.isNotBlank()) Say(s.text, Type.title.written(), Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.4f).wrapContentHeight(Alignment.Bottom).verticalScroll(rememberScrollState()).background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)))).padding(start = 24.dp, end = 24.dp, top = 56.dp, bottom = 20.dp), Color.White)
    }
}

/** A part of a status as the message an answer or a reaction quotes: with its picture, which stays with the answer after the status is gone. */
private fun quoted(s: Story) = Message(guid = s.guid, chat = s.who, sender = s.who, mine = false, at = s.at, body = if (s.text.isBlank()) "Status" else "Status · ${s.text.replace('\n', ' ').take(120)}")

private const val LOVE = "❤️"
private val FEELINGS = listOf(LOVE to "Love", "😂" to "Funny", "😮" to "Surprised", "😢" to "Sad", "👏" to "Applause", "🔥" to "Great")

/** Reactions and answers to a status are messages in the chat of the two that quote it. */
object Stories {
    private fun quoteOf(m: Message) = if (m.reply.isEmpty()) null else runCatching { app.relay.core.json.decodeFromString(app.relay.core.Quote.serializer(), m.reply) }.getOrNull()
    fun isReaction(m: Message, story: String) = quoteOf(m)?.id == story && FEELINGS.any { it.first == m.body }

    /** The reaction this phone sent to [story] in the chat with [chat], if any. */
    fun myReaction(t: app.relay.core.Tx, chat: String, story: String): Message? = t.latest(chat, 300).map { it.message }.firstOrNull { it.mine && !it.deleted && isReaction(it, story) }

    /** For each viewer: when they saw it, and the emoji they reacted with. */
    fun viewers(t: app.relay.core.Tx, story: String, who: List<String>): Map<String, Pair<Long, String?>> {
        val at = t.viewers(story).associate { it.who to it.at }
        return who.associateWith { w -> (at[w] ?: 0L) to t.latest(w, 300).map { it.message }.firstOrNull { !it.mine && !it.deleted && isReaction(it, story) }?.body }
    }

    /** What a tap on a quoted status does: opens it while it lives, or says that it has ended. */
    suspend fun open(a: Acts, nav: Nav, q: app.relay.core.Quote) {
        val s = a.engine.tx { story(q.id) }
        if (s != null && s.expiresAt > a.engine.now()) nav.go(Page.Status(s.who)) else a.say("This status has ended.")
    }
}

/** Quick reactions to somebody's status. The one sent before is marked; sending it again takes it back. */
@Composable
private fun Feelings(chosen: String?, onPick: (String, Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
        FEELINGS.forEach { (e, name) ->
            val on = chosen == e
            Box(Modifier.size(48.dp).clip(Shape.full).background(if (on) Color.White.copy(alpha = 0.25f) else Color.Transparent).clickable(onClickLabel = if (on) "Take back" else "React with $name") { onPick(e, !on) }.semantics { contentDescription = if (on) "Reacted with $name. Tap to take it back." else "React with $name" }, Alignment.Center) {
                Say(e, Type.title)
            }
        }
    }
}

/** Why the service did not take a picture of a person, a group or a status, with a way to try again. Nothing when all is well. */
@Composable
fun Refused(what: String, color: Color = Ui.c.text) {
    val a = LocalActs.current
    val all by a.engine.media.refused.collectAsStateWithLifecycle()
    val r = all[what] ?: return
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).semantics(mergeDescendants = true) { }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Glyph(R.drawable.ic_error, tint = Ui.c.danger, size = 20.dp)
        Say("The picture did not reach the others. ${explain(r.why)}", Type.bodySmall, Modifier.weight(1f), color)
        Button("Try again", small = true, kind = Btn.TONAL) { a.engine.media.retry(what) }
    }
}

/** The small picture of a quoted photo, video or status. */
@Composable
fun QuoteThumb(q: app.relay.core.Quote) {
    if (q.thumb.isEmpty()) return
    val b = remember(q.thumb) { runCatching { tiny(q.thumb.unb64()) }.getOrNull() } ?: return
    androidx.compose.foundation.Image(b, null, Modifier.padding(4.dp).size(44.dp).clip(Shape.xs), contentScale = ContentScale.Crop)
}
