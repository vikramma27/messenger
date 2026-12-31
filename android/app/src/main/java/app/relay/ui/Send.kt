package app.relay.ui

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke as Line
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.R
import app.relay.core.FileKind
import java.io.IOException
import app.relay.core.Media
import app.relay.core.Message
import app.relay.core.Secrets
import app.relay.core.json
import kotlinx.serialization.Serializable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime

/** A picture, video or file about to be sent, and what the person changed on it. Positions are shares of the picture, so they fit every size. */
@Stable
private class Draft(val p: Attach.Picked, start: PhotoEdit = PhotoEdit()) {
    val steps = EditSteps(start)
    /** Decoded only while it is on screen: twenty large photos must not sit in memory at once. */
    var source by mutableStateOf<Bitmap?>(null)
    var blurred by mutableStateOf<Bitmap?>(null)
    var small by mutableStateOf<Bitmap?>(null)
    var unreadable by mutableStateOf(false)
    /** About what it weighs as it usually goes, and in HD; null until that is known. */
    var weight by mutableStateOf<Attach.Weight?>(null)
    /** The file tells where it was taken: said before it goes as it is. */
    var placed by mutableStateOf(false)
    var caption by mutableStateOf("")
    var millis by mutableLongStateOf(0L)
    var from by mutableLongStateOf(0L)
    var to by mutableLongStateOf(0L)
    var mute by mutableStateOf(false)
    /** For a status: the longest part that may be kept (0: any), or whether it goes in several parts. */
    var window by mutableLongStateOf(0L)
    var split by mutableStateOf(false)
    val photo get() = p.kind == FileKind.IMAGE && !Attach.moving(p)
    val video get() = p.kind == FileKind.VIDEO
    val visual get() = p.kind == FileKind.IMAGE || p.kind == FileKind.VIDEO
    /** How long the video is, as soon as somebody knows. What was chosen of it before (the page came back) stays. */
    fun lasts(ms: Long) { if (millis == 0L && ms > 0) { millis = ms; if (to !in 1..ms) to = if (window > 0) minOf(ms, window) else ms } }
    fun cut() = Shrink.Cut(from, if (to in 1 until millis) to else 0, mute, if (video) steps.now else PhotoEdit())
}

private val INKS = listOf(Color.White, Color(0xFF1B1A20), Color(0xFFE5484D), Color(0xFFF2B33D), Color(0xFF3DA35D), Color(0xFF3E63DD), Color(0xFFD6409F))
private val INK_NAMES = listOf("White", "Black", "Red", "Yellow", "Green", "Blue", "Pink")
private enum class Tool { NONE, CROP, DRAW, BLUR, TEXT }

/** Where a status goes: for how long, and who does not see it. */
class StatusTo(val hours: Int, val hidden: Set<String>, val among: Set<String>, /** The one person it is for. */ val only: String? = null)

/** The last look before pictures, videos or documents leave: words, cutting, turning, drawing, blurring, order, view once. */
@Composable
fun SendPage(chat: String, uris: List<Uri>, asDocs: Boolean, text: String, reply: Message? = null, onClose: () -> Unit, status: (() -> StatusTo)? = null, extra: @Composable () -> Unit = {}, onFailed: (String) -> Unit = {}, /** It goes into the journal of a list: it says on which day it was, and nothing of it passes. */ memory: app.relay.core.Memory? = null, onSent: () -> Unit) {
    val a = LocalActs.current
    val c = LocalContext.current
    val nav = LocalNav.current
    val s by a.engine.settings.collectAsStateWithLifecycle()
    val drafts = remember { mutableStateListOf<Draft>() }
    var loaded by remember { mutableStateOf(false) }
    var words by remember { mutableStateOf(text) }
    var each by remember { mutableStateOf(false) }
    var once by remember { mutableStateOf(false) }
    var dayOf by rememberSaveable { mutableIntStateOf(memory?.day ?: 0) }; var dating by remember { mutableStateOf(false) }
    var hd by remember { mutableStateOf(s.bestQuality) } // for this sending only; the setting says how each one starts
    // What was written, drawn, cut and chosen here outlives the lock, turning the phone and Android ending the app. It goes when the page is left.
    val desk = remember(chat) { SendDesk(c, a.graph.secrets, chat) }
    var finished by remember { mutableStateOf(false) }
    fun keepDesk() { if (loaded && !finished) desk.put(uris, drafts, words, each, once, hd) }
    LaunchedEffect(uris) {
        val all = withContext(Dispatchers.IO) { uris.map { u -> u to runCatching { Draft(Attach.look(c, u)).also { if (status != null) it.window = Shrink.STATUS_LONGEST } }.getOrNull() } }
        val kept = withContext(Dispatchers.IO) { desk.get(uris) }
        drafts.clear(); drafts.addAll(kept?.let { k -> k.restore(all.mapNotNull { it.second }) } ?: all.mapNotNull { it.second })
        if (kept != null) { words = kept.words; each = kept.each; once = kept.once; kept.hd?.let { hd = it } }
        val lost = all.count { it.second == null }
        if (lost > 0) a.say(if (lost == 1) "One file could not be read and was left out." else "$lost files could not be read and were left out.")
        loaded = true
        if (!asDocs) launch { drafts.toList().forEach { d -> if (d.video) d.lasts(Attach.length(c, d.p.uri)) else if (d.photo && d.weight == null) d.weight = Attach.weigh(c, d.p) } } // one after the other: twenty large photos must not be opened at once
        withContext(Dispatchers.IO) { drafts.toList().forEach { d -> if (d.p.kind == FileKind.IMAGE || d.p.kind == FileKind.VIDEO) Attach.placed(c, d.p).let { withContext(Dispatchers.Main) { d.placed = it } } } }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { keepDesk() }
    DisposableEffect(Unit) { onDispose { keepDesk() } }
    fun leave() { finished = true; desk.drop(); onClose() }
    fun went() { finished = true; desk.drop(); onSent() }
    var later by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf("") }
    var tool by remember { mutableStateOf(Tool.NONE) }
    var ink by remember { mutableStateOf(INKS[2]) }
    var picked by remember { mutableIntStateOf(-1) }
    val scope = rememberCoroutineScope()

    val visual = !asDocs && drafts.any { it.visual }
    val pager = rememberPagerState { drafts.size }
    val now = drafts.getOrNull(pager.currentPage)
    val photo = visual && now?.photo == true && now.source != null && !now.unreadable
    val film = visual && now?.video == true // words and drawing lie over a video, nothing else

    fun leaveTool() { now?.let { d -> d.steps.now.labels.filter { it.text.isNotBlank() }.let { if (it.size != d.steps.now.labels.size) d.steps.set(d.steps.now.copy(labels = it)) }; d.steps.end() }; picked = -1; tool = Tool.NONE } // empty words go
    BackHandler { if (tool != Tool.NONE) leaveTool() else if (busy.isEmpty()) leave() }

    /** Said before anything goes, never after. */
    fun trouble(list: List<Draft>): String? {
        val most = if (status != null || once) Attach.BY_SERVICE else Attach.LIMIT
        for (d in list) {
            if (d.video && !asDocs) Shrink.estimate(d.millis, d.p.size, hd, if (d.split) Shrink.parts(d.millis, d.from, d.cut().to).first() else d.cut()).takeIf { d.millis > 0 }?.let { est -> Attach.tooLarge(c, est, video = true, most = most)?.let { return it } }
            else if (asDocs || !d.photo) Attach.tooLarge(c, d.p.size, most = most)?.let { return it }
            if (once && d.unreadable) return Attach.NO_ONCE
        }
        return null
    }

    fun part(d: Draft): Media.Part {
        val b = d.small
        val look = if (d.photo && !asDocs) d.steps.now else PhotoEdit()
        val shown = b?.let { runCatching { Layers.render(it, look) }.getOrNull() }
        val kind = if (asDocs) FileKind.FILE else if (d.p.kind == FileKind.IMAGE && d.unreadable) FileKind.FILE else d.p.kind
        return Media.Part(kind, if (kind == FileKind.IMAGE && d.photo) Attach.STILL else d.p.mime, d.p.name, d.p.size.coerceAtLeast(0), shown?.width ?: 0, shown?.height ?: 0, d.millis, shown?.takeIf { kind != FileKind.FILE && kind != FileKind.AUDIO }?.let { Attach.thumb(it) }, once && kind != FileKind.FILE)
    }

    fun send(at: Long? = null, sticker: Boolean = false) {
        val list = drafts.toList()
        if (list.isEmpty()) return leave()
        trouble(list)?.let { a.say(it); return }
        val app = c.applicationContext
        if (status != null) { // each picture or part is a status of its own, made and posted in order in the background
            val to = status()
            val made = list.flatMap { d ->
                val cuts = if (d.video && d.split) Shrink.parts(d.millis, d.from, d.cut().to).map { it.copy(mute = d.mute, look = d.steps.now) } else listOf(d.cut())
                val t = if (each && list.size > 1) d.caption.trim() else words.trim()
                cuts.mapIndexed { k, cut ->
                    d.p.uri to Media.Piece(if (k == 0) t else "") { share -> Attach.file(app, a.engine, d.p, false, false, Attach.Edits(if (d.photo) d.steps.now else PhotoEdit()), cut, hd, Attach.BY_SERVICE, share) }
                }
            }
            // Until every part is posted it is written down: when Android ends the app meanwhile, the status place offers the rest again.
            val sources = made.map { it.first }
            val mark = Unposted.mark()
            Unposted.keep(app, mark, sources, to.only)
            a.engine.media.postMaking(made.map { it.second }, to.hours, to.hidden, among = to.among, only = to.only, onFail = { x, again -> a.say(Attach.words(x) ?: explain(x), "Try again", rests = 60_000, onAction = again) },
                onGone = { Unposted.drop(app, mark); sources.distinct().forEach(::drop) }, onPosted = { i -> Unposted.keep(app, mark, sources.drop(i), to.only) })
            return went()
        }
        if (sticker || at != null) { // these wait for the file on the page: a sticker is quick, a planned message keeps its files
            busy = if (list.any { it.video } && !asDocs) "Making the video smaller…" else "Preparing…"
            a.run { // what was taken with the camera, and the page, stay when it fails: the person can try again
                try {
                    if (sticker) {
                        val b = Attach.flat(Attach.bitmap(app, list[0].p.uri, 1024), Attach.Edits(list[0].steps.now))
                        val f = Cut.sticker(engine, Cut.rounded(b)) ?: return@run say("This picture is empty, so it cannot be a sticker.")
                        chats.keepSticker(engine.media.copy(f)); chats.send(chat, "", listOf(f), reply)
                    } else {
                        val files = list.map { Attach.file(app, engine, it.p, asDocs, once, Attach.Edits(it.steps.now), it.cut(), hd) }
                        val t = at!!; chats.schedule(chat, due(t), words.trim(), files, reply); if (s.sounds) Sounds.later(app); say("It goes out ${dayAndTimeIn(app, t)}.")
                    }
                    list.forEach { drop(it.p.uri) }; went()
                } catch (x: Exception) { if (x is kotlinx.coroutines.CancellationException) throw x; say(Attach.words(x) ?: explain(x)) } finally { busy = "" }
            }
            return
        }
        // Everything else shows in the chat at once and is made there, with its share on the picture and a cross to stop it.
        val groups = if (visual && each && list.size > 1) list.map { it.caption.trim() to listOf(it) } else listOf(words.trim() to list)
        val asked = groups.map { (t, ds) -> Triple(t, ds, ds.map(::part)) }
        a.run {
            asked.forEachIndexed { n, (t, ds, parts) ->
                // What the camera took is still here when its message could not be made: it is not lost, it can be tried again.
                val taken = ds.map { it.p.uri }.firstOrNull { it.scheme == "file" }?.takeIf { java.io.File(it.path.orEmpty()).exists() }
                // The message is taken back when its picture cannot be made: the words go back into the box, nothing typed is lost.
                engine.media.sendMaking(chat, t, parts, if (n == 0) reply else null, memory?.copy(day = dayOf), onFail = { x ->
                    val why = Attach.words(x) ?: explain(x)
                    fun tell(w: String) = if (taken != null) say(w, "Try again") { nav.go(Page.Camera(chat, taken.toString(), memory?.copy(day = dayOf))) } else say(w)
                    if (t.isEmpty()) tell(why) else a.run { chats.change(chat) { it.copy(draft = listOf(it.draft.trimEnd(), t).filter(String::isNotEmpty).joinToString(" ")) }; onFailed(t); tell(if (memory != null) "$why Your words wait in the chat." else "$why Your words are back in the box.") }
                }) { i, share ->
                    val d = ds[i]
                    Attach.file(app, engine, d.p, asDocs || parts[i].kind == FileKind.FILE && d.p.kind != FileKind.AUDIO, parts[i].once, Attach.Edits(if (d.photo) d.steps.now else PhotoEdit()), d.cut(), hd, share = share).also { drop(d.p.uri) }
                }
            }
        }
        went()
    }

    OnBlack(visual) { Column(Modifier.fillMaxSize().background(if (visual) Color.Black else Ui.c.bg).statusBarsPadding().navigationBarsPadding().imePadding().pointerInput(Unit) { detectDragGestures { _, _ -> } }) {
        val tint = if (visual) Color.White else Ui.c.text
        val close = visual && with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < 640.dp // a low phone: what stands around the picture leaves it at least half of the height
        if (!loaded) { Box(Modifier.fillMaxSize(), Alignment.Center) { Spinner() }; return@Column }
        if (drafts.isEmpty()) { Box(Modifier.fillMaxSize(), Alignment.Center) { Column(horizontalAlignment = Alignment.CenterHorizontally) { Say("Nothing left to send.", Type.body, color = tint); Button("Close", Modifier.padding(16.dp), small = true, onClick = { leave() }) } }; return@Column }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = if (close) 0.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(if (tool == Tool.NONE) R.drawable.ic_close else R.drawable.ic_check, if (tool == Tool.NONE) "Close" else "Done", tint = tint, enabled = busy.isEmpty()) { if (tool == Tool.NONE) leave() else leaveTool() }
            Say(if (drafts.size > 1 && visual) "${pager.currentPage + 1} of ${drafts.size}" else if (drafts.size > 1) "${drafts.size} files" else "", Type.label, Modifier.weight(1f), tint)
            if ((photo || film) && now != null && busy.isEmpty()) {
                if (now.steps.canUndo || now.steps.canRedo) {
                    IconBtn(R.drawable.ic_undo, "Undo", tint = tint, enabled = now.steps.canUndo) { picked = -1; now.steps.undo() }
                    IconBtn(R.drawable.ic_redo, "Redo", tint = tint, enabled = now.steps.canRedo) { picked = -1; now.steps.redo() }
                }
                if (tool == Tool.NONE) {
                    if (photo) IconBtn(R.drawable.ic_crop, "Cut and turn", tint = tint) { tool = Tool.CROP }
                    IconBtn(R.drawable.ic_draw, "Draw", tint = tint) { tool = Tool.DRAW }
                    if (photo) IconBtn(R.drawable.ic_blur_on, "Blur", tint = tint) { tool = Tool.BLUR }
                    IconBtn(R.drawable.ic_text_fields, "Text", tint = tint) {
                        val l = now.steps.now
                        now.steps.begin() // new words and their typing are one step
                        now.steps.set(l.copy(labels = l.labels + PhotoLabel("", middle(now, l), color = ink.toArgb())))
                        picked = now.steps.now.labels.lastIndex; tool = Tool.TEXT
                    }
                }
            }
        }
        if (visual) HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), userScrollEnabled = tool == Tool.NONE, key = { System.identityHashCode(drafts.getOrNull(it)) }) { i ->
            val d = drafts.getOrNull(i) ?: return@HorizontalPager
            when {
                d.video && (tool == Tool.NONE || i != pager.currentPage) -> Reel(d, i == pager.currentPage, status != null, hd)
                else -> Easel(d, if (i == pager.currentPage) tool else Tool.NONE, ink, picked) { picked = it }
            }
        }
        else LazyColumn(Modifier.weight(1f).fillMaxWidth()) { items(drafts.toList()) { d -> Item(d.p.name.ifEmpty { "File" }, if (d.p.size >= 0) size(c, d.p.size) + (if (d.p.size > Attach.LIMIT) " · too large" else "") else null, if (d.p.kind == FileKind.AUDIO) R.drawable.ic_music_note else R.drawable.ic_description) } }

        when (tool) {
            Tool.DRAW -> Inks(ink) { ink = it }
            Tool.BLUR -> Say("Drag over what nobody should see.", Type.caption, Modifier.fillMaxWidth().padding(16.dp), Color.White.copy(alpha = 0.85f), align = androidx.compose.ui.text.style.TextAlign.Center)
            Tool.CROP -> now?.let { Turning(it) }
            Tool.TEXT -> now?.let { d -> Lettering(d, picked, ink, { ink = it }) { leaveTool() } }
            Tool.NONE -> {
                if (visual && drafts.size > 1) Strip(drafts, pager.currentPage, close, { i -> picked = -1; if (i in drafts.indices) scope.launch { pager.scrollToPage(i) } }) { from, to ->
                    val here = pager.currentPage
                    drafts.add(to, drafts.removeAt(from))
                    if (here == from) scope.launch { pager.scrollToPage(to) }
                }
                if (visual || status != null) { // who sees a status is always said, also when the file itself cannot be shown
                    val weight = if (drafts.any { it.photo && !it.unreadable || it.video }) quality(c, drafts, hd, close) else null
                    val mine = if (each) "Words for each" else "Words for all"
                    val once1 = status == null && memory == null && drafts.size == 1 && now != null && now.visual && !now.unreadable; val asSticker = status == null && memory == null && drafts.size == 1 && photo && busy.isEmpty()
                    val said = listOfNotNull(weight?.let { if (" · " in it) it else "Standard · 9.9 MB" }, mine.takeIf { drafts.size > 1 }, "Take this one out".takeIf { drafts.size > 1 && now != null }, "View once".takeIf { once1 }, "Send as sticker".takeIf { asSticker }, dayName(dayOf).takeIf { memory != null }) + if (status != null) listOf("24 hours", "All contacts") else emptyList()
                    fun sign(x: Int) = if (close) null else x
                    Choices(said, if (status != null) 2 else 0, close) { m -> // all of them in sight, also who sees a status
                        if (weight != null) Weighed(weight, hd, close, m) { hd = !hd }
                        if (drafts.size > 1) Chip(mine, each, sign(R.drawable.ic_text_fields), modifier = m) { each = !each }
                        if (drafts.size > 1 && now != null) Chip("Take this one out", false, sign(R.drawable.ic_delete), modifier = m) { picked = -1; drafts.remove(now) }
                        if (once1) Chip("View once", once, sign(R.drawable.ic_looks_one), modifier = m) { once = !once }
                        if (asSticker) Chip("Send as sticker", false, sign(R.drawable.ic_mood), modifier = m) { send(sticker = true) }
                        if (memory != null) Chip(dayName(dayOf), dayOf > 0, sign(R.drawable.ic_history), modifier = m) { dating = true }
                        extra()
                    }
                }
                if (dating) MemoryDay({ dating = false }) { dating = false; dayOf = it }
                if (later) TimeSheet("Send later", WAITS_HERE, "Send", { later = false }) { send(it) }
                val note = when {
                    drafts.size == 1 && now?.unreadable == true && now.p.kind == FileKind.IMAGE -> "This phone cannot show this picture. It goes as a file, and view once is not possible for it."
                    once -> "It disappears after they close it. They could still photograph their screen."
                    else -> null
                }
                if (note != null) Say(note, Type.caption, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), tint.copy(alpha = 0.8f))
                val bare = drafts.filter { it.placed && (asDocs || it.unreadable && it.p.kind == FileKind.IMAGE || Attach.moving(it.p)) }
                if (bare.isNotEmpty()) Say(Attach.placedWords(drafts.size > 1), Type.caption, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), tint.copy(alpha = 0.8f))
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = if (close) 5.dp else 12.dp), Arrangement.spacedBy(7.dp), Alignment.Bottom) {
                    val mine = each && visual && drafts.size > 1 && now != null
                    val writing = WindowInsets.ime.getBottom(LocalDensity.current) > 0; val large = (LocalLetters.current ?: LocalDensity.current.fontScale) > 1.3f // on a low phone the picture has the room when nobody writes
                    Field(if (mine) now!!.caption else words, { t -> if (mine) now!!.caption = t.take(4000) else words = t.take(4000) }, "", Modifier.weight(1f), hint = if (mine) "Words for this one" else if (drafts.size > 1) "Words for all of them" else "Add words", single = false, lines = if (!close) 4 else if (writing) 3 else if (large) 1 else 2)
                    if (busy.isEmpty() && !once && status == null && memory == null) IconBtn(R.drawable.ic_schedule, "Send later", Modifier.padding(vertical = 4.dp), tint) { later = true }
                    if (busy.isNotEmpty()) Box(Modifier.size(56.dp), Alignment.Center) { Spinner() }
                    else SendKey(if (status != null) "Share" else "Send", text = if (mine) now!!.caption else words, high = 56.dp) { send() }
                }
                if (busy.isNotEmpty()) Say(busy, Type.caption, Modifier.padding(start = 12.dp, bottom = 10.dp), tint)
            }
        }
    } }
}

/**
 * The choices below the picture, never more than two lines on a low phone ([close]): there they have no signs, stand close, and with large letters they
 * become smaller until all fit, for the picture needs the room. [said]: what stands on them, for measuring; the last [signs] of them keep a sign.
 */
@Composable
private fun Choices(said: List<String>, signs: Int, close: Boolean, content: @Composable (Modifier) -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
    if (!close) return@BoxWithConstraints FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { content(Modifier) }
    val d = LocalDensity.current; val letters = LocalLetters.current ?: d.fontScale; val by = rememberTextMeasurer(16); val wide = constraints.maxWidth
    val fit = remember(said, signs, wide, letters, d) {
        fun lines(k: Float): Int { var n = 1; var x = 0f; val own = Density(d.density, k); val gap = with(d) { 6.dp.toPx() }
            said.forEachIndexed { i, t -> val w = by.measure(t, Type.label, density = own).size.width + with(d) { (if (i >= said.size - signs) 52.dp else 29.dp).toPx() }; if (x > 0f && x + gap + w > wide) { n++; x = 0f }; x += w + if (x > 0f) gap else 0f }
            return n }
        generateSequence(minOf(letters, 1.2f)) { it - 0.05f }.takeWhile { it > 0.6f }.firstOrNull { lines(it) <= 2 } ?: 0.6f
    }
    CompositionLocalProvider(LocalDensity provides Density(d.density, fit), LocalLetters provides fit) { FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp)) { content(Modifier.height((20 * fit).coerceAtLeast(20f).dp + 17.dp)) } }
}

/** How the photos go, and how much that is. Until it is known its room is kept: a button beside it that jumps aside would be missed by the finger. */
@Composable
private fun Weighed(said: String, hd: Boolean, close: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val by = rememberTextMeasurer(2); val d = LocalDensity.current; val about = if (close) "" else "about "
    val room = remember(hd, d, close) { with(d) { by.measure(if (hd) "HD · ${about}9.9 MB" else "Standard · ${about}240 kB", Type.label).size.width.toDp() } + if (close) 27.dp else 49.dp } // the sign and the edges of a chip
    Box(if (" · " in said) Modifier else Modifier.widthIn(min = room)) { Chip(said, hd, if (close) null else R.drawable.ic_hd, modifier = modifier, onClick = onClick) }
}

/** How the pictures go, and about what they weigh together once that is known of every one: what is touched here is seen at once in the number. */
private fun quality(c: android.content.Context, all: List<Draft>, hd: Boolean, close: Boolean): String {
    val sizes = all.map { d -> when {
        d.video -> d.millis.takeIf { it > 0 }?.let { Shrink.estimate(it, d.p.size, hd, d.cut()) }
        d.photo && !d.unreadable -> d.weight?.of(hd, d.steps.now.crop?.let { it.width * it.height } ?: 1f)
        else -> d.p.size.takeIf { it > 0 }
    } }
    return (if (hd) "HD" else "Standard") + if (null in sizes) "" else " · ${if (close) "" else "about "}${size(c, sizes.sumOf { it ?: 0 })}"
}

/** The middle of what is seen now, as shares of the original: where new words go. */
private fun middle(d: Draft, l: PhotoEdit): Offset {
    val b = d.source ?: return Offset(0.5f, 0.5f)
    val o = Layers.out(b.width, b.height, l)
    return Layers.toPicture(Layers.matrix(b.width, b.height, l), b.width, b.height, o.width / 2, o.height / 2)
}

@Composable
private fun Inks(ink: Color, onInk: (Color) -> Unit) = Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.SpaceEvenly) {
    INKS.forEachIndexed { i, x ->
        val big by animateFloatAsState(if (ink == x) 1.3f else 1f, Motion.snappy(Ui.still), label = "ink")
        Box(Modifier.size(48.dp).clip(Shape.full).clickable { onInk(x) }.semantics { contentDescription = INK_NAMES[i]; selected = ink == x }, Alignment.Center) { Box(Modifier.size(26.dp).scale(big).clip(Shape.full).background(x).border(2.dp, Color.White, Shape.full)) }
    }
}

private fun degrees(a: Float) = if (a % 1f == 0f) a.toInt().toString() else a.toString()

/** Under the picture while cutting: a quarter turn, and free turning by degrees. */
@Composable
private fun Turning(d: Draft) = Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
    val l = d.steps.now
    val b = d.source
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconBtn(R.drawable.ic_rotate_right, "Turn a quarter", tint = Color.White) { if (b != null) d.steps.set(l.copy(turns = (l.turns + 1) % 4, crop = Layers.inner(b.width, b.height, (l.turns + 1) % 4, l.angle))) }
        Strung(l.angle, { v -> if (b != null) { d.steps.begin(); val a = (v * 2).roundToInt() / 2f; d.steps.set(l.copy(angle = a, crop = Layers.inner(b.width, b.height, l.turns, a))) } }, "Straighten", Modifier.weight(1f), -45f..45f, said = { "${degrees(it)} degrees" }, ink = Color.White, soft = Color.White.copy(alpha = 0.6f)) { d.steps.end() }
        Say("${if (l.angle > 0) "+" else ""}${degrees(l.angle)}°", Type.label, Modifier.padding(horizontal = 8.dp), Color.White)
        if (l.turns != 0 || l.angle != 0f || l.crop != null) IconBtn(R.drawable.ic_restart_alt, "Undo cutting and turning", tint = Color.White) { d.steps.set(l.copy(turns = 0, angle = 0f, crop = null)) }
    }
}

/** Under the picture while writing on it: the words, colour, size and a background. */
@Composable
private fun Lettering(d: Draft, picked: Int, ink: Color, onInk: (Color) -> Unit, onDone: () -> Unit) = Column(Modifier.fillMaxWidth()) {
    val l = d.steps.now
    val w = l.labels.getOrNull(picked)
    fun change(f: (PhotoLabel) -> PhotoLabel) { if (w != null) d.steps.set(l.copy(labels = l.labels.toMutableList().also { it[picked] = f(w) })) }
    Inks(ink) { x -> onInk(x); change { it.copy(color = x.toArgb()) } }
    if (w == null) { Say("Tap words on the picture to change them, or move and turn them with two fingers.", Type.caption, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), Color.White.copy(alpha = 0.85f)); return@Column }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Glyph(R.drawable.ic_format_size, tint = Color.White, size = 20.dp)
        Strung(w.size, { v -> d.steps.begin(); change { it.copy(size = v) } }, "Size of the words", Modifier.weight(1f), 0.03f..0.2f, ink = Color.White, soft = Color.White.copy(alpha = 0.6f)) { d.steps.end() }
        Chip("Background", w.pill, R.drawable.ic_label) { change { it.copy(pill = !it.pill) } }
    }
    Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Field(w.text, { t -> d.steps.begin(); change { it.copy(text = t.take(300)) } }, "", Modifier.weight(1f), hint = "Words on the picture", single = false, lines = 3)
        IconBtn(R.drawable.ic_delete, "Take the words away", tint = Color.White) { d.steps.end(); d.steps.set(l.copy(labels = l.labels.filterIndexed { i, _ -> i != picked })); onDone() }
        IconBtn(R.drawable.ic_check, "Words done", tint = Color.White, onClick = onDone)
    }
}

/**
 * The pictures in order, hung on one thread: the one in front is tied to it with a knot. Tap to look, hold and drag to move one, and the thread gives way
 * under it; or use the screen reader's actions.
 */
@Composable
private fun Strip(items: List<Draft>, at: Int, close: Boolean, onShow: (Int) -> Unit, onMove: (Int, Int) -> Unit) {
    val c = LocalContext.current
    var held by remember { mutableIntStateOf(-1) }
    var shift by remember { mutableFloatStateOf(0f) }
    var last by remember { mutableFloatStateOf(0f) } // where the thread was pulled when it was let go
    val side = if (close) 40.dp else 52.dp; val pitch = side + 6.dp; val top = 14.dp
    val roll = rememberScrollState(); val dye = Ui.dye.solid
    val pull by animateFloatAsState(if (held >= 0) 1f else 0f, if (Ui.still) androidx.compose.animation.core.snap() else Motion.sag(), label = "pull")
    fun free(step: Float) { last = held * step + shift; held = -1; shift = 0f }
    Box(Modifier.fillMaxWidth().drawBehind {
        val y = 6.dp.toPx(); val step = pitch.toPx(); val first = 12.dp.toPx() + side.toPx() / 2 - roll.value; val soft = Color.White.copy(alpha = 0.6f)
        val deep = 7.dp.toPx() * pull; val mid = first + if (held >= 0) held * step + shift else last; val w = step * 1.4f
        val p = Path().apply { moveTo(0f, y); if (deep != 0f) { lineTo(mid - w, y); cubicTo(mid - w * 0.45f, y, mid - w * 0.4f, y + deep, mid, y + deep); cubicTo(mid + w * 0.4f, y + deep, mid + w * 0.45f, y, mid + w, y) }; lineTo(maxOf(size.width, mid + w), y) }
        drawPath(p, soft, style = Line(2.dp.toPx(), cap = StrokeCap.Round))
        for (i in items.indices) {
            val o = if (i == held) Offset(first + i * step + shift, y + deep) else Offset(first + i * step, y)
            drawLine(if (i == at) dye else soft, o, Offset(o.x, top.toPx() + (o.y - y)), (if (i == at) 2.4f else 1.6f).dp.toPx())
            if (i == at) knot(o, dye, Color.Black, 5.dp.toPx(), ring = 1.5.dp.toPx()) else knot(o, Color.White, Color.Black, 3.4.dp.toPx(), true, 1.4.dp.toPx())
        }
    }) { Row(Modifier.horizontalScroll(roll).padding(start = 12.dp, end = 12.dp, top = top, bottom = if (close) 3.dp else 5.dp), Arrangement.spacedBy(6.dp)) { items.forEachIndexed { i, d ->
        LaunchedEffect(d) {
            if (d.small == null) d.small = if (d.video) Attach.frame(c, d.p.uri, 192) else try { Attach.bitmap(c, d.p.uri, 192) }
            catch (x: kotlinx.coroutines.CancellationException) { throw x } // another took this place in the row: it says nothing about the picture
            catch (_: Throwable) { if (d.p.kind == FileKind.IMAGE) d.unreadable = true; null }
        }
        val lift by animateFloatAsState(if (held == i) 1.12f else 1f, Motion.snappy(Ui.still), label = "lift")
        Box(Modifier.offset { if (held == i) IntOffset(shift.roundToInt(), (7.dp.toPx() * pull).roundToInt()) else IntOffset.Zero }.size(side).scale(lift).clip(Shape.s).background(Color(0xFF2A2930)).border(2.dp, if (i == at) Ui.c.ink else Color.Transparent, Shape.s)
            .pointerInput(i, items.size) {
                val step = pitch.toPx()
                detectDragGesturesAfterLongPress(onDragStart = { held = i; shift = 0f }, onDragEnd = { free(step) }, onDragCancel = { free(step) }) { ch, by ->
                    ch.consume(); shift += by.x
                    val now = held
                    if (shift > step / 2 && now < items.lastIndex) { onMove(now, now + 1); held = now + 1; shift -= step }
                    else if (shift < -step / 2 && now > 0) { onMove(now, now - 1); held = now - 1; shift += step }
                }
            }
            .clickable(onClickLabel = "Show ${i + 1}") { onShow(i) }
            .semantics { contentDescription = "${if (d.video) "Video" else "Picture"} ${i + 1} of ${items.size}"; selected = i == at
                customActions = listOfNotNull(if (i > 0) CustomAccessibilityAction("Move earlier") { onMove(i, i - 1); true } else null, if (i < items.lastIndex) CustomAccessibilityAction("Move later") { onMove(i, i + 1); true } else null) },
            Alignment.Center) {
            d.small?.let { Image(remember(it) { it.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            if (d.video) Glyph(R.drawable.ic_videocam, tint = Color.White, size = 18.dp)
        }
    } } }
}

/** A photo with its layers, and the hand that changes them. */
@Composable
private fun Easel(d: Draft, tool: Tool, ink: Color, picked: Int, onPick: (Int) -> Unit) {
    val c = LocalContext.current
    LaunchedEffect(d) {
        if (d.source == null && !d.unreadable) try {
            val b = if (d.video) Attach.frame(c, d.p.uri, 1600, d.from) ?: throw IOException("no frame") else Attach.bitmap(c, d.p.uri, 1600)
            d.source = b
            if (d.small == null) d.small = Bitmap.createScaledBitmap(b, (b.width * 192f / maxOf(b.width, b.height)).toInt().coerceAtLeast(1), (b.height * 192f / maxOf(b.width, b.height)).toInt().coerceAtLeast(1), true)
        } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (_: Exception) { if (d.p.kind == FileKind.IMAGE) d.unreadable = true } // it can still be sent as a file
    }
    DisposableEffect(d) { onDispose { d.source = null; d.blurred = null } } // decoded again when it comes back
    Box(Modifier.fillMaxSize().padding(8.dp), Alignment.Center) {
        val b = d.source
        if (b == null) {
            if (d.unreadable || Attach.moving(d.p)) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                d.small?.takeIf { Attach.moving(d.p) }?.let { Image(remember(it) { it.asImageBitmap() }, "Picture to send", Modifier.size(240.dp), contentScale = ContentScale.Fit) } ?: Glyph(R.drawable.ic_image, size = 48.dp, tint = Color.White)
                Say(d.p.name, Type.body, color = Color.White)
            } else Spinner(color = Color.White)
            return@Box
        }
        val look = d.steps.now
        val shown = if (tool == Tool.CROP) look.copy(crop = null) else look
        val o = Layers.out(b.width, b.height, shown)
        if (look.strokes.any { it.blur } || tool == Tool.BLUR) LaunchedEffect(b) { if (d.blurred == null) d.blurred = withContext(Dispatchers.Default) { Layers.blurred(b) } }
        BoxWithConstraints(contentAlignment = Alignment.Center) {
            val share = o.width / o.height
            val tall = share < maxWidth / maxHeight
            Box(Modifier.aspectRatio(share, tall)) {
                val line = remember { mutableStateListOf<Offset>() }
                // The hand keeps going while the layers under it change: it reads them anew instead of starting again.
                val view by rememberUpdatedState(shown)
                val pen by rememberUpdatedState(ink)
                val chosen by rememberUpdatedState(picked)
                fun seen(w: Int) = Layers.matrix(b.width, b.height, view, w / Layers.out(b.width, b.height, view).width)
                fun spot(at: Offset, w: Int) = Layers.toPicture(seen(w), b.width, b.height, at.x, at.y)
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize().semantics { contentDescription = if (look.plain) "Photo to send" else "Photo to send, changed" }.then(when (tool) {
                    Tool.DRAW, Tool.BLUR -> Modifier.pointerInput(tool, b) {
                        detectDragGestures(
                            onDragStart = { at -> line.clear(); line += spot(at, size.width) },
                            onDragEnd = { if (line.isNotEmpty()) d.steps.set(d.steps.now.copy(strokes = d.steps.now.strokes + PhotoStroke(pen.toArgb(), line.toList(), tool == Tool.BLUR))); line.clear() },
                            onDragCancel = { line.clear() },
                        ) { ch, _ -> ch.consume(); line += spot(ch.position, size.width) }
                    }
                    Tool.TEXT -> Modifier.pointerInput(tool, b) {
                        detectTapGestures { at ->
                            val p = spot(at, size.width)
                            onPick(d.steps.now.labels.withIndex().minByOrNull { (_, l) -> (l.at - p).getDistance() }?.takeIf { (_, l) -> (l.at - p).getDistance() < 0.15f }?.index ?: -1)
                        }
                    }.pointerInput(tool, b) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var moved = false
                            do {
                                val ev = awaitPointerEvent()
                                val i = chosen
                                val l = d.steps.now.labels.getOrNull(i)
                                if (l != null && ev.changes.any { it.positionChanged() }) {
                                    val m = seen(size.width)
                                    val mid = ev.calculateCentroid(useCurrent = true)
                                    val pan = ev.calculatePan()
                                    if (mid != Offset.Unspecified && (pan.getDistance() > 0.5f || ev.changes.size > 1)) {
                                        if (!moved) { d.steps.begin(); moved = true }
                                        val p1 = Layers.toPicture(m, b.width, b.height, mid.x - pan.x, mid.y - pan.y); val p2 = Layers.toPicture(m, b.width, b.height, mid.x, mid.y)
                                        val next = l.copy(at = Offset((l.at.x + p2.x - p1.x).coerceIn(0f, 1f), (l.at.y + p2.y - p1.y).coerceIn(0f, 1f)), size = (l.size * ev.calculateZoom()).coerceIn(0.02f, 0.3f), angle = l.angle + ev.calculateRotation())
                                        d.steps.set(d.steps.now.copy(labels = d.steps.now.labels.toMutableList().also { it[i] = next }))
                                        ev.changes.forEach { it.consume() }
                                    }
                                }
                            } while (ev.changes.any { it.pressed })
                            if (moved) d.steps.end()
                        }
                    }
                    else -> Modifier
                })) {
                    val m = Layers.matrix(b.width, b.height, shown, size.width / o.width)
                    drawIntoCanvas { Layers.draw(it.nativeCanvas, b, shown, m, d.blurred, if (line.isEmpty()) null else PhotoStroke(ink.toArgb(), line.toList(), tool == Tool.BLUR)) }
                    if (tool == Tool.TEXT) shown.labels.getOrNull(picked)?.let { l ->
                        val p = floatArrayOf(l.at.x * b.width, l.at.y * b.height); m.mapPoints(p)
                        drawCircle(Color.White, l.size * maxOf(b.width, b.height) * size.width / o.width * 0.9f + 12.dp.toPx(), Offset(p[0], p[1]), style = Line(1.5.dp.toPx()), alpha = 0.6f)
                    }
                }
                if (tool == Tool.CROP) Cutter(look.crop ?: Layers.FULL) { r -> d.steps.set(d.steps.now.copy(crop = if (r == Layers.FULL) null else r)) }
            }
        }
    }
}

/** The frame for cutting: drag a corner, or the middle to move it. */
@Composable
private fun Cutter(r: Rect, onChange: (Rect) -> Unit) {
    var now by remember(r) { mutableStateOf(r) }
    var hold by remember { mutableIntStateOf(-1) }
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Drag the corners to cut the photo" }.pointerInput(r) {
        detectDragGestures(
            onDragStart = { o ->
                val p = Offset(o.x / size.width, o.y / size.height)
                val corners = listOf(now.topLeft, now.topRight, now.bottomLeft, now.bottomRight)
                val near = corners.withIndex().minBy { (_, q) -> Offset((q.x - p.x) * size.width, (q.y - p.y) * size.height).getDistance() }
                hold = if (Offset((near.value.x - p.x) * size.width, (near.value.y - p.y) * size.height).getDistance() < 48.dp.toPx()) near.index else if (now.contains(p)) 4 else -1
            },
            onDragEnd = { onChange(now) },
        ) { x, by ->
            x.consume()
            val dx = by.x / size.width; val dy = by.y / size.height; val least = 0.1f
            now = when (hold) {
                0 -> Rect((now.left + dx).coerceIn(0f, now.right - least), (now.top + dy).coerceIn(0f, now.bottom - least), now.right, now.bottom)
                1 -> Rect(now.left, (now.top + dy).coerceIn(0f, now.bottom - least), (now.right + dx).coerceIn(now.left + least, 1f), now.bottom)
                2 -> Rect((now.left + dx).coerceIn(0f, now.right - least), now.top, now.right, (now.bottom + dy).coerceIn(now.top + least, 1f))
                3 -> Rect(now.left, now.top, (now.right + dx).coerceIn(now.left + least, 1f), (now.bottom + dy).coerceIn(now.top + least, 1f))
                4 -> now.translate(dx.coerceIn(-now.left, 1f - now.right), dy.coerceIn(-now.top, 1f - now.bottom))
                else -> now
            }
        }
    }) {
        val f = Rect(now.left * size.width, now.top * size.height, now.right * size.width, now.bottom * size.height)
        val dim = Color.Black.copy(alpha = 0.6f)
        drawRect(dim, Offset.Zero, Size(size.width, f.top)); drawRect(dim, Offset(0f, f.bottom), Size(size.width, size.height - f.bottom))
        drawRect(dim, Offset(0f, f.top), Size(f.left, f.height)); drawRect(dim, Offset(f.right, f.top), Size(size.width - f.right, f.height))
        drawRect(Color.White, f.topLeft, f.size, style = Line(1.5.dp.toPx()))
        for (i in 1..2) { drawLine(Color.White.copy(alpha = 0.4f), Offset(f.left + f.width * i / 3, f.top), Offset(f.left + f.width * i / 3, f.bottom)); drawLine(Color.White.copy(alpha = 0.4f), Offset(f.left, f.top + f.height * i / 3), Offset(f.right, f.top + f.height * i / 3)) }
        listOf(f.topLeft, f.topRight, f.bottomLeft, f.bottomRight).forEach { drawCircle(Color.White, 8.dp.toPx(), it) }
    }
}

/** A video before it goes: play it, keep a part of it with two handles, take the sound away, and see about how large it will be. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Reel(d: Draft, front: Boolean, status: Boolean, hd: Boolean) {
    val c = LocalContext.current
    val p = remember { MediaPlayer() }
    var ready by remember { mutableStateOf(false) }
    var on by remember { mutableStateOf(false) }
    var at by remember { mutableLongStateOf(0L) }
    var bad by remember { mutableStateOf(false) }
    var shape by remember { mutableFloatStateOf(9f / 16) }
    val frames = remember { mutableStateListOf<Bitmap>() }
    // Android shows nothing of a video before it is played: until its own first picture is there, this one stands in its place.
    var first by remember(d) { mutableStateOf<Bitmap?>(null) }
    var film by remember(d) { mutableStateOf(false) }
    // Android reports a change of the still empty surface too: only once the video was started or moved does a change bring its own picture.
    var asked by remember(d) { mutableStateOf(false) }
    LaunchedEffect(d) { first = Attach.frame(c, d.p.uri, 1080, d.from) }
    LaunchedEffect(d) {
        if (d.small == null) d.small = Attach.frame(c, d.p.uri, 192)
        withContext(Dispatchers.IO) {
            runCatching {
                MediaMetadataRetriever().use { m ->
                    m.setDataSource(c, d.p.uri)
                    val ms = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
                    d.lasts(ms)
                    if (ms > 0) for (k in 0 until 8) runCatching { if (android.os.Build.VERSION.SDK_INT >= 27) m.getScaledFrameAtTime(ms * 1000 * k / 8, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 96, 96) else m.getFrameAtTime(ms * 1000 * k / 8) }.getOrNull()?.let { withContext(Dispatchers.Main) { frames += it } }
                }
            }.onFailure { bad = true }
        }
    }
    fun play(yes: Boolean) {
        if (!ready) return
        if (yes) { if (at < d.from || d.to > 0 && at >= d.to - 150) p.seekTo(d.from.toInt()); asked = true; p.start() } else p.pause()
        on = yes
    }
    DisposableEffect(d) {
        p.setOnPreparedListener { ready = true; if (it.videoWidth > 0 && it.videoHeight > 0) shape = it.videoWidth.toFloat() / it.videoHeight }
        p.setOnCompletionListener { on = false }
        p.setOnErrorListener { _, _, _ -> bad = true; true }
        runCatching { p.setDataSource(c, d.p.uri); p.prepareAsync() }.onFailure { bad = true }
        onDispose { p.release() }
    }
    LaunchedEffect(d.mute, ready) { if (ready) p.setVolume(if (d.mute) 0f else 1f, if (d.mute) 0f else 1f) }
    LaunchedEffect(on) { while (on) { at = runCatching { p.currentPosition.toLong() }.getOrDefault(at); if (d.to > 0 && at >= d.to) { p.pause(); on = false; p.seekTo(d.from.toInt()); at = d.from }; delay(100) } }
    LaunchedEffect(front) { if (!front && on) play(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { if (on) play(false) }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth().padding(8.dp), Alignment.Center) {
            AndroidView({ x -> TextureView(x).apply { surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(t: android.graphics.SurfaceTexture, w: Int, h: Int) { runCatching { p.setSurface(android.view.Surface(t)) } }
                override fun onSurfaceTextureSizeChanged(t: android.graphics.SurfaceTexture, w: Int, h: Int) = Unit
                override fun onSurfaceTextureDestroyed(t: android.graphics.SurfaceTexture): Boolean { runCatching { p.setSurface(null) }; return true }
                override fun onSurfaceTextureUpdated(t: android.graphics.SurfaceTexture) { if (asked) film = true }
            } } }, Modifier.aspectRatio(shape))
            first?.takeIf { !film }?.let { b -> Image(remember(b) { b.asImageBitmap() }, null, Modifier.aspectRatio(shape).testTag("first-picture"), contentScale = ContentScale.Fit) }
            val look = d.steps.now
            if (!look.plain) androidx.compose.foundation.Canvas(Modifier.aspectRatio(shape)) { drawIntoCanvas { Layers.marks(it.nativeCanvas, size.width.toInt(), size.height.toInt(), look) } }
            if (bad) Say("This phone cannot play this video. It can still be tried.", Type.body, Modifier.padding(24.dp), Color.White)
            else if (!ready) Spinner(48.dp, Color.White)
            else Box(Modifier.size(64.dp).clip(Shape.full).background(Color.Black.copy(alpha = if (on) 0.25f else 0.5f)).clickable(onClickLabel = if (on) "Pause" else "Play") { play(!on) }, Alignment.Center) {
                Glyph(if (on) R.drawable.ic_pause else R.drawable.ic_play_arrow, size = 36.dp, tint = Color.White, label = if (on) "Pause" else "Play")
            }
        }
        if (d.millis > 0) Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().height(40.dp).clip(Shape.xs)) { frames.forEach { f -> Image(remember(f) { f.asImageBitmap() }, null, Modifier.weight(1f).height(40.dp), contentScale = ContentScale.Crop) } }
            StrungPart(d.from.toFloat(), (if (d.to > 0) d.to else d.millis).toFloat(), { x, y ->
                val least = minOf(1000L, d.millis)
                val was = d.from
                var a = x.toLong(); var b = y.toLong()
                if (b - a < least) { if (a != was) a = b - least else b = a + least }
                val most = if (d.window > 0 && !d.split) d.window else Long.MAX_VALUE // a status keeps at most this much in one part
                if (b - a > most) { if (a != was) b = a + most else a = b - most }
                d.from = a.coerceIn(0, d.millis - least); d.to = b.coerceIn(d.from + least, d.millis)
                if (ready) { val here = if (d.from != was) d.from else d.to; asked = true; p.seekTo(here.toInt()); at = here }
            }, "Where the part to send begins" to "Where the part to send ends", range = 0f..d.millis.toFloat(), said = { length(it.toLong()) }, ink = Color.White, soft = Color.White.copy(alpha = 0.6f))
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                val est = Shrink.estimate(d.millis, d.p.size, hd, d.cut())
                val big = Attach.tooLarge(c, est, video = true, most = if (status) Attach.BY_SERVICE else Attach.LIMIT)
                Say("${length(d.from)} – ${length(if (d.to > 0) d.to else d.millis)}", Type.label, color = Color.White)
                Say(big ?: "About ${size(c, est)}", Type.caption, Modifier.weight(1f), if (big != null) Ui.c.danger else Color.White.copy(alpha = 0.8f))
                Chip("Sound off", d.mute, R.drawable.ic_volume_up) { d.mute = !d.mute }
            }
            if (status && Shrink.tooLongForStatus(d.millis)) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                fun keep(w: Long) { d.split = false; d.window = w; val c2 = Shrink.window(d.from, w, d.millis); d.from = c2.from; d.to = if (c2.to > 0) c2.to else d.millis }
                Shrink.WINDOWS.forEach { w -> Chip("${w / 1000} seconds", !d.split && d.window == w, R.drawable.ic_crop) { keep(w) } }
                val n = Shrink.parts(d.millis, d.from, if (d.split) d.cut().to else d.millis).size
                Chip(if (d.split) "In $n parts" else "Split into parts", d.split, R.drawable.ic_videocam) { if (d.split) keep(Shrink.STATUS_LONGEST) else { d.split = true; d.from = 0; d.to = d.millis } }
            }
            if (status && Shrink.tooLongForStatus(d.millis)) Say(if (d.split) "It goes as ${Shrink.parts(d.millis, d.from, d.cut().to).size} statuses of up to 90 seconds, one after the other." else "A status video is up to 90 seconds. Move the marked part to choose which.", Type.caption, Modifier.padding(bottom = 6.dp), Color.White.copy(alpha = 0.8f))
        }
    }
}

/** The cross on a picture that is still being made or sent: takes the message back while it has not left this phone. */
@Composable
fun Stop(guid: String) {
    val a = LocalActs.current
    Box(Modifier.size(56.dp).clip(Shape.full).clickable(onClickLabel = "Stop sending") { a.run { if (!engine.media.cancel(guid)) say("It has already gone out.") } }.semantics { contentDescription = "Stop sending" }, Alignment.Center) {
        Glyph(R.drawable.ic_close, size = 18.dp, tint = Color.White)
    }
}

// ---- what the send page keeps while the person is away

@Serializable private class KeptMark(val color: Int, val points: List<Float>, val blur: Boolean)
@Serializable private class KeptWords(val text: String, val x: Float, val y: Float, val size: Float, val angle: Float, val color: Int, val pill: Boolean)
@Serializable private class KeptLook(val turns: Int, val angle: Float, val crop: List<Float>? = null, val marks: List<KeptMark> = emptyList(), val words: List<KeptWords> = emptyList()) {
    fun edit() = PhotoEdit(turns, angle, crop?.takeIf { it.size == 4 }?.let { Rect(it[0], it[1], it[2], it[3]) },
        marks.map { m -> PhotoStroke(m.color, m.points.chunked(2).filter { it.size == 2 }.map { Offset(it[0], it[1]) }, m.blur) },
        words.map { PhotoLabel(it.text, Offset(it.x, it.y), it.size, it.angle, it.color, it.pill) })
    companion object {
        fun of(e: PhotoEdit) = KeptLook(e.turns, e.angle, e.crop?.let { listOf(it.left, it.top, it.right, it.bottom) },
            e.strokes.map { s -> KeptMark(s.color, s.points.flatMap { listOf(it.x, it.y) }, s.blur) }, e.labels.map { KeptWords(it.text, it.at.x, it.at.y, it.size, it.angle, it.color, it.pill) })
    }
}
@Serializable private class KeptPart(val uri: String, val caption: String, val from: Long, val to: Long, val mute: Boolean, val window: Long, val split: Boolean, val look: KeptLook)
/** [uris]: what was picked, in the order picked; [parts]: what is still on the page, in its order now. */
@Serializable private class KeptPage(val uris: List<String>, val words: String, val each: Boolean, val once: Boolean, val parts: List<KeptPart>, val hd: Boolean? = null) {
    /** The pages read anew, as they were left: their order, what was taken out, and every change. */
    fun restore(fresh: List<Draft>): List<Draft> {
        val by = fresh.associateBy { it.p.uri.toString() }
        return parts.mapNotNull { k -> by[k.uri]?.let { d ->
            Draft(d.p, k.look.edit()).also { n -> n.window = d.window; n.caption = k.caption; n.from = k.from; n.to = k.to; n.mute = k.mute; n.split = k.split; if (k.window > 0) n.window = k.window }
        } }
    }
}

/** One send page per chat, sealed with this phone's key, outside backups. */
private class SendDesk(c: android.content.Context, secrets: Secrets, chat: String) {
    private val d = Desk(c, secrets, chat)

    fun put(uris: List<Uri>, drafts: List<Draft>, words: String, each: Boolean, once: Boolean, hd: Boolean) {
        val page = KeptPage(uris.map(Uri::toString), words, each, once, drafts.map { x -> KeptPart(x.p.uri.toString(), x.caption, x.from, x.to, x.mute, x.window, x.split, KeptLook.of(x.steps.now)) }, hd)
        d.put(json.encodeToString(KeptPage.serializer(), page).encodeToByteArray())
    }

    fun get(uris: List<Uri>): KeptPage? = d.get()?.let { runCatching { json.decodeFromString(KeptPage.serializer(), it.decodeToString()) }.getOrNull() }?.takeIf { it.uris == uris.map(Uri::toString) }

    fun drop() = d.drop()
}
